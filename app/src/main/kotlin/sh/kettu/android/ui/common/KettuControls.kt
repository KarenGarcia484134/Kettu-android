package sh.kettu.android.ui.common

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.UsageLimitView
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Kettu 标志性柔和方形蓝色开关（42×26 dp，无焦点圈）。
 * 支持点击切换与手指跟手拖动，按住时滑块微放大，拖过中线松手才提交并触发轻震。
 */
@Composable
fun KettuSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = Palette.colors
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val trackW = 42.dp
    val trackH = 26.dp
    val thumbW = 20.dp
    val thumbH = 20.dp
    val pad = 3.dp
    val maxOffsetPx = with(density) { (trackW - thumbW - pad * 2).toPx() }

    var dragging by remember { mutableStateOf(false) }
    var dragOffsetPx by remember { mutableFloatStateOf(if (checked) maxOffsetPx else 0f) }

    val visualChecked = if (dragging) dragOffsetPx >= maxOffsetPx / 2f else checked
    val trackColor by animateColorAsState(
        targetValue = if (visualChecked) colors.switchOn else colors.track,
        animationSpec = tween(160),
        label = "switchTrack",
    )
    val animatedOffset by animateDpAsState(
        targetValue = if (checked) (trackW - thumbW - pad * 2) else 0.dp,
        animationSpec = spring(stiffness = 500f, dampingRatio = 0.78f),
        label = "switchThumb",
    )
    val offsetDp = if (dragging) with(density) { dragOffsetPx.coerceIn(0f, maxOffsetPx).toDp() } else animatedOffset
    val thumbScalePad by animateDpAsState(
        targetValue = if (dragging) 1.dp else 0.dp,
        animationSpec = tween(100),
        label = "switchPress",
    )

    Box(
        modifier = modifier
            .size(trackW, trackH)
            .clip(RoundedCornerShape(8.dp))
            .background(if (enabled) trackColor else trackColor.copy(alpha = 0.45f))
            .then(
                if (enabled) {
                    Modifier
                        .pointerInput(checked) {
                            detectTapGestures {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCheckedChange(!checked)
                            }
                        }
                        .pointerInput(checked) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    dragging = true
                                    dragOffsetPx = if (checked) maxOffsetPx else 0f
                                },
                                onHorizontalDrag = { _, dragAmount ->
                                    dragOffsetPx = (dragOffsetPx + dragAmount).coerceIn(0f, maxOffsetPx)
                                },
                                onDragEnd = {
                                    val next = dragOffsetPx >= maxOffsetPx / 2f
                                    dragging = false
                                    if (next != checked) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onCheckedChange(next)
                                    }
                                },
                                onDragCancel = { dragging = false },
                            )
                        }
                } else {
                    Modifier
                },
            )
            .padding(pad),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = offsetDp)
                .size(width = thumbW + thumbScalePad * 2, height = thumbH + thumbScalePad)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White),
        )
    }
}

/** 点阵与呼吸脉冲加载动画的帧率上限（30 fps），避免 120Hz 高刷屏高频重绘耗电。 */
internal const val DOT_ANIMATION_FPS: Int = 30

/** 30 fps 对应的单帧步进间隔（约 33 ms）。 */
internal const val DOT_FRAME_INTERVAL_MS: Long = 33L

/**
 * 将已流逝毫秒数按 [frameIntervalMs]（默认 33 ms）量化，并映射到 `[0f, range)` 周期相位，
 * 确保即使外部时间高频变化，相位也严格锁定在 30 fps 步进。
 */
internal fun quantizedCyclePhase(
    elapsedMs: Long,
    periodMs: Long,
    range: Float = 1f,
    frameIntervalMs: Long = DOT_FRAME_INTERVAL_MS,
): Float {
    if (periodMs <= 0L) return 0f
    val safeElapsed = elapsedMs.coerceAtLeast(0L)
    val snappedMs = if (frameIntervalMs > 1L) {
        (safeElapsed / frameIntervalMs) * frameIntervalMs
    } else {
        safeElapsed
    }
    val mod = snappedMs % periodMs
    return (mod.toDouble() / periodMs.toDouble()).toFloat() * range
}

/** 查询系统动画时长缩放是否启用；用户关闭动画（`ANIMATOR_DURATION_SCALE <= 0`）时停止轮询。 */
private fun isSystemAnimationEnabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) > 0f
}.getOrDefault(true)

/**
 * 全局共享的 30 fps 低功耗动画时钟：
 * - 同屏多个点阵/呼吸动画共用单个定时协程，按 33 ms 步进更新；
 * - 无订阅者或页面退到后台时自动停止协程，零后台唤醒；
 * - 在 DrawScope 内读取 [elapsedMs]，跳过 Composable 重组，仅触发 Canvas 重绘。
 */
private object SharedLowFpsClock {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _elapsedMs = mutableLongStateOf(0L)
    private var activeSubscribers = 0
    private var tickerJob: Job? = null

    val elapsedMs: State<Long> get() = _elapsedMs

    fun acquire() {
        activeSubscribers += 1
        if (activeSubscribers == 1 && tickerJob == null) {
            val originMs = SystemClock.uptimeMillis()
            tickerJob = scope.launch {
                while (isActive) {
                    _elapsedMs.longValue = SystemClock.uptimeMillis() - originMs
                    delay(DOT_FRAME_INTERVAL_MS)
                }
            }
        }
    }

    fun release() {
        activeSubscribers = (activeSubscribers - 1).coerceAtLeast(0)
        if (activeSubscribers == 0) {
            tickerJob?.cancel()
            tickerJob = null
        }
    }
}

private val STATIC_ZERO_TIME_STATE: State<Long> = object : State<Long> {
    override val value: Long = 0L
}

/**
 * 订阅 30 fps 共享动画时钟；当 [active] 为 false、系统动画缩放已关闭或页面不在前台时返回静态 0 并不启动轮询。
 */
@Composable
private fun remember30FpsTimeMsState(active: Boolean): State<Long> {
    val context = LocalContext.current
    val systemAnimEnabled = remember(context) { isSystemAnimationEnabled(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var lifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycleOwner, active, systemAnimEnabled) {
        if (!active || !systemAnimEnabled) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> lifecycleStarted = true
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> lifecycleStarted = false
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            lifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }
    }

    val shouldTick = active && systemAnimEnabled && lifecycleStarted
    DisposableEffect(shouldTick) {
        if (!shouldTick) {
            onDispose { }
        } else {
            SharedLowFpsClock.acquire()
            onDispose { SharedLowFpsClock.release() }
        }
    }

    return if (shouldTick) SharedLowFpsClock.elapsedMs else STATIC_ZERO_TIME_STATE
}

/** Kettu 标志性 3×3 狐狸橙九点阵（Agent 回合进行中的动态状态，锁定 30 fps 低功耗重绘）。 */
@Composable
fun DotMatrix(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    color: Color = Palette.colors.fox,
    animated: Boolean = true,
) {
    val context = LocalContext.current
    val animActive = animated && remember(context) { isSystemAnimationEnabled(context) }
    val timeMsState = remember30FpsTimeMsState(active = animActive)

    Canvas(modifier = modifier.size(size)) {
        val phase = if (animActive) {
            quantizedCyclePhase(elapsedMs = timeMsState.value, periodMs = 1100L, range = 1f)
        } else {
            0.5f
        }
        val cell = this.size.minDimension / 3f
        val r = cell * 0.28f
        for (row in 0 until 3) {
            for (col in 0 until 3) {
                val idx = row * 3 + col
                val wave = if (animActive) {
                    0.28f + 0.72f * ((sin((phase * 2.0 * PI) - idx * 0.55) + 1.0) / 2.0).toFloat()
                } else {
                    0.75f
                }
                drawCircle(
                    color = color.copy(alpha = wave),
                    radius = r,
                    center = Offset(col * cell + cell / 2f, row * cell + cell / 2f),
                )
            }
        }
    }
}

/** Running 会话行角标：白色小胶囊内三个狐狸橙点轮流亮起（锁定 30 fps 纯 Canvas 重绘），离线时静止为灰色。 */
@Composable
fun TypingDotsCapsule(
    modifier: Modifier = Modifier,
    connected: Boolean = true,
    compact: Boolean = false,
) {
    val colors = Palette.colors
    val context = LocalContext.current
    val animActive = connected && remember(context) { isSystemAnimationEnabled(context) }
    val timeMsState = remember30FpsTimeMsState(active = animActive)

    val dotSize = if (compact) 2.5.dp else 3.dp
    val dotGap = if (compact) 1.5.dp else 2.dp
    val hPad = if (compact) 3.dp else 4.dp
    val vPad = if (compact) 2.dp else 2.5.dp
    val canvasWidth = dotSize * 3 + dotGap * 2

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(colors.card)
            .border(0.5.dp, colors.line, RoundedCornerShape(999.dp))
            .padding(horizontal = hPad, vertical = vPad),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(width = canvasWidth, height = dotSize)) {
            val phase = if (animActive) {
                quantizedCyclePhase(elapsedMs = timeMsState.value, periodMs = 900L, range = 3f)
            } else {
                0f
            }
            val dPx = dotSize.toPx()
            val gapPx = dotGap.toPx()
            val radius = dPx / 2f
            val centerY = this.size.height / 2f
            for (i in 0 until 3) {
                val alpha = when {
                    !connected -> 0.55f
                    !animActive -> 0.75f
                    else -> {
                        val dist = abs(phase - i).let { minOf(it, 3f - it) }
                        (1f - (dist / 1.1f).coerceIn(0f, 1f)) * 0.75f + 0.25f
                    }
                }
                val centerX = radius + i * (dPx + gapPx)
                drawCircle(
                    color = if (connected) colors.fox.copy(alpha = alpha) else colors.faint,
                    radius = radius,
                    center = Offset(centerX, centerY),
                )
            }
        }
    }
}

/** 等待回答的狐狸橙光圈圆点。 */
@Composable
fun AttentionDot(modifier: Modifier = Modifier, size: Dp = 8.dp) {
    val colors = Palette.colors
    Box(
        modifier = modifier
            .size(size + 6.dp)
            .clip(CircleShape)
            .background(colors.attRing),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(colors.attDot),
        )
    }
}

/** 狐狸橙数字角标。 */
@Composable
fun AttentionCountBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val colors = Palette.colors
    Box(
        modifier = modifier
            .heightIn(min = 18.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(colors.attDot)
            .padding(horizontal = 5.5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
        )
    }
}

/** 五种电脑连接状态枚举，与 iOS/桌面端 1:1 对齐。 */
enum class HostLinkVisual { Online, Connecting, Reconnecting, Failed, Offline }

/** 五种电脑连接状态灯（在线绿点 / 连接中蓝脉冲 / 重连中琥珀脉冲 / 失败红点 / 离线灰空心圈，脉冲锁定 30 fps）。 */
@Composable
fun ConnectionStatusDot(
    state: HostLinkVisual,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
) {
    val colors = Palette.colors
    val context = LocalContext.current
    val pulsing = (state == HostLinkVisual.Connecting || state == HostLinkVisual.Reconnecting) &&
        remember(context) { isSystemAnimationEnabled(context) }
    val timeMsState = remember30FpsTimeMsState(active = pulsing)

    Canvas(modifier = modifier.size(size + 6.dp)) {
        val pulse = if (pulsing) {
            val raw = quantizedCyclePhase(elapsedMs = timeMsState.value, periodMs = 1300L, range = 1f)
            FastOutSlowInEasing.transform(raw)
        } else {
            0f
        }
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = size.toPx() / 2f
        when (state) {
            HostLinkVisual.Online -> {
                drawCircle(color = colors.online, radius = r, center = center)
            }
            HostLinkVisual.Connecting -> {
                val c = colors.control
                if (pulsing) {
                    drawCircle(color = c.copy(alpha = (1f - pulse) * 0.45f), radius = r + pulse * r * 1.4f, center = center)
                }
                drawCircle(color = c, radius = r, center = center)
            }
            HostLinkVisual.Reconnecting -> {
                val c = colors.limitWarn
                if (pulsing) {
                    drawCircle(color = c.copy(alpha = (1f - pulse) * 0.45f), radius = r + pulse * r * 1.4f, center = center)
                }
                drawCircle(color = c, radius = r, center = center)
            }
            HostLinkVisual.Failed -> {
                drawCircle(color = colors.dangerStrong, radius = r, center = center)
            }
            HostLinkVisual.Offline -> {
                drawCircle(
                    color = colors.faint,
                    radius = r - 0.8.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.6.dp.toPx()),
                )
            }
        }
    }
}

/** Plan 进度环（蓝环 + 3/5）。 */
@Composable
fun PlanProgressRing(
    completed: Int,
    total: Int,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    showLabel: Boolean = true,
) {
    if (total <= 0) return
    val colors = Palette.colors
    val ratio = (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val stroke = 2.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(
                color = colors.ringTrack,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke),
            )
            drawArc(
                color = if (completed >= total) colors.ok else colors.control,
                startAngle = -90f,
                sweepAngle = 360f * ratio,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        if (showLabel) {
            Text(
                text = "$completed/$total",
                style = KettuType.facts,
                color = colors.ink3,
            )
        }
    }
}

/** Workflow 分段进度环状态。 */
enum class SegmentStepState { Done, Running, Waiting, Failed, Pending }

/** Workflow 需求分段环（每步一段：绿完成/橙在跑/琥珀等你/红出错/灰未到）。 */
@Composable
fun WorkflowSegmentedRing(
    steps: List<SegmentStepState>,
    modifier: Modifier = Modifier,
    size: Dp = 26.dp,
    strokeWidth: Dp = 3.dp,
) {
    val colors = Palette.colors
    val safeSteps = if (steps.isEmpty()) listOf(SegmentStepState.Pending) else steps
    Canvas(modifier = modifier.size(size)) {
        val sw = strokeWidth.toPx()
        val inset = sw / 2f
        val arcSize = Size(this.size.width - sw, this.size.height - sw)
        val count = safeSteps.size
        val gap = if (count == 1) 0f else minOf(12f, 360f / count * 0.22f)
        val sweep = (360f - gap * count) / count
        safeSteps.forEachIndexed { i, state ->
            val segColor = when (state) {
                SegmentStepState.Done -> colors.ok
                SegmentStepState.Running -> colors.fox
                SegmentStepState.Waiting -> colors.limitWarn
                SegmentStepState.Failed -> colors.dangerStrong
                SegmentStepState.Pending -> colors.ringTrack
            }
            drawArc(
                color = segColor,
                startAngle = -90f + i * (sweep + gap) + gap / 2f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
        }
    }
}

/** 套餐限额单环或同心多环（外圈到内圈依次对应各窗口；颜色阈值由 `colorRatios` 决定，默认与 `ratios` 一致）。 */
@Composable
fun ConcentricLimitRings(
    ratios: List<Float>,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    strokeWidth: Dp = 4.5.dp,
    colorRatios: List<Float> = ratios,
) {
    val colors = Palette.colors
    val safeRatios = if (ratios.isEmpty()) listOf(0f) else ratios.take(4)
    Canvas(modifier = modifier.size(size)) {
        val sw = strokeWidth.toPx()
        val gap = 2.5.dp.toPx()
        safeRatios.forEachIndexed { idx, raw ->
            val r = raw.coerceIn(0f, 1f)
            val colorRatio = colorRatios.getOrElse(idx) { raw }.coerceIn(0f, 1f)
            val inset = sw / 2f + idx * (sw + gap)
            val diameter = this.size.minDimension - inset * 2f
            if (diameter <= 4f) return@forEachIndexed
            val arcColor = when {
                colorRatio >= 0.90f -> colors.limitBad
                colorRatio >= 0.70f -> colors.limitWarn
                else -> colors.limitOk
            }
            val trackColor = if (r <= 0f && colorRatio >= 0.90f) {
                colors.limitBad.copy(alpha = 0.35f)
            } else {
                colors.ringTrack
            }
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(diameter, diameter),
                style = Stroke(width = sw),
            )
            if (r > 0f) {
                drawArc(
                    color = arcColor,
                    startAngle = -90f,
                    sweepAngle = 360f * r,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(diameter, diameter),
                    style = Stroke(width = sw, cap = StrokeCap.Round),
                )
            }
        }
    }
}

/** 上下文占用四档色饼图（<50% 绿，<80% 蓝，<95% 橙，≥95% 红）。 */
@Composable
fun ContextPie(
    fraction: Float,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
) {
    val colors = Palette.colors
    val clamped = fraction.coerceIn(0f, 1f)
    val fill = when {
        clamped >= 0.95f -> colors.usageRed
        clamped >= 0.80f -> colors.usageOrange
        clamped >= 0.50f -> colors.usageBlue
        else -> colors.usageGreen
    }
    Canvas(modifier = modifier.size(size)) {
        drawCircle(color = fill.copy(alpha = 0.20f))
        if (clamped > 0f) {
            drawArc(
                color = fill,
                startAngle = -90f,
                sweepAngle = 360f * clamped,
                useCenter = true,
            )
        }
    }
}

/** Kettu 按钮变体：主操作蓝浅底蓝字、墨色实心、危险红底红字、次级浅灰底、透明。 */
enum class KettuButtonStyle { Primary, InkFill, Danger, Subtle, Ghost }

@Composable
fun KettuButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: KettuButtonStyle = KettuButtonStyle.Primary,
    icon: KettuIcon? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
    loading: Boolean = false,
) {
    val colors = Palette.colors
    val bg = when (style) {
        KettuButtonStyle.Primary -> colors.primaryBg
        KettuButtonStyle.InkFill -> colors.inkFill
        KettuButtonStyle.Danger -> colors.dangerTint
        KettuButtonStyle.Subtle -> colors.subtle
        KettuButtonStyle.Ghost -> Color.Transparent
    }
    val fg = when (style) {
        KettuButtonStyle.Primary -> colors.primaryInk
        KettuButtonStyle.InkFill -> colors.onFill
        KettuButtonStyle.Danger -> colors.dangerStrong
        KettuButtonStyle.Subtle -> colors.ink
        KettuButtonStyle.Ghost -> colors.ink2
    }
    val border = when (style) {
        KettuButtonStyle.Danger -> BorderStroke(0.5.dp, colors.dangerBorder)
        else -> null
    }
    val shape = RoundedCornerShape(if (compact) 8.dp else 12.dp)
    val interactive = enabled && !loading
    val effectiveAlpha = if (enabled) 1f else 0.45f

    Surface(
        modifier = modifier
            .heightIn(min = if (compact) 32.dp else 44.dp)
            .clip(shape)
            .clickable(enabled = interactive, onClick = onClick),
        shape = shape,
        color = bg.copy(alpha = bg.alpha * effectiveAlpha),
        border = border,
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 11.dp else 16.dp,
                vertical = if (compact) 6.dp else 10.dp,
            ),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(if (compact) 13.dp else 15.dp),
                    strokeWidth = 2.dp,
                    color = fg.copy(alpha = effectiveAlpha),
                )
                Spacer(Modifier.width(6.dp))
            } else if (icon != null) {
                KettuIconView(
                    icon = icon,
                    size = if (compact) 15.dp else 18.dp,
                    tint = fg.copy(alpha = effectiveAlpha),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = if (compact) KettuType.buttonSmall else KettuType.button,
                color = fg.copy(alpha = effectiveAlpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 柔和灰底滑动分段控件。 */
@Composable
fun <T> KettuSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.subtle)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val itemHorizontalPadding = if (options.size >= 5) 4.dp else 8.dp
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) colors.raised else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(horizontal = itemHorizontalPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = KettuType.buttonSmall.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (isSelected) colors.ink else colors.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 白色分组卡片 + 极细发丝描边。 */
@Composable
fun KettuCard(
    modifier: Modifier = Modifier,
    backgroundColor: Color = Palette.colors.card,
    borderColor: Color = Palette.colors.line,
    cornerRadius: Dp = 14.dp,
    padding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor)
            .border(0.5.dp, borderColor, shape)
            .padding(padding),
        content = content,
    )
}

/** 紧凑型「已用 / 剩余」配额口径切换胶囊，用于用量页、实时配额页与设置页。 */
@Composable
fun UsageLimitViewToggle(
    selected: UsageLimitView,
    isZh: Boolean,
    onSelect: (UsageLimitView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(colors.subtle)
            .border(0.5.dp, colors.line, RoundedCornerShape(999.dp))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val options = listOf(
            UsageLimitView.Used to (if (isZh) "已用" else "Used"),
            UsageLimitView.Left to (if (isZh) "剩余" else "Left"),
        )
        options.forEach { (value, label) ->
            val active = value == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) colors.card else Color.Transparent)
                    .clickable { if (!active) onSelect(value) }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = KettuType.tag.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (active) colors.ink else colors.ink3,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 分组小标题（灰色 13.5sp，可带右侧数量或操作）。 */
@Composable
fun KettuSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    collapsed: Boolean? = null,
    onToggleCollapse: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = Palette.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onToggleCollapse != null && collapsed != null) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleCollapse)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                KettuIconView(
                    icon = if (collapsed) KettuIcon.ChevronRight else KettuIcon.ChevronDown,
                    size = 13.dp,
                    tint = colors.ink3,
                )
                Text(
                    text = if (count != null) "$title  $count" else title,
                    style = KettuType.section,
                    color = colors.ink3,
                )
            }
        } else {
            Text(
                text = if (count != null) "$title  $count" else title,
                style = KettuType.section,
                color = colors.ink3,
                modifier = Modifier.weight(1f),
            )
        }
        trailing?.invoke()
    }
}

/** 小标签胶囊。 */
@Composable
fun KettuTag(
    text: String,
    color: Color = Palette.colors.info,
    background: Color = Palette.colors.infoTint,
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(background)
            .then(if (borderColor != null) Modifier.border(0.5.dp, borderColor, shape) else Modifier)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = KettuType.tag,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 顶部悬浮提示 Toast（支持上滑或轻点快速收起，以及撤销等快捷操作）。 */
data class KettuToast(
    val id: Long = System.nanoTime(),
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

@Composable
fun KettuToastBar(
    toast: KettuToast,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    var upwardDrag by remember(toast.id) { mutableFloatStateOf(0f) }
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta ->
                    if (delta < 0f) upwardDrag += -delta
                },
                onDragStopped = { velocity ->
                    if (upwardDrag > 24f || velocity < -400f) {
                        onDismiss()
                    }
                    upwardDrag = 0f
                },
            )
            .clickable(onClick = onDismiss),
        shape = shape,
        color = colors.toast,
        shadowElevation = 8.dp,
        border = BorderStroke(0.5.dp, colors.toastInk.copy(alpha = 0.14f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = toast.message,
                style = KettuType.buttonSmall,
                color = colors.toastInk,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (toast.actionLabel != null && toast.onAction != null) {
                Text(
                    text = toast.actionLabel,
                    style = KettuType.buttonSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.control,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            toast.onAction.invoke()
                            onDismiss()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/** 打开外部链接前的安全确认弹窗，显示完整地址（SEC-6）。 */
@Composable
fun LinkConfirmationDialog(
    url: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = {
            Text(
                text = KettuStrings.t("Open link?"),
                style = KettuType.navTitle,
                color = colors.ink,
            )
        },
        text = {
            Text(
                text = url,
                style = KettuType.code,
                color = colors.ink2,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(KettuStrings.t("Open"), color = colors.control)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(KettuStrings.t("Cancel"), color = colors.ink2)
            }
        },
    )
}
