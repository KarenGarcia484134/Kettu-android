package sh.kettu.android.ui.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.RequestAnswerer
import sh.kettu.android.app.RequestStore
import sh.kettu.android.app.SessionAnswers
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.ui.requests.requestExpiresAt
import sh.kettu.android.ui.requests.requestHeadline
import sh.kettu.android.ui.requests.requestIcon
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.model.McpChangeEntry
import sh.kettu.kit.model.OpenRequests
import sh.kettu.kit.model.SessionMcpRunState
import sh.kettu.kit.model.SessionMcpServer
import sh.kettu.kit.model.ThreadRequest

class SessionMcpAndChangeUiTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private lateinit var prevLocale: String

    @BeforeEach
    fun setUp() {
        prevLocale = KettuStrings.currentLocale
        KettuStrings.currentLocale = "en"
    }

    @AfterEach
    fun tearDown() {
        KettuStrings.currentLocale = prevLocale
        scope.cancel()
    }

    private fun sampleAddEntry(outcome: McpChangeEntry.Outcome? = null) = McpChangeEntry(
        id = "e:mcp-add",
        action = McpChangeEntry.Action.ADD,
        server = McpChangeEntry.Server(
            serverId = "linear",
            name = "Linear",
            title = "Linear",
            type = "http",
            transport = "streamable-http",
            target = "https://mcp.linear.app/sse",
            values = listOf(
                McpChangeEntry.Value(name = "LINEAR_API_KEY", state = McpChangeEntry.Value.State.UNSET),
            ),
        ),
        expiresAt = 1_700_000_600_000.0,
        outcome = outcome,
        undoable = true,
    )

    private fun sampleSwitchEntry(
        to: Boolean = true,
        outcome: McpChangeEntry.Outcome? = null,
    ) = McpChangeEntry(
        id = "e:mcp-switch",
        action = McpChangeEntry.Action.SWITCH,
        items = listOf(
            McpChangeEntry.Switch(
                serverId = "github",
                title = "GitHub",
                target = McpChangeEntry.Target.Agent("claude-code"),
                from = !to,
                to = to,
            ),
        ),
        expiresAt = 1_700_000_700_000.0,
        outcome = outcome,
        undoable = true,
    )

    @Test
    fun `formats mcp_change headlines, titles, switches, and settled copy in English and Chinese`() {
        val add = sampleAddEntry()
        val turnOn = sampleSwitchEntry(to = true)
        val turnOff = sampleSwitchEntry(to = false)

        KettuStrings.currentLocale = "en"
        assertEquals("Add MCP server", mcpChangeTitle(add))
        assertEquals("Add", mcpChangeConfirmLabel(add))
        assertEquals("Add Linear on Studio", mcpChangeHeadline(add, "Studio"))
        assertEquals("Add Linear", mcpChangeHeadline(add, null))
        assertEquals("Claude wants to add an MCP server on Studio", mcpChangeWhoLine(add, "Claude", "Studio"))

        assertEquals("Turn on MCP server", mcpChangeTitle(turnOn))
        assertEquals("Turn on", mcpChangeConfirmLabel(turnOn))
        assertEquals("Turn on GitHub", mcpChangeHeadline(turnOn, "Studio"))

        assertEquals("Turn off MCP server", mcpChangeTitle(turnOff))
        assertEquals("Turn off", mcpChangeConfirmLabel(turnOff))
        assertEquals("Turn off GitHub", mcpChangeHeadline(turnOff, "Studio"))

        assertEquals(
            "GitHub · For Claude Code: Off → On",
            mcpChangeSwitchRowText(turnOn.items.single(), undone = false) { if (it == "claude-code") "Claude Code" else it },
        )
        assertEquals(
            "GitHub · For Claude Code: On → Off",
            mcpChangeSwitchRowText(turnOn.items.single(), undone = true) { if (it == "claude-code") "Claude Code" else it },
        )

        val doneAdd = sampleAddEntry(
            outcome = McpChangeEntry.Outcome.Done(check = McpChangeEntry.Check.Connected(12)),
        )
        assertEquals("Added the MCP server Linear · Connected, 12 tools", mcpChangeSettledText(doneAdd) { it })
        assertEquals("Connected, 12 tools", mcpChangeCheckWords(doneAdd))
        assertEquals("no answer in time", mcpChangeOutcomeNote(McpChangeEntry.Outcome.Expired))

        KettuStrings.currentLocale = "zh-Hans"
        assertEquals("添加 MCP 服务器", mcpChangeTitle(add))
        assertEquals("添加", mcpChangeConfirmLabel(add))
        assertEquals(KettuStrings.tf("Add %@ on %@", "Linear", "Studio"), mcpChangeHeadline(add, "Studio"))
        assertEquals(KettuStrings.tf("Turn on %@", "GitHub"), mcpChangeHeadline(turnOn, "Studio"))
        assertTrue(mcpChangeSettledText(doneAdd) { it }.contains("Linear"))
        assertEquals(KettuStrings.tf("Connected, %lld tools", 12), mcpChangeCheckWords(doneAdd))
    }

    @Test
    fun `matches mcp_change entries during in-session search`() {
        val add = sampleAddEntry()
        assertTrue(mcpChangeMatchesQuery(add, "linear"))
        assertTrue(mcpChangeMatchesQuery(add, "mcp.linear.app"))
        assertFalse(mcpChangeMatchesQuery(add, "notion"))

        val sw = sampleSwitchEntry()
        assertTrue(mcpChangeMatchesQuery(sw, "github"))
        assertTrue(mcpChangeMatchesQuery(sw, "claude-code"))
        assertFalse(mcpChangeMatchesQuery(sw, "postgres"))
    }

    @Test
    fun `formats SessionMcp changed server lists and facts tails bilingually`() {
        assertEquals("GitHub", formatChangedServerList(listOf("GitHub"), isChinese = false))
        assertEquals("GitHub and Linear", formatChangedServerList(listOf("GitHub", "Linear"), isChinese = false))
        assertEquals(
            "GitHub, Linear, and Notion",
            formatChangedServerList(listOf("GitHub", "Linear", "Notion"), isChinese = false),
        )
        assertEquals("GitHub 和 Linear", formatChangedServerList(listOf("GitHub", "Linear"), isChinese = true))
        assertEquals("GitHub、Linear 和 Notion", formatChangedServerList(listOf("GitHub", "Linear", "Notion"), isChinese = true))

        val ready = SessionMcpServer(
            serverId = "github",
            name = "GitHub",
            state = SessionMcpRunState.Running(1),
            tools = 14,
            tokens = 2_340,
            routed = true,
        )
        KettuStrings.currentLocale = "en"
        assertEquals("· 14 tools · ~2.3k tokens / turn", formatSessionMcpFactsTail(ready, "Studio", signsInHere = false))

        val needsSignIn = SessionMcpServer(
            serverId = "linear",
            name = "Linear",
            state = SessionMcpRunState.NeedsSignIn,
            routed = true,
        )
        assertEquals("· Sign in on Studio", formatSessionMcpFactsTail(needsSignIn, "Studio", signsInHere = false))
        assertEquals("", formatSessionMcpFactsTail(needsSignIn, "Studio", signsInHere = true))

        KettuStrings.currentLocale = "zh-Hans"
        val zhTail = formatSessionMcpFactsTail(ready, "Studio", signsInHere = false)
        assertTrue(zhTail.contains("14") && zhTail.contains("2.3k"))
    }

    @Test
    fun `RequestAnswerer answers mcp_change via market answerMcpChange and gates confirm on mayAllow`() = runBlocking {
        val req = ThreadRequest.McpChange(sampleAddEntry())
        assertEquals(KettuIcon.Mcp, requestIcon(req))
        assertEquals(1_700_000_600_000.0, requestExpiresAt(req))
        assertEquals("Add Linear on Studio", requestHeadline(req, "Studio"))

        var promptCount = 0
        val deniedChannel = FixtureChannel().respond("market.answerMcpChange", JsonNull)
        val deniedAnswerer = RequestAnswerer(
            client = HostClient(deniedChannel),
            scope = scope,
            mayAllow = {
                promptCount += 1
                false
            },
            computerName = { "Studio" },
            answered = {},
        )
        assertTrue(deniedAnswerer.answer("s-1", req, "confirm"))
        assertEquals(1, promptCount)
        assertEquals(0, deniedChannel.recorded.size)

        // Declining does not require biometric / device verification.
        assertTrue(deniedAnswerer.answer("s-1", req, "decline"))
        assertEquals(1, promptCount)
        assertEquals(1, deniedChannel.recorded.size)
        assertEquals("market.answerMcpChange", deniedChannel.recorded[0].method)
        assertEquals("decline", deniedChannel.recorded[0].params["decision"]!!.jsonPrimitive.content)

        // Confirming with mayAllow = true sends confirm.
        val allowChannel = FixtureChannel().respond("market.answerMcpChange", JsonNull)
        val allowAnswerer = RequestAnswerer(
            client = HostClient(allowChannel),
            scope = scope,
            mayAllow = { true },
            computerName = { "Studio" },
            answered = {},
        )
        assertTrue(allowAnswerer.answer("s-1", req, "confirm"))
        assertEquals(1, allowChannel.recorded.size)
        assertEquals("market.answerMcpChange", allowChannel.recorded[0].method)
        assertEquals("s-1", allowChannel.recorded[0].params["sessionId"]!!.jsonPrimitive.content)
        assertEquals("e:mcp-add", allowChannel.recorded[0].params["entryId"]!!.jsonPrimitive.content)
        assertEquals("confirm", allowChannel.recorded[0].params["decision"]!!.jsonPrimitive.content)
    }

    @Test
    fun `RequestStore snapshot surfaces pending mcp_change entries from OpenRequests`() {
        val mcpJson = KettuJson.parseToJsonElement(
            """
            {
              "kind": "mcp_change",
              "id": "e:mcp-global-1",
              "action": "switch",
              "items": [
                { "serverId": "github", "title": "GitHub", "target": { "kind": "server" }, "from": false, "to": true }
              ],
              "expiresAt": 1700000900000,
              "outcome": null
            }
            """.trimIndent(),
        ).jsonObject

        val snapshot = RequestStore.Snapshot(
            asksByKey = mapOf(
                "host-1/s-99" to OpenRequests(
                    entries = listOf(mcpJson),
                ),
            ),
        )

        val waiting = snapshot.waitingRequestsFor("host-1", "s-99", SessionAnswers())
        assertEquals(1, waiting.size)
        val req = waiting.single() as ThreadRequest.McpChange
        assertEquals("e:mcp-global-1", req.id)
        assertEquals("Turn on GitHub", requestHeadline(req, "Studio"))
    }
}
