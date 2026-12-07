package sh.kettu.android.ui.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.MemoryWriteEntry
import sh.kettu.kit.model.StopReason
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.TurnEndEntry
import sh.kettu.kit.model.TurnRunState
import sh.kettu.kit.model.TurnSettlement
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.model.UserEntry

/**
 * Verifies direct Bot memory writes fold into timeline work step rows (like project memory),
 * while external-channel Bot memory proposals and global memory proposals stay standalone cards.
 */
class BotMemoryFoldingTest {

    @Test
    fun `folds written and undone bot memory into WorkGroup while keeping proposed bot and global memory standalone`() {
        val grouper = IncrementalTimelineGrouper()
        val entries = listOf<ThreadEntry>(
            ThreadEntry.User(UserEntry(id = "u1", content = listOf(UserContent.Text("Remember this")))),
            ThreadEntry.Memory(
                MemoryWriteEntry(
                    id = "m-bot-written",
                    layer = MemoryWriteEntry.Layer.BOT,
                    action = MemoryWriteEntry.Action.REMEMBER,
                    title = "Use pnpm",
                    status = MemoryWriteEntry.Status.WRITTEN,
                ),
            ),
            ThreadEntry.Memory(
                MemoryWriteEntry(
                    id = "m-bot-undone",
                    layer = MemoryWriteEntry.Layer.BOT,
                    action = MemoryWriteEntry.Action.UPDATE,
                    title = "Old rule",
                    status = MemoryWriteEntry.Status.UNDONE,
                ),
            ),
            ThreadEntry.Memory(
                MemoryWriteEntry(
                    id = "m-bot-proposed",
                    layer = MemoryWriteEntry.Layer.BOT,
                    action = MemoryWriteEntry.Action.REMEMBER,
                    title = "External channel proposal",
                    status = MemoryWriteEntry.Status.PROPOSED,
                ),
            ),
            ThreadEntry.Memory(
                MemoryWriteEntry(
                    id = "m-global-proposed",
                    layer = MemoryWriteEntry.Layer.GLOBAL,
                    action = MemoryWriteEntry.Action.REMEMBER,
                    title = "Global preference",
                    status = MemoryWriteEntry.Status.PROPOSED,
                ),
            ),
        )

        val result = grouper.group(entries, emptyList(), TurnRunState.IDLE)
        assertEquals(4, result.items.size)
        assertTrue(result.items[0] is SessionTimelineItem.Entry)
        val group = result.items[1] as SessionTimelineItem.WorkGroup
        assertEquals(listOf("m-bot-written", "m-bot-undone"), group.steps.map { it.id })
        assertEquals("m-bot-proposed", (result.items[2] as SessionTimelineItem.Entry).entry.id)
        assertEquals("m-global-proposed", (result.items[3] as SessionTimelineItem.Entry).entry.id)
    }

    @Test
    fun `TurnSettlement treats direct written bot memory after TurnEnd as continuation activity`() {
        val entries = listOf<ThreadEntry>(
            ThreadEntry.TurnEnd(TurnEndEntry(id = "te-1", stopReason = StopReason.END_TURN, durationMs = 1000.0)),
            ThreadEntry.Memory(
                MemoryWriteEntry(
                    id = "m-bot-written",
                    layer = MemoryWriteEntry.Layer.BOT,
                    action = MemoryWriteEntry.Action.REMEMBER,
                    title = "Bot note",
                    status = MemoryWriteEntry.Status.WRITTEN,
                ),
            ),
        )
        assertEquals(false, TurnSettlement.allowsClosingItems(entries, TurnRunState.WAITING_BACKGROUND))
    }
}
