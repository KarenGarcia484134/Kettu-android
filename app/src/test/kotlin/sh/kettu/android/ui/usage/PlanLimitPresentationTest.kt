package sh.kettu.android.ui.usage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.composer.SessionPlanLimitsPresentation
import sh.kettu.android.ui.composer.buildSessionPlanLimitsPresentation
import sh.kettu.kit.model.PlanLimit
import sh.kettu.kit.model.PlanLimitLevel
import sh.kettu.kit.model.cardGroups
import sh.kettu.kit.model.hasTimedBasePool

/**
 * Unit tests for Android SessionInfoSheet and UsageScreen plan-limit presentation models,
 * ensuring Antigravity multi-window model groups render in official upstream group order without
 * regressing single base-pool accounts.
 */
class PlanLimitPresentationTest {

    private val now = 1_764_000_000_000.0
    private val hour = 3_600_000.0
    private val day = 24.0 * hour

    private fun makeLimit(
        window: String,
        label: String,
        usedPercent: Double?,
        resetsAt: Double? = now + 2.0 * hour,
        state: PlanLimit.State = PlanLimit.State.OK,
    ): PlanLimit = PlanLimit(
        window = window,
        label = label,
        usedPercent = usedPercent,
        resetsAt = resetsAt,
        state = state,
        observedAt = now,
    )

    private fun <T> withLocale(locale: String, block: () -> T): T {
        val previous = KettuStrings.currentLocale
        KettuStrings.currentLocale = locale
        return try {
            block()
        } finally {
            KettuStrings.currentLocale = previous
        }
    }

    @Test
    fun `SessionInfoSheet groups interleaved Antigravity limits by upstream model group in English and Chinese`() {
        val limits = listOf(
            makeLimit("five_hour_gemini_models", "5-hour · Gemini Models", 24.0, now + 3.0 * hour),
            makeLimit("five_hour_claude_and_gpt_models", "5-hour · Claude and GPT models", 60.0, now + 3.0 * hour),
            makeLimit("seven_day_gemini_models", "Weekly · Gemini Models", 12.0, now + 5.0 * day),
            makeLimit("seven_day_claude_and_gpt_models", "Weekly · Claude and GPT models", 40.0, now + 5.0 * day),
        )

        val en = withLocale("en") { buildSessionPlanLimitsPresentation(limits, now) }
        assertTrue(en is SessionPlanLimitsPresentation.Grouped)
        val enGrouped = en as SessionPlanLimitsPresentation.Grouped
        assertEquals(listOf("Gemini", "Claude and GPT"), enGrouped.sections.map { it.title })
        assertEquals(
            listOf("7-day", "5-hour"),
            enGrouped.sections[0].rows.map { it.label },
        )
        assertEquals(
            listOf("seven_day_gemini_models", "five_hour_gemini_models"),
            enGrouped.sections[0].rows.map { it.window.limit.window },
        )
        assertEquals(
            listOf("7-day", "5-hour"),
            enGrouped.sections[1].rows.map { it.label },
        )
        assertEquals(
            listOf("seven_day_claude_and_gpt_models", "five_hour_claude_and_gpt_models"),
            enGrouped.sections[1].rows.map { it.window.limit.window },
        )

        val zh = withLocale("zh-CN") { buildSessionPlanLimitsPresentation(limits, now) }
        val zhGrouped = zh as SessionPlanLimitsPresentation.Grouped
        assertEquals(listOf("Gemini", "Claude and GPT"), zhGrouped.sections.map { it.title })
        assertEquals(listOf("7 天", "5 小时"), zhGrouped.sections[0].rows.map { it.label })
        assertEquals(listOf("7 天", "5 小时"), zhGrouped.sections[1].rows.map { it.label })
    }

    @Test
    fun `SessionInfoSheet keeps trailing untimed overage last and preserves expired window resets`() {
        val limits = listOf(
            makeLimit(
                window = "five_hour_gemini_models",
                label = "5-hour · Gemini Models",
                usedPercent = 88.0,
                resetsAt = now - 60_000.0,
                state = PlanLimit.State.WARNING,
            ),
            makeLimit("overage", "Extra usage", 15.0, resetsAt = null),
            makeLimit("seven_day_gemini_models", "Weekly · Gemini Models", 10.0, now + 5.0 * day),
            makeLimit("five_hour_claude_and_gpt_models", "5-hour · Claude and GPT models", 72.0, now + 2.0 * hour),
            makeLimit("seven_day_claude_and_gpt_models", "Weekly · Claude and GPT models", 94.0, now + 5.0 * day),
        )

        val presentation = withLocale("en") { buildSessionPlanLimitsPresentation(limits, now) }
        val grouped = presentation as SessionPlanLimitsPresentation.Grouped
        assertEquals(listOf("Gemini", "Claude and GPT", null), grouped.sections.map { it.title })
        assertEquals(0, grouped.sections[0].rows[1].window.percent)
        assertEquals(PlanLimitLevel.OK, grouped.sections[0].rows[1].window.level)
        assertNull(grouped.sections[2].title)
        assertEquals(listOf("Extra usage"), grouped.sections[2].rows.map { it.label })
    }

    @Test
    fun `SessionInfoSheet keeps flat presentation for single base-pool accounts (Claude Code and Codex)`() {
        val claudeLimits = listOf(
            makeLimit("five_hour", "5-hour", 30.0, now + 2.0 * hour),
            makeLimit("seven_day", "Weekly", 45.0, now + 4.0 * day),
            makeLimit("seven_day_opus", "Weekly · Opus", 60.0, now + 4.0 * day),
            makeLimit("seven_day_sonnet", "Weekly · Sonnet", 15.0, now + 4.0 * day),
        )

        val presentation = withLocale("en") { buildSessionPlanLimitsPresentation(claudeLimits, now) }
        assertTrue(presentation is SessionPlanLimitsPresentation.Flat)
        val flat = presentation as SessionPlanLimitsPresentation.Flat
        assertEquals(
            listOf("seven_day", "seven_day_opus", "seven_day_sonnet", "five_hour"),
            flat.rows.map { it.window.limit.window },
        )
        assertEquals(
            listOf("Weekly", "Weekly · Opus", "Weekly · Sonnet", "5-hour"),
            flat.rows.map { it.label },
        )

        val empty = buildSessionPlanLimitsPresentation(emptyList(), now)
        assertTrue(empty is SessionPlanLimitsPresentation.Flat)
        assertTrue((empty as SessionPlanLimitsPresentation.Flat).rows.isEmpty())
    }

    @Test
    fun `PlanLimitCardView lays out Antigravity model groups symmetrically in wide and narrow cards without hiding groups`() {
        val limits = listOf(
            makeLimit("five_hour_gemini_models", "5-hour · Gemini Models", 24.0, now + 3.0 * hour),
            makeLimit("seven_day_gemini_models", "Weekly · Gemini Models", 12.0, now + 5.0 * day),
            makeLimit("five_hour_claude_and_gpt_models", "5-hour · Claude and GPT models", 60.0, now + 3.0 * hour),
            makeLimit("seven_day_claude_and_gpt_models", "Weekly · Claude and GPT models", 40.0, now + 5.0 * day),
        )
        val groups = limits.cardGroups(now)
        assertTrue(shouldPlanCardSpanFullWidth(groups, totalCardCount = 3))

        val wideLayout = buildPlanLimitCardBodyLayout(groups, isWide = true, isZh = true)
        assertTrue(wideLayout is PlanLimitCardBodyLayout.ModelGroups)
        val wideModelGroups = wideLayout as PlanLimitCardBodyLayout.ModelGroups
        assertTrue(wideModelGroups.twoColumnRows)
        assertEquals(listOf("Gemini", "Claude and GPT"), wideModelGroups.sections.map { it.heading })
        assertEquals(listOf(0.12f, 0.24f), wideModelGroups.sections[0].ratios)
        assertEquals(listOf(0.40f, 0.60f), wideModelGroups.sections[1].ratios)
        assertEquals(
            listOf("7 天", "5 小时"),
            wideModelGroups.sections[0].windows.map { shortWindowLabel(it.limit, isZh = true) },
        )
        assertEquals(
            listOf("7-day", "5-hour"),
            wideModelGroups.sections[1].windows.map { shortWindowLabel(it.limit, isZh = false) },
        )

        // Even in narrow layout, every model group stays visible rather than taking only the first group.
        val narrowLayout = buildPlanLimitCardBodyLayout(groups, isWide = false, isZh = false)
        assertTrue(narrowLayout is PlanLimitCardBodyLayout.ModelGroups)
        val narrowModelGroups = narrowLayout as PlanLimitCardBodyLayout.ModelGroups
        assertFalse(narrowModelGroups.twoColumnRows)
        assertEquals(listOf("Gemini", "Claude and GPT"), narrowModelGroups.sections.map { it.heading })
        assertEquals(2, narrowModelGroups.sections[0].windows.size)
        assertEquals(2, narrowModelGroups.sections[1].windows.size)
    }

    @Test
    fun `PlanLimitCardView and PlanLimitsDetailScreen handle three groups plus trailing overage cleanly`() {
        val limits = listOf(
            makeLimit("five_hour_gemini_models", "5-hour · Gemini Models", 20.0, now + 2.0 * hour),
            makeLimit("seven_day_flash_models", "Weekly · Flash Models", 35.0, now + 5.0 * day),
            makeLimit("overage", "Extra usage", 10.0, resetsAt = null),
            makeLimit("seven_day_gemini_models", "Weekly · Gemini Models", 8.0, now + 5.0 * day),
            makeLimit("five_hour_claude_and_gpt_models", "5-hour · Claude and GPT models", 55.0, now + 2.0 * hour),
            makeLimit("seven_day_claude_and_gpt_models", "Weekly · Claude and GPT models", 45.0, now + 5.0 * day),
        )
        val groups = limits.cardGroups(now)
        val layout = buildPlanLimitCardBodyLayout(groups, isWide = true, isZh = true) as PlanLimitCardBodyLayout.ModelGroups
        assertEquals(listOf("Gemini", "Flash", "Claude and GPT", "其他"), layout.sections.map { it.heading })
        assertEquals("Extra usage", shortWindowLabel(layout.sections.last().windows.first().limit, isZh = true))

        val detailHero = planDetailHeroRatios(limits, groups, now)
        assertEquals(listOf(0.08f, 0.20f, 0.35f, 0.45f, 0.55f, 0.10f), detailHero)

        val hasBase = groups.hasTimedBasePool()
        assertFalse(hasBase)
        assertEquals(
            listOf("Gemini 专属窗口", "Flash 专属窗口", "Claude and GPT 专属窗口", "其他限额"),
            groups.map { planDetailGroupHeaderTitle(it, hasTimedBasePool = hasBase, isZh = true) },
        )
        assertEquals(
            listOf("Gemini limits", "Flash limits", "Claude and GPT limits", "Other limits"),
            groups.map { planDetailGroupHeaderTitle(it, hasTimedBasePool = hasBase, isZh = false) },
        )
    }

    @Test
    fun `PlanLimitCardView and PlanLimitsDetailScreen preserve single base-pool layouts for Claude Code and Codex`() {
        val claudeLimits = listOf(
            makeLimit("five_hour", "5-hour", 25.0, now + 2.0 * hour),
            makeLimit("seven_day", "Weekly", 50.0, now + 4.0 * day),
            makeLimit("seven_day_opus", "Weekly · Opus", 70.0, now + 4.0 * day),
            makeLimit("seven_day_sonnet", "Weekly · Sonnet", 15.0, now + 4.0 * day),
        )
        val claudeGroups = claudeLimits.cardGroups(now)
        assertTrue(shouldPlanCardSpanFullWidth(claudeGroups, totalCardCount = 3))

        val claudeWide = buildPlanLimitCardBodyLayout(claudeGroups, isWide = true, isZh = false)
        assertTrue(claudeWide is PlanLimitCardBodyLayout.BasePoolWithExtras)
        val baseWithExtras = claudeWide as PlanLimitCardBodyLayout.BasePoolWithExtras
        assertNull(baseWithExtras.primaryGroup.scope)
        assertEquals(listOf("seven_day", "five_hour"), baseWithExtras.primaryGroup.windows.map { it.limit.window })
        assertEquals(listOf("Opus", "Sonnet"), baseWithExtras.extraGroups.map { it.scope })

        assertEquals(listOf(0.50f, 0.25f), planDetailHeroRatios(claudeLimits, claudeGroups, now))
        assertEquals(
            listOf("限额窗口", "Opus 专属窗口", "Sonnet 专属窗口"),
            claudeGroups.map { planDetailGroupHeaderTitle(it, hasTimedBasePool = true, isZh = true) },
        )

        val codexLimits = listOf(
            makeLimit("five_hour", "5-hour", 10.0, now + 2.0 * hour),
            makeLimit("seven_day", "Weekly", 35.0, now + 4.0 * day),
        )
        val codexGroups = codexLimits.cardGroups(now)
        assertFalse(shouldPlanCardSpanFullWidth(codexGroups, totalCardCount = 2))
        assertTrue(shouldPlanCardSpanFullWidth(codexGroups, totalCardCount = 1))

        val codexNarrow = buildPlanLimitCardBodyLayout(codexGroups, isWide = false, isZh = false)
        assertTrue(codexNarrow is PlanLimitCardBodyLayout.SinglePool)
        val singlePool = codexNarrow as PlanLimitCardBodyLayout.SinglePool
        assertEquals(listOf("seven_day", "five_hour"), singlePool.visibleWindows.map { it.limit.window })
    }
}
