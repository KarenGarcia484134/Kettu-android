package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WidgetWindowSelectionTest {

    private val now = 1_700_000_000_000.0
    private val futureReset = now + 3_600_000.0

    @Test
    fun `WidgetWindowSelection round-trips canonical ids for unscoped and scoped selections`() {
        val cases = listOf(
            WidgetWindowSelection.DUAL to "dual",
            WidgetWindowSelection.FIVE_HOUR to "5h",
            WidgetWindowSelection.WEEKLY to "7d",
            WidgetWindowSelection.other("monthly") to "w:monthly",
            WidgetWindowSelection.scoped("Gemini Models", WidgetWindowKind.DUAL) to "scope:Gemini Models|dual",
            WidgetWindowSelection.scoped("Claude and GPT", WidgetWindowKind.OTHER, "monthly") to "scope:Claude and GPT|w:monthly",
        )
        for ((selection, expectedId) in cases) {
            assertEquals(expectedId, selection.id)
            assertEquals(selection, WidgetWindowSelection.fromId(expectedId))
        }
        assertNull(WidgetWindowSelection.fromId("invalid"))
        assertNull(WidgetWindowSelection.fromId("scope:|dual"))
        assertEquals("Claude & GPT", WidgetWindowSelection.shortScope("Claude and GPT"))
        assertEquals("Claude/GPT", WidgetWindowSelection.compactScope("Claude and GPT"))
    }

    @Test
    fun `resolve keeps outer and inner rings within same pool for plan-wide and multi-pool accounts`() {
        val planWide = listOf(
            PlanLimit(window = "five_hour", label = "5-hour", usedPercent = 42.0, resetsAt = futureReset),
            PlanLimit(window = "seven_day", label = "Weekly", usedPercent = 71.0, resetsAt = futureReset),
        )
        val options = WidgetWindowResolver.windowOptions(planWide, now)
        assertEquals(
            listOf(WidgetWindowSelection.DUAL, WidgetWindowSelection.FIVE_HOUR, WidgetWindowSelection.WEEKLY),
            options,
        )
        val dual = WidgetWindowResolver.resolve(planWide, WidgetWindowSelection.DUAL, now)
        assertTrue(dual.isDual)
        assertEquals("seven_day", dual.outerWindow?.limit?.window)
        assertEquals("five_hour", dual.innerWindow?.limit?.window)
        assertEquals("five_hour", dual.primaryWindow?.limit?.window)
        assertEquals("7d", dual.outerWindow?.limit?.widgetBriefLabel)
        assertEquals("5h", dual.innerWindow?.limit?.widgetBriefLabel)

        val multiPool = listOf(
            PlanLimit(window = "five_hour_gemini_models", label = "5-hour · Gemini Models", usedPercent = 20.0, resetsAt = futureReset),
            PlanLimit(window = "seven_day_gemini_models", label = "Weekly · Gemini Models", usedPercent = 30.0, resetsAt = futureReset),
            PlanLimit(window = "five_hour_claude_and_gpt_models", label = "5-hour · Claude and GPT Models", usedPercent = 85.0, resetsAt = futureReset),
            PlanLimit(window = "seven_day_claude_and_gpt_models", label = "Weekly · Claude and GPT Models", usedPercent = 60.0, resetsAt = futureReset),
        )
        val multiOptions = WidgetWindowResolver.windowOptions(multiPool, now)
        assertEquals(6, multiOptions.size)
        val autoResolved = WidgetWindowResolver.resolve(multiPool, null, now)
        assertTrue(autoResolved.isDual)
        // Auto-selects tightest 5h pool (Claude and GPT) and keeps both rings inside that pool
        assertEquals("Claude and GPT", autoResolved.scope)
        assertEquals("seven_day_claude_and_gpt_models", autoResolved.outerWindow?.limit?.window)
        assertEquals("five_hour_claude_and_gpt_models", autoResolved.innerWindow?.limit?.window)
        assertEquals(2, autoResolved.multiPoolSections.size)

        val pinnedGemini = WidgetWindowResolver.resolve(
            multiPool,
            WidgetWindowSelection.scoped("Gemini", WidgetWindowKind.WEEKLY),
            now,
        )
        assertFalse(pinnedGemini.isDual)
        assertEquals("Gemini", pinnedGemini.scope)
        assertEquals("seven_day_gemini_models", pinnedGemini.primaryWindow?.limit?.window)
        assertTrue(pinnedGemini.multiPoolSections.isEmpty())
    }
}
