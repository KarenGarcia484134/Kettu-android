package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit tests for `thought_level` effort label normalization (`withoutHeading`, `isDefaultChoice`,
 * `dialStops`, and `shownEffortLabel`), matching Desktop's `levels.ts`.
 */
class EffortLevelsTest {

    private fun effortOption(
        name: String = "Thinking",
        value: String = "medium",
        choices: List<ConfigOption.Choice>,
    ): ConfigOption = ConfigOption(
        id = "thought_level",
        name = name,
        category = ConfigOption.Category.THOUGHT_LEVEL,
        type = "select",
        value = ConfigValue.Text(value),
        choices = choices,
    )

    @Test
    fun `strips shared Pi-style Thinking prefix across all levels`() {
        val option = effortOption(
            name = "Thinking",
            value = "high",
            choices = listOf(
                ConfigOption.Choice(value = "low", name = "Thinking: low"),
                ConfigOption.Choice(value = "medium", name = "Thinking: medium"),
                ConfigOption.Choice(value = "high", name = "Thinking: high"),
                ConfigOption.Choice(value = "xhigh", name = "Thinking: xhigh"),
                ConfigOption.Choice(value = "max", name = "Thinking: max"),
            ),
        )

        val dial = dialStops(option)
        assertEquals(
            listOf("low", "medium", "high", "xhigh", "max"),
            dial.stops.map { it.name },
        )
        assertEquals(
            listOf("low", "medium", "high", "xhigh", "max"),
            dial.stops.map { it.value },
        )
        assertTrue(dial.stops.none { it.isDefault })
        assertEquals("high", dial.shown)
        assertEquals("high", shownEffortLabel(option))
        assertEquals("xhigh", shownEffortLabel(option, value = "xhigh"))
    }

    @Test
    fun `matches heading prefix case-insensitively with optional spacing and regex characters`() {
        val option = effortOption(
            name = "Thinking (v2)",
            value = "high",
            choices = listOf(
                ConfigOption.Choice(value = "low", name = "thinking (v2) : low"),
                ConfigOption.Choice(value = "high", name = "THINKING (V2):high"),
            ),
        )

        val dial = dialStops(option)
        assertEquals(listOf("low", "high"), dial.stops.map { it.name })
        assertEquals("high", shownEffortLabel(option))
    }

    @Test
    fun `keeps labels intact when choices do not all share the heading prefix`() {
        val option = effortOption(
            name = "Thinking",
            value = "low",
            choices = listOf(
                ConfigOption.Choice(value = "low", name = "Thinking: low"),
                ConfigOption.Choice(value = "medium", name = "Medium"),
                ConfigOption.Choice(value = "high", name = "Thinking: high"),
            ),
        )

        val dial = dialStops(option)
        assertEquals(
            listOf("Thinking: low", "Medium", "Thinking: high"),
            dial.stops.map { it.name },
        )
        assertEquals("Thinking: low", shownEffortLabel(option))
    }

    @Test
    fun `keeps labels intact when stripping would leave an empty name or heading is empty`() {
        val emptyRemainder = effortOption(
            name = "Thinking",
            value = "none",
            choices = listOf(
                ConfigOption.Choice(value = "none", name = "Thinking:   "),
                ConfigOption.Choice(value = "low", name = "Thinking: low"),
            ),
        )
        assertEquals(
            listOf("Thinking:   ", "Thinking: low"),
            dialStops(emptyRemainder).stops.map { it.name },
        )

        val emptyHeading = effortOption(
            name = "",
            value = "low",
            choices = listOf(
                ConfigOption.Choice(value = "low", name = "Thinking: low"),
                ConfigOption.Choice(value = "high", name = "Thinking: high"),
            ),
        )
        assertEquals(
            listOf("Thinking: low", "Thinking: high"),
            dialStops(emptyHeading).stops.map { it.name },
        )
    }

    @Test
    fun `simplifies Default parenthetical labels, places Default first, and still strips non-default prefixes`() {
        val option = effortOption(
            name = "Thinking",
            value = "auto",
            choices = listOf(
                ConfigOption.Choice(value = "low", name = "Thinking: low"),
                ConfigOption.Choice(value = "high", name = "Thinking: high"),
                ConfigOption.Choice(value = "auto", name = "Default (High)", description = "Model default"),
            ),
        )

        val dial = dialStops(option)
        assertEquals(listOf("auto", "low", "high"), dial.stops.map { it.value })
        assertEquals(listOf("Default", "low", "high"), dial.stops.map { it.name })
        assertTrue(dial.stops[0].isDefault)
        assertEquals("Model default", dial.stops[0].description)
        assertFalse(dial.stops[1].isDefault)
        assertEquals("auto", dial.shown)

        // Default stop is omitted from the composer chip suffix; non-default stops show stripped labels.
        assertNull(shownEffortLabel(option))
        assertEquals("low", shownEffortLabel(option, value = "low"))
        assertEquals("high", shownEffortLabel(option, value = "high"))
    }

    @Test
    fun `simplifies full-width parenthetical Default labels and detects default by value`() {
        val fullWidth = effortOption(
            name = "Effort",
            value = "default",
            choices = listOf(
                ConfigOption.Choice(value = "default", name = "Default\uff08\u9ad8\uff09"),
                ConfigOption.Choice(value = "low", name = "Low"),
                ConfigOption.Choice(value = "high", name = "High"),
            ),
        )
        val dial = dialStops(fullWidth)
        assertEquals("Default", dial.stops.first().name)
        assertTrue(dial.stops.first().isDefault)
        assertNull(shownEffortLabel(fullWidth))

        // Preserves original label if stripping parenthetical suffix would leave an empty name.
        val parenOnly = effortOption(
            name = "Effort",
            value = "default",
            choices = listOf(
                ConfigOption.Choice(value = "default", name = "(Auto)"),
                ConfigOption.Choice(value = "high", name = "High"),
            ),
        )
        assertEquals("(Auto)", dialStops(parenOnly).stops.first().name)
        assertNull(shownEffortLabel(parenOnly))
    }

    @Test
    fun `falls back to Default or middle stop when current value is unknown or absent`() {
        val withDefault = effortOption(
            name = "Effort",
            value = "obsolete",
            choices = listOf(
                ConfigOption.Choice(value = "default", name = "Default (Medium)"),
                ConfigOption.Choice(value = "low", name = "Low"),
                ConfigOption.Choice(value = "high", name = "High"),
            ),
        )
        val defaultDial = dialStops(withDefault)
        assertEquals("default", defaultDial.shown)
        assertNull(shownEffortLabel(withDefault))

        val withoutDefault = effortOption(
            name = "Thinking",
            value = "obsolete",
            choices = listOf(
                ConfigOption.Choice(value = "low", name = "Thinking: low"),
                ConfigOption.Choice(value = "medium", name = "Thinking: medium"),
                ConfigOption.Choice(value = "high", name = "Thinking: high"),
                ConfigOption.Choice(value = "xhigh", name = "Thinking: xhigh"),
                ConfigOption.Choice(value = "max", name = "Thinking: max"),
            ),
        )
        val middleDial = dialStops(withoutDefault)
        assertEquals("high", middleDial.shown)
        assertEquals("high", shownEffortLabel(withoutDefault))

        val empty = effortOption(name = "Effort", value = "", choices = emptyList())
        assertTrue(dialStops(empty).stops.isEmpty())
        assertNull(dialStops(empty).shown)
        assertNull(shownEffortLabel(empty))
    }
}
