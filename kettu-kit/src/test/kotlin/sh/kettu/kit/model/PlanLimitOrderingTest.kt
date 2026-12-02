package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit tests for [orderPlanWindows], [cardWindows], [cardGroups], and model-group presentation
 * helpers, verifying exact alignment with the desktop plan-limit ordering rules.
 */
class PlanLimitOrderingTest {

    private val now = 1_764_000_000_000.0
    private val hour = 3_600_000.0
    private val day = 24.0 * hour

    private fun makeLimit(
        window: String,
        label: String,
        usedPercent: Double?,
        resetsAt: Double? = now + 2.0 * hour,
        state: PlanLimit.State = PlanLimit.State.OK,
        observedAt: Double = now,
    ): PlanLimit = PlanLimit(
        window = window,
        label = label,
        usedPercent = usedPercent,
        resetsAt = resetsAt,
        state = state,
        observedAt = observedAt,
    )

    @Test
    fun `orderPlanWindows keeps multi-window model groups in upstream group order with longer periods first`() {
        val ordered = orderPlanWindows(
            listOf(
                PlanWindowOrderEntry("seven_day_gemini_models", "Gemini Models", 7.0 * day),
                PlanWindowOrderEntry("five_hour_gemini_models", "Gemini Models", 5.0 * hour),
                PlanWindowOrderEntry("seven_day_claude_and_gpt_models", "Claude and GPT models", 7.0 * day),
                PlanWindowOrderEntry("five_hour_claude_and_gpt_models", "Claude and GPT models", 5.0 * hour),
            ),
        )

        assertEquals(
            listOf(
                "seven_day_gemini_models",
                "five_hour_gemini_models",
                "seven_day_claude_and_gpt_models",
                "five_hour_claude_and_gpt_models",
            ),
            ordered,
        )
    }

    @Test
    fun `orderPlanWindows regroups interleaved periods and normalizes scope casing`() {
        val ordered = orderPlanWindows(
            listOf(
                PlanWindowOrderEntry("five_hour_gemini_models", "Gemini Models", 5.0 * hour),
                PlanWindowOrderEntry("five_hour_claude_and_gpt_models", "Claude and GPT models", 5.0 * hour),
                PlanWindowOrderEntry("seven_day_gemini_models", "gemini models", 7.0 * day),
                PlanWindowOrderEntry("seven_day_claude_and_gpt_models", "Claude and GPT Models", 7.0 * day),
            ),
        )

        assertEquals(
            listOf(
                "seven_day_gemini_models",
                "five_hour_gemini_models",
                "seven_day_claude_and_gpt_models",
                "five_hour_claude_and_gpt_models",
            ),
            ordered,
        )
    }

    @Test
    fun `orderPlanWindows supports three or more groups with mixed single-window groups and trailing untimed overage`() {
        val ordered = orderPlanWindows(
            listOf(
                PlanWindowOrderEntry("five_hour_gemini", "Gemini", 5.0 * hour),
                PlanWindowOrderEntry("seven_day_flash", "Flash", 7.0 * day),
                PlanWindowOrderEntry("overage", null, -1.0),
                PlanWindowOrderEntry("five_hour_claude", "Claude", 5.0 * hour),
                PlanWindowOrderEntry("seven_day_gemini", "Gemini", 7.0 * day),
                PlanWindowOrderEntry("seven_day_claude", "Claude", 7.0 * day),
            ),
        )

        assertEquals(
            listOf(
                "seven_day_gemini",
                "five_hour_gemini",
                "seven_day_flash",
                "seven_day_claude",
                "five_hour_claude",
                "overage",
            ),
            ordered,
        )
    }

    @Test
    fun `orderPlanWindows keeps single base-pool accounts longest-first with plan-wide outside per-model slices`() {
        val ordered = orderPlanWindows(
            listOf(
                PlanWindowOrderEntry("five_hour", null, 5.0 * hour),
                PlanWindowOrderEntry("seven_day_opus", "Opus", 7.0 * day),
                PlanWindowOrderEntry("seven_day", null, 7.0 * day),
                PlanWindowOrderEntry("seven_day_sonnet", "Sonnet", 7.0 * day),
                PlanWindowOrderEntry("overage", null, -1.0),
            ),
        )

        assertEquals(
            listOf("seven_day", "seven_day_opus", "seven_day_sonnet", "five_hour", "overage"),
            ordered,
        )
    }

    @Test
    fun `orderPlanWindows preserves upstream order for same-length single-window scoped pools and handles empty input`() {
        assertEquals(emptyList<String>(), orderPlanWindows<String>(emptyList()))
        val ordered = orderPlanWindows(
            listOf(
                PlanWindowOrderEntry("seven_day_gemini", "Gemini", 7.0 * day),
                PlanWindowOrderEntry("seven_day_claude", "Claude", 7.0 * day),
            ),
        )
        assertEquals(listOf("seven_day_gemini", "seven_day_claude"), ordered)
    }

    @Test
    fun `cardWindows and cardGroups group Antigravity model pools in upstream order with weekly before 5-hour`() {
        val antigravity = listOf(
            makeLimit("seven_day_gemini_models", "Weekly · Gemini Models", 12.0, now + 5.0 * day),
            makeLimit("five_hour_gemini_models", "5-hour · Gemini Models", 24.0, now + 3.0 * hour),
            makeLimit("seven_day_claude_and_gpt_models", "Weekly · Claude and GPT models", 40.0, now + 5.0 * day),
            makeLimit("five_hour_claude_and_gpt_models", "5-hour · Claude and GPT models", 60.0, now + 3.0 * hour),
        )

        val windows = antigravity.cardWindows(now)
        assertEquals(
            listOf(
                "seven_day_gemini_models",
                "five_hour_gemini_models",
                "seven_day_claude_and_gpt_models",
                "five_hour_claude_and_gpt_models",
            ),
            windows.map { it.limit.window },
        )

        val groups = antigravity.cardGroups(now)
        assertEquals(listOf("Gemini", "Claude and GPT"), groups.map { it.scope })
        assertEquals(
            listOf(
                listOf("seven_day_gemini_models", "five_hour_gemini_models"),
                listOf("seven_day_claude_and_gpt_models", "five_hour_claude_and_gpt_models"),
            ),
            groups.map { g -> g.windows.map { it.limit.window } },
        )
        assertFalse(groups.hasTimedBasePool())
        assertTrue(groups.isModelGroupPool())
        assertTrue(groups.hasMultiWindowModelGroups())
        assertTrue(groups.usesModelGroupPresentation())
    }

    @Test
    fun `cardWindows and cardGroups regroup interleaved Antigravity windows, omit null percentages, and keep overage last`() {
        val limits = listOf(
            makeLimit("five_hour_gemini_models", "5-hour · Gemini Models", 20.0, now + 2.0 * hour),
            makeLimit("five_hour_claude_and_gpt_models", "5-hour · Claude and GPT models", 50.0, now + 2.0 * hour),
            makeLimit("overage", "Extra usage", 12.0, resetsAt = null),
            makeLimit("seven_day_gemini_models", "Weekly · gemini models", 5.0, now + 5.0 * day),
            makeLimit("seven_day_claude_and_gpt_models", "Weekly · Claude and gpt models", 80.0, now + 5.0 * day),
            makeLimit("seven_day_unreported", "Weekly · Unreported", usedPercent = null, resetsAt = now + 5.0 * day),
        )

        val windows = limits.cardWindows(now)
        assertEquals(
            listOf(
                "seven_day_gemini_models",
                "five_hour_gemini_models",
                "seven_day_claude_and_gpt_models",
                "five_hour_claude_and_gpt_models",
                "overage",
            ),
            windows.map { it.limit.window },
        )

        val groups = limits.cardGroups(now)
        // First-seen casing ("Claude and GPT") is preserved and untimed overage stays last.
        assertEquals(listOf("Gemini", "Claude and GPT", null), groups.map { it.scope })
        assertEquals(
            listOf(
                listOf("seven_day_gemini_models", "five_hour_gemini_models"),
                listOf("seven_day_claude_and_gpt_models", "five_hour_claude_and_gpt_models"),
                listOf("overage"),
            ),
            groups.map { g -> g.windows.map { it.limit.window } },
        )
        assertFalse(groups.hasTimedBasePool())
        assertTrue(groups.isModelGroupPool())
        assertTrue(groups.usesModelGroupPresentation())
    }

    @Test
    fun `cardWindows resets expired Antigravity windows to zero percent OK without shifting group order`() {
        val limits = listOf(
            makeLimit(
                window = "five_hour_gemini_models",
                label = "5-hour · Gemini Models",
                usedPercent = 85.0,
                resetsAt = now - 60_000.0,
                state = PlanLimit.State.WARNING,
                observedAt = now - 120_000.0,
            ),
            makeLimit(
                window = "five_hour_claude_and_gpt_models",
                label = "5-hour · Claude and GPT models",
                usedPercent = 75.0,
                resetsAt = now + 3.0 * hour,
            ),
            makeLimit(
                window = "seven_day_gemini_models",
                label = "Weekly · Gemini Models",
                usedPercent = 18.0,
                resetsAt = now + 5.0 * day,
            ),
            makeLimit(
                window = "seven_day_claude_and_gpt_models",
                label = "Weekly · Claude and GPT models",
                usedPercent = 92.0,
                resetsAt = now + 5.0 * day,
                state = PlanLimit.State.WARNING,
            ),
        )

        val windows = limits.cardWindows(now)
        assertEquals(
            listOf(
                Triple("seven_day_gemini_models", 18, PlanLimitLevel.OK),
                Triple("five_hour_gemini_models", 0, PlanLimitLevel.OK),
                Triple("seven_day_claude_and_gpt_models", 92, PlanLimitLevel.BAD),
                Triple("five_hour_claude_and_gpt_models", 75, PlanLimitLevel.WARN),
            ),
            windows.map { Triple(it.limit.window, it.percent, it.level) },
        )
        assertFalse(windows[1].reached)
    }

    @Test
    fun `single base-pool accounts (Claude Code, Codex, OpenCode) retain non-regressed ordering and grouping`() {
        val claudeLimits = listOf(
            makeLimit("five_hour", "5-hour", 30.0, now + 2.0 * hour),
            makeLimit("seven_day", "Weekly", 55.0, now + 4.0 * day),
            makeLimit("seven_day_opus", "Weekly · Opus", 70.0, now + 4.0 * day),
            makeLimit("seven_day_sonnet", "Weekly · Sonnet", 15.0, now + 4.0 * day),
            makeLimit("overage", "Extra usage", 5.0, resetsAt = null),
        )
        assertEquals(
            listOf("seven_day", "seven_day_opus", "seven_day_sonnet", "five_hour", "overage"),
            claudeLimits.cardWindows(now).map { it.limit.window },
        )
        val claudeGroups = claudeLimits.cardGroups(now)
        assertEquals(listOf(null, "Opus", "Sonnet"), claudeGroups.map { it.scope })
        assertEquals(
            listOf(
                listOf("seven_day", "five_hour", "overage"),
                listOf("seven_day_opus"),
                listOf("seven_day_sonnet"),
            ),
            claudeGroups.map { g -> g.windows.map { it.limit.window } },
        )
        assertTrue(claudeGroups.hasTimedBasePool())
        assertFalse(claudeGroups.isModelGroupPool())
        assertFalse(claudeGroups.usesModelGroupPresentation())

        val codexLimits = listOf(
            makeLimit("five_hour", "5-hour", 10.0, now + 2.0 * hour),
            makeLimit("monthly", "Monthly", 50.0, now + 20.0 * day),
            makeLimit("seven_day", "Weekly", 20.0, now + 4.0 * day),
            makeLimit("gpt_5_3_codex_spark_five_hour", "5-hour · GPT-5.3-Codex-Spark", 5.0, now + 2.0 * hour),
            makeLimit("gpt_5_3_codex_spark_seven_day", "Weekly · GPT-5.3-Codex-Spark", 15.0, now + 4.0 * day),
        )
        assertEquals(
            listOf(
                "monthly",
                "seven_day",
                "five_hour",
                "gpt_5_3_codex_spark_five_hour",
                "gpt_5_3_codex_spark_seven_day",
            ),
            codexLimits.cardWindows(now).map { it.limit.window },
        )
        assertFalse(codexLimits.cardGroups(now).usesModelGroupPresentation())

        val opencodeLimits = listOf(
            makeLimit("five_hour", "5-hour", 80.0, resetsAt = now - 60_000.0, state = PlanLimit.State.WARNING),
            makeLimit("seven_day", "Weekly", 30.0, resetsAt = now + 4.0 * day),
        )
        val opencodeWindows = opencodeLimits.cardWindows(now)
        assertEquals(
            listOf(
                Triple("seven_day", 30, PlanLimitLevel.OK),
                Triple("five_hour", 0, PlanLimitLevel.OK),
            ),
            opencodeWindows.map { Triple(it.limit.window, it.percent, it.level) },
        )
        assertFalse(opencodeLimits.cardGroups(now).usesModelGroupPresentation())
    }
}
