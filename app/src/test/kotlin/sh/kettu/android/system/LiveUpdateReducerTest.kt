package sh.kettu.android.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.PlanItem
import sh.kettu.kit.model.PlanProgress
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.push.NotificationChoices

class LiveUpdateReducerTest {

    private fun session(
        hostId: String = "host-1",
        hostName: String = "MacBook Pro",
        sessionId: String = "s-1",
        agentId: String = "claude-code~main",
        agentName: String? = "Claude Code",
        title: String? = "Fix OAuth callback",
        description: String? = null,
        status: SessionStatus = SessionStatus.RUNNING,
        attention: SessionAttention = SessionAttention.NONE,
        permissionCount: Int = 0,
        origin: SessionOrigin = SessionOrigin.USER,
        missing: Boolean = false,
        archived: Boolean = false,
        prepared: Boolean = false,
        updatedAtMs: Long = 1_000L,
        turnStartedAtMs: Long? = 1_000L,
        plan: PlanProgress? = null,
        lastTurn: LastTurn? = null,
        isShowingInForeground: Boolean = false,
        choices: NotificationChoices = NotificationChoices(),
        hostOnline: Boolean = true,
    ): LiveSessionSnapshot = LiveSessionSnapshot(
        hostId = hostId,
        hostName = hostName,
        sessionId = sessionId,
        agentId = agentId,
        agentName = agentName,
        title = title,
        description = description,
        status = status,
        attention = attention,
        permissionCount = permissionCount,
        origin = origin,
        missing = missing,
        archived = archived,
        prepared = prepared,
        updatedAtMs = updatedAtMs,
        turnStartedAtMs = turnStartedAtMs,
        plan = plan,
        lastTurn = lastTurn,
        isShowingInForeground = isShowingInForeground,
        choices = choices,
        hostOnline = hostOnline,
    )

    @Test
    fun priorityPreemptionOrdersWaitingOverRunningOverErrorOverDoneOverIdle() {
        val reducer = LiveUpdateReducer()
        val now = 10_000L

        // Start two running sessions.
        val running1 = session(sessionId = "s-1", turnStartedAtMs = 5_000L)
        val running2 = session(sessionId = "s-2", turnStartedAtMs = 6_000L, agentId = "codex~main")
        val r1 = reducer.reduce(
            sessions = listOf(running1, running2),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = now,
        )
        assertEquals(LiveUpdatePhase.RUNNING, r1.phase)
        assertEquals("host-1:s-1", r1.leadKey)

        // WAITING preempts RUNNING.
        val waiting2 = running2.copy(status = SessionStatus.AWAITING_PERMISSION, permissionCount = 1)
        val r2 = reducer.reduce(
            sessions = listOf(running1, waiting2),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = now + 1_000L,
        )
        assertEquals(LiveUpdatePhase.WAITING, r2.phase)
        assertEquals("host-1:s-2", r2.leadKey)

        // Both finish in the same tick: s-1 completes cleanly, s-2 fails -> ERROR beats DONE.
        val done1 = running1.copy(
            status = SessionStatus.READY,
            attention = SessionAttention.UNREAD,
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = (now + 2_000L).toDouble()),
        )
        val failed2 = waiting2.copy(
            status = SessionStatus.FAILED,
            permissionCount = 0,
            attention = SessionAttention.ERROR,
            lastTurn = LastTurn(
                reason = LastTurn.Reason.FAILED,
                endedAt = (now + 2_000L).toDouble(),
                error = "Command exited with status 1",
            ),
        )
        val r3 = reducer.reduce(
            sessions = listOf(done1, failed2),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = now + 2_000L,
        )
        assertEquals(LiveUpdatePhase.ERROR, r3.phase)
        assertEquals("host-1:s-2", r3.leadKey)
        assertEquals("Command exited with status 1", r3.leadError)

        // A new RUNNING session immediately preempts transient ERROR.
        val restarted1 = done1.copy(status = SessionStatus.RUNNING, turnStartedAtMs = now + 3_000L)
        val r4 = reducer.reduce(
            sessions = listOf(restarted1, failed2),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = now + 3_000L,
        )
        assertEquals(LiveUpdatePhase.RUNNING, r4.phase)
        assertEquals("host-1:s-1", r4.leadKey)
    }

    @Test
    fun transientDoneExpiresAfterTtlAndDismissTransientPreventsReappearance() {
        val reducer = LiveUpdateReducer()
        val running = session(sessionId = "s-1", turnStartedAtMs = 1_000L)
        reducer.reduce(listOf(running), appInForeground = false, showLockScreenDetails = true, nowMs = 2_000L)

        val done = running.copy(
            status = SessionStatus.READY,
            attention = SessionAttention.UNREAD,
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = 5_000.0),
        )
        val shown = reducer.reduce(listOf(done), appInForeground = false, showLockScreenDetails = true, nowMs = 5_000L)
        assertEquals(LiveUpdatePhase.DONE, shown.phase)
        assertEquals(5_000L + LiveUpdateReducer.DONE_TTL_MS, shown.expiresAtMs)

        // Still active before TTL expires.
        val beforeExpiry = reducer.reduce(
            listOf(done),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 5_000L + LiveUpdateReducer.DONE_TTL_MS - 1L,
        )
        assertEquals(LiveUpdatePhase.DONE, beforeExpiry.phase)

        // Expires once TTL elapses.
        val expired = reducer.reduce(
            listOf(done),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 5_000L + LiveUpdateReducer.DONE_TTL_MS,
        )
        assertEquals(LiveUpdatePhase.IDLE, expired.phase)

        // Run a second turn and manually dismiss its transient DONE card -> must stay IDLE.
        val running2 = running.copy(turnStartedAtMs = 50_000L)
        reducer.reduce(listOf(running2), appInForeground = false, showLockScreenDetails = true, nowMs = 50_000L)
        val done2 = running2.copy(
            status = SessionStatus.READY,
            attention = SessionAttention.UNREAD,
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = 55_000.0),
        )
        val shown2 = reducer.reduce(listOf(done2), appInForeground = false, showLockScreenDetails = true, nowMs = 55_000L)
        assertEquals(LiveUpdatePhase.DONE, shown2.phase)

        reducer.dismissTransient("host-1:s-1")
        val afterDismiss = reducer.reduce(listOf(done2), appInForeground = false, showLockScreenDetails = true, nowMs = 56_000L)
        assertEquals(LiveUpdatePhase.IDLE, afterDismiss.phase)
    }

    @Test
    fun rateLimitTurnProducesErrorPhaseWithResetCountdown() {
        val reducer = LiveUpdateReducer()
        val now = 100_000L
        val resetsAt = now + (80L * 60_000L) // 1h 20m

        val running = session(sessionId = "s-limit", turnStartedAtMs = 90_000L)
        reducer.reduce(listOf(running), appInForeground = false, showLockScreenDetails = true, nowMs = 95_000L)

        val limited = running.copy(
            status = SessionStatus.READY,
            lastTurn = LastTurn(
                reason = LastTurn.Reason.LIMIT,
                endedAt = now.toDouble(),
                limit = LastTurn.Limit(
                    window = "5h",
                    label = "5-hour",
                    account = "Claude",
                    resetsAt = resetsAt.toDouble(),
                ),
            ),
        )
        val state = reducer.reduce(listOf(limited), appInForeground = false, showLockScreenDetails = true, nowMs = now)
        assertEquals(LiveUpdatePhase.ERROR, state.phase)
        assertEquals("5-hour", state.limitLabel)
        assertEquals(resetsAt, state.limitResetsAtMs)
        assertEquals("1h 20m", LiveUpdateReducer.formatLimitCountdown(state.limitResetsAtMs, now))
        assertEquals("1h20m", LiveUpdateReducer.formatShortLimitCountdown(state.limitResetsAtMs, now))
        assertNull(LiveUpdateReducer.formatLimitCountdown(state.limitResetsAtMs, resetsAt + 1_000L))
    }

    @Test
    fun completedTodoPlanCelebratesOnceAndIsSuppressedAcrossNextTurnUntilNewPlanArrives() {
        val reducer = LiveUpdateReducer()
        val finishedPlan = PlanProgress(done = 3, total = 3, current = null)
        val finishedItems = listOf(
            PlanItem("Step 1", status = PlanItem.Status.COMPLETED),
            PlanItem("Step 2", status = PlanItem.Status.COMPLETED),
            PlanItem("Step 3", status = PlanItem.Status.COMPLETED),
        )
        val digest1 = LiveSessionDigest(planItems = finishedItems)

        // Turn 1 runs and completes all 3 steps.
        val turn1Running = session(
            sessionId = "s-plan",
            turnStartedAtMs = 1_000L,
            plan = PlanProgress(done = 2, total = 3, current = PlanProgress.Step(2, "Step 3")),
        )
        reducer.reduce(listOf(turn1Running), appInForeground = false, showLockScreenDetails = true, nowMs = 2_000L)

        val turn1Done = turn1Running.copy(
            status = SessionStatus.READY,
            attention = SessionAttention.UNREAD,
            plan = finishedPlan,
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = 3_000.0),
        )
        val doneState = reducer.reduce(
            sessions = listOf(turn1Done),
            digests = mapOf("host-1:s-plan" to digest1),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 3_000L,
        )
        assertEquals(LiveUpdatePhase.DONE, doneState.phase)
        assertEquals(finishedPlan, doneState.leadPlan)

        // Turn 2 starts while the host still carries over turn 1's 3/3 completed plan -> suppress stale plan!
        val turn2RunningStalePlan = session(
            sessionId = "s-plan",
            turnStartedAtMs = 10_000L,
            plan = finishedPlan,
        )
        val turn2State = reducer.reduce(
            sessions = listOf(turn2RunningStalePlan),
            digests = mapOf("host-1:s-plan" to digest1),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 10_000L,
        )
        assertEquals(LiveUpdatePhase.RUNNING, turn2State.phase)
        assertNull(turn2State.leadPlan)
        assertTrue(turn2State.leadPlanItems.isEmpty())

        // Once turn 2 produces a fresh plan, show it immediately.
        val freshPlan = PlanProgress(done = 0, total = 2, current = PlanProgress.Step(0, "New step"))
        val turn2Fresh = turn2RunningStalePlan.copy(plan = freshPlan)
        val turn2FreshState = reducer.reduce(
            sessions = listOf(turn2Fresh),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 11_000L,
        )
        assertEquals(freshPlan, turn2FreshState.leadPlan)
    }

    @Test
    fun replySummaryIsStrictlyIsolatedPerTurnAndNeverLeaksIntoNextTurn() {
        val reducer = LiveUpdateReducer()
        val turn1Running = session(sessionId = "s-iso", turnStartedAtMs = 1_000L)
        reducer.reduce(listOf(turn1Running), appInForeground = false, showLockScreenDetails = true, nowMs = 1_000L)

        val turn1Done = turn1Running.copy(
            status = SessionStatus.READY,
            attention = SessionAttention.UNREAD,
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = 2_000.0),
        )
        val done1 = reducer.reduce(listOf(turn1Done), appInForeground = false, showLockScreenDetails = true, nowMs = 2_000L)
        val terminalKey1 = done1.digestTerminalKey!!

        // Digest matching turn 1's terminal key appears in DONE.
        val digestTurn1 = LiveSessionDigest(
            userPrompt = "Fix tests",
            promptTurnKey = "host-1:s-iso:turn:1000",
            replySummary = "Fixed the failing unit tests.",
            replyTurnKey = terminalKey1,
        )
        val done1WithDigest = reducer.reduce(
            sessions = listOf(turn1Done),
            digests = mapOf("host-1:s-iso" to digestTurn1),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 2_500L,
        )
        assertEquals("Fixed the failing unit tests.", done1WithDigest.leadReplySummary)
        assertEquals("Fix tests", done1WithDigest.leadUserPrompt)

        // Turn 2 runs -> turn 1's reply and prompt must NOT leak!
        val turn2Running = session(sessionId = "s-iso", turnStartedAtMs = 10_000L)
        val running2State = reducer.reduce(
            sessions = listOf(turn2Running),
            digests = mapOf("host-1:s-iso" to digestTurn1),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 10_000L,
        )
        assertNull(running2State.leadReplySummary)
        assertNull(running2State.leadUserPrompt)

        // Turn 2 finishes -> turn 1's reply must still NOT leak before turn 2's outputs arrive!
        val turn2Done = turn2Running.copy(
            status = SessionStatus.READY,
            attention = SessionAttention.UNREAD,
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = 12_000.0),
        )
        val done2State = reducer.reduce(
            sessions = listOf(turn2Done),
            digests = mapOf("host-1:s-iso" to digestTurn1),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 12_000L,
        )
        assertEquals(LiveUpdatePhase.DONE, done2State.phase)
        assertNull(done2State.leadReplySummary)
        assertNull(done2State.leadUserPrompt)
    }

    @Test
    fun respectsPerHostNotificationChoicesAndGlobalRedactionAndDisablesDigestFetch() {
        val reducer = LiveUpdateReducer()

        // Muted session is completely excluded.
        val muted = session(
            sessionId = "s-muted",
            choices = NotificationChoices(muted = listOf("s-muted")),
        )
        assertEquals(
            LiveUpdatePhase.IDLE,
            reducer.reduce(listOf(muted), appInForeground = false, showLockScreenDetails = true, nowMs = 1_000L).phase,
        )

        // Permission alert turned off -> WAITING session suppressed.
        val permOff = session(
            sessionId = "s-wait",
            status = SessionStatus.AWAITING_PERMISSION,
            permissionCount = 1,
            choices = NotificationChoices(permission = false),
        )
        assertEquals(
            LiveUpdatePhase.IDLE,
            reducer.reduce(listOf(permOff), appInForeground = false, showLockScreenDetails = true, nowMs = 1_000L).phase,
        )

        // Host with all alerts turned off -> RUNNING session suppressed.
        val hostSilenced = session(
            sessionId = "s-silent",
            choices = NotificationChoices(permission = false, turnEnded = false, errors = false, routines = false),
        )
        assertEquals(
            LiveUpdatePhase.IDLE,
            reducer.reduce(listOf(hostSilenced), appInForeground = false, showLockScreenDetails = true, nowMs = 1_000L).phase,
        )

        // Per-host details = false -> redacted main notification & digest fetching disabled!
        val hostNoDetails = session(
            sessionId = "s-private",
            title = "Secret repo deploy",
            description = "Running rm -rf /tmp/secret",
            choices = NotificationChoices(details = false),
        )
        val redactedByHost = reducer.reduce(
            sessions = listOf(hostNoDetails),
            digests = mapOf("host-1:s-private" to LiveSessionDigest(userPrompt = "Secret prompt")),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 2_000L,
        )
        assertEquals(LiveUpdatePhase.RUNNING, redactedByHost.phase)
        assertTrue(redactedByHost.redacted)
        assertFalse(redactedByHost.canFetchDigest)
        assertNull(redactedByHost.leadTitle)
        assertNull(redactedByHost.leadDescription)
        assertNull(redactedByHost.leadUserPrompt)
        assertNull(redactedByHost.leadAgentId)

        // Global showLockScreenDetails = false -> redacted & no digest fetch.
        val normal = session(sessionId = "s-normal", title = "Normal task")
        val redactedGlobal = reducer.reduce(
            sessions = listOf(normal),
            appInForeground = false,
            showLockScreenDetails = false,
            nowMs = 3_000L,
        )
        assertTrue(redactedGlobal.redacted)
        assertFalse(redactedGlobal.canFetchDigest)
        assertNull(redactedGlobal.leadTitle)

        // Offline host -> never triggers digest RPCs.
        val offline = session(sessionId = "s-offline", hostOnline = false)
        val offlineState = reducer.reduce(
            sessions = listOf(offline),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 4_000L,
        )
        assertFalse(offlineState.canFetchDigest)

        // Per-host turnEnded = false and errors = false suppress transient DONE / ERROR.
        val r2 = LiveUpdateReducer()
        val noDone = session(sessionId = "s-nodone", choices = NotificationChoices(turnEnded = false))
        r2.reduce(listOf(noDone), appInForeground = false, showLockScreenDetails = true, nowMs = 1_000L)
        val noDoneFinished = noDone.copy(
            status = SessionStatus.READY,
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = 2_000.0),
        )
        assertEquals(
            LiveUpdatePhase.IDLE,
            r2.reduce(listOf(noDoneFinished), appInForeground = false, showLockScreenDetails = true, nowMs = 2_000L).phase,
        )
    }

    @Test
    fun foregroundSuppressionSkipsViewedSessionAndClearsTransientWhenOpened() {
        val reducer = LiveUpdateReducer()

        // App in foreground & user is viewing the active session -> suppressed.
        val viewing = session(sessionId = "s-fg", isShowingInForeground = true)
        val fgState = reducer.reduce(listOf(viewing), appInForeground = true, showLockScreenDetails = true, nowMs = 1_000L)
        assertEquals(LiveUpdatePhase.IDLE, fgState.phase)

        // User backgrounds the app -> Live Update appears immediately.
        val bgState = reducer.reduce(listOf(viewing), appInForeground = false, showLockScreenDetails = true, nowMs = 2_000L)
        assertEquals(LiveUpdatePhase.RUNNING, bgState.phase)

        // Session finishes while backgrounded -> transient DONE appears.
        val done = viewing.copy(
            status = SessionStatus.READY,
            attention = SessionAttention.UNREAD,
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = 3_000.0),
        )
        val doneBg = reducer.reduce(listOf(done), appInForeground = false, showLockScreenDetails = true, nowMs = 3_000L)
        assertEquals(LiveUpdatePhase.DONE, doneBg.phase)

        // User returns to foreground and is viewing that session -> transient DONE clears immediately.
        val doneFg = reducer.reduce(listOf(done), appInForeground = true, showLockScreenDetails = true, nowMs = 4_000L)
        assertEquals(LiveUpdatePhase.IDLE, doneFg.phase)
    }

    @Test
    fun filtersSubagentMissingArchivedPreparedAndCancelledSessions() {
        val reducer = LiveUpdateReducer()
        val ignored = listOf(
            session(sessionId = "sub", origin = SessionOrigin.SUBAGENT),
            session(sessionId = "miss", missing = true),
            session(sessionId = "arch", archived = true),
            session(sessionId = "prep", prepared = true),
        )
        val state = reducer.reduce(ignored, appInForeground = false, showLockScreenDetails = true, nowMs = 1_000L)
        assertEquals(LiveUpdatePhase.IDLE, state.phase)

        // Cancelled turn does not emit a transient DONE card.
        val real = session(sessionId = "real", turnStartedAtMs = 1_000L)
        reducer.reduce(listOf(real), appInForeground = false, showLockScreenDetails = true, nowMs = 1_000L)
        val cancelled = real.copy(
            status = SessionStatus.READY,
            lastTurn = LastTurn(reason = LastTurn.Reason.CANCELLED, endedAt = 2_000.0),
        )
        val afterCancel = reducer.reduce(listOf(cancelled), appInForeground = false, showLockScreenDetails = true, nowMs = 2_000L)
        assertEquals(LiveUpdatePhase.IDLE, afterCancel.phase)
    }

    @Test
    fun hostRemovalAndSessionPruningClearAllRetainedState() {
        val reducer = LiveUpdateReducer()
        val s1 = session(hostId = "h-1", sessionId = "s-1", turnStartedAtMs = 1_000L)
        reducer.reduce(listOf(s1), appInForeground = false, showLockScreenDetails = true, nowMs = 1_000L)

        // Transition to DONE transient.
        val done1 = s1.copy(
            status = SessionStatus.READY,
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = 2_000.0),
        )
        assertEquals(
            LiveUpdatePhase.DONE,
            reducer.reduce(listOf(done1), appInForeground = false, showLockScreenDetails = true, nowMs = 2_000L).phase,
        )

        // Removing the host clears the transient immediately.
        reducer.removeHost("h-1")
        assertEquals(
            LiveUpdatePhase.IDLE,
            reducer.reduce(emptyList(), appInForeground = false, showLockScreenDetails = true, nowMs = 3_000L).phase,
        )
    }

    @Test
    fun markdownSummarizerStripsSyntaxAndTruncatesCleanly() {
        val raw = """
            ### Summary
            > Updated **authentication** in `AuthFlow.kt` with [OAuth docs](https://example.com) and ![diagram](img.png).
            ```kotlin
            fun secret() = "skip fenced code"
            ```
            - Verified <b>all</b> unit tests pass.
        """.trimIndent()
        val summary = LiveUpdateMarkdown.summarize(raw, maxChars = 180)
        assertFalse(summary.contains("```"))
        assertFalse(summary.contains("skip fenced code"))
        assertFalse(summary.contains("**"))
        assertFalse(summary.contains("https://example.com"))
        assertFalse(summary.contains("<b>"))
        assertTrue(summary.contains("Summary"))
        assertTrue(summary.contains("authentication"))
        assertTrue(summary.contains("AuthFlow.kt"))
        assertTrue(summary.contains("OAuth docs"))
        assertTrue(summary.contains("Verified all unit tests pass."))

        val truncated = LiveUpdateMarkdown.summarize("A".repeat(50), maxChars = 12)
        assertEquals(12, truncated.length)
        assertTrue(truncated.endsWith("…"))
    }

    @Test
    fun multiAgentAggregationUsesStickyLeadMixedCountsHeterogeneousFlagAndSmartTapRouting() {
        val reducer = LiveUpdateReducer()
        val s1 = session(
            sessionId = "s-1",
            agentId = "claude-code~main",
            title = "Auth fix",
            turnStartedAtMs = 1_000L,
            updatedAtMs = 1_500L,
        )
        val s2 = session(
            sessionId = "s-2",
            agentId = "claude-code~work",
            title = "Test cleanup",
            turnStartedAtMs = 2_000L,
            updatedAtMs = 2_500L,
        )

        // Two homogeneous running sessions -> sticky lead locks to s-1, not heterogeneous, taps to Overview.
        val first = reducer.reduce(listOf(s1, s2), appInForeground = false, showLockScreenDetails = true, nowMs = 3_000L)
        assertEquals(LiveUpdatePhase.RUNNING, first.phase)
        assertTrue(first.isMultiAgent)
        assertEquals("host-1:s-1", first.leadKey)
        assertEquals(0, first.waitingSessionCount)
        assertEquals(2, first.runningSessionCount)
        assertEquals(2, first.totalActiveCount)
        assertFalse(first.isHeterogeneous)
        assertEquals(LiveTapTarget.Overview, first.tapTarget)

        // Streaming token update bumps s-2 updatedAtMs -> sticky lead stays s-1 (no thrashing!).
        val s2Streaming = s2.copy(updatedAtMs = 99_000L)
        val second = reducer.reduce(listOf(s1, s2Streaming), appInForeground = false, showLockScreenDetails = true, nowMs = 4_000L)
        assertEquals("host-1:s-1", second.leadKey)

        // Third session with a different harness enters WAITING -> preempts sticky lead, marks heterogeneous,
        // mixed counts 1 waiting + 2 running, single unique waiting session routes tap directly to s-3!
        val s3Waiting = session(
            sessionId = "s-3",
            agentId = "codex~main",
            title = "Deploy script",
            status = SessionStatus.AWAITING_PERMISSION,
            permissionCount = 1,
            turnStartedAtMs = 4_500L,
        )
        val third = reducer.reduce(
            sessions = listOf(s1, s2Streaming, s3Waiting),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 5_000L,
        )
        assertEquals(LiveUpdatePhase.WAITING, third.phase)
        assertEquals("host-1:s-3", third.leadKey)
        assertEquals(1, third.waitingSessionCount)
        assertEquals(2, third.runningSessionCount)
        assertEquals(3, third.totalActiveCount)
        assertTrue(third.isHeterogeneous)
        assertEquals(LiveTapTarget.Session("host-1", "s-3"), third.tapTarget)

        // When 2 sessions are WAITING simultaneously -> tap routes to Overview!
        val s1Waiting = s1.copy(status = SessionStatus.AWAITING_PERMISSION, permissionCount = 1)
        val fourth = reducer.reduce(
            sessions = listOf(s1Waiting, s2Streaming, s3Waiting),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 6_000L,
        )
        assertEquals(2, fourth.waitingSessionCount)
        assertEquals(1, fourth.runningSessionCount)
        assertEquals(LiveTapTarget.Overview, fourth.tapTarget)
    }

    @Test
    fun multiAgentPartialRedactionMasksPrivateHostItemAndHidesAgentIcon() {
        val reducer = LiveUpdateReducer()
        val publicSession = session(
            hostId = "h-pub",
            hostName = "Studio",
            sessionId = "s-pub",
            agentId = "claude-code~main",
            title = "Public task",
            turnStartedAtMs = 1_000L,
            choices = NotificationChoices(details = true),
        )
        val privateSession = session(
            hostId = "h-priv",
            hostName = "Work Mac",
            sessionId = "s-priv",
            agentId = "claude-code~main",
            title = "Confidential audit",
            turnStartedAtMs = 2_000L,
            choices = NotificationChoices(details = false),
        )
        val state = reducer.reduce(
            sessions = listOf(publicSession, privateSession),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 3_000L,
        )
        assertTrue(state.isMultiAgent)
        assertTrue(state.isHeterogeneous)
        val privItem = state.activeItems.first { it.key == "h-priv:s-priv" }
        assertTrue(privItem.redacted)
        assertNull(privItem.title)
        assertNull(privItem.agentName)
    }
}
