package sh.kettu.kit.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.SessionSortGroup
import sh.kettu.kit.client.moveProject
import sh.kettu.kit.client.noProject
import sh.kettu.kit.client.setSessionSort
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

class ProjectOrderingAndCacheTest {

    private class FakeChannel(
        private val handler: (String, JsonElement?) -> JsonElement? = { _, _ -> null },
    ) : HostChannel {
        val recorded = mutableListOf<Pair<String, JsonElement?>>()
        override val events: Flow<HostEvent> = emptyFlow()
        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            recorded.add(method to params)
            return handler(method, params)
        }
    }

    private fun sampleSession(
        id: String,
        parentId: String? = null,
        taskId: String? = null,
        origin: SessionOrigin = if (taskId != null) SessionOrigin.TASK else SessionOrigin.USER,
    ): SessionSummary = SessionSummary(
        id = id,
        agentId = "claude-code",
        projectPath = "/work/alpha",
        title = "Session $id",
        status = SessionStatus.READY,
        parentId = parentId,
        origin = origin,
        task = taskId?.let { SessionTaskRef(taskId = it, stepId = "s1", roundId = "r1") },
        createdAt = 1000.0,
        updatedAt = 2000.0,
    )

    private fun sampleTask(id: String): TaskSummary = TaskSummary(
        id = id,
        title = "Task $id",
        workflowId = "wf-1",
        workflowName = "Ship",
        projectPath = "/work/alpha",
        status = TaskStatus.RUNNING,
        createdAt = 1000.0,
        updatedAt = 2000.0,
    )

    @Test
    fun `Project serializer preserves movable null order, unknown sessionSort fallback, and repositories`() {
        val rawWithNullOrder = """
            {
              "path": "/work/kettu",
              "name": "Kettu",
              "missing": false,
              "lastOpenedAt": 1234.0,
              "order": null,
              "archivedAt": 5678.0,
              "folders": ["/work/kettu", "/work/extra"],
              "sessionSort": "future_unknown_sort",
              "sessionOrder": ["s1", "s2"],
              "repositories": [
                {"path": "/work/kettu", "name": "kettu", "source": "root", "git": false},
                {"path": "/work/kettu/ios", "name": "ios", "source": "discovered", "git": true}
              ]
            }
        """.trimIndent()
        val decoded = KettuJson.decodeFromString<Project>(rawWithNullOrder)
        assertTrue(decoded.movable)
        assertNull(decoded.order)
        assertEquals(5678.0, decoded.archivedAt)
        assertEquals(listOf("/work/kettu", "/work/extra"), decoded.folders)
        assertNull(decoded.sessionSort)
        assertEquals(listOf("s1", "s2"), decoded.sessionOrder)
        assertTrue(decoded.isRepository)

        val reencoded = KettuJson.parseToJsonElement(KettuJson.encodeToString(decoded)) as JsonObject
        assertTrue(reencoded.containsKey("order"))
        assertEquals(JsonNull, reencoded["order"])

        val legacyRaw = """{"path":"/old","name":"Old","missing":false,"lastOpenedAt":10.0}"""
        val legacy = KettuJson.decodeFromString<Project>(legacyRaw)
        assertFalse(legacy.movable)
        assertNull(legacy.order)
        assertFalse(legacy.isRepository)
        val legacyEncoded = KettuJson.parseToJsonElement(KettuJson.encodeToString(legacy)) as JsonObject
        assertFalse(legacyEncoded.containsKey("order"))
    }

    @Test
    fun `ProjectsChanged decodes optional noProject and HostCache persists it`() {
        val eventJson = KettuJson.parseToJsonElement(
            """
            {
              "type": "projects.changed",
              "projects": [{"path": "/a", "name": "A", "missing": false, "lastOpenedAt": 1.0, "order": 0}],
              "noProject": {
                "pinnedAt": 500.0,
                "sessionSort": "custom",
                "sessionOrder": ["s-scratch-1"],
                "pinnedSessionSort": "pin",
                "pinnedSessionOrder": ["s-pin-1"],
                "pinnedProjectOrder": ["/a"]
              }
            }
            """.trimIndent(),
        )
        val event = HostEventMessage.fromJson(eventJson) as HostEventMessage.ProjectsChanged
        assertEquals(1, event.projects.size)
        assertNotNull(event.noProject)
        assertEquals(SessionSort.CUSTOM, event.noProject?.sessionSort)
        assertEquals(SessionSort.PIN, event.noProject?.pinnedSessionSort)

        val cache = HostCache()
        cache.apply(event)
        assertEquals(event.noProject, cache.noProject)

        val restored = HostCache()
        restored.loadCached(cache.cached(1000L))
        assertEquals(event.noProject, restored.noProject)
    }

    @Test
    fun `HostClient sends moveProject, noProject, and setSessionSort wire shapes`() = runTest {
        val channel = FakeChannel { method, _ ->
            if (method == "projects.noProject") {
                buildJsonObject { put("sessionSort", "created") }
            } else {
                null
            }
        }
        val client = HostClient(channel)

        client.moveProject("/work/b", before = "/work/a")
        client.moveProject("/work/c", before = null)
        val noProject = client.noProject()
        client.setSessionSort(SessionSort.CUSTOM, SessionSortGroup.Project("/work/a"), listOf("s2", "s1"))
        client.setSessionSort(SessionSort.NAME, SessionSortGroup.NoProject)
        client.setSessionSort(SessionSort.PIN, SessionSortGroup.Pinned)

        assertEquals(SessionSort.CREATED, noProject.sessionSort)
        assertEquals("projects.move", channel.recorded[0].first)
        val p0 = channel.recorded[0].second as JsonObject
        assertEquals("/work/b", p0["path"]?.jsonPrimitive?.content)
        assertEquals("/work/a", p0["before"]?.jsonPrimitive?.content)

        val p1 = channel.recorded[1].second as JsonObject
        assertEquals(JsonNull, p1["before"])

        val p3 = channel.recorded[3].second as JsonObject
        assertEquals("custom", p3["sort"]?.jsonPrimitive?.content)
        assertEquals("/work/a", p3["path"]?.jsonPrimitive?.content)
        assertEquals(listOf("s2", "s1"), p3["order"]?.jsonArray?.map { it.jsonPrimitive.content })

        val p4 = channel.recorded[4].second as JsonObject
        assertEquals(JsonNull, p4["path"])

        val p5 = channel.recorded[5].second as JsonObject
        assertEquals("true", p5["pinned"]?.jsonPrimitive?.content)
    }

    @Test
    fun `HostCache moveProject reorders optimistically and marks every project movable`() {
        val cache = HostCache()
        cache.loadProjects(
            listOf(
                Project(path = "/a", name = "A"),
                Project(path = "/b", name = "B"),
                Project(path = "/c", name = "C"),
            ),
        )
        assertTrue(cache.moveProject("/c", before = "/a"))
        assertEquals(listOf("/c", "/a", "/b"), cache.projects.map { it.path })
        assertEquals(listOf(0.0, 1.0, 2.0), cache.projects.map { it.order })
        assertTrue(cache.projects.all { it.movable })

        assertTrue(cache.moveProject("/c", before = null))
        assertEquals(listOf("/a", "/b", "/c"), cache.projects.map { it.path })
        assertFalse(cache.moveProject("/a", before = "/a"))
        assertFalse(cache.moveProject("/missing", before = "/a"))
    }

    @Test
    fun `HostCache 3-phase session delete holds during sweep, intercepts early removal, and restores on failure`() {
        val cache = HostCache()
        cache.load(
            sessions = listOf(
                sampleSession("root"),
                sampleSession("child", parentId = "root"),
                sampleSession("other"),
            ),
            projects = emptyList(),
            agents = emptyList(),
            agentOptions = emptyList(),
        )

        val heldIds = cache.holdDelete("root", at = 100.0)
        assertEquals(setOf("root", "child"), heldIds)
        // Early SessionRemoved while dust sweep is holding does NOT drop rows yet
        cache.apply(HostEventMessage.SessionRemoved("root"))
        cache.apply(HostEventMessage.SessionRemoved("child"))
        assertTrue(cache.summaries.containsKey("root"))
        assertTrue(cache.summaries.containsKey("child"))

        // Commit drops root + descendants once sweep clears row
        val committed = cache.commitDelete("root", at = 100.0)
        assertEquals(setOf("root", "child"), committed)
        assertFalse(cache.summaries.containsKey("root"))
        assertFalse(cache.summaries.containsKey("child"))
        assertTrue(cache.summaries.containsKey("other"))

        // Failure path on a separate session restores committed session tree
        val cache2 = HostCache()
        cache2.loadSessions(listOf(sampleSession("r2"), sampleSession("c2", parentId = "r2")))
        cache2.deleteNow("r2", at = 200.0)
        assertTrue(cache2.summaries.isEmpty())
        // Stale reload before settle does not resurrect deleting session
        cache2.loadSessions(listOf(sampleSession("r2"), sampleSession("c2", parentId = "r2")))
        assertTrue(cache2.summaries.isEmpty())
        // Host reports failure -> restored
        cache2.deleteSettled("r2", at = 200.0, deleted = false)
        assertEquals(setOf("r2", "c2"), cache2.summaries.keys)
    }

    @Test
    fun `HostCache 3-phase task delete holds task and steps and restores on failure`() {
        val cache = HostCache()
        cache.loadTasks(listOf(sampleTask("t1")))
        cache.addSessions(listOf(sampleSession("step1", taskId = "t1")))

        val stepIds = cache.holdDeleteTask("t1", at = 300.0)
        assertEquals(setOf("step1"), stepIds)
        cache.apply(HostEventMessage.TaskRemoved("t1"))
        assertTrue(cache.tasks.containsKey("t1"))
        assertTrue(cache.summaries.containsKey("step1"))

        cache.commitDeleteTask("t1", at = 300.0)
        assertFalse(cache.tasks.containsKey("t1"))
        assertFalse(cache.summaries.containsKey("step1"))

        // Failure rollback restores both task and steps
        val cache2 = HostCache()
        cache2.loadTasks(listOf(sampleTask("t2")))
        cache2.addSessions(listOf(sampleSession("step2", taskId = "t2")))
        cache2.deleteTaskNow("t2", at = 400.0)
        assertFalse(cache2.tasks.containsKey("t2"))
        assertFalse(cache2.summaries.containsKey("step2"))
        cache2.deleteTaskSettled("t2", at = 400.0, deleted = false)
        assertTrue(cache2.tasks.containsKey("t2"))
        assertTrue(cache2.summaries.containsKey("step2"))
    }

    @Test
    fun `HostCache loadTasks and TaskChanged settle stale running workflow step sessions while keeping active steps`() {
        val cache = HostCache()

        // 模拟运行中的 5 步 workflow，缓存中积累了 3 个仍卡在 RUNNING/AWAITING_PERMISSION 的步骤会话
        val step1Stale = SessionSummary(
            id = "sess-step-1",
            agentId = "claude-code",
            projectPath = "/work/alpha",
            title = "Step 1",
            status = SessionStatus.RUNNING,
            origin = SessionOrigin.TASK,
            task = SessionTaskRef(taskId = "wf-task-1", stepId = "step-1", roundId = "r1"),
            turnStartedAt = 10_000.0,
            updatedAt = 10_500.0,
        )
        val step2StaleWaiting = SessionSummary(
            id = "sess-step-2",
            agentId = "claude-code",
            projectPath = "/work/alpha",
            title = "Step 2",
            status = SessionStatus.AWAITING_PERMISSION,
            attention = SessionAttention.PERMISSION,
            permissionCount = 1,
            origin = SessionOrigin.TASK,
            task = SessionTaskRef(taskId = "wf-task-1", stepId = "step-2", roundId = "r1"),
            turnStartedAt = 20_000.0,
            updatedAt = 20_500.0,
        )
        val step3StillRunning = SessionSummary(
            id = "sess-step-3",
            agentId = "claude-code",
            projectPath = "/work/alpha",
            title = "Step 3",
            status = SessionStatus.RUNNING,
            origin = SessionOrigin.TASK,
            task = SessionTaskRef(taskId = "wf-task-1", stepId = "step-3", roundId = "r1"),
            turnStartedAt = 30_000.0,
            updatedAt = 30_500.0,
        )
        cache.addSessions(listOf(step1Stale, step2StaleWaiting, step3StillRunning))

        // 1. 当任务仍在跑第 3 步（第 1、2 步已完成，第 3 步仍在运行）：仅收口第 1、2 步，绝不误伤第 3 步！
        val inProgressTask = TaskSummary(
            id = "wf-task-1",
            projectPath = "/work/alpha",
            title = "5-step workflow",
            workflowId = "wf-1",
            workflowName = "Ship",
            status = TaskStatus.RUNNING,
            running = true,
            needsYou = false,
            steps = listOf(
                TaskStepSummary(id = "step-1", name = "Plan", state = StepState.DONE, sessionId = "sess-step-1", endedAt = 15_000.0),
                TaskStepSummary(id = "step-2", name = "Code", state = StepState.DONE, sessionId = "sess-step-2", endedAt = 25_000.0),
                TaskStepSummary(id = "step-3", name = "Test", state = StepState.RUNNING, sessionId = "sess-step-3"),
            ),
            updatedAt = 31_000.0,
        )
        cache.loadTasks(listOf(inProgressTask))

        assertEquals(SessionStatus.READY, cache.summaries["sess-step-1"]?.status)
        assertNull(cache.summaries["sess-step-1"]?.turnStartedAt)
        assertEquals(LastTurn.Reason.END_TURN, cache.summaries["sess-step-1"]?.lastTurn?.reason)
        assertEquals(15_000.0, cache.summaries["sess-step-1"]?.lastTurn?.endedAt)

        assertEquals(SessionStatus.READY, cache.summaries["sess-step-2"]?.status)
        assertEquals(0, cache.summaries["sess-step-2"]?.permissionCount)
        assertEquals(SessionAttention.NONE, cache.summaries["sess-step-2"]?.attention)

        // 正在执行的第 3 步必须保持原样 RUNNING，绝不误取消
        assertEquals(SessionStatus.RUNNING, cache.summaries["sess-step-3"]?.status)
        assertEquals(30_000.0, cache.summaries["sess-step-3"]?.turnStartedAt)

        // 2. 即使后续 sessions.list 全量同步保留了 origin == TASK，只要收到任务完结（5/5 步 DONE），第 3 步也立即收口
        cache.loadSessions(emptyList())
        assertEquals(SessionStatus.RUNNING, cache.summaries["sess-step-3"]?.status)

        val finishedTask = inProgressTask.copy(
            status = TaskStatus.DONE,
            running = false,
            needsYou = false,
            steps = listOf(
                TaskStepSummary(id = "step-1", name = "Plan", state = StepState.DONE, sessionId = "sess-step-1", endedAt = 15_000.0),
                TaskStepSummary(id = "step-2", name = "Code", state = StepState.DONE, sessionId = "sess-step-2", endedAt = 25_000.0),
                TaskStepSummary(id = "step-3", name = "Test", state = StepState.DONE, sessionId = "sess-step-3", endedAt = 40_000.0),
            ),
            endedAt = 40_000.0,
            updatedAt = 40_000.0,
        )
        cache.apply(HostEventMessage.TaskChanged(finishedTask))

        assertEquals(SessionStatus.READY, cache.summaries["sess-step-3"]?.status)
        assertNull(cache.summaries["sess-step-3"]?.turnStartedAt)
        assertEquals(LastTurn.Reason.END_TURN, cache.summaries["sess-step-3"]?.lastTurn?.reason)
        assertEquals(40_000.0, cache.summaries["sess-step-3"]?.lastTurn?.endedAt)
    }

    @Test
    fun `HostCache loadTasks settles failed, replaced, archived, and orphan task step sessions`() {
        val cache = HostCache()

        val failedStep = SessionSummary(
            id = "sess-err",
            agentId = "claude-code",
            projectPath = "/work/alpha",
            status = SessionStatus.RUNNING,
            origin = SessionOrigin.TASK,
            task = SessionTaskRef(taskId = "t-err", stepId = "build", roundId = "r1"),
            turnStartedAt = 5_000.0,
        )
        val supersededStep = SessionSummary(
            id = "sess-old-round",
            agentId = "claude-code",
            projectPath = "/work/alpha",
            status = SessionStatus.RUNNING,
            origin = SessionOrigin.TASK,
            task = SessionTaskRef(taskId = "t-active", stepId = "review", roundId = "r1"),
            turnStartedAt = 6_000.0,
        )
        val archivedTaskStep = SessionSummary(
            id = "sess-arch-task",
            agentId = "claude-code",
            projectPath = "/work/alpha",
            status = SessionStatus.RUNNING,
            origin = SessionOrigin.TASK,
            task = SessionTaskRef(taskId = "t-arch", stepId = "ship", roundId = "r1"),
            turnStartedAt = 7_000.0,
        )
        val orphanStep = SessionSummary(
            id = "sess-orphan",
            agentId = "claude-code",
            projectPath = "/work/alpha",
            status = SessionStatus.RUNNING,
            origin = SessionOrigin.TASK,
            task = null,
            turnStartedAt = 8_000.0,
            updatedAt = 8_500.0,
        )
        cache.addSessions(listOf(failedStep, supersededStep, archivedTaskStep, orphanStep))

        cache.loadTasks(
            listOf(
                TaskSummary(
                    id = "t-err",
                    projectPath = "/work/alpha",
                    title = "Err task",
                    workflowId = "wf",
                    workflowName = "Build",
                    status = TaskStatus.RUNNING,
                    running = false,
                    needsYou = true,
                    steps = listOf(TaskStepSummary(id = "build", name = "Build", state = StepState.ERROR, endedAt = 9_000.0)),
                    updatedAt = 9_000.0,
                ),
                TaskSummary(
                    id = "t-active",
                    projectPath = "/work/alpha",
                    title = "Active task",
                    workflowId = "wf",
                    workflowName = "Review",
                    status = TaskStatus.RUNNING,
                    running = true,
                    steps = listOf(
                        TaskStepSummary(id = "review", name = "Review", state = StepState.RUNNING, sessionId = "sess-new-round"),
                    ),
                    updatedAt = 10_000.0,
                ),
                TaskSummary(
                    id = "t-arch",
                    projectPath = "/work/alpha",
                    title = "Archived task",
                    workflowId = "wf",
                    workflowName = "Ship",
                    status = TaskStatus.DONE,
                    archivedAt = 11_000.0,
                    updatedAt = 11_000.0,
                ),
            ),
        )

        assertEquals(SessionStatus.FAILED, cache.summaries["sess-err"]?.status)
        assertEquals(LastTurn.Reason.FAILED, cache.summaries["sess-err"]?.lastTurn?.reason)
        assertEquals(SessionStatus.READY, cache.summaries["sess-old-round"]?.status)
        assertEquals(SessionStatus.READY, cache.summaries["sess-arch-task"]?.status)
        assertEquals(11_000.0, cache.summaries["sess-arch-task"]?.archivedAt)
        // t-active 仍在运行，所以无 ref 孤儿步骤此时先保守不误动；待所有任务均结束后应被收口
        assertEquals(SessionStatus.RUNNING, cache.summaries["sess-orphan"]?.status)

        cache.loadTasks(
            listOf(
                TaskSummary(
                    id = "t-active",
                    projectPath = "/work/alpha",
                    title = "Active task",
                    workflowId = "wf",
                    workflowName = "Review",
                    status = TaskStatus.DONE,
                    running = false,
                    updatedAt = 12_000.0,
                ),
            ),
        )
        assertEquals(SessionStatus.READY, cache.summaries["sess-orphan"]?.status)
    }
}
