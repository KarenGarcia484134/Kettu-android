package sh.kettu.android.ui.common

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit tests for full-screen edge-to-edge image viewer dialog properties, zoom/pan clamping,
 * double-tap zoom toggling, pull-to-dismiss thresholds, and page memory eviction windows.
 */
class ImageViewerStateTest {

    @Test
    fun `full screen viewer dialog disables platform default width and decorFitsSystemWindows`() {
        assertFalse(FULL_SCREEN_VIEWER_DIALOG_PROPERTIES.usePlatformDefaultWidth)
        assertFalse(FULL_SCREEN_VIEWER_DIALOG_PROPERTIES.decorFitsSystemWindows)
        assertTrue(FULL_SCREEN_VIEWER_DIALOG_PROPERTIES.dismissOnBackPress)
        assertFalse(FULL_SCREEN_VIEWER_DIALOG_PROPERTIES.dismissOnClickOutside)
    }

    @Test
    fun `clampViewerOffset resets at 1x and clamps pan bounds when zoomed`() {
        val viewport = IntSize(width = 1000, height = 2000)

        assertEquals(Offset.Zero, clampViewerOffset(Offset(200f, -300f), scale = 1f, viewportSize = viewport))

        // At 2x scale, max horizontal pan is 500px and max vertical pan is 1000px.
        assertEquals(
            Offset(500f, -1000f),
            clampViewerOffset(Offset(900f, -1400f), scale = 2f, viewportSize = viewport),
        )
        assertEquals(
            Offset(-250f, 300f),
            clampViewerOffset(Offset(-250f, 300f), scale = 2f, viewportSize = viewport),
        )
    }

    @Test
    fun `toggleViewerZoom zooms in around tap point and resets back to 1x`() {
        val viewport = IntSize(width = 1000, height = 2000)

        val zoomed = toggleViewerZoom(currentScale = 1f, tapOffset = Offset(750f, 500f), viewportSize = viewport)
        assertEquals(2.5f, zoomed.scale)
        assertEquals(-375f, zoomed.offset.x)
        assertEquals(750f, zoomed.offset.y)

        val reset = toggleViewerZoom(currentScale = zoomed.scale, tapOffset = Offset(500f, 1000f), viewportSize = viewport)
        assertEquals(1f, reset.scale)
        assertEquals(Offset.Zero, reset.offset)
    }

    @Test
    fun `shouldDismissViewerDrag triggers only after passing downward threshold`() {
        assertFalse(shouldDismissViewerDrag(dragY = -100f, thresholdPx = 300f))
        assertFalse(shouldDismissViewerDrag(dragY = 299f, thresholdPx = 300f))
        assertTrue(shouldDismissViewerDrag(dragY = 300f, thresholdPx = 300f))
        assertTrue(shouldDismissViewerDrag(dragY = 450f, thresholdPx = 300f))
    }

    @Test
    fun `viewerPagesToKeep retains only nearby pages around current index`() {
        assertEquals(IntRange.EMPTY, viewerPagesToKeep(currentPage = 0, pageCount = 0))
        assertEquals(0..2, viewerPagesToKeep(currentPage = 0, pageCount = 10))
        assertEquals(3..7, viewerPagesToKeep(currentPage = 5, pageCount = 10))
        assertEquals(7..9, viewerPagesToKeep(currentPage = 9, pageCount = 10))
    }
}
