package sh.kettu.kit.model

import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PromptSuggestionTest {

    @Test
    fun `previewText collapses newlines and runs of whitespace`() {
        assertEquals("Run the full test suite", PromptSuggestion.previewText("  Run  the\nfull\t\ttest suite  "))
        assertNull(PromptSuggestion.previewText("   \n\t  "))
        assertNull(PromptSuggestion.previewText(null))
    }

    @Test
    fun `acceptedText trims outer whitespace while preserving inner newlines`() {
        assertEquals("Line one\nLine two", PromptSuggestion.acceptedText("\n  Line one\nLine two  \n"))
        assertNull(PromptSuggestion.acceptedText("   "))
    }

    @Test
    fun `canDisplay requires empty idle unobstructed composer`() {
        val base = PromptSuggestion.VisibilityInput(
            suggestion = "Run the tests",
            draftText = "",
            hasAttachments = false,
            isRunning = false,
            isDisabled = false,
            hasPendingRequests = false,
            isHeldOut = false,
            isSwitchingAgent = false,
        )
        assertTrue(PromptSuggestion.canDisplay(base))
        assertFalse(PromptSuggestion.canDisplay(base.copy(suggestion = "   ")))
        assertFalse(PromptSuggestion.canDisplay(base.copy(draftText = "a")))
        assertFalse(PromptSuggestion.canDisplay(base.copy(hasAttachments = true)))
        assertFalse(PromptSuggestion.canDisplay(base.copy(isRunning = true)))
        assertFalse(PromptSuggestion.canDisplay(base.copy(isDisabled = true)))
        assertFalse(PromptSuggestion.canDisplay(base.copy(hasPendingRequests = true)))
        assertFalse(PromptSuggestion.canDisplay(base.copy(isHeldOut = true)))
        assertFalse(PromptSuggestion.canDisplay(base.copy(isSwitchingAgent = true)))
        assertFalse(PromptSuggestion.canDisplay(base.copy(isRewound = true)))
        assertFalse(PromptSuggestion.canDisplay(base.copy(isInFlightSend = true)))
        assertFalse(PromptSuggestion.canDisplay(base.copy(isComposingMarkedText = true)))
    }

    @Test
    fun `PromptSuggestionState hides during send hold and restores on failure`() {
        val state = PromptSuggestionState()
        state.observe("Run tests", isRunning = false)
        assertEquals("Run tests", state.activeRawSuggestion())

        val token = state.beginSend()
        assertTrue(state.isHoldingForSend)
        assertNull(state.activeRawSuggestion())

        state.endSend(token, succeeded = false)
        assertFalse(state.isHoldingForSend)
        assertEquals("Run tests", state.activeRawSuggestion())
    }

    @Test
    fun `PromptSuggestionState stays hidden after successful send until a new suggestion arrives`() {
        val state = PromptSuggestionState()
        state.observe("Run tests", isRunning = false)
        val token = state.beginSend()
        state.endSend(token, succeeded = true)
        assertNull(state.activeRawSuggestion())

        // Same stale suggestion remains hidden.
        state.observe("Run tests", isRunning = false)
        assertNull(state.activeRawSuggestion())

        // New suggestion supersedes previous dismissal.
        state.observe("Open a PR", isRunning = false)
        assertEquals("Open a PR", state.activeRawSuggestion())
    }

    @Test
    fun `dismiss hides current suggestion until superseded or new turn runs`() {
        val state = PromptSuggestionState()
        state.observe("Deploy staging", isRunning = false)
        state.dismiss()
        assertNull(state.activeRawSuggestion())

        // Running clears dismissal so when the next turn ends with same/new suggestion it can show.
        state.observe(null, isRunning = true)
        state.observe("Deploy staging", isRunning = false)
        assertEquals("Deploy staging", state.activeRawSuggestion())
    }

    @Test
    fun `SessionView suggestion and HostSettings General promptSuggestions round-trip JSON`() {
        val view = SessionView(
            id = "s1",
            agentId = "claude-code",
            projectPath = "/tmp/p",
            status = SessionStatus.READY,
            suggestion = "Check lint warnings",
            waitingBackground = false,
        )
        val encoded = ModelJson.encodeToString(view)
        val decoded = ModelJson.decodeFromString<SessionView>(encoded)
        assertEquals("Check lint warnings", decoded.suggestion)
        assertEquals(false, decoded.waitingBackground)

        val general = ModelJson.decodeFromString<HostSettings.General>(
            """{"sessionTitles":true,"promptSuggestions":false}""",
        )
        assertEquals(false, general.promptSuggestions)

        val patch = HostSettingsPatch().promptSuggestions(true)
        assertNotNull(patch.json["general"])
        assertEquals("""{"general":{"promptSuggestions":true}}""", patch.json.toString())
    }
}
