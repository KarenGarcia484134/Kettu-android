package sh.kettu.android.ui.common

import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KettuHapticsAndControlsTest {

    @Test
    fun `KettuHaptics dispatches every Compose 1_8 semantic feedback type accurately`() {
        val recorded = mutableListOf<HapticFeedbackType>()
        val recorder = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                recorded.add(hapticFeedbackType)
            }
        }
        val haptics = KettuHaptics(recorder)

        haptics.toggle(true)
        haptics.toggle(false)
        haptics.segmentTick()
        haptics.segmentFrequentTick()
        haptics.threshold()
        haptics.confirm()
        haptics.reject()
        haptics.contextClick()
        haptics.longPress()

        assertEquals(
            listOf(
                HapticFeedbackType.ToggleOn,
                HapticFeedbackType.ToggleOff,
                HapticFeedbackType.SegmentTick,
                HapticFeedbackType.SegmentFrequentTick,
                HapticFeedbackType.GestureThresholdActivate,
                HapticFeedbackType.Confirm,
                HapticFeedbackType.Reject,
                HapticFeedbackType.ContextClick,
                HapticFeedbackType.LongPress,
            ),
            recorded,
        )
    }

    @Test
    fun `isRejectRequestDecision distinguishes denials from approvals`() {
        val rejectDecisions = listOf(
            "reject",
            "reject_once",
            "reject_always",
            "deny",
            "decline",
            "skip",
            "skipped",
            "later",
            "keep",
            "not_save",
            "cancel",
        )
        for (decision in rejectDecisions) {
            assertTrue(isRejectRequestDecision(decision), "Expected reject haptic for '$decision'")
        }

        val confirmDecisions = listOf(
            "allow",
            "allow_once",
            "allow_always",
            "allow_permanent",
            "confirm",
            "questions",
            "remember",
            "done",
            "change",
            "save",
            "send",
        )
        for (decision in confirmDecisions) {
            assertFalse(isRejectRequestDecision(decision), "Expected confirm haptic for '$decision'")
        }
    }

    @Test
    fun `stepIndexForFraction snaps 7-step slider cleanly across edges and midpoints`() {
        assertEquals(0, stepIndexForFraction(-0.5f, steps = 7))
        assertEquals(0, stepIndexForFraction(0f, steps = 7))
        assertEquals(0, stepIndexForFraction(0.08f, steps = 7))
        assertEquals(1, stepIndexForFraction(1f / 6f, steps = 7))
        assertEquals(3, stepIndexForFraction(0.5f, steps = 7))
        assertEquals(6, stepIndexForFraction(1f, steps = 7))
        assertEquals(6, stepIndexForFraction(1.4f, steps = 7))
    }

    @Test
    fun `quantizedPingPongPhase locks to 30fps buckets and oscillates symmetrically`() {
        // Same 33 ms bucket produces identical phase
        assertEquals(0f, quantizedPingPongPhase(0L, halfPeriodMs = 900L))
        assertEquals(0f, quantizedPingPongPhase(32L, halfPeriodMs = 900L))
        val firstStep = quantizedPingPongPhase(33L, halfPeriodMs = 900L)
        assertTrue(firstStep > 0f)
        assertEquals(firstStep, quantizedPingPongPhase(65L, halfPeriodMs = 900L))

        // Midpoint peaks near 1f, full period returns near 0f
        val peak = quantizedPingPongPhase(900L, halfPeriodMs = 900L)
        assertTrue(peak in 0.95f..1f, "Expected peak near 1f, got $peak")

        val descending = quantizedPingPongPhase(1350L, halfPeriodMs = 900L)
        assertTrue(descending in 0.45f..0.55f, "Expected midpoint ~0.5f on descent, got $descending")

        val wrapped = quantizedPingPongPhase(1800L, halfPeriodMs = 900L)
        assertTrue(wrapped in 0f..0.05f, "Expected wrap near 0f, got $wrapped")
    }
}
