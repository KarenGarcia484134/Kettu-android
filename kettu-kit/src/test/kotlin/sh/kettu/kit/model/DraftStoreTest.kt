package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DraftStoreTest {

    private val screenshot = Attachment(
        id = "att-1",
        type = "image",
        name = "screen.png",
        mimeType = "image/png",
        size = 2048,
        thumb = "data:image/png;base64,AAAA",
    )

    private fun fullDraft(): SessionDraft = SessionDraft(
        text = "Fix the login bug\nand add a test",
        pasted = listOf(PastedText(id = "p1", text = "log line\n".repeat(1_500))),
        annotations = listOf(ReplyAnnotation(id = "a1", quote = "the token expires", note = "Why so soon?")),
        attachments = listOf(screenshot),
        files = listOf("src/login.ts", "content://media/external/images/1"),
        unsent = listOf(
            UnsentMessage(
                id = "m1",
                text = "Deploy it",
                content = listOf(
                    UserContent.Text("Deploy it"),
                    UserContent.Ref(ContentRef.AttachmentRef(screenshot)),
                    UserContent.Ref(ContentRef.Link(uri = "src/deploy.ts", name = "deploy.ts")),
                ),
                createdAt = 1_795_000_000_000L,
                switchAgentId = "codex",
                summarize = false,
                failure = "The session is archived.",
            ),
            UnsentMessage(
                id = "m2",
                text = "And then tell me",
                content = listOf(UserContent.Text("And then tell me")),
                createdAt = 1_795_000_001_000L,
            ),
        ),
        switchAgentId = "gemini",
        summarize = false,
    )

    @Test
    fun `a draft reads back the same after a restart`(@TempDir dir: File) {
        val store = DraftStore(dir, delayMillis = 10L)
        val draft = fullDraft()
        store.save("host-a", "session-1", draft)
        store.flushNow()

        val restarted = DraftStore(dir, delayMillis = 10L)
        assertEquals(draft, restarted.read("host-a", "session-1"))
        assertNull(restarted.read("host-a", "session-2"))
        assertNull(restarted.read("host-b", "session-1"))
    }

    @Test
    fun `a draft not written yet reads back from memory`(@TempDir dir: File) {
        val store = DraftStore(dir, delayMillis = 60_000L)
        val draft = SessionDraft(text = "half a thought")
        store.save("host-a", "session-1", draft)

        assertEquals(draft, store.read("host-a", "session-1"))
        assertTrue(dir.walkTopDown().none { it.isFile })
    }

    @Test
    fun `an emptied draft removes its file`(@TempDir dir: File) {
        val store = DraftStore(dir, delayMillis = 10L)
        store.save("host-a", "session-1", SessionDraft(text = "sent soon"))
        store.flushNow()
        assertTrue(dir.walkTopDown().any { it.isFile && it.extension == "json" })

        store.save("host-a", "session-1", SessionDraft())
        assertNull(store.read("host-a", "session-1"))
        store.flushNow()
        assertTrue(dir.walkTopDown().none { it.isFile })
        assertNull(DraftStore(dir).read("host-a", "session-1"))
    }

    @Test
    fun `removing a host removes only its drafts`(@TempDir dir: File) {
        val store = DraftStore(dir, delayMillis = 10L)
        store.save("host-a", "session-1", SessionDraft(text = "a, written"))
        store.flushNow()
        store.save("host-a", "session-2", SessionDraft(text = "a, pending"))
        store.save("host-b", "session-1", SessionDraft(text = "b"))
        store.flushNow()
        store.save("host-a", "session-3", SessionDraft(text = "a, not written yet"))

        store.remove("host-a")
        store.flushNow()

        assertNull(store.read("host-a", "session-1"))
        assertNull(store.read("host-a", "session-2"))
        assertNull(store.read("host-a", "session-3"))
        assertFalse(File(dir, DeviceCache.hashId("host-a")).exists())
        assertEquals(SessionDraft(text = "b"), DraftStore(dir).read("host-b", "session-1"))
    }

    @Test
    fun `reads drafts stored in version 1`(@TempDir dir: File) {
        val stored = """
            {"version":1,"draft":{
              "text":"Fix the login bug",
              "pasted":[{"id":"p1","text":"long paste"}],
              "annotations":[{"id":"a1","quote":"the token expires","note":"Why so soon?"}],
              "attachments":[{"id":"att-1","type":"image","name":"screen.png","mimeType":"image/png","size":2048}],
              "files":["src/login.ts"],
              "unsent":[{"id":"m1","text":"Deploy it",
                "content":[{"type":"text","text":"Deploy it"},
                  {"type":"ref","ref":{"kind":"attachment","attachment":{"id":"att-1","type":"image","name":"screen.png"}}},
                  {"type":"ref","ref":{"kind":"link","uri":"src/deploy.ts","name":"deploy.ts"}}],
                "createdAt":1795000000000,"switchAgentId":"codex","summarize":false,"failure":"Not taken"},
                {"id":"m2","text":"Held","content":[{"type":"text","text":"Held"}],"createdAt":1795000001000}]
            }}
        """.trimIndent()
        val file = File(File(dir, DeviceCache.hashId("host-a")), "${DeviceCache.hashId("session-1")}.json")
        file.parentFile.mkdirs()
        file.writeText(stored)

        val expected = SessionDraft(
            text = "Fix the login bug",
            pasted = listOf(PastedText(id = "p1", text = "long paste")),
            annotations = listOf(ReplyAnnotation(id = "a1", quote = "the token expires", note = "Why so soon?")),
            attachments = listOf(
                Attachment(id = "att-1", type = "image", name = "screen.png", mimeType = "image/png", size = 2048),
            ),
            files = listOf("src/login.ts"),
            unsent = listOf(
                UnsentMessage(
                    id = "m1",
                    text = "Deploy it",
                    content = listOf(
                        UserContent.Text("Deploy it"),
                        UserContent.Ref(ContentRef.AttachmentRef(Attachment(id = "att-1", type = "image", name = "screen.png"))),
                        UserContent.Ref(ContentRef.Link(uri = "src/deploy.ts", name = "deploy.ts")),
                    ),
                    createdAt = 1_795_000_000_000L,
                    switchAgentId = "codex",
                    summarize = false,
                    failure = "Not taken",
                ),
                UnsentMessage(
                    id = "m2",
                    text = "Held",
                    content = listOf(UserContent.Text("Held")),
                    createdAt = 1_795_000_001_000L,
                ),
            ),
        )
        assertEquals(expected, DraftStore(dir).read("host-a", "session-1"))
    }

    @Test
    fun `a file it cannot read is no draft`(@TempDir dir: File) {
        val folder = File(dir, DeviceCache.hashId("host-a")).apply { mkdirs() }
        File(folder, "${DeviceCache.hashId("broken")}.json").writeText("{\"version\":1,\"draft\":")
        File(folder, "${DeviceCache.hashId("newer")}.json").writeText("{\"version\":2,\"draft\":{\"text\":\"from later\"}}")

        val store = DraftStore(dir)
        assertNull(store.read("host-a", "broken"))
        assertNull(store.read("host-a", "newer"))
    }

    @Test
    fun `warmUpAsync preloads drafts into memory so subsequent reads need no disk I_O`(@TempDir dir: File) {
        val writer = DraftStore(dir, delayMillis = 10L)
        val draftA = SessionDraft(text = "cached draft A")
        val draftB = SessionDraft(text = "cached draft B")
        writer.save("host-a", "s-1", draftA)
        writer.save("host-b", "s-2", draftB)
        writer.flushNow()

        val reader = DraftStore(dir, delayMillis = 10L)
        reader.warmUpAsync().get()

        // 删除底层磁盘目录以验证后续 read 完全走内存缓存而非回落读盘
        dir.listFiles()?.forEach { it.deleteRecursively() }

        assertEquals(draftA, reader.read("host-a", "s-1"))
        assertEquals(draftB, reader.read("host-b", "s-2"))
        assertNull(reader.read("host-a", "missing-session"))
    }

    @Test
    fun `save and remove keep memory cache coherent after warmUpAsync`(@TempDir dir: File) {
        val seed = DraftStore(dir, delayMillis = 10L)
        seed.save("host-a", "s-1", SessionDraft(text = "initial"))
        seed.save("host-b", "s-1", SessionDraft(text = "keep-b"))
        seed.flushNow()

        val store = DraftStore(dir, delayMillis = 60_000L)
        store.warmUpAsync().get()
        assertEquals(SessionDraft(text = "initial"), store.read("host-a", "s-1"))

        // 更新已有草稿与清空草稿均须立即反映到内存缓存
        val updated = SessionDraft(text = "updated in memory")
        store.save("host-a", "s-1", updated)
        assertEquals(updated, store.read("host-a", "s-1"))

        store.save("host-a", "s-1", SessionDraft())
        assertNull(store.read("host-a", "s-1"))

        // 移除整台主机后，仅清理该主机缓存而保留其他主机缓存
        store.save("host-a", "s-2", SessionDraft(text = "to be removed"))
        store.remove("host-a")
        assertNull(store.read("host-a", "s-2"))
        assertEquals(SessionDraft(text = "keep-b"), store.read("host-b", "s-1"))
    }
}
