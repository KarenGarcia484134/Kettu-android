package sh.kettu.android.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.remote.ChannelMessage
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.ConnectionFailure
import sh.kettu.kit.remote.ConnectionState
import sh.kettu.kit.remote.KnownHost
import sh.kettu.kit.remote.RelayProblem
import java.util.concurrent.atomic.AtomicInteger

/**
 * Verifies reconnection state handling, failure notice localization (English + zh-Hans),
 * stale error cleanup, and active SessionModel re-subscription on fresh reconnects.
 */
class HostReconnectUiTest {

    private class FakeHostChannel(
        private val rpcHandler: suspend (method: String, params: JsonObject) -> JsonElement?,
    ) : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = _events

        override suspend fun request(method: String, params: JsonObject): JsonElement? =
            rpcHandler(method, params)
    }

    private fun testKnownHost(): KnownHost = KnownHost(
        name = "Work Mac",
        publicKey = ByteArray(32) { (it + 3).toByte() },
        platform = "darwin",
        version = "0.1.25",
    )

    @Test
    fun `HostModel replaces stale closingReason and failureReason across connection state transitions`(): Unit = runBlocking {
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(emptyList<SessionSummary>())
                "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                else -> null
            }
        }
        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            // 1. Initial host closing reason.
            hostModel.handleChannelMessage(
                ChannelMessage.State(ConnectionState.Failed(reason = ClosingReason.REMOTE_OFF)),
            )
            assertEquals(ClosingReason.REMOTE_OFF, hostModel.state.value.closingReason)
            assertTrue(hostModel.state.value.canRetry)

            // 2. Subsequent network/relay failure must clear stale REMOTE_OFF instead of keeping it.
            hostModel.handleChannelMessage(
                ChannelMessage.State(
                    ConnectionState.Failed(
                        reason = null,
                        problem = RelayProblem.UNREACHABLE,
                        failure = ConnectionFailure.TOKEN_REFRESH_FAILED,
                    ),
                ),
            )
            assertNull(hostModel.state.value.closingReason)
            assertEquals(RelayProblem.UNREACHABLE, hostModel.state.value.missedProblem)
            assertEquals(ConnectionFailure.TOKEN_REFRESH_FAILED, hostModel.state.value.failureReason)

            // 3. Offline clears failureReason and sets HOST_OFFLINE.
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Offline(sinceMs = 1234L)))
            assertNull(hostModel.state.value.closingReason)
            assertNull(hostModel.state.value.failureReason)
            assertEquals(RelayProblem.HOST_OFFLINE, hostModel.state.value.missedProblem)

            // 4. Online clears all diagnostic fields.
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Online))
            assertNull(hostModel.state.value.closingReason)
            assertNull(hostModel.state.value.failureReason)
            assertNull(hostModel.state.value.missedProblem)
            assertFalse(hostModel.state.value.canRetry)

            // 5. REMOVED disables manual retry.
            hostModel.handleChannelMessage(
                ChannelMessage.State(ConnectionState.Failed(reason = ClosingReason.REMOVED)),
            )
            assertFalse(hostModel.state.value.canRetry)
        } finally {
            hostModel.stop()
        }
    }

    @Test
    fun `displayNotice produces clear localized messages for every ClosingReason and ConnectionFailure`() {
        val prevLocale = KettuStrings.currentLocale
        try {
            for (reason in ClosingReason.entries) {
                val ui = HostUiState(
                    id = "h1",
                    name = "MacBook",
                    linkVisual = HostLinkVisual.Failed,
                    closingReason = reason,
                )
                KettuStrings.currentLocale = "en"
                val en = ui.displayNotice()
                assertNotNull(en, "Missing English notice for ClosingReason.$reason")
                assertTrue(en!!.isNotBlank())

                KettuStrings.currentLocale = "zh-CN"
                val zh = ui.displayNotice()
                assertNotNull(zh, "Missing zh-Hans notice for ClosingReason.$reason")
                assertNotEquals(en, zh, "Expected Simplified Chinese translation for ClosingReason.$reason")
            }

            for (failure in ConnectionFailure.entries) {
                val ui = HostUiState(
                    id = "h1",
                    name = "MacBook",
                    linkVisual = HostLinkVisual.Failed,
                    missedProblem = if (failure == ConnectionFailure.RELAY_UNREACHABLE) RelayProblem.UNREACHABLE else null,
                    failureReason = failure,
                )
                KettuStrings.currentLocale = "en"
                val en = ui.displayNotice()
                assertNotNull(en, "Missing English notice for ConnectionFailure.$failure")
                assertTrue(en!!.isNotBlank())

                KettuStrings.currentLocale = "zh-CN"
                val zh = ui.displayNotice()
                assertNotNull(zh, "Missing zh-Hans notice for ConnectionFailure.$failure")
                assertNotEquals(en, zh, "Expected Simplified Chinese translation for ConnectionFailure.$failure")
            }

            // Self-hosted relay TLS pin mismatch includes the custom relay host name.
            val ownRelayPinUi = HostUiState(
                id = "h2",
                name = "Linux Box",
                linkVisual = HostLinkVisual.Failed,
                ownRelay = "https://relay.home.example",
                ownRelayName = "relay.home.example",
                failureReason = ConnectionFailure.TLS_PIN_MISMATCH,
            )
            KettuStrings.currentLocale = "en"
            assertTrue(ownRelayPinUi.displayNotice()!!.contains("relay.home.example"))
            KettuStrings.currentLocale = "zh-CN"
            val zhOwn = ownRelayPinUi.displayNotice()!!
            assertTrue(zhOwn.contains("relay.home.example"))
            assertTrue(zhOwn.contains("证书指纹"))
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun `active SessionModel re-watches and refreshes snapshot after non-resumed host reconnect`(): Unit = runBlocking {
        val watchCalls = AtomicInteger(0)
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(emptyList<SessionSummary>())
                "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "sessions.watch" -> {
                    watchCalls.incrementAndGet()
                    jsonObj("ok" to true)
                }
                "sessions.open" -> jsonObj(
                    "session" to jsonObj(
                        "id" to "sess-1",
                        "agentId" to "claude-code",
                        "projectPath" to "/work/app",
                        "status" to "ready",
                        "createdAt" to 1000.0,
                        "updatedAt" to 2000.0,
                    ),
                    "entries" to kotlinx.serialization.json.JsonArray(emptyList()),
                    "seq" to watchCalls.get(),
                )
                else -> null
            }
        }
        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = hostModel.sessionModel("sess-1")
            session.open()
            yield()
            assertEquals(1, watchCalls.get())

            // Resumed reconnect preserves existing host subscription -> no redundant re-watch.
            hostModel.handleChannelMessage(ChannelMessage.Resumed)
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Online))
            yield()
            assertEquals(1, watchCalls.get())

            // Non-resumed reconnect (fresh host session) must re-watch the active session.
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Reconnecting))
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Online))
            yield()
            assertEquals(2, watchCalls.get())

            // Closed session should not re-watch on subsequent reconnects.
            session.close()
            yield()
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Reconnecting))
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Online))
            yield()
            assertEquals(2, watchCalls.get())
        } finally {
            hostModel.stop()
        }
    }

    @Test
    fun `leaving a session while it opens still unwatches it`(): Unit = runBlocking {
        val opened = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val channel = FakeHostChannel { method, _ ->
            calls += method
            when (method) {
                "sessions.watch", "sessions.unwatch" -> jsonObj("ok" to true)
                "sessions.open" -> {
                    opened.await()
                    jsonObj(
                        "session" to jsonObj("id" to "sess-1", "agentId" to "claude-code", "status" to "ready"),
                        "entries" to kotlinx.serialization.json.JsonArray(emptyList()),
                        "seq" to 1,
                    )
                }
                else -> null
            }
        }
        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = hostModel.sessionModel("sess-1")
            session.open()
            session.close()
            opened.complete(Unit)
            yield()
            val watchCalls = setOf("sessions.watch", "sessions.open", "sessions.unwatch")
            assertEquals(listOf("sessions.watch", "sessions.open", "sessions.unwatch"), calls.filter { it in watchCalls })

            // The open that finished after leaving leaves nothing watched to restore on a fresh reconnect.
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Reconnecting))
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Online))
            yield()
            assertEquals(1, calls.count { it == "sessions.watch" })
        } finally {
            hostModel.stop()
        }
    }
}
