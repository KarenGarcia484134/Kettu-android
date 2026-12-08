package sh.kettu.android.system

import androidx.compose.ui.graphics.toArgb
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.DarkKettuColors
import sh.kettu.android.theme.LightKettuColors
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.PlanItem
import sh.kettu.kit.model.PlanProgress
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.push.HostAttention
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
        pendingApproval: LivePendingApproval? = null,
        hasLiveSnapshot: Boolean = true,
        hostDisconnectedAtMs: Long? = null,
        hostLastSyncAtMs: Long = 0L,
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
        pendingApproval = pendingApproval,
        hasLiveSnapshot = hasLiveSnapshot,
        hostDisconnectedAtMs = hostDisconnectedAtMs,
        hostLastSyncAtMs = hostLastSyncAtMs,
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
        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "en"
            assertEquals("1h 20m", LiveUpdateReducer.formatLimitCountdown(state.limitResetsAtMs, now))
            assertEquals("1h20m", LiveUpdateReducer.formatShortLimitCountdown(state.limitResetsAtMs, now))
            assertNull(LiveUpdateReducer.formatLimitCountdown(state.limitResetsAtMs, resetsAt + 1_000L))

            KettuStrings.currentLocale = "zh-CN"
            assertEquals("1 小时 20 分钟", LiveUpdateReducer.formatLimitCountdown(state.limitResetsAtMs, now))
            assertEquals("1时20分", LiveUpdateReducer.formatShortLimitCountdown(state.limitResetsAtMs, now))
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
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

    @Test
    fun liveUpdateContentLeadsWithLeadSessionAndUsesRealProgressBarSpec() {
        val reducer = LiveUpdateReducer()
        val s1 = session(
            hostName = "friendMac",
            sessionId = "s-1",
            agentId = "antigravity~main",
            agentName = "Google Antigravity",
            title = "Agent Gateway And API Integration Design",
            plan = PlanProgress(done = 2, total = 5, current = PlanProgress.Step(2, "Verify endpoints")),
            turnStartedAtMs = 1_000L,
        )
        val s2 = session(
            hostName = "friendMac",
            sessionId = "s-2",
            agentId = "antigravity~main",
            agentName = "Google Antigravity",
            title = "iOS App Cross-Platform Migration",
            plan = PlanProgress(done = 4, total = 4, current = null),
            turnStartedAtMs = 2_000L,
        )

        val state = reducer.reduce(
            sessions = listOf(s1, s2),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 3_000L,
        )
        assertTrue(state.canFetchDigest)

        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            val content = buildLiveUpdateContent(state, nowMs = 3_000L)
            assertEquals("Agent Gateway And API Integration Design", content.title)
            assertEquals("第 3/5 步 · Verify endpoints", content.body)
            assertEquals("friendMac · 另有 1 个运行中", content.subText)
            assertEquals("2/5", content.chipText)

            val barSpec = resolveLiveProgressBarSpec(state)
            assertTrue(barSpec is LiveProgressBarSpec.Segmented)
            val segmented = barSpec as LiveProgressBarSpec.Segmented
            assertEquals(
                listOf(
                    LiveProgressSegmentKind.COMPLETED,
                    LiveProgressSegmentKind.COMPLETED,
                    LiveProgressSegmentKind.ACTIVE,
                    LiveProgressSegmentKind.PENDING,
                    LiveProgressSegmentKind.PENDING,
                ),
                segmented.segments,
            )
            assertEquals(250, segmented.progress)

            // A running session whose plan is already 4/4 falls back cleanly to indeterminate progress.
            val completedPlanOnly = reducer.reduce(
                sessions = listOf(s2),
                appInForeground = false,
                showLockScreenDetails = true,
                nowMs = 4_000L,
            )
            assertEquals(LiveProgressBarSpec.Indeterminate, resolveLiveProgressBarSpec(completedPlanOnly))
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun fluidCloudCapsuleChipPrioritizesPlanAndYieldsToChronometerWhenNoPlan() {
        val reducer = LiveUpdateReducer()
        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"

            // 单会话无多步 Plan 运行中：chipText 返回 null，让胶囊右翼展示系统原生实时计时器
            val runningNoPlan = reducer.reduce(
                sessions = listOf(session(sessionId = "s-run", status = SessionStatus.RUNNING, plan = null)),
                appInForeground = false,
                showLockScreenDetails = true,
                nowMs = 5_000L,
            )
            assertNull(buildLiveShortCriticalChip(runningNoPlan, nowMs = 5_000L))

            // 单会话隐私隐藏运行中：同样返回 null，保持原生计时器且不泄露信息
            val runningRedacted = reducer.reduce(
                sessions = listOf(session(sessionId = "s-run", status = SessionStatus.RUNNING, plan = PlanProgress(2, 5))),
                appInForeground = false,
                showLockScreenDetails = false,
                nowMs = 6_000L,
            )
            assertNull(buildLiveShortCriticalChip(runningRedacted, nowMs = 6_000L))

            // 单会话有多步未完成 Plan：优先展示步数 2/5
            val runningWithPlan = reducer.reduce(
                sessions = listOf(session(sessionId = "s-run", status = SessionStatus.RUNNING, plan = PlanProgress(2, 5))),
                appInForeground = false,
                showLockScreenDetails = true,
                nowMs = 7_000L,
            )
            assertEquals("2/5", buildLiveShortCriticalChip(runningWithPlan, nowMs = 7_000L))

            // 多会话并发无 Plan：展示并发总数
            val multiRunning = reducer.reduce(
                sessions = listOf(
                    session(sessionId = "s-1", status = SessionStatus.RUNNING),
                    session(sessionId = "s-2", status = SessionStatus.RUNNING),
                    session(sessionId = "s-3", status = SessionStatus.RUNNING),
                ),
                appInForeground = false,
                showLockScreenDetails = true,
                nowMs = 8_000L,
            )
            assertEquals("3运行中", buildLiveShortCriticalChip(multiRunning, nowMs = 8_000L))

            // WAITING 单请求 / 多请求 / 脱敏
            val waitingSingle = reducer.reduce(
                sessions = listOf(session(sessionId = "s-w1", status = SessionStatus.AWAITING_PERMISSION, permissionCount = 1)),
                appInForeground = false,
                showLockScreenDetails = true,
                nowMs = 9_000L,
            )
            assertEquals("待审批", buildLiveShortCriticalChip(waitingSingle, nowMs = 9_000L))

            val waitingRedacted = reducer.reduce(
                sessions = listOf(session(sessionId = "s-w1", status = SessionStatus.AWAITING_PERMISSION, permissionCount = 1)),
                appInForeground = false,
                showLockScreenDetails = false,
                nowMs = 9_500L,
            )
            assertEquals("1待批", buildLiveShortCriticalChip(waitingRedacted, nowMs = 9_500L))

            val waitingMulti = reducer.reduce(
                sessions = listOf(
                    session(sessionId = "s-w1", status = SessionStatus.AWAITING_PERMISSION, permissionCount = 1),
                    session(sessionId = "s-w2", status = SessionStatus.AWAITING_PERMISSION, permissionCount = 1),
                ),
                appInForeground = false,
                showLockScreenDetails = true,
                nowMs = 10_000L,
            )
            assertEquals("2待批", buildLiveShortCriticalChip(waitingMulti, nowMs = 10_000L))
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun fluidCloudApprovalActionsRespectBiometricAndLockScreenPrivacy() {
        val reducer = LiveUpdateReducer()
        val approval = LivePendingApproval(
            allowOnce = HostAttention.AllowOnce(requestId = "req-42", optionId = "opt-allow-once"),
            summary = "Run ./gradlew :app:testDebugUnitTest",
        )
        val waitingSnap = session(
            sessionId = "s-wait",
            status = SessionStatus.AWAITING_PERMISSION,
            permissionCount = 1,
            pendingApproval = approval,
        )

        // 1. 正常单请求且未开启生物验证：提供「拒绝 + 允许一次」双钮，且正文优先展示待审批命令摘要
        val normalState = reducer.reduce(
            sessions = listOf(waitingSnap),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 2_000L,
            requireBiometricForAllow = false,
        )
        val normalActions = resolveLiveNotificationActions(normalState)
        assertTrue(normalActions is LiveNotificationActionsSpec.Approval)
        normalActions as LiveNotificationActionsSpec.Approval
        assertEquals("req-42", normalActions.requestId)
        assertEquals("opt-allow-once", normalActions.optionId)
        assertTrue(normalActions.allowOnceEnabled)
        assertEquals("Run ./gradlew :app:testDebugUnitTest", buildLiveUpdateContent(normalState, 2_000L).body)

        // 2. 开启「允许前需生物验证」：仅允许拒绝，禁用允许一次按钮
        val biometricState = reducer.reduce(
            sessions = listOf(waitingSnap),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 3_000L,
            requireBiometricForAllow = true,
        )
        val biometricActions = resolveLiveNotificationActions(biometricState) as LiveNotificationActionsSpec.Approval
        assertFalse(biometricActions.allowOnceEnabled)

        // 3. 开启「锁屏隐藏敏感内容」：不透出 allowOnce，彻底隐藏审批按钮
        val redactedState = reducer.reduce(
            sessions = listOf(waitingSnap),
            appInForeground = false,
            showLockScreenDetails = false,
            nowMs = 4_000L,
            requireBiometricForAllow = false,
        )
        assertNull(redactedState.leadAllowOnce)
        assertEquals(LiveNotificationActionsSpec.None, resolveLiveNotificationActions(redactedState))

        // 4. 多请求并发待审批：收敛为单一「打开总览」动作
        val multiWaiting = reducer.reduce(
            sessions = listOf(
                waitingSnap,
                session(sessionId = "s-wait-2", status = SessionStatus.AWAITING_PERMISSION, permissionCount = 1),
            ),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 5_000L,
        )
        assertNull(multiWaiting.leadAllowOnce)
        assertEquals(LiveNotificationActionsSpec.OpenOverview, resolveLiveNotificationActions(multiWaiting))

        // 5. Destructive permission offers only Deny and Open (never Allow once).
        val destructiveSnap = session(
            sessionId = "s-destr",
            status = SessionStatus.AWAITING_PERMISSION,
            permissionCount = 1,
            pendingApproval = LivePendingApproval(
                allowOnce = HostAttention.AllowOnce(requestId = "req-d1", optionId = "opt-allow-once"),
                summary = "Run git worktree remove --force",
                isDestructive = true,
                denyRequestId = "req-d1",
            ),
        )
        val destructiveState = reducer.reduce(
            sessions = listOf(destructiveSnap),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 6_000L,
            requireBiometricForAllow = false,
        )
        assertNull(destructiveState.leadAllowOnce)
        assertTrue(destructiveState.leadApprovalIsDestructive)
        val destructiveActions = resolveLiveNotificationActions(destructiveState) as LiveNotificationActionsSpec.Approval
        assertEquals("req-d1", destructiveActions.requestId)
        assertFalse(destructiveActions.allowOnceEnabled)
        assertTrue(destructiveActions.openActionEnabled)
    }

    @Test
    fun fluidCloudUsesFoxOrangeForWaitingAndFullBarsForDoneAndLimit() {
        // D4：浅色与深色模式 WAITING 强调色统一为狐狸橙 attDot
        assertEquals(
            LightKettuColors.attDot.toArgb(),
            resolveLiveAccentColorArgb(LiveUpdatePhase.WAITING, LightKettuColors),
        )
        assertEquals(
            DarkKettuColors.attDot.toArgb(),
            resolveLiveAccentColorArgb(LiveUpdatePhase.WAITING, DarkKettuColors),
        )

        // D5：DONE 满格绿条 + 知道了；LIMIT 满格红条 + 知道了；普通 ERROR 无满格条（走 BigTextStyle）+ 知道了
        val doneState = LiveUpdateState(phase = LiveUpdatePhase.DONE, leadKey = "h:s1")
        assertEquals(LiveTerminalBarSpec.FullSuccess, resolveTerminalProgressBarSpec(doneState))
        assertEquals(
            LiveNotificationActionsSpec.DismissTransient("h:s1"),
            resolveLiveNotificationActions(doneState),
        )

        val limitState = LiveUpdateState(
            phase = LiveUpdatePhase.ERROR,
            leadKey = "h:s2",
            limitLabel = "5-hour",
            limitResetsAtMs = 999_999L,
        )
        assertEquals(LiveTerminalBarSpec.FullLimitDanger, resolveTerminalProgressBarSpec(limitState))
        assertEquals(
            LiveNotificationActionsSpec.DismissTransient("h:s2"),
            resolveLiveNotificationActions(limitState),
        )

        val plainErrorState = LiveUpdateState(
            phase = LiveUpdatePhase.ERROR,
            leadKey = "h:s3",
            leadError = "Process exited with code 1",
        )
        assertNull(resolveTerminalProgressBarSpec(plainErrorState))
        assertEquals(
            LiveNotificationActionsSpec.DismissTransient("h:s3"),
            resolveLiveNotificationActions(plainErrorState),
        )
    }

    @Test
    fun offlineCacheSnapshotOnColdStartDoesNotResurrectStaleRunningCard() {
        val reducer = LiveUpdateReducer()
        val twoDaysAgo = 1_000_000L
        val now = twoDaysAgo + 43L * 60 * 60 * 1_000L

        // 冷启动仅加载了磁盘离线缓存（hasLiveSnapshot = false），即使缓存里标着 RUNNING 也绝不唤醒卡片
        val cachedRunning = session(
            sessionId = "wf-step-5",
            origin = SessionOrigin.TASK,
            status = SessionStatus.RUNNING,
            turnStartedAtMs = twoDaysAgo,
            updatedAtMs = twoDaysAgo,
            hostOnline = false,
            hasLiveSnapshot = false,
        )
        val coldStartState = reducer.reduce(
            sessions = listOf(cachedRunning),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = now,
        )
        assertEquals(LiveUpdatePhase.IDLE, coldStartState.phase)
        assertFalse(reducer.hasActiveTracking)

        // 主机上线并同步到最新终态快照（错过运行到结束的瞬时事件）-> 直接保持 IDLE 撤卡
        val syncedDone = cachedRunning.copy(
            status = SessionStatus.READY,
            turnStartedAtMs = null,
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = (twoDaysAgo + 120_000L).toDouble()),
            hostOnline = true,
            hasLiveSnapshot = true,
            hostLastSyncAtMs = now,
        )
        val afterSync = reducer.reduce(
            sessions = listOf(syncedDone),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = now + 1_000L,
        )
        assertEquals(LiveUpdatePhase.IDLE, afterSync.phase)
    }

    @Test
    fun trackedActiveSessionArchivedOrDisappearingSettlesToDoneWithTtlAndClears() {
        val reducer = LiveUpdateReducer()
        val start = 10_000L
        val running = session(
            sessionId = "s-wf-step",
            title = "Step 5 · Verify",
            origin = SessionOrigin.TASK,
            status = SessionStatus.RUNNING,
            turnStartedAtMs = start,
            updatedAtMs = start,
            plan = PlanProgress(done = 4, total = 5, current = PlanProgress.Step(4, "Verify")),
        )
        val active = reducer.reduce(
            sessions = listOf(running),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = start + 1_000L,
        )
        assertEquals(LiveUpdatePhase.RUNNING, active.phase)

        // 场景 A：活跃步骤会话跑完后被归档（archived = true）-> 进入 DONE 满绿条 + 30s 自动退场
        val archivedDone = running.copy(
            status = SessionStatus.READY,
            archived = true,
            plan = PlanProgress(done = 5, total = 5, current = null),
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = (start + 5_000L).toDouble()),
        )
        val doneOnArchive = reducer.reduce(
            sessions = listOf(archivedDone),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = start + 5_000L,
        )
        assertEquals(LiveUpdatePhase.DONE, doneOnArchive.phase)
        assertEquals(start + 5_000L + LiveUpdateReducer.DONE_TTL_MS, doneOnArchive.expiresAtMs)
        assertEquals(LiveTerminalBarSpec.FullSuccess, resolveTerminalProgressBarSpec(doneOnArchive))
        assertEquals(
            LiveNotificationActionsSpec.DismissTransient("host-1:s-wf-step"),
            resolveLiveNotificationActions(doneOnArchive),
        )
        // 30s TTL 到期后归回 IDLE（触发 cancel）
        val afterArchiveExpiry = reducer.reduce(
            sessions = listOf(archivedDone),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = start + 5_000L + LiveUpdateReducer.DONE_TTL_MS,
        )
        assertEquals(LiveUpdatePhase.IDLE, afterArchiveExpiry.phase)

        // 场景 B：活跃会话直接从快照列表消失（emptyList，且非 removeHost）-> 进入 DONE 30s 自动退场，不漏成僵尸卡
        val running2 = session(
            sessionId = "s-vanish",
            title = "Workflow Step",
            status = SessionStatus.RUNNING,
            turnStartedAtMs = 100_000L,
            updatedAtMs = 100_000L,
        )
        assertEquals(
            LiveUpdatePhase.RUNNING,
            reducer.reduce(listOf(running2), appInForeground = false, showLockScreenDetails = true, nowMs = 101_000L).phase,
        )
        val vanishedDone = reducer.reduce(
            sessions = emptyList(),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 105_000L,
        )
        assertEquals(LiveUpdatePhase.DONE, vanishedDone.phase)
        assertEquals("host-1:s-vanish", vanishedDone.leadKey)
        assertFalse(vanishedDone.canFetchDigest)
        assertEquals(105_000L + LiveUpdateReducer.DONE_TTL_MS, vanishedDone.expiresAtMs)

        // 30s 到期后自动回到 IDLE
        val vanishedExpired = reducer.reduce(
            sessions = emptyList(),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 105_000L + LiveUpdateReducer.DONE_TTL_MS,
        )
        assertEquals(LiveUpdatePhase.IDLE, vanishedExpired.phase)

        // 场景 C：用户本机主动删除会话调用 forgetSession 后列表消失 -> 直接静默回 IDLE，不误弹 DONE
        val running3 = session(sessionId = "s-deleted", turnStartedAtMs = 200_000L, updatedAtMs = 200_000L)
        assertEquals(
            LiveUpdatePhase.RUNNING,
            reducer.reduce(listOf(running3), appInForeground = false, showLockScreenDetails = true, nowMs = 201_000L).phase,
        )
        reducer.forgetSession("host-1:s-deleted")
        assertEquals(
            LiveUpdatePhase.IDLE,
            reducer.reduce(emptyList(), appInForeground = false, showLockScreenDetails = true, nowMs = 202_000L).phase,
        )
    }

    @Test
    fun staleRunningHeartbeatExpiresWhileLiveMultiStepTaskRefreshesWithoutFalseCancel() {
        val reducer = LiveUpdateReducer()
        val t0 = 1_000_000L

        // 1. 长时间没有任何新同步也没有会话变更 -> 超过 30 分钟自动退场回 IDLE，不再无限计时
        val silentSession = session(
            sessionId = "s-silent",
            status = SessionStatus.RUNNING,
            turnStartedAtMs = t0,
            updatedAtMs = t0,
            hostLastSyncAtMs = t0,
        )
        val first = reducer.reduce(listOf(silentSession), appInForeground = false, showLockScreenDetails = true, nowMs = t0)
        assertEquals(LiveUpdatePhase.RUNNING, first.phase)
        assertEquals(t0 + LiveUpdateReducer.ACTIVE_STALE_TIMEOUT_MS, first.expiresAtMs)

        // 29 分 59 秒仍存活
        val justBeforeStale = reducer.reduce(
            listOf(silentSession),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = t0 + LiveUpdateReducer.ACTIVE_STALE_TIMEOUT_MS - 1_000L,
        )
        assertEquals(LiveUpdatePhase.RUNNING, justBeforeStale.phase)

        // 满 30 分钟无新鲜快照推进 -> 自动退出活跃态（IDLE），杜绝 43 小时僵尸卡
        val staleCleared = reducer.reduce(
            listOf(silentSession),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = t0 + LiveUpdateReducer.ACTIVE_STALE_TIMEOUT_MS,
        )
        assertEquals(LiveUpdatePhase.IDLE, staleCleared.phase)

        // 2. 正常多步长耗时任务：持续有主机心跳同步或步骤进度推进（总时长 50 分钟）-> 绝不被误取消且保持原计时起点
        val multiStep = session(
            sessionId = "s-long-multi",
            status = SessionStatus.RUNNING,
            turnStartedAtMs = t0,
            updatedAtMs = t0,
            plan = PlanProgress(done = 1, total = 5, current = PlanProgress.Step(1, "Step 2")),
            hostLastSyncAtMs = t0,
        )
        assertEquals(
            LiveUpdatePhase.RUNNING,
            reducer.reduce(listOf(multiStep), appInForeground = false, showLockScreenDetails = true, nowMs = t0).phase,
        )

        val at15m = multiStep.copy(hostLastSyncAtMs = t0 + 15 * 60_000L)
        val s15 = reducer.reduce(listOf(at15m), appInForeground = false, showLockScreenDetails = true, nowMs = t0 + 15 * 60_000L)
        assertEquals(LiveUpdatePhase.RUNNING, s15.phase)
        assertEquals(t0, s15.startedAtMs)
        assertEquals(t0 + 15 * 60_000L + LiveUpdateReducer.ACTIVE_STALE_TIMEOUT_MS, s15.expiresAtMs)

        val at35m = at15m.copy(
            plan = PlanProgress(done = 3, total = 5, current = PlanProgress.Step(3, "Step 4")),
            updatedAtMs = t0 + 35 * 60_000L,
            hostLastSyncAtMs = t0 + 35 * 60_000L,
        )
        val s35 = reducer.reduce(listOf(at35m), appInForeground = false, showLockScreenDetails = true, nowMs = t0 + 35 * 60_000L)
        assertEquals(LiveUpdatePhase.RUNNING, s35.phase)
        assertEquals(t0, s35.startedAtMs)

        val at50m = at35m.copy(hostLastSyncAtMs = t0 + 50 * 60_000L)
        val s50 = reducer.reduce(listOf(at50m), appInForeground = false, showLockScreenDetails = true, nowMs = t0 + 50 * 60_000L)
        assertEquals(LiveUpdatePhase.RUNNING, s50.phase)
        assertEquals(t0, s50.startedAtMs)
    }

    @Test
    fun hostDisconnectClearsRunningAfterGracePeriodAndResumesOnQuickReconnect() {
        val reducer = LiveUpdateReducer()
        val t0 = 500_000L
        val onlineRunning = session(
            sessionId = "s-net",
            status = SessionStatus.RUNNING,
            turnStartedAtMs = t0,
            updatedAtMs = t0,
            hostOnline = true,
            hostLastSyncAtMs = t0,
        )
        assertEquals(
            LiveUpdatePhase.RUNNING,
            reducer.reduce(listOf(onlineRunning), appInForeground = false, showLockScreenDetails = true, nowMs = t0).phase,
        )

        // t0 + 10s 主机断线：在 2 分钟宽限内保留卡片，但 expiresAtMs 立刻收紧到断线后 2 分钟
        val disconnectAt = t0 + 10_000L
        val offlineRunning = onlineRunning.copy(
            hostOnline = false,
            hostDisconnectedAtMs = disconnectAt,
        )
        val duringGrace = reducer.reduce(
            listOf(offlineRunning),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = disconnectAt + 60_000L,
        )
        assertEquals(LiveUpdatePhase.RUNNING, duringGrace.phase)
        assertEquals(disconnectAt + LiveUpdateReducer.OFFLINE_GRACE_MS, duringGrace.expiresAtMs)

        // 超过 2 分钟仍离线 -> 自动收口回 IDLE，不误弹 DONE 也不继续空跑计时
        val afterGrace = reducer.reduce(
            listOf(offlineRunning),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = disconnectAt + LiveUpdateReducer.OFFLINE_GRACE_MS,
        )
        assertEquals(LiveUpdatePhase.IDLE, afterGrace.phase)

        // 若另一个会话在宽限期内快速重连恢复在线，则无缝恢复 30 分钟心跳
        val quick = session(sessionId = "s-quick", turnStartedAtMs = t0, updatedAtMs = t0, hostLastSyncAtMs = t0)
        reducer.reduce(listOf(quick), appInForeground = false, showLockScreenDetails = true, nowMs = t0)
        val briefDrop = quick.copy(hostOnline = false, hostDisconnectedAtMs = t0 + 5_000L)
        assertEquals(
            LiveUpdatePhase.RUNNING,
            reducer.reduce(listOf(briefDrop), appInForeground = false, showLockScreenDetails = true, nowMs = t0 + 25_000L).phase,
        )
        val reconnected = quick.copy(hostOnline = true, hostDisconnectedAtMs = null, hostLastSyncAtMs = t0 + 30_000L)
        val resumed = reducer.reduce(listOf(reconnected), appInForeground = false, showLockScreenDetails = true, nowMs = t0 + 30_000L)
        assertEquals(LiveUpdatePhase.RUNNING, resumed.phase)
        assertEquals(t0 + 30_000L + LiveUpdateReducer.ACTIVE_STALE_TIMEOUT_MS, resumed.expiresAtMs)
    }

    @Test
    fun staleRunningSnapshotWithEndedLastTurnSettlesImmediately() {
        val reducer = LiveUpdateReducer()
        val t0 = 10_000L
        val running = session(sessionId = "s-dirty", status = SessionStatus.RUNNING, turnStartedAtMs = t0, updatedAtMs = t0)
        assertEquals(
            LiveUpdatePhase.RUNNING,
            reducer.reduce(listOf(running), appInForeground = false, showLockScreenDetails = true, nowMs = t0 + 1_000L).phase,
        )

        // 脏快照：status 仍停在 RUNNING，但 lastTurn.endedAt 已不早于 turnStartedAtMs -> 立即识别为已结束并转 DONE 退场
        val dirtyEnded = running.copy(
            lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = (t0 + 5_000L).toDouble()),
        )
        assertTrue(dirtyEnded.hasStaleEndedTurn)
        assertFalse(dirtyEnded.isActiveRunning)

        val settled = reducer.reduce(
            sessions = listOf(dirtyEnded),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = t0 + 6_000L,
        )
        assertEquals(LiveUpdatePhase.DONE, settled.phase)
        assertEquals(t0 + 6_000L + LiveUpdateReducer.DONE_TTL_MS, settled.expiresAtMs)
    }

    @Test
    fun liveUpdateMaintenancePlanSchedulesHeartbeatLeaseRepostAndTightensOnDisconnect() {
        val t0 = 1_000_000L
        val activeState = LiveUpdateState(
            phase = LiveUpdatePhase.RUNNING,
            leadKey = "h:s1",
            startedAtMs = t0,
            expiresAtMs = t0 + LiveUpdateReducer.ACTIVE_STALE_TIMEOUT_MS,
        )

        // 1. 首次发布：系统租约 30m，调度 15m 后做心跳续约检查
        assertEquals(
            LiveUpdatesController.ACTIVE_NOTIFICATION_LEASE_MS,
            resolveActiveNotificationTimeoutMs(activeState.expiresAtMs, t0),
        )
        val initialPlan = resolveLiveUpdateMaintenancePlan(
            state = activeState,
            lastPostedAtMs = 0L,
            lastPostedTimeoutDeadlineMs = 0L,
            nowMs = t0,
        )
        assertFalse(initialPlan.forceRepostForLease)
        assertEquals(LiveUpdateMaintenanceAction.HEARTBEAT_CHECK, initialPlan.action)
        assertEquals(LiveUpdatesController.ACTIVE_LEASE_RENEW_INTERVAL_MS, initialPlan.nextDelayMs)

        // 2. 满 15m 心跳续约点：强制重发刷新系统 setTimeoutAfter，若过期时间未延展则紧接排 15m 后的 EXPIRE_CHECK
        val at15m = t0 + LiveUpdatesController.ACTIVE_LEASE_RENEW_INTERVAL_MS
        val renewPlan = resolveLiveUpdateMaintenancePlan(
            state = activeState,
            lastPostedAtMs = t0,
            lastPostedTimeoutDeadlineMs = t0 + LiveUpdatesController.ACTIVE_NOTIFICATION_LEASE_MS,
            nowMs = at15m,
        )
        assertTrue(renewPlan.forceRepostForLease)
        assertEquals(LiveUpdateMaintenanceAction.EXPIRE_CHECK, renewPlan.action)
        assertEquals(LiveUpdatesController.ACTIVE_LEASE_RENEW_INTERVAL_MS, renewPlan.nextDelayMs)

        // 3. 主机断线切入 2 分钟宽限：立即强制重发把系统超时缩短到 2 分钟，并调度 EXPIRE_CHECK
        val at5m = t0 + 5 * 60_000L
        val offlineState = activeState.copy(expiresAtMs = at5m + LiveUpdateReducer.OFFLINE_GRACE_MS)
        assertEquals(
            LiveUpdateReducer.OFFLINE_GRACE_MS,
            resolveActiveNotificationTimeoutMs(offlineState.expiresAtMs, at5m),
        )
        val tightenedPlan = resolveLiveUpdateMaintenancePlan(
            state = offlineState,
            lastPostedAtMs = t0,
            lastPostedTimeoutDeadlineMs = t0 + LiveUpdatesController.ACTIVE_NOTIFICATION_LEASE_MS,
            nowMs = at5m,
        )
        assertTrue(tightenedPlan.forceRepostForLease)
        assertEquals(LiveUpdateMaintenanceAction.EXPIRE_CHECK, tightenedPlan.action)
        assertEquals(LiveUpdateReducer.OFFLINE_GRACE_MS, tightenedPlan.nextDelayMs)

        // 4. 瞬态 DONE：直接按 30s TTL 调度 EXPIRE_CHECK，不触发活跃续约重发
        val doneState = LiveUpdateState(
            phase = LiveUpdatePhase.DONE,
            leadKey = "h:s1",
            expiresAtMs = at5m + LiveUpdateReducer.DONE_TTL_MS,
        )
        val donePlan = resolveLiveUpdateMaintenancePlan(
            state = doneState,
            lastPostedAtMs = t0,
            lastPostedTimeoutDeadlineMs = at5m + LiveUpdateReducer.OFFLINE_GRACE_MS,
            nowMs = at5m,
        )
        assertFalse(donePlan.forceRepostForLease)
        assertEquals(LiveUpdateMaintenanceAction.EXPIRE_CHECK, donePlan.action)
        assertEquals(LiveUpdateReducer.DONE_TTL_MS, donePlan.nextDelayMs)
    }
}
