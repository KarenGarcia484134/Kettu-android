package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.composer.AttachmentFailureReason
import sh.kettu.android.ui.composer.AttachmentValidationException
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.BotSendMainResult
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.ConfigOption
import sh.kettu.kit.model.ConfigValue
import sh.kettu.kit.remote.KnownHost

/**
 * Unit tests for Bot conversation composer state, multi-select attachment uploads,
 * `bots.sendMain` attachment wiring, and per-conversation model switching (without mutating global Bot config).
 */
class BotComposerTest {

    @BeforeEach
    fun resetLocale() {
        KettuStrings.currentLocale = "en"
    }

    private val testJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private inner class FakeBotChannel(
        private val failSendMain: Boolean = false,
    ) : HostChannel {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        val removedAttachmentIds = mutableListOf<String>()
        var uploadCounter = 0
        override val events: Flow<HostEvent> = MutableSharedFlow()

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            calls += method to params
            return when (method) {
                "attachments.remove" -> {
                    params["id"]?.jsonPrimitive?.content?.let { removedAttachmentIds += it }
                    jsonObj("ok" to true)
                }
                "bots.sendMain" -> {
                    if (failSendMain) {
                        throw HostRpcException("failed", "Bot busy")
                    }
                    val botId = params.getValue("botId").jsonPrimitive.content
                    val result = BotSendMainResult(
                        sessionId = "bot-main-sess-1",
                        bot = BotView(
                            id = botId,
                            name = "Release Bot",
                            handle = "release",
                            agentId = "claude-code",
                            model = "claude-sonnet-4",
                            mainSessionId = "bot-main-sess-1",
                        ),
                    )
                    testJson.encodeToJsonElement(result)
                }
                "sessions.setConfigOption" -> jsonObj("ok" to true)
                "sessions.snapshot" -> jsonObj(
                    "session" to jsonObj(
                        "id" to (params["sessionId"]?.jsonPrimitive?.content ?: "bot-main-sess-1"),
                        "agentId" to "claude-code",
                        "projectPath" to "/tmp/bot",
                        "status" to "idle",
                        "config" to JsonArray(emptyList()),
                    ),
                    "entries" to JsonArray(emptyList()),
                    "seq" to 1,
                )
                else -> jsonObj("ok" to true)
            }
        }

        override suspend fun request(
            method: String,
            params: JsonObject,
            binaryUploads: Map<String, ByteArray>,
        ): JsonElement? {
            calls += method to params
            if (method != "attachments.add") return null
            val source = params.getValue("source").jsonObject
            val name = source.getValue("name").jsonPrimitive.content
            val mime = source.getValue("mimeType").jsonPrimitive.content
            val idx = uploadCounter++
            return jsonObj(
                "id" to "bot-att-$idx",
                "type" to if (mime.startsWith("image/")) "image" else "file",
                "name" to name,
                "mimeType" to mime,
                "size" to binaryUploads.getValue("bytes").size,
            )
        }
    }

    private fun knownHost() = KnownHost(
        name = "Home Mac",
        publicKey = ByteArray(32) { (it + 3).toByte() },
        platform = "darwin",
        version = "0.1.40",
    )

    private fun sampleAgentOptions(): List<AgentOptions> {
        val modelOpt = ConfigOption(
            id = "model",
            name = "Model",
            category = ConfigOption.Category.MODEL,
            type = "select",
            value = ConfigValue.Text("claude-haiku-4"),
            choices = listOf(
                ConfigOption.Choice(value = "claude-sonnet-4", name = "Claude Sonnet 4 (Balanced)"),
                ConfigOption.Choice(value = "claude-opus-4", name = "Claude Opus 4 (Deep)"),
                ConfigOption.Choice(value = "claude-haiku-4", name = "Claude Haiku 4 (Fast)"),
            ),
        )
        val effortOpt = ConfigOption(
            id = "thought_level",
            name = "Thinking",
            category = ConfigOption.Category.THOUGHT_LEVEL,
            type = "select",
            value = ConfigValue.Text("medium"),
            choices = listOf(
                ConfigOption.Choice(value = "low", name = "Low"),
                ConfigOption.Choice(value = "medium", name = "Medium"),
                ConfigOption.Choice(value = "high", name = "High"),
            ),
        )
        val haikuEffort = ConfigOption(
            id = "thought_level",
            name = "Thinking",
            category = ConfigOption.Category.THOUGHT_LEVEL,
            type = "select",
            value = ConfigValue.Text("low"),
            choices = listOf(
                ConfigOption.Choice(value = "low", name = "Low"),
            ),
        )
        val modeOpt = ConfigOption(
            id = "mode",
            name = "Mode",
            category = ConfigOption.Category.MODE,
            type = "select",
            value = ConfigValue.Text("default"),
            choices = listOf(ConfigOption.Choice(value = "default", name = "Ask")),
        )
        return listOf(
            AgentOptions(
                agentId = "claude-code",
                config = listOf(modelOpt, effortOpt, modeOpt),
                levels = mapOf("claude-haiku-4" to haikuEffort),
                remembered = mapOf("model" to ConfigValue.Text("claude-haiku-4")),
            ),
        )
    }

    @Test
    fun `resolveBotComposerOptions uses session options when present, else Bot defaults overlaid with local picks`() {
        val bot = BotView(
            id = "bot-1",
            name = "Ops Bot",
            agentId = "claude-code",
            model = "claude-sonnet-4",
            effort = "high",
        )
        val agentOpts = sampleAgentOptions()

        // Pre-session: Bot default model & effort override host remembered model, MODE is excluded.
        val derived = resolveBotComposerOptions(
            bot = bot,
            sessionOptions = emptyList(),
            agentOptions = agentOpts,
            preSessionPicks = emptyMap(),
        )
        assertTrue(derived.none { it.category == ConfigOption.Category.MODE })
        val derivedModel = derived.first { it.category == ConfigOption.Category.MODEL }
        val derivedEffort = derived.first { it.category == ConfigOption.Category.THOUGHT_LEVEL }
        assertEquals(ConfigValue.Text("claude-sonnet-4"), derivedModel.value)
        assertEquals(ConfigValue.Text("high"), derivedEffort.value)
        assertEquals("Claude Sonnet 4", resolveBotActiveModelLabel(bot, derived, "Claude Code"))

        // Local pick overrides model; incompatible effort ('high') for Haiku is dropped gracefully.
        val picked = resolveBotComposerOptions(
            bot = bot,
            sessionOptions = emptyList(),
            agentOptions = agentOpts,
            preSessionPicks = mapOf("model" to ConfigValue.Text("claude-haiku-4")),
        )
        assertEquals(
            ConfigValue.Text("claude-haiku-4"),
            picked.first { it.category == ConfigOption.Category.MODEL }.value,
        )
        assertEquals(
            ConfigValue.Text("low"),
            picked.first { it.category == ConfigOption.Category.THOUGHT_LEVEL }.value,
        )

        // When live session options exist, they take precedence over agentOptions.
        val liveSessionOpts = listOf(
            ConfigOption(
                id = "model",
                name = "Model",
                category = ConfigOption.Category.MODEL,
                type = "select",
                value = ConfigValue.Text("claude-opus-4"),
                choices = listOf(ConfigOption.Choice("claude-opus-4", "Claude Opus 4")),
            ),
        )
        val fromSession = resolveBotComposerOptions(
            bot = bot,
            sessionOptions = liveSessionOpts,
            agentOptions = agentOpts,
            preSessionPicks = mapOf("model" to ConfigValue.Text("claude-haiku-4")),
        )
        assertEquals("Claude Opus 4", resolveBotActiveModelLabel(bot, fromSession, "Claude Code"))

        // Offline / empty agent options fall back cleanly without crashing.
        val emptyOpts = resolveBotComposerOptions(
            bot = bot,
            sessionOptions = emptyList(),
            agentOptions = emptyList(),
            preSessionPicks = emptyMap(),
        )
        assertTrue(emptyOpts.isEmpty())
        assertEquals("claude-sonnet-4", resolveBotActiveModelLabel(bot, emptyOpts, "Claude Code"))
        assertEquals(
            "Claude Code",
            resolveBotActiveModelLabel(bot.copy(model = null), emptyOpts, "Claude Code"),
        )
    }

    @Test
    fun `BotComposerController uploads multi-select attachments, tolerates partial failure, removes items, and sends attachment-only message`(): Unit = runBlocking {
        val channel = FakeBotChannel()
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val controller = BotComposerController(botId = "bot-1", host = host)
        try {
            controller.attachBatch(
                loads = listOf(
                    suspend { Triple("img".toByteArray(), "image/png", "screen1.png") },
                    suspend {
                        throw AttachmentValidationException(
                            reason = AttachmentFailureReason.TOO_LARGE,
                            fileName = "dump.bin",
                            message = "dump.bin exceeds the 20 MB limit.",
                        )
                    },
                    suspend { Triple("pdf".toByteArray(), "application/pdf", "spec.pdf") },
                ),
            )
            yield()

            assertEquals(listOf("screen1.png", "spec.pdf"), controller.state.value.attachments.map { it.name })
            assertEquals(listOf("dump.bin exceeds the 20 MB limit."), controller.state.value.attachmentErrors)
            assertTrue(controller.state.value.hasPayload)

            // Remove one attachment and verify host cleanup RPC is sent.
            val removedId = controller.state.value.attachments.first().id
            controller.removeAttachment(removedId)
            yield()
            assertEquals(listOf("spec.pdf"), controller.state.value.attachments.map { it.name })
            assertEquals(listOf(removedId), channel.removedAttachmentIds)

            // Send attachment-only message (blank text) via bots.sendMain with content blocks.
            var createdSessionId: String? = null
            controller.sendFirstMessage(onSuccess = { createdSessionId = it })
            yield()

            assertEquals("bot-main-sess-1", createdSessionId)
            assertTrue(controller.state.value.attachments.isEmpty())
            assertTrue(controller.state.value.attachmentErrors.isEmpty())
            val sendCall = channel.calls.last { it.first == "bots.sendMain" }.second
            assertEquals("bot-1", sendCall["botId"]?.jsonPrimitive?.content)
            assertEquals("", sendCall["text"]?.jsonPrimitive?.content)
            val content = sendCall["content"]!!.jsonArray
            assertEquals(1, content.size)
            assertEquals(
                "spec.pdf",
                content[0].jsonObject["ref"]!!.jsonObject["attachment"]!!.jsonObject["name"]!!.jsonPrimitive.content,
            )
        } finally {
            controller.dispose()
            host.stop()
        }
    }

    @Test
    fun `BotComposerController applies temporary model override to new main session without mutating global Bot config`(): Unit = runBlocking {
        val channel = FakeBotChannel()
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val controller = BotComposerController(botId = "bot-1", host = host)
        val agentOpts = sampleAgentOptions()
        try {
            // Pick a temporary model and effort before the first message.
            controller.pickPreSessionOption("thought_level", ConfigValue.Text("high"), "claude-code", agentOpts)
            controller.pickPreSessionOption("model", ConfigValue.Text("claude-opus-4"), "claude-code", agentOpts)
            assertEquals(ConfigValue.Text("claude-opus-4"), controller.state.value.preSessionPicks["model"])
            assertEquals(ConfigValue.Text("high"), controller.state.value.preSessionPicks["thought_level"])
            // Never mutates Bot global config via bots.update.
            assertTrue(channel.calls.none { it.first == "bots.update" })

            // Switching to Haiku drops incompatible 'high' effort pick automatically.
            controller.pickPreSessionOption("model", ConfigValue.Text("claude-haiku-4"), "claude-code", agentOpts)
            assertEquals(ConfigValue.Text("claude-haiku-4"), controller.state.value.preSessionPicks["model"])
            assertFalse("thought_level" in controller.state.value.preSessionPicks)

            // Send opening message with text + attachment; override applies to created session only.
            controller.updateDraft("Check logs")
            controller.attachBatch(listOf(suspend { Triple("log".toByteArray(), "text/plain", "app.log") }))
            yield()
            controller.sendFirstMessage()
            yield()

            assertTrue(controller.state.value.preSessionPicks.isEmpty())
            assertTrue(channel.calls.none { it.first == "bots.update" })
            val setConfigCall = channel.calls.firstOrNull { it.first == "sessions.setConfigOption" }
            assertTrue(setConfigCall != null)
            assertEquals("bot-main-sess-1", setConfigCall!!.second["sessionId"]?.jsonPrimitive?.content)
            assertEquals("model", setConfigCall.second["optionId"]?.jsonPrimitive?.content)
            assertEquals("claude-haiku-4", setConfigCall.second["value"]?.jsonPrimitive?.content)
        } finally {
            controller.dispose()
            host.stop()
        }
    }

    @Test
    fun `BotComposerController restores draft and attachments on send failure and cleans up unsent attachments on dispose`(): Unit = runBlocking {
        val channel = FakeBotChannel(failSendMain = true)
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val controller = BotComposerController(botId = "bot-1", host = host)
        try {
            controller.updateDraft("Retry me")
            controller.attachBatch(listOf(suspend { Triple("img".toByteArray(), "image/png", "photo.png") }))
            yield()
            val uploadedId = controller.state.value.attachments.single().id

            var errorMsg: String? = null
            controller.sendFirstMessage(onFailure = { errorMsg = it })
            yield()

            assertEquals("Bot busy", errorMsg)
            assertEquals("Retry me", controller.state.value.draft)
            assertEquals(listOf("photo.png"), controller.state.value.attachments.map { it.name })

            // Leaving the screen disposes unsent temporary attachments on the host.
            controller.dispose()
            yield()
            assertEquals(listOf(uploadedId), channel.removedAttachmentIds)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `existing Bot main session switches models via sessions setConfigOption without calling bots update`(): Unit = runBlocking {
        val channel = FakeBotChannel()
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("bot-main-sess-1")
            session.setConfigOption("model", ConfigValue.Text("claude-opus-4"))
            yield()

            val configCall = channel.calls.firstOrNull { it.first == "sessions.setConfigOption" }
            assertTrue(configCall != null)
            assertEquals("bot-main-sess-1", configCall!!.second["sessionId"]?.jsonPrimitive?.content)
            assertEquals("model", configCall.second["optionId"]?.jsonPrimitive?.content)
            assertEquals("claude-opus-4", configCall.second["value"]?.jsonPrimitive?.content)
            assertTrue(channel.calls.none { it.first == "bots.update" })
        } finally {
            host.stop()
        }
    }
}
