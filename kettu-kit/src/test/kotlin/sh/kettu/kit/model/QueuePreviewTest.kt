package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit tests for queued message preview extraction, attachment fallbacks, collapsed summary
 * semantics, draft restoration, and keyboard-responsive height capping.
 */
class QueuePreviewTest {

    @Test
    fun `normalizes multiline text into a single-line snippet`() {
        val prompt = QueuedPrompt(
            id = "q-1",
            content = listOf(UserContent.Text("  First line\n\tSecond   line  \r\nThird  ")),
        )
        val preview = prompt.preview()
        assertEquals("First line Second line Third", preview.primaryText)
        assertNull(preview.firstAttachmentName)
        assertEquals(0, preview.attachmentCount)
        assertFalse(preview.isEmpty)
    }

    @Test
    fun `prefers review comment summary text when present`() {
        val prompt = QueuedPrompt(
            id = "q-comments",
            content = listOf(UserContent.Text("Quoted passage payload")),
            comments = QueuedComments(count = 2, text = "Tighten the retry logic\nand add tests"),
        )
        val preview = prompt.preview()
        assertEquals("Tighten the retry logic and add tests", preview.primaryText)
        assertEquals(2, preview.commentCount)
    }

    @Test
    fun `provides attachment and reference fallbacks when inline text is absent`() {
        val attachment = Attachment(
            id = "att-1",
            type = "image",
            name = "architecture.png",
            mimeType = "image/png",
        )
        val namedAttachmentPrompt = QueuedPrompt(
            id = "q-att",
            content = listOf(
                UserContent.Ref(ContentRef.AttachmentRef(attachment)),
                UserContent.Ref(ContentRef.Link(uri = "src/Main.kt", name = "Main.kt")),
            ),
        )
        val namedPreview = namedAttachmentPrompt.preview()
        assertNull(namedPreview.primaryText)
        assertEquals("architecture.png", namedPreview.firstAttachmentName)
        assertEquals(2, namedPreview.attachmentCount)
        assertFalse(namedPreview.isEmpty)

        val anonymousImagePrompt = QueuedPrompt(
            id = "q-img",
            content = listOf(UserContent.Ref(ContentRef.Image(mimeType = "image/png"))),
        )
        val imagePreview = anonymousImagePrompt.preview()
        assertNull(imagePreview.primaryText)
        assertNull(imagePreview.firstAttachmentName)
        assertEquals(1, imagePreview.attachmentCount)
        assertFalse(imagePreview.isEmpty)

        val linkOnlyPrompt = QueuedPrompt(
            id = "q-link",
            content = listOf(UserContent.Ref(ContentRef.Link(uri = "docs/spec.md", name = ""))),
        )
        assertEquals("docs/spec.md", linkOnlyPrompt.preview().firstAttachmentName)

        val reportPrompt = QueuedPrompt(
            id = "q-report",
            content = emptyList(),
            from = FromSession(
                sessionId = "child-1",
                title = "Audit build cache",
                ended = FromSession.Ended(agent = "claude-code"),
            ),
        )
        val reportPreview = reportPrompt.preview()
        assertEquals("Audit build cache", reportPreview.reportTitle)
        assertFalse(reportPreview.isEmpty)

        val emptyPrompt = QueuedPrompt(id = "q-empty", content = emptyList())
        assertTrue(emptyPrompt.preview().isEmpty)
    }

    @Test
    fun `summarizeCollapsedQueue is read-only and preserves order and paused state`() {
        assertNull(summarizeCollapsedQueue(emptyList(), paused = false))

        val prompts = listOf(
            QueuedPrompt(id = "q-1", content = listOf(UserContent.Text("First queued item"))),
            QueuedPrompt(id = "q-2", content = listOf(UserContent.Text("Second queued item"))),
            QueuedPrompt(id = "q-3", content = listOf(UserContent.Text("Third queued item"))),
        )
        val originalOrder = prompts.map { it.id }

        val summary = summarizeCollapsedQueue(prompts, paused = true)
        assertNotNull(summary)
        assertEquals(3, summary!!.count)
        assertTrue(summary.paused)
        assertTrue(summary.hasMoreItems)
        assertEquals("First queued item", summary.firstItem.primaryText)

        // Presentation state defaults to collapsed and toggling never alters queue data.
        val initial = QueuePresentationState()
        assertFalse(initial.expanded)
        val expanded = initial.toggle()
        assertTrue(expanded.expanded)
        val collapsed = expanded.collapse()
        assertFalse(collapsed.expanded)
        assertEquals(originalOrder, prompts.map { it.id })

        // Emptying the queue resets an expanded panel back to collapsed.
        assertFalse(expanded.onQueueSizeChanged(0).expanded)
        assertTrue(expanded.onQueueSizeChanged(2).expanded)
    }

    @Test
    fun `canSendNow and extractDraftPayload support row-level send and edit`() {
        val attachment = Attachment(id = "a-1", type = "file", name = "notes.md")
        val prompt = QueuedPrompt(
            id = "q-edit",
            content = listOf(
                UserContent.Text("Please review this file"),
                UserContent.Ref(ContentRef.AttachmentRef(attachment)),
                UserContent.Ref(ContentRef.Link(uri = "app/build.gradle.kts", name = "build.gradle.kts")),
            ),
        )
        assertTrue(prompt.canSendNow())
        assertFalse(QueuedPrompt(id = "q-empty", content = emptyList()).canSendNow())

        val payload = prompt.extractDraftPayload()
        assertEquals("Please review this file", payload.text)
        assertEquals(listOf(attachment), payload.attachments)
        assertEquals(listOf("app/build.gradle.kts"), payload.links)
    }

    @Test
    fun `computeExpandedQueueMaxHeightDp caps height tighter when keyboard is open`() {
        val closedPhone = computeExpandedQueueMaxHeightDp(screenHeightDp = 840f, imeVisible = false)
        val openPhone = computeExpandedQueueMaxHeightDp(screenHeightDp = 840f, imeVisible = true)
        assertTrue(openPhone < closedPhone)
        assertTrue(openPhone in 96f..144f)
        assertTrue(closedPhone in 140f..240f)

        // Handles compact and invalid screen heights safely.
        assertEquals(96f, computeExpandedQueueMaxHeightDp(screenHeightDp = 320f, imeVisible = true))
        assertEquals(140f, computeExpandedQueueMaxHeightDp(screenHeightDp = 320f, imeVisible = false))
        assertTrue(computeExpandedQueueMaxHeightDp(screenHeightDp = Float.NaN, imeVisible = true) in 96f..144f)
    }
}
