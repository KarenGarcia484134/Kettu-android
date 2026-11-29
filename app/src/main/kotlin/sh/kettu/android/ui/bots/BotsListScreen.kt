package sh.kettu.android.ui.bots

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuMonoFont
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.settings.SettingsTopBar
import sh.kettu.kit.model.BotChannelView
import sh.kettu.kit.model.BotView

/** Aggregated Bot item paired with its owning Home Host state and installed plugin channels. */
internal data class ScopedBotItem(
    val host: HostModel,
    val hostState: HostUiState,
    val bot: BotView,
    val channels: List<BotChannelView>,
) {
    val stableKey: String get() = "${host.id}/${bot.id}"
}

/**
 * Bots directory screen supporting both the top-level Bots tab (`isTabRoot = true`,
 * filtered by the global computer selector and padded for the floating bottom bar)
 * and a pushed secondary route (`isTabRoot = false`, with back-arrow top bar).
 */
@Composable
fun BotsListScreen(
    app: AppModel,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
    isTabRoot: Boolean = false,
) {
    @Suppress("UNUSED_VARIABLE")
    val langVersion = LocalLanguageVersion.current
    val appState by app.state.collectAsState()
    val colors = Palette.colors

    val allHostPairs = appState.hosts.map { it to it.state.collectAsState().value }
    val scopedHostPairs = remember(allHostPairs, appState.hostFilter, isTabRoot) {
        val filterId = if (isTabRoot) appState.hostFilter else null
        if (filterId == null) allHostPairs else allHostPairs.filter { it.first.id == filterId }
    }
    val multiHost = scopedHostPairs.size > 1
    var channelsSheetTarget by remember { mutableStateOf<Pair<HostModel, BotView>?>(null) }

    val botItems = remember(scopedHostPairs) {
        val raw = scopedHostPairs.flatMap { (host, st) ->
            st.bots.map { bot ->
                ScopedBotItem(
                    host = host,
                    hostState = st,
                    bot = bot,
                    channels = st.botChannels,
                )
            }
        }
        val orderedIds = BotView.homeOrdered(raw.map { it.bot }).map { it.id }
        val rank = orderedIds.withIndex().associate { it.value to it.index }
        raw.sortedWith(
            compareBy<ScopedBotItem> { it.bot.homePriority }
                .thenByDescending { it.bot.needsYouCount }
                .thenByDescending { it.bot.sortTimestamp }
                .thenBy { rank[it.bot.id] ?: Int.MAX_VALUE },
        )
    }

    val activeCount = remember(botItems) { botItems.count { it.bot.activeCount > 0 || it.bot.needsYouCount > 0 } }
    val subtitle = when {
        botItems.isEmpty() -> null
        activeCount > 0 -> KettuStrings.tf("%lld bots · %lld active", botItems.size, activeCount)
        else -> KettuStrings.tf("%lld bots", botItems.size)
    }

    fun refreshVisibleHosts() {
        scopedHostPairs
            .filter { it.second.linkVisual == HostLinkVisual.Online }
            .forEach { it.first.scheduleRefresh() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isTabRoot) colors.app else colors.desk)
            .then(if (isTabRoot) Modifier else Modifier.navigationBarsPadding()),
    ) {
        if (isTabRoot) {
            // Inline tab-root header matching sibling primary tabs (KettuAppRoot draws top & bottom bars).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = KettuStrings.t("Bots"),
                        style = KettuType.pageTitle,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = KettuType.facts,
                            color = colors.ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(colors.card)
                        .border(0.5.dp, colors.line, CircleShape)
                        .clickable(onClick = ::refreshVisibleHosts),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Refresh, size = 15.dp, tint = colors.ink)
                }
            }
        } else {
            SettingsTopBar(
                title = KettuStrings.t("Bots"),
                subtitle = subtitle,
                onBack = onBack,
                trailing = {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(colors.card)
                            .border(0.5.dp, colors.line, CircleShape)
                            .clickable(onClick = ::refreshVisibleHosts),
                        contentAlignment = Alignment.Center,
                    ) {
                        KettuIconView(icon = KettuIcon.Refresh, size = 16.dp, tint = colors.ink)
                    }
                },
            )
        }

        if (botItems.isEmpty()) {
            BotsEmptyState(
                hasHosts = scopedHostPairs.isNotEmpty(),
                bottomPadding = if (isTabRoot) 108.dp else 24.dp,
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = if (isTabRoot) 8.dp else 14.dp,
                    bottom = if (isTabRoot) 112.dp else 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(botItems, key = { it.stableKey }) { item ->
                    BotDirectoryCard(
                        item = item,
                        showHostName = multiHost,
                        onOpenChat = { onNavigate(AppRoute.BotChat(item.host.id, item.bot.id)) },
                        onOpenChannels = { channelsSheetTarget = item.host to item.bot },
                        onTogglePaused = { paused ->
                            item.host.setBotPaused(item.bot.id, paused)
                        },
                    )
                }
            }
        }
    }

    channelsSheetTarget?.let { (targetHost, targetBot) ->
        BotChannelsSheet(
            app = app,
            host = targetHost,
            bot = targetBot,
            onNavigate = onNavigate,
            onDismiss = { channelsSheetTarget = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BotDirectoryCard(
    item: ScopedBotItem,
    showHostName: Boolean,
    onOpenChat: () -> Unit,
    onOpenChannels: () -> Unit,
    onTogglePaused: (Boolean) -> Unit,
) {
    val colors = Palette.colors
    val bot = item.bot
    val isOnline = item.hostState.linkVisual == HostLinkVisual.Online
    val boundChannels = remember(bot, item.channels) {
        resolvedBotChannels(bot, item.channels)
    }
    val dailyFraction = if (bot.limits.maxDaily > 0) {
        (bot.todayCount.toFloat() / bot.limits.maxDaily.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val dailyBarColor = when {
        dailyFraction >= 1f -> colors.limitBad
        dailyFraction >= 0.85f -> colors.limitWarn
        else -> colors.limitOk
    }

    KettuCard(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isOnline) 1f else 0.72f)
            .clickable(onClick = onOpenChat),
        cornerRadius = 16.dp,
        borderColor = if (bot.needsYouCount > 0) colors.attRing else colors.line,
        padding = PaddingValues(14.dp),
    ) {
        // Header row: avatar, name + @handle, agent/host meta, active/pause switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BotAvatarView(
                avatar = bot.avatar,
                name = bot.name,
                size = 44.dp,
                botId = bot.id,
                host = item.host,
                status = bot.effectiveStatus,
                showStatusDot = true,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = bot.name,
                        style = KettuType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (bot.handle.isNotBlank()) {
                        Text(
                            text = "@${bot.handle}",
                            style = KettuType.tag.copy(fontFamily = KettuMonoFont),
                            color = colors.ink3,
                            maxLines = 1,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    AgentMark(agentId = bot.agentId, size = 13.dp)
                    val agentName = item.hostState.agents.firstOrNull { it.id == bot.agentId }?.name ?: bot.agentId
                    val metaParts = buildList {
                        if (showHostName) add(item.hostState.name)
                        add(agentName)
                        if (bot.paused) add(KettuStrings.t("Paused"))
                    }
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = KettuType.facts,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            KettuSwitch(
                checked = !bot.paused,
                enabled = isOnline,
                onCheckedChange = { active -> onTogglePaused(!active) },
            )
        }

        // Description
        if (bot.description.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = bot.description,
                style = KettuType.facts,
                color = colors.ink2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Status counts & dynamically bound plugin channels
        val hasBadges = bot.needsYouCount > 0 || bot.activeCount > 0 || bot.pendingHostCount > 0 || boundChannels.isNotEmpty()
        if (hasBadges) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (bot.needsYouCount > 0) {
                    BotMetricPill(
                        text = KettuStrings.tf("%lld waiting", bot.needsYouCount),
                        bg = colors.attTint,
                        fg = colors.att,
                    )
                }
                if (bot.activeCount > 0) {
                    BotMetricPill(
                        text = KettuStrings.tf("%lld active", bot.activeCount),
                        bg = colors.primaryBg,
                        fg = colors.primaryInk,
                    )
                }
                if (bot.pendingHostCount > 0) {
                    BotMetricPill(
                        text = KettuStrings.tf("%lld waiting host", bot.pendingHostCount),
                        bg = colors.warningTint,
                        fg = colors.warning,
                    )
                }
                boundChannels.forEach { channel ->
                    BotChannelPill(
                        shortLabel = channel.displayShortLabel,
                        connectionState = channel.state,
                        showStateDot = true,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
        Spacer(Modifier.height(9.dp))

        // Footer: daily limit progress + Channels button + Chat entry
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = KettuStrings.tf(
                        "Today %lld / %lld · Concurrent %lld / %lld",
                        bot.todayCount,
                        bot.limits.maxDaily,
                        bot.activeCount,
                        bot.limits.maxConcurrent,
                    ),
                    style = KettuType.tag,
                    color = colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.ringTrack),
                ) {
                    if (dailyFraction > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(dailyFraction.coerceAtLeast(0.04f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(dailyBarColor),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.subtle)
                    .clickable(onClick = onOpenChannels)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                KettuIconView(icon = KettuIcon.Plug, size = 12.dp, tint = colors.ink2)
                Text(
                    text = KettuStrings.t("Channels"),
                    style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink2,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = KettuStrings.t("Chat"),
                    style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.control,
                )
                KettuIconView(icon = KettuIcon.ChevronRight, size = 14.dp, tint = colors.control)
            }
        }
    }
}

@Composable
private fun BotMetricPill(
    text: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = KettuType.tag.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun BotsEmptyState(
    hasHosts: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp = 24.dp,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = bottomPadding),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.card,
            border = BorderStroke(0.5.dp, colors.line),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(percent = 26))
                        .background(colors.subtle),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Bot, size = 26.dp, tint = colors.ink2)
                }
                Text(
                    text = KettuStrings.t("No Bots yet"),
                    style = KettuType.navTitle,
                    color = colors.ink,
                )
                Text(
                    text = if (hasHosts) {
                        KettuStrings.t("Create a Bot on Kettu Desktop to coordinate projects across computers or connect external channel plugins from Kettu Marketplace. Your Bots will appear here automatically.")
                    } else {
                        KettuStrings.t("Pair a computer running Kettu to chat with your Bots and approve work on the go.")
                    },
                    style = KettuType.facts,
                    color = colors.ink3,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
