package sh.kettu.android.ui.marketplace

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.session.extractPluginLinkMatches
import sh.kettu.kit.model.CatalogServer
import sh.kettu.kit.model.ListingVisibility
import sh.kettu.kit.model.MarketAccount
import sh.kettu.kit.model.MarketAgents
import sh.kettu.kit.model.MarketConnection
import sh.kettu.kit.model.MarketServer
import sh.kettu.kit.model.McpDiscovery
import sh.kettu.kit.model.McpDiscoveryRow
import sh.kettu.kit.model.McpDiscoverySource
import sh.kettu.kit.model.McpSpec
import sh.kettu.kit.model.McpTerminalRow
import sh.kettu.kit.model.McpToolChanges
import sh.kettu.kit.model.MineListing
import sh.kettu.kit.model.MineVersion
import sh.kettu.kit.model.PluginLinkDecl
import sh.kettu.kit.model.PluginRefSource
import sh.kettu.kit.model.VersionStatus
import sh.kettu.kit.model.WorkflowApproval
import sh.kettu.kit.model.WorkflowEntry

/**
 * Marketplace v2 前端逻辑与插件链接卡片匹配的单元测试。
 */
class MarketplaceLogicTest {

    private fun httpSpec(url: String, oauthFlow: String? = null): McpSpec = McpSpec(
        buildJsonObject {
            put("type", "http")
            put("url", url)
            if (oauthFlow != null) {
                put("oauth", buildJsonObject { put("flow", oauthFlow) })
            }
        },
    )

    private fun stdioSpec(command: String, args: List<String>): McpSpec = McpSpec(
        buildJsonObject {
            put("type", "stdio")
            put("command", command)
            put("args", JsonArray(args.map { JsonPrimitive(it) }))
        },
    )

    @Test
    fun `同源指纹匹配可将手动或导入 MCP 自动识别为 Discover 已安装状态`() {
        val manualLinear = MarketServer(
            id = "manual-linear",
            name = "my-linear",
            title = "My Linear",
            spec = httpSpec("https://mcp.linear.app/mcp/"),
            agents = MarketAgents.All,
            source = "manual",
        )
        val importedGithub = MarketServer(
            id = "imported-gh",
            name = "github",
            title = "GitHub",
            spec = stdioSpec("npx", listOf("-y", "@modelcontextprotocol/server-github@0.6.2")),
            agents = MarketAgents.All,
            source = "imported",
        )

        val catalogLinear = CatalogServer(
            id = "catalog-linear",
            title = "Linear",
            publisher = "Linear",
            spec = httpSpec("https://MCP.LINEAR.APP/mcp"),
        )
        val catalogGithub = CatalogServer(
            id = "catalog-github",
            title = "GitHub",
            publisher = "GitHub",
            spec = stdioSpec("npx", listOf("-y", "@modelcontextprotocol/server-github@1.0.0")),
        )
        val catalogOther = CatalogServer(
            id = "catalog-notion",
            title = "Notion",
            publisher = "Notion",
            spec = httpSpec("https://mcp.notion.com/mcp"),
        )

        val kept = listOf(manualLinear, importedGithub)
        assertEquals("manual-linear", findInstalledServerMatch(catalogLinear, kept)?.id)
        assertEquals("imported-gh", findInstalledServerMatch(catalogGithub, kept)?.id)
        assertNull(findInstalledServerMatch(catalogOther, kept))
    }

    @Test
    fun `Installed 顶部 Needs attention 仅在存在待办时出现并汇总计数`() {
        val empty = computeInstalledAttention(
            plugins = emptyList(),
            servers = emptyList(),
            connections = emptyMap(),
            toolChanges = emptyMap(),
            discovery = null,
            terminalRows = emptyList(),
            workflows = emptyList(),
        )
        assertNull(empty)

        val srv = MarketServer(
            id = "srv-1",
            name = "linear",
            title = "Linear",
            spec = httpSpec("https://mcp.linear.app/mcp", oauthFlow = "browser"),
            agents = MarketAgents.All,
            source = "catalog",
        )
        val sentrySpec = httpSpec("https://mcp.sentry.dev/mcp")
        val summary = computeInstalledAttention(
            plugins = emptyList(),
            servers = listOf(srv),
            connections = mapOf("srv-1" to MarketConnection.NeedsReconnect("expired")),
            toolChanges = mapOf("srv-1" to McpToolChanges(serverId = "srv-1", added = listOf("create_issue"))),
            discovery = McpDiscovery(
                servers = listOf(
                    McpDiscoveryRow(
                        id = "row-sentry",
                        name = "sentry",
                        spec = sentrySpec,
                        sources = listOf(
                            McpDiscoverySource(
                                id = "src-1",
                                name = "sentry",
                                path = "/tmp/claude.json",
                                agentId = "claude",
                                spec = sentrySpec,
                            ),
                        ),
                    ),
                ),
            ),
            terminalRows = listOf(
                McpTerminalRow(
                    target = "claude",
                    file = "/tmp/claude.json",
                    on = true,
                    changed = 1,
                ),
            ),
            workflows = listOf(
                WorkflowEntry(
                    id = "wf-1",
                    name = "Deploy",
                    approval = WorkflowApproval.PENDING,
                ),
            ),
        )
        assertNotNull(summary)
        assertEquals(5, summary!!.total)
        assertEquals(InstalledKindFilter.Mcp, summary.primaryCategory)
    }

    @Test
    fun `Published 条目状态徽章清晰区分审核中、未通过、已发布、仅自己与下架`() {
        val prevLocale = KettuStrings.currentLocale
        KettuStrings.currentLocale = "en"
        try {
            val published = MineListing(
                id = "l1",
                handle = "demo",
                slug = "p1",
                name = "P1",
                kind = "plugin",
                visibility = ListingVisibility.EVERYONE,
                current = "1.0.0",
                versions = listOf(MineVersion(version = "1.0.0", status = VersionStatus.LIVE)),
            )
            assertEquals("Published", listingStatusBadge(published).first)

            val inReview = published.copy(
                current = null,
                versions = listOf(MineVersion(version = "1.1.0", status = VersionStatus.HELD)),
            )
            assertEquals("In review", listingStatusBadge(inReview).first)

            val refused = published.copy(
                versions = listOf(MineVersion(version = "1.1.0", status = VersionStatus.REFUSED)),
            )
            assertEquals("Not approved", listingStatusBadge(refused).first)

            val onlyMe = published.copy(visibility = ListingVisibility.ONLY_ME)
            assertEquals("Only me", listingStatusBadge(onlyMe).first)
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun `根据当前登录账号自动生成合规 publisher handle 建议`() {
        assertEquals(
            "alice-chen",
            suggestDefaultHandle(MarketAccount(email = "alice@example.com", name = "Alice Chen!")),
        )
        assertEquals(
            "dev-user",
            suggestDefaultHandle(MarketAccount(email = "dev.user+1@kettu.sh", name = "")).take(8),
        )
        assertEquals("", suggestDefaultHandle(null))
    }

    @Test
    fun `对话回复中的插件链接卡片匹配会去重、清尾标点并跳过已有 GitHub 链接`() {
        val sources = listOf(
            PluginRefSource(
                pluginId = "linear",
                name = "linear",
                title = "Linear",
                links = listOf(
                    PluginLinkDecl(
                        id = "issue",
                        patterns = listOf("https://linear.app/{team}/issue/{key}"),
                    ),
                ),
            ),
        )
        val markdown = """
            Check https://linear.app/kettu/issue/KET-42, and also https://linear.app/kettu/issue/KET-42.
            Already handled: https://github.com/KettuAI/android/pull/12
            Another: https://linear.app/kettu/issue/KET-99)
        """.trimIndent()

        val matches = extractPluginLinkMatches(
            markdown = markdown,
            sources = sources,
            excludedUrls = setOf("https://github.com/KettuAI/android/pull/12"),
        )
        assertEquals(2, matches.size)
        assertEquals("https://linear.app/kettu/issue/KET-42", matches[0].url)
        assertEquals("https://linear.app/kettu/issue/KET-99", matches[1].url)
        assertTrue(matches.all { it.plugin.pluginId == "linear" && it.decl.id == "issue" })
    }
}
