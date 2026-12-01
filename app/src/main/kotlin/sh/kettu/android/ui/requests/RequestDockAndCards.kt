package sh.kettu.android.ui.requests

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AttentionDot
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuMarkdown
import sh.kettu.android.ui.common.KettuSegmentedControl
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.android.ui.hosts.HostBanner
import sh.kettu.kit.model.BotChangeEntry
import sh.kettu.kit.model.ControlAskEntry
import sh.kettu.kit.model.ControlSurface
import sh.kettu.kit.model.DeviceAccessEntry
import sh.kettu.kit.model.DiffLine
import sh.kettu.kit.model.FormField
import sh.kettu.kit.model.FormValue
import sh.kettu.kit.model.HostRequestEntry
import sh.kettu.kit.model.LineDiff
import sh.kettu.kit.model.MarketPublishEntry
import sh.kettu.kit.model.MemoryWriteEntry
import sh.kettu.kit.model.PendingElicitation
import sh.kettu.kit.model.PendingPermission
import sh.kettu.kit.model.PendingQuestion
import sh.kettu.kit.model.PermissionKind
import sh.kettu.kit.model.PlanDiff
import sh.kettu.kit.model.PlanLine
import sh.kettu.kit.model.ProblemReportEntry
import sh.kettu.kit.model.ProjectHooksEntry
import sh.kettu.kit.model.ProjectMcpEntry
import sh.kettu.kit.model.QuestionAnswer
import sh.kettu.kit.model.SettingsChangeEntry
import sh.kettu.kit.model.SurfaceAccessEntry
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.ToolContent
import sh.kettu.kit.model.ToolEntry
import sh.kettu.kit.model.WorkflowSuggestion
import kotlin.math.ceil

// ============================================================================
// 全部 15 种 ThreadRequest 底部回答停靠区（RequestDock）与 Home 卡片（InlinePendingRequestCard）
// 1:1 复刻 iOS RequestDock.swift / RequestCard.swift / WaitingCards.swift
// ============================================================================

/**
 * 会话页底部请求停靠区（代替 Composer 展示）：
 * - 支持多请求 `< 1 / 3 >` 翻页指示与左右切换
 * - 支持 "Reply instead" 临时切换回输入框（用文字回复替代审批）
 * - 完整覆盖全部 15 种 `ThreadRequest` 交互形态
 */
@Composable
fun RequestDock(
    requests: List<ThreadRequest>,
    activeIndex: Int,
    onSelectIndex: (Int) -> Unit,
    replyInstead: Boolean,
    onToggleReplyInstead: (Boolean) -> Unit,
    onAnswer: (ThreadRequest, String, Map<String, Any?>) -> Unit,
    modifier: Modifier = Modifier,
    failure: (ThreadRequest) -> String? = { null },
    problemReportSaveOnly: Boolean = false,
    problemReportBusy: String? = null,
    onProblemReportSend: ((ThreadRequest.ProblemReport) -> Unit)? = null,
    onProblemReportSave: ((ThreadRequest.ProblemReport) -> Unit)? = null,
    onProblemReportEdit: ((ThreadRequest.ProblemReport) -> Unit)? = null,
    onJumpToEntry: ((String) -> Unit)? = null,
) {
    if (requests.isEmpty()) return
    val colors = Palette.colors
    val haptic = LocalHapticFeedback.current
    val safeIndex = activeIndex.coerceIn(0, requests.lastIndex)
    val current = requests[safeIndex]

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        border = BorderStroke(0.5.dp, colors.line),
        shadowElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶部标题栏：图标 + 一句话标题 + 分页器 / 倒计时 / Reply instead
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(colors.attTint),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(
                        icon = requestIcon(current),
                        size = 14.dp,
                        tint = colors.attDot,
                    )
                }
                Text(
                    text = requestHeadline(current),
                    style = KettuType.rowTitle.copy(fontSize = 15.sp),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                // 多请求翻页控制 < 1 / 3 >
                if (requests.size > 1) {
                    RequestPagerBar(
                        index = safeIndex,
                        count = requests.size,
                        onPrev = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectIndex((safeIndex - 1 + requests.size) % requests.size)
                        },
                        onNext = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectIndex((safeIndex + 1) % requests.size)
                        },
                    )
                } else {
                    val expires = requestExpiresAt(current)
                    if (expires != null) {
                        RequestCountdownChip(
                            expiresAtMs = expires,
                            isSettings = current is ThreadRequest.SettingsChange,
                        )
                    } else if (supportsReplyInstead(current)) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onToggleReplyInstead(!replyInstead) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            KettuIconView(
                                icon = KettuIcon.Keyboard,
                                size = 14.dp,
                                tint = colors.ink2,
                            )
                            Text(
                                text = KettuStrings.t("Reply instead"),
                                style = KettuType.facts,
                                color = colors.ink2,
                            )
                        }
                    }
                }
            }

            // 多请求时若当前请求支持 "Reply instead" 或带倒计时，则在次行呈现
            if (requests.size > 1) {
                val expires = requestExpiresAt(current)
                val showReplyToggle = supportsReplyInstead(current)
                if (expires != null || showReplyToggle) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        if (expires != null) {
                            RequestCountdownChip(
                                expiresAtMs = expires,
                                isSettings = current is ThreadRequest.SettingsChange,
                            )
                        } else {
                            Spacer(Modifier.width(1.dp))
                        }
                        if (showReplyToggle) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onToggleReplyInstead(!replyInstead) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                KettuIconView(icon = KettuIcon.Keyboard, size = 13.dp, tint = colors.ink3)
                                Text(
                                    text = KettuStrings.t("Reply instead"),
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                            }
                        }
                    }
                }
            }

            // 请求主体内容与回答交互按钮（切换请求时淡入淡出）
            AnimatedContent(
                targetState = current,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                contentKey = { it.id },
                label = "requestDockBody",
            ) { req ->
                RequestInteractiveContent(
                    request = req,
                    compact = false,
                    onAnswer = { decision, payload -> onAnswer(req, decision, payload) },
                    onOpenSession = null,
                    problemReportSaveOnly = problemReportSaveOnly,
                    problemReportBusy = problemReportBusy,
                    onProblemReportSend = onProblemReportSend,
                    onProblemReportSave = onProblemReportSave,
                    onProblemReportEdit = onProblemReportEdit,
                    onJumpToEntry = onJumpToEntry,
                )
            }

            failure(current)?.let { HostBanner(text = it) }
        }
    }
}

/**
 * A waiting request on Home's Needs you card, answered with the session dock's own bodies and the
 * request's real options. What needs the whole session to read or answer opens it instead.
 */
@Composable
fun InlinePendingRequestCard(
    request: ThreadRequest,
    failure: String?,
    onAnswer: (decision: String, payload: Map<String, Any?>) -> Unit,
    onOpenSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KettuIconView(icon = requestIcon(request), size = 15.dp, tint = colors.attDot)
            Text(
                text = requestHeadline(request),
                style = KettuType.buttonSmall,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (answersOnCard(request)) {
            RequestInteractiveContent(
                request = request,
                compact = true,
                onAnswer = onAnswer,
                onOpenSession = onOpenSession,
            )
        } else {
            KettuButton(
                text = KettuStrings.t("Open session"),
                icon = KettuIcon.External,
                style = KettuButtonStyle.Primary,
                compact = true,
                onClick = onOpenSession,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (failure != null) HostBanner(text = failure)
    }
}

/** An MCP server's form or page, a publish, a problem report and a workflow suggestion are answered in their session. */
private fun answersOnCard(request: ThreadRequest): Boolean = when (request) {
    is ThreadRequest.Elicitation,
    is ThreadRequest.MarketPublish,
    is ThreadRequest.ProblemReport,
    is ThreadRequest.WorkflowProposal,
    is ThreadRequest.GenUi,
    -> false
    else -> true
}

// ============================================================================
// 全部 15 种请求交互实现分发
// ============================================================================

@Composable
private fun RequestInteractiveContent(
    request: ThreadRequest,
    compact: Boolean,
    onAnswer: (decision: String, payload: Map<String, Any?>) -> Unit,
    onOpenSession: (() -> Unit)?,
    problemReportSaveOnly: Boolean = false,
    problemReportBusy: String? = null,
    onProblemReportSend: ((ThreadRequest.ProblemReport) -> Unit)? = null,
    onProblemReportSave: ((ThreadRequest.ProblemReport) -> Unit)? = null,
    onProblemReportEdit: ((ThreadRequest.ProblemReport) -> Unit)? = null,
    onJumpToEntry: ((String) -> Unit)? = null,
) {
    when (request) {
        is ThreadRequest.Permission -> PermissionRequestBody(request, compact, onAnswer)
        is ThreadRequest.Questions -> QuestionsRequestBody(request, compact, onAnswer)
        is ThreadRequest.PlanApproval -> PlanApprovalRequestBody(request, compact, onAnswer, onOpenSession)
        is ThreadRequest.Elicitation -> ElicitationRequestBody(request, compact, onAnswer)
        is ThreadRequest.DeviceAccess -> DeviceAccessRequestBody(request, compact, onAnswer)
        is ThreadRequest.ProjectMcp -> ProjectMcpRequestBody(request, compact, onAnswer)
        is ThreadRequest.HostAccess -> HostAccessRequestBody(request, compact, onAnswer)
        is ThreadRequest.MemoryProposal -> MemoryProposalRequestBody(request, compact, onAnswer)
        is ThreadRequest.ControlStep -> ControlStepRequestBody(request, compact, onAnswer)
        is ThreadRequest.ProjectHooks -> ProjectHooksRequestBody(request, compact, onAnswer)
        is ThreadRequest.ProblemReport -> ProblemReportRequestBody(
            request = request,
            compact = compact,
            saveOnly = problemReportSaveOnly,
            busy = problemReportBusy,
            onSend = {
                if (onProblemReportSend != null) onProblemReportSend(request) else onOpenSession?.invoke()
            },
            onSave = {
                if (onProblemReportSave != null) onProblemReportSave(request) else onOpenSession?.invoke()
            },
            onEdit = { onProblemReportEdit?.invoke(request) },
            onDecline = { onAnswer("skipped", emptyMap()) },
        )
        is ThreadRequest.MarketPublish -> MarketPublishRequestBody(request, compact, onAnswer)
        is ThreadRequest.SettingsChange -> SettingsChangeRequestBody(request, compact, onAnswer)
        is ThreadRequest.SurfaceAccess -> SurfaceAccessRequestBody(request, compact, onAnswer)
        is ThreadRequest.WorkflowProposal -> WorkflowProposalRequestBody(request, compact, onAnswer)
        is ThreadRequest.BotChange -> BotChangeRequestBody(request, compact, onAnswer)
        is ThreadRequest.GenUi -> GenUiRequestBody(request, onAnswer, onJumpToEntry, onOpenSession)
    }
}

// ----------------------------------------------------------------------------
// 1. Permission：工具权限审批（支持命令/路径/Diff 预览 + 全量 options + 附言拒绝）
// ----------------------------------------------------------------------------

@Composable
private fun PermissionRequestBody(
    request: ThreadRequest.Permission,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val colors = Palette.colors
    val tool = request.tool
    val options = request.permission.options
    var noteMode by remember(request.id) { mutableStateOf(false) }
    var noteText by remember(request.id) { mutableStateOf("") }

    val firstDiff = remember(tool) {
        tool.content.firstOrNull { it is ToolContent.Diff } as? ToolContent.Diff
    }
    val subject = remember(tool) { permissionSubjectText(tool) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 文件变更 Diff 预览或命令/路径预览框
        if (firstDiff != null) {
            val diff = remember(firstDiff) { LineDiff.compute(firstDiff.oldText, firstDiff.newText) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = firstDiff.path.substringAfterLast('/'),
                    style = KettuType.code.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (diff.insertions > 0) {
                    Text("+${diff.insertions}", style = KettuType.code.copy(fontSize = 12.sp), color = colors.added)
                }
                if (diff.deletions > 0) {
                    Text("−${diff.deletions}", style = KettuType.code.copy(fontSize = 12.sp), color = colors.removed)
                }
            }
            CompactDiffPreview(diff = diff, maxLines = if (compact) 6 else 10)
        } else if (subject.isNotBlank()) {
            RequestCodePreviewBox(text = subject, maxLines = if (compact) 3 else 5)
        }

        // 工具原因描述
        if (!tool.description.isNullOrBlank()) {
            RequestReasonQuote(tool.description!!)
        }

        // 附言拒绝输入模式
        if (noteMode) {
            RequestTextInputBox(
                value = noteText,
                onValueChange = { noteText = it },
                placeholder = KettuStrings.t("Tell the agent what to do instead…"),
                singleLine = false,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuButton(
                    text = KettuStrings.t("Back"),
                    onClick = { noteMode = false },
                    style = KettuButtonStyle.Subtle,
                    modifier = Modifier.weight(1f),
                    compact = compact,
                )
                KettuButton(
                    text = KettuStrings.t("Send feedback"),
                    onClick = {
                        val rejectOpt = options.firstOrNull { it.note == true }
                            ?: options.firstOrNull { it.kind == PermissionKind.REJECT_ONCE }
                            ?: options.firstOrNull { !it.kind.allows }
                        val decision = rejectOpt?.kind?.rawValue ?: "reject_once"
                        val payload = buildMap<String, Any?> {
                            if (rejectOpt != null) put("optionId", rejectOpt.id)
                            put("note", noteText.trim())
                        }
                        onAnswer(decision, payload)
                    },
                    style = KettuButtonStyle.Danger,
                    icon = KettuIcon.Send,
                    enabled = noteText.isNotBlank(),
                    modifier = Modifier.weight(1.5f),
                    compact = compact,
                )
            }
        } else {
            // 渲染主机下发的所有 options 按钮（推荐项或首个 ALLOW_ONCE 主蓝高亮）
            val preferredOpt = options.firstOrNull { it.preferred == true }
                ?: options.firstOrNull { it.kind == PermissionKind.ALLOW_ONCE }
                ?: options.firstOrNull { it.kind.allows }
            val secondaryOpts = options.filter { it.id != preferredOpt?.id }

            if (options.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KettuButton(
                        text = KettuStrings.t("Reject"),
                        onClick = { onAnswer("reject_once", emptyMap()) },
                        style = KettuButtonStyle.Subtle,
                        icon = KettuIcon.Close,
                        modifier = Modifier.weight(1f),
                        compact = compact,
                    )
                    KettuButton(
                        text = KettuStrings.t("Allow"),
                        onClick = { onAnswer("allow_once", emptyMap()) },
                        style = KettuButtonStyle.Primary,
                        icon = KettuIcon.Check,
                        modifier = Modifier.weight(1.5f),
                        compact = compact,
                    )
                }
            } else if (compact) {
                // Home 卡片紧凑布局：拒绝与主允许并排
                val declineOpt = secondaryOpts.firstOrNull { !it.kind.allows }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (declineOpt != null) {
                        KettuButton(
                            text = declineOpt.name,
                            onClick = {
                                onAnswer(declineOpt.kind.rawValue, mapOf("optionId" to declineOpt.id))
                            },
                            style = KettuButtonStyle.Subtle,
                            icon = KettuIcon.Close,
                            modifier = Modifier.weight(1f),
                            compact = true,
                        )
                    }
                    if (preferredOpt != null) {
                        KettuButton(
                            text = preferredOpt.name,
                            onClick = {
                                onAnswer(preferredOpt.kind.rawValue, mapOf("optionId" to preferredOpt.id))
                            },
                            style = KettuButtonStyle.Primary,
                            icon = KettuIcon.Check,
                            modifier = Modifier.weight(1.5f),
                            compact = true,
                        )
                    }
                }
            } else {
                // 会话底部停靠区：主推荐项通栏 + 其余所有选项 + 附言拒绝入口
                if (preferredOpt != null) {
                    KettuButton(
                        text = preferredOpt.name,
                        onClick = {
                            onAnswer(preferredOpt.kind.rawValue, mapOf("optionId" to preferredOpt.id))
                        },
                        style = KettuButtonStyle.Primary,
                        icon = KettuIcon.Check,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (secondaryOpts.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        secondaryOpts.forEach { opt ->
                            val isReject = !opt.kind.allows
                            KettuButton(
                                text = opt.name,
                                onClick = {
                                    onAnswer(opt.kind.rawValue, mapOf("optionId" to opt.id))
                                },
                                style = if (isReject) KettuButtonStyle.Subtle else KettuButtonStyle.Subtle,
                                icon = if (isReject) KettuIcon.Close else KettuIcon.CheckDouble,
                                modifier = Modifier.weight(1f),
                                compact = secondaryOpts.size >= 3,
                            )
                        }
                    }
                }
                // 展开输入附言拒绝
                Row(
                    modifier = Modifier
                        .align(Alignment.End)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { noteMode = true }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KettuIconView(icon = KettuIcon.Edit, size = 13.dp, tint = colors.ink3)
                    Text(
                        text = KettuStrings.t("Reject with note…"),
                        style = KettuType.facts,
                        color = colors.ink3,
                    )
                }
            }
        }
    }
}

// ----------------------------------------------------------------------------
// 2. Questions：多步问答（header 分页、单/多选、自由输入 allowsText、密文 secret）
// ----------------------------------------------------------------------------

/**
 * Builds the question answers to submit, omitting skipped questions and normalizing blank text
 * to null so the payload matches host validation rules.
 */
internal fun buildQuestionAnswers(
    questions: List<PendingQuestion>,
    selected: Map<Int, Set<Int>>,
    texts: Map<Int, String>,
): List<QuestionAnswer> = questions.indices.mapNotNull { i ->
    val question = questions[i]
    val typed = texts[i]?.trim()?.takeIf { it.isNotEmpty() }
    val rawPicked = selected[i].orEmpty().filter { it in question.options.indices }.sorted()
    val picked = if (!question.multiSelect && typed != null) emptyList() else rawPicked
    if (picked.isEmpty() && typed == null) {
        null
    } else {
        QuestionAnswer(question = i, choices = picked, text = typed)
    }
}

@Composable
private fun QuestionsRequestBody(
    request: ThreadRequest.Questions,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val colors = Palette.colors
    val questions = request.questions
    if (questions.isEmpty()) return

    var stepIndex by remember(request.id) { mutableIntStateOf(0) }
    val selectedMap = remember(request.id) { mutableStateMapOf<Int, Set<Int>>() }
    val textMap = remember(request.id) { mutableStateMapOf<Int, String>() }
    var writingCustom by remember(request.id, stepIndex) { mutableStateOf(false) }
    var showSecret by remember(request.id, stepIndex) { mutableStateOf(false) }

    val safeStep = stepIndex.coerceIn(0, questions.lastIndex)
    val q = questions[safeStep]
    val isLast = safeStep == questions.lastIndex

    fun isStepAnswered(idx: Int): Boolean {
        val picked = selectedMap[idx].orEmpty()
        val typed = textMap[idx].orEmpty().trim()
        return picked.isNotEmpty() || typed.isNotEmpty()
    }

    val answeredCount = questions.indices.count { isStepAnswered(it) }

    fun submitAll() {
        val answers = buildQuestionAnswers(questions, selectedMap, textMap)
        onAnswer("questions", mapOf("answers" to answers))
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 多步 header 分页标签 + 进度小圆点
        if (questions.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                questions.forEachIndexed { idx, item ->
                    val active = idx == safeStep
                    val done = isStepAnswered(idx)
                    val chipBg = when {
                        active -> colors.primaryBg
                        done -> colors.successTint
                        else -> colors.subtle
                    }
                    val chipFg = when {
                        active -> colors.primaryInk
                        done -> colors.success
                        else -> colors.ink2
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(chipBg)
                            .clickable { stepIndex = idx }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (done && !active) {
                            KettuIconView(icon = KettuIcon.Check, size = 12.dp, tint = chipFg)
                        }
                        Text(
                            text = item.header.ifBlank { "${idx + 1}" },
                            style = KettuType.pill,
                            color = chipFg,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // 问题正文与操作提示
        Text(
            text = q.question,
            style = KettuType.body.copy(fontWeight = FontWeight.Medium),
            color = colors.ink,
        )
        Text(
            text = when {
                q.secret -> KettuStrings.t("Type your answer") + " · " + KettuStrings.t("Stays hidden as you type")
                q.multiSelect -> KettuStrings.t("Pick any that apply")
                q.allowsText -> KettuStrings.t("Pick one, or type your own")
                else -> KettuStrings.t("Pick one")
            },
            style = KettuType.facts,
            color = colors.ink3,
        )

        // 密文或自由输入视图 / 选项列表视图
        if (q.secret || writingCustom || q.options.isEmpty()) {
            val currentText = textMap[safeStep].orEmpty()
            RequestTextInputBox(
                value = currentText,
                onValueChange = {
                    textMap[safeStep] = it
                    if (!q.multiSelect && it.isNotBlank()) selectedMap.remove(safeStep)
                },
                placeholder = KettuStrings.t("Your answer"),
                singleLine = q.secret,
                secret = q.secret && !showSecret,
                trailing = if (q.secret) {
                    {
                        KettuIconView(
                            icon = if (showSecret) KettuIcon.EyeOff else KettuIcon.Eye,
                            size = 18.dp,
                            tint = colors.ink3,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { showSecret = !showSecret }
                                .padding(4.dp),
                        )
                    }
                } else {
                    null
                },
            )
            if (writingCustom && q.options.isNotEmpty() && !q.secret) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { writingCustom = false }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KettuIconView(icon = KettuIcon.ChevronLeft, size = 13.dp, tint = colors.control)
                    Text(KettuStrings.t("Back to options"), style = KettuType.facts, color = colors.control)
                }
            }
        } else {
            val currentSet = selectedMap[safeStep].orEmpty()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (compact) 210.dp else 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                q.options.forEachIndexed { optIdx, choice ->
                    val isSelected = optIdx in currentSet
                    val (cleanLabel, recommended) = splitRecommendedLabel(choice.label)
                    val shape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(if (isSelected) colors.controlTint else Color.Transparent)
                            .clickable {
                                val next = if (q.multiSelect) {
                                    if (isSelected) currentSet - optIdx else currentSet + optIdx
                                } else {
                                    setOf(optIdx)
                                }
                                selectedMap[safeStep] = next
                                if (!q.multiSelect) textMap.remove(safeStep)
                            }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ChoiceIndicator(multi = q.multiSelect, selected = isSelected)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = cleanLabel,
                                    style = KettuType.body.copy(fontSize = 15.sp, fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal),
                                    color = colors.ink,
                                )
                                if (recommended) {
                                    KettuTag(
                                        text = KettuStrings.t("Recommended"),
                                        color = colors.att,
                                        background = colors.attTint,
                                    )
                                }
                            }
                            if (!choice.description.isNullOrBlank()) {
                                Text(
                                    text = choice.description!!,
                                    style = KettuType.facts,
                                    color = colors.ink2,
                                )
                            }
                        }
                    }
                }

                // 允许自由输入
                if (q.allowsText) {
                    val typed = textMap[safeStep].orEmpty()
                    val shape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(if (typed.isNotBlank()) colors.controlTint else Color.Transparent)
                            .then(
                                if (typed.isBlank()) {
                                    Modifier.border(0.5.dp, colors.line, shape)
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { writingCustom = true }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KettuIconView(icon = KettuIcon.Edit, size = 16.dp, tint = colors.ink3)
                        Text(
                            text = typed.ifBlank { KettuStrings.t("Something else…") },
                            style = KettuType.body.copy(fontSize = 15.sp),
                            color = if (typed.isBlank()) colors.faint else colors.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 底部导航与提交按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (safeStep > 0) {
                KettuButton(
                    text = KettuStrings.t("Back"),
                    onClick = { stepIndex = (safeStep - 1).coerceAtLeast(0) },
                    style = KettuButtonStyle.Subtle,
                    icon = KettuIcon.ArrowLeft,
                    modifier = Modifier.weight(1f),
                    compact = compact,
                )
            } else {
                KettuButton(
                    text = KettuStrings.t("Skip"),
                    onClick = {
                        selectedMap.remove(safeStep)
                        textMap.remove(safeStep)
                        if (isLast) submitAll() else stepIndex = safeStep + 1
                    },
                    style = KettuButtonStyle.Subtle,
                    modifier = Modifier.weight(1f),
                    compact = compact,
                )
            }
            KettuButton(
                text = when {
                    !isLast -> KettuStrings.t("Next")
                    questions.size == 1 -> KettuStrings.t("Submit")
                    answeredCount > 0 -> KettuStrings.tf("Submit %d answers", answeredCount)
                    else -> KettuStrings.t("Submit")
                },
                onClick = { if (isLast) submitAll() else stepIndex = safeStep + 1 },
                style = KettuButtonStyle.Primary,
                icon = if (isLast) KettuIcon.Check else KettuIcon.ArrowRight,
                enabled = !isLast || answeredCount > 0,
                modifier = Modifier.weight(1.5f),
                compact = compact,
            )
        }
    }
}

// ----------------------------------------------------------------------------
// 3. PlanApproval：Plan Markdown 展示 + Plan/Changes 差异切换 + 批准/附言反馈
// ----------------------------------------------------------------------------

@Composable
private fun PlanApprovalRequestBody(
    request: ThreadRequest.PlanApproval,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
    onOpenSession: (() -> Unit)?,
) {
    val colors = Palette.colors
    val plan = request.plan
    val options = request.permission.options
    val hasDiff = !plan.previous.isNullOrBlank()
    var tab by remember(request.id) { mutableStateOf("plan") }

    val buildModes = remember(options) { options.filter { it.kind.allows } }
    val noteOpt = remember(options) {
        options.firstOrNull { it.note == true } ?: options.firstOrNull { !it.kind.allows }
    }
    var selectedModeId by remember(request.id) {
        mutableStateOf(
            buildModes.firstOrNull { it.preferred == true }?.id
                ?: buildModes.firstOrNull()?.id
                ?: "",
        )
    }
    var writingFeedback by remember(request.id) { mutableStateOf(false) }
    var feedbackText by remember(request.id) { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hasDiff) {
            KettuSegmentedControl(
                options = listOf(
                    "plan" to KettuStrings.t("Plan"),
                    "changes" to KettuStrings.t("Changes"),
                ),
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // 计划正文或变化 Diff 预览框
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = if (compact) 160.dp else 230.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.planPaper)
                .border(0.5.dp, colors.line, RoundedCornerShape(12.dp))
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
        ) {
            if (tab == "changes" && hasDiff) {
                val lines = remember(plan.previous, plan.markdown) {
                    PlanDiff.lines(plan.previous.orEmpty(), plan.markdown)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    lines.forEach { item ->
                        when (item) {
                            is PlanLine.Same -> {
                                Text(
                                    text = KettuStrings.tf("%lld lines unchanged", item.count),
                                    style = KettuType.facts,
                                    color = colors.faint,
                                )
                            }
                            is PlanLine.Removed -> {
                                Text(
                                    text = "− ${item.text}",
                                    style = KettuType.facts,
                                    color = colors.removed,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(colors.diffDel)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            is PlanLine.Added -> {
                                Text(
                                    text = "+ ${item.text}",
                                    style = KettuType.facts,
                                    color = colors.added,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(colors.diffAdd)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                KettuMarkdown(markdown = plan.markdown)
            }
        }

        if (writingFeedback) {
            RequestTextInputBox(
                value = feedbackText,
                onValueChange = { feedbackText = it },
                placeholder = KettuStrings.t("What should change?"),
                singleLine = false,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuButton(
                    text = KettuStrings.t("Back"),
                    onClick = { writingFeedback = false },
                    style = KettuButtonStyle.Subtle,
                    modifier = Modifier.weight(1f),
                    compact = compact,
                )
                KettuButton(
                    text = KettuStrings.t("Send feedback"),
                    onClick = {
                        val payload = buildMap<String, Any?> {
                            if (noteOpt != null) put("optionId", noteOpt.id)
                            put("note", feedbackText.trim())
                        }
                        onAnswer(noteOpt?.kind?.rawValue ?: "reject_once", payload)
                    },
                    style = KettuButtonStyle.Primary,
                    icon = KettuIcon.Send,
                    enabled = feedbackText.isNotBlank(),
                    modifier = Modifier.weight(1.5f),
                    compact = compact,
                )
            }
        } else {
            // 模式分段选择（存在多种批准模式时显示）
            if (!compact && buildModes.size > 1) {
                KettuSegmentedControl(
                    options = buildModes.map { it.id to it.name },
                    selected = selectedModeId,
                    onSelect = { selectedModeId = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                val chosenMode = buildModes.firstOrNull { it.id == selectedModeId }
                if (!chosenMode?.description.isNullOrBlank()) {
                    Text(
                        text = chosenMode!!.description!!,
                        style = KettuType.facts,
                        color = colors.ink2,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (compact && onOpenSession != null) {
                    KettuButton(
                        text = KettuStrings.t("View plan"),
                        onClick = onOpenSession,
                        style = KettuButtonStyle.Subtle,
                        icon = KettuIcon.Plan,
                        modifier = Modifier.weight(1f),
                        compact = true,
                    )
                } else if (noteOpt != null) {
                    KettuButton(
                        text = KettuStrings.t("Keep planning…"),
                        onClick = { writingFeedback = true },
                        style = KettuButtonStyle.Subtle,
                        icon = KettuIcon.Edit,
                        modifier = Modifier.weight(1f),
                        compact = compact,
                    )
                }
                val activeMode = buildModes.firstOrNull { it.id == selectedModeId } ?: buildModes.firstOrNull()
                KettuButton(
                    text = if (compact) KettuStrings.t("Approve") else KettuStrings.t("Start building"),
                    onClick = {
                        val payload = if (activeMode != null) mapOf("optionId" to activeMode.id) else emptyMap()
                        onAnswer(activeMode?.kind?.rawValue ?: "allow_once", payload)
                    },
                    style = KettuButtonStyle.Primary,
                    icon = KettuIcon.Check,
                    modifier = Modifier.weight(1.4f),
                    compact = compact,
                )
            }
        }
    }
}

// ----------------------------------------------------------------------------
// 4. Elicitation：MCP 服务器动态表单 / URL 授权请求
// ----------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ElicitationRequestBody(
    request: ThreadRequest.Elicitation,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val colors = Palette.colors
    val context = LocalContext.current

    when (val elicitation = request.elicitation) {
        is PendingElicitation.Form -> {
            val textValues = remember(request.id) {
                mutableStateMapOf<String, String>().apply {
                    elicitation.fields.forEach { f ->
                        when (val k = f.kind) {
                            is FormField.Kind.Text -> k.default?.let { put(f.key, it) }
                            is FormField.Kind.Number -> k.default?.let {
                                put(f.key, if (k.integer) it.toLong().toString() else it.toString())
                            }
                            is FormField.Kind.Choice -> k.default?.let { put(f.key, it) }
                            else -> Unit
                        }
                    }
                }
            }
            val boolValues = remember(request.id) {
                mutableStateMapOf<String, Boolean>().apply {
                    elicitation.fields.forEach { f ->
                        val k = f.kind as? FormField.Kind.BooleanField
                        if (k != null) put(f.key, k.default ?: false)
                    }
                }
            }
            val multiValues = remember(request.id) {
                mutableStateMapOf<String, Set<String>>().apply {
                    elicitation.fields.forEach { f ->
                        val k = f.kind as? FormField.Kind.Choices
                        if (k != null) put(f.key, k.default?.toSet().orEmpty())
                    }
                }
            }

            // 校验所有必填字段
            val canSubmit = elicitation.fields.all { field ->
                if (!field.required) return@all true
                when (field.kind) {
                    is FormField.Kind.Text -> !textValues[field.key].isNullOrBlank()
                    is FormField.Kind.Number -> textValues[field.key]?.toDoubleOrNull() != null
                    is FormField.Kind.BooleanField -> true
                    is FormField.Kind.Choice -> !textValues[field.key].isNullOrBlank()
                    is FormField.Kind.Choices -> !multiValues[field.key].isNullOrEmpty()
                    is FormField.Kind.Unsupported -> true
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RequestResourceRow(icon = KettuIcon.Mcp, title = elicitation.server)
                if (elicitation.message.isNotBlank()) {
                    Text(elicitation.message, style = KettuType.facts, color = colors.ink2)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = if (compact) 200.dp else 280.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    elicitation.fields.forEach { field ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = field.title,
                                    style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                                    color = colors.ink,
                                )
                                if (field.required) {
                                    Text(" *", style = KettuType.facts, color = colors.dangerStrong)
                                }
                            }
                            if (!field.description.isNullOrBlank()) {
                                Text(field.description!!, style = KettuType.tag, color = colors.ink3)
                            }
                            when (val k = field.kind) {
                                is FormField.Kind.Text -> {
                                    val isSecret = k.format.equals("password", ignoreCase = true)
                                    RequestTextInputBox(
                                        value = textValues[field.key].orEmpty(),
                                        onValueChange = { textValues[field.key] = it },
                                        placeholder = k.format ?: field.title,
                                        singleLine = true,
                                        secret = isSecret,
                                    )
                                }
                                is FormField.Kind.Number -> {
                                    RequestTextInputBox(
                                        value = textValues[field.key].orEmpty(),
                                        onValueChange = { textValues[field.key] = it },
                                        placeholder = buildString {
                                            append(if (k.integer) "Integer" else "Number")
                                            if (k.minimum != null || k.maximum != null) {
                                                append(" (${k.minimum ?: ""}..${k.maximum ?: ""})")
                                            }
                                        },
                                        singleLine = true,
                                        keyboardType = if (k.integer) KeyboardType.Number else KeyboardType.Decimal,
                                    )
                                }
                                is FormField.Kind.BooleanField -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = if (boolValues[field.key] == true) KettuStrings.t("On") else KettuStrings.t("Off"),
                                            style = KettuType.facts,
                                            color = colors.ink2,
                                        )
                                        KettuSwitch(
                                            checked = boolValues[field.key] == true,
                                            onCheckedChange = { boolValues[field.key] = it },
                                        )
                                    }
                                }
                                is FormField.Kind.Choice -> {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        k.choices.forEach { ch ->
                                            val sel = textValues[field.key] == ch.value
                                            SelectableFormChip(
                                                label = ch.label,
                                                selected = sel,
                                                onClick = { textValues[field.key] = ch.value },
                                            )
                                        }
                                    }
                                }
                                is FormField.Kind.Choices -> {
                                    val cur = multiValues[field.key].orEmpty()
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        k.choices.forEach { ch ->
                                            val sel = ch.value in cur
                                            SelectableFormChip(
                                                label = ch.label,
                                                selected = sel,
                                                onClick = {
                                                    multiValues[field.key] = if (sel) cur - ch.value else cur + ch.value
                                                },
                                            )
                                        }
                                    }
                                }
                                is FormField.Kind.Unsupported -> {
                                    Text(
                                        text = KettuStrings.tf("Unsupported field type: %@", k.type),
                                        style = KettuType.facts,
                                        color = colors.ink3,
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KettuButton(
                        text = KettuStrings.t("Decline"),
                        onClick = { onAnswer("reject_once", emptyMap()) },
                        style = KettuButtonStyle.Subtle,
                        modifier = Modifier.weight(1f),
                        compact = compact,
                    )
                    KettuButton(
                        text = KettuStrings.t("Submit"),
                        onClick = {
                            val assembled = linkedMapOf<String, FormValue>()
                            elicitation.fields.forEach { field ->
                                when (field.kind) {
                                    is FormField.Kind.Text -> {
                                        val v = textValues[field.key]?.takeIf { it.isNotEmpty() }
                                        if (v != null) assembled[field.key] = FormValue.Text(v)
                                    }
                                    is FormField.Kind.Number -> {
                                        val v = textValues[field.key]?.toDoubleOrNull()
                                        if (v != null) assembled[field.key] = FormValue.Number(v)
                                    }
                                    is FormField.Kind.BooleanField -> {
                                        assembled[field.key] = FormValue.Bool(boolValues[field.key] == true)
                                    }
                                    is FormField.Kind.Choice -> {
                                        val v = textValues[field.key]?.takeIf { it.isNotEmpty() }
                                        if (v != null) assembled[field.key] = FormValue.Text(v)
                                    }
                                    is FormField.Kind.Choices -> {
                                        val list = multiValues[field.key].orEmpty().toList()
                                        if (list.isNotEmpty()) assembled[field.key] = FormValue.ListValue(list)
                                    }
                                    is FormField.Kind.Unsupported -> Unit
                                }
                            }
                            onAnswer("allow_once", mapOf("values" to assembled))
                        },
                        style = KettuButtonStyle.Primary,
                        icon = KettuIcon.Check,
                        enabled = canSubmit,
                        modifier = Modifier.weight(1.5f),
                        compact = compact,
                    )
                }
            }
        }
        is PendingElicitation.Url -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RequestResourceRow(icon = KettuIcon.Globe, title = elicitation.server, subtitle = KettuStrings.t("Browser sign-in"))
                if (elicitation.message.isNotBlank()) {
                    Text(elicitation.message, style = KettuType.facts, color = colors.ink2)
                }
                RequestCodePreviewBox(text = elicitation.url, maxLines = 3)
                SelectionContainer {
                    Text(
                        text = KettuStrings.t("Only open links from MCP servers you trust."),
                        style = KettuType.tag,
                        color = colors.warning,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KettuButton(
                        text = KettuStrings.t("Decline"),
                        onClick = { onAnswer("reject_once", emptyMap()) },
                        style = KettuButtonStyle.Subtle,
                        modifier = Modifier.weight(1f),
                        compact = compact,
                    )
                    KettuButton(
                        text = KettuStrings.t("Open in browser"),
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(elicitation.url)))
                            }
                            val allowOpt = request.permission.options.firstOrNull { it.kind.allows }
                            onAnswer(
                                allowOpt?.kind?.rawValue ?: "allow_once",
                                if (allowOpt != null) mapOf("optionId" to allowOpt.id) else emptyMap(),
                            )
                        },
                        style = KettuButtonStyle.Primary,
                        icon = KettuIcon.External,
                        modifier = Modifier.weight(1.5f),
                        compact = compact,
                    )
                }
            }
        }
        PendingElicitation.Other -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuButton(
                    text = KettuStrings.t("Decline"),
                    onClick = { onAnswer("reject_once", emptyMap()) },
                    style = KettuButtonStyle.Subtle,
                    modifier = Modifier.weight(1f),
                    compact = compact,
                )
                KettuButton(
                    text = KettuStrings.t("Allow"),
                    onClick = { onAnswer("allow_once", emptyMap()) },
                    style = KettuButtonStyle.Primary,
                    modifier = Modifier.weight(1.4f),
                    compact = compact,
                )
            }
        }
    }
}

// ----------------------------------------------------------------------------
// 5. DeviceAccess：请求控制移动设备
// ----------------------------------------------------------------------------

@Composable
private fun DeviceAccessRequestBody(
    request: ThreadRequest.DeviceAccess,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RequestResourceRow(
            icon = KettuIcon.Phone,
            title = request.entry.deviceName,
            subtitle = KettuStrings.t("Screen & input"),
        )
        ThreeChoiceActionBar(
            compact = compact,
            primaryLabel = KettuStrings.t("This session"),
            primaryDecision = "session",
            secondaryLabel = KettuStrings.t("Always"),
            secondaryDecision = "always",
            declineLabel = KettuStrings.t("Deny"),
            declineDecision = "deny",
            onAnswer = onAnswer,
        )
    }
}

// ----------------------------------------------------------------------------
// 6. ProjectMcp：启用项目目录声明的 MCP 服务器
// ----------------------------------------------------------------------------

@Composable
private fun ProjectMcpRequestBody(
    request: ThreadRequest.ProjectMcp,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RequestKeyValueList(
            rows = request.entry.servers.map { it.name to it.target },
            maxVisible = if (compact) 3 else 6,
        )
        ThreeChoiceActionBar(
            compact = compact,
            primaryLabel = KettuStrings.t("Use"),
            primaryDecision = "use",
            secondaryLabel = KettuStrings.t("Allow all"),
            secondaryDecision = "all",
            declineLabel = KettuStrings.t("Skip"),
            declineDecision = "skip",
            onAnswer = onAnswer,
        )
    }
}

// ----------------------------------------------------------------------------
// 7. HostAccess：Site / App / ComputerSetup
// ----------------------------------------------------------------------------

@Composable
private fun HostAccessRequestBody(
    request: ThreadRequest.HostAccess,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val colors = Palette.colors
    when (val subj = request.entry.subject) {
        is HostRequestEntry.Subject.Site -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RequestResourceRow(icon = KettuIcon.Globe, title = subj.origin, mono = true)
                ThreeChoiceActionBar(
                    compact = compact,
                    primaryLabel = KettuStrings.t("This session"),
                    primaryDecision = "session",
                    secondaryLabel = KettuStrings.t("This project"),
                    secondaryDecision = "project",
                    declineLabel = KettuStrings.t("Deny"),
                    declineDecision = "deny",
                    onAnswer = onAnswer,
                )
            }
        }
        is HostRequestEntry.Subject.App -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RequestResourceRow(icon = KettuIcon.Browser, title = subj.name)
                ThreeChoiceActionBar(
                    compact = compact,
                    primaryLabel = KettuStrings.t("This session"),
                    primaryDecision = "session",
                    secondaryLabel = KettuStrings.t("Always"),
                    secondaryDecision = "always",
                    declineLabel = KettuStrings.t("Deny"),
                    declineDecision = "deny",
                    onAnswer = onAnswer,
                )
            }
        }
        HostRequestEntry.Subject.ComputerSetup -> {
            val steps = request.entry.steps
            val doneSet = request.entry.done.toSet()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = KettuStrings.t("Complete these permissions on your computer to let the agent control desktop apps."),
                    style = KettuType.facts,
                    color = colors.ink2,
                )
                if (steps.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.subtle)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        steps.forEach { step ->
                            val isDone = step in doneSet
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                KettuIconView(
                                    icon = if (isDone) KettuIcon.CheckCircle else KettuIcon.Circle,
                                    size = 16.dp,
                                    tint = if (isDone) colors.ok else colors.faint,
                                )
                                Text(
                                    text = setupStepLabel(step),
                                    style = KettuType.facts.copy(
                                        fontWeight = if (isDone) FontWeight.Normal else FontWeight.Medium,
                                    ),
                                    color = if (isDone) colors.ink3 else colors.ink,
                                )
                            }
                        }
                    }
                }
                KettuButton(
                    text = KettuStrings.t("Decline"),
                    onClick = { onAnswer("decline", emptyMap()) },
                    style = KettuButtonStyle.Subtle,
                    icon = KettuIcon.Close,
                    modifier = Modifier.fillMaxWidth(),
                    compact = compact,
                )
            }
        }
    }
}

// ----------------------------------------------------------------------------
// 8. MemoryProposal：写入/更新/遗忘全局记忆
// ----------------------------------------------------------------------------

@Composable
private fun MemoryProposalRequestBody(
    request: ThreadRequest.MemoryProposal,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val colors = Palette.colors
    val entry = request.entry
    val title = entry.draft?.title ?: entry.title
    val body = entry.draft?.body

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RequestResourceRow(icon = KettuIcon.Brain, title = title)
        if (!entry.draft?.description.isNullOrBlank()) {
            Text(entry.draft!!.description, style = KettuType.facts, color = colors.ink2)
        }
        if (!body.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (compact) 110.dp else 180.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.subtle)
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
            ) {
                KettuMarkdown(markdown = body)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KettuButton(
                text = KettuStrings.t("Skip"),
                onClick = { onAnswer("skip", emptyMap()) },
                style = KettuButtonStyle.Subtle,
                modifier = Modifier.weight(1f),
                compact = compact,
            )
            KettuButton(
                text = when (entry.action) {
                    MemoryWriteEntry.Action.FORGET -> KettuStrings.t("Forget")
                    MemoryWriteEntry.Action.UPDATE -> KettuStrings.t("Update")
                    MemoryWriteEntry.Action.REMEMBER -> KettuStrings.t("Remember")
                },
                onClick = { onAnswer("remember", emptyMap()) },
                style = KettuButtonStyle.Primary,
                icon = KettuIcon.Check,
                modifier = Modifier.weight(1.5f),
                compact = compact,
            )
        }
    }
}

// ----------------------------------------------------------------------------
// 9. ControlStep：请人类接管完成的步骤
// ----------------------------------------------------------------------------

@Composable
private fun ControlStepRequestBody(
    request: ThreadRequest.ControlStep,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val entry = request.entry
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!entry.target.isNullOrBlank()) {
            RequestResourceRow(
                icon = controlSurfaceIcon(entry.surface),
                title = entry.target!!,
                subtitle = controlStepLabel(entry.step),
            )
        }
        if (entry.reason.isNotBlank()) {
            RequestReasonQuote(entry.reason)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KettuButton(
                text = KettuStrings.t("Skip"),
                onClick = { onAnswer("skipped", emptyMap()) },
                style = KettuButtonStyle.Subtle,
                modifier = Modifier.weight(1f),
                compact = compact,
            )
            KettuButton(
                text = KettuStrings.t("Done"),
                onClick = { onAnswer("done", emptyMap()) },
                style = KettuButtonStyle.Primary,
                icon = KettuIcon.Check,
                modifier = Modifier.weight(1.5f),
                compact = compact,
            )
        }
    }
}

// ----------------------------------------------------------------------------
// 10. ProjectHooks：允许项目 Hooks
// ----------------------------------------------------------------------------

@Composable
private fun ProjectHooksRequestBody(
    request: ThreadRequest.ProjectHooks,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RequestKeyValueList(
            rows = request.entry.hooks.map { it.event to it.target },
            maxVisible = if (compact) 3 else 6,
        )
        ThreeChoiceActionBar(
            compact = compact,
            primaryLabel = KettuStrings.t("Use"),
            primaryDecision = "use",
            secondaryLabel = KettuStrings.t("Allow all"),
            secondaryDecision = "all",
            declineLabel = KettuStrings.t("Skip"),
            declineDecision = "skip",
            onAnswer = onAnswer,
        )
    }
}

// ----------------------------------------------------------------------------
// 11. ProblemReport: confirm sending / saving locally / editing / declining a drafted report
// ----------------------------------------------------------------------------

@Composable
private fun ProblemReportRequestBody(
    request: ThreadRequest.ProblemReport,
    compact: Boolean,
    saveOnly: Boolean,
    busy: String?,
    onSend: () -> Unit,
    onSave: () -> Unit,
    onEdit: () -> Unit,
    onDecline: () -> Unit,
) {
    val colors = Palette.colors
    val entry = request.entry
    val isBusy = busy != null
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RequestResourceRow(icon = KettuIcon.Bug, title = entry.title)
        if (entry.details.isNotBlank()) {
            Text(
                text = entry.details,
                style = KettuType.facts,
                color = colors.ink2,
                maxLines = if (compact) 3 else 5,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!entry.error.isNullOrBlank()) {
            RequestCodePreviewBox(text = entry.error!!, maxLines = 3)
        }
        if (!compact) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.subtle)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = KettuStrings.t("Sent with it"),
                    style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink3,
                )
                ProblemReportAttachmentLine(KettuIcon.Info, KettuStrings.t("Kettu's version and your system"))
                ProblemReportAttachmentLine(KettuIcon.Doc, KettuStrings.t("Logs and steps of the last hour"))
                ProblemReportAttachmentLine(KettuIcon.Chat, KettuStrings.t("This session and agent"))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KettuButton(
                text = when {
                    saveOnly && busy == "save" -> KettuStrings.t("Saving…")
                    !saveOnly && busy == "send" -> KettuStrings.t("Sending…")
                    saveOnly -> KettuStrings.t("Save locally")
                    else -> KettuStrings.t("Send to Kettu")
                },
                onClick = { if (saveOnly) onSave() else onSend() },
                style = KettuButtonStyle.Primary,
                icon = if (saveOnly) KettuIcon.Download else KettuIcon.ArrowUp,
                enabled = !isBusy,
                compact = compact,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuButton(
                    text = KettuStrings.t("Don't send"),
                    onClick = onDecline,
                    style = KettuButtonStyle.Subtle,
                    icon = KettuIcon.Close,
                    enabled = !isBusy,
                    compact = compact,
                    modifier = Modifier.weight(1f),
                )
                KettuButton(
                    text = KettuStrings.t("Edit…"),
                    onClick = onEdit,
                    style = KettuButtonStyle.Subtle,
                    icon = KettuIcon.Edit,
                    enabled = !isBusy,
                    compact = compact,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ProblemReportAttachmentLine(
    icon: KettuIcon,
    text: String,
) {
    val colors = Palette.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        KettuIconView(icon = icon, size = 13.dp, tint = colors.ink3)
        Text(
            text = text,
            style = KettuType.facts,
            color = colors.ink,
        )
    }
}

// ----------------------------------------------------------------------------
// 12. MarketPublish：Marketplace 发布/下架（可见性选择 + 发布说明）
// ----------------------------------------------------------------------------

@Composable
private fun MarketPublishRequestBody(
    request: ThreadRequest.MarketPublish,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val colors = Palette.colors
    val entry = request.entry
    var visibility by remember(request.id) { mutableStateOf(entry.visibility) }
    var notes by remember(request.id) { mutableStateOf(entry.notes.orEmpty()) }
    val isUnlist = entry.action == MarketPublishEntry.Action.UNLIST

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RequestResourceRow(
            icon = KettuIcon.Marketplace,
            title = entry.item.name,
            subtitle = buildString {
                append(entry.item.kind)
                if (!entry.version.isNullOrBlank()) append(" · v${entry.version}")
            },
        )
        if (entry.item.description.isNotBlank()) {
            Text(entry.item.description, style = KettuType.facts, color = colors.ink2, maxLines = 3)
        }
        if (!isUnlist) {
            KettuSegmentedControl(
                options = listOf(
                    MarketPublishEntry.Visibility.EVERYONE to KettuStrings.t("Public"),
                    MarketPublishEntry.Visibility.UNLISTED to KettuStrings.t("Unlisted"),
                ),
                selected = if (visibility == MarketPublishEntry.Visibility.UNLISTED) {
                    MarketPublishEntry.Visibility.UNLISTED
                } else {
                    MarketPublishEntry.Visibility.EVERYONE
                },
                onSelect = { visibility = it },
                modifier = Modifier.fillMaxWidth(),
            )
            if (!compact) {
                RequestTextInputBox(
                    value = notes,
                    onValueChange = { notes = it },
                    placeholder = KettuStrings.t("Release notes (optional)"),
                    singleLine = false,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KettuButton(
                text = KettuStrings.t("Later"),
                onClick = { onAnswer("later", emptyMap()) },
                style = KettuButtonStyle.Subtle,
                modifier = Modifier.weight(1f),
                compact = compact,
            )
            KettuButton(
                text = if (isUnlist) KettuStrings.t("Unlist") else KettuStrings.t("Publish"),
                onClick = {
                    val payload = buildMap<String, Any?> {
                        put("visibility", visibility)
                        if (notes.isNotBlank()) put("notes", notes.trim())
                        entry.suggestedPublisher?.let { put("handle", it) }
                    }
                    onAnswer("confirm", payload)
                },
                style = if (isUnlist) KettuButtonStyle.Danger else KettuButtonStyle.Primary,
                icon = if (isUnlist) KettuIcon.Close else KettuIcon.Check,
                modifier = Modifier.weight(1.5f),
                compact = compact,
            )
        }
    }
}

// ----------------------------------------------------------------------------
// 13. SettingsChange：逐条渲染设置旧值 → 新值变更清单
// ----------------------------------------------------------------------------

@Composable
private fun SettingsChangeRequestBody(
    request: ThreadRequest.SettingsChange,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val colors = Palette.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.subtle)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            request.entry.items.forEachIndexed { idx, item ->
                if (idx > 0) HorizontalDivider(color = colors.line, thickness = 0.5.dp)
                Column(
                    modifier = Modifier.padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = item.name,
                            style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                            color = colors.ink2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = item.from.text,
                            style = KettuType.facts.copy(textDecoration = TextDecoration.LineThrough),
                            color = colors.faint,
                            maxLines = 1,
                        )
                        KettuIconView(icon = KettuIcon.ArrowRight, size = 12.dp, tint = colors.ink3)
                        Text(
                            text = item.to.text,
                            style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.ink,
                            maxLines = 1,
                        )
                    }
                    if (!item.warning.isNullOrBlank()) {
                        SelectionContainer {
                            Text(
                                text = item.warning!!,
                                style = KettuType.tag,
                                color = colors.warning,
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KettuButton(
                text = KettuStrings.t("Keep current"),
                onClick = { onAnswer("keep", emptyMap()) },
                style = KettuButtonStyle.Subtle,
                modifier = Modifier.weight(1f),
                compact = compact,
            )
            KettuButton(
                text = KettuStrings.t("Apply change"),
                onClick = { onAnswer("change", emptyMap()) },
                style = KettuButtonStyle.Primary,
                icon = KettuIcon.Check,
                modifier = Modifier.weight(1.5f),
                compact = compact,
            )
        }
    }
}

// ----------------------------------------------------------------------------
// 14. SurfaceAccess：终端或浏览器标签页访问授权
// ----------------------------------------------------------------------------

@Composable
private fun SurfaceAccessRequestBody(
    request: ThreadRequest.SurfaceAccess,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val colors = Palette.colors
    val entry = request.entry
    val isTerminal = entry.surface == SurfaceAccessEntry.Surface.TERMINAL
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RequestResourceRow(
            icon = if (isTerminal) KettuIcon.Terminal else KettuIcon.Browser,
            title = entry.targetName,
            mono = isTerminal,
            subtitle = if (entry.readOnly == true) KettuStrings.t("Read only") else KettuStrings.t("Opened by you"),
        )
        if (!entry.rename.isNullOrBlank()) {
            Text(
                text = KettuStrings.tf("Rename to %@", entry.rename!!),
                style = KettuType.facts,
                color = colors.ink2,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KettuButton(
                text = KettuStrings.t("Deny"),
                onClick = { onAnswer("deny", emptyMap()) },
                style = KettuButtonStyle.Subtle,
                icon = KettuIcon.Close,
                modifier = Modifier.weight(1f),
                compact = compact,
            )
            KettuButton(
                text = KettuStrings.t("Allow"),
                onClick = { onAnswer("allow", emptyMap()) },
                style = KettuButtonStyle.Primary,
                icon = KettuIcon.Check,
                modifier = Modifier.weight(1.5f),
                compact = compact,
            )
        }
    }
}

// ----------------------------------------------------------------------------
// 15. WorkflowProposal：推荐 Workflow 卡片（Start / Save / Another / Decline）
// ----------------------------------------------------------------------------

@Composable
private fun WorkflowProposalRequestBody(
    request: ThreadRequest.WorkflowProposal,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val colors = Palette.colors
    val s = request.suggestion
    val isSave = s.purpose == WorkflowSuggestion.Purpose.SAVE
    val localeKey = if (KettuStrings.isChinese()) "zh-CN" else null
    val (wfName, wfDesc) = s.workflow.text(localeKey)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = s.title?.takeIf { it.isNotBlank() } ?: wfName,
                style = KettuType.rowTitle.copy(fontSize = 15.sp),
                color = colors.ink,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            KettuTag(
                text = KettuStrings.tf("%lld steps", s.workflow.steps.size),
                color = colors.primaryInk,
                background = colors.primaryBg,
            )
            if (!isSave) {
                KettuTag(
                    text = s.pace.rawValue.replaceFirstChar { it.uppercase() },
                    color = colors.info,
                    background = colors.infoTint,
                )
            }
        }
        val descText = s.task.ifBlank { wfDesc }
        if (descText.isNotBlank()) {
            Text(
                text = descText,
                style = KettuType.facts,
                color = colors.ink2,
                maxLines = if (compact) 2 else 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (s.workflow.steps.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                s.workflow.steps.forEachIndexed { idx, step ->
                    if (idx > 0) {
                        KettuIconView(icon = KettuIcon.ArrowRight, size = 11.dp, tint = colors.faint)
                    }
                    KettuTag(
                        text = s.workflow.stepName(step.id, localeKey),
                        color = colors.ink2,
                        background = colors.subtle,
                    )
                }
            }
        }
        if (isSave) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuButton(
                    text = KettuStrings.t("Don't save"),
                    onClick = { onAnswer(WorkflowSuggestion.Reply.NOT_SAVE.rawValue, emptyMap()) },
                    style = KettuButtonStyle.Subtle,
                    modifier = Modifier.weight(1f),
                    compact = compact,
                )
                KettuButton(
                    text = KettuStrings.t("Save"),
                    onClick = { onAnswer(WorkflowSuggestion.Reply.SAVE.rawValue, emptyMap()) },
                    style = KettuButtonStyle.Primary,
                    icon = KettuIcon.Save,
                    modifier = Modifier.weight(1.5f),
                    compact = compact,
                )
            }
        } else {
            ThreeChoiceActionBar(
                compact = compact,
                primaryLabel = KettuStrings.t("Start"),
                primaryDecision = WorkflowSuggestion.Reply.START.rawValue,
                secondaryLabel = KettuStrings.t("Another"),
                secondaryDecision = WorkflowSuggestion.Reply.ANOTHER.rawValue,
                declineLabel = KettuStrings.t("Decline"),
                declineDecision = WorkflowSuggestion.Reply.DECLINE.rawValue,
                onAnswer = onAnswer,
            )
        }
    }
}

// ============================================================================
// 对话流历史/活跃请求状态卡片（供 SessionTimelineItems 复用）
// ============================================================================

/**
 * 渲染任意一种请求在对话流中的只读历史卡片或待办高亮提示卡。
 */
@Composable
fun ThreadRequestHistoryCard(
    icon: KettuIcon,
    title: String,
    detail: String?,
    statusLabel: String,
    statusTone: RequestStatusTone,
    deviceName: String? = null,
    waiting: Boolean = false,
    onFocusDock: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val statusColor = when (statusTone) {
        RequestStatusTone.Waiting -> colors.att
        RequestStatusTone.Allowed -> colors.success
        RequestStatusTone.Declined -> colors.ink3
        RequestStatusTone.Failed -> colors.dangerStrong
    }
    val statusBg = when (statusTone) {
        RequestStatusTone.Waiting -> colors.attTint
        RequestStatusTone.Allowed -> colors.successTint
        RequestStatusTone.Declined -> colors.subtle
        RequestStatusTone.Failed -> colors.dangerTint
    }

    KettuCard(
        modifier = modifier
            .fillMaxWidth()
            .then(if (waiting && onFocusDock != null) Modifier.clickable(onClick = onFocusDock) else Modifier),
        backgroundColor = if (waiting) colors.attTint.copy(alpha = 0.45f) else colors.card,
        borderColor = if (waiting) colors.attDot.copy(alpha = 0.4f) else colors.line,
        cornerRadius = 13.dp,
        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (waiting) {
                AttentionDot(size = 7.dp)
            } else {
                KettuIconView(icon = icon, size = 16.dp, tint = colors.ink2)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = KettuType.facts.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!detail.isNullOrBlank()) {
                    Text(
                        text = detail,
                        style = KettuType.facts,
                        color = colors.ink2,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            KettuTag(text = statusLabel, color = statusColor, background = statusBg)
        }
        if (!deviceName.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = KettuStrings.tf("Answered on %@", deviceName),
                style = KettuType.tag,
                color = colors.faint,
            )
        }
    }
}

enum class RequestStatusTone { Waiting, Allowed, Declined, Failed }

// ============================================================================
// 共用微件与工具函数
// ============================================================================

@Composable
private fun RequestPagerBar(
    index: Int,
    count: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(colors.subtle)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        KettuIconView(
            icon = KettuIcon.ChevronLeft,
            size = 14.dp,
            tint = colors.ink2,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onPrev)
                .padding(3.dp),
        )
        Text(
            text = "${index + 1} / $count",
            style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
            color = colors.ink2,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        KettuIconView(
            icon = KettuIcon.ChevronRight,
            size = 14.dp,
            tint = colors.ink2,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onNext)
                .padding(3.dp),
        )
    }
}

@Composable
private fun RequestCountdownChip(expiresAtMs: Double, isSettings: Boolean) {
    val colors = Palette.colors
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expiresAtMs) {
        while (nowMs < expiresAtMs) {
            delay(1000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val remainSec = ceil(((expiresAtMs - nowMs) / 1000.0).coerceAtLeast(0.0)).toInt()
    val formatted = String.format("%d:%02d", remainSec / 60, remainSec % 60)
    Text(
        text = if (isSettings) {
            KettuStrings.tf("Closes in %@", formatted)
        } else {
            KettuStrings.tf("Auto-deny in %@", formatted)
        },
        style = KettuType.tag,
        color = colors.ink3,
    )
}

@Composable
private fun ThreeChoiceActionBar(
    compact: Boolean,
    primaryLabel: String,
    primaryDecision: String,
    secondaryLabel: String,
    secondaryDecision: String,
    declineLabel: String,
    declineDecision: String,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    if (compact) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KettuButton(
                text = declineLabel,
                onClick = { onAnswer(declineDecision, emptyMap()) },
                style = KettuButtonStyle.Subtle,
                modifier = Modifier.weight(1f),
                compact = true,
            )
            KettuButton(
                text = primaryLabel,
                onClick = { onAnswer(primaryDecision, emptyMap()) },
                style = KettuButtonStyle.Primary,
                icon = KettuIcon.Check,
                modifier = Modifier.weight(1.5f),
                compact = true,
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KettuButton(
                text = primaryLabel,
                onClick = { onAnswer(primaryDecision, emptyMap()) },
                style = KettuButtonStyle.Primary,
                icon = KettuIcon.Check,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuButton(
                    text = secondaryLabel,
                    onClick = { onAnswer(secondaryDecision, emptyMap()) },
                    style = KettuButtonStyle.Subtle,
                    modifier = Modifier.weight(1f),
                )
                KettuButton(
                    text = declineLabel,
                    onClick = { onAnswer(declineDecision, emptyMap()) },
                    style = KettuButtonStyle.Subtle,
                    icon = KettuIcon.Close,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun RequestResourceRow(
    icon: KettuIcon,
    title: String,
    mono: Boolean = false,
    subtitle: String? = null,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.subtle)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        KettuIconView(icon = icon, size = 16.dp, tint = colors.ink2)
        Text(
            text = title,
            style = if (mono) KettuType.code else KettuType.facts.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = KettuType.tag,
                color = colors.ink3,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun RequestCodePreviewBox(text: String, maxLines: Int = 4) {
    val colors = Palette.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.codeBlock)
            .border(0.5.dp, colors.lineSubtle, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        SelectionContainer {
            Text(
                text = text,
                style = KettuType.code,
                color = colors.threadInk,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RequestReasonQuote(reason: String) {
    val colors = Palette.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .heightIn(min = 18.dp)
                .background(colors.lineStrong, RoundedCornerShape(1.dp)),
        )
        Text(
            text = reason,
            style = KettuType.facts,
            color = colors.threadMuted,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RequestKeyValueList(
    rows: List<Pair<String, String>>,
    maxVisible: Int,
) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.subtle)
            .padding(horizontal = 12.dp, vertical = 2.dp),
    ) {
        rows.take(maxVisible).forEachIndexed { idx, (name, target) ->
            if (idx > 0) HorizontalDivider(color = colors.line, thickness = 0.5.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = name,
                    style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = target,
                    style = KettuType.code.copy(fontSize = 12.sp),
                    color = colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (rows.size > maxVisible) {
            HorizontalDivider(color = colors.line, thickness = 0.5.dp)
            Text(
                text = KettuStrings.tf("%lld more", rows.size - maxVisible),
                style = KettuType.tag,
                color = colors.ink3,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }
    }
}

@Composable
internal fun CompactDiffPreview(
    diff: LineDiff,
    maxLines: Int = 10,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val changed = remember(diff) {
        val interesting = diff.lines.filter { it.kind != DiffLine.Kind.CONTEXT }
        if (interesting.isNotEmpty()) interesting.take(maxLines) else diff.lines.take(maxLines)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.codeBlock)
            .border(0.5.dp, colors.line, RoundedCornerShape(10.dp))
            .padding(vertical = 4.dp),
    ) {
        changed.forEach { line ->
            val bg = when (line.kind) {
                DiffLine.Kind.ADDED -> colors.diffAdd
                DiffLine.Kind.REMOVED -> colors.diffDel
                DiffLine.Kind.CONTEXT -> Color.Transparent
            }
            val fg = when (line.kind) {
                DiffLine.Kind.ADDED -> colors.added
                DiffLine.Kind.REMOVED -> colors.removed
                DiffLine.Kind.CONTEXT -> colors.ink2
            }
            val prefix = when (line.kind) {
                DiffLine.Kind.ADDED -> "+"
                DiffLine.Kind.REMOVED -> "−"
                DiffLine.Kind.CONTEXT -> " "
            }
            Text(
                text = "$prefix ${line.text}",
                style = KettuType.code.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(bg)
                    .padding(horizontal = 8.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun RequestTextInputBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean,
    secret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card)
            .border(1.dp, colors.control, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = KettuType.body.copy(fontSize = 15.sp),
                    color = colors.faint,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = KettuType.body.copy(fontSize = 15.sp, color = colors.ink),
                singleLine = singleLine,
                maxLines = if (singleLine) 1 else 5,
                cursorBrush = SolidColor(colors.control),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        trailing?.invoke()
    }
}

@Composable
private fun ChoiceIndicator(multi: Boolean, selected: Boolean) {
    val colors = Palette.colors
    val shape = if (multi) RoundedCornerShape(5.dp) else CircleShape
    Box(
        modifier = Modifier
            .padding(top = 2.dp)
            .size(18.dp)
            .clip(shape)
            .background(if (selected) colors.control else Color.Transparent)
            .border(1.5.dp, if (selected) colors.control else colors.lineStrong, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            if (multi) {
                KettuIconView(icon = KettuIcon.Check, size = 12.dp, tint = Color.White)
            } else {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                )
            }
        }
    }
}

@Composable
private fun SelectableFormChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.primaryBg else colors.subtle)
            .border(0.8.dp, if (selected) colors.control else colors.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = KettuType.facts.copy(fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
            color = if (selected) colors.primaryInk else colors.ink2,
        )
    }
}

private fun supportsReplyInstead(request: ThreadRequest): Boolean = when (request) {
    is ThreadRequest.Permission,
    is ThreadRequest.DeviceAccess,
    is ThreadRequest.ProjectMcp,
    is ThreadRequest.HostAccess,
    is ThreadRequest.MemoryProposal,
    is ThreadRequest.ControlStep,
    is ThreadRequest.ProjectHooks,
    is ThreadRequest.SettingsChange,
    is ThreadRequest.SurfaceAccess,
    is ThreadRequest.BotChange,
    is ThreadRequest.GenUi,
    -> true
    is ThreadRequest.Questions,
    is ThreadRequest.PlanApproval,
    is ThreadRequest.Elicitation,
    is ThreadRequest.ProblemReport,
    is ThreadRequest.MarketPublish,
    is ThreadRequest.WorkflowProposal,
    -> false
}

private fun requestExpiresAt(request: ThreadRequest): Double? = when (request) {
    is ThreadRequest.DeviceAccess -> request.entry.expiresAt
    is ThreadRequest.HostAccess -> request.entry.expiresAt
    is ThreadRequest.SettingsChange -> request.entry.expiresAt
    is ThreadRequest.SurfaceAccess -> request.entry.expiresAt
    is ThreadRequest.BotChange -> request.entry.expiresAt.takeIf { it > 0.0 }
    else -> null
}

internal fun requestIcon(request: ThreadRequest): KettuIcon = when (request) {
    is ThreadRequest.Permission -> toolKindIcon(request.tool.toolKind)
    is ThreadRequest.Questions -> KettuIcon.ChatQuestion
    is ThreadRequest.PlanApproval -> KettuIcon.Plan
    is ThreadRequest.Elicitation -> KettuIcon.Mcp
    is ThreadRequest.DeviceAccess -> KettuIcon.Phone
    is ThreadRequest.ProjectMcp -> KettuIcon.Mcp
    is ThreadRequest.HostAccess -> when (request.entry.subject) {
        is HostRequestEntry.Subject.Site -> KettuIcon.Globe
        is HostRequestEntry.Subject.App -> KettuIcon.Browser
        HostRequestEntry.Subject.ComputerSetup -> KettuIcon.Computer
    }
    is ThreadRequest.MemoryProposal -> KettuIcon.Brain
    is ThreadRequest.ControlStep -> controlSurfaceIcon(request.entry.surface)
    is ThreadRequest.ProjectHooks -> KettuIcon.Wrench
    is ThreadRequest.ProblemReport -> KettuIcon.Bug
    is ThreadRequest.MarketPublish -> KettuIcon.Marketplace
    is ThreadRequest.SettingsChange -> KettuIcon.Settings
    is ThreadRequest.SurfaceAccess -> if (request.entry.surface == SurfaceAccessEntry.Surface.TERMINAL) KettuIcon.Terminal else KettuIcon.Browser
    is ThreadRequest.WorkflowProposal -> KettuIcon.Workflow
    is ThreadRequest.BotChange -> KettuIcon.Bot
    is ThreadRequest.GenUi -> KettuIcon.Shapes
}

internal fun toolKindIcon(kind: ToolEntry.Kind): KettuIcon = when (kind) {
    ToolEntry.Kind.READ -> KettuIcon.FileView
    ToolEntry.Kind.EDIT -> KettuIcon.FileEdit
    ToolEntry.Kind.DELETE -> KettuIcon.Trash
    ToolEntry.Kind.MOVE -> KettuIcon.FolderOpen
    ToolEntry.Kind.SEARCH -> KettuIcon.Search
    ToolEntry.Kind.EXECUTE -> KettuIcon.Terminal
    ToolEntry.Kind.THINK -> KettuIcon.Brain
    ToolEntry.Kind.FETCH -> KettuIcon.Globe
    ToolEntry.Kind.SWITCH_MODE -> KettuIcon.Sliders
    ToolEntry.Kind.OTHER -> KettuIcon.Wrench
}

private fun controlSurfaceIcon(surface: ControlSurface): KettuIcon = when (surface) {
    ControlSurface.BROWSER -> KettuIcon.Browser
    ControlSurface.DEVICE -> KettuIcon.Phone
    ControlSurface.TERMINAL -> KettuIcon.Terminal
    ControlSurface.COMPUTER -> KettuIcon.Computer
}

private fun controlStepLabel(step: ControlAskEntry.Step): String = when (step) {
    ControlAskEntry.Step.SIGN_IN -> KettuStrings.t("Sign in")
    ControlAskEntry.Step.CODE -> KettuStrings.t("Enter a code")
    ControlAskEntry.Step.CHECK -> KettuStrings.t("Pass a check")
    ControlAskEntry.Step.OTHER -> KettuStrings.t("Your turn")
}

private fun setupStepLabel(step: HostRequestEntry.SetupStep): String = when (step) {
    HostRequestEntry.SetupStep.ENABLE -> KettuStrings.t("Enable computer control")
    HostRequestEntry.SetupStep.ACCESSIBILITY -> KettuStrings.t("Accessibility permission")
    HostRequestEntry.SetupStep.SCREEN_RECORDING -> KettuStrings.t("Screen recording permission")
}

internal fun requestHeadline(request: ThreadRequest): String = when (request) {
    is ThreadRequest.Permission -> request.tool.label?.takeIf { it.isNotBlank() } ?: request.tool.title
    is ThreadRequest.Questions -> request.questions.firstOrNull()?.header?.takeIf { it.isNotBlank() }
        ?: KettuStrings.t("Questions")
    is ThreadRequest.PlanApproval -> KettuStrings.t("Plan ready")
    is ThreadRequest.Elicitation -> when (val e = request.elicitation) {
        is PendingElicitation.Form -> e.server
        is PendingElicitation.Url -> e.server
        PendingElicitation.Other -> KettuStrings.t("Input requested")
    }
    is ThreadRequest.DeviceAccess -> KettuStrings.tf("Use %@", request.entry.deviceName)
    is ThreadRequest.ProjectMcp -> KettuStrings.tf("%lld MCP servers", request.entry.servers.size)
    is ThreadRequest.HostAccess -> when (val s = request.entry.subject) {
        is HostRequestEntry.Subject.Site -> KettuStrings.tf("Open %@", s.origin)
        is HostRequestEntry.Subject.App -> KettuStrings.tf("Use %@", s.name)
        HostRequestEntry.Subject.ComputerSetup -> KettuStrings.t("Set up computer use")
    }
    is ThreadRequest.MemoryProposal -> when (request.entry.action) {
        MemoryWriteEntry.Action.REMEMBER -> KettuStrings.t("Save to global memory")
        MemoryWriteEntry.Action.UPDATE -> KettuStrings.t("Update global memory")
        MemoryWriteEntry.Action.FORGET -> KettuStrings.t("Forget global memory")
    }
    is ThreadRequest.ControlStep -> controlStepLabel(request.entry.step)
    is ThreadRequest.ProjectHooks -> KettuStrings.tf("%lld project hooks", request.entry.hooks.size)
    is ThreadRequest.ProblemReport -> KettuStrings.t("Problem report")
    is ThreadRequest.MarketPublish -> if (request.entry.action == MarketPublishEntry.Action.UNLIST) {
        KettuStrings.t("Unlist from Marketplace")
    } else {
        KettuStrings.t("Publish to Marketplace")
    }
    is ThreadRequest.SettingsChange -> KettuStrings.tf("Change %lld settings", request.entry.items.size)
    is ThreadRequest.SurfaceAccess -> if (request.entry.surface == SurfaceAccessEntry.Surface.TERMINAL) {
        KettuStrings.t("Use your terminal")
    } else {
        KettuStrings.t("Use your browser tab")
    }
    is ThreadRequest.WorkflowProposal -> if (request.suggestion.purpose == WorkflowSuggestion.Purpose.SAVE) {
        KettuStrings.t("Save workflow")
    } else {
        KettuStrings.t("Suggested workflow")
    }
    is ThreadRequest.BotChange -> when (request.entry.action) {
        BotChangeEntry.Action.CREATE -> KettuStrings.t("Create Bot")
        BotChangeEntry.Action.UPDATE -> KettuStrings.t("Update Bot")
        BotChangeEntry.Action.DELETE -> KettuStrings.t("Delete Bot")
        BotChangeEntry.Action.ROLE_EDIT -> KettuStrings.t("Update Bot role")
    }
    is ThreadRequest.GenUi -> request.entry.title.ifBlank { KettuStrings.t("Interactive UI") }
}

/** Confirmation body for a Bot self-management proposal (create, update, delete, or role edit). */
@Composable
private fun BotChangeRequestBody(
    request: ThreadRequest.BotChange,
    compact: Boolean,
    onAnswer: (String, Map<String, Any?>) -> Unit,
) {
    val colors = Palette.colors
    val entry = request.entry
    val fields = entry.bot
    var keepSessions by remember(request.id) { mutableStateOf(fields.keepSessions ?: true) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val targetLabel = buildString {
            append(fields.name.ifBlank { KettuStrings.t("Bot") })
            if (fields.handle.isNotBlank()) {
                append(" (@${fields.handle})")
            }
        }
        RequestResourceRow(
            icon = KettuIcon.Bot,
            title = targetLabel,
            subtitle = when (entry.action) {
                BotChangeEntry.Action.CREATE -> KettuStrings.t("New")
                BotChangeEntry.Action.UPDATE -> KettuStrings.t("Update")
                BotChangeEntry.Action.DELETE -> KettuStrings.t("Delete")
                BotChangeEntry.Action.ROLE_EDIT -> "ROLE.md"
            },
        )
        val preview = when {
            entry.action == BotChangeEntry.Action.ROLE_EDIT && !fields.roleMarkdown.isNullOrBlank() -> fields.roleMarkdown
            fields.description.isNotBlank() -> fields.description
            else -> null
        }
        if (!preview.isNullOrBlank()) {
            RequestReasonQuote(preview)
        }
        if (entry.action == BotChangeEntry.Action.DELETE) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.subtle)
                    .clickable { keepSessions = !keepSessions }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = KettuStrings.t("Keep existing sessions"),
                    style = KettuType.facts,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                KettuSwitch(
                    checked = keepSessions,
                    onCheckedChange = { keepSessions = it },
                )
            }
        }

        val confirmStyle = if (entry.action == BotChangeEntry.Action.DELETE) {
            KettuButtonStyle.Danger
        } else {
            KettuButtonStyle.Primary
        }
        val confirmText = when (entry.action) {
            BotChangeEntry.Action.CREATE -> KettuStrings.t("Create")
            BotChangeEntry.Action.UPDATE -> KettuStrings.t("Apply")
            BotChangeEntry.Action.DELETE -> KettuStrings.t("Delete")
            BotChangeEntry.Action.ROLE_EDIT -> KettuStrings.t("Apply")
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KettuButton(
                text = KettuStrings.t("Cancel"),
                onClick = { onAnswer("decline", emptyMap()) },
                style = KettuButtonStyle.Subtle,
                icon = KettuIcon.Close,
                modifier = Modifier.weight(1f),
                compact = compact,
            )
            KettuButton(
                text = confirmText,
                onClick = {
                    val payload = if (entry.action == BotChangeEntry.Action.DELETE) {
                        mapOf("keepSessions" to keepSessions)
                    } else {
                        emptyMap()
                    }
                    onAnswer("confirm", payload)
                },
                style = confirmStyle,
                icon = KettuIcon.Check,
                modifier = Modifier.weight(1.4f),
                compact = compact,
            )
        }
    }
}

/** Compact dock guidance for a blocking inline GenUI card living in the conversation thread. */
@Composable
private fun GenUiRequestBody(
    request: ThreadRequest.GenUi,
    onAnswer: (String, Map<String, Any?>) -> Unit,
    onJumpToEntry: ((String) -> Unit)?,
    onOpenSession: (() -> Unit)?,
) {
    val colors = Palette.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = request.entry.spec?.subtitle?.takeIf { it.isNotBlank() }
                ?: KettuStrings.t("Complete or dismiss the interactive card in the thread above."),
            style = KettuType.facts,
            color = colors.ink2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KettuButton(
                text = KettuStrings.t("Dismiss"),
                style = KettuButtonStyle.Ghost,
                compact = true,
                onClick = { onAnswer("dismiss", emptyMap()) },
            )
            if (onJumpToEntry != null) {
                KettuButton(
                    text = KettuStrings.t("Jump to card"),
                    icon = KettuIcon.ArrowUp,
                    style = KettuButtonStyle.Primary,
                    compact = true,
                    onClick = { onJumpToEntry(request.entry.id) },
                    modifier = Modifier.weight(1f),
                )
            } else if (onOpenSession != null) {
                KettuButton(
                    text = KettuStrings.t("Open session"),
                    icon = KettuIcon.External,
                    style = KettuButtonStyle.Primary,
                    compact = true,
                    onClick = onOpenSession,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun permissionSubjectText(tool: ToolEntry): String = when (tool.toolKind) {
    ToolEntry.Kind.READ, ToolEntry.Kind.EDIT, ToolEntry.Kind.DELETE, ToolEntry.Kind.MOVE -> {
        tool.locations.firstOrNull()?.path ?: tool.rawInput ?: tool.title
    }
    else -> tool.rawInput ?: tool.title
}

private fun splitRecommendedLabel(raw: String): Pair<String, Boolean> {
    val suffixRegex = Regex("""\s*\(recommended\)\s*$""", RegexOption.IGNORE_CASE)
    return if (suffixRegex.containsMatchIn(raw)) {
        raw.replace(suffixRegex, "").trim() to true
    } else {
        raw to false
    }
}
