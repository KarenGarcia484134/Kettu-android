package sh.kettu.android.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.theme.DarkKettuColors
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LightKettuColors
import sh.kettu.android.theme.tabular

class KettuMaterialsTest {

    @Test
    fun `glass styles resolve distinct calibrated tokens in light and dark modes`() {
        for (colors in listOf(LightKettuColors, DarkKettuColors)) {
            val surface = KettuGlassStyle.Surface.resolveHazeStyle(colors, Color.Unspecified)
            assertEquals(22.dp, surface.blurRadius)
            assertEquals(0.03f, surface.noiseFactor, 0.001f)
            assertEquals(1, surface.tints.size)
            assertTrue(surface.fallbackTint.isSpecified)

            val tray = KettuGlassStyle.Tray.resolveHazeStyle(colors, Color.Unspecified)
            assertEquals(24.dp, tray.blurRadius)
            assertTrue(tray.fallbackTint.isSpecified)

            val bar = KettuGlassStyle.Bar.resolveHazeStyle(colors, Color.Unspecified)
            assertEquals(20.dp, bar.blurRadius)
            assertEquals(0.dp, KettuGlassStyle.Bar.defaultShadowElevation())

            val popover = KettuGlassStyle.Popover.resolveHazeStyle(colors, Color.Unspecified)
            assertEquals(24.dp, popover.blurRadius)
            assertEquals(12.dp, KettuGlassStyle.Popover.defaultShadowElevation())
        }
    }

    @Test
    fun `semantic tint overlays cleanly on top of base glass tint`() {
        val style = KettuGlassStyle.Tray.resolveHazeStyle(
            colors = LightKettuColors,
            tint = LightKettuColors.attTint.copy(alpha = 0.25f),
        )
        assertEquals(2, style.tints.size)
        val fallback = KettuGlassStyle.Tray.resolveFallbackColor(
            colors = LightKettuColors,
            tint = LightKettuColors.attTint.copy(alpha = 0.25f),
        )
        assertNotEquals(
            KettuGlassStyle.Tray.resolveFallbackColor(LightKettuColors, Color.Unspecified),
            fallback,
        )
    }

    @Test
    fun `press indication implements structural equality for Compose node diffing`() {
        val a = KettuPressIndication(LightKettuColors.hover)
        val b = KettuPressIndication(LightKettuColors.hover)
        val c = KettuPressIndication(DarkKettuColors.hover)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
    }

    @Test
    fun `typography tokens disable legacy Android font padding and support tabular numerals`() {
        val allStyles = listOf(
            KettuType.hello,
            KettuType.pageTitle,
            KettuType.navTitle,
            KettuType.rowTitle,
            KettuType.body,
            KettuType.facts,
            KettuType.section,
            KettuType.buttonSmall,
            KettuType.button,
            KettuType.buttonLarge,
            KettuType.pill,
            KettuType.tag,
            KettuType.proseGreeting,
            KettuType.code,
            KettuType.mono,
        )
        for (style in allStyles) {
            assertFalse(
                style.platformStyle?.paragraphStyle?.includeFontPadding ?: true,
                "Expected includeFontPadding = false on $style",
            )
        }
        assertEquals(26.sp, KettuType.hello.fontSize)
        assertEquals((-0.4).sp, KettuType.hello.letterSpacing)
        assertEquals("tnum", KettuType.facts.tabular.fontFeatureSettings)
    }
}
