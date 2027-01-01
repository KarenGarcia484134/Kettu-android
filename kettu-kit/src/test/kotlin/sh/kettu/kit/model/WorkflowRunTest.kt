package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

class WorkflowRunTest {
    private fun step(
        id: String,
        state: StepState = StepState.NOT_REACHED,
        held: HeldByUser? = null,
        skipped: Boolean = false,
    ) = TaskStepSummary(id = id, name = id, state = state, heldByUser = held, skipped = skipped)

    private fun task(vararg steps: TaskStepSummary, status: TaskStatus = TaskStatus.RUNNING) = TaskSummary(
        id = "t",
        projectPath = "/work/app",
        title = "Tidy up",
        workflowId = "w",
        workflowName = "Small change",
        status = status,
        steps = steps.toList(),
    )

    @Test
    fun `a step that was left out or never came is not done, whatever else is known of it`() {
        assertEquals(StepLook.CUT, stepLook(step("a", StepState.RUNNING, skipped = true), over = false))
        assertEquals(StepLook.CUT, stepLook(step("a", StepState.DONE, skipped = true), over = true))
        assertEquals(StepLook.DONE, stepLook(step("a", StepState.DONE), over = true))
        assertEquals(StepLook.CUT, stepLook(step("a", StepState.RUNNING), over = true))
        assertEquals(StepLook.HELD, stepLook(step("a", StepState.RUNNING, HeldByUser.STOPPED), over = false))
        assertEquals(StepLook.ASK, stepLook(step("a", StepState.NEEDS_YOU), over = false))
        assertEquals(StepLook.BAD, stepLook(step("a", StepState.ERROR), over = false))
        assertEquals(StepLook.WAIT, stepLook(step("a", StepState.WAITING), over = false))
    }

    @Test
    fun `the title tells of what waits for the user first and leaves out steps that are not done`() {
        val running = runFocus(
            task(step("a", StepState.DONE), step("b", skipped = true), step("c", StepState.RUNNING), step("d")),
        )
        assertEquals(StepLook.RUN, running.look)
        assertEquals(2 to 3, running.at to running.total)

        val asking = runFocus(
            task(step("a", StepState.RUNNING), step("b", StepState.NEEDS_YOU), step("c", StepState.ERROR)),
        )
        assertEquals(StepLook.ASK, asking.look)
        assertEquals(listOf("b"), asking.steps.map { it.id })
        assertEquals(2, asking.at)

        val between = runFocus(task(step("a", StepState.DONE), step("b"), step("c")))
        assertTrue(between.steps.isEmpty())
        assertEquals(2 to 3, between.at to between.total)
    }

    @Test
    fun `a long workflow folds what is done but the last and what comes but the next`() {
        fun looks(done: Int, run: Int, wait: Int) =
            List(done) { StepLook.DONE } + List(run) { StepLook.RUN } + List(wait) { StepLook.WAIT }
        assertEquals(FoldedEnds(0, 0), foldedEnds(looks(3, 1, 2)))
        assertEquals(FoldedEnds(3, 5), foldedEnds(looks(4, 1, 6)))
        // A single row is not worth folding.
        assertEquals(FoldedEnds(0, 3), foldedEnds(looks(2, 1, 4)))
        assertEquals(FoldedEnds(6, 0), foldedEnds(looks(7, 1, 0)))
    }

    @Test
    fun `a step's time is that of its latest round`() {
        val once = TaskStepSummary(id = "a", name = "a", startedAt = 1_000.0, endedAt = 4_000.0)
        assertEquals(3_000.0, stepTook(once))
        assertEquals(1_000.0, stepTook(once.copy(roundStartedAt = 3_000.0)))
        assertNull(stepTook(once.copy(endedAt = null)))
        assertEquals(9_000.0, stepsTook(listOf(once, once.copy(startedAt = 8_000.0, endedAt = 10_000.0))))
        assertNull(stepsTook(listOf(once.copy(startedAt = null, endedAt = null))))
    }

    @Test
    fun `reads what a newer host tells of a run, and an older host's task without it`() {
        val newer = KettuJson.decodeFromString<TaskSummary>(
            """
            {"id":"t","projectPath":"/p","title":"T","workflowId":"w","workflowName":"W","status":"done",
             "endedEarly":true,"result":"Total no longer adds postage twice",
             "steps":[{"id":"a","name":"01 Plan","displayName":"Plan","state":"done","did":"Two files to change",
                       "roundStartedAt":5,"startedAt":1,"endedAt":9},
                      {"id":"b","name":"02 Test","state":"not_reached","skipped":true,"question":null},
                      {"id":"c","name":"03 Ship","state":"not_reached","startedAt":7,"stoppedHalfway":true}]}
            """.trimIndent(),
        )
        assertTrue(newer.endedEarly)
        assertEquals(listOf("c"), newer.stepsCutShort.map { it.id })
        assertEquals("Total no longer adds postage twice", newer.result)
        assertEquals("Two files to change", newer.steps[0].did)
        assertEquals("Plan", newer.steps[0].displayName)
        assertEquals(listOf("b"), newer.skippedStepIds)

        val older = ModelJson.decodeFromString<TaskSummary>(
            """
            {"id":"t","projectPath":"/p","title":"T","workflowId":"w","workflowName":"W","status":"running",
             "endedEarly":null,"result":null,"steps":[{"id":"a","name":"Plan","state":"running","skipped":null,"stoppedHalfway":null,"did":null}]}
            """.trimIndent(),
        )
        assertFalse(older.endedEarly)
        assertNull(older.result)
        assertFalse(older.steps[0].skipped)
        assertFalse(older.steps[0].stoppedHalfway)
        assertNull(older.steps[0].did)

        val delivery = """{"id":"d","taskId":"t","title":"T","status":"done"%s}"""
        assertEquals("Done", KettuJson.decodeFromString<TaskDeliveryEntry>(delivery.format(""","result":"Done"""")).result)
        assertNull(KettuJson.decodeFromString<TaskDeliveryEntry>(delivery.format("")).result)
    }

    @Test
    fun `only a request leads to the step's session, and all else that waits to the task's page`() {
        val waits = step("a", StepState.NEEDS_YOU).copy(sessionId = "s")
        fun press(need: TaskNeed?, of: TaskStepSummary = waits, asking: Boolean = false) = stepPress(
            of,
            TaskView(
                summary = task(of),
                text = "",
                pace = Pace.BALANCED,
                workflow = Workflow(name = ""),
                workflowHash = "",
                rounds = listOf(RoundView(id = "r", stepId = "a", n = 1, asking = asking)),
                needs = listOfNotNull(need),
            ),
        )
        val request = TaskNeed.Asking(stepId = "a", roundId = "r", sessionId = "s")
        assertEquals(StepPress.SESSION, press(request))
        assertEquals(StepPress.SESSION, press(null, asking = true))
        assertEquals(StepPress.ANSWER, press(request.copy(question = "Which one?")))
        assertEquals(StepPress.PAGE, press(TaskNeed.Review("a", "r")))
        assertEquals(StepPress.PAGE, press(TaskNeed.Person("a", "r")))
        assertEquals(StepPress.PAGE, press(TaskNeed.CircuitBreaker("a", CircuitBreakerKind.MAX_ROUNDS, 5, 1.0, 5)))
        assertEquals(StepPress.PAGE, press(request, of = waits.copy(sessionId = null)))
        assertEquals(StepPress.RETRY, press(TaskNeed.Blocked("a", BlockedReason.NoAgent)))
        assertEquals(StepPress.RETRY, stepPress(step("a", StepState.ERROR), view = null))
        // The page tells what it is while the task has not been read.
        assertEquals(StepPress.PAGE, stepPress(waits, view = null))
    }

    @Test
    fun `reads what a step's session is on, whatever shape it has`() {
        fun session(activity: String) = ModelJson.decodeFromString<SessionSummary>(
            """{"id":"s","agentId":"a","projectPath":"/p","status":"running"$activity}""",
        ).activity
        assertEquals(
            "src/total.ts",
            session(""","activity":{"entryId":"e","toolKind":"read","title":"Read","detail":"src/total.ts","startedAt":1}""")
                ?.detail,
        )
        assertNull(session(""))
        assertNull(session(""","activity":null"""))
        assertNull(session(""","activity":"reading""""))
        assertNull(session(""","activity":{"title":{"text":"Read"}}"""))
    }

    @Test
    fun `an older or refusing host offers no steps to leave out`() {
        assertTrue(WorkflowHostCapabilities.supportsSkipStep("0.2.4"))
        assertTrue(WorkflowHostCapabilities.supportsFinishEarly("0.0.0"))
        assertFalse(WorkflowHostCapabilities.supportsSkipStep("0.2.3"))
        assertFalse(WorkflowHostCapabilities.supportsFinishEarly(null))
        assertFalse(
            WorkflowHostCapabilities.supportsSkipStep("0.3.0", setOf(WorkflowHostCapabilities.METHOD_SKIP_STEP)),
        )
    }
}
