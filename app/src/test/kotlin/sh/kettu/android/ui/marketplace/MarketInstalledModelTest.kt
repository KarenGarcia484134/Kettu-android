package sh.kettu.android.ui.marketplace

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.CommunityInstalled
import sh.kettu.kit.model.CommunityStanding
import sh.kettu.kit.model.InstalledKettuPlugin
import sh.kettu.kit.model.MarketAgents
import sh.kettu.kit.model.MarketConnection
import sh.kettu.kit.model.MarketServer
import sh.kettu.kit.model.MarketSettings
import sh.kettu.kit.model.MarketSkill
import sh.kettu.kit.model.MarketSkills
import sh.kettu.kit.model.McpDiscovery
import sh.kettu.kit.model.McpDiscoveryRow
import sh.kettu.kit.model.McpDiscoverySource
import sh.kettu.kit.model.McpSpec
import sh.kettu.kit.model.McpToolChanges
import sh.kettu.kit.model.AgentOwnSkill
import sh.kettu.kit.model.PluginContents
import sh.kettu.kit.model.PluginSource
import sh.kettu.kit.model.SkillUpdateInfo
import sh.kettu.kit.model.WorkflowApproval
import sh.kettu.kit.model.WorkflowEntry
import sh.kettu.kit.model.WorkflowOrigin

class MarketInstalledModelTest {

    private fun oauthSpec(url: String): McpSpec = McpSpec(
        buildJsonObject {
            put("type", "http")
            put("transport", "streamable-http")
            put("url", url)
            put("oauth", buildJsonObject { put("flow", "device") })
        },
    )

    private fun plainSpec(url: String): McpSpec = McpSpec(
        buildJsonObject {
            put("type", "http")
            put("transport", "streamable-http")
            put("url", url)
        },
    )

    @Test
    fun `Needs attention collects expired MCP sign-in, tool changes, and unapproved workflows only`() {
        val github = MarketServer(
            id = "github",
            name = "github",
            title = "GitHub",
            spec = oauthSpec("https://api.githubcopilot.com/mcp"),
            source = "registry",
            on = true,
        )
        val postgres = MarketServer(
            id = "postgres",
            name = "postgres",
            title = "Postgres",
            spec = plainSpec("https://postgres.example/mcp"),
            source = "registry",
            on = true,
        )
        val rows = buildInstalledAttentionRows(
            locale = "en",
            plugins = emptyList(),
            servers = listOf(github, postgres),
            connections = mapOf("github" to MarketConnection.NeedsReconnect("Session expired")),
            toolChanges = mapOf(
                "postgres" to McpToolChanges(
                    serverId = "postgres",
                    added = listOf("run_query", "explain", "list_tables"),
                ),
            ),
            terminalRows = emptyList(),
            workflows = listOf(
                WorkflowEntry(id = "wf1", name = "Release", approval = WorkflowApproval.PENDING),
                WorkflowEntry(id = "wf2", name = "Fix a bug", approval = WorkflowApproval.OFFICIAL),
            ),
            agentNames = mapOf("claude-code" to "Claude Code"),
        )

        assertEquals(3, rows.size)
        assertTrue(rows[0].action is InstalledAttentionAction.SignInMcp)
        assertTrue(rows[1].action is InstalledAttentionAction.ReviewMcpTools)
        assertTrue(rows[2].action is InstalledAttentionAction.OpenWorkflow)
    }

    @Test
    fun `updates aggregate plugins, git skills, and community workflows`() {
        val plugin = InstalledKettuPlugin(
            id = "linear",
            enabled = true,
            source = PluginSource.Kettu("plglinear1"),
            contents = PluginContents(name = "linear", title = "Linear", version = "1.1.0"),
        )
        val skill = MarketSkill(
            id = "frontend-design",
            name = "Frontend design",
            source = "github",
            origin = "anthropics/skills/frontend-design",
            on = true,
        )
        val wf = WorkflowEntry(
            id = "kettu-wf1",
            name = "Fix a bug",
            origin = WorkflowOrigin.Community(listingId = "wf1", handle = "kettu-labs", slug = "fix-a-bug", version = "1.0.0"),
        )
        val updates = buildInstalledUpdates(
            plugins = listOf(plugin),
            skills = listOf(skill),
            skillUpdates = listOf(SkillUpdateInfo(id = "frontend-design", hasUpdate = true, latest = "abc123456")),
            communityInstalled = CommunityInstalled(
                standings = mapOf(
                    "plglinear1" to CommunityStanding.Listed(current = "1.2.0", versions = listOf("1.1.0", "1.2.0")),
                    "wf1" to CommunityStanding.Listed(current = "1.1.0", versions = listOf("1.0.0", "1.1.0")),
                ),
            ),
            workflows = listOf(wf),
        )

        assertEquals(3, updates.size)
        assertEquals(listOf("Linear", "Frontend design", "Fix a bug"), updates.map { it.name })
    }

    @Test
    fun `external import candidates combine discovered MCP and unmanaged agent skills`() {
        val spec = plainSpec("https://mcp.notion.so")
        val discovery = McpDiscovery(
            servers = listOf(
                McpDiscoveryRow(
                    id = "notion",
                    name = "Notion",
                    spec = spec,
                    sources = listOf(
                        McpDiscoverySource(
                            id = "src-1",
                            name = "Notion",
                            agentId = "claude-code",
                            path = "/tmp/c.json",
                            spec = spec,
                        ),
                    ),
                ),
            ),
        )
        val skillsCatalog = MarketSkills(
            own = listOf(
                AgentOwnSkill(agentId = "claude-code", name = "Spreadsheets", path = "/Users/dev/.claude/skills/spreadsheets"),
                AgentOwnSkill(agentId = "codex", name = "Frontend design", path = "/Users/dev/.codex/skills/frontend-design"),
            ),
        )
        val settings = MarketSettings(
            skills = listOf(
                MarketSkill(id = "frontend-design", name = "Frontend design", source = "catalog", on = true),
            ),
        )
        val candidates = buildExternalImportCandidates(
            discovery = discovery,
            skillsCatalog = skillsCatalog,
            settings = settings,
            agentNames = mapOf("claude-code" to "Claude Code", "codex" to "Codex"),
        )

        assertEquals(2, candidates.size)
        assertTrue(candidates[0] is ExternalImportCandidate.ExternalMcp)
        assertTrue(candidates[1] is ExternalImportCandidate.ExternalSkill)
        assertEquals("Spreadsheets", candidates[1].name)
        assertEquals("~/.claude/skills", candidates[1].sourceSummary)
        assertEquals("Claude Code", formatExternalAgentsSummary(candidates))
    }

    @Test
    fun `agent scope summary formats All and Some cleanly`() {
        val names = mapOf("claude-code" to "Claude Code", "codex" to "Codex", "opencode" to "OpenCode")
        assertEquals("All your agents", formatAgentScopeSummary(MarketAgents.All, names))
        assertEquals("Only Claude Code and Codex", formatAgentScopeSummary(MarketAgents.Some(listOf("claude-code", "codex")), names))
        assertEquals("Only Claude Code, Codex and 1 more", formatAgentScopeSummary(MarketAgents.Some(listOf("claude-code", "codex", "opencode")), names))
    }
}
