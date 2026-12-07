package sh.kettu.kit.client

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.bool
import sh.kettu.kit.core.str
import sh.kettu.kit.model.MarketAgents
import sh.kettu.kit.model.MarketDirectorySort
import sh.kettu.kit.model.MarketServer
import sh.kettu.kit.model.McpCheck
import sh.kettu.kit.model.McpImportChoice
import sh.kettu.kit.model.McpSpec
import sh.kettu.kit.model.PluginViewActionResult
import sh.kettu.kit.model.PluginViewContent
import sh.kettu.kit.model.PluginViewResult

/**
 * 验证 Marketplace v2 新增 MCP 托管、终端接管、工具变更审阅与插件管理 RPC 的协议契约。
 */
class HostClientMarketMcpTest {

    @Test
    fun `MCP 发现、导入、预览、洞察、日志与工具变更 RPC 契约正确`() = runTest {
        val channel = FixtureChannel()
            .respondJson(
                "market.discoverMcp",
                """
                {
                  "servers": [
                    {
                      "id": "disc-1",
                      "name": "linear",
                      "spec": { "type": "http", "url": "https://mcp.linear.app/mcp" },
                      "sources": [{ "id": "s1", "name": "linear", "path": "~/.claude.json", "agentId": "claude-code", "keys": [] }],
                      "differentKeys": [],
                      "existing": [],
                      "nameConflict": false,
                      "isNew": true
                    }
                  ],
                  "errors": [],
                  "notice": "n-1"
                }
                """.trimIndent(),
            )
            .respondOk("market.dismissMcpNotice")
            .respondJson("market.importMcp", """["imp-1"]""")
            .respondJson("market.previewMcp", """[]""")
            .respondJson("market.addMcp", """["add-1"]""")
            .respondOk("market.checkMcp")
            .respondJson(
                "market.mcpChecks",
                """{"srv-1":{"state":"connected","tools":12,"startMs":120,"initializeMs":45,"toolsMs":30}}""",
            )
            .respondJson(
                "market.mcpInsight",
                """[{"serverId":"srv-1","tools":[{"name":"search","summary":"Search docs","bytes":420,"tags":["read-only"],"off":false}],"agents":[{"agentId":"claude-code","carry":"names","tokens":240}]}]""",
            )
            .respondJson(
                "market.mcpInstances",
                """[{"id":"inst-1","sharing":"session","folder":"/repo","running":true}]""",
            )
            .respondJson(
                "market.mcpCalls",
                """{"calls":[{"at":1700000000000,"serverId":"srv-1","tool":"search","ms":88,"bytes":1024,"result":"ok"}]}""",
            )
            .respondJson(
                "market.mcpLogs",
                """[{"instance":"inst-1","serverId":"srv-1","folder":"/repo","running":true,"text":"ready\n"}]""",
            )
            .respondOk("market.mcpStop")
            .respondJson(
                "market.mcpToolChanges",
                """[{"serverId":"srv-1","guard":"hold","added":["new_tool"],"changed":[],"removed":[],"since":1700000000000}]""",
            )
            .respondJson(
                "market.mcpToolDiff",
                """[{"name":"new_tool","kind":"added","after":{"name":"new_tool","description":"New tool"}}]""",
            )
            .respondOk("market.acceptMcpTools")

        val client = HostClient(channel)

        val discovery = client.discoverMcp()
        assertEquals(1, discovery.servers.size)
        assertEquals("n-1", discovery.notice)

        client.dismissMcpNotice("n-1")
        assertEquals("market.dismissMcpNotice", channel.lastRequest?.method)

        val imported = client.importMcp(listOf(McpImportChoice(id = "disc-1", name = "linear", agents = MarketAgents.All)))
        assertEquals(listOf("imp-1"), imported)

        client.previewMcp("https://mcp.linear.app/mcp")
        assertEquals("market.previewMcp", channel.lastRequest?.method)

        val added = client.addMcp(listOf(McpImportChoice(id = "p-1", name = "linear", agents = MarketAgents.All)))
        assertEquals(listOf("add-1"), added)

        client.checkMcp("srv-1")
        val checks = client.mcpChecks()
        assertTrue(checks["srv-1"] is McpCheck.Connected)

        val insights = client.mcpInsight("srv-1")
        assertEquals(1, insights.first().tools?.size)

        val instances = client.mcpInstances("srv-1")
        assertEquals("inst-1", instances.first().id)

        val calls = client.mcpCalls(serverId = "srv-1", failed = false, since = 1700000000000L, query = "search")
        assertEquals("search", calls.first().tool)
        assertEquals("search", channel.lastRequest?.params?.str("query"))

        val logs = client.mcpLogs("srv-1")
        assertEquals("ready\n", logs.first().text)

        client.stopMcp("srv-1", "inst-1")
        assertEquals("market.mcpStop", channel.lastRequest?.method)

        val changes = client.mcpToolChanges()
        assertEquals(1, changes.first().count)
        val diffs = client.mcpToolDiff("srv-1")
        assertEquals("new_tool", diffs.first().name)
        client.acceptMcpTools("srv-1", listOf("new_tool"))
        assertEquals("market.acceptMcpTools", channel.lastRequest?.method)
    }

    @Test
    fun `MCP 终端接管全套 RPC 与 editMarketServers 旧宿主回退契约正确`() = runTest {
        var firstSettingsCall = true
        val channel = FixtureChannel()
            .respondJson(
                "market.mcpTerminal",
                """[{"target":"claude-code","file":"~/.claude.json","on":false,"own":2,"changed":0}]""",
            )
            .respondJson(
                "market.mcpTerminalPlan",
                """{"target":"claude-code","id":"plan-1","files":[],"imports":[],"entries":[{"name":"github","replaces":true}]}""",
            )
            .respondOk("market.mcpTerminalOn")
            .respondJson(
                "market.mcpTerminalOffPlan",
                """{"target":"claude-code","back":[],"removed":["github"],"tools":0}""",
            )
            .respondOk("market.mcpTerminalOff")
            .respondJson(
                "market.mcpTerminalDrift",
                """[{"name":"github","kind":"changed","command":"npx github"}]""",
            )
            .respondOk("market.mcpTerminalResolve")
            .respondJson(
                "market.mcpTerminalBackups",
                """[{"id":"bk-1","at":1700000000000,"reason":"takeover","servers":2,"first":true}]""",
            )
            .respondOk("market.mcpTerminalRestore")
            .handle("settings.update") { params ->
                if (firstSettingsCall) {
                    firstSettingsCall = false
                    throw HostRpcException("invalid_params", "Unknown key marketplace.mcpEdit")
                }
                val mcp = params["patch"]!!.jsonObject["marketplace"]!!.jsonObject["mcp"]!!
                buildJsonObject {
                    put("marketplace", buildJsonObject {
                        put("mcp", mcp)
                        put("skills", JsonArray(emptyList()))
                    })
                }
            }

        val client = HostClient(channel)

        val rows = client.mcpTerminal()
        assertEquals("claude-code", rows.first().target)

        val plan = client.mcpTerminalPlan("claude-code")
        assertEquals("plan-1", plan.id)
        client.mcpTerminalOn("claude-code", plan.id)

        val offPlan = client.mcpTerminalOffPlan("claude-code")
        assertEquals(listOf("github"), offPlan.removed)
        client.mcpTerminalOff("claude-code")

        val drift = client.mcpTerminalDrift("claude-code")
        assertEquals("changed", drift.first().kind)
        client.mcpTerminalResolve("claude-code", mapOf("github" to "kettu"))

        val backups = client.mcpTerminalBackups("claude-code")
        assertTrue(backups.first().first)
        client.mcpTerminalRestore("claude-code", "bk-1")

        // 验证 editMarketServers 在旧宿主报 marketplace.mcpEdit 错时回退整表写回
        val s1 = MarketServer(
            id = "s1",
            name = "s1",
            title = "Server 1",
            source = "manual",
            spec = McpSpec(buildJsonObject { put("type", "http"); put("url", "https://a.test") }),
        )
        val updated = client.editMarketServers(put = listOf(s1.copy(on = false)), kept = listOf(s1))
        assertEquals(1, updated.mcp.size)
        assertEquals(false, updated.mcp.first().on)
    }

    @Test
    fun `Plugins 与 Marketplace v2 扩展 RPC 契约正确`() = runTest {
        val pluginJson = """{"id":"p1","source":{"kind":"kettu","id":"abcdefghij"},"enabled":true,"contents":{"name":"p1","title":"P1"}}"""
        val channel = FixtureChannel()
            .respondJson("market.community", """{"signedIn":false,"items":[],"yours":[]}""")
            .respondJson("market.addCommunityWorkflow", """{"id":"wf-1","name":"Flow","approval":"approved"}""")
            .respondJson("plugins.setChannelKinds", pluginJson)
            .respondJson("plugins.setToolAgents", pluginJson)
            .respondJson("plugins.reload", pluginJson)
            .respondJson(
                "plugins.viewData",
                """{"ok":true,"view":{"kind":"actions","text":"Send a test message","actions":[{"id":"test","label":"Send test","primary":true}]}}""",
            )
            .respondJson("plugins.viewAction", """{"ok":true,"notice":"Sent"}""")
            .respondJson("plugins.actionRun", """{"ok":true,"notice":"Done"}""")
            .respondJson("workflows.setEnabled", """{"id":"wf-1","name":"Flow","enabled":false}""")

        val client = HostClient(channel)

        client.marketCommunity(query = "bot", kind = "agent-plugin", category = "bots", publisher = "kettu-labs", sort = MarketDirectorySort.OFFICIAL)
        val req = channel.lastRequest!!
        assertEquals("official", req.params.str("sort"))
        assertEquals("bots", req.params.str("category"))
        assertEquals("kettu-labs", req.params.str("publisher"))

        client.addCommunityWorkflow("abcdefghij", approve = true)
        assertEquals(true, channel.lastRequest?.params?.bool("approve"))

        client.setPluginChannelKinds("p1", "feishu", listOf("permission", "error"))
        assertEquals(2, channel.lastRequest?.params?.get("kinds")?.jsonArray?.size)

        client.setPluginToolAgents("p1", MarketAgents.Some(listOf("claude-code")))
        assertEquals("plugins.setToolAgents", channel.lastRequest?.method)

        client.reloadPlugin("p1")
        assertEquals("plugins.reload", channel.lastRequest?.method)

        val view = client.pluginViewData("p1", "status") as PluginViewResult.Ready
        assertTrue(view.view is PluginViewContent.ActionsContent)

        val actRes = client.pluginViewAction("p1", "status", "test") as PluginViewActionResult.Ok
        assertEquals("Sent", actRes.notice)

        val runRes = client.pluginActionRun("p1", "ping") as PluginViewActionResult.Ok
        assertEquals("Done", runRes.notice)

        val wf = client.setWorkflowEnabled("wf-1", false)
        assertEquals(false, wf.enabled)
    }
}
