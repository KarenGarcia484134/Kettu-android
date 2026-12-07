package sh.kettu.android.ui.common

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 验证全面屏底部物理圆角安全避让计算：
 * 1. 大圆角全面屏隐藏手势条（navBottom = 0）时自动补足底部与左右安全边距；
 * 2. 开启系统导航栏/手势条（navBottom 充足）时不叠加多余空白；
 * 3. 软键盘弹出时额外底部安全距归零，紧贴键盘顶部。
 */
class ScreenCornerInsetsTest {

    @Test
    fun `large rounded corner with hidden nav bar adds bottom and horizontal clearance`() {
        val metrics = computeBottomCornerSafeInsets(
            navBottomDp = 0f,
            imeBottomDp = 0f,
            bottomCornerRadiusDp = 44f,
            minBottomWhenNoNavBarDp = 14f,
            baseHorizontalDp = 18f,
        )
        assertFalse(metrics.imeVisible)
        assertTrue(metrics.bottomPadding >= 15.dp, "大圆角无手势条时底部需留出安全避让高度")
        assertTrue(metrics.bottomRowHorizontalPadding >= 18.dp, "大圆角底行左右边距需避开物理切角")
    }

    @Test
    fun `normal navigation bar keeps system inset without double padding`() {
        val metrics = computeBottomCornerSafeInsets(
            navBottomDp = 24f,
            imeBottomDp = 0f,
            bottomCornerRadiusDp = 44f,
            minBottomWhenNoNavBarDp = 14f,
            baseHorizontalDp = 18f,
        )
        assertEquals(24.dp, metrics.bottomPadding)
    }

    @Test
    fun `open keyboard collapses extra bottom corner padding`() {
        val metrics = computeBottomCornerSafeInsets(
            navBottomDp = 24f,
            imeBottomDp = 310f,
            bottomCornerRadiusDp = 44f,
            minBottomWhenNoNavBarDp = 14f,
            baseHorizontalDp = 18f,
        )
        assertTrue(metrics.imeVisible)
        assertEquals(0.dp, metrics.bottomPadding)
        assertEquals(18.dp, metrics.bottomRowHorizontalPadding)
    }

    @Test
    fun `keyboard slide transition keeps continuous total lift without downward jump`() {
        val closed = computeBottomCornerSafeInsets(
            navBottomDp = 0f,
            imeBottomDp = 0f,
            bottomCornerRadiusDp = 44f,
            minBottomWhenNoNavBarDp = 14f,
            baseHorizontalDp = 18f,
        )
        val effectiveBottom = closed.bottomPadding.value

        // 模拟键盘从 1dp 滑到 40dp 的逐帧动画：imeBottom + bottomPadding 恒等于 max(effectiveBottom, imeBottom)
        for (ime in listOf(1f, 4f, 8f, 12f, 15.84f, 20f, 40f)) {
            val frame = computeBottomCornerSafeInsets(
                navBottomDp = 0f,
                imeBottomDp = ime,
                bottomCornerRadiusDp = 44f,
                minBottomWhenNoNavBarDp = 14f,
                baseHorizontalDp = 18f,
            )
            val totalLift = ime + frame.bottomPadding.value
            val expectedLift = kotlin.math.max(effectiveBottom, ime)
            assertEquals(expectedLift, totalLift, 0.01f, "键盘高度 ${ime}dp 时总底距应平滑等于 $expectedLift")
        }
    }

    @Test
    fun `layout-phase corner floor union equals full geometric bottom lift`() {
        for (radius in listOf(0f, 24f, 44f, 60f)) {
            val floor = computeCornerBottomFloorDp(bottomCornerRadiusDp = radius, minBottomWhenNoNavBarDp = 14f)
            for (nav in listOf(0f, 16f, 24f)) {
                for (ime in listOf(0f, 8f, 20f, 300f)) {
                    val expected = computeBottomCornerSafeInsets(
                        navBottomDp = nav,
                        imeBottomDp = ime,
                        bottomCornerRadiusDp = radius,
                        minBottomWhenNoNavBarDp = 14f,
                    )
                    val unionLift = maxOf(ime, nav, floor)
                    assertEquals(ime + expected.bottomPadding.value, unionLift, 0.01f)
                }
            }
        }
    }

    @Test
    fun `residual bottom safe insets under outer imePadding never double-subtract IME during close animation`() {
        val density = Density(density = 3f)
        val floorDp = computeCornerBottomFloorDp(bottomCornerRadiusDp = 44f, minBottomWhenNoNavBarDp = 14f).dp

        for (navDp in listOf(0.dp, 16.dp, 24.dp)) {
            val navInsets = WindowInsets(bottom = navDp)
            val residualSpec = buildResidualBottomSafeInsets(
                navBottom = navInsets,
                cornerFloorDp = floorDp,
            )
            val floorPx = with(density) { floorDp.roundToPx() }
            val navPx = with(density) { navDp.roundToPx() }
            val effectiveBottomPx = maxOf(navPx, floorPx)

            // 模拟软键盘收起最后 40dp 的逐帧动画：外层 imePadding 已消费 imeInsets，
            // Compose 的 windowInsetsPadding 自动执行 residualSpec.exclude(consumedIme)
            for (imeDp in listOf(0.dp, 4.dp, 8.dp, 12.dp, 16.dp, 20.dp, 24.dp, 40.dp, 300.dp)) {
                val consumedIme = WindowInsets(bottom = imeDp)
                val outerImePx = consumedIme.getBottom(density)
                val innerResidualPx = residualSpec.exclude(consumedIme).getBottom(density)
                val totalLiftPx = outerImePx + innerResidualPx
                val expectedLiftPx = maxOf(outerImePx, effectiveBottomPx)
                assertEquals(
                    expectedLiftPx,
                    totalLiftPx,
                    "nav=$navDp ime=$imeDp 时总底距应恒等于 max(ime, nav, cornerFloor)，不可出现二次扣减下陷",
                )
            }
        }
    }
}
