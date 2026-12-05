package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
import sh.kettu.kit.model.BotAvatar
import sh.kettu.kit.model.BotAvatarPalette
import sh.kettu.kit.model.BotAvatarPreset
import sh.kettu.kit.model.BotChangeEntry
import sh.kettu.kit.model.BotChanges
import sh.kettu.kit.model.BotChannelBinding
import sh.kettu.kit.model.BotChannelCapabilities
import sh.kettu.kit.model.BotChannelConfig
import sh.kettu.kit.model.BotChannelConnectionState
import sh.kettu.kit.model.BotChannelView
import sh.kettu.kit.model.BotDraft
import sh.kettu.kit.model.BotHostProject
import sh.kettu.kit.model.BotHostTarget
import sh.kettu.kit.model.BotRequest
import sh.kettu.kit.model.BotRequestSource
import sh.kettu.kit.model.BotRequestSourceKind
import sh.kettu.kit.model.BotRequestStatus
import sh.kettu.kit.model.BotSessionRef
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.DeviceCache
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.remote.KnownHost
import java.io.File

/**
 * Verifies HostModel Bot synchronization, pure plugin-based Bot channel actions and events,
 * D9 Home/Archive filtering, session detachment, and graceful degradation on older hosts.
 */
class BotSyncTest {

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

    private fun testKnownHost(): KnownHost = KnownHost(
        name = "Test Mac",
        publicKey = ByteArray(32) { (it + 3).toByte() },
        platform = "darwin",
        version = "0.1.31",
    )

    private fun sampleSession(
        id: String,
        origin: SessionOrigin = SessionOrigin.USER,
        bot: BotSessionRef? = null,
        archivedAt: Double? = null,
        permissionCount: Int = 0,
        projectPath: String = "/work/kettu",
    ): SessionSummary = SessionSummary(
        id = id,
        agentId = "claude-code",
        projectPath = projectPath,
        title = "Session $id",
        status = SessionStatus.READY,
        origin = origin,
        bot = bot,
        archivedAt = archivedAt,
        permissionCount = permissionCount,
        createdAt = 1000.0,
        updatedAt = 2000.0,
    )

    private fun sampleBot(
        id: String = "bot-1",
        name: String = "Release Bot",
        handle: String = "release",
        paused: Boolean = false,
        needsYouCount: Int = 0,
        activeCount: Int = 0,
        updatedAt: Double = 2000.0,
        channels: Map<String, BotChannelBinding>? = null,
    ): BotView = BotView(
        id = id,
        name = name,
        handle = handle,
        description = "Coordinates releases",
        avatar = BotAvatar.Preset(BotAvatarPreset.Architect, BotAvatarPalette.FOX),
        agentId = "claude-code",
        channels = channels,
        paused = paused,
        needsYouCount = needsYouCount,
        activeCount = activeCount,
        createdAt = 1000.0,
        updatedAt = updatedAt,
    )

    private fun samplePluginChannel(
        channelKey: String = "plugin:bridge:main",
        shortLabel: String = "BR",
        enabled: Boolean = true,
        defaultBotId: String? = null,
        state: BotChannelConnectionState = BotChannelConnectionState.CONNECTED,
    ): BotChannelView = BotChannelView(
        channelKey = channelKey,
        pluginId = "bridge",
        pluginName = "bridge",
        pluginTitle = "Bridge Plugin",
        channelId = "main",
        title = mapOf("en" to "Bridge Channel", "zh-CN" to "桥接渠道"),
        shortLabel = shortLabel,
        capabilities = BotChannelCapabilities(
            direct = true,
            group = true,
            pairing = true,
            replyModes = listOf("summary", "full"),
            scopes = true,
        ),
        howToAsk = "@{{handle}} <task>",
        config = BotChannelConfig(enabled = enabled, defaultBotId = defaultBotId),
        state = state,
    )

    @Test
    fun `older host returning unknown_method for bots list degrades to zero bots cleanly`(@TempDir tempDir: File) = runBlocking {
        val cache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(listOf(sampleSession("u1")))
                "projects.list" -> KettuJson.encodeToJsonElement(listOf(Project("/work/kettu", "kettu", lastOpenedAt = 1000.0)))
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "bots.list" -> throw HostRpcException("unknown_method", "Unknown method: bots.list")
                else -> null
            }
        }
        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = cache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            assertTrue(hostModel.state.value.loaded)
            assertTrue(hostModel.state.value.bots.isEmpty())
            assertTrue(hostModel.state.value.botRequests.isEmpty())
            assertTrue(hostModel.state.value.botChannels.isEmpty())
            assertEquals(listOf("u1"), hostModel.state.value.visibleSessions.map { it.id })
        } finally {
            hostModel.stop()
            cache.close()
        }
    }

    @Test
    fun `D9 home tree hides bot_main and active bot_work while keeping archived bot_work and waiting count`(@TempDir tempDir: File) = runBlocking {
        val cache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val botRef = BotSessionRef(
            botId = "bot-1",
            botName = "Release Bot",
            botHandle = "release",
            sourceKind = BotRequestSourceKind.Channel,
            channelShortLabel = "BR",
        )
        val sessions = listOf(
            sampleSession("user-1", origin = SessionOrigin.USER),
            sampleSession("bot-main-1", origin = SessionOrigin.BOT_MAIN, bot = botRef),
            sampleSession("bot-work-active", origin = SessionOrigin.BOT_WORK, bot = botRef, permissionCount = 2),
            sampleSession("bot-work-archived", origin = SessionOrigin.BOT_WORK, bot = botRef, archivedAt = 5000.0),
            sampleSession("bot-main-archived", origin = SessionOrigin.BOT_MAIN, bot = botRef, archivedAt = 6000.0),
        )
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(sessions)
                "projects.list" -> KettuJson.encodeToJsonElement(listOf(Project("/work/kettu", "kettu", lastOpenedAt = 1000.0)))
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "bots.list" -> buildJsonObject {
                    put("bots", KettuJson.encodeToJsonElement(listOf(sampleBot(needsYouCount = 1))))
                    put("requests", KettuJson.encodeToJsonElement(emptyList<BotRequest>()))
                    put("channels", KettuJson.encodeToJsonElement(listOf(samplePluginChannel())))
                }
                else -> null
            }
        }
        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = cache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val state = hostModel.state.value
            val tree = buildHostHomeTree(hostModel, state)
            val projectGroups = buildHomeProjectGroups(state, tree, projectFilter = null)

            // Normal Home tree & project groups contain only regular user sessions.
            assertEquals(listOf("user-1"), tree.mapNotNull { it.session?.id })
            assertEquals(listOf("user-1"), projectGroups.flatMap { g -> g.nodes.mapNotNull { it.session?.id } })
            assertEquals(listOf("user-1"), state.visibleSessions.map { it.id })

            // Archived list retains archived bot_work (with bot metadata) and hides bot_main.
            assertEquals(listOf("bot-work-archived"), state.archivedSessions.map { it.id })
            assertEquals("release", state.archivedSessions.first().bot?.botHandle)
            assertEquals(BotRequestSourceKind.Channel, state.archivedSessions.first().bot?.sourceKind)
            assertEquals("BR", state.archivedSessions.first().bot?.badgeLabel)

            // Waiting permissions on active bot_work still count toward attention indicators.
            assertEquals(2, state.waitingCount)
        } finally {
            hostModel.stop()
            cache.close()
        }
    }

    @Test
    fun `live bot and bot channelsChanged events update state and persist across offline restore`(@TempDir tempDir: File) = runBlocking {
        val cache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val initialBot = sampleBot(id = "bot-a", name = "Alpha", handle = "alpha", updatedAt = 1000.0)
        val channel = FakeHostChannel { method, _ ->
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(emptyList<SessionSummary>())
                "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "bots.list" -> buildJsonObject {
                    put("bots", KettuJson.encodeToJsonElement(listOf(initialBot)))
                    put("requests", KettuJson.encodeToJsonElement(emptyList<BotRequest>()))
                    put("channels", KettuJson.encodeToJsonElement(emptyList<BotChannelView>()))
                }
                else -> null
            }
        }
        val knownHost = testKnownHost()
        val hostModel = HostModel(
            knownHost = knownHost,
            channel = channel,
            deviceCache = cache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            assertEquals(listOf("bot-a"), hostModel.state.value.bots.map { it.id })

            // Emit bot.changed with a higher-priority Bot needing approval.
            val urgentBot = sampleBot(id = "bot-b", name = "Beta", handle = "beta", needsYouCount = 2, updatedAt = 3000.0)
            channel.emitEvent(
                """{ "type": "bot.changed", "bot": ${KettuJson.encodeToString(BotView.serializer(), urgentBot)} }""",
            )
            // Emit bot.request with plugin channel source and bot.channelsChanged.
            val request = BotRequest(
                id = "req-1",
                botId = "bot-b",
                source = BotRequestSource(
                    kind = BotRequestSourceKind.Channel,
                    channelKey = "plugin:bridge:main",
                    channelTitle = "Bridge Channel",
                    channelShortLabel = "BR",
                    chatId = "c1",
                ),
                title = "Fix payment retry",
                projectPath = "/work/pay",
                projectName = "pay",
                agentId = "claude-code",
                sessionId = "s-work-1",
                status = BotRequestStatus.WaitingUser,
                createdAt = 2500.0,
                updatedAt = 3000.0,
            )
            channel.emitEvent(
                """{ "type": "bot.request", "request": ${KettuJson.encodeToString(BotRequest.serializer(), request)} }""",
            )
            val pushedChannel = samplePluginChannel(channelKey = "plugin:bridge:main", shortLabel = "BR")
            channel.emitEvent(
                """
                {
                  "type": "bot.channelsChanged",
                  "channels": [${KettuJson.encodeToString(BotChannelView.serializer(), pushedChannel)}]
                }
                """.trimIndent(),
            )
            yield()

            assertEquals(listOf("bot-b", "bot-a"), hostModel.state.value.bots.map { it.id })
            assertEquals(listOf("req-1"), hostModel.state.value.botRequests.map { it.id })
            assertEquals("BR", hostModel.state.value.botRequests.single().source.badgeLabel)
            assertEquals(listOf("plugin:bridge:main"), hostModel.state.value.botChannels.map { it.channelKey })

            // Emit bot.removed for bot-a.
            channel.emitEvent("""{ "type": "bot.removed", "botId": "bot-a" }""")
            yield()
            assertEquals(listOf("bot-b"), hostModel.state.value.bots.map { it.id })

            // Flush to disk and verify offline cold restore preserves cached bots, requests, and channels.
            cache.flushNow()
            val offlineChannel = FakeHostChannel { _, _ -> throw HostRpcException("offline", "Offline") }
            val restored = HostModel(
                knownHost = knownHost,
                channel = offlineChannel,
                deviceCache = cache,
                dispatcher = Dispatchers.Unconfined,
            )
            try {
                assertEquals(listOf("bot-b"), restored.state.value.bots.map { it.id })
                assertEquals(listOf("req-1"), restored.state.value.botRequests.map { it.id })
                assertEquals(listOf("plugin:bridge:main"), restored.state.value.botChannels.map { it.channelKey })
            } finally {
                restored.stop()
            }
        } finally {
            hostModel.stop()
            cache.close()
        }
    }

    @Test
    fun `HostModel plugin channel actions and detach invoke expected RPCs`(@TempDir tempDir: File) = runBlocking {
        val cache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val recordedCalls = mutableListOf<Pair<String, JsonObject>>()
        val baseChannel = samplePluginChannel(enabled = false, defaultBotId = null)
        val configuredChannel = baseChannel.copy(
            config = BotChannelConfig(enabled = true, defaultBotId = "bot-1"),
            state = BotChannelConnectionState.CONNECTED,
        )
        val boundBot = sampleBot(
            id = "bot-1",
            channels = mapOf(
                baseChannel.channelKey to BotChannelBinding(
                    enabled = true,
                    replyMode = "summary",
                    scope = listOf("KettuAI/Kettu"),
                ),
            ),
        )
        val channel = FakeHostChannel { method, params ->
            recordedCalls.add(method to params)
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(emptyList<SessionSummary>())
                "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "bots.list" -> buildJsonObject {
                    put("bots", KettuJson.encodeToJsonElement(listOf(sampleBot())))
                    put("requests", KettuJson.encodeToJsonElement(emptyList<BotRequest>()))
                    put("channels", KettuJson.encodeToJsonElement(listOf(baseChannel)))
                }
                "bots.channelConfigure" -> KettuJson.encodeToJsonElement(configuredChannel)
                "bots.channelBind" -> KettuJson.encodeToJsonElement(boundBot)
                "bots.channelTest" -> buildJsonObject {
                    put("ok", true)
                    put("label", "Verified bridge")
                }
                "bots.channelPairStart" -> buildJsonObject {
                    put("code", "654321")
                    put("expiresAt", 9999999L)
                }
                "bots.detachSession" -> buildJsonObject { put("ok", true) }
                "bots.sendMain" -> buildJsonObject {
                    put("sessionId", "main-s1")
                    put("bot", KettuJson.encodeToJsonElement(sampleBot(id = "bot-1").copy(mainSessionId = "main-s1")))
                }
                else -> null
            }
        }
        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = cache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            // Configure host-level channel settings.
            val cfgRes = hostModel.configureBotChannel(
                channelKey = baseChannel.channelKey,
                enabled = true,
                defaultBotId = "bot-1",
            )
            assertTrue(cfgRes.isSuccess)
            assertTrue(hostModel.state.value.botChannels.single().config.enabled)
            assertEquals("bot-1", hostModel.state.value.botChannels.single().config.defaultBotId)

            // Bind per-Bot channel settings.
            val bindRes = hostModel.bindBotChannel(
                botId = "bot-1",
                channelKey = baseChannel.channelKey,
                binding = BotChannelBinding(enabled = true, replyMode = "summary", scope = listOf("KettuAI/Kettu")),
            )
            assertTrue(bindRes.isSuccess)
            assertTrue(baseChannel.channelKey in hostModel.state.value.bots.first().enabledChannelKeys)
            val bindCall = recordedCalls.last { it.first == "bots.channelBind" }
            assertEquals("bot-1", bindCall.second["botId"]?.jsonPrimitive?.content)
            assertEquals(
                "summary",
                bindCall.second["binding"]?.jsonObject?.get("replyMode")?.jsonPrimitive?.content,
            )

            // Test channel credentials.
            val testRes = hostModel.testBotChannel(baseChannel.channelKey)
            assertTrue(testRes.isSuccess)
            assertTrue(testRes.getOrThrow().ok)
            assertEquals("Verified bridge", testRes.getOrThrow().label)

            // Start 6-digit pairing flow and verify live pairingCode is cached on the channel.
            val pairRes = hostModel.startBotChannelPairing(baseChannel.channelKey)
            assertTrue(pairRes.isSuccess)
            assertEquals("654321", pairRes.getOrThrow().code)
            assertEquals("654321", hostModel.state.value.botChannels.single().pairingCode?.code)

            // Detach work session and send main prompt.
            var detached = false
            hostModel.detachBotSession("work-9") { detached = true }
            yield()
            assertTrue(detached)
            val detachCall = recordedCalls.last { it.first == "bots.detachSession" }
            assertEquals("work-9", detachCall.second["sessionId"]?.jsonPrimitive?.content)

            val sendRes = hostModel.sendBotMain("bot-1", "Deploy staging")
            assertTrue(sendRes.isSuccess)
            assertEquals("main-s1", sendRes.getOrThrow().sessionId)

            val changeReq = ThreadRequest.BotChange(
                BotChangeEntry(
                    id = "chg-1",
                    action = BotChangeEntry.Action.DELETE,
                    botId = "bot-1",
                    bot = BotChangeEntry.CardFields(name = "Release Bot", handle = "release"),
                ),
            )
            assertTrue(answerAllows(changeReq, "confirm", mapOf("keepSessions" to true)))
            assertFalse(answerAllows(changeReq, "decline", emptyMap()))
        } finally {
            hostModel.stop()
            cache.close()
        }
    }

    @Test
    fun `HostModel create, update, delete Bot sync state immediately and format unknown_method cleanly`(@TempDir tempDir: File) = runBlocking {
        val cache = DeviceCache(folder = tempDir, delayMillis = 10L)
        val recordedCalls = mutableListOf<Pair<String, JsonObject>>()
        val createdView = sampleBot(id = "bot-new", name = "Dev Manager", handle = "dev")
        val renamedView = createdView.copy(name = "Release Coordinator", handle = "release")
        val targetList = listOf(
            BotHostTarget(
                hostId = null,
                name = "Test Mac",
                platform = "darwin",
                online = true,
                isSelf = true,
                projects = listOf(BotHostProject(path = "/work/kettu", name = "kettu")),
            ),
        )
        val channel = FakeHostChannel { method, params ->
            recordedCalls.add(method to params)
            when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(emptyList<SessionSummary>())
                "projects.list" -> KettuJson.encodeToJsonElement(listOf(Project("/work/kettu", "kettu")))
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "bots.list" -> buildJsonObject {
                    put("bots", KettuJson.encodeToJsonElement(emptyList<BotView>()))
                    put("requests", KettuJson.encodeToJsonElement(emptyList<BotRequest>()))
                    put("channels", KettuJson.encodeToJsonElement(emptyList<BotChannelView>()))
                }
                "bots.listTargets" -> buildJsonObject {
                    put("targets", KettuJson.encodeToJsonElement(targetList))
                }
                "bots.create" -> KettuJson.encodeToJsonElement(createdView)
                "bots.update" -> KettuJson.encodeToJsonElement(renamedView)
                "bots.delete" -> buildJsonObject {}
                else -> null
            }
        }
        val knownHost = testKnownHost()
        val hostModel = HostModel(
            knownHost = knownHost,
            channel = channel,
            deviceCache = cache,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            assertTrue(hostModel.state.value.bots.isEmpty())

            // Create updates state immediately.
            val createRes = hostModel.createBot(BotDraft(name = "Dev Manager", handle = "dev"))
            assertTrue(createRes.isSuccess)
            assertEquals(listOf("bot-new"), hostModel.state.value.bots.map { it.id })
            assertEquals("Dev Manager", hostModel.state.value.bots.single().name)

            // Rename/update syncs immediately across state consumers.
            val updateRes = hostModel.updateBot(
                "bot-new",
                BotChanges(name = "Release Coordinator", handle = "release"),
            )
            assertTrue(updateRes.isSuccess)
            assertEquals("Release Coordinator", hostModel.state.value.bots.single().name)
            assertEquals("release", hostModel.state.value.bots.single().handle)

            // Targets refresh populates state.botTargets.
            val targetsRes = hostModel.refreshBotTargets()
            assertTrue(targetsRes.isSuccess)
            assertEquals(1, hostModel.state.value.botTargets.size)

            // Delete removes Bot immediately and passes keepSessions explicitly.
            val deleteRes = hostModel.deleteBot("bot-new", keepSessions = false)
            assertTrue(deleteRes.isSuccess)
            assertTrue(hostModel.state.value.bots.isEmpty())
            val deleteCall = recordedCalls.last { it.first == "bots.delete" }
            assertEquals("bot-new", deleteCall.second["botId"]?.jsonPrimitive?.content)
            assertEquals("false", deleteCall.second["keepSessions"]?.jsonPrimitive?.content)

            // Older host unknown_method / method_not_found produces explicit localized upgrade guidance.
            val prevLocale = KettuStrings.currentLocale
            try {
                KettuStrings.currentLocale = "en"
                val unknownWords = failureWords(HostRpcException("unknown_method", "Unknown method"), "Test Mac")
                assertEquals("Test Mac can't do this yet. Update Kettu on it, then try again.", unknownWords)
                val notFoundWords = failureWords(HostRpcException("method_not_found", "Not found"), "Test Mac")
                assertEquals("Test Mac can't do this yet. Update Kettu on it, then try again.", notFoundWords)
            } finally {
                KettuStrings.currentLocale = prevLocale
            }
        } finally {
            hostModel.stop()
            cache.close()
        }
    }
}
