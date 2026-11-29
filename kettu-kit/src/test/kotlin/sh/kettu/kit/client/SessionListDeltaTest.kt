package sh.kettu.kit.client

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.long
import sh.kettu.kit.model.HostCache
import sh.kettu.kit.model.HostEventMessage
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.SessionTaskRef

/**
 * 验证 `session-list-delta` 协议在 `HostClient`、`HostEventMessage` 与 `HostCache` 层的编解码与合并行为：
 * - 首次 `since = 0` 全量解码；
 * - 后续增量 `changed` upsert 与 `removed` 删除；
 * - 超出墓碑窗口返回 `full = true` 全量回退；
 * - 旧主机返回 JSON 数组时的向后兼容包装；
 * - `session.summary` / `session.removed` 实时事件的可选 `rev` 解析。
 */
class SessionListDeltaTest {

    private fun summaryJson(
        id: String,
        title: String = "会话 $id",
        updatedAt: Double = 1000.0,
    ): String =
        """
        {
          "id": "$id",
          "agentId": "claude-code",
          "projectPath": "/work/app",
          "scratch": false,
          "title": "$title",
          "status": "ready",
          "attention": "none",
          "permissionCount": 0,
          "createdAt": 1000,
          "updatedAt": $updatedAt,
          "origin": "user"
        }
        """.trimIndent()

    @Test
    fun `sessionsDelta 解析首次全量、增量 upsert 与 removed 以及超墓碑窗口 full 回退`() = runTest {
        var step = 0
        val channel = FixtureChannel().handle("sessions.list") { params ->
            step += 1
            when (step) {
                1 -> {
                    assertEquals(0L, params.long("since"))
                    KettuJson.parseToJsonElement(
                        """
                        {
                          "revision": 1,
                          "full": true,
                          "changed": [${summaryJson("s1", "Alpha")}, ${summaryJson("s2", "Beta")}],
                          "removed": []
                        }
                        """.trimIndent(),
                    )
                }
                2 -> {
                    assertEquals(1L, params.long("since"))
                    KettuJson.parseToJsonElement(
                        """
                        {
                          "revision": 4,
                          "full": false,
                          "changed": [${summaryJson("s1", "Alpha v2")}, ${summaryJson("s3", "Gamma")}],
                          "removed": ["s2"]
                        }
                        """.trimIndent(),
                    )
                }
                else -> {
                    // 模拟超出墓碑保留窗口：主机强制返回 full = true
                    assertEquals(4L, params.long("since"))
                    KettuJson.parseToJsonElement(
                        """
                        {
                          "revision": 20,
                          "full": true,
                          "changed": [${summaryJson("s3", "Gamma")}],
                          "removed": []
                        }
                        """.trimIndent(),
                    )
                }
            }
        }
        val client = HostClient(channel)
        val cache = HostCache()

        // 预先放一条 Workflow 步骤会话，确保 full 替换时仍被保留
        val taskStepSession = SessionSummary(
            id = "task-step-1",
            agentId = "claude-code",
            projectPath = "/work/app",
            status = SessionStatus.RUNNING,
            origin = SessionOrigin.TASK,
            task = SessionTaskRef(taskId = "tsk-1", stepId = "build", roundId = "r1"),
        )
        cache.addSessions(listOf(taskStepSession))

        // 1. 首次全量同步
        val first = client.sessionsDelta(since = 0L)
        assertTrue(first.full)
        assertEquals(1L, first.revision)
        assertEquals(listOf("s1", "s2"), first.changed.map { it.id })
        assertTrue(first.removed.isEmpty())
        cache.applySessionsDelta(first.full, first.changed, first.removed)
        assertEquals(setOf("s1", "s2", "task-step-1"), cache.summaries.keys)

        // 2. 增量同步：更新 s1、新增 s3、删除 s2
        val inc = client.sessionsDelta(since = first.revision)
        assertFalse(inc.full)
        assertEquals(4L, inc.revision)
        assertEquals(listOf("s2"), inc.removed)
        cache.applySessionsDelta(inc.full, inc.changed, inc.removed)
        assertEquals(setOf("s1", "s3", "task-step-1"), cache.summaries.keys)
        assertEquals("Alpha v2", cache.summaries["s1"]?.title)

        // 3. 超墓碑窗口回退 full = true：清理 s1，仅留 s3 与步骤会话
        val fallback = client.sessionsDelta(since = inc.revision)
        assertTrue(fallback.full)
        assertEquals(20L, fallback.revision)
        cache.applySessionsDelta(fallback.full, fallback.changed, fallback.removed)
        assertEquals(setOf("s3", "task-step-1"), cache.summaries.keys)
    }

    @Test
    fun `旧主机忽略 since 返回数组时 sessionsDelta 兼容包装为 full=true 与 revision=0`() = runTest {
        val channel = FixtureChannel().respondJson(
            "sessions.list",
            """[${summaryJson("legacy-1", "旧会话")}]""",
        )
        val client = HostClient(channel)

        val delta = client.sessionsDelta(since = 0L)
        assertEquals(0L, delta.revision)
        assertTrue(delta.full)
        assertEquals(listOf("legacy-1"), delta.changed.map { it.id })
        assertTrue(delta.removed.isEmpty())
    }

    @Test
    fun `HostEventMessage 兼容解析带 rev 与不带 rev 的 session summary 和 session removed 事件`() {
        val withRevSummary = HostEventMessage.fromJson(
            KettuJson.parseToJsonElement(
                """{ "type": "session.summary", "summary": ${summaryJson("s1")}, "rev": 12 }""",
            ),
        ) as HostEventMessage.SessionSummaryUpdated
        assertEquals("s1", withRevSummary.summary.id)
        assertEquals(12L, withRevSummary.rev)

        val legacySummary = HostEventMessage.fromJson(
            KettuJson.parseToJsonElement(
                """{ "type": "session.summary", "summary": ${summaryJson("s2")} }""",
            ),
        ) as HostEventMessage.SessionSummaryUpdated
        assertEquals("s2", legacySummary.summary.id)
        assertNull(legacySummary.rev)

        val withRevRemoved = HostEventMessage.fromJson(
            KettuJson.parseToJsonElement("""{ "type": "session.removed", "sessionId": "s1", "rev": 13 }"""),
        ) as HostEventMessage.SessionRemoved
        assertEquals("s1", withRevRemoved.sessionId)
        assertEquals(13L, withRevRemoved.rev)

        val legacyRemoved = HostEventMessage.fromJson(
            KettuJson.parseToJsonElement("""{ "type": "session.removed", "sessionId": "s2" }"""),
        ) as HostEventMessage.SessionRemoved
        assertEquals("s2", legacyRemoved.sessionId)
        assertNull(legacyRemoved.rev)
    }
}
