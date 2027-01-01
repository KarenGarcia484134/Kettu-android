package sh.kettu.kit.model

// Which steps the user can leave out of a workflow. The host decides with the same rule
// (`canSkipStep` in the desktop's `shared/workflow.ts`), so a step it would refuse is not offered.

/** Its place among the steps; -1 for a step the workflow does not have, as the host counts it. */
private fun Workflow.placeOf(stepId: String): Int = steps.indexOfFirst { it.id == stepId }

private fun Workflow.isArrowBack(from: String, outcome: WorkflowOutcome): Boolean {
    val at = placeOf(from)
    return outcome.to.any { placeOf(it) <= at }
}

/**
 * The outcome a step left out passes on with: its only way forward. Null when it has none, or when
 * its outcomes lead to different places, so that the choice is the user's. An arrow back and one
 * that gives the task up are no way forward.
 */
fun Workflow.wayForward(stepId: String): WorkflowOutcome? {
    val step = steps.firstOrNull { it.id == stepId } ?: return null
    val forward = step.outcomes.filter { it.end != TaskEnd.DROPPED && !isArrowBack(step.id, it) }
    val places = forward.mapTo(HashSet()) { outcome ->
        outcome.end?.let { "end:${it.rawValue}" } ?: outcome.to.joinToString("\n")
    }
    return if (places.size == 1) forward.first() else null
}

/**
 * Whether branches come together at a step, or at one before it with only steps between that merge
 * nothing: left out themselves, or the user's own.
 */
private fun Workflow.bringsTogether(
    stepId: String,
    skipped: Set<String>,
    seen: Set<String> = emptySet(),
): Boolean {
    if (stepId in seen) return false
    val from = steps.filter { step ->
        step.outcomes.any { stepId in it.to && !isArrowBack(step.id, it) }
    }
    if (from.size > 1) return true
    return from.any { step ->
        (step.id in skipped || step.by == StepBy.YOU) && bringsTogether(step.id, skipped, seen + stepId)
    }
}

/**
 * Whether the user can leave a step out, with [skipped] left out already: it has one way forward,
 * it is not the last one left, and no step that brings branches together and splits again goes
 * without the merge it would have done.
 */
fun Workflow.canSkipStep(stepId: String, skipped: Collection<String> = emptyList()): Boolean {
    if (wayForward(stepId) == null) return false
    val out = skipped.toHashSet().apply { add(stepId) }
    if (steps.all { it.id in out }) return false
    return out.none { id -> (wayForward(id)?.to?.size ?: 0) > 1 && bringsTogether(id, out) }
}

/** The steps the user left out of a running workflow. */
val TaskSummary.skippedStepIds: List<String> get() = steps.filter { it.skipped }.map { it.id }

/** The steps an arrow to [to] leads to, past those left out; none when the task ends there. */
private fun Workflow.stepsReached(to: List<String>, skipped: Set<String>): List<String> {
    val reached = ArrayList<String>()
    val seen = HashSet<String>()
    val queue = ArrayDeque(to)
    while (true) {
        val id = queue.removeFirstOrNull() ?: return reached
        if (!seen.add(id)) continue
        if (id in skipped) queue.addAll(wayForward(id)?.to.orEmpty()) else reached.add(id)
    }
}

/** The steps a task goes on to when [stepId] is left out too; none when it ends there. */
fun Workflow.stepsAfterSkip(stepId: String, skipped: Collection<String> = emptyList()): List<String> =
    stepsReached(listOf(stepId), skipped.toHashSet().apply { add(stepId) })

/**
 * Those of [chosen] that can still be left out, one after the other: the agent may rewrite the
 * workflow while its card waits.
 */
fun Workflow.keptSkips(chosen: Collection<String>): List<String> {
    val kept = LinkedHashSet<String>()
    for (id in chosen) if (canSkipStep(id, kept)) kept.add(id)
    return kept.toList()
}

/**
 * The task's workflow: [view]'s, or before that is read one with only the arrows the summary
 * lists, so a menu knows its items as it opens. Null from a host that lists no arrows.
 */
fun workflowOfTask(task: TaskSummary, view: TaskView?): Workflow? {
    if (view != null && view.id == task.id) return view.workflow
    if (task.edges.isEmpty()) return null
    return Workflow(
        name = task.workflowName,
        steps = task.steps.map { step ->
            WorkflowStep(
                id = step.id,
                name = step.name,
                by = if (step.mode == TaskStepSummary.MODE_INPUT) StepBy.YOU else StepBy.AGENT,
                outcomes = task.edges.filter { it.from == step.id }
                    .map { WorkflowOutcome(name = it.outcome, to = it.to, end = it.end, limit = it.limit) },
            )
        },
    )
}

/**
 * The workflow as its flowchart draws it: a step left out keeps its place and only its way forward,
 * and an arrow back is drawn while both of its ends remain, or once the task took it.
 */
fun workflowToDraw(view: TaskView): Workflow {
    val leftOut = view.summary.skippedStepIds.toSet()
    if (leftOut.isEmpty()) return view.workflow
    val workflow = view.workflow
    val taken = view.arrows.filter { it.taken > 0 }.mapTo(HashSet()) { it.from to it.outcome }
    return workflow.copy(
        steps = workflow.steps.map { step ->
            val forward = if (step.id in leftOut) workflow.wayForward(step.id) else null
            step.copy(
                outcomes = step.outcomes.mapNotNull { outcome ->
                    when {
                        (step.id to outcome.name) in taken -> outcome
                        step.id in leftOut -> outcome.takeIf { it == forward }
                        !workflow.isArrowBack(step.id, outcome) -> outcome
                        else -> outcome.to.filterNot { it in leftOut }.takeIf { it.isNotEmpty() }?.let { outcome.copy(to = it) }
                    }
                },
            )
        },
    )
}

/** Whether a running task's step can be left out now: it is not done, and the task can pass it. */
fun canSkipTaskStep(task: TaskSummary, view: TaskView?, stepId: String): Boolean {
    if (task.status != TaskStatus.RUNNING) return false
    val step = task.steps.firstOrNull { it.id == stepId } ?: return false
    if (step.state == StepState.DONE || step.skipped) return false
    return workflowOfTask(task, view)?.canSkipStep(stepId, task.skippedStepIds) == true
}

/**
 * Whether a task can end here as done: a step is done, or handed in its work and only waits for what
 * comes after. Without one, it is a stop.
 */
fun canFinishTaskEarly(task: TaskSummary): Boolean =
    task.status == TaskStatus.RUNNING && task.steps.any { !it.skipped && (it.state == StepState.DONE || it.handedIn) }

private val AT_WORK = setOf(StepState.RUNNING, StepState.NEEDS_YOU, StepState.ERROR)

private val TaskStepSummary.isAtWork: Boolean get() = !skipped && state in AT_WORK

/** The step a menu of the whole task is about: the one it is on, else the one it waits to start. */
fun stepToSkip(task: TaskSummary): TaskStepSummary? {
    val kept = task.steps.filterNot { it.skipped }
    return kept.firstOrNull { it.heldByUser != null && it.state != StepState.DONE }
        ?: kept.firstOrNull { it.state == StepState.RUNNING }
        ?: kept.firstOrNull { it.state == StepState.NEEDS_YOU || it.state == StepState.ERROR }
        ?: kept.firstOrNull { it.state == StepState.WAITING }
}

/**
 * What a running task does since [stepId] was left out: the steps after it that are at work, or
 * whichever are, such as another branch their join waits for, and the steps after it until any is.
 */
fun stepsSinceSkip(task: TaskSummary, workflow: Workflow, stepId: String): List<String> {
    val after = workflow.stepsAfterSkip(stepId, task.skippedStepIds)
    val atWork = task.steps.filter { it.isAtWork }.map { it.id }
    return after.filter { it in atWork }.ifEmpty { atWork.ifEmpty { after } }
}

/**
 * The steps that stop when a step left out comes back: those at work past it, up to where the
 * arrows come back to it. None while the task has yet to reach it.
 */
fun stoppedByBringBack(task: TaskSummary, workflow: Workflow, stepId: String): List<String> {
    val seen = HashSet<String>()
    val queue = ArrayDeque(workflow.wayForward(stepId)?.to.orEmpty())
    while (true) {
        val id = queue.removeFirstOrNull() ?: break
        if (id == stepId || !seen.add(id)) continue
        workflow.steps.firstOrNull { it.id == id }?.outcomes
            ?.filterNot { workflow.isArrowBack(id, it) }
            ?.forEach { queue.addAll(it.to) }
    }
    return task.steps.filter { it.id in seen && it.isAtWork }.map { it.id }
}

/**
 * The steps a count such as "4/5" and the ring are about: without those the user left out, and only
 * the ones done once the user ended the task early.
 */
val TaskSummary.countedSteps: List<TaskStepSummary>
    get() = steps.filter(::counts)

private fun TaskSummary.counts(step: TaskStepSummary): Boolean =
    !step.skipped && (!endedEarly || step.state == StepState.DONE)

val TaskSummary.doneStepCount: Int get() = steps.count { !it.skipped && it.state == StepState.DONE }

/** "4/5": a step, or a number of steps, of how many. */
data class StepPlace(val at: Int, val total: Int)

/**
 * Where a task is, as the texts beside its name say it: while it runs, which step it is on, the
 * furthest along that started, and after that how many it got done. Null before any step began.
 */
val TaskSummary.stepPlace: StepPlace?
    get() {
        val total = countedSteps.size
        if (total == 0) return null
        if (status != TaskStatus.RUNNING) return StepPlace(doneStepCount, total)
        val begun = steps.take(at ?: return null)
        return StepPlace(begun.count(::counts).coerceAtLeast(1), total)
    }

/**
 * The steps the end cut short, of a task the user ended early. What they changed stays, so the
 * result tells of them and never of the step before.
 */
val TaskSummary.stepsCutShort: List<TaskStepSummary>
    get() = if (!endedEarly) emptyList() else steps.filter { it.stoppedHalfway && !it.skipped }
