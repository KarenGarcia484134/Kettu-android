package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

/**
 * Which steps the user can leave out of a workflow. The host, the desktop and the phones share this
 * rule and this table of cases, so a change to one of them is made in all.
 */
class WorkflowSkipTest {
    /** A step and where its outcomes lead: steps, `end:done` or `end:dropped`. */
    private class Step(val id: String, vararg val to: List<String>, val by: StepBy = StepBy.AGENT)

    private class Ask(val skipped: List<String>, val step: String, val can: Boolean)

    private class Case(val why: String, val steps: List<Step>, val asks: List<Ask>)

    private fun to(vararg ids: String) = ids.toList()

    private val cases = listOf(
        Case(
            why = "steps in a row, until one is left",
            steps = listOf(
                Step("plan", to("build")),
                Step("build", to("ship")),
                Step("ship", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "plan", true),
                Ask(emptyList(), "build", true),
                Ask(emptyList(), "ship", true),
                Ask(listOf("plan"), "build", true),
                Ask(listOf("plan", "build"), "ship", false),
                Ask(listOf("ship", "plan"), "build", false),
                Ask(listOf("build"), "build", true),
                Ask(emptyList(), "nowhere", false),
            ),
        ),
        Case(
            why = "an arrow back and one that gives the task up are no way forward",
            steps = listOf(
                Step("build", to("check")),
                Step("check", to("ship"), to("build"), to("check"), to("end:dropped")),
                Step("ship", to("end:done"), to("build")),
                Step("never", to("build"), to("end:dropped")),
            ),
            asks = listOf(
                Ask(emptyList(), "check", true),
                Ask(emptyList(), "ship", true),
                Ask(emptyList(), "never", false),
            ),
        ),
        Case(
            why = "outcomes that lead to different places leave the choice to the user",
            steps = listOf(
                Step("triage", to("fix"), to("ask")),
                Step("fix", to("ship"), to("ship")),
                Step("ask", to("ship"), to("end:done")),
                Step("plan", to("ship"), to("ship", "tell")),
                Step("ship", to("end:done"), to("end:done")),
                Step("tell", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "triage", false),
                Ask(emptyList(), "fix", true),
                Ask(emptyList(), "ask", false),
                Ask(emptyList(), "plan", false),
                Ask(emptyList(), "ship", true),
            ),
        ),
        Case(
            why = "a step that splits, the branches, and the one that brings them together",
            steps = listOf(
                Step("split", to("front", "back")),
                Step("front", to("join")),
                Step("back", to("join")),
                Step("join", to("ship"), to("split")),
                Step("ship", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "split", true),
                Ask(listOf("split"), "front", true),
                Ask(listOf("split", "front"), "back", true),
                Ask(listOf("split", "front", "back"), "join", true),
                Ask(listOf("split", "front", "back", "join"), "ship", false),
            ),
        ),
        Case(
            why = "a step that brings branches together and splits again has to merge them",
            steps = listOf(
                Step("split", to("a", "b")),
                Step("a", to("join")),
                Step("b", to("join")),
                Step("join", to("c", "d")),
                Step("c", to("end:done")),
                Step("d", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "join", false),
                Ask(listOf("a", "b"), "join", false),
                Ask(emptyList(), "a", true),
            ),
        ),
        Case(
            why = "so has one of two steps in a row that do so together, whichever is asked about last",
            steps = listOf(
                Step("split", to("a", "b")),
                Step("a", to("join")),
                Step("b", to("join")),
                Step("join", to("tidy")),
                Step("tidy", to("again")),
                Step("again", to("c", "d"), to("join")),
                Step("c", to("end:done")),
                Step("d", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "join", true),
                Ask(emptyList(), "again", true),
                Ask(listOf("join"), "again", true),
                Ask(listOf("again"), "join", true),
                Ask(listOf("join", "tidy"), "again", false),
                Ask(listOf("join", "again"), "tidy", false),
                Ask(listOf("tidy", "again"), "join", false),
            ),
        ),
        Case(
            why = "the user merges nothing, so a step of theirs in between does not help",
            steps = listOf(
                Step("split", to("a", "b")),
                Step("a", to("join")),
                Step("b", to("join")),
                Step("join", to("again"), by = StepBy.YOU),
                Step("again", to("c", "d")),
                Step("c", to("end:done")),
                Step("d", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "again", false),
                Ask(emptyList(), "join", true),
            ),
        ),
    )

    private fun workflowOf(steps: List<Step>) = Workflow(
        name = "Flow",
        steps = steps.map { step ->
            WorkflowStep(
                id = step.id,
                name = step.id,
                by = step.by,
                outcomes = step.to.mapIndexed { at, ids ->
                    val end = when (ids.first()) {
                        "end:done" -> TaskEnd.DONE
                        "end:dropped" -> TaskEnd.DROPPED
                        else -> null
                    }
                    WorkflowOutcome(name = "Outcome ${at + 1}", to = if (end == null) ids else emptyList(), end = end)
                },
            )
        },
    )

    @TestFactory
    fun `which steps can be left out`(): List<DynamicTest> = cases.flatMap { case ->
        val workflow = workflowOf(case.steps)
        case.asks.map { ask ->
            DynamicTest.dynamicTest("${case.why}: with ${ask.skipped} skipped, ${ask.step} -> ${ask.can}") {
                assertEquals(ask.can, workflow.canSkipStep(ask.step, ask.skipped))
            }
        }
    }

    private fun taskOf(vararg states: Pair<String, StepState>, skipped: Set<String> = emptySet()) = TaskSummary(
        id = "t",
        projectPath = "/p",
        title = "Task",
        workflowId = "w",
        workflowName = "Flow",
        status = TaskStatus.RUNNING,
        steps = states.map { (id, state) ->
            TaskStepSummary(id = id, name = id, state = state, skipped = id in skipped)
        },
    )

    private val line = workflowOf(cases.first().steps)

    @Test
    fun `a step left out goes on to the next one that is not`() {
        assertEquals(listOf("build"), line.stepsAfterSkip("plan"))
        assertEquals(listOf("ship"), line.stepsAfterSkip("plan", listOf("build")))
        assertEquals(emptyList<String>(), line.stepsAfterSkip("ship"))
    }

    @Test
    fun `a choice the workflow no longer allows is dropped`() {
        assertEquals(listOf("plan"), line.keptSkips(listOf("plan", "gone")))
        assertEquals(line.steps.size - 1, line.keptSkips(line.steps.map { it.id }).size)
    }

    @Test
    fun `a running task passes a step that is not done, by its view or its summary's arrows`() {
        val task = taskOf("plan" to StepState.DONE, "build" to StepState.RUNNING, "ship" to StepState.NOT_REACHED)
        assertFalse(canSkipTaskStep(task, null, "build"))
        val listed = task.copy(
            edges = line.steps.flatMap { step ->
                step.outcomes.map { TaskSummaryEdge(step.id, it.name, it.to, it.end) }
            },
        )
        assertTrue(canSkipTaskStep(listed, null, "build"))
        assertFalse(canSkipTaskStep(listed, null, "plan"))
        assertFalse(canSkipTaskStep(listed.copy(status = TaskStatus.DONE), null, "build"))
    }

    @Test
    fun `a task ends early only with a finished step`() {
        assertFalse(canFinishTaskEarly(taskOf("plan" to StepState.RUNNING)))
        assertTrue(canFinishTaskEarly(taskOf("plan" to StepState.DONE, "build" to StepState.RUNNING)))
        assertFalse(canFinishTaskEarly(taskOf("plan" to StepState.DONE, skipped = setOf("plan"))))
    }

    @Test
    fun `a step that handed in its work lets a task end early, once the host tells of it`() {
        fun waiting(more: String, status: String = "running") = ModelJson.decodeFromString<TaskSummary>(
            """
            {"id":"t","projectPath":"/p","title":"T","workflowId":"w","workflowName":"W","status":"$status",
             "steps":[{"id":"a","name":"Plan","state":"needs_you"$more}]}
            """.trimIndent(),
        )
        assertTrue(canFinishTaskEarly(waiting(""","handedIn":true""")))
        assertFalse(canFinishTaskEarly(waiting(""","handedIn":true,"skipped":true""")))
        assertFalse(canFinishTaskEarly(waiting(""","handedIn":true""", status = "cancelled")))
        // An older host leaves the field out, and what is left out may also come as null.
        assertFalse(canFinishTaskEarly(waiting("")))
        assertFalse(canFinishTaskEarly(waiting(""","handedIn":null""")))
    }

    @Test
    fun `bringing a step back stops what works after it`() {
        val passed = taskOf(
            "plan" to StepState.DONE,
            "build" to StepState.NOT_REACHED,
            "ship" to StepState.RUNNING,
            skipped = setOf("build"),
        )
        assertEquals(listOf("ship"), stoppedByBringBack(passed, line, "build"))
        assertEquals(listOf("ship"), stepsSinceSkip(passed, line, "build"))
        val ahead = taskOf(
            "plan" to StepState.RUNNING,
            "build" to StepState.NOT_REACHED,
            "ship" to StepState.NOT_REACHED,
            skipped = setOf("build"),
        )
        assertEquals(emptyList<String>(), stoppedByBringBack(ahead, line, "build"))
    }

    @Test
    fun `an early end counts what was done and tells of what it cut off`() {
        val steps = taskOf(
            "plan" to StepState.DONE,
            "build" to StepState.NOT_REACHED,
            "test" to StepState.NOT_REACHED,
            "ship" to StepState.NOT_REACHED,
            skipped = setOf("test"),
        ).let { task ->
            // Only what the host says counts: "ship" started and was not at work when the task ended.
            task.copy(
                steps = task.steps.map {
                    when (it.id) {
                        "build", "test" -> it.copy(startedAt = 1.0, stoppedHalfway = true)
                        "ship" -> it.copy(startedAt = 1.0)
                        else -> it
                    }
                },
            )
        }
        assertEquals(listOf("plan", "build", "ship"), steps.countedSteps.map { it.id })
        assertEquals(emptyList<TaskStepSummary>(), steps.stepsCutShort)

        val early = steps.copy(status = TaskStatus.DONE, endedEarly = true)
        assertEquals(1, early.doneStepCount)
        assertEquals(listOf("plan"), early.countedSteps.map { it.id })
        assertEquals(listOf("build"), early.stepsCutShort.map { it.id })
    }

    @Test
    fun `a running task is at the furthest step that started, and an ended one tells what it did`() {
        val running = taskOf(
            "plan" to StepState.DONE,
            "build" to StepState.NOT_REACHED,
            "review" to StepState.NEEDS_YOU,
            "ship" to StepState.NOT_REACHED,
            skipped = setOf("build"),
        )
        assertEquals(StepPlace(2, 3), running.copy(at = 3).stepPlace)
        // Every step up to the one it is on may have been left out.
        assertEquals(StepPlace(1, 3), running.copy(at = 0).stepPlace)
        assertEquals(null, running.copy(at = null).stepPlace)
        assertEquals(StepPlace(1, 3), running.copy(at = 3, status = TaskStatus.CANCELLED).stepPlace)
        assertEquals(StepPlace(1, 1), running.copy(at = 3, status = TaskStatus.DONE, endedEarly = true).stepPlace)
    }

    @Test
    fun `the flowchart draws only the way past a step left out`() {
        val workflow = Workflow(
            name = "",
            steps = listOf(
                WorkflowStep(id = "build", name = "Build", outcomes = listOf(WorkflowOutcome(name = "done", to = listOf("review")))),
                WorkflowStep(
                    id = "review",
                    name = "Review",
                    outcomes = listOf(
                        WorkflowOutcome(name = "good", to = listOf("ship")),
                        WorkflowOutcome(name = "change", to = listOf("build")),
                    ),
                ),
                WorkflowStep(id = "ship", name = "Ship", outcomes = listOf(WorkflowOutcome(name = "done", end = TaskEnd.DONE))),
            ),
        )
        val task = taskOf("build" to StepState.RUNNING, "review" to StepState.NOT_REACHED, "ship" to StepState.NOT_REACHED)
        fun drawn(skipped: Set<String>) = workflowToDraw(
            TaskView(
                summary = task.copy(steps = task.steps.map { it.copy(skipped = it.id in skipped) }),
                text = "",
                pace = Pace.BALANCED,
                workflow = workflow,
                workflowHash = "",
            ),
        ).steps.associate { step -> step.id to step.outcomes.map { it.name } }

        assertEquals(listOf("good", "change"), drawn(emptySet())["review"])
        assertEquals(listOf("good"), drawn(setOf("review"))["review"])
        assertEquals(listOf("good"), drawn(setOf("build"))["review"])
    }
}
