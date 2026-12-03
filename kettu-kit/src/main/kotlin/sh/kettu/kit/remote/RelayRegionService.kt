package sh.kettu.kit.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import sh.kettu.kit.account.AccountHttpFetcher
import sh.kettu.kit.account.AccountHttpRequest
import sh.kettu.kit.account.AccountHttpResponse
import sh.kettu.kit.account.RelayToken
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.core.jsonObjNullable
import sh.kettu.kit.core.str
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 每日中继往返延迟与连接成功率统计（对照 iOS `Remote/RelayStats.swift` 与主机端 `relay-report.ts`）。
 * 按本地自然日累计各区域 RTT 样本、成功次数与失败次数，次日生成一份匿名汇总报告发往主中继 `POST /v1/reports`。
 */
@Serializable
data class RelayStats(
    var current: Day? = null,
    var pending: Day? = null,
    var sentOn: String? = null,
) {
    @Serializable
    data class Region(
        val rtts: MutableList<Int> = mutableListOf(),
        var connects: Int = 0,
        var failures: Int = 0,
    )

    @Serializable
    data class Day(
        val day: String,
        val regions: MutableMap<String, Region> = LinkedHashMap(),
    )

    /** 记录某区域的一次往返耗时（毫秒）。 */
    fun sample(id: String, rtt: Int, atMs: Long, zone: ZoneId = ZoneId.systemDefault()) {
        update(id, atMs, zone) { region ->
            region.rtts.add(rtt)
            if (region.rtts.size > MAX_SAMPLES) {
                region.rtts.removeAt(0)
            }
        }
    }

    /** 记录通过某区域的一次连接尝试结果。 */
    fun connected(id: String, ok: Boolean, atMs: Long, zone: ZoneId = ZoneId.systemDefault()) {
        update(id, atMs, zone) { region ->
            if (ok) region.connects += 1 else region.failures += 1
        }
    }

    /** 若昨日存在待上报数据且今日尚未上报，返回待提交的 JSON 报文，否则返回 null。 */
    fun due(
        atMs: Long,
        app: String = "android",
        zone: ZoneId = ZoneId.systemDefault(),
    ): JsonObject? {
        roll(atMs, zone)
        val pendingDay = pending ?: return null
        if (sentOn == localDay(atMs, zone)) return null
        val regionsList = ArrayList<JsonElement>(pendingDay.regions.size)
        for ((id, region) in pendingDay.regions.entries.sortedBy { it.key }) {
            val pct = RelayRegions.percentiles(region.rtts)
            regionsList.add(
                jsonObjNullable(
                    "id" to id,
                    "rttMedian" to pct?.first,
                    "rttP90" to pct?.second,
                    "connects" to region.connects,
                    "failures" to region.failures,
                ),
            )
        }
        if (regionsList.isEmpty()) return null
        return jsonObj(
            "v" to 1,
            "day" to pendingDay.day,
            "app" to app,
            "regions" to JsonArray(regionsList),
            "p2p" to jsonObj("attempts" to 0, "opened" to 0),
        )
    }

    /** 标记某日报告已上报（或服务端明确拒绝无需重试），当日不再重复发送。 */
    fun sent(day: String, atMs: Long, zone: ZoneId = ZoneId.systemDefault()) {
        if (pending?.day == day) pending = null
        sentOn = localDay(atMs, zone)
    }

    private fun update(id: String, atMs: Long, zone: ZoneId, change: (Region) -> Unit) {
        if (!RelayRegions.isRegionId(id)) return
        roll(atMs, zone)
        val day = current ?: Day(day = localDay(atMs, zone)).also { current = it }
        if (id !in day.regions && day.regions.size >= MAX_REGIONS) return
        val region = day.regions.getOrPut(id) { Region() }
        change(region)
    }

    private fun roll(atMs: Long, zone: ZoneId) {
        val today = localDay(atMs, zone)
        val yesterday = dayBefore(atMs, zone)
        if (pending != null && pending?.day != yesterday) {
            pending = null
        }
        val cur = current ?: return
        if (cur.day == today) return
        pending = if (cur.day == yesterday) cur else null
        current = null
    }

    companion object {
        const val MAX_SAMPLES: Int = 500
        const val MAX_REGIONS: Int = 16
        private val DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

        fun localDay(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
            Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate().format(DAY_FORMATTER)

        fun dayBefore(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
            Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate().minusDays(1).format(DAY_FORMATTER)
    }
}

/**
 * 中继区域调度与测速服务（对照 iOS `Remote/RelayRegionService.swift`）：
 * - 每 10 分钟凭 ETag 刷新主中继签名区域列表，并在节点失败时立即刷新（防抖 30s）；
 * - 前台每 4 小时并发（最多 4 路）对各区域执行两次热连接 `GET /v1/ping` 测速；
 * - 汇总主机上报的 `relay.regions` 与本机测速结果，按全路径 RTT 排序并生成 `relay.prefer`；
 * - 管理短期中继令牌（到期前 10 分钟提前续签），并在无中继令牌时限制访问令牌仅发给主中继；
 * - 每日向主中继上报一次昨日匿名测速与连通统计。
 */
class RelayRegionService(
    val main: String = Relay.MAIN,
    private val keys: Map<String, String> = RelayRegions.KEYS,
    private val file: File? = null,
    private val accessToken: suspend (refused: String?) -> String?,
    private val exchangeRelayToken: suspend () -> RelayToken,
    private val fetcher: AccountHttpFetcher = defaultFetcher,
    private val pinger: suspend (RelayEndpoint) -> Int? = { endpoint -> defaultPing(endpoint) },
    private val timing: Timing = Timing(),
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    initialPreference: RelayPreference = RelayPreference.Automatic,
) {
    /** 服务调度与过期时间参数配置（毫秒）。 */
    data class Timing(
        /** 定期检查主中继能力与签名区域列表间隔（10 分钟）。 */
        val checkMs: Long = 10 * 60_000L,
        /** 节点失败后触发重新拉取列表的最小防抖间隔（30 秒）。 */
        val retryGapMs: Long = 30_000L,
        /** 区域 RTT 重测间隔（4 小时）。 */
        val measureEveryMs: Long = 4 * 60 * 60_000L,
        /** 测速失败后的最短重试间隔（5 分钟），避免短暂网络抖动导致节点长时间不重测。 */
        val retryMeasureMs: Long = 5 * 60_000L,
        /** 收到节点 `drain` 后降级排到最后的时长（2 分钟）。 */
        val drainedMs: Long = 2 * 60_000L,
        /** 中继令牌提前续签窗口（10 分钟）。 */
        val renewMs: Long = 10 * 60_000L,
        /** 启动后首次尝试发送昨日统计报告的延迟（60 秒）。 */
        val firstReportMs: Long = 60_000L,
    )

    /** Snapshot rendered by UI screens: official regions, known forwarded regions, own relays, RTTs, and preference. */
    data class Snapshot(
        val regions: List<ListedRegion> = emptyList(),
        val roundTrips: Map<String, Int> = emptyMap(),
        val ownRoundTrips: Map<String, Int> = emptyMap(),
        val names: Map<String, String> = emptyMap(),
        /** Localized names by origin for all known regions. */
        val localizedNames: Map<String, Map<String, String>> = emptyMap(),
        val serial: Int? = null,
        /** All verified regions known from both the device list and host-forwarded signed lists. */
        val knownRegions: List<ListedRegion> = emptyList(),
        val preference: RelayPreference = RelayPreference.Automatic,
    ) {
        /** Looks up a known region by origin, normalizing scheme, casing, default ports, and trailing slashes. */
        fun findRegionByOrigin(origin: String): ListedRegion? {
            val trimmed = origin.trim()
            if (trimmed.isEmpty()) return null
            val target = RelayRegions.normalizeOrigin(trimmed) ?: trimmed
            regions.firstOrNull { sameOrigin(it.origin, target) }?.let { return it }
            return knownRegions.firstOrNull { sameOrigin(it.origin, target) }
        }

        /** Looks up a known region by region ID (exact match first, then case-insensitive). */
        fun findRegionById(id: String): ListedRegion? {
            val trimmed = id.trim()
            if (trimmed.isEmpty()) return null
            regions.firstOrNull { it.id == trimmed }?.let { return it }
            knownRegions.firstOrNull { it.id == trimmed }?.let { return it }
            regions.firstOrNull { it.id.equals(trimmed, ignoreCase = true) }?.let { return it }
            return knownRegions.firstOrNull { it.id.equals(trimmed, ignoreCase = true) }
        }

        /** Looks up a known region by its default (fallback) display name. */
        fun findRegionByDefaultName(name: String): ListedRegion? {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return null
            regions.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }?.let { return it }
            return knownRegions.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
        }

        /** Returns the measured round-trip latency in ms for the given relay origin, if available. */
        fun roundTripFor(origin: String): Int? {
            roundTrips[origin]?.let { return it }
            val target = RelayRegions.normalizeOrigin(origin) ?: return null
            roundTrips[target]?.let { return it }
            return roundTrips.entries.firstOrNull { sameOrigin(it.key, target) }?.value
        }

        /** Returns the measured round-trip latency in ms for an owner-hosted relay origin, if available. */
        fun ownRoundTripFor(origin: String): Int? {
            ownRoundTrips[origin]?.let { return it }
            val target = RelayRegions.normalizeOrigin(origin) ?: return null
            ownRoundTrips[target]?.let { return it }
            return ownRoundTrips.entries.firstOrNull { sameOrigin(it.key, target) }?.value
        }

        /** Returns whether the given origin matches any verified region in this snapshot. */
        fun isKnownOrigin(origin: String): Boolean {
            if (findRegionByOrigin(origin) != null) return true
            val target = RelayRegions.normalizeOrigin(origin) ?: origin.trim()
            return names.keys.any { sameOrigin(it, target) } ||
                localizedNames.keys.any { sameOrigin(it, target) }
        }

        /** Resolves the localized display name for a relay origin from this snapshot, or null if unknown. */
        fun localizedNameFor(origin: String, languageTag: String): String? {
            findRegionByOrigin(origin)?.let { return it.localizedName(languageTag) }
            val trimmed = origin.trim()
            if (trimmed.isEmpty()) return null
            val target = RelayRegions.normalizeOrigin(trimmed) ?: trimmed
            val fallback = names[trimmed]
                ?: names[target]
                ?: names.entries.firstOrNull { sameOrigin(it.key, target) }?.value
            val localized = localizedNames[trimmed]
                ?: localizedNames[target]
                ?: localizedNames.entries.firstOrNull { sameOrigin(it.key, target) }?.value
                ?: emptyMap()
            if (fallback != null) {
                return RelayRegions.localizedName(fallback = fallback, names = localized, languageTag = languageTag)
            }
            if (localized.isNotEmpty()) {
                val resolved = RelayRegions.localizedName(fallback = "", names = localized, languageTag = languageTag)
                if (resolved.isNotEmpty()) return resolved
            }
            return null
        }

        /** Resolves the localized display name for a region ID from this snapshot, or null if unknown. */
        fun localizedNameById(id: String, languageTag: String): String? =
            findRegionById(id)?.localizedName(languageTag)

        private fun sameOrigin(candidate: String, normalizedTarget: String): Boolean {
            if (candidate == normalizedTarget) return true
            val normalizedCandidate = RelayRegions.normalizeOrigin(candidate) ?: candidate.trim()
            return normalizedCandidate == normalizedTarget
        }
    }

    @Serializable
    private data class Saved(
        var version: Int = 1,
        var signed: SignedRegionList? = null,
        var etag: String? = null,
        var serial: Int = -1,
        var stats: RelayStats = RelayStats(),
    )

    private data class TimedSample(val rtt: Int?, val atMs: Long)

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private var saved: Saved = Saved()
    private var list: RegionList? = null
    private var features: Set<String>? = null
    private var featuresAtMs: Long? = null
    private var relay: RelayToken? = null
    // Tracks recently issued relay tokens so concurrent rejections of an already-cleared relay
    // token do not treat it as an account access token and trigger unnecessary OAuth refreshes.
    private val recentRelayTokens = ArrayDeque<String>()
    private var lastReadMs: Long? = null
    private val times = HashMap<String, TimedSample>()
    private val measuring = HashSet<String>()
    private var ownRelays = HashMap<String, OwnRelayEndpoint>()
    private val ownTimes = HashMap<String, TimedSample>()
    private val measuringOwn = HashSet<String>()
    private val hosts = HashMap<String, List<HostLegRegion>>()
    private val hostOwn = HashMap<String, Pair<OwnRelayEndpoint, Int?>>()
    private val drainedUntilMs = HashMap<String, Long>()
    private val known = HashMap<String, ListedRegion>()
    // Thread-safe mirror of verified official regional origins for synchronous checks (e.g. onKettuRelay).
    private val knownOfficialOrigins = ConcurrentHashMap.newKeySet<String>()
    private var preference: RelayPreference = initialPreference
    private var active: Boolean = false
    private var activeGeneration: Long = 0L
    private var foreground: Boolean = false
    private var tickerJob: Job? = null
    private var readingJob: Job? = null
    private var featuresJob: Job? = null
    private val exchangeMutex = Mutex()

    init {
        if (file != null && file.exists()) {
            try {
                val kept = KettuJson.decodeFromString(Saved.serializer(), file.readText(Charsets.UTF_8))
                saved = kept
                val signed = kept.signed
                val verified = signed?.let { RelayRegions.verify(it, main, keys) }
                if (verified != null && verified.serial >= kept.serial) {
                    list = verified
                    for (r in verified.regions) rememberKnownRegionLocked(r)
                } else {
                    saved.signed = null
                    saved.etag = null
                }
            } catch (_: Exception) {
                saved = Saved()
            }
        }
    }

    /** 订阅列表、RTT、主机区域或中继令牌状态变更通知。 */
    fun changes(): Flow<Unit> = _changes.asSharedFlow()

    /** 开启或关闭中继服务（登录且未开启纯本地模式时为 true；关闭时立即清除中继令牌并停止轮询）。 */
    suspend fun setActive(active: Boolean) {
        mutex.withLock {
            if (this.active == active) return
            this.active = active
            activeGeneration += 1L
            if (!active) {
                relay = null
                recentRelayTokens.clear()
            }
            rescheduleLocked()
        }
        emitChanged()
    }

    /** Transitions foreground/background mode; triggers due measurements in the foreground. */
    suspend fun setForeground(foreground: Boolean) {
        val ownToMeasure = mutex.withLock {
            if (this.foreground == foreground) return
            this.foreground = foreground
            rescheduleLocked()
            if (foreground) ownRelays.values.toList() else emptyList()
        }
        if (ownToMeasure.isNotEmpty()) {
            scope.launch { measureOwn(ownToMeasure) }
        }
    }

    /** Updates the user's preferred relay selection across official regions and own relays. */
    suspend fun setPreference(next: RelayPreference) {
        val changed = mutex.withLock {
            if (preference == next) false else {
                preference = next
                true
            }
        }
        if (changed) emitChanged()
    }

    /** Returns the current user relay preference. */
    suspend fun currentPreference(): RelayPreference = mutex.withLock { preference }

    /** Returns whether [origin] is a trusted Kettu relay or a verified signed regional node (including bare-IP). */
    fun isOfficialOrigin(origin: String): Boolean {
        val normalized = Relay.origin(origin) ?: origin
        if (Relay.isTrusted(normalized, main)) return true
        return normalized in knownOfficialOrigins
    }

    /** Returns the verified SPKI pin for [origin] when it matches a known signed official region. */
    suspend fun pinForOrigin(origin: String): String? = mutex.withLock {
        val normalized = Relay.origin(origin) ?: origin
        list?.regionByOrigin(normalized)?.pin ?: known[normalized]?.pin ?: known[origin]?.pin
    }

    /** Registers owner-hosted relays declared by paired hosts, prunes removed relays, and probes due endpoints. */
    suspend fun registerOwnRelays(endpoints: List<OwnRelayEndpoint>) {
        val (listToMeasure, changed) = mutex.withLock {
            val next = HashMap<String, OwnRelayEndpoint>()
            for (ep in endpoints) {
                val origin = Relay.origin(ep.url) ?: ep.url
                next[origin] = OwnRelayEndpoint(url = origin, pin = ep.pin)
            }
            for ((_, pair) in hostOwn) {
                val origin = pair.first.url
                if (origin !in next) next[origin] = pair.first
            }
            val relaysChanged = ownRelays != next
            ownRelays = next
            val staleTimesRemoved = ownTimes.keys.retainAll(next.keys)
            next.values.toList() to (relaysChanged || staleTimesRemoved)
        }
        if (changed) emitChanged()
        if (listToMeasure.isNotEmpty()) {
            measureOwn(listToMeasure)
        }
    }

    /** Clears cached regional and own-relay state for a removed or no-longer-visible host. */
    suspend fun removeHost(hostId: String) {
        val changed = mutex.withLock {
            val removedRegions = hosts.remove(hostId) != null
            val removedOwn = hostOwn.remove(hostId)
            var stateChanged = removedRegions || removedOwn != null
            if (removedOwn != null) {
                val origin = removedOwn.first.url
                val stillReferenced = hostOwn.values.any { it.first.url == origin }
                if (!stillReferenced) {
                    if (ownRelays.remove(origin) != null) stateChanged = true
                    if (ownTimes.remove(origin) != null) stateChanged = true
                }
            }
            stateChanged
        }
        if (changed) emitChanged()
    }

    /**
     * Seeds verified active official regions discovered for an offline host so immediate reconnect
     * attempts can dial bare-IP pinned regions before the next welcome arrives.
     */
    suspend fun seedHostRegions(hostId: String, origins: List<String>) {
        if (origins.isEmpty()) return
        val changed = mutex.withLock {
            val normalized = origins.mapNotNull { Relay.origin(it) }.distinct()
            val existing = hosts[hostId].orEmpty()
            val merged = ArrayList<HostLegRegion>(existing.size + normalized.size)
            val seen = HashSet<String>()
            for (origin in normalized) {
                val region = list?.regionByOrigin(origin) ?: known[origin]
                if (region != null && region.state == ListedRegion.State.ACTIVE && seen.add(region.origin)) {
                    val prevRtt = existing.firstOrNull { it.region.origin == region.origin }?.hostRtt
                    merged.add(HostLegRegion(region = region, hostRtt = prevRtt))
                }
            }
            for (entry in existing) {
                if (seen.add(entry.region.origin)) {
                    merged.add(entry)
                }
            }
            if (merged.isEmpty() || merged == existing) {
                false
            } else {
                hosts[hostId] = merged
                true
            }
        }
        if (changed) emitChanged()
    }

    /** Updates a host's active own relay and host-side leg RTT from a `relay.own` message. */
    suspend fun hostOwnRelay(hostId: String, message: RelayOwnMessage) {
        val own = message.own
        if (own == null) {
            val removed = mutex.withLock { hostOwn.remove(hostId) != null }
            if (removed) emitChanged()
            return
        }
        val changed = mutex.withLock {
            val before = hostOwn[hostId]
            val nextPair = own to message.hostRtt
            hostOwn[hostId] = nextPair
            ownRelays[own.url] = own
            before != nextPair
        }
        if (changed) emitChanged()
        measureOwn(listOf(own))
    }

    /** Forces immediate measurement of official regions (when active) and registered own relays. */
    suspend fun measureAll() {
        val (isFg, isAct, officialList, ownList) = mutex.withLock {
            data class State(val fg: Boolean, val act: Boolean, val regions: List<ListedRegion>, val own: List<OwnRelayEndpoint>)
            State(foreground, active, list?.regions ?: emptyList(), ownRelays.values.toList())
        }
        if (!isFg) return
        if (isAct) {
            readFeatures()
            val shouldReadList = mutex.withLock {
                features?.contains(Relay.REGIONS_FEATURE) ?: (list != null)
            }
            if (shouldReadList) readList()
            val refreshedRegions = mutex.withLock { list?.regions ?: officialList }
            measure(refreshedRegions, all = true)
        }
        if (ownList.isNotEmpty()) {
            measureOwn(ownList, all = true)
        }
    }

    /** 停止后台协程，释放资源。 */
    fun close() {
        tickerJob?.cancel()
        scope.cancel()
    }

    /**
     * 获取当前可用于连接中继的令牌（优先复用本地有效短期中继令牌，主中继不支持时回退账号访问令牌）。
     * 若 [refused] 刚被中继拒绝，则放弃该令牌并重新申请；已有未临期中继令牌时绝不无谓触发账号 OAuth 刷新。
     */
    suspend fun token(refused: String? = null): String? {
        val (reusableRelayToken, refusedWasRelay) = mutex.withLock {
            val current = relay
            val wasCurrentRelay = refused != null && current?.token == refused
            val wasRelay = wasCurrentRelay || (refused != null && refused in recentRelayTokens)
            if (wasCurrentRelay) {
                relay = null
            }
            val kept = if (active && !wasCurrentRelay && current != null &&
                (current.expiresAtMs - nowMs()) > timing.renewMs
            ) {
                current.token
            } else {
                null
            }
            kept to wasRelay
        }
        if (reusableRelayToken != null) return reusableRelayToken

        readFeatures()
        val refreshedRelay = relayTokenNow()
        if (refreshedRelay != null) return refreshedRelay

        return accessToken(if (refusedWasRelay) null else refused)
    }

    /**
     * 过滤某主机声明的中继源地址列表：持有中继令牌或主中继不支持 relay-tokens 时全部放行，
     * 否则仅允许向主中继本身发送账号访问令牌。
     */
    suspend fun allowed(origins: List<String>): List<String> = mutex.withLock {
        if (hasRelayTokenLocked()) return@withLock origins
        val feat = features
        if (feat != null && Relay.RELAY_TOKENS_FEATURE !in feat) return@withLock origins
        origins.filter { it == main }
    }

    /** 某区域拨号不可达或通知 drain 时调用，按 30 秒防抖触发列表刷新。 */
    suspend fun failed() {
        val shouldTrigger = mutex.withLock {
            if (!active || readingJob?.isActive == true) return@withLock false
            val last = lastReadMs
            last == null || (nowMs() - last) >= timing.retryGapMs
        }
        if (shouldTrigger) {
            scope.launch { tick(reporting = false) }
        }
    }

    /** 处理某主机经加密通道发来的 `relay.regions` 消息，验签并按需对新区域测速。 */
    suspend fun hostRegions(hostId: String, messageJson: JsonElement) {
        val isActive = mutex.withLock { active }
        if (!isActive) return
        val message = RelayRegionsMessage.fromJson(messageJson) ?: return
        val forwarded = verifyForwarded(message.list)
        val (resolved, changed) = mutex.withLock {
            val candidateLists = listOfNotNull(forwarded, list)
            var knownChanged = false
            if (forwarded != null) {
                for (r in forwarded.regions) {
                    if (rememberKnownRegionLocked(r)) knownChanged = true
                }
            }
            val listResolved = ArrayList<HostLegRegion>()
            for (entry in message.regions) {
                val region = candidateLists.firstNotNullOfOrNull { it.regionById(entry.id) }
                if (region == null || region.state != ListedRegion.State.ACTIVE) continue
                listResolved.add(HostLegRegion(region = region, hostRtt = entry.rtt))
                if (rememberKnownRegionLocked(region)) knownChanged = true
            }
            if (listResolved.isEmpty() && forwarded == null) {
                return@withLock emptyList<HostLegRegion>() to false
            }
            val before = hosts[hostId]
            hosts[hostId] = listResolved
            listResolved to (before != listResolved || knownChanged)
        }
        if (changed) emitChanged()
        if (resolved.isNotEmpty()) {
            measure(resolved.map { it.region })
        }
    }

    /** 返回某主机当前按全路径 RTT 排序后的区域列表（drain 中的节点置后）；无中继令牌或未知时返回 null。 */
    suspend fun ranked(hostId: String): List<ListedRegion>? = mutex.withLock {
        if (!hasRelayTokenLocked()) return@withLock null
        val hostList = hosts[hostId] ?: return@withLock null
        val ordered = RelayRegions.rank(hostList) { times[it.origin]?.rtt }
        val now = nowMs()
        val normal = ArrayList<ListedRegion>(ordered.size)
        val drained = ArrayList<ListedRegion>()
        for (region in ordered) {
            if ((drainedUntilMs[region.origin] ?: Long.MIN_VALUE) > now) {
                drained.add(region)
            } else {
                normal.add(region)
            }
        }
        normal + drained
    }

    /**
     * Returns up to [limit] fastest active verified official regions by measured device RTT
     * (including bare-IP SPKI-pinned nodes), or empty when no relay token is held.
     */
    suspend fun fastestActiveRegions(
        limit: Int = PAIRING_FASTEST_REGIONS,
        excluding: String? = null,
    ): List<ListedRegion> = mutex.withLock {
        if (!hasRelayTokenLocked() || limit <= 0) return@withLock emptyList()
        val currentList = list ?: return@withLock emptyList()
        val now = nowMs()
        currentList.regions
            .asSequence()
            .filter { it.state == ListedRegion.State.ACTIVE && it.origin != excluding }
            .withIndex()
            .sortedWith { a, b ->
                val aDrained = (drainedUntilMs[a.value.origin] ?: Long.MIN_VALUE) > now
                val bDrained = (drainedUntilMs[b.value.origin] ?: Long.MIN_VALUE) > now
                if (aDrained != bDrained) return@sortedWith if (aDrained) 1 else -1
                val aRtt = times[a.value.origin]?.rtt
                val bRtt = times[b.value.origin]?.rtt
                when {
                    aRtt != null && bRtt != null && aRtt != bRtt -> aRtt.compareTo(bRtt)
                    aRtt == null && bRtt != null -> 1
                    aRtt != null && bRtt == null -> -1
                    else -> a.index.compareTo(b.index)
                }
            }
            .take(limit)
            .map { it.value }
            .toList()
    }

    /**
     * Returns combined endpoints to try for `hostId` in priority order, blending official regions
     * and owner-hosted relays under per-host [routePreference], global preference, total RTT, and drain status.
     * When [includeFastestRegions] is true (used during QR/link pairing), the top cached active official
     * regions by RTT (including pinned bare-IP nodes) are raced alongside the pairing code's relay URLs.
     */
    suspend fun rankedEndpoints(
        hostId: String,
        hostRelay: HostRelay,
        includeOfficial: Boolean,
        excluding: String? = null,
        routePreference: HostRelayPreference = HostRelayPreference.AUTO,
        includeFastestRegions: Boolean = false,
    ): List<RelayEndpoint> {
        val ownInfo = hostRelay.ownEndpoint(main)
        val hasOfficialConfigured = !hostRelay.isOwn(main)
        val effectiveIncludeOfficial = when (routePreference) {
            HostRelayPreference.OWN -> ownInfo == null && includeOfficial && hasOfficialConfigured
            HostRelayPreference.OFFICIAL, HostRelayPreference.AUTO -> includeOfficial && hasOfficialConfigured
        }
        val effectiveIncludeOwn = when (routePreference) {
            HostRelayPreference.OFFICIAL -> ownInfo != null && !hasOfficialConfigured
            HostRelayPreference.OWN, HostRelayPreference.AUTO -> ownInfo != null
        }

        val official = if (effectiveIncludeOfficial) {
            val rankedOfficial = (ranked(hostId) ?: emptyList()).filter { it.origin != excluding }
            val result = rankedOfficial.map { it.endpoint }.toMutableList()
            if (includeFastestRegions && hostRelay.officialUrls(main).isNotEmpty()) {
                for (region in fastestActiveRegions(limit = PAIRING_FASTEST_REGIONS, excluding = excluding)) {
                    if (result.none { it.origin == region.origin }) {
                        result.add(region.endpoint)
                    }
                }
            }
            val named = Relay.relays(hostRelay, main, null).filter { it != excluding }
            for (origin in allowed(named)) {
                if (result.none { it.origin == origin }) {
                    result.add(RelayEndpoint(origin = origin, pin = pinForOrigin(origin)))
                }
            }
            result
        } else {
            emptyList()
        }

        val ownEndpoint = if (effectiveIncludeOwn) {
            ownInfo?.takeIf { it.url != excluding }?.let {
                RelayEndpoint(origin = it.url, pin = it.pin, sendsToken = false)
            }
        } else {
            null
        }

        val candidates = ArrayList<RelayEndpoint>(official.size + 1)
        candidates.addAll(official)
        if (ownEndpoint != null && candidates.none { it.origin == ownEndpoint.origin }) {
            candidates.add(ownEndpoint)
        }
        if (candidates.size <= 1) return candidates

        return mutex.withLock {
            val now = nowMs()
            fun isDrained(origin: String): Boolean = (drainedUntilMs[origin] ?: Long.MIN_VALUE) > now

            fun rtts(ep: RelayEndpoint): Pair<Int?, Int?> {
                if (!ep.sendsToken) {
                    val device = ownTimes[ep.origin]?.rtt
                    val pushed = hostOwn[hostId]?.takeIf { it.first.url == ep.origin }?.second
                    val full = if (device != null && pushed != null) device + pushed else null
                    return full to device
                }
                val device = times[ep.origin]?.rtt
                val hostLeg = hosts[hostId]?.firstOrNull { it.region.origin == ep.origin }?.hostRtt
                val full = if (device != null && hostLeg != null) device + hostLeg else null
                return full to device
            }

            val orderedAuto = candidates.withIndex().sortedWith { lhs, rhs ->
                val ld = isDrained(lhs.value.origin)
                val rd = isDrained(rhs.value.origin)
                if (ld != rd) return@sortedWith if (ld) 1 else -1
                val (laFull, laDev) = rtts(lhs.value)
                val (rbFull, rbDev) = rtts(rhs.value)
                when {
                    laFull != null && rbFull != null && laFull != rbFull -> laFull.compareTo(rbFull)
                    laFull == null && rbFull != null -> 1
                    laFull != null && rbFull == null -> -1
                    laDev != null && rbDev != null && laDev != rbDev -> laDev.compareTo(rbDev)
                    laDev == null && rbDev != null -> 1
                    laDev != null && rbDev == null -> -1
                    else -> lhs.index.compareTo(rhs.index)
                }
            }.map { it.value }

            when (val pref = preference) {
                RelayPreference.Automatic -> orderedAuto
                is RelayPreference.Own -> {
                    val idx = orderedAuto.indexOfFirst { !it.sendsToken && it.origin == pref.origin }
                    if (idx > 0) {
                        val copy = orderedAuto.toMutableList()
                        val chosen = copy.removeAt(idx)
                        copy.add(0, chosen)
                        copy
                    } else {
                        orderedAuto
                    }
                }
                is RelayPreference.Official -> {
                    val targetOrigin = officialOriginLocked(pref.id)
                    val idx = if (targetOrigin != null) {
                        orderedAuto.indexOfFirst { it.sendsToken && it.origin == targetOrigin }
                    } else {
                        orderedAuto.indexOfFirst { it.sendsToken && Relay.region(it.origin, main) == pref.id }
                    }
                    if (idx > 0) {
                        val copy = orderedAuto.toMutableList()
                        val chosen = copy.removeAt(idx)
                        copy.add(0, chosen)
                        copy
                    } else {
                        orderedAuto
                    }
                }
            }
        }
    }

    /**
     * Resolves the preferred relay origin scoped to a specific host, returning null whenever
     * the global or per-host preference does not match any available route on that host.
     */
    suspend fun preferredOrigin(
        hostId: String,
        hostRelay: HostRelay?,
        includeOfficial: Boolean,
        routePreference: HostRelayPreference = HostRelayPreference.AUTO,
    ): String? {
        if (hostRelay == null) return null
        val ownOrigin = hostRelay.ownEndpoint(main)?.url?.let { Relay.origin(it) ?: it }
        if (routePreference == HostRelayPreference.OWN) {
            return ownOrigin
        }
        val officialAvailable = includeOfficial && !hostRelay.isOwn(main)
        val officialOrigins: List<String> = if (officialAvailable) {
            val rankedOrigins = (ranked(hostId) ?: emptyList()).map { Relay.origin(it.origin) ?: it.origin }
            val namedOrigins = allowed(Relay.relays(hostRelay, main, null)).map { Relay.origin(it) ?: it }
            (rankedOrigins + namedOrigins).distinct()
        } else {
            emptyList()
        }

        return mutex.withLock {
            when (val pref = preference) {
                RelayPreference.Automatic -> null
                is RelayPreference.Own -> {
                    if (routePreference == HostRelayPreference.OFFICIAL && officialAvailable) {
                        return@withLock null
                    }
                    val target = Relay.origin(pref.origin) ?: pref.origin
                    if (ownOrigin != null && ownOrigin == target) ownOrigin else null
                }
                is RelayPreference.Official -> {
                    if (!officialAvailable || officialOrigins.isEmpty()) return@withLock null
                    val targetOrigin = officialOriginLocked(pref.id)?.let { Relay.origin(it) ?: it }
                    if (targetOrigin != null) {
                        officialOrigins.firstOrNull { it == targetOrigin }
                    } else {
                        officialOrigins.firstOrNull { Relay.region(it, main) == pref.id }
                    }
                }
            }
        }
    }

    private fun officialOriginLocked(id: String): String? {
        if (id == "main") return main
        return list?.regionById(id)?.origin ?: known.values.firstOrNull { it.id == id }?.origin
    }

    /** Whether a connected `HostReach` satisfies the user's explicit node preference. */
    suspend fun matchesPreference(reach: HostReach, hostRelay: HostRelay?): Boolean = mutex.withLock {
        val relayReach = reach as? HostReach.Relay ?: return@withLock false
        val isOwn = Relay.isOwnReach(relayReach.origin, relayReach.region, main)
        when (val pref = preference) {
            RelayPreference.Automatic -> false
            is RelayPreference.Own ->
                isOwn && relayReach.origin == pref.origin && hostRelay?.ownEndpoint(main)?.url == pref.origin
            is RelayPreference.Official -> {
                if (isOwn) return@withLock false
                if (pref.id == "main") return@withLock relayReach.origin == main
                known[relayReach.origin]?.id == pref.id ||
                    list?.regionById(pref.id)?.origin == relayReach.origin ||
                    Relay.region(relayReach.origin, main) == pref.id
            }
        }
    }

    /**
     * Generates `relay.prefer` prioritizing the user's selected official region when set.
     * Never spends one of the regional slots on "main", which hosts already connect to directly.
     */
    suspend fun preferMessage(): JsonObject? = mutex.withLock {
        if (!hasRelayTokenLocked()) return@withLock null
        val currentList = list ?: return@withLock null
        val signed = saved.signed ?: return@withLock null
        val normalizedMain = RelayRegions.normalizeOrigin(main) ?: main
        val regionalOnly = currentList.copy(
            regions = currentList.regions.filter { r ->
                r.id != "main" && (RelayRegions.normalizeOrigin(r.origin) ?: r.origin) != normalizedMain
            },
        )
        var selected = RelayRegions.fastest(regionalOnly) { times[it.origin]?.rtt }
        val pref = preference
        if (pref is RelayPreference.Official && pref.id != "main") {
            val target = regionalOnly.regionById(pref.id)
            if (target != null && target.state == ListedRegion.State.ACTIVE) {
                selected = (listOf(target.id) + selected.filter { it != target.id }).take(RelayRegions.PREFERRED)
            }
        }
        if (selected.isEmpty()) null else RelayRegions.preferMessage(selected, signed)
    }

    /** Records an official relay dial outcome (including bare-IP pinned regions) into daily stats and stale-list refresh. */
    suspend fun dialed(origin: String, attempt: RelayAttempt) {
        val normalized = Relay.origin(origin) ?: origin
        val isOfficial = mutex.withLock {
            !Relay.isOwn(normalized, main) || normalized in known
        }
        if (!isOfficial) return
        when (attempt) {
            RelayAttempt.ANSWERED -> return
            RelayAttempt.JOINED -> countStat(normalized) { stats, id, now -> stats.connected(id, ok = true, atMs = now, zone = zone) }
            RelayAttempt.UNREACHABLE -> {
                countStat(normalized) { stats, id, now -> stats.connected(id, ok = false, atMs = now, zone = zone) }
                failed()
            }
        }
    }

    /** 标记某区域正在排空（drain），2 分钟内将其排在最后并触发列表刷新。 */
    suspend fun drained(origin: String) {
        mutex.withLock {
            drainedUntilMs[origin] = nowMs() + timing.drainedMs
        }
        failed()
    }

    /** Looks up a human-readable region name by relay origin; returns null for the main relay or unknown origins. */
    suspend fun name(origin: String): String? = mutex.withLock {
        val normalizedMain = RelayRegions.normalizeOrigin(main) ?: main
        val normalizedOrigin = RelayRegions.normalizeOrigin(origin) ?: origin
        if (normalizedOrigin == normalizedMain) null else known[normalizedOrigin]?.name ?: known[origin]?.name
    }

    /** Returns a UI snapshot of official regions, known forwarded regions, own relays, latencies, and preference. */
    suspend fun snapshot(): Snapshot = mutex.withLock {
        val activeRegions = (list?.regions ?: emptyList()).filter { it.state == ListedRegion.State.ACTIVE }
        val rtts = LinkedHashMap<String, Int>()
        for ((origin, sample) in times) {
            if (sample.rtt != null) rtts[origin] = sample.rtt
        }
        val normalizedMain = RelayRegions.normalizeOrigin(main) ?: main
        val ownRtts = LinkedHashMap<String, Int>()
        for ((origin, sample) in ownTimes) {
            if (sample.rtt != null) ownRtts[origin] = sample.rtt
        }
        val namesMap = LinkedHashMap<String, String>()
        val localizedNamesMap = LinkedHashMap<String, Map<String, String>>()
        for ((origin, region) in known) {
            val normalizedOrigin = RelayRegions.normalizeOrigin(origin) ?: origin
            if (normalizedOrigin != normalizedMain) {
                namesMap[origin] = region.name
                if (region.names.isNotEmpty()) localizedNamesMap[origin] = region.names
            }
        }
        Snapshot(
            regions = activeRegions,
            roundTrips = rtts,
            ownRoundTrips = ownRtts,
            names = namesMap,
            localizedNames = localizedNamesMap,
            serial = list?.serial,
            knownRegions = known.values.toList(),
            preference = preference,
        )
    }

    private fun hasRelayTokenLocked(): Boolean {
        val current = relay ?: return false
        return current.expiresAtMs > nowMs()
    }

    private fun rescheduleLocked() {
        tickerJob?.cancel()
        tickerJob = null
        if (!active || !foreground) return
        tickerJob = scope.launch {
            tick(reporting = false)
            delay(timing.firstReportMs)
            report()
            while (true) {
                delay(timing.checkMs)
                tick(reporting = true)
            }
        }
    }

    private suspend fun tick(reporting: Boolean) {
        readFeatures()
        relayTokenNow()
        val shouldReadList = mutex.withLock {
            features?.contains(Relay.REGIONS_FEATURE) ?: (list != null)
        }
        if (shouldReadList) {
            readList()
        }
        val ownRegions = mutex.withLock { list?.regions ?: emptyList() }
        measure(ownRegions)
        if (reporting) {
            report()
        }
    }

    private suspend fun relayTokenNow(): String? {
        val (eligible, existingValid) = mutex.withLock {
            val supportsTokens = features?.contains(Relay.RELAY_TOKENS_FEATURE) ?: (list != null)
            val ok = active && supportsTokens
            val current = relay
            val valid = if (current != null && (current.expiresAtMs - nowMs()) > timing.renewMs) current.token else null
            ok to valid
        }
        if (!eligible) return null
        if (existingValid != null) return existingValid
        return renewRelayToken()?.token
    }

    private suspend fun renewRelayToken(): RelayToken? = exchangeMutex.withLock {
        val (eligible, cached, gen) = mutex.withLock {
            val current = relay
            val valid = if (current != null && (current.expiresAtMs - nowMs()) > timing.renewMs) current else null
            Triple(active, valid, activeGeneration)
        }
        if (!eligible) return@withLock null
        if (cached != null) return@withLock cached
        val fresh = try {
            exchangeRelayToken()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        val (result, changed) = mutex.withLock {
            // 若换签期间发生登出/切换账号，丢弃旧代数令牌防止跨账号串用
            if (!active || activeGeneration != gen) {
                return@withLock null to false
            }
            val had = relay != null
            if (fresh != null) {
                relay = fresh
                if (fresh.token !in recentRelayTokens) {
                    recentRelayTokens.addLast(fresh.token)
                    while (recentRelayTokens.size > 4) recentRelayTokens.removeFirst()
                }
            } else {
                val held = relay
                if (held != null && (held.expiresAtMs - nowMs()) <= timing.retryGapMs) {
                    relay = null
                }
            }
            relay to (had != (relay != null))
        }
        if (changed) emitChanged()
        result
    }

    private suspend fun readFeatures() {
        val existingJob = mutex.withLock {
            val lastAt = featuresAtMs
            val now = nowMs()
            val gap = if (features == null) timing.retryGapMs else timing.checkMs
            if (lastAt != null && (now - lastAt) < gap) return
            featuresJob?.takeIf { it.isActive } ?: scope.launch {
                val resp = try {
                    fetcher.fetch(
                        AccountHttpRequest(
                            url = main + Relay.INFO_PATH,
                            method = "GET",
                            headers = mapOf("Accept" to "application/json"),
                            timeoutMs = INFO_TIMEOUT_MS,
                        ),
                    )
                } catch (_: Throwable) {
                    null
                }
                val parsed = if (resp != null && resp.statusCode == 200) {
                    RelayInfo.fromJsonBytes(resp.body)?.features
                } else {
                    null
                }
                mutex.withLock {
                    if (parsed != null) features = parsed
                    featuresAtMs = nowMs()
                    featuresJob = null
                }
            }.also { featuresJob = it }
        }
        existingJob.join()
    }

    private suspend fun readList() {
        val job = mutex.withLock {
            readingJob?.takeIf { it.isActive } ?: run {
                lastReadMs = nowMs()
                scope.launch { fetchList() }.also { readingJob = it }
            }
        }
        job.join()
    }

    private suspend fun fetchList() {
        val mainHeaders = LinkedHashMap<String, String>()
        mainHeaders["Accept"] = "application/json"
        val mirrors: List<ListedRegion> = mutex.withLock {
            val etag = saved.etag
            if (etag != null && list != null) {
                mainHeaders["If-None-Match"] = etag
            }
            regionMirrorsLocked()
        }
        try {
            if (tryFetchListFrom(origin = main, pin = null, headers = mainHeaders, saveEtag = true)) {
                return
            }
            // Fall back to cached active regional mirrors (with verified SPKI pins) when main fails.
            val mirrorHeaders = mapOf("Accept" to "application/json")
            for (mirror in mirrors) {
                if (tryFetchListFrom(
                        origin = mirror.origin,
                        pin = mirror.pin,
                        headers = mirrorHeaders,
                        saveEtag = false,
                    )
                ) {
                    return
                }
            }
        } finally {
            mutex.withLock { readingJob = null }
        }
    }

    private suspend fun tryFetchListFrom(
        origin: String,
        pin: String?,
        headers: Map<String, String>,
        saveEtag: Boolean,
    ): Boolean {
        val resp = try {
            fetcher.fetch(
                AccountHttpRequest(
                    url = origin + Relay.REGIONS_PATH,
                    method = "GET",
                    headers = headers,
                    timeoutMs = if (saveEtag) null else INFO_TIMEOUT_MS,
                    pin = pin,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return false
        }
        if (saveEtag && resp.statusCode == 304) return true
        if (resp.statusCode != 200) return false
        val json = try {
            strictJson.parseToJsonElement(resp.body.toString(Charsets.UTF_8))
        } catch (_: Throwable) {
            return false
        }
        val signed = SignedRegionList.fromJson(json) ?: return false
        val verified = RelayRegions.verify(signed, main, keys) ?: return false

        val (accepted, changed, ownRegions) = mutex.withLock {
            if (verified.serial < saved.serial) return@withLock Triple(false, false, emptyList())
            saved.serial = verified.serial
            val same = saved.signed == signed
            list = verified
            saved.signed = signed
            saved.etag = if (saveEtag) {
                resp.headers.entries.firstOrNull { it.key.equals("ETag", ignoreCase = true) }?.value
            } else {
                null
            }
            for (r in verified.regions) rememberKnownRegionLocked(r)
            saveLocked()
            Triple(true, !same, verified.regions)
        }
        if (!accepted) return false
        if (changed) {
            emitChanged()
            scope.launch { measure(ownRegions, all = true) }
        }
        return true
    }

    private fun regionMirrorsLocked(): List<ListedRegion> {
        val normalizedMain = RelayRegions.normalizeOrigin(main) ?: main
        val candidates = ArrayList<ListedRegion>()
        val seen = HashSet<String>()
        for (r in list?.regions.orEmpty()) {
            val norm = RelayRegions.normalizeOrigin(r.origin) ?: r.origin
            if (r.state == ListedRegion.State.ACTIVE && norm != normalizedMain && seen.add(norm)) {
                candidates.add(r)
            }
        }
        for (r in known.values) {
            val norm = RelayRegions.normalizeOrigin(r.origin) ?: r.origin
            if (r.state == ListedRegion.State.ACTIVE && norm != normalizedMain && seen.add(norm)) {
                candidates.add(r)
            }
        }
        val now = nowMs()
        return candidates.withIndex().sortedWith { a, b ->
            val aDrained = (drainedUntilMs[a.value.origin] ?: Long.MIN_VALUE) > now
            val bDrained = (drainedUntilMs[b.value.origin] ?: Long.MIN_VALUE) > now
            if (aDrained != bDrained) return@sortedWith if (aDrained) 1 else -1
            val aRtt = times[a.value.origin]?.rtt
            val bRtt = times[b.value.origin]?.rtt
            when {
                aRtt != null && bRtt != null && aRtt != bRtt -> aRtt.compareTo(bRtt)
                aRtt == null && bRtt != null -> 1
                aRtt != null && bRtt == null -> -1
                else -> a.index.compareTo(b.index)
            }
        }.map { it.value }
    }

    private fun rememberKnownRegionLocked(region: ListedRegion): Boolean {
        val normalized = Relay.origin(region.origin) ?: region.origin
        knownOfficialOrigins.add(normalized)
        return known.put(region.origin, region) != region
    }

    private suspend fun verifyForwarded(signed: SignedRegionList): RegionList? {
        val verified = RelayRegions.verify(signed, main, keys) ?: return null
        val needRefresh = mutex.withLock {
            if (verified.serial < saved.serial) return null
            saved.serial = verified.serial
            saveLocked()
            val cur = list
            cur != null && verified.serial > cur.serial
        }
        if (needRefresh) failed()
        return verified
    }

    private suspend fun measure(regions: List<ListedRegion>, all: Boolean = false) {
        val due = mutex.withLock {
            if (!active || !foreground) return
            val now = nowMs()
            val filtered = regions.filter { region ->
                if (region.origin in measuring) return@filter false
                val last = times[region.origin]
                val cooldown = if (last?.rtt == null) timing.retryMeasureMs else timing.measureEveryMs
                if (last == null || all) true else (now - last.atMs) >= cooldown
            }
            for (r in filtered) measuring.add(r.origin)
            filtered
        }
        if (due.isEmpty()) return

        val semaphore = Semaphore(4)
        val results = coroutineScope {
            due.map { region ->
                async {
                    semaphore.withPermit {
                        region to try {
                            pinger(region.endpoint)
                        } catch (_: Throwable) {
                            null
                        }
                    }
                }
            }.awaitAll()
        }

        val differs = mutex.withLock {
            var changed = false
            val now = nowMs()
            for ((region, rtt) in results) {
                measuring.remove(region.origin)
                if (times[region.origin]?.rtt != rtt) changed = true
                times[region.origin] = TimedSample(rtt = rtt, atMs = now)
                val id = regionIdForStatsLocked(region.origin)
                if (id != null) {
                    if (rtt != null) {
                        saved.stats.sample(id, rtt, now, zone)
                    } else {
                        saved.stats.connected(id, ok = false, atMs = now, zone = zone)
                    }
                }
            }
            saveLocked()
            changed
        }
        if (differs) emitChanged()
    }

    /** Probes due owner-hosted relay endpoints in the foreground without writing official stats. */
    private suspend fun measureOwn(endpoints: List<OwnRelayEndpoint>, all: Boolean = false) {
        val due = mutex.withLock {
            if (!foreground) return
            val now = nowMs()
            val filtered = endpoints.distinctBy { Relay.origin(it.url) ?: it.url }.filter { ep ->
                val origin = Relay.origin(ep.url) ?: ep.url
                if (origin in measuringOwn) return@filter false
                val last = ownTimes[origin]
                val cooldown = if (last?.rtt == null) timing.retryMeasureMs else timing.measureEveryMs
                if (last == null || all) true else (now - last.atMs) >= cooldown
            }
            for (ep in filtered) {
                measuringOwn.add(Relay.origin(ep.url) ?: ep.url)
            }
            filtered
        }
        if (due.isEmpty()) return

        val semaphore = Semaphore(4)
        val results = coroutineScope {
            due.map { ep ->
                val origin = Relay.origin(ep.url) ?: ep.url
                async {
                    semaphore.withPermit {
                        origin to try {
                            pinger(RelayEndpoint(origin = origin, pin = ep.pin, sendsToken = false))
                        } catch (_: Throwable) {
                            null
                        }
                    }
                }
            }.awaitAll()
        }

        val differs = mutex.withLock {
            var changed = false
            val now = nowMs()
            for ((origin, rtt) in results) {
                measuringOwn.remove(origin)
                if (ownTimes[origin]?.rtt != rtt) changed = true
                ownTimes[origin] = TimedSample(rtt = rtt, atMs = now)
            }
            changed
        }
        if (differs) emitChanged()
    }

    private suspend fun report() {
        val canReport = mutex.withLock { active && features?.contains(Relay.REPORTS_FEATURE) == true }
        if (!canReport) return
        val token = relayTokenNow() ?: return
        val (body, day) = mutex.withLock {
            val due = saved.stats.due(nowMs(), zone = zone) ?: return@withLock null to null
            saveLocked()
            due to due.str("day")
        }
        if (body == null || day == null) return

        try {
            val payload = KettuJson.encodeToString(JsonObject.serializer(), body).toByteArray(Charsets.UTF_8)
            val resp = fetcher.fetch(
                AccountHttpRequest(
                    url = main + Relay.REPORTS_PATH,
                    method = "POST",
                    headers = mapOf(
                        "Authorization" to "Bearer $token",
                        "Content-Type" to "application/json",
                    ),
                    body = payload,
                    contentType = "application/json",
                ),
            )
            // 非 5xx、非 401/429 视为处理完成，当日不再重传。
            if (resp.statusCode < 500 && resp.statusCode != 401 && resp.statusCode != 429) {
                mutex.withLock {
                    saved.stats.sent(day, nowMs(), zone)
                    saveLocked()
                }
            }
        } catch (_: Throwable) {
        }
    }

    private suspend fun countStat(origin: String, change: (RelayStats, String, Long) -> Unit) {
        mutex.withLock {
            val id = regionIdForStatsLocked(origin) ?: return
            change(saved.stats, id, nowMs())
            saveLocked()
        }
    }

    private fun regionIdForStatsLocked(origin: String): String? =
        if (origin == main) known[origin]?.id ?: "main" else known[origin]?.id

    private fun saveLocked() {
        val target = file ?: return
        try {
            target.parentFile?.mkdirs()
            val encoded = KettuJson.encodeToString(Saved.serializer(), saved)
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(encoded, Charsets.UTF_8)
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (_: Exception) {
        }
    }

    private fun emitChanged() {
        _changes.tryEmit(Unit)
    }

    companion object {
        const val PAIRING_FASTEST_REGIONS: Int = 3
        private const val INFO_TIMEOUT_MS: Long = 5_000L
        private val strictJson = Json { ignoreUnknownKeys = true; isLenient = false }

        @Volatile
        private var baseHttpClientInitialized: Boolean = false

        private val baseHttpClient: OkHttpClient by lazy {
            baseHttpClientInitialized = true
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build()
        }

        /** Evicts idle pooled connections after a network transition. */
        fun evictConnections() {
            if (baseHttpClientInitialized) {
                baseHttpClient.connectionPool.evictAll()
            }
        }

        private val defaultFetcher: AccountHttpFetcher = AccountHttpFetcher { req ->
            val builder = Request.Builder().url(req.url)
            for ((k, v) in req.headers) builder.header(k, v)
            if (req.method.equals("POST", ignoreCase = true)) {
                val body = (req.body ?: ByteArray(0)).toRequestBody(
                    (req.contentType ?: "application/json").toMediaType(),
                )
                builder.post(body)
            } else {
                builder.get()
            }
            val timedClient = req.timeoutMs?.let { ms ->
                baseHttpClient.newBuilder()
                    .connectTimeout(ms, TimeUnit.MILLISECONDS)
                    .readTimeout(ms, TimeUnit.MILLISECONDS)
                    .writeTimeout(ms, TimeUnit.MILLISECONDS)
                    .callTimeout(ms, TimeUnit.MILLISECONDS)
                    .build()
            } ?: baseHttpClient
            val client = RelayPin.applyPin(timedClient, req.pin)
            client.executeCancellable(builder.build()) { resp ->
                val hdrs = LinkedHashMap<String, String>()
                for (name in resp.headers.names()) {
                    resp.headers[name]?.let { hdrs[name] = it }
                }
                AccountHttpResponse(
                    statusCode = resp.code,
                    body = resp.body?.bytes() ?: ByteArray(0),
                    headers = hdrs,
                )
            }
        }

        /** Measures regional RTT via two `GET /v1/ping` requests (warm-up then timed), honoring optional SPKI pin. */
        private suspend fun defaultPing(endpoint: RelayEndpoint): Int? {
            val client = RelayPin.applyPin(
                baseHttpClient.newBuilder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .callTimeout(5, TimeUnit.SECONDS)
                    .build(),
                endpoint.pin,
            )
            val request = Request.Builder().url(endpoint.origin + Relay.PING_PATH).get().build()
            suspend fun once(): Boolean = try {
                client.executeCancellable(request) { resp -> resp.code in 200..299 }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            }
            if (!once()) return null
            val startNs = System.nanoTime()
            if (!once()) return null
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            return kotlin.math.round(elapsedMs).toInt()
        }
    }
}
