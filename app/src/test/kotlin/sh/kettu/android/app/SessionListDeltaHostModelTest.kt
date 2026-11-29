package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.long
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.remote.ChannelMessage
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.KnownHost
import sh.kettu.kit.remote.SESSION_LIST_DELTA_FEATURE

/**
 * 端到端验证 HostModel 对 `session-list-delta` 的修订号维护与增量刷新：
 * 1. 支持特性时首次传 `since = 0` 建立基线修订号；
 * 2. 实时 `session.summary` / `session.removed` 附带 `rev` 时按 `max` 推进 `sessionsRevision`；
 * 3. 后续刷新携带最新 `since`，按增量 upsert 与 removed 更新列表；
 * 4. 超过墓碑窗口或主机重启返回 `full = true` 时正确回退全量并重置修订号；
 * 5. 主机移除设备清空缓存时重置 `sessionsRevision = null`；
 * 6. 旧主机未声明特性时不传 `since`，兼容数组返回。
 */
class SessionListDeltaHostModelTest {

    private class DeltaFakeChannel(
        private val features: Set<String>,
        private val rpcHandler: suspend (method: String, params: JsonObject) -> JsonElement?,
    ) : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = _events

        override fun hasFeature(feature: String): Boolean = feature in features

        override suspend fun request(method: String, params: JsonObject): JsonElement? =
            rpcHandler(method, params)

        suspend fun emitEvent(rawJson: String) {
            val payload = KettuJson.parseToJsonElement(rawJson)
            val eventName = (payload as? JsonObject)?.get("type")?.toString()?.trim('"') ?: "event"
            _events.emit(HostEvent(name = eventName, payload = payload))
        }
    }

    private fun testKnownHost(): KnownHost = KnownHost(
        name = "Delta Mac",
        publicKey = ByteArray(32) { (it + 21).toByte() },
        platform = "darwin",
        version = "0.1.33",
    )

    private fun summary(id: String, title: String = "会话 $id"): SessionSummary = SessionSummary(
        id = id,
        agentId = "claude-code",
        projectPath = "/work/app",
        title = title,
        status = SessionStatus.READY,
        origin = SessionOrigin.USER,
        createdAt = 1000.0,
        updatedAt = 2000.0,
    )

    @Test
    fun `支持 session-list-delta 时按修订号增量同步、实时 rev 推进、full 回退与移除重置均正确`() = runBlocking {
        val seenSince = mutableListOf<Long?>()
        var round = 0
        val channel = DeltaFakeChannel(features = setOf(SESSION_LIST_DELTA_FEATURE)) { method, params ->
            when (method) {
                "sessions.list" -> {
                    seenSince.add(params.long("since"))
                    round += 1
                    when (round) {
                        1 -> KettuJson.parseToJsonElement(
                            """
                            {
                              "revision": 10,
                              "full": true,
                              "changed": [${KettuJson.encodeToString(summary("s1", "一"))}, ${KettuJson.encodeToString(summary("s2", "二"))}],
                              "removed": []
                            }
                            """.trimIndent(),
                        )
                        2 -> KettuJson.parseToJsonElement(
                            """
                            {
                              "revision": 15,
                              "full": false,
                              "changed": [${KettuJson.encodeToString(summary("s1", "一改"))}, ${KettuJson.encodeToString(summary("s3", "三"))}],
                              "removed": ["s2"]
                            }
                            """.trimIndent(),
                        )
                        else -> KettuJson.parseToJsonElement(
                            // 模拟主机重启导致修订号从 15 回绕到 2 并返回 full = true
                            """
                            {
                              "revision": 2,
                              "full": true,
                              "changed": [${KettuJson.encodeToString(summary("s3", "三"))}],
                              "removed": []
                            }
                            """.trimIndent(),
                        )
                    }
                }
                "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                else -> null
            }
        }

        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            // 1. 首次刷新传 since = 0，建立修订号 10
            assertEquals(listOf(0L), seenSince)
            assertEquals(10L, host.sessionsRevision)
            assertEquals(setOf("s1", "s2"), host.state.value.sessions.map { it.id }.toSet())

            // 2. 实时事件带 rev=12、rev=11（乱序旧值不回退），推进至 12
            channel.emitEvent(
                """{ "type": "session.summary", "summary": ${KettuJson.encodeToString(summary("s1", "实时改"))}, "rev": 12 }""",
            )
            channel.emitEvent("""{ "type": "session.removed", "sessionId": "ghost", "rev": 11 }""")
            yield()
            assertEquals(12L, host.sessionsRevision)

            // 3. 再次刷新应携带 since = 12，并增量合并 changed + removed，推进至 15
            host.refreshAll()
            assertEquals(listOf(0L, 12L), seenSince)
            assertEquals(15L, host.sessionsRevision)
            assertEquals(setOf("s1", "s3"), host.state.value.sessions.map { it.id }.toSet())
            assertEquals("一改", host.sessionSummary("s1")?.title)

            // 4. 主机重启后返回 full = true 与新基线 revision = 2，必须回退并覆盖修订号为 2
            host.refreshAll()
            assertEquals(listOf(0L, 12L, 15L), seenSince)
            assertEquals(2L, host.sessionsRevision)
            assertEquals(listOf("s3"), host.state.value.sessions.map { it.id })

            // 5. 设备被主机移除时清空缓存并重置 sessionsRevision 为 null
            host.handleChannelMessage(ChannelMessage.Closing(ClosingReason.REMOVED))
            assertNull(host.sessionsRevision)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `旧主机未声明 session-list-delta 特性时不传 since 且 sessionsRevision 保持为 null`() = runBlocking {
        val seenSince = mutableListOf<Long?>()
        val channel = DeltaFakeChannel(features = emptySet()) { method, params ->
            when (method) {
                "sessions.list" -> {
                    seenSince.add(params.long("since"))
                    KettuJson.encodeToJsonElement(listOf(summary("legacy-1")))
                }
                "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                else -> null
            }
        }

        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            assertEquals(listOf<Long?>(null), seenSince)
            assertNull(host.sessionsRevision)
            assertEquals(listOf("legacy-1"), host.state.value.sessions.map { it.id })
        } finally {
            host.stop()
        }
    }
}
