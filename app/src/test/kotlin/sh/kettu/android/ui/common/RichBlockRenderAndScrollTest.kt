package sh.kettu.android.ui.common

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit tests for nested touch drag classification (vertical thread scrolling vs. horizontal
 * scrolling on wide maths/diagram blocks) and off-screen renderer cache / geometry utilities.
 */
class RichBlockRenderAndScrollTest {

    @Test
    fun `touch drag below slop stays undecided`() {
        assertEquals(
            NestedDragDecision.UNDECIDED,
            classifyNestedTouchDrag(dxPx = 4f, dyPx = 5f, touchSlopPx = 8f, canScrollHorizontally = true),
        )
        assertEquals(
            NestedDragDecision.UNDECIDED,
            classifyNestedTouchDrag(dxPx = -7.5f, dyPx = 2f, touchSlopPx = 8f, canScrollHorizontally = false),
        )
    }

    @Test
    fun `vertical drags always pass to enclosing session thread`() {
        assertEquals(
            NestedDragDecision.PASS_TO_PARENT_VERTICAL,
            classifyNestedTouchDrag(dxPx = 2f, dyPx = 24f, touchSlopPx = 8f, canScrollHorizontally = true),
        )
        assertEquals(
            NestedDragDecision.PASS_TO_PARENT_VERTICAL,
            classifyNestedTouchDrag(dxPx = -10f, dyPx = -18f, touchSlopPx = 8f, canScrollHorizontally = true),
        )
        // Slightly diagonal drags still favor parent vertical scrolling unless horizontal dominates.
        assertEquals(
            NestedDragDecision.PASS_TO_PARENT_VERTICAL,
            classifyNestedTouchDrag(dxPx = 15f, dyPx = 14f, touchSlopPx = 8f, canScrollHorizontally = true),
        )
    }

    @Test
    fun `horizontal drags are consumed only when block can scroll horizontally`() {
        assertEquals(
            NestedDragDecision.CONSUME_HORIZONTAL,
            classifyNestedTouchDrag(dxPx = 30f, dyPx = 6f, touchSlopPx = 8f, canScrollHorizontally = true),
        )
        assertEquals(
            NestedDragDecision.CONSUME_HORIZONTAL,
            classifyNestedTouchDrag(dxPx = -24f, dyPx = 10f, touchSlopPx = 8f, canScrollHorizontally = true),
        )
        assertEquals(
            NestedDragDecision.PASS_TO_PARENT_VERTICAL,
            classifyNestedTouchDrag(dxPx = 30f, dyPx = 4f, touchSlopPx = 8f, canScrollHorizontally = false),
        )
    }

    @Test
    fun `computeRenderBitmapGeometry scales crisply and clamps large diagrams`() {
        assertNull(computeRenderBitmapGeometry(0f, 20f, 3f))
        assertNull(computeRenderBitmapGeometry(20f, -1f, 3f))
        assertNull(computeRenderBitmapGeometry(Float.NaN, 20f, 3f))

        val small = computeRenderBitmapGeometry(cssWidth = 80f, cssHeight = 24f, pixelRatio = 3f)
        assertNotNull(small)
        assertEquals(80f, small!!.widthDp)
        assertEquals(24f, small.heightDp)
        assertEquals(240, small.bitmapWidthPx)
        assertEquals(72, small.bitmapHeightPx)
        assertEquals(1f, small.canvasScale)

        val wideStrip = computeRenderBitmapGeometry(cssWidth = 3600f, cssHeight = 200f, pixelRatio = 3f)
        assertNotNull(wideStrip)
        assertEquals(3600f, wideStrip!!.widthDp)
        assertEquals(MAX_RENDER_BITMAP_SIDE_PX, wideStrip.bitmapWidthPx)
        assertTrue(wideStrip.bitmapHeightPx <= MAX_RENDER_BITMAP_SIDE_PX)
        assertTrue(wideStrip.bitmapWidthPx.toLong() * wideStrip.bitmapHeightPx.toLong() <= MAX_RENDER_BITMAP_PIXELS)
        assertTrue(wideStrip.canvasScale < 1f)

        val hugeArea = computeRenderBitmapGeometry(cssWidth = 1800f, cssHeight = 1200f, pixelRatio = 3f)
        assertNotNull(hugeArea)
        assertTrue(hugeArea!!.bitmapWidthPx <= MAX_RENDER_BITMAP_SIDE_PX)
        assertTrue(hugeArea.bitmapHeightPx <= MAX_RENDER_BITMAP_SIDE_PX)
        assertTrue(hugeArea.bitmapWidthPx.toLong() * hugeArea.bitmapHeightPx.toLong() <= MAX_RENDER_BITMAP_PIXELS)
        assertTrue(hugeArea.canvasScale < 1f)

        // Diagrams exceeding 4096dp preserve aspect ratio when clamped; math clamps per-axis.
        val oversizedDiagram = computeRenderBitmapGeometry(cssWidth = 8192f, cssHeight = 2048f, pixelRatio = 2f, isMath = false)
        assertNotNull(oversizedDiagram)
        assertEquals(4096f, oversizedDiagram!!.widthDp)
        assertEquals(1024f, oversizedDiagram.heightDp)

        val oversizedMath = computeRenderBitmapGeometry(cssWidth = 6000f, cssHeight = 200f, pixelRatio = 2f, isMath = true)
        assertNotNull(oversizedMath)
        assertEquals(4096f, oversizedMath!!.widthDp)
        assertEquals(200f, oversizedMath.heightDp)
    }

    @Test
    fun `computeOffscreenViewportPx grows for wide diagrams and shrinks oversized canvases`() {
        val grow = computeOffscreenViewportPx(
            currentWidthPx = 1600,
            currentHeightPx = 1600,
            requiredWidthPx = 3200,
            requiredHeightPx = 900,
            pixelRatio = 2f,
        )
        assertTrue(grow.needsResize)
        assertEquals(3200, grow.widthPx)
        assertEquals(1600, grow.heightPx)

        val steady = computeOffscreenViewportPx(
            currentWidthPx = 2000,
            currentHeightPx = 1600,
            requiredWidthPx = 1800,
            requiredHeightPx = 1000,
            pixelRatio = 2f,
        )
        assertFalse(steady.needsResize)
        assertEquals(2000, steady.widthPx)

        val shrink = computeOffscreenViewportPx(
            currentWidthPx = 6400,
            currentHeightPx = 1600,
            requiredWidthPx = 1200,
            requiredHeightPx = 1200,
            pixelRatio = 2f,
        )
        assertTrue(shrink.needsResize)
        assertEquals(1600, shrink.widthPx)
        assertEquals(1600, shrink.heightPx)
    }

    @Test
    fun `lru cache evicts least recently used keys deterministically`() {
        val cache = RichRenderLruCache<String, Int>(maxEntries = 2)
        assertEquals(emptyList<String>(), cache.put("a", 1))
        assertEquals(emptyList<String>(), cache.put("b", 2))
        // Touch "a" so "b" becomes least recently used.
        assertEquals(1, cache.get("a"))
        val evicted = cache.put("c", 3)
        assertEquals(listOf("b"), evicted)
        assertTrue(cache.contains("a"))
        assertFalse(cache.contains("b"))
        assertTrue(cache.contains("c"))
        assertEquals(2, cache.size)
    }

    @Test
    fun `js string literal escaping handles backslashes quotes and newlines safely`() {
        val raw = "\\frac{a}{b}\n\"quoted\" \u2028\t"
        val escaped = toJsStringLiteral(raw)
        assertEquals("\"\\\\frac{a}{b}\\n\\\"quoted\\\" \\u2028\\t\"", escaped)
    }

    @Test
    fun `theme colors and diagram variables produce valid hex values`() {
        assertEquals("#000000", colorToRgbHex(Color.Black, dark = false))
        assertEquals("#FFFFFF", colorToRgbHex(Color.White, dark = true))
        val lightVars = diagramThemeVariables(dark = false)
        val darkVars = diagramThemeVariables(dark = true)
        assertTrue(lightVars["background"] != darkVars["background"])
        assertEquals("#EEF4FE", lightVars["primaryColor"])
        assertEquals("#1B2538", darkVars["primaryColor"])
        assertTrue(lightVars["primaryTextColor"]?.startsWith("#") == true)
        assertTrue(darkVars["primaryTextColor"]?.startsWith("#") == true)
    }

    @Test
    fun `svgNeedsLightPaper detects dark-ink artwork without opaque background`() {
        val darkStrokes = """<svg viewBox="0 0 100 100"><path d="M0 0 L100 100" stroke="#111111" fill="none"/></svg>"""
        val withBgRect = """<svg viewBox="0 0 100 100"><rect width="100%" height="100%" fill="#18181B"/><path stroke="#111" d="M0 0"/></svg>"""
        val currentColor = """<svg viewBox="0 0 24 24"><path stroke="currentColor" d="M0 0"/></svg>"""
        val implicitBlack = """<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="8"/></svg>"""
        assertTrue(svgNeedsLightPaper(darkStrokes))
        assertFalse(svgNeedsLightPaper(withBgRect))
        assertFalse(svgNeedsLightPaper(currentColor))
        assertTrue(svgNeedsLightPaper(implicitBlack))
    }
}
