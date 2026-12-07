package sh.kettu.kit.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Marketplace v2 与 MCP 托管库模型序列化、指纹匹配、命令解析、工具变更 Diff 及插件状态单元测试。
 */
class MarketplaceV2TypesTest {

    @Test
    fun `McpFingerprint 规范化远程 URL 与 npx 命令指纹`() {
        val a = McpFingerprint.remote("HTTPS://API.Example.com:443/mcp/#frag")
        val b = McpFingerprint.remote("https://api.example.com/mcp")
        assertEquals(a, b)

        val c = McpFingerprint.remote("http://localhost:80/sse/")
        val d = McpFingerprint.remote("http://localhost/sse")
        assertEquals(c, d)

        val npx1 = McpFingerprint.stdio("npx", listOf("-y", "@modelcontextprotocol/server-github@1.2.3", "--read-only"))
        val npx2 = McpFingerprint.stdio("npx", listOf("--yes", "@modelcontextprotocol/server-github@2.0.0", "--read-only"))
        assertEquals(npx1, npx2)

        val specRemote = McpSpec(buildJsonObject {
            put("type", "http")
            put("url", "https://api.example.com/mcp/")
        })
        assertEquals(b, specRemote.fingerprint)

        val specStdio = McpSpec(buildJsonObject {
            put("type", "stdio")
            put("command", "npx")
            put("args", JsonArray(listOf(JsonPrimitive("-y"), JsonPrimitive("@modelcontextprotocol/server-github@0.5.0"), JsonPrimitive("--read-only"))))
        })
        assertEquals(npx1, specStdio.fingerprint)
    }

    @Test
    fun `McpCommand 正确拆分与格式化带引号命令行并支持修改 spec`() {
        val words = McpCommand.split("""node "/path/with space/server.js" --flag 'a b'""")
        assertEquals(listOf("node", "/path/with space/server.js", "--flag", "a b"), words)
        assertNull(McpCommand.split("""node "unclosed"""))

        val formatted = McpCommand.format("node", listOf("/path/with space/server.js", "--port=3000"))
        assertEquals(listOf("node", "/path/with space/server.js", "--port=3000"), McpCommand.split(formatted))

        val base = McpSpec(buildJsonObject {
            put("type", "stdio")
            put("command", "npx")
            put("args", JsonArray(listOf(JsonPrimitive("-y"), JsonPrimitive("foo"))))
        })
        val updated = base.running("uvx mcp-server-sqlite --db '/tmp/my db.sqlite'")
        assertNotNull(updated)
        assertEquals("uvx mcp-server-sqlite --db '/tmp/my db.sqlite'", updated!!.commandLine)

        val remote = McpSpec(buildJsonObject {
            put("type", "http")
            put("url", "https://old.example.com/mcp")
        })
        assertEquals("https://new.example.com/mcp", remote.withUrl(" https://new.example.com/mcp ")?.url)
    }

    @Test
    fun `MarketServer 编解码保留未知扩展字段并正确读取 run、toolsOff、projects 与 plugin`() {
        val raw = """
            {
              "id": "plugin:feishu:mcp",
              "name": "feishu-mcp",
              "title": "Feishu MCP",
              "source": "plugin",
              "version": null,
              "spec": { "type": "http", "url": "https://mcp.feishu.cn/mcp" },
              "agents": ["claude-code"],
              "on": true,
              "run": { "mode": "folder", "idleMinutes": 20, "startSeconds": 45 },
              "toolsOff": ["delete_doc"],
              "projects": { "mode": "only", "paths": ["/repo/a"] },
              "importedFrom": [{ "path": "~/.claude.json", "agentId": "claude-code" }],
              "plugin": { "id": "feishu-bot", "title": "Feishu Bot" },
              "futureField": "keep-me"
            }
        """.trimIndent()
        val decoded = ModelJson.decodeFromString<MarketServer>(raw)
        assertEquals("folder", decoded.runMode)
        assertEquals(20, decoded.idleMinutes)
        assertEquals(45, decoded.startSeconds)
        assertEquals(listOf("delete_doc"), decoded.toolsOff)
        assertEquals(McpProjects("only", listOf("/repo/a")), decoded.projects)
        assertEquals(1, decoded.importedFrom.size)
        assertTrue(decoded.isFromPlugin)
        assertEquals("feishu-bot", decoded.pluginId)
        assertEquals("Feishu Bot", decoded.pluginTitle)

        // 修改 toolsOff 后重新序列化，必须保留 futureField 与 plugin
        val edited = decoded.withToolsOff(listOf("delete_doc", "drop_table"))
            .withRun(McpRun(mode = McpRun.DEFAULT_MODE, idleMinutes = McpRun.DEFAULT_IDLE_MINUTES, startSeconds = McpRun.DEFAULT_START_SECONDS))
        val reEncoded = ModelJson.parseToJsonElement(ModelJson.encodeToString(edited)).jsonObject
        assertEquals(JsonPrimitive("keep-me"), reEncoded["futureField"])
        assertNotNull(reEncoded["plugin"])
        assertNull(reEncoded["run"])
        assertEquals(2, (reEncoded["toolsOff"] as JsonArray).size)
    }

    @Test
    fun `McpImportPlan 校验重名、冲突来源与勾选逻辑`() {
        val spec = McpSpec(buildJsonObject {
            put("type", "http")
            put("url", "https://mcp.linear.app/sse")
        })
        val row = McpDiscoveryRow(
            id = "row-1",
            name = "linear",
            spec = spec,
            sources = listOf(
                McpDiscoverySource(id = "src-a", name = "linear-work", path = "~/.claude.json", agentId = "claude-code", keys = listOf("API_KEY")),
                McpDiscoverySource(id = "src-b", name = "linear-home", path = "~/.cursor/mcp.json", app = "cursor", keys = listOf("API_KEY"), imported = true),
            ),
            differentKeys = listOf("API_KEY"),
            existing = emptyList(),
            nameConflict = false,
            isNew = true,
        )
        assertTrue(row.listedAsFound)

        val picks = McpImportPlan.picks(listOf(row), add = false)
        assertEquals(1, picks.size)
        // 不同密钥时默认不勾选，等待用户选择来源
        assertFalse(picks.first().checked)
        assertTrue(McpImportPlan.blocked(row.sources[1], picks.first(), picks))
        assertFalse(McpImportPlan.blocked(row.sources[0], picks.first(), picks))

        val chosen = McpImportPlan.choose("src-a", row, picks.first()).copy(checked = true)
        assertEquals("linear-work", chosen.name)
        val choices = McpImportPlan.choices(listOf(chosen), add = false, keptNames = listOf("github"))
        assertNotNull(choices)
        assertEquals("src-a", choices!!.first().sourceId)
        assertFalse(McpImportPlan.validName("kettu"))
        assertNull(McpImportPlan.choices(listOf(chosen.copy(name = "github")), add = false, keptNames = listOf("github")))
    }

    @Test
    fun `McpToolDiff 正确生成描述与参数变更行并解析事件`() {
        val raw = """
            {
              "name": "create_issue",
              "kind": "changed",
              "before": {
                "name": "create_issue",
                "description": "Old description",
                "inputSchema": {
                  "type": "object",
                  "properties": {
                    "title": { "type": "string" },
                    "priority": { "type": "integer" }
                  }
                }
              },
              "after": {
                "name": "create_issue",
                "description": "New description",
                "inputSchema": {
                  "type": "object",
                  "properties": {
                    "title": { "type": "string" },
                    "priority": { "enum": ["low", "high"] },
                    "labels": { "type": "array", "items": { "type": "string" } }
                  }
                }
              }
            }
        """.trimIndent()
        val diff = ModelJson.decodeFromString<McpToolDiff>(raw)
        assertEquals(2, diff.descriptionLines.size)
        assertFalse(diff.descriptionLines[0].added)
        assertTrue(diff.descriptionLines[1].added)

        val paramLines = diff.parameterLines
        assertTrue(paramLines.any { it.added && it.text == "labels: string[]" })
        assertTrue(paramLines.any { !it.added && it.text == "priority: integer" })
        assertTrue(paramLines.any { it.added && it.text == """priority: "low" | "high"""" })

        val event = ModelJson.parseToJsonElement(
            """
            {
              "type": "market.mcpToolsChanged",
              "serverId": "srv-1",
              "changes": { "serverId": "srv-1", "guard": "hold", "added": ["t1"], "changed": ["create_issue"], "removed": [], "since": 1700000000000 }
            }
            """.trimIndent(),
        ) as JsonObject
        val parsedEvent = McpToolsChange.fromEvent(event)
        assertNotNull(parsedEvent)
        assertEquals(2, parsedEvent!!.changes?.count)
        assertTrue(parsedEvent.changes?.holds == true)
    }

    @Test
    fun `CommunityItem、MarketListing 与 InstalledKettuPlugin 兼容新旧扩展字段与状态判定`() {
        val communityJson = """
            {
              "id": "abcdefghij",
              "handle": "kettu-labs",
              "slug": "feishu-bot",
              "name": "Feishu Bot",
              "kind": "agent-plugin",
              "description": "Connect Feishu bots",
              "visibility": "everyone",
              "version": "1.1.0",
              "official": true,
              "icon": { "url": "https://cdn.kettu.sh/icons/feishu.png", "sha256": "abc" },
              "category": "bots",
              "tags": ["feishu", "chat"],
              "locales": { "zh-CN": { "name": "飞书机器人", "description": "连接飞书双向机器人" } },
              "runtimeTier": 2
            }
        """.trimIndent()
        val item = ModelJson.decodeFromString<CommunityItem>(communityJson)
        assertEquals("https://cdn.kettu.sh/icons/feishu.png", item.icon)
        assertEquals("bots", item.category)
        assertEquals("tier2", item.runtimeTier)
        assertEquals("飞书机器人", item.shownName("zh-CN"))
        assertEquals("Feishu Bot", item.shownName("en"))

        val listedJson = """
            {
              "state": "listed",
              "icon": "data:image/png;base64,iVBORw0KGgo=",
              "listing": {
                "id": "abcdefghij",
                "handle": "kettu-labs",
                "slug": "feishu-bot",
                "name": "Feishu Bot",
                "kind": "agent-plugin",
                "description": "Connect Feishu",
                "visibility": "everyone",
                "version": "1.1.0",
                "versions": ["1.1.0"],
                "installs": 120,
                "updatedAt": "2026-12-05T00:00:00Z",
                "mine": false,
                "icon": { "url": "https://cdn.kettu.sh/icons/feishu.png" },
                "locales": ["en", "zh-CN"],
                "runtimeTier": "sandbox"
              }
            }
        """.trimIndent()
        val detail = ModelJson.decodeFromString<CommunityListing>(listedJson) as CommunityListing.Listed
        assertEquals("data:image/png;base64,iVBORw0KGgo=", detail.listing.resolvedIcon)
        assertEquals(listOf("en", "zh-CN"), detail.listing.locales?.codes)
        assertEquals("sandbox", detail.listing.runtimeTier)

        val pluginJson = """
            {
              "id": "feishu-bot",
              "source": { "kind": "kettu", "id": "abcdefghij" },
              "enabled": true,
              "contents": {
                "name": "feishu-bot",
                "title": "Feishu Bot",
                "settings": [
                  { "key": "appSecret", "type": "secret", "title": "App Secret", "required": true }
                ],
                "botChannels": [
                  { "id": "feishu", "title": { "en": "Feishu", "zh-CN": "飞书" }, "shortLabel": "FS" }
                ],
                "permissions": ["bots.bridge", "network:open.feishu.cn"],
                "runtimeTier": "sandbox"
              },
              "secretsSet": [],
              "status": "Waiting for App Secret"
            }
        """.trimIndent()
        val plugin = ModelJson.decodeFromString<InstalledKettuPlugin>(pluginJson)
        assertEquals(InstalledKettuPlugin.State.NEEDS_SETUP, plugin.state)
        assertEquals(1, plugin.missingRequiredSettings.size)
        assertEquals("飞书", plugin.declaredBotChannels.first().shownTitle("zh-CN"))
        assertEquals(PluginRisk.HIGH, PluginPermission.parse("bots.bridge").risk)

        val readyPlugin = plugin.copy(secretsSet = listOf("appSecret"))
        assertEquals(InstalledKettuPlugin.State.READY, readyPlugin.state)
        assertEquals(InstalledKettuPlugin.State.ERROR, readyPlugin.copy(scriptState = "disabled").state)
        assertEquals(InstalledKettuPlugin.State.OFF, readyPlugin.copy(enabled = false).state)
    }
}
