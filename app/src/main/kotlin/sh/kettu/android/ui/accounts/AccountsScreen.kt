package sh.kettu.android.ui.accounts

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.UsageLimitView
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuSegmentedControl
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.android.ui.common.LocalTopBarOverlayPadding
import sh.kettu.android.ui.common.LocalTopBarScrollReporter
import sh.kettu.android.ui.common.UsageLimitViewToggle
import sh.kettu.android.ui.common.rememberLazyListScrolledState
import sh.kettu.kit.client.readCockpitAccounts
import sh.kettu.kit.client.readCockpitAccountsAnalytics
import sh.kettu.kit.client.redeemCockpitResetCredit
import sh.kettu.kit.client.switchCockpitAccount
import sh.kettu.kit.model.CockpitAccountCard
import sh.kettu.kit.model.CockpitAccountsAnalytics
import sh.kettu.kit.model.CockpitAccountsSnapshot
import sh.kettu.kit.model.CockpitQuotaWindowCost
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

private val PLATFORMS = listOf("codex", "antigravity", "claude", "grok")
private const val AUTO_POLL_MS = 60_000L
private const val URGENT_RESET_MS = 12 * 60 * 60 * 1000L
private const val DAY_MS = 86_400_000L

private enum class QuotaTone { OK, WARN, BAD }
private enum class AccountsSubTab { ACCOUNTS, ANALYTICS }

private fun formatUsd(value: Double?): String {
    if (value == null || !value.isFinite()) return "—"
    return when {
        value >= 100.0 -> String.format(Locale.US, "$%.1f", value)
        value >= 0.01 || value == 0.0 -> String.format(Locale.US, "$%.2f", value)
        else -> "<$0.01"
    }
}

private fun formatTokensCompact(tokens: Long): String = when {
    tokens >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", tokens / 1e9)
    tokens >= 1_000_000L -> String.format(Locale.US, "%.1fM", tokens / 1e6)
    tokens >= 1_000L -> String.format(Locale.US, "%.1fK", tokens / 1e3)
    else -> tokens.toString()
}

private fun formatWindowCostLine(cost: CockpitQuotaWindowCost, isZh: Boolean): Pair<String, String?> {
    val actual = if (isZh) "已用 ${formatUsd(cost.actualUsd)}" else "Spent ${formatUsd(cost.actualUsd)}"
    val cap = cost.estimatedCapUsd
    val est = when {
        cap != null && cap.isFinite() ->
            if (isZh) "预估满额 ~${formatUsd(cap)}" else "Est. cap ~${formatUsd(cap)}"
        cost.estimateNote == "low_usage" ->
            if (isZh) "满额待累积 (<5%)" else "Est. pending (<5%)"
        cost.estimateNote == "external_usage" ->
            if (isZh) "含其他设备用量" else "External usage"
        else -> null
    }
    return actual to est
}

private val FMT_MD_HM: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd HH:mm", Locale.US)
private val FMT_FULL_DASH: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
private val FMT_FULL_SLASH: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.US)

private fun tr(isZh: Boolean, en: String, zh: String): String = if (isZh) zh else en

private fun platformLabel(platform: String): String = when (platform) {
    "codex" -> "Codex"
    "antigravity" -> "Agy"
    "claude" -> "Claude"
    "grok" -> "Grok"
    else -> platform
}

private fun platformAgentId(platform: String): String = when (platform) {
    "codex" -> "codex"
    "antigravity" -> "antigravity"
    "claude" -> "claude-code"
    "grok" -> "grok"
    else -> platform
}

private fun toneForRemaining(percent: Int): QuotaTone = when {
    percent <= 15 -> QuotaTone.BAD
    percent <= 35 -> QuotaTone.WARN
    else -> QuotaTone.OK
}

/** 先按已用百分比取整再派生剩余百分比，与用量双圈图及实时配额口径保持一致。 */
private fun normalizedQuota(remainingPercent: Double): Pair<Int, Int>? {
    if (!remainingPercent.isFinite()) return null
    val used = (100.0 - remainingPercent).roundToInt().coerceIn(0, 100)
    return used to (100 - used)
}

@Composable
private fun toneTextColor(tone: QuotaTone): Color {
    val colors = Palette.colors
    return when (tone) {
        QuotaTone.OK -> colors.limitOk
        QuotaTone.WARN -> colors.planWarnText
        QuotaTone.BAD -> colors.planBadText
    }
}

@Composable
private fun toneBarColor(tone: QuotaTone): Color {
    val colors = Palette.colors
    return when (tone) {
        QuotaTone.OK -> colors.limitOk
        QuotaTone.WARN -> colors.limitWarn
        QuotaTone.BAD -> colors.limitBad
    }
}

private fun formatTime(ms: Long, fmt: DateTimeFormatter): String =
    runCatching { Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(fmt) }.getOrDefault("")

private fun parseIsoMs(iso: String?): Long? {
    if (iso.isNullOrBlank()) return null
    return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
}

private fun formatCountdown(targetMs: Long, nowMs: Long): String? {
    val diffSec = (targetMs - nowMs) / 1000L
    if (diffSec <= 0L) return null
    val days = diffSec / 86_400L
    val hours = (diffSec % 86_400L) / 3600L
    val mins = (diffSec % 3600L) / 60L
    return when {
        days > 0L -> "${days}d ${hours}h ${mins}m"
        hours > 0L -> "${hours}h ${mins}m"
        else -> "${max(1L, mins)}m"
    }
}

private fun speedLabel(speed: String?, isZh: Boolean): String? {
    val value = speed?.trim().orEmpty()
    if (value.isEmpty()) return null
    return when (value.lowercase(Locale.ROOT)) {
        "standard", "default" -> tr(isZh, "Standard", "标准")
        "fast" -> tr(isZh, "Fast", "快速")
        "ultrafast", "priority" -> tr(isZh, "Priority", "极速")
        else -> value
    }
}

private fun authDisplay(authLabel: String?, isZh: Boolean): String? {
    val value = authLabel?.trim().orEmpty()
    if (value.isEmpty()) return null
    val provider = when (value.lowercase(Locale.ROOT)) {
        "google" -> "Google"
        "apple" -> "Apple"
        "microsoft" -> "Microsoft"
        "github" -> "GitHub"
        "oauth" -> "OAuth"
        else -> value
    }
    return tr(isZh, "Signed in with $provider", "使用 $provider 登录")
}

@Composable
fun AccountsTabScreen(app: AppModel) {
    @Suppress("UNUSED_VARIABLE")
    val langVersion = LocalLanguageVersion.current
    val isZh = KettuStrings.isChinese()
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val appUi by app.state.collectAsState()
    val targetHosts = remember(appUi.hosts, appUi.hostFilter) {
        val selected = appUi.hostFilter
        if (selected != null) appUi.hosts.filter { it.id == selected } else appUi.hosts
    }
    val onlineHostIds by produceState<Set<String>>(
        initialValue = targetHosts.filter { it.isOnline }.mapTo(mutableSetOf()) { it.id },
        key1 = targetHosts,
    ) {
        if (targetHosts.isEmpty()) {
            value = emptySet()
        } else {
            combine(
                targetHosts.map { host ->
                    host.state.map { host.id to (it.linkVisual == HostLinkVisual.Online) }
                },
            ) { pairs ->
                pairs.filter { it.second }.mapTo(mutableSetOf()) { it.first }
            }.collect { value = it }
        }
    }
    var manualHostId by remember(targetHosts.map { it.id }) { mutableStateOf<String?>(null) }
    val activeHost: HostModel? = remember(targetHosts, manualHostId, onlineHostIds) {
        manualHostId?.let { id -> targetHosts.firstOrNull { it.id == id } }
            ?: targetHosts.firstOrNull { it.id in onlineHostIds }
            ?: targetHosts.firstOrNull()
    }
    val hostOnline = activeHost != null && activeHost.id in onlineHostIds

    var subTab by remember { mutableStateOf(AccountsSubTab.ACCOUNTS) }
    var selectedPlatform by remember { mutableStateOf("codex") }
    var analyticsDays by remember { mutableIntStateOf(30) }
    var analyticsPlatform by remember { mutableStateOf("all") }
    val analyticsKey = Triple(activeHost?.id, analyticsPlatform, analyticsDays)
    var analytics by remember(analyticsKey) { mutableStateOf<CockpitAccountsAnalytics?>(null) }
    var analyticsLoading by remember(analyticsKey) { mutableStateOf(false) }
    var analyticsError by remember(analyticsKey) { mutableStateOf<String?>(null) }
    var analyticsSeq by remember(analyticsKey) { mutableIntStateOf(0) }
    var snapshot by remember(activeHost?.id) { mutableStateOf<CockpitAccountsSnapshot?>(null) }
    var loading by remember(activeHost?.id) { mutableStateOf(true) }
    var refreshingPlatform by remember(activeHost?.id) { mutableStateOf(false) }
    var refreshingAccountId by remember(activeHost?.id) { mutableStateOf<String?>(null) }
    var switchingKey by remember(activeHost?.id) { mutableStateOf<String?>(null) }
    var inspectCreditsAccountId by remember(activeHost?.id) { mutableStateOf<String?>(null) }
    var errorText by remember(activeHost?.id) { mutableStateOf<String?>(null) }
    var snapshotSeq by remember(activeHost?.id) { mutableLongStateOf(0L) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    suspend fun fetchAccounts(
        host: HostModel,
        refresh: Boolean = false,
        platform: String? = null,
        accountId: String? = null,
    ) {
        if (!host.isOnline) {
            loading = false
            return
        }
        val hostId = host.id
        val seq = ++snapshotSeq
        if (refresh && accountId != null) {
            refreshingAccountId = accountId
        } else if (refresh) {
            refreshingPlatform = true
        } else if (snapshot == null) {
            loading = true
        }
        try {
            val data = host.client.readCockpitAccounts(
                platform = if (refresh) platform else null,
                refresh = refresh,
                accountId = if (refresh) accountId else null,
            )
            if (activeHost?.id != hostId || seq != snapshotSeq) return
            snapshot = if (refresh && platform != null && snapshot != null) {
                val others = snapshot!!.accounts.filter { it.platform != platform }
                data.copy(accounts = others + data.accounts)
            } else {
                data
            }
            errorText = null
            nowMs = System.currentTimeMillis()
            if (refresh) {
                val msg = data.warnings.firstOrNull()
                    ?: tr(isZh, "Account quotas refreshed", "账号配额已刷新")
                app.showToast(msg)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            if (activeHost?.id != hostId) return
            val msg = err.message ?: tr(isZh, "Could not load accounts", "无法加载账号信息")
            errorText = msg
            if (refresh) app.showToast(msg)
        } finally {
            if (activeHost?.id == hostId) {
                loading = false
                if (refresh && accountId != null && refreshingAccountId == accountId) {
                    refreshingAccountId = null
                } else if (refresh && accountId == null) {
                    refreshingPlatform = false
                }
            }
        }
    }

    LaunchedEffect(activeHost?.id, hostOnline) {
        val host = activeHost ?: run {
            loading = false
            return@LaunchedEffect
        }
        if (!host.isOnline) {
            loading = false
            return@LaunchedEffect
        }
        fetchAccounts(host)
        while (true) {
            delay(AUTO_POLL_MS)
            if (host.isOnline && !refreshingPlatform && refreshingAccountId == null && switchingKey == null) {
                fetchAccounts(host)
            }
        }
    }

    suspend fun fetchAnalytics(host: HostModel, days: Int = analyticsDays, platform: String = analyticsPlatform) {
        val seq = ++analyticsSeq
        analyticsLoading = true
        try {
            val res = withTimeout(20_000L) {
                host.client.readCockpitAccountsAnalytics(days = days, platform = platform)
            }
            if (seq == analyticsSeq) {
                analytics = res
                analyticsError = null
            }
        } catch (_: TimeoutCancellationException) {
            if (seq == analyticsSeq) {
                analyticsError = tr(isZh, "Timed out loading analytics. Tap Refresh to retry.", "加载额度统计超时，请点击刷新重试")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            if (seq == analyticsSeq) {
                analyticsError = err.message ?: tr(isZh, "Failed to load analytics", "加载额度统计失败")
            }
        } finally {
            if (seq == analyticsSeq) analyticsLoading = false
        }
    }

    LaunchedEffect(activeHost?.id, hostOnline, subTab, analyticsDays, analyticsPlatform) {
        val host = activeHost ?: return@LaunchedEffect
        if (!hostOnline || subTab != AccountsSubTab.ANALYTICS) return@LaunchedEffect
        fetchAnalytics(host, analyticsDays, analyticsPlatform)
    }

    val counts = remember(snapshot) {
        val map = mutableMapOf<String, Int>()
        PLATFORMS.forEach { map[it] = 0 }
        snapshot?.accounts?.forEach { acc ->
            map[acc.platform] = (map[acc.platform] ?: 0) + 1
        }
        map
    }
    val visibleAccounts = remember(snapshot, selectedPlatform) {
        snapshot?.accounts?.filter { it.platform == selectedPlatform }.orEmpty()
    }

    val topBarOverlayPad = LocalTopBarOverlayPadding.current
    val reportTopBarScrolled = LocalTopBarScrollReporter.current
    val listState = rememberLazyListState()
    val listScrolled by rememberLazyListScrolledState(listState)
    LaunchedEffect(listScrolled, reportTopBarScrolled) {
        reportTopBarScrolled?.invoke(listScrolled)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = topBarOverlayPad + 10.dp,
            bottom = 112.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header row: title + connection status + refresh button
        item(key = "accounts_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = tr(isZh, "Accounts", "账号"),
                        style = KettuType.pageTitle,
                        color = colors.ink,
                    )
                    if (snapshot != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (snapshot!!.automationConnected) colors.limitOk else colors.ink3),
                            )
                            Text(
                                text = if (snapshot!!.automationConnected) {
                                    tr(isZh, "Cockpit connected", "Cockpit 在线")
                                } else {
                                    tr(isZh, "Cockpit offline", "Cockpit 未连接")
                                },
                                style = KettuType.facts,
                                color = colors.ink3,
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (subTab == AccountsSubTab.ACCOUNTS) {
                        UsageLimitViewToggle(
                            selected = appUi.usageLimitView,
                            isZh = isZh,
                            onSelect = { app.setUsageLimitView(it) },
                        )
                    }
                    val busyNow = if (subTab == AccountsSubTab.ACCOUNTS) refreshingPlatform else analyticsLoading
                    KettuButton(
                        text = if (busyNow) tr(isZh, "Refreshing...", "刷新中…") else tr(isZh, "Refresh", "刷新"),
                        icon = KettuIcon.Refresh,
                        style = KettuButtonStyle.Subtle,
                        compact = true,
                        enabled = hostOnline && !busyNow && (subTab == AccountsSubTab.ANALYTICS || snapshot?.available == true),
                        onClick = {
                            val host = activeHost ?: return@KettuButton
                            scope.launch {
                                if (subTab == AccountsSubTab.ACCOUNTS) {
                                    fetchAccounts(host, refresh = true, platform = selectedPlatform)
                                } else {
                                    fetchAnalytics(host, analyticsDays, analyticsPlatform)
                                }
                            }
                        },
                    )
                }
            }
        }

        // Sub-tab switch: Accounts / Analytics
        item(key = "accounts_subtabs") {
            KettuSegmentedControl(
                options = listOf(
                    AccountsSubTab.ACCOUNTS to tr(isZh, "Accounts", "账号"),
                    AccountsSubTab.ANALYTICS to tr(isZh, "Analytics", "额度统计"),
                ),
                selected = subTab,
                onSelect = { subTab = it },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Host switcher when multiple computers exist
        if (targetHosts.size > 1) {
            item(key = "accounts_hosts") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    targetHosts.forEach { host ->
                        val hostUi by host.state.collectAsState()
                        val selected = host.id == activeHost?.id
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { manualHostId = host.id },
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) colors.selected else colors.card,
                            border = BorderStroke(0.5.dp, if (selected) colors.ink2 else colors.line),
                        ) {
                            Text(
                                text = hostUi.name,
                                style = KettuType.tag,
                                color = if (selected) colors.ink else colors.ink2,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        if (subTab == AccountsSubTab.ANALYTICS) {
            item(key = "analytics_controls") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val allSelected = analyticsPlatform == "all"
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { analyticsPlatform = "all" },
                            shape = RoundedCornerShape(999.dp),
                            color = if (allSelected) colors.selected else colors.card,
                            border = BorderStroke(0.5.dp, if (allSelected) colors.ink2 else colors.line),
                        ) {
                            Text(
                                text = tr(isZh, "All", "全部"),
                                style = KettuType.buttonSmall.copy(
                                    fontWeight = if (allSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (allSelected) colors.ink else colors.ink2,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                        PLATFORMS.forEach { plat ->
                            val selected = analyticsPlatform == plat
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { analyticsPlatform = plat },
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) colors.selected else colors.card,
                                border = BorderStroke(0.5.dp, if (selected) colors.ink2 else colors.line),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    AgentMark(agentId = platformAgentId(plat), size = 15.dp)
                                    Text(
                                        text = platformLabel(plat),
                                        style = KettuType.buttonSmall.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = if (selected) colors.ink else colors.ink2,
                                    )
                                }
                            }
                        }
                    }
                    KettuSegmentedControl(
                        options = listOf(7 to "7D", 30 to "30D", 60 to "60D"),
                        selected = analyticsDays,
                        onSelect = { analyticsDays = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (!analyticsError.isNullOrBlank()) {
                item(key = "analytics_error") {
                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                        Text(text = analyticsError!!, style = KettuType.facts, color = colors.planWarnText)
                    }
                }
            }

            if (!hostOnline) {
                item(key = "analytics_offline") {
                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = tr(isZh, "Computer is offline", "电脑未连接"),
                            style = KettuType.facts,
                            color = colors.ink3,
                        )
                    }
                }
            } else if (analyticsLoading && analytics == null) {
                item(key = "analytics_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            } else {
                val report = analytics
                if (report != null) {
                    item(key = "analytics_kpis") {
                        AccountsAnalyticsKpiGrid(report = report, isZh = isZh)
                    }
                    item(key = "analytics_chart") {
                        AccountsAnalyticsDailyCard(report = report, isZh = isZh)
                    }
                    item(key = "analytics_accounts") {
                        AccountsAnalyticsSummaryCard(report = report, isZh = isZh)
                    }
                    if (report.recentWindows.isNotEmpty()) {
                        item(key = "analytics_windows") {
                            AccountsAnalyticsWindowsCard(report = report, isZh = isZh)
                        }
                    }
                }
            }
        } else {
        // Platform filter pills: Codex / Agy / Claude / Grok
        item(key = "accounts_platforms") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PLATFORMS.forEach { plat ->
                    val selected = selectedPlatform == plat
                    val count = counts[plat] ?: 0
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { selectedPlatform = plat },
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) colors.selected else colors.card,
                        border = BorderStroke(0.5.dp, if (selected) colors.ink2 else colors.line),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AgentMark(agentId = platformAgentId(plat), size = 15.dp)
                            Text(
                                text = platformLabel(plat),
                                style = KettuType.buttonSmall.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (selected) colors.ink else colors.ink2,
                            )
                            Text(
                                text = count.toString(),
                                style = KettuType.tag,
                                color = if (selected) colors.ink2 else colors.ink3,
                            )
                        }
                    }
                }
            }
        }

        // Warnings / errors
        val bannerText = errorText ?: snapshot?.warnings?.firstOrNull()
        if (!bannerText.isNullOrBlank()) {
            item(key = "accounts_banner") {
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = bannerText,
                        style = KettuType.facts,
                        color = colors.planWarnText,
                    )
                }
            }
        }

        if (!hostOnline) {
            item(key = "accounts_offline") {
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = tr(isZh, "Computer is offline", "电脑未连接"),
                            style = KettuType.rowTitle,
                            color = colors.ink,
                        )
                        Text(
                            text = tr(
                                isZh,
                                "Connect to a host running Cockpit Tools to view and switch accounts.",
                                "请先连接运行 Cockpit Tools 的主机以查看额度并切号。",
                            ),
                            style = KettuType.facts,
                            color = colors.ink3,
                        )
                    }
                }
            }
        } else if (loading && snapshot == null) {
            item(key = "accounts_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
        } else if (snapshot?.available == false) {
            item(key = "accounts_unavailable") {
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = tr(isZh, "Cockpit Tools data not found", "未检测到 Cockpit Tools 账号目录"),
                            style = KettuType.rowTitle,
                            color = colors.ink,
                        )
                        Text(
                            text = tr(
                                isZh,
                                "Make sure Cockpit Tools is installed on the host (~/.antigravity_cockpit/).",
                                "请确认主机已安装并运行 Cockpit Tools（~/.antigravity_cockpit/）。",
                            ),
                            style = KettuType.facts,
                            color = colors.ink3,
                        )
                    }
                }
            }
        } else if (visibleAccounts.isEmpty()) {
            item(key = "accounts_empty") {
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = tr(
                                isZh,
                                "No ${platformLabel(selectedPlatform)} accounts",
                                "暂无 ${platformLabel(selectedPlatform)} 账号",
                            ),
                            style = KettuType.rowTitle,
                            color = colors.ink,
                        )
                        Text(
                            text = tr(
                                isZh,
                                "Add and sign in to accounts in Cockpit Tools on your computer.",
                                "在电脑端 Cockpit Tools 中添加并登录账号后，这里会自动同步展示。",
                            ),
                            style = KettuType.facts,
                            color = colors.ink3,
                        )
                    }
                }
            }
        } else {
            val showUsed = appUi.usageLimitView == UsageLimitView.Used
            items(visibleAccounts, key = { "${it.platform}:${it.id}" }) { card ->
                val cardKey = "${card.platform}:${card.id}"
                AccountCardItem(
                    card = card,
                    nowMs = nowMs,
                    isZh = isZh,
                    showUsed = showUsed,
                    refreshing = refreshingAccountId == card.id,
                    switching = switchingKey == cardKey,
                    anySwitching = switchingKey != null,
                    onCopyEmail = {
                        if (card.email.isNotBlank()) {
                            clipboard.setText(AnnotatedString(card.email))
                            app.showToast(tr(isZh, "Copied email", "已复制账号邮箱"))
                        }
                    },
                    onRefresh = {
                        val host = activeHost ?: return@AccountCardItem
                        scope.launch {
                            fetchAccounts(host, refresh = true, platform = card.platform, accountId = card.id)
                        }
                    },
                    onOpenResetCredits = if (card.platform == "codex" && (card.resetCredits?.availableCount ?: 0) > 0) {
                        {
                            inspectCreditsAccountId = card.id
                            val host = activeHost
                            val credits = card.resetCredits
                            if (host != null && credits != null && credits.items.isEmpty() && credits.detailsState != "read") {
                                scope.launch {
                                    fetchAccounts(host, refresh = true, platform = "codex", accountId = card.id)
                                }
                            }
                        }
                    } else null,
                    onSwitch = {
                        val host = activeHost ?: return@AccountCardItem
                        scope.launch {
                            val seq = ++snapshotSeq
                            switchingKey = cardKey
                            try {
                                val res = host.client.switchCockpitAccount(card.platform, card.id)
                                if (seq == snapshotSeq) {
                                    snapshot = res.snapshot
                                    nowMs = System.currentTimeMillis()
                                }
                                app.showToast(
                                    if (res.ok) {
                                        tr(
                                            isZh,
                                            "Switched ${platformLabel(card.platform)}: ${card.email.ifBlank { card.id }}",
                                            "已切换 ${platformLabel(card.platform)}：${card.email.ifBlank { card.id }}",
                                        )
                                    } else {
                                        res.warnings.firstOrNull() ?: tr(isZh, "Switch failed", "切号失败")
                                    },
                                )
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (err: Throwable) {
                                app.showToast(err.message ?: tr(isZh, "Switch failed", "切号失败"))
                            } finally {
                                if (switchingKey == cardKey) switchingKey = null
                            }
                        }
                    },
                )
            }
        }
        }
    }

    val inspectCard = remember(snapshot, inspectCreditsAccountId) {
        val id = inspectCreditsAccountId ?: return@remember null
        snapshot?.accounts?.firstOrNull { it.platform == "codex" && it.id == id }
    }
    val inspectHost = activeHost
    if (inspectCard != null && inspectHost != null) {
        CodexResetCreditsSheet(
            card = inspectCard,
            host = inspectHost,
            nowMs = nowMs,
            isZh = isZh,
            refreshing = refreshingAccountId == inspectCard.id,
            onRefresh = {
                scope.launch {
                    fetchAccounts(inspectHost, refresh = true, platform = "codex", accountId = inspectCard.id)
                }
            },
            onSnapshotUpdated = { updated ->
                ++snapshotSeq
                val prev = snapshot
                val onlyCodex = updated.accounts.isNotEmpty() && updated.accounts.all { it.platform == "codex" }
                snapshot = if (prev != null && onlyCodex && prev.accounts.any { it.platform != "codex" }) {
                    val others = prev.accounts.filter { it.platform != "codex" }
                    updated.copy(
                        platforms = prev.platforms.ifEmpty { updated.platforms },
                        accounts = others + updated.accounts,
                    )
                } else {
                    updated
                }
                nowMs = System.currentTimeMillis()
            },
            onToast = { app.showToast(it) },
            onDismiss = { inspectCreditsAccountId = null },
        )
    }
}

@Composable
private fun AccountCardItem(
    card: CockpitAccountCard,
    nowMs: Long,
    isZh: Boolean,
    showUsed: Boolean,
    refreshing: Boolean,
    switching: Boolean,
    anySwitching: Boolean,
    onCopyEmail: () -> Unit,
    onRefresh: () -> Unit,
    onOpenResetCredits: (() -> Unit)?,
    onSwitch: () -> Unit,
) {
    val colors = Palette.colors
    val subMs = parseIsoMs(card.subscriptionActiveUntil)
    val subDays = subMs?.let { ceil((it - nowMs).toDouble() / DAY_MS).toInt() }
    val subTone = when {
        subDays == null -> QuotaTone.OK
        subDays <= 0 -> QuotaTone.BAD
        subDays <= 3 -> QuotaTone.WARN
        else -> QuotaTone.OK
    }

    val resetCredits = card.resetCredits
    val showResetExpiry = resetCredits != null && resetCredits.availableCount > 0
    val creditExpMs = resetCredits?.nextExpiresAt
    val creditCountdown = creditExpMs?.let { formatCountdown(it, nowMs) }
    val creditExpired = creditExpMs != null && creditExpMs <= nowMs
    val creditUrgent = creditExpMs != null && (creditExpired || (creditExpMs - nowMs) < URGENT_RESET_MS)

    val authLine = authDisplay(card.authLabel, isZh)
    val speed = speedLabel(card.speedMode, isZh)
    val shape = RoundedCornerShape(14.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (card.isCurrent) 1.dp else 0.5.dp,
                color = if (card.isCurrent) colors.limitOk else colors.line,
                shape = shape,
            ),
        shape = shape,
        color = colors.card,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top row: email + current + plan
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = card.email.ifBlank { card.name ?: card.id },
                    style = KettuType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onCopyEmail),
                )
                if (card.isCurrent) {
                    StatusPill(
                        text = tr(isZh, "Current", "当前"),
                        textColor = colors.limitOk,
                        borderColor = colors.limitOk,
                        bgColor = colors.subtle,
                    )
                }
                if (!card.plan.isNullOrBlank()) {
                    StatusPill(
                        text = card.plan!!.uppercase(Locale.ROOT),
                        textColor = colors.ink,
                        borderColor = colors.line,
                        bgColor = colors.subtle,
                    )
                }
            }

            // Meta badges: Team Name + Reset count + Source + Proxy + tags
            val hasMeta = !card.name.isNullOrBlank() ||
                (resetCredits != null && resetCredits.availableCount > 0) ||
                card.source == "quosparr" ||
                card.proxyEnabled ||
                card.tags.isNotEmpty()
            if (hasMeta) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!card.name.isNullOrBlank()) {
                        Text(
                            text = if (card.platform == "codex") "Team: ${card.name}" else card.name!!,
                            style = KettuType.facts,
                            color = colors.ink2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (resetCredits != null && resetCredits.availableCount > 0) {
                        StatusPill(
                            text = if (onOpenResetCredits != null) {
                                tr(isZh, "Reset ${resetCredits.availableCount} · Details", "重置 ${resetCredits.availableCount} · 详情")
                            } else {
                                tr(isZh, "Reset ${resetCredits.availableCount}", "重置 ${resetCredits.availableCount}")
                            },
                            textColor = colors.ink,
                            borderColor = colors.ink3,
                            bgColor = colors.subtle,
                            onClick = onOpenResetCredits,
                        )
                    }
                    if (card.source == "quosparr") {
                        StatusPill(
                            text = "Quosparr",
                            textColor = colors.ink2,
                            borderColor = colors.line,
                            bgColor = colors.subtle,
                        )
                    }
                    if (card.proxyEnabled) {
                        StatusPill(
                            text = tr(isZh, "Proxy", "代理"),
                            textColor = colors.ink2,
                            borderColor = colors.line,
                            bgColor = colors.subtle,
                        )
                    }
                    card.tags.forEach { tag ->
                        StatusPill(
                            text = tag,
                            textColor = colors.ink2,
                            borderColor = colors.line,
                            bgColor = colors.subtle,
                        )
                    }
                }
            }

            // Next reset credit expiry warning (tappable for Codex reset-credit details & redeem)
            if (showResetExpiry) {
                val expiryText = when {
                    creditExpMs == null -> tr(isZh, "Next reset expiry: unknown", "最近重置到期 时间未知")
                    creditExpired -> tr(
                        isZh,
                        "Next reset expired (${formatTime(creditExpMs, FMT_MD_HM)})",
                        "最近重置到期 已过期 (${formatTime(creditExpMs, FMT_MD_HM)})",
                    )
                    else -> tr(
                        isZh,
                        "Next reset expires in $creditCountdown (${formatTime(creditExpMs, FMT_MD_HM)})",
                        "最近重置到期 $creditCountdown (${formatTime(creditExpMs, FMT_MD_HM)})",
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { mod ->
                            if (onOpenResetCredits != null) {
                                mod.clip(RoundedCornerShape(6.dp)).clickable(onClick = onOpenResetCredits).padding(vertical = 2.dp)
                            } else {
                                mod
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = expiryText,
                        style = KettuType.facts.copy(
                            fontWeight = if (creditUrgent) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (creditUrgent) colors.planBadText else colors.ink2,
                        modifier = Modifier.weight(1f),
                    )
                    if (onOpenResetCredits != null) {
                        Text(
                            text = tr(isZh, "Manage ›", "查看/使用 ›"),
                            style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                            color = colors.ink2,
                        )
                    }
                }
            }

            // Auth & User ID
            val authParts = buildList {
                if (authLine != null) add(authLine)
                if (!card.userId.isNullOrBlank()) add("${tr(isZh, "User ID", "用户 ID")}: ${card.userId}")
            }
            if (authParts.isNotEmpty()) {
                Text(
                    text = authParts.joinToString(" | "),
                    style = KettuType.tag,
                    color = colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!card.extraNote.isNullOrBlank()) {
                Text(
                    text = card.extraNote!!,
                    style = KettuType.facts,
                    color = colors.planWarnText,
                )
            }

            // Quota windows
            if (card.windows.isEmpty()) {
                Text(
                    text = tr(isZh, "No quota data", "暂无配额数据"),
                    style = KettuType.facts,
                    color = colors.ink3,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    card.windows.forEach { win ->
                        val norm = normalizedQuota(win.remainingPercent)
                        val shown = norm?.let { if (showUsed) it.first else it.second }
                        val tone = norm?.let { toneForRemaining(it.second) } ?: QuotaTone.OK
                        val resetMs = win.resetsAt
                        val cd = resetMs?.let { formatCountdown(it, nowMs) }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = win.label,
                                    style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.ink,
                                )
                                Text(
                                    text = shown?.let { "$it%" } ?: "—",
                                    style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                                    color = toneTextColor(tone),
                                )
                            }
                            if (shown != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(colors.subtle),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(shown / 100f)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(toneBarColor(tone)),
                                    )
                                }
                            }
                            if (resetMs != null) {
                                val resetLabel = if (cd != null) {
                                    "$cd (${formatTime(resetMs, FMT_MD_HM)})"
                                } else {
                                    "${tr(isZh, "Reset", "已重置")} (${formatTime(resetMs, FMT_MD_HM)})"
                                }
                                Text(
                                    text = resetLabel,
                                    style = KettuType.tag,
                                    color = colors.ink3,
                                )
                            }
                            win.cost?.let { cost ->
                                val (actualLabel, estLabel) = formatWindowCostLine(cost, isZh)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = actualLabel,
                                        style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.ink,
                                    )
                                    if (estLabel != null) {
                                        Text(
                                            text = "· $estLabel",
                                            style = KettuType.tag,
                                            color = if (cost.estimatedCapUsd != null) colors.ink2 else colors.ink3,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Subscription expiry box
            if (subMs != null && subDays != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.subtle)
                        .border(0.5.dp, colors.line, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        KettuIconView(icon = KettuIcon.Calendar, size = 14.dp, tint = toneTextColor(subTone))
                        Text(
                            text = if (subDays <= 0) {
                                tr(isZh, "Expired", "订阅已过期")
                            } else {
                                tr(isZh, "Subscription ${subDays}d", "订阅有效期 ${subDays}天")
                            },
                            style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                            color = toneTextColor(subTone),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = formatTime(subMs, FMT_FULL_DASH),
                            style = KettuType.tag,
                            color = colors.ink2,
                        )
                        Text(
                            text = if (refreshing) tr(isZh, "...", "刷新中") else tr(isZh, "Refresh", "刷新"),
                            style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                            color = if (refreshing) colors.ink3 else colors.ink,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = !refreshing, onClick = onRefresh)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = colors.line)

            // Footer: last switched time + speed + refresh/switch actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    KettuIconView(icon = KettuIcon.Clock, size = 13.dp, tint = colors.ink3)
                    val stamp = when {
                        card.lastSwitchedAt != null ->
                            "${tr(isZh, "Switched", "切换时间")}: ${formatTime(card.lastSwitchedAt!!, FMT_FULL_SLASH)}"
                        card.quotaUpdatedAt != null ->
                            "${tr(isZh, "Updated", "更新于")}: ${formatTime(card.quotaUpdatedAt!!, FMT_FULL_SLASH)}"
                        else -> tr(isZh, "Not switched yet", "暂无切换记录")
                    }
                    Text(
                        text = stamp,
                        style = KettuType.tag,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (subMs == null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !refreshing, onClick = onRefresh)
                                .padding(6.dp),
                        ) {
                            KettuIconView(
                                icon = KettuIcon.Refresh,
                                size = 14.dp,
                                tint = if (refreshing) colors.ink3 else colors.ink2,
                            )
                        }
                    }
                    if (speed != null) {
                        StatusPill(
                            text = speed,
                            textColor = colors.ink2,
                            borderColor = colors.line,
                            bgColor = colors.subtle,
                        )
                    }
                    when {
                        card.isCurrent -> {
                            Text(
                                text = tr(isZh, "Active", "当前使用"),
                                style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                                color = colors.limitOk,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                        card.switchable -> {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colors.subtle,
                                border = BorderStroke(0.5.dp, colors.line),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(enabled = !anySwitching, onClick = onSwitch),
                            ) {
                                Text(
                                    text = if (switching) tr(isZh, "Switching...", "切换中…") else tr(isZh, "Switch", "切号"),
                                    style = KettuType.tag.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                    color = if (anySwitching && !switching) colors.ink3 else colors.ink,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountsAnalyticsKpiGrid(
    report: CockpitAccountsAnalytics,
    isZh: Boolean,
) {
    val colors = Palette.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnalyticsKpiTile(
                label = tr(isZh, "Last ${report.days}d spend", "近 ${report.days} 天累计金额"),
                value = formatUsd(report.totalActualUsd),
                sub = "${formatTokensCompact(report.totalTokens)} tokens",
                modifier = Modifier.weight(1f),
            )
            AnalyticsKpiTile(
                label = tr(isZh, "Avg 5h cap", "5h 预估均额"),
                value = report.avgFiveHourCapUsd?.let { "~${formatUsd(it)}" } ?: "—",
                sub = tr(isZh, "≥5% used windows", "使用率 ≥5% 样本"),
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnalyticsKpiTile(
                label = tr(isZh, "Avg weekly cap", "周限预估均额"),
                value = report.avgWeeklyCapUsd?.let { "~${formatUsd(it)}" } ?: "—",
                sub = tr(isZh, "Public API prices", "公开 API 费率"),
                modifier = Modifier.weight(1f),
            )
            AnalyticsKpiTile(
                label = tr(isZh, "Attributed accounts", "已归因账号"),
                value = report.accounts.size.toString(),
                sub = tr(isZh, "${report.retentionDays}d history", "保留 ${report.retentionDays} 天"),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AnalyticsKpiTile(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    KettuCard(modifier = modifier, padding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(text = label, style = KettuType.tag, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text = value, style = KettuType.navTitle.copy(fontWeight = FontWeight.Bold), color = colors.ink, maxLines = 1)
            Text(text = sub, style = KettuType.tag, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AccountsAnalyticsDailyCard(
    report: CockpitAccountsAnalytics,
    isZh: Boolean,
) {
    val colors = Palette.colors
    val daily = report.daily
    val maxUsd = remember(daily) { max(0.01, daily.maxOfOrNull { it.actualUsd } ?: 0.01) }
    var pickedIndex by remember(daily.size, report.days, report.platform) { mutableStateOf<Int?>(null) }
    val activeDay = pickedIndex?.let { daily.getOrNull(it) }
        ?: daily.lastOrNull { it.actualUsd > 0.0 }
        ?: daily.lastOrNull()

    KettuCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr(isZh, "Daily spend (UTC)", "每日折算金额（UTC）"),
                    style = KettuType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                )
                if (activeDay != null) {
                    Text(
                        text = "${activeDay.day.takeLast(5)} · ${formatUsd(activeDay.actualUsd)}",
                        style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink2,
                    )
                }
            }
            if (daily.all { it.actualUsd <= 0.0 }) {
                Text(
                    text = tr(
                        isZh,
                        "No attributed spend in this range yet. New sessions and account switches accumulate automatically.",
                        "该周期暂无归因消费记录，新对话与切号周期将自动累计展示。",
                    ),
                    style = KettuType.facts,
                    color = colors.ink3,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    daily.forEachIndexed { idx, point ->
                        val frac = if (point.actualUsd > 0.0) {
                            (point.actualUsd / maxUsd).toFloat().coerceIn(0.06f, 1f)
                        } else {
                            0.03f
                        }
                        val picked = pickedIndex == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(frac)
                                .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                .background(
                                    when {
                                        point.actualUsd <= 0.0 -> colors.line
                                        picked -> colors.control
                                        else -> colors.limitOk.copy(alpha = 0.75f)
                                    },
                                )
                                .clickable { pickedIndex = idx },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(text = daily.firstOrNull()?.day.orEmpty(), style = KettuType.tag, color = colors.ink3)
                    Text(text = daily.lastOrNull()?.day.orEmpty(), style = KettuType.tag, color = colors.ink3)
                }
            }
        }
    }
}

@Composable
private fun AccountsAnalyticsSummaryCard(
    report: CockpitAccountsAnalytics,
    isZh: Boolean,
) {
    val colors = Palette.colors
    KettuCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr(isZh, "Per-account caps & spend", "各账号 5h / 周限与累计"),
                    style = KettuType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                )
                Text(
                    text = "${report.accounts.size}",
                    style = KettuType.tag,
                    color = colors.ink3,
                )
            }
            if (report.accounts.isEmpty()) {
                Text(
                    text = tr(isZh, "No per-account records yet.", "暂无按账号归因记录。"),
                    style = KettuType.facts,
                    color = colors.ink3,
                )
            } else {
                report.accounts.forEachIndexed { idx, acc ->
                    if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AgentMark(agentId = platformAgentId(acc.platform), size = 15.dp)
                            Text(
                                text = acc.email.ifBlank { acc.accountId },
                                style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = formatUsd(acc.actualUsd),
                                style = KettuType.facts.copy(fontWeight = FontWeight.Bold),
                                color = colors.ink,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = tr(
                                    isZh,
                                    "5h cap: ${acc.avgFiveHourCapUsd?.let { "~${formatUsd(it)}" } ?: "—"} · 7d: ${acc.avgWeeklyCapUsd?.let { "~${formatUsd(it)}" } ?: "—"}",
                                    "5h满额 ${acc.avgFiveHourCapUsd?.let { "~${formatUsd(it)}" } ?: "—"} · 周限 ${acc.avgWeeklyCapUsd?.let { "~${formatUsd(it)}" } ?: "—"}",
                                ),
                                style = KettuType.tag,
                                color = colors.ink2,
                            )
                            Text(
                                text = formatTokensCompact(acc.tokens),
                                style = KettuType.tag,
                                color = colors.ink3,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountsAnalyticsWindowsCard(
    report: CockpitAccountsAnalytics,
    isZh: Boolean,
) {
    val colors = Palette.colors
    KettuCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr(isZh, "Recent quota windows", "历史配额窗口记录"),
                    style = KettuType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                )
                Text(
                    text = "${report.recentWindows.size}",
                    style = KettuType.tag,
                    color = colors.ink3,
                )
            }
            report.recentWindows.take(20).forEachIndexed { idx, w ->
                if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AgentMark(agentId = platformAgentId(w.platform), size = 14.dp)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            KettuTag(
                                text = when (w.windowKind) {
                                    "5h" -> "5h"
                                    "weekly" -> tr(isZh, "7d", "周限")
                                    else -> w.windowId
                                },
                                color = colors.ink2,
                                background = colors.subtle,
                            )
                            Text(
                                text = w.email.ifBlank { w.accountId },
                                style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${formatTime(w.windowStart, FMT_MD_HM)} → ${formatTime(w.resetsAt, FMT_MD_HM)} · ${w.maxUsedPercent.roundToInt()}%",
                            style = KettuType.tag,
                            color = colors.ink3,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = formatUsd(w.actualUsd),
                            style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.ink,
                        )
                        if (w.estimatedCapUsd != null) {
                            Text(
                                text = tr(isZh, "Cap ~${formatUsd(w.estimatedCapUsd)}", "满额 ~${formatUsd(w.estimatedCapUsd)}"),
                                style = KettuType.tag,
                                color = colors.ink3,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodexResetCreditsSheet(
    card: CockpitAccountCard,
    host: HostModel,
    nowMs: Long,
    isZh: Boolean,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onSnapshotUpdated: (CockpitAccountsSnapshot) -> Unit,
    onToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val resetCredits = card.resetCredits
    val items = resetCredits?.items.orEmpty()
    val count = resetCredits?.availableCount ?: items.size

    var pickedOverride by remember(card.id) { mutableStateOf<String?>(null) }
    val selectedId = remember(items, pickedOverride) {
        when {
            pickedOverride != null && items.any { it.id == pickedOverride } -> pickedOverride
            pickedOverride != null -> null
            else -> items.firstOrNull()?.id
        }
    }
    val requestIds = remember(card.id) { mutableMapOf<String, String>() }
    var spending by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !spending || it != SheetValue.Hidden },
    )

    ModalBottomSheet(
        onDismissRequest = { if (!spending) onDismiss() },
        sheetState = sheetState,
        containerColor = colors.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = tr(isZh, "Reset credits", "重置卡详情"),
                        style = KettuType.navTitle,
                        color = colors.ink,
                    )
                    Text(
                        text = "${card.email.ifBlank { card.id }} · ${tr(isZh, "$count available", "共 $count 张可用")}",
                        style = KettuType.facts,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                KettuButton(
                    text = if (refreshing) tr(isZh, "...", "刷新中") else tr(isZh, "Refresh", "刷新"),
                    icon = KettuIcon.Refresh,
                    style = KettuButtonStyle.Subtle,
                    compact = true,
                    enabled = host.isOnline && !refreshing && !spending,
                    onClick = onRefresh,
                )
            }

            when {
                refreshing && items.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = colors.control)
                    }
                }
                items.isEmpty() -> {
                    KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.subtle) {
                        Text(
                            text = if (card.proxyEnabled) {
                                tr(
                                    isZh,
                                    "This account uses an isolated proxy; detailed card list is unavailable directly. Refresh or redeem inside Cockpit Tools.",
                                    "该账号启用了独立出口代理，为避免直连泄露已跳过直连拉取明细；请在 Cockpit Tools 中查看或使用。",
                                )
                            } else {
                                tr(
                                    isZh,
                                    "No detailed reset cards loaded yet. Tap Refresh to fetch the latest list.",
                                    "暂未获取到重置卡明细，可点击右上角刷新拉取。",
                                )
                            },
                            style = KettuType.facts,
                            color = colors.ink2,
                        )
                    }
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items.forEachIndexed { idx, item ->
                            val picked = item.id == selectedId
                            val expMs = item.expiresAt
                            val cd = expMs?.let { formatCountdown(it, nowMs) }
                            val urgent = expMs != null && (expMs <= nowMs || (expMs - nowMs) < URGENT_RESET_MS)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (picked) colors.selected else colors.subtle,
                                border = BorderStroke(
                                    width = if (picked) 1.dp else 0.5.dp,
                                    color = if (picked) colors.ink2 else colors.line,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !spending) { pickedOverride = item.id },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = if (idx == 0) {
                                                tr(isZh, "Card #1 · Soonest", "重置卡 #1 · 最早到期")
                                            } else {
                                                tr(isZh, "Card #${idx + 1}", "重置卡 #${idx + 1}")
                                            },
                                            style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.ink,
                                        )
                                        Text(
                                            text = when {
                                                expMs == null -> tr(isZh, "No expiration", "永不过期")
                                                expMs <= nowMs -> tr(
                                                    isZh,
                                                    "Expired (${formatTime(expMs, FMT_FULL_DASH)})",
                                                    "已过期 (${formatTime(expMs, FMT_FULL_DASH)})",
                                                )
                                                else -> tr(
                                                    isZh,
                                                    "Expires in $cd (${formatTime(expMs, FMT_FULL_DASH)})",
                                                    "剩余 $cd (${formatTime(expMs, FMT_FULL_DASH)})",
                                                )
                                            },
                                            style = KettuType.tag,
                                            color = if (urgent) colors.planBadText else colors.ink3,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .border(
                                                width = if (picked) 5.dp else 1.5.dp,
                                                color = if (picked) colors.ink else colors.ink3,
                                                shape = CircleShape,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Text(
                text = tr(
                    isZh,
                    "Spending 1 reset card immediately resets this account's active rate limit window and cannot be undone.",
                    "使用 1 张重置卡将立即重置该账号当前的速率限额窗口，操作不可撤销。",
                ),
                style = KettuType.tag,
                color = colors.ink3,
            )

            if (!feedback.isNullOrBlank()) {
                Text(
                    text = feedback!!,
                    style = KettuType.facts,
                    color = colors.danger,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.dangerTint)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KettuButton(
                    text = tr(isZh, "Close", "关闭"),
                    style = KettuButtonStyle.Subtle,
                    enabled = !spending,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                KettuButton(
                    text = if (spending) tr(isZh, "Using...", "使用中…") else tr(isZh, "Use 1 card", "使用重置卡"),
                    style = KettuButtonStyle.InkFill,
                    enabled = host.isOnline && selectedId != null && !spending && !refreshing,
                    onClick = {
                        val creditId = selectedId ?: return@KettuButton
                        pickedOverride = creditId
                        val reqId = requestIds.getOrPut(creditId) { UUID.randomUUID().toString() }
                        spending = true
                        feedback = null
                        scope.launch {
                            runCatching {
                                host.client.redeemCockpitResetCredit(
                                    accountId = card.id,
                                    creditId = creditId,
                                    requestId = reqId,
                                )
                            }.onSuccess { res ->
                                onSnapshotUpdated(res.snapshot)
                                when (res.code) {
                                    "reset" -> {
                                        requestIds.remove(creditId)
                                        onToast(tr(isZh, "Reset card used; quota reset", "已使用 1 张重置卡，配额已重置"))
                                        onDismiss()
                                    }
                                    "already_redeemed" -> {
                                        requestIds.remove(creditId)
                                        onToast(tr(isZh, "This reset card was already used", "该重置卡已被使用"))
                                        onDismiss()
                                    }
                                    "nothing_to_reset" -> {
                                        feedback = tr(isZh, "No active limit window needs resetting right now.", "当前额度窗口无需重置。")
                                    }
                                    "no_credit" -> {
                                        feedback = tr(isZh, "This reset card is no longer available.", "该重置卡已不可用。")
                                    }
                                    else -> {
                                        feedback = res.warnings.firstOrNull()
                                            ?: tr(isZh, "Could not redeem reset card.", "使用重置卡失败，请稍后重试。")
                                    }
                                }
                            }.onFailure { err ->
                                feedback = err.message ?: tr(isZh, "Request failed", "请求失败")
                            }
                            spending = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    textColor: Color,
    borderColor: Color,
    bgColor: Color,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = BorderStroke(0.5.dp, borderColor),
        modifier = if (onClick != null) {
            Modifier.clip(RoundedCornerShape(999.dp)).clickable(onClick = onClick)
        } else {
            Modifier
        },
    ) {
        Text(
            text = text,
            style = KettuType.tag.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
            color = textColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
