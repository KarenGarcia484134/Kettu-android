package sh.kettu.android.ui.newsession

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostModel
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.str
import sh.kettu.kit.model.ActiveSpeed
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.ConfigOption
import sh.kettu.kit.model.ConfigValue
import sh.kettu.kit.model.PreparedInfo
import sh.kettu.kit.model.SessionSnapshot
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.SessionView
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.model.activeSpeed
import sh.kettu.kit.model.modelConfigSelects
import sh.kettu.kit.model.startValues
import sh.kettu.kit.model.switches
import sh.kettu.kit.remote.KnownHost

/**
 * End-to-end unit tests for Codex speed / service-tier discovery, model-switch option refreshes,
 * prepared-session adoption/disposal, and in-session consistency on Android.
 */
class NewSessionCodexSpeedFlowTest {

    private class FakeHostChannel(
        private val handler: suspend (method: String, params: JsonObject, emit: suspend (HostEvent) -> Unit) -> JsonElement?,
    ) : HostChannel {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        private val _events = MutableSharedFlow<HostEvent>(extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = _events

        suspend fun emit(name: String, payload: JsonElement) {
            _events.emit(HostEvent(name = name, payload = payload))
        }

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            calls += method to params
            return handler(method, params) { event -> _events.emit(event) }
        }

        override suspend fun request(
            method: String,
            params: JsonObject,
            binaryUploads: Map<String, ByteArray>,
        ): JsonElement? = request(method, params)
    }

    private fun knownHost() = KnownHost(
        name = "Studio Mac",
        publicKey = ByteArray(32) { (it + 7).toByte() },
        platform = "darwin",
        version = "0.1.42",
    )

    private fun codexConfig(
        model: String,
        effort: String = "medium",
        speedOption: ConfigOption? = null,
    ): List<ConfigOption> = buildList {
        add(
            ConfigOption(
                id = "mode",
                name = "Mode",
                category = ConfigOption.Category.MODE,
                type = "select",
                value = ConfigValue.Text("agent"),
                choices = listOf(
                    ConfigOption.Choice("read-only", "Read-only"),
                    ConfigOption.Choice("agent", "Auto review"),
                ),
            ),
        )
        add(
            ConfigOption(
                id = "model",
                name = "Model",
                category = ConfigOption.Category.MODEL,
                type = "select",
                value = ConfigValue.Text(model),
                choices = listOf(
                    ConfigOption.Choice("deepseek-v4.1-flash", "DeepSeek V4.1 Flash 1017"),
                    ConfigOption.Choice("gpt-5.4", "GPT-5.4"),
                    ConfigOption.Choice("gpt-5.3-fast-only", "GPT-5.3"),
                ),
            ),
        )
        add(
            ConfigOption(
                id = "reasoning_effort",
                name = "Reasoning effort",
                category = ConfigOption.Category.THOUGHT_LEVEL,
                type = "select",
                value = ConfigValue.Text(effort),
                choices = listOf(
                    ConfigOption.Choice("low", "Low"),
                    ConfigOption.Choice("medium", "Medium"),
                    ConfigOption.Choice("high", "High"),
                ),
            ),
        )
        if (speedOption != null) add(speedOption)
    }

    private fun multiTierSpeed(tier: String = "default") = ConfigOption(
        id = "service-tier",
        name = "Speed",
        description = "Processing speed tier for the session",
        category = ConfigOption.Category.MODEL_CONFIG,
        type = "select",
        value = ConfigValue.Text(tier),
        choices = listOf(
            ConfigOption.Choice("default", "Standard", "Standard speed and usage"),
            ConfigOption.Choice("priority", "Fast", "1.5x speed, more usage"),
            ConfigOption.Choice("ultrafast", "Ultrafast", "Fastest available responses"),
        ),
    )

    private fun singleFastToggle(enabled: Boolean = false) = ConfigOption(
        id = "fast-mode",
        name = "Fast mode",
        description = "1.5x speed, more usage",
        category = ConfigOption.Category.MODEL_CONFIG,
        type = "boolean",
        value = ConfigValue.Bool(enabled),
    )

    private fun preparedSummary(
        id: String,
        config: List<ConfigOption>,
        openedAt: Double = 1_000.0,
    ) = SessionSummary(
        id = id,
        agentId = "codex",
        projectPath = "/work/app",
        status = SessionStatus.READY,
        prepared = PreparedInfo(config = config, openedAt = openedAt),
    )

    private fun summaryEventPayload(summary: SessionSummary): JsonElement = buildJsonObject {
        put("type", "session.summary")
        put("summary", KettuJson.encodeToJsonElement(summary))
    }

    @Test
    fun `switching from a model without speed tiers to a Codex model with service-tier refreshes speed picker and passes it on create`() = runBlocking {
        var currentModel = "deepseek-v4.1-flash"
        var currentTier = "default"
        fun liveConfig(): List<ConfigOption> = when (currentModel) {
            "gpt-5.4" -> codexConfig(model = currentModel, speedOption = multiTierSpeed(currentTier))
            "gpt-5.3-fast-only" -> codexConfig(
                model = currentModel,
                speedOption = singleFastToggle(enabled = currentTier == "priority"),
            )
            else -> codexConfig(model = currentModel, speedOption = null)
        }

        val cachedAgentOptions = listOf(
            AgentOptions(
                agentId = "codex",
                config = codexConfig(model = "deepseek-v4.1-flash", speedOption = null),
                observedAt = 1.0,
            ),
        )

        val channel = FakeHostChannel { method, params, emit ->
            when (method) {
                "sessions.list" -> KettuJson.parseToJsonElement("[]")
                "projects.list" -> KettuJson.parseToJsonElement("[]")
                "agents.status" -> KettuJson.parseToJsonElement("[]")
                "agents.options" -> KettuJson.encodeToJsonElement(cachedAgentOptions)
                "tasks.list" -> KettuJson.parseToJsonElement("[]")
                "bots.list" -> KettuJson.parseToJsonElement("""{"bots":[],"requests":[],"channels":[]}""")
                "sessions.prepare" -> {
                    val summary = preparedSummary("prep-codex-1", liveConfig())
                    emit(HostEvent("session.summary", summaryEventPayload(summary)))
                    KettuJson.encodeToJsonElement(summary)
                }
                "sessions.setConfigOption" -> {
                    when (params.str("optionId")) {
                        "model" -> currentModel = params.str("value") ?: currentModel
                        "service-tier" -> currentTier = params.str("value") ?: currentTier
                        "fast-mode" -> currentTier = if (params["value"] == JsonPrimitive(true)) "priority" else "default"
                    }
                    val updated = preparedSummary("prep-codex-1", liveConfig(), openedAt = 1_000.0)
                    emit(HostEvent("session.summary", summaryEventPayload(updated)))
                    buildJsonObject { put("ok", true) }
                }
                "sessions.create" -> {
                    KettuJson.encodeToJsonElement(
                        SessionSummary(
                            id = params.str("preparedId") ?: "created-1",
                            agentId = "codex",
                            projectPath = "/work/app",
                            status = SessionStatus.RUNNING,
                        ),
                    )
                }
                "sessions.discard" -> buildJsonObject { put("ok", true) }
                else -> buildJsonObject { put("ok", true) }
            }
        }

        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = NewSessionPreparedSessionController(uiScope)

        try {
            host.refreshAll()
            controller.syncTarget(
                host = host,
                agentId = "codex",
                projectPath = "/work/app",
                isOnline = true,
                connectionEpoch = host.state.value.connectionEpoch,
            )

            val expectedKey = newSessionStartKey(host.id, "codex", "/work/app")
            fun currentOptions(): List<ConfigOption> = resolveNewSessionOptions(
                prepared = host.state.value.prepared,
                preparedForKey = controller.state.value.preparedForKey,
                expectedKey = expectedKey,
                agentId = "codex",
                agentOptions = host.state.value.agentOptions,
                picks = controller.state.value.optionPicks,
            )

            // 1. Initially on DeepSeek (no speed tiers): no speed picker and clear unavailable explanation.
            val initial = currentOptions()
            assertTrue(initial.modelConfigSelects().isEmpty())
            assertTrue(initial.switches().isEmpty())
            assertTrue(
                shouldShowCodexSpeedUnavailableNotice(
                    agentId = "codex",
                    options = initial,
                    isOnline = true,
                    loadingOptions = controller.state.value.isRefreshingOptions,
                ),
            )

            // 2. Switch model to GPT-5.4: host updates prepared.config with independent `service-tier`.
            controller.pickOption(host, "codex", "model", ConfigValue.Text("gpt-5.4"))
            controller.awaitSettled()

            val afterSwitchToGpt = currentOptions()
            assertEquals(listOf("service-tier"), afterSwitchToGpt.modelConfigSelects().map { it.id })
            assertTrue(afterSwitchToGpt.first { it.id == "service-tier" }.isSpeedSelect)
            assertFalse(
                shouldShowCodexSpeedUnavailableNotice(
                    agentId = "codex",
                    options = afterSwitchToGpt,
                    isOnline = true,
                    loadingOptions = controller.state.value.isRefreshingOptions,
                ),
            )

            // 3. Pick Fast (`priority`), then switch to a Fast-only model (`gpt-5.3-fast-only`):
            // host exposes boolean `fast-mode = true` and preserves the accelerated tier.
            controller.pickOption(host, "codex", "service-tier", ConfigValue.Text("priority"))
            controller.awaitSettled()
            assertEquals(
                ActiveSpeed(ActiveSpeed.Tier.FAST, "Fast", isSelect = true),
                currentOptions().activeSpeed(),
            )

            controller.pickOption(host, "codex", "model", ConfigValue.Text("gpt-5.3-fast-only"))
            controller.awaitSettled()
            val afterFastOnly = currentOptions()
            assertTrue(afterFastOnly.modelConfigSelects().isEmpty())
            assertEquals(listOf("fast-mode"), afterFastOnly.switches().map { it.id })
            assertEquals(ConfigValue.Bool(true), afterFastOnly.switches().single().value)
            assertEquals(
                ActiveSpeed(ActiveSpeed.Tier.FAST, "Fast mode", isSelect = false),
                afterFastOnly.activeSpeed(),
            )

            // 4. Switch back to GPT-5.4 and choose Ultrafast, then create the session.
            controller.pickOption(host, "codex", "model", ConfigValue.Text("gpt-5.4"))
            controller.awaitSettled()
            controller.pickOption(host, "codex", "service-tier", ConfigValue.Text("ultrafast"))
            controller.awaitSettled()

            val finalOptions = currentOptions()
            assertEquals(
                ActiveSpeed(ActiveSpeed.Tier.ULTRAFAST, "Ultrafast", isSelect = true),
                finalOptions.activeSpeed(),
            )

            val startOpts = finalOptions.startValues(controller.state.value.optionPicks)
            assertEquals(ConfigValue.Text("gpt-5.4"), startOpts["model"])
            assertEquals(ConfigValue.Text("ultrafast"), startOpts["service-tier"])
            assertEquals(ConfigValue.Text("medium"), startOpts["reasoning_effort"])

            val preparedId = controller.state.value.matchedPreparedId(expectedKey)
            assertEquals("prep-codex-1", preparedId)

            val created = host.client.createSession(
                agentId = "codex",
                projectPath = "/work/app",
                options = startOpts,
                prompt = listOf(UserContent.Text("Ship it")),
                preparedId = preparedId,
            )
            controller.markAdopted(host, created.id)
            controller.dispose()

            // Adopted prepared session must NOT be discarded when leaving New Session.
            assertTrue(channel.calls.none { it.first == "sessions.discard" })
            val createCall = channel.calls.last { it.first == "sessions.create" }
            assertEquals("prep-codex-1", createCall.second.str("preparedId"))
            val sentOptions = createCall.second["options"] as JsonObject
            assertEquals(JsonPrimitive("ultrafast"), sentOptions["service-tier"])
        } finally {
            controller.dispose()
            uiScope.cancel()
            host.stop()
        }
    }

    @Test
    fun `picks made while sessions prepare is in flight flush in dependency order and discard on leave`() = runBlocking {
        val prepareGate = CompletableDeferred<Unit>()
        val setOrder = mutableListOf<Pair<String, String>>()

        val channel = FakeHostChannel { method, params, emit ->
            when (method) {
                "sessions.prepare" -> {
                    prepareGate.await()
                    val summary = preparedSummary(
                        "prep-slow",
                        codexConfig(model = "gpt-5.4", speedOption = multiTierSpeed("default")),
                    )
                    emit(HostEvent("session.summary", summaryEventPayload(summary)))
                    KettuJson.encodeToJsonElement(summary)
                }
                "sessions.setConfigOption" -> {
                    setOrder += (params.str("optionId").orEmpty() to params["value"].toString())
                    buildJsonObject { put("ok", true) }
                }
                "sessions.discard" -> buildJsonObject { put("ok", true) }
                else -> buildJsonObject { put("ok", true) }
            }
        }

        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = NewSessionPreparedSessionController(uiScope)

        try {
            controller.syncTarget(
                host = host,
                agentId = "codex",
                projectPath = "/work/app",
                isOnline = true,
                connectionEpoch = host.state.value.connectionEpoch,
            )
            assertTrue(controller.state.value.preparing)

            // User picks mode, speed tier, and model before `sessions.prepare` returns.
            controller.pickOption(host, "codex", "mode", ConfigValue.Text("read-only"))
            controller.pickOption(host, "codex", "service-tier", ConfigValue.Text("ultrafast"))
            controller.pickOption(host, "codex", "model", ConfigValue.Text("gpt-5.4"))

            prepareGate.complete(Unit)
            controller.awaitSettled()

            assertFalse(controller.state.value.preparing)
            assertEquals(
                listOf("model", "service-tier", "mode"),
                setOrder.map { it.first },
            )

            // Disposing without creating discards the prepared session cleanly.
            controller.dispose()
            val discardCall = channel.calls.lastOrNull { it.first == "sessions.discard" }
            assertNotNull(discardCall)
            assertEquals("prep-slow", discardCall!!.second.str("sessionId"))
        } finally {
            controller.dispose()
            uiScope.cancel()
            host.stop()
        }
    }

    @Test
    fun `existing SessionModel refreshes service-tier after model switch and clears stale peer speed picks`() = runBlocking {
        var currentModel = "deepseek-v4.1-flash"
        var currentTier = "default"
        fun currentSnapshot(): SessionSnapshot {
            val config = if (currentModel == "gpt-5.4") {
                codexConfig(model = "gpt-5.4", speedOption = multiTierSpeed(currentTier))
            } else {
                codexConfig(model = currentModel, speedOption = null)
            }
            return SessionSnapshot(
                session = KettuJson.encodeToJsonElement(
                    SessionView(
                        id = "sess-codex",
                        agentId = "codex",
                        projectPath = "/work/app",
                        status = SessionStatus.READY,
                        config = config,
                    ),
                ).jsonObject,
                seq = 1,
                entries = emptyList(),
            )
        }

        val channel = FakeHostChannel { method, params, _ ->
            when (method) {
                "sessions.watch" -> buildJsonObject { put("ok", true) }
                "sessions.open", "sessions.snapshot" -> KettuJson.encodeToJsonElement(currentSnapshot())
                "sessions.requests" -> KettuJson.parseToJsonElement("""{"entries":[]}""")
                "sessions.setConfigOption" -> {
                    when (params.str("optionId")) {
                        "model" -> currentModel = params.str("value") ?: currentModel
                        "service-tier" -> currentTier = params.str("value") ?: currentTier
                    }
                    buildJsonObject { put("ok", true) }
                }
                else -> buildJsonObject { put("ok", true) }
            }
        }

        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-codex")
            session.open()

            // Before switch: no speed option on DeepSeek.
            assertTrue(session.state.value.configOptions.modelConfigSelects().isEmpty())

            // Switch to GPT-5.4: snapshot refreshes with `service-tier`.
            session.setConfigOption("model", ConfigValue.Text("gpt-5.4"))
            assertEquals(listOf("service-tier"), session.state.value.configOptions.modelConfigSelects().map { it.id })
            assertNull(session.state.value.configOptions.activeSpeed())

            // Pick Ultrafast on the existing session.
            session.setConfigOption("service-tier", ConfigValue.Text("ultrafast"))
            assertEquals(
                ActiveSpeed(ActiveSpeed.Tier.ULTRAFAST, "Ultrafast", isSelect = true),
                session.state.value.configOptions.activeSpeed(),
            )
            assertTrue(session.state.value.pendingConfigPicks.isEmpty())
        } finally {
            host.stop()
        }
    }

    @Test
    fun `sheet ordering places speed options beside reasoning effort and unavailable notice scopes to Codex only`() {
        val shuffled = listOf(
            multiTierSpeed("priority"),
            ConfigOption(
                id = "mode",
                name = "Mode",
                category = ConfigOption.Category.MODE,
                type = "select",
                value = ConfigValue.Text("agent"),
                choices = listOf(ConfigOption.Choice("agent", "Auto")),
            ),
            ConfigOption(
                id = "model",
                name = "Model",
                category = ConfigOption.Category.MODEL,
                type = "select",
                value = ConfigValue.Text("gpt-5.4"),
                choices = listOf(ConfigOption.Choice("gpt-5.4", "GPT-5.4")),
            ),
            ConfigOption(
                id = "reasoning_effort",
                name = "Reasoning effort",
                category = ConfigOption.Category.THOUGHT_LEVEL,
                type = "select",
                value = ConfigValue.Text("high"),
                choices = listOf(ConfigOption.Choice("high", "High")),
            ),
        )
        assertEquals(
            listOf("mode", "model", "reasoning_effort", "service-tier"),
            orderNewSessionOptionsForSheet(shuffled).map { it.id },
        )

        val noSpeed = codexConfig(model = "deepseek-v4.1-flash", speedOption = null)
        assertTrue(shouldShowCodexSpeedUnavailableNotice("codex", noSpeed, isOnline = true, loadingOptions = false))
        assertTrue(shouldShowCodexSpeedUnavailableNotice("codex~plus", noSpeed, isOnline = true, loadingOptions = false))
        assertFalse(shouldShowCodexSpeedUnavailableNotice("codex", noSpeed, isOnline = true, loadingOptions = true))
        assertFalse(shouldShowCodexSpeedUnavailableNotice("codex", noSpeed, isOnline = false, loadingOptions = false))
        assertFalse(shouldShowCodexSpeedUnavailableNotice("claude-code", noSpeed, isOnline = true, loadingOptions = false))
    }
}
