package sh.kettu.android.app

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.HostEventMessage
import sh.kettu.kit.model.Patch
import sh.kettu.kit.model.PatchBatch
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.remote.KnownHost
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 验证 SessionModel 的帧内补丁合批与原地更新机制：
 * 1. 首批流式补丁零延迟立即生效，不增加首字等待；
 * 2. 合批窗口内连续抵达的多批 appendText 合并为单次原地应用与单次 StateFlow 发射；
 * 3. 会话摘要更新或离开页面时立即提前刷出未到期补丁，绝不丢字或乱序。
 */
class SessionPatchCoalesceTest {

    private class FakeChannel : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = _events

        override suspend fun request(method: String, params: JsonObject): JsonElement? = when (method) {
            "sessions.list" -> KettuJson.encodeToJsonElement(emptyList<SessionSummary>())
            "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
            "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
            "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
            "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
            "sessions.watch", "sessions.unwatch" -> jsonObj("ok" to true)
            "sessions.open" -> jsonObj(
                "session" to jsonObj(
                    "id" to "sess-1",
                    "agentId" to "claude-code",
                    "projectPath" to "/work/app",
                    "status" to "running",
                    "createdAt" to 1000.0,
                    "updatedAt" to 1000.0,
                ),
                "entries" to JsonArray(
                    listOf(
                        KettuJson.parseToJsonElement(
                            """{ "id": "a1", "kind": "agent", "markdown": "", "streaming": true }""",
                        ),
                    ),
                ),
                "seq" to 1,
            )
            else -> null
        }
    }

    private fun testKnownHost(): KnownHost = KnownHost(
        name = "Test Mac",
        publicKey = ByteArray(32) { (it + 5).toByte() },
        platform = "darwin",
        version = "0.1.30",
    )

    @Test
    fun `coalesces burst patch batches within frame window while keeping first patch immediate`() = runBlocking {
        val executor = Executors.newSingleThreadExecutor()
        val dispatcher = executor.asCoroutineDispatcher()
        val clock = AtomicLong(1_000L)
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = FakeChannel(),
            deviceCache = null,
            dispatcher = dispatcher,
        )
        val session = SessionModel(
            ref = SessionRef(host.id, "sess-1"),
            host = host,
            patchCoalesceMs = 60L,
            nowMs = { clock.get() },
        )
        val seenRevisions = Collections.synchronizedList(mutableListOf<Long>())
        val collectJob = launch(dispatcher) {
            session.state.collect { st ->
                if (st.thread != null) seenRevisions.add(st.threadRevision)
            }
        }
        try {
            withTimeout(10_000L) {
                withContext(dispatcher) {
                    session.open()
                }
                val deadline = System.currentTimeMillis() + 2_000L
                while (session.state.value.thread == null && System.currentTimeMillis() < deadline) {
                    delay(10)
                }
                // 在单线程 dispatcher 上同步一轮，确保 StateFlow 初始快照已被收集
                withContext(dispatcher) { }
                assertEquals(1, session.state.value.entries.size)
                val rev0 = session.state.value.threadRevision
                seenRevisions.clear()

                // 1. 首批补丁零延迟立即应用
                withContext(dispatcher) {
                    session.handleHostEvent(
                        HostEventMessage.SessionPatches(
                            PatchBatch(
                                sessionId = "sess-1",
                                seq = 2,
                                patches = listOf(Patch.EntryAppendText("a1", "Hello")),
                            ),
                        ),
                    )
                }
                assertEquals("Hello", (session.state.value.entries.single() as ThreadEntry.Agent).entry.markdown)
                assertEquals(rev0 + 1L, session.state.value.threadRevision)

                // 2. 同一窗口内连续到达 4 批补丁（仅推进 10 ms < 60 ms），应合批暂缓，不逐批更新状态
                clock.addAndGet(10L)
                withContext(dispatcher) {
                    for (seq in 3..6) {
                        session.handleHostEvent(
                            HostEventMessage.SessionPatches(
                                PatchBatch(
                                    sessionId = "sess-1",
                                    seq = seq,
                                    patches = listOf(Patch.EntryAppendText("a1", "-$seq")),
                                ),
                            ),
                        )
                    }
                }
                assertEquals("Hello", (session.state.value.entries.single() as ThreadEntry.Agent).entry.markdown)
                assertEquals(rev0 + 1L, session.state.value.threadRevision)

                // 等待合批定时器到期，4 批应合并为单次原地应用（revision 仅加 1）
                clock.addAndGet(70L)
                val flushDeadline = System.currentTimeMillis() + 2_000L
                while (session.state.value.threadRevision < rev0 + 2L && System.currentTimeMillis() < flushDeadline) {
                    delay(15)
                }
                withContext(dispatcher) { }
                assertEquals("Hello-3-4-5-6", (session.state.value.entries.single() as ThreadEntry.Agent).entry.markdown)
                assertEquals(rev0 + 2L, session.state.value.threadRevision)
                assertTrue(seenRevisions.contains(rev0 + 1L))
                assertTrue(seenRevisions.contains(rev0 + 2L))

                // 3. 窗口内收到新补丁后紧接着收到 SessionSummaryUpdated，必须立刻提前刷出补丁
                clock.addAndGet(5L)
                withContext(dispatcher) {
                    session.handleHostEvent(
                        HostEventMessage.SessionPatches(
                            PatchBatch(
                                sessionId = "sess-1",
                                seq = 7,
                                patches = listOf(Patch.EntryAppendText("a1", "!")),
                            ),
                        ),
                    )
                    session.handleHostEvent(
                        HostEventMessage.SessionSummaryUpdated(
                            SessionSummary(
                                id = "sess-1",
                                agentId = "claude-code",
                                projectPath = "/work/app",
                                status = SessionStatus.READY,
                                origin = SessionOrigin.USER,
                                createdAt = 1000.0,
                                updatedAt = 2000.0,
                            ),
                        ),
                    )
                }
                assertEquals("Hello-3-4-5-6!", (session.state.value.entries.single() as ThreadEntry.Agent).entry.markdown)
                assertEquals(rev0 + 3L, session.state.value.threadRevision)
                assertEquals(SessionStatus.READY, session.state.value.summary?.status)
            }
        } finally {
            // 必须在关闭 dispatcher 之前等待 collectJob 完成取消，避免子协程无法收尾挂起 runBlocking
            collectJob.cancelAndJoin()
            host.stop()
            dispatcher.close()
            executor.shutdownNow()
        }
    }
}
