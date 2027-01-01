package sh.kettu.kit.model

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WorkflowPlacesTest {
    private fun card(id: String, taskId: String?, createdAt: Double = 0.0) = WorkflowSuggestion(
        id = id,
        sessionId = "s",
        purpose = WorkflowSuggestion.Purpose.START,
        workflow = Workflow(name = "Flow"),
        answer = taskId?.let { WorkflowSuggestion.Answer.Started(it, emptyList()) }
            ?: WorkflowSuggestion.Answer.Waiting,
        createdAt = createdAt,
    )

    private fun user(id: String, at: Double? = null, from: FromSession? = null, kettu: Boolean? = null) =
        ThreadEntry.User(
            UserEntry(id = id, content = listOf(UserContent.Text("hi")), at = at, from = from, kettu = kettu),
        )

    private fun call(id: String, cardId: String) = ThreadEntry.Tool(
        ToolEntry(
            id = id,
            title = "suggest_workflow",
            status = ToolEntry.Status.COMPLETED,
            structured = buildJsonObject { put("suggestion", buildJsonObject { put("id", cardId) }) },
        ),
    )

    private fun wrote(id: String, draft: Boolean = true) = ThreadEntry.Tool(
        ToolEntry(
            id = id,
            title = "create_workflow",
            status = ToolEntry.Status.COMPLETED,
            structured = buildJsonObject {
                if (draft) put("draft", true) else put("saved", true)
                put("workflow_id", if (draft) "draft:aaaaaaaaaaaa" else "mine")
            },
        ),
    )

    private fun end(id: String, taskId: String) = ThreadEntry.TaskDelivery(
        TaskDeliveryEntry(id = id, taskId = taskId, title = "T", status = TaskDeliveryEntry.Status.DONE),
    )

    private fun place(
        vararg rounds: List<ThreadEntry>,
        cards: List<WorkflowSuggestion> = listOf(card("wfs-aaaaaaaaaaaa", "t")),
        hasOlder: Boolean = false,
        known: Boolean = true,
        running: Set<String> = emptySet(),
    ) = placeWorkflows(rounds.map { RoundWorkflows.of(it) }, cards, hasOlder, known, running)

    @Test
    fun `the card tells the end while the user has said nothing since it started`() {
        val placed = place(listOf(user("u1"), call("c", "wfs-aaaaaaaaaaaa"), end("e", "t")))
        val place = placed.rounds[0].cards.getValue("c").place
        assertEquals("e", place.end?.id)
        assertFalse(place.below)
        assertFalse(place.past)
        assertTrue(placed.rounds[0].ends.isEmpty())
    }

    @Test
    fun `once the user wrote in between, the result shows where the workflow ended`() {
        val placed = place(
            listOf(user("u1"), call("c", "wfs-aaaaaaaaaaaa")),
            listOf(user("u2"), end("e", "t")),
        )
        assertTrue(placed.rounds[0].cards.getValue("c").place.below)
        assertEquals(setOf("e"), placed.rounds[1].ends.keys)
        assertFalse(placed.rounds[1].ends.getValue("e").past)
    }

    @Test
    fun `a message after the end leaves the result where it is but not what is uncommitted`() {
        val placed = place(
            listOf(user("u1"), call("c", "wfs-aaaaaaaaaaaa"), end("e", "t")),
            listOf(user("u2")),
        )
        val place = placed.rounds[0].cards.getValue("c").place
        assertFalse(place.below)
        assertTrue(place.past)
    }

    @Test
    fun `what an agent or Kettu wrote is not the user going on`() {
        val placed = place(
            listOf(user("u1"), call("c", "wfs-aaaaaaaaaaaa")),
            listOf(user("u2", from = FromSession(sessionId = "x"))),
            listOf(user("u3", kettu = true), end("e", "t")),
        )
        assertFalse(placed.rounds[0].cards.getValue("c").place.below)
        assertTrue(placed.rounds[2].ends.isEmpty())
    }

    @Test
    fun `an end whose card is not in the conversation shows a result of its own`() {
        val placed = place(listOf(user("u1"), end("e", "other")))
        assertTrue(placed.rounds[0].ends.getValue("e").below)
    }

    @Test
    fun `an end waits unseen until the card above it was read`() {
        val round = listOf(user("u1"), call("c", "wfs-aaaaaaaaaaaa"), end("e", "t"))
        assertTrue(place(round, cards = emptyList(), known = false).rounds[0].ends.isEmpty())
        assertEquals(setOf("e"), place(round, cards = emptyList()).rounds[0].ends.keys)
    }

    @Test
    fun `a card whose call is not known goes by when it was made`() {
        val rounds = arrayOf<List<ThreadEntry>>(listOf(user("u1", at = 100.0)), listOf(user("u2", at = 200.0)))
        val inFirst = place(*rounds, cards = listOf(card("x", "t", createdAt = 150.0)))
        assertEquals(listOf("x"), inFirst.rounds[0].loose.map { it.suggestion.id })
        assertTrue(inFirst.rounds[0].loose.single().place.below)

        // One still open belongs to the round at work.
        val open = place(*rounds, cards = listOf(card("x", null, createdAt = 150.0)))
        assertEquals(listOf("x"), open.rounds[1].loose.map { it.suggestion.id })
    }

    @Test
    fun `a card from a part not loaded shows at the end only while its workflow runs`() {
        val round = listOf(user("u9", at = 900.0))
        val cards = listOf(card("x", "t", createdAt = 100.0))
        assertTrue(place(round, cards = cards, hasOlder = true).trailing.isEmpty())
        assertEquals(1, place(round, cards = cards, hasOlder = true, running = setOf("t")).trailing.size)
    }

    @Test
    fun `a workflow written for a card has no row once the card was made`() {
        val round = listOf(user("u1"), wrote("kept", draft = false), wrote("d1"), wrote("d2"), call("c", "wfs-aaaaaaaaaaaa"), wrote("d3"))
        assertEquals(setOf("d1", "d2"), place(round).rounds[0].drafts)
        assertEquals(setOf("d1", "d2"), place(round, cards = emptyList(), known = false).rounds[0].drafts)
        // The user went on in between, so the card is about something else.
        val later = place(listOf(user("u1"), wrote("d1")), listOf(user("u2"), call("c", "wfs-aaaaaaaaaaaa")))
        assertTrue(later.rounds.all { it.drafts.isEmpty() })
    }
}
