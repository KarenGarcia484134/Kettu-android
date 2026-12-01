package sh.kettu.android.ui.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.OutputSpeed
import sh.kettu.kit.model.SessionUsage

/**
 * Unit tests for composer footer slot ordering, metric ordering, host/project formatting,
 * and narrow-screen layout placement.
 */
class ComposerFooterTest {

    @Test
    fun `places host and project on the left and usage metrics on the right`() {
        val speed = OutputSpeed(
            last = OutputSpeed.Sample(tokens = 120, ms = 2_000.0),
            turn = OutputSpeed.Totals(tokens = 120, ms = 2_000.0, requests = 1),
            session = OutputSpeed.Totals(tokens = 120, ms = 2_000.0, requests = 1),
        )
        val model = buildComposerFooterModel(
            hostName = "MacBook Pro",
            projectFolder = "/Users/dev/workspace/kettu-android",
            limitRatios = listOf(0.42f, 0.78f),
            usage = SessionUsage(used = 64_000, size = 200_000),
            outputSpeed = speed,
        )

        assertEquals(
            listOf(ComposerFooterSlot.PLACE, ComposerFooterSlot.METRICS),
            model.slots,
        )
        assertEquals("MacBook Pro · kettu-android", model.placeLabel)
        assertEquals(
            listOf(
                ComposerFooterMetric.Speed(60),
                ComposerFooterMetric.Limits(listOf(0.42f, 0.78f)),
                ComposerFooterMetric.Context(share = 0.32f, percent = 32),
            ),
            model.metrics,
        )
    }

    @Test
    fun `falls back to info icon when context usage is absent and omits non-positive speed`() {
        val zeroSpeed = OutputSpeed(
            last = OutputSpeed.Sample(tokens = 0, ms = 1_000.0),
            turn = OutputSpeed.Totals(tokens = 0, ms = 1_000.0, requests = 1),
            session = OutputSpeed.Totals(tokens = 0, ms = 1_000.0, requests = 1),
        )
        val model = buildComposerFooterModel(
            hostName = "Studio",
            projectFolder = "C:\\repos\\demo\\",
            limitRatios = emptyList(),
            usage = null,
            outputSpeed = zeroSpeed,
        )

        assertEquals("Studio · demo", model.placeLabel)
        assertEquals(listOf(ComposerFooterMetric.Info), model.metrics)
    }

    @Test
    fun `formats project name, scratch sessions, and empty project folder without duplicating host name`() {
        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "en"

            val namedProject = buildComposerFooterModel(
                hostName = "Workstation",
                projectFolder = "/srv/repos/internal-id",
                projectName = "Kettu Android",
                limitRatios = emptyList(),
                usage = null,
                outputSpeed = null,
            )
            assertEquals("Workstation · Kettu Android", namedProject.placeLabel)

            val scratchSession = buildComposerFooterModel(
                hostName = "Workstation",
                projectFolder = "/tmp/scratch-123",
                isScratch = true,
                limitRatios = emptyList(),
                usage = null,
                outputSpeed = null,
            )
            assertEquals("Workstation · No project", scratchSession.placeLabel)

            val blankFolder = buildComposerFooterModel(
                hostName = "Workstation",
                projectFolder = "",
                limitRatios = emptyList(),
                usage = null,
                outputSpeed = null,
            )
            assertEquals("Workstation", blankFolder.placeLabel)
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun `normal viewport keeps full metrics right-aligned while leading label takes remaining width`() {
        val plan = resolveComposerFooterLayout(
            totalWidthPx = 324,
            gapPx = 8,
            minLeadingWidthPx = 72,
            fullTrailingWidthPx = 134,
            compactTrailingWidthPx = 74,
            hasSpeed = true,
        )

        assertTrue(plan.showSpeed)
        assertEquals(0, plan.leadingX)
        assertEquals(182, plan.leadingWidthPx)
        assertEquals(190, plan.trailingX)
        assertEquals(134, plan.trailingWidthPx)
        assertTrue(plan.leadingX + plan.leadingWidthPx + 8 <= plan.trailingX)
    }

    @Test
    fun `narrow viewport drops secondary TPS first so primary metrics and leading label do not overlap`() {
        val plan = resolveComposerFooterLayout(
            totalWidthPx = 200,
            gapPx = 8,
            minLeadingWidthPx = 72,
            fullTrailingWidthPx = 140,
            compactTrailingWidthPx = 76,
            hasSpeed = true,
        )

        assertFalse(plan.showSpeed)
        assertEquals(0, plan.leadingX)
        assertEquals(116, plan.leadingWidthPx)
        assertEquals(124, plan.trailingX)
        assertEquals(76, plan.trailingWidthPx)
        assertTrue(plan.leadingX + plan.leadingWidthPx + 8 <= plan.trailingX)
    }

    @Test
    fun `extreme narrow width clamps trailing width without negative leading width`() {
        val plan = resolveComposerFooterLayout(
            totalWidthPx = 60,
            gapPx = 8,
            minLeadingWidthPx = 72,
            fullTrailingWidthPx = 140,
            compactTrailingWidthPx = 80,
            hasSpeed = true,
        )

        assertFalse(plan.showSpeed)
        assertEquals(0, plan.leadingWidthPx)
        assertEquals(60, plan.trailingWidthPx)
        assertEquals(0, plan.trailingX)
    }

    @Test
    fun `places prompt cache indicator immediately beside context usage`() {
        val cache = PromptCacheFooterIndicator(
            label = "Cache 92% \u00B7 4:12",
            compactLabel = "92% \u00B7 4:12",
            contentDescription = "Prompt cache: 92% hit \u00B7 4:12",
            iconKind = PromptCacheIconKind.TIMER,
            tone = PromptCacheTone.NEUTRAL,
            hasCountdown = true,
        )
        val model = buildComposerFooterModel(
            hostName = "Studio",
            projectFolder = "/repos/kettu",
            limitRatios = listOf(0.3f),
            usage = SessionUsage(used = 62_000, size = 100_000),
            outputSpeed = OutputSpeed(
                last = OutputSpeed.Sample(tokens = 80, ms = 1_000.0),
                turn = OutputSpeed.Totals(tokens = 80, ms = 1_000.0, requests = 1),
                session = OutputSpeed.Totals(tokens = 80, ms = 1_000.0, requests = 1),
            ),
            promptCache = cache,
        )

        assertEquals(
            listOf(
                ComposerFooterMetric.Speed(80),
                ComposerFooterMetric.Limits(listOf(0.3f)),
                ComposerFooterMetric.Cache(cache),
                ComposerFooterMetric.Context(share = 0.62f, percent = 62),
            ),
            model.metrics,
        )
    }

    @Test
    fun `progressive tier layout drops speed first, then compacts cache, then drops cache on narrow screens`() {
        val tierWidths = listOf(
            ComposerFooterMetricsTier.FULL to 260,
            ComposerFooterMetricsTier.NO_SPEED to 200,
            ComposerFooterMetricsTier.COMPACT_CACHE to 150,
            ComposerFooterMetricsTier.NO_CACHE to 90,
        )

        val wide = resolveComposerFooterTierPlan(
            totalWidthPx = 360,
            gapPx = 8,
            minLeadingWidthPx = 72,
            tierWidthsPx = tierWidths,
        )
        assertEquals(ComposerFooterMetricsTier.FULL, wide.tier)
        assertEquals(92, wide.leadingWidthPx)
        assertTrue(wide.leadingX + wide.leadingWidthPx + 8 <= wide.trailingX)

        val medium = resolveComposerFooterTierPlan(
            totalWidthPx = 300,
            gapPx = 8,
            minLeadingWidthPx = 72,
            tierWidthsPx = tierWidths,
        )
        assertEquals(ComposerFooterMetricsTier.NO_SPEED, medium.tier)
        assertEquals(92, medium.leadingWidthPx)
        assertTrue(medium.leadingX + medium.leadingWidthPx + 8 <= medium.trailingX)

        val compact = resolveComposerFooterTierPlan(
            totalWidthPx = 240,
            gapPx = 8,
            minLeadingWidthPx = 72,
            tierWidthsPx = tierWidths,
        )
        assertEquals(ComposerFooterMetricsTier.COMPACT_CACHE, compact.tier)
        assertEquals(82, compact.leadingWidthPx)
        assertTrue(compact.leadingX + compact.leadingWidthPx + 8 <= compact.trailingX)

        val ultraNarrow = resolveComposerFooterTierPlan(
            totalWidthPx = 180,
            gapPx = 8,
            minLeadingWidthPx = 72,
            tierWidthsPx = tierWidths,
        )
        assertEquals(ComposerFooterMetricsTier.NO_CACHE, ultraNarrow.tier)
        assertEquals(82, ultraNarrow.leadingWidthPx)
        assertTrue(ultraNarrow.leadingX + ultraNarrow.leadingWidthPx + 8 <= ultraNarrow.trailingX)

        val extreme = resolveComposerFooterTierPlan(
            totalWidthPx = 70,
            gapPx = 8,
            minLeadingWidthPx = 72,
            tierWidthsPx = tierWidths,
        )
        assertEquals(ComposerFooterMetricsTier.NO_CACHE, extreme.tier)
        assertEquals(0, extreme.leadingWidthPx)
        assertEquals(70, extreme.trailingWidthPx)
    }
}
