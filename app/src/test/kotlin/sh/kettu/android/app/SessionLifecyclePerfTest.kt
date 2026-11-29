package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.core.str
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.DeviceCache
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionSnapshot
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.ThreadState
import sh.kettu.kit.remote.KnownHost
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 验证 Android #55 的生命周期、协议与缓存内存优化：
 * 1. 会话打开/离开与前后台切换按去重顺序发送 `sessions.show`；
 * 2. 空闲会话打字时按 60 s 节流发送 `sessions.attachEarly`，运行中或空白输入不发送；
 * 3. `open()` 的离线缓存加载与快照解析在非主线程调度器上离主线程完成；
 * 4. 连续打开/关闭多个会话时按上限淘汰过期模型并释放离屏线程内存。
 */
class SessionLifecyclePerfTest {

    private data class Call(val method: String, val params: JsonObject)

    private class RecordingChannel(
        private val runningSessionIds: Set<String> = emptySet(),
    ) : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = _events
        val calls = CopyOnWriteArrayList<Call>()

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            calls.add(Call(method, params))
            return when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(
                    runningSessionIds.map { id ->
                        SessionSummary(
                            id = id,
                            agentId = "claude-code",
                            projectPath = "/work/app",
                            status = SessionStatus.RUNNING,
                            origin = SessionOrigin.USER,
                            createdAt = 1000.0,
                            updatedAt = 2000.0,
                        )
                    },
                )
                "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "sessions.watch", "sessions.unwatch", "sessions.show", "sessions.attachEarly" -> jsonObj("ok" to true)
                "sessions.open" -> {
                    val sid = params.str("sessionId") ?: "s-1"
                    val status = if (sid in runningSessionIds) "running" else "ready"
                    jsonObj(
                        "session" to jsonObj(
                            "id" to sid,
                            "agentId" to "claude-code",
                            "projectPath" to "/work/app",
                            "status" to status,
                            "createdAt" to 1000.0,
                            "updatedAt" to 2000.0,
                        ),
                        "entries" to JsonArray(
                            listOf(
                                KettuJson.parseToJsonElement(
                                    """{ "id": "u-$sid", "kind": "user", "content": [{ "kind": "text", "text": "hello $sid" }] }""",
                                ),
                            ),
                        ),
                        "seq" to 1,
                    )
                }
                else -> null
            }
        }
    }

    private fun testKnownHost(): KnownHost = KnownHost(
        name = "Studio Mac",
        publicKey = ByteArray(32) { (it + 7).toByte() },
        platform = "darwin",
        version = "0.1.30",
    )

    @Test
    fun `sends deduplicated sessions show across open close background and foreground`() = runBlocking {
        val channel = RecordingChannel()
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val s1 = host.sessionModel("s-1")
            s1.open()
            yield()
            // 重复 open 不应发送重复的 sessions.show
            s1.open()
            yield()
            // 退入后台声明空集合，回到前台恢复声明 s-1
            host.onEnterBackground()
            yield()
            host.onEnterForeground()
            yield()
            // 离开会话声明空集合
            s1.close()
            yield()

            val showPayloads = channel.calls
                .filter { it.method == "sessions.show" }
                .map { call -> call.params["sessionIds"]!!.jsonArray.map { it.jsonPrimitive.content } }
            assertEquals(
                listOf(
                    listOf("s-1"),
                    emptyList(),
                    listOf("s-1"),
                    emptyList(),
                ),
                showPayloads,
            )
        } finally {
            host.stop()
        }
    }

    @Test
    fun `throttles sessions attachEarly while typing in idle sessions and skips running or blank`() = runBlocking {
        val clock = AtomicLong(100_000L)
        val channel = RecordingChannel(runningSessionIds = setOf("s-running"))
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
            nowMs = { clock.get() },
        )
        try {
            val idle = host.sessionModel("s-idle")
            idle.open()
            yield()

            // 空白输入不触发 attachEarly
            idle.updateDraft("   ")
            yield()
            assertEquals(0, channel.calls.count { it.method == "sessions.attachEarly" })

            // 首个非空字符触发一次，60 s 内继续打字应被节流
            idle.updateDraft("h")
            clock.addAndGet(5_000L)
            idle.updateDraft("hello")
            yield()
            assertEquals(1, channel.calls.count { it.method == "sessions.attachEarly" })
            assertEquals("s-idle", channel.calls.last { it.method == "sessions.attachEarly" }.params.str("sessionId"))

            // 超过 60 s 后再次打字可重新触发
            clock.addAndGet(SessionModel.ATTACH_EARLY_THROTTLE_MS + 1L)
            idle.updateDraft("hello world")
            yield()
            assertEquals(2, channel.calls.count { it.method == "sessions.attachEarly" })

            // 运行中的会话打字不触发 attachEarly
            val running = host.sessionModel("s-running")
            running.open()
            yield()
            running.updateDraft("queue this")
            yield()
            assertEquals(2, channel.calls.count { it.method == "sessions.attachEarly" })
        } finally {
            host.stop()
        }
    }

    @Test
    fun `evicts stale session models and releases offscreen thread memory above cap`() = runBlocking {
        val clock = AtomicLong(1_000L)
        val channel = RecordingChannel()
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
            nowMs = { clock.get() },
        )
        try {
            val opened = mutableListOf<SessionModel>()
            // 在短时间内连续打开并关闭 8 个会话
            for (i in 1..8) {
                clock.addAndGet(1_000L)
                val m = host.sessionModel("s-$i")
                m.open()
                yield()
                assertNotNull(m.state.value.thread)
                m.close()
                yield()
                opened.add(m)
            }

            // 模型数应被裁剪至 MAX_RETAINED_SESSION_MODELS 以内
            assertTrue(
                host.cachedSessionModelCount() <= HostModel.MAX_RETAINED_SESSION_MODELS,
                "模型数量应受上限限制，当前=${host.cachedSessionModelCount()}",
            )
            // 最早关闭且未被淘汰的模型中，超出常驻线程上限的也应已释放 thread 内存
            val residentThreads = opened.count { it.state.value.thread != null }
            assertTrue(
                residentThreads <= HostModel.MAX_RESIDENT_OFFSCREEN_THREADS,
                "离屏常驻线程数应不超过上限，当前=$residentThreads",
            )
            // 保留的最近会话仍有 thread，而较早关闭会话的 thread 已释放
            assertNotNull(opened.last().state.value.thread)
            assertNull(opened[2].state.value.thread)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `open reads cached thread and parses snapshot off the UI dispatcher`(@TempDir tempDir: File) = runBlocking {
        val cache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "fake-ui-main") }
        val uiDispatcher = executor.asCoroutineDispatcher()
        val known = testKnownHost()
        val channel = RecordingChannel()
        // 预先写入一条本地缓存线程
        val preCached = ThreadState.fromSnapshot(
            SessionSnapshot(
                session = KettuJson.parseToJsonElement(
                    """{ "id": "s-cached", "agentId": "claude-code", "projectPath": "/work/app", "status": "ready", "createdAt": 1000, "updatedAt": 1000 }""",
                ) as JsonObject,
                entries = listOf(
                    KettuJson.parseToJsonElement(
                        """{ "id": "cached-u1", "kind": "user", "content": [{ "kind": "text", "text": "cached" }] }""",
                    ) as JsonObject,
                ),
                seq = 0,
            ),
        )
        cache.save(preCached, hostId = known.id, savedAtMillis = 1000L)
        cache.flushNow()

        val host = HostModel(
            knownHost = known,
            channel = channel,
            deviceCache = cache,
            dispatcher = uiDispatcher,
        )
        try {
            val session = host.sessionModel("s-cached")
            withContext(uiDispatcher) {
                session.open()
                // 非 Unconfined 调度器下 open() 返回时不阻塞主线程同步读盘
                assertNull(session.state.value.thread)
            }
            val deadline = System.currentTimeMillis() + 3_000L
            while ((session.state.value.thread?.entries?.firstOrNull()?.id != "u-s-cached") &&
                System.currentTimeMillis() < deadline
            ) {
                delay(15L)
            }
            assertEquals("u-s-cached", session.state.value.entries.firstOrNull()?.id)
        } finally {
            host.stop()
            cache.close()
            uiDispatcher.close()
            executor.shutdownNow()
        }
    }
}
