package sh.kettu.android.ui.terminal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.terminal.TerminalEmulator

/**
 * Android 终端视图网格度量、矢量框线/块元素识别与快捷键修饰键编码单元测试。
 */
class TerminalUiHelpersTest {

    @Test
    fun `calculateGridSize computes exact cols and rows and clamps extreme viewports`() {
        // 典型手机竖屏（1080x1600px，内边距 24/18px，单字 22x48px -> 46x32）
        val phone = TerminalGridMetrics.calculateGridSize(
            widthPx = 1080f,
            heightPx = 1600f,
            padHorizontalPx = 24f,
            padVerticalPx = 18f,
            cellWidthPx = 22f,
            cellHeightPx = 48f,
        )
        assertEquals(TerminalGridSize(cols = 46, rows = 32), phone)

        // 极窄分屏与键盘压低高度时，安全钳制到下限（20x6）
        val tiny = TerminalGridMetrics.calculateGridSize(
            widthPx = 200f,
            heightPx = 120f,
            padHorizontalPx = 16f,
            padVerticalPx = 12f,
            cellWidthPx = 22f,
            cellHeightPx = 48f,
        )
        assertEquals(TerminalGridSize(cols = TerminalEmulator.MIN_COLS, rows = TerminalEmulator.MIN_ROWS), tiny)

        // 非法或未布局完成尺寸时回退默认 80x24
        val zero = TerminalGridMetrics.calculateGridSize(
            widthPx = 0f,
            heightPx = 0f,
            padHorizontalPx = 16f,
            padVerticalPx = 12f,
            cellWidthPx = 22f,
            cellHeightPx = 48f,
        )
        assertEquals(
            TerminalGridSize(cols = TerminalEmulator.DEFAULT_COLS, rows = TerminalEmulator.DEFAULT_ROWS),
            zero,
        )
    }

    @Test
    fun `isVectorBoxOrBlock covers Claude Code box drawing and all block elements`() {
        val vectorSamples = listOf(
            '─', '│', '╭', '╮', '╰', '╯', '┌', '┐', '└', '┘', '├', '┤', '┬', '┴', '┼',
            '═', '║', '╔', '╗', '╚', '╝', '━', '┃',
            '█', '▀', '▄', '▌', '▐', '▛', '▜', '▘', '▝', '░', '▒', '▓',
        )
        for (ch in vectorSamples) {
            assertTrue(
                TerminalGridMetrics.isVectorBoxOrBlock(ch.code),
                "应由矢量渲染器绘制框线或块元素: $ch (U+${ch.code.toString(16)})",
            )
        }

        // 所有 U+2580..U+259F 块元素应全部覆盖
        for (cp in 0x2580..0x259F) {
            assertTrue(TerminalGridMetrics.isVectorBoxOrBlock(cp))
        }

        // 普通 ASCII、CJK 汉字与非框线符号走文本字体路径
        val textSamples = listOf('A', '0', '中', '❯', '✻', '⏺')
        for (ch in textSamples) {
            assertFalse(TerminalGridMetrics.isVectorBoxOrBlock(ch.code))
        }
    }

    @Test
    fun `applyStickyModifiers encodes Ctrl Alt and Ctrl+Space control bytes`() {
        assertEquals("abc", applyStickyModifiers("abc", ctrl = false, alt = false))
        assertEquals("\u0003", applyStickyModifiers("c", ctrl = true, alt = false))
        assertEquals("\u0004", applyStickyModifiers("D", ctrl = true, alt = false))
        assertEquals("\u001B", applyStickyModifiers("[", ctrl = true, alt = false))
        assertEquals("\u0000", applyStickyModifiers(" ", ctrl = true, alt = false))
        assertEquals("\u007F", applyStickyModifiers("?", ctrl = true, alt = false))
        assertEquals("\u001Bx", applyStickyModifiers("x", ctrl = false, alt = true))
        assertEquals("\u001B\u0003", applyStickyModifiers("c", ctrl = true, alt = true))
    }
}
