package sh.kettu.android.ui.composer

import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.ceil
import kotlin.math.min

/**
 * Unit tests for Session Info project path formatting, Windows backslash break insertion,
 * and non-overlapping InfoKeyValRow layout behavior on narrow screens.
 */
class SessionInfoMetadataTest {

    @Test
    fun `formats Windows, UNC, POSIX, root, and edge-case project paths cleanly`() {
        assertEquals(
            "C:\\Users\\dev\\Documents\\Workspace\\kettu-project\\services",
            formatSessionInfoProjectPath(
                "C:\\Users\\dev\\Documents\\Workspace\\kettu-project\\services",
            ),
        )
        assertEquals(
            "C:\\Users\\dev\\Documents\\Workspace\\kettu-project\\services",
            formatSessionInfoProjectPath(
                "  C:\\Users\\dev\\Documents\\Workspace\\kettu-project\\services\\\\  ",
            ),
        )
        assertEquals("C:\\", formatSessionInfoProjectPath("C:\\"))
        assertEquals("C:\\", formatSessionInfoProjectPath("C:\\\\\\"))
        assertEquals("D:/", formatSessionInfoProjectPath("D:///"))
        assertEquals("C:", formatSessionInfoProjectPath("C:"))
        assertEquals(
            "\\\\fileserver\\repos\\kettu",
            formatSessionInfoProjectPath("\\\\fileserver\\repos\\kettu\\"),
        )
        assertEquals("\\\\", formatSessionInfoProjectPath("\\\\"))
        assertEquals("\\", formatSessionInfoProjectPath("\\"))
        assertEquals(
            "C:/Users/dev\\workspace/app",
            formatSessionInfoProjectPath("C:/Users/dev\\workspace/app/"),
        )
        assertEquals(
            "/Users/dev/DevProjects/KettuAI/android",
            formatSessionInfoProjectPath("/Users/dev/DevProjects/KettuAI/android"),
        )
        assertEquals(
            "/Users/dev/DevProjects/KettuAI/android",
            formatSessionInfoProjectPath("/Users/dev/DevProjects/KettuAI/android///"),
        )
        assertEquals("/", formatSessionInfoProjectPath("/"))
        assertEquals("/", formatSessionInfoProjectPath("///"))
        assertEquals("kettu-android", formatSessionInfoProjectPath("kettu-android/"))
        assertEquals("", formatSessionInfoProjectPath(""))
        assertEquals("", formatSessionInfoProjectPath("   \t\n  "))
    }

    @Test
    fun `inserts break opportunities after Windows backslashes without altering POSIX paths or UNC prefix`() {
        val posix = "/Users/dev/workspace/kettu-android"
        assertEquals(posix, formatWrappablePathForDisplay(posix))

        val windows = "C:\\Users\\dev\\Documents\\Workspace\\kettu-project\\services"
        val expectedWindows =
            "C:\\\u200BUsers\\\u200Bdev\\\u200BDocuments\\\u200BWorkspace\\\u200Bkettu-project\\\u200Bservices"
        assertEquals(expectedWindows, formatWrappablePathForDisplay(windows))
        // Idempotent when called more than once.
        assertEquals(expectedWindows, formatWrappablePathForDisplay(expectedWindows))

        // Preserves leading double backslash for UNC shares and does not append trailing break char.
        assertEquals(
            "\\\\\u200Bserver\\\u200Bshare\\\u200Brepo",
            formatWrappablePathForDisplay("\\\\server\\share\\repo"),
        )
        assertEquals("C:\\", formatWrappablePathForDisplay("C:\\"))
        assertEquals(
            "C:\\\u200BProgram Files\\\u200BKettu",
            formatWrappablePathForDisplay("C:\\Program Files\\Kettu"),
        )
    }

    @Test
    fun `resolves inline mode when label and value fit and stacks when forced or constrained`() {
        assertEquals(
            InfoKeyValLayoutMode.Inline,
            resolveInfoKeyValMode(
                maxWidthPx = 324,
                labelIntrinsicWidthPx = 140,
                valueIntrinsicWidthPx = 88,
                inlineGapPx = 12,
                forceStacked = false,
            ),
        )
        assertEquals(
            InfoKeyValLayoutMode.Stacked,
            resolveInfoKeyValMode(
                maxWidthPx = 324,
                labelIntrinsicWidthPx = 140,
                valueIntrinsicWidthPx = 180,
                inlineGapPx = 12,
                forceStacked = false,
            ),
        )
        assertEquals(
            InfoKeyValLayoutMode.Stacked,
            resolveInfoKeyValMode(
                maxWidthPx = 420,
                labelIntrinsicWidthPx = 48,
                valueIntrinsicWidthPx = 60,
                inlineGapPx = 12,
                forceStacked = true,
            ),
        )
    }

    @Test
    fun `placement falls back to stacked if measured widths exceed container width`() {
        val plan = resolveInfoKeyValPlacement(
            containerWidthPx = 220,
            labelWidthPx = 120,
            labelHeightPx = 18,
            valueWidthPx = 95,
            valueHeightPx = 18,
            inlineGapPx = 12,
            stackedGapPx = 2,
            preferredMode = InfoKeyValLayoutMode.Inline,
        )
        assertEquals(InfoKeyValLayoutMode.Stacked, plan.mode)
        assertEquals(0, plan.labelX)
        assertEquals(0, plan.labelY)
        assertEquals(0, plan.valueX)
        assertEquals(20, plan.valueY)
        assertEquals(38, plan.totalHeightPx)
    }

    @Test
    fun `measure policy stacks Project row above long Windows path without squeezing label on narrow screen`() {
        val longWindowsPath = "C:\\Users\\dev\\Documents\\Workspace\\kettu-project\\services"
        val run = runKeyValMeasure(
            labelWidthPx = 46,
            labelLineHeightPx = 18,
            valueNaturalWidthPx = 440,
            valueLineHeightPx = 18,
            containerWidthPx = 300,
            forceStacked = true,
        )

        // Both label and value are measured once and given the full width budget.
        assertEquals(1, run.label.measureCalls)
        assertEquals(1, run.value.measureCalls)
        assertEquals(46, run.label.measuredWidth)
        assertEquals(18, run.label.measuredHeight)
        // Path wraps cleanly across two lines at full width (440 / 300 => 2 lines).
        assertEquals(300, run.value.measuredWidth)
        assertEquals(36, run.value.measuredHeight)
        assertTrue(longWindowsPath.isNotEmpty())

        // Label sits cleanly on top; wrapped path begins below with zero overlap.
        assertEquals(IntOffset(0, 0), run.label.placedAt)
        assertEquals(IntOffset(0, 20), run.value.placedAt)
        assertTrue(run.value.placedAt.y >= run.label.placedAt.y + run.label.measuredHeight)
        assertEquals(300, run.totalWidth)
        assertEquals(56, run.totalHeight)
    }

    @Test
    fun `measure policy keeps short metadata rows inline and auto-stacks when narrow viewport cannot fit`() {
        // Normal phone width: Session ID fits cleanly inline with right-aligned value.
        val inlineRun = runKeyValMeasure(
            labelWidthPx = 76,
            labelLineHeightPx = 18,
            valueNaturalWidthPx = 92,
            valueLineHeightPx = 18,
            containerWidthPx = 324,
            forceStacked = false,
        )
        assertEquals(IntOffset(0, 0), inlineRun.label.placedAt)
        assertEquals(IntOffset(324 - 92, 0), inlineRun.value.placedAt)
        assertTrue(inlineRun.value.placedAt.x >= inlineRun.label.placedAt.x + inlineRun.label.measuredWidth + 12)
        assertEquals(18, inlineRun.totalHeight)

        // Narrow screen / large text scale with long label or long value: automatically stacks
        // instead of crushing the label into 1-char vertical wrapping.
        val stackedFallbackRun = runKeyValMeasure(
            labelWidthPx = 175,
            labelLineHeightPx = 22,
            valueNaturalWidthPx = 110,
            valueLineHeightPx = 22,
            containerWidthPx = 260,
            forceStacked = false,
        )
        assertEquals(175, stackedFallbackRun.label.measuredWidth)
        assertEquals(22, stackedFallbackRun.label.measuredHeight)
        assertEquals(IntOffset(0, 0), stackedFallbackRun.label.placedAt)
        assertEquals(IntOffset(0, 24), stackedFallbackRun.value.placedAt)
        assertTrue(
            stackedFallbackRun.value.placedAt.y >=
                stackedFallbackRun.label.placedAt.y + stackedFallbackRun.label.measuredHeight,
        )
        assertEquals(46, stackedFallbackRun.totalHeight)
    }

    @Test
    fun `measure policy handles unbounded width constraints safely without overflow`() {
        val policy = infoKeyValMeasurePolicy(forceStacked = false)
        val label = FakeTextMeasurable(naturalWidthPx = 64, lineHeightPx = 18)
        val value = FakeTextMeasurable(naturalWidthPx = 96, lineHeightPx = 18)
        val scope = FakeMeasureScope(density = 1f, fontScale = 1f)

        val result = with(policy) {
            scope.measure(
                measurables = listOf(label, value),
                constraints = Constraints(
                    minWidth = 0,
                    maxWidth = Constraints.Infinity,
                    minHeight = 0,
                    maxHeight = Constraints.Infinity,
                ),
            )
        }
        result.placeChildren()

        assertEquals(64 + 12 + 96, result.width)
        assertEquals(18, result.height)
        assertEquals(IntOffset(0, 0), label.placedAt)
        assertEquals(IntOffset(64 + 12, 0), value.placedAt)
    }

    private data class KeyValMeasureRun(
        val totalWidth: Int,
        val totalHeight: Int,
        val label: FakeTextMeasurable,
        val value: FakeTextMeasurable,
    )

    private fun runKeyValMeasure(
        labelWidthPx: Int,
        labelLineHeightPx: Int,
        valueNaturalWidthPx: Int,
        valueLineHeightPx: Int,
        containerWidthPx: Int,
        forceStacked: Boolean,
        density: Float = 1f,
    ): KeyValMeasureRun {
        val policy = infoKeyValMeasurePolicy(forceStacked = forceStacked)
        val label = FakeTextMeasurable(naturalWidthPx = labelWidthPx, lineHeightPx = labelLineHeightPx)
        val value = FakeTextMeasurable(naturalWidthPx = valueNaturalWidthPx, lineHeightPx = valueLineHeightPx)
        val scope = FakeMeasureScope(density = density, fontScale = 1f)

        val result = with(policy) {
            scope.measure(
                measurables = listOf(label, value),
                constraints = Constraints(
                    minWidth = containerWidthPx,
                    maxWidth = containerWidthPx,
                    minHeight = 0,
                    maxHeight = Constraints.Infinity,
                ),
            )
        }
        result.placeChildren()

        return KeyValMeasureRun(
            totalWidth = result.width,
            totalHeight = result.height,
            label = label,
            value = value,
        )
    }

    private class FakeTextMeasurable(
        private val naturalWidthPx: Int,
        private val lineHeightPx: Int,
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

        override fun minIntrinsicWidth(height: Int): Int = min(naturalWidthPx, 12)

        override fun maxIntrinsicWidth(height: Int): Int = naturalWidthPx

        override fun minIntrinsicHeight(width: Int): Int = wrappedHeight(width)

        override fun maxIntrinsicHeight(width: Int): Int = wrappedHeight(width)

        override fun measure(constraints: Constraints): Placeable {
            measureCalls++
            check(measureCalls == 1) { "measure() must be called at most once per Measurable" }
            val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else naturalWidthPx
            val width = min(naturalWidthPx, maxW).coerceIn(constraints.minWidth, constraints.maxWidth)
            val height = wrappedHeight(maxW).coerceIn(constraints.minHeight, constraints.maxHeight)
            measuredWidth = width
            measuredHeight = height
            return object : Placeable() {
                init {
                    measuredSize = IntSize(width, height)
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

        private fun wrappedHeight(availableWidthPx: Int): Int {
            if (availableWidthPx <= 0 || availableWidthPx == Constraints.Infinity) return lineHeightPx
            val lines = ceil(naturalWidthPx.toDouble() / availableWidthPx.toDouble())
                .toInt()
                .coerceAtLeast(1)
            return lines * lineHeightPx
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
