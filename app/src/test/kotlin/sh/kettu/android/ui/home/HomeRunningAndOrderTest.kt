package sh.kettu.android.ui.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.StillRunning

class HomeRunningAndOrderTest {

    private fun makeSummary(
        id: String,
        status: SessionStatus = SessionStatus.READY,
        updatedAt: Double = 100.0,
        turnStartedAt: Double? = null,
        lastTurn: LastTurn? = null,
        waitsOnBackground: Boolean = false,
        stillRunning: StillRunning? = null,
    ) = SessionSummary(
        id = id,
        agentId = "codex",
        projectPath = "/proj/a",
        status = status,
        updatedAt = updatedAt,
        turnStartedAt = turnStartedAt,
        lastTurn = lastTurn,
        waitsOnBackground = waitsOnBackground,
        stillRunning = stillRunning,
    )

    @Test
    fun `lastExecutedAt picks latest across updatedAt, turnStartedAt, and lastTurn endedAt`() {
        val cancelled = makeSummary(
            id = "s1",
            updatedAt = 100.0,
            lastTurn = LastTurn(reason = LastTurn.Reason.CANCELLED, endedAt = 350.0),
        )
        val running = makeSummary(
            id = "s2",
            status = SessionStatus.RUNNING,
            updatedAt = 120.0,
            turnStartedAt = 500.0,
        )
        val child = HomeChild(
            session = makeSummary(id = "child", updatedAt = 200.0),
            subagents = listOf(makeSummary(id = "sub", updatedAt = 420.0)),
        )

        assertEquals(350.0, cancelled.lastExecutedAt)
        assertEquals(500.0, running.lastExecutedAt)
        assertEquals(420.0, child.lastExecutedAt)
    }

    @Test
    fun `hasBackgroundWork identifies stillRunning and waiting_background sessions`() {
        val idle = makeSummary(id = "idle")
        val explicitlyIdle = makeSummary(id = "idle-counted", stillRunning = StillRunning())
        val withBg = makeSummary(
            id = "bg",
            stillRunning = StillRunning(commands = 1),
        )
        val waitingBg = makeSummary(
            id = "wbg",
            status = SessionStatus.RUNNING,
            waitsOnBackground = true,
        )
        val childWithBg = HomeChild(session = withBg)

        assertFalse(idle.hasBackgroundWork)
        assertFalse(explicitlyIdle.hasBackgroundWork)
        assertTrue(withBg.hasBackgroundWork)
        assertTrue(waitingBg.hasBackgroundWork)
        assertTrue(childWithBg.hasBackgroundWork)
    }
}
