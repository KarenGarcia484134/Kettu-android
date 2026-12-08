package sh.kettu.android.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.android.ui.home.buildHomeProjectGroups
import sh.kettu.android.ui.home.buildHostHomeTree
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.CachedLists
import sh.kettu.kit.model.DeviceCache
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.ProjectIcon
import sh.kettu.kit.model.ProjectIconColor
import sh.kettu.kit.model.ProjectIconName
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.SessionTaskRef
import sh.kettu.kit.model.StepState
import sh.kettu.kit.model.TaskStatus
import sh.kettu.kit.model.TaskStepSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.remote.ChannelMessage
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.ConnectionState
import sh.kettu.kit.remote.KnownHost
import java.io.File

/**
 * 端到端验证 HostModel、DeviceCache 与 Home 树/按项目分组在桌面端删除项目、归档会话、
 * 异常事件、并发快照竞态及离线重启场景下的状态一致性。
 */
class HostSyncTest {

    private class FakeHostChannel(
        private val rpcHandler: suspend (method: String, params: JsonObject) -> JsonElement?,
    ) : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 256)
        override val events: Flow<HostEvent> = _events

        override suspend fun request(method: String, params: JsonObject): JsonElement? =
            rpcHandler(method, params)

        suspend fun emitEvent(rawJson: String, name: String? = null) {
            val payload = KettuJson.parseToJsonElement(rawJson)
            val eventName = name ?: (payload as? JsonObject)?.get("type")?.toString()?.trim('"') ?: "event"
            _events.emit(HostEvent(name = eventName, payload = payload))
        }
    }

    private fun testKnownHost(id: String = "host-1"): KnownHost = KnownHost(
        name = "Test Mac",
        publicKey = ByteArray(32) { (it + 1).toByte() },
        platform = "darwin",
        version = "0.1.25",
    )

    private fun session(
        id: String,
        projectPath: String = "/work/alpha",
        scratch: Boolean = false,
        parentId: String? = null,
        origin: SessionOrigin = SessionOrigin.USER,
        archivedAt: Double? = null,
        updatedAt: Double = 1000.0,
    ): SessionSummary = SessionSummary(
        id = id,
        agentId = "claude-code",
        projectPath = projectPath,
        scratch = scratch,
        title = "会话 $id",
        status = SessionStatus.READY,
        parentId = parentId,
        origin = origin,
        archivedAt = archivedAt,
        createdAt = 1000.0,
        updatedAt = updatedAt,
    )

    private fun project(path: String, name: String, lastOpenedAt: Double = 1000.0): Project =
        Project(path = path, name = name, lastOpenedAt = lastOpenedAt)

    @Test
    fun `桌面端删除项目实时推送后立即从 HostModel 移除并写入磁盘，离线冷重启后不复活`(@TempDir tempDir: File) = runBlocking {
        val deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val knownHost = testKnownHost()
        val initialProjects = listOf(project("/work/alpha", "alpha"), project("/work/beta", "beta"))
        val initialSessions = listOf(
            session("s-alpha", projectPath = "/work/alpha"),
            session("s-beta", projectPath = "/work/beta"),
        )
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(initialSessions)
                "projects.list" -> KettuJson.encodeToJsonElement(initialProjects)
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                else -> null
            }
        }

        val hostModel = HostModel(
            knownHost = knownHost,
            channel = channel,
            deviceCache = deviceCache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            assertEquals(listOf("/work/alpha", "/work/beta"), hostModel.state.value.projects.map { it.path })
            assertEquals(setOf("s-alpha", "s-beta"), hostModel.state.value.visibleSessions.map { it.id }.toSet())

            // 模拟桌面端删除 /work/beta：发送 session.removed 与 projects.changed
            channel.emitEvent("""{ "type": "session.removed", "sessionId": "s-beta" }""")
            channel.emitEvent(
                """
                {
                  "type": "projects.changed",
                  "projects": [
                    { "path": "/work/alpha", "name": "alpha", "missing": false, "lastOpenedAt": 1000 }
                  ]
                }
                """.trimIndent(),
            )
            yield()

            assertEquals(listOf("/work/alpha"), hostModel.state.value.projects.map { it.path })
            assertEquals(listOf("s-alpha"), hostModel.state.value.visibleSessions.map { it.id })

            // 立即刷盘并模拟应用重启后处于离线状态（所有 RPC 均失败）
            deviceCache.flushNow()
            val offlineChannel = FakeHostChannel { _, _ -> throw HostRpcException("offline", "主机离线") }
            val restoredHost = HostModel(
                knownHost = knownHost,
                channel = offlineChannel,
                deviceCache = deviceCache,
                dispatcher = Dispatchers.Unconfined,
            )
            try {
                assertEquals(listOf("/work/alpha"), restoredHost.state.value.projects.map { it.path })
                assertEquals(listOf("s-alpha"), restoredHost.state.value.visibleSessions.map { it.id })
            } finally {
                restoredHost.stop()
            }
        } finally {
            hostModel.stop()
            deviceCache.close()
        }
    }

    @Test
    fun `桌面端归档含子会话的父会话后从默认列表与 Home 树移出且保留在归档，恢复后回到默认列表`(@TempDir tempDir: File) = runBlocking {
        val deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val knownHost = testKnownHost()
        val initialSessions = listOf(
            session("p1", updatedAt = 2000.0),
            session("c1", parentId = "p1", updatedAt = 2100.0),
            session("p2", updatedAt = 1500.0),
        )
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(initialSessions)
                "projects.list" -> KettuJson.encodeToJsonElement(listOf(project("/work/alpha", "alpha")))
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                else -> null
            }
        }

        val hostModel = HostModel(
            knownHost = knownHost,
            channel = channel,
            deviceCache = deviceCache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            // 初始 Home 树有 p1（带子会话 c1）与 p2
            val initialTree = buildHostHomeTree(hostModel, hostModel.state.value)
            assertEquals(listOf("p1", "p2"), initialTree.mapNotNull { it.session?.id })
            assertEquals(listOf("c1"), initialTree.first { it.session?.id == "p1" }.children.mapNotNull { it.session?.id })

            // 模拟桌面端归档 p1：仅 p1 携带 archivedAt，c1 的 archivedAt 仍为 null
            val archivedP1Json = KettuJson.encodeToString(session("p1", archivedAt = 5000.0, updatedAt = 5000.0))
            channel.emitEvent("""{ "type": "session.summary", "summary": $archivedP1Json }""")
            yield()

            val stateAfterArchive = hostModel.state.value
            val treeAfterArchive = buildHostHomeTree(hostModel, stateAfterArchive)
            // c1 不得被误提升为顶层会话，默认列表与 Home 树只剩 p2
            assertEquals(listOf("p2"), stateAfterArchive.visibleSessions.map { it.id })
            assertEquals(listOf("p2"), treeAfterArchive.mapNotNull { it.session?.id })
            // 归档列表只显示顶层被归档的 p1，不重复列出随父归档的 c1
            assertEquals(listOf("p1"), stateAfterArchive.archivedSessions.map { it.id })
            assertTrue(stateAfterArchive.isSessionArchived("p1"))
            assertTrue(stateAfterArchive.isSessionArchived("c1"))

            // 模拟桌面端取消归档 p1（archivedAt = null）
            val restoredP1Json = KettuJson.encodeToString(session("p1", archivedAt = null, updatedAt = 6000.0))
            channel.emitEvent("""{ "type": "session.summary", "summary": $restoredP1Json }""")
            yield()

            val stateAfterUnarchive = hostModel.state.value
            val treeAfterUnarchive = buildHostHomeTree(hostModel, stateAfterUnarchive)
            assertEquals(listOf("p1", "p2"), treeAfterUnarchive.mapNotNull { it.session?.id })
            assertEquals(listOf("c1"), treeAfterUnarchive.first { it.session?.id == "p1" }.children.mapNotNull { it.session?.id })
            assertTrue(stateAfterUnarchive.archivedSessions.isEmpty())
            assertFalse(stateAfterUnarchive.isSessionArchived("c1"))
        } finally {
            hostModel.stop()
            deviceCache.close()
        }
    }

    @Test
    fun `收到未知或畸形事件后 HostModel 事件协程不死亡，后续项目删除与会话归档仍实时生效`(@TempDir tempDir: File) = runBlocking {
        val deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(listOf(session("s1")))
                "projects.list" -> KettuJson.encodeToJsonElement(
                    listOf(project("/work/alpha", "alpha"), project("/work/beta", "beta")),
                )
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                else -> null
            }
        }

        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = deviceCache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            // 先发射多条无法解码的事件（未知 patch op、空 summary）
            channel.emitEvent(
                """
                {
                  "type": "session.patches",
                  "batch": { "sessionId": "s1", "seq": 1, "patches": [{ "op": "future.op" }] }
                }
                """.trimIndent(),
            )
            channel.emitEvent("""{ "type": "session.summary", "summary": null }""")
            yield()

            // 再发射正常的删项目与归档事件，必须继续生效
            channel.emitEvent(
                """
                {
                  "type": "projects.changed",
                  "projects": [{ "path": "/work/alpha", "name": "alpha", "missing": false, "lastOpenedAt": 1000 }]
                }
                """.trimIndent(),
            )
            val archivedS1 = KettuJson.encodeToString(session("s1", archivedAt = 9000.0, updatedAt = 9000.0))
            channel.emitEvent("""{ "type": "session.summary", "summary": $archivedS1 }""")
            yield()

            assertEquals(listOf("/work/alpha"), hostModel.state.value.projects.map { it.path })
            assertTrue(hostModel.state.value.visibleSessions.isEmpty())
            assertEquals(listOf("s1"), hostModel.state.value.archivedSessions.map { it.id })
        } finally {
            hostModel.stop()
            deviceCache.close()
        }
    }

    @Test
    fun `refreshAll 在途期间收到实时删项目或归档事件不会被陈旧快照覆盖，且单项失败不清空已有项目`(@TempDir tempDir: File) = runBlocking {
        val deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L)
        var refreshRound = 0
        var failProjectsRpc = false
        val slowRefreshGate = CompletableDeferred<Unit>()

        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> {
                    when (refreshRound) {
                        0 -> KettuJson.encodeToJsonElement(listOf(session("s1")))
                        1 -> {
                            slowRefreshGate.await()
                            // 模拟陈旧快照：仍返回未归档的 s1
                            KettuJson.encodeToJsonElement(listOf(session("s1", archivedAt = null)))
                        }
                        else -> KettuJson.encodeToJsonElement(listOf(session("s1", archivedAt = 7777.0)))
                    }
                }
                "projects.list" -> {
                    if (failProjectsRpc) throw HostRpcException("busy", "临时超时")
                    when (refreshRound) {
                        0, 1 -> KettuJson.encodeToJsonElement(
                            listOf(project("/work/alpha", "alpha"), project("/work/beta", "beta")),
                        )
                        else -> KettuJson.encodeToJsonElement(listOf(project("/work/alpha", "alpha")))
                    }
                }
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                else -> null
            }
        }

        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = deviceCache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            assertEquals(2, hostModel.state.value.projects.size)

            // 启动一轮挂起的 refreshAll（第 1 轮会返回旧快照）
            refreshRound = 1
            val refreshJob = launch { hostModel.refreshAll() }
            yield()

            // 在慢快照返回前，主机推来最新的删除项目 + 归档会话实时事件，并且此后主机已进入最新状态（第 2 轮）
            refreshRound = 2
            channel.emitEvent(
                """
                {
                  "type": "projects.changed",
                  "projects": [{ "path": "/work/alpha", "name": "alpha", "missing": false, "lastOpenedAt": 1000 }]
                }
                """.trimIndent(),
            )
            val archivedS1 = KettuJson.encodeToString(session("s1", archivedAt = 7777.0))
            channel.emitEvent("""{ "type": "session.summary", "summary": $archivedS1 }""")
            yield()

            // 放行旧快照，验证 refreshAll 检测到并发事件后不会用旧快照覆盖，而是对齐到最新状态
            slowRefreshGate.complete(Unit)
            refreshJob.join()

            assertEquals(listOf("/work/alpha"), hostModel.state.value.projects.map { it.path })
            assertTrue(hostModel.state.value.visibleSessions.isEmpty())
            assertEquals(listOf("s1"), hostModel.state.value.archivedSessions.map { it.id })

            // 验证单次刷新时 projects.list 临时报错不会把现存 projects 清空成 emptyList()
            failProjectsRpc = true
            hostModel.refreshAll()
            assertEquals(listOf("/work/alpha"), hostModel.state.value.projects.map { it.path })
        } finally {
            hostModel.stop()
            deviceCache.close()
        }
    }

    @Test
    fun `按项目分组视图以 hostState_projects 为准，已删除项目即使存在残留任务也不会继续显示`(@TempDir tempDir: File) = runBlocking {
        val deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val keptProject = project("/work/kept", "kept")
        val scratchSession = session("s-scratch", projectPath = "/tmp/scratch", scratch = true, updatedAt = 3000.0)
        val keptSession = session("s-kept", projectPath = "/work/kept", updatedAt = 2000.0)
        // 模拟桌面端删除 /work/deleted 后，该项目下仍遗留一条未归档的 Workflow task
        val orphanTask = TaskSummary(
            id = "task-orphan",
            projectPath = "/work/deleted",
            title = "旧项目遗留任务",
            workflowId = "wf-1",
            workflowName = "Review",
            status = TaskStatus.RUNNING,
            createdAt = 1000.0,
            updatedAt = 2500.0,
        )
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(listOf(scratchSession, keptSession))
                "projects.list" -> KettuJson.encodeToJsonElement(listOf(keptProject))
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(listOf(orphanTask))
                else -> null
            }
        }

        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = deviceCache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val state = hostModel.state.value
            val nodes = buildHostHomeTree(hostModel, state)
            val groups = buildHomeProjectGroups(state, nodes, projectFilter = null)

            assertEquals(listOf("", "/work/kept"), groups.map { it.path })
            assertTrue(groups.none { it.path == "/work/deleted" })
            assertEquals(listOf("s-scratch"), groups[0].nodes.mapNotNull { it.session?.id })
            assertEquals(listOf("s-kept"), groups[1].nodes.mapNotNull { it.session?.id })
        } finally {
            hostModel.stop()
            deviceCache.close()
        }
    }

    @Test
    fun `静默断线后未恢复重连触发全量刷新拉齐已删项目与归档会话，而 Resumed 不重复拉取，REMOVED 清空缓存`(@TempDir tempDir: File) = runBlocking {
        val deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L)
        var projectsOnHost = listOf(project("/work/a", "a"), project("/work/b", "b"))
        var sessionsOnHost = listOf(session("s1"), session("s2"))
        var projectsCalls = 0

        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(sessionsOnHost)
                "projects.list" -> {
                    projectsCalls += 1
                    KettuJson.encodeToJsonElement(projectsOnHost)
                }
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                else -> null
            }
        }

        val clock = java.util.concurrent.atomic.AtomicLong(1_000_000L)
        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = deviceCache,
            dispatcher = Dispatchers.Unconfined,
            nowMs = { clock.get() },
        )
        try {
            assertEquals(1, projectsCalls)
            assertEquals(listOf("/work/a", "/work/b"), hostModel.state.value.projects.map { it.path })

            // 1. 若是会话成功恢复（Resumed -> Online），不应重复触发全量刷新
            hostModel.handleChannelMessage(ChannelMessage.Resumed)
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Online))
            yield()
            assertEquals(1, projectsCalls)

            // 2. 模拟离线期间桌面端删除 /work/b 并归档 s2，随后静默断线未恢复重连（无 Resumed，直接 Reconnecting -> Online）
            projectsOnHost = listOf(project("/work/a", "a"))
            sessionsOnHost = listOf(session("s1"), session("s2", archivedAt = 8888.0))
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Reconnecting))
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Online))
            yield()

            assertEquals(2, projectsCalls)
            assertEquals(listOf("/work/a"), hostModel.state.value.projects.map { it.path })
            assertEquals(listOf("s1"), hostModel.state.value.visibleSessions.map { it.id })
            assertEquals(listOf("s2"), hostModel.state.value.archivedSessions.map { it.id })

            // 3. 持续在线且刚同步过不久时回前台，应跳过冗余全量刷新
            projectsOnHost = emptyList()
            clock.addAndGet(30_000L)
            hostModel.onEnterForeground()
            yield()
            assertEquals(2, projectsCalls)
            assertEquals(listOf("/work/a"), hostModel.state.value.projects.map { it.path })

            // 4. 超过保鲜窗口后再回前台，才会重新拉取对齐兜底
            clock.addAndGet(HostModel.FOREGROUND_REFRESH_STALE_MS + 1_000L)
            hostModel.onEnterForeground()
            yield()
            assertEquals(3, projectsCalls)
            assertTrue(hostModel.state.value.projects.isEmpty())

            // 5. 收到设备被主机移除通知时，内存与磁盘缓存均被清空
            deviceCache.flushNow()
            hostModel.handleChannelMessage(ChannelMessage.Closing(ClosingReason.REMOVED))
            assertTrue(hostModel.state.value.sessions.isEmpty())
            assertTrue(hostModel.state.value.projects.isEmpty())
            assertEquals(null, deviceCache.lists(hostModel.id))
        } finally {
            hostModel.stop()
            deviceCache.close()
        }
    }

    @Test
    fun `本地归档会话先乐观移出默认列表，RPC 失败自动回滚`(@TempDir tempDir: File) = runBlocking {
        val deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val archiveGate = CompletableDeferred<Unit>()
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(listOf(session("s1"), session("s2")))
                "projects.list" -> KettuJson.encodeToJsonElement(listOf(project("/work/a", "a")))
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "sessions.archive" -> {
                    archiveGate.await()
                    throw HostRpcException("offline", "网络不可达")
                }
                else -> null
            }
        }

        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = deviceCache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            hostModel.archiveSession("s1", cascadeChildren = true)
            // RPC 尚未返回前已乐观移出默认列表
            assertEquals(listOf("s2"), hostModel.state.value.visibleSessions.map { it.id })
            assertEquals(listOf("s1"), hostModel.state.value.archivedSessions.map { it.id })

            // RPC 失败后自动回滚到活跃列表
            archiveGate.complete(Unit)
            yield()
            assertEquals(setOf("s1", "s2"), hostModel.state.value.visibleSessions.map { it.id }.toSet())
            assertTrue(hostModel.state.value.archivedSessions.isEmpty())
        } finally {
            hostModel.stop()
            deviceCache.close()
        }
    }

    @Test
    fun `HostModel updateProjectIcon updates state, By-project groups, and disk cache cleanly`(@TempDir tempDir: File) = runBlocking {
        val deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val recordedIconParams = mutableListOf<JsonElement?>()
        val channel = FakeHostChannel { method, params ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(listOf(session("s1", projectPath = "/work/kettu")))
                "projects.list" -> KettuJson.encodeToJsonElement(listOf(project("/work/kettu", "Kettu")))
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "projects.update" -> {
                    val iconEl = params["icon"]
                    recordedIconParams.add(iconEl)
                    buildJsonObject {
                        put("path", "/work/kettu")
                        put("name", "Kettu")
                        if (iconEl != null && iconEl !is JsonNull) {
                            put("icon", iconEl)
                        }
                    }
                }
                else -> null
            }
        }

        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = deviceCache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            assertNull(hostModel.state.value.projectIcon("/work/kettu"))

            val builtIn = ProjectIcon.Icon(ProjectIconName.Terminal, ProjectIconColor.Blue)
            val setResult = hostModel.updateProjectIcon("/work/kettu", builtIn)
            assertTrue(setResult.isSuccess)
            assertEquals(builtIn, hostModel.state.value.projectIcon("/work/kettu"))

            val groups = buildHomeProjectGroups(
                hostState = hostModel.state.value,
                hostNodes = buildHostHomeTree(hostModel, hostModel.state.value),
                projectFilter = null,
            )
            assertEquals(builtIn, groups.single { it.path == "/work/kettu" }.icon)

            val emoji = ProjectIcon.Emoji("🦊")
            assertTrue(hostModel.updateProjectIcon("/work/kettu", emoji).isSuccess)
            assertEquals(emoji, hostModel.state.value.projectIcon("/work/kettu"))

            val resetResult = hostModel.updateProjectIcon("/work/kettu", null)
            assertTrue(resetResult.isSuccess)
            assertNull(hostModel.state.value.projectIcon("/work/kettu"))
            assertEquals(JsonNull, recordedIconParams.last())
        } finally {
            hostModel.stop()
            deviceCache.close()
        }
    }

    @Test
    fun `HostModel 冷启动恢复与 forceRefresh 前台校准能收口磁盘残留的已完成 workflow 运行态步骤会话`(@TempDir tempDir: File) = runBlocking {
        val deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val known = testKnownHost()
        val staleStepSession = SessionSummary(
            id = "step-sess-5",
            agentId = "claude-code",
            projectPath = "/work/kettu",
            title = "5-step workflow",
            status = SessionStatus.RUNNING,
            origin = SessionOrigin.TASK,
            task = SessionTaskRef(taskId = "wf-142", stepId = "step-5", roundId = "r1"),
            turnStartedAt = 10_000.0,
            updatedAt = 10_000.0,
        )
        // 预先写入一份进程被杀前残留的“运行中”离线缓存
        deviceCache.save(
            CachedLists(
                savedAt = 20_000L,
                sessions = listOf(staleStepSession),
                tasks = listOf(
                    TaskSummary(
                        id = "wf-142",
                        projectPath = "/work/kettu",
                        title = "5-step workflow",
                        workflowId = "wf",
                        workflowName = "Ship",
                        status = TaskStatus.RUNNING,
                        running = true,
                        steps = listOf(
                            TaskStepSummary(id = "step-5", name = "Verify", state = StepState.RUNNING, sessionId = "step-sess-5"),
                        ),
                        updatedAt = 20_000.0,
                    ),
                ),
            ),
            hostId = known.id,
        )
        deviceCache.flushNow()

        var tasksCalls = 0
        val refreshGate = CompletableDeferred<Unit>()
        var taskOnHost = TaskSummary(
            id = "wf-142",
            projectPath = "/work/kettu",
            title = "5-step workflow",
            workflowId = "wf",
            workflowName = "Ship",
            status = TaskStatus.DONE,
            running = false,
            needsYou = false,
            steps = listOf(
                TaskStepSummary(
                    id = "step-5",
                    name = "Verify",
                    state = StepState.DONE,
                    sessionId = "step-sess-5",
                    endedAt = 90_000.0,
                ),
            ),
            endedAt = 90_000.0,
            updatedAt = 90_000.0,
        )
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> {
                    refreshGate.await()
                    KettuJson.encodeToJsonElement(emptyList<SessionSummary>())
                }
                "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> {
                    tasksCalls++
                    KettuJson.encodeToJsonElement(listOf(taskOnHost))
                }
                else -> null
            }
        }

        val clock = java.util.concurrent.atomic.AtomicLong(100_000L)
        val hostModel = HostModel(
            knownHost = known,
            channel = channel,
            deviceCache = deviceCache,
            dispatcher = Dispatchers.Unconfined,
            nowMs = { clock.get() },
        )
        try {
            // 1. 远端刷新完成前：仅加载了磁盘离线缓存，hasLiveListsSnapshot 必须为 false，防止误唤醒流体云
            assertFalse(hostModel.hasLiveListsSnapshot)
            assertEquals(0L, hostModel.lastLiveSyncTimestampMs)

            // 2. 放行远端刷新：sessions.list 不含 task 步骤，但 tasks.list 返回 5/5 步 DONE -> 立即收口为 READY
            refreshGate.complete(Unit)
            yield()
            assertTrue(hostModel.hasLiveListsSnapshot)
            assertEquals(100_000L, hostModel.lastLiveSyncTimestampMs)
            val settled = hostModel.state.value.sessions.single { it.id == "step-sess-5" }
            assertEquals(SessionStatus.READY, settled.status)
            assertNull(settled.turnStartedAt)
            assertEquals(LastTurn.Reason.END_TURN, settled.lastTurn?.reason)
            assertEquals(1, tasksCalls)

            // 3. 在 5 分钟保鲜窗口内普通回前台不重复刷新，但 forceRefresh = true 立即触发校准刷新
            clock.addAndGet(30_000L)
            hostModel.onEnterForeground(forceRefresh = false)
            yield()
            assertEquals(1, tasksCalls)

            hostModel.onEnterForeground(forceRefresh = true)
            yield()
            assertEquals(2, tasksCalls)
            assertEquals(130_000L, hostModel.lastLiveSyncTimestampMs)
        } finally {
            hostModel.stop()
            deviceCache.close()
        }
    }
}
