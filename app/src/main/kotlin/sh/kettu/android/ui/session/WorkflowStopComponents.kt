package sh.kettu.android.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionRef
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.tabular
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.KettuGlassStyle
import sh.kettu.android.ui.common.WorkflowSegmentedRing
import sh.kettu.android.ui.common.kettuGlass
import sh.kettu.android.ui.common.kettuPressScale
import sh.kettu.android.ui.home.toSegmentStates
import sh.kettu.kit.model.StepState
import sh.kettu.kit.model.TaskStatus
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.WorkflowStepTrayKind
import sh.kettu.kit.model.WorkflowStepTrayState

/**
 * Pops back to an originating session on the current tab stack (or replaces the top route with it)
 * so stopping a workflow from a step session returns cleanly to the conversation it started from.
 */
internal val LocalReturnToOriginSession = staticCompositionLocalOf<((SessionRef) -> Unit)?> { null }

/**
 * Shared confirmation dialog for stopping a running workflow from menus, stuck/blocked docks,
 * origin conversation rows, and Overview. Uses the primary color (never danger red) on the
 * confirm action to match the calm stop-workflow language.
 */
@Composable
internal fun StopWorkflowConfirmDialog(
    taskTitle: String,
    activeStepName: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    focusKeepRunning: Boolean = false,
) {
    val colors = Palette.colors
    val displayTitle = taskTitle.ifBlank { KettuStrings.t("Workflow") }
    val cleanStep = activeStepName?.trim()?.takeIf { it.isNotEmpty() }
    val keepRunningFocusRequester = remember { FocusRequester() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = {
            Text(
                text = KettuStrings.tf("Stop workflow “%@”?", displayTitle),
                style = KettuType.navTitle,
                color = colors.ink,
            )
        },
        text = {
            Text(
                text = if (cleanStep != null) {
                    KettuStrings.tf(
                        "“%@” stops, and the steps after it are not done. The changed files and every step’s session stay.",
                        cleanStep,
                    )
                } else {
                    KettuStrings.t(
                        "Active steps stop, and the steps after them are not done. The changed files and every step’s session stay.",
                    )
                },
                style = KettuType.body,
                color = colors.ink2,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = KettuStrings.t("Stop workflow"),
                    style = KettuType.button.copy(fontWeight = FontWeight.Medium),
                    color = colors.primaryInk,
                )
            }
        },
        dismissButton = {
            if (focusKeepRunning) {
                LaunchedEffect(displayTitle) {
                    withFrameNanos { }
                    runCatching { keepRunningFocusRequester.requestFocus() }
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = if (focusKeepRunning) {
                    Modifier.focusRequester(keepRunningFocusRequester)
                } else {
                    Modifier
                },
            ) {
                Text(
                    text = KettuStrings.t("Keep running"),
                    style = KettuType.button.copy(fontWeight = FontWeight.Medium),
                    color = colors.primaryInk,
                )
            }
        },
    )
}

private data class HeldBarAction(
    val label: String,
    val primary: Boolean,
    val onClick: () -> Unit,
)

/**
 * Quiet one-row strip placed directly above the composer in a workflow step session when the user
 * holds the step (`stopped` or `talking`) or after the workflow has stopped (`CANCELLED`).
 *
 * - Shares the card styling of `ComposerQueuePanel.kt`.
 * - Every button has a minimum 48dp touch target height and its own TalkBack button semantics.
 * - Uses [SubcomposeLayout] to measure whether prompt + buttons fit on one row; when they do not
 *   (e.g. English copy or large accessibility font scales), wraps automatically into a two-row
 *   layout (prompt on row 1, equal-width buttons on row 2, stacking vertically only if even two
 *   buttons cannot fit side by side).
 */
@Composable
internal fun WorkflowStepHeldBar(
    tray: WorkflowStepTrayState,
    isOnline: Boolean,
    busy: Boolean,
    onKeepGoing: () -> Unit,
    onStopWorkflow: () -> Unit,
    onBackToOrigin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(14.dp)

    val icon = when (tray.kind) {
        WorkflowStepTrayKind.HELD_STOPPED,
        WorkflowStepTrayKind.HELD_TALKING,
        -> KettuIcon.PauseCircle
        WorkflowStepTrayKind.WORKFLOW_STOPPED -> KettuIcon.StopCircle
    }

    val prompt = when (tray.kind) {
        WorkflowStepTrayKind.HELD_STOPPED -> KettuStrings.t("Stop the whole workflow too?")
        WorkflowStepTrayKind.HELD_TALKING -> KettuStrings.tf("“%@” is waiting for you", tray.stepName)
        WorkflowStepTrayKind.WORKFLOW_STOPPED -> KettuStrings.t("Workflow stopped")
    }

    val actions = when (tray.kind) {
        WorkflowStepTrayKind.HELD_STOPPED -> listOf(
            HeldBarAction(
                label = KettuStrings.t("Keep going"),
                primary = false,
                onClick = onKeepGoing,
            ),
            HeldBarAction(
                label = KettuStrings.t("Stop workflow"),
                primary = true,
                onClick = onStopWorkflow,
            ),
        )
        WorkflowStepTrayKind.HELD_TALKING -> listOf(
            HeldBarAction(
                label = KettuStrings.t("Stop workflow"),
                primary = false,
                onClick = onStopWorkflow,
            ),
            HeldBarAction(
                label = KettuStrings.t("Keep going"),
                primary = true,
                onClick = onKeepGoing,
            ),
        )
        WorkflowStepTrayKind.WORKFLOW_STOPPED -> if (tray.originSessionId != null) {
            listOf(
                HeldBarAction(
                    label = KettuStrings.t("Back to the conversation"),
                    primary = false,
                    onClick = onBackToOrigin,
                ),
            )
        } else {
            emptyList()
        }
    }

    val buttonsEnabled = !busy && (tray.kind == WorkflowStepTrayKind.WORKFLOW_STOPPED || isOnline)
    val density = LocalDensity.current
    val singleStartPadPx = with(density) { 12.dp.roundToPx() }
    val singleEndPadPx = with(density) { 6.dp.roundToPx() }
    val singleGapPx = with(density) { 8.dp.roundToPx() }
    val twoHorizPadPx = with(density) { 12.dp.roundToPx() }
    val twoBtnGapPx = with(density) { 8.dp.roundToPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 6.dp)
            .clip(shape)
            .background(colors.card)
            .border(0.5.dp, colors.line, shape),
    ) {
        SubcomposeLayout(modifier = Modifier.fillMaxWidth()) { constraints ->
            val maxW = constraints.maxWidth
            val unconstrained = Constraints()

            val promptMeasure = subcompose("measure_prompt") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KettuIconView(icon = icon, size = 16.dp, tint = colors.ink2)
                    Text(
                        text = prompt,
                        style = KettuType.facts.copy(fontSize = 14.sp),
                        color = colors.ink,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }.firstOrNull()?.measure(unconstrained)
            val promptNaturalWidth = promptMeasure?.width ?: 0

            val inlineButtonsWidth = if (actions.isEmpty()) {
                0
            } else {
                subcompose("measure_inline_actions") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        actions.forEach { action ->
                            HeldBarInlineButton(
                                action = action,
                                enabled = buttonsEnabled,
                            )
                        }
                    }
                }.firstOrNull()?.measure(unconstrained)?.width ?: 0
            }

            val singleRowAvail = (maxW - singleStartPadPx - singleEndPadPx).coerceAtLeast(0)
            val fitsSingleRow = if (actions.isEmpty()) {
                promptNaturalWidth <= singleRowAvail
            } else {
                promptNaturalWidth + singleGapPx + inlineButtonsWidth <= singleRowAvail
            }

            val contentPlaceable = if (fitsSingleRow) {
                subcompose("content_single") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(start = 12.dp, end = 6.dp, top = 1.dp, bottom = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .semantics(mergeDescendants = true) {},
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KettuIconView(icon = icon, size = 16.dp, tint = colors.ink2)
                            Text(
                                text = prompt,
                                style = KettuType.facts.copy(fontSize = 14.sp),
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (actions.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                actions.forEach { action ->
                                    HeldBarInlineButton(
                                        action = action,
                                        enabled = buttonsEnabled,
                                    )
                                }
                            }
                        }
                    }
                }.first().measure(constraints.copy(minWidth = maxW, maxWidth = maxW))
            } else {
                val twoRowAvail = (maxW - twoHorizPadPx * 2).coerceAtLeast(0)
                val sideBySideSlot = ((twoRowAvail - twoBtnGapPx) / 2).coerceAtLeast(0)
                val buttonsFitSideBySide = if (actions.size == 2) {
                    val w0 = subcompose("measure_btn_0") {
                        HeldBarTwoRowButton(
                            action = actions[0],
                            enabled = buttonsEnabled,
                            singleLineMeasure = true,
                        )
                    }.firstOrNull()?.measure(unconstrained)?.width ?: 0
                    val w1 = subcompose("measure_btn_1") {
                        HeldBarTwoRowButton(
                            action = actions[1],
                            enabled = buttonsEnabled,
                            singleLineMeasure = true,
                        )
                    }.firstOrNull()?.measure(unconstrained)?.width ?: 0
                    w0 <= sideBySideSlot && w1 <= sideBySideSlot
                } else {
                    false
                }

                subcompose("content_two") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 12.dp,
                                end = 12.dp,
                                top = 11.dp,
                                bottom = if (actions.isEmpty()) 11.dp else 4.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {},
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KettuIconView(
                                icon = icon,
                                size = 16.dp,
                                tint = colors.ink2,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            Text(
                                text = prompt,
                                style = KettuType.facts.copy(fontSize = 14.sp),
                                color = colors.ink,
                                softWrap = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (actions.isNotEmpty()) {
                            if (buttonsFitSideBySide) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    actions.forEach { action ->
                                        HeldBarTwoRowButton(
                                            action = action,
                                            enabled = buttonsEnabled,
                                            singleLineMeasure = false,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    actions.forEach { action ->
                                        HeldBarTwoRowButton(
                                            action = action,
                                            enabled = buttonsEnabled,
                                            singleLineMeasure = false,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }.first().measure(constraints.copy(minWidth = maxW, maxWidth = maxW))
            }

            layout(maxW, contentPlaceable.height) {
                contentPlaceable.placeRelative(0, 0)
            }
        }
    }
}

@Composable
private fun HeldBarInlineButton(
    action: HeldBarAction,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val pillShape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(pillShape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = action.onClick,
            )
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .clip(pillShape)
                .then(
                    if (action.primary) {
                        Modifier.background(colors.primaryBg)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = if (action.primary) 10.dp else 9.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = action.label,
                style = KettuType.facts.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = if (action.primary) colors.primaryInk else colors.ink2,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun HeldBarTwoRowButton(
    action: HeldBarAction,
    enabled: Boolean,
    singleLineMeasure: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val pillShape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(pillShape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = action.onClick,
            )
            .alpha(if (enabled) 1f else 0.45f),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .then(if (singleLineMeasure) Modifier else Modifier.fillMaxWidth())
                .heightIn(min = 36.dp)
                .clip(pillShape)
                .then(
                    if (action.primary) {
                        Modifier.background(colors.primaryBg)
                    } else {
                        Modifier
                            .background(colors.raised)
                            .border(0.5.dp, colors.line, pillShape)
                    },
                )
                .padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = action.label,
                style = KettuType.facts.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = if (action.primary) colors.primaryInk else colors.ink,
                maxLines = if (singleLineMeasure) 1 else Int.MAX_VALUE,
                softWrap = !singleLineMeasure,
            )
        }
    }
}

/** Formats finished step names for the stopped workflow line in the originating conversation. */
internal fun formatWorkflowStepNameList(names: List<String>, isChinese: Boolean = KettuStrings.isChinese()): String {
    val clean = names.map { it.trim() }.filter { it.isNotEmpty() }
    if (clean.isEmpty()) return ""
    if (clean.size == 1) return clean[0]
    return if (isChinese) {
        if (clean.size == 2) {
            "${clean[0]}和${clean[1]}"
        } else {
            clean.dropLast(1).joinToString("、") + "和" + clean.last()
        }
    } else {
        if (clean.size == 2) {
            "${clean[0]} and ${clean[1]}"
        } else {
            clean.dropLast(1).joinToString(", ") + " and " + clean.last()
        }
    }
}

/**
 * Quiet workflow status line inside the conversation the workflow started from:
 * - Running: **Workflow** · On step 4 of 5: Review [Stop workflow]
 * - Held: **Workflow** · Step 4, “Review”, has stopped [Stop workflow]
 * - Stopped: **Workflow stopped** · Finished A, B and C [View changes]
 */
@Composable
internal fun OriginWorkflowStatusRow(
    task: TaskSummary,
    isOnline: Boolean,
    onOpenWorkflow: () -> Unit,
    onStopWorkflow: () -> Unit,
    onViewChanges: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val isStopped = task.status == TaskStatus.CANCELLED
    val heldStep = task.heldStep

    val title = if (isStopped) {
        KettuStrings.t("Workflow stopped")
    } else {
        KettuStrings.t("Workflow")
    }

    val subtitle = when {
        isStopped -> {
            val doneNames = task.steps
                .filter { it.state == StepState.DONE }
                .map { it.name.ifBlank { it.id } }
            if (doneNames.isNotEmpty()) {
                KettuStrings.tf("Finished %@ (workflow)", formatWorkflowStepNameList(doneNames))
            } else {
                KettuStrings.t("No steps finished")
            }
        }
        heldStep != null -> {
            val idx = task.steps.indexOfFirst { it.id == heldStep.id }
            val name = heldStep.name.ifBlank { heldStep.id }
            if (idx >= 0) {
                KettuStrings.tf("Step %1\$lld, “%2\$@”, has stopped", idx + 1, name)
            } else {
                KettuStrings.tf("“%@” has stopped", name)
            }
        }
        else -> {
            val activeIdx = task.steps.indexOfFirst {
                it.state == StepState.RUNNING || it.state == StepState.NEEDS_YOU || it.state == StepState.ERROR
            }.takeIf { it >= 0 }
                ?: task.at?.let { (it - 1).coerceIn(0, (task.steps.size - 1).coerceAtLeast(0)) }
                    ?.takeIf { task.steps.isNotEmpty() }
                ?: task.steps.indexOfFirst { it.state != StepState.DONE }.takeIf { it >= 0 }
            if (activeIdx != null && task.steps.isNotEmpty()) {
                val step = task.steps[activeIdx]
                KettuStrings.tf(
                    "On step %1\$lld of %2\$lld: %3\$@",
                    activeIdx + 1,
                    task.steps.size,
                    step.name.ifBlank { step.id },
                )
            } else {
                task.title.ifBlank { task.workflowName }
            }
        }
    }

    val actionLabel = if (isStopped) {
        KettuStrings.t("View changes (workflow)")
    } else {
        KettuStrings.t("Stop workflow")
    }
    val actionEnabled = isStopped || isOnline
    val onAction = if (isStopped) onViewChanges else onStopWorkflow
    val fontScale = LocalDensity.current.fontScale
    val stackActionBelow = fontScale >= 1.45f

    if (stackActionBelow) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenWorkflow)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                WorkflowSegmentedRing(
                    steps = task.toSegmentStates(),
                    size = 18.dp,
                    strokeWidth = 2.4.dp,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = KettuType.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.threadInk,
                    )
                    Text(
                        text = subtitle,
                        style = KettuType.body.copy(fontSize = 14.sp),
                        color = colors.threadText,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .padding(start = 27.dp)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = actionEnabled, role = Role.Button, onClick = onAction)
                    .alpha(if (actionEnabled) 1f else 0.45f)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = actionLabel,
                    style = KettuType.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.primaryInk,
                )
            }
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenWorkflow)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                WorkflowSegmentedRing(
                    steps = task.toSegmentStates(),
                    size = 18.dp,
                    strokeWidth = 2.4.dp,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = KettuType.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.threadInk,
                    )
                    Text(
                        text = subtitle,
                        style = KettuType.body.copy(fontSize = 14.sp),
                        color = colors.threadText,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = actionEnabled, role = Role.Button, onClick = onAction)
                    .alpha(if (actionEnabled) 1f else 0.45f)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actionLabel,
                    style = KettuType.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.primaryInk,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * Floating translucent progress capsule overlaid under the session top bar:
 * - In a step session: `[ring] <task title> › [agentMark] <step name>`
 * - In the originating conversation while running: `[ring] <task title> · <done>/<total> ›`
 *   (omitted once the workflow stops).
 */
@Composable
internal fun FloatingWorkflowCrumbPill(
    task: TaskSummary,
    isStepSession: Boolean,
    stepName: String?,
    stepAgentId: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val taskTitle = task.title.ifBlank { task.workflowName }
    val done = task.steps.count { it.state == StepState.DONE }
    val total = task.steps.size
    val a11yLabel = if (isStepSession && !stepName.isNullOrBlank()) {
        "$taskTitle · $stepName"
    } else if (total > 0) {
        "$taskTitle · $done/$total"
    } else {
        taskTitle
    }

    Box(
        modifier = modifier
            .heightIn(min = 34.dp)
            .widthIn(max = 330.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = a11yLabel
                role = Role.Button
            }
            .kettuPressScale(pressedScale = 0.96f)
            .kettuGlass(
                shape = CircleShape,
                style = KettuGlassStyle.Surface,
                shadowElevation = 6.dp,
            )
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WorkflowSegmentedRing(
                steps = task.toSegmentStates(),
                size = 16.dp,
                strokeWidth = 2.2.dp,
            )
            if (isStepSession) {
                Text(
                    text = taskTitle,
                    style = KettuType.facts.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!stepName.isNullOrBlank()) {
                    Text(
                        text = "›",
                        style = KettuType.facts.copy(fontSize = 13.sp),
                        color = colors.faint,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (!stepAgentId.isNullOrBlank()) {
                        AgentMark(agentId = stepAgentId, size = 14.dp)
                    }
                    Text(
                        text = stepName,
                        style = KettuType.facts.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = taskTitle,
                    style = KettuType.facts.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (total > 0) {
                    Text(
                        text = "·",
                        style = KettuType.tag,
                        color = colors.faint,
                    )
                    Text(
                        text = "$done/$total",
                        style = KettuType.tag.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium).tabular,
                        color = colors.ink2,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                KettuIconView(icon = KettuIcon.ChevronRight, size = 13.dp, tint = colors.ink3)
            }
        }
    }
}
