package sh.kettu.android.ui.session

import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.client.finishTaskEarly
import sh.kettu.kit.client.isMethodUnavailable
import sh.kettu.kit.client.skipStep
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.TaskView
import sh.kettu.kit.model.WorkflowHostCapabilities
import sh.kettu.kit.model.canFinishTaskEarly
import sh.kettu.kit.model.canSkipTaskStep
import sh.kettu.kit.model.skippedStepIds
import sh.kettu.kit.model.stepsAfterSkip
import sh.kettu.kit.model.workflowOfTask

/** A step the user left out in its own session, and their last message when they did. */
internal data class SkippedHere(val taskId: String, val stepId: String, val after: String?)

/** What a running workflow's menu offers besides stopping it. */
internal data class WorkflowLeaveOut(
    val taskId: String,
    /** The step that can be left out now; null when the menu's step cannot be. */
    val skip: Skip?,
    /** Whether it can end here as done. */
    val finishes: Boolean,
) {
    data class Skip(
        val stepId: String,
        val label: String,
        /** Where the workflow goes on without it. */
        val hint: String,
    )
}

/** Null when nothing can be left out of [task], as on a computer too old for it. */
internal fun workflowLeaveOut(
    task: TaskSummary,
    view: TaskView?,
    /** The step the menu belongs to; null for none. */
    stepId: String?,
    host: HostUiState,
): WorkflowLeaveOut? {
    val locale = workflowLocale()
    fun nameOf(id: String): String =
        task.steps.firstOrNull { it.id == id }?.let { runStepName(view?.workflow, it, locale) } ?: id

    val workflow = workflowOfTask(task, view)
    val skips = stepId != null && workflow != null && canSkipTaskStep(task, view, stepId) &&
        WorkflowHostCapabilities.supportsSkipStep(host.effectiveVersion, host.unsupportedTaskMethods)
    val finishes = canFinishTaskEarly(task) &&
        WorkflowHostCapabilities.supportsFinishEarly(host.effectiveVersion, host.unsupportedTaskMethods)
    if (!skips && !finishes) return null
    return WorkflowLeaveOut(
        taskId = task.id,
        skip = if (skips) {
            val next = workflow!!.stepsAfterSkip(stepId!!, task.skippedStepIds).map(::nameOf)
            WorkflowLeaveOut.Skip(
                stepId = stepId,
                label = KettuStrings.tf("Skip “%@”", nameOf(stepId)),
                hint = if (next.isEmpty()) {
                    KettuStrings.t("The last step, so the task is done")
                } else {
                    KettuStrings.tf("Go straight to “%@”", quotedStepNames(next))
                },
            )
        } else {
            null
        },
        finishes = finishes,
    )
}

/** Leaves a step out of a running workflow, or brings it back. */
internal suspend fun HostModel.skipWorkflowStep(taskId: String, stepId: String, skip: Boolean): TaskView =
    askForLeaveOut(WorkflowHostCapabilities.METHOD_SKIP_STEP) { client.skipStep(taskId, stepId, skip) }

/** Ends a running workflow here, as done. */
internal suspend fun HostModel.finishWorkflowEarly(taskId: String): TaskView =
    askForLeaveOut(WorkflowHostCapabilities.METHOD_FINISH_EARLY) { client.finishTaskEarly(taskId) }

/** A computer that turns out not to know [method] is not offered it again. */
private suspend fun HostModel.askForLeaveOut(method: String, request: suspend () -> TaskView): TaskView =
    try {
        request()
    } catch (error: HostRpcException) {
        if (!error.isMethodUnavailable) throw error
        markTaskMethodUnsupported(method)
        throw IllegalStateException(KettuStrings.t("Kettu on that computer is too old for this."))
    }
