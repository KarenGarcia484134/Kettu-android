package sh.kettu.android.ui.overview

import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.NeedItem
import sh.kettu.android.app.RequestStore
import sh.kettu.android.app.SessionAnswers
import sh.kettu.android.app.expandWaitingRequestEntries
import sh.kettu.android.ui.requests.orderSheetEntries
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.model.OpenRequests
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.remote.KnownHost

class OverviewInboxModelTest {

    private fun testHost(name: String, seed: Int): HostModel = HostModel(
        knownHost = KnownHost(
            name = name,
            publicKey = ByteArray(32) { (it + seed).toByte() },
            platform = "macOS",
            version = "0.1.56",
        ),
        channel = FixtureChannel.demo(),
        deviceCache = null,
        dispatcher = Dispatchers.Unconfined,
    )

    private fun jsonObj(raw: String): JsonObject =
        KettuJson.parseToJsonElement(raw) as JsonObject

    @Test
    fun `expands multiple waiting requests per session into separate Inbox rows and respects optimistic answers`() {
        val host = testHost("Studio Mac", seed = 11)
        val summary = SessionSummary(
            id = "s-multi",
            agentId = "claude-code",
            projectPath = "/work/kettu",
            title = "Relay reconnect",
            status = SessionStatus.AWAITING_PERMISSION,
            attention = SessionAttention.PERMISSION,
            permissionCount = 2,
            createdAt = 1_000.0,
            updatedAt = 2_000.0,
        )
        val hostState = HostUiState(id = host.id, name = "Studio Mac", platform = "macOS", sessions = listOf(summary))
        val needItem = NeedItem(
            host = host,
            hostState = hostState,
            node = null,
            kind = NeedItem.Kind.Session(summary),
            parentTitle = null,
            askedAt = 2_000.0,
        )
        val open = OpenRequests(
            entries = listOf(
                jsonObj(
                    """{
                      "id": "t-safe",
                      "kind": "tool",
                      "title": "Run pnpm test",
                      "toolKind": "execute",
                      "status": "pending",
                      "rawInput": "pnpm test src/relay",
                      "permission": {
                        "requestId": "req-safe",
                        "risk": "safe",
                        "options": [
                          {"id":"a1","name":"Allow once","kind":"allow_once"},
                          {"id":"d1","name":"Deny","kind":"reject_once"}
                        ]
                      }
                    }""",
                ),
                jsonObj(
                    """{
                      "id": "t-destr",
                      "kind": "tool",
                      "title": "Run git worktree remove",
                      "toolKind": "execute",
                      "status": "pending",
                      "rawInput": "git worktree remove --force ../wt",
                      "permission": {
                        "requestId": "req-destr",
                        "risk": "destructive",
                        "options": [
                          {"id":"a2","name":"Allow once","kind":"allow_once"},
                          {"id":"d2","name":"Deny","kind":"reject_once"}
                        ]
                      }
                    }""",
                ),
            ),
            askedAt = mapOf("t-safe" to 1_500.0, "t-destr" to 2_500.0),
        )
        val snapshot = RequestStore.Snapshot(asksByKey = mapOf("${host.id}/s-multi" to open))

        val entries = expandWaitingRequestEntries(
            needItems = listOf(needItem),
            answersByHost = emptyMap(),
            snapshot = snapshot,
        )
        assertEquals(2, entries.size)
        // Newest askedAt first.
        assertEquals("req-destr", (entries[0].request as sh.kettu.kit.model.ThreadRequest.Permission).permission.requestId)
        assertEquals("req-safe", (entries[1].request as sh.kettu.kit.model.ThreadRequest.Permission).permission.requestId)

        // Optimistically hiding one request removes only that row.
        val afterAnswer = expandWaitingRequestEntries(
            needItems = listOf(needItem),
            answersByHost = mapOf(host.id to mapOf("s-multi" to SessionAnswers(hidden = setOf("req-destr")))),
            snapshot = snapshot,
        )
        assertEquals(1, afterAnswer.size)
        assertEquals("req-safe", (afterAnswer[0].request as sh.kettu.kit.model.ThreadRequest.Permission).permission.requestId)

        // Sheet ordering follows Inbox order and drops answered entries.
        val inboxOrder = entries.map { it.id }
        val remainingSheet = orderSheetEntries(afterAnswer, inboxOrder)
        assertEquals(listOf(entries[1].id), remainingSheet.map { it.id })
    }

    @Test
    fun `maps permissions questions and plans to row models with mono command danger label and batch flags`() {
        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "en"
            val host = testHost("MacBook Pro", seed = 12)
            val summary = SessionSummary(
                id = "s-mix",
                agentId = "codex",
                projectPath = "/work/kettu",
                title = "Inbox polish",
                status = SessionStatus.AWAITING_PERMISSION,
                attention = SessionAttention.PERMISSION,
                permissionCount = 4,
                createdAt = 1_000.0,
                updatedAt = 5_000.0,
            )
            val hostState = HostUiState(id = host.id, name = "MacBook Pro", platform = "macOS", sessions = listOf(summary))
            val needItem = NeedItem(
                host = host,
                hostState = hostState,
                node = null,
                kind = NeedItem.Kind.Session(summary),
                parentTitle = null,
                askedAt = 5_000.0,
            )
            val open = OpenRequests(
                entries = listOf(
                    jsonObj(
                        """{
                          "id": "t-1",
                          "kind": "tool",
                          "title": "Bash",
                          "toolKind": "execute",
                          "status": "pending",
                          "rawInput": "git worktree remove --force ../wt\necho done",
                          "permission": {
                            "requestId": "req-1",
                            "risk": "destructive",
                            "options": [{"id":"a","name":"Allow once","kind":"allow_once"}]
                          }
                        }""",
                    ),
                    jsonObj(
                        """{
                          "id": "t-2",
                          "kind": "tool",
                          "title": "Edit file",
                          "toolKind": "edit",
                          "status": "pending",
                          "locations": [{"path":"src/Inbox.kt"}],
                          "permission": {
                            "requestId": "req-2",
                            "risk": "safe",
                            "options": [{"id":"a","name":"Allow once","kind":"allow_once"}]
                          }
                        }""",
                    ),
                    jsonObj(
                        """{
                          "id": "t-3",
                          "kind": "tool",
                          "title": "Ask",
                          "toolKind": "other",
                          "status": "pending",
                          "permission": {
                            "requestId": "req-3",
                            "questions": [{"header":"Scope","question":"Ship in phase 1?","options":[{"label":"Yes"}]}]
                          }
                        }""",
                    ),
                    jsonObj(
                        """{
                          "id": "t-4",
                          "kind": "tool",
                          "title": "Plan",
                          "toolKind": "switch_mode",
                          "status": "pending",
                          "permission": {
                            "requestId": "req-4",
                            "plan": {"markdown":"# Rollout Plan\n\n- Step 1"}
                          }
                        }""",
                    ),
                ),
                askedAt = mapOf("t-1" to 4_000.0, "t-2" to 3_000.0, "t-3" to 2_000.0, "t-4" to 1_000.0),
            )
            val snapshot = RequestStore.Snapshot(asksByKey = mapOf("${host.id}/s-mix" to open))
            val entries = expandWaitingRequestEntries(listOf(needItem), emptyMap(), snapshot)
            val hostStates = mapOf(host.id to hostState)

            val counts = countInboxFilters(entries)
            assertEquals(4, counts.all)
            assertEquals(2, counts.permissions)
            assertEquals(1, counts.questions)
            assertEquals(1, counts.plans)
            assertEquals(2, filterInboxEntries(entries, InboxRequestFilter.Permissions).size)
            assertEquals(1, filterInboxEntries(entries, InboxRequestFilter.Questions).size)
            assertEquals(1, filterInboxEntries(entries, InboxRequestFilter.Plans).size)

            val destructiveRow = buildInboxRowModel(entries[0], hostStates, snapshot, SessionAnswers(), showHost = true)
            assertEquals("git worktree remove --force ../wt", destructiveRow.title)
            assertTrue(destructiveRow.isTitleMono)
            assertEquals("Permission · Destructive", destructiveRow.kindLabel)
            assertEquals(InboxKindTone.Destructive, destructiveRow.kindTone)
            assertFalse(destructiveRow.batchEligible)
            assertTrue(destructiveRow.showHost)
            assertEquals("MacBook Pro", destructiveRow.hostName)

            val safeRow = buildInboxRowModel(
                entries[1],
                hostStates,
                snapshot,
                SessionAnswers(failures = mapOf("req-2" to "Host offline")),
                showHost = false,
            )
            assertEquals("src/Inbox.kt", safeRow.title)
            assertFalse(safeRow.isTitleMono)
            assertEquals("Permission", safeRow.kindLabel)
            assertEquals(InboxKindTone.Normal, safeRow.kindTone)
            assertTrue(safeRow.batchEligible)
            assertEquals("Host offline", safeRow.failureMessage)

            val questionRow = buildInboxRowModel(entries[2], hostStates, snapshot, SessionAnswers(), showHost = false)
            assertEquals("Ship in phase 1?", questionRow.title)
            assertEquals("Question", questionRow.kindLabel)
            assertFalse(questionRow.batchEligible)

            val planRow = buildInboxRowModel(entries[3], hostStates, snapshot, SessionAnswers(), showHost = false)
            assertEquals("Rollout Plan", planRow.title)
            assertEquals("Plan", planRow.kindLabel)
            assertFalse(planRow.batchEligible)
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun `overview badge counts waiting requests first then falls back to ready count or hides`() {
        val waiting = computeOverviewBadgeState(waitingRequestCount = 7, readyItemCount = 3)
        assertEquals(OverviewBadgeTone.Waiting, waiting.tone)
        assertEquals(7, waiting.count)
        assertTrue(waiting.visible)

        val readyFallback = computeOverviewBadgeState(waitingRequestCount = 0, readyItemCount = 2)
        assertEquals(OverviewBadgeTone.Ready, readyFallback.tone)
        assertEquals(2, readyFallback.count)
        assertTrue(readyFallback.visible)

        val empty = computeOverviewBadgeState(waitingRequestCount = 0, readyItemCount = 0)
        assertEquals(OverviewBadgeTone.None, empty.tone)
        assertFalse(empty.visible)
    }
}
