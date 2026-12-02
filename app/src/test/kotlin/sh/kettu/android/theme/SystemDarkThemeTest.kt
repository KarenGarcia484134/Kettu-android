package sh.kettu.android.theme

import android.content.res.Configuration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SystemDarkThemeTest {

    @Test
    fun `extracts explicit dark and light night masks`() {
        assertEquals(true, isConfigurationNightMode(Configuration.UI_MODE_NIGHT_YES))
        assertEquals(false, isConfigurationNightMode(Configuration.UI_MODE_NIGHT_NO))
        assertNull(isConfigurationNightMode(Configuration.UI_MODE_NIGHT_UNDEFINED))
    }

    @Test
    fun `background toggle updates theme even when activity config stays stale across resume and focus`() {
        val tracker = SystemDarkThemeTracker(
            initialActivityUiMode = Configuration.UI_MODE_NIGHT_NO,
            initialApplicationUiMode = Configuration.UI_MODE_NIGHT_NO,
        )
        assertFalse(tracker.isDark)

        // OS switches to dark mode while activity is stopped; only application config updates.
        assertTrue(tracker.onApplicationConfig(Configuration.UI_MODE_NIGHT_YES))
        // Subsequent onStart/onResume/onWindowFocusChanged with stale activity config keeps dark.
        assertTrue(
            tracker.reconcile(
                activityUiMode = Configuration.UI_MODE_NIGHT_NO,
                applicationUiMode = Configuration.UI_MODE_NIGHT_YES,
            ),
        )
        // Switching back to light while in background flips back to light.
        assertFalse(
            tracker.reconcile(
                activityUiMode = Configuration.UI_MODE_NIGHT_NO,
                applicationUiMode = Configuration.UI_MODE_NIGHT_NO,
            ),
        )
    }

    @Test
    fun `activity window dark mode is not overwritten by light application config on focus`() {
        val tracker = SystemDarkThemeTracker(
            initialActivityUiMode = Configuration.UI_MODE_NIGHT_NO,
            initialApplicationUiMode = Configuration.UI_MODE_NIGHT_NO,
        )
        // Display/window switches to dark while process-level application config stays light.
        assertTrue(tracker.onActivityConfig(Configuration.UI_MODE_NIGHT_YES))
        assertTrue(
            tracker.reconcile(
                activityUiMode = Configuration.UI_MODE_NIGHT_YES,
                applicationUiMode = Configuration.UI_MODE_NIGHT_NO,
            ),
        )
        // Repeated application callback with unchanged light value must not clobber window theme.
        assertTrue(tracker.onApplicationConfig(Configuration.UI_MODE_NIGHT_NO))
    }

    @Test
    fun `reconcile prefers activity transition over application when both change`() {
        val tracker = SystemDarkThemeTracker(
            initialActivityUiMode = Configuration.UI_MODE_NIGHT_NO,
            initialApplicationUiMode = Configuration.UI_MODE_NIGHT_YES,
        )
        assertFalse(tracker.isDark)
        assertTrue(
            tracker.reconcile(
                activityUiMode = Configuration.UI_MODE_NIGHT_YES,
                applicationUiMode = Configuration.UI_MODE_NIGHT_NO,
            ),
        )
    }
}
