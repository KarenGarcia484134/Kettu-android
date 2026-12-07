package sh.kettu.android.ui.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.theme.DarkKettuColors
import sh.kettu.android.theme.LightKettuColors
import sh.kettu.android.ui.session.JumpButtonState
import sh.kettu.android.ui.session.resolveJumpButtonState

class SendFaceAndJumpStateTest {

    @Test
    fun `send face obeys calibrated palette tokens in light and dark themes`() {
        for (colors in listOf(LightKettuColors, DarkKettuColors)) {
            val idle = resolveSendFaceColors(SendFace.Idle, colors)
            assertEquals(colors.selected, idle.background)
            assertEquals(colors.disabled, idle.foreground)

            for (activeFace in listOf(SendFace.Send, SendFace.Queue, SendFace.Steer)) {
                val active = resolveSendFaceColors(activeFace, colors)
                assertEquals(colors.primaryBg, active.background)
                assertEquals(colors.primaryInk, active.foreground)
            }

            val stop = resolveSendFaceColors(SendFace.Stop, colors)
            assertEquals(colors.inkFill, stop.background)
            assertEquals(colors.onFill, stop.foreground)
            assertNotEquals(colors.dangerStrong, stop.background)
        }
    }

    @Test
    fun `jump button state prioritizes waiting, failed, running, newBelow, then idle`() {
        assertEquals(
            JumpButtonState.Waiting,
            resolveJumpButtonState(
                hasPendingRequests = true,
                lastTurnFailed = true,
                isRunning = true,
                hasNewBelow = true,
            ),
        )
        assertEquals(
            JumpButtonState.Failed,
            resolveJumpButtonState(
                hasPendingRequests = false,
                lastTurnFailed = true,
                isRunning = true,
                hasNewBelow = true,
            ),
        )
        assertEquals(
            JumpButtonState.Running,
            resolveJumpButtonState(
                hasPendingRequests = false,
                lastTurnFailed = false,
                isRunning = true,
                hasNewBelow = true,
            ),
        )
        assertEquals(
            JumpButtonState.NewBelow,
            resolveJumpButtonState(
                hasPendingRequests = false,
                lastTurnFailed = false,
                isRunning = false,
                hasNewBelow = true,
            ),
        )
        assertEquals(
            JumpButtonState.Idle,
            resolveJumpButtonState(
                hasPendingRequests = false,
                lastTurnFailed = false,
                isRunning = false,
                hasNewBelow = false,
            ),
        )
    }

    @Test
    fun `composer action controls anchor primary button on the right and slide stop in on the left when running with payload`() {
        val idleEmpty = resolveComposerActionControls(
            isRunning = false,
            hasPayload = false,
            canSendPayload = true,
            steersByDefault = false,
        )
        assertFalse(idleEmpty.showSeparateStop)
        assertEquals(SendFace.Idle, idleEmpty.primaryFace)
        assertFalse(idleEmpty.primaryEnabled)
        assertFalse(idleEmpty.primaryShowsRunningMenu)

        val idleReady = resolveComposerActionControls(
            isRunning = false,
            hasPayload = true,
            canSendPayload = true,
            steersByDefault = false,
        )
        assertFalse(idleReady.showSeparateStop)
        assertEquals(SendFace.Send, idleReady.primaryFace)
        assertTrue(idleReady.primaryEnabled)
        assertFalse(idleReady.primaryShowsRunningMenu)

        val runningEmpty = resolveComposerActionControls(
            isRunning = true,
            hasPayload = false,
            canSendPayload = true,
            steersByDefault = false,
        )
        assertFalse(runningEmpty.showSeparateStop)
        assertEquals(SendFace.Stop, runningEmpty.primaryFace)
        assertTrue(runningEmpty.primaryEnabled)
        assertFalse(runningEmpty.primaryShowsRunningMenu)

        val runningQueue = resolveComposerActionControls(
            isRunning = true,
            hasPayload = true,
            canSendPayload = true,
            steersByDefault = false,
        )
        assertTrue(runningQueue.showSeparateStop)
        assertEquals(SendFace.Queue, runningQueue.primaryFace)
        assertTrue(runningQueue.primaryEnabled)
        assertTrue(runningQueue.primaryShowsRunningMenu)

        val runningSteer = resolveComposerActionControls(
            isRunning = true,
            hasPayload = true,
            canSendPayload = true,
            steersByDefault = true,
        )
        assertTrue(runningSteer.showSeparateStop)
        assertEquals(SendFace.Steer, runningSteer.primaryFace)
        assertTrue(runningSteer.primaryEnabled)
        assertTrue(runningSteer.primaryShowsRunningMenu)

        val runningUploading = resolveComposerActionControls(
            isRunning = true,
            hasPayload = true,
            canSendPayload = false,
            steersByDefault = false,
        )
        assertFalse(runningUploading.showSeparateStop)
        assertEquals(SendFace.Stop, runningUploading.primaryFace)
        assertTrue(runningUploading.primaryEnabled)
        assertFalse(runningUploading.primaryShowsRunningMenu)
    }

    @Test
    fun `compactComposerEffortLabel shortens verbose extra high labels for the composer control row`() {
        assertEquals("Extra", compactComposerEffortLabel("Extra high"))
        assertEquals("Extra", compactComposerEffortLabel("extra-high"))
        assertEquals("High", compactComposerEffortLabel("High"))
        assertEquals("Medium", compactComposerEffortLabel("Medium"))
    }
}
