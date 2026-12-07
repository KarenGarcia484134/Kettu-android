package sh.kettu.android.ui.common

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Unit tests for shared bottom-sheet top safe-clearance calculation. */
class LockAwareWindowsTest {

    @Test
    fun `enforces minimum floor plus breathing room when top inset is small or zero`() {
        assertEquals(48f, computeSheetTopClearanceDp(0f), 1e-4f)
        assertEquals(48f, computeSheetTopClearanceDp(-8f), 1e-4f)
        assertEquals(48f, computeSheetTopClearanceDp(24f), 1e-4f)
    }

    @Test
    fun `adds 24dp breathing room above tall status bar and camera cutout insets`() {
        assertEquals(56f, computeSheetTopClearanceDp(32f), 1e-4f)
        assertEquals(72f, computeSheetTopClearanceDp(48f), 1e-4f)
        assertEquals(80.5f, computeSheetTopClearanceDp(56.5f), 1e-4f)
    }
}
