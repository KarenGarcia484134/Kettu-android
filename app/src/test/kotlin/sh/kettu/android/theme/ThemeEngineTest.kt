package sh.kettu.android.theme

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.kit.model.FailedPluginTheme
import sh.kettu.kit.model.FailedThemeEntry
import sh.kettu.kit.model.HostThemes
import sh.kettu.kit.model.InstalledTheme
import sh.kettu.kit.model.InstalledThemePlugin
import sh.kettu.kit.model.KettuColorModePolicy
import sh.kettu.kit.model.KettuColorModePreference
import sh.kettu.kit.model.KettuThemeBackground
import sh.kettu.kit.model.KettuThemeCache
import sh.kettu.kit.model.KettuThemeConstants
import sh.kettu.kit.model.KettuThemeDefinition
import sh.kettu.kit.model.KettuThemeIcons
import sh.kettu.kit.model.KettuThemeMode
import sh.kettu.kit.model.KettuThemeTokenValue
import sh.kettu.kit.model.KettuThemeVariant
import sh.kettu.kit.model.KettuThemeWindowStyle
import sh.kettu.kit.model.ThemeFileError
import sh.kettu.kit.model.ThemeLoadFailure
import java.io.File
import java.nio.file.Path

class ThemeEngineTest {

    private class MemoryPersistence : ThemePersistence {
        private val data = HashMap<String, String>()
        override fun getString(key: String): String? = data[key]
        override fun putString(key: String, value: String?) {
            if (value == null) data.remove(key) else data[key] = value
        }
    }

    private fun sampleNordTheme(): InstalledTheme = InstalledTheme(
        id = "nord",
        theme = KettuThemeDefinition(
            name = "Nord",
            author = "Arctic",
            version = "1.0.0",
            light = KettuThemeVariant(
                colors = mapOf(
                    "bg-app" to "#eceff4",
                    "bg-surface" to "#e5e9f0",
                    "text-primary" to "#2e3440",
                    "attention" to "#5e81ac",
                    "success" to "#a3be8c",
                ),
            ),
            dark = KettuThemeVariant(
                colors = mapOf(
                    "bg-app" to "#2e3440",
                    "bg-surface" to "#3b4252",
                    "text-primary" to "#eceff4",
                    "control-on" to "#88c0d0",
                    "switch-on" to "#81a1c1",
                    "syntax-keyword" to "#81a1c1",
                    "syntax-string" to "#a3be8c",
                    "terminal-background" to "#242933",
                    "terminal-foreground" to "#e5e9f0",
                    "ansi-red" to "#bf616a",
                ),
            ),
        ),
    )

    private fun sampleSingleModeV2Theme(): InstalledTheme = InstalledTheme(
        id = "abyss-dark",
        hasCss = true,
        assets = listOf("assets/bg.png"),
        theme = KettuThemeDefinition(
            format = 2,
            name = "Abyss Dark",
            author = "Deep",
            version = "2.0.0",
            tokens = mapOf(
                "radius" to KettuThemeTokenValue.Number(12.0),
                "radius-card" to KettuThemeTokenValue.Number(22.0),
            ),
            backgrounds = mapOf(
                "window" to KettuThemeBackground(src = "assets/bg.png", opacity = 0.5),
                "thread" to KettuThemeBackground(src = "assets/bg.mp4"),
            ),
            window = KettuThemeWindowStyle(material = "vibrancy", opacity = 0.85),
            icons = KettuThemeIcons(files = mapOf("kt" to "assets/icons/kt.svg")),
            dark = KettuThemeVariant(
                colors = mapOf(
                    "bg-app" to "#0b1020",
                    "bg-surface" to "#141b33",
                    "text-primary" to "#e6edff",
                ),
            ),
        ),
    )

    @Test
    fun builtinThemePreservesDefaultKettuLightAndDarkPalette() {
        val store = ThemeStore(MemoryPersistence())
        assertTrue(store.state.value.isDefaultTheme)
        assertEquals("Kettu", store.state.value.activeThemeName)
        assertEquals(LightKettuColors, store.state.value.resolveColors(isDark = false))
        assertEquals(DarkKettuColors, store.state.value.resolveColors(isDark = true))
        // Built-in switches stay exact Kettu blue.
        assertEquals(Color(0xFF3C85E9), store.state.value.resolveColors(isDark = false).switchOn)
        assertEquals(Color(0xFF4D8DFF), store.state.value.resolveColors(isDark = true).switchOn)
    }

    @Test
    fun selectingInstalledThemeAppliesColorsSyntaxTerminalRadiiAndResets() {
        val persistence = MemoryPersistence()
        val store = ThemeStore(persistence)
        val nord = sampleNordTheme()

        store.applyHostThemesSnapshot(HostThemes(installed = listOf(nord)), hostId = "h1", hostName = "Workstation")
        store.select("nord")

        assertFalse(store.state.value.isDefaultTheme)
        assertEquals("Nord", store.state.value.activeThemeName)
        assertEquals("Workstation", store.state.value.sourceHostName)

        val light = store.state.value.resolveColors(isDark = false)
        assertEquals(Color(0xFFECEFF4), light.app)
        assertEquals(Color(0xFFE5E9F0), light.card)
        assertEquals(Color(0xFF2E3440), light.ink)
        // Fallback chain: switch-on -> control-on -> attention.
        assertEquals(Color(0xFF5E81AC), light.control)
        assertEquals(Color(0xFF5E81AC), light.switchOn)
        // Brand fox color stays invariant.
        assertEquals(LightKettuColors.fox, light.fox)

        val dark = store.state.value.resolveColors(isDark = true)
        assertEquals(Color(0xFF2E3440), dark.app)
        assertEquals(Color(0xFF3B4252), dark.card)
        assertEquals(Color(0xFF88C0D0), dark.control)
        assertEquals(Color(0xFF81A1C1), dark.switchOn)
        // Syntax and terminal ANSI overrides apply, while unmapped tokens keep built-in defaults.
        assertEquals(Color(0xFF81A1C1), dark.syntaxKeyword)
        assertEquals(Color(0xFFA3BE8C), dark.syntaxString)
        assertEquals(DarkKettuColors.syntaxComment, dark.syntaxComment)
        assertTrue(dark.hasCustomTerminalColors)
        assertEquals(Color(0xFF242933), dark.terminalBg)
        assertEquals(Color(0xFFE5E9F0), dark.terminalFg)
        assertEquals(Color(0xFFBF616A), dark.terminalAnsi[1])
        assertEquals(DarkKettuColors.terminalAnsi[0], dark.terminalAnsi[0])
        assertEquals(DarkKettuColors.fox, dark.fox)

        // Fresh ThemeStore instance reloads persisted theme selection & cache across restart.
        val restored = ThemeStore(persistence)
        assertEquals("nord", restored.state.value.selectedId)
        assertEquals("Nord", restored.state.value.activeThemeName)
        assertEquals(Color(0xFF2E3440), restored.state.value.resolveColors(isDark = true).app)

        // Reset restores built-in Kettu immediately.
        restored.resetToDefault()
        assertEquals(KettuThemeConstants.BUILTIN_ID, restored.state.value.selectedId)
        assertNull(restored.state.value.activeInstalledTheme)
        assertEquals(DarkKettuColors, restored.state.value.resolveColors(isDark = true))
    }

    @Test
    fun singleModeThemePinsColorModeAppliesRadiiAndIgnoresDesktopOnlyParts() {
        val store = ThemeStore(MemoryPersistence())
        val abyss = sampleSingleModeV2Theme()
        store.applyHostThemesSnapshot(HostThemes(installed = listOf(abyss)), hostId = "h1", hostName = "Mac")
        store.select("abyss-dark")

        assertEquals(KettuThemeMode.DARK, store.state.value.pinnedMode)
        val policy = KettuColorModePolicy(
            userPreference = KettuColorModePreference.LIGHT,
            pinnedMode = store.state.value.pinnedMode,
        )
        assertTrue(policy.isPinned)
        assertTrue(policy.isDark(systemIsDark = false))

        // Radii come from theme tokens while desktop-only window/icons/video/css are ignored cleanly.
        val radii = store.state.value.resolveRadii(isDark = true)
        assertTrue(radii.hasCustomRadius)
        assertEquals(22.0, radii.card, 1e-6)
        assertEquals(20.0, radii.control, 1e-6)
        val colors = store.state.value.resolveColors(isDark = true)
        assertEquals(Color(0xFF0B1020), colors.app)
        assertEquals(DarkKettuColors.fox, colors.fox)

        // Switching back to built-in releases single-mode pin so user's Light mode restores.
        store.resetToDefault()
        assertNull(store.state.value.pinnedMode)
        val restoredPolicy = KettuColorModePolicy(
            userPreference = KettuColorModePreference.LIGHT,
            pinnedMode = store.state.value.pinnedMode,
        )
        assertFalse(restoredPolicy.isPinned)
        assertFalse(restoredPolicy.isDark(systemIsDark = true))
    }

    @Test
    fun diskCachePersistsOfflineThemeAndAssetsAndRecoversOnCorruption(@TempDir tempDir: Path) {
        val persistence = MemoryPersistence()
        val cache = KettuThemeCache(tempDir.toFile())
        val store = ThemeStore(persistence, cache)
        val abyss = sampleSingleModeV2Theme()

        store.applyHostThemesSnapshot(HostThemes(installed = listOf(abyss)), hostId = "h1", hostName = "Desktop")
        store.select("abyss-dark")
        cache.saveAsset(
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            "abyss-dark",
            "assets/bg.png",
        )

        // Simulate cold launch offline before any host connects.
        val offlineStore = ThemeStore(MemoryPersistence(), KettuThemeCache(tempDir.toFile()))
        assertEquals("abyss-dark", offlineStore.state.value.selectedId)
        assertEquals("Abyss Dark", offlineStore.state.value.activeThemeName)
        assertEquals("Desktop", offlineStore.state.value.sourceHostName)
        assertEquals(KettuThemeMode.DARK, offlineStore.state.value.pinnedMode)
        assertTrue(offlineStore.state.value.cachedAssets.containsKey("assets/bg.png"))
        assertEquals(Color(0xFF0B1020), offlineStore.state.value.resolveColors(isDark = true).app)
        assertNull(offlineStore.state.value.brokenActiveTheme)

        // Simulate broken active theme reported by host's failed list -> falls back cleanly to built-in Kettu.
        offlineStore.applyHostThemesSnapshot(
            HostThemes(
                installed = emptyList(),
                failed = listOf(
                    FailedThemeEntry(
                        id = "abyss-dark",
                        failure = ThemeLoadFailure(
                            code = "invalid",
                            error = ThemeFileError(code = "missing-asset", asset = "assets/bg.png"),
                        ),
                    ),
                ),
            ),
            hostId = "h1",
            hostName = "Desktop",
        )
        assertTrue(offlineStore.state.value.isDefaultTheme)
        assertNull(offlineStore.state.value.activeInstalledTheme)
        assertNotNull(offlineStore.state.value.brokenActiveTheme)
        assertEquals("abyss-dark", offlineStore.state.value.brokenActiveTheme?.id)
        assertEquals(DarkKettuColors, offlineStore.state.value.resolveColors(isDark = true))

        // Reset clears the broken theme notice and restores built-in selection.
        offlineStore.resetToDefault()
        assertEquals(KettuThemeConstants.BUILTIN_ID, offlineStore.state.value.selectedId)
        assertNull(offlineStore.state.value.brokenActiveTheme)

        // Corrupt cached snapshot on disk -> cold launch falls back to Kettu with broken notice.
        val store2 = ThemeStore(MemoryPersistence(), KettuThemeCache(tempDir.toFile()))
        store2.applyHostThemesSnapshot(HostThemes(installed = listOf(abyss)), hostId = "h1", hostName = "Desktop")
        store2.select("abyss-dark")
        File(tempDir.toFile(), "packages/abyss-dark/installed-theme.json").writeText("not-valid-json", Charsets.UTF_8)
        // Clear host-themes.json so cold launch relies on snapshot only.
        File(tempDir.toFile(), "host-themes.json").delete()

        val corruptedLaunch = ThemeStore(MemoryPersistence(), KettuThemeCache(tempDir.toFile()))
        assertNotNull(corruptedLaunch.state.value.brokenActiveTheme)
        assertEquals(LightKettuColors, corruptedLaunch.state.value.resolveColors(isDark = false))
    }

    @Test
    fun failedPluginThemeNoticeSurfacesWhenSelectedPluginThemeFails() {
        val store = ThemeStore(MemoryPersistence())
        val pluginTheme = sampleNordTheme().copy(id = "plugin:acme:nord")
        store.applyHostThemesSnapshot(HostThemes(installed = listOf(pluginTheme)), hostId = "h1", hostName = "Mac")
        store.select("plugin:acme:nord")

        store.applyHostThemesSnapshot(
            HostThemes(
                installed = emptyList(),
                failedPlugins = listOf(
                    FailedPluginTheme(
                        id = "plugin:acme:nord",
                        plugin = InstalledThemePlugin(id = "acme", title = "Acme"),
                        failure = ThemeLoadFailure(
                            code = "invalid",
                            error = ThemeFileError(code = "not-json"),
                        ),
                    ),
                ),
            ),
            hostId = "h1",
            hostName = "Mac",
        )
        assertTrue(store.state.value.isDefaultTheme)
        assertNull(store.state.value.activeInstalledTheme)
        assertNotNull(store.state.value.brokenActiveTheme)
    }

    @Test
    fun removingSelectedThemeFromHostFallsBackToBuiltinKettu() {
        val store = ThemeStore(MemoryPersistence())
        store.applyHostThemesSnapshot(HostThemes(installed = listOf(sampleNordTheme())), hostId = "h1", hostName = "Mac")
        store.select("nord")
        assertEquals("nord", store.state.value.selectedId)

        // Host snapshot no longer contains "nord".
        store.applyHostThemesSnapshot(HostThemes.EMPTY, hostId = "h1", hostName = "Mac")
        assertEquals(KettuThemeConstants.BUILTIN_ID, store.state.value.selectedId)
        assertEquals(LightKettuColors, store.state.value.resolveColors(isDark = false))
    }

    @Test
    fun fontPreferencePersistsAcrossRestarts() {
        val persistence = MemoryPersistence()
        val store = ThemeStore(persistence)
        assertEquals(ThemeFontPreference.Default, store.state.value.fontPreference)

        store.setFontPreference(ThemeFontPreference.Serif)
        assertEquals(ThemeFontPreference.Serif, store.state.value.fontPreference)

        val restored = ThemeStore(persistence)
        assertEquals(ThemeFontPreference.Serif, restored.state.value.fontPreference)
    }
}
