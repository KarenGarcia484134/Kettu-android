package sh.kettu.android.ui.usage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.UsageLimitView
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuSegmentedControl
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.android.ui.common.UsageLimitViewToggle
import sh.kettu.kit.client.readQuosparr
import sh.kettu.kit.model.QuosparrCostReport
import sh.kettu.kit.model.QuosparrCostRow
import sh.kettu.kit.model.QuosparrProvider
import sh.kettu.kit.model.QuosparrQuotaWindow
import sh.kettu.kit.model.QuosparrReadResult
import sh.kettu.kit.model.QuosparrResetToday
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

private enum class QuosparrCostTab { MODELS, CLIENTS, DAYS }
private enum class QuosparrTone { OK, WARN, BAD }

private const val QUOSPARR_AUTO_POLL_MS = 30_000L
private val PROVIDER_ORDER = listOf("gemini", "codex", "grok", "claude")

private fun trU(isZh: Boolean, en: String, zh: String): String = if (isZh) zh else en

private fun providerDisplayName(id: String): String = when (id) {
    "gemini" -> "Antigravity"
    "codex" -> "Codex"
    "grok" -> "Grok"
    "claude" -> "Claude"
    else -> id.replaceFirstChar { it.uppercase(Locale.ROOT) }
}

private fun providerAgentId(id: String): String? = when (id) {
    "gemini" -> "antigravity"
    "codex" -> "codex"
    "grok" -> "grok"
    "claude" -> "claude-code"
    else -> null
}

private fun toneForRemaining(remainingPercent: Int): QuosparrTone = when {
    remainingPercent <= 15 -> QuosparrTone.BAD
    remainingPercent <= 35 -> QuosparrTone.WARN
    else -> QuosparrTone.OK
}

@Composable
private fun toneColor(tone: QuosparrTone): Color {
    val colors = Palette.colors
    return when (tone) {
        QuosparrTone.OK -> colors.limitOk
        QuosparrTone.WARN -> colors.planWarnText
        QuosparrTone.BAD -> colors.planBadText
    }
}

@Composable
private fun toneBarColor(tone: QuosparrTone): Color {
    val colors = Palette.colors
    return when (tone) {
        QuosparrTone.OK -> colors.limitOk
        QuosparrTone.WARN -> colors.limitWarn
        QuosparrTone.BAD -> colors.limitBad
    }
}

/** 按与套餐限额一致的规则先对已用百分比取整，再派生剩余百分比，避免 99.5%/0.5% 边界不一致。 */
private fun normalizedQuota(remainingPercent: Double): Pair<Int, Int> {
    val used = (100.0 - remainingPercent).roundToInt().coerceIn(0, 100)
    return used to (100 - used)
}

private fun lowestRemaining(provider: QuosparrProvider): Pair<Int, String>? {
    if (provider.availability != "available") return null
    var best: Pair<Int, String>? = null
    for (q in provider.quota) {
        if (!q.valueText.isNullOrBlank() || !q.remainingPercent.isFinite()) continue
        val (_, remaining) = normalizedQuota(q.remainingPercent)
        if (best == null || remaining < best.first) {
            best = remaining to q.title
        }
    }
    return best
}

private fun balanceDisplay(provider: QuosparrProvider): String? {
    if (!provider.balanceText.isNullOrBlank()) return provider.balanceText
    val usd = provider.balanceUSD
    if (usd != null && usd.isFinite() && usd > 0.0) return formatQuosparrUsd(usd)
    return null
}

private fun formatQuosparrUsd(value: Double?, partial: Boolean = false): String {
    if (value == null || !value.isFinite()) return "—"
    val prefix = if (partial) "~$" else "$"
    return String.format(Locale.US, "%s%.2f", prefix, value)
}

private fun formatQuosparrTokens(tokens: Long): String = when {
    tokens >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", tokens / 1e9)
    tokens >= 1_000_000L -> String.format(Locale.US, "%.1fM", tokens / 1e6)
    tokens >= 1_000L -> String.format(Locale.US, "%.1fK", tokens / 1e3)
    else -> tokens.toString()
}

private fun parseIsoMs(iso: String?): Long? {
    if (iso.isNullOrBlank()) return null
    return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
}

private fun formatRelativeIso(iso: String?, nowMs: Long, isZh: Boolean): String {
    val ts = parseIsoMs(iso) ?: return ""
    val diff = max(0L, nowMs - ts)
    return when {
        diff < 60_000L -> if (isZh) "刚刚" else "just now"
        diff < 3_600_000L -> {
            val mins = diff / 60_000L
            if (isZh) "$mins 分钟前" else "${mins}m ago"
        }
        else -> {
            val hours = diff / 3_600_000L
            if (isZh) "$hours 小时前" else "${hours}h ago"
        }
    }
}

private fun formatDurationMs(ms: Long, isZh: Boolean): String {
    val mins = max(1L, ceil(ms / 60_000.0).toLong())
    val hours = mins / 60L
    val remMins = mins % 60L
    return when {
        hours >= 24L -> {
            val days = hours / 24L
            val remHours = hours % 24L
            if (isZh) {
                if (remHours > 0) "${days}天 ${remHours}小时" else "${days}天"
            } else {
                "${days}d ${remHours}h"
            }
        }
        hours > 0L -> {
            if (isZh) {
                if (remMins > 0) "${hours}小时 ${remMins}分" else "${hours}小时"
            } else {
                if (remMins > 0) "${hours}h${remMins}m" else "${hours}h"
            }
        }
        else -> if (isZh) "${mins}分钟" else "${mins}m"
    }
}

private val SHORT_TIME_FMT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US).withZone(ZoneId.systemDefault())

private fun formatShortTime(iso: String?): String {
    val ts = parseIsoMs(iso) ?: return "—"
    return SHORT_TIME_FMT.format(Instant.ofEpochMilli(ts))
}

private fun availabilityLabel(availability: String, isZh: Boolean): String = when (availability) {
    "available" -> if (isZh) "可用" else "Available"
    "notLoggedIn" -> if (isZh) "未登录" else "Signed out"
    "cliUnavailable" -> if (isZh) "CLI 不可用" else "CLI unavailable"
    else -> if (isZh) "不可用" else "Unavailable"
}

private fun resetStateLabel(state: String, isZh: Boolean): String = when (state) {
    "yes" -> if (isZh) "今日有重置" else "Reset today"
    "no" -> if (isZh) "今日无重置" else "No reset today"
    else -> if (isZh) "状态未知" else "Unknown"
}

private fun orderedProviders(providers: List<QuosparrProvider>): List<QuosparrProvider> =
    providers.sortedWith(
        compareBy<QuosparrProvider> { if (it.availability == "available") 0 else 1 }
            .thenBy { PROVIDER_ORDER.indexOf(it.provider).let { idx -> if (idx < 0) 99 else idx } },
    )

private fun displayQuotaPercent(remaining: Int, showUsed: Boolean): Int {
    val clamped = remaining.coerceIn(0, 100)
    return if (showUsed) 100 - clamped else clamped
}

/**
 * Embedded Quosparr real-time quota and API-equivalent cost dashboard inside the Android Usage tab.
 * Reads directly from the host's `quosparr.read` RPC and supports manual refresh matching Quosparr.
 */
@Composable
internal fun QuosparrTabContent(
    app: AppModel,
    targetHosts: List<HostModel>,
    isZh: Boolean,
    nowMs: Long,
    refreshSignal: Int,
    limitView: UsageLimitView,
    onSelectLimitView: (UsageLimitView) -> Unit,
) {
    val showUsed = limitView == UsageLimitView.Used
    val colors = Palette.colors
    val scope = rememberCoroutineScope()

    val onlineHosts = remember(targetHosts) { targetHosts.filter { it.isOnline } }
    var pickedHostId by remember(targetHosts.map { it.id }) {
        mutableStateOf(onlineHosts.firstOrNull()?.id ?: targetHosts.firstOrNull()?.id)
    }
    val activeHost = remember(targetHosts, pickedHostId) {
        targetHosts.firstOrNull { it.id == pickedHostId }
            ?: targetHosts.firstOrNull { it.isOnline }
            ?: targetHosts.firstOrNull()
    }
    val hostOnline = activeHost?.isOnline == true

    var result by remember(activeHost?.id) { mutableStateOf<QuosparrReadResult?>(null) }
    var loading by remember(activeHost?.id) { mutableStateOf(true) }
    var refreshing by remember(activeHost?.id) { mutableStateOf(false) }
    var errorText by remember(activeHost?.id) { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("all") }
    var costTab by remember { mutableStateOf(QuosparrCostTab.MODELS) }

    var reqSeq by remember(activeHost?.id) { mutableIntStateOf(0) }
    var manualSeq by remember(activeHost?.id) { mutableIntStateOf(0) }
    var manualInFlight by remember(activeHost?.id) { mutableStateOf(false) }

    val refreshableProviders = remember { setOf("codex", "gemini", "grok", "claude") }

    suspend fun runFetch(host: HostModel, refresh: Boolean, silent: Boolean) {
        if (!host.isOnline || manualInFlight) return
        val hostIdSnapshot = host.id
        val seq = ++reqSeq
        val mSeq = if (refresh) ++manualSeq else 0
        if (refresh) {
            manualInFlight = true
            refreshing = true
        } else if (!silent && result == null) {
            loading = true
        }
        val providerParam = if (refresh && filter in refreshableProviders) filter else null
        try {
            val data = host.client.readQuosparr(refresh = refresh, provider = providerParam)
            if (activeHost?.id != hostIdSnapshot || seq != reqSeq) return
            result = data
            errorText = null
            if (refresh) {
                app.showToast(
                    if (data.refreshed) {
                        trU(isZh, "Quosparr quota refreshed", "Quosparr 配额已刷新")
                    } else {
                        trU(isZh, "Loaded latest local snapshot", "已读取最新本地快照")
                    },
                )
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (err: Throwable) {
            if (activeHost?.id != hostIdSnapshot || seq != reqSeq) return
            val msg = err.message ?: trU(isZh, "Could not read Quosparr data", "无法读取 Quosparr 数据")
            errorText = msg
            if (refresh) app.showToast(msg)
        } finally {
            if (activeHost?.id == hostIdSnapshot) {
                if (seq == reqSeq) loading = false
                if (refresh && mSeq == manualSeq) {
                    manualInFlight = false
                    refreshing = false
                }
            }
        }
    }

    fun triggerManualRefresh() {
        val host = activeHost ?: return
        if (!host.isOnline || manualInFlight) return
        scope.launch { runFetch(host = host, refresh = true, silent = false) }
    }

    // Sequential host-scoped polling: cancels immediately on host switch/offline and never overlaps.
    LaunchedEffect(activeHost?.id, hostOnline) {
        val host = activeHost
        if (host == null || !hostOnline) {
            loading = false
            return@LaunchedEffect
        }
        runFetch(host = host, refresh = false, silent = false)
        while (true) {
            delay(QUOSPARR_AUTO_POLL_MS)
            if (!manualInFlight) {
                runFetch(host = host, refresh = false, silent = true)
            }
        }
    }

    // Respond to top bar refresh icon taps.
    var lastHandledSignal by remember(activeHost?.id) { mutableIntStateOf(refreshSignal) }
    LaunchedEffect(refreshSignal) {
        if (refreshSignal != lastHandledSignal) {
            lastHandledSignal = refreshSignal
            triggerManualRefresh()
        }
    }

    val snapshot = result?.snapshot
    val cost = result?.cost
    val stale = result?.stale == true
    val providers = remember(snapshot?.providers) { orderedProviders(snapshot?.providers.orEmpty()) }
    val shownProviders = remember(providers, filter) {
        if (filter == "all") providers else providers.filter { it.provider == filter }
    }
    val resetToday = snapshot?.resetToday

    val activeCount = remember(providers) { providers.count { it.availability == "available" } }
    val lowestSummary = remember(providers) {
        var best: Pair<Int, String>? = null
        for (p in providers) {
            val low = lowestRemaining(p) ?: continue
            if (best == null || low.first < best.first) {
                best = low.first to "${providerDisplayName(p.provider)} · ${low.second}"
            }
        }
        best
    }
    val totalCredits = remember(providers) {
        var avail = 0
        var expiring = 0
        for (p in providers) {
            val rc = p.resetCredits ?: continue
            avail += rc.availableCount
            expiring += rc.expiringCount
        }
        avail to expiring
    }
    val summaryCost = remember(shownProviders, cost) {
        var sum = 0.0
        var hasAny = false
        var partial = false
        val names = mutableListOf<String>()
        for (p in shownProviders) {
            val usd = p.apiEquivalentCostUSD
            val fallbackUsd = if (p.provider == "codex") cost?.estimatedUSD else null
            if (usd != null && usd.isFinite()) {
                sum += usd
                hasAny = true
                if (p.apiEquivalentCostPartial) partial = true
                names += providerDisplayName(p.provider)
            } else if (fallbackUsd != null && fallbackUsd.isFinite()) {
                sum += fallbackUsd
                hasAny = true
                if (cost?.confidence == "partiallyPriced" || (cost?.unpricedTokens ?: 0L) > 0L) {
                    partial = true
                }
                names += providerDisplayName(p.provider)
            }
        }
        if (hasAny) Triple(sum, partial, names) else null
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Host selector when multiple paired computers exist.
        if (targetHosts.size > 1) {
            item(key = "q_hosts") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    targetHosts.forEach { host ->
                        val chosen = host.id == activeHost?.id
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (chosen) colors.controlTint else colors.card)
                                .border(
                                    width = if (chosen) 1.dp else 0.5.dp,
                                    color = if (chosen) colors.control else colors.line,
                                    shape = RoundedCornerShape(999.dp),
                                )
                                .clickable { pickedHostId = host.id }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (host.isOnline) colors.online else colors.disabled),
                            )
                            Text(
                                text = host.state.value.name.ifBlank { host.knownHost.name },
                                style = KettuType.buttonSmall,
                                color = if (chosen) colors.control else colors.ink,
                            )
                        }
                    }
                }
            }
        }

        // Top status bar: freshness stamp + manual Quosparr refresh button.
        item(key = "q_toolbar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (snapshot != null) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (stale) colors.limitWarn else colors.limitOk),
                    )
                    val rel = formatRelativeIso(snapshot.generatedAt, nowMs, isZh)
                    Text(
                        text = if (stale) {
                            trU(isZh, "Snapshot stale (>1h)", "快照已过期（超过 1 小时）")
                        } else {
                            trU(isZh, "Updated $rel", "更新于 $rel")
                        },
                        style = KettuType.facts,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                UsageLimitViewToggle(
                    selected = limitView,
                    isZh = isZh,
                    onSelect = onSelectLimitView,
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.card)
                        .border(0.5.dp, colors.line, RoundedCornerShape(999.dp))
                        .clickable(enabled = hostOnline && !refreshing) { triggerManualRefresh() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.8.dp,
                            color = colors.control,
                        )
                    } else {
                        KettuIconView(KettuIcon.Refresh, size = 14.dp, tint = colors.ink2)
                    }
                    Text(
                        text = if (refreshing) {
                            trU(isZh, "Refreshing…", "刷新中…")
                        } else {
                            trU(isZh, "Refresh", "刷新")
                        },
                        style = KettuType.buttonSmall,
                        color = colors.ink,
                    )
                }
            }
        }

        // Provider filter pills.
        if (providers.isNotEmpty()) {
            item(key = "q_pills") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ProviderPill(
                        label = trU(isZh, "All", "全部"),
                        agentId = null,
                        badge = null,
                        badgeTone = null,
                        selected = filter == "all",
                        onClick = { filter = "all" },
                    )
                    providers.forEach { p ->
                        val low = lowestRemaining(p)
                        val bal = balanceDisplay(p)
                        ProviderPill(
                            label = providerDisplayName(p.provider),
                            agentId = providerAgentId(p.provider),
                            badge = bal ?: low?.let { "${displayQuotaPercent(it.first, showUsed)}%" },
                            badgeTone = if (bal == null && low != null) toneForRemaining(low.first) else null,
                            selected = filter == p.provider,
                            onClick = { filter = p.provider },
                        )
                    }
                }
            }
        }

        // Error banner.
        if (!errorText.isNullOrBlank()) {
            item(key = "q_error") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.dangerTint)
                        .border(0.5.dp, colors.dangerBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KettuIconView(KettuIcon.AlertCircle, size = 16.dp, tint = colors.dangerStrong)
                    Text(
                        text = errorText!!,
                        style = KettuType.facts,
                        color = colors.dangerStrong,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Loading / offline / empty states.
        when {
            !hostOnline -> {
                item(key = "q_offline") {
                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = trU(isZh, "Computer is offline", "电脑当前离线"),
                                style = KettuType.rowTitle,
                                color = colors.ink,
                            )
                            Text(
                                text = trU(
                                    isZh,
                                    "Connect your Mac running Quosparr to inspect live quota.",
                                    "请确保运行 Quosparr 的 Mac 在线以读取实时配额。",
                                ),
                                style = KettuType.facts,
                                color = colors.ink3,
                            )
                        }
                    }
                }
            }
            loading && result == null -> {
                item(key = "q_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp,
                            color = colors.control,
                        )
                    }
                }
            }
            snapshot == null && cost == null -> {
                item(key = "q_empty") {
                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = trU(isZh, "No Quosparr data found", "未读取到 Quosparr 数据"),
                                style = KettuType.rowTitle,
                                color = colors.ink,
                            )
                            Text(
                                text = trU(
                                    isZh,
                                    "Ensure your Mac runs the customized Kettu host and Quosparr (~/.quosparr/).",
                                    "请确认 Mac 已运行二开版 Kettu 及 Quosparr（会在 ~/.quosparr/ 写入实时快照）。",
                                ),
                                style = KettuType.facts,
                                color = colors.ink3,
                            )
                            KettuButton(
                                text = trU(isZh, "Retry", "重试"),
                                icon = KettuIcon.Refresh,
                                style = KettuButtonStyle.Subtle,
                                compact = true,
                                enabled = hostOnline && !refreshing,
                                onClick = { triggerManualRefresh() },
                            )
                        }
                    }
                }
            }
            else -> {
                // 2x2 Summary KPI cards.
                if (snapshot != null) {
                    item(key = "q_kpis") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                KpiTile(
                                    label = trU(isZh, "Active providers", "可用服务商"),
                                    value = "$activeCount / ${providers.size}",
                                    sub = providers
                                        .filter { it.availability == "available" }
                                        .joinToString(" · ") { providerDisplayName(it.provider) }
                                        .ifBlank { "—" },
                                    valueColor = colors.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                KpiTile(
                                    label = if (showUsed) {
                                        trU(isZh, "Highest used", "最高已用额度")
                                    } else {
                                        trU(isZh, "Lowest remaining", "最低剩余额度")
                                    },
                                    value = lowestSummary?.let { "${displayQuotaPercent(it.first, showUsed)}%" } ?: "—",
                                    sub = lowestSummary?.second ?: trU(isZh, "No windows", "暂无窗口"),
                                    valueColor = lowestSummary?.let { toneColor(toneForRemaining(it.first)) } ?: colors.ink,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val costVal = when {
                                    summaryCost != null -> formatQuosparrUsd(summaryCost.first, summaryCost.second)
                                    filter == "codex" && cost != null -> formatQuosparrUsd(
                                        cost.estimatedUSD,
                                        cost.confidence == "partiallyPriced" || (cost.unpricedTokens ?: 0L) > 0L,
                                    )
                                    else -> "—"
                                }
                                val costSub = when {
                                    filter == "codex" && cost != null -> {
                                        val turnsWord = if (isZh) "轮次" else "turns"
                                        "${formatQuosparrTokens(cost.totals.totalTokens)} · ${cost.totals.turns} $turnsWord"
                                    }
                                    summaryCost != null && summaryCost.third.isNotEmpty() ->
                                        summaryCost.third.joinToString(" + ")
                                    else -> trU(isZh, "API-equiv. cost", "API 等价成本")
                                }
                                KpiTile(
                                    label = trU(isZh, "API-equiv. cost", "API 等价成本"),
                                    value = costVal,
                                    sub = costSub,
                                    valueColor = colors.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                val resetSub = when {
                                    resetToday != null -> resetStateLabel(resetToday.state, isZh)
                                    totalCredits.second > 0 -> trU(
                                        isZh,
                                        "${totalCredits.second} expiring",
                                        "${totalCredits.second} 即将到期",
                                    )
                                    else -> "—"
                                }
                                KpiTile(
                                    label = trU(isZh, "Reset credits", "重置点数"),
                                    value = totalCredits.first.toString(),
                                    sub = resetSub,
                                    valueColor = colors.ink,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                // Provider cards.
                items(shownProviders, key = { "q_provider_${it.provider}" }) { provider ->
                    QuosparrProviderCard(
                        provider = provider,
                        nowMs = nowMs,
                        isZh = isZh,
                        showUsed = showUsed,
                    )
                }

                // API-equivalent cost breakdown card (Codex local sessions).
                if (cost != null && (filter == "all" || filter == "codex")) {
                    item(key = "q_cost") {
                        QuosparrCostCard(
                            cost = cost,
                            tab = costTab,
                            onSelectTab = { costTab = it },
                            isZh = isZh,
                        )
                    }
                }

                // Codex Reset Today timeline.
                if (resetToday != null && (filter == "all" || filter == "codex")) {
                    item(key = "q_reset_today") {
                        QuosparrResetTodayCard(resetToday = resetToday, isZh = isZh)
                    }
                }
            }
        }

        item(key = "q_bottom_spacer") {
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun ProviderPill(
    label: String,
    agentId: String?,
    badge: String?,
    badgeTone: QuosparrTone?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) colors.selected else colors.card)
            .border(
                width = if (selected) 1.dp else 0.5.dp,
                color = if (selected) colors.lineStrong else colors.line,
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (agentId != null) {
            AgentMark(agentId = agentId, size = 14.dp)
        }
        Text(
            text = label,
            style = KettuType.buttonSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) colors.ink else colors.ink2,
        )
        if (!badge.isNullOrBlank()) {
            Text(
                text = badge,
                style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                color = badgeTone?.let { toneColor(it) } ?: colors.ink3,
            )
        }
    }
}

@Composable
private fun KpiTile(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    KettuCard(modifier = modifier, padding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)) {
        Text(
            text = label,
            style = KettuType.tag,
            color = colors.ink3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = KettuType.navTitle.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = sub,
            style = KettuType.tag,
            color = colors.ink2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuosparrProviderCard(
    provider: QuosparrProvider,
    nowMs: Long,
    isZh: Boolean,
    showUsed: Boolean,
) {
    val colors = Palette.colors
    val agentId = providerAgentId(provider.provider)
    val bal = balanceDisplay(provider)
    val costText = provider.apiEquivalentCostUSD?.takeIf { it.isFinite() }?.let {
        formatQuosparrUsd(it, provider.apiEquivalentCostPartial)
    }
    val standard = remember(provider.quota) { provider.quota.filter { it.source != "modelSpecific" } }
    val modelSpecific = remember(provider.quota) { provider.quota.filter { it.source == "modelSpecific" } }
    val recentDays = remember(provider.dailyTokens) {
        provider.dailyTokens.sortedBy { it.date }.takeLast(14)
    }
    val maxDayTokens = remember(recentDays) { max(1L, recentDays.maxOfOrNull { it.tokens } ?: 1L) }
    var pickedDayIndex by remember(provider.provider, recentDays.size) { mutableStateOf<Int?>(null) }
    val activeDay = pickedDayIndex?.let { recentDays.getOrNull(it) } ?: recentDays.lastOrNull()

    KettuCard(modifier = Modifier.fillMaxWidth()) {
        // Card header: mark + name + plan/status badge + hero cost/balance.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (agentId != null) {
                AgentMark(agentId = agentId, size = 22.dp)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = providerDisplayName(provider.provider),
                        style = KettuType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink,
                    )
                    if (!provider.plan.isNullOrBlank()) {
                        KettuTag(
                            text = provider.plan!!,
                            color = colors.ink2,
                            background = colors.subtle,
                        )
                    }
                    if (provider.availability != "available") {
                        KettuTag(
                            text = availabilityLabel(provider.availability, isZh),
                            color = colors.ink3,
                            background = colors.subtle,
                        )
                    }
                }
                val rel = formatRelativeIso(provider.updatedAt, nowMs, isZh)
                if (rel.isNotBlank()) {
                    Text(
                        text = trU(isZh, "Updated $rel", "更新于 $rel"),
                        style = KettuType.tag,
                        color = colors.ink3,
                    )
                }
            }
            val heroVal = bal ?: costText
            if (heroVal != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = heroVal,
                        style = KettuType.rowTitle.copy(fontWeight = FontWeight.Bold),
                        color = colors.ink,
                    )
                    Text(
                        text = if (bal != null) {
                            trU(isZh, "Balance", "账户余额")
                        } else {
                            trU(isZh, "API cost", "API 等价")
                        },
                        style = KettuType.tag,
                        color = colors.ink3,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Quota bars.
        if (provider.quota.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                standard.forEach { q ->
                    QuosparrQuotaBar(window = q, nowMs = nowMs, isZh = isZh, showUsed = showUsed)
                }
                if (standard.isNotEmpty() && modelSpecific.isNotEmpty()) {
                    HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                }
                modelSpecific.forEach { q ->
                    QuosparrQuotaBar(window = q, nowMs = nowMs, isZh = isZh, showUsed = showUsed)
                }
            }
        } else {
            Text(
                text = if (provider.availability == "available") {
                    trU(isZh, "No quota windows", "暂无配额窗口")
                } else {
                    availabilityLabel(provider.availability, isZh)
                },
                style = KettuType.facts,
                color = colors.ink3,
            )
        }

        // Footer: reset credits + 14-day daily token sparkline.
        val credits = provider.resetCredits
        if ((credits != null && credits.availableCount > 0) || recentDays.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
            Spacer(Modifier.height(10.dp))

            if (credits != null && credits.availableCount > 0) {
                val creditText = if (credits.expiringCount > 0) {
                    trU(
                        isZh,
                        "${credits.availableCount} reset credits (${credits.expiringCount} expiring)",
                        "重置点 ${credits.availableCount}（${credits.expiringCount} 即将到期）",
                    )
                } else {
                    trU(isZh, "${credits.availableCount} reset credits", "重置点 ${credits.availableCount}")
                }
                Text(text = creditText, style = KettuType.facts, color = colors.ink2)
                if (recentDays.isNotEmpty()) Spacer(Modifier.height(8.dp))
            }

            if (recentDays.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = trU(isZh, "Last ${recentDays.size}d tokens", "近 ${recentDays.size} 天 Token"),
                        style = KettuType.tag,
                        color = colors.ink3,
                    )
                    if (activeDay != null) {
                        Text(
                            text = "${activeDay.date} · ${formatQuosparrTokens(activeDay.tokens)}",
                            style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                            color = colors.ink2,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    recentDays.forEachIndexed { idx, day ->
                        val frac = (day.tokens.toFloat() / maxDayTokens.toFloat()).coerceIn(0.08f, 1f)
                        val picked = pickedDayIndex == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(frac)
                                .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                .background(if (picked) colors.control else colors.chart.copy(alpha = 0.72f))
                                .clickable { pickedDayIndex = idx },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuosparrQuotaBar(
    window: QuosparrQuotaWindow,
    nowMs: Long,
    isZh: Boolean,
    showUsed: Boolean,
) {
    val colors = Palette.colors
    val isRelay = !window.valueText.isNullOrBlank()
    val (used, remaining) = normalizedQuota(window.remainingPercent)
    val shown = if (showUsed) used else remaining
    val tone = if (isRelay) QuosparrTone.OK else toneForRemaining(remaining)
    val resetMs = parseIsoMs(window.resetsAt)
    val resetText = when {
        resetMs == null -> ""
        resetMs <= nowMs -> trU(isZh, "Reset elapsed", "已到重置时间")
        else -> {
            val dur = formatDurationMs(resetMs - nowMs, isZh)
            if (isZh) "${dur}后重置" else "Resets in $dur"
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = window.title,
                style = KettuType.facts.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (resetText.isNotEmpty()) {
                Text(
                    text = resetText,
                    style = KettuType.tag,
                    color = colors.ink3,
                )
            }
            Text(
                text = window.valueText ?: "$shown%",
                style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                color = toneColor(tone),
            )
        }
        if (!isRelay) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.subtle),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(shown / 100f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(toneBarColor(tone)),
                )
            }
        }
    }
}

@Composable
private fun QuosparrCostCard(
    cost: QuosparrCostReport,
    tab: QuosparrCostTab,
    onSelectTab: (QuosparrCostTab) -> Unit,
    isZh: Boolean,
) {
    val colors = Palette.colors
    val rows: List<QuosparrCostRow> = remember(cost, tab) {
        when (tab) {
            QuosparrCostTab.MODELS -> cost.modelRows.take(10)
            QuosparrCostTab.CLIENTS -> cost.clientRows.take(10)
            QuosparrCostTab.DAYS -> cost.dailyRows.take(10)
        }
    }
    val maxTokens = remember(rows) { max(1L, rows.maxOfOrNull { it.totals.totalTokens } ?: 1L) }

    KettuCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = trU(isZh, "Codex API-Equivalent Cost Breakdown", "Codex API 等价成本拆解"),
            style = KettuType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
            color = colors.ink,
        )
        Spacer(Modifier.height(10.dp))
        KettuSegmentedControl(
            options = listOf(
                QuosparrCostTab.MODELS to trU(isZh, "Models", "按模型"),
                QuosparrCostTab.CLIENTS to trU(isZh, "Clients", "按客户端"),
                QuosparrCostTab.DAYS to trU(isZh, "Daily", "按日期"),
            ),
            selected = tab,
            onSelect = onSelectTab,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEachIndexed { idx, row ->
                val label = (if (tab == QuosparrCostTab.DAYS) row.date else row.name) ?: "#${idx + 1}"
                val share = (row.totals.totalTokens.toFloat() / maxTokens.toFloat()).coerceIn(0.02f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = label,
                            style = KettuType.facts,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = formatQuosparrTokens(row.totals.totalTokens),
                            style = KettuType.tag,
                            color = colors.ink3,
                        )
                        Text(
                            text = formatQuosparrUsd(row.estimatedUSD, (row.unpricedTokens ?: 0L) > 0L),
                            style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.ink,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.subtle),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(share)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.control.copy(alpha = 0.78f)),
                        )
                    }
                }
            }
        }

        val unpriced = cost.unpricedTokens ?: 0L
        if (unpriced > 0L) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "${trU(isZh, "Unpriced tokens", "未计价 Token")}: ${formatQuosparrTokens(unpriced)}",
                style = KettuType.tag,
                color = colors.ink3,
            )
        }
    }
}

@Composable
private fun QuosparrResetTodayCard(
    resetToday: QuosparrResetToday,
    isZh: Boolean,
) {
    val colors = Palette.colors
    KettuCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = trU(isZh, "Codex Reset Today", "Codex 今日重置动态"),
                style = KettuType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = colors.ink,
            )
            KettuTag(
                text = resetStateLabel(resetToday.state, isZh),
                color = if (resetToday.state == "yes") colors.planWarnText else colors.ink2,
                background = colors.subtle,
            )
        }
        Spacer(Modifier.height(10.dp))
        if (resetToday.timeline.isEmpty()) {
            Text(
                text = trU(isZh, "No reset events", "暂无重置记录"),
                style = KettuType.facts,
                color = colors.ink3,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                resetToday.timeline.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatShortTime(item.effectiveAt),
                            style = KettuType.tag,
                            color = colors.ink3,
                        )
                        val reasonSuffix = item.reason.takeIf { it.isNotBlank() && it != "none" }
                            ?.let { " · $it" }
                            .orEmpty()
                        Text(
                            text = "${resetStateLabel(item.state, isZh)}$reasonSuffix",
                            style = KettuType.facts,
                            color = colors.ink2,
                        )
                    }
                }
            }
        }
    }
}
