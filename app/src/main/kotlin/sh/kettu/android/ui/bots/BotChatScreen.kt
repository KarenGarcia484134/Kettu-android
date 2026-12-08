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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.BotComposerController
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.MarketTabKind
import sh.kettu.android.app.SessionAnswers
import sh.kettu.android.app.SessionRef
import sh.kettu.android.app.resolveBotActiveModelLabel
import sh.kettu.android.app.resolveBotComposerOptions
import sh.kettu.android.app.resolveBotModeOption
import sh.kettu.android.app.waitingRequests
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.composer.ComposerActionControls
import sh.kettu.android.ui.composer.ComposerFooterMetric
import sh.kettu.android.ui.composer.ComposerFooterMetricsRow
import sh.kettu.android.ui.composer.ComposerFooterMetricsTier
import sh.kettu.android.ui.composer.ComposerModeIconButton
import sh.kettu.android.ui.composer.ComposerPlusButton
import sh.kettu.android.ui.composer.HostSystemIconWithSignal
import sh.kettu.android.ui.composer.PermissionModeSheet
import sh.kettu.android.ui.composer.SessionInfoSheet
import sh.kettu.android.ui.composer.TrayConnectionBadge
import sh.kettu.android.ui.composer.TwoPartTrayPlaceLayout
import sh.kettu.android.ui.composer.buildComposerFooterModel
import sh.kettu.android.ui.composer.buildPromptCacheFooterIndicator
import sh.kettu.android.ui.composer.nextPromptCacheTickDelayMs
import sh.kettu.android.ui.composer.resolveComposerActionControls
import sh.kettu.android.ui.composer.resolveComposerFooterTierPlan
import sh.kettu.android.ui.composer.resolveComposerTightestLimitWindow
import sh.kettu.kit.model.BotChat
import sh.kettu.kit.model.BotChatKind
import sh.kettu.kit.model.BotGrantLevel
import sh.kettu.kit.model.BotHostProjectMode
import sh.kettu.kit.model.BotPermissionMode
import sh.kettu.kit.model.BotTargetMode
import sh.kettu.kit.model.ComposerTrayFoldPolicy
import sh.kettu.kit.model.resolvePromptCacheSnapshot
import java.util.UUID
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
import sh.kettu.android.ui.common.rememberKettuHaptics
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.ImageViewerDialog
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuDialogTextField
import sh.kettu.android.ui.common.KettuGlassIconButton
import sh.kettu.android.ui.common.KettuGlassStyle
import sh.kettu.android.ui.common.KettuSegmentedControl
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.common.LinkConfirmationDialog
import sh.kettu.android.ui.common.LocalKettuHazeState
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.common.ProjectFolderMark
import sh.kettu.android.ui.common.ViewerImage
import sh.kettu.android.ui.common.kettuGlass
import sh.kettu.android.ui.common.kettuHazeSource
import sh.kettu.android.ui.common.rememberBottomRowHorizontalPadding
import sh.kettu.android.ui.common.rememberImeVisibleState
import sh.kettu.android.ui.common.rememberKettuHazeState
import sh.kettu.android.ui.common.shareImage
import sh.kettu.android.ui.composer.AttachmentPickMode
import sh.kettu.android.ui.composer.ComposerAttachmentCardsStrip
import sh.kettu.android.ui.composer.ComposerBottomBackdrop
import sh.kettu.android.ui.composer.HorizontalFitOrCompact
import sh.kettu.android.ui.composer.KettuGlassComposerTray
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
import sh.kettu.android.ui.session.ChangesCard
import sh.kettu.android.ui.session.GitEventRow
import sh.kettu.android.ui.session.McpChangeTimelineItem
import sh.kettu.android.ui.session.NoticeCard
import sh.kettu.android.ui.session.mcpChangeHeadline
import sh.kettu.android.ui.session.PluginDenialCard
import sh.kettu.android.ui.session.SessionTimelineItem
import sh.kettu.android.ui.session.SshAccessTimelineItem
import sh.kettu.android.ui.session.SshAlertCard
import sh.kettu.android.ui.session.SshExecTimelineItem
import sh.kettu.android.ui.session.SubagentCard
import sh.kettu.android.ui.session.sshAccessHeadline
import sh.kettu.android.ui.session.sshExecHeadline
import sh.kettu.android.ui.session.sshRolloutHeadline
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
import sh.kettu.kit.model.ReturnKeyAction
import sh.kettu.kit.model.ReturnKeyModifiers
import sh.kettu.kit.model.ReturnKeyPolicy
import sh.kettu.kit.model.RunningSendMode
import sh.kettu.kit.model.SshExecPhase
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
    chatId: String = "main",
    draftQuote: String? = null,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val langVersion = LocalLanguageVersion.current
    val colors = Palette.colors
    val context = LocalContext.current
    val haptics = rememberKettuHaptics()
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
    val sessionsById = remember(hostState.sessions) { hostState.sessions.associateBy { it.id } }

    // Resolve target conversation (default, parallel user chat, channel DM/group, or blank chat).
    val currentChat: BotChat? = remember(bot, chatId) {
        bot.chat(chatId) ?: bot.defaultChat ?: bot.allChats.firstOrNull()
    }
    val activeChatId = currentChat?.id ?: chatId
    val isDefaultChat = bot.isDefaultChat(currentChat)
    val isOutsideGroup = currentChat?.isOutsideGroup == true
    val activeChats = remember(bot.chats, bot.defaultChatId, bot.mainSessionId) {
        bot.allChats.filterNot { it.archived }
    }
    val isSoleEmptyChat = activeChats.size == 1 && activeChats.first().sessionId == null
    val canDismissCurrentChat = currentChat != null && !currentChat.archived &&
        !(isSoleEmptyChat && currentChat.id == activeChats.first().id)
    val canDeleteCurrentChat = currentChat != null &&
        !(isSoleEmptyChat && currentChat.id == activeChats.first().id)
    val chatTitle = currentChat?.let { chatDisplayTitle(it, bot, sessionsById) } ?: bot.name

    // Resolve backing session model lazily once the chat has its sessionId.
    val mainSessionId = currentChat?.sessionId ?: if (bot.chats.isNullOrEmpty()) bot.mainSessionId else null

    // Visibility tracking: clears unread optimistically and re-registers once a blank chat creates its session.
    val screenUuid = remember(host.id, botId, activeChatId) { UUID.randomUUID() }
    DisposableEffect(host.id, botId, mainSessionId) {
        host.botAppear(screenUuid, botId, mainSessionId)
        onDispose { host.botDisappear(screenUuid) }
    }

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
    var showPlusSheet by remember(bot.id) { mutableStateOf(false) }
    var showModelPicker by remember(bot.id) { mutableStateOf(false) }
    var showModePicker by remember(bot.id) { mutableStateOf(false) }
    var showSessionInfo by remember(bot.id, mainSessionId) { mutableStateOf(false) }
    var showProjectsSheet by remember(bot.id) { mutableStateOf(false) }
    var showPausedCalls by remember(bot.id) { mutableStateOf(false) }
    var renamingOpen by remember(bot.id, activeChatId) { mutableStateOf(false) }
    var renameText by remember(bot.id, activeChatId) { mutableStateOf(currentChat?.title.orEmpty()) }
    var deleteChatConfirm by remember(bot.id, activeChatId) { mutableStateOf(false) }
    var loadingModelOptions by remember(bot.id) { mutableStateOf(false) }
    var pendingExternalUrl by remember { mutableStateOf<String?>(null) }
    var viewingImages by remember { mutableStateOf<Pair<List<ViewerImage>, Int>?>(null) }
    var appliedQuote by remember(host.id, bot.id, activeChatId, draftQuote) { mutableStateOf(false) }

    fun handleBotLink(url: String) {
        val trimmed = url.trim()
        when {
            KettuLink.isKettuUri(trimmed) -> app.handleIncomingUri(Uri.parse(trimmed), preferredHostId = host.id)
            LocalFileLink.isExternalLink(trimmed) -> pendingExternalUrl = trimmed
            trimmed.isEmpty() || trimmed.startsWith("#") -> Unit
            else -> app.showToast(KettuStrings.t("Cannot open link"))
        }
    }

    // Pre-session composer controller (used before the chat has a backing sessionId).
    val botComposer = remember(host.id, bot.id, activeChatId) { BotComposerController(botId = bot.id, host = host) }
    DisposableEffect(botComposer) {
        onDispose { botComposer.dispose() }
    }
    val preSessionState by botComposer.state.collectAsState()

    // Apply incoming draftQuote once (e.g. arriving from "Tell <Bot>" on a read-only work session).
    LaunchedEffect(draftQuote, sessionModel, appliedQuote) {
        val quote = draftQuote?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (appliedQuote) return@LaunchedEffect
        appliedQuote = true
        if (sessionModel != null) {
            if (sessionModel.state.value.draft.isBlank()) {
                sessionModel.updateDraft(quote)
            }
        } else if (botComposer.state.value.draft.isBlank()) {
            botComposer.updateDraft(quote)
        }
    }

    // Ensure agent options are loaded for pre-session native Permission Mode & Model pills.
    LaunchedEffect(host.id, bot.agentId, host.isOnline, hostState.agentOptions.isEmpty()) {
        if (host.isOnline && hostState.agentOptions.isEmpty()) {
            host.refreshAgentOptions()
        }
    }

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
    val resolvedModeOption = remember(
        bot,
        currentChat,
        sessionState?.configOptions,
        hostState.agentOptions,
        preSessionState.preSessionPicks,
    ) {
        resolveBotModeOption(
            bot = bot,
            chat = currentChat,
            sessionOptions = sessionState?.configOptions.orEmpty(),
            agentOptions = hostState.agentOptions,
            preSessionPicks = preSessionState.preSessionPicks,
        )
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
        val onAdded = { haptics.contextClick() }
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

    val timelineItems = remember(sessionState?.entries, sessionState?.suggestions, sessionState?.turnRunState) {
        if (sessionState == null) {
            emptyList()
        } else {
            groupSessionTimeline(
                entries = sessionState.entries,
                suggestions = sessionState.suggestions,
                lastTurnRunState = sessionState.turnRunState,
            )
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
            haptics.confirm()
            sessionModel.send(steerNow = steerNow)
        } else {
            botComposer.sendFirstChatMessage(
                bot = bot,
                chatId = activeChatId,
                agentOptions = hostState.agentOptions,
                onSuccess = {
                    haptics.confirm()
                },
                onFailure = { msg ->
                    haptics.reject()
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

    fun openModePicker() {
        showModePicker = true
        if (resolvedModeOption == null && host.isOnline) {
            scope.launch { host.refreshAgentOptions() }
        }
    }

    val mainPendingRequests = sessionState?.pendingRequests.orEmpty()
    val isMainRunning = sessionState?.isRunning == true || preSessionState.sending
    val tasksBadgeCount = bot.totalWaitingCount + botRequests.count { it.status == BotRequestStatus.Running }
    val hazeState = rememberKettuHazeState()
    val density = LocalDensity.current
    var bottomTrayHeightPx by remember(bot.id, activeChatId) { mutableIntStateOf(0) }
    val threadBottomPadding = with(density) { bottomTrayHeightPx.toDp() } + 10.dp

    val activeAgent = remember(activeAgentId, hostState.agents) {
        hostState.agents.firstOrNull { it.id == activeAgentId }
    }
    val activeModelOption = remember(resolvedModelOptions) {
        resolvedModelOptions.firstOrNull { it.category == ConfigOption.Category.MODEL && !it.isBoolean }
    }
    val promptCacheSnapshot = remember(sessionState?.sessionView, sessionState?.summary, activeAgent?.account) {
        resolvePromptCacheSnapshot(
            session = sessionState?.sessionView,
            summary = sessionState?.summary,
            account = activeAgent?.account,
        )
    }
    var cacheNowMs by remember(promptCacheSnapshot.expiry) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(promptCacheSnapshot.expiry) {
        val expiry = promptCacheSnapshot.expiry ?: return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            cacheNowMs = now
            val waitMs = nextPromptCacheTickDelayMs(expiry, now) ?: break
            delay(waitMs)
        }
    }
    val tightestLimitWindow = remember(
        activeAgentId,
        sessionState?.pendingSwitchAgentId,
        hostState.agents,
        activeModelOption,
        sessionState?.summary?.model,
        hostState.agentOptions,
        cacheNowMs,
    ) {
        resolveComposerTightestLimitWindow(
            sessionAgentId = activeAgentId,
            pendingSwitchAgentId = sessionState?.pendingSwitchAgentId,
            agents = hostState.agents,
            sessionModelOption = activeModelOption,
            summaryModel = sessionState?.summary?.model,
            agentOptions = hostState.agentOptions,
            nowMs = cacheNowMs.toDouble(),
        )
    }
    val promptCacheIndicator = remember(
        promptCacheSnapshot,
        isMainRunning,
        cacheNowMs,
        KettuStrings.currentLocale,
    ) {
        buildPromptCacheFooterIndicator(
            snapshot = promptCacheSnapshot,
            running = isMainRunning,
            nowMs = cacheNowMs,
        )
    }
    val botFooterMetrics = remember(
        tightestLimitWindow,
        appState.planLimitDisplayMode,
        sessionState?.sessionUsage,
        promptCacheIndicator,
        KettuStrings.currentLocale,
    ) {
        buildComposerFooterModel(
            hostName = hostState.name,
            projectFolder = "",
            tightestLimit = tightestLimitWindow,
            planDisplayMode = appState.planLimitDisplayMode,
            usage = sessionState?.sessionUsage,
            promptCache = promptCacheIndicator,
        ).metrics
    }
    val botProjectsLabel = remember(bot, KettuStrings.currentLocale) {
        botProjectsChipText(bot)
    }

    CompositionLocalProvider(LocalKettuHazeState provides hazeState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
    ) {
        // 1. Clean v2 top bar (chatTitle + <Bot> · <Host>, Tasks panel button, equal-rights Model X menu)
        BotChatTopBarV2(
            bot = bot,
            host = host,
            hostName = hostState.name,
            chatTitle = chatTitle,
            currentChat = currentChat,
            isDefaultChat = isDefaultChat,
            canDismissChat = canDismissCurrentChat,
            canDeleteChat = canDeleteCurrentChat,
            tasksBadgeCount = tasksBadgeCount,
            isOnline = host.isOnline,
            onBack = onBack,
            onOpenBotHub = { onNavigate(AppRoute.BotPage(host.id, bot.id)) },
            onOpenPanel = { sec -> onNavigate(AppRoute.BotPanel(host.id, bot.id, sec)) },
            onOpenSettings = { tab -> onNavigate(AppRoute.BotSettings(host.id, bot.id, tab)) },
            onTogglePause = { host.setBotPaused(bot.id, !bot.paused) },
            onRenameChat = {
                renameText = currentChat?.title.orEmpty()
                renamingOpen = true
            },
            onSetDefaultChat = {
                val cid = currentChat?.id ?: return@BotChatTopBarV2
                scope.launch {
                    host.setBotDefaultChat(bot.id, cid)
                        .onSuccess { app.showToast(KettuStrings.t("Set as default chat")) }
                        .onFailure { app.showToast(it.message ?: KettuStrings.t("Action failed")) }
                }
            },
            onArchiveChat = {
                val cid = currentChat?.id ?: return@BotChatTopBarV2
                scope.launch {
                    host.archiveBotChat(bot.id, cid)
                        .onSuccess {
                            app.showToast(
                                message = if (currentChat.kind == BotChatKind.CHANNEL) KettuStrings.t("Chat closed") else KettuStrings.t("Chat archived"),
                                actionLabel = KettuStrings.t("Undo"),
                                onAction = { scope.launch { host.restoreBotChat(bot.id, cid) } },
                            )
                            onBack()
                        }
                        .onFailure { app.showToast(it.message ?: KettuStrings.t("Action failed")) }
                }
            },
            onRestoreChat = {
                val cid = currentChat?.id ?: return@BotChatTopBarV2
                scope.launch {
                    host.restoreBotChat(bot.id, cid)
                        .onSuccess { app.showToast(KettuStrings.t("Chat restored")) }
                }
            },
            onDeleteChat = { deleteChatConfirm = true },
        )

        // Offline banner
        if (!host.isOnline) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.subtle)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuIconView(icon = KettuIcon.WifiOff, size = 14.dp, tint = colors.ink3)
                SelectionContainer(modifier = Modifier.weight(1f)) {
                    Text(
                        text = KettuStrings.tf("%@ is offline", hostState.name),
                        style = KettuType.facts,
                        color = colors.ink2,
                    )
                }
                Text(
                    text = KettuStrings.t("Retry"),
                    style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.control,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .clickable { host.remote?.retry() }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // Paused banner with Resume & held calls review
        if (bot.paused) {
            val heldCount = bot.pausedCalls?.size ?: 0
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
                        text = if (heldCount > 0) {
                            KettuStrings.tf("Paused · %lld calls held", heldCount.toLong())
                        } else {
                            KettuStrings.t("This Bot is paused and won't dispatch new work.")
                        },
                        style = KettuType.facts,
                        color = colors.warning,
                        maxLines = 2,
                    )
                }
                if (heldCount > 0) {
                    Text(
                        text = KettuStrings.t("Review"),
                        style = KettuType.buttonSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showPausedCalls = true }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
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

        // 2. Main conversation thread (Haze source) + floating glass docks & composer overlay
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .kettuHazeSource(hazeState),
            ) {
                when {
                    mainSessionId == null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = threadBottomPadding),
                        ) {
                            BotEmptyChatView(
                                bot = bot,
                                host = host,
                                hostChannels = hostChannels,
                            )
                        }
                    }
                    sessionState == null || (sessionState.thread == null && sessionState.error == null) -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = threadBottomPadding),
                            contentAlignment = Alignment.Center,
                        ) {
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
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = threadBottomPadding),
                        ) {
                            BotEmptyChatView(
                                bot = bot,
                                host = host,
                                hostChannels = hostChannels,
                            )
                        }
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
                            contentPadding = PaddingValues(top = 8.dp, bottom = threadBottomPadding),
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
                                    onOpenBotMemory = {
                                        onNavigate(AppRoute.BotPanel(host.id, bot.id, BotPanelSection.Memory))
                                    },
                                    disclosures = sessionModel.disclosures,
                                )

                                is SessionTimelineItem.Changes -> ChangesCard(
                                    item = item,
                                    projectFolder = "",
                                    disclosures = sessionModel.disclosures,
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
                                            onOpenSession = { targetSid ->
                                                onNavigate(AppRoute.Session(SessionRef(host.id, targetSid)))
                                            },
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
                                                onNavigate(AppRoute.BotPage(host.id, entry.entry.botId))
                                            },
                                        )

                                        is ThreadEntry.BotChange -> BotChangeTimelineCard(
                                            entry = entry.entry,
                                            sessionId = activeSid,
                                            onEditFirst = { prefill ->
                                                onNavigate(AppRoute.NewBot(host.id, prefill))
                                            },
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

                                        is ThreadEntry.BotReceipt -> BotReceiptCard(
                                            entry = entry.entry,
                                            host = host,
                                            hostState = hostState,
                                            onOpenWorkSession = { thid, sid -> openWorkSession(thid, sid) },
                                            onOpenTask = { bid, rid ->
                                                onNavigate(AppRoute.BotTaskDetail(host.id, bid, rid))
                                            },
                                        )

                                        is ThreadEntry.BotDelivery -> BotDeliveryCard(
                                            entry = entry.entry,
                                            host = host,
                                            hostState = hostState,
                                            onOpenWorkSession = { thid, sid -> openWorkSession(thid, sid) },
                                            onOpenTask = { bid, rid ->
                                                onNavigate(AppRoute.BotTaskDetail(host.id, bid, rid))
                                            },
                                        )

                                        is ThreadEntry.BotNotice -> BotNoticeCard(
                                            entry = entry.entry,
                                            hostState = hostState,
                                            onOpenWorkSession = { thid, sid -> openWorkSession(thid, sid) },
                                            onOpenTask = { bid, rid ->
                                                onNavigate(AppRoute.BotTaskDetail(host.id, bid, rid))
                                            },
                                        )

                                        is ThreadEntry.BotEvent -> BotEventLine(entry = entry.entry)

                                        is ThreadEntry.BotTargetAccess -> BotTargetAccessCard(
                                            entry = entry.entry,
                                            sessionId = activeSid,
                                            host = host,
                                        )

                                        is ThreadEntry.BotSshAccess -> BotSshAccessCard(
                                            entry = entry.entry,
                                            sessionId = activeSid,
                                            host = host,
                                        )

                                        is ThreadEntry.BotChannelReply -> BotChannelReplyCard(
                                            entry = entry.entry,
                                            host = host,
                                        )

                                        is ThreadEntry.BotWorkRequest -> BotWorkRequestCard(
                                            entry = entry.entry,
                                            app = app,
                                            host = host,
                                            onOpenWorkSession = { thid, sid -> openWorkSession(thid, sid) },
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

                                        is ThreadEntry.McpChange -> McpChangeTimelineItem(
                                            entry = entry.entry,
                                            agentName = hostState.agents.firstOrNull { it.id == activeAgentId }?.name
                                                ?: activeAgentId,
                                            hostState = hostState,
                                            connected = host.isOnline,
                                            answersInDock = true,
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
                                            onUndo = { sessionModel.undoMcpChange(entry.id) },
                                            onOpenMarketplace = {
                                                onNavigate(AppRoute.Marketplace(host.id, MarketTabKind.Installed))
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

                                        is ThreadEntry.SshAccess -> SshAccessTimelineItem(
                                            entry = entry.entry,
                                            agentName = hostState.agents.firstOrNull { it.id == activeAgentId }?.name
                                                ?: activeAgentId,
                                            hostName = hostState.name,
                                            connected = host.isOnline,
                                            activeLeaseIds = hostState.activeSshLeaseIds,
                                            answersInDock = true,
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
                                            onRevokeLease = { leaseId -> host.revokeSshLease(leaseId = leaseId) },
                                            onToast = { app.showToast(it) },
                                        )

                                        is ThreadEntry.SshExec -> SshExecTimelineItem(
                                            entry = entry.entry,
                                            agentName = hostState.agents.firstOrNull { it.id == activeAgentId }?.name
                                                ?: activeAgentId,
                                            hostName = hostState.name,
                                            connected = host.isOnline,
                                            answersInDock = true,
                                            onJumpToPending = if (
                                                entry.entry.phase == SshExecPhase.PENDING_EXEC ||
                                                entry.entry.phase == SshExecPhase.PENDING_ROLLOUT
                                            ) {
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
                                            onToast = { app.showToast(it) },
                                        )

                                        is ThreadEntry.SshAlert -> SshAlertCard(
                                            entry = entry.entry,
                                            hostName = hostState.name,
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

            // Floating bottom overlay: work approval dock + RequestDock or concentric glass BotComposerBar
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .imePadding()
                    .onSizeChanged { bottomTrayHeightPx = it.height },
            ) {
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
                                        haptics.confirm()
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
                                        haptics.reject()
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

                // 4. Main-thread pending RequestDock or Liquid Glass BotComposerBar
                if (mainPendingRequests.isNotEmpty() && sessionModel != null && sessionState != null && !sessionState.replyInsteadMode) {
                    ComposerBottomBackdrop(
                        fadeHeight = 14.dp,
                        surfaceColor = colors.app,
                        applyBottomInsets = true,
                    ) {
                        RequestDock(
                            requests = mainPendingRequests,
                            activeIndex = sessionState.activeRequestIndex.coerceIn(0, mainPendingRequests.lastIndex),
                            onSelectIndex = { sessionModel.setActiveRequestIndex(it) },
                            replyInstead = sessionState.replyInsteadMode,
                            onToggleReplyInstead = { sessionModel.setReplyInstead(it) },
                            onAnswer = { req, decision, payload ->
                                sessionModel.answerRequest(req, decision, payload)
                            },
                            failure = { req -> sessionState.answers.failure(req) },
                            hostState = hostState,
                            onOpenRoutine = { routineId ->
                                onNavigate(AppRoute.RoutineDetail(host.id, routineId))
                            },
                            onEditBotChange = { prefill ->
                                onNavigate(AppRoute.NewBot(host.id, prefill))
                            },
                            sessionId = mainSessionId,
                        )
                    }
                } else {
                    BotComposerBar(
                        botName = bot.name,
                        hostName = hostState.name,
                        hostPlatform = hostState.platform,
                        linkVisual = hostState.linkVisual,
                        botProjectsLabel = botProjectsLabel,
                        footerMetrics = botFooterMetrics,
                        onOpenSessionInfo = if (sessionModel != null) ({ showSessionInfo = true }) else null,
                        onOpenBotProjects = if (host.isOnline) ({ showProjectsSheet = true }) else null,
                        agentId = activeAgentId,
                        modeOption = resolvedModeOption,
                        modePickerOpen = showModePicker,
                        onOpenModePicker = ::openModePicker,
                        modelLabel = activeModelLabel,
                        modelPickerOpen = showModelPicker,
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
                                haptics.contextClick()
                                showPlusSheet = true
                            }
                        },
                        onOpenModelPicker = ::openModelPicker,
                        returnToSend = appState.returnToSend,
                        runningSendMode = appState.runningSendMode,
                        supportsSteering = hostState.agents.firstOrNull { it.id == activeAgentId }?.capabilities?.steering == true,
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
                        applyBottomInsets = true,
                    )
                }
            }
        }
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

    // Native Permission Mode picker (personal chats: any mode; outside group chats: capped at bot.chatCeiling)
    if (showModePicker && resolvedModeOption != null) {
        val ceiling = bot.chatCeiling(currentChat)
        val isOutsideCapped = isOutsideGroup && ceiling != BotGrantLevel.FULL
        PermissionModeSheet(
            option = resolvedModeOption,
            running = isMainRunning,
            isAllowed = if (isOutsideCapped) {
                { mode -> BotPermissionMode.isAllowed(activeAgentId, mode, ceiling) }
            } else {
                null
            },
            footerNote = if (isOutsideCapped) {
                KettuStrings.tf(
                    "Outside group chats cap at %@. Adjust this channel’s max level in Entries.",
                    BotV2Labels.grantLevelLabel(ceiling),
                )
            } else {
                KettuStrings.t("Applies to this chat only. Resources and grants stay capped by Settings › Resources.")
            },
            footerActionLabel = if (isOutsideCapped) {
                KettuStrings.t("Open Settings › Entries")
            } else {
                KettuStrings.t("Open Settings › Resources")
            },
            onFooterAction = {
                onNavigate(
                    AppRoute.BotSettings(
                        hostId = host.id,
                        botId = bot.id,
                        tab = if (isOutsideCapped) BotSettingsTab.Entries else BotSettingsTab.Resources,
                    ),
                )
            },
            onSelect = { chosen ->
                if (sessionModel != null) {
                    sessionModel.setConfigOption(resolvedModeOption.id, ConfigValue.Text(chosen))
                } else {
                    botComposer.pickPreSessionOption(
                        optionId = resolvedModeOption.id,
                        value = ConfigValue.Text(chosen),
                        agentId = activeAgentId,
                        agentOptions = hostState.agentOptions,
                    )
                }
            },
            onDismiss = { showModePicker = false },
        )
    }

    // Rename chat dialog
    if (renamingOpen && currentChat != null) {
        AlertDialog(
            onDismissRequest = { renamingOpen = false },
            containerColor = colors.card,
            title = { Text(KettuStrings.t("Rename chat"), style = KettuType.navTitle, color = colors.ink) },
            text = {
                KettuDialogTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    placeholder = KettuStrings.t("Chat title"),
                    singleLine = true,
                )
            },
            dismissButton = {
                TextButton(onClick = { renamingOpen = false }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val clean = renameText.trim()
                        renamingOpen = false
                        if (clean.isNotEmpty()) {
                            scope.launch {
                                host.renameBotChat(bot.id, currentChat.id, clean)
                                    .onFailure { app.showToast(it.message ?: KettuStrings.t("Rename failed")) }
                            }
                        }
                    },
                ) {
                    Text(KettuStrings.t("Save"), color = colors.control)
                }
            },
        )
    }

    // Delete chat confirmation
    if (deleteChatConfirm && currentChat != null) {
        AlertDialog(
            onDismissRequest = { deleteChatConfirm = false },
            containerColor = colors.card,
            title = { Text(KettuStrings.t("Delete chat?"), style = KettuType.navTitle, color = colors.ink) },
            text = {
                Text(
                    text = KettuStrings.tf("This permanently deletes “%@”.", chatTitle),
                    style = KettuType.body,
                    color = colors.ink2,
                )
            },
            dismissButton = {
                TextButton(onClick = { deleteChatConfirm = false }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cid = currentChat.id
                        deleteChatConfirm = false
                        scope.launch {
                            host.deleteBotChat(bot.id, cid)
                                .onSuccess {
                                    app.showToast(KettuStrings.t("Chat deleted"))
                                    onBack()
                                }
                                .onFailure { app.showToast(it.message ?: KettuStrings.t("Delete failed")) }
                        }
                    },
                ) {
                    Text(KettuStrings.t("Delete"), color = colors.dangerStrong)
                }
            },
        )
    }

    if (showSessionInfo && sessionModel != null) {
        SessionInfoSheet(
            sessionModel = sessionModel,
            host = host,
            onNavigate = onNavigate,
            onDismiss = { showSessionInfo = false },
        )
    }

    if (showProjectsSheet) {
        BotProjectsSheet(
            app = app,
            host = host,
            mode = BotProjectsSheetMode.Live(bot = bot),
            onDismiss = { showProjectsSheet = false },
        )
    }

    if (showPausedCalls) {
        BotPausedCallsSheet(
            bot = bot,
            isOnline = host.isOnline,
            onResume = {
                showPausedCalls = false
                host.setBotPaused(bot.id, false)
            },
            onDismiss = { showPausedCalls = false },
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
private fun BotChatTopBarV2(
    bot: BotView,
    host: HostModel,
    hostName: String,
    chatTitle: String,
    currentChat: BotChat?,
    isDefaultChat: Boolean,
    canDismissChat: Boolean,
    canDeleteChat: Boolean,
    tasksBadgeCount: Int,
    isOnline: Boolean,
    onBack: () -> Unit,
    onOpenBotHub: () -> Unit,
    onOpenPanel: (BotPanelSection) -> Unit,
    onOpenSettings: (BotSettingsTab) -> Unit,
    onTogglePause: () -> Unit,
    onRenameChat: () -> Unit,
    onSetDefaultChat: () -> Unit,
    onArchiveChat: () -> Unit,
    onRestoreChat: () -> Unit,
    onDeleteChat: () -> Unit,
) {
    val colors = Palette.colors
    var moreMenuExpanded by remember { mutableStateOf(false) }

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
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            KettuGlassIconButton(
                icon = KettuIcon.Back,
                contentDescription = KettuStrings.t("Back"),
                onClick = onBack,
                hazeState = null,
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenBotHub)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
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
                    isPrivate = bot.isPrivate,
                    offline = !isOnline,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = chatTitle,
                        style = KettuType.rowTitle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            bot.name.takeIf { it.isNotBlank() },
                            hostName.takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                        style = KettuType.tag,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Tasks panel shortcut button with corner count badge
            KettuGlassIconButton(
                icon = KettuIcon.TaskDaily,
                contentDescription = KettuStrings.t("Tasks"),
                onClick = { onOpenPanel(BotPanelSection.Tasks) },
                iconSize = 17.dp,
                badgeCount = tasksBadgeCount,
                badgeCutoutColor = colors.app,
                hazeState = null,
            )

            // Overflow menu button
            Box {
                KettuGlassIconButton(
                    icon = KettuIcon.More,
                    contentDescription = KettuStrings.t("Bot options"),
                    onClick = { moreMenuExpanded = true },
                    hazeState = null,
                )
                DropdownMenu(
                    expanded = moreMenuExpanded,
                    onDismissRequest = { moreMenuExpanded = false },
                    containerColor = colors.raised,
                ) {
                    DropdownMenuItem(
                        text = { Text(KettuStrings.t("Tasks"), style = KettuType.buttonSmall, color = colors.ink) },
                        leadingIcon = { KettuIconView(icon = KettuIcon.TaskDaily, size = 15.dp, tint = colors.ink2) },
                        onClick = {
                            moreMenuExpanded = false
                            onOpenPanel(BotPanelSection.Tasks)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(KettuStrings.t("Memory"), style = KettuType.buttonSmall, color = colors.ink) },
                        leadingIcon = { KettuIconView(icon = KettuIcon.Brain, size = 15.dp, tint = colors.ink2) },
                        onClick = {
                            moreMenuExpanded = false
                            onOpenPanel(BotPanelSection.Memory)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(KettuStrings.t("Space"), style = KettuType.buttonSmall, color = colors.ink) },
                        leadingIcon = { KettuIconView(icon = KettuIcon.Folder, size = 15.dp, tint = colors.ink2) },
                        onClick = {
                            moreMenuExpanded = false
                            onOpenPanel(BotPanelSection.Space)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(KettuStrings.t("Resources"), style = KettuType.buttonSmall, color = colors.ink) },
                        leadingIcon = { KettuIconView(icon = KettuIcon.Shield, size = 15.dp, tint = colors.ink2) },
                        onClick = {
                            moreMenuExpanded = false
                            onOpenSettings(BotSettingsTab.Resources)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(KettuStrings.t("Bot settings"), style = KettuType.buttonSmall, color = colors.ink) },
                        leadingIcon = { KettuIconView(icon = KettuIcon.Settings, size = 15.dp, tint = colors.ink2) },
                        onClick = {
                            moreMenuExpanded = false
                            onOpenSettings(BotSettingsTab.Role)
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
                    if (currentChat != null) {
                        HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                        if (isOnline && !currentChat.archived) {
                            DropdownMenuItem(
                                text = { Text(KettuStrings.t("Rename chat"), style = KettuType.buttonSmall, color = colors.ink) },
                                leadingIcon = { KettuIconView(icon = KettuIcon.Edit, size = 15.dp, tint = colors.ink2) },
                                onClick = {
                                    moreMenuExpanded = false
                                    onRenameChat()
                                },
                            )
                        }
                        if (isOnline && !isDefaultChat && currentChat.isDefaultCandidate) {
                            DropdownMenuItem(
                                text = { Text(KettuStrings.t("Set as default chat"), style = KettuType.buttonSmall, color = colors.ink) },
                                leadingIcon = { KettuIconView(icon = KettuIcon.Home, size = 15.dp, tint = colors.ink2) },
                                onClick = {
                                    moreMenuExpanded = false
                                    onSetDefaultChat()
                                },
                            )
                        }
                        if (isOnline && currentChat.archived) {
                            DropdownMenuItem(
                                text = { Text(KettuStrings.t("Restore"), style = KettuType.buttonSmall, color = colors.ink) },
                                leadingIcon = { KettuIconView(icon = KettuIcon.Undo, size = 15.dp, tint = colors.ink2) },
                                onClick = {
                                    moreMenuExpanded = false
                                    onRestoreChat()
                                },
                            )
                        } else if (isOnline && canDismissChat) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (currentChat.kind == BotChatKind.CHANNEL) KettuStrings.t("Close chat") else KettuStrings.t("Archive"),
                                        style = KettuType.buttonSmall,
                                        color = colors.ink,
                                    )
                                },
                                leadingIcon = { KettuIconView(icon = KettuIcon.Archive, size = 15.dp, tint = colors.ink2) },
                                onClick = {
                                    moreMenuExpanded = false
                                    onArchiveChat()
                                },
                            )
                        }
                        if (isOnline && canDeleteChat) {
                            DropdownMenuItem(
                                text = { Text(KettuStrings.t("Delete chat"), style = KettuType.buttonSmall, color = colors.dangerStrong) },
                                leadingIcon = { KettuIconView(icon = KettuIcon.Trash, size = 15.dp, tint = colors.dangerStrong) },
                                onClick = {
                                    moreMenuExpanded = false
                                    onDeleteChat()
                                },
                            )
                        }
                    }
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
        is ThreadRequest.McpChange -> mcpChangeHeadline(req.entry, item.targetHost?.state?.value?.name)
        is ThreadRequest.GenUi -> req.entry.title.ifBlank { KettuStrings.t("Interactive UI waiting") }
        is ThreadRequest.SshAccess -> sshAccessHeadline(req.entry, item.targetHost?.state?.value?.name)
        is ThreadRequest.SshExec -> sshExecHeadline(req.entry)
        is ThreadRequest.SshRollout -> sshRolloutHeadline(req.entry)
        else -> item.summary
    }

    val dockShape = RoundedCornerShape(30.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .kettuGlass(
                shape = dockShape,
                style = KettuGlassStyle.Tray,
                borderColor = colors.attRing,
                borderWidth = 1.dp,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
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

/** Compact managed scope summary shown in the Bot composer tray row. */
internal fun botProjectsChipText(bot: BotView): String {
    val auth = bot.authorizedHosts
    if (auth != null) {
        if (auth.isEmpty()) return KettuStrings.t("0 computers")
        if (auth.size == 1 && auth[0].hostId == null && auth[0].projectMode == BotHostProjectMode.ALL_PROJECTS) {
            return KettuStrings.t("This computer")
        }
        if (auth.any { it.projectMode == BotHostProjectMode.ALL_PROJECTS }) {
            return if (auth.size == 1) KettuStrings.t("1 computer") else KettuStrings.tf("%lld computers", auth.size)
        }
        val totalProjects = auth.sumOf { it.projects.size }
        return when (totalProjects) {
            0 -> KettuStrings.t("0 projects")
            1 -> KettuStrings.t("1 project")
            else -> KettuStrings.tf("%lld projects", totalProjects)
        }
    }
    if (bot.targetMode == BotTargetMode.Local) {
        return KettuStrings.t("This computer")
    }
    if (bot.targetMode == BotTargetMode.Selected && bot.targets.isEmpty()) {
        return KettuStrings.t("0 projects")
    }
    val count = bot.targets.size
    return when (count) {
        0 -> KettuStrings.t("Any project")
        1 -> KettuStrings.t("1 project")
        else -> KettuStrings.tf("%lld projects", count)
    }
}

@Composable
private fun BotComposerBar(
    botName: String,
    hostName: String,
    hostPlatform: String?,
    linkVisual: HostLinkVisual,
    botProjectsLabel: String,
    footerMetrics: List<ComposerFooterMetric>,
    onOpenSessionInfo: (() -> Unit)?,
    onOpenBotProjects: (() -> Unit)?,
    agentId: String,
    modeOption: ConfigOption?,
    modePickerOpen: Boolean,
    onOpenModePicker: () -> Unit,
    modelLabel: String,
    modelPickerOpen: Boolean,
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
    returnToSend: Boolean = false,
    runningSendMode: RunningSendMode = RunningSendMode.QUEUE,
    supportsSteering: Boolean = false,
    onSend: (steerNow: Boolean) -> Unit,
    onStop: () -> Unit,
    applyBottomInsets: Boolean = true,
) {
    val colors = Palette.colors
    val haptics = rememberKettuHaptics()
    val imeVisible by rememberImeVisibleState()
    // 底行仅在屏幕底部圆角安全区展示，固定使用收起态水平圆角安全距，防止退场动画期间水平横跳
    val footerHorizontalPadding = rememberBottomRowHorizontalPadding(
        minBottomWhenNoNavBar = 14.dp,
        baseHorizontal = 18.dp,
        imeVisible = false,
    )
    val trayFooterHorizontalPadding = (footerHorizontalPadding - 8.dp).coerceAtLeast(14.dp)
    val foldFooterForSoftIme = ComposerTrayFoldPolicy.shouldFoldFooter(softImeVisible = imeVisible)

    val uploading = uploadingCount > 0
    val canSendIdle = hasDraftPayload && !uploading && !sending && (isOnline || hasMainSession)
    val effectiveRunningMode = runningSendMode.effectiveMode(supportsSteering = supportsSteering)
    val steersByDefault = effectiveRunningMode == RunningSendMode.STEER
    val canReturnSubmit = if (isRunning) {
        hasDraftPayload && !uploading && !sending && hasMainSession
    } else {
        canSendIdle
    }

    ComposerBottomBackdrop(
        modifier = Modifier.fillMaxWidth(),
        fadeHeight = 16.dp,
        surfaceColor = colors.app,
        applyBottomInsets = applyBottomInsets,
    ) {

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
                imeVisible = imeVisible,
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

        // 4. Concentric 30dp / 25dp Liquid Glass composer tray with Bot bottom tray row
        KettuGlassComposerTray(
            modifier = Modifier.padding(top = 4.dp),
            folded = foldFooterForSoftIme,
            footer = {
                BotComposerFooterRow(
                    hostName = hostName,
                    hostPlatform = hostPlatform,
                    linkVisual = linkVisual,
                    isOnline = isOnline,
                    projectsLabel = botProjectsLabel,
                    metrics = footerMetrics,
                    horizontalPadding = trayFooterHorizontalPadding,
                    onOpenSessionInfo = onOpenSessionInfo,
                    onOpenProjects = onOpenBotProjects,
                )
            },
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 5.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 4.1 Selected image thumbnails, file cards, upload progress, and validation errors
            ComposerAttachmentCardsStrip(
                attachments = attachments,
                uploadingCount = uploadingCount,
                errors = attachmentErrors,
                onRemoveAttachment = onRemoveAttachment,
                onDismissErrors = onDismissAttachmentErrors,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            // 4.2 Adaptive multi-line text field
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .heightIn(min = 26.dp, max = 148.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (text.isEmpty()) {
                    val hint = when {
                        !isOnline && hasMainSession -> KettuStrings.t("Offline — messages queue until reconnected")
                        !isOnline -> KettuStrings.t("Computer is offline")
                        isRunning && hasMainSession && steersByDefault -> KettuStrings.t("Send into this turn…")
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
                    keyboardOptions = KeyboardOptions(
                        imeAction = if (returnToSend) ImeAction.Send else ImeAction.Default,
                    ),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (returnToSend && canReturnSubmit) {
                                onSend(if (isRunning) steersByDefault else false)
                            }
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            if (keyEvent.key != Key.Enter && keyEvent.key != Key.NumPadEnter) {
                                return@onPreviewKeyEvent false
                            }
                            val action = ReturnKeyPolicy.resolveHardwareReturn(
                                returnToSend = returnToSend,
                                hasSubmitHandler = canReturnSubmit,
                                isComposing = false,
                                modifiers = ReturnKeyModifiers(
                                    shift = keyEvent.isShiftPressed,
                                    alt = keyEvent.isAltPressed,
                                    meta = keyEvent.isMetaPressed,
                                    ctrl = keyEvent.isCtrlPressed,
                                ),
                            )
                            if (action == ReturnKeyAction.SUBMIT) {
                                onSend(if (isRunning) steersByDefault else false)
                                true
                            } else {
                                false
                            }
                        },
                )
            }

            // 4.3 Control row: bare +, bare icon-only mode, right-aligned bare model chip, trailing actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ComposerPlusButton(
                    contentDescription = KettuStrings.t("Add attachments"),
                    enabled = isOnline,
                    onClick = onOpenAttachMenu,
                )

                if (modeOption != null) {
                    val modeValue = (modeOption.value as? ConfigValue.Text)?.value.orEmpty()
                    val modeName = modeOption.valueName
                    ComposerModeIconButton(
                        modeValue = modeValue,
                        modeName = modeName,
                        open = modePickerOpen,
                        enabled = isOnline,
                        onClick = onOpenModePicker,
                    )
                }

                BoxWithConstraints(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    val availableWidth = maxWidth
                    val modelChip: @Composable (Boolean) -> Unit = { compactSpeed ->
                        ModelComposerPill(
                            agentId = agentId,
                            modelName = modelLabel,
                            activeSpeed = activeSpeed,
                            effortLabel = effortLabel,
                            ultracodeOn = ultracodeOn,
                            compactSpeed = compactSpeed,
                            online = isOnline,
                            open = modelPickerOpen,
                            enabled = isOnline,
                            onClick = onOpenModelPicker,
                        )
                    }
                    if (activeSpeed?.isSelect == true) {
                        HorizontalFitOrCompact(
                            availableWidth = availableWidth,
                            full = { modelChip(false) },
                            compact = { modelChip(true) },
                        )
                    } else {
                        modelChip(false)
                    }
                }

                if (sending) {
                    Box(
                        modifier = Modifier.size(width = 40.dp, height = 40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colors.inkFill),
                            contentAlignment = Alignment.Center,
                        ) {
                            DotMatrix(
                                size = 14.dp,
                                color = colors.onFill,
                                animated = true,
                            )
                        }
                    }
                } else {
                    val canSendPayload = if (isRunning) {
                        !uploading && hasMainSession
                    } else {
                        canSendIdle
                    }
                    val actionState = resolveComposerActionControls(
                        isRunning = isRunning,
                        hasPayload = hasDraftPayload,
                        canSendPayload = canSendPayload,
                        steersByDefault = steersByDefault,
                    )
                    ComposerActionControls(
                        state = actionState,
                        steersByDefault = steersByDefault,
                        onSendDefault = { onSend(if (isRunning) steersByDefault else false) },
                        onSendExplicit = { steerNow -> onSend(steerNow) },
                        onStop = {
                            haptics.reject()
                            onStop()
                        },
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun BotComposerFooterRow(
    hostName: String,
    hostPlatform: String?,
    linkVisual: HostLinkVisual,
    isOnline: Boolean,
    projectsLabel: String,
    metrics: List<ComposerFooterMetric>,
    horizontalPadding: Dp,
    onOpenSessionInfo: (() -> Unit)?,
    onOpenProjects: (() -> Unit)?,
) {
    val colors = Palette.colors
    val trayTextStyle = KettuType.facts.copy(fontSize = 12.5.sp, lineHeight = 16.sp)
    val isConnectingOrReconnecting = linkVisual == HostLinkVisual.Connecting || linkVisual == HostLinkVisual.Reconnecting
    val projectDimmed = !isOnline && !isConnectingOrReconnecting

    SubcomposeLayout(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 34.dp)
            .padding(horizontal = horizontalPadding),
    ) { constraints ->
        val gapPx = 8.dp.roundToPx()
        val minLeadingPx = 110.dp.roundToPx()
        val minRowHeightPx = 34.dp.roundToPx()
        val unconstrained = Constraints(
            minWidth = 0,
            maxWidth = Constraints.Infinity,
            minHeight = 0,
            maxHeight = constraints.maxHeight,
        )

        val hasCacheAlert = metrics.any { it is ComposerFooterMetric.Cache }
        val hasLimit = metrics.any { it is ComposerFooterMetric.Limit }

        val chosenTrailing: List<androidx.compose.ui.layout.Placeable>
        val plan: sh.kettu.android.ui.composer.ComposerFooterTierPlan
        val totalWidth: Int

        if (!isOnline) {
            val badgePlaceables = subcompose("bot_trailing_offline") {
                TrayConnectionBadge(signal = linkVisual)
            }.map { it.measure(unconstrained) }
            val badgeWidth = badgePlaceables.maxOfOrNull { it.width } ?: 0
            totalWidth = if (constraints.hasBoundedWidth) {
                constraints.maxWidth
            } else {
                (badgeWidth + gapPx + minLeadingPx).coerceAtLeast(constraints.minWidth)
            }
            plan = resolveComposerFooterTierPlan(
                totalWidthPx = totalWidth,
                gapPx = gapPx,
                minLeadingWidthPx = minLeadingPx,
                tierWidthsPx = listOf(ComposerFooterMetricsTier.FULL to badgeWidth),
            )
            chosenTrailing = badgePlaceables
        } else if (metrics.isEmpty()) {
            totalWidth = if (constraints.hasBoundedWidth) {
                constraints.maxWidth
            } else {
                minLeadingPx.coerceAtLeast(constraints.minWidth)
            }
            plan = sh.kettu.android.ui.composer.ComposerFooterTierPlan(
                tier = ComposerFooterMetricsTier.FULL,
                leadingWidthPx = totalWidth,
                trailingWidthPx = 0,
                leadingX = 0,
                trailingX = totalWidth,
            )
            chosenTrailing = emptyList()
        } else {
            val fullShowsLimitName = !hasCacheAlert
            val fullPlaceables = subcompose("bot_trailing_full") {
                Box(
                    modifier = Modifier
                        .heightIn(min = 34.dp)
                        .then(if (onOpenSessionInfo != null) Modifier.clickable(onClick = onOpenSessionInfo) else Modifier),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    ComposerFooterMetricsRow(metrics = metrics, showLimitWindowName = fullShowsLimitName)
                }
            }.map { it.measure(unconstrained) }
            val fullWidth = fullPlaceables.maxOfOrNull { it.width } ?: 0
            totalWidth = if (constraints.hasBoundedWidth) {
                constraints.maxWidth
            } else {
                (fullWidth + gapPx + minLeadingPx).coerceAtLeast(constraints.minWidth)
            }

            val measuredByTier = LinkedHashMap<ComposerFooterMetricsTier, List<androidx.compose.ui.layout.Placeable>>()
            val tierWidths = ArrayList<Pair<ComposerFooterMetricsTier, Int>>(2)
            measuredByTier[ComposerFooterMetricsTier.FULL] = fullPlaceables
            tierWidths.add(ComposerFooterMetricsTier.FULL to fullWidth)

            if (hasLimit && fullShowsLimitName && fullWidth + gapPx + minLeadingPx > totalWidth) {
                val compactPlaceables = subcompose("bot_trailing_compact") {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .then(if (onOpenSessionInfo != null) Modifier.clickable(onClick = onOpenSessionInfo) else Modifier),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        ComposerFooterMetricsRow(metrics = metrics, showLimitWindowName = false)
                    }
                }.map { it.measure(unconstrained) }
                val compactWidth = compactPlaceables.maxOfOrNull { it.width } ?: 0
                measuredByTier[ComposerFooterMetricsTier.COMPACT_LIMIT] = compactPlaceables
                tierWidths.add(ComposerFooterMetricsTier.COMPACT_LIMIT to compactWidth)
            }

            plan = resolveComposerFooterTierPlan(
                totalWidthPx = totalWidth,
                gapPx = gapPx,
                minLeadingWidthPx = minLeadingPx,
                tierWidthsPx = tierWidths,
            )
            chosenTrailing = measuredByTier[plan.tier] ?: fullPlaceables
        }

        val leadingPlaceables = if (plan.leadingWidthPx > 0) {
            subcompose("bot_leading_place") {
                TwoPartTrayPlaceLayout(gap = 10.dp) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .then(if (onOpenSessionInfo != null) Modifier.clickable(onClick = onOpenSessionInfo) else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        HostSystemIconWithSignal(
                            platform = hostPlatform,
                            signal = linkVisual,
                        )
                        Text(
                            text = hostName,
                            style = trayTextStyle,
                            color = colors.ink2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val projectsA11y = KettuStrings.tf("Managed projects, %@", projectsLabel)
                    Row(
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .semantics { contentDescription = projectsA11y }
                            .then(if (onOpenProjects != null) Modifier.clickable(onClick = onOpenProjects) else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        ProjectFolderMark(
                            size = 15.dp,
                            modifier = Modifier.alpha(if (projectDimmed) 0.5f else 1f),
                        )
                        Text(
                            text = projectsLabel,
                            style = trayTextStyle,
                            color = colors.ink2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }.map {
                it.measure(
                    Constraints(
                        minWidth = 0,
                        maxWidth = plan.leadingWidthPx,
                        minHeight = 0,
                        maxHeight = constraints.maxHeight,
                    ),
                )
            }
        } else {
            emptyList()
        }

        val height = maxOf(
            minRowHeightPx,
            leadingPlaceables.maxOfOrNull { it.height } ?: 0,
            chosenTrailing.maxOfOrNull { it.height } ?: 0,
            constraints.minHeight,
        )

        layout(totalWidth, height) {
            leadingPlaceables.forEach { p ->
                p.placeRelative(plan.leadingX, (height - p.height) / 2)
            }
            chosenTrailing.forEach { p ->
                val x = (totalWidth - p.width).coerceAtLeast(0)
                p.placeRelative(x, (height - p.height) / 2)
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
