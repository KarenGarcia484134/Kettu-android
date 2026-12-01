package sh.kettu.android.ui.composer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionModel
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.ConcentricLimitRings
import sh.kettu.android.ui.common.ConnectionStatusDot
import sh.kettu.android.ui.common.ContextPie
import sh.kettu.android.ui.common.DropdownMenu
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.common.ProjectIconMark
import sh.kettu.android.ui.common.bottomSafeWithImePadding
import sh.kettu.android.ui.common.rememberBottomCornerMetrics
import sh.kettu.android.ui.session.formatRewoundTurnsLabel
import sh.kettu.kit.client.files
import sh.kettu.kit.model.ActiveSpeed
import sh.kettu.kit.model.ConfigOption
import sh.kettu.kit.model.ConfigValue
import sh.kettu.kit.model.ProjectIcon
import sh.kettu.kit.model.ContentRef
import sh.kettu.kit.model.OutputSpeed
import sh.kettu.kit.model.PastedText
import sh.kettu.kit.model.PathFilter
import sh.kettu.kit.model.SessionUsage
import sh.kettu.kit.remote.MAX_UPLOAD_BYTES
import java.io.ByteArrayOutputStream
import java.io.InputStream
import sh.kettu.kit.model.QueuePresentationState
import sh.kettu.kit.model.ReplyAnnotation
import sh.kettu.kit.model.SlashCommand
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.UnsentMessage
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.model.activeSpeed
import sh.kettu.kit.model.cardWindows
import sh.kettu.kit.model.plainText
import sh.kettu.kit.model.resolvePromptCacheSnapshot
import sh.kettu.kit.model.shownEffortLabel
import sh.kettu.kit.model.switches
import java.util.Locale

// ============================================================================
// 会话底部灰色托盘与白色圆角卡片输入区（1:1 复刻 iOS Composer.swift）
// ============================================================================

/** 超长粘贴自动收纳为文本附件块的阈值（字符数）。 */
private const val PASTE_COLLAPSE_THRESHOLD = 10_000

/**
 * Kettu 会话页底部输入托盘：
 * - 灰色托盘 + 白色圆角卡片输入区
 * - 卡片上方展示：Reply instead 切回条、离线待发队列、运行中排队消息、换 Agent 确认横幅
 * - 卡片内展示：批注引用芯片、附加文件/上传图片芯片、超 10,000 字符大段粘贴收纳块、内联 `/` 和 `@` 补全
 * - 操作栏：`+` 面板（选图/选文件/@ 提及文件/斜杠命令/发送历史/侧聊）、权限模式胶囊、模型胶囊、发送/排队/长按 Steer/红色停止钮
 * - Footer info row: leading host status and project name, trailing TPS / `ConcentricLimitRings` / `ContextPie` (taps open `SessionInfoSheet`)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ComposerTray(
    sessionModel: SessionModel,
    host: HostModel,
    onNavigate: (AppRoute) -> Unit,
    onOpenSideChat: (initialQuote: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val sessionState by sessionModel.state.collectAsState()
    val hostState by host.state.collectAsState()

    val view = sessionState.sessionView
    val summary = sessionState.summary
    val agentId = view?.agentId ?: summary?.agentId ?: "claude-code"
    val projectFolder = summary?.folder ?: view?.projectPath ?: ""
    val options = sessionState.configOptions
    val isRunning = sessionState.isRunning
    val isOnline = host.isOnline
    val isArchived = summary?.archivedAt != null || hostState.isSessionArchived(sessionState.ref.sessionId)

    val modeOption = remember(options) {
        options.firstOrNull { it.category == ConfigOption.Category.MODE && !it.isBoolean }
    }
    val modelOption = remember(options) {
        options.firstOrNull { it.category == ConfigOption.Category.MODEL && !it.isBoolean }
    }
    val effortOption = remember(options) {
        options.firstOrNull { it.category == ConfigOption.Category.THOUGHT_LEVEL && !it.isBoolean }
    }
    val activeSpeed = remember(options) { options.activeSpeed() }
    val ultracodeOn = remember(options) {
        options.switches().any {
            it.id.contains("ultra", ignoreCase = true) && (it.value as? ConfigValue.Bool)?.value == true
        }
    }

    var previewingPaste by remember { mutableStateOf<PastedText?>(null) }

    // 弹窗与菜单开关状态
    var showModelPicker by remember { mutableStateOf(false) }
    var showModePicker by remember { mutableStateOf(false) }
    var showSessionInfo by remember { mutableStateOf(false) }
    var showPlusSheet by remember { mutableStateOf(false) }
    var showFilePickerSheet by remember { mutableStateOf(false) }
    var showCommandsSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showSteerMenu by remember { mutableStateOf(false) }
    var queuePresentation by remember(sessionState.ref.sessionId) {
        mutableStateOf(QueuePresentationState(expanded = false))
    }
    LaunchedEffect(sessionState.queuedPrompts.size) {
        queuePresentation = queuePresentation.onQueueSizeChanged(sessionState.queuedPrompts.size)
    }

    // 项目文件缓存（供 @ 提及模糊搜索使用）
    var projectFiles by remember(projectFolder) { mutableStateOf<List<String>>(emptyList()) }
    var projectFilesLoaded by remember(projectFolder) { mutableStateOf(false) }
    var loadingProjectFiles by remember(projectFolder) { mutableStateOf(false) }

    fun ensureProjectFilesLoaded() {
        if (projectFilesLoaded || loadingProjectFiles || projectFolder.isBlank() || !isOnline) return
        loadingProjectFiles = true
        scope.launch {
            runCatching { host.client.files(projectFolder) }
                .onSuccess { list ->
                    projectFiles = list.paths
                    projectFilesLoaded = true
                }
            loadingProjectFiles = false
        }
    }

    // 相册选图与文件选择器
    fun uploadPickedUri(uri: Uri, fallbackMime: String) {
        if (!isOnline) {
            host.reportActionError(KettuStrings.t("Host is offline"))
            return
        }
        val appContext = context.applicationContext
        sessionModel.attach(
            load = { withContext(Dispatchers.IO) { readUriAttachment(appContext, uri, fallbackMime) } },
            onAdded = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
        )
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) uploadPickedUri(uri, "image/png")
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) uploadPickedUri(uri, "application/octet-stream")
    }

    // 解析当前草稿是否触发内联斜杠命令或 @ 提及补全
    val draft = sessionState.draft
    val inlineCommandQuery = remember(draft) {
        if (draft.startsWith("/") && !draft.contains(' ') && !draft.contains('\n')) {
            draft.removePrefix("/")
        } else {
            null
        }
    }
    val inlineCommands = remember(inlineCommandQuery, view?.commands) {
        val q = inlineCommandQuery ?: return@remember emptyList()
        val cmds = view?.commands.orEmpty()
        if (q.isEmpty()) cmds.take(8)
        else cmds.filter {
            it.name.contains(q, ignoreCase = true) || it.description.contains(q, ignoreCase = true)
        }.take(8)
    }

    val inlineAtToken = remember(draft) { extractTrailingAtQuery(draft) }
    LaunchedEffect(inlineAtToken) {
        if (inlineAtToken != null) ensureProjectFilesLoaded()
    }
    val inlineMentionFiles = remember(inlineAtToken, projectFiles) {
        val q = inlineAtToken ?: return@remember emptyList()
        if (projectFiles.isEmpty()) emptyList()
        else if (q.isEmpty()) projectFiles.take(8)
        else PathFilter.filter(q, projectFiles, 8).matches.map { it.path }
    }

    // 合并历史发送记录（本机历史 + 会话已有用户消息）
    val combinedHistory = remember(sessionState.sentHistory, sessionState.entries) {
        val fromThread = sessionState.entries.asReversed()
            .filterIsInstance<ThreadEntry.User>()
            .map { it.entry.content.plainText().trim() }
            .filter { it.isNotEmpty() }
        (sessionState.sentHistory + fromThread).distinct().take(40)
    }

    // 计算当前是否可发送
    val hasPayload = sessionState.hasDraftPayload
    val uploading = sessionState.uploading > 0

    fun dispatchSend(steerNow: Boolean = false) {
        if (!hasPayload || isArchived || uploading) return
        sessionModel.send(steerNow = steerNow)
    }

    // 提取当前 Agent 的限额环比例
    val currentAgent = remember(agentId, hostState.agents) {
        hostState.agents.firstOrNull { it.id == agentId }
    }
    val limitRatios = remember(currentAgent) {
        val nowMs = System.currentTimeMillis().toDouble()
        currentAgent?.limits?.cardWindows(nowMs)?.map { it.percent / 100f } ?: emptyList()
    }
    val usage = sessionState.sessionUsage

    val cornerMetrics = rememberBottomCornerMetrics(minBottomWhenNoNavBar = 14.dp, baseHorizontal = 18.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.tray)
            .bottomSafeWithImePadding(minBottomWhenNoNavBar = 14.dp),
    ) {
        HorizontalDivider(color = colors.line, thickness = 0.5.dp)

        // 1. 「Reply instead」返回请求卡片提示条
        AnimatedVisibility(
            visible = sessionState.replyInsteadMode && sessionState.pendingRequests.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.attTint)
                    .clickable { sessionModel.setReplyInstead(false) }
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

        // 2. 离线待发队列条
        AnimatedVisibility(
            visible = sessionState.unsent.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            UnsentMessagesStrip(
                messages = sessionState.unsent,
                isOnline = isOnline,
                onSendNow = { sessionModel.flushOfflineOutbox() },
                onRetry = { sessionModel.retryUnsent(it) },
                onEdit = { sessionModel.editUnsent(it) },
                onRemove = { sessionModel.removeUnsent(it) },
            )
        }

        // 3. Message queue preview above the composer (default collapsed, expand on tap).
        AnimatedVisibility(
            visible = sessionState.queuedPrompts.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            QueuedPromptsStrip(
                prompts = sessionState.queuedPrompts,
                paused = view?.queuePaused == true,
                isRunning = sessionState.isRunning,
                expanded = queuePresentation.expanded,
                imeVisible = cornerMetrics.imeVisible,
                sendingPromptId = sessionState.sendingQueuedPromptId,
                ownDeviceName = hostState.deviceName,
                sessionTitleLookup = { sid -> host.sessionSummary(sid)?.title },
                onToggleExpanded = { queuePresentation = queuePresentation.toggle() },
                onCollapse = { queuePresentation = queuePresentation.collapse() },
                onResumeQueue = { sessionModel.resumeQueue() },
                onSendNow = { sessionModel.sendQueuedNow(it) },
                onEditPrompt = { sessionModel.editQueuedPrompt(it) },
                onRemovePrompt = { sessionModel.removeQueuedPrompt(it) },
            )
        }

        // 4. 换 Agent 确认横幅（含 Summarize context 开关与取消按钮）
        val switchTargetId = sessionState.pendingSwitchAgentId
        AnimatedVisibility(
            visible = switchTargetId != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            if (switchTargetId != null) {
                val targetName = hostState.agents.firstOrNull { it.id == switchTargetId }?.name ?: switchTargetId
                SwitchAgentBanner(
                    targetAgentId = switchTargetId,
                    targetAgentName = targetName,
                    summarize = sessionState.summarizeBeforeSwitch,
                    onToggleSummarize = { sessionModel.setSummarizeBeforeSwitch(it) },
                    onCancel = { sessionModel.cancelAgentSwitch() },
                )
            }
        }

        // 4.5. Pending Edit from here banner showing set-aside turns and Put back action.
        val rewound = sessionState.rewound
        AnimatedVisibility(
            visible = rewound != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            if (rewound != null) {
                RewoundBanner(
                    turns = rewound.turns,
                    busy = sessionState.puttingBack || !isOnline || isArchived,
                    onPutBack = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sessionModel.putBackRewound()
                    },
                )
            }
        }

        // 5. 内联 `/` 斜杠命令补全浮层
        AnimatedVisibility(
            visible = inlineCommands.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            InlineSlashCommandPopup(
                commands = inlineCommands,
                onPick = { cmd ->
                    sessionModel.updateDraft("/${cmd.name} ")
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
            )
        }

        // 6. 内联 `@` 文件模糊提及浮层
        AnimatedVisibility(
            visible = inlineAtToken != null && (inlineMentionFiles.isNotEmpty() || loadingProjectFiles),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            InlineMentionFilesPopup(
                paths = inlineMentionFiles,
                loading = loadingProjectFiles,
                onPick = { path ->
                    val replaced = replaceTrailingAtQuery(draft, "@$path ")
                    sessionModel.updateDraft(replaced)
                    sessionModel.addSharedFile(path)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
            )
        }

        // 7. 白色圆角卡片输入区
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .padding(top = 8.dp, bottom = 4.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.composerCard)
                .border(0.5.dp, colors.line, RoundedCornerShape(18.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 7.1 批注引用芯片、附加文件芯片、已上传附件芯片、超长粘贴收纳块
            val hasAttachmentsStrip = sessionState.annotations.isNotEmpty() ||
                sessionState.pendingFiles.isNotEmpty() ||
                sessionState.attachments.isNotEmpty() ||
                sessionState.pasted.isNotEmpty() ||
                uploading

            if (hasAttachmentsStrip) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    sessionState.annotations.forEach { ann ->
                        AnnotationChip(
                            annotation = ann,
                            onRemove = { sessionModel.removeAnnotation(ann.id) },
                        )
                    }
                    sessionState.pasted.forEach { block ->
                        PastedBlockChip(
                            block = block,
                            onPreview = { previewingPaste = block },
                            onRemove = { sessionModel.removePaste(block.id) },
                        )
                    }
                    sessionState.attachments.forEach { att ->
                        AttachmentChip(
                            icon = if (att.mimeType?.startsWith("image/") == true) KettuIcon.Image else KettuIcon.Attach,
                            label = att.name,
                            onRemove = { sessionModel.removeAttachment(att.id) },
                        )
                    }
                    sessionState.pendingFiles.forEach { path ->
                        AttachmentChip(
                            icon = KettuIcon.File,
                            label = path.substringAfterLast('/'),
                            onRemove = { sessionModel.removeSharedFile(path) },
                        )
                    }
                    if (uploading) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.subtle)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            KettuIconView(icon = KettuIcon.Clock, size = 12.dp, tint = colors.ink3)
                            Text(KettuStrings.t("Uploading…"), style = KettuType.tag, color = colors.ink3)
                        }
                    }
                }
            }

            // 7.2 多行自适应输入框（拦截 > 10,000 字符大段粘贴自动收纳）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 26.dp, max = 148.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.isEmpty()) {
                    val hint = when {
                        isArchived -> KettuStrings.t("Session is archived")
                        !isOnline -> KettuStrings.t("Offline — messages queue until reconnected")
                        switchTargetId != null -> KettuStrings.t("Message for new agent…")
                        isRunning -> KettuStrings.t("Queue a follow-up…")
                        else -> KettuStrings.t("Message…")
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
                    value = draft,
                    onValueChange = { incoming ->
                        val delta = incoming.length - draft.length
                        if (delta > PASTE_COLLAPSE_THRESHOLD) {
                            val pastedText = extractInsertedSegment(draft, incoming)
                            if (pastedText.length > PASTE_COLLAPSE_THRESHOLD) {
                                sessionModel.addPaste(pastedText)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                return@BasicTextField
                            }
                        }
                        sessionModel.updateDraft(incoming)
                    },
                    enabled = !isArchived,
                    textStyle = KettuType.body.copy(color = colors.ink),
                    cursorBrush = SolidColor(colors.control),
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 7.3 操作控制行：+ 按钮 + 权限模式胶囊 + 模型胶囊 + 发送/排队/停止圆钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // 左侧 `+` 按钮：附件、@ 提及、/ 命令、历史、侧聊（48dp 无障碍热区 + 语义标签）
                val moreActionsLabel = KettuStrings.t("Attachments and tools")
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .semantics {
                            contentDescription = moreActionsLabel
                            role = Role.Button
                        }
                        .clip(CircleShape)
                        .clickable(enabled = !isArchived) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showPlusSheet = true
                        },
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

                // Scrollable middle pills strip (permission mode + model/speed/effort)
                val currentModelName = modelOption?.let { opt ->
                    val curVal = (opt.value as? ConfigValue.Text)?.value
                    val choice = opt.choices?.firstOrNull { it.value == curVal }
                    if (choice != null) splitModelChoice(choice).first else opt.valueName
                } ?: (currentAgent?.name ?: agentId)
                val effortSuffix = if (ultracodeOn) {
                    null
                } else {
                    effortOption?.let(::shownEffortLabel)
                }
                val pillsScroll = rememberScrollState()

                BoxWithConstraints(modifier = Modifier.weight(1f)) {
                    val availableWidth = maxWidth
                    val pillsContent: @Composable (Boolean) -> Unit = { compactSpeed ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (modeOption != null) {
                                val modeValue = (modeOption.value as? ConfigValue.Text)?.value.orEmpty()
                                val modeName = modeOption.valueName
                                val dangerous = isFullAccessMode(modeValue, modeName)
                                ComposerPillButton(
                                    icon = {
                                        KettuIconView(
                                            icon = permissionModeIcon(modeValue, modeName),
                                            size = 13.dp,
                                            tint = if (dangerous) colors.dangerStrong else colors.iconInk,
                                        )
                                    },
                                    label = compactModeLabel(modeName),
                                    tint = if (dangerous) colors.dangerStrong else colors.ink2,
                                    bg = if (dangerous) colors.dangerTint else colors.subtle,
                                    onClick = { showModePicker = true },
                                )
                            }

                            ModelComposerPill(
                                agentId = agentId,
                                modelName = currentModelName,
                                activeSpeed = activeSpeed,
                                effortLabel = effortSuffix,
                                ultracodeOn = ultracodeOn,
                                compactSpeed = compactSpeed,
                                onClick = { showModelPicker = true },
                            )
                        }
                    }

                    if (activeSpeed?.isSelect == true) {
                        HorizontalFitOrCompact(
                            availableWidth = availableWidth,
                            modifier = Modifier.horizontalScroll(pillsScroll),
                            full = { pillsContent(false) },
                            compact = { pillsContent(true) },
                        )
                    } else {
                        Box(modifier = Modifier.horizontalScroll(pillsScroll)) {
                            pillsContent(false)
                        }
                    }
                }

                // 右侧发送 / 排队 / 停止按钮组
                if (isRunning) {
                    // 运行态若有输入内容：左侧排队钮（短按 Queue next，长按弹 Steer now 菜单，48dp 热区 + 语义标签）
                    if (hasPayload && !isArchived) {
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
                                            dispatchSend(steerNow = false)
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
                                        dispatchSend(steerNow = false)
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
                                        dispatchSend(steerNow = true)
                                    },
                                )
                            }
                        }
                    }

                    // 红色停止按钮（随时可中断运行，48dp 触控热区 + 语义标签）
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
                                sessionModel.stopTurn()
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
                } else {
                    // 空闲态：主蓝发送圆钮（48dp 触控热区 + 语义标签）
                    val sendEnabled = hasPayload && !isArchived && !uploading
                    val sendLabel = KettuStrings.t("Send")
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .semantics {
                                contentDescription = sendLabel
                                role = Role.Button
                            }
                            .clip(CircleShape)
                            .clickable(enabled = sendEnabled) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                dispatchSend(steerNow = false)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (sendEnabled) colors.control else colors.subtle),
                            contentAlignment = Alignment.Center,
                        ) {
                            KettuIconView(
                                icon = KettuIcon.ArrowUp,
                                size = 18.dp,
                                tint = if (sendEnabled) Color.White else colors.disabled,
                            )
                        }
                    }
                }
            }
        }

        // 8. Footer info row: host status and project on the left, usage metrics on the right
        // (matching desktop and iOS); taps anywhere on the row open SessionInfoSheet.
        // Horizontal padding adapts to bottom display corner curvature so nothing clips in gestureless mode.
        val projectPath = summary?.projectPath ?: view?.projectPath ?: ""
        val isScratch = summary?.scratch == true
        val resolvedProject = remember(isScratch, projectPath, hostState.projects) {
            if (isScratch) null else hostState.projects.firstOrNull { it.path == projectPath }
        }
        val resolvedProjectName = resolvedProject?.name
        val resolvedProjectIcon = resolvedProject?.icon
        val promptCacheSnapshot = remember(view, summary, currentAgent?.account) {
            resolvePromptCacheSnapshot(
                session = view,
                summary = summary,
                account = currentAgent?.account,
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
        val promptCacheIndicator = remember(
            promptCacheSnapshot,
            isRunning,
            cacheNowMs,
            KettuStrings.currentLocale,
        ) {
            buildPromptCacheFooterIndicator(
                snapshot = promptCacheSnapshot,
                running = isRunning,
                nowMs = cacheNowMs,
            )
        }
        val footerModel = remember(
            hostState.name,
            projectFolder,
            resolvedProjectName,
            isScratch,
            limitRatios,
            usage,
            sessionState.outputSpeed,
            promptCacheIndicator,
        ) {
            buildComposerFooterModel(
                hostName = hostState.name,
                projectFolder = projectFolder,
                projectName = resolvedProjectName,
                isScratch = isScratch,
                limitRatios = limitRatios,
                usage = usage,
                outputSpeed = sessionState.outputSpeed,
                promptCache = promptCacheIndicator,
            )
        }
        ComposerFooterRow(
            model = footerModel,
            linkVisual = hostState.linkVisual,
            projectIcon = resolvedProjectIcon,
            horizontalPadding = cornerMetrics.bottomRowHorizontalPadding,
            onClick = { showSessionInfo = true },
        )
    }

    // ------------------------------------------------------------------------
    // 各类底部弹窗
    // ------------------------------------------------------------------------

    if (showModelPicker) {
        ModelPickerSheet(
            agentId = agentId,
            host = host,
            options = options,
            running = isRunning,
            onSetOption = { optId, value -> sessionModel.setConfigOption(optId, value) },
            onSwitchAgent = { targetId -> sessionModel.stageAgentSwitch(targetId) },
            onDismiss = { showModelPicker = false },
        )
    }

    if (showModePicker && modeOption != null) {
        PermissionModeSheet(
            option = modeOption,
            running = isRunning,
            onSelect = { chosen ->
                val choice = modeOption.choices.orEmpty().firstOrNull { it.value == chosen }
                val apply = { sessionModel.setConfigOption(modeOption.id, ConfigValue.Text(chosen)) }
                if (choice == null) {
                    apply()
                } else {
                    scope.pickMode(host.app?.lock, choice, (modeOption.value as? ConfigValue.Text)?.value, apply)
                }
            },
            onDismiss = { showModePicker = false },
        )
    }

    if (showSessionInfo) {
        SessionInfoSheet(
            sessionModel = sessionModel,
            host = host,
            onNavigate = onNavigate,
            onDismiss = { showSessionInfo = false },
        )
    }

    if (showPlusSheet) {
        ComposerPlusSheet(
            hasCommands = !view?.commands.isNullOrEmpty(),
            hasHistory = combinedHistory.isNotEmpty(),
            hasProjectFolder = projectFolder.isNotBlank(),
            onPickImage = {
                showPlusSheet = false
                imagePicker.launch("image/*")
            },
            onPickFile = {
                showPlusSheet = false
                filePicker.launch("*/*")
            },
            onMentionProjectFile = {
                showPlusSheet = false
                ensureProjectFilesLoaded()
                showFilePickerSheet = true
            },
            onOpenCommands = {
                showPlusSheet = false
                showCommandsSheet = true
            },
            onOpenHistory = {
                showPlusSheet = false
                showHistorySheet = true
            },
            onOpenSideChat = {
                showPlusSheet = false
                onOpenSideChat(null)
            },
            onDismiss = { showPlusSheet = false },
        )
    }

    if (showFilePickerSheet) {
        MentionFilePickerSheet(
            paths = projectFiles,
            loading = loadingProjectFiles,
            onPick = { path ->
                sessionModel.addSharedFile(path)
                val suffix = if (draft.isBlank() || draft.endsWith(" ") || draft.endsWith("\n")) "@$path " else " @$path "
                sessionModel.updateDraft(draft + suffix)
                showFilePickerSheet = false
            },
            onDismiss = { showFilePickerSheet = false },
        )
    }

    if (showCommandsSheet) {
        SlashCommandsSheet(
            commands = view?.commands.orEmpty(),
            onPick = { cmd ->
                sessionModel.updateDraft("/${cmd.name} ")
                showCommandsSheet = false
            },
            onDismiss = { showCommandsSheet = false },
        )
    }

    if (showHistorySheet) {
        SentHistorySheet(
            items = combinedHistory,
            onPick = { text ->
                sessionModel.updateDraft(text)
                showHistorySheet = false
            },
            onDismiss = { showHistorySheet = false },
        )
    }

    val pastedPreview = previewingPaste
    if (pastedPreview != null) {
        PastedBlockPreviewDialog(
            block = pastedPreview,
            onRemove = {
                sessionModel.removePaste(pastedPreview.id)
                previewingPaste = null
            },
            onDismiss = { previewingPaste = null },
        )
    }
}

// ============================================================================
// 上方提示条：离线待发 / 排队中 / 换 Agent 横幅
// ============================================================================

/**
 * Messages sent while the computer was away, which go once it is back, and those it did not take,
 * each with why: Retry sends one again, tapping it puts it back in the box to change it.
 */
@Composable
private fun UnsentMessagesStrip(
    messages: List<UnsentMessage>,
    isOnline: Boolean,
    onSendNow: () -> Unit,
    onRetry: (String) -> Unit,
    onEdit: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.warningTint)
            .border(0.5.dp, colors.line, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        messages.forEach { item ->
            val failure = item.failure
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuIconView(
                    icon = if (failure == null) KettuIcon.Clock else KettuIcon.AlertCircle,
                    size = 14.dp,
                    tint = if (failure == null) colors.warning else colors.dangerStrong,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            enabled = failure != null,
                            onClickLabel = KettuStrings.t("Edit"),
                            onClick = { onEdit(item.id) },
                        )
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = unsentLabel(item),
                        style = KettuType.facts,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = failure ?: KettuStrings.t("Sends when it is back"),
                        style = KettuType.tag,
                        color = if (failure == null) colors.ink3 else colors.dangerStrong,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val actionLabel = when {
                    failure != null -> KettuStrings.t("Retry")
                    isOnline -> KettuStrings.t("Send now")
                    else -> null
                }
                if (actionLabel != null) {
                    Text(
                        text = actionLabel,
                        style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.control,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { if (failure != null) onRetry(item.id) else onSendNow() }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
                KettuIconView(
                    icon = KettuIcon.Close,
                    size = 14.dp,
                    tint = colors.ink3,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClickLabel = KettuStrings.t("Remove")) { onRemove(item.id) }
                        .padding(4.dp),
                )
            }
        }
    }
}

/** A message's text on one line, or the names of what it carries when it has none. */
private fun unsentLabel(message: UnsentMessage): String {
    val text = message.text.replace("\n", " ").trim()
    if (text.isNotEmpty()) return text
    return message.content
        .mapNotNull { (it as? UserContent.Ref)?.ref }
        .mapNotNull { ref ->
            when (ref) {
                is ContentRef.AttachmentRef -> ref.attachment.name
                is ContentRef.Link -> ref.name
                else -> null
            }
        }
        .joinToString(", ")
}

@Composable
private fun RewoundBanner(
    turns: Int,
    busy: Boolean,
    onPutBack: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.composerCard)
            .border(0.5.dp, colors.line, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KettuIconView(icon = KettuIcon.Undo, size = 14.dp, tint = colors.ink2)
        Text(
            text = formatRewoundTurnsLabel(turns),
            style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
            color = colors.ink2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = KettuStrings.t("Put back"),
            style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
            color = if (busy) colors.ink3 else colors.control,
            modifier = Modifier
                .alpha(if (busy) 0.55f else 1f)
                .clip(RoundedCornerShape(6.dp))
                .clickable(enabled = !busy, onClick = onPutBack)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun SwitchAgentBanner(
    targetAgentId: String,
    targetAgentName: String,
    summarize: Boolean,
    onToggleSummarize: (Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.primaryBg)
            .border(0.5.dp, colors.control.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AgentMark(agentId = targetAgentId, size = 18.dp)
            Text(
                text = KettuStrings.tf("Next message switches to %@", targetAgentName),
                style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                color = colors.primaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = KettuStrings.t("Cancel"),
                style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                color = colors.ink2,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = KettuStrings.t("Summarize context"),
                    style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                )
                Text(
                    text = KettuStrings.t("Hand off a concise summary instead of raw turns"),
                    style = KettuType.tag,
                    color = colors.ink3,
                )
            }
            KettuSwitch(checked = summarize, onCheckedChange = onToggleSummarize)
        }
    }
}

// ============================================================================
// 内联斜杠命令 & @ 文件补全浮层
// ============================================================================

@Composable
private fun InlineSlashCommandPopup(
    commands: List<SlashCommand>,
    onPick: (SlashCommand) -> Unit,
) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.raised)
            .border(0.5.dp, colors.lineStrong, RoundedCornerShape(14.dp))
            .heightIn(max = 200.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        commands.forEachIndexed { idx, cmd ->
            if (idx > 0) HorizontalDivider(color = colors.lineSubtle, thickness = 0.5.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(cmd) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "/${cmd.name}",
                    style = KettuType.code.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.control,
                )
                Text(
                    text = cmd.description,
                    style = KettuType.facts,
                    color = colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun InlineMentionFilesPopup(
    paths: List<String>,
    loading: Boolean,
    onPick: (String) -> Unit,
) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.raised)
            .border(0.5.dp, colors.lineStrong, RoundedCornerShape(14.dp))
            .heightIn(max = 200.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        if (loading && paths.isEmpty()) {
            Text(
                text = KettuStrings.t("Loading project files…"),
                style = KettuType.facts,
                color = colors.ink3,
                modifier = Modifier.padding(12.dp),
            )
        } else {
            paths.forEachIndexed { idx, path ->
                if (idx > 0) HorizontalDivider(color = colors.lineSubtle, thickness = 0.5.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(path) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KettuIconView(icon = KettuIcon.File, size = 14.dp, tint = colors.ink3)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = path.substringAfterLast('/'),
                            style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val folder = path.substringBeforeLast('/', "")
                        if (folder.isNotEmpty()) {
                            Text(
                                text = folder,
                                style = KettuType.tag,
                                color = colors.faint,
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

// ============================================================================
// 卡片内芯片与胶囊组件
// ============================================================================

@Composable
private fun AnnotationChip(
    annotation: ReplyAnnotation,
    onRemove: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.primaryBg)
            .border(0.5.dp, colors.control.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        KettuIconView(icon = KettuIcon.Quote, size = 12.dp, tint = colors.primaryInk)
        Text(
            text = "${annotation.quote.take(24).replace("\n", " ")} · ${annotation.note.take(24)}",
            style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
            color = colors.primaryInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        KettuIconView(
            icon = KettuIcon.Close,
            size = 12.dp,
            tint = colors.primaryInk,
            modifier = Modifier.clickable(onClick = onRemove),
        )
    }
}

@Composable
private fun PastedBlockChip(
    block: PastedText,
    onPreview: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = Palette.colors
    val sizeLabel = String.format(Locale.US, "%.1fk", block.text.length / 1000.0)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.subtle)
            .border(0.5.dp, colors.line, RoundedCornerShape(10.dp))
            .clickable(onClick = onPreview)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        KettuIconView(icon = KettuIcon.File, size = 13.dp, tint = colors.control)
        Text(
            text = KettuStrings.tf("Pasted text · %@ chars", sizeLabel),
            style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
            color = colors.ink,
            maxLines = 1,
        )
        KettuIconView(
            icon = KettuIcon.Close,
            size = 12.dp,
            tint = colors.ink3,
            modifier = Modifier.clickable(onClick = onRemove),
        )
    }
}

@Composable
private fun AttachmentChip(
    icon: KettuIcon,
    label: String,
    onRemove: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.subtle)
            .border(0.5.dp, colors.line, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        KettuIconView(icon = icon, size = 13.dp, tint = colors.ink2)
        Text(
            text = label,
            style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        KettuIconView(
            icon = KettuIcon.Close,
            size = 12.dp,
            tint = colors.ink3,
            modifier = Modifier.clickable(onClick = onRemove),
        )
    }
}

@Composable
private fun ComposerPillButton(
    icon: @Composable () -> Unit,
    label: String,
    tint: Color,
    bg: Color,
    trailingChevron: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        icon()
        Text(
            text = label,
            style = KettuType.pill,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingChevron) {
            KettuIconView(icon = KettuIcon.ChevronDown, size = 12.dp, tint = tint.copy(alpha = 0.7f))
        }
    }
}

/**
 * Formats the TalkBack accessibility label for the composer model trigger, naming the active
 * speed tier (and optional effort/mode label) alongside the model name.
 */
internal fun formatModelAccessibilityLabel(
    modelName: String,
    activeSpeed: ActiveSpeed? = null,
    effortLabel: String? = null,
): String {
    val detail = buildList {
        add(modelName)
        activeSpeed?.label?.takeIf { it.isNotBlank() }?.let { add(it) }
        effortLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
    }.joinToString(", ")
    return KettuStrings.tf("Model, %@", detail)
}

/**
 * Composer model trigger pill: agent mark, model name, active speed indicator (blue bolt for
 * legacy boolean Fast mode, or accent/warning badge for multi-tier `service-tier`), optional
 * effort or Ultracode suffix, and trailing chevron.
 */
@Composable
private fun ModelComposerPill(
    agentId: String,
    modelName: String,
    activeSpeed: ActiveSpeed?,
    effortLabel: String?,
    ultracodeOn: Boolean,
    compactSpeed: Boolean,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    val a11yLabel = formatModelAccessibilityLabel(
        modelName = modelName,
        activeSpeed = activeSpeed,
        effortLabel = if (ultracodeOn) "Ultracode" else effortLabel,
    )
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(colors.subtle)
            .semantics(mergeDescendants = true) { contentDescription = a11yLabel }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        AgentMark(agentId = agentId, size = 14.dp)
        Text(
            text = modelName,
            style = KettuType.pill,
            color = colors.ink,
            maxLines = 1,
            softWrap = false,
        )
        if (activeSpeed != null) {
            SpeedTierIndicator(speed = activeSpeed, compact = compactSpeed)
        }
        if (ultracodeOn) {
            Text(
                text = "Ultracode",
                style = KettuType.pill.copy(fontWeight = FontWeight.SemiBold),
                color = colors.ultra,
                maxLines = 1,
                softWrap = false,
            )
        } else if (!effortLabel.isNullOrBlank()) {
            Text(
                text = effortLabel,
                style = KettuType.pill,
                color = colors.ink3,
                maxLines = 1,
                softWrap = false,
            )
        }
        KettuIconView(icon = KettuIcon.ChevronDown, size = 12.dp, tint = colors.ink.copy(alpha = 0.7f))
    }
}

/**
 * Compact speed indicator matching Desktop and iOS badge tones:
 * - Legacy boolean fast toggle: accent blue bolt.
 * - Multi-tier `service-tier`: accent blue badge for Fast, amber/warning badge for Ultrafast.
 *   When [compact] is true on narrow widths, Fast collapses to a blue bolt and Ultrafast collapses
 *   to an amber-tinted bolt pill so both tiers remain distinct without crushing the model name.
 */
@Composable
internal fun SpeedTierIndicator(
    speed: ActiveSpeed,
    compact: Boolean = false,
) {
    val colors = Palette.colors
    val fg = if (speed.isUltrafast) colors.warning else colors.control
    val bg = if (speed.isUltrafast) colors.warning.copy(alpha = 0.14f) else colors.control.copy(alpha = 0.12f)

    if (!speed.isSelect || (compact && !speed.isUltrafast)) {
        KettuIconView(
            icon = KettuIcon.Bolt,
            size = 13.dp,
            tint = fg,
            modifier = Modifier.clearAndSetSemantics {},
        )
    } else {
        Row(
            modifier = Modifier
                .height(18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(bg)
                .clearAndSetSemantics {}
                .padding(horizontal = if (compact) 4.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        ) {
            KettuIconView(icon = KettuIcon.Bolt, size = 11.dp, tint = fg)
            if (!compact) {
                Text(
                    text = speed.label,
                    style = KettuType.tag.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 12.sp,
                    ),
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * Measures [full] first; when it fits within [availableWidth], places [full], otherwise
 * subcomposes and places [compact] (matching SwiftUI's horizontal `ViewThatFits`).
 */
@Composable
private fun HorizontalFitOrCompact(
    availableWidth: Dp,
    modifier: Modifier = Modifier,
    full: @Composable () -> Unit,
    compact: @Composable () -> Unit,
) {
    SubcomposeLayout(modifier = modifier) { constraints ->
        val limitPx = availableWidth.roundToPx()
        val unconstrained = constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
        val fullPlaceables = subcompose("full", full).map { it.measure(unconstrained) }
        val fullWidth = fullPlaceables.maxOfOrNull { it.width } ?: 0
        val chosen = if (fullWidth <= limitPx) {
            fullPlaceables
        } else {
            subcompose("compact", compact).map { it.measure(unconstrained) }
        }
        val width = chosen.maxOfOrNull { it.width } ?: 0
        val height = chosen.maxOfOrNull { it.height } ?: 0
        layout(width.coerceAtLeast(constraints.minWidth), height.coerceAtLeast(constraints.minHeight)) {
            chosen.forEach { it.placeRelative(0, 0) }
        }
    }
}

// ============================================================================
// Composer footer status strip (leading host/project, trailing usage metrics)
// ============================================================================

/** Horizontal slot order of the composer footer, matching desktop and iOS. */
internal enum class ComposerFooterSlot {
    PLACE,
    METRICS,
}

internal val COMPOSER_FOOTER_SLOT_ORDER: List<ComposerFooterSlot> = listOf(
    ComposerFooterSlot.PLACE,
    ComposerFooterSlot.METRICS,
)

/** Ordered usage indicators displayed on the trailing side of the composer footer. */
internal sealed interface ComposerFooterMetric {
    data class Speed(val tokensPerSecond: Int) : ComposerFooterMetric
    data class Limits(val ratios: List<Float>) : ComposerFooterMetric
    data class Cache(val indicator: PromptCacheFooterIndicator) : ComposerFooterMetric
    data class Context(val share: Float, val percent: Int) : ComposerFooterMetric
    data object Info : ComposerFooterMetric
}

/** Structured presentation model for the composer footer row. */
internal data class ComposerFooterModel(
    val slots: List<ComposerFooterSlot>,
    val placeLabel: String,
    val metrics: List<ComposerFooterMetric>,
)

/** Computed horizontal placement for the composer footer slots. */
internal data class ComposerFooterLayoutPlan(
    val leadingWidthPx: Int,
    val trailingWidthPx: Int,
    val leadingX: Int,
    val trailingX: Int,
    val showSpeed: Boolean,
)

/** Progressive degradation tiers for trailing footer metrics on constrained widths. */
internal enum class ComposerFooterMetricsTier {
    FULL,
    NO_SPEED,
    COMPACT_CACHE,
    NO_CACHE,
}

/** Computed horizontal placement and active degradation tier for the composer footer row. */
internal data class ComposerFooterTierPlan(
    val tier: ComposerFooterMetricsTier,
    val leadingWidthPx: Int,
    val trailingWidthPx: Int,
    val leadingX: Int,
    val trailingX: Int,
)

/**
 * Builds the composer footer model with host/project on the leading side and usage metrics
 * (optional TPS, optional plan limit rings, optional prompt cache pill, and context pie/percent
 * or info icon) on the trailing side, matching the desktop and iOS tray order.
 */
internal fun buildComposerFooterModel(
    hostName: String,
    projectFolder: String,
    projectName: String? = null,
    isScratch: Boolean = false,
    limitRatios: List<Float>,
    usage: SessionUsage?,
    outputSpeed: OutputSpeed?,
    promptCache: PromptCacheFooterIndicator? = null,
): ComposerFooterModel {
    val trimmedHost = hostName.trim()
    val folderName = projectFolder
        .trimEnd('/', '\\')
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .trim()
    val projectSegment = when {
        isScratch -> KettuStrings.t("No project")
        !projectName.isNullOrBlank() -> projectName.trim()
        else -> folderName
    }
    val placeLabel = when {
        trimmedHost.isNotEmpty() && projectSegment.isNotEmpty() -> "$trimmedHost \u00B7 $projectSegment"
        trimmedHost.isNotEmpty() -> trimmedHost
        else -> projectSegment
    }

    val metrics = buildList {
        val rate = outputSpeed?.last?.let { sample ->
            if (sample.ms > 0.0) (sample.tokens * 1000.0 / sample.ms).toInt() else null
        }
        if (rate != null && rate > 0) {
            add(ComposerFooterMetric.Speed(rate))
        }
        if (limitRatios.isNotEmpty()) {
            add(ComposerFooterMetric.Limits(limitRatios))
        }
        if (promptCache != null) {
            add(ComposerFooterMetric.Cache(promptCache))
        }
        if (usage != null && usage.size > 0) {
            add(
                ComposerFooterMetric.Context(
                    share = usage.share.toFloat(),
                    percent = (usage.share * 100.0).toInt(),
                ),
            )
        } else {
            add(ComposerFooterMetric.Info)
        }
    }

    return ComposerFooterModel(
        slots = COMPOSER_FOOTER_SLOT_ORDER,
        placeLabel = placeLabel,
        metrics = metrics,
    )
}

/**
 * Resolves non-overlapping horizontal bounds for the leading host/project label and the trailing
 * usage metrics group across progressive fallback tiers:
 * 1. Keep full metrics when the leading label still receives at least [minLeadingWidthPx].
 * 2. Otherwise step through [tierWidthsPx] (drop speed, compact cache label, drop cache) and pick
 *    the first tier that fits cleanly.
 * 3. On extreme narrow viewports where no tier fits, clamp the most compact tier safely.
 */
internal fun resolveComposerFooterTierPlan(
    totalWidthPx: Int,
    gapPx: Int,
    minLeadingWidthPx: Int,
    tierWidthsPx: List<Pair<ComposerFooterMetricsTier, Int>>,
): ComposerFooterTierPlan {
    val safeTotal = totalWidthPx.coerceAtLeast(0)
    val safeGap = gapPx.coerceAtLeast(0)
    val safeMinLeading = minLeadingWidthPx.coerceAtLeast(0)
    val candidates = tierWidthsPx.ifEmpty { listOf(ComposerFooterMetricsTier.FULL to 0) }
    val chosen = candidates.firstOrNull { (_, width) ->
        width.coerceAtLeast(0) + safeGap + safeMinLeading <= safeTotal
    } ?: candidates.last()
    val trailingWidth = chosen.second.coerceAtLeast(0).coerceAtMost(safeTotal)
    val leadingWidth = (safeTotal - trailingWidth - safeGap).coerceAtLeast(0)
    val trailingX = (safeTotal - trailingWidth).coerceAtLeast(0)
    return ComposerFooterTierPlan(
        tier = chosen.first,
        leadingWidthPx = leadingWidth,
        trailingWidthPx = trailingWidth,
        leadingX = 0,
        trailingX = trailingX,
    )
}

/**
 * Resolves non-overlapping horizontal bounds for the leading host/project label and the trailing
 * usage metrics group.
 *
 * The trailing group is measured first and anchored to the trailing edge so long host or project
 * names truncate cleanly with an ellipsis on the left without displacing metrics. On very narrow
 * viewports or oversized font scales where full metrics would squeeze the leading label below
 * [minLeadingWidthPx], the secondary TPS indicator drops first while primary indicators (plan
 * limits and context usage) remain visible.
 */
internal fun resolveComposerFooterLayout(
    totalWidthPx: Int,
    gapPx: Int,
    minLeadingWidthPx: Int,
    fullTrailingWidthPx: Int,
    compactTrailingWidthPx: Int,
    hasSpeed: Boolean,
): ComposerFooterLayoutPlan {
    val safeTotal = totalWidthPx.coerceAtLeast(0)
    val safeGap = gapPx.coerceAtLeast(0)
    val safeMinLeading = minLeadingWidthPx.coerceAtLeast(0)
    val safeFullTrailing = fullTrailingWidthPx.coerceAtLeast(0)
    val safeCompactTrailing = compactTrailingWidthPx.coerceAtLeast(0)

    val dropSpeed = hasSpeed &&
        safeCompactTrailing < safeFullTrailing &&
        safeFullTrailing + safeGap + safeMinLeading > safeTotal
    val showSpeed = hasSpeed && !dropSpeed
    val preferredTrailing = if (showSpeed) safeFullTrailing else safeCompactTrailing
    val trailingWidth = preferredTrailing.coerceAtMost(safeTotal)
    val leadingWidth = (safeTotal - trailingWidth - safeGap).coerceAtLeast(0)
    val trailingX = (safeTotal - trailingWidth).coerceAtLeast(0)

    return ComposerFooterLayoutPlan(
        leadingWidthPx = leadingWidth,
        trailingWidthPx = trailingWidth,
        leadingX = 0,
        trailingX = trailingX,
        showSpeed = showSpeed,
    )
}

private fun metricsForTier(
    metrics: List<ComposerFooterMetric>,
    tier: ComposerFooterMetricsTier,
): Pair<List<ComposerFooterMetric>, Boolean> = when (tier) {
    ComposerFooterMetricsTier.FULL -> metrics to false
    ComposerFooterMetricsTier.NO_SPEED -> metrics.filterNot { it is ComposerFooterMetric.Speed } to false
    ComposerFooterMetricsTier.COMPACT_CACHE -> metrics.filterNot { it is ComposerFooterMetric.Speed } to true
    ComposerFooterMetricsTier.NO_CACHE -> metrics.filterNot {
        it is ComposerFooterMetric.Speed || it is ComposerFooterMetric.Cache
    } to false
}

@Composable
private fun ComposerFooterRow(
    model: ComposerFooterModel,
    linkVisual: HostLinkVisual,
    projectIcon: ProjectIcon?,
    horizontalPadding: Dp,
    onClick: () -> Unit,
) {
    SubcomposeLayout(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 7.dp),
    ) { constraints ->
        val gapPx = 8.dp.roundToPx()
        val minLeadingPx = 72.dp.roundToPx()
        val unconstrained = Constraints(
            minWidth = 0,
            maxWidth = Constraints.Infinity,
            minHeight = 0,
            maxHeight = constraints.maxHeight,
        )

        val hasSpeed = model.metrics.any { it is ComposerFooterMetric.Speed }
        val cacheMetric = model.metrics.firstOrNull { it is ComposerFooterMetric.Cache } as? ComposerFooterMetric.Cache
        val hasCompactCache = cacheMetric != null && cacheMetric.indicator.compactLabel != cacheMetric.indicator.label

        val candidateTiers = buildList {
            add(ComposerFooterMetricsTier.FULL)
            if (hasSpeed) add(ComposerFooterMetricsTier.NO_SPEED)
            if (hasCompactCache) add(ComposerFooterMetricsTier.COMPACT_CACHE)
            if (cacheMetric != null) add(ComposerFooterMetricsTier.NO_CACHE)
        }

        val measuredByTier = LinkedHashMap<ComposerFooterMetricsTier, List<androidx.compose.ui.layout.Placeable>>()
        val tierWidths = ArrayList<Pair<ComposerFooterMetricsTier, Int>>(candidateTiers.size)

        val firstMetrics = metricsForTier(model.metrics, ComposerFooterMetricsTier.FULL)
        val fullPlaceables = subcompose("trailing_full") {
            ComposerFooterMetricsRow(metrics = firstMetrics.first, compactCache = firstMetrics.second)
        }.map { it.measure(unconstrained) }
        val fullWidth = fullPlaceables.maxOfOrNull { it.width } ?: 0
        measuredByTier[ComposerFooterMetricsTier.FULL] = fullPlaceables
        tierWidths.add(ComposerFooterMetricsTier.FULL to fullWidth)

        val totalWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            (fullWidth + gapPx + minLeadingPx).coerceAtLeast(constraints.minWidth)
        }

        // Only measure progressively more compact tiers when the previous tier overflows budget.
        if (fullWidth + gapPx + minLeadingPx > totalWidth) {
            for (idx in 1 until candidateTiers.size) {
                val tier = candidateTiers[idx]
                val (tierMetrics, compactCache) = metricsForTier(model.metrics, tier)
                if (tierMetrics.isEmpty()) continue
                val placeables = subcompose("trailing_${tier.name}") {
                    ComposerFooterMetricsRow(metrics = tierMetrics, compactCache = compactCache)
                }.map { it.measure(unconstrained) }
                val width = placeables.maxOfOrNull { it.width } ?: 0
                measuredByTier[tier] = placeables
                tierWidths.add(tier to width)
                if (width + gapPx + minLeadingPx <= totalWidth) break
            }
        }

        val plan = resolveComposerFooterTierPlan(
            totalWidthPx = totalWidth,
            gapPx = gapPx,
            minLeadingWidthPx = minLeadingPx,
            tierWidthsPx = tierWidths,
        )

        val chosenRaw = measuredByTier[plan.tier] ?: fullPlaceables
        val chosenRawWidth = chosenRaw.maxOfOrNull { it.width } ?: 0
        val chosenTrailing = if (chosenRawWidth <= totalWidth) {
            chosenRaw
        } else {
            val (clampedMetrics, compactCache) = metricsForTier(model.metrics, plan.tier)
            subcompose("trailing_clamped_${plan.tier.name}") {
                ComposerFooterMetricsRow(metrics = clampedMetrics, compactCache = compactCache)
            }.map { it.measure(constraints.copy(minWidth = 0, maxWidth = plan.trailingWidthPx)) }
        }

        val leadingPlaceables = if (plan.leadingWidthPx > 0) {
            subcompose("leading_place") {
                ComposerFooterPlaceRow(
                    linkVisual = linkVisual,
                    placeLabel = model.placeLabel,
                    projectIcon = projectIcon,
                )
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
            leadingPlaceables.maxOfOrNull { it.height } ?: 0,
            chosenTrailing.maxOfOrNull { it.height } ?: 0,
            constraints.minHeight,
        )

        layout(totalWidth, height) {
            model.slots.forEach { slot ->
                when (slot) {
                    ComposerFooterSlot.PLACE -> {
                        leadingPlaceables.forEach { placeable ->
                            val y = (height - placeable.height) / 2
                            placeable.placeRelative(plan.leadingX, y)
                        }
                    }

                    ComposerFooterSlot.METRICS -> {
                        chosenTrailing.forEach { placeable ->
                            val y = (height - placeable.height) / 2
                            val x = (totalWidth - placeable.width).coerceAtLeast(0)
                            placeable.placeRelative(x, y)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComposerFooterPlaceRow(
    linkVisual: HostLinkVisual,
    placeLabel: String,
    projectIcon: ProjectIcon? = null,
) {
    val colors = Palette.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.Start),
    ) {
        ConnectionStatusDot(state = linkVisual, size = 6.dp)
        if (projectIcon != null) {
            ProjectIconMark(
                icon = projectIcon,
                size = 12.dp,
                defaultTint = colors.ink3,
                iconDefaultTint = colors.ink3,
            )
        }
        Text(
            text = placeLabel,
            style = KettuType.tag,
            color = colors.ink3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun ComposerFooterMetricsRow(
    metrics: List<ComposerFooterMetric>,
    compactCache: Boolean = false,
) {
    val colors = Palette.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    ) {
        metrics.forEach { metric ->
            when (metric) {
                is ComposerFooterMetric.Speed -> {
                    Text(
                        text = "${metric.tokensPerSecond} tok/s",
                        style = KettuType.tag,
                        color = colors.faint,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                is ComposerFooterMetric.Limits -> {
                    ConcentricLimitRings(
                        ratios = metric.ratios,
                        size = 18.dp,
                        strokeWidth = 2.dp,
                    )
                }

                is ComposerFooterMetric.Cache -> {
                    PromptCacheFooterPill(
                        indicator = metric.indicator,
                        compact = compactCache,
                    )
                }

                is ComposerFooterMetric.Context -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ContextPie(fraction = metric.share, size = 14.dp)
                        Text(
                            text = "${metric.percent}%",
                            style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                            color = colors.ink2,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                ComposerFooterMetric.Info -> {
                    KettuIconView(icon = KettuIcon.Info, size = 13.dp, tint = colors.faint)
                }
            }
        }
    }
}

@Composable
private fun PromptCacheFooterPill(
    indicator: PromptCacheFooterIndicator,
    compact: Boolean,
) {
    val colors = Palette.colors
    val isWarning = indicator.tone == PromptCacheTone.WARNING
    val backgroundColor = if (isWarning) colors.warningTint else colors.selected
    val iconColor = if (isWarning) colors.warning else colors.ink3
    val textColor = if (isWarning) colors.warning else colors.ink2
    val icon = when (indicator.iconKind) {
        PromptCacheIconKind.TIMER -> KettuIcon.Timer
        PromptCacheIconKind.DATABASE -> KettuIcon.Database
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(backgroundColor)
            .clearAndSetSemantics { contentDescription = indicator.contentDescription }
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        KettuIconView(icon = icon, size = 11.dp, tint = iconColor)
        Text(
            text = if (compact) indicator.compactLabel else indicator.label,
            style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
            color = textColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

// ============================================================================
// + 附件与命令面板、@ 文件搜索 Sheet、/ 命令列表 Sheet、发送历史 Sheet、粘贴预览弹窗
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComposerPlusSheet(
    hasCommands: Boolean,
    hasHistory: Boolean,
    hasProjectFolder: Boolean,
    onPickImage: () -> Unit,
    onPickFile: () -> Unit,
    onMentionProjectFile: () -> Unit,
    onOpenCommands: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSideChat: () -> Unit,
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
                subtitle = KettuStrings.t("Attach an image from this device"),
                onClick = onPickImage,
            )
            PlusSheetActionRow(
                icon = KettuIcon.Attach,
                title = KettuStrings.t("Choose file"),
                subtitle = KettuStrings.t("Upload a file to the host"),
                onClick = onPickFile,
            )
            if (hasProjectFolder) {
                PlusSheetActionRow(
                    icon = KettuIcon.At,
                    title = KettuStrings.t("Mention project file"),
                    subtitle = KettuStrings.t("Fuzzy search files in this workspace"),
                    onClick = onMentionProjectFile,
                )
            }
            if (hasCommands) {
                PlusSheetActionRow(
                    icon = KettuIcon.Slash,
                    title = KettuStrings.t("Slash commands"),
                    subtitle = KettuStrings.t("Browse available session commands"),
                    onClick = onOpenCommands,
                )
            }
            if (hasHistory) {
                PlusSheetActionRow(
                    icon = KettuIcon.History,
                    title = KettuStrings.t("Sent history"),
                    subtitle = KettuStrings.t("Reuse a previous message"),
                    onClick = onOpenHistory,
                )
            }
            HorizontalDivider(
                color = colors.lineSubtle,
                thickness = 0.5.dp,
                modifier = Modifier.padding(vertical = 4.dp),
            )
            PlusSheetActionRow(
                icon = KettuIcon.SideChat,
                title = KettuStrings.t("Ask in side chat"),
                subtitle = KettuStrings.t("Ask a quick /btw question without interrupting"),
                tint = colors.control,
                onClick = onOpenSideChat,
            )
        }
    }
}

@Composable
private fun PlusSheetActionRow(
    icon: KettuIcon,
    title: String,
    subtitle: String,
    tint: Color = Palette.colors.iconInk,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.subtle),
            contentAlignment = Alignment.Center,
        ) {
            KettuIconView(icon = icon, size = 18.dp, tint = tint)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(text = title, style = KettuType.body.copy(fontWeight = FontWeight.Medium), color = colors.ink)
            Text(text = subtitle, style = KettuType.facts, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MentionFilePickerSheet(
    paths: List<String>,
    loading: Boolean,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, paths) {
        if (query.isBlank()) paths.take(40)
        else PathFilter.filter(query, paths, 40).matches.map { it.path }
    }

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
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = KettuStrings.t("Mention file"),
                style = KettuType.navTitle,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            SheetSearchBar(
                value = query,
                onValueChange = { query = it },
                placeholder = KettuStrings.t("Search project files…"),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                when {
                    loading && paths.isEmpty() -> {
                        Text(KettuStrings.t("Loading project files…"), style = KettuType.facts, color = colors.ink3, modifier = Modifier.padding(12.dp))
                    }
                    filtered.isEmpty() -> {
                        Text(KettuStrings.t("No matching files"), style = KettuType.facts, color = colors.ink3, modifier = Modifier.padding(12.dp))
                    }
                    else -> {
                        filtered.forEachIndexed { idx, path ->
                            if (idx > 0) HorizontalDivider(color = colors.lineSubtle, thickness = 0.5.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPick(path) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                KettuIconView(icon = KettuIcon.File, size = 16.dp, tint = colors.ink3)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(path.substringAfterLast('/'), style = KettuType.body.copy(fontSize = 15.sp), color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val dir = path.substringBeforeLast('/', "")
                                    if (dir.isNotEmpty()) {
                                        Text(dir, style = KettuType.tag, color = colors.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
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
private fun SlashCommandsSheet(
    commands: List<SlashCommand>,
    onPick: (SlashCommand) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, commands) {
        if (query.isBlank()) commands
        else commands.filter {
            it.name.contains(query, ignoreCase = true) || it.description.contains(query, ignoreCase = true)
        }
    }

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
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = KettuStrings.t("Slash commands"),
                style = KettuType.navTitle,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            SheetSearchBar(
                value = query,
                onValueChange = { query = it },
                placeholder = KettuStrings.t("Filter commands…"),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                filtered.forEachIndexed { idx, cmd ->
                    if (idx > 0) HorizontalDivider(color = colors.lineSubtle, thickness = 0.5.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPick(cmd) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("/${cmd.name}", style = KettuType.code.copy(fontWeight = FontWeight.SemiBold), color = colors.control)
                            if (!cmd.inputHint.isNullOrBlank()) {
                                Text(cmd.inputHint!!, style = KettuType.tag, color = colors.faint)
                            }
                        }
                        if (cmd.description.isNotBlank()) {
                            Text(cmd.description, style = KettuType.facts, color = colors.ink3, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SentHistorySheet(
    items: List<String>,
    onPick: (String) -> Unit,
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
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = KettuStrings.t("Sent history"),
                style = KettuType.navTitle,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                items.forEachIndexed { idx, text ->
                    if (idx > 0) HorizontalDivider(color = colors.lineSubtle, thickness = 0.5.dp)
                    Text(
                        text = text,
                        style = KettuType.body.copy(fontSize = 14.5.sp),
                        color = colors.ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPick(text) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PastedBlockPreviewDialog(
    block: PastedText,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = {
            Text(
                text = KettuStrings.tf("Pasted text (%lld chars)", block.text.length),
                style = KettuType.navTitle,
                color = colors.ink,
            )
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.codeBlock)
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
            ) {
                Text(
                    text = block.text.take(4000) + if (block.text.length > 4000) "\n…" else "",
                    style = KettuType.code,
                    color = colors.threadInk,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { clipboard.setText(AnnotatedString(block.text)) }) {
                    Text(KettuStrings.t("Copy"), color = colors.control)
                }
                TextButton(onClick = onDismiss) {
                    Text(KettuStrings.t("Done"), color = colors.ink)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onRemove) {
                Text(KettuStrings.t("Remove"), color = colors.dangerStrong)
            }
        },
    )
}

@Composable
private fun SheetSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(shape)
            .background(colors.subtle)
            .border(0.5.dp, colors.line, shape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KettuIconView(icon = KettuIcon.Search, size = 16.dp, tint = colors.faint)
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(placeholder, style = KettuType.body.copy(fontSize = 15.sp), color = colors.faint)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = KettuType.body.copy(fontSize = 15.sp, color = colors.ink),
                cursorBrush = SolidColor(colors.control),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            KettuIconView(
                icon = KettuIcon.XCircle,
                size = 16.dp,
                tint = colors.faint,
                modifier = Modifier.clickable { onValueChange("") },
            )
        }
    }
}

// ============================================================================
// 文本、附件读取与模式名辅助函数
// ============================================================================

private fun compactModeLabel(raw: String): String {
    val lower = raw.lowercase(Locale.ROOT)
    return when {
        "bypass" in lower || "full" in lower || "danger" in lower -> KettuStrings.t("Bypass")
        "accept" in lower && "edit" in lower -> KettuStrings.t("Auto-edit")
        "plan" in lower -> KettuStrings.t("Plan")
        "default" in lower || "ask" in lower -> KettuStrings.t("Ask")
        else -> raw
    }
}

private fun extractTrailingAtQuery(draft: String): String? {
    val idx = draft.lastIndexOf('@')
    if (idx < 0) return null
    if (idx > 0 && !draft[idx - 1].isWhitespace()) return null
    val tail = draft.substring(idx + 1)
    if (tail.any { it.isWhitespace() }) return null
    return tail
}

private fun replaceTrailingAtQuery(draft: String, replacement: String): String {
    val idx = draft.lastIndexOf('@')
    if (idx < 0) return draft + replacement
    return draft.substring(0, idx) + replacement
}

private fun extractInsertedSegment(previous: String, incoming: String): String {
    var prefix = 0
    val minLen = minOf(previous.length, incoming.length)
    while (prefix < minLen && previous[prefix] == incoming[prefix]) prefix++
    var suffix = 0
    while (suffix < minLen - prefix &&
        previous[previous.length - 1 - suffix] == incoming[incoming.length - 1 - suffix]
    ) {
        suffix++
    }
    val end = (incoming.length - suffix).coerceAtLeast(prefix)
    return incoming.substring(prefix, end)
}

private fun readUriAttachment(
    context: Context,
    uri: Uri,
    fallbackMime: String,
): Triple<ByteArray, String, String> {
    val resolver = context.contentResolver
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "attachment"
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { name = it }
                }
            }
        }
    }
    val bytes = resolver.openInputStream(uri)?.use { readBoundedBytes(it, MAX_UPLOAD_BYTES) }
        ?: throw IllegalStateException("Cannot read selected file")
    if (bytes.isEmpty()) {
        throw IllegalStateException("Selected file is empty.")
    }
    val mime = resolveAttachmentMimeType(
        bytes = bytes,
        reportedMime = resolver.getType(uri),
        fileName = name,
        fallbackMime = fallbackMime,
    )
    return Triple(bytes, mime, name)
}

/** Reads up to [maxBytes] from [input], throwing before buffering unbounded data in memory. */
internal fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) {
            throw IllegalStateException("Attachment exceeds the 20 MB limit.")
        }
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/**
 * Resolves the attachment MIME type using magic bytes for model-supported image formats
 * (PNG, JPEG, GIF, WebP), falling back to [reportedMime], file extension, and [fallbackMime].
 */
internal fun resolveAttachmentMimeType(
    bytes: ByteArray,
    reportedMime: String?,
    fileName: String,
    fallbackMime: String,
): String {
    val sniffedImage = sniffImageMimeType(bytes)
    val normalizedReported = reportedMime?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    val genericReported = normalizedReported == null ||
        normalizedReported == "application/octet-stream" ||
        normalizedReported == "*/*" ||
        normalizedReported.endsWith("/*")

    if (sniffedImage != null && (genericReported || normalizedReported.startsWith("image/"))) {
        return sniffedImage
    }
    if (!genericReported) {
        return normalizedReported!!
    }
    val byExtension = when (fileName.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        "txt", "log" -> "text/plain"
        "md", "markdown" -> "text/markdown"
        "json" -> "application/json"
        "csv" -> "text/csv"
        else -> null
    }
    return byExtension ?: fallbackMime
}

private fun sniffImageMimeType(bytes: ByteArray): String? {
    // PNG: 89 50 4E 47 0D 0A 1A 0A
    if (bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() &&
        bytes[4] == 0x0D.toByte() &&
        bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() &&
        bytes[7] == 0x0A.toByte()
    ) {
        return "image/png"
    }
    // JPEG: FF D8 FF
    if (bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte()
    ) {
        return "image/jpeg"
    }
    // GIF: GIF87a / GIF89a
    if (bytes.size >= 6 &&
        bytes[0] == 'G'.code.toByte() &&
        bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() &&
        bytes[3] == '8'.code.toByte() &&
        (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
        bytes[5] == 'a'.code.toByte()
    ) {
        return "image/gif"
    }
    // WebP: RIFF....WEBP
    if (bytes.size >= 12 &&
        bytes[0] == 'R'.code.toByte() &&
        bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() &&
        bytes[3] == 'F'.code.toByte() &&
        bytes[8] == 'W'.code.toByte() &&
        bytes[9] == 'E'.code.toByte() &&
        bytes[10] == 'B'.code.toByte() &&
        bytes[11] == 'P'.code.toByte()
    ) {
        return "image/webp"
    }
    return null
}
