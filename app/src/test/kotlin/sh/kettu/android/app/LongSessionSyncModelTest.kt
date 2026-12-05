package sh.kettu.android.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.int
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.DeviceCache
import sh.kettu.kit.model.HostEventMessage
import sh.kettu.kit.model.Patch
import sh.kettu.kit.model.PatchBatch
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionSnapshot
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.ThreadState
import sh.kettu.kit.remote.ChannelMessage
import sh.kettu.kit.remote.ConnectionState
import sh.kettu.kit.remote.KnownHost
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class LongSessionSyncModelTest {

    private class FakeHostChannel(
        private val rpcHandler: suspend (method: String, params: JsonObject) -> JsonElement?,
    ) : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = _events
        val methods = CopyOnWriteArrayList<String>()

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            methods.add(method)
            return rpcHandler(method, params)
        }
    }

    private fun testKnownHost(): KnownHost = KnownHost(
        name = "Studio Mac",
        publicKey = ByteArray(32) { (it + 11).toByte() },
        platform = "darwin",
        version = "0.1.35",
    )

    private fun obj(raw: String): JsonObject = KettuJson.parseToJsonElement(raw).jsonObject

    private fun baseListsResponse(method: String): JsonElement? = when (method) {
        "sessions.list" -> KettuJson.encodeToJsonElement(emptyList<SessionSummary>())
        "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
        "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
        "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
        "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
        "bots.list" -> jsonObj("bots" to JsonArray(emptyList()), "requests" to JsonArray(emptyList()))
        "sessions.watch", "sessions.unwatch", "sessions.show" -> jsonObj("ok" to true)
        else -> null
    }

    private fun longSessionJson(
        sessionId: String = "sess-long",
        status: String = "ready",
        totalTokens: Long = 3_800_000_000L,
        cacheReadTokens: Long = 3_400_000_000L,
    ): JsonObject = obj(
        """
        {
          "id": "$sessionId",
          "agentId": "claude-code",
          "projectPath": "/work/app",
          "status": "$status",
          "usage": {
            "used": 170000,
            "size": 200000,
            "tokens": {
              "total": $totalTokens,
              "input": 2200000000,
              "output": 42000000,
              "cacheRead": $cacheReadTokens
            }
          },
          "createdAt": 1000,
          "updatedAt": 500000
        }
        """.trimIndent(),
    )

    private fun seedStaleCache(cache: DeviceCache, hostId: String, sessionId: String, entryId: String = "stale-1") {
        val cached = ThreadState.fromSnapshot(
            SessionSnapshot(
                session = obj(
                    """{ "id": "$sessionId", "agentId": "claude-code", "projectPath": "/work/app", "status": "ready" }""",
                ),
                entries = listOf(
                    obj("""{ "id": "$entryId", "kind": "agent", "markdown": "old cached turn", "streaming": false }"""),
                ),
                seq = 0,
            ),
        )
        cache.save(cached, hostId = hostId, savedAtMillis = 1_000L)
        cache.flushNow()
    }

    @Test
    fun `opening a long cached session replaces stale cache with live paged snapshot exceeding 32-bit tokens`(
        @TempDir tempDir: File,
    ): Unit = runBlocking {
        val cache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val known = testKnownHost()
        seedStaleCache(cache, known.id, "sess-long", entryId = "stale-old-turn")

        val latestEntries = (401..500).map { i ->
            obj("""{ "id": "e-$i", "kind": "agent", "markdown": "Turn $i reply", "streaming": false }""")
        }
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.open" -> buildJsonObject {
                    put("session", longSessionJson())
                    put("entries", JsonArray(latestEntries))
                    put("seq", 850)
                    put("older", 400)
                }
                else -> baseListsResponse(method)
            }
        }
        val host = HostModel(
            knownHost = known,
            channel = channel,
            deviceCache = cache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-long")
            session.open()
            yield()

            val ui = session.state.value
            assertNull(ui.error)
            assertEquals(400, ui.olderCursor)
            assertEquals(100, ui.entries.size)
            assertEquals("e-401", ui.entries.first().id)
            assertEquals("e-500", ui.entries.last().id)
            assertEquals(Int.MAX_VALUE, ui.sessionUsage?.tokens?.total)

            cache.flushNow()
            val refreshedCache = cache.thread("sess-long", known.id)
            assertEquals("e-500", refreshedCache?.entries?.lastOrNull()?.get("id")?.let { (it as kotlinx.serialization.json.JsonPrimitive).content })
        } finally {
            host.stop()
            cache.close()
        }
    }

    @Test
    fun `buffers live patches during in-flight watchAndOpen with stale cache and replays after snapshot seq`(
        @TempDir tempDir: File,
    ): Unit = runBlocking {
        val cache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val known = testKnownHost()
        seedStaleCache(cache, known.id, "sess-long", entryId = "stale-1")

        val openGate = CompletableDeferred<Unit>()
        val snapshotCalls = AtomicInteger(0)
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.open" -> {
                    openGate.await()
                    buildJsonObject {
                        put("session", longSessionJson(status = "running"))
                        put(
                            "entries",
                            JsonArray(
                                listOf(
                                    obj("""{ "id": "e-100", "kind": "agent", "markdown": "snapshot body", "streaming": false }"""),
                                ),
                            ),
                        )
                        put("seq", 100)
                        put("older", 120)
                    }
                }
                "sessions.snapshot" -> {
                    snapshotCalls.incrementAndGet()
                    buildJsonObject {
                        put("session", longSessionJson(status = "running"))
                        put("entries", JsonArray(emptyList()))
                        put("seq", 102)
                    }
                }
                else -> baseListsResponse(method)
            }
        }
        val host = HostModel(
            knownHost = known,
            channel = channel,
            deviceCache = cache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-long")
            session.open()
            // Cached thread is shown immediately while sessions.open is still suspended.
            assertEquals(listOf("stale-1"), session.state.value.entries.map { it.id })

            // Live patches arrive while sessions.open is transferring/decoding:
            // - seq 100 is already covered by snapshot (must be skipped)
            // - seq 101 updates an unloaded older entry (valid because snapshot.older != null) and adds live-101
            // - seq 102 appends text to live-101
            session.handleHostEvent(
                HostEventMessage.SessionPatches(
                    PatchBatch(
                        sessionId = "sess-long",
                        seq = 100,
                        patches = listOf(
                            Patch.EntryAdd(obj("""{ "id": "dup-100", "kind": "agent", "markdown": "dup", "streaming": false }""")),
                        ),
                    ),
                ),
            )
            session.handleHostEvent(
                HostEventMessage.SessionPatches(
                    PatchBatch(
                        sessionId = "sess-long",
                        seq = 101,
                        patches = listOf(
                            Patch.EntryUpdate("older-unloaded-5", obj("""{ "markdown": "old update" }""")),
                            Patch.EntryAdd(obj("""{ "id": "live-101", "kind": "agent", "markdown": "Hello", "streaming": true }""")),
                        ),
                    ),
                ),
            )
            session.handleHostEvent(
                HostEventMessage.SessionPatches(
                    PatchBatch(
                        sessionId = "sess-long",
                        seq = 102,
                        patches = listOf(Patch.EntryAppendText("live-101", " world")),
                    ),
                ),
            )

            // Must NOT have mutated stale cache or triggered a racing sessions.snapshot.
            assertEquals(listOf("stale-1"), session.state.value.entries.map { it.id })
            assertEquals(0, snapshotCalls.get())

            openGate.complete(Unit)
            yield()

            assertEquals(0, snapshotCalls.get())
            assertEquals(102, session.state.value.thread?.seq)
            assertEquals(listOf("e-100", "live-101"), session.state.value.entries.map { it.id })
            assertEquals("Hello world", (session.state.value.entries[1] as ThreadEntry.Agent).entry.markdown)
        } finally {
            host.stop()
            cache.close()
        }
    }

    @Test
    fun `coalesced early patch straddling snapshot seq publishes snapshot and triggers follow-up reload`(): Unit = runBlocking {
        val openGate = CompletableDeferred<Unit>()
        val snapshotCalls = AtomicInteger(0)
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.open" -> {
                    openGate.await()
                    buildJsonObject {
                        put("session", longSessionJson(status = "running"))
                        put(
                            "entries",
                            JsonArray(
                                listOf(
                                    obj("""{ "id": "e-100", "kind": "agent", "markdown": "at 100", "streaming": false }"""),
                                ),
                            ),
                        )
                        put("seq", 100)
                        put("older", 80)
                    }
                }
                "sessions.snapshot" -> {
                    snapshotCalls.incrementAndGet()
                    buildJsonObject {
                        put("session", longSessionJson(status = "ready"))
                        put(
                            "entries",
                            JsonArray(
                                listOf(
                                    obj("""{ "id": "e-100", "kind": "agent", "markdown": "at 100", "streaming": false }"""),
                                    obj("""{ "id": "e-102", "kind": "agent", "markdown": "at 102", "streaming": false }"""),
                                ),
                            ),
                        )
                        put("seq", 102)
                        put("older", 80)
                    }
                }
                else -> baseListsResponse(method)
            }
        }
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-long")
            session.open()
            // Coalesced batch spanning 99..102 cannot be applied cleanly onto snapshot seq=100.
            session.handleHostEvent(
                HostEventMessage.SessionPatches(
                    PatchBatch(
                        sessionId = "sess-long",
                        from = 99,
                        seq = 102,
                        patches = listOf(
                            Patch.EntryAdd(obj("""{ "id": "e-102", "kind": "agent", "markdown": "at 102", "streaming": false }""")),
                        ),
                    ),
                ),
            )

            openGate.complete(Unit)
            yield()

            assertEquals(1, snapshotCalls.get())
            assertEquals(102, session.state.value.thread?.seq)
            assertEquals(listOf("e-100", "e-102"), session.state.value.entries.map { it.id })
        } finally {
            host.stop()
        }
    }

    @Test
    fun `HostModel Resync reloads active SessionModel to deliver latest messages`(): Unit = runBlocking {
        val snapshotCalls = AtomicInteger(0)
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.open" -> buildJsonObject {
                    put("session", longSessionJson(status = "running"))
                    put(
                        "entries",
                        JsonArray(
                            listOf(
                                obj("""{ "id": "e-10", "kind": "agent", "markdown": "turn 10", "streaming": false }"""),
                            ),
                        ),
                    )
                    put("seq", 10)
                    put("older", 5)
                }
                "sessions.snapshot" -> {
                    snapshotCalls.incrementAndGet()
                    buildJsonObject {
                        put("session", longSessionJson(status = "ready"))
                        put(
                            "entries",
                            JsonArray(
                                listOf(
                                    obj("""{ "id": "e-10", "kind": "agent", "markdown": "turn 10", "streaming": false }"""),
                                    obj("""{ "id": "e-42", "kind": "agent", "markdown": "latest after outbox drop", "streaming": false }"""),
                                ),
                            ),
                        )
                        put("seq", 42)
                        put("older", 5)
                    }
                }
                else -> baseListsResponse(method)
            }
        }
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-long")
            session.open()
            yield()
            assertEquals(listOf("e-10"), session.state.value.entries.map { it.id })

            host.handleChannelMessage(ChannelMessage.Resync)
            yield()

            assertEquals(1, snapshotCalls.get())
            assertEquals(42, session.state.value.thread?.seq)
            assertEquals(listOf("e-10", "e-42"), session.state.value.entries.map { it.id })
        } finally {
            host.stop()
        }
    }

    @Test
    fun `failed open leaving stale cache retries automatically on Resumed Online`(
        @TempDir tempDir: File,
    ): Unit = runBlocking {
        val cache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val known = testKnownHost()
        seedStaleCache(cache, known.id, "sess-long", entryId = "stale-cached")

        val shouldFailOpen = AtomicBoolean(true)
        val watchCalls = AtomicInteger(0)
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.watch" -> {
                    watchCalls.incrementAndGet()
                    if (shouldFailOpen.get()) throw HostRpcException("offline", "Host is offline")
                    jsonObj("ok" to true)
                }
                "sessions.open" -> {
                    if (shouldFailOpen.get()) throw HostRpcException("offline", "Host is offline")
                    buildJsonObject {
                        put("session", longSessionJson())
                        put(
                            "entries",
                            JsonArray(
                                listOf(
                                    obj("""{ "id": "latest-200", "kind": "agent", "markdown": "fresh live message", "streaming": false }"""),
                                ),
                            ),
                        )
                        put("seq", 200)
                        put("older", 140)
                    }
                }
                else -> baseListsResponse(method)
            }
        }
        val host = HostModel(
            knownHost = known,
            channel = channel,
            deviceCache = cache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-long")
            session.open()
            yield()
            // Initial offline open leaves stale cached entry visible.
            assertEquals(listOf("stale-cached"), session.state.value.entries.map { it.id })
            assertEquals(1, watchCalls.get())

            // Host resumes existing connection; since the open session never got a live snapshot,
            // it must retry watchAndOpen and replace the stale cache.
            shouldFailOpen.set(false)
            host.handleChannelMessage(ChannelMessage.Resumed)
            host.handleChannelMessage(ChannelMessage.State(ConnectionState.Online))
            yield()

            assertEquals(2, watchCalls.get())
            assertNull(session.state.value.error)
            assertEquals(listOf("latest-200"), session.state.value.entries.map { it.id })
            assertEquals(140, session.state.value.olderCursor)
        } finally {
            host.stop()
            cache.close()
        }
    }

    @Test
    fun `ignores stale older page response after resync advances snapshot generation`(): Unit = runBlocking {
        val pageGate = CompletableDeferred<Unit>()
        val requestedBefore = AtomicInteger(-1)
        val channel = FakeHostChannel { method, params ->
            when (method) {
                "sessions.open" -> buildJsonObject {
                    put("session", longSessionJson())
                    put(
                        "entries",
                        JsonArray(
                            listOf(
                                obj("""{ "id": "e-100", "kind": "agent", "markdown": "turn 100", "streaming": false }"""),
                            ),
                        ),
                    )
                    put("seq", 100)
                    put("older", 100)
                }
                "sessions.page" -> {
                    requestedBefore.set(params.int("before") ?: -1)
                    pageGate.await()
                    buildJsonObject {
                        put(
                            "entries",
                            JsonArray(
                                listOf(
                                    obj("""{ "id": "stale-page-90", "kind": "agent", "markdown": "old page", "streaming": false }"""),
                                ),
                            ),
                        )
                        put("older", 50)
                    }
                }
                "sessions.snapshot" -> buildJsonObject {
                    put("session", longSessionJson())
                    put(
                        "entries",
                        JsonArray(
                            listOf(
                                obj("""{ "id": "e-150", "kind": "agent", "markdown": "fresh turn 150", "streaming": false }"""),
                            ),
                        ),
                    )
                    put("seq", 200)
                    put("older", 150)
                }
                else -> baseListsResponse(method)
            }
        }
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-long")
            session.open()
            yield()

            val pageJob = session.loadOlderPage()
            assertEquals(100, requestedBefore.get())
            assertTrue(session.state.value.loadingOlder)

            // Resync lands a brand new snapshot while the older page RPC is still in flight.
            host.handleChannelMessage(ChannelMessage.Resync)
            yield()
            assertEquals(listOf("e-150"), session.state.value.entries.map { it.id })
            assertEquals(150, session.state.value.olderCursor)

            // Late page completion must not prepend stale entries or roll back the cursor.
            pageGate.complete(Unit)
            pageJob?.join()
            yield()

            assertFalse(session.state.value.loadingOlder)
            assertEquals(listOf("e-150"), session.state.value.entries.map { it.id })
            assertEquals(150, session.state.value.olderCursor)
        } finally {
            host.stop()
        }
    }
}
