package sh.kettu.kit.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.acceptSessionMcpTools
import sh.kettu.kit.client.answerMcpChange
import sh.kettu.kit.client.applySessionMcp
import sh.kettu.kit.client.sessionMcpInsight
import sh.kettu.kit.client.sessionMcpServer
import sh.kettu.kit.client.sessionMcpServers
import sh.kettu.kit.client.sessionMcpToolDiff
import sh.kettu.kit.client.undoMcpChange
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.str

class SessionMcpAndChangeTest {

    private fun parseObj(raw: String): JsonObject = KettuJson.parseToJsonElement(raw).jsonObject

    private val sampleSessionJson: JsonObject = parseObj(
        """
        {
          "id": "s-1",
          "agentId": "claude-code",
          "projectPath": "/Users/me/repo",
          "status": "awaiting_permission",
          "title": "MCP test",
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
    fun `decodes SessionMcpServer rows including all runtime states and held tool changes`() {
        val raw = """
            [
              {
                "serverId": "github",
                "name": "GitHub",
                "title": "GitHub MCP",
                "site": "https://api.githubcopilot.com/mcp/",
                "state": { "state": "running", "instances": 2 },
                "tools": 14,
                "tokens": 2300,
                "off": false,
                "routed": true,
                "project": false,
                "changes": {
                  "serverId": "github",
                  "guard": "note",
                  "added": ["create_issue"],
                  "changed": ["search_code"],
                  "removed": [],
                  "since": 1700000000000
                }
              },
              {
                "serverId": "linear",
                "name": "Linear",
                "site": "https://mcp.linear.app/sse",
                "state": { "state": "needs-sign-in" },
                "routed": true
              },
              {
                "serverId": "proj:sqlite",
                "name": "SQLite",
                "state": { "state": "error", "reason": "spawn ENOENT" },
                "project": true,
                "changes": {
                  "serverId": "proj:sqlite",
                  "guard": "hold",
                  "added": ["run_sql"],
                  "changed": ["list_tables"],
                  "removed": ["legacy_dump"],
                  "since": 1700000500000
                }
              },
              {
                "serverId": "by-agent-srv",
                "name": "Local",
                "state": { "state": "by-agent" },
                "off": true
              },
              {
                "serverId": "future-srv",
                "name": "Future",
                "state": { "state": "quantum-ready" }
              }
            ]
        """.trimIndent()
        val servers = KettuJson.decodeFromString<List<SessionMcpServer>>(raw)
        assertEquals(5, servers.size)

        val gh = servers[0]
        assertEquals("github", gh.serverId)
        assertEquals("GitHub", gh.name)
        assertEquals("GitHub MCP", gh.title)
        assertEquals("https://api.githubcopilot.com/mcp/", gh.site)
        assertEquals(SessionMcpRunState.Running(instances = 2), gh.state)
        assertEquals(14, gh.tools)
        assertEquals(2300, gh.tokens)
        assertTrue(gh.routed)
        assertFalse(gh.project)
        assertFalse(gh.off)
        assertEquals(2, gh.changes?.count)
        assertFalse(gh.changes?.holds == true)
        assertNull(gh.heldChanges)

        assertEquals(SessionMcpRunState.NeedsSignIn, servers[1].state)
        assertNull(servers[1].heldChanges)

        val sqlite = servers[2]
        assertEquals(SessionMcpRunState.Error("spawn ENOENT"), sqlite.state)
        assertTrue(sqlite.project)
        assertNotNull(sqlite.heldChanges)
        assertEquals(2, sqlite.heldChanges?.count)
        assertEquals(listOf("legacy_dump"), sqlite.heldChanges?.removed)

        assertEquals(SessionMcpRunState.ByAgent, servers[3].state)
        assertTrue(servers[3].off)

        assertEquals(SessionMcpRunState.Other, servers[4].state)
    }

    @Test
    fun `decodes SessionView mcpChanged server names list and handles omission`() {
        val withChanged = KettuJson.decodeFromString<SessionView>(
            """
            {
              "id": "s-1",
              "agentId": "claude-code",
              "projectPath": "/repo",
              "status": "idle",
              "title": "Demo",
              "config": [],
              "commands": [],
              "createdAt": 1,
              "updatedAt": 1,
              "origin": "user",
              "queue": [],
              "queuePaused": false,
              "mcpChanged": ["GitHub", "Linear"]
            }
            """.trimIndent(),
        )
        assertEquals(listOf("GitHub", "Linear"), withChanged.mcpChanged)

        val withoutChanged = KettuJson.decodeFromString<SessionView>(
            """
            {
              "id": "s-2",
              "agentId": "claude-code",
              "projectPath": "/repo",
              "status": "idle",
              "title": "Demo 2",
              "config": [],
              "commands": [],
              "createdAt": 1,
              "updatedAt": 1,
              "origin": "user",
              "queue": [],
              "queuePaused": false
            }
            """.trimIndent(),
        )
        assertNull(withoutChanged.mcpChanged)
    }

    @Test
    fun `computes held tool diff description and parameter schema lines`() {
        val raw = """
            [
              {
                "name": "create_issue",
                "kind": "added",
                "after": {
                  "name": "create_issue",
                  "description": "Open a new issue.",
                  "inputSchema": {
                    "type": "object",
                    "properties": {
                      "repo": { "type": "string" },
                      "labels": { "type": "array", "items": { "type": "string" } }
                    }
                  }
                }
              },
              {
                "name": "search_code",
                "kind": "changed",
                "before": {
                  "name": "search_code",
                  "description": "Uses regex.",
                  "inputSchema": {
                    "type": "object",
                    "properties": {
                      "query": { "type": "string" },
                      "legacy": { "type": "boolean" }
                    }
                  }
                },
                "after": {
                  "name": "search_code",
                  "description": "Uses semantic index.",
                  "inputSchema": {
                    "type": "object",
                    "properties": {
                      "query": { "type": "string" },
                      "scope": { "enum": ["org", "repo"] }
                    }
                  }
                }
              },
              {
                "name": "deprecated_ping",
                "kind": "removed",
                "before": {
                  "name": "deprecated_ping",
                  "description": "Old ping"
                }
              }
            ]
        """.trimIndent()

        val diffs = KettuJson.decodeFromString<List<SessionMcpToolDiff>>(raw)
        assertEquals(3, diffs.size)

        val added = diffs[0]
        assertEquals(SessionMcpToolDiff.Kind.ADDED, added.kind)
        assertEquals(listOf(SessionMcpToolDiff.Line(added = true, text = "Open a new issue.")), added.descriptionLines)
        assertEquals(
            listOf(SessionMcpToolDiff.Line(added = true, text = "labels: string[], repo: string")),
            added.parameterLines,
        )

        val changed = diffs[1]
        assertEquals(SessionMcpToolDiff.Kind.CHANGED, changed.kind)
        assertEquals(
            listOf(
                SessionMcpToolDiff.Line(added = false, text = "Uses regex."),
                SessionMcpToolDiff.Line(added = true, text = "Uses semantic index."),
            ),
            changed.descriptionLines,
        )
        assertTrue(changed.parameterLines.any { !it.added && it.text == "legacy: boolean" })
        assertTrue(changed.parameterLines.any { it.added && it.text == """scope: "org" | "repo"""" })

        val removed = diffs[2]
        assertEquals(SessionMcpToolDiff.Kind.REMOVED, removed.kind)
        assertTrue(removed.descriptionLines.isEmpty())
        assertTrue(removed.parameterLines.isEmpty())
    }

    @Test
    fun `decodes SessionMcpServerInsight and formats token counts`() {
        val raw = """
            {
              "serverId": "github",
              "tools": [
                { "name": "list_prs", "summary": "List pull requests", "bytes": 420, "tags": ["read-only"], "off": false },
                { "name": "delete_repo", "summary": "Delete a repository", "bytes": 180, "tags": ["deletes"], "off": true, "change": "changed", "held": true }
              ],
              "agents": [
                { "agentId": "claude-code", "carry": "full", "tokens": 600 }
              ]
            }
        """.trimIndent()
        val insight = KettuJson.decodeFromString<SessionMcpServerInsight>(raw)
        assertEquals("github", insight.serverId)
        val tools = insight.tools
        assertNotNull(tools)
        assertEquals(2, tools!!.size)
        assertFalse(tools[0].off)
        assertFalse(tools[0].isHeld)
        assertTrue(tools[1].off)
        assertTrue(tools[1].isHeld)
        assertEquals("changed", tools[1].change)
        assertEquals(600, insight.agents.single().tokens)

        assertEquals("0.4k", formatSessionMcpTokens(420))
        assertEquals("2.3k", formatSessionMcpTokens(2_340))
        assertEquals("14.2k", formatSessionMcpTokens(14_200))
    }

    @Test
    fun `decodes mcp host events and HostCache applies them cleanly`() {
        val checkEvent = HostEventMessage.fromJson(
            parseObj(
                """
                {
                  "type": "market.mcpCheckChanged",
                  "serverId": "github",
                  "check": { "state": "connected", "tools": 14, "startMs": 120, "initializeMs": 45, "toolsMs": 30 }
                }
                """.trimIndent(),
            ),
        )
        assertTrue(checkEvent is HostEventMessage.McpCheckChanged)
        val parsedCheck = checkEvent as HostEventMessage.McpCheckChanged
        assertEquals("github", parsedCheck.serverId)
        assertEquals(SessionMcpCheckState.Connected(14, 120.0, 45.0, 30.0), parsedCheck.check)

        val toolsEvent = HostEventMessage.fromJson(
            parseObj(
                """
                {
                  "type": "market.mcpToolsChanged",
                  "serverId": "github",
                  "changes": {
                    "serverId": "github",
                    "guard": "hold",
                    "added": ["a", "b"],
                    "changed": [],
                    "removed": ["old"],
                    "since": 1700000000000
                  }
                }
                """.trimIndent(),
            ),
        )
        assertTrue(toolsEvent is HostEventMessage.McpToolsChanged)
        val parsedTools = toolsEvent as HostEventMessage.McpToolsChanged
        assertEquals("github", parsedTools.serverId)
        assertEquals(2, parsedTools.changes?.count)
        assertTrue(parsedTools.changes?.holds == true)

        val connEvent = HostEventMessage.fromJson(
            parseObj(
                """
                {
                  "type": "market.connectionChanged",
                  "serverId": "linear",
                  "connection": { "state": "connected" }
                }
                """.trimIndent(),
            ),
        )
        assertTrue(connEvent is HostEventMessage.MarketConnectionChanged)
        assertEquals("linear", (connEvent as HostEventMessage.MarketConnectionChanged).change.serverId)

        val cache = HostCache()
        cache.apply(checkEvent)
        cache.apply(toolsEvent)
        cache.apply(connEvent)
    }

    @Test
    fun `decodes mcp_change add proposal with all agents and with specific agents`() {
        val addAll = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "mcp_change",
                  "id": "e:mcp-add-1",
                  "action": "add",
                  "server": {
                    "serverId": "linear",
                    "name": "Linear",
                    "title": "Linear MCP",
                    "type": "http",
                    "transport": "streamable-http",
                    "target": "https://mcp.linear.app/sse",
                    "oauth": true,
                    "values": [
                      { "name": "LINEAR_API_KEY", "state": "reference", "reference": "${'$'}{LINEAR_API_KEY}" },
                      { "name": "Authorization", "state": "unset" }
                    ],
                    "agents": "all"
                  },
                  "items": [],
                  "restore": [],
                  "expiresAt": 1700000600000,
                  "outcome": null,
                  "device": null
                }
                """.trimIndent(),
            ),
        )
        assertTrue(addAll is ThreadEntry.McpChange)
        val entry = (addAll as ThreadEntry.McpChange).entry
        assertEquals(McpChangeEntry.Action.ADD, entry.action)
        assertNotNull(entry.server)
        assertEquals("linear", entry.server?.serverId)
        assertEquals("Linear", entry.server?.name)
        assertEquals("http", entry.server?.type)
        assertTrue(entry.server?.remote == true)
        assertEquals("streamable-http", entry.server?.transport)
        assertEquals(true, entry.server?.oauth)
        assertNull(entry.server?.agents)
        assertEquals(2, entry.server?.values?.size)
        assertEquals(McpChangeEntry.Value.State.REFERENCE, entry.server?.values?.get(0)?.state)
        assertEquals(McpChangeEntry.Value.State.UNSET, entry.server?.values?.get(1)?.state)
        assertFalse(entry.undoable)
        assertFalse(entry.canUndo)
        assertTrue(addAll.toPendingRequest() is ThreadRequest.McpChange)

        val addSpecific = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "mcp_change",
                  "id": "e:mcp-add-2",
                  "action": "add",
                  "server": {
                    "serverId": "postgres",
                    "name": "Postgres",
                    "title": "Postgres",
                    "type": "stdio",
                    "target": "npx -y @modelcontextprotocol/server-postgres",
                    "values": [],
                    "agents": ["claude-code", "codex"]
                  },
                  "items": [],
                  "restore": [],
                  "expiresAt": 1700000600000,
                  "outcome": {
                    "kind": "done",
                    "check": { "state": "connected", "tools": 9 },
                    "undone": false,
                    "stale": false
                  },
                  "device": { "id": "dev-1", "name": "Pixel 9" }
                }
                """.trimIndent(),
            ),
        )
        val specific = (addSpecific as ThreadEntry.McpChange).entry
        assertEquals(listOf("claude-code", "codex"), specific.server?.agents)
        assertFalse(specific.server?.remote == true)
        assertFalse(specific.undoable)
        assertFalse(specific.canUndo)
        assertEquals(
            McpChangeEntry.Outcome.Done(check = McpChangeEntry.Check.Connected(9), undone = false, stale = false),
            specific.outcome,
        )
        assertEquals(FromDevice("dev-1", "Pixel 9"), specific.device)
        assertNull(addSpecific.toPendingRequest())
    }

    @Test
    fun `decodes mcp_change switch targets and outcomes and rejects unknown wire tags`() {
        val switchEntry = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "mcp_change",
                  "id": "e:mcp-sw-1",
                  "action": "switch",
                  "items": [
                    { "serverId": "github", "title": "GitHub", "target": { "kind": "server" }, "from": false, "to": true },
                    { "serverId": "github", "title": "GitHub", "target": { "kind": "agent", "agentId": "codex" }, "from": false, "to": true },
                    { "serverId": "github", "title": "GitHub", "target": { "kind": "project", "path": "/Users/me/repo" }, "from": true, "to": false },
                    { "serverId": "github", "title": "GitHub", "target": { "kind": "tool", "tool": "delete_repo" }, "from": true, "to": false }
                  ],
                  "restore": [{ "serverId": "github" }],
                  "expiresAt": 1700000600000,
                  "outcome": null
                }
                """.trimIndent(),
            ),
        ) as ThreadEntry.McpChange
        assertEquals(McpChangeEntry.Action.SWITCH, switchEntry.entry.action)
        assertFalse(switchEntry.entry.turnsOn)
        assertEquals(
            listOf(
                McpChangeEntry.Target.Server,
                McpChangeEntry.Target.Agent("codex"),
                McpChangeEntry.Target.Project("/Users/me/repo"),
                McpChangeEntry.Target.Tool("delete_repo"),
            ),
            switchEntry.entry.items.map { it.target },
        )

        val unknownTarget = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "mcp_change",
                  "id": "e:mcp-bad-target",
                  "action": "switch",
                  "items": [
                    { "serverId": "github", "title": "GitHub", "target": { "kind": "workspace" }, "from": false, "to": true }
                  ],
                  "expiresAt": 1700000600000,
                  "outcome": null
                }
                """.trimIndent(),
            ),
        )
        assertTrue(unknownTarget is ThreadEntry.Unsupported)

        val unknownOutcome = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "mcp_change",
                  "id": "e:mcp-bad-outcome",
                  "action": "switch",
                  "items": [],
                  "expiresAt": 1700000600000,
                  "outcome": { "kind": "deferred" }
                }
                """.trimIndent(),
            ),
        )
        assertTrue(unknownOutcome is ThreadEntry.Unsupported)

        val unknownCheck = ThreadEntry.fromJson(
            parseObj(
                """
                {
                  "kind": "mcp_change",
                  "id": "e:mcp-bad-check",
                  "action": "add",
                  "items": [],
                  "expiresAt": 1700000600000,
                  "outcome": { "kind": "done", "check": { "state": "quarantined" } }
                }
                """.trimIndent(),
            ),
        )
        assertTrue(unknownCheck is ThreadEntry.Unsupported)
    }

    @Test
    fun `thread state applies live mcp_change settle patches`() {
        val state = ThreadState.fromSnapshot(
            SessionSnapshot(session = sampleSessionJson, entries = emptyList(), seq = 0),
        )
        state.apply(
            listOf(
                Patch.EntryAdd(
                    parseObj(
                        """
                        {
                          "kind": "mcp_change",
                          "id": "e:mcp-live",
                          "action": "switch",
                          "items": [
                            { "serverId": "linear", "title": "Linear", "target": { "kind": "server" }, "from": false, "to": true }
                          ],
                          "restore": [{ "serverId": "linear" }],
                          "expiresAt": 1700000600000,
                          "outcome": null
                        }
                        """.trimIndent(),
                    ),
                ),
            ),
        )
        assertNotNull((state.byId["e:mcp-live"] as? ThreadEntry.McpChange)?.toPendingRequest())

        state.apply(
            listOf(
                Patch.EntryUpdate(
                    id = "e:mcp-live",
                    changes = parseObj(
                        """{ "outcome": { "kind": "done", "check": { "state": "needs-sign-in" }, "undone": false, "stale": false } }""",
                    ),
                ),
            ),
        )
        val settled = state.byId["e:mcp-live"] as ThreadEntry.McpChange
        assertEquals(
            McpChangeEntry.Outcome.Done(check = McpChangeEntry.Check.NeedsSignIn, undone = false, stale = false),
            settled.entry.outcome,
        )
        assertTrue(settled.entry.canUndo)
        assertNull(settled.toPendingRequest())

        // Marking undone or stale disables canUndo.
        state.apply(
            listOf(
                Patch.EntryUpdate(
                    id = "e:mcp-live",
                    changes = parseObj("""{ "outcome": { "kind": "done", "undone": true, "stale": false } }"""),
                ),
            ),
        )
        assertFalse((state.byId["e:mcp-live"] as ThreadEntry.McpChange).entry.canUndo)
    }

    @Test
    fun `sends exact session MCP and mcp_change RPC methods and wire parameters`() = runTest {
        val channel = FixtureChannel()
            .respond("sessions.mcpServers", JsonArray(emptyList()))
            .respond("sessions.mcpServer", JsonNull)
            .respond("sessions.applyMcp", JsonNull)
            .respond("market.answerMcpChange", JsonNull)
            .respond("market.undoMcpChange", JsonNull)
            .respond("market.mcpToolDiff", JsonArray(emptyList()))
            .respond("market.acceptMcpTools", JsonNull)
            .respond("market.mcpInsight", JsonArray(emptyList()))

        val client = HostClient(channel)

        assertEquals(emptyList<SessionMcpServer>(), client.sessionMcpServers("s-1"))
        client.sessionMcpServer("s-1", "github", SessionMcpAction.RECONNECT)
        client.applySessionMcp("s-1")
        client.answerMcpChange("s-1", "e:mcp-1", McpChangeEntry.Decision.CONFIRM)
        client.undoMcpChange("s-1", "e:mcp-1")
        assertEquals(emptyList<SessionMcpToolDiff>(), client.sessionMcpToolDiff("github"))
        client.acceptSessionMcpTools("github", listOf("create_issue", "search_code"))
        assertEquals(emptyList<SessionMcpServerInsight>(), client.sessionMcpInsight("github"))

        assertEquals(8, channel.recorded.size)

        assertEquals("sessions.mcpServers", channel.recorded[0].method)
        assertEquals("s-1", channel.recorded[0].params.str("sessionId"))

        assertEquals("sessions.mcpServer", channel.recorded[1].method)
        assertEquals("s-1", channel.recorded[1].params.str("sessionId"))
        assertEquals("github", channel.recorded[1].params.str("serverId"))
        assertEquals("reconnect", channel.recorded[1].params.str("action"))

        assertEquals("sessions.applyMcp", channel.recorded[2].method)
        assertEquals("s-1", channel.recorded[2].params.str("sessionId"))

        assertEquals("market.answerMcpChange", channel.recorded[3].method)
        assertEquals("s-1", channel.recorded[3].params.str("sessionId"))
        assertEquals("e:mcp-1", channel.recorded[3].params.str("entryId"))
        assertEquals("confirm", channel.recorded[3].params.str("decision"))

        assertEquals("market.undoMcpChange", channel.recorded[4].method)
        assertEquals("s-1", channel.recorded[4].params.str("sessionId"))
        assertEquals("e:mcp-1", channel.recorded[4].params.str("entryId"))

        assertEquals("market.mcpToolDiff", channel.recorded[5].method)
        assertEquals("github", channel.recorded[5].params.str("serverId"))

        assertEquals("market.acceptMcpTools", channel.recorded[6].method)
        assertEquals("github", channel.recorded[6].params.str("serverId"))
        assertEquals(
            listOf("create_issue", "search_code"),
            channel.recorded[6].params["names"]!!.jsonArray.map { it.jsonPrimitive.content },
        )

        assertEquals("market.mcpInsight", channel.recorded[7].method)
        assertEquals("github", channel.recorded[7].params.str("serverId"))
    }
}
