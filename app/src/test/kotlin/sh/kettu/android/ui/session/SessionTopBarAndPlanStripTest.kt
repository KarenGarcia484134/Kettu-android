package sh.kettu.android.ui.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.kit.model.PlanEntry
import sh.kettu.kit.model.PlanItem
import sh.kettu.kit.model.ProjectIcon
import sh.kettu.kit.model.PullRequestRef
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary

class SessionTopBarAndPlanStripTest {

    private fun summary(
        id: String,
        permissionCount: Int = 0,
        archivedAt: Double? = null,
    ) = SessionSummary(
        id = id,
        agentId = "claude-code",
        projectPath = "/work/app",
        status = SessionStatus.READY,
        permissionCount = permissionCount,
        archivedAt = archivedAt,
    )

    @Test
    fun `computeWaitingElsewhereCount sums across all paired hosts excluding current and archived sessions`() {
        val hostA = HostUiState(
            id = "host-a",
            name = "MacBook",
            sessions = listOf(
                summary("s-cur", permissionCount = 2),
                summary("s-other-a", permissionCount = 3),
                summary("s-arch-a", permissionCount = 5, archivedAt = 1000.0),
            ),
        )
        val hostB = HostUiState(
            id = "host-b",
            name = "Linux Box",
            sessions = listOf(
                summary("s-cur", permissionCount = 1), // Same sessionId on another host must STILL count!
                summary("s-other-b", permissionCount = 4),
            ),
        )
        val count = computeWaitingElsewhereCount(
            allHostStates = listOf(hostA, hostB),
            currentHostId = "host-a",
            currentSessionId = "s-cur",
        )
        assertEquals(8, count)
    }

    @Test
    fun `resolveSessionTitleSubtitle enforces exact 4-tier fallback chain`() {
        val savedLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "en"
            val pr = PullRequestRef(number = 142, state = "open", url = "https://github.com/KettuAI/android/pull/142")

            // Tier 1: Connecting / Reconnecting / Back online beats all other metadata
            val connecting = resolveSessionTitleSubtitle(
                linkVisual = HostLinkVisual.Connecting,
                justReconnected = false,
                isSubagent = true,
                parentId = "parent-1",
                parentTitle = "Parent Session",
                branch = "feat/foo",
                pr = pr,
                projectIcon = ProjectIcon.Emoji("🚀"),
                projectName = "android",
                hostName = "Mac",
                openOn = 2,
            )
            assertTrue(connecting is SessionTitleSubtitle.LinkNotice)
            assertEquals("Connecting…", (connecting as SessionTitleSubtitle.LinkNotice).label)

            val backOnline = resolveSessionTitleSubtitle(
                linkVisual = HostLinkVisual.Online,
                justReconnected = true,
                isSubagent = false,
                parentId = null,
                parentTitle = null,
                branch = "feat/foo",
                pr = pr,
                projectIcon = null,
                projectName = "android",
                hostName = "Mac",
                openOn = 1,
            )
            assertTrue(backOnline is SessionTitleSubtitle.LinkNotice)
            assertEquals("Back online", (backOnline as SessionTitleSubtitle.LinkNotice).label)

            // Tier 2: Sub-agent / Sub-session beats Git branch and Project
            val subagent = resolveSessionTitleSubtitle(
                linkVisual = HostLinkVisual.Online,
                justReconnected = false,
                isSubagent = true,
                parentId = "parent-1",
                parentTitle = "Build parity",
                branch = "feat/foo",
                pr = pr,
                projectIcon = null,
                projectName = "android",
                hostName = "Mac",
                openOn = 1,
            )
            assertTrue(subagent is SessionTitleSubtitle.SubSession)
            assertEquals("Sub-agent of Build parity", (subagent as SessionTitleSubtitle.SubSession).label)

            // Tier 3: Git branch + PR beats Project
            val git = resolveSessionTitleSubtitle(
                linkVisual = HostLinkVisual.Online,
                justReconnected = false,
                isSubagent = false,
                parentId = null,
                parentTitle = null,
                branch = "feat/parity",
                pr = pr,
                projectIcon = null,
                projectName = "android",
                hostName = "Mac",
                openOn = 3,
            )
            assertTrue(git is SessionTitleSubtitle.GitContext)
            val gitSub = git as SessionTitleSubtitle.GitContext
            assertEquals("feat/parity", gitSub.branch)
            assertEquals(142, gitSub.pr?.number)
            assertEquals(3, gitSub.openOn)

            // Tier 4: Project icon + project name + host name + viewers fallback
            val projectFallback = resolveSessionTitleSubtitle(
                linkVisual = HostLinkVisual.Online,
                justReconnected = false,
                isSubagent = false,
                parentId = null,
                parentTitle = null,
                branch = null,
                pr = null,
                projectIcon = ProjectIcon.Emoji("🦊"),
                projectName = "KettuAI",
                hostName = "Mac Studio",
                openOn = 2,
                isRepository = true,
                isScratch = false,
            )
            assertTrue(projectFallback is SessionTitleSubtitle.ProjectAndHost)
            val proj = projectFallback as SessionTitleSubtitle.ProjectAndHost
            assertEquals("KettuAI", proj.projectName)
            assertEquals("Mac Studio", proj.hostName)
            assertEquals(2, proj.openOn)
            assertTrue(proj.isRepository)
            assertFalse(proj.isScratch)

            val scratchFallback = resolveSessionTitleSubtitle(
                linkVisual = HostLinkVisual.Online,
                justReconnected = false,
                isSubagent = false,
                parentId = null,
                parentTitle = null,
                branch = null,
                pr = null,
                projectIcon = null,
                projectName = "No project",
                hostName = "Mac Studio",
                openOn = 1,
                isRepository = false,
                isScratch = true,
            )
            assertTrue(scratchFallback is SessionTitleSubtitle.ProjectAndHost)
            val scratch = scratchFallback as SessionTitleSubtitle.ProjectAndHost
            assertFalse(scratch.isRepository)
            assertTrue(scratch.isScratch)
        } finally {
            KettuStrings.currentLocale = savedLocale
        }
    }

    @Test
    fun `summarizePlanStrip and ComposeSessionDisclosures isolate state cleanly`() {
        val plan = PlanEntry(
            id = "p1",
            items = listOf(
                PlanItem(content = "Port protocol types", status = PlanItem.Status.COMPLETED),
                PlanItem(content = "Build floating PlanStrip", status = PlanItem.Status.IN_PROGRESS),
                PlanItem(content = "Verify Gradle tests", status = PlanItem.Status.PENDING),
            ),
        )
        val sum = summarizePlanStrip(plan)
        assertEquals(1, sum.completed)
        assertEquals(3, sum.total)
        assertEquals(1, sum.activeIndex)
        assertEquals("2/3", sum.countLabel)
        assertEquals("Build floating PlanStrip", sum.headline)
        assertFalse(sum.allDone)

        val disclosures = ComposeSessionDisclosures()
        assertFalse(disclosures.isEntryExpanded("t1"))
        assertTrue(disclosures.toggleEntry("t1"))
        assertTrue(disclosures.isEntryExpanded("t1"))
        assertFalse(disclosures.isEntryExpanded("t2"))
        assertTrue(disclosures.toggleWorkGroup("wg1"))
        assertTrue(disclosures.toggleChangesShowAll("c1"))
        assertTrue(disclosures.toggleChangesFile("c1:Foo.kt"))
        disclosures.clear()
        assertFalse(disclosures.isEntryExpanded("t1"))
        assertFalse(disclosures.isWorkGroupExpanded("wg1"))
        assertFalse(disclosures.isChangesShowAll("c1"))
        assertFalse(disclosures.isChangesFileExpanded("c1:Foo.kt"))
    }
}
