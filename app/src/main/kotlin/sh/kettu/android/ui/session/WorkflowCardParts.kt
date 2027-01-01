package sh.kettu.android.ui.session

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.isSystemAnimationEnabled

/** What the user began in a workflow's cards and has not sent: scrolling a card away keeps it. */
internal object WorkflowCardNotes {
    private val answers = ConcurrentHashMap<String, String>()

    /** Steps left out of suggestions that wait, by suggestion. */
    private val leftOut = mutableStateMapOf<String, List<String>>()

    fun answer(sessionId: String): String = answers[sessionId].orEmpty()

    fun setAnswer(sessionId: String, text: String) {
        if (text.isEmpty()) answers.remove(sessionId) else answers[sessionId] = text
    }

    fun leftOut(suggestionId: String): List<String> = leftOut[suggestionId].orEmpty()

    fun setLeftOut(suggestionId: String, steps: List<String>) {
        if (steps.isEmpty()) leftOut.remove(suggestionId) else leftOut[suggestionId] = steps
    }

    /** When a card was last touched, in uptime: what it opens or folds then is the user's doing. */
    @Volatile
    var touchedAt = 0L
}

private val WORKFLOW_CARD_ROWS = setOf("workflow_suggestion", "workflow_result", "origin_workflow_card")

/**
 * Keeps what is read below a workflow's card where it is while the card grows or shrinks by itself
 * with its title already off the top of the screen. A list that [follows] its end keeps its own place.
 */
@Composable
internal fun KeepPlaceBelowWorkflowCards(listState: LazyListState, follows: () -> Boolean) {
    val titlePx = with(LocalDensity.current) { 52.dp.toPx() }
    LaunchedEffect(listState, titlePx) {
        var card: Any? = null
        var height = 0
        snapshotFlow { listState.layoutInfo }.collect { info ->
            val first = info.visibleItemsInfo.firstOrNull()?.takeIf { it.contentType in WORKFLOW_CARD_ROWS }
            val grown = if (first != null && first.key == card) first.size - height else 0
            card = first?.key
            height = first?.size ?: 0
            if (grown == 0 || first == null || follows()) return@collect
            if (info.viewportStartOffset - first.offset < titlePx) return@collect
            if (SystemClock.uptimeMillis() - WorkflowCardNotes.touchedAt < 2 * WORKFLOW_FOLD_MS) return@collect
            listState.dispatchRawDelta(grown.toFloat())
        }
    }
}

internal const val WORKFLOW_FOLD_MS = 280

/** The column its icons stand in, and the gap to the words beside them. */
internal val WORKFLOW_LEAD = 18.dp
internal val WORKFLOW_LEAD_GAP = 11.dp
internal val WORKFLOW_SIDE = 16.dp

@Composable
internal fun rememberMotionAllowed(): Boolean {
    val context = LocalContext.current
    return remember(context) { isSystemAnimationEnabled(context) }
}

/** What a workflow's card is drawn on. */
@Composable
internal fun WorkflowCardFrame(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = Palette.colors
    val radii = Palette.radii
    val shape = RoundedCornerShape(if (radii.hasCustomRadius) radii.card.dp else 18.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        WorkflowCardNotes.touchedAt = SystemClock.uptimeMillis()
                    }
                }
            },
        shape = shape,
        color = colors.card,
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun WorkflowCardDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = WORKFLOW_SIDE),
        thickness = 0.5.dp,
        color = Palette.colors.line,
    )
}

/** Opens and folds [content] in place; at once when the system shows no animations. */
@Composable
internal fun WorkflowFold(open: Boolean, content: @Composable () -> Unit) {
    if (!rememberMotionAllowed()) {
        if (open) content()
        return
    }
    AnimatedVisibility(
        visible = open,
        enter = expandVertically(tween(WORKFLOW_FOLD_MS, easing = FastOutSlowInEasing), Alignment.Top) +
            fadeIn(tween(WORKFLOW_FOLD_MS)),
        exit = shrinkVertically(tween(WORKFLOW_FOLD_MS, easing = FastOutSlowInEasing), Alignment.Top) +
            fadeOut(tween(WORKFLOW_FOLD_MS / 2)),
    ) {
        content()
    }
}

/** An arrow that turns from [from] to [to] degrees as [open] changes. */
@Composable
internal fun WorkflowFoldArrow(open: Boolean, icon: KettuIcon, from: Float, to: Float, tint: Color, size: Dp = 16.dp) {
    val angle by animateFloatAsState(
        targetValue = if (open) to else from,
        animationSpec = if (rememberMotionAllowed()) tween(WORKFLOW_FOLD_MS) else snap(),
        label = "workflowFold",
    )
    KettuIconView(icon = icon, size = size, tint = tint, modifier = Modifier.rotate(angle))
}

internal enum class WorkflowButtonLook { PRIMARY, OUTLINED, QUIET }

/** A button of a workflow's card: 34 dp to look at, 48 dp to touch, and its words are never cut. */
@Composable
internal fun WorkflowCardButton(
    text: String,
    look: WorkflowButtonLook,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fill: Boolean = false,
    tall: Boolean = false,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            // Rows of large text stay apart.
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = (if (fill) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = if (tall) 44.dp else 34.dp),
            shape = shape,
            color = if (look == WorkflowButtonLook.PRIMARY) colors.primaryBg else Color.Transparent,
            border = if (look == WorkflowButtonLook.OUTLINED) BorderStroke(1.dp, colors.line) else null,
        ) {
            Box(
                modifier = Modifier.padding(horizontal = if (look == WorkflowButtonLook.QUIET) 6.dp else 11.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = text,
                    style = KettuType.button.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
                    color = when (look) {
                        WorkflowButtonLook.PRIMARY -> colors.primaryInk
                        WorkflowButtonLook.OUTLINED -> colors.ink
                        WorkflowButtonLook.QUIET -> colors.ink2
                    },
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Buttons as wide as their words need, stretched to fill the row; one that no longer fits starts
 * the next row, so large text wraps the buttons and not the words in them.
 */
@Composable
internal fun FilledButtonRows(modifier: Modifier = Modifier, gap: Dp = 8.dp, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier.fillMaxWidth()) { buttons, constraints ->
        val width = constraints.maxWidth
        val gapPx = gap.roundToPx()
        val needs = buttons.map { it.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(width) }
        val rows = ArrayList<MutableList<Int>>()
        var used = 0
        needs.forEachIndexed { i, need ->
            if (rows.isEmpty() || used + gapPx + need > width) {
                rows.add(mutableListOf(i))
                used = need
            } else {
                rows.last().add(i)
                used += gapPx + need
            }
        }
        val placed = rows.map { row ->
            val spare = (width - gapPx * (row.size - 1) - row.sumOf { needs[it] }) / row.size
            row.map { buttons[it].measure(Constraints.fixedWidth(needs[it] + spare)) }
        }
        layout(width, placed.sumOf { row -> row.maxOf { it.height } }) {
            var y = 0
            for (row in placed) {
                var x = 0
                val height = row.maxOf { it.height }
                for (button in row) {
                    button.placeRelative(x, y + (height - button.height) / 2)
                    x += button.width + gapPx
                }
                y += height
            }
        }
    }
}

private const val MINUTE_MS = 60_000L

/** How long something took, to the minute once it passes one, like "45 s", "4 min" or "1 h 20 min". */
internal fun workflowDuration(ms: Double): String {
    val seconds = (ms / 1000.0).toLong().coerceAtLeast(0L)
    val minutes = seconds / 60L
    return when {
        seconds < 60L -> KettuStrings.tf("%lld s", seconds)
        minutes < 60L -> KettuStrings.tf("%lld min", minutes)
        else -> KettuStrings.tf("%lld h %lld min", minutes / 60L, minutes % 60L)
    }
}

/**
 * How long since [from] by this phone's clock, once it is a minute. It changes with each whole
 * minute, so what shows it is drawn again no more often than that.
 */
@Composable
internal fun minutesSince(from: Double?): String? {
    if (from == null) return null
    var minutes by remember(from) { mutableLongStateOf(minutesFrom(from)) }
    LaunchedEffect(from) {
        while (true) {
            minutes = minutesFrom(from)
            val passed = (System.currentTimeMillis() - from.toLong()).coerceAtLeast(0L) % MINUTE_MS
            delay(MINUTE_MS - passed + 50L)
        }
    }
    return if (minutes < 1L) null else workflowDuration(minutes * MINUTE_MS.toDouble())
}

private fun minutesFrom(from: Double): Long =
    ((System.currentTimeMillis() - from.toLong()) / MINUTE_MS).coerceAtLeast(0L)

/** Names of steps inside one pair of quotation marks: "Test” and “Review". */
internal fun quotedStepNames(names: List<String>): String =
    names.joinToString(if (KettuStrings.isChinese()) "」和「" else "” and “")
