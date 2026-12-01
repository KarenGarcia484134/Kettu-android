package sh.kettu.android.ui.usage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.BreakdownRow
import sh.kettu.kit.model.DayTotal
import sh.kettu.kit.model.ModelUsage
import sh.kettu.kit.model.RestRow
import sh.kettu.kit.model.TokenParts
import sh.kettu.kit.model.UsageCalendar
import sh.kettu.kit.model.UsageMetric
import sh.kettu.kit.model.UsageScope
import sh.kettu.kit.model.UsageSummary

/**
 * Unit tests verifying usage breakdown metrics, donut slices, heatmap levels, and overview cost
 * resolution never mix dollar costs with token counts when pricing data is missing.
 */
class UsageBreakdownMetricsTest {

    private fun withLocale(locale: String, block: () -> Unit) {
        val previous = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = locale
            block()
        } finally {
            KettuStrings.currentLocale = previous
        }
    }

    @Test
    fun `agent breakdown in cost mode excludes unpriced token counts from totals, shares, bars, and donut`() {
        val rows = listOf(
            BreakdownRow(key = "antigravity", total = 66_900, value = 0.16),
            BreakdownRow(key = "pi", total = 272_700, value = 0.01),
            BreakdownRow(key = "claude-code", total = 104_200, value = null),
        )

        val metrics = computeBreakdownMetrics(rows, UsageMetric.COST, UsageScope.COMPUTER)

        assertEquals(UsageMetric.Kind.COST, metrics.kind)
        assertEquals(0.17, metrics.knownTotal, 1e-9)
        assertEquals(0.16, metrics.knownMax, 1e-9)
        assertEquals(2, metrics.pricedRowCount)
        assertEquals(1, metrics.unpricedRowCount)
        assertTrue(metrics.hasPartialCostCoverage)
        assertFalse(metrics.hasNoCostData)

        val antigravity = metrics.entries[0]
        val pi = metrics.entries[1]
        val claude = metrics.entries[2]

        assertFalse(antigravity.isUnpriced)
        assertEquals(0.16 / 0.17, antigravity.share!!, 1e-6)
        assertEquals((0.16 / 0.17).toFloat(), antigravity.barRelativeToTotal, 1e-5f)

        assertFalse(pi.isUnpriced)
        assertEquals(0.01 / 0.17, pi.share!!, 1e-6)
        assertEquals((0.01 / 0.17).toFloat(), pi.barRelativeToTotal, 1e-5f)

        assertEquals(1.0, antigravity.share!! + pi.share!!, 1e-9)

        assertTrue(claude.isUnpriced)
        assertNull(claude.metricValue)
        assertNull(claude.share)
        assertEquals(0f, claude.barRelativeToMax)
        assertEquals(0f, claude.barRelativeToTotal)

        val slices = computeDonutSlices(metrics)
        assertEquals(2, slices.size)
        assertEquals(listOf("antigravity", "pi"), slices.map { it.key })
        assertEquals(listOf(0, 1), slices.map { it.rowIndex })
        assertEquals(360f, slices.sumOf { it.sweepDegrees.toDouble() }.toFloat(), 1e-3f)

        withLocale("en") {
            assertEquals("$0.16", formatBreakdownPrimaryValue(antigravity, UsageMetric.COST, UsageScope.COMPUTER))
            assertEquals("$0.01", formatBreakdownPrimaryValue(pi, UsageMetric.COST, UsageScope.COMPUTER))
            assertEquals("Unpriced", formatBreakdownPrimaryValue(claude, UsageMetric.COST, UsageScope.COMPUTER))
            assertEquals("94% · 66.9K tokens", formatBreakdownAgentMeta(antigravity, metrics.kind))
            assertEquals("6% · 272.7K tokens", formatBreakdownAgentMeta(pi, metrics.kind))
            assertEquals("— · 104.2K tokens", formatBreakdownAgentMeta(claude, metrics.kind))
        }

        withLocale("zh-CN") {
            assertEquals("未定价", formatBreakdownPrimaryValue(claude, UsageMetric.COST, UsageScope.COMPUTER))
            assertEquals("估算费用", formatMetricBadgeLabel(UsageMetric.COST, UsageScope.COMPUTER))
        }
    }

    @Test
    fun `model breakdown in cost mode computes shares and bar widths strictly from priced models`() {
        val rows = listOf(
            BreakdownRow(key = "gpt-6-astra", name = "gpt-6-astra", total = 461_900_000, value = 1686.0),
            BreakdownRow(key = "gpt-6.2-sol", name = "gpt-6.2-sol", total = 892_400_000, value = 170.5),
            BreakdownRow(key = "codex-auto-review", name = "codex-auto-review", total = 19_000_000, value = null),
        )

        val metrics = computeBreakdownMetrics(rows, UsageMetric.COST, UsageScope.COMPUTER)

        assertEquals(1856.5, metrics.knownTotal, 1e-9)
        assertEquals(1686.0, metrics.knownMax, 1e-9)
        assertTrue(metrics.hasPartialCostCoverage)
        assertFalse(metrics.hasNoCostData)

        val astra = metrics.entries[0]
        val sol = metrics.entries[1]
        val review = metrics.entries[2]

        assertEquals("91%", formatBreakdownShare(astra.share))
        assertEquals(1f, astra.barRelativeToMax, 1e-5f)

        assertEquals("9%", formatBreakdownShare(sol.share))
        assertEquals((170.5 / 1686.0).toFloat(), sol.barRelativeToMax, 1e-5f)

        assertTrue(review.isUnpriced)
        assertEquals("—", formatBreakdownShare(review.share))
        assertEquals(0f, review.barRelativeToMax)
        assertEquals(0f, review.barRelativeToTotal)
    }

    @Test
    fun `token mode computes uniform shares across both priced and unpriced items`() {
        val summary = UsageSummary(
            models = listOf(
                ModelUsage(
                    agentId = "antigravity",
                    model = "model-a",
                    parts = TokenParts(input = 50_000, output = 16_900, cost = 0.16),
                ),
                ModelUsage(
                    agentId = "pi",
                    model = "model-b",
                    parts = TokenParts(input = 200_000, output = 72_700, cost = 0.01),
                ),
                ModelUsage(
                    agentId = "claude-code",
                    model = "unpriced-model",
                    parts = TokenParts(input = 80_000, output = 24_200, cost = null, unpricedTokens = 104_200),
                ),
            ),
        )

        val agentRows = UsageCalendar.agentRows(summary, agent = null, metric = UsageMetric.TOKENS, scope = UsageScope.COMPUTER)
        val metrics = computeBreakdownMetrics(
            rows = agentRows,
            metric = UsageMetric.TOKENS,
            scope = UsageScope.COMPUTER,
            hasUnpricedTokensInScope = true,
        )

        assertEquals(UsageMetric.Kind.TOKENS, metrics.kind)
        assertEquals(443_800.0, metrics.knownTotal, 1e-9)
        assertEquals(272_700.0, metrics.knownMax, 1e-9)
        assertEquals(3, metrics.pricedRowCount)
        assertEquals(0, metrics.unpricedRowCount)
        assertFalse(metrics.hasPartialCostCoverage)
        assertFalse(metrics.hasNoCostData)
        assertTrue(metrics.entries.none { it.isUnpriced })
        assertEquals(1.0, metrics.entries.sumOf { it.share!! }, 1e-9)

        val slices = computeDonutSlices(metrics)
        assertEquals(3, slices.size)
        assertEquals(360f, slices.sumOf { it.sweepDegrees.toDouble() }.toFloat(), 1e-3f)

        // Token mode should not repeat token counts inside secondary agent metadata.
        val top = metrics.entries[0]
        assertEquals("pi", top.row.key)
        assertEquals("61%", formatBreakdownAgentMeta(top, metrics.kind))
        assertEquals("272.7K", formatBreakdownPrimaryValue(top, UsageMetric.TOKENS, UsageScope.COMPUTER))
    }

    @Test
    fun `token mode uses row total even when BreakdownRow value is null`() {
        val rows = listOf(
            BreakdownRow(key = "a", total = 1_000, value = null),
            BreakdownRow(key = "b", total = 3_000, value = 3_000.0),
        )

        val metrics = computeBreakdownMetrics(rows, UsageMetric.TOKENS, UsageScope.COMPUTER)

        assertEquals(4_000.0, metrics.knownTotal, 1e-9)
        assertEquals(0.25, metrics.entries[0].share!!, 1e-9)
        assertEquals(0.75, metrics.entries[1].share!!, 1e-9)
        assertFalse(metrics.entries[0].isUnpriced)
    }

    @Test
    fun `cost mode handles all unpriced items without NaN or donut slices`() {
        val rows = listOf(
            BreakdownRow(key = "agent-a", total = 500_000, value = null),
            BreakdownRow(key = "agent-b", total = 250_000, value = null),
        )

        val metrics = computeBreakdownMetrics(rows, UsageMetric.COST, UsageScope.COMPUTER)

        assertEquals(0.0, metrics.knownTotal, 1e-9)
        assertEquals(0.0, metrics.knownMax, 1e-9)
        assertEquals(0, metrics.pricedRowCount)
        assertEquals(2, metrics.unpricedRowCount)
        assertTrue(metrics.hasNoCostData)
        assertFalse(metrics.hasPartialCostCoverage)
        assertTrue(metrics.entries.all { it.isUnpriced && it.share == null && it.barRelativeToMax == 0f && it.barRelativeToTotal == 0f })
        assertTrue(computeDonutSlices(metrics).isEmpty())
    }

    @Test
    fun `partial coverage flag activates when scope has unpriced tokens inside partially priced rows`() {
        val summary = UsageSummary(
            models = listOf(
                ModelUsage(
                    agentId = "codex",
                    model = "gpt-5",
                    parts = TokenParts(input = 100_000, cost = 10.0),
                ),
                ModelUsage(
                    agentId = "codex",
                    model = "codex-auto-review",
                    parts = TokenParts(input = 500_000, cost = null, unpricedTokens = 500_000),
                ),
            ),
        )

        val agentRows = UsageCalendar.agentRows(summary, agent = null, metric = UsageMetric.COST, scope = UsageScope.COMPUTER)
        assertEquals(1, agentRows.size)
        assertEquals(10.0, agentRows.single().value!!, 1e-9)

        val metrics = computeBreakdownMetrics(
            rows = agentRows,
            metric = UsageMetric.COST,
            scope = UsageScope.COMPUTER,
            hasUnpricedTokensInScope = true,
        )

        assertTrue(metrics.hasPartialCostCoverage)
        assertFalse(metrics.hasNoCostData)
        assertEquals(1.0, metrics.entries.single().share!!, 1e-9)
    }

    @Test
    fun `requests and turns modes never fall back to token counts`() {
        val rows = listOf(
            BreakdownRow(key = "a", total = 100_000, value = 20.0),
            BreakdownRow(key = "b", total = 900_000, value = null),
        )

        val reqMetrics = computeBreakdownMetrics(rows, UsageMetric.REQUESTS, UsageScope.COMPUTER)
        assertEquals(UsageMetric.Kind.REQUESTS, reqMetrics.kind)
        assertEquals(20.0, reqMetrics.knownTotal, 1e-9)
        assertEquals(1.0, reqMetrics.entries[0].share!!, 1e-9)
        assertEquals(0.0, reqMetrics.entries[1].share!!, 1e-9)
        assertEquals(0f, reqMetrics.entries[1].barRelativeToMax)

        val turnMetrics = computeBreakdownMetrics(rows, UsageMetric.REQUESTS, UsageScope.KETTU)
        assertEquals(UsageMetric.Kind.TURNS, turnMetrics.kind)
        assertEquals(20.0, turnMetrics.knownTotal, 1e-9)
    }

    @Test
    fun `folded remainder formatting labels unpriced cost rows instead of showing tokens`() {
        val unpricedRest = RestRow(count = 3, total = 450_000, value = null)
        val pricedRest = RestRow(count = 2, total = 120_000, value = 4.25)

        withLocale("en") {
            assertEquals("Unpriced", formatBreakdownRestValue(unpricedRest, UsageMetric.COST, UsageScope.COMPUTER))
            assertEquals("$4.25", formatBreakdownRestValue(pricedRest, UsageMetric.COST, UsageScope.COMPUTER))
            assertEquals("450.0K", formatBreakdownRestValue(unpricedRest, UsageMetric.TOKENS, UsageScope.COMPUTER))
            assertEquals("0", formatBreakdownRestValue(unpricedRest, UsageMetric.REQUESTS, UsageScope.COMPUTER))
        }

        withLocale("zh-CN") {
            assertEquals("未定价", formatBreakdownRestValue(unpricedRest, UsageMetric.COST, UsageScope.COMPUTER))
        }
    }

    @Test
    fun `tiny positive shares format as less than 1 percent and non-finite costs are treated as unpriced`() {
        val rows = listOf(
            BreakdownRow(key = "big", total = 1_000_000, value = 1000.0),
            BreakdownRow(key = "tiny", total = 1_000, value = 0.01),
            BreakdownRow(key = "zero-priced", total = 5_000, value = 0.0),
            BreakdownRow(key = "nan-cost", total = 2_000_000, value = Double.NaN),
        )

        val metrics = computeBreakdownMetrics(rows, UsageMetric.COST, UsageScope.COMPUTER)

        assertEquals(1000.01, metrics.knownTotal, 1e-9)
        assertEquals("100%", formatBreakdownShare(metrics.entries[0].share))
        assertEquals("<1%", formatBreakdownShare(metrics.entries[1].share))
        assertEquals("0%", formatBreakdownShare(metrics.entries[2].share))
        assertFalse(metrics.entries[2].isUnpriced)
        assertEquals(0f, metrics.entries[2].barRelativeToMax)
        assertTrue(metrics.entries[3].isUnpriced)
        assertEquals("—", formatBreakdownShare(metrics.entries[3].share))
        assertEquals(2, computeDonutSlices(metrics).size)
    }

    @Test
    fun `heatmap levels in cost mode treat unpriced days as zero instead of token counts`() {
        val days = listOf(
            DayTotal(day = 1.0, total = 10_000, parts = TokenParts(input = 10_000, cost = 1.0)),
            DayTotal(day = 2.0, total = 20_000, parts = TokenParts(input = 20_000, cost = 2.0)),
            DayTotal(day = 3.0, total = 30_000, parts = TokenParts(input = 30_000, cost = 5.0)),
            DayTotal(day = 4.0, total = 40_000, parts = TokenParts(input = 40_000, cost = 10.0)),
            DayTotal(day = 5.0, total = 50_000, parts = TokenParts(input = 50_000, cost = 20.0)),
            DayTotal(day = 6.0, total = 5_000_000, parts = TokenParts(input = 5_000_000, cost = null, unpricedTokens = 5_000_000)),
        )

        val costLevels = computeHeatLevels(days, UsageMetric.COST, UsageScope.COMPUTER)
        // Priced days span quartiles 1..4 while the unpriced 5M-token day stays at 0 instead of dominating as 4.
        assertEquals(listOf(1, 1, 2, 3, 4, 0), costLevels)

        val tokenLevels = computeHeatLevels(days, UsageMetric.TOKENS, UsageScope.COMPUTER)
        assertEquals(4, tokenLevels[5])
    }

    @Test
    fun `overview cost resolution never borrows global rangeTotal cost for filtered or loaded unpriced summaries`() {
        // Filtered by an unpriced agent: must remain null instead of borrowing global $250.
        assertNull(
            resolveOverviewCost(
                partsCost = null,
                figuresTokens = 100_000,
                rangeTotalCost = 250.0,
                hasAgentFilter = true,
                scope = UsageScope.COMPUTER,
            ),
        )

        // Kettu-only scope with no cost: must remain null.
        assertNull(
            resolveOverviewCost(
                partsCost = null,
                figuresTokens = 0,
                rangeTotalCost = 250.0,
                hasAgentFilter = false,
                scope = UsageScope.KETTU,
            ),
        )

        // Loaded summary with unpriced tokens only: must remain null.
        assertNull(
            resolveOverviewCost(
                partsCost = null,
                figuresTokens = 50_000,
                rangeTotalCost = 250.0,
                hasAgentFilter = false,
                scope = UsageScope.COMPUTER,
            ),
        )

        // Unfiltered computer scope before summary day rows arrive: fallback is allowed.
        assertEquals(
            250.0,
            resolveOverviewCost(
                partsCost = null,
                figuresTokens = 0,
                rangeTotalCost = 250.0,
                hasAgentFilter = false,
                scope = UsageScope.COMPUTER,
            ),
        )
    }

    @Test
    fun `new usage breakdown localization keys resolve cleanly in English and Simplified Chinese`() {
        withLocale("en") {
            assertEquals("Est. cost", formatMetricBadgeLabel(UsageMetric.COST, UsageScope.COMPUTER))
            assertEquals("Tokens", formatMetricBadgeLabel(UsageMetric.TOKENS, UsageScope.COMPUTER))
            assertEquals("Requests", formatMetricBadgeLabel(UsageMetric.REQUESTS, UsageScope.COMPUTER))
            assertEquals("Turns", formatMetricBadgeLabel(UsageMetric.REQUESTS, UsageScope.KETTU))
            assertEquals("Unpriced", KettuStrings.t("Unpriced"))
            assertEquals(
                "Shares reflect known estimated cost only; unpriced usage is excluded.",
                KettuStrings.t("Shares reflect known estimated cost only; unpriced usage is excluded."),
            )
            assertEquals(
                "No pricing data for these items. Switch to Tokens to compare shares.",
                KettuStrings.t("No pricing data for these items. Switch to Tokens to compare shares."),
            )
        }

        withLocale("zh-CN") {
            assertEquals("估算费用", formatMetricBadgeLabel(UsageMetric.COST, UsageScope.COMPUTER))
            assertEquals("Token", formatMetricBadgeLabel(UsageMetric.TOKENS, UsageScope.COMPUTER))
            assertEquals("请求", formatMetricBadgeLabel(UsageMetric.REQUESTS, UsageScope.COMPUTER))
            assertEquals("轮数", formatMetricBadgeLabel(UsageMetric.REQUESTS, UsageScope.KETTU))
            assertEquals("未定价", KettuStrings.t("Unpriced"))
            assertEquals(
                "占比仅基于已知估算费用，未定价用量不计入。",
                KettuStrings.t("Shares reflect known estimated cost only; unpriced usage is excluded."),
            )
            assertEquals(
                "当前条目暂无定价数据，可切换为 Token 查看占比。",
                KettuStrings.t("No pricing data for these items. Switch to Tokens to compare shares."),
            )
        }
    }
}
