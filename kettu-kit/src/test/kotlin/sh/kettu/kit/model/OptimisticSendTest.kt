package sh.kettu.kit.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

/**
 * 验证乐观发送气泡纯匹配逻辑与状态追踪器（1:1 对齐桌面端 threads.ts）：
 * - 正常 `entry.add` 回声原位无感替换（含主机补齐附件 blob/metadata 与斜杠命令展开）；
 * - 快照（`sessions.snapshot` / `sessions.open`）回声替换；
 * - 连发两条消息逐条结算不重复；
 * - 跨设备或不同文本消息绝不误删；
 * - 失败撤回与离线缓存过滤 `optimistic:` 临时条目。
 */
class OptimisticSendTest {

    private fun obj(raw: String): JsonObject = KettuJson.parseToJsonElement(raw).jsonObject

    private fun sampleSessionJson(): JsonObject = obj(
        """
        {
          "id": "s-opt",
          "agentId": "claude-code",
          "projectPath": "/work/app",
          "status": "ready",
          "config": [],
          "commands": [],
          "createdAt": 1000,
          "updatedAt": 1000,
          "origin": "user",
          "queue": [],
          "queuePaused": false
        }
        """.trimIndent(),
    )

    private fun userEntryJson(
        id: String,
        content: List<UserContent>,
        at: Double = 5000.0,
        device: FromDevice? = null,
        steered: Boolean? = null,
    ): JsonObject = buildJsonObject {
        put("kind", "user")
        put("id", id)
        put("content", ModelJson.encodeToJsonElement(content))
        put("at", at)
        if (device != null) put("device", ModelJson.encodeToJsonElement(device))
        if (steered != null) put("steered", steered)
    }

    private fun initialThread(vararg entries: JsonObject): ThreadState = ThreadState.fromSnapshot(
        SessionSnapshot(
            session = sampleSessionJson(),
            entries = entries.toList(),
            seq = 1,
        ),
    )

    @Test
    fun `内容指纹兼容主机补齐的附件 metadata、图片 blob 以及斜杠命令展开`() {
        val localAttachment = Attachment(
            id = "att-1",
            type = "image",
            name = "shot.png",
            uri = null,
            mimeType = "image/png",
            size = null,
            sent = null,
            thumb = "data:image/webp;base64,AAA",
            blob = null,
        )
        val hostSettledAttachment = localAttachment.copy(
            size = 42_000,
            sent = "image",
            blob = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
        )
        val optimistic = listOf(
            UserContent.Text("/compact 请精简"),
            UserContent.Ref(ContentRef.AttachmentRef(localAttachment)),
            UserContent.Ref(ContentRef.Image(mimeType = "image/png", data = "base64raw")),
        )
        val echoed = listOf(
            UserContent.Command(
                text = "/compact 请精简",
                command = CommandRun(name = "compact", origin = CommandOrigin.User, sent = "/compact 请精简"),
            ),
            UserContent.Ref(ContentRef.AttachmentRef(hostSettledAttachment)),
            UserContent.Ref(
                ContentRef.Image(
                    mimeType = "image/png",
                    blob = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210",
                ),
            ),
        )

        assertTrue(matchesOptimisticContent(optimistic, echoed))
        assertFalse(
            matchesOptimisticContent(
                optimistic,
                listOf(UserContent.Text("/compact 请精简")),
            ),
        )
    }

    @Test
    fun `正常 entry_add 回声原位无感替换并清除乐观记录，不产生重复气泡`() {
        val thread = initialThread(
            userEntryJson("u0", listOf(UserContent.Text("历史消息")), at = 1000.0),
        )
        val tracker = OptimisticSendTracker()
        val content = listOf(UserContent.Text("帮我修这个 bug"))
        val opt = tracker.beginSend(content, thread, sentAtMs = 5000L)

        assertTrue(opt.id.startsWith(OPTIMISTIC_ENTRY_PREFIX))
        assertEquals(listOf("u0", opt.id), thread.order)

        // 离线缓存轻快照不得包含乐观临时条目
        assertEquals(1, thread.cacheSnapshot(100).entriesNewestFirst.size)

        val batch = PatchBatch(
            sessionId = "s-opt",
            seq = 2,
            patches = listOf(
                Patch.EntryAdd(
                    userEntryJson(
                        id = "u1",
                        content = content,
                        at = 5010.0,
                        device = FromDevice(id = "phone-1", name = "Pixel 9"),
                    ),
                ),
            ),
        )
        thread.apply(listOf(batch))
        tracker.onPatchesApplied(thread, listOf(batch), ownDeviceId = "phone-1")

        assertFalse(tracker.hasPending)
        assertEquals(listOf("u0", "u1"), thread.order)
    }

    @Test
    fun `快照回声替换与未落库乐观消息保留在末尾`() {
        val thread = initialThread(
            userEntryJson("u0", listOf(UserContent.Text("早先消息")), at = 1000.0),
        )
        val tracker = OptimisticSendTracker()
        val content1 = listOf(UserContent.Text("第一条"))
        val content2 = listOf(UserContent.Text("第二条"))
        tracker.beginSend(content1, thread, sentAtMs = 5000L)
        val opt2 = tracker.beginSend(content2, thread, sentAtMs = 5010L)

        // 快照包含 u0 和第一条的真实条目 u1，但尚未包含第二条
        val reloaded = ThreadState.fromSnapshot(
            SessionSnapshot(
                session = sampleSessionJson(),
                entries = listOf(
                    userEntryJson("u0", listOf(UserContent.Text("早先消息")), at = 1000.0),
                    userEntryJson("u1", content1, at = 5005.0, device = FromDevice("phone-1", "Pixel")),
                ),
                seq = 5,
            ),
        )
        tracker.onSnapshotLoaded(reloaded, ownDeviceId = "phone-1")

        assertEquals(listOf("u0", "u1", opt2.id), reloaded.order)
        assertEquals(listOf(opt2.id), tracker.items.map { it.id })
    }

    @Test
    fun `连发两条相同或不同消息按 FIFO 依次替换且绝不一次误消两条`() {
        val thread = initialThread()
        val tracker = OptimisticSendTracker()
        val same = listOf(UserContent.Text("继续"))
        val opt1 = tracker.beginSend(same, thread, sentAtMs = 2000L)
        val opt2 = tracker.beginSend(same, thread, sentAtMs = 2010L)
        assertEquals(listOf(opt1.id, opt2.id), thread.order)

        // 第一条回声到达：只消掉 opt1，opt2 留在末尾
        val batch1 = PatchBatch(
            sessionId = "s-opt",
            seq = 2,
            patches = listOf(Patch.EntryAdd(userEntryJson("u1", same, at = 2005.0))),
        )
        thread.apply(listOf(batch1))
        tracker.onPatchesApplied(thread, listOf(batch1), ownDeviceId = null)
        assertEquals(listOf("u1", opt2.id), thread.order)
        assertEquals(1, tracker.items.size)

        // 第二条回声到达：消掉 opt2
        val batch2 = PatchBatch(
            sessionId = "s-opt",
            seq = 3,
            patches = listOf(Patch.EntryAdd(userEntryJson("u2", same, at = 2015.0))),
        )
        thread.apply(listOf(batch2))
        tracker.onPatchesApplied(thread, listOf(batch2), ownDeviceId = null)
        assertEquals(listOf("u1", "u2"), thread.order)
        assertFalse(tracker.hasPending)
    }

    @Test
    fun `跨设备消息或内容不同的消息绝不误删本机乐观气泡`() {
        val thread = initialThread()
        val tracker = OptimisticSendTracker()
        val content = listOf(UserContent.Text("同步测试"))
        val opt = tracker.beginSend(content, thread, sentAtMs = 3000L)

        // 另一台设备发送了相同文本 + 桌面端本地窗口发送了相同文本 + 本设备发送了不同文本
        val batch = PatchBatch(
            sessionId = "s-opt",
            seq = 2,
            patches = listOf(
                Patch.EntryAdd(userEntryJson("other-dev", content, at = 3001.0, device = FromDevice("ipad-9", "iPad"))),
                Patch.EntryAdd(userEntryJson("desktop-local", content, at = 3002.0, device = null)),
                Patch.EntryAdd(
                    userEntryJson(
                        "own-diff",
                        listOf(UserContent.Text("另一条话")),
                        at = 3003.0,
                        device = FromDevice("phone-1", "Pixel"),
                    ),
                ),
            ),
        )
        thread.apply(listOf(batch))
        tracker.onPatchesApplied(thread, listOf(batch), ownDeviceId = "phone-1")

        // 本机乐观气泡仍完好保留在末尾
        assertTrue(tracker.hasPending)
        assertEquals(listOf("other-dev", "desktop-local", "own-diff", opt.id), thread.order)
    }

    @Test
    fun `发送失败调用 cancel 立即撤回乐观气泡`() {
        val thread = initialThread(userEntryJson("u0", listOf(UserContent.Text("你好")), at = 1000.0))
        val tracker = OptimisticSendTracker()
        val opt = tracker.beginSend(listOf(UserContent.Text("会失败的消息")), thread, sentAtMs = 4000L)
        assertEquals(listOf("u0", opt.id), thread.order)

        assertTrue(tracker.cancel(opt.id, thread))
        assertFalse(tracker.hasPending)
        assertEquals(listOf("u0"), thread.order)
    }
}
