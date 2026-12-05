package sh.kettu.android.ui.routines

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.PermissionScope
import sh.kettu.kit.model.Routine
import sh.kettu.kit.model.RoutineChangeEntry
import sh.kettu.kit.model.Schedule

class RoutineChangeCardsTest {

    private lateinit var prevLocale: String

    @BeforeEach
    fun setUp() {
        prevLocale = KettuStrings.currentLocale
        KettuStrings.currentLocale = "en"
    }

    @AfterEach
    fun tearDown() {
        KettuStrings.currentLocale = prevLocale
    }

    private fun baseFields(): RoutineChangeEntry.CardFields = RoutineChangeEntry.CardFields(
        name = "Morning triage",
        prompt = "Review issues.",
        schedule = Schedule.Weekly(days = listOf(1, 2, 3, 4, 5), time = "09:00"),
        projectPath = "/Users/me/repo",
        agentId = "claude-code",
        model = "Claude Sonnet 4.6",
        effort = "Medium",
        scope = PermissionScope(PermissionScope.Level.READ, web = true),
        permissionMode = null,
        allowSubsessions = null,
        timeLimitMinutes = 60,
        enabled = true,
    )

    @Test
    fun `create card omits default permissionMode and allowSubsessions when unset`() {
        val entry = RoutineChangeEntry(
            id = "e:1",
            action = RoutineChangeEntry.Action.CREATE,
            routine = baseFields(),
        )

        val rows = buildRoutineChangeRows(
            entry = entry,
            resolveProjectName = { "repo" },
            resolveAgentName = { "Claude Code" },
            isChinese = false,
        )

        assertEquals(
            listOf(
                RoutineChangeField.NAME,
                RoutineChangeField.SCHEDULE,
                RoutineChangeField.PROJECT,
                RoutineChangeField.AGENT,
                RoutineChangeField.SCOPE,
                RoutineChangeField.TIME_LIMIT,
            ),
            rows.map { it.field },
        )
        assertEquals("Morning triage", rows[0].to)
        assertNull(rows[0].from)
        assertEquals("Claude Code · Claude Sonnet 4.6 · Medium", rows[3].to)
        assertEquals("Read only · uses the web", rows[4].to)
        assertEquals("1 hour", rows[5].to)
        assertTrue(shouldShowRoutinePrompt(entry))
        assertNull(routineChangeFooterNote(entry))
    }

    @Test
    fun `update card keeps Name and only changed fields and flags full-access as danger`() {
        val before = baseFields()
        val after = before.copy(
            enabled = false,
            permissionMode = RoutineChangeEntry.PermissionMode.FullAccess,
            allowSubsessions = true,
            timeLimitMinutes = 120,
            prompt = "Review issues and PRs.",
        )
        val entry = RoutineChangeEntry(
            id = "e:2",
            action = RoutineChangeEntry.Action.UPDATE,
            routineId = "r-1",
            routine = after,
            before = before,
        )

        val rows = buildRoutineChangeRows(
            entry = entry,
            resolveProjectName = { "repo" },
            resolveAgentName = { "Claude Code" },
            isChinese = false,
        )

        assertEquals(
            listOf(
                RoutineChangeField.NAME,
                RoutineChangeField.ENABLED,
                RoutineChangeField.PERMISSION_MODE,
                RoutineChangeField.ALLOW_SUBSESSIONS,
                RoutineChangeField.TIME_LIMIT,
            ),
            rows.map { it.field },
        )
        // Name stays without a diff arrow because it did not change.
        assertNull(rows[0].from)
        assertEquals("Morning triage", rows[0].to)

        // Changed fields carry prior and next formatted values.
        assertEquals("On", rows[1].from)
        assertEquals("Off", rows[1].to)
        assertEquals("Follow scope above", rows[2].from)
        assertEquals("Full access", rows[2].to)
        assertTrue(rows[2].danger)
        assertEquals("Not allowed", rows[3].from)
        assertEquals("Allowed", rows[3].to)
        assertEquals("1 hour", rows[4].from)
        assertEquals("2 hours", rows[4].to)
        assertTrue(shouldShowRoutinePrompt(entry))
    }

    @Test
    fun `delete and run cards produce expected rows and footer notes`() {
        val deleteWithSessions = RoutineChangeEntry(
            id = "e:3",
            action = RoutineChangeEntry.Action.DELETE,
            routineId = "r-1",
            routine = baseFields(),
            sessions = 4,
        )
        assertEquals(
            "Its 4 run sessions are deleted with it.",
            routineChangeFooterNote(deleteWithSessions),
        )
        assertFalse(shouldShowRoutinePrompt(deleteWithSessions))

        val deleteWithoutSessions = deleteWithSessions.copy(sessions = 0)
        assertEquals("It has no run sessions.", routineChangeFooterNote(deleteWithoutSessions))

        val runEntry = RoutineChangeEntry(
            id = "e:4",
            action = RoutineChangeEntry.Action.RUN,
            routineId = "r-1",
            routine = baseFields().copy(
                permissionMode = RoutineChangeEntry.PermissionMode.AcceptEdits,
                allowSubsessions = true,
            ),
        )
        val runRows = buildRoutineChangeRows(
            entry = runEntry,
            resolveProjectName = { "repo" },
            resolveAgentName = { "Claude Code" },
            isChinese = false,
        )
        assertEquals(
            listOf(
                RoutineChangeField.NAME,
                RoutineChangeField.SCOPE,
                RoutineChangeField.PERMISSION_MODE,
                RoutineChangeField.ALLOW_SUBSESSIONS,
            ),
            runRows.map { it.field },
        )
        assertEquals(
            "It takes one of the ${Routine.WORKING_RUNS} slots for runs that work at once.",
            routineChangeFooterNote(runEntry),
        )
    }

    @Test
    fun `settled phrases open links and Chinese translations align with desktop and iOS`() {
        val createdDone = RoutineChangeEntry(
            id = "e:5",
            action = RoutineChangeEntry.Action.CREATE,
            routine = baseFields(),
            outcome = RoutineChangeEntry.Outcome.Done("r-new"),
        )
        assertEquals("Created the routine Morning triage", routineChangeSettledPhrase(createdDone))
        assertEquals("r-new", routineChangeOpenId(createdDone))

        val deletedDone = RoutineChangeEntry(
            id = "e:6",
            action = RoutineChangeEntry.Action.DELETE,
            routineId = "r-old",
            routine = baseFields(),
            outcome = RoutineChangeEntry.Outcome.Done("r-old"),
        )
        assertEquals("Deleted the routine Morning triage", routineChangeSettledPhrase(deletedDone))
        assertNull(routineChangeOpenId(deletedDone))

        val expiredRun = RoutineChangeEntry(
            id = "e:7",
            action = RoutineChangeEntry.Action.RUN,
            routineId = "r-1",
            routine = baseFields(),
            outcome = RoutineChangeEntry.Outcome.Expired,
        )
        assertEquals("Didn’t run the routine Morning triage", routineChangeSettledPhrase(expiredRun))
        assertEquals("no answer in time", routineChangeOutcomeNote(expiredRun.outcome))
        assertNull(routineChangeOpenId(expiredRun))

        val failedUpdate = RoutineChangeEntry(
            id = "e:8",
            action = RoutineChangeEntry.Action.UPDATE,
            routineId = "r-1",
            routine = baseFields(),
            outcome = RoutineChangeEntry.Outcome.Failed("Already running"),
        )
        assertEquals("Already running", routineChangeOutcomeNote(failedUpdate.outcome))

        KettuStrings.currentLocale = "zh-CN"
        assertEquals("新建定时任务", routineChangeActionTitle(RoutineChangeEntry.Action.CREATE))
        assertEquals("修改定时任务", routineChangeActionTitle(RoutineChangeEntry.Action.UPDATE))
        assertEquals("删除定时任务", routineChangeActionTitle(RoutineChangeEntry.Action.DELETE))
        assertEquals("立即运行定时任务", routineChangeActionTitle(RoutineChangeEntry.Action.RUN))
        assertEquals(
            "Claude Code 想在 MacBook 上新建一个定时任务",
            routineChangeWhoLine(RoutineChangeEntry.Action.CREATE, "Claude Code", "MacBook"),
        )
        assertEquals("已新建定时任务 Morning triage", routineChangeSettledPhrase(createdDone))
        assertEquals("没有运行定时任务 Morning triage", routineChangeSettledPhrase(expiredRun))
        assertEquals("遵循上方权限范围", formatRoutinePermissionMode(null))
        assertEquals("完全访问", formatRoutinePermissionMode(RoutineChangeEntry.PermissionMode.FullAccess))
        assertEquals("会占用同时运行的 2 个名额中的一个。", routineChangeFooterNote(expiredRun))
    }
}
