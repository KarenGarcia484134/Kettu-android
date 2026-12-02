package sh.kettu.android.theme

import android.content.res.Configuration

/** Extracts explicit dark/light state from a [Configuration.uiMode] bitmask, or null if undefined. */
internal fun isConfigurationNightMode(uiMode: Int): Boolean? =
    when (uiMode and Configuration.UI_MODE_NIGHT_MASK) {
        Configuration.UI_MODE_NIGHT_YES -> true
        Configuration.UI_MODE_NIGHT_NO -> false
        else -> null
    }

/**
 * Tracks the effective system dark-theme state for an activity that handles `uiMode` in
 * `android:configChanges`.
 *
 * Activity configuration changes take precedence (preserving per-display / per-window night mode),
 * while process-wide Application configuration transitions still update the theme when a stopped
 * activity misses `View.onConfigurationChanged` or keeps a stale `resources.configuration`.
 */
internal class SystemDarkThemeTracker(
    initialActivityUiMode: Int,
    initialApplicationUiMode: Int,
) {
    private var lastActivityNight: Boolean? = isConfigurationNightMode(initialActivityUiMode)
    private var lastApplicationNight: Boolean? = isConfigurationNightMode(initialApplicationUiMode)

    var isDark: Boolean = lastActivityNight ?: lastApplicationNight ?: false
        private set

    fun onActivityConfig(uiMode: Int): Boolean {
        val next = isConfigurationNightMode(uiMode) ?: return isDark
        lastActivityNight = next
        isDark = next
        return isDark
    }

    fun onApplicationConfig(uiMode: Int): Boolean {
        val next = isConfigurationNightMode(uiMode) ?: return isDark
        if (next != lastApplicationNight) {
            lastApplicationNight = next
            isDark = next
        }
        return isDark
    }

    fun reconcile(activityUiMode: Int, applicationUiMode: Int): Boolean {
        val activityNight = isConfigurationNightMode(activityUiMode)
        val appNight = isConfigurationNightMode(applicationUiMode)
        val activityChanged = activityNight != null && activityNight != lastActivityNight
        val appChanged = appNight != null && appNight != lastApplicationNight
        if (activityNight != null) lastActivityNight = activityNight
        if (appNight != null) lastApplicationNight = appNight
        when {
            activityChanged -> isDark = activityNight!!
            appChanged -> isDark = appNight!!
        }
        return isDark
    }
}
