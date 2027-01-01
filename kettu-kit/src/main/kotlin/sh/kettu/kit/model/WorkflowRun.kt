package sh.kettu.kit.model

// What the card of a started workflow shows of its steps: how each stands, which one the title
// tells of, and which ones a long workflow keeps folded. The desktop's card follows the same rules.

/** How a step stands in the card of its workflow. */
enum class StepLook {
    DONE,
    RUN,

    /** Waits for an answer, a review or a hand of the user. */
    ASK,

    /** Stuck: it goes on once the user tries again. */
    BAD,

    /** The user stopped it or talks to it. */
    HELD,
    WAIT,

    /** Not done and will not be: left out, or its workflow ended before it. */
    CUT,
}

/** Up to this many steps every one has its row. */
private const val ALL_STEPS_SHOWN = 6

/** What waits for the user comes before what is only at work. */
private val FOCUS_ORDER = listOf(StepLook.ASK, StepLook.BAD, StepLook.HELD, StepLook.RUN)

fun stepLook(step: TaskStepSummary, over: Boolean): StepLook = when {
    step.skipped -> StepLook.CUT
    step.state == StepState.DONE -> StepLook.DONE
    over -> StepLook.CUT
    step.heldByUser != null -> StepLook.HELD
    step.state == StepState.RUNNING -> StepLook.RUN
    step.state == StepState.NEEDS_YOU -> StepLook.ASK
    step.state == StepState.ERROR -> StepLook.BAD
    else -> StepLook.WAIT
}

/** What the button beside a step that waits for the user does. */
enum class StepPress {
    /** Opens the field for the answer under the step. */
    ANSWER,

    /** Opens the step's session, which shows the request it waits on. */
    SESSION,

    /** Opens the task's page at the step: what waits there can only be dealt with there. */
    PAGE,
    RETRY,
}

/** @param view The task itself once it was read, which tells why the step waits. */
fun stepPress(step: TaskStepSummary, view: TaskView?): StepPress {
    val need = view?.needs?.firstOrNull { it.stepIdOrNull == step.id }
    val inSession = !step.sessionId.isNullOrBlank()
    return when {
        stepLook(step, over = false) == StepLook.BAD -> StepPress.RETRY
        stepQuestion(step, view) != null -> if (inSession) StepPress.ANSWER else StepPress.PAGE
        need is TaskNeed.Blocked -> StepPress.RETRY
        stepAsksInSession(step, view) && inSession -> StepPress.SESSION
        else -> StepPress.PAGE
    }
}

/** What a step asks the user, in its own words. */
fun stepQuestion(step: TaskStepSummary, view: TaskView?): String? =
    step.question?.takeIf { it.isNotBlank() }
        ?: view?.needs?.firstNotNullOfOrNull { need ->
            (need as? TaskNeed.Asking)?.takeIf { it.stepId == step.id }?.question?.takeIf { it.isNotBlank() }
        }

/** Whether a step waits on a request its session shows, such as a permission or a question. */
fun stepAsksInSession(step: TaskStepSummary, view: TaskView?): Boolean {
    val need = view?.needs?.firstOrNull { it.stepIdOrNull == step.id }
    if (need != null && need != TaskNeed.Unknown) return need is TaskNeed.Asking
    return view?.rounds?.lastOrNull { it.stepId == step.id }?.asking == true
}

/** Whether a workflow ended, however it did. A status this app does not know counts as running. */
val TaskStatus.isOver: Boolean
    get() = this == TaskStatus.DONE || this == TaskStatus.DROPPED || this == TaskStatus.CANCELLED

data class RunFocus(
    val look: StepLook,
    /** The steps that stand so, in order; none between two steps. */
    val steps: List<TaskStepSummary>,
    /** The place of the first of them among the steps that are not left out, from 1. */
    val at: Int,
    val total: Int,
)

/** What a running workflow's title tells of. */
fun runFocus(task: TaskSummary): RunFocus {
    val counted = task.steps.filterNot { it.skipped }
    val looks = counted.map { stepLook(it, task.status.isOver) }
    val look = FOCUS_ORDER.firstOrNull { it in looks } ?: StepLook.RUN
    val steps = counted.filterIndexed { i, _ -> looks[i] == look }
    val first = looks.indexOf(look).takeIf { it >= 0 } ?: looks.indexOf(StepLook.WAIT)
    return RunFocus(
        look = look,
        steps = steps,
        at = if (first < 0) counted.size else first + 1,
        total = counted.size,
    )
}

/** How many rows a long workflow folds at its start and at its end. */
data class FoldedEnds(val before: Int, val after: Int)

/** All but the last of the steps done so far, and all but the next of the ones not begun. */
fun foldedEnds(looks: List<StepLook>): FoldedEnds {
    if (looks.size <= ALL_STEPS_SHOWN) return FoldedEnds(0, 0)
    val begun = looks.indexOfFirst { it != StepLook.DONE && it != StepLook.CUT }
    val head = if (begun < 0) looks.size else begun
    val before = looks.subList(0, head).lastIndexOf(StepLook.DONE)
    var tail = looks.size
    while (tail > head && (looks[tail - 1] == StepLook.WAIT || looks[tail - 1] == StepLook.CUT)) tail--
    val next = (tail until looks.size).firstOrNull { looks[it] == StepLook.WAIT } ?: -1
    val after = if (next < 0) 0 else looks.size - next - 1
    return FoldedEnds(before = if (before > 1) before else 0, after = if (after > 1) after else 0)
}

/** How long a step's latest round took, in ms; null while it has not ended. */
fun stepTook(step: TaskStepSummary): Double? {
    val from = step.roundStartedAt ?: step.startedAt ?: return null
    val to = step.endedAt ?: return null
    return (to - from).coerceAtLeast(0.0)
}

/** From the first of these steps' start to the last one's end, in ms; null when none of them ran. */
fun stepsTook(steps: List<TaskStepSummary>): Double? {
    val from = steps.mapNotNull { it.startedAt }.minOrNull() ?: return null
    val to = steps.mapNotNull { it.endedAt }.maxOrNull() ?: return null
    return (to - from).coerceAtLeast(0.0)
}
