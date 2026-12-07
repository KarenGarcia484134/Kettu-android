package sh.kettu.kit.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.archiveBotRequests
import sh.kettu.kit.client.unarchiveBotRequests
import java.time.ZoneOffset

/**
 * Verifies Bot Tasks grouping, retry attempt folding, failure bucketing, Last 7 Days grouping,
 * and batch archive/unarchive RPCs.
 */
class BotTaskHelpersTest {

    private fun makeRequest(
        id: String,
        status: BotRequestStatus = BotRequestStatus.Failed,
        error: String? = null,
        createdAt: Double = 1_700_000_000_000.0,
        updatedAt: Double? = null,
        endedAt: Double? = null,
        archivedAt: Double? = null,
        taskId: String? = null,
        attempt: Int? = null,
        supersededBy: String? = null,
        delivery: BotDelivery? = null,
        sessionId: String? = null,
    ): BotRequest = BotRequest(
        id = id,
        botId = "bot-dev",
        title = "Task $id",
        source = BotRequestSource(kind = BotRequestSourceKind.Main, sessionId = sessionId),
        status = status,
        error = error,
        createdAt = createdAt,
        updatedAt = updatedAt ?: createdAt,
        endedAt = endedAt,
        archivedAt = archivedAt,
        taskId = taskId,
        attempt = attempt,
        supersededBy = supersededBy,
        delivery = delivery,
    )

    @Test
    fun `classifies not-done categories and ranks buckets deterministically`() {
        val r1 = makeRequest("f1", error = "You've hit your usage limit. Upgrade to Pro.")
        val r2 = makeRequest("f2", error = "Codex: The usage limit has been reached.")
        val r3 = makeRequest("f3", error = "git worktree add: Preparing worktree (new branch)")
        val r4 = makeRequest("f4", error = "git worktree add: already checked out")
        val r5 = makeRequest("f5", status = BotRequestStatus.ApprovalTimeout)
        val r6 = makeRequest("f6", error = "litellm.BadRequestError: OpenAIException")
        val r7 = makeRequest("f7", status = BotRequestStatus.Expired)
        val r8 = makeRequest("f8", error = "401 Unauthorized: invalid API key")

        assertEquals(BotNotDoneCategory.USAGE_LIMIT, r1.notDoneCategory)
        assertEquals(BotNotDoneCategory.WORKTREE, r3.notDoneCategory)
        assertEquals(BotNotDoneCategory.TIMEOUT, r5.notDoneCategory)
        assertEquals(BotNotDoneCategory.API, r6.notDoneCategory)
        assertEquals(BotNotDoneCategory.EXPIRED, r7.notDoneCategory)
        assertEquals(BotNotDoneCategory.AUTH, r8.notDoneCategory)

        val buckets = BotRequest.notDoneBuckets(listOf(r1, r2, r3, r4, r5), maxBuckets = 3)
        assertEquals(
            listOf(
                BotNotDoneBucket(BotNotDoneCategory.USAGE_LIMIT, 2),
                BotNotDoneBucket(BotNotDoneCategory.WORKTREE, 2),
                BotNotDoneBucket(BotNotDoneCategory.TIMEOUT, 1),
            ),
            buckets,
        )

        val multiline = makeRequest("m1", error = "  line one\n\tline   two  ")
        assertEquals("line one line two", multiline.oneLineError)
        assertNull(makeRequest("m2", error = "   \n ").oneLineError)
    }

    @Test
    fun `canArchive protects running and awaiting-delivery requests`() {
        val waitingDelivery = BotDelivery(summary = "Ready", rule = null, steps = emptyList(), reportedAt = 100.0)
        assertTrue(makeRequest("a", status = BotRequestStatus.Failed).canArchive)
        assertTrue(makeRequest("b", status = BotRequestStatus.ApprovalTimeout).canArchive)
        assertTrue(makeRequest("c", status = BotRequestStatus.Expired).canArchive)
        assertTrue(makeRequest("d", status = BotRequestStatus.Delivered).canArchive)
        assertFalse(makeRequest("e", status = BotRequestStatus.Delivered, archivedAt = 200.0).canArchive)
        assertFalse(makeRequest("f", status = BotRequestStatus.Delivered, delivery = waitingDelivery).canArchive)
        assertFalse(makeRequest("g", status = BotRequestStatus.Running).canArchive)
        assertFalse(makeRequest("h", status = BotRequestStatus.WaitingUser).canArchive)
    }

    @Test
    fun `builds task sections folding superseded attempts and moving approval timeout to notDone`() {
        val nowMs = 1_765_022_400_000.0 // 2025-12-06 12:00:00 UTC
        val dayMs = 24.0 * 60.0 * 60.0 * 1000.0

        val oldFailed = makeRequest(
            id = "t1-old",
            status = BotRequestStatus.Failed,
            error = "429",
            createdAt = nowMs - 120_000.0,
            endedAt = nowMs - 110_000.0,
            taskId = "t1",
            attempt = 1,
            supersededBy = "t1-new",
        )
        val retriedDone = makeRequest(
            id = "t1-new",
            status = BotRequestStatus.Delivered,
            createdAt = nowMs - 60_000.0,
            endedAt = nowMs - 10_000.0,
            taskId = "t1",
            attempt = 2,
        )
        val timedOut = makeRequest(
            id = "timeout-1",
            status = BotRequestStatus.ApprovalTimeout,
            createdAt = nowMs - 2.0 * dayMs,
            updatedAt = nowMs - 30_000.0,
        )
        val failedToday = makeRequest(
            id = "fail-today",
            status = BotRequestStatus.Failed,
            error = "worktree locked",
            createdAt = nowMs - 50_000.0,
            endedAt = nowMs - 20_000.0,
        )
        val failedYesterday = makeRequest(
            id = "fail-old",
            status = BotRequestStatus.Failed,
            error = "old",
            createdAt = nowMs - dayMs - 50_000.0,
            endedAt = nowMs - dayMs - 10_000.0,
        )
        val dismissedToday = makeRequest(
            id = "dismissed",
            status = BotRequestStatus.Failed,
            error = "gone",
            createdAt = nowMs - 40_000.0,
            endedAt = nowMs - 15_000.0,
            archivedAt = nowMs - 5_000.0,
        )
        val waiting = makeRequest(
            id = "wait-1",
            status = BotRequestStatus.WaitingUser,
            createdAt = nowMs - 10_000.0,
        )

        val sections = BotTaskSections.build(
            requests = listOf(oldFailed, retriedDone, timedOut, failedToday, failedYesterday, dismissedToday, waiting),
            nowMs = nowMs,
            zoneId = ZoneOffset.UTC,
        )

        assertEquals(listOf("wait-1"), sections.needsYou.map { it.id })
        assertEquals(listOf("fail-today", "timeout-1"), sections.notDone.map { it.id })
        assertEquals(listOf("t1-new"), sections.todayDone.map { it.id })
        assertEquals(5, sections.weekCount)
    }

    @Test
    fun `groups Last 7 Days by day and by chat`() {
        val day1 = 1_765_022_400_000.0 // Dec 6 12:00 UTC
        val day0 = day1 - 24.0 * 60.0 * 60.0 * 1000.0 // Dec 5 12:00 UTC

        val r1 = makeRequest("r1", status = BotRequestStatus.Delivered, endedAt = day1 + 60_000.0, sessionId = "s-main")
        val r2 = makeRequest("r2", status = BotRequestStatus.Delivered, endedAt = day1, sessionId = "s-opt")
        val r3 = makeRequest("r3", status = BotRequestStatus.Delivered, endedAt = day0, sessionId = "s-main")

        val byDay = BotRequest.groupDoneByDay(listOf(r3, r2, r1), zoneId = ZoneOffset.UTC)
        assertEquals(2, byDay.size)
        assertEquals(listOf("r1", "r2"), byDay[0].requests.map { it.id })
        assertEquals(listOf("r3"), byDay[1].requests.map { it.id })

        val byChat = BotRequest.groupDoneByChat(listOf(r3, r2, r1)) { req ->
            if (req.source.sessionId == "s-opt") "c-opt" to "Bot polish" else "c-main" to "Main chat"
        }
        assertEquals(listOf("c-main", "c-opt"), byChat.map { it.id })
        assertEquals(listOf("r1", "r3"), byChat[0].requests.map { it.id })
        assertEquals(listOf("r2"), byChat[1].requests.map { it.id })
    }

    @Test
    fun `archiveRequests and unarchiveRequests encode contract and decode requests`() = runTest {
        val archived = makeRequest("r-1", status = BotRequestStatus.Failed, updatedAt = 100.0, archivedAt = 200.0)
        val restored = makeRequest("r-1", status = BotRequestStatus.Failed, updatedAt = 250.0, archivedAt = null)
        val channel = FixtureChannel()
            .respondJson(
                "bots.archiveRequests",
                """{"requests":[${ModelJson.encodeToString(archived)}]}""",
            )
            .respondJson(
                "bots.unarchiveRequests",
                """{"requests":[${ModelJson.encodeToString(restored)}]}""",
            )
        val client = HostClient(channel)

        assertTrue(client.archiveBotRequests(emptyList()).isEmpty())
        assertTrue(client.unarchiveBotRequests(emptyList()).isEmpty())
        assertTrue(channel.recorded.isEmpty())

        val archivedRes = client.archiveBotRequests(listOf("r-1", "r-2"))
        assertEquals(1, archivedRes.size)
        assertEquals(200.0, archivedRes.first().archivedAt)

        val restoredRes = client.unarchiveBotRequests(listOf("r-1"))
        assertEquals(1, restoredRes.size)
        assertNull(restoredRes.first().archivedAt)
    }
}
