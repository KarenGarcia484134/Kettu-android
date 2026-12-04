package sh.kettu.android.ui.bots

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.BotComposerController
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionAnswers
import sh.kettu.android.app.SessionRef
import sh.kettu.android.app.resolveBotActiveModelLabel
import sh.kettu.android.app.resolveBotComposerOptions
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
import sh.kettu.android.ui.common.DropdownMenu
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.ImageViewerDialog
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuSegmentedControl
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.common.LinkConfirmationDialog
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.common.ViewerImage
import sh.kettu.android.ui.common.bottomSafeWithImePadding
import sh.kettu.android.ui.common.rememberBottomCornerMetrics
import sh.kettu.android.ui.common.shareImage
import sh.kettu.android.ui.composer.AttachmentPickMode
import sh.kettu.android.ui.composer.ComposerAttachmentCardsStrip
import sh.kettu.android.ui.composer.HorizontalFitOrCompact
import sh.kettu.android.ui.composer.ModelComposerPill
import sh.kettu.android.ui.composer.ModelPickerSheet
import sh.kettu.android.ui.composer.PlusSheetActionRow
import sh.kettu.android.ui.composer.QueuedPromptsStrip
import sh.kettu.android.ui.composer.UnsentMessagesStrip
import sh.kettu.android.ui.composer.readUriAttachment
import sh.kettu.android.ui.composer.rememberMultiAttachmentPickers
import sh.kettu.android.ui.genui.GenUiTimelineCard
import sh.kettu.android.ui.requests.RequestCodePreviewBox
import sh.kettu.android.ui.requests.RequestDock
import sh.kettu.android.ui.routines.RoutineChangeTimelineCard
import sh.kettu.android.ui.routines.routineChangeTargetSummary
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
import sh.kettu.kit.model.ActiveSpeed
import sh.kettu.kit.model.Attachment
import sh.kettu.kit.model.BotChannelView
import sh.kettu.kit.model.BotDispatchEntry
import sh.kettu.kit.model.BotRequest
import sh.kettu.kit.model.BotRequestSourceKind
import sh.kettu.kit.model.BotRequestStatus
import sh.kettu.kit.model.BotStatus
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.ConfigOption
import sh.kettu.kit.model.ConfigValue
import sh.kettu.kit.model.KettuLink
import sh.kettu.kit.model.LocalFileLink
import sh.kettu.kit.model.OpenRequests
import sh.kettu.kit.model.ProjectIcon
import sh.kettu.kit.model.QueuePresentationState
import sh.kettu.kit.model.QueuedPrompt
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.ToolEntry
import sh.kettu.kit.model.UnsentMessage
import sh.kettu.kit.model.activeSpeed
import sh.kettu.kit.model.shownEffortLabel
import sh.kettu.kit.model.switches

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
    var showWorkSheet by remember(bot.id) { mutableStateOf(false) }
    var workSheetInitialTab by remember(bot.id) { mutableStateOf(BotWorkbenchTab.Work) }
    var showChannelsSheet by remember(bot.id) { mutableStateOf(false) }
    var showEditorSheet by remember(bot.id) { mutableStateOf(false) }
    var showProjectsSheet by remember(bot.id) { mutableStateOf(false) }
    var showDeleteDialog by remember(bot.id) { mutableStateOf(false) }
    var showPlusSheet by remember(bot.id) { mutableStateOf(false) }
    var showModelPicker by remember(bot.id) { mutableStateOf(false) }
    var loadingModelOptions by remember(bot.id) { mutableStateOf(false) }
    var pendingExternalUrl by remember { mutableStateOf<String?>(null) }
    var viewingImages by remember { mutableStateOf<Pair<List<ViewerImage>, Int>?>(null) }

    fun handleBotLink(url: String) {
        val trimmed = url.trim()
        when {
            KettuLink.isKettuUri(trimmed) -> app.handleIncomingUri(Uri.parse(trimmed), preferredHostId = host.id)
            LocalFileLink.isExternalLink(trimmed) -> pendingExternalUrl = trimmed
            trimmed.isEmpty() || trimmed.startsWith("#") -> Unit
            else -> app.showToast(KettuStrings.t("Cannot open link"))
        }
    }

    // Pre-session composer controller (used before bot.mainSessionId exists).
    val botComposer = remember(host.id, bot.id) { BotComposerController(botId = bot.id, host = host) }
    DisposableEffect(botComposer) {
        onDispose { botComposer.dispose() }
    }
    val preSessionState by botComposer.state.collectAsState()

    val hasMainSession = sessionModel != null && sessionState != null
    val activeDraft = if (hasMainSession) sessionState!!.draft else preSessionState.draft
    val activeAttachments = if (hasMainSession) sessionState!!.attachments else preSessionState.attachments
    val activeUploading = if (hasMainSession) sessionState!!.uploading else preSessionState.uploading
    val activeAttachmentErrors = if (hasMainSession) sessionState!!.attachmentErrors else preSessionState.attachmentErrors
    val hasDraftPayload = if (hasMainSession) sessionState!!.hasDraftPayload else preSessionState.hasPayload

    val activeAgentId = sessionState?.sessionView?.agentId ?: sessionState?.summary?.agentId ?: bot.agentId
    val activeAgentDisplayName = remember(activeAgentId, hostState.agents) {
        hostState.agents.firstOrNull { it.id == activeAgentId }?.name
    }
    val resolvedModelOptions = remember(
        bot,
        sessionState?.configOptions,
        hostState.agentOptions,
        preSessionState.preSessionPicks,
    ) {
        resolveBotComposerOptions(
            bot = bot,
            sessionOptions = sessionState?.configOptions.orEmpty(),
            agentOptions = hostState.agentOptions,
            preSessionPicks = preSessionState.preSessionPicks,
        )
    }
    val activeModelLabel = remember(bot, resolvedModelOptions, activeAgentDisplayName) {
        resolveBotActiveModelLabel(
            bot = bot,
            options = resolvedModelOptions,
            agentDisplayName = activeAgentDisplayName,
        )
    }
    val activeSpeed = remember(resolvedModelOptions) { resolvedModelOptions.activeSpeed() }
    val effortOption = remember(resolvedModelOptions) {
        resolvedModelOptions.firstOrNull { it.category == ConfigOption.Category.THOUGHT_LEVEL && !it.isBoolean }
    }
    val ultracodeOn = remember(resolvedModelOptions) {
        resolvedModelOptions.switches().any {
            it.id.contains("ultra", ignoreCase = true) && (it.value as? ConfigValue.Bool)?.value == true
        }
    }
    val effortLabel = if (ultracodeOn) null else effortOption?.let(::shownEffortLabel)

    var queuePresentation by remember(bot.id, mainSessionId) {
        mutableStateOf(QueuePresentationState(expanded = false))
    }
    LaunchedEffect(sessionState?.queuedPrompts?.size ?: 0) {
        queuePresentation = queuePresentation.onQueueSizeChanged(sessionState?.queuedPrompts?.size ?: 0)
    }

    fun uploadPickedUris(uris: List<Uri>, mode: AttachmentPickMode) {
        if (uris.isEmpty()) return
        val appContext = context.applicationContext
        val loads: List<suspend () -> Triple<ByteArray, String, String>> = uris.map { uri ->
            suspend {
                withContext(Dispatchers.IO) { readUriAttachment(appContext, uri, mode) }
            }
        }
        val onAdded = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        if (sessionModel != null) {
            sessionModel.attachBatch(loads = loads, onAdded = onAdded)
        } else {
            botComposer.attachBatch(loads = loads, onAdded = onAdded)
        }
    }

    val attachmentPickers = rememberMultiAttachmentPickers(
        onImagesPicked = { uris -> uploadPickedUris(uris, AttachmentPickMode.IMAGE) },
        onFilesPicked = { uris -> uploadPickedUris(uris, AttachmentPickMode.FILE) },
        onLauncherUnavailable = { msg -> app.showToast(msg) },
    )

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

    fun sendBotMessage(steerNow: Boolean = false) {
        if (!hasDraftPayload || activeUploading > 0 || preSessionState.sending) return
        if (sessionModel != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            sessionModel.send(steerNow = steerNow)
        } else {
            botComposer.sendFirstMessage(
                onSuccess = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onFailure = { msg ->
                    app.showToast(msg)
                },
            )
        }
    }

    fun openModelPicker() {
        showModelPicker = true
        if (resolvedModelOptions.isEmpty() && host.isOnline && !loadingModelOptions) {
            loadingModelOptions = true
            scope.launch {
                host.refreshAgentOptions()
                loadingModelOptions = false
            }
        }
    }

    val mainPendingRequests = sessionState?.pendingRequests.orEmpty()
    val isMainRunning = sessionState?.isRunning == true || preSessionState.sending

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
            onOpenDetails = {
                workSheetInitialTab = BotWorkbenchTab.Details
                showWorkSheet = true
            },
            onOpenChannels = { showChannelsSheet = true },
            onOpenWorkDrawer = {
                workSheetInitialTab = BotWorkbenchTab.Work
                showWorkSheet = true
            },
            onEditBot = {
                if (!host.isOnline) {
                    app.showToast(KettuStrings.t("Computer is offline"))
                } else {
                    showEditorSheet = true
                }
            },
            onOpenProjects = {
                if (!host.isOnline) {
                    app.showToast(KettuStrings.t("Computer is offline"))
                } else {
                    showProjectsSheet = true
                }
            },
            onTogglePause = { host.setBotPaused(bot.id, !bot.paused) },
            onDeleteBot = {
                if (!host.isOnline) {
                    app.showToast(KettuStrings.t("Computer is offline"))
                } else {
                    showDeleteDialog = true
                }
            },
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
                SelectionContainer(modifier = Modifier.weight(1f)) {
                    Text(
                        text = KettuStrings.t("This Bot is paused and won't dispatch new work."),
                        style = KettuType.facts,
                        color = colors.warning,
                        maxLines = 2,
                    )
                }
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
                                            onLinkClick = ::handleBotLink,
                                            onCopied = { app.showToast(KettuStrings.t("Copied")) },
                                        )

                                        is ThreadEntry.Agent -> AgentReplyBlock(
                                            entry = entry.entry,
                                            sessionId = activeSid,
                                            host = host,
                                            highlightQuery = "",
                                            onLinkClick = ::handleBotLink,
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

                                        is ThreadEntry.RoutineChange -> RoutineChangeTimelineCard(
                                            entry = entry.entry,
                                            agentName = hostState.agents.firstOrNull { it.id == activeAgentId }?.name
                                                ?: activeAgentId,
                                            hostName = hostState.name,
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
                                            onOpenRoutine = { routineId ->
                                                onNavigate(AppRoute.RoutineDetail(host.id, routineId))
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
                    hostState = hostState,
                    onOpenRoutine = { routineId ->
                        onNavigate(AppRoute.RoutineDetail(host.id, routineId))
                    },
                )
            }
        } else {
            BotComposerBar(
                botName = bot.name,
                agentId = activeAgentId,
                modelLabel = activeModelLabel,
                activeSpeed = activeSpeed,
                effortLabel = effortLabel,
                ultracodeOn = ultracodeOn,
                text = activeDraft,
                onTextChange = { incoming ->
                    if (sessionModel != null) {
                        sessionModel.updateDraft(incoming)
                    } else {
                        botComposer.updateDraft(incoming)
                    }
                },
                attachments = activeAttachments,
                uploadingCount = activeUploading,
                attachmentErrors = activeAttachmentErrors,
                onRemoveAttachment = { attId ->
                    if (sessionModel != null) {
                        sessionModel.removeAttachment(attId)
                    } else {
                        botComposer.removeAttachment(attId)
                    }
                },
                onDismissAttachmentErrors = {
                    if (sessionModel != null) {
                        sessionModel.dismissAttachmentErrors()
                    } else {
                        botComposer.dismissAttachmentErrors()
                    }
                },
                hasMainSession = hasMainSession,
                hasDraftPayload = hasDraftPayload,
                sending = preSessionState.sending,
                isRunning = isMainRunning,
                isOnline = host.isOnline,
                replyInsteadBanner = sessionState?.replyInsteadMode == true && mainPendingRequests.isNotEmpty(),
                onBackToRequestCard = { sessionModel?.setReplyInstead(false) },
                unsentMessages = sessionState?.unsent.orEmpty(),
                onSendUnsentNow = { sessionModel?.flushOfflineOutbox() },
                onRetryUnsent = { sessionModel?.retryUnsent(it) },
                onEditUnsent = { sessionModel?.editUnsent(it) },
                onRemoveUnsent = { sessionModel?.removeUnsent(it) },
                queuedPrompts = sessionState?.queuedPrompts.orEmpty(),
                queuePaused = sessionState?.sessionView?.queuePaused == true,
                queueExpanded = queuePresentation.expanded,
                sendingQueuedPromptId = sessionState?.sendingQueuedPromptId,
                ownDeviceName = hostState.deviceName,
                sessionTitleLookup = { sid -> host.sessionSummary(sid)?.title },
                onToggleQueueExpanded = { queuePresentation = queuePresentation.toggle() },
                onCollapseQueue = { queuePresentation = queuePresentation.collapse() },
                onResumeQueue = { sessionModel?.resumeQueue() },
                onSendQueuedNow = { sessionModel?.sendQueuedNow(it) },
                onEditQueuedPrompt = { sessionModel?.editQueuedPrompt(it) },
                onRemoveQueuedPrompt = { sessionModel?.removeQueuedPrompt(it) },
                onOpenAttachMenu = {
                    if (!host.isOnline) {
                        app.showToast(KettuStrings.t("Computer is offline"))
                    } else {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showPlusSheet = true
                    }
                },
                onOpenModelPicker = ::openModelPicker,
                onSend = { steerNow -> sendBotMessage(steerNow = steerNow) },
                onStop = {
                    if (sessionModel != null) {
                        sessionModel.stopTurn()
                    } else {
                        mainSessionId?.let { sid ->
                            scope.launch { runCatching { host.client.cancel(sid) } }
                        }
                    }
                },
            )
        }
    }

    // Attachment plus sheet
    if (showPlusSheet) {
        BotAttachmentPlusSheet(
            onPickImages = {
                showPlusSheet = false
                attachmentPickers.pickImages()
            },
            onPickFiles = {
                showPlusSheet = false
                attachmentPickers.pickFiles()
            },
            onDismiss = { showPlusSheet = false },
        )
    }

    // Model picker sheet (scoped to this Bot conversation; never mutates global Bot settings)
    if (showModelPicker) {
        ModelPickerSheet(
            agentId = activeAgentId,
            host = host,
            options = resolvedModelOptions,
            running = isMainRunning,
            isOnline = host.isOnline,
            loading = loadingModelOptions,
            footerNote = KettuStrings.t("Applies to this conversation only"),
            onSetOption = { optId, value ->
                if (sessionModel != null) {
                    sessionModel.setConfigOption(optId, value)
                } else {
                    botComposer.pickPreSessionOption(
                        optionId = optId,
                        value = value,
                        agentId = activeAgentId,
                        agentOptions = hostState.agentOptions,
                    )
                }
            },
            onSwitchAgent = null,
            onDismiss = { showModelPicker = false },
        )
    }

    // Work ledger & details bottom sheet
    if (showWorkSheet) {
        BotWorkDrawerSheet(
            bot = bot,
            host = host,
            requests = botRequests,
            initialTab = workSheetInitialTab,
            activeModelLabel = activeModelLabel,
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
            onTogglePaused = { paused -> host.setBotPaused(bot.id, paused) },
            onEditBot = {
                showWorkSheet = false
                showEditorSheet = true
            },
            onOpenProjects = {
                showWorkSheet = false
                showProjectsSheet = true
            },
            onDeleteBot = {
                showWorkSheet = false
                showDeleteDialog = true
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

    if (showEditorSheet) {
        BotEditorSheet(
            app = app,
            initialHost = host,
            editingBot = bot,
            onSaved = { _, _ ->
                app.showToast(KettuStrings.t("Bot updated"))
            },
            onDismiss = { showEditorSheet = false },
        )
    }

    if (showProjectsSheet) {
        BotProjectsSheet(
            app = app,
            host = host,
            mode = BotProjectsSheetMode.Live(
                bot = bot,
                onSaved = { app.showToast(KettuStrings.t("Bot updated")) },
            ),
            onDismiss = { showProjectsSheet = false },
        )
    }

    if (showDeleteDialog) {
        BotDeleteConfirmDialog(
            bot = bot,
            host = host,
            onDeleted = {
                showDeleteDialog = false
                app.setBotPinned(host.id, bot.id, pinned = false)
                app.showToast(KettuStrings.t("Bot deleted"))
                onBack()
            },
            onDismiss = { showDeleteDialog = false },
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

private enum class BotWorkbenchTab { Work, Details }

@Composable
private fun BotChatTopBar(
    bot: BotView,
    host: HostModel,
    hostChannels: List<BotChannelView>,
    activeBadgeCount: Int,
    isOnline: Boolean,
    onBack: () -> Unit,
    onOpenDetails: () -> Unit,
    onOpenChannels: () -> Unit,
    onOpenWorkDrawer: () -> Unit,
    onEditBot: () -> Unit,
    onOpenProjects: () -> Unit,
    onTogglePause: () -> Unit,
    onDeleteBot: () -> Unit,
) {
    val colors = Palette.colors
    var moreMenuExpanded by remember { mutableStateOf(false) }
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

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenDetails)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
            }

            // External plugin channels configuration button
            val channelsLabel = KettuStrings.t("Channels")
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .semantics {
                        contentDescription = channelsLabel
                        role = Role.Button
                    }
                    .clip(CircleShape)
                    .background(colors.card)
                    .border(0.5.dp, colors.line, CircleShape)
                    .clickable(onClick = onOpenChannels),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Plug, size = 15.dp, tint = colors.ink)
            }

            // Work ledger drawer button; keep the active count badge outside the circular clip.
            val workDrawerLabel = KettuStrings.t("Bot workbench")
            Box(
                modifier = Modifier.size(36.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .semantics {
                            contentDescription = workDrawerLabel
                            role = Role.Button
                        }
                        .clip(CircleShape)
                        .background(colors.card)
                        .border(0.5.dp, colors.line, CircleShape)
                        .clickable(onClick = onOpenWorkDrawer),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Panel, size = 16.dp, tint = colors.ink)
                }
                if (activeBadgeCount > 0) {
                    AttentionCountBadge(
                        count = activeBadgeCount,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-4).dp),
                    )
                }
            }

            // Bot options overflow menu (Edit, Managed projects, Pause/Resume, Delete)
            val optionsLabel = KettuStrings.t("Bot options")
            Box {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .semantics {
                            contentDescription = optionsLabel
                            role = Role.Button
                        }
                        .clip(CircleShape)
                        .background(colors.card)
                        .border(0.5.dp, colors.line, CircleShape)
                        .clickable { moreMenuExpanded = true },
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.More, size = 16.dp, tint = colors.ink)
                }
                DropdownMenu(
                    expanded = moreMenuExpanded,
                    onDismissRequest = { moreMenuExpanded = false },
                    containerColor = colors.raised,
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = KettuStrings.t("Edit Bot"),
                                style = KettuType.buttonSmall,
                                color = colors.ink,
                            )
                        },
                        leadingIcon = { KettuIconView(icon = KettuIcon.Edit, size = 15.dp, tint = colors.ink2) },
                        enabled = isOnline,
                        onClick = {
                            moreMenuExpanded = false
                            onEditBot()
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = KettuStrings.t("Managed projects"),
                                style = KettuType.buttonSmall,
                                color = colors.ink,
                            )
                        },
                        leadingIcon = { KettuIconView(icon = KettuIcon.Folder, size = 15.dp, tint = colors.ink2) },
                        enabled = isOnline,
                        onClick = {
                            moreMenuExpanded = false
                            onOpenProjects()
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (bot.paused) KettuStrings.t("Resume Bot") else KettuStrings.t("Pause Bot"),
                                style = KettuType.buttonSmall,
                                color = colors.ink,
                            )
                        },
                        leadingIcon = {
                            KettuIconView(
                                icon = if (bot.paused) KettuIcon.Play else KettuIcon.Pause,
                                size = 15.dp,
                                tint = colors.ink2,
                            )
                        },
                        enabled = isOnline,
                        onClick = {
                            moreMenuExpanded = false
                            onTogglePause()
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = KettuStrings.t("Delete Bot"),
                                style = KettuType.buttonSmall,
                                color = colors.dangerStrong,
                            )
                        },
                        leadingIcon = {
                            KettuIconView(icon = KettuIcon.Trash, size = 15.dp, tint = colors.dangerStrong)
                        },
                        enabled = isOnline,
                        onClick = {
                            moreMenuExpanded = false
                            onDeleteBot()
                        },
                    )
                }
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
        is ThreadRequest.RoutineChange -> routineChangeTargetSummary(req.entry.action, req.entry.routine.name)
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
                softWrap = true,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (!previewText.isNullOrBlank()) {
                RequestCodePreviewBox(text = previewText.trim(), maxLines = 3)
            }

            // Thumb-zone actions: Approve, Reject, Open
            if (canDirectApprove) {
                KettuButton(
                    text = KettuStrings.t("Approve"),
                    icon = KettuIcon.Check,
                    style = KettuButtonStyle.Primary,
                    maxLines = Int.MAX_VALUE,
                    onClick = { onApprove(pendingRequest) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KettuButton(
                        text = KettuStrings.t("Reject"),
                        icon = KettuIcon.Close,
                        style = KettuButtonStyle.Danger,
                        maxLines = Int.MAX_VALUE,
                        onClick = { onReject(pendingRequest) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp),
                    )
                    KettuButton(
                        text = KettuStrings.t("Open"),
                        icon = KettuIcon.External,
                        style = KettuButtonStyle.Subtle,
                        maxLines = Int.MAX_VALUE,
                        onClick = onOpen,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp),
                    )
                }
            } else {
                KettuButton(
                    text = KettuStrings.t("Open session"),
                    icon = KettuIcon.External,
                    style = KettuButtonStyle.Primary,
                    maxLines = Int.MAX_VALUE,
                    onClick = onOpen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BotComposerBar(
    botName: String,
    agentId: String,
    modelLabel: String,
    activeSpeed: ActiveSpeed?,
    effortLabel: String?,
    ultracodeOn: Boolean,
    text: String,
    onTextChange: (String) -> Unit,
    attachments: List<Attachment>,
    uploadingCount: Int,
    attachmentErrors: List<String>,
    onRemoveAttachment: (String) -> Unit,
    onDismissAttachmentErrors: () -> Unit,
    hasMainSession: Boolean,
    hasDraftPayload: Boolean,
    sending: Boolean,
    isRunning: Boolean,
    isOnline: Boolean,
    replyInsteadBanner: Boolean,
    onBackToRequestCard: () -> Unit,
    unsentMessages: List<UnsentMessage>,
    onSendUnsentNow: () -> Unit,
    onRetryUnsent: (String) -> Unit,
    onEditUnsent: (String) -> Unit,
    onRemoveUnsent: (String) -> Unit,
    queuedPrompts: List<QueuedPrompt>,
    queuePaused: Boolean,
    queueExpanded: Boolean,
    sendingQueuedPromptId: String?,
    ownDeviceName: String?,
    sessionTitleLookup: (String) -> String?,
    onToggleQueueExpanded: () -> Unit,
    onCollapseQueue: () -> Unit,
    onResumeQueue: () -> Unit,
    onSendQueuedNow: (String) -> Unit,
    onEditQueuedPrompt: (QueuedPrompt) -> Unit,
    onRemoveQueuedPrompt: (QueuedPrompt) -> Unit,
    onOpenAttachMenu: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onSend: (steerNow: Boolean) -> Unit,
    onStop: () -> Unit,
) {
    val colors = Palette.colors
    val haptic = LocalHapticFeedback.current
    val cornerMetrics = rememberBottomCornerMetrics(minBottomWhenNoNavBar = 14.dp, baseHorizontal = 18.dp)
    var showSteerMenu by remember { mutableStateOf(false) }

    val uploading = uploadingCount > 0
    val canSendIdle = hasDraftPayload && !uploading && !sending && (isOnline || hasMainSession)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.tray)
            .bottomSafeWithImePadding(minBottomWhenNoNavBar = 14.dp),
    ) {
        HorizontalDivider(color = colors.line, thickness = 0.5.dp)

        // 1. Reply-instead banner to jump back to an active main-thread request card
        AnimatedVisibility(
            visible = replyInsteadBanner,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.attTint)
                    .clickable(onClick = onBackToRequestCard)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuIconView(icon = KettuIcon.Reply, size = 14.dp, tint = colors.att)
                Text(
                    text = KettuStrings.t("Replying instead of answering request"),
                    style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                    color = colors.att,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = KettuStrings.t("Back to card"),
                    style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.control,
                )
            }
        }

        // 2. Offline unsent outbox strip (when backing main session exists)
        AnimatedVisibility(
            visible = unsentMessages.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            UnsentMessagesStrip(
                messages = unsentMessages,
                isOnline = isOnline,
                onSendNow = onSendUnsentNow,
                onRetry = onRetryUnsent,
                onEdit = onEditUnsent,
                onRemove = onRemoveUnsent,
            )
        }

        // 3. Running turn queue strip (when backing main session has queued prompts)
        AnimatedVisibility(
            visible = queuedPrompts.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            QueuedPromptsStrip(
                prompts = queuedPrompts,
                paused = queuePaused,
                isRunning = isRunning,
                expanded = queueExpanded,
                imeVisible = cornerMetrics.imeVisible,
                sendingPromptId = sendingQueuedPromptId,
                ownDeviceName = ownDeviceName,
                sessionTitleLookup = sessionTitleLookup,
                onToggleExpanded = onToggleQueueExpanded,
                onCollapse = onCollapseQueue,
                onResumeQueue = onResumeQueue,
                onSendNow = onSendQueuedNow,
                onEditPrompt = onEditQueuedPrompt,
                onRemovePrompt = onRemoveQueuedPrompt,
            )
        }

        // 4. Rounded composer card matching the regular session ComposerTray tokens
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .padding(top = 8.dp, bottom = 6.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.composerCard)
                .border(0.5.dp, colors.line, RoundedCornerShape(18.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 4.1 Selected image thumbnails, file cards, upload progress, and validation errors
            ComposerAttachmentCardsStrip(
                attachments = attachments,
                uploadingCount = uploadingCount,
                errors = attachmentErrors,
                onRemoveAttachment = onRemoveAttachment,
                onDismissErrors = onDismissAttachmentErrors,
            )

            // 4.2 Adaptive multi-line text field
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 26.dp, max = 148.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (text.isEmpty()) {
                    val hint = when {
                        !isOnline && hasMainSession -> KettuStrings.t("Offline — messages queue until reconnected")
                        !isOnline -> KettuStrings.t("Computer is offline")
                        isRunning && hasMainSession -> KettuStrings.t("Queue a follow-up…")
                        else -> KettuStrings.tf("Message %@…", botName)
                    }
                    Text(
                        text = hint,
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
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 4.3 Bottom control row: + attachment button, model selector pill, send/queue/stop buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Leading + button (48dp touch target)
                val addLabel = KettuStrings.t("Add attachments")
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .alpha(if (isOnline) 1f else 0.45f)
                        .semantics {
                            contentDescription = addLabel
                            role = Role.Button
                        }
                        .clip(CircleShape)
                        .clickable(onClick = onOpenAttachMenu),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(colors.subtle),
                        contentAlignment = Alignment.Center,
                    ) {
                        KettuIconView(icon = KettuIcon.Plus, size = 16.dp, tint = colors.ink2)
                    }
                }

                // Middle model selector pill (reusing regular session ModelComposerPill)
                val pillsScroll = rememberScrollState()
                BoxWithConstraints(modifier = Modifier.weight(1f)) {
                    val availableWidth = maxWidth
                    val pillContent: @Composable (Boolean) -> Unit = { compactSpeed ->
                        ModelComposerPill(
                            agentId = agentId,
                            modelName = modelLabel,
                            activeSpeed = activeSpeed,
                            effortLabel = effortLabel,
                            ultracodeOn = ultracodeOn,
                            compactSpeed = compactSpeed,
                            onClick = onOpenModelPicker,
                            modifier = Modifier.alpha(if (isOnline) 1f else 0.6f),
                        )
                    }
                    if (activeSpeed?.isSelect == true) {
                        HorizontalFitOrCompact(
                            availableWidth = availableWidth,
                            modifier = Modifier.horizontalScroll(pillsScroll),
                            full = { pillContent(false) },
                            compact = { pillContent(true) },
                        )
                    } else {
                        Box(modifier = Modifier.horizontalScroll(pillsScroll)) {
                            pillContent(false)
                        }
                    }
                }

                // Trailing action controls: sending spinner, running queue/stop, or idle send
                when {
                    sending -> {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colors.control,
                            )
                        }
                    }
                    isRunning -> {
                        if (hasDraftPayload && !uploading && hasMainSession) {
                            val queueLabel = KettuStrings.t("Queue next")
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .semantics {
                                            contentDescription = queueLabel
                                            role = Role.Button
                                        }
                                        .clip(CircleShape)
                                        .combinedClickable(
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSend(false)
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                showSteerMenu = true
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(colors.control),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        KettuIconView(icon = KettuIcon.Queue, size = 16.dp, tint = Color.White)
                                    }
                                }
                                DropdownMenu(
                                    expanded = showSteerMenu,
                                    onDismissRequest = { showSteerMenu = false },
                                    modifier = Modifier.background(colors.raised),
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = KettuStrings.t("Queue next"),
                                                    style = KettuType.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                                                    color = colors.ink,
                                                )
                                                Text(
                                                    text = KettuStrings.t("Send after current turn finishes"),
                                                    style = KettuType.tag,
                                                    color = colors.ink3,
                                                )
                                            }
                                        },
                                        leadingIcon = { KettuIconView(icon = KettuIcon.Queue, size = 16.dp, tint = colors.control) },
                                        onClick = {
                                            showSteerMenu = false
                                            onSend(false)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = KettuStrings.t("Steer now"),
                                                    style = KettuType.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                                                    color = colors.fox,
                                                )
                                                Text(
                                                    text = KettuStrings.t("Interrupt and redirect this turn"),
                                                    style = KettuType.tag,
                                                    color = colors.ink3,
                                                )
                                            }
                                        },
                                        leadingIcon = { KettuIconView(icon = KettuIcon.Bolt, size = 16.dp, tint = colors.fox) },
                                        onClick = {
                                            showSteerMenu = false
                                            onSend(true)
                                        },
                                    )
                                }
                            }
                        }

                        val stopLabel = KettuStrings.t("Stop")
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .semantics {
                                    contentDescription = stopLabel
                                    role = Role.Button
                                }
                                .clip(CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onStop()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(colors.dangerStrong),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(11.dp)
                                        .clip(RoundedCornerShape(2.5.dp))
                                        .background(Color.White),
                                )
                            }
                        }
                    }
                    else -> {
                        val sendLabel = KettuStrings.t("Send")
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .semantics {
                                    contentDescription = sendLabel
                                    role = Role.Button
                                }
                                .clip(CircleShape)
                                .clickable(enabled = canSendIdle) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSend(false)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(if (canSendIdle) colors.control else colors.subtle),
                                contentAlignment = Alignment.Center,
                            ) {
                                KettuIconView(
                                    icon = KettuIcon.ArrowUp,
                                    size = 18.dp,
                                    tint = if (canSendIdle) Color.White else colors.disabled,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BotAttachmentPlusSheet(
    onPickImages: () -> Unit,
    onPickFiles: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.raised,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = KettuStrings.t("Add to message"),
                style = KettuType.section,
                color = colors.ink3,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
            PlusSheetActionRow(
                icon = KettuIcon.Image,
                title = KettuStrings.t("Photo library"),
                subtitle = KettuStrings.t("Attach photos from this device"),
                onClick = onPickImages,
            )
            PlusSheetActionRow(
                icon = KettuIcon.Attach,
                title = KettuStrings.t("Choose files"),
                subtitle = KettuStrings.t("Upload files to the host"),
                onClick = onPickFiles,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BotWorkDrawerSheet(
    bot: BotView,
    host: HostModel,
    requests: List<BotRequest>,
    initialTab: BotWorkbenchTab,
    activeModelLabel: String,
    resolveProjectIcon: (targetHostId: String?, projectPath: String?) -> ProjectIcon?,
    onOpenSession: (targetHostId: String?, sessionId: String) -> Unit,
    onDetachSession: (targetHostId: String?, sessionId: String) -> Unit,
    onRetryRequest: (String) -> Unit,
    onCancelRequest: (String) -> Unit,
    onArchiveDone: () -> Unit,
    onTogglePaused: (Boolean) -> Unit,
    onEditBot: () -> Unit,
    onOpenProjects: () -> Unit,
    onDeleteBot: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val hostState by host.state.collectAsState()
    val isOnline = hostState.linkVisual == HostLinkVisual.Online
    var tab by remember(bot.id, initialTab) { mutableStateOf(initialTab) }
    val doneCount = remember(requests) { requests.count { it.status.isTerminal } }
    val roleLineCount = remember(bot.roleMarkdown) {
        if (bot.roleMarkdown.isBlank()) 0 else bot.roleMarkdown.lines().size
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.desk,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BotAvatarView(
                    avatar = bot.avatar,
                    name = bot.name,
                    size = 34.dp,
                    botId = bot.id,
                    host = host,
                    status = bot.effectiveStatus,
                    showStatusDot = true,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = bot.name,
                        style = KettuType.navTitle,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitleParts = buildList {
                        if (bot.handle.isNotBlank()) add("@${bot.handle}")
                        add(hostState.name)
                    }
                    Text(
                        text = subtitleParts.joinToString(" · "),
                        style = KettuType.tag,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (tab == BotWorkbenchTab.Work && doneCount > 0 && isOnline) {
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

            KettuSegmentedControl(
                options = listOf(
                    BotWorkbenchTab.Work to KettuStrings.t("Dispatched work"),
                    BotWorkbenchTab.Details to KettuStrings.t("Details"),
                ),
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.fillMaxWidth(),
            )

            when (tab) {
                BotWorkbenchTab.Work -> {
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
                            contentPadding = PaddingValues(bottom = 22.dp),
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

                BotWorkbenchTab.Details -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "status-limits") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = KettuStrings.t("Status & limits"),
                                    style = KettuType.section,
                                    color = colors.ink3,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                KettuCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 16.dp,
                                    padding = PaddingValues(0.dp),
                                ) {
                                    BotDetailKvRow(
                                        label = KettuStrings.t("Active"),
                                        first = true,
                                        onClick = null,
                                    ) {
                                        KettuSwitch(
                                            checked = !bot.paused,
                                            enabled = isOnline,
                                            onCheckedChange = { active -> onTogglePaused(!active) },
                                        )
                                    }
                                    BotDetailKvRow(
                                        label = KettuStrings.t("Today's dispatches"),
                                        first = false,
                                        onClick = null,
                                    ) {
                                        Text(
                                            text = "${bot.todayCount} / ${bot.limits.maxDaily}",
                                            style = KettuType.facts,
                                            color = colors.ink3,
                                        )
                                    }
                                    BotDetailKvRow(
                                        label = KettuStrings.t("Concurrent ceiling"),
                                        first = false,
                                        onClick = null,
                                    ) {
                                        Text(
                                            text = "${bot.activeCount} / ${bot.limits.maxConcurrent}",
                                            style = KettuType.facts,
                                            color = colors.ink3,
                                        )
                                    }
                                    BotDetailKvRow(
                                        label = KettuStrings.t("Permission ceiling"),
                                        first = false,
                                        onClick = if (isOnline) onEditBot else null,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = permissionCeilingLabel(bot.scope.level),
                                                style = KettuType.facts,
                                                color = colors.ink,
                                            )
                                            if (isOnline) {
                                                KettuIconView(icon = KettuIcon.ChevronRight, size = 12.dp, tint = colors.faint)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "scope-instructions") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = KettuStrings.t("Scope & instructions"),
                                    style = KettuType.section,
                                    color = colors.ink3,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                KettuCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 16.dp,
                                    padding = PaddingValues(0.dp),
                                ) {
                                    BotDetailKvRow(
                                        label = KettuStrings.t("Managed projects"),
                                        first = true,
                                        onClick = if (isOnline) onOpenProjects else null,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = botManagedProjectsSummary(bot),
                                                style = KettuType.facts,
                                                color = colors.ink,
                                            )
                                            if (isOnline) {
                                                KettuIconView(icon = KettuIcon.ChevronRight, size = 12.dp, tint = colors.faint)
                                            }
                                        }
                                    }
                                    BotDetailKvRow(
                                        label = KettuStrings.t("Default model"),
                                        first = false,
                                        onClick = if (isOnline) onEditBot else null,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = activeModelLabel,
                                                style = KettuType.facts,
                                                color = colors.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (isOnline) {
                                                KettuIconView(icon = KettuIcon.ChevronRight, size = 12.dp, tint = colors.faint)
                                            }
                                        }
                                    }
                                    BotDetailKvRow(
                                        label = KettuStrings.t("Role instructions (ROLE.md)"),
                                        first = false,
                                        onClick = if (isOnline) onEditBot else null,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = if (roleLineCount > 0) {
                                                    KettuStrings.tf("^[%lld line](inflect: true)", roleLineCount)
                                                } else {
                                                    KettuStrings.t("Empty")
                                                },
                                                style = KettuType.facts,
                                                color = colors.ink3,
                                            )
                                            if (isOnline) {
                                                KettuIconView(icon = KettuIcon.ChevronRight, size = 12.dp, tint = colors.faint)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "details-actions") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                KettuButton(
                                    text = KettuStrings.t("Edit Bot"),
                                    icon = KettuIcon.Edit,
                                    style = KettuButtonStyle.Primary,
                                    enabled = isOnline,
                                    onClick = onEditBot,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                KettuButton(
                                    text = KettuStrings.t("Delete Bot"),
                                    icon = KettuIcon.Trash,
                                    style = KettuButtonStyle.Danger,
                                    enabled = isOnline,
                                    onClick = onDeleteBot,
                                    modifier = Modifier.fillMaxWidth(),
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
private fun BotDetailKvRow(
    label: String,
    first: Boolean,
    onClick: (() -> Unit)?,
    value: @Composable () -> Unit,
) {
    val colors = Palette.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!first) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = colors.lineSubtle,
                modifier = Modifier.padding(start = 14.dp),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = label,
                style = KettuType.body.copy(fontSize = 14.5.sp),
                color = colors.ink,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            value()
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
