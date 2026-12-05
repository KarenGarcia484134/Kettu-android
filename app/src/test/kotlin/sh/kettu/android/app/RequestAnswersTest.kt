package sh.kettu.android.app

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.requests.buildQuestionAnswers
import sh.kettu.kit.model.DeviceAccessEntry
import sh.kettu.kit.model.HostRequestEntry
import sh.kettu.kit.model.PendingElicitation
import sh.kettu.kit.model.PendingPermission
import sh.kettu.kit.model.PendingQuestion
import sh.kettu.kit.model.PermissionKind
import sh.kettu.kit.model.ProjectHooksEntry
import sh.kettu.kit.model.ProjectMcpEntry
import sh.kettu.kit.model.QuestionAnswer
import sh.kettu.kit.model.RoutineChangeEntry
import sh.kettu.kit.model.SettingsChangeEntry
import sh.kettu.kit.model.SurfaceAccessEntry
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.ToolEntry

class RequestAnswersTest {

    private val options = listOf(
        PendingPermission.Option(id = "yes", name = "Allow once", kind = PermissionKind.ALLOW_ONCE),
        PendingPermission.Option(id = "always", name = "Always allow", kind = PermissionKind.ALLOW_ALWAYS),
        PendingPermission.Option(id = "no", name = "Deny", kind = PermissionKind.REJECT_ONCE),
    )
    private val permission = PendingPermission(requestId = "req-1", options = options)
    private val tool = ToolEntry(id = "tool-1", title = "Run tests", permission = permission)
    private val permissionRequest = ThreadRequest.Permission(tool, permission)

    @Test
    fun `allowing a permission needs verification and denying does not`() {
        assertTrue(answerAllows(permissionRequest, "allow_once", emptyMap()))
        assertTrue(answerAllows(permissionRequest, "allow_always", emptyMap()))
        assertFalse(answerAllows(permissionRequest, "reject_once", emptyMap()))
        assertFalse(answerAllows(permissionRequest, "reject_always", emptyMap()))
    }

    @Test
    fun `an option the card names decides, and an unknown one counts as allowing`() {
        assertTrue(answerAllows(permissionRequest, "reject_once", mapOf("optionId" to "always")))
        assertFalse(answerAllows(permissionRequest, "allow_once", mapOf("optionId" to "no")))
        assertTrue(answerAllows(permissionRequest, "reject_once", mapOf("optionId" to "not-listed")))
    }

    @Test
    fun `a decision without a matching option sends nothing and needs no verification`() {
        val denyOnly = PendingPermission(requestId = "req-2", options = options.filter { !it.kind.allows })
        val request = ThreadRequest.Permission(tool.copy(permission = denyOnly), denyOnly)
        assertNull(permissionOptionId(denyOnly.options, "allow_once"))
        assertFalse(answerAllows(request, "allow_once", emptyMap()))
        val none = PendingPermission(requestId = "req-3")
        assertFalse(answerAllows(ThreadRequest.Permission(tool.copy(permission = none), none), "allow_once", emptyMap()))
    }

    @Test
    fun `answering questions never needs verification`() {
        val question = PendingQuestion(header = "Pick", question = "Which one?")
        val request = ThreadRequest.Questions(tool, permission, listOf(question))
        assertFalse(answerAllows(request, "submit", mapOf("answers" to emptyList<Any>())))
    }

    @Test
    fun `submitting an MCP server form needs verification`() {
        val form = PendingElicitation.Form(server = "github", message = "Sign in", fields = emptyList())
        val request = ThreadRequest.Elicitation(tool, permission, form)
        assertTrue(answerAllows(request, "submit", mapOf("values" to emptyMap<String, Any>())))
        assertFalse(answerAllows(request, "reject_once", emptyMap()))
    }

    @Test
    fun `granting access to devices, folders, sites and apps needs verification`() {
        val device = ThreadRequest.DeviceAccess(DeviceAccessEntry(id = "d", deviceId = "pixel", deviceName = "Pixel"))
        assertTrue(answerAllows(device, "session", emptyMap()))
        assertTrue(answerAllows(device, "always", emptyMap()))
        assertFalse(answerAllows(device, "deny", emptyMap()))

        val mcp = ThreadRequest.ProjectMcp(ProjectMcpEntry(id = "m"))
        assertTrue(answerAllows(mcp, "use", emptyMap()))
        assertTrue(answerAllows(mcp, "all", emptyMap()))
        assertFalse(answerAllows(mcp, "skip", emptyMap()))

        val hooks = ThreadRequest.ProjectHooks(ProjectHooksEntry(id = "h"))
        assertTrue(answerAllows(hooks, "use", emptyMap()))
        assertFalse(answerAllows(hooks, "skip", emptyMap()))

        val site = ThreadRequest.HostAccess(HostRequestEntry(id = "s", subject = HostRequestEntry.Subject.Site("https://example.com")))
        assertTrue(answerAllows(site, "project", emptyMap()))
        assertFalse(answerAllows(site, "deny", emptyMap()))

        val app = ThreadRequest.HostAccess(HostRequestEntry(id = "a", subject = HostRequestEntry.Subject.App("Xcode")))
        assertTrue(answerAllows(app, "always", emptyMap()))
        assertFalse(answerAllows(app, "deny", emptyMap()))

        val setup = ThreadRequest.HostAccess(HostRequestEntry(id = "c", subject = HostRequestEntry.Subject.ComputerSetup))
        assertFalse(answerAllows(setup, "decline", emptyMap()))
    }

    @Test
    fun `changing settings and lending a terminal need verification`() {
        val settings = ThreadRequest.SettingsChange(SettingsChangeEntry(id = "x", items = emptyList(), asked = true))
        assertTrue(answerAllows(settings, "change", emptyMap()))
        assertFalse(answerAllows(settings, "keep", emptyMap()))

        val surface = ThreadRequest.SurfaceAccess(
            SurfaceAccessEntry(
                id = "t",
                surface = SurfaceAccessEntry.Surface.TERMINAL,
                targetId = "term-1",
                targetName = "zsh",
            ),
        )
        assertTrue(answerAllows(surface, "allow", emptyMap()))
        assertFalse(answerAllows(surface, "deny", emptyMap()))
    }

    @Test
    fun `choices map to the answers the host takes`() {
        assertEquals(DeviceAccessEntry.Choice.DENY, deviceAccessChoice("anything else"))
        assertEquals(ProjectMcpEntry.Choice.SKIP, projectMcpChoice("anything else"))
        assertEquals(ProjectHooksEntry.Choice.ALL, projectHooksChoice("all"))
        assertEquals(HostRequestEntry.SiteChoice.SESSION, siteChoice("session"))
        assertEquals(HostRequestEntry.AppChoice.DENY, appChoice("anything else"))
        assertEquals(SettingsChangeEntry.Decision.CHANGE, settingsDecision("allow"))
        assertEquals(SurfaceAccessEntry.Choice.DENY, surfaceChoice("anything else"))
        assertEquals(RoutineChangeEntry.Decision.CONFIRM, routineChangeDecision("confirm"))
        assertEquals(RoutineChangeEntry.Decision.CONFIRM, routineChangeDecision("allow"))
        assertEquals(RoutineChangeEntry.Decision.DECLINE, routineChangeDecision("decline"))
        assertEquals(RoutineChangeEntry.Decision.DECLINE, routineChangeDecision("reject_once"))
    }

    @Test
    fun `buildQuestionAnswers omits skipped questions and normalizes option and text answers`() {
        val questions = listOf(
            PendingQuestion(
                header = "Runtime",
                question = "Pick one",
                multiSelect = false,
                options = listOf(PendingQuestion.Choice("Node"), PendingQuestion.Choice("Deno")),
                allowsText = true,
            ),
            PendingQuestion(
                header = "Skip me",
                question = "Optional",
                multiSelect = false,
                options = listOf(PendingQuestion.Choice("Yes")),
            ),
            PendingQuestion(
                header = "Features",
                question = "Pick any",
                multiSelect = true,
                options = listOf(PendingQuestion.Choice("Lint"), PendingQuestion.Choice("Tests")),
                allowsText = true,
            ),
        )

        val answers = buildQuestionAnswers(
            questions = questions,
            selected = mapOf(0 to setOf(1), 2 to setOf(1, 0)),
            texts = mapOf(0 to "   ", 2 to "  coverage  "),
        )

        assertEquals(
            listOf(
                QuestionAnswer(question = 0, choices = listOf(1), text = null),
                QuestionAnswer(question = 2, choices = listOf(0, 1), text = "coverage"),
            ),
            answers,
        )

        // Single-select question with custom text never sends both choices and text.
        val singleCustom = buildQuestionAnswers(
            questions = listOf(questions[0]),
            selected = mapOf(0 to setOf(0)),
            texts = mapOf(0 to "Bun"),
        )
        assertEquals(listOf(QuestionAnswer(question = 0, choices = emptyList(), text = "Bun")), singleCustom)

        // Skipping every question yields an empty list.
        assertEquals(emptyList<QuestionAnswer>(), buildQuestionAnswers(questions, emptyMap(), emptyMap()))
    }

    @Test
    fun `problem report answers never need biometric verification`() {
        val report = ThreadRequest.ProblemReport(
            sh.kettu.kit.model.ProblemReportEntry(
                id = "rpt-1",
                title = "Host crashed",
                details = "Unexpected disconnect",
            ),
        )
        assertFalse(answerAllows(report, "sent", mapOf("reportId" to "KR-123456")))
        assertFalse(answerAllows(report, "saved", emptyMap()))
        assertFalse(answerAllows(report, "skipped", emptyMap()))
    }

    @Test
    fun `confirming a routine change needs biometric verification and declining does not`() {
        val routineChange = ThreadRequest.RoutineChange(
            RoutineChangeEntry(
                id = "rc-1",
                action = RoutineChangeEntry.Action.CREATE,
                routine = RoutineChangeEntry.CardFields(name = "Morning triage"),
            ),
        )
        assertTrue(answerAllows(routineChange, "confirm", emptyMap()))
        assertTrue(answerAllows(routineChange, "allow", emptyMap()))
        assertFalse(answerAllows(routineChange, "decline", emptyMap()))
        assertFalse(answerAllows(routineChange, "reject_once", emptyMap()))
    }
}
