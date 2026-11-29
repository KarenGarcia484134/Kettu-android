package sh.kettu.android.ui.bots

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionAnswers
import sh.kettu.android.app.SessionRef
import sh.kettu.android.app.waitingRequests
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuMonoFont
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AttentionCountBadge
import sh.kettu.android.ui.common.AttentionDot
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.ImageViewerDialog
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.LinkConfirmationDialog
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.common.ViewerImage
import sh.kettu.android.ui.common.bottomSafeWithImePadding
import sh.kettu.android.ui.common.shareImage
import sh.kettu.android.ui.genui.GenUiTimelineCard
import sh.kettu.android.ui.requests.RequestDock
import sh.kettu.android.ui.session.AgentReplyBlock
import sh.kettu.android.ui.session.ArtifactRow
import sh.kettu.android.ui.session.CompactionCard
import sh.kettu.android.ui.session.ControlNoteRow
import sh.kettu.android.ui.session.ConversationImage
import sh.kettu.android.ui.session.GitEventRow
import sh.kettu.android.ui.session.NoticeCard
import sh.kettu.android.ui.session.PluginDenialCard
import sh.kettu.android.ui.session.SessionTimelineItem
import sh.kettu.android.ui.session.SubagentCard
import sh.kettu.android.ui.session.TakeoverDivider
import sh.kettu.android.ui.session.TaskDeliveryCard
import sh.kettu.android.ui.session.ThreadRequestTimelineCard
import sh.kettu.android.ui.session.TurnEndRow
import sh.kettu.android.ui.session.TurnFooterRow
import sh.kettu.android.ui.session.UnsupportedRow
import sh.kettu.android.ui.session.UserMessageBubble
import sh.kettu.android.ui.session.WorkGroupRow
import sh.kettu.android.ui.session.WorkflowSuggestionTimelineCard
import sh.kettu.android.ui.session.buildViewerGallery
import sh.kettu.android.ui.session.groupSessionTimeline
import sh.kettu.android.ui.session.loadConversationImageBytes
import sh.kettu.android.ui.session.relativeToProject
import sh.kettu.kit.client.undoMemory
import sh.kettu.kit.client.undoSettingsChange
import sh.kettu.kit.model.BotChannelView
import sh.kettu.kit.model.BotDispatchEntry
import sh.kettu.kit.model.BotRequest
import sh.kettu.kit.model.BotRequestSourceKind
import sh.kettu.kit.model.BotRequestStatus
import sh.kettu.kit.model.BotStatus
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.OpenRequests
import sh.kettu.kit.model.ProjectIcon
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.ToolEntry

/** Pending work-session approval surfaced in the BotChatScreen bottom thumb-zone dock. */
private data class BotWorkApprovalItem(
    val key: String,
    val title: String,
    val projectName: String,
    val hostName: String,
    val targetHost: HostModel?,
    val workSessionId: String?,
    val sourceKind: BotRequestSourceKind?,
    val sourceLabel: String?,
    val summary: String?,
)

/**
 * Contact-style Bot coordinator chat screen:
 * - Top bar with 32dp Squircle avatar, live status + connected channel pills, work ledger button, and Pause/Resume.
 * - Reuses the host's main session thread when created (or clean prompt state before first message).
 * - Renders `bot_dispatch` entries as compact 2-line Dispatch Cards with tap-to-open and detach options.
 * - Floats a thumb-zone Approval Dock above the composer whenever any active `bot_work` request awaits approval.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotChatScreen(
    app: AppModel,
    host: HostModel,
    botId: String,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val langVersion = LocalLanguageVersion.current
    val colors = Palette.colors
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val appState by app.state.collectAsState()
    val hostState by host.state.collectAsState()
    val bot = remember(hostState.bots, botId) { hostState.bots.firstOrNull { it.id == botId } }

    if (bot == null) {
        BotMissingView(onBack = onBack)
        return
    }

    val hostChannels = hostState.botChannels
    val botRequests = remember(hostState.botRequests, bot.id) {
        hostState.botRequests.filter { it.botId == bot.id && it.archivedAt == null }
    }

    // Resolve main session model lazily once bot.mainSessionId exists.
    val mainSessionId = bot.mainSessionId
    val sessionModel = remember(host.id, mainSessionId) {
        mainSessionId?.let { host.sessionModel(it) }
    }
    if (sessionModel != null) {
        DisposableEffect(host.id, mainSessionId) {
            sessionModel.open()
            onDispose { sessionModel.close() }
        }
    }
    val sessionState = sessionModel?.state?.collectAsState()?.value

    // Resolve all paired hosts so cross-computer dispatches and approvals can target remote hosts.
    val allHostPairs = appState.hosts.map { it to it.state.collectAsState().value }
    fun resolveTargetHost(targetHostId: String?): HostModel? =
        if (targetHostId.isNullOrBlank()) host else app.hostById(targetHostId)

    fun resolveProjectIcon(targetHostId: String?, projectPath: String?): ProjectIcon? {
        if (projectPath.isNullOrBlank()) return null
        val targetHost = resolveTargetHost(targetHostId)
        val matchedState = allHostPairs.firstOrNull { it.first.id == targetHost?.id }?.second
            ?: targetHost?.state?.value
            ?: hostState
        return matchedState.projectIcon(projectPath)
    }

    // Collect waiting_user requests for this Bot for the bottom thumb-zone Approval Dock.
    val waitingWorkApprovals = remember(botRequests, allHostPairs, bot.id) {
        val out = mutableListOf<BotWorkApprovalItem>()
        val seenSessions = mutableSetOf<String>()
        for (req in botRequests) {
            if (req.status != BotRequestStatus.WaitingUser) continue
            val targetHost = resolveTargetHost(req.targetHostId)
            val sid = req.sessionId
            if (sid != null) seenSessions.add("${targetHost?.id ?: req.targetHostId ?: host.id}/$sid")
            out.add(
                BotWorkApprovalItem(
                    key = "req:${req.id}",
                    title = req.title.ifBlank { req.projectName.ifBlank { KettuStrings.t("Waiting for approval") } },
                    projectName = req.projectName.ifBlank { req.projectPath.substringAfterLast('/') },
                    hostName = req.targetHostName.ifBlank { targetHost?.state?.value?.name ?: hostState.name },
                    targetHost = targetHost,
                    workSessionId = sid,
                    sourceKind = req.source.kind,
                    sourceLabel = req.source.badgeLabel,
                    summary = req.summary,
                ),
            )
        }
        // Also surface any live bot_work session with pending permissions across paired hosts.
        for ((h, st) in allHostPairs) {
            for (s in st.sessions) {
                if (!s.isBotWork || s.bot?.botId != bot.id) continue
                if (s.prepared != null || st.isSessionArchived(s.id)) continue
                if (s.permissionCount <= 0) continue
                val key = "${h.id}/${s.id}"
                if (!seenSessions.add(key)) continue
                val proj = st.projects.firstOrNull { it.path == s.projectPath }?.name
                    ?: s.projectPath.substringAfterLast('/')
                out.add(
                    BotWorkApprovalItem(
                        key = "sess:$key",
                        title = s.title?.takeIf { it.isNotBlank() } ?: KettuStrings.t("Waiting for approval"),
                        projectName = proj,
                        hostName = st.name,
                        targetHost = h,
                        workSessionId = s.id,
                        sourceKind = s.bot?.sourceKind,
                        sourceLabel = s.bot?.let { resolveBotSessionSourceLabel(it, hostState.botRequests) },
                        summary = null,
                    ),
                )
            }
        }
        out
    }

    // Fetch open requests for pending work sessions so the Approval Dock can answer natively.
    val workOpenRequests = remember(bot.id) { mutableStateMapOf<String, OpenRequests>() }
    val approvalFetchKey = remember(waitingWorkApprovals) {
        waitingWorkApprovals.joinToString(";") {
            "${it.key}/${it.targetHost?.id}/${it.workSessionId}/${it.targetHost?.isOnline}"
        }
    }
    LaunchedEffect(approvalFetchKey) {
        coroutineScope {
            waitingWorkApprovals
                .filter { it.targetHost != null && it.workSessionId != null && it.targetHost.isOnline }
                .map { item ->
                    async {
                        val h = item.targetHost!!
                        val sid = item.workSessionId!!
                        runCatching { h.client.requests(sid) }.onSuccess { openReqs ->
                            workOpenRequests[item.key] = openReqs
                        }
                    }
                }
                .awaitAll()
        }
    }

    var approvalIndex by remember(bot.id) { mutableIntStateOf(0) }
    var draftText by remember(bot.id) { mutableStateOf("") }
    var sendingMain by remember(bot.id) { mutableStateOf(false) }
    var showWorkSheet by remember(bot.id) { mutableStateOf(false) }
    var showChannelsSheet by remember(bot.id) { mutableStateOf(false) }
    var pendingExternalUrl by remember { mutableStateOf<String?>(null) }
    var viewingImages by remember { mutableStateOf<Pair<List<ViewerImage>, Int>?>(null) }

    val expandedTools = remember(host.id, mainSessionId) { mutableStateMapOf<String, ToolEntry>() }
    var loadingToolIds by remember(host.id, mainSessionId) { mutableStateOf<Set<String>>(emptySet()) }

    val timelineItems = remember(sessionState?.entries, sessionState?.suggestions) {
        if (sessionState == null) {
            emptyList()
        } else {
            groupSessionTimeline(sessionState.entries, sessionState.suggestions)
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(timelineItems.size) {
        if (timelineItems.isNotEmpty()) {
            val target = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            listState.animateScrollToItem(target)
        }
    }

    fun openWorkSession(targetHostId: String?, workSessionId: String?) {
        if (workSessionId.isNullOrBlank()) return
        val targetHost = resolveTargetHost(targetHostId)
        if (targetHost != null) {
            onNavigate(AppRoute.Session(SessionRef(targetHost.id, workSessionId)))
        } else {
            app.showToast(KettuStrings.t("Target computer is not paired on this device."))
        }
    }

    fun sendBotMessage() {
        val text = draftText.trim()
        if (text.isEmpty() || sendingMain) return
        if (!host.isOnline) {
            app.showToast(KettuStrings.t("Computer is offline"))
            return
        }
        sendingMain = true
        draftText = ""
        scope.launch {
            host.sendBotMain(bot.id, text)
                .onSuccess {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                .onFailure { err ->
                    draftText = text
                    app.showToast(err.message ?: KettuStrings.t("Failed to send message"))
                }
            sendingMain = false
        }
    }

    val mainPendingRequests = sessionState?.pendingRequests.orEmpty()
    val isMainRunning = sessionState?.isRunning == true || sendingMain

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
    ) {
        // 1. Contact-style top bar
        BotChatTopBar(
            bot = bot,
            host = host,
            hostChannels = hostChannels,
            activeBadgeCount = botRequests.count { it.status.isWorking || it.status == BotRequestStatus.WaitingHost },
            isOnline = host.isOnline,
            onBack = onBack,
            onOpenChannels = { showChannelsSheet = true },
            onOpenWorkDrawer = { showWorkSheet = true },
            onTogglePause = { host.setBotPaused(bot.id, !bot.paused) },
        )

        // Paused banner with one-tap Resume
        if (bot.paused) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.warningTint)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuIconView(icon = KettuIcon.Pause, size = 14.dp, tint = colors.warning)
                Text(
                    text = KettuStrings.t("This Bot is paused and won't dispatch new work."),
                    style = KettuType.facts,
                    color = colors.warning,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                Text(
                    text = KettuStrings.t("Resume"),
                    style = KettuType.buttonSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.control,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = host.isOnline) { host.setBotPaused(bot.id, false) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        // 2. Main conversation thread or clean initial prompt view
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                mainSessionId == null -> {
                    BotEmptyChatView(
                        bot = bot,
                        host = host,
                        hostChannels = hostChannels,
                    )
                }
                sessionState == null || (sessionState.thread == null && sessionState.error == null) -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DotMatrix(size = 20.dp, color = colors.fox, animated = true)
                            Text(
                                text = KettuStrings.t("Opening conversation…"),
                                style = KettuType.facts,
                                color = colors.ink3,
                            )
                        }
                    }
                }
                timelineItems.isEmpty() -> {
                    BotEmptyChatView(
                        bot = bot,
                        host = host,
                        hostChannels = hostChannels,
                    )
                }
                else -> {
                    val activeSid = mainSessionId
                    val openImage: (ConversationImage, ByteArray?) -> Unit = { picked, preloadedBytes ->
                        viewingImages = buildViewerGallery(
                            entries = sessionState.entries,
                            expandedTools = expandedTools,
                            picked = picked,
                            preloadedFullBytes = preloadedBytes,
                            loadBytes = { item -> loadConversationImageBytes(host, activeSid, item) },
                        )
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 18.dp),
                    ) {
                        if (sessionState.hasOlder) {
                            item(key = "bot_load_older", contentType = "load_older") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(colors.subtle)
                                            .clickable(enabled = !sessionState.loadingOlder) {
                                                sessionModel?.loadOlderPage()
                                            }
                                            .padding(horizontal = 14.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        KettuIconView(icon = KettuIcon.ArrowUp, size = 12.dp, tint = colors.ink2)
                                        Text(
                                            text = KettuStrings.t("Load earlier messages"),
                                            style = KettuType.tag,
                                            color = colors.ink2,
                                        )
                                    }
                                }
                            }
                        }

                        items(
                            items = timelineItems,
                            key = { it.stableKey },
                            contentType = { it.contentType },
                        ) { item ->
                            when (item) {
                                is SessionTimelineItem.WorkGroup -> WorkGroupRow(
                                    group = item,
                                    sessionId = activeSid,
                                    projectFolder = "",
                                    host = host,
                                    expandedTools = expandedTools,
                                    loadingToolIds = loadingToolIds,
                                    onFetchFullTool = { entryId ->
                                        if (entryId !in loadingToolIds && host.isOnline) {
                                            loadingToolIds = loadingToolIds + entryId
                                            scope.launch {
                                                runCatching {
                                                    val json = host.client.entry(activeSid, entryId)
                                                    (ThreadEntry.fromJson(json) as? ThreadEntry.Tool)?.entry
                                                }.onSuccess { full ->
                                                    if (full != null) expandedTools[entryId] = full
                                                }
                                                loadingToolIds = loadingToolIds - entryId
                                            }
                                        }
                                    },
                                    onOpenFile = { _, _ -> },
                                    onOpenImage = openImage,
                                    onUndoMemory = { memId ->
                                        scope.launch {
                                            runCatching { host.client.undoMemory(activeSid, memId) }
                                                .onFailure { app.showToast(it.message ?: KettuStrings.t("Undo failed")) }
                                        }
                                    },
                                )

                                is SessionTimelineItem.WorkflowCard -> WorkflowSuggestionTimelineCard(
                                    suggestion = item.suggestion,
                                    host = host,
                                    onJumpToPendingRequest = {},
                                    onNavigate = onNavigate,
                                )

                                is SessionTimelineItem.TurnFooter -> TurnFooterRow(
                                    item = item,
                                    onCopied = { app.showToast(KettuStrings.t("Copied")) },
                                )

                                is SessionTimelineItem.Entry -> {
                                    when (val entry = item.entry) {
                                        is ThreadEntry.User -> UserMessageBubble(
                                            entry = entry.entry,
                                            sessionId = activeSid,
                                            host = host,
                                            highlightQuery = "",
                                            onOpenFile = {},
                                            onOpenImage = openImage,
                                            onCopied = { app.showToast(KettuStrings.t("Copied")) },
                                        )

                                        is ThreadEntry.Agent -> AgentReplyBlock(
                                            entry = entry.entry,
                                            sessionId = activeSid,
                                            host = host,
                                            highlightQuery = "",
                                            onLinkClick = { url -> pendingExternalUrl = url },
                                            onRunShellCommand = { _, _ -> },
                                            onOpenFile = {},
                                            onOpenImage = openImage,
                                            onAddAnnotation = { _, _ -> },
                                            onAskSideChat = { _ -> },
                                        )

                                        is ThreadEntry.BotDispatch -> BotDispatchCard(
                                            entry = entry.entry,
                                            projectIcon = resolveProjectIcon(
                                                entry.entry.targetHostId,
                                                entry.entry.projectPath,
                                            ),
                                            onOpenSession = entry.entry.sessionId?.let { sid ->
                                                { openWorkSession(entry.entry.targetHostId, sid) }
                                            },
                                            onDetachSession = entry.entry.sessionId?.let { sid ->
                                                {
                                                    val targetHost = resolveTargetHost(entry.entry.targetHostId) ?: host
                                                    targetHost.detachBotSession(sid) {
                                                        app.showToast(KettuStrings.t("Detached to normal session"))
                                                    }
                                                }
                                            },
                                            onRetry = { host.retryPendingBotRequest(entry.entry.requestId) },
                                            onCancel = { host.cancelBotRequest(entry.entry.requestId) },
                                        )

                                        is ThreadEntry.BotHandoff -> BotHandoffRow(
                                            entry = entry.entry,
                                            onOpenBot = {
                                                onNavigate(AppRoute.BotChat(host.id, entry.entry.botId))
                                            },
                                        )

                                        is ThreadEntry.BotChange -> BotChangeTimelineCard(
                                            entry = entry.entry,
                                            onJumpToPending = if (entry.entry.outcome == null) {
                                                {
                                                    val idx = mainPendingRequests.indexOfFirst { it.id == entry.id }
                                                    if (idx >= 0) {
                                                        sessionModel.setActiveRequestIndex(idx)
                                                        sessionModel.setReplyInstead(false)
                                                    }
                                                }
                                            } else {
                                                null
                                            },
                                        )

                                        is ThreadEntry.Subagent -> SubagentCard(
                                            entry = entry.entry,
                                            host = host,
                                            sessions = hostState.sessions,
                                            onNavigate = onNavigate,
                                        )

                                        is ThreadEntry.Takeover -> TakeoverDivider(
                                            entry = entry.entry,
                                            agentName = hostState.agents.firstOrNull { it.id == entry.entry.agentId }?.name
                                                ?: entry.entry.agentId,
                                        )

                                        is ThreadEntry.Compaction -> CompactionCard(entry.entry)

                                        is ThreadEntry.Notice -> NoticeCard(
                                            entry = entry.entry,
                                            onRetry = { sessionModel?.retryTurn() },
                                        )

                                        is ThreadEntry.ControlNote -> ControlNoteRow(entry.entry)

                                        is ThreadEntry.Git -> GitEventRow(
                                            entry = entry.entry,
                                            onOpenUrl = { url -> pendingExternalUrl = url },
                                        )

                                        is ThreadEntry.Artifact -> ArtifactRow(
                                            entry = entry.entry,
                                            host = host,
                                            onNavigate = onNavigate,
                                        )

                                        is ThreadEntry.TaskDelivery -> TaskDeliveryCard(
                                            entry = entry.entry,
                                            host = host,
                                            projectFolder = "",
                                            onNavigate = onNavigate,
                                            onOpenUrl = { url -> pendingExternalUrl = url },
                                        )

                                        is ThreadEntry.PluginDenial -> PluginDenialCard(entry.entry)
                                        is ThreadEntry.GenUi -> GenUiTimelineCard(
                                            entry = entry.entry,
                                            sessionId = activeSid,
                                            host = host,
                                            isOnline = host.isOnline,
                                            onOpenArtifact = { artifactId ->
                                                onNavigate(AppRoute.Artifact(host.id, artifactId))
                                            },
                                            onToast = { app.showToast(it) },
                                        )
                                        is ThreadEntry.TurnEnd -> TurnEndRow(entry.entry)
                                        is ThreadEntry.Unsupported -> UnsupportedRow(entry.kind)

                                        is ThreadEntry.Tool,
                                        is ThreadEntry.DeviceAccess,
                                        is ThreadEntry.ProjectMcp,
                                        is ThreadEntry.HostRequest,
                                        is ThreadEntry.Memory,
                                        is ThreadEntry.ControlAsk,
                                        is ThreadEntry.ProjectHooks,
                                        is ThreadEntry.ProblemReport,
                                        is ThreadEntry.MarketPublish,
                                        is ThreadEntry.SettingsChange,
                                        is ThreadEntry.SurfaceAccess,
                                        -> ThreadRequestTimelineCard(
                                            entry = entry,
                                            onJumpToPendingRequest = { reqId ->
                                                val idx = mainPendingRequests.indexOfFirst { it.id == reqId }
                                                if (idx >= 0) {
                                                    sessionModel.setActiveRequestIndex(idx)
                                                    sessionModel.setReplyInstead(false)
                                                }
                                            },
                                            onUndoMemory = { memId ->
                                                scope.launch {
                                                    runCatching { host.client.undoMemory(activeSid, memId) }
                                                }
                                            },
                                            onUndoSettings = { entryId ->
                                                scope.launch {
                                                    runCatching { host.client.undoSettingsChange(activeSid, entryId) }
                                                }
                                            },
                                        )

                                        is ThreadEntry.Thought,
                                        is ThreadEntry.Plan,
                                        -> Unit
                                    }
                                }
                            }
                        }

                        if (isMainRunning && mainPendingRequests.isEmpty()) {
                            item(key = "bot_working_footer", contentType = "working_footer") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    DotMatrix(size = 13.dp, color = colors.fox, animated = true)
                                    Text(
                                        text = KettuStrings.t("Working…"),
                                        style = KettuType.facts,
                                        color = colors.threadMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Bottom thumb-zone Approval Dock for active bot_work waiting_user requests
        AnimatedVisibility(
            visible = waitingWorkApprovals.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            if (waitingWorkApprovals.isNotEmpty()) {
                val safeIdx = approvalIndex.coerceIn(0, waitingWorkApprovals.lastIndex)
                val currentItem = waitingWorkApprovals[safeIdx]
                BotWorkApprovalDock(
                    items = waitingWorkApprovals,
                    activeIndex = safeIdx,
                    openRequests = workOpenRequests[currentItem.key],
                    onSelectIndex = { approvalIndex = it },
                    onApprove = { req ->
                        val target = currentItem.targetHost
                        val sid = currentItem.workSessionId
                        if (target != null && sid != null && req != null) {
                            target.answers.answer(sid, req, "allow_once") {
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                            }
                        } else {
                            openWorkSession(currentItem.targetHost?.id, sid)
                        }
                    },
                    onReject = { req ->
                        val target = currentItem.targetHost
                        val sid = currentItem.workSessionId
                        if (target != null && sid != null && req != null) {
                            target.answers.answer(sid, req, "reject_once") {
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                            }
                        } else {
                            openWorkSession(currentItem.targetHost?.id, sid)
                        }
                    },
                    onOpen = {
                        openWorkSession(currentItem.targetHost?.id, currentItem.workSessionId)
                    },
                )
            }
        }

        // 4. Main-thread pending RequestDock (e.g. bot_change confirmation) or Bot Composer
        if (mainPendingRequests.isNotEmpty() && sessionModel != null && sessionState != null && !sessionState.replyInsteadMode) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.tray)
                    .bottomSafeWithImePadding(minBottomWhenNoNavBar = 14.dp)
                    .padding(bottom = 4.dp),
            ) {
                RequestDock(
                    requests = mainPendingRequests,
                    activeIndex = sessionState.activeRequestIndex.coerceIn(0, mainPendingRequests.lastIndex),
                    onSelectIndex = { sessionModel.setActiveRequestIndex(it) },
                    replyInstead = sessionState.replyInsteadMode,
                    onToggleReplyInstead = { sessionModel.setReplyInstead(it) },
                    onAnswer = { req, decision, payload ->
                        sessionModel.answerRequest(req, decision, payload) {
                            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        }
                    },
                    failure = { req -> sessionState.answers.failure(req) },
                )
            }
        } else {
            BotComposerBar(
                botName = bot.name,
                text = draftText,
                onTextChange = { draftText = it },
                sending = sendingMain,
                isRunning = isMainRunning,
                isOnline = host.isOnline,
                onSend = ::sendBotMessage,
                onStop = {
                    mainSessionId?.let { sid ->
                        scope.launch { runCatching { host.client.cancel(sid) } }
                    }
                },
            )
        }
    }

    // Work ledger bottom sheet
    if (showWorkSheet) {
        BotWorkDrawerSheet(
            bot = bot,
            host = host,
            requests = botRequests,
            resolveProjectIcon = ::resolveProjectIcon,
            onOpenSession = { targetHostId, sid ->
                showWorkSheet = false
                openWorkSession(targetHostId, sid)
            },
            onDetachSession = { targetHostId, sid ->
                val targetHost = resolveTargetHost(targetHostId) ?: host
                targetHost.detachBotSession(sid) {
                    app.showToast(KettuStrings.t("Detached to normal session"))
                }
            },
            onRetryRequest = { host.retryPendingBotRequest(it) },
            onCancelRequest = { host.cancelBotRequest(it) },
            onArchiveDone = {
                host.archiveDoneBotRequests(bot.id) { archived ->
                    if (archived > 0) {
                        app.showToast(KettuStrings.tf("Archived %lld completed tasks", archived))
                    }
                }
            },
            onDismiss = { showWorkSheet = false },
        )
    }

    if (showChannelsSheet) {
        BotChannelsSheet(
            app = app,
            host = host,
            bot = bot,
            onNavigate = onNavigate,
            onDismiss = { showChannelsSheet = false },
        )
    }

    pendingExternalUrl?.let { url ->
        LinkConfirmationDialog(
            url = url,
            onConfirm = {
                pendingExternalUrl = null
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.onFailure {
                    app.showToast(KettuStrings.t("Cannot open link"))
                }
            },
            onDismiss = { pendingExternalUrl = null },
        )
    }

    viewingImages?.let { (gallery, startIdx) ->
        ImageViewerDialog(
            images = gallery,
            startIndex = startIdx,
            title = KettuStrings.t("Image"),
            onShare = { bytes, mimeType ->
                scope.launch { shareImage(context, bytes, mimeType) }
            },
            onDismiss = { viewingImages = null },
        )
    }
}

@Composable
private fun BotChatTopBar(
    bot: BotView,
    host: HostModel,
    hostChannels: List<BotChannelView>,
    activeBadgeCount: Int,
    isOnline: Boolean,
    onBack: () -> Unit,
    onOpenChannels: () -> Unit,
    onOpenWorkDrawer: () -> Unit,
    onTogglePause: () -> Unit,
) {
    val colors = Palette.colors
    val channels = remember(bot, hostChannels) { resolvedBotChannels(bot, hostChannels) }
    val statusText = when (bot.effectiveStatus) {
        BotStatus.NEEDS_YOU -> KettuStrings.tf("%lld waiting for approval", bot.needsYouCount.coerceAtLeast(1))
        BotStatus.RUNNING -> KettuStrings.tf("%lld active", bot.activeCount.coerceAtLeast(1))
        BotStatus.PAUSED -> KettuStrings.t("Paused")
        BotStatus.IDLE -> KettuStrings.t("Ready")
    }
    val statusColor = when (bot.effectiveStatus) {
        BotStatus.NEEDS_YOU -> colors.att
        BotStatus.RUNNING -> colors.primaryInk
        BotStatus.PAUSED -> colors.warning
        BotStatus.IDLE -> colors.ink3
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.app)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.card)
                    .border(0.5.dp, colors.line, CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Back, size = 18.dp, tint = colors.ink)
            }

            BotAvatarView(
                avatar = bot.avatar,
                name = bot.name,
                size = 32.dp,
                botId = bot.id,
                host = host,
                status = bot.effectiveStatus,
                showStatusDot = true,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = bot.name,
                    style = KettuType.rowTitle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = statusText,
                        style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    channels.take(3).forEach { channel ->
                        BotChannelPill(
                            shortLabel = channel.displayShortLabel,
                            connectionState = channel.state,
                            showStateDot = true,
                        )
                    }
                }
            }

            // External plugin channels configuration button
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.card)
                    .border(0.5.dp, colors.line, CircleShape)
                    .clickable(onClick = onOpenChannels),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Plug, size = 15.dp, tint = colors.ink)
            }

            // Work ledger drawer button with active badge
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.card)
                    .border(0.5.dp, colors.line, CircleShape)
                    .clickable(onClick = onOpenWorkDrawer),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Panel, size = 16.dp, tint = colors.ink)
                if (activeBadgeCount > 0) {
                    Box(modifier = Modifier.align(Alignment.TopEnd)) {
                        AttentionCountBadge(count = activeBadgeCount)
                    }
                }
            }

            // Pause / Resume action button
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (bot.paused) colors.primaryBg else colors.card)
                    .border(0.5.dp, if (bot.paused) colors.control else colors.line, CircleShape)
                    .clickable(enabled = isOnline, onClick = onTogglePause),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(
                    icon = if (bot.paused) KettuIcon.Play else KettuIcon.Pause,
                    size = 15.dp,
                    tint = if (bot.paused) colors.primaryInk else colors.ink,
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BotEmptyChatView(
    bot: BotView,
    host: HostModel,
    hostChannels: List<BotChannelView>,
) {
    val colors = Palette.colors
    val channels = remember(bot, hostChannels) { resolvedBotChannels(bot, hostChannels) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BotAvatarView(
                avatar = bot.avatar,
                name = bot.name,
                size = 64.dp,
                botId = bot.id,
                host = host,
                status = bot.effectiveStatus,
                showStatusDot = true,
            )
            Text(
                text = bot.name,
                style = KettuType.navTitle,
                color = colors.ink,
            )
            if (bot.handle.isNotBlank()) {
                Text(
                    text = "@${bot.handle}",
                    style = KettuType.facts.copy(fontFamily = KettuMonoFont),
                    color = colors.ink3,
                )
            }
            if (bot.description.isNotBlank()) {
                Text(
                    text = bot.description,
                    style = KettuType.facts,
                    color = colors.ink2,
                    textAlign = TextAlign.Center,
                )
            }
            if (channels.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    channels.forEach { channel ->
                        BotChannelPill(
                            shortLabel = channel.displayShortLabel,
                            connectionState = channel.state,
                            showStateDot = true,
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = KettuStrings.t("Send a message to start coordinating tasks across your computers."),
                style = KettuType.facts,
                color = colors.ink3,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Floating thumb-zone Approval Dock surfaced above the Bot composer whenever any active
 * `bot_work` request is in `waiting_user` state.
 */
@Composable
private fun BotWorkApprovalDock(
    items: List<BotWorkApprovalItem>,
    activeIndex: Int,
    openRequests: OpenRequests?,
    onSelectIndex: (Int) -> Unit,
    onApprove: (ThreadRequest?) -> Unit,
    onReject: (ThreadRequest?) -> Unit,
    onOpen: () -> Unit,
) {
    val colors = Palette.colors
    val item = items[activeIndex.coerceIn(0, items.lastIndex)]
    val targetAnswersMap = item.targetHost?.answers?.state?.collectAsState()?.value.orEmpty()
    val sessionAnswers = item.workSessionId?.let { targetAnswersMap[it] } ?: SessionAnswers()
    val pendingRequest = remember(openRequests, sessionAnswers) {
        val waiting = openRequests?.entries?.let { entries ->
            waitingRequests(entries.map { ThreadEntry.fromJson(it) })
        }.orEmpty()
        sessionAnswers.showing(waiting).firstOrNull()
    }
    val canDirectApprove = item.targetHost?.isOnline == true &&
        pendingRequest is ThreadRequest.Permission

    val previewText = when (val req = pendingRequest) {
        is ThreadRequest.Permission -> req.tool.rawInput?.takeIf { it.isNotBlank() }
            ?: req.tool.description?.takeIf { it.isNotBlank() }
            ?: req.tool.title
        is ThreadRequest.Questions -> req.questions.firstOrNull()?.question
        is ThreadRequest.PlanApproval -> KettuStrings.t("Plan waiting for approval")
        is ThreadRequest.GenUi -> req.entry.title.ifBlank { KettuStrings.t("Interactive UI waiting") }
        else -> item.summary
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.attRing),
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header: dot + Waiting for approval + host/project + source badge + pager
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AttentionDot(size = 8.dp)
                Text(
                    text = listOfNotNull(
                        KettuStrings.t("Waiting for approval"),
                        item.hostName.takeIf { it.isNotBlank() },
                        item.projectName.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.att,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                item.sourceKind?.takeIf { it.isExternal }?.let { src ->
                    BotSourceTag(kind = src, label = item.sourceLabel)
                }
                if (items.size > 1) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .clickable { onSelectIndex((activeIndex - 1 + items.size) % items.size) },
                            contentAlignment = Alignment.Center,
                        ) {
                            KettuIconView(icon = KettuIcon.ChevronLeft, size = 13.dp, tint = colors.ink2)
                        }
                        Text(
                            text = "${activeIndex + 1}/${items.size}",
                            style = KettuType.tag,
                            color = colors.ink3,
                        )
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .clickable { onSelectIndex((activeIndex + 1) % items.size) },
                            contentAlignment = Alignment.Center,
                        ) {
                            KettuIconView(icon = KettuIcon.ChevronRight, size = 13.dp, tint = colors.ink2)
                        }
                    }
                }
            }

            Text(
                text = item.title,
                style = KettuType.rowTitle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (!previewText.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.subtle)
                        .border(0.5.dp, colors.line, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = previewText.trim(),
                        style = KettuType.code.copy(fontSize = 11.5.sp),
                        color = colors.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Thumb-zone actions: Approve, Reject, Open
            if (canDirectApprove) {
                KettuButton(
                    text = KettuStrings.t("Approve"),
                    icon = KettuIcon.Check,
                    style = KettuButtonStyle.Primary,
                    compact = true,
                    onClick = { onApprove(pendingRequest) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KettuButton(
                        text = KettuStrings.t("Reject"),
                        icon = KettuIcon.Close,
                        style = KettuButtonStyle.Subtle,
                        compact = true,
                        onClick = { onReject(pendingRequest) },
                        modifier = Modifier.weight(1f),
                    )
                    KettuButton(
                        text = KettuStrings.t("Open"),
                        icon = KettuIcon.External,
                        style = KettuButtonStyle.Subtle,
                        compact = true,
                        onClick = onOpen,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                KettuButton(
                    text = KettuStrings.t("Open session"),
                    icon = KettuIcon.External,
                    style = KettuButtonStyle.Primary,
                    compact = true,
                    onClick = onOpen,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun BotComposerBar(
    botName: String,
    text: String,
    onTextChange: (String) -> Unit,
    sending: Boolean,
    isRunning: Boolean,
    isOnline: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val colors = Palette.colors
    val cardShape = RoundedCornerShape(20.dp)
    val canSend = text.isNotBlank() && isOnline && !sending

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.tray)
            .bottomSafeWithImePadding(minBottomWhenNoNavBar = 10.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = cardShape,
            color = colors.composerCard,
            border = BorderStroke(0.5.dp, colors.line),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 34.dp, max = 120.dp)
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = KettuStrings.tf("Message %@…", botName),
                            style = KettuType.body,
                            color = colors.faint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = KettuType.body.copy(color = colors.ink),
                        cursorBrush = SolidColor(colors.control),
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                when {
                    sending -> {
                        Box(
                            modifier = Modifier.size(34.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colors.control,
                            )
                        }
                    }
                    isRunning && text.isBlank() -> {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colors.inkFill)
                                .clickable(onClick = onStop),
                            contentAlignment = Alignment.Center,
                        ) {
                            KettuIconView(icon = KettuIcon.Stop, size = 14.dp, tint = colors.onFill)
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (canSend) colors.control else colors.lineStrong)
                                .clickable(enabled = canSend, onClick = onSend),
                            contentAlignment = Alignment.Center,
                        ) {
                            KettuIconView(icon = KettuIcon.ArrowUp, size = 17.dp, tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BotWorkDrawerSheet(
    bot: BotView,
    host: HostModel,
    requests: List<BotRequest>,
    resolveProjectIcon: (targetHostId: String?, projectPath: String?) -> ProjectIcon?,
    onOpenSession: (targetHostId: String?, sessionId: String) -> Unit,
    onDetachSession: (targetHostId: String?, sessionId: String) -> Unit,
    onRetryRequest: (String) -> Unit,
    onCancelRequest: (String) -> Unit,
    onArchiveDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val doneCount = remember(requests) { requests.count { it.status.isTerminal } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = KettuStrings.t("Dispatched work"),
                    style = KettuType.navTitle,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                if (doneCount > 0 && host.isOnline) {
                    Text(
                        text = KettuStrings.t("Archive done"),
                        style = KettuType.buttonSmall.copy(fontWeight = FontWeight.Medium),
                        color = colors.control,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onArchiveDone)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            if (requests.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = KettuStrings.t("No active dispatches yet."),
                        style = KettuType.facts,
                        color = colors.ink3,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(requests, key = { it.id }) { req ->
                        val asEntry = BotDispatchEntry(
                            id = req.id,
                            requestId = req.id,
                            botId = req.botId,
                            title = req.title,
                            targetHostId = req.targetHostId,
                            targetHostName = req.targetHostName,
                            targetPlatform = req.targetPlatform,
                            projectPath = req.projectPath,
                            projectName = req.projectName,
                            agentId = req.agentId,
                            model = req.model,
                            branch = req.branch,
                            scope = req.scope,
                            sessionId = req.sessionId,
                            status = req.status,
                            sourceKind = req.source.kind,
                            sourceLabel = req.source.badgeLabel ?: req.source.senderLabel,
                            repliedAt = req.source.repliedAt,
                            summary = req.summary,
                            error = req.error,
                        )
                        BotDispatchCard(
                            entry = asEntry,
                            projectIcon = resolveProjectIcon(req.targetHostId, req.projectPath),
                            onOpenSession = req.sessionId?.let { sid ->
                                { onOpenSession(req.targetHostId, sid) }
                            },
                            onDetachSession = req.sessionId?.let { sid ->
                                { onDetachSession(req.targetHostId, sid) }
                            },
                            onRetry = { onRetryRequest(req.id) },
                            onCancel = { onCancelRequest(req.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BotMissingView(onBack: () -> Unit) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
    ) {
        sh.kettu.android.ui.settings.SettingsTopBar(
            title = KettuStrings.t("Bot"),
            onBack = onBack,
        )
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KettuIconView(icon = KettuIcon.Bot, size = 32.dp, tint = colors.ink3)
                Text(
                    text = KettuStrings.t("This Bot is no longer available."),
                    style = KettuType.body,
                    color = colors.ink2,
                )
                KettuButton(
                    text = KettuStrings.t("Back"),
                    style = KettuButtonStyle.Subtle,
                    onClick = onBack,
                )
            }
        }
    }
}
