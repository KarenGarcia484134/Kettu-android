package sh.kettu.android.share

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionRef
import sh.kettu.android.app.SharedFile

/** Verifies ShareActivity localization, English singular/plural formatting, and submission validation. */
class ShareScreenTest {

    private fun withLocale(locale: String, block: () -> Unit) {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = locale
            block()
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    private fun sampleFile(name: String) = SharedFile(
        path = "/tmp/shared-in/$name",
        name = name,
        mimeType = "application/octet-stream",
    )

    @Test
    fun `English attachment summary uses singular and plural forms`() = withLocale("en") {
        assertEquals(
            listOf("Reading what you shared…"),
            sharedFileSummaryLines(null),
        )
        assertEquals(
            listOf("1 attachment"),
            sharedFileSummaryLines(SharedCopies(files = listOf(sampleFile("a.txt")))),
        )
        assertEquals(
            listOf("2 attachments"),
            sharedFileSummaryLines(SharedCopies(files = listOf(sampleFile("a.txt"), sampleFile("b.txt")))),
        )
        assertEquals(
            listOf(
                "3 attachments",
                "video.mp4 is larger than 20 MB, so it stays out.",
                "Kettu couldn't read broken.bin, so it stays out.",
            ),
            sharedFileSummaryLines(
                SharedCopies(
                    files = listOf(sampleFile("a.txt"), sampleFile("b.txt"), sampleFile("c.txt")),
                    tooLarge = listOf("video.mp4"),
                    unreadable = listOf("broken.bin"),
                ),
            ),
        )
    }

    @Test
    fun `Simplified Chinese share screen strings and attachment counts are localized`() = withLocale("zh-CN") {
        assertEquals("取消", KettuStrings.t("Cancel"))
        assertEquals("分享到 Kettu", KettuStrings.t("Share to Kettu"))
        assertEquals("最近会话", KettuStrings.t("Recent session"))
        assertEquals("新建会话", KettuStrings.t("New session"))
        assertEquals("加一句话…", KettuStrings.t("Add a note…"))
        assertEquals("加入草稿", KettuStrings.t("Add to draft"))
        assertEquals("未命名会话", KettuStrings.t("Untitled session"))
        assertEquals(
            "当前没有在线的电脑，等有电脑连上后再来。",
            KettuStrings.t("No computers are online right now. Come back when one is connected."),
        )

        assertEquals(
            listOf("正在读取分享的内容…"),
            sharedFileSummaryLines(null),
        )
        assertEquals(
            listOf("1 个附件"),
            sharedFileSummaryLines(SharedCopies(files = listOf(sampleFile("a.txt")))),
        )
        assertEquals(
            listOf(
                "2 个附件",
                "big.zip 超过 20 MB，不会加入。",
                "Kettu 读不了 secret.pdf，不会加入。",
            ),
            sharedFileSummaryLines(
                SharedCopies(
                    files = listOf(sampleFile("a.txt"), sampleFile("b.txt")),
                    tooLarge = listOf("big.zip"),
                    unreadable = listOf("secret.pdf"),
                ),
            ),
        )
    }

    @Test
    fun `canSubmitShare requires finished copy state and a valid destination`() {
        val ready = SharedCopies()
        val session = SessionRef(hostId = "host-1", sessionId = "sess-1")

        assertFalse(canSubmitShare(copies = null, targetMode = 0, selectedSession = session, selectedHostId = "host-1"))
        assertFalse(canSubmitShare(copies = null, targetMode = 1, selectedSession = session, selectedHostId = "host-1"))

        assertFalse(canSubmitShare(copies = ready, targetMode = 0, selectedSession = null, selectedHostId = "host-1"))
        assertTrue(canSubmitShare(copies = ready, targetMode = 0, selectedSession = session, selectedHostId = null))

        assertFalse(canSubmitShare(copies = ready, targetMode = 1, selectedSession = session, selectedHostId = null))
        assertTrue(canSubmitShare(copies = ready, targetMode = 1, selectedSession = null, selectedHostId = "host-1"))
    }
}
