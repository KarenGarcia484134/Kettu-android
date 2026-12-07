package sh.kettu.kit.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.botTargets
import sh.kettu.kit.client.dispatchBot
import sh.kettu.kit.core.bool
import sh.kettu.kit.core.str

/**
 * Verifies Bot target authorization filtering across local, remote, Windows, and offline hosts,
 * permission cap summaries, session detach policy, and `bots.dispatch` RPC contract.
 */
class BotDispatchHelpersTest {

    @Test
    fun `filters authorized targets across local and paired remote hosts`() {
        val localHost = BotHostTarget(
            hostId = null,
            name = "MacBook Pro",
            platform = "darwin",
            online = true,
            isSelf = true,
            projects = listOf(
                BotHostProject("/Users/dev/kettu", "kettu"),
                BotHostProject("/Users/dev/ios", "ios"),
            ),
        )
        val linuxHost = BotHostTarget(
            hostId = "host-linux",
            name = "Build Linux",
            platform = "linux",
            online = true,
            isSelf = false,
            projects = listOf(
                BotHostProject("/srv/relay", "relay"),
                BotHostProject("/srv/cloud", "cloud"),
            ),
        )
        val winHost = BotHostTarget(
            hostId = "host-win",
            name = "Win Box",
            platform = "win32",
            online = true,
            isSelf = false,
            projects = listOf(
                BotHostProject("""C:\Code\Kettu""", "Kettu"),
                BotHostProject("""C:\Code\Other""", "Other"),
            ),
        )
        val allTargets = listOf(winHost, linuxHost, localHost)

        val bot = BotView(
            id = "bot-1",
            name = "Dev Manager",
            handle = "dev",
            authorizedHosts = listOf(
                BotAuthorizedHost(hostId = null, projectMode = BotHostProjectMode.ALL_PROJECTS),
                BotAuthorizedHost(
                    hostId = "host-win",
                    projectMode = BotHostProjectMode.SELECTED_PROJECTS,
                    projects = listOf(BotAuthorizedProject(path = "c:/code/kettu/", name = "Kettu")),
                ),
            ),
        )

        val authorized = BotTargetAuthorization.authorizedTargets(bot, allTargets, homeHostId = "home-mac")
        assertEquals(listOf("MacBook Pro", "Win Box"), authorized.map { it.name })
        assertTrue(authorized[0].isSelf)
        assertEquals(listOf("kettu", "ios"), authorized[0].projects.map { it.name })
        assertEquals(listOf("Kettu"), authorized[1].projects.map { it.name })

        val unassigned = BotTargetAuthorization.unassignedRemoteHosts(bot, allTargets, homeHostId = "home-mac")
        assertEquals(listOf("host-linux"), unassigned.map { it.hostId })

        val options = BotTargetAuthorization.dispatchOptions(bot, allTargets, homeHostId = "home-mac")
        assertEquals(3, options.size)
        assertNull(options[0].hostId)
        assertEquals("host-win", options[2].hostId)
        assertEquals("""C:\Code\Kettu""", options[2].projectPath)
    }

    @Test
    fun `preserves explicit projects for offline remote hosts`() {
        val localHost = BotHostTarget(
            hostId = null,
            name = "MacBook Pro",
            platform = "darwin",
            online = true,
            isSelf = true,
            projects = listOf(BotHostProject("/Users/dev/kettu", "kettu")),
        )
        val offlineRemote = BotHostTarget(
            hostId = "host-linux",
            name = "Linux DevBox",
            platform = "linux",
            online = false,
            isSelf = false,
            projects = emptyList(),
        )
        val bot = BotView(
            id = "bot-1",
            name = "Ops Bot",
            handle = "ops",
            authorizedHosts = listOf(
                BotAuthorizedHost(
                    hostId = "host-linux",
                    hostName = "Linux DevBox",
                    projectMode = BotHostProjectMode.SELECTED_PROJECTS,
                    projects = listOf(BotAuthorizedProject("/srv/relay-node", name = null)),
                ),
            ),
        )

        val authorized = BotTargetAuthorization.authorizedTargets(
            bot,
            listOf(localHost, offlineRemote),
            homeHostId = "home-mac",
        )
        assertEquals(1, authorized.size)
        assertEquals("host-linux", authorized[0].hostId)
        assertFalse(authorized[0].online)
        assertEquals(listOf(BotHostProject("/srv/relay-node", "relay-node")), authorized[0].projects)
    }

    @Test
    fun `respects empty allowlist and legacy target modes`() {
        val localHost = BotHostTarget(
            hostId = null,
            name = "Mac",
            platform = "darwin",
            online = true,
            isSelf = true,
            projects = listOf(BotHostProject("/repo/a", "a")),
        )
        val remoteHost = BotHostTarget(
            hostId = "remote-1",
            name = "Server",
            platform = "linux",
            online = true,
            isSelf = false,
            projects = listOf(BotHostProject("/srv/b", "b")),
        )
        val allTargets = listOf(localHost, remoteHost)

        val emptyAuthorizedBot = BotView(id = "b1", name = "Empty", handle = "empty", authorizedHosts = emptyList())
        assertTrue(BotTargetAuthorization.authorizedTargets(emptyAuthorizedBot, allTargets).isEmpty())
        assertEquals(1, BotTargetAuthorization.unassignedRemoteHosts(emptyAuthorizedBot, allTargets).size)

        val legacyLocal = BotView(id = "b2", name = "Local", handle = "local", targetMode = BotTargetMode.Local)
        assertEquals(listOf("Mac"), BotTargetAuthorization.authorizedTargets(legacyLocal, allTargets).map { it.name })

        val legacySelectedEmpty = BotView(id = "b3", name = "Sel", handle = "sel", targetMode = BotTargetMode.Selected)
        assertTrue(BotTargetAuthorization.authorizedTargets(legacySelectedEmpty, allTargets).isEmpty())

        val legacyAny = BotView(id = "b4", name = "Any", handle = "any")
        assertEquals(2, BotTargetAuthorization.authorizedTargets(legacyAny, allTargets).size)

        val legacyHomeRef = BotView(
            id = "b5",
            name = "HomeRef",
            handle = "homeref",
            targetMode = BotTargetMode.Selected,
            targets = listOf(BotTargetRef(hostId = "home-id", projectPath = "/repo/a/", projectName = "a")),
        )
        val homeOnly = BotTargetAuthorization.authorizedTargets(legacyHomeRef, allTargets, homeHostId = "home-id")
        assertEquals(1, homeOnly.size)
        assertTrue(homeOnly[0].isSelf)
        assertEquals(listOf("/repo/a"), homeOnly[0].projects.map { it.path })
    }

    @Test
    fun `normalizes POSIX and Windows paths and derives task titles`() {
        assertEquals("/Users/dev/kettu", BotTargetAuthorization.normalizeProjectPath("/Users/dev/ios/../kettu/", "darwin"))
        assertEquals("""c:\users\dev\repo""", BotTargetAuthorization.normalizeProjectPath("""\\?\C:\Users\Dev\Repo\""", "win32"))
        assertEquals("relay", BotTargetAuthorization.projectBasename("/srv/dev/relay/", "linux"))
        assertEquals("Kettu", BotTargetAuthorization.projectBasename("""C:\Dev\Kettu\""", "win32"))

        assertEquals("Fix CI", BotTargetAuthorization.derivedTaskTitle("  Fix CI  ", "Long prompt"))
        assertEquals("Run unit tests now", BotTargetAuthorization.derivedTaskTitle("   ", "\n  Run unit tests   now \nsecond line"))
        val derived = BotTargetAuthorization.derivedTaskTitle("", "a".repeat(120), maxDerivedChars = 40)
        assertTrue(derived.length <= 40)
        assertTrue(derived.endsWith("..."))
    }

    @Test
    fun `summarizes permission cap and dispatch blockers`() {
        val readBot = BotView(
            id = "b-read",
            name = "Reviewer",
            handle = "reviewer",
            scope = PermissionScope(PermissionScope.Level.READ, web = false),
            limits = BotLimits(maxConcurrent = 2, maxDaily = 10, timeLimitMinutes = 30, maxUnattendedRounds = 5),
            paused = false,
            activeCount = 1,
            todayCount = 3,
        )
        val readCap = BotPermissionCapInfo(readBot)
        assertFalse(readCap.canEditFiles)
        assertFalse(readCap.canRunCommands)
        assertFalse(readCap.webAllowed)
        assertTrue(readCap.requiresApprovalOutsideCap)
        assertEquals(7, readCap.remainingDailyDispatches)
        assertFalse(readCap.isDailyLimitReached)
        assertTrue(readCap.canDispatch)
        assertNull(readCap.dispatchBlocker)
        assertEquals("Read only", readCap.canonicalLevelTitle)

        val editCap = BotPermissionCapInfo(
            scope = PermissionScope(PermissionScope.Level.EDIT, web = true),
            limits = BotLimits(maxConcurrent = 3, maxDaily = 5, timeLimitMinutes = 45, maxUnattendedRounds = 8),
            todayCount = 5,
            activeCount = 0,
            paused = false,
        )
        assertTrue(editCap.canEditFiles)
        assertFalse(editCap.canRunCommands)
        assertTrue(editCap.webAllowed)
        assertTrue(editCap.isDailyLimitReached)
        assertEquals(0, editCap.remainingDailyDispatches)
        assertFalse(editCap.canDispatch)
        assertEquals(BotPermissionCapInfo.DispatchBlocker.DailyLimitReached(5), editCap.dispatchBlocker)
        assertEquals("Edit project files", editCap.canonicalLevelTitle)

        val pausedCmdCap = BotPermissionCapInfo(
            scope = PermissionScope(PermissionScope.Level.COMMANDS, web = true),
            limits = BotLimits(maxConcurrent = 4, maxDaily = 5, timeLimitMinutes = 60, maxUnattendedRounds = 10),
            todayCount = 5,
            paused = true,
        )
        assertTrue(pausedCmdCap.canEditFiles)
        assertTrue(pausedCmdCap.canRunCommands)
        assertEquals(BotPermissionCapInfo.DispatchBlocker.Paused, pausedCmdCap.dispatchBlocker)
        assertEquals("Edit & run commands", pausedCmdCap.canonicalLevelTitle)
        assertEquals("Edit & cmds", pausedCmdCap.canonicalCompactLabel)

        // 默认无限制：即使今日已派发很多次也不会阻塞，剩余次数返回 null
        val unlimitedCap = BotPermissionCapInfo(
            scope = PermissionScope(PermissionScope.Level.COMMANDS, web = true),
            limits = BotLimits.STANDARD,
            todayCount = 999,
            activeCount = 12,
            paused = false,
        )
        assertNull(unlimitedCap.maxConcurrent)
        assertNull(unlimitedCap.maxDaily)
        assertNull(unlimitedCap.timeLimitMinutes)
        assertNull(unlimitedCap.remainingDailyDispatches)
        assertFalse(unlimitedCap.isDailyLimitReached)
        assertTrue(unlimitedCap.canDispatch)
        assertNull(unlimitedCap.dispatchBlocker)

        // 无限制但已暂停时仍由暂停态阻止派发
        val unlimitedPausedCap = BotPermissionCapInfo(
            scope = PermissionScope(PermissionScope.Level.COMMANDS, web = true),
            limits = BotLimits.STANDARD,
            todayCount = 999,
            paused = true,
        )
        assertNull(unlimitedPausedCap.remainingDailyDispatches)
        assertFalse(unlimitedPausedCap.isDailyLimitReached)
        assertEquals(BotPermissionCapInfo.DispatchBlocker.Paused, unlimitedPausedCap.dispatchBlocker)
        assertFalse(unlimitedPausedCap.canDispatch)
    }

    @Test
    fun `evaluates detach-to-regular-session eligibility`() {
        val homeId = "home-mac"
        val botWorkSummary = SessionSummary(
            id = "sess-1",
            agentId = "claude-code",
            projectPath = "/repo",
            title = "Work",
            status = SessionStatus.READY,
            origin = SessionOrigin.BOT_WORK,
            createdAt = 1.0,
            updatedAt = 2.0,
        )
        val userSummary = botWorkSummary.copy(origin = SessionOrigin.USER)

        assertTrue(BotSessionDetachPolicy.isEligible("sess-1", null, homeId, botWorkSummary))
        assertTrue(BotSessionDetachPolicy.isEligible("sess-1", homeId, homeId, botWorkSummary))
        assertFalse(BotSessionDetachPolicy.isEligible("sess-1", "host-linux", homeId, botWorkSummary))
        assertFalse(BotSessionDetachPolicy.isEligible(null, null, homeId))
        assertFalse(BotSessionDetachPolicy.isEligible("   ", null, homeId))
        assertFalse(BotSessionDetachPolicy.isEligible("sess-1", null, homeId, userSummary))
        assertFalse(BotSessionDetachPolicy.isEligible("sess-1", null, homeId, requestArchivedAt = 1700000100.0))
        assertTrue(BotSessionDetachPolicy.isEligible("sess-1", null, homeId, requestArchivedAt = null))

        val entry = BotDispatchEntry(
            id = "e-1",
            requestId = "req-1",
            botId = "bot-1",
            title = "Fix tests",
            targetHostId = null,
            sessionId = null,
            status = BotRequestStatus.Queued,
        )
        val runningLive = BotRequest(
            id = "req-1",
            botId = "bot-1",
            title = "Fix tests",
            targetHostId = null,
            sessionId = "sess-1",
            status = BotRequestStatus.Running,
        )
        assertTrue(BotSessionDetachPolicy.isEligible(entry, runningLive, homeId, botWorkSummary))
        assertFalse(BotSessionDetachPolicy.isEligible(entry, runningLive.copy(archivedAt = 999.0), homeId))
    }

    @Test
    fun `encodes bots dispatch RPC with explicit nulls and optional fields`() = runTest {
        val localResp = BotRequest(
            id = "req-local-1",
            botId = "bot-auth",
            title = "Local task",
            projectPath = "/Users/dev/kettu",
            projectName = "kettu",
            sessionId = "sess-local-1",
            status = BotRequestStatus.Running,
        )
        val remoteResp = BotRequest(
            id = "req-remote-1",
            botId = "bot-auth",
            title = "Build relay",
            targetHostId = "host-linux",
            projectPath = "/srv/app",
            projectName = "app",
            agentId = "codex",
            worktree = true,
            status = BotRequestStatus.WaitingHost,
        )

        val channel = FixtureChannel()
            .handle("bots.dispatch") { params ->
                if (params["targetHostId"] is JsonNull) {
                    assertEquals("bot-auth", params.str("botId"))
                    assertEquals("/Users/dev/kettu", params.str("projectPath"))
                    assertNull(params["agentId"])
                    assertNull(params["model"])
                    ModelJson.parseToJsonElement(ModelJson.encodeToString(localResp))
                } else {
                    assertEquals("host-linux", params.str("targetHostId"))
                    assertEquals("codex", params.str("agentId"))
                    assertEquals(JsonNull, params["model"])
                    assertEquals(true, params.bool("worktree"))
                    ModelJson.parseToJsonElement(ModelJson.encodeToString(remoteResp))
                }
            }
            .respondJson("bots.listTargets", """{"targets":[]}""")

        val client = HostClient(channel)
        val local = client.dispatchBot(
            BotDispatchParams(
                botId = "bot-auth",
                targetHostId = null,
                projectPath = "/Users/dev/kettu",
                title = "Local task",
                prompt = "Check build",
            ),
        )
        assertEquals(BotRequestStatus.Running, local.status)
        assertEquals("sess-local-1", local.sessionId)

        val remote = client.dispatchBot(
            BotDispatchParams(
                botId = "bot-auth",
                targetHostId = "host-linux",
                projectPath = "/srv/app",
                title = "Build relay",
                prompt = "Run tests",
                agentId = "codex",
                clearModel = true,
                worktree = true,
            ),
        )
        assertEquals(BotRequestStatus.WaitingHost, remote.status)
        assertTrue(client.botTargets("bot-auth").isEmpty())
    }
}
