package sh.kettu.android.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionPanelKind
import sh.kettu.android.app.SessionRef
import sh.kettu.android.app.TaskRef
import sh.kettu.android.app.WorkflowCardFolds
import sh.kettu.android.app.WorkflowCardFolds.Companion.Part
import sh.kettu.android.app.runCatchingActive
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.tabular
import sh.kettu.android.ui.changes.DiffCountsView
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.WorkflowSegmentedRing
import sh.kettu.android.ui.common.collectSliceAsState
import sh.kettu.android.ui.common.deliverableFileDisplayName
import sh.kettu.android.ui.common.openDeliverableFile
import sh.kettu.android.ui.files.fileIconForPath
import sh.kettu.android.ui.home.toSegmentStates
import sh.kettu.android.ui.hosts.HostBanner
import sh.kettu.android.ui.tasks.blockedReasonText
import sh.kettu.android.ui.tasks.stuckReasonText
import sh.kettu.kit.client.cancelTask
import sh.kettu.kit.client.publishTaskWorkflow
import sh.kettu.kit.client.retryStep
import sh.kettu.kit.client.saveTaskWorkflow
import sh.kettu.kit.client.task
import sh.kettu.kit.client.workflows
import sh.kettu.kit.model.ChangedFile
import sh.kettu.kit.model.HeldByUser
import sh.kettu.kit.model.RunFocus
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.StepLook
import sh.kettu.kit.model.StepPress
import sh.kettu.kit.model.StepState
import sh.kettu.kit.model.TaskDeliveryEntry
import sh.kettu.kit.model.TaskNeed
import sh.kettu.kit.model.TaskStatus
import sh.kettu.kit.model.TaskStepSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.TaskView
import sh.kettu.kit.model.ToolEntry
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.model.Workflow
import sh.kettu.kit.model.WorkflowPlace
import sh.kettu.kit.model.WorkflowSuggestion
import sh.kettu.kit.model.doneStepCount
import sh.kettu.kit.model.foldedEnds
import sh.kettu.kit.model.isOver
import sh.kettu.kit.model.runFocus
import sh.kettu.kit.model.stepAsksInSession
import sh.kettu.kit.model.stepLook
import sh.kettu.kit.model.stepPress
import sh.kettu.kit.model.stepQuestion
import sh.kettu.kit.model.stepTook
import sh.kettu.kit.model.stepsCutShort
import sh.kettu.kit.model.stepsTook

/** What the cards of workflows need of the conversation they stand in. */
@Stable
internal class WorkflowCardHome(
    val host: HostModel,
    val folds: WorkflowCardFolds,
    /** The conversation the cards stand in. */
    val sessionId: String,
    val projectFolder: String,
    val projectRoots: List<String>,
    val onNavigate: (AppRoute) -> Unit,
    val onOpenUrl: (String) -> Unit,
    val onToast: (String) -> Unit,
    /** Whether a computer a step ran on is one of this app's. */
    val knowsHost: (String) -> Boolean,
    /** How much of the conversation's end lies under the composer, in px. */
    val coveredPx: () -> Int,
)

/** The card a suggestion becomes once its workflow started, and the one of a workflow without any. */
@Composable
internal fun WorkflowRunCard(
    home: WorkflowCardHome,
    taskId: String,
    place: WorkflowPlace,
    modifier: Modifier = Modifier,
    suggestion: WorkflowSuggestion? = null,
    /** The card at the end of a conversation that went on: the result alone. */
    result: Boolean = false,
) {
    val host = home.host
    val task by host.state.collectSliceAsState(host, taskId) { ui -> ui.tasks.firstOrNull { it.id == taskId } }
    val summary = task
    val end = place.end
    if (summary == null && end == null) {
        StartedElsewhereCard(home, taskId, suggestion, modifier)
        return
    }
    RunCardBody(home, taskId, summary, end, place, suggestion, result, modifier)
}

/** A started workflow this phone has read neither the task nor the end of. */
@Composable
private fun StartedElsewhereCard(
    home: WorkflowCardHome,
    taskId: String,
    suggestion: WorkflowSuggestion?,
    modifier: Modifier,
) {
    val colors = Palette.colors
    val name = suggestion?.workflow?.text(workflowLocale())?.first.orEmpty()
    WorkflowCardFrame(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = WORKFLOW_SIDE, end = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KettuIconView(icon = KettuIcon.CheckCircle, size = 17.dp, tint = colors.ok)
            Column(modifier = Modifier.weight(1f).padding(horizontal = WORKFLOW_LEAD_GAP)) {
                Text(text = suggestion?.title?.trim()?.takeIf { it.isNotEmpty() } ?: name, style = cardTitle(), color = colors.ink)
                Text(text = KettuStrings.t("Started"), style = cardSub(), color = colors.ink3)
            }
            WorkflowCardButton(
                text = KettuStrings.t("Open task"),
                look = WorkflowButtonLook.QUIET,
                onClick = { home.onNavigate(AppRoute.Task(TaskRef(home.host.id, taskId))) },
            )
        }
    }
}

/** What waits for the user in a step, and what the button beside it does. */
private data class StepHelp(
    val text: String,
    val press: StepPress,
    /** It asks something, if only in its session. */
    val asks: Boolean = false,
)

@Composable
private fun RunCardBody(
    home: WorkflowCardHome,
    taskId: String,
    task: TaskSummary?,
    end: TaskDeliveryEntry?,
    place: WorkflowPlace,
    suggestion: WorkflowSuggestion?,
    result: Boolean,
    modifier: Modifier,
) {
    val host = home.host
    val scope = rememberCoroutineScope()
    val online by host.state.collectSliceAsState(host) { it.effectiveLinkVisual() == HostLinkVisual.Online }
    val status = when (end?.status) {
        TaskDeliveryEntry.Status.DONE -> TaskStatus.DONE
        TaskDeliveryEntry.Status.DROPPED -> TaskStatus.DROPPED
        TaskDeliveryEntry.Status.CANCELLED -> TaskStatus.CANCELLED
        null -> task?.status ?: TaskStatus.RUNNING
    }
    val over = status.isOver
    // Its result shows further down: here it is one line, and opened, the steps alone.
    val above = over && !result && place.below
    val part = if (result) Part.BELOW else if (above) Part.ABOVE else Part.WHOLE
    val foldKey = WorkflowCardFolds.key(host.id, taskId, part)
    val chosen by home.folds.shut.collectSliceAsState(foldKey) { it[foldKey] }
    val shut = chosen ?: above

    var answer by rememberSaveable(taskId, stateSaver = OpenAnswer.Saver) { mutableStateOf<OpenAnswer?>(null) }
    var seen by rememberSaveable(taskId, result) { mutableStateOf(false) }
    var busy by remember(taskId) { mutableStateOf(false) }
    var error by remember(taskId) { mutableStateOf<String?>(null) }
    var stopping by remember(taskId) { mutableStateOf(false) }

    val focus = remember(task, over) { if (task != null && !over) runFocus(task) else null }
    val looks = remember(task, over) { task?.steps?.map { stepLook(it, over) }.orEmpty() }
    // A step that asks says so in its summary; why another waits is in the task itself.
    val unexplained = !over && task != null && task.steps.indices.any { i ->
        looks[i] == StepLook.BAD || (looks[i] == StepLook.ASK && task.steps[i].question.isNullOrBlank())
    }
    var view by remember(taskId) { mutableStateOf<TaskView?>(null) }
    LaunchedEffect(taskId, unexplained, online, task?.updatedAt) {
        if (!unexplained || !online) return@LaunchedEffect
        runCatchingActive { host.client.task(taskId) }.onSuccess { view = it }
    }
    val begun = remember(task, looks) {
        task?.steps?.filterIndexed { i, _ -> looks[i] == StepLook.RUN || looks[i] == StepLook.HELD }
            ?.joinToString(" ") { it.sessionId.orEmpty() }.orEmpty()
    }
    LaunchedEffect(taskId, begun, online) {
        if (begun.isNotBlank() && online) host.ensureTaskSessionsLoaded(taskId, begun)
    }
    val locale = workflowLocale()
    val workflow = view?.takeIf { it.id == taskId }?.workflow ?: suggestion?.workflow
    fun nameOf(step: TaskStepSummary): String = runStepName(workflow, step, locale)
    fun openTask(stepId: String? = null) = home.onNavigate(AppRoute.Task(TaskRef(host.id, taskId), stepId))
    fun openStep(step: TaskStepSummary) {
        val sid = step.sessionId?.takeIf { it.isNotBlank() }
        val remote = step.hostId?.takeIf { it.isNotBlank() && it != host.id }
        if (sid != null && (remote == null || home.knowsHost(remote))) {
            home.onNavigate(AppRoute.Session(SessionRef(remote ?: host.id, sid)))
        } else {
            openTask()
        }
    }
    fun goOn(step: TaskStepSummary) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            runCatchingActive {
                host.client.retryStep(taskId, step.id, note = null)
                host.refreshAll()
            }.onFailure { error = it.message ?: KettuStrings.t("Something went wrong") }
            busy = false
        }
    }
    fun fold(next: Boolean) {
        home.folds.set(foldKey, next)
        // What was typed is kept, and the folded card has the button that opens the field again.
        if (next && answer?.sent == false) answer = null
    }
    fun helpOf(step: TaskStepSummary, look: StepLook): StepHelp? =
        if (look == StepLook.ASK || look == StepLook.BAD) stepHelp(step, look, view) else null
    // An answer belongs to the one question it was opened for. An agent that asks again at once may
    // never show here as at work in between, and its next question needs the button.
    answer?.let { open ->
        val at = task?.steps?.indexOfFirst { it.id == open.stepId } ?: return@let
        if (at < 0 || askedBy(task.steps[at], helpOf(task.steps[at], looks[at])) != open.asked) answer = null
    }

    val first = focus?.steps?.firstOrNull()
    val firstHelp = if (first != null && focus != null) helpOf(first, focus.look) else null

    @Composable
    fun HelpButton(step: TaskStepSummary, help: StepHelp) {
        if (answer?.stepId == step.id) return
        WorkflowCardButton(
            text = when {
                help.press == StepPress.RETRY -> KettuStrings.t("Retry")
                help.asks -> KettuStrings.t("Answer (workflow step)")
                else -> KettuStrings.t("Open step")
            },
            look = WorkflowButtonLook.PRIMARY,
            enabled = help.press == StepPress.SESSION || help.press == StepPress.PAGE || (online && !busy),
            onClick = {
                when (help.press) {
                    StepPress.RETRY -> goOn(step)
                    StepPress.SESSION -> openStep(step)
                    StepPress.PAGE -> openTask(step.id)
                    StepPress.ANSWER -> {
                        if (shut) home.folds.set(foldKey, false)
                        answer = OpenAnswer(step.id, askedBy(step, help), sent = false)
                    }
                }
            },
        )
    }

    val doneCount = task?.doneStepCount ?: (end?.steps ?: 0)
    val line = when {
        focus != null -> runningLine(focus)
        else -> endedLine(
            status = status,
            count = doneCount,
            early = task?.takeIf { it.endedEarly }?.steps?.lastOrNull { it.state == StepState.DONE && !it.skipped }?.let(::nameOf),
        )
    }
    val title = task?.title?.takeIf { it.isNotBlank() }
        ?: end?.title?.takeIf { it.isNotBlank() }
        ?: workflow?.text(locale)?.first.orEmpty()

    WorkflowCardFrame(modifier) {
        RunHeader(
            title = title,
            line = line,
            shut = shut,
            onShut = ::fold,
            lead = { RunLead(status, task) },
            sub = {
                when {
                    shut && focus != null && first != null -> BriefLine(host, focus, firstHelp, line, ::nameOf)
                    focus != null -> RunningTime(host, line, task?.createdAt.takeIf { focus.look == StepLook.RUN })
                    else -> {
                        val took = end?.durationMs ?: task?.let { t -> t.endedAt?.let { (it - t.createdAt).coerceAtLeast(0.0) } }
                        val timed = status != TaskStatus.CANCELLED && took != null && took > 0.0
                        Text(
                            text = if (timed) "$line · ${workflowDuration(took!!)}" else line,
                            style = cardSub(),
                            color = Palette.colors.ink3,
                        )
                    }
                }
            },
            actions = if (over || task == null) {
                emptyList()
            } else {
                buildList {
                    if (!shut || firstHelp == null && focus?.look != StepLook.HELD) {
                        add {
                            WorkflowCardButton(
                                text = KettuStrings.t("Stop workflow"),
                                look = WorkflowButtonLook.QUIET,
                                enabled = online,
                                onClick = { stopping = true },
                            )
                        }
                    }
                    if (focus?.look == StepLook.HELD && first != null) {
                        add {
                            WorkflowCardButton(
                                text = KettuStrings.t("Keep going"),
                                look = WorkflowButtonLook.PRIMARY,
                                enabled = online && !busy,
                                onClick = { goOn(first) },
                            )
                        }
                    }
                    if (shut && first != null && firstHelp != null) add { HelpButton(first, firstHelp) }
                }
            },
        )
        error?.let { HostBanner(text = it, modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp)) }

        @Composable
        fun Steps() {
            if (task == null) return
            RunSteps(
                host = host,
                steps = task.steps,
                looks = looks,
                over = over,
                nameOf = ::nameOf,
                helpOf = ::helpOf,
                answer = answer,
                onOpen = ::openStep,
                helpButton = { step, help -> HelpButton(step, help) },
                field = { step ->
                    StepAnswerField(
                        home = home,
                        step = step,
                        name = nameOf(step),
                        onDone = { sent -> answer = answer?.takeIf { sent }?.copy(sent = true) },
                    )
                },
            )
        }

        WorkflowFold(open = !shut) {
            var onScreen by remember { mutableStateOf(false) }
            Column(
                modifier = Modifier.fillMaxWidth().onGloballyPositioned { at ->
                    val shows = at.boundsInWindow().let { it.width > 0f && it.height > 0f }
                    if (onScreen != shows) onScreen = shows
                },
            ) {
                WorkflowCardDivider()
                if (!over || (above && place.end != null)) {
                    Steps()
                } else {
                    val changes = rememberRunChanges(home, task, end, place, onScreen, online)
                    RunResult(
                        home = home,
                        status = status,
                        halfway = task?.stepsCutShort.orEmpty().map(::nameOf),
                        says = task?.result?.trim()?.takeIf { it.isNotEmpty() } ?: end?.result?.trim()?.takeIf { it.isNotEmpty() },
                        deliverables = end?.deliverables.orEmpty(),
                        changes = changes,
                    )
                    RunFoot(
                        label = KettuStrings.t(if (task != null) "See each step" else "Open task"),
                        open = if (task != null) seen else null,
                        onToggle = { if (task != null) seen = !seen else openTask() },
                        canViewChanges = changes.canOpen && !(status == TaskStatus.DONE && changes.clean),
                        onViewChanges = changes::open,
                    )
                    if (task != null) {
                        WorkflowFold(open = seen) { Column(modifier = Modifier.fillMaxWidth()) { Steps() } }
                    }
                    val written = end?.written
                    if (written != null && status == TaskStatus.DONE) {
                        WrittenWorkflowRow(home, end, written, onError = { error = it })
                    }
                }
            }
        }
    }

    if (stopping && task != null) {
        StopWorkflowConfirmDialog(
            taskTitle = title,
            activeStepName = focus?.steps?.firstOrNull()?.let(::nameOf),
            onDismiss = { stopping = false },
            onConfirm = {
                stopping = false
                scope.launch {
                    runCatchingActive {
                        host.client.cancelTask(taskId)
                        host.refreshAll()
                    }.onFailure { error = it.message ?: KettuStrings.t("Failed to stop workflow") }
                }
            },
        )
    }
}

internal fun workflowLocale(): String = if (KettuStrings.isChinese()) "zh-CN" else "en"

/** A step's name in the app's language, else as the task's summary has it. */
internal fun runStepName(workflow: Workflow?, step: TaskStepSummary, locale: String): String =
    workflow?.takeIf { w -> w.steps.any { it.id == step.id } }?.stepName(step.id, locale)
        ?: step.displayName?.takeIf { it.isNotBlank() }
        ?: step.name.takeIf { it.isNotBlank() }
        ?: step.id

@Composable
private fun cardTitle() = KettuType.rowTitle.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun cardSub() = KettuType.facts.copy(fontSize = 13.5.sp, lineHeight = 19.sp)

private fun runningLine(focus: RunFocus): String = when (focus.look) {
    StepLook.ASK -> KettuStrings.tf("Step %lld is waiting for you", focus.at)
    StepLook.BAD -> KettuStrings.tf("Step %lld is stuck", focus.at)
    StepLook.HELD -> KettuStrings.tf("Stopped at step %lld", focus.at)
    else -> KettuStrings.tf("Step %lld of %lld", focus.at, focus.total)
}

private fun endedLine(status: TaskStatus, count: Int, early: String?): String = when {
    status == TaskStatus.CANCELLED ->
        if (count > 0) KettuStrings.tf("Stopped · %lld steps done", count) else KettuStrings.t("Stopped")
    status == TaskStatus.DROPPED -> KettuStrings.t("Not worth doing")
    early != null -> KettuStrings.tf("Finished at “%@”", early)
    else -> KettuStrings.tf("All %lld steps done", count)
}

@Composable
private fun RunLead(status: TaskStatus, task: TaskSummary?) {
    val colors = Palette.colors
    when (status) {
        TaskStatus.DONE -> KettuIconView(icon = KettuIcon.CheckCircle, size = 18.dp, tint = colors.ok)
        TaskStatus.DROPPED -> KettuIconView(icon = KettuIcon.MinusCircle, size = 18.dp, tint = colors.ink3)
        TaskStatus.CANCELLED -> KettuIconView(icon = KettuIcon.StopCircle, size = 18.dp, tint = colors.ink3)
        else -> WorkflowSegmentedRing(
            steps = remember(task) { task?.toSegmentStates().orEmpty() },
            size = 17.dp,
            strokeWidth = 2.4.dp,
        )
    }
}

/**
 * The card's title: a tap anywhere but on its buttons folds the card or opens it. The buttons take a
 * row of their own when there are two, or when the text is large, so no word is cut.
 */
@Composable
private fun RunHeader(
    title: String,
    line: String,
    shut: Boolean,
    onShut: (Boolean) -> Unit,
    lead: @Composable () -> Unit,
    sub: @Composable () -> Unit,
    actions: List<@Composable () -> Unit>,
) {
    val colors = Palette.colors
    val apart = actions.size > 1 || (actions.isNotEmpty() && LocalDensity.current.fontScale >= 1.3f)
    val spoken = listOf(title, line, KettuStrings.t(if (shut) "Collapsed" else "Expanded"))
        .joinToString(if (KettuStrings.isChinese()) "，" else ", ")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                role = Role.Button,
                onClickLabel = KettuStrings.t(if (shut) "Expand" else "Collapse"),
                onClick = { onShut(!shut) },
            )
            .semantics(mergeDescendants = true) { contentDescription = spoken },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(start = WORKFLOW_SIDE, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 11.dp, bottom = if (apart) 4.dp else 11.dp)
                    .clearAndSetSemantics { },
                horizontalArrangement = Arrangement.spacedBy(WORKFLOW_LEAD_GAP),
            ) {
                Box(modifier = Modifier.width(WORKFLOW_LEAD).height(lineHeightDp(22)), contentAlignment = Alignment.Center) { lead() }
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = cardTitle(), color = colors.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    sub()
                }
            }
            if (!apart) actions.forEach { it() }
            Box(modifier = Modifier.padding(start = 4.dp).size(24.dp), contentAlignment = Alignment.Center) {
                WorkflowFoldArrow(open = !shut, icon = KettuIcon.ChevronDown, from = 0f, to = -180f, tint = colors.ink3, size = 17.dp)
            }
        }
        if (apart) CardActions(Modifier.padding(start = WORKFLOW_SIDE + WORKFLOW_LEAD + WORKFLOW_LEAD_GAP - 6.dp)) { actions.forEach { it() } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardActions(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(end = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** The height of one line of text of [lineSp], so an icon stands in the middle of it. */
@Composable
private fun lineHeightDp(lineSp: Int) = with(LocalDensity.current) { lineSp.sp.toDp() }

/** The step it is on and for how long, drawn again by itself as each minute passes. */
@Composable
private fun RunningTime(host: HostModel, line: String, since: Double?) {
    val from by host.state.collectSliceAsState(host, since) { ui -> since?.let(ui::phoneTime) }
    val time = minutesSince(from)
    Text(text = if (time == null) line else "$line · $time", style = cardSub(), color = Palette.colors.ink3)
}

/** What a folded card says is going on. */
@Composable
private fun BriefLine(
    host: HostModel,
    focus: RunFocus,
    help: StepHelp?,
    line: String,
    nameOf: (TaskStepSummary) -> String,
) {
    val first = focus.steps.first()
    val doing = if (focus.look == StepLook.RUN && focus.steps.size == 1) doingText(host, first) else ""
    val text = when (focus.look) {
        StepLook.ASK -> if (help?.press == StepPress.ANSWER) {
            KettuStrings.tf("“%@” asks: %@", nameOf(first), help.text)
        } else {
            line
        }
        StepLook.BAD -> KettuStrings.tf("%@: %@", nameOf(first), help?.text.orEmpty())
        StepLook.HELD -> KettuStrings.tf("Stopped at “%@”", nameOf(first))
        else -> if (focus.steps.size > 1) {
            KettuStrings.tf("Working on %@ (steps)", focus.steps.joinToString(if (KettuStrings.isChinese()) "、" else ", ", transform = nameOf))
        } else {
            KettuStrings.tf("%@: %@", nameOf(first), doing)
        }
    }
    Text(text = text, style = cardSub(), color = Palette.colors.ink3, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

/** The question whose field is open under its step, or was answered and has not gone yet. */
private data class OpenAnswer(val stepId: String, val asked: String, val sent: Boolean) {
    companion object {
        val Saver = listSaver<OpenAnswer?, Any>(
            save = { if (it == null) emptyList() else listOf(it.stepId, it.asked, it.sent) },
            restore = { if (it.size < 3) null else OpenAnswer(it[0] as String, it[1] as String, it[2] as Boolean) },
        )
    }
}

/** Tells a question from the next one of its step: by its round and its words. */
private fun askedBy(step: TaskStepSummary, help: StepHelp?): String =
    if (help?.press == StepPress.ANSWER) "${step.rounds} ${help.text}" else ""

private fun stepHelp(step: TaskStepSummary, look: StepLook, view: TaskView?): StepHelp {
    val need = view?.needs?.firstOrNull { it.stepIdOrNull == step.id }
    val press = stepPress(step, view)
    if (look == StepLook.BAD) {
        val why = when (need) {
            is TaskNeed.Stuck -> stuckReasonText(need.reason, need.detail)
            is TaskNeed.EndMerge -> need.error
            else -> null
        }
        return StepHelp(why?.takeIf { it.isNotBlank() } ?: KettuStrings.t("Stuck"), press)
    }
    stepQuestion(step, view)?.let { return StepHelp(it, press, asks = true) }
    return when {
        need is TaskNeed.Blocked -> StepHelp(blockedReasonText(need.reason), press)
        need is TaskNeed.Person -> StepHelp(KettuStrings.t("Your turn"), press)
        need is TaskNeed.Review -> StepHelp(KettuStrings.t("Your review"), press)
        stepAsksInSession(step, view) -> StepHelp(KettuStrings.t("Needs your answer"), press, asks = true)
        else -> StepHelp(KettuStrings.t("Needs you"), press)
    }
}

/** What a step at work is on now. Only the text that calls this follows its session. */
@Composable
private fun doingText(host: HostModel, step: TaskStepSummary): String {
    val sid = step.sessionId
    val session by host.state.collectSliceAsState(host, sid) { ui -> sid?.let { ui.taskSessionsById[it] } }
    return runDoingText(session)
}

/** The step of its plan, else the call it makes, with a file named from the session's folder. */
internal fun runDoingText(session: SessionSummary?): String {
    session?.plan?.current?.text?.takeIf { it.isNotBlank() }?.let { return it }
    val activity = session?.activity
    if (activity != null) {
        val detail = activity.detail?.trim()?.takeIf { it.isNotEmpty() } ?: return activity.title.ifBlank { KettuStrings.t("Working…") }
        val named = displayPathRelativeToProject(path = detail, projectFolder = session.folder)
        return when (activity.toolKind) {
            ToolEntry.Kind.READ.rawValue -> KettuStrings.tf("Reading %@ (step)", named)
            ToolEntry.Kind.EDIT.rawValue -> KettuStrings.tf("Editing %@ (step)", named)
            ToolEntry.Kind.DELETE.rawValue -> KettuStrings.tf("Deleting %@ (step)", named)
            ToolEntry.Kind.MOVE.rawValue -> KettuStrings.tf("Moving %@ (step)", named)
            ToolEntry.Kind.EXECUTE.rawValue -> KettuStrings.tf("Running %@ (step)", detail)
            ToolEntry.Kind.SEARCH.rawValue -> KettuStrings.tf("Searching %@ (step)", detail)
            else -> detail
        }
    }
    return KettuStrings.t(if (session?.status == SessionStatus.STARTING) "Starting…" else "Working…")
}

@Composable
private fun RunSteps(
    host: HostModel,
    steps: List<TaskStepSummary>,
    looks: List<StepLook>,
    over: Boolean,
    nameOf: (TaskStepSummary) -> String,
    helpOf: (TaskStepSummary, StepLook) -> StepHelp?,
    answer: OpenAnswer?,
    onOpen: (TaskStepSummary) -> Unit,
    helpButton: @Composable (TaskStepSummary, StepHelp) -> Unit,
    field: @Composable (TaskStepSummary) -> Unit,
) {
    var headOpen by rememberSaveable { mutableStateOf(false) }
    var tailOpen by rememberSaveable { mutableStateOf(false) }
    val ends = remember(looks, over) { if (over) null else foldedEnds(looks) }
    val before = ends?.before ?: 0
    val after = ends?.after ?: 0

    @Composable
    fun Rows(range: IntRange) {
        for (i in range) {
            val step = steps[i]
            val help = helpOf(step, looks[i])
            key(step.id) {
                RunStepRow(
                    host = host,
                    step = step,
                    look = looks[i],
                    name = nameOf(step),
                    help = help?.text,
                    onOpen = { onOpen(step) },
                    button = help?.takeIf { answer?.stepId != step.id }?.let { { helpButton(step, it) } },
                )
                WorkflowFold(open = answer?.stepId == step.id && !answer.sent && looks[i] == StepLook.ASK) { field(step) }
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        if (before > 0) {
            val head = steps.subList(0, before)
            FoldedRows(
                label = KettuStrings.tf("First %lld steps done", head.count { !it.skipped }),
                time = stepsTook(head)?.let(::workflowDuration),
                open = headOpen,
                onOpen = { headOpen = it },
            )
            WorkflowFold(open = headOpen) { Column { Rows(0 until before) } }
        }
        Rows(before until steps.size - after)
        if (after > 0) {
            FoldedRows(
                label = KettuStrings.tf("%lld more steps", steps.subList(steps.size - after, steps.size).count { !it.skipped }),
                time = null,
                open = tailOpen,
                onOpen = { tailOpen = it },
            )
            WorkflowFold(open = tailOpen) { Column { Rows(steps.size - after until steps.size) } }
        }
    }
}

@Composable
private fun FoldedRows(label: String, time: String?, open: Boolean, onOpen: (Boolean) -> Unit) {
    val colors = Palette.colors
    val spoken = listOfNotNull(label, time, KettuStrings.t(if (open) "Expanded" else "Collapsed"))
        .joinToString(if (KettuStrings.isChinese()) "，" else ", ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button) { onOpen(!open) }
            .clearAndSetSemantics {
                contentDescription = spoken
            }
            .padding(horizontal = WORKFLOW_SIDE, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WORKFLOW_LEAD_GAP),
    ) {
        Box(modifier = Modifier.width(WORKFLOW_LEAD), contentAlignment = Alignment.Center) {
            WorkflowFoldArrow(open = open, icon = KettuIcon.ChevronRight, from = 0f, to = 90f, tint = colors.ink3, size = 15.dp)
        }
        Text(text = label, style = KettuType.body.copy(fontSize = 15.sp), color = colors.ink3, modifier = Modifier.weight(1f))
        if (time != null) RowTime(time)
    }
}

@Composable
private fun RowTime(text: String) {
    Text(text = text, style = KettuType.facts.copy(fontSize = 13.sp).tabular, color = Palette.colors.ink3, maxLines = 1, softWrap = false)
}

/**
 * One step. A step at work follows its own session and clock, so what it is on changes this row and
 * nothing else of the card.
 */
@Composable
private fun RunStepRow(
    host: HostModel,
    step: TaskStepSummary,
    look: StepLook,
    name: String,
    help: String?,
    onOpen: () -> Unit,
    button: (@Composable () -> Unit)?,
) {
    val colors = Palette.colors
    val sid = step.sessionId
    val since by host.state.collectSliceAsState(host, look, step.roundStartedAt, step.startedAt) { ui ->
        if (look == StepLook.RUN) (step.roundStartedAt ?: step.startedAt)?.let(ui::phoneTime) else null
    }
    val minutes = minutesSince(since)
    // A held step has not ended; its session tells when it stopped working.
    val stoppedAt by host.state.collectSliceAsState(host, look, sid) { ui ->
        if (look == StepLook.HELD) sid?.let { ui.taskSessionsById[it] }?.lastTurn?.endedAt else null
    }
    val took = when (look) {
        StepLook.DONE -> stepTook(step)
        StepLook.HELD -> stoppedAt?.let { stepTook(step.copy(endedAt = it)) }
        else -> null
    }
    val started = step.startedAt != null
    val halfway = step.stoppedHalfway && !step.skipped
    val worked = if (look == StepLook.CUT) halfway else look != StepLook.WAIT
    val text = when (look) {
        StepLook.DONE -> step.did?.trim()?.takeIf { it.isNotEmpty() }
        StepLook.RUN -> doingText(host, step)
        StepLook.HELD -> KettuStrings.t(
            if (step.heldByUser == HeldByUser.TALKING) "When you are done talking, let it keep going." else "You stopped it",
        )
        StepLook.ASK, StepLook.BAD -> help
        StepLook.CUT -> KettuStrings.t(
            when {
                step.skipped -> "You said to leave it out"
                halfway -> "Not finished (workflow step)"
                else -> "Not run (workflow step)"
            },
        )
        StepLook.WAIT -> null
    }
    val state = when (look) {
        StepLook.DONE -> KettuStrings.t("Done")
        StepLook.RUN -> KettuStrings.t("Running")
        StepLook.HELD -> KettuStrings.t("Stopped")
        StepLook.ASK -> KettuStrings.t("Needs you")
        StepLook.BAD -> KettuStrings.t("Stuck")
        StepLook.WAIT -> KettuStrings.t("Waiting")
        StepLook.CUT -> text.orEmpty()
    }
    val agentId = step.agentId?.takeIf { worked && it.isNotBlank() }
    val time = if (worked) minutes ?: took?.let(::workflowDuration) else null
    val agentName by host.state.collectSliceAsState(host, agentId) { ui -> agentId?.let { id -> ui.agents.firstOrNull { it.id == id }?.name } }
    val spoken = listOfNotNull(name, state, text?.takeIf { it != state }, agentName, time)
        .joinToString(if (KettuStrings.isChinese()) "，" else ", ")
    val lively = look == StepLook.RUN || look == StepLook.ASK || look == StepLook.HELD || look == StepLook.BAD
    val quiet = look == StepLook.WAIT || look == StepLook.CUT
    val opens = started || !step.sessionId.isNullOrBlank()
    val buttonBelow = button != null && LocalDensity.current.fontScale >= 1.3f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(
                if (opens) {
                    Modifier.clickable(role = Role.Button, onClickLabel = KettuStrings.t("Open step"), onClick = onOpen)
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .padding(horizontal = WORKFLOW_SIDE),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(vertical = 6.dp).clearAndSetSemantics { },
                horizontalArrangement = Arrangement.spacedBy(WORKFLOW_LEAD_GAP),
            ) {
                Box(modifier = Modifier.width(WORKFLOW_LEAD).height(lineHeightDp(21)), contentAlignment = Alignment.Center) {
                    StepLookIcon(look)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = name,
                            style = KettuType.body.copy(
                                fontSize = 15.sp,
                                lineHeight = 21.sp,
                                fontWeight = if (lively) FontWeight.SemiBold else if (quiet) FontWeight.Normal else FontWeight.Medium,
                                textDecoration = if (step.skipped) TextDecoration.LineThrough else null,
                            ),
                            color = if (quiet) colors.ink3 else colors.ink,
                            modifier = Modifier.weight(1f),
                        )
                        if (button == null) {
                            if (agentId != null) AgentMark(agentId = agentId, size = 16.dp, modifier = Modifier.padding(start = 8.dp))
                            if (time != null) Box(Modifier.padding(start = 8.dp)) { RowTime(time) }
                        }
                    }
                    if (!text.isNullOrBlank()) {
                        Text(
                            text = text,
                            style = cardSub(),
                            color = if (lively) colors.ink else colors.ink3,
                            maxLines = if (look == StepLook.RUN) 1 else 6,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (button != null && !buttonBelow) Box(Modifier.padding(start = 8.dp)) { button() }
        }
        if (button != null && buttonBelow) Box(Modifier.padding(start = WORKFLOW_LEAD + WORKFLOW_LEAD_GAP)) { button() }
    }
}

@Composable
private fun StepLookIcon(look: StepLook) {
    val colors = Palette.colors
    when (look) {
        StepLook.DONE -> KettuIconView(icon = KettuIcon.Check, size = 16.dp, tint = colors.ink3)
        StepLook.RUN -> DotMatrix(size = 12.dp, color = colors.fox)
        StepLook.ASK -> Box(Modifier.size(8.dp).clip(CircleShape).background(colors.attDot))
        StepLook.HELD -> KettuIconView(icon = KettuIcon.PauseCircle, size = 16.dp, tint = colors.ink2)
        StepLook.BAD -> KettuIconView(icon = KettuIcon.AlertCircle, size = 16.dp, tint = colors.dangerStrong)
        StepLook.WAIT -> Box(Modifier.size(7.dp).border(1.5.dp, colors.faint, CircleShape))
        StepLook.CUT -> Box(Modifier.width(8.dp).height(1.5.dp).clip(CircleShape).background(colors.faint))
    }
}

/**
 * The field that opens under a step that asks something: its words go to the step's session, as a
 * message written there would.
 */
@Composable
private fun StepAnswerField(home: WorkflowCardHome, step: TaskStepSummary, name: String, onDone: (sent: Boolean) -> Unit) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val sid = step.sessionId?.takeIf { it.isNotBlank() } ?: return
    var text by remember(sid) { mutableStateOf(WorkflowCardNotes.answer(sid)) }
    var busy by remember(sid) { mutableStateOf(false) }
    var error by remember(sid) { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val into = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val label = KettuStrings.tf("Answer “%@”…", name)
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // The composer covers the end of the conversation, so the field is brought above that and not
    // only into the list; it is asked again as the keyboard comes and the field grows.
    LaunchedEffect(Unit) {
        snapshotFlow { size to home.coveredPx() }.collectLatest { (now, covered) ->
            if (now.height > 0) {
                into.bringIntoView(Rect(0f, 0f, now.width.toFloat(), (now.height + covered).toFloat()))
            }
        }
    }

    fun send() {
        val answer = text.trim()
        if (answer.isEmpty() || busy) return
        busy = true
        error = null
        scope.launch {
            // A step on another computer is written to through that computer.
            val host = step.hostId?.takeIf { it.isNotBlank() && it != home.host.id }
                ?.let { home.host.app?.hostById(it) } ?: home.host
            runCatchingActive {
                // Queued, it reaches an idle session at once and one at work as soon as it can.
                var queued: String? = null
                host.sendOnce.send("workflow-answer", sid, listOf(answer)) { requestId ->
                    queued = host.client.queue(sid, listOf(UserContent.Text(answer)), requestId = requestId)
                }
                queued?.let { item -> runCatchingActive { host.client.steer(sid, item) } }
            }.onSuccess {
                WorkflowCardNotes.setAnswer(sid, "")
                onDone(true)
            }.onFailure {
                error = host.sendFailureWords(it)?.takeIf { words -> words.isNotBlank() } ?: KettuStrings.t("Something went wrong")
            }
            busy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = WORKFLOW_SIDE + WORKFLOW_LEAD + WORKFLOW_LEAD_GAP, end = WORKFLOW_SIDE)
            .bringIntoViewRequester(into)
            .onSizeChanged { size = it },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.subtle)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (text.isEmpty()) {
                Text(
                    text = label,
                    style = KettuType.body.copy(fontSize = 15.sp),
                    color = colors.faint,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
            BasicTextField(
                value = text,
                onValueChange = {
                    text = it
                    WorkflowCardNotes.setAnswer(sid, it)
                },
                enabled = !busy,
                textStyle = KettuType.body.copy(fontSize = 15.sp, color = colors.ink),
                cursorBrush = SolidColor(colors.control),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .semantics { contentDescription = label },
            )
        }
        error?.let { HostBanner(text = it, modifier = Modifier.padding(top = 8.dp)) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkflowCardButton(KettuStrings.t("Cancel"), WorkflowButtonLook.QUIET, onClick = { onDone(false) }, enabled = !busy)
            WorkflowCardButton(KettuStrings.t("Send"), WorkflowButtonLook.PRIMARY, onClick = ::send, enabled = !busy && text.isNotBlank())
        }
    }
}

private const val SHOWN_FILES = 3

/** The words, deliveries and files of a workflow that ended; nothing while there are none. */
@Composable
private fun RunResult(
    home: WorkflowCardHome,
    status: TaskStatus,
    /** Names of the steps that were at work when the user ended it early. */
    halfway: List<String>,
    says: String?,
    deliverables: List<TaskDeliveryEntry.Deliverable>,
    changes: RunChanges,
) {
    val colors = Palette.colors
    val files = changes.files.filterNot { file ->
        deliverables.any { it is TaskDeliveryEntry.Deliverable.File && (it.path == file.path || it.path.endsWith("/${file.path}")) }
    }
    val committed = changes.files.isEmpty()
    val text = when {
        status == TaskStatus.CANCELLED ->
            KettuStrings.t(if (committed) "Every changed file is kept." else "Every changed file is kept, not committed yet.")
        halfway.size == 1 -> KettuStrings.tf(
            if (committed) {
                "“%@” was stopped halfway. The changed files are kept."
            } else {
                "“%@” was stopped halfway. The changed files are kept, not committed yet."
            },
            halfway.first(),
        )
        halfway.isNotEmpty() -> KettuStrings.tf(
            if (committed) {
                "“%@” were stopped halfway. The changed files are kept."
            } else {
                "“%@” were stopped halfway. The changed files are kept, not committed yet."
            },
            quotedStepNames(halfway),
        )
        else -> says
    }
    if (text == null && deliverables.isEmpty() && files.isEmpty()) return
    Column(modifier = Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 9.dp)) {
        if (text != null) {
            Text(
                text = text,
                style = KettuType.body.copy(fontSize = 15.sp, lineHeight = 22.sp),
                color = colors.ink,
                modifier = Modifier.padding(horizontal = WORKFLOW_SIDE).padding(bottom = 3.dp),
            )
        }
        deliverables.forEach { DeliverableRow(home, it) }
        files.take(SHOWN_FILES).forEach { file ->
            val (name, folder) = splitDisplayFileNameAndParent(file.path)
            ResultRow(icon = fileIconForPath(file.path), folder = folder, name = name, onClick = { changes.openFile(file.path) }) {
                DiffCountsView(insertions = file.insertions ?: 0, deletions = file.deletions ?: 0)
            }
        }
        if (files.size > SHOWN_FILES) {
            ResultRow(
                icon = KettuIcon.File,
                folder = KettuStrings.tf("%lld more files (workflow)", files.size - SHOWN_FILES),
                name = "",
                onClick = changes::open,
            )
        }
    }
}

@Composable
private fun DeliverableRow(home: WorkflowCardHome, item: TaskDeliveryEntry.Deliverable) {
    val hostId = home.host.id
    when (item) {
        is TaskDeliveryEntry.Deliverable.PullRequest ->
            ResultRow(icon = KettuIcon.Pr, name = item.url, onClick = { home.onOpenUrl(item.url) })
        is TaskDeliveryEntry.Deliverable.Document ->
            ResultRow(icon = KettuIcon.Doc, name = item.title, onClick = { home.onNavigate(AppRoute.Artifact(hostId, item.artifactId)) })
        is TaskDeliveryEntry.Deliverable.File ->
            ResultRow(
                icon = fileIconForPath(item.path),
                name = item.title.ifBlank { deliverableFileDisplayName(item.path) },
                onClick = {
                    openDeliverableFile(
                        hostId = hostId,
                        projectPath = home.projectFolder,
                        rawPath = item.path,
                        onNavigate = home.onNavigate,
                        onError = home.onToast,
                        projectRoots = home.projectRoots,
                    )
                },
            )
        is TaskDeliveryEntry.Deliverable.Link ->
            ResultRow(icon = KettuIcon.Link, name = item.title.ifBlank { item.url }, onClick = { home.onOpenUrl(item.url) })
    }
}

@Composable
private fun ResultRow(
    icon: KettuIcon,
    name: String,
    onClick: () -> Unit,
    folder: String = "",
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = WORKFLOW_SIDE, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KettuIconView(icon = icon, size = 16.dp, tint = colors.iconInk)
        Text(
            text = buildAnnotatedString {
                if (folder.isNotEmpty()) {
                    withStyle(SpanStyle(color = colors.ink3)) { append(if (name.isEmpty()) folder else "$folder/") }
                }
                withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(name) }
            },
            style = KettuType.body.copy(fontSize = 14.5.sp),
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 9.dp),
        )
        trailing()
    }
}

@Composable
private fun RunFoot(
    label: String,
    /** Null when it leads elsewhere instead of opening the steps here. */
    open: Boolean?,
    onToggle: () -> Unit,
    canViewChanges: Boolean,
    onViewChanges: () -> Unit,
) {
    val colors = Palette.colors
    WorkflowCardDivider()
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val spoken = if (open == null) label else label + (if (KettuStrings.isChinese()) "，" else ", ") + KettuStrings.t(if (open) "Expanded" else "Collapsed")
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp)
                .clickable(role = Role.Button, onClick = onToggle)
                .clearAndSetSemantics { contentDescription = spoken }
                .padding(start = WORKFLOW_SIDE, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(WORKFLOW_LEAD_GAP),
        ) {
            Box(modifier = Modifier.width(WORKFLOW_LEAD), contentAlignment = Alignment.Center) {
                WorkflowFoldArrow(open = open == true, icon = KettuIcon.ChevronRight, from = 0f, to = 90f, tint = colors.ink3, size = 15.dp)
            }
            Text(text = label, style = KettuType.body.copy(fontSize = 15.sp), color = colors.ink3)
        }
        if (canViewChanges) {
            WorkflowCardButton(KettuStrings.t("View changes (workflow)"), WorkflowButtonLook.OUTLINED, onClick = onViewChanges)
        }
    }
}

/** What can be done with a workflow the agent wrote: kept as the user's own, or published. */
@Composable
private fun WrittenWorkflowRow(
    home: WorkflowCardHome,
    end: TaskDeliveryEntry,
    written: TaskDeliveryEntry.Written,
    onError: (String?) -> Unit,
) {
    val host = home.host
    val scope = rememberCoroutineScope()
    var saved by rememberSaveable(end.taskId) { mutableStateOf(false) }
    var asked by rememberSaveable(end.taskId) { mutableStateOf(end.publishAsked != null) }
    var busy by remember(end.taskId) { mutableStateOf(false) }
    LaunchedEffect(end.taskId) {
        if (saved) return@LaunchedEffect
        runCatchingActive {
            val hash = host.client.task(end.taskId).workflowHash
            saved = hash.isNotBlank() && host.client.workflows().any { it.hash == hash }
        }
    }
    fun run(request: suspend () -> Unit) {
        if (busy) return
        busy = true
        onError(null)
        scope.launch {
            runCatchingActive { request() }.onFailure { onError(it.message ?: KettuStrings.t("Something went wrong")) }
            busy = false
        }
    }
    CardActions(Modifier.padding(start = WORKFLOW_SIDE - 6.dp)) {
        WorkflowCardButton(
            text = KettuStrings.t(if (saved) "In my workflows" else "Save as my workflow"),
            look = WorkflowButtonLook.QUIET,
            enabled = !saved && !busy,
            onClick = {
                run {
                    host.client.saveTaskWorkflow(end.taskId)
                    saved = true
                    home.onToast(KettuStrings.t("Saved to your library"))
                }
            },
        )
        WorkflowCardButton(
            text = KettuStrings.t("Publish to the Marketplace"),
            look = WorkflowButtonLook.QUIET,
            enabled = !busy,
            onClick = {
                run {
                    host.client.publishTaskWorkflow(end.taskId)
                    asked = true
                    home.onToast(KettuStrings.t("Publish request sent"))
                }
            },
        )
    }
    if (asked) {
        val agent by host.state.collectSliceAsState(host, written.agentId) { ui ->
            ui.agents.firstOrNull { it.id == written.agentId }?.name ?: written.agentId
        }
        Text(
            text = KettuStrings.tf("%@ is making it general first; publishing waits for you in its card.", agent),
            style = KettuType.facts,
            color = Palette.colors.ink3,
            modifier = Modifier.padding(horizontal = WORKFLOW_SIDE).padding(bottom = 10.dp),
        )
    }
}

/** The files a workflow left uncommitted, as far as this phone knows them, and the way to them. */
@Stable
private class RunChanges(
    val files: List<ChangedFile>,
    val clean: Boolean,
    val canOpen: Boolean,
    private val folder: String,
    private val home: WorkflowCardHome,
    private val sessionId: String,
) {
    fun open() = home.onNavigate(AppRoute.SessionPanel(SessionRef(home.host.id, sessionId), SessionPanelKind.Changes))
    fun openFile(path: String) = home.onNavigate(AppRoute.DiffViewer(home.host.id, folder, path))
}

@Composable
private fun rememberRunChanges(
    home: WorkflowCardHome,
    task: TaskSummary?,
    end: TaskDeliveryEntry?,
    place: WorkflowPlace,
    /** Its files are read once when no list from after the end is known, while the result is in view. */
    onScreen: Boolean,
    online: Boolean,
): RunChanges {
    // In a worktree of its own what changed is the workflow's own work, and its steps' sessions show it.
    val own = task?.worktreePath?.takeIf { it.isNotBlank() && it != home.projectFolder }
    val stepSession = own?.let { task.steps.lastOrNull { step -> !step.sessionId.isNullOrBlank() && step.hostId.isNullOrBlank() }?.sessionId }
    val folder = own ?: home.projectFolder
    val known by home.host.knownChanges.collectSliceAsState(folder) { it[folder] }
    val endedAt = task?.endedAt
    // Files of the conversation's folder may be from later work once the user went on in it, and a
    // list read before the end misses the last of them.
    val tells = endedAt != null && folder.isNotBlank() && (own != null || !place.past)
    val fresh = known?.takeIf { tells && it.readAt >= endedAt!! }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val wanted = tells && fresh == null && onScreen && online
    LaunchedEffect(home.host, wanted, folder, endedAt) {
        if (!wanted) return@LaunchedEffect
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        home.host.readChangesOnce(task!!.id, folder, endedAt!!)
    }
    return remember(home, fresh, folder, stepSession, end?.id) {
        RunChanges(
            files = fresh?.files.orEmpty(),
            clean = fresh != null && fresh.files.isEmpty(),
            canOpen = folder.isNotBlank(),
            folder = folder,
            home = home,
            sessionId = stepSession ?: home.sessionId,
        )
    }
}
