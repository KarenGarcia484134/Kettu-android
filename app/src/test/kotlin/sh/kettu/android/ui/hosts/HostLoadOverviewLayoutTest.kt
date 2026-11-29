package sh.kettu.android.ui.hosts

import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.HostLoad
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Unit tests for the 2x2 uniform computer load overview grid layout and metric card specs.
 */
class HostLoadOverviewLayoutTest {

    @Test
    fun `equalizes all four cards across both rows when Disk has extra throughput line and Network has no bar`() {
        val load = HostLoad(
            at = 1_764_000_000_000.0,
            cpu = HostLoad.Cpu(percent = 34.0, cores = 12.0),
            memory = HostLoad.Memory(used = 21.8e9, total = 32.0e9, state = HostLoad.MemoryState.PLENTY),
            disk = HostLoad.Disk(name = "Macintosh HD", free = 142e9, total = 994e9),
            io = HostLoad.Io(readPerSecond = 12.4e6, writePerSecond = 320e3),
            network = HostLoad.Network(receivePerSecond = 1.2e6, sendPerSecond = 84e3),
        )
        val cards = withLocale("en") { buildHostLoadOverviewCards(load) }
        assertEquals(4, cards.size)

        val result = runUniformGridMeasure(
            cards = cards,
            containerWidthDp = 340,
            density = 1f,
            fontScale = 1f,
        )

        val expectedCellWidth = 165 // (340 - 10) / 2
        val expectedMaxHeight = result.naturalHeights.max()

        // Disk has capacity + read/write lines + bar, so it is strictly taller than CPU/Memory/Network.
        assertTrue(result.naturalHeights[2] > result.naturalHeights[0])
        assertTrue(result.naturalHeights[2] > result.naturalHeights[3])

        // Every card across Row 1 and Row 2 gets the exact same width and height without clipping.
        result.measuredCards.forEachIndexed { index, card ->
            assertEquals(1, card.measureCalls, "Measurable $index must be measured exactly once")
            assertEquals(expectedCellWidth, card.measuredWidth)
            assertEquals(expectedMaxHeight, card.measuredHeight)
            assertTrue(card.measuredHeight >= result.naturalHeights[index])
        }

        // Verify consistent 10px horizontal and vertical spacing across both columns and rows.
        assertEquals(IntOffset(0, 0), result.placements[0])
        assertEquals(IntOffset(expectedCellWidth + 10, 0), result.placements[1])
        assertEquals(IntOffset(0, expectedMaxHeight + 10), result.placements[2])
        assertEquals(IntOffset(expectedCellWidth + 10, expectedMaxHeight + 10), result.placements[3])
        assertEquals(340, result.totalWidth)
        assertEquals(expectedMaxHeight * 2 + 10, result.totalHeight)
    }

    @Test
    fun `keeps all four cards equal when optional Disk, Disk IO, and Network metrics are missing`() {
        val sparseLoad = HostLoad(
            at = 1_764_000_000_000.0,
            cpu = HostLoad.Cpu(percent = 18.0, cores = 8.0),
            memory = HostLoad.Memory(used = 8.0e9, total = 16.0e9, state = HostLoad.MemoryState.UNKNOWN),
            disk = null,
            io = null,
            network = null,
        )
        val cards = withLocale("en") { buildHostLoadOverviewCards(sparseLoad) }
        assertEquals(4, cards.size)
        assertEquals("—", cards[2].primaryValue)
        assertEquals(listOf("Unavailable"), cards[2].detailLines)
        assertNull(cards[2].progress)
        assertEquals("—", cards[3].primaryValue)
        assertEquals(listOf("Idle"), cards[3].detailLines)
        assertNull(cards[3].progress)

        val result = runUniformGridMeasure(
            cards = cards,
            containerWidthDp = 340,
            density = 1f,
            fontScale = 1f,
        )

        // Row 1 (CPU/Memory with progress bars) is taller than Row 2 (Disk/Network without bars),
        // yet all four cells share the exact same unified height.
        assertTrue(result.naturalHeights[0] > result.naturalHeights[2])
        assertTrue(result.naturalHeights[0] > result.naturalHeights[3])

        val unifiedHeight = result.naturalHeights.max()
        result.measuredCards.forEach { card ->
            assertEquals(165, card.measuredWidth)
            assertEquals(unifiedHeight, card.measuredHeight)
        }
        assertEquals(unifiedHeight * 2 + 10, result.totalHeight)
    }

    @Test
    fun `grows all four cards cleanly without clipping on narrow screens when long lines wrap`() {
        val load = HostLoad(
            at = 1_764_000_000_000.0,
            cpu = HostLoad.Cpu(percent = 87.0, cores = 4.5),
            memory = HostLoad.Memory(used = 12.4e9, total = 16.0e9, state = HostLoad.MemoryState.TIGHT),
            disk = HostLoad.Disk(name = "External NVMe Storage", free = 142.5e9, total = 1000.0e9),
            io = HostLoad.Io(readPerSecond = 245.6e6, writePerSecond = 118.2e6),
            network = HostLoad.Network(receivePerSecond = 98.4e6, sendPerSecond = 41.2e6),
            container = true,
        )
        val cards = withLocale("en") { buildHostLoadOverviewCards(load) }
        assertEquals(listOf("4.5 cores · container"), cards[0].detailLines)

        val wide = runUniformGridMeasure(cards = cards, containerWidthDp = 400, density = 1f, fontScale = 1f)
        val narrow = runUniformGridMeasure(cards = cards, containerWidthDp = 240, density = 1f, fontScale = 1f)

        // Narrow viewport wraps multi-word disk/network text, growing every card uniformly.
        assertTrue(narrow.measuredCards[0].measuredHeight > wide.measuredCards[0].measuredHeight)
        val narrowHeight = narrow.naturalHeights.max()
        val narrowWidth = 115 // (240 - 10) / 2
        narrow.measuredCards.forEachIndexed { index, card ->
            assertEquals(narrowWidth, card.measuredWidth)
            assertEquals(narrowHeight, card.measuredHeight)
            assertTrue(card.measuredHeight >= narrow.naturalHeights[index])
        }
        // Columns never overlap on narrow screens.
        assertTrue(narrow.placements[0].x + narrowWidth + 10 <= narrow.placements[1].x)
        assertTrue(narrow.placements[2].x + narrowWidth + 10 <= narrow.placements[3].x)
    }

    @Test
    fun `scales all four cards uniformly under large system font scaling`() {
        val load = HostLoad(
            at = 1_764_000_000_000.0,
            cpu = HostLoad.Cpu(percent = 55.0, cores = 16.0),
            memory = HostLoad.Memory(used = 24.0e9, total = 64.0e9, state = HostLoad.MemoryState.PLENTY),
            disk = HostLoad.Disk(name = "Macintosh HD", free = 88.2e9, total = 512.0e9),
            io = HostLoad.Io(readPerSecond = 45.0e6, writePerSecond = 12.0e6),
            network = HostLoad.Network(receivePerSecond = 3.4e6, sendPerSecond = 910e3),
        )
        val cards = withLocale("en") { buildHostLoadOverviewCards(load) }

        val normal = runUniformGridMeasure(cards = cards, containerWidthDp = 340, density = 1f, fontScale = 1f)
        val largeFont = runUniformGridMeasure(cards = cards, containerWidthDp = 340, density = 1f, fontScale = 1.6f)
        val xLargeFont = runUniformGridMeasure(cards = cards, containerWidthDp = 340, density = 1f, fontScale = 2.0f)

        val normalH = normal.measuredCards.first().measuredHeight
        val largeH = largeFont.measuredCards.first().measuredHeight
        val xLargeH = xLargeFont.measuredCards.first().measuredHeight

        assertTrue(largeH > normalH, "Large system font should grow grid cell height")
        assertTrue(xLargeH > largeH, "Extra-large system font should grow grid cell height further")

        largeFont.measuredCards.forEachIndexed { index, card ->
            assertEquals(165, card.measuredWidth)
            assertEquals(largeH, card.measuredHeight)
            assertTrue(card.measuredHeight >= largeFont.naturalHeights[index])
        }
        xLargeFont.measuredCards.forEachIndexed { index, card ->
            assertEquals(165, card.measuredWidth)
            assertEquals(xLargeH, card.measuredHeight)
            assertTrue(card.measuredHeight >= xLargeFont.naturalHeights[index])
        }
    }

    @Test
    fun `handles odd pixel widths without giving columns unequal widths or overlapping`() {
        val plan = resolveUniformTwoByTwoGridLayout(
            containerWidthPx = 361,
            horizontalSpacingPx = 10,
            verticalSpacingPx = 10,
            naturalHeightsPx = listOf(96, 96, 128, 82),
        )

        assertEquals(361, plan.totalWidthPx)
        assertEquals(175, plan.cellWidthPx)
        assertEquals(128, plan.cellHeightPx)
        assertEquals(266, plan.totalHeightPx)
        assertEquals(4, plan.placements.size)
        assertTrue(plan.placements.all { it.width == 175 && it.height == 128 })
        assertEquals(0, plan.placements[0].x)
        assertEquals(186, plan.placements[1].x)
        assertEquals(361, plan.placements[1].x + plan.placements[1].width)
        assertTrue(plan.placements[1].x - (plan.placements[0].x + plan.placements[0].width) >= 10)
        assertEquals(138, plan.placements[2].y)
        assertEquals(138, plan.placements[3].y)
    }

    @Test
    fun `formats Disk read-write throughput in both English and Chinese locales`() {
        val load = HostLoad(
            at = 1_764_000_000_000.0,
            cpu = HostLoad.Cpu(percent = 12.0, cores = 8.0),
            memory = HostLoad.Memory(used = 4.0e9, total = 16.0e9),
            disk = HostLoad.Disk(name = "Data", free = 250.0e9, total = 1000.0e9),
            io = HostLoad.Io(readPerSecond = 12.4e6, writePerSecond = 320.0e3),
            network = HostLoad.Network(receivePerSecond = 500.0e3, sendPerSecond = 120.0e3),
        )

        val enCards = withLocale("en") { buildHostLoadOverviewCards(load) }
        assertEquals(listOf("Data · 1.0 TB", "R 12.4 MB/s · W 320 KB/s"), enCards[2].detailLines)

        val zhCards = withLocale("zh-CN") { buildHostLoadOverviewCards(load) }
        assertEquals(listOf("Data · 1.0 TB", "读 12.4 MB/s · 写 320 KB/s"), zhCards[2].detailLines)
    }

    private fun <T> withLocale(locale: String, block: () -> T): T {
        val previous = KettuStrings.currentLocale
        KettuStrings.currentLocale = locale
        return try {
            block()
        } finally {
            KettuStrings.currentLocale = previous
        }
    }

    private data class GridMeasureRun(
        val totalWidth: Int,
        val totalHeight: Int,
        val naturalHeights: List<Int>,
        val measuredCards: List<FakeTileMeasurable>,
        val placements: List<IntOffset>,
    )

    private fun runUniformGridMeasure(
        cards: List<HostLoadMetricCardSpec>,
        containerWidthDp: Int,
        density: Float,
        fontScale: Float,
    ): GridMeasureRun {
        val policy = uniformTwoByTwoGridMeasurePolicy(
            horizontalSpacing = 10.dp,
            verticalSpacing = 10.dp,
        )
        val scope = FakeMeasureScope(density = density, fontScale = fontScale)
        val measurables = cards.map { spec ->
            FakeTileMeasurable(spec = spec, density = density, fontScale = fontScale)
        }
        val containerWidthPx = (containerWidthDp * density).roundToInt()
        val cellWidthPx = resolveUniformTwoByTwoCellWidth(
            containerWidthPx = containerWidthPx,
            horizontalSpacingPx = (10 * density).roundToInt(),
        )
        val naturalHeights = measurables.map { it.maxIntrinsicHeight(cellWidthPx) }

        val measureResult = with(policy) {
            scope.measure(
                measurables = measurables,
                constraints = Constraints(
                    minWidth = containerWidthPx,
                    maxWidth = containerWidthPx,
                    minHeight = 0,
                    maxHeight = Constraints.Infinity,
                ),
            )
        }
        measureResult.placeChildren()

        // Also confirm MeasurePolicy's intrinsic height matches the measured total height.
        val intrinsicHeight = with(policy) {
            scope.maxIntrinsicHeight(measurables, containerWidthPx)
        }
        assertEquals(measureResult.height, intrinsicHeight)

        return GridMeasureRun(
            totalWidth = measureResult.width,
            totalHeight = measureResult.height,
            naturalHeights = naturalHeights,
            measuredCards = measurables,
            placements = measurables.map { it.placedAt },
        )
    }

    /**
     * Simulates a [LoadMetricMiniTile] measurable whose intrinsic height responds realistically
     * to width-driven text wrapping (maxLines = 2), extra detail lines, optional progress bar,
     * and system font scaling, while enforcing Compose's single-measure contract.
     */
    private class FakeTileMeasurable(
        private val spec: HostLoadMetricCardSpec,
        private val density: Float,
        private val fontScale: Float,
    ) : Measurable {
        override val parentData: Any? = null

        var measureCalls: Int = 0
            private set
        var measuredWidth: Int = 0
            private set
        var measuredHeight: Int = 0
            private set
        var placedAt: IntOffset = IntOffset.Zero
            private set

        override fun minIntrinsicWidth(height: Int): Int = (80 * density).roundToInt()

        override fun maxIntrinsicWidth(height: Int): Int = (180 * density).roundToInt()

        override fun minIntrinsicHeight(width: Int): Int = estimateHeight(width)

        override fun maxIntrinsicHeight(width: Int): Int = estimateHeight(width)

        override fun measure(constraints: Constraints): Placeable {
            measureCalls++
            check(measureCalls == 1) { "measure() may not be called multiple times on the same Measurable" }
            val w = constraints.maxWidth
            val h = if (constraints.hasFixedHeight) {
                constraints.maxHeight
            } else {
                estimateHeight(w).coerceIn(constraints.minHeight, constraints.maxHeight)
            }
            measuredWidth = w
            measuredHeight = h
            return object : Placeable() {
                init {
                    measuredSize = androidx.compose.ui.unit.IntSize(w, h)
                }

                override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

                override fun placeAt(
                    position: IntOffset,
                    zIndex: Float,
                    layerBlock: (androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit)?,
                ) {
                    placedAt = position
                }
            }
        }

        private fun estimateHeight(totalWidthPx: Int): Int {
            val padPx = (10f * density).roundToInt()
            val innerWidthPx = (totalWidthPx - padPx * 2).coerceAtLeast(1)
            val gapPx = (4f * density).roundToInt()

            val iconHeightPx = (14f * density).roundToInt()
            val tagLineHeightPx = ceil(14f * density * fontScale).toInt()
            val headerHeightPx = maxOf(iconHeightPx, tagLineHeightPx)

            val primaryCharWidthPx = 9.5f * density * fontScale
            val primaryLines = wrappedLineCount(spec.primaryValue, innerWidthPx, primaryCharWidthPx, maxLines = 2)
            val primaryHeightPx = primaryLines * ceil(22f * density * fontScale).toInt()

            val detailCharWidthPx = 6.2f * density * fontScale
            val detailHeights = spec.detailLines.map { line ->
                val lineCount = wrappedLineCount(line, innerWidthPx, detailCharWidthPx, maxLines = 2)
                lineCount * tagLineHeightPx
            }

            val topSectionItems = 2 + detailHeights.size
            val topSectionHeight = headerHeightPx + primaryHeightPx + detailHeights.sum() +
                (topSectionItems - 1) * gapPx

            val progressHeight = if (spec.progress != null) {
                (6f * density).roundToInt() + (4f * density).roundToInt()
            } else {
                0
            }

            return padPx * 2 + topSectionHeight + progressHeight
        }

        private fun wrappedLineCount(
            text: String,
            availableWidthPx: Int,
            charWidthPx: Float,
            maxLines: Int,
        ): Int {
            val estimatedWidth = text.length * charWidthPx
            val needed = ceil(estimatedWidth / availableWidthPx.toFloat()).toInt().coerceAtLeast(1)
            return needed.coerceAtMost(maxLines)
        }
    }

    private class FakeMeasureScope(
        override val density: Float,
        override val fontScale: Float,
        override val layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) : MeasureScope {
        override fun layout(
            width: Int,
            height: Int,
            alignmentLines: Map<AlignmentLine, Int>,
            rulers: (androidx.compose.ui.layout.RulerScope.() -> Unit)?,
            placementBlock: Placeable.PlacementScope.() -> Unit,
        ): MeasureResult = object : MeasureResult {
            override val width: Int = width
            override val height: Int = height
            override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines
            override fun placeChildren() {
                val placementScope = object : Placeable.PlacementScope() {
                    override val parentWidth: Int = width
                    override val parentLayoutDirection: LayoutDirection = layoutDirection
                }
                placementScope.placementBlock()
            }
        }
    }
}
