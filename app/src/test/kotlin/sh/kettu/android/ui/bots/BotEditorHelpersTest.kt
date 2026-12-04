package sh.kettu.android.ui.bots

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.BotAuthorizedHost
import sh.kettu.kit.model.BotAuthorizedProject
import sh.kettu.kit.model.BotAvatar
import sh.kettu.kit.model.BotAvatarPalette
import sh.kettu.kit.model.BotAvatarPreset
import sh.kettu.kit.model.BotHostProject
import sh.kettu.kit.model.BotHostProjectMode
import sh.kettu.kit.model.BotHostTarget
import sh.kettu.kit.model.BotLimits
import sh.kettu.kit.model.BotTargetRef
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.PermissionScope
import sh.kettu.kit.model.Project

/**
 * Verifies Bot editor handle validation, slugification, managed project sections,
 * and draft/changes payload construction across newer and legacy host schemas.
 */
class BotEditorHelpersTest {

    @Test
    fun `slugifies and sanitizes Bot handles matching host grammar`() {
        assertEquals("release-coordinator", slugifyBotHandle("Release Coordinator"))
        assertEquals("ci-on-call", slugifyBotHandle("  CI On-Call!!  "))
        assertEquals("bot", slugifyBotHandle("\u4e2d\u6587"))
        assertEquals("dev_2", slugifyBotHandle("__dev_2--"))
        assertEquals(32, slugifyBotHandle("a".repeat(50)).length)

        assertEquals("my_bot-1", sanitizeBotHandleInput("@My_Bot-1! "))
        assertEquals(32, sanitizeBotHandleInput("x".repeat(40)).length)

        assertTrue(isValidBotHandle("dev"))
        assertTrue(isValidBotHandle("9bot_1-a"))
        assertFalse(isValidBotHandle(""))
        assertFalse(isValidBotHandle("-leading-dash"))
        assertFalse(isValidBotHandle("_leading_underscore"))

        assertEquals("dev-manager", resolveSubmittedBotHandle("Dev Manager", ""))
        assertEquals("custom", resolveSubmittedBotHandle("Dev Manager", "@Custom"))
    }

    @Test
    fun `compacts home directory paths and pairs every origami preset with its curated palette`() {
        assertEquals("~/Dev/Kettu", compactBotProjectPath("/Users/alex/Dev/Kettu"))
        assertEquals("~/srv/app", compactBotProjectPath("/home/ubuntu/srv/app"))
        assertEquals("/opt/repo", compactBotProjectPath("/opt/repo"))

        assertEquals(BotAvatarPalette.FOX, defaultPaletteForPreset(BotAvatarPreset.Architect))
        assertEquals(BotAvatarPalette.INDIGO, defaultPaletteForPreset(BotAvatarPreset.Owl))
        assertEquals(BotAvatarPalette.AMBER, defaultPaletteForPreset(BotAvatarPreset.Sentinel))
        assertEquals(BotAvatarPalette.SAGE, defaultPaletteForPreset(BotAvatarPreset.Scribe))
        assertEquals(BotAvatarPalette.ROSE, defaultPaletteForPreset(BotAvatarPreset.Courier))
        assertEquals(BotAvatarPalette.CYAN, defaultPaletteForPreset(BotAvatarPreset.Compass))
        assertEquals(BotAvatarPalette.SLATE, defaultPaletteForPreset(BotAvatarPreset.Anvil))
        assertEquals(BotAvatarPalette.PLUM, defaultPaletteForPreset(BotAvatarPreset.Spark))
    }

    @Test
    fun `builds deduplicated project sections and preserves custom selected targets`() {
        val sections = buildBotProjectSections(
            homeHostId = "host-home",
            homeHostName = "MacBook Pro",
            homeHostOnline = true,
            homeHostProjects = listOf(
                Project(path = "/Users/dev/Kettu", name = "Kettu"),
                Project(path = "/Users/dev/Gone", name = "Gone", missing = true),
            ),
            discoveredTargets = listOf(
                BotHostTarget(
                    hostId = null,
                    name = "MacBook Pro",
                    online = true,
                    isSelf = true,
                    projects = emptyList(),
                ),
            ),
            peerHosts = listOf(
                PeerHostProjects(
                    hostId = "host-linux",
                    name = "Linux Box",
                    online = true,
                    projects = listOf(Project(path = "/srv/relay", name = "relay")),
                ),
            ),
            initialTargets = listOf(
                BotTargetRef(hostId = null, projectPath = "/Users/dev/CustomRepo", projectName = "CustomRepo"),
            ),
        )

        assertEquals(2, sections.size)
        assertTrue(sections[0].isSelf)
        assertEquals(listOf("/Users/dev/Kettu", "/Users/dev/CustomRepo"), sections[0].projects.map { it.path })
        assertEquals("host-linux", sections[1].hostId)
        assertEquals(listOf("/srv/relay"), sections[1].projects.map { it.path })
    }

    @Test
    fun `buildBotDraft emits both authorizedHosts and targets for selected projects`() {
        val sections = listOf(
            BotProjectSection(
                id = "__self__",
                hostId = null,
                name = "MacBook Pro",
                online = true,
                isSelf = true,
                projects = listOf(
                    BotHostProject("/Users/dev/Kettu", "Kettu"),
                    BotHostProject("/Users/dev/Android", "Android"),
                ),
            ),
        )
        val picked = listOf(BotTargetRef(hostId = null, projectPath = "/Users/dev/Android", projectName = "Android"))

        val draft = buildBotDraft(
            name = "  Android Helper  ",
            handleInput = "",
            description = "  Coordinates Android builds  ",
            avatar = BotAvatar.Preset(BotAvatarPreset.Owl, BotAvatarPalette.INDIGO),
            agentId = "codex",
            model = "gpt-5.4",
            anyProject = false,
            projectsCustomized = true,
            selectedTargets = picked,
            sections = sections,
            homeHostId = "host-home",
            homeHostName = "MacBook Pro",
            scope = PermissionScope(PermissionScope.Level.EDIT, web = false),
            limits = BotLimits.STANDARD,
            roleMarkdown = "# Helper",
        )

        assertEquals("Android Helper", draft.name)
        assertEquals("android-helper", draft.handle)
        assertEquals("Coordinates Android builds", draft.description)
        assertEquals("codex", draft.agentId)
        assertEquals("gpt-5.4", draft.model)
        assertEquals(picked, draft.targets)
        assertEquals(1, draft.authorizedHosts?.size)
        assertEquals(BotHostProjectMode.SELECTED_PROJECTS, draft.authorizedHosts?.single()?.projectMode)
        assertEquals(
            listOf(BotAuthorizedProject("/Users/dev/Android", "Android")),
            draft.authorizedHosts?.single()?.projects,
        )
    }

    @Test
    fun `buildBotChanges preserves custom image avatars and desktop grants when untouched`() {
        val existingModern = BotView(
            id = "bot-1",
            name = "Original",
            handle = "orig",
            description = "Desc",
            avatar = BotAvatar.Image(file = "custom.webp"),
            agentId = "claude-code",
            model = "claude-sonnet-4-6",
            authorizedHosts = listOf(
                BotAuthorizedHost(
                    hostId = null,
                    hostName = "MacBook Pro",
                    projectMode = BotHostProjectMode.ALL_PROJECTS,
                    projects = emptyList(),
                ),
            ),
            scope = PermissionScope(PermissionScope.Level.COMMANDS, web = true),
            limits = BotLimits.STANDARD,
            roleMarkdown = "# Role",
        )

        // Renaming and clearing model without touching avatar, projects, scope, or ROLE.md.
        val renameChanges = buildBotChanges(
            existing = existingModern,
            name = "Renamed Bot",
            handleInput = "orig",
            description = "Desc",
            selectedAvatar = BotAvatar.Preset(BotAvatarPreset.Architect, BotAvatarPalette.FOX),
            avatarEdited = false,
            agentId = "claude-code",
            model = null,
            projectsModified = false,
            anyProject = true,
            selectedTargets = emptyList(),
            sections = emptyList(),
            homeHostId = "host-home",
            homeHostName = "MacBook Pro",
            scope = PermissionScope(PermissionScope.Level.COMMANDS, web = true),
            limits = BotLimits.STANDARD,
            roleMarkdown = "# Role",
        )

        assertEquals("Renamed Bot", renameChanges.name)
        assertNull(renameChanges.avatar)
        assertNull(renameChanges.agentId)
        assertNull(renameChanges.model)
        assertTrue(renameChanges.clearModel)
        assertNull(renameChanges.authorizedHosts)
        assertNull(renameChanges.targets)
        assertNull(renameChanges.scope)
        assertNull(renameChanges.roleMarkdown)

        // Updating managed projects on a modern host sends authorizedHosts (not targets).
        val sections = listOf(
            BotProjectSection(
                id = "__self__",
                hostId = null,
                name = "MacBook Pro",
                online = true,
                isSelf = true,
                projects = listOf(BotHostProject("/Users/dev/Kettu", "Kettu")),
            ),
        )
        val modernScopeEdit = buildBotChanges(
            existing = existingModern,
            name = "Original",
            handleInput = "orig",
            description = "Desc",
            selectedAvatar = BotAvatar.Preset(BotAvatarPreset.Owl, BotAvatarPalette.INDIGO),
            avatarEdited = true,
            agentId = "codex",
            model = "gpt-5.4",
            projectsModified = true,
            anyProject = false,
            selectedTargets = listOf(BotTargetRef(hostId = null, projectPath = "/Users/dev/Kettu", projectName = "Kettu")),
            sections = sections,
            homeHostId = "host-home",
            homeHostName = "MacBook Pro",
            scope = PermissionScope(PermissionScope.Level.READ, web = false),
            limits = BotLimits.STANDARD,
            roleMarkdown = "# Updated Role",
        )
        assertEquals(BotAvatar.Preset(BotAvatarPreset.Owl, BotAvatarPalette.INDIGO), modernScopeEdit.avatar)
        assertEquals("codex", modernScopeEdit.agentId)
        assertEquals("gpt-5.4", modernScopeEdit.model)
        assertFalse(modernScopeEdit.clearModel)
        assertEquals(1, modernScopeEdit.authorizedHosts?.size)
        assertNull(modernScopeEdit.targets)
        assertEquals(PermissionScope(PermissionScope.Level.READ, web = false), modernScopeEdit.scope)
        assertEquals("# Updated Role", modernScopeEdit.roleMarkdown)

        // Updating managed projects on a legacy host (authorizedHosts == null) sends targets (not authorizedHosts).
        val legacyBot = existingModern.copy(authorizedHosts = null)
        val legacyScopeEdit = buildBotChanges(
            existing = legacyBot,
            name = "Original",
            handleInput = "orig",
            description = "Desc",
            selectedAvatar = BotAvatar.Preset(BotAvatarPreset.Architect, BotAvatarPalette.FOX),
            avatarEdited = false,
            agentId = "claude-code",
            model = "claude-sonnet-4-6",
            projectsModified = true,
            anyProject = false,
            selectedTargets = listOf(BotTargetRef(hostId = null, projectPath = "/Users/dev/Kettu", projectName = "Kettu")),
            sections = sections,
            homeHostId = "host-home",
            homeHostName = "MacBook Pro",
            scope = PermissionScope(PermissionScope.Level.COMMANDS, web = true),
            limits = BotLimits.STANDARD,
            roleMarkdown = "# Role",
        )
        assertNull(legacyScopeEdit.authorizedHosts)
        assertEquals(1, legacyScopeEdit.targets?.size)
        assertEquals("/Users/dev/Kettu", legacyScopeEdit.targets?.single()?.projectPath)
    }
}
