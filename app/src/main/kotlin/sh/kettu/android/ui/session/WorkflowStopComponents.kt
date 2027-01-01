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
import androidx.compose.ui.text.style.TextAlign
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
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.WorkflowStepTrayKind
import sh.kettu.kit.model.WorkflowStepTrayState
import sh.kettu.kit.model.stepPlace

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
    val enabled: Boolean = true,
)

/**
 * Quiet one-row strip placed directly above the composer in a workflow step session when the user
 * holds the step (`stopped` or `talking`) or after the workflow has stopped (`CANCELLED`).
 *
 * @param onSkip Leaves the step out and goes on; null where it cannot be.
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
    onSkip: (() -> Unit)? = null,
) {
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
        WorkflowStepTrayKind.HELD_STOPPED -> listOfNotNull(
            onSkip?.let { HeldBarAction(label = KettuStrings.t("Skip this step"), primary = false, onClick = it) },
            HeldBarAction(label = KettuStrings.t("Keep going"), primary = false, onClick = onKeepGoing),
            HeldBarAction(label = KettuStrings.t("Stop workflow"), primary = true, onClick = onStopWorkflow),
        )
        WorkflowStepTrayKind.HELD_TALKING -> listOf(
            HeldBarAction(label = KettuStrings.t("Stop workflow"), primary = false, onClick = onStopWorkflow),
            HeldBarAction(label = KettuStrings.t("Keep going"), primary = true, onClick = onKeepGoing),
        )
        WorkflowStepTrayKind.WORKFLOW_STOPPED -> if (tray.originSessionId != null) {
            listOf(HeldBarAction(label = KettuStrings.t("Back to the conversation"), primary = false, onClick = onBackToOrigin))
        } else {
            emptyList()
        }
    }

    WorkflowBar(
        icon = icon,
        prompt = prompt,
        actions = actions,
        enabled = !busy && (tray.kind == WorkflowStepTrayKind.WORKFLOW_STOPPED || isOnline),
        modifier = modifier,
    )
}

/**
 * What takes the held bar's place once the user left the step out: the way back, and the way to
 * where the workflow went on.
 */
@Composable
internal fun WorkflowSkippedBar(
    stepName: String,
    /** The step the workflow is on now; null when it ended. */
    nextName: String?,
    /** Null once it can no longer be taken back. */
    onUndo: (() -> Unit)?,
    onOpen: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    WorkflowBar(
        icon = KettuIcon.SkipAhead,
        prompt = KettuStrings.tf("Skipped “%@”", stepName),
        actions = listOfNotNull(
            onUndo?.let { HeldBarAction(label = KettuStrings.t("Undo"), primary = false, onClick = it, enabled = enabled) },
            HeldBarAction(
                label = nextName?.let { KettuStrings.tf("Open “%@” (workflow step)", it) } ?: KettuStrings.t("Open the workflow"),
                primary = true,
                onClick = onOpen,
            ),
        ),
        enabled = true,
        modifier = modifier,
    )
}

/**
 * A quiet strip above the composer with what is so and what to do about it.
 *
 * - Shares the card styling of `ComposerQueuePanel.kt`.
 * - Every button has a minimum 48dp touch target height and its own TalkBack button semantics.
 * - Uses [SubcomposeLayout] to measure whether prompt + buttons fit on one row; when they do not
 *   (e.g. English copy or large accessibility font scales), the buttons take rows of their own
 *   under the prompt, and no word is cut.
 */
@Composable
private fun WorkflowBar(
    icon: KettuIcon,
    prompt: String,
    actions: List<HeldBarAction>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(14.dp)
    val density = LocalDensity.current
    val singleStartPadPx = with(density) { 12.dp.roundToPx() }
    val singleEndPadPx = with(density) { 6.dp.roundToPx() }
    val singleGapPx = with(density) { 8.dp.roundToPx() }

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
                                enabled = enabled && action.enabled,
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
                                        enabled = enabled && action.enabled,
                                    )
                                }
                            }
                        }
                    }
                }.first().measure(constraints.copy(minWidth = maxW, maxWidth = maxW))
            } else {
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
                            // As tall as the first line, so the icon stands in the middle of it at any font size.
                            Box(
                                modifier = Modifier.height(with(density) { KettuType.facts.lineHeight.toDp() }),
                                contentAlignment = Alignment.Center,
                            ) {
                                KettuIconView(icon = icon, size = 16.dp, tint = colors.ink2)
                            }
                            Text(
                                text = prompt,
                                style = KettuType.facts.copy(fontSize = 14.sp),
                                color = colors.ink,
                                softWrap = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (actions.isNotEmpty()) {
                            FilledButtonRows {
                                actions.forEach { action ->
                                    HeldBarTwoRowButton(action = action, enabled = enabled && action.enabled)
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
            .alpha(if (enabled) 1f else 0.45f)
            // Rows of large text stay apart.
            .padding(vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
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
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Floating translucent progress capsule overlaid under the session top bar:
 * - In a step session: `[ring] <task title> › [agentMark] <step name>`
 * - In the originating conversation while running: `[ring] <task title> · <step it is on>/<total> ›`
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
    val place = task.stepPlace
    val a11yLabel = if (isStepSession && !stepName.isNullOrBlank()) {
        "$taskTitle · $stepName"
    } else if (place != null) {
        "$taskTitle · ${place.at}/${place.total}"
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
                if (place != null) {
                    Text(
                        text = "·",
                        style = KettuType.tag,
                        color = colors.faint,
                    )
                    Text(
                        text = "${place.at}/${place.total}",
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
