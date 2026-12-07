package sh.kettu.android.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette

/** 列表行侧滑后露出的单个操作按钮定义。 */
data class SwipeRowAction(
    val icon: KettuIcon,
    val label: String,
    val backgroundColor: Color,
    val contentColor: Color = Color.White,
    val onClick: () -> Unit,
)

/**
 * 两段式侧滑操作行（对齐 iOS swipeActions 交互体验）：
 * - 左滑露出右侧按钮组（例如「归档」+「删除」），松手吸附停留供点击选择，绝不误触发直接归档或删除；
 * - 右滑露出左侧按钮组（例如「置顶/取消置顶」+「标为已读/未读」）；
 * - 使用原生水平 draggable，不干扰外层 LazyColumn 垂直滚动；
 * - 通过共享 openedKey 确保整个列表同时最多仅展开一行，展开新行或列表滚动时自动平滑收回。
 */
@Composable
fun SwipeRevealRow(
    itemKey: String,
    openedKey: String?,
    onOpenedKeyChange: (String?) -> Unit,
    leadingActions: List<SwipeRowAction> = emptyList(),
    trailingActions: List<SwipeRowAction> = emptyList(),
    actionWidth: Dp = 74.dp,
    contentBackground: Color = Palette.colors.app,
    idleBackground: Color = contentBackground,
    modifier: Modifier = Modifier,
    content: @Composable (isRevealed: Boolean, close: () -> Unit) -> Unit,
) {
    val density = LocalDensity.current
    val haptics = rememberKettuHaptics()
    val scope = rememberCoroutineScope()
    val leadingWidthPx = with(density) { (actionWidth * leadingActions.size).toPx() }
    val trailingWidthPx = with(density) { (actionWidth * trailingActions.size).toPx() }
    val maxOverscrollPx = with(density) { 20.dp.toPx() }

    val offsetX = remember(itemKey) { Animatable(0f) }
    var thresholdCrossedSide by remember(itemKey) { mutableIntStateOf(0) }
    val settleSpring = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }

    // 其他行展开或外部触发收起时，平滑弹回关闭态
    LaunchedEffect(openedKey, itemKey) {
        if (openedKey != itemKey && offsetX.value != 0f) {
            offsetX.animateTo(0f, animationSpec = settleSpring)
        }
    }

    fun closeSelf() {
        if (openedKey == itemKey) {
            onOpenedKeyChange(null)
        }
        scope.launch {
            offsetX.animateTo(0f, animationSpec = settleSpring)
        }
    }

    val dragState = rememberDraggableState { delta ->
        val raw = offsetX.value + delta
        val minBound = if (trailingWidthPx > 0f) -(trailingWidthPx + maxOverscrollPx) else 0f
        val maxBound = if (leadingWidthPx > 0f) (leadingWidthPx + maxOverscrollPx) else 0f
        // 超出按钮总宽时施加阻尼，保持原生弹性手感
        val damped = when {
            raw < -trailingWidthPx && trailingWidthPx > 0f -> {
                val extra = raw + trailingWidthPx
                -trailingWidthPx + extra * 0.25f
            }
            raw > leadingWidthPx && leadingWidthPx > 0f -> {
                val extra = raw - leadingWidthPx
                leadingWidthPx + extra * 0.25f
            }
            else -> raw
        }.coerceIn(minBound, maxBound)
        // Fire semantic threshold haptic once when crossing into the reveal zone.
        if (trailingWidthPx > 0f && damped <= -trailingWidthPx * 0.4f) {
            if (thresholdCrossedSide != -1) {
                thresholdCrossedSide = -1
                haptics.threshold()
            }
        } else if (leadingWidthPx > 0f && damped >= leadingWidthPx * 0.4f) {
            if (thresholdCrossedSide != 1) {
                thresholdCrossedSide = 1
                haptics.threshold()
            }
        } else if (
            (thresholdCrossedSide == -1 && damped > -trailingWidthPx * 0.25f) ||
            (thresholdCrossedSide == 1 && damped < leadingWidthPx * 0.25f)
        ) {
            thresholdCrossedSide = 0
        }
        scope.launch {
            offsetX.snapTo(damped)
        }
    }

    val isRevealed = openedKey == itemKey || kotlin.math.abs(offsetX.value) > 1f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds(),
    ) {
        // 左侧露出的按钮组（右滑显示）
        if (leadingActions.isNotEmpty() && offsetX.value > 0.5f) {
            Row(
                modifier = Modifier
                    .matchParentSize(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leadingActions.forEach { action ->
                    SwipeActionButton(
                        action = action,
                        width = actionWidth,
                        onClick = {
                            closeSelf()
                            action.onClick()
                        },
                    )
                }
            }
        }

        // 右侧露出的按钮组（左滑显示）
        if (trailingActions.isNotEmpty() && offsetX.value < -0.5f) {
            Row(
                modifier = Modifier
                    .matchParentSize(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                trailingActions.forEach { action ->
                    SwipeActionButton(
                        action = action,
                        width = actionWidth,
                        onClick = {
                            closeSelf()
                            action.onClick()
                        },
                    )
                }
            }
        }

        // 前景内容层：静止时使用 idleBackground（可透出树线），滑动时使用不透明 contentBackground 遮盖底层按钮
        val activeBg = if (kotlin.math.abs(offsetX.value) > 0.5f) contentBackground else idleBackground
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .background(activeBg)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = dragState,
                    onDragStarted = {
                        thresholdCrossedSide = when {
                            trailingWidthPx > 0f && offsetX.value <= -trailingWidthPx * 0.4f -> -1
                            leadingWidthPx > 0f && offsetX.value >= leadingWidthPx * 0.4f -> 1
                            else -> 0
                        }
                        // 开始拖拽当前行时，立即收起列表中之前展开的其他行
                        if (openedKey != null && openedKey != itemKey) {
                            onOpenedKeyChange(null)
                        }
                    },
                    onDragStopped = { velocity ->
                        val current = offsetX.value
                        val target = when {
                            // 左滑露出右侧按钮（归档 / 删除）
                            current < 0f && trailingWidthPx > 0f -> {
                                val openTrailing = velocity < -550f ||
                                    (velocity <= 350f && -current >= trailingWidthPx * 0.4f)
                                if (openTrailing) -trailingWidthPx else 0f
                            }
                            // 右滑露出左侧按钮（置顶 / 未读）
                            current > 0f && leadingWidthPx > 0f -> {
                                val openLeading = velocity > 550f ||
                                    (velocity >= -350f && current >= leadingWidthPx * 0.4f)
                                if (openLeading) leadingWidthPx else 0f
                            }
                            else -> 0f
                        }
                        if (target != 0f) {
                            onOpenedKeyChange(itemKey)
                        } else if (openedKey == itemKey) {
                            onOpenedKeyChange(null)
                        }
                        scope.launch {
                            offsetX.animateTo(target, animationSpec = settleSpring)
                        }
                    },
                ),
        ) {
            content(isRevealed, ::closeSelf)
        }
    }
}

@Composable
private fun SwipeActionButton(
    action: SwipeRowAction,
    width: Dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .background(action.backgroundColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            KettuIconView(
                icon = action.icon,
                size = 18.dp,
                tint = action.contentColor,
            )
            Text(
                text = action.label,
                style = KettuType.tag.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 13.sp,
                ),
                color = action.contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
