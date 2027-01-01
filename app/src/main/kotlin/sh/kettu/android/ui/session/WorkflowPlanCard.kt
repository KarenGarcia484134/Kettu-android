package sh.kettu.android.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.tabular
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.collectSliceAsState
import sh.kettu.android.ui.hosts.HostBanner
import sh.kettu.kit.model.StepBy
import sh.kettu.kit.model.Workflow
import sh.kettu.kit.model.WorkflowHostCapabilities
import sh.kettu.kit.model.WorkflowStep
import sh.kettu.kit.model.WorkflowSuggestion
import sh.kettu.kit.model.canSkipStep
import sh.kettu.kit.model.keptSkips

/** The name under which an answer to a suggestion carries the steps left out. */
internal const val WORKFLOW_SKIP_PAYLOAD = "skip"

/** What an answer to [suggestion] carries: the steps left out, while the workflow still allows it. */
internal fun workflowStartPayload(suggestion: WorkflowSuggestion): Map<String, Any?> {
    val skip = suggestion.workflow.keptSkips(WorkflowCardNotes.leftOut(suggestion.id))
    return if (skip.isEmpty()) emptyMap() else mapOf(WORKFLOW_SKIP_PAYLOAD to skip)
}

/** The card of a suggestion at any point: waiting for an answer, then its workflow's own. */
@Composable
internal fun WorkflowTimelineCard(
    home: WorkflowCardHome,
    item: SessionTimelineItem.WorkflowCard,
    onAnswer: ((decision: String, payload: Map<String, Any?>) -> Unit)?,
    onEdit: (() -> Unit)?,
    /** Whether an answer given here is on its way. */
    answered: Boolean = false,
    failure: String? = null,
    onJumpToPendingRequest: (String) -> Unit = {},
) {
    val suggestion = item.suggestion
    val answer = suggestion.answer
    val taskId = (answer as? WorkflowSuggestion.Answer.Started)?.taskId?.takeIf { it.isNotBlank() }
    val open = answer is WorkflowSuggestion.Answer.Waiting ||
        answer is WorkflowSuggestion.Answer.Starting ||
        answer is WorkflowSuggestion.Answer.Failed
    LaunchedEffect(suggestion.id, open) {
        if (!open) WorkflowCardNotes.setLeftOut(suggestion.id, emptyList())
    }
    when {
        taskId != null -> WorkflowRunCard(home, taskId, item.place, suggestion = suggestion)
        open && suggestion.purpose != WorkflowSuggestion.Purpose.SAVE -> WorkflowPlanCard(
            host = home.host,
            suggestion = suggestion,
            onAnswer = onAnswer,
            onEdit = onEdit,
            answered = answered,
            failure = failure,
        )
        else -> WorkflowSuggestionHistoryCard(suggestion, onJumpToPendingRequest)
    }
}

/**
 * A workflow the agent suggests, before it starts: its steps, any of which the user can leave out,
 * and the answers. "Edit" leaves the card waiting and moves on to the composer, where the user says
 * what to change.
 */
@Composable
internal fun WorkflowPlanCard(
    host: HostModel,
    suggestion: WorkflowSuggestion,
    /** Null where the card can only be read. */
    onAnswer: ((decision: String, payload: Map<String, Any?>) -> Unit)?,
    onEdit: (() -> Unit)?,
    modifier: Modifier = Modifier,
    answered: Boolean = false,
    failure: String? = null,
) {
    val colors = Palette.colors
    val agent by host.state.collectSliceAsState(host, suggestion.agentId) { ui ->
        ui.agents.firstOrNull { it.id == suggestion.agentId }?.name ?: suggestion.agentId
    }
    val online by host.state.collectSliceAsState(host) { it.effectiveLinkVisual() == HostLinkVisual.Online }
    val answer = suggestion.answer
    var started by remember(suggestion.id) { mutableStateOf(false) }
    val starting = answer is WorkflowSuggestion.Answer.Starting || (answered && started)
    val open = !starting && (answer is WorkflowSuggestion.Answer.Waiting || answer is WorkflowSuggestion.Answer.Failed)
    val skipped = suggestion.workflow.keptSkips(WorkflowCardNotes.leftOut(suggestion.id))
    var editing by rememberSaveable(suggestion.id) { mutableStateOf(false) }

    WorkflowCardFrame(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) { }
                .padding(start = WORKFLOW_SIDE, end = WORKFLOW_SIDE, top = 14.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(WORKFLOW_LEAD_GAP),
        ) {
            Box(
                modifier = Modifier.size(WORKFLOW_LEAD, with(LocalDensity.current) { 22.sp.toDp() }),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Workflow, size = 17.dp, tint = colors.iconInk)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = KettuStrings.t("I plan to do it like this"),
                    style = KettuType.rowTitle.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                )
                Text(
                    text = KettuStrings.tf("%lld steps", suggestion.workflow.steps.size - skipped.size),
                    style = KettuType.facts.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
                    color = colors.ink3,
                )
            }
        }
        WorkflowPlanSteps(
            host = host,
            suggestion = suggestion,
            editable = open && onAnswer != null,
            modifier = Modifier.padding(horizontal = 14.dp),
        )
        val problem = failure ?: (answer as? WorkflowSuggestion.Answer.Failed)?.let { failed ->
            failed.items.firstOrNull { it.state == WorkflowSuggestion.Progress.State.FAILED }?.error ?: KettuStrings.t("Failed")
        }
        if (problem != null) HostBanner(text = problem, modifier = Modifier.padding(horizontal = 14.dp).padding(top = 10.dp))
        when {
            starting -> Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = WORKFLOW_SIDE, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(WORKFLOW_LEAD_GAP),
            ) {
                Box(modifier = Modifier.size(WORKFLOW_LEAD), contentAlignment = Alignment.Center) { DotMatrix(size = 12.dp) }
                Text(text = KettuStrings.t("Starting…"), style = KettuType.body.copy(fontSize = 15.sp), color = colors.ink2)
            }
            open && onAnswer != null -> {
                if (editing) {
                    Text(
                        text = KettuStrings.tf("Tell %@ below what to change.", agent),
                        style = KettuType.facts.copy(fontSize = 13.5.sp),
                        color = colors.ink2,
                        modifier = Modifier.padding(horizontal = WORKFLOW_SIDE).padding(top = 10.dp),
                    )
                }
                PlanAnswers(
                    enabled = online && !answered,
                    onEdit = onEdit?.let {
                        {
                            editing = true
                            it()
                        }
                    },
                    onHere = {
                        started = false
                        onAnswer(WorkflowSuggestion.Reply.DECLINE.rawValue, emptyMap())
                    },
                    onStart = {
                        started = true
                        onAnswer(WorkflowSuggestion.Reply.START.rawValue, workflowStartPayload(suggestion))
                    },
                )
            }
            else -> Box(Modifier.size(14.dp))
        }
    }
}

@Composable
private fun PlanAnswers(enabled: Boolean, onEdit: (() -> Unit)?, onHere: () -> Unit, onStart: () -> Unit) {
    FilledButtonRows(Modifier.padding(horizontal = 14.dp).padding(top = 10.dp, bottom = 12.dp)) {
        if (onEdit != null) {
            WorkflowCardButton(KettuStrings.t("Edit (workflow plan)"), WorkflowButtonLook.OUTLINED, onEdit, fill = true, tall = true)
        }
        WorkflowCardButton(KettuStrings.t("Do it here"), WorkflowButtonLook.OUTLINED, onHere, enabled = enabled, fill = true, tall = true)
        WorkflowCardButton(KettuStrings.t("Start"), WorkflowButtonLook.PRIMARY, onStart, enabled = enabled, fill = true, tall = true)
    }
}

/**
 * The steps of a suggestion from top to bottom. Steps at the same time stand under each other with
 * no arrow between them. A step left out becomes a small dashed line that brings it back.
 */
@Composable
internal fun WorkflowPlanSteps(
    host: HostModel?,
    suggestion: WorkflowSuggestion,
    editable: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val workflow = suggestion.workflow
    val supported = if (host == null) {
        false
    } else {
        host.state.collectSliceAsState(host) {
            WorkflowHostCapabilities.supportsSkipStep(it.effectiveVersion, it.unsupportedTaskMethods)
        }.value
    }
    val skipped = workflow.keptSkips(WorkflowCardNotes.leftOut(suggestion.id))
    val removable = editable && supported && suggestion.purpose != WorkflowSuggestion.Purpose.SAVE
    val locale = workflowLocale()
    val together = remember(workflow) { stepsBesideTheOneBefore(workflow) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.subtle)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        workflow.steps.forEachIndexed { index, step ->
            if (index > 0) {
                if (step.id in together) Box(Modifier.size(6.dp)) else StepArrow()
            }
            val name = workflow.stepName(step.id, locale)
            if (step.id in skipped) {
                LeftOutStep(
                    name = name,
                    onBringBack = if (removable) {
                        { WorkflowCardNotes.setLeftOut(suggestion.id, skipped - step.id) }
                    } else {
                        null
                    },
                )
            } else {
                PlanStep(
                    number = index + 1,
                    name = name,
                    step = step,
                    agentId = suggestion.agentId.takeIf { index == 0 && it.isNotBlank() },
                    onLeaveOut = if (removable && workflow.canSkipStep(step.id, skipped)) {
                        { WorkflowCardNotes.setLeftOut(suggestion.id, skipped + step.id) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/** The steps that start with the one listed before them, as branches of the same split. */
private fun stepsBesideTheOneBefore(workflow: Workflow): Set<String> {
    val splits = workflow.steps.flatMap { step -> step.outcomes.map { it.to }.filter { it.size > 1 } }
    return workflow.steps.zipWithNext()
        .filter { (before, step) -> splits.any { before.id in it && step.id in it } }
        .mapTo(HashSet()) { it.second.id }
}

@Composable
private fun StepArrow() {
    val color = Palette.colors.faint
    Box(
        Modifier.size(width = 12.dp, height = 18.dp).drawBehind {
            val x = size.width / 2f
            val stroke = 1.2.dp.toPx()
            val head = 3.5.dp.toPx()
            val tip = size.height - stroke
            drawLine(color, Offset(x, 0f), Offset(x, tip), stroke)
            drawLine(color, Offset(x - head, tip - head), Offset(x, tip), stroke, StrokeCap.Round)
            drawLine(color, Offset(x + head, tip - head), Offset(x, tip), stroke, StrokeCap.Round)
        },
    )
}

@Composable
private fun PlanStep(number: Int, name: String, step: WorkflowStep, agentId: String?, onLeaveOut: (() -> Unit)?) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .widthIn(max = 300.dp)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(colors.card)
            .border(1.dp, colors.line, shape)
            .padding(start = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(colors.subtle),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    step.by == StepBy.YOU -> KettuIconView(icon = KettuIcon.User, size = 15.dp, tint = colors.att)
                    step.youReview -> KettuIconView(icon = KettuIcon.CheckCircle, size = 15.dp, tint = colors.violet)
                    agentId != null -> AgentMark(agentId = agentId, size = 16.dp)
                    else -> KettuIconView(icon = KettuIcon.Sparkles, size = 15.dp, tint = colors.violet)
                }
            }
            Text(
                text = number.toString().padStart(2, '0'),
                style = KettuType.facts.copy(fontSize = 13.sp).tabular,
                color = colors.ink3,
            )
            Text(
                text = name,
                style = KettuType.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
        }
        if (onLeaveOut != null) {
            val label = KettuStrings.tf("Leave “%@” out", name)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(shape)
                    .clickable(role = Role.Button, onClick = onLeaveOut)
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Close, size = 16.dp, tint = colors.ink3)
            }
        } else {
            Box(Modifier.size(9.dp))
        }
    }
}

@Composable
private fun LeftOutStep(name: String, onBringBack: (() -> Unit)?) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(10.dp)
    val label = KettuStrings.tf("Bring back “%@”", name)
    Row(
        modifier = Modifier
            .clip(shape)
            .then(
                if (onBringBack == null) {
                    Modifier
                } else {
                    Modifier
                        .clickable(role = Role.Button, onClick = onBringBack)
                        .semantics(mergeDescendants = true) { contentDescription = label }
                },
            )
            .heightIn(min = if (onBringBack == null) 0.dp else 48.dp)
            .padding(vertical = if (onBringBack == null) 0.dp else 6.dp)
            .drawBehind {
                val line = 1.dp.toPx()
                drawRoundRect(
                    color = colors.lineStrong,
                    topLeft = Offset(line / 2, line / 2),
                    size = Size(size.width - line, size.height - line),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))),
                )
            }
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        val style = KettuType.body.copy(fontSize = 14.sp)
        Text(
            text = name,
            style = style.copy(textDecoration = TextDecoration.LineThrough),
            color = colors.ink3,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(text = KettuStrings.t("Left out (workflow step)"), style = style, color = colors.ink3)
        if (onBringBack != null) {
            Text(text = KettuStrings.t("Bring back"), style = style.copy(fontWeight = FontWeight.Medium), color = colors.primaryInk)
        }
    }
}
