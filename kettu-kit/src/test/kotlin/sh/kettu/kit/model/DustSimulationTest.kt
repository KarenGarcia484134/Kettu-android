package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DustSimulationTest {

    @Test
    fun `unblendPremultipliedBGRA removes matching background and extracts opaque foreground`() {
        val white = DustRGBA(255, 255, 255, 255)
        assertNull(DustSimulation.unblendPremultipliedBGRA(255, 255, 255, 255, white))
        assertNull(DustSimulation.unblendPremultipliedBGRA(0, 0, 0, 2, white))

        val dark = DustSimulation.unblendPremultipliedBGRA(10, 20, 30, 255, white)
        assertNotNull(dark)
        assertEquals(245, dark?.a)
        val pureBlack = DustSimulation.unblendPremultipliedBGRA(0, 0, 0, 255, white)
        assertEquals(DustRGBA(0, 0, 0, 255), pureBlack)
    }

    @Test
    fun `simulation samples foreground pixels, animates across sweep, stops pieces, and terminates`() {
        val w = 20
        val h = 10
        val white = DustRGBA(255, 255, 255, 255)
        val argb = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        // Paint a 4x4 fox-orange glyph in the middle
        for (y in 3..6) {
            for (x in 5..8) {
                argb[y * w + x] = 0xFFE86C3A.toInt()
            }
        }
        val piece = DustPieceSource.fromArgbPixels(
            originX = 10.0,
            originY = 20.0,
            widthDp = 20.0,
            heightDp = 10.0,
            pixelWidth = w,
            pixelHeight = h,
            argbPixels = argb,
            background = white,
        )
        val sim = DustSimulation.create(pieces = listOf(piece), renderScale = 2.0, seed = 42L)
        assertNotNull(sim)
        requireNotNull(sim)
        assertEquals(16, sim.count)
        assertTrue(sim.pieceSweepMs > 0.0)
        assertTrue(sim.totalDurationMs > sim.sweepPassedMs(0))

        val canvasW = 240
        val canvasH = 160
        val pixels = IntArray(canvasW * canvasH)
        assertTrue(sim.render(elapsedMs = 0.0, pixels = pixels, width = canvasW, height = canvasH))
        assertTrue(pixels.any { it != 0 })

        val rgbaPixels = IntArray(canvasW * canvasH)
        assertTrue(sim.renderAndroidRgba(elapsedMs = 150.0, pixels = rgbaPixels, width = canvasW, height = canvasH))
        assertTrue(rgbaPixels.any { it != 0 })

        // After totalDurationMs + margin, all particles have faded out
        assertFalse(sim.render(elapsedMs = sim.totalDurationMs + 200.0, pixels = pixels, width = canvasW, height = canvasH))
        assertTrue(pixels.all { it == 0 })

        // Stopping piece marks simulation empty
        sim.stop(0)
        assertTrue(sim.isEmpty)
        assertFalse(sim.render(elapsedMs = 0.0, pixels = pixels, width = canvasW, height = canvasH))
    }

    @Test
    fun `simulation returns null when piece contains only background color`() {
        val argb = IntArray(16) { 0xFFFFFFFF.toInt() }
        val piece = DustPieceSource.fromArgbPixels(
            originX = 0.0,
            originY = 0.0,
            widthDp = 4.0,
            heightDp = 4.0,
            pixelWidth = 4,
            pixelHeight = 4,
            argbPixels = argb,
            background = DustRGBA(255, 255, 255, 255),
        )
        assertNull(DustSimulation.create(listOf(piece), renderScale = 1.0, seed = 7L))
    }
}
