package sh.kettu.android.ui.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.CardWindow
import sh.kettu.kit.model.PlanLimit
import sh.kettu.kit.model.PlanLimitDisplayMode
import sh.kettu.kit.model.PlanLimitLevel
import sh.kettu.kit.model.SessionUsage

/**
 * Unit tests for composer bottom tray row slot ordering, tightest plan-limit formatting,
 * alert-only prompt cache placement, host/project formatting, and constrained-width layout.
 */
class ComposerFooterTest {

    private fun withLocale(locale: String, block: () -> Unit) {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = locale
            block()
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun `places host and project on the left and limit, alert cache, and context on the right`() {
        val limit = PlanLimit(
            window = "seven_day",
            label = "Weekly",
            usedPercent = 5.0,
            resetsAt = 2_000_000_000_000.0,
            state = PlanLimit.State.OK,
            observedAt = 1_999_000_000_000.0,
        )
        val tightest = CardWindow(
            limit = limit,
            percent = 5,
            level = PlanLimitLevel.OK,
            reached = false,
        )
        val cacheAlert = PromptCacheFooterIndicator(
            label = "0:45",
            compactLabel = "0:45",
            contentDescription = "Prompt cache: 92% hit \u00B7 0:45",
            iconKind = PromptCacheIconKind.TIMER,
            tone = PromptCacheTone.WARNING,
            hasCountdown = true,
        )

        withLocale("en") {
            val model = buildComposerFooterModel(
                hostName = "friendMac",
                projectFolder = "/Users/dev/workspace/KettuAI",
                tightestLimit = tightest,
                planDisplayMode = PlanLimitDisplayMode.USED,
                usage = SessionUsage(used = 180_000, size = 200_000),
                promptCache = cacheAlert,
            )

            assertEquals(
                listOf(ComposerFooterSlot.PLACE, ComposerFooterSlot.METRICS),
                model.slots,
            )
            assertEquals("friendMac", model.hostName)
            assertEquals("KettuAI", model.projectSegment)
            assertEquals("friendMac \u00B7 KettuAI", model.placeLabel)
            assertEquals(
                listOf(
                    ComposerFooterMetric.Limit(
                        usedShare = 0.05f,
                        displayShare = 0.05f,
                        displayPercent = 5,
                        shortName = "7d",
                        fullName = "7d",
                        showRemaining = false,
                    ),
                    ComposerFooterMetric.Cache(cacheAlert),
                    ComposerFooterMetric.Context(share = 0.90f, percent = 90, pending = false),
                ),
                model.metrics,
            )
        }
    }

    @Test
    fun `omits metrics when limit, cache alert, and context are absent without an info fallback`() {
        val model = buildComposerFooterModel(
            hostName = "Studio",
            projectFolder = "C:\\repos\\demo\\",
            tightestLimit = null,
            usage = null,
            promptCache = null,
        )

        assertEquals("Studio \u00B7 demo", model.placeLabel)
        assertTrue(model.metrics.isEmpty())
    }

    @Test
    fun `respects remaining plan display mode and pending context usage`() {
        val opusLimit = PlanLimit(
            window = "seven_day_opus",
            label = "Weekly \u00B7 Opus",
            usedPercent = 28.0,
            resetsAt = 2_000_000_000_000.0,
            state = PlanLimit.State.OK,
            observedAt = 1_999_000_000_000.0,
        )
        val tightest = CardWindow(
            limit = opusLimit,
            percent = 28,
            level = PlanLimitLevel.OK,
            reached = false,
        )

        withLocale("en") {
            val model = buildComposerFooterModel(
                hostName = "Studio",
                projectFolder = "/repos/kettu",
                tightestLimit = tightest,
                planDisplayMode = PlanLimitDisplayMode.LEFT,
                usage = SessionUsage(used = 0, size = 0, pending = true),
            )

            assertEquals(
                listOf(
                    ComposerFooterMetric.Limit(
                        usedShare = 0.28f,
                        displayShare = 0.72f,
                        displayPercent = 72,
                        shortName = "7d",
                        fullName = "Opus 7d",
                        showRemaining = true,
                    ),
                    ComposerFooterMetric.Context(share = 0f, percent = 0, pending = true),
                ),
                model.metrics,
            )
        }
    }

    @Test
    fun `formats short and full plan-limit window names for English and Simplified Chinese`() {
        val fiveHour = PlanLimit(window = "five_hour", label = "5-hour")
        val weekly = PlanLimit(window = "seven_day", label = "Weekly")
        val monthly = PlanLimit(window = "monthly", label = "Monthly")
        val annual = PlanLimit(window = "annual", label = "Annual")
        val scopedOpus = PlanLimit(window = "seven_day_opus", label = "Weekly \u00B7 Opus")

        withLocale("en") {
            assertEquals("5h", planLimitShortName(fiveHour))
            assertEquals("7d", planLimitShortName(weekly))
            assertEquals("30d", planLimitShortName(monthly))
            assertEquals("1y", planLimitShortName(annual))
            assertEquals("7d", planLimitShortName(scopedOpus))
            assertEquals("Opus 7d", planLimitBarName(scopedOpus))
        }

        withLocale("zh-CN") {
            assertEquals("5\u5C0F\u65F6", planLimitShortName(fiveHour))
            assertEquals("7\u5929", planLimitShortName(weekly))
            assertEquals("7\u5929", planLimitShortName(scopedOpus))
            assertEquals("Opus 7\u5929", planLimitBarName(scopedOpus))
        }
    }

    @Test
    fun `formats project name, scratch sessions, and empty project folder without duplicating host name`() {
        withLocale("en") {
            val namedProject = buildComposerFooterModel(
                hostName = "Workstation",
                projectFolder = "/srv/repos/internal-id",
                projectName = "Kettu Android",
                usage = null,
            )
            assertEquals("Workstation \u00B7 Kettu Android", namedProject.placeLabel)

            val scratchSession = buildComposerFooterModel(
                hostName = "Workstation",
                projectFolder = "/tmp/scratch-123",
                isScratch = true,
                usage = null,
            )
            assertEquals("Workstation \u00B7 No project", scratchSession.placeLabel)

            val blankFolder = buildComposerFooterModel(
                hostName = "Workstation",
                projectFolder = "",
                usage = null,
            )
            assertEquals("Workstation", blankFolder.placeLabel)
        }
    }

    @Test
    fun `progressive tier layout drops limit window label before clamping narrow widths`() {
        val tierWidths = listOf(
            ComposerFooterMetricsTier.FULL to 150,
            ComposerFooterMetricsTier.COMPACT_LIMIT to 118,
        )

        val wide = resolveComposerFooterTierPlan(
            totalWidthPx = 320,
            gapPx = 8,
            minLeadingWidthPx = 110,
            tierWidthsPx = tierWidths,
        )
        assertEquals(ComposerFooterMetricsTier.FULL, wide.tier)
        assertEquals(162, wide.leadingWidthPx)
        assertEquals(150, wide.trailingWidthPx)
        assertTrue(wide.leadingX + wide.leadingWidthPx + 8 <= wide.trailingX)

        val tight = resolveComposerFooterTierPlan(
            totalWidthPx = 240,
            gapPx = 8,
            minLeadingWidthPx = 110,
            tierWidthsPx = tierWidths,
        )
        assertEquals(ComposerFooterMetricsTier.COMPACT_LIMIT, tight.tier)
        assertEquals(114, tight.leadingWidthPx)
        assertEquals(118, tight.trailingWidthPx)
        assertTrue(tight.leadingX + tight.leadingWidthPx + 8 <= tight.trailingX)

        val extreme = resolveComposerFooterTierPlan(
            totalWidthPx = 80,
            gapPx = 8,
            minLeadingWidthPx = 110,
            tierWidthsPx = tierWidths,
        )
        assertEquals(ComposerFooterMetricsTier.COMPACT_LIMIT, extreme.tier)
        assertEquals(0, extreme.leadingWidthPx)
        assertEquals(80, extreme.trailingWidthPx)
        assertEquals(0, extreme.trailingX)
    }
}
