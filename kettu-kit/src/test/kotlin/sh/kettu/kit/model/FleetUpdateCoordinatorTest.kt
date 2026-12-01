package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Unit tests for pure multi-host fleet update coordination rules. */
class FleetUpdateCoordinatorTest {

    private fun confirmation(
        unsavedFiles: Int = 0,
        choices: List<UpdateConfirmationAction> = listOf(
            UpdateConfirmationAction.WHEN_IDLE,
            UpdateConfirmationAction.NOW,
            UpdateConfirmationAction.CANCEL,
        ),
    ): HostUpdateStatus.ConfirmationRequest = HostUpdateStatus.ConfirmationRequest(
        requestId = "req-1",
        version = "0.2.0",
        initiator = HostUpdateStatus.Initiator(
            kind = HostUpdateStatus.Initiator.Kind.Remote,
            deviceId = "dev-1",
            deviceName = "Pixel 9",
        ),
        busy = HostUpdateStatus.BusySummary(
            sessions = 1,
            waitableSessions = 1,
            terminals = 0,
            unsavedFiles = unsavedFiles,
        ),
        choices = choices,
        requestedAt = 1_000.0,
    )

    @Test
    fun `never auto confirms when unsaved files exist`() {
        val conf = confirmation(unsavedFiles = 2)
        assertNull(FleetUpdateCoordinator.autoConfirmAction(conf, FleetUpdateStrategy.WhenIdle, inBatch = true))
        assertNull(FleetUpdateCoordinator.autoConfirmAction(conf, FleetUpdateStrategy.Now, inBatch = true))
        assertNull(FleetUpdateCoordinator.autoConfirmAction(conf, FleetUpdateStrategy.DownloadOnly, inBatch = true))
    }

    @Test
    fun `auto confirms according to strategy when safe`() {
        val conf = confirmation(unsavedFiles = 0)
        assertEquals(
            UpdateConfirmationAction.WHEN_IDLE,
            FleetUpdateCoordinator.autoConfirmAction(conf, FleetUpdateStrategy.WhenIdle, inBatch = true),
        )
        assertEquals(
            UpdateConfirmationAction.NOW,
            FleetUpdateCoordinator.autoConfirmAction(conf, FleetUpdateStrategy.Now, inBatch = true),
        )
        assertNull(FleetUpdateCoordinator.autoConfirmAction(conf, FleetUpdateStrategy.DownloadOnly, inBatch = true))
        assertNull(FleetUpdateCoordinator.autoConfirmAction(conf, FleetUpdateStrategy.WhenIdle, inBatch = false))
    }

    @Test
    fun `classifies online, offline, and legacy daemons cleanly`() {
        val macStatus = HostUpdateStatus(
            state = HostUpdateStatus.State.Available("0.2.0", "install", null),
            current = "0.1.42",
            phase = HostUpdateStatus.Phase.Available,
        )
        val summary = FleetUpdateCoordinator.summarize(
            inputs = listOf(
                FleetHostInput(
                    id = "mac",
                    name = "Mac Studio",
                    platform = "darwin",
                    currentVersion = "0.1.42",
                    isConnected = true,
                    supportsUpdates = true,
                    tracker = HostUpdateTracker(status = macStatus),
                    runningSessions = 0,
                ),
                FleetHostInput(
                    id = "legacy",
                    name = "Ubuntu GPU",
                    platform = "linux",
                    currentVersion = "0.1.38",
                    isConnected = true,
                    supportsUpdates = false,
                    tracker = HostUpdateTracker(),
                    runningSessions = 0,
                ),
                FleetHostInput(
                    id = "offline",
                    name = "MacBook Air",
                    platform = "darwin",
                    currentVersion = "0.1.40",
                    isConnected = false,
                    supportsUpdates = true,
                    tracker = HostUpdateTracker(),
                    runningSessions = 0,
                ),
            ),
        )

        assertEquals(FleetOverallPhase.Available, summary.overallPhase)
        assertEquals("0.2.0", summary.highestTargetVersion)
        assertEquals(1, summary.primaryHosts.size)
        assertEquals(2, summary.skippedHosts.size)
        val legacy = summary.skippedHosts.first { it.id == "legacy" }
        assertEquals(FleetHostSkipReason.ManualDaemon, legacy.skipReason)
        assertEquals("kettu update", legacy.manualCommand)
        val offline = summary.skippedHosts.first { it.id == "offline" }
        assertEquals(FleetHostSkipReason.Offline, offline.skipReason)
    }

    @Test
    fun `preserves restarting state across disconnect and flags timeout past 90s`() {
        val tracker = HostUpdateTracker(
            restartSession = HostUpdateTracker.RestartSession(
                fromVersion = "0.1.42",
                targetVersion = "0.2.0",
                startedAtMs = 1_000L,
                sawDisconnect = true,
            ),
        )
        val input = FleetHostInput(
            id = "win",
            name = "Windows Workstation",
            platform = "win32",
            currentVersion = "0.1.42",
            isConnected = false,
            supportsUpdates = true,
            tracker = tracker,
            runningSessions = 0,
        )

        val running = FleetUpdateCoordinator.summarize(listOf(input), nowMs = 31_000L)
        assertEquals(FleetOverallPhase.Running, running.overallPhase)
        assertEquals(FleetHostPhase.Restarting, running.primaryHosts.first().phase)
        assertFalse(running.primaryHosts.first().restartTimedOut)

        val timedOut = FleetUpdateCoordinator.summarize(listOf(input), nowMs = 100_000L)
        assertEquals(FleetOverallPhase.Attention, timedOut.overallPhase)
        assertTrue(timedOut.primaryHosts.first().restartTimedOut)
    }
}
