package sh.kettu.android.ui.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.Attachment
import sh.kettu.kit.model.ContentRef
import sh.kettu.kit.model.FromDevice
import sh.kettu.kit.model.FromSession
import sh.kettu.kit.model.QueuedComments
import sh.kettu.kit.model.QueuedPrompt
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.model.preview

/**
 * Unit tests for collapsed/expanded message queue snippet formatting and bilingual labels.
 */
class ComposerQueuePanelTest {

    @Test
    fun `formats snippets for text, named attachments, anonymous images, reports, and empty fallbacks`() {
        val textPrompt = QueuedPrompt(
            id = "q-text",
            content = listOf(UserContent.Text("Fix the retry\nbackoff window")),
        )
        val singleAttachment = QueuedPrompt(
            id = "q-single-att",
            content = listOf(
                UserContent.Ref(
                    ContentRef.AttachmentRef(Attachment(id = "a1", type = "image", name = "screen.png")),
                ),
            ),
        )
        val multiAttachments = QueuedPrompt(
            id = "q-multi-att",
            content = listOf(
                UserContent.Ref(
                    ContentRef.AttachmentRef(Attachment(id = "a1", type = "image", name = "screen.png")),
                ),
                UserContent.Ref(ContentRef.Link(uri = "README.md", name = "README.md")),
            ),
        )
        val imageOnly = QueuedPrompt(
            id = "q-img",
            content = listOf(UserContent.Ref(ContentRef.Image(mimeType = "image/png"))),
        )
        val reportOnly = QueuedPrompt(
            id = "q-report",
            from = FromSession(
                sessionId = "s-child",
                title = "Build audit",
                ended = FromSession.Ended(agent = "codex"),
            ),
        )
        val emptyPrompt = QueuedPrompt(id = "q-empty")

        withLocale("en") {
            assertEquals("Fix the retry backoff window", formatQueuedPromptSnippet(textPrompt.preview()))
            assertEquals("screen.png", formatQueuedPromptSnippet(singleAttachment.preview()))
            assertEquals("screen.png · 2 attachments", formatQueuedPromptSnippet(multiAttachments.preview()))
            assertEquals("1 attachment", formatQueuedPromptSnippet(imageOnly.preview()))
            assertEquals("From Build audit", formatQueuedPromptSnippet(reportOnly.preview()))
            assertEquals("Queued message", formatQueuedPromptSnippet(emptyPrompt.preview()))
        }

        withLocale("zh-CN") {
            assertEquals("screen.png · 2 个附件", formatQueuedPromptSnippet(multiAttachments.preview()))
            assertEquals("1 个附件", formatQueuedPromptSnippet(imageOnly.preview()))
            assertEquals("来自 Build audit", formatQueuedPromptSnippet(reportOnly.preview()))
            assertEquals("排队中的消息", formatQueuedPromptSnippet(emptyPrompt.preview()))
            assertEquals("队列已暂停 · 3", KettuStrings.tf("Queue paused · %lld", 3))
            assertEquals("展开队列", KettuStrings.t("Expand queue"))
            assertEquals("收起队列", KettuStrings.t("Collapse queue"))
        }
    }

    @Test
    fun `formats expanded row metadata with attachments, comments, and origin attribution`() {
        val withTextAndAttachment = QueuedPrompt(
            id = "q-1",
            content = listOf(
                UserContent.Text("Inspect logs"),
                UserContent.Ref(ContentRef.Image(mimeType = "image/png")),
            ),
            comments = QueuedComments(count = 2, text = "Inspect logs"),
            device = FromDevice(id = "d-2", name = "MacBook Pro"),
        )
        val fromOwnDevice = QueuedPrompt(
            id = "q-2",
            content = listOf(UserContent.Text("Plain follow-up")),
            device = FromDevice(id = "d-1", name = "Pixel 9"),
        )
        val fromKettu = QueuedPrompt(
            id = "q-3",
            content = listOf(UserContent.Text("Continue workflow")),
            kettu = true,
        )

        withLocale("en") {
            assertEquals(
                "1 attachment · 2 comments · From MacBook Pro",
                formatQueuedPromptMeta(
                    prompt = withTextAndAttachment,
                    preview = withTextAndAttachment.preview(),
                    ownDeviceName = "Pixel 9",
                ),
            )
            assertNull(
                formatQueuedPromptMeta(
                    prompt = fromOwnDevice,
                    preview = fromOwnDevice.preview(),
                    ownDeviceName = "Pixel 9",
                ),
            )
            assertEquals(
                "From Kettu",
                formatQueuedPromptMeta(
                    prompt = fromKettu,
                    preview = fromKettu.preview(),
                    ownDeviceName = "Pixel 9",
                ),
            )
        }

        withLocale("zh-CN") {
            assertEquals(
                "1 个附件 · 2 条批注 · 来自 MacBook Pro",
                formatQueuedPromptMeta(
                    prompt = withTextAndAttachment,
                    preview = withTextAndAttachment.preview(),
                    ownDeviceName = "Pixel 9",
                ),
            )
            assertEquals(
                "来自 Kettu",
                formatQueuedPromptMeta(
                    prompt = fromKettu,
                    preview = fromKettu.preview(),
                    ownDeviceName = "Pixel 9",
                ),
            )
        }
    }

    private fun <T> withLocale(locale: String, block: () -> T): T {
        val previous = KettuStrings.currentLocale
        KettuStrings.currentLocale = locale
        return try {
            block()
        } finally {
            KettuStrings.currentLocale = previous
        }
    }
}
