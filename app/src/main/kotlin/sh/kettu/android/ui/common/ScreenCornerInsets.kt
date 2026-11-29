package sh.kettu.android.ui.common

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 底部物理屏幕圆角安全边距快照（dp）。
 * - [bottomPadding]：配合 `imePadding()` 使用时的剩余底部安全内边距（保证总底距恒为 `max(effectiveBottom, imeBottom)`）；
 * - [bottomRowHorizontalPadding]：紧贴屏幕底边的最末一行内容（如会话状态微信息行）左右安全边距。
 */
data class BottomCornerSafeMetrics(
    val bottomPadding: Dp,
    val bottomRowHorizontalPadding: Dp,
    val imeVisible: Boolean,
)

/**
 * 纯数学计算物理屏幕底部圆角安全避让值（便于 JVM 单元测试验证）：
 * - 当系统导航栏高度足够覆盖圆角区（如三键导航或显示手势条）时，直接沿用 [navBottomDp] 不叠加多余留白；
 * - 当用户隐藏底部手势条（[navBottomDp] == 0）且设备有大物理圆角时，按圆角几何切角量自动补足底部与左右安全边距；
 * - 软键盘弹出或收起的逐帧动画中，剩余底距按 `(effectiveBottom - imeBottomDp).coerceAtLeast(0f)` 连续递减，
 *   确保 `imePadding() + bottomPadding` 始终平滑等于 `max(effectiveBottom, imeBottomDp)`，零瞬移跳动。
 */
internal fun computeBottomCornerSafeInsets(
    navBottomDp: Float,
    imeBottomDp: Float,
    bottomCornerRadiusDp: Float,
    minBottomWhenNoNavBarDp: Float = 14f,
    baseHorizontalDp: Float = 18f,
): BottomCornerSafeMetrics {
    val radius = bottomCornerRadiusDp.coerceAtLeast(0f)
    // 大圆角手机（典型 36~52dp）在隐藏手势条时，抬高约 0.36R（至少 minBottomWhenNoNavBarDp，至多 24dp）
    val cornerBottomPad = if (radius > 0f) {
        (radius * 0.36f).coerceIn(minBottomWhenNoNavBarDp, 24f)
    } else {
        minBottomWhenNoNavBarDp
    }
    val effectiveBottom = max(navBottomDp, cornerBottomPad)
    val ime = imeBottomDp.coerceAtLeast(0f)
    val residualBottom = (effectiveBottom - ime).coerceAtLeast(0f)
    val totalLift = max(effectiveBottom, ime)

    // 计算当前容器底边距屏底 y = totalLift + 6dp 处物理圆角向内切进的水平宽度 x_cut = R - sqrt(R^2 - (R - y)^2)
    val horizontalCut = if (radius > 0f) {
        val yFromBottom = totalLift + 6f
        if (yFromBottom < radius) {
            val dy = radius - yFromBottom
            val cut = radius - sqrt((radius * radius - dy * dy).coerceAtLeast(0f))
            ceil(cut + 8f)
        } else {
            0f
        }
    } else {
        0f
    }
    val effectiveHorizontal = max(baseHorizontalDp, horizontalCut)

    return BottomCornerSafeMetrics(
        bottomPadding = residualBottom.dp,
        bottomRowHorizontalPadding = effectiveHorizontal.dp,
        imeVisible = ime > 0.5f,
    )
}

private fun readBottomCornerRadiusPx(view: View): Int {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0
    val insets = view.rootWindowInsets ?: return 0
    val left = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0
    val right = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0
    return max(left, right)
}

/**
 * 读取当前设备底部物理圆角半径（Android 12+ 原生 API，低版本安全回退为 0dp）。
 * 通过附着与布局变更监听实时刷新，避免冷启动首帧 `rootWindowInsets == null` 永久缓存 0 或旋转/折叠屏切换后过期。
 */
@Composable
fun rememberBottomCornerMetrics(
    minBottomWhenNoNavBar: Dp = 14.dp,
    baseHorizontal: Dp = 18.dp,
): BottomCornerSafeMetrics {
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    val imeBottomPx = WindowInsets.ime.getBottom(density)

    var cornerRadiusPx by remember(view) { mutableIntStateOf(readBottomCornerRadiusPx(view)) }
    DisposableEffect(view, configuration) {
        fun refresh() {
            val latest = readBottomCornerRadiusPx(view)
            if (latest != cornerRadiusPx) cornerRadiusPx = latest
        }
        refresh()
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = refresh()
            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refresh() }
        view.addOnAttachStateChangeListener(attachListener)
        view.addOnLayoutChangeListener(layoutListener)
        onDispose {
            view.removeOnAttachStateChangeListener(attachListener)
            view.removeOnLayoutChangeListener(layoutListener)
        }
    }

    return remember(navBottomPx, imeBottomPx, cornerRadiusPx, minBottomWhenNoNavBar, baseHorizontal, density) {
        with(density) {
            computeBottomCornerSafeInsets(
                navBottomDp = navBottomPx.toDp().value,
                imeBottomDp = imeBottomPx.toDp().value,
                bottomCornerRadiusDp = cornerRadiusPx.toDp().value,
                minBottomWhenNoNavBarDp = minBottomWhenNoNavBar.value,
                baseHorizontalDp = baseHorizontal.value,
            )
        }
    }
}

/**
 * 底部安全内边距（不随键盘抬升的场景，如首页悬浮底栏、纯底部按钮条）：
 * 优先尊重系统导航栏，同时在隐藏手势条的大圆角全面屏上自动补足物理圆角安全底距。
 */
fun Modifier.bottomSafeInsetPadding(minBottomWhenNoNavBar: Dp = 14.dp): Modifier = composed {
    val metrics = rememberBottomCornerMetrics(minBottomWhenNoNavBar = minBottomWhenNoNavBar)
    this.padding(bottom = metrics.bottomPadding)
}

/**
 * 带软键盘联动的底部安全内边距（如会话输入托盘 ComposerTray、请求审批区、新建会话、文件夹浏览器）：
 * - 软键盘收起时：自动避让系统导航栏与手机底部物理大圆角；
 * - 软键盘滑出/收起期间：`imePadding()` 与剩余 `bottomPadding` 互补过渡，全程平滑零跳动。
 */
fun Modifier.bottomSafeWithImePadding(minBottomWhenNoNavBar: Dp = 14.dp): Modifier = composed {
    val metrics = rememberBottomCornerMetrics(minBottomWhenNoNavBar = minBottomWhenNoNavBar)
    this
        .imePadding()
        .padding(bottom = metrics.bottomPadding)
}
