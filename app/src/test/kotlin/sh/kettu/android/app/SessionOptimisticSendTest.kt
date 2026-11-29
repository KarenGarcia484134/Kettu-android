package sh.kettu.android.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.HostEventMessage
import sh.kettu.kit.model.OPTIMISTIC_ENTRY_PREFIX
import sh.kettu.kit.model.Patch
import sh.kettu.kit.model.PatchBatch
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.plainText
import sh.kettu.kit.remote.KnownHost

/**
 * 验证 SessionModel 端到端乐观发送气泡行为：
 * 1. 点击立即发送后立刻在会话流末尾插入 `optimistic:` 用户气泡；
 * 2. 主机推送 `entry.add` 回声后无感替换为真实条目，无重复气泡；
 * 3. `sessions.prompt` 失败时撤回乐观气泡，输入框仍为空时恢复原草稿文本并上报错误；
 * 4. 若失败前用户已开始输入新草稿，撤回气泡但不覆写新草稿。
 */
class SessionOptimisticSendTest {

    private class ScriptedChannel(
        private val onPrompt: suspend (JsonObject) -> JsonElement?,
        private val onSnapshot: suspend () -> JsonElement,
    ) : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = _events

        override suspend fun request(method: String, params: JsonObject): JsonElement? = when (method) {
            "sessions.list" -> KettuJson.encodeToJsonElement(emptyList<SessionSummary>())
            "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
            "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
            "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
            "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
            "sessions.watch", "sessions.unwatch", "sessions.show", "sessions.attachEarly" -> JsonNull
            "sessions.open", "sessions.snapshot" -> onSnapshot()
            "sessions.context" -> JsonNull
            "workflows.suggestions" -> JsonArray(emptyList())
            "sessions.prompt" -> onPrompt(params)
            else -> JsonNull
        }
    }

    private fun snapshotJson(entries: List<JsonElement>, seq: Int = 1): JsonObject = jsonObj(
        "session" to jsonObj(
            "id" to "sess-opt",
            "agentId" to "claude-code",
            "projectPath" to "/work/app",
            "status" to "ready",
            "createdAt" to 1000.0,
            "updatedAt" to 1000.0,
        ),
        "entries" to JsonArray(entries),
        "seq" to seq,
    )

    private fun testKnownHost(): KnownHost = KnownHost(
        name = "Optimistic Mac",
        publicKey = ByteArray(32) { (it + 33).toByte() },
        platform = "darwin",
        version = "0.1.33",
    )

    @Test
    fun `点击立即发送展示乐观气泡，收到 entry_add 回声后原位替换为真实气泡`() = runBlocking {
        val promptGate = CompletableDeferred<Unit>()
        val channel = ScriptedChannel(
            onPrompt = {
                promptGate.await()
                JsonNull
            },
            onSnapshot = { snapshotJson(emptyList(), seq = 1) },
        )
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val session = SessionModel(
            ref = SessionRef(host.id, "sess-opt"),
            host = host,
            patchCoalesceMs = 0L,
        )
        try {
            session.open()
            yield()
            assertTrue(session.state.value.entries.isEmpty())

            session.updateDraft("检查单测")
            session.send()

            // RPC 仍在途中：输入框已清空，线程末尾立即可见 optimistic: 气泡
            assertEquals("", session.state.value.draft)
            val afterSend = session.state.value.entries
            assertEquals(1, afterSend.size)
            assertTrue(afterSend.single().id.startsWith(OPTIMISTIC_ENTRY_PREFIX))
            assertEquals("检查单测", (afterSend.single() as ThreadEntry.User).entry.content.plainText())

            // 主机推送真实 entry.add 回声
            session.handleHostEvent(
                HostEventMessage.SessionPatches(
                    PatchBatch(
                        sessionId = "sess-opt",
                        seq = 2,
                        patches = listOf(
                            Patch.EntryAdd(
                                buildJsonObject {
                                    put("kind", "user")
                                    put("id", "real-u1")
                                    put(
                                        "content",
                                        KettuJson.parseToJsonElement("""[{"type":"text","text":"检查单测"}]"""),
                                    )
                                    put("at", 5000.0)
                                },
                            ),
                        ),
                    ),
                ),
            )
            promptGate.complete(Unit)
            yield()

            val settled = session.state.value.entries
            assertEquals(1, settled.size)
            assertEquals("real-u1", settled.single().id)
            assertEquals("检查单测", (settled.single() as ThreadEntry.User).entry.content.plainText())
        } finally {
            host.stop()
        }
    }

    @Test
    fun `发送 RPC 失败时立刻撤回乐观气泡并在空输入框恢复原草稿及提示错误`() = runBlocking {
        val promptGate = CompletableDeferred<Unit>()
        val channel = ScriptedChannel(
            onPrompt = {
                promptGate.await()
                throw HostRpcException("busy", "Agent 繁忙，请稍后重试")
            },
            onSnapshot = { snapshotJson(emptyList(), seq = 1) },
        )
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val session = SessionModel(
            ref = SessionRef(host.id, "sess-opt"),
            host = host,
            patchCoalesceMs = 0L,
        )
        try {
            session.open()
            yield()

            session.updateDraft("会失败的提问")
            session.send()
            assertEquals(1, session.state.value.entries.size)
            assertEquals("", session.state.value.draft)

            // 放行失败响应：撤回乐观气泡、恢复原草稿、展示错误提示
            promptGate.complete(Unit)
            yield()

            assertTrue(session.state.value.entries.isEmpty())
            assertEquals("会失败的提问", session.state.value.draft)
            assertEquals("Agent 繁忙，请稍后重试", host.state.value.actionError)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `发送失败时若用户已输入新草稿则撤回气泡但不覆写新草稿`() = runBlocking {
        val promptGate = CompletableDeferred<Unit>()
        val channel = ScriptedChannel(
            onPrompt = {
                promptGate.await()
                throw HostRpcException("internal", "发送超时")
            },
            onSnapshot = { snapshotJson(emptyList(), seq = 1) },
        )
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val session = SessionModel(
            ref = SessionRef(host.id, "sess-opt"),
            host = host,
            patchCoalesceMs = 0L,
        )
        try {
            session.open()
            yield()

            session.updateDraft("第一条草稿")
            session.send()
            assertEquals(1, session.state.value.entries.size)

            // 用户在 RPC 返回前已经输入了新草稿
            session.updateDraft("新的草稿内容")
            promptGate.complete(Unit)
            yield()

            assertTrue(session.state.value.entries.isEmpty())
            assertEquals("新的草稿内容", session.state.value.draft)
            assertEquals(1, session.state.value.unsent.size)
            assertNotNull(host.state.value.actionError)
        } finally {
            host.stop()
        }
    }
}
