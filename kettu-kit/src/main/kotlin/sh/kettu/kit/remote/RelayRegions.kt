package sh.kettu.kit.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import sh.kettu.kit.core.arr
import sh.kettu.kit.core.int
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.core.long
import sh.kettu.kit.core.obj
import sh.kettu.kit.core.primOrNull
import sh.kettu.kit.core.str
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Locale
import kotlin.math.ceil

/** 主中继返回或主机在通道转发的已签名中继区域列表信封。 */
@Serializable
data class SignedRegionList(
    /** 签名所用内置公钥 ID（如 `r1`、`r2`）。 */
    val key: String,
    /** UTF-8 JSON 负载的 base64url 编码文本。 */
    val payload: String,
    /** 对 `RelayRegions.CONTEXT + payload` 的 Ed25519 签名（base64url）。 */
    val signature: String,
) {
    /** 转为协议 JSON 对象。 */
    fun toJson(): JsonObject = jsonObj(
        "key" to key,
        "payload" to payload,
        "signature" to signature,
    )

    companion object {
        /** 仅校验三字段格式，不执行验签。 */
        fun fromJson(json: JsonElement?): SignedRegionList? {
            val key = json.str("key") ?: return null
            if (!RelayRegions.isKeyId(key)) return null
            val payload = json.str("payload") ?: return null
            if (payload.toByteArray(Charsets.UTF_8).size > RelayRegions.MAX_PAYLOAD) return null
            if (!Base64Url.isValidChars(payload)) return null
            val signature = json.str("signature") ?: return null
            if (!Base64Url.isValidChars(signature)) return null
            return SignedRegionList(key = key, payload = payload, signature = signature)
        }
    }
}

/** 已通过签名校验的一条中继区域节点。 */
data class ListedRegion(
    val id: String,
    val name: String,
    /** 可选的多语言显示名称映射（键为 BCP 47 语言标签，例如 `en`、`zh-CN`）。 */
    val names: Map<String, String> = emptyMap(),
    val origin: String,
    val pin: String? = null,
    val state: State = State.ACTIVE,
) {
    enum class State(val rawValue: String) {
        /** 正常可用，可参与选路与连接。 */
        ACTIVE("active"),

        /** 仅用于测速探测，不发起业务连接。 */
        PROBE("probe");

        companion object {
            fun fromRawValue(value: String?): State? =
                entries.firstOrNull { it.rawValue == value }
        }
    }

    /** 按指定语言标签返回最匹配的区域展示名，未命中时回退默认名称。 */
    fun localizedName(languageTag: String): String =
        RelayRegions.localizedName(fallback = name, names = names, languageTag = languageTag)

    val endpoint: RelayEndpoint
        get() = RelayEndpoint(origin = origin, pin = pin)
}

/** 已验证的区域列表（`serial` 单调递增，用于防回放）。 */
data class RegionList(
    val serial: Int,
    val regions: List<ListedRegion>,
) {
    fun regionById(id: String): ListedRegion? = regions.firstOrNull { it.id == id }
    fun regionByOrigin(origin: String): ListedRegion? = regions.firstOrNull { it.origin == origin }
}

/** Relay endpoint to dial or ping, with optional SPKI pin and token policy. */
data class RelayEndpoint(
    val origin: String,
    val pin: String? = null,
    val sendsToken: Boolean = true,
)

/** Host push notifying clients of its enabled own relay endpoint and host-side leg RTT. */
data class RelayOwnMessage(
    val own: OwnRelayEndpoint?,
    val hostRtt: Int?,
) {
    companion object {
        fun fromJson(json: JsonElement?, main: String = Relay.MAIN): RelayOwnMessage? {
            if (json.str("type") != "relay.own") return null
            val obj = json as? JsonObject ?: return null
            val entry = obj["own"] ?: return null
            if (entry is JsonNull) {
                return RelayOwnMessage(own = null, hostRtt = null)
            }
            val rawUrl = entry.str("url") ?: return null
            val origin = Relay.origin(rawUrl)?.takeIf { it == rawUrl } ?: return null
            if (!Relay.isOwn(origin, main)) return null
            val pin = entry.str("pin")?.takeIf { origin.startsWith("https:") && HostRelay.isPin(it) }
            val legElem = (entry as? JsonObject)?.get("rtt")
            val leg: Int? = if (legElem == null || legElem is JsonNull) {
                null
            } else {
                val prim = legElem.primOrNull() ?: return null
                if (prim.isString) return null
                val value = prim.intOrNull ?: return null
                if (value !in 0..RelayRegions.MAX_RTT) return null
                value
            }
            return RelayOwnMessage(own = OwnRelayEndpoint(url = origin, pin = pin), hostRtt = leg)
        }
    }
}

/** User-selected relay preference across automatic selection, official regions, and own relays. */
sealed class RelayPreference {
    data object Automatic : RelayPreference() {
        override val rawValue: String = "auto"
    }

    data class Official(val id: String) : RelayPreference() {
        override val rawValue: String = "official:$id"
    }

    data class Own(val origin: String) : RelayPreference() {
        override val rawValue: String = "own:$origin"
    }

    abstract val rawValue: String

    /**
     * Normalizes global relay preferences so Settings › Connection stays strictly official-only
     * (converting any legacy [Own] preference back to [Automatic]).
     */
    fun normalizeOfficialOnly(): RelayPreference = when (this) {
        is Own -> Automatic
        Automatic, is Official -> this
    }

    companion object {
        fun fromRawValue(rawValue: String?): RelayPreference {
            val raw = rawValue?.trim()?.takeIf { it.isNotEmpty() && it != "auto" } ?: return Automatic
            if (raw.startsWith("own:")) {
                val origin = Relay.origin(raw.removePrefix("own:"))
                if (origin != null) return Own(origin)
                return Automatic
            }
            if (raw.startsWith("official:")) {
                val id = raw.removePrefix("official:")
                if (id.isNotEmpty()) return Official(id)
                return Automatic
            }
            return Official(raw)
        }
    }
}

/** 主机已登录的区域节点及主机到该区域的单程/往返 RTT（毫秒，未知为 null）。 */
data class HostLegRegion(
    val region: ListedRegion,
    val hostRtt: Int?,
)

/** 通道内主机发来的 `relay.regions` 消息。 */
data class RelayRegionsMessage(
    val list: SignedRegionList,
    val regions: List<RegionEntry>,
) {
    data class RegionEntry(
        val id: String,
        val rtt: Int?,
    )

    companion object {
        fun fromJson(json: JsonElement?): RelayRegionsMessage? {
            if (json.str("type") != "relay.regions") return null
            val entries = (json as? JsonObject)?.get("regions") as? JsonArray ?: return null
            if (entries.size > Relay.MAX_REGIONS) return null
            val list = SignedRegionList.fromJson((json as? JsonObject)?.get("list")) ?: return null
            val parsed = ArrayList<RegionEntry>(entries.size)
            val seen = HashSet<String>()
            for (entry in entries) {
                val obj = entry as? JsonObject ?: return null
                val id = obj.str("id") ?: return null
                if (!RelayRegions.isRegionId(id)) return null
                val rttElem = obj["rtt"] ?: return null
                val leg: Int? = if (rttElem is JsonNull) {
                    null
                } else {
                    val prim = rttElem.primOrNull() ?: return null
                    if (prim.isString) return null
                    val value = prim.intOrNull ?: return null
                    if (value !in 0..RelayRegions.MAX_RTT) return null
                    value
                }
                if (seen.add(id)) {
                    parsed.add(RegionEntry(id = id, rtt = leg))
                }
            }
            return RelayRegionsMessage(list = list, regions = parsed)
        }
    }
}

/**
 * 签名中继区域列表验签、规则过滤、全路径 RTT 排序及分位数计算工具（对照 iOS `RelayRegions.swift`）。
 */
object RelayRegions {
    /** 区域列表签名域分离前缀。 */
    const val CONTEXT: String = "kettu-regions/1\n"

    /** 内置区域列表验签 Ed25519 公钥（base64url）：当前密钥与轮换备用密钥。 */
    val KEYS: Map<String, String> = mapOf(
        "r1" to "KzQciiotgrhYBuE9ORd809wCrytrmi_fp-zqZkpjS90",
        "r2" to "IhKnOcq-e_NDb-mUBQywPg89-eHA5YXBAjwo4M06kIA",
    )

    /** 加密通道内协商 `relay.regions` / `relay.prefer` 的特性标识。 */
    const val CHANNEL_FEATURE: String = "relay-regions"

    /** 单份列表最多接收的区域数量。 */
    const val MAX_LISTED: Int = 16

    /** 客户端向主机汇报的最快区域偏好上限。 */
    const val PREFERRED: Int = 2

    const val MAX_RTT: Int = 60_000
    const val MAX_PAYLOAD: Int = 16 * 1024
    const val MAX_NAME: Int = 64
    const val MAX_LOCALIZED_NAMES: Int = 16

    private val keyIdRegex = Regex("^[a-z0-9][a-z0-9-]{0,15}$")
    private val regionIdRegex = Regex("^[a-z0-9][a-z0-9-]{0,31}$")
    private val localeKeyRegex = Regex("^[a-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,2}$")
    private val countryRegex = Regex("^[A-Z]{2}$")
    private val ipv4Regex = Regex("^(25[0-5]|2[0-4]\\d|1?\\d?\\d)(\\.(25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}$")
    private val strictJson = Json { ignoreUnknownKeys = true; isLenient = false }

    fun isKeyId(text: String): Boolean = keyIdRegex.matches(text)
    fun isRegionId(text: String): Boolean = regionIdRegex.matches(text)
    fun isPin(text: String): Boolean = Base64Url.decode(text)?.size == 32

    /** 按当前界面语言标签从多语言名称映射中选择最匹配的区域展示名，未命中时回退 [fallback]。 */
    fun localizedName(
        fallback: String,
        names: Map<String, String>,
        languageTag: String,
    ): String {
        if (names.isEmpty()) return fallback
        val lookup = LinkedHashMap<String, String>(names.size)
        for ((locale, label) in names) {
            lookup[locale.lowercase(Locale.US)] = label
        }
        val normalized = languageTag.trim().replace('_', '-').lowercase(Locale.US)
        val candidates = ArrayList<String>()
        if (normalized.isNotEmpty()) {
            candidates.add(normalized)
            when {
                normalized == "zh-tw" || normalized == "zh-hk" || normalized == "zh-mo" ||
                    normalized.startsWith("zh-hant") -> {
                    candidates.addAll(listOf("zh-tw", "zh-hk", "zh-hant", "zh-cn", "zh-hans", "zh"))
                }
                normalized == "zh" || normalized.startsWith("zh-") -> {
                    candidates.addAll(listOf("zh-cn", "zh-hans", "zh"))
                }
                else -> {
                    val base = normalized.substringBefore('-')
                    if (base.isNotEmpty() && base != normalized) candidates.add(base)
                }
            }
        }
        for (candidate in candidates) {
            val matched = lookup[candidate]
            if (!matched.isNullOrEmpty()) return matched
        }
        return fallback
    }

    /**
     * 获取指定主中继可接受的验签公钥集合。
     * 官方主中继（`relay.kettu.sh`）绝不允许通过 [extra] 覆盖或追加密钥；开发环境中继可追加 `id=key` 对。
     */
    fun keys(main: String, extra: String?): Map<String, String> {
        val result = LinkedHashMap(KEYS)
        val mainHost = Relay.parseHttpOrigin(main)?.host ?: return result
        val officialHost = Relay.parseHttpOrigin(Relay.MAIN)?.host
        if (mainHost.removeSuffix(".") == officialHost) return result
        for (pair in (extra ?: "").split(',')) {
            val parts = pair.trim().split('=')
            if (parts.size != 2) continue
            val id = parts[0]
            val key = parts[1]
            if (!isKeyId(id) || Base64Url.decode(key)?.size != 32) continue
            result[id] = key
        }
        return result
    }

    /** 校验签名区域列表信封并解析其内容；密钥未知、验签失败或结构非法均返回 null。 */
    fun verify(
        signed: SignedRegionList,
        main: String,
        keys: Map<String, String> = KEYS,
    ): RegionList? {
        val publicKey = keys[signed.key]?.let { Base64Url.decode(it) } ?: return null
        val signature = Base64Url.decode(signed.signature) ?: return null
        val payloadBytes = Base64Url.decode(signed.payload) ?: return null
        val signedMessage = (CONTEXT + signed.payload).toByteArray(Charsets.UTF_8)
        if (!CryptoPrimitives.ed25519Verify(publicKey, signedMessage, signature)) return null

        val payloadText = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(payloadBytes))
                .toString()
        } catch (_: CharacterCodingException) {
            return null
        }
        val json = try {
            strictJson.parseToJsonElement(payloadText)
        } catch (_: Exception) {
            return null
        }
        return parseList(json, main)
    }

    /** 解析已验签负载中的区域列表，丢弃单条非法区域但保留合法区域。 */
    internal fun parseList(json: JsonElement, main: String): RegionList? {
        if (json.int("v") != 1) return null
        val serialLong = nonNegativeLong((json as? JsonObject)?.get("serial")) ?: return null
        if (serialLong > Int.MAX_VALUE) return null
        nonNegativeLong((json as? JsonObject)?.get("issuedAt")) ?: return null
        val entries = json.arr("regions") ?: return null
        val kept = ArrayList<ListedRegion>()
        for (entry in entries.take(MAX_LISTED)) {
            val region = parseRegion(entry, main) ?: continue
            if (kept.any { it.id == region.id || it.origin == region.origin }) continue
            kept.add(region)
        }
        return RegionList(serial = serialLong.toInt(), regions = kept)
    }

    private fun parseRegion(json: JsonElement, main: String): ListedRegion? {
        val obj = json as? JsonObject ?: return null
        val id = obj.str("id") ?: return null
        if (!isRegionId(id)) return null
        val name = obj.str("name") ?: return null
        if (name.length !in 1..MAX_NAME) return null
        if (hasControlChar(name)) return null

        val localizedNames = LinkedHashMap<String, String>()
        val namesElem = obj["names"]
        if (namesElem != null && namesElem !is JsonNull) {
            val namesObj = namesElem as? JsonObject ?: return null
            if (namesObj.size > MAX_LOCALIZED_NAMES) return null
            for ((locale, value) in namesObj) {
                if (!localeKeyRegex.matches(locale)) return null
                val label = value.primOrNull()?.takeIf { it.isString }?.content ?: return null
                if (label.length !in 1..MAX_NAME || hasControlChar(label)) return null
                localizedNames[locale] = label
            }
        }

        val state = ListedRegion.State.fromRawValue(obj.str("state")) ?: return null
        val url = obj.str("url") ?: return null

        val countryElem = obj["country"]
        if (countryElem != null && countryElem !is JsonNull) {
            val country = countryElem.primOrNull()?.takeIf { it.isString }?.content ?: return null
            if (!countryRegex.matches(country)) return null
        }

        var pin: String? = null
        val pinElem = obj["pin"]
        if (pinElem != null && pinElem !is JsonNull) {
            val pinText = pinElem.primOrNull()?.takeIf { it.isString }?.content ?: return null
            if (!isPin(pinText)) return null
            pin = pinText
        }

        val origin = validateOrigin(url, pin, main) ?: return null
        return ListedRegion(
            id = id,
            name = name,
            names = localizedNames,
            origin = origin,
            pin = pin,
            state = state,
        )
    }

    /**
     * 校验区域源地址规则：
     * - 有 pin 时：必须为 `https`、裸 IPv4 或方括号 IPv6、且显式指定非默认端口；
     * - 无 pin 时：必须属于主中继信任域（[Relay.isTrusted]）。
     */
    fun validateOrigin(url: String, pin: String?, main: String): String? {
        val origin = Relay.origin(url) ?: return null
        if (pin == null) {
            return if (Relay.isTrusted(origin, main)) origin else null
        }
        val parsed = Relay.parseHttpOrigin(origin) ?: return null
        if (parsed.scheme != "https" || parsed.explicitPort == null) return null
        if (!isIpHost(parsed.host)) return null
        return origin
    }

    /**
     * Normalizes a relay URL or host:port into its canonical http/https origin for lookup and comparison.
     * Accepts `https://`, `http://`, `wss://`, `ws://`, trailing slashes, uppercase hostnames,
     * default ports (`:443` / `:80`), and bare `host:port` or domain/IP strings.
     * Returns null for plain region IDs (such as `"main"`, `"sh-1"`, `"node-..."`) or invalid inputs.
     */
    fun normalizeOrigin(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        val candidate = when {
            trimmed.startsWith("wss://", ignoreCase = true) -> "https://" + trimmed.substring(6)
            trimmed.startsWith("ws://", ignoreCase = true) -> "http://" + trimmed.substring(5)
            trimmed.contains("://") -> trimmed
            trimmed.contains('@') -> return null
            trimmed.contains(':') || trimmed.contains('.') -> "https://$trimmed"
            else -> return null
        }
        return Relay.origin(candidate)
    }

    /** 判断主机名是否为 IPv4 地址或方括号包裹的 IPv6 地址。 */
    fun isIpHost(host: String): Boolean =
        ipv4Regex.matches(host) || (host.startsWith('[') && host.endsWith(']'))

    /**
     * 按完整端到端 RTT（设备段 + 主机段）升序排列主机区域；
     * 任一段 RTT 未知的排在已知之后，并保持主机原始顺序。
     */
    fun rank(regions: List<HostLegRegion>, deviceRtt: (ListedRegion) -> Int?): List<ListedRegion> {
        data class Item(val region: ListedRegion, val totalRtt: Int?, val order: Int)
        return regions.mapIndexed { order, leg ->
            val device = deviceRtt(leg.region)
            val total = if (device != null && leg.hostRtt != null) device + leg.hostRtt else null
            Item(leg.region, total, order)
        }.sortedWith { a, b ->
            when {
                a.totalRtt != null && b.totalRtt != null && a.totalRtt != b.totalRtt -> a.totalRtt.compareTo(b.totalRtt)
                a.totalRtt == null && b.totalRtt != null -> 1
                a.totalRtt != null && b.totalRtt == null -> -1
                else -> a.order.compareTo(b.order)
            }
        }.map { it.region }
    }

    /** 选取本设备测速最快的若干个 `active` 区域 ID（最多 [PREFERRED] 个）。 */
    fun fastest(list: RegionList, deviceRtt: (ListedRegion) -> Int?): List<String> {
        data class Timed(val id: String, val rtt: Int, val order: Int)
        return list.regions
            .filter { it.state == ListedRegion.State.ACTIVE }
            .mapIndexedNotNull { order, region ->
                deviceRtt(region)?.let { Timed(region.id, it, order) }
            }
            .sortedWith(compareBy<Timed> { it.rtt }.thenBy { it.order })
            .take(PREFERRED)
            .map { it.id }
    }

    /** 构造发送给主机的 `relay.prefer` 消息。 */
    fun preferMessage(regions: List<String>, list: SignedRegionList): JsonObject = jsonObj(
        "type" to "relay.prefer",
        "regions" to JsonArray(regions.map { JsonPrimitive(it) }),
        "list" to list.toJson(),
    )

    /** 使用最近秩法计算样本的中位数（p50）与 90 分位（p90）；空列表返回 null。 */
    fun percentiles(samples: List<Int>): Pair<Int, Int>? {
        if (samples.isEmpty()) return null
        val sorted = samples.sorted()
        fun rank(p: Double): Int {
            val idx = maxOf(0, ceil(p * sorted.size).toInt() - 1)
            return sorted[idx]
        }
        return rank(0.5) to rank(0.9)
    }

    private fun nonNegativeLong(element: JsonElement?): Long? {
        val prim = element.primOrNull() ?: return null
        if (prim.isString) return null
        val value = prim.longOrNull ?: return null
        return if (value >= 0L) value else null
    }

    private fun hasControlChar(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp < 0x20 || cp in 0x7f..0x9f) return true
        }
        return false
    }
}
