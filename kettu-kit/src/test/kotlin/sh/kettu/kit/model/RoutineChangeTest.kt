package sh.kettu.kit.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.answerRoutineChange
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.str

class RoutineChangeTest {

    private fun parseObj(raw: String): JsonObject = KettuJson.parseToJsonElement(raw).jsonObject

    private val sampleRoutineFieldsJson = """
        {
          "name": "Morning triage",
          "prompt": "Summarize new issues and PRs.",
          "schedule": { "kind": "weekly", "days": [1, 2, 3, 4, 5], "time": "09:00" },
          "projectPath": "/Users/me/repo",
          "agentId": "claude-code",
          "model": "Claude Sonnet 4.6",
          "effort": "Medium",
          "scope": { "level": "read", "web": true },
          "permissionMode": "accept-edits",
          "allowSubsessions": true,
          "timeLimitMinutes": 30,
          "enabled": true
        }
    """.trimIndent()

    private val sampleSessionJson: JsonObject = parseObj(
        """
        {
          "id": "s-1",
          "agentId": "claude-code",
          "projectPath": "/Users/me/repo",
          "status": "awaiting_permission",
          "title": "Routine test",
          "config": [],
          "commands": [],
          "usage": null,
          "error": null,
          "turnStartedAt": null,
          "turnStartUsed": null,
          "createdAt": 1,
          "updatedAt": 1,
          "parentId": null,
          "origin": "user",
          "subagent": null,
          "queue": [],
          "queuePaused": false
        }
        """.trimIndent(),
    )

    @Test
    fun `decodes create routine_change waiting for user`() {
        val entry = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "routine_change",
                  "id": "e:rc1",
                  "action": "create",
                  "routineId": null,
                  "routine": $sampleRoutineFieldsJson,
                  "before": null,
                  "sessions": null,
                  "expiresAt": 1700000600000,
                  "outcome": null,
                  "after": "a:1"
                }
                """.trimIndent(),
            ),
        )

        assertTrue(entry is ThreadEntry.RoutineChange)
        val change = (entry as ThreadEntry.RoutineChange).entry
        assertEquals("e:rc1", entry.id)
        assertEquals(RoutineChangeEntry.Action.CREATE, change.action)
        assertNull(change.routineId)
        assertEquals("Morning triage", change.routine.name)
        assertEquals("Summarize new issues and PRs.", change.routine.prompt)
        assertEquals(Schedule.Weekly(days = listOf(1, 2, 3, 4, 5), time = "09:00"), change.routine.schedule)
        assertEquals("/Users/me/repo", change.routine.projectPath)
        assertEquals("claude-code", change.routine.agentId)
        assertEquals("Claude Sonnet 4.6", change.routine.model)
        assertEquals("Medium", change.routine.effort)
        assertEquals(PermissionScope(level = PermissionScope.Level.READ, web = true), change.routine.scope)
        assertEquals(RoutineChangeEntry.PermissionMode.AcceptEdits, change.routine.permissionMode)
        assertEquals(true, change.routine.allowSubsessions)
        assertEquals(30, change.routine.timeLimitMinutes)
        assertEquals(true, change.routine.enabled)
        assertNull(change.before)
        assertNull(change.sessions)
        assertEquals(1_700_000_600_000.0, change.expiresAt)
        assertNull(change.outcome)
        assertNull(change.device)
        assertEquals("a:1", change.after)

        val pending = entry.toPendingRequest()
        assertTrue(pending is ThreadRequest.RoutineChange)
        assertEquals("e:rc1", pending?.id)
    }

    @Test
    fun `decodes update delete and run actions with optional fields`() {
        val beforeFields = """
            {
              "name": "Nightly sweep",
              "prompt": "Run tests.",
              "schedule": { "kind": "cron", "expression": "0 2 * * *" },
              "projectPath": null,
              "agentId": "codex",
              "model": null,
              "effort": null,
              "scope": { "level": "edit", "web": false },
              "timeLimitMinutes": 60,
              "enabled": true
            }
        """.trimIndent()
        val afterFields = """
            {
              "name": "Nightly sweep",
              "prompt": "Run tests and lint.",
              "schedule": { "kind": "every", "minutes": 120, "from": 1700000000000 },
              "projectPath": "/Users/me/repo",
              "agentId": "codex",
              "model": "o3",
              "effort": "High",
              "scope": { "level": "commands", "web": true },
              "permissionMode": "full-access",
              "allowSubsessions": false,
              "timeLimitMinutes": 120,
              "enabled": false
            }
        """.trimIndent()

        val updateEntry = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "routine_change",
                  "id": "e:rc2",
                  "action": "update",
                  "routineId": "r-abcdef012345",
                  "routine": $afterFields,
                  "before": $beforeFields,
                  "sessions": null,
                  "expiresAt": 1700000700000,
                  "outcome": null,
                  "after": null
                }
                """.trimIndent(),
            ),
        ) as ThreadEntry.RoutineChange
        val update = updateEntry.entry
        assertEquals(RoutineChangeEntry.Action.UPDATE, update.action)
        assertEquals("r-abcdef012345", update.routineId)
        assertEquals(Schedule.CronExpr("0 2 * * *"), update.before?.schedule)
        assertNull(update.before?.permissionMode)
        assertNull(update.before?.allowSubsessions)
        assertEquals(Schedule.Every(minutes = 120, from = 1_700_000_000_000.0), update.routine.schedule)
        assertEquals(RoutineChangeEntry.PermissionMode.FullAccess, update.routine.permissionMode)
        assertEquals(false, update.routine.allowSubsessions)
        assertEquals(false, update.routine.enabled)

        val deleteEntry = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "routine_change",
                  "id": "e:rc3",
                  "action": "delete",
                  "routineId": "r-abcdef012345",
                  "routine": $beforeFields,
                  "before": null,
                  "sessions": 4,
                  "expiresAt": 1700000800000,
                  "outcome": null,
                  "after": null
                }
                """.trimIndent(),
            ),
        ) as ThreadEntry.RoutineChange
        assertEquals(RoutineChangeEntry.Action.DELETE, deleteEntry.entry.action)
        assertEquals(4, deleteEntry.entry.sessions)

        val runEntry = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "routine_change",
                  "id": "e:rc4",
                  "action": "run",
                  "routineId": "r-abcdef012345",
                  "routine": {
                    "name": "One-shot check",
                    "prompt": "Check deploy.",
                    "schedule": { "kind": "once", "at": "2026-12-05T10:00" },
                    "projectPath": null,
                    "agentId": "claude-code",
                    "model": null,
                    "effort": null,
                    "scope": { "level": "read", "web": false },
                    "permissionMode": "future-tier",
                    "timeLimitMinutes": 15,
                    "enabled": true
                  },
                  "before": null,
                  "sessions": null,
                  "expiresAt": 1700000900000,
                  "outcome": null,
                  "after": null
                }
                """.trimIndent(),
            ),
        ) as ThreadEntry.RoutineChange
        assertEquals(RoutineChangeEntry.Action.RUN, runEntry.entry.action)
        assertEquals(Schedule.Once("2026-12-05T10:00"), runEntry.entry.routine.schedule)
        assertEquals(RoutineChangeEntry.PermissionMode.Other("future-tier"), runEntry.entry.routine.permissionMode)
    }

    @Test
    fun `decodes every outcome and device attribution`() {
        val cases = listOf(
            """{ "kind": "done", "routineId": "r-111111111111" }""" to
                RoutineChangeEntry.Outcome.Done(routineId = "r-111111111111"),
            """{ "kind": "done" }""" to
                RoutineChangeEntry.Outcome.Done(routineId = "r-fallback"),
            """{ "kind": "declined" }""" to
                RoutineChangeEntry.Outcome.Declined,
            """{ "kind": "expired" }""" to
                RoutineChangeEntry.Outcome.Expired,
            """{ "kind": "ended" }""" to
                RoutineChangeEntry.Outcome.Ended,
            """{ "kind": "failed", "message": "Routine is already running." }""" to
                RoutineChangeEntry.Outcome.Failed(message = "Routine is already running."),
        )

        cases.forEachIndexed { index, (rawOutcome, expected) ->
            val decoded = ThreadEntry.fromJson(
                parseObj(
                    """
                    {
                      "kind": "routine_change",
                      "id": "e:out-$index",
                      "action": "update",
                      "routineId": "r-fallback",
                      "routine": $sampleRoutineFieldsJson,
                      "before": null,
                      "sessions": null,
                      "expiresAt": 1700000900000,
                      "outcome": $rawOutcome,
                      "device": { "id": "dev-1", "name": "Sam's Pixel" },
                      "after": null
                    }
                    """.trimIndent(),
                ),
            )
            assertTrue(decoded is ThreadEntry.RoutineChange, "Failed to decode outcome case $index: $decoded")
            val change = (decoded as ThreadEntry.RoutineChange).entry
            assertEquals(expected, change.outcome)
            assertEquals(FromDevice(id = "dev-1", name = "Sam's Pixel"), change.device)
            assertNull(decoded.toPendingRequest())
        }
    }

    @Test
    fun `malformed routine_change degrades safely to Unsupported`() {
        val unknownAction = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "routine_change",
                  "id": "e:bad1",
                  "action": "archive",
                  "routine": $sampleRoutineFieldsJson
                }
                """.trimIndent(),
            ),
        )
        assertEquals(ThreadEntry.Unsupported(id = "e:bad1", kind = "routine_change"), unknownAction)

        val missingRoutine = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "routine_change",
                  "id": "e:bad2",
                  "action": "create"
                }
                """.trimIndent(),
            ),
        )
        assertEquals(ThreadEntry.Unsupported(id = "e:bad2", kind = "routine_change"), missingRoutine)
    }

    @Test
    fun `thread state applies routine_change settle patches`() {
        val state = ThreadState.fromSnapshot(
            SessionSnapshot(session = sampleSessionJson, entries = emptyList(), seq = 0),
        )

        state.apply(
            listOf(
                Patch.EntryAdd(
                    parseObj(
                        """
                        {
                          "kind": "routine_change",
                          "id": "e:rc-live",
                          "action": "create",
                          "routineId": null,
                          "routine": $sampleRoutineFieldsJson,
                          "before": null,
                          "sessions": null,
                          "expiresAt": 1700000600000,
                          "outcome": null,
                          "after": null
                        }
                        """.trimIndent(),
                    ),
                ),
            ),
        )

        val pending = state.byId["e:rc-live"] as? ThreadEntry.RoutineChange
        assertTrue(pending != null)
        assertNull(pending?.entry?.outcome)
        assertTrue(pending?.toPendingRequest() is ThreadRequest.RoutineChange)

        state.apply(
            listOf(
                Patch.EntryUpdate(
                    id = "e:rc-live",
                    changes = parseObj("""{ "device": { "id": "dev-2", "name": "Pixel 9" } }"""),
                ),
                Patch.EntryUpdate(
                    id = "e:rc-live",
                    changes = parseObj("""{ "outcome": { "kind": "done", "routineId": "r-222222222222" } }"""),
                ),
            ),
        )

        val settled = state.byId["e:rc-live"] as? ThreadEntry.RoutineChange
        assertEquals(RoutineChangeEntry.Outcome.Done(routineId = "r-222222222222"), settled?.entry?.outcome)
        assertEquals(FromDevice(id = "dev-2", name = "Pixel 9"), settled?.entry?.device)
        assertNull(settled?.toPendingRequest())
    }

    @Test
    fun `round trips RoutineChangeEntry serialization cleanly`() {
        val original = RoutineChangeEntry(
            id = "e:rt1",
            action = RoutineChangeEntry.Action.UPDATE,
            routineId = "r-99",
            routine = RoutineChangeEntry.CardFields(
                name = "Daily build",
                prompt = "Run build",
                schedule = Schedule.Weekly(days = listOf(1, 3, 5), time = "08:30"),
                projectPath = "/repo",
                agentId = "codex",
                model = "o3",
                effort = "High",
                scope = PermissionScope(PermissionScope.Level.COMMANDS, web = true),
                permissionMode = RoutineChangeEntry.PermissionMode.Ask,
                allowSubsessions = true,
                timeLimitMinutes = 120,
                enabled = false,
            ),
            before = RoutineChangeEntry.CardFields(
                name = "Daily build",
                prompt = "Run old build",
                schedule = Schedule.STANDARD,
            ),
            expiresAt = 1_700_001_000_000.0,
            outcome = RoutineChangeEntry.Outcome.Failed("Already running"),
            device = FromDevice("dev-9", "Tablet"),
            after = "e:prev",
        )
        val encoded = ModelJson.encodeToJsonElement(original).jsonObject
        val withKind = buildJsonObject {
            put("kind", "routine_change")
            encoded.forEach { (k, v) -> put(k, v) }
        }
        val decoded = ThreadEntry.fromJson(withKind) as ThreadEntry.RoutineChange
        assertEquals(original, decoded.entry)
    }

    @Test
    fun `sends routines answerChange RPC for confirm and decline`() = runTest {
        val channel = FixtureChannel().respond("routines.answerChange", JsonNull)
        val client = HostClient(channel)

        client.answerRoutineChange(
            sessionId = "s-42",
            entryId = "e:rc-1",
            decision = RoutineChangeEntry.Decision.CONFIRM,
        )
        client.answerRoutineChange(
            sessionId = "s-42",
            entryId = "e:rc-2",
            decision = RoutineChangeEntry.Decision.DECLINE,
        )

        assertEquals(2, channel.recorded.size)
        assertEquals("routines.answerChange", channel.recorded[0].method)
        assertEquals("s-42", channel.recorded[0].params.str("sessionId"))
        assertEquals("e:rc-1", channel.recorded[0].params.str("entryId"))
        assertEquals("confirm", channel.recorded[0].params.str("decision"))

        assertEquals("routines.answerChange", channel.recorded[1].method)
        assertEquals("s-42", channel.recorded[1].params.str("sessionId"))
        assertEquals("e:rc-2", channel.recorded[1].params.str("entryId"))
        assertEquals("decline", channel.recorded[1].params.str("decision"))
    }
}
