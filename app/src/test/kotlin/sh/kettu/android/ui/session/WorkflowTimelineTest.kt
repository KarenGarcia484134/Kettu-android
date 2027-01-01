package sh.kettu.android.ui.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.WorkflowCardFolds
import sh.kettu.kit.model.AgentEntry
import sh.kettu.kit.model.TaskDeliveryEntry
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.model.UserEntry
import sh.kettu.kit.model.Workflow
import sh.kettu.kit.model.WorkflowSuggestion

/** Where a started workflow and what came of it show in the rows of its conversation. */
class WorkflowTimelineTest {

    private val started = WorkflowSuggestion(
        id = "wfs-1",
        sessionId = "sess-origin",
        workflow = Workflow(name = "Standard Flow"),
        task = "Refactor checkout",
        createdAt = 150.0,
        answer = WorkflowSuggestion.Answer.Started(taskId = "task-1", items = emptyList()),
    )

    private val asked = ThreadEntry.User(UserEntry(id = "u1", content = listOf(UserContent.Text("Fix it")), at = 100.0))
    private val said = ThreadEntry.Agent(AgentEntry(id = "a1", markdown = "Started the workflow."))
    private val spoke = ThreadEntry.User(UserEntry(id = "u2", content = listOf(UserContent.Text("How is it going?")), at = 200.0))

    private fun end(status: TaskDeliveryEntry.Status = TaskDeliveryEntry.Status.DONE) = ThreadEntry.TaskDelivery(
        TaskDeliveryEntry(
            id = "end-1",
            taskId = "task-1",
            title = "Refactor checkout",
            status = status,
            steps = 3,
            durationMs = 12_000.0,
        ),
    )

    private fun rowsOf(vararg entries: ThreadEntry, suggestions: List<WorkflowSuggestion> = listOf(started)) =
        groupSessionTimeline(entries.toList(), suggestions)

    private val List<SessionTimelineItem>.card get() = filterIsInstance<SessionTimelineItem.WorkflowCard>().singleOrNull()
    private val List<SessionTimelineItem>.result get() = filterIsInstance<SessionTimelineItem.WorkflowResult>().singleOrNull()

    @Test
    fun `the card tells how its workflow ended while the user said nothing since`() {
        for (status in TaskDeliveryEntry.Status.entries) {
            val rows = rowsOf(asked, said, end(status))
            assertEquals("end-1", rows.card?.place?.end?.id)
            assertFalse(rows.card!!.place.below)
            assertEquals(null, rows.result)
            assertTrue(rows.none { (it as? SessionTimelineItem.Entry)?.entry is ThreadEntry.TaskDelivery })
        }
    }

    @Test
    fun `the result shows at the end once the user went on in the conversation`() {
        val rows = rowsOf(asked, said, spoke, end())
        assertTrue(rows.card!!.place.below)
        assertEquals("end-1", rows.result?.delivery?.id)
        assertTrue(rows.indexOf(rows.card!!) < rows.indexOf(rows.result!!))
    }

    @Test
    fun `an end no card tells of has a result of its own`() {
        assertEquals("end-1", rowsOf(asked, said, end(), suggestions = emptyList()).result?.delivery?.id)
    }

    @Test
    fun `rows read as they arrive are those read at once`() {
        val entries = listOf(asked, said, spoke, end())
        val grouper = IncrementalTimelineGrouper()
        var rows = emptyList<SessionTimelineItem>()
        for (n in 1..entries.size) rows = grouper.group(entries.take(n), listOf(started)).items
        assertEquals(groupSessionTimeline(entries, listOf(started)), rows)
    }

    @Test
    fun `folds are read back as they were written`() {
        val folds = mapOf(
            WorkflowCardFolds.key("host", "task-1", WorkflowCardFolds.Companion.Part.WHOLE) to true,
            WorkflowCardFolds.key("host", "task-1", WorkflowCardFolds.Companion.Part.BELOW) to false,
        )
        assertEquals(folds, WorkflowCardFolds.decode(WorkflowCardFolds.encode(folds)))
        assertEquals(emptyMap<String, Boolean>(), WorkflowCardFolds.decode(null))
    }
}
