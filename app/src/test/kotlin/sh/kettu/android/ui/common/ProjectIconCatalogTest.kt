package sh.kettu.android.ui.common

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.DarkKettuColors
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.LightKettuColors
import sh.kettu.kit.model.ProjectIcon
import sh.kettu.kit.model.ProjectIconColor
import sh.kettu.kit.model.ProjectIconName

class ProjectIconCatalogTest {

    @Test
    fun `maps every shared built-in icon name to a KettuIcon glyph and bilingual keywords`() {
        assertEquals(
            ProjectIconName.entries,
            ProjectIconCatalog.iconOptions.map { it.name },
        )
        for (option in ProjectIconCatalog.iconOptions) {
            assertEquals(option.glyph, ProjectIconCatalog.glyphFor(option.name))
            assertTrue(option.keywords.isNotEmpty(), "Expected keywords for ${option.name}")
            assertTrue(option.glyph.paths.isNotEmpty(), "Expected vector paths for ${option.glyph}")
        }
        assertEquals(KettuIcon.Terminal, ProjectIconCatalog.glyphFor(ProjectIconName.Terminal))
        assertEquals(KettuIcon.Flask, ProjectIconCatalog.glyphFor(ProjectIconName.Flask))
        assertEquals(KettuIcon.Robotic, ProjectIconCatalog.glyphFor(ProjectIconName.Robot))
    }

    @Test
    fun `defines theme-adapted light and dark colors matching desktop tokens`() {
        assertEquals(listOf(null) + ProjectIconColor.entries, ProjectIconCatalog.colorOptions)

        val expectedLight = mapOf(
            ProjectIconColor.Red to Color(0xFFCF4237),
            ProjectIconColor.Orange to Color(0xFFD45E16),
            ProjectIconColor.Yellow to Color(0xFFB07908),
            ProjectIconColor.Green to Color(0xFF2A854E),
            ProjectIconColor.Blue to Color(0xFF246FD1),
            ProjectIconColor.Purple to Color(0xFF7A56C4),
            ProjectIconColor.Pink to Color(0xFFC44474),
            ProjectIconColor.Slate to Color(0xFF626D7C),
        )
        val expectedDark = mapOf(
            ProjectIconColor.Red to Color(0xFFF07B72),
            ProjectIconColor.Orange to Color(0xFFF5904C),
            ProjectIconColor.Yellow to Color(0xFFE6B84C),
            ProjectIconColor.Green to Color(0xFF5CC185),
            ProjectIconColor.Blue to Color(0xFF68A6F8),
            ProjectIconColor.Purple to Color(0xFFA98BE8),
            ProjectIconColor.Pink to Color(0xFFEB7CA4),
            ProjectIconColor.Slate to Color(0xFF9AA4B2),
        )

        for (color in ProjectIconColor.entries) {
            assertEquals(expectedLight[color], LightKettuColors.projectIconColor(color))
            assertEquals(expectedDark[color], DarkKettuColors.projectIconColor(color))
            assertNotEquals(
                LightKettuColors.projectIconColor(color),
                DarkKettuColors.projectIconColor(color),
            )
        }
    }

    @Test
    fun `validates every curated emoji is unique and accepted by ProjectIcon`() {
        assertEquals(48, ProjectIconCatalog.curatedEmojis.size)
        assertEquals(
            ProjectIconCatalog.curatedEmojis.size,
            ProjectIconCatalog.curatedEmojis.toSet().size,
        )
        for (emoji in ProjectIconCatalog.curatedEmojis) {
            assertTrue(ProjectIcon.isValidEmoji(emoji), "Expected valid curated emoji: $emoji")
        }
    }

    @Test
    fun `filters built-in icons by English and Simplified Chinese keywords`() {
        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            assertEquals(ProjectIconCatalog.iconOptions.size, ProjectIconCatalog.filterIcons("").size)
            assertTrue(ProjectIconCatalog.filterIcons("terminal").any { it.name == ProjectIconName.Terminal })
            assertTrue(ProjectIconCatalog.filterIcons("终端").any { it.name == ProjectIconName.Terminal })
            assertTrue(ProjectIconCatalog.filterIcons("实验").any { it.name == ProjectIconName.Flask })
            assertTrue(ProjectIconCatalog.filterIcons("前端").any { it.name == ProjectIconName.Globe })
            assertTrue(ProjectIconCatalog.filterIcons("git branch").any { it.name == ProjectIconName.GitBranch })
            assertTrue(ProjectIconCatalog.filterIcons("nonexistent-xyz").isEmpty())
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun `handles built-in icon selection, color switching, custom emoji validation, and reset logic`() {
        val picked = ProjectIconPickerLogic.pickBuiltInIcon(ProjectIconName.Rocket, ProjectIconColor.Orange)
        assertEquals(ProjectIcon.Icon(ProjectIconName.Rocket, ProjectIconColor.Orange), picked)

        // Picking a color when current icon is null or emoji switches to colored folder icon.
        assertEquals(
            ProjectIcon.Icon(ProjectIconName.Folder, ProjectIconColor.Blue),
            ProjectIconPickerLogic.pickColor(null, ProjectIconColor.Blue),
        )
        assertEquals(
            ProjectIcon.Icon(ProjectIconName.Folder, ProjectIconColor.Green),
            ProjectIconPickerLogic.pickColor(ProjectIcon.Emoji("🦊"), ProjectIconColor.Green),
        )
        // Picking a color when current icon is built-in keeps the icon and swaps only the color.
        assertEquals(
            ProjectIcon.Icon(ProjectIconName.Rocket, ProjectIconColor.Purple),
            ProjectIconPickerLogic.pickColor(picked, ProjectIconColor.Purple),
        )
        assertEquals(
            ProjectIcon.Icon(ProjectIconName.Rocket, null),
            ProjectIconPickerLogic.pickColor(picked, null),
        )

        assertEquals(ProjectIcon.Emoji("🦊"), ProjectIconPickerLogic.applyCustomEmoji("  🦊  "))
        assertNull(ProjectIconPickerLogic.applyCustomEmoji("not-emoji"))
        assertNull(ProjectIconPickerLogic.applyCustomEmoji("🚀🔥"))

        assertFalse(ProjectIconPickerLogic.hasChanges(null, null))
        assertTrue(ProjectIconPickerLogic.hasChanges(null, picked))
        assertTrue(ProjectIconPickerLogic.hasChanges(picked, null))
        assertFalse(ProjectIconPickerLogic.hasChanges(picked, ProjectIcon.Icon(ProjectIconName.Rocket, ProjectIconColor.Orange)))
    }

    @Test
    fun `provides Simplified Chinese labels for all icon names and color swatches`() {
        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            val sharedAbbreviations = setOf("AI", "CPU")
            for (option in ProjectIconCatalog.iconOptions) {
                val translated = KettuStrings.t(option.labelKey)
                assertTrue(translated.isNotBlank(), "Blank label for ${option.name}")
                if (option.labelKey !in sharedAbbreviations) {
                    assertNotEquals(
                        option.labelKey,
                        translated,
                        "Missing zh-Hans label for built-in icon ${option.name} (${option.labelKey})",
                    )
                }
            }
            for (color in ProjectIconCatalog.colorOptions) {
                val key = ProjectIconCatalog.colorLabelKeyFor(color)
                val translated = KettuStrings.t(key)
                assertTrue(translated.isNotBlank(), "Blank color label for $color")
                assertNotEquals(key, translated, "Missing zh-Hans label for color $key")
            }
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }
}
