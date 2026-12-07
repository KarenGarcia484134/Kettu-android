package sh.kettu.android.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.ContentRef
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionBrowserTab
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.TurnRunState
import sh.kettu.kit.remote.KnownHost

class SessionSuggestionAndBrowserTabsModelTest {

    private class FakeChannel(
        private val onSnapshot: suspend () -> JsonElement,
        private val onPrompt: suspend (JsonObject) -> JsonElement? = { JsonNull },
        private val onQueue: suspend (JsonObject) -> JsonElement? = { jsonObj("id" to "q-1") },
        private val onBrowserTabs: suspend () -> JsonElement = { jsonObj("tabs" to JsonArray(emptyList())) },
    ) : HostChannel {
        val eventsFlow = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = eventsFlow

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
            "browser.tabs" -> onBrowserTabs()
            "sessions.prompt" -> onPrompt(params)
            "sessions.queue" -> onQueue(params)
            else -> JsonNull
        }
    }

    private fun testKnownHost(): KnownHost = KnownHost(
        name = "Studio Mac",
        publicKey = ByteArray(32) { (it + 55).toByte() },
        platform = "darwin",
        version = "0.1.51",
    )

    private fun makeSnapshot(
        id: String = "s1",
        status: String = "ready",
        suggestion: String? = null,
        waitingBackground: Boolean? = null,
    ): JsonObject {
        val session = buildJsonObject {
            put("id", id)
            put("agentId", "claude-code")
            put("projectPath", "/work/app")
            put("status", status)
            put("createdAt", 1000.0)
            put("updatedAt", 1000.0)
            if (suggestion != null) put("suggestion", suggestion)
            if (waitingBackground != null) put("waitingBackground", waitingBackground)
        }
        return jsonObj(
            "session" to session,
            "entries" to JsonArray(emptyList()),
            "seq" to 1,
        )
    }

    @Test
    fun `sendSuggestion holds suggestion during flight and restores on failure`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var shouldFail = true
        val channel = FakeChannel(
            onSnapshot = { makeSnapshot(suggestion = "Run the Gradle tests") },
            onPrompt = {
                gate.await()
                if (shouldFail) throw HostRpcException("rpc_error", "Network hiccup")
                JsonNull
            },
        )
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            app = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val model = host.sessionModel("s1")
        model.open()

        assertEquals("Run the Gradle tests", model.state.value.activeSuggestion)

        // Start sending suggestion: must hide optimistically while RPC is in flight.
        model.sendSuggestion("Run the Gradle tests")
        assertNull(model.state.value.activeSuggestion)
        assertTrue(model.state.value.suggestionHoldingSend)

        // Fail RPC -> suggestion must restore cleanly!
        gate.complete(Unit)
        assertEquals("Run the Gradle tests", model.state.value.activeSuggestion)
        assertFalse(model.state.value.suggestionHoldingSend)

        // Now dismiss explicitly -> stays hidden.
        model.dismissSuggestion()
        assertNull(model.state.value.activeSuggestion)
        host.stop()
    }

    @Test
    fun `waitingBackground keeps UI idle while routing outgoing sends through queue`() = runBlocking {
        var queuedCalled = false
        var promptCalled = false
        val channel = FakeChannel(
            onSnapshot = { makeSnapshot(status = "running", waitingBackground = true) },
            onPrompt = {
                promptCalled = true
                JsonNull
            },
            onQueue = {
                queuedCalled = true
                jsonObj("id" to "q-bg")
            },
        )
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            app = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val model = host.sessionModel("s1")
        model.open()

        assertTrue(model.state.value.isWaitingBackground)
        assertFalse(model.state.value.isRunning)
        assertTrue(model.state.value.shouldQueueDelivery)
        assertEquals(TurnRunState.WAITING_BACKGROUND, model.state.value.turnRunState)

        model.updateDraft("Check status")
        model.send()
        assertTrue(queuedCalled)
        assertFalse(promptCalled)
        host.stop()
    }

    @Test
    fun `browser tabs event and referenceBrowserTab attach ContentRef Page in prompt payload`() = runBlocking {
        var capturedContent: JsonArray? = null
        val channel = FakeChannel(
            onSnapshot = { makeSnapshot() },
            onPrompt = { params ->
                capturedContent = params["content"]?.jsonArray
                JsonNull
            },
        )
        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            app = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val model = host.sessionModel("s1")
        model.open()

        // Emit live browser.tabs event from host
        val tabsPayload = buildJsonObject {
            put("type", "browser.tabs")
            put("sessionId", "s1")
            put(
                "tabs",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "tab-a1b2c3d4e5")
                            put("url", "https://kettu.sh/docs")
                            put("title", "Kettu Docs")
                            put("active", true)
                            put("opener", "user")
                        },
                    )
                },
            )
        }
        channel.eventsFlow.emit(HostEvent(name = "browser.tabs", payload = tabsPayload))

        val listed = host.state.value.browserTabsBySession["s1"].orEmpty()
        assertEquals(1, listed.size)
        val tab: SessionBrowserTab = listed.first()
        assertEquals("Kettu Docs", tab.displayName)
        assertEquals("@page:a1b2c3d4", tab.mentionToken)

        model.referenceBrowserTab(tab)
        assertEquals("@page:a1b2c3d4 ", model.state.value.draft)
        assertEquals(listOf(ContentRef.Page(tabId = "tab-a1b2c3d4e5", name = "Kettu Docs")), model.state.value.pendingPages)

        model.send()
        val sent = capturedContent!!
        assertEquals(2, sent.size)
        val pageRefJson = sent[1].jsonObject["ref"]!!.jsonObject
        assertEquals("page", (pageRefJson["kind"] as? JsonPrimitive)?.contentOrNull)
        assertEquals("tab-a1b2c3d4e5", (pageRefJson["tabId"] as? JsonPrimitive)?.contentOrNull)
        assertEquals("Kettu Docs", (pageRefJson["name"] as? JsonPrimitive)?.contentOrNull)
        host.stop()
    }
}
