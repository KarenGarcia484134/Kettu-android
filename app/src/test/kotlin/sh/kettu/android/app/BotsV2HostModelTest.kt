package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.str
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.BotChannelReplyEntry
import sh.kettu.kit.model.BotDelivery
import sh.kettu.kit.model.BotDeliveryEntry
import sh.kettu.kit.model.BotGrantLevel
import sh.kettu.kit.model.BotList
import sh.kettu.kit.model.BotSshAccessEntry
import sh.kettu.kit.model.BotSshGrantLevel
import sh.kettu.kit.model.BotTargetAccessEntry
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.BotWorkRequestEntry
import sh.kettu.kit.model.DeviceCache
import sh.kettu.kit.model.PendingPermission
import sh.kettu.kit.model.PermissionKind
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.remote.KnownHost
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Verifies Bots v2 HostModel visibility sync, optimistic unread clearing, live event handling
 * (`bot.memoryProposals`, `sshVault.changed`), `botAgentChoices`, and `RequestAnswers` wiring
 * for all 5 new Bot v2 interactive request types.
 */
class BotsV2HostModelTest {

    private class FakeChannel(
        private val handler: suspend (String, JsonObject) -> JsonElement?,
    ) : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        val recorded = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        override val events: Flow<HostEvent> = _events

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            recorded.add(method to params)
            return handler(method, params)
        }

        suspend fun emitEvent(rawJson: String) {
            val payload = KettuJson.parseToJsonElement(rawJson)
            val name = (payload as? JsonObject)?.str("type") ?: "event"
            _events.emit(HostEvent(name = name, payload = payload))
        }
    }

    private fun testHost(): KnownHost = KnownHost(
        name = "Studio Mac",
        publicKey = ByteArray(32) { (it + 7).toByte() },
        platform = "darwin",
        version = "0.1.51",
    )

    @Test
    fun `botAppear clears unread optimistically, suppresses stale unread BotChanged, and sends bots show`(@TempDir tempDir: File) = runBlocking<Unit> {
        val unreadBot = BotView(id = "bot-1", name = "Dev", handle = "dev", unread = true)
        val channel = FakeChannel { method, _ ->
            when (method) {
                "bots.list" -> KettuJson.parseToJsonElement(KettuJson.encodeToString(BotList(bots = listOf(unreadBot))))
                "bots.show" -> JsonNull
                "sessions.list" -> KettuJson.parseToJsonElement("""{"sessions":[],"running":[]}""")
                "projects.list", "agents.list", "agents.options", "tasks.list" -> KettuJson.parseToJsonElement("[]")
                "projects.noProject" -> KettuJson.parseToJsonElement("""{"orders":{}}""")
                "host.info" -> KettuJson.parseToJsonElement("""{"name":"Studio Mac","version":"0.1.51","system":"macOS"}""")
                else -> JsonNull
            }
        }

        val host = HostModel(
            knownHost = testHost(),
            channel = channel,
            deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L),
            dispatcher = Dispatchers.Unconfined,
        )
        host.refreshAll()
        assertTrue(host.state.value.bots.single().unread)

        val screen = UUID.randomUUID()
        host.botAppear(screen, botId = "bot-1", chatSessionId = "s-chat")
        host.botScreens.flush()

        assertFalse(host.state.value.bots.single().unread)
        val showCalls = channel.recorded.filter { it.first == "bots.show" }
        assertEquals(1, showCalls.size)
        assertEquals("bot-1", showCalls.single().second.str("botId"))
        assertEquals("s-chat", showCalls.single().second.str("chatSessionId"))

        // A stale in-flight bot.changed with unread=true must not flash the badge while showing.
        channel.emitEvent("""{"type":"bot.changed","bot":{"id":"bot-1","name":"Dev","handle":"dev","unread":true}}""")
        yield()
        assertFalse(host.state.value.bots.single().unread)

        host.botDisappear(screen)
        host.botScreens.flush()
        assertEquals(2, channel.recorded.count { it.first == "bots.show" })
        host.stop()
    }

    @Test
    fun `handles sshVault changed and bot memoryProposals events and filters botAgentChoices`(@TempDir tempDir: File) = runBlocking<Unit> {
        val channel = FakeChannel { method, _ ->
            when (method) {
                "bots.list" -> KettuJson.parseToJsonElement("""{"bots":[],"requests":[],"channels":[]}""")
                "sessions.list" -> KettuJson.parseToJsonElement("""{"sessions":[],"running":[]}""")
                "projects.list", "agents.options", "tasks.list" -> KettuJson.parseToJsonElement("[]")
                "agents.list" -> KettuJson.parseToJsonElement(
                    """[
                      {"id":"claude-code","name":"Claude Code","state":"ready","capabilities":{"mcpHttp":true}},
                      {"id":"legacy-agent","name":"Legacy","state":"ready","capabilities":{"mcpHttp":false}},
                      {"id":"codex","name":"Codex","state":"ready"}
                    ]""",
                )
                "projects.noProject" -> KettuJson.parseToJsonElement("""{"orders":{}}""")
                else -> JsonNull
            }
        }

        val host = HostModel(
            knownHost = testHost(),
            channel = channel,
            deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L),
            dispatcher = Dispatchers.Unconfined,
        )
        host.refreshAll()

        assertEquals(listOf("claude-code", "codex"), host.state.value.botAgentChoices.map { it.id })

        channel.emitEvent(
            """{"type":"sshVault.changed","snapshot":{"enabled":true,"servers":[{"id":"srv-1","alias":"prod","host":"10.0.0.1","port":22,"username":"ops"},{"id":"srv-del","alias":"gone","host":"10.0.0.2","deletedAt":10}]}}""",
        )
        channel.emitEvent(
            """{"type":"bot.memoryProposals","botId":"bot-1","proposals":[{"sessionId":"s1","entryId":"e1","title":"Keep tests fast","description":"Skip slow smoke","createdAt":42}]}""",
        )
        yield()

        assertEquals(listOf("srv-1"), host.state.value.sshServers.map { it.id })
        assertEquals(1, host.state.value.botMemoryProposals["bot-1"]?.size)
        assertEquals("Keep tests fast", host.state.value.botMemoryProposals["bot-1"]?.single()?.title)
        host.stop()
    }

    @Test
    fun `RequestAnswers routes all five new Bot v2 ThreadRequests cleanly`() = runBlocking {
        val channel = FixtureChannel()
            .respondOk("sessions.answerBotTargetAccess")
            .respondOk("sessions.answerBotSshAccess")
            .respondJson("bots.channelReplyAnswer", """{"id":"b1","name":"Dev","handle":"dev"}""")
            .respondOk("permissions.respond")
            .respondJson("bots.deliveryAction", """{"id":"req-1","botId":"b1","title":"Fix","status":"delivered"}""")
        val client = HostClient(channel)

        val targetReq = ThreadRequest.BotTargetAccess(
            BotTargetAccessEntry(id = "e-target", botId = "b1", hostName = "Mac", requestedProjectPath = "/repo"),
        )
        assertTrue(answerAllows(targetReq, "allow_once", emptyMap()))
        assertFalse(answerAllows(targetReq, "decline", emptyMap()))
        val targetCall = answerCall(
            "s-main",
            targetReq,
            "allow_permanent",
            mapOf("projectPaths" to listOf("/repo"), "level" to BotGrantLevel.COMMANDS),
        )
        assertNotNull(targetCall)
        targetCall!!.invoke(client)
        assertEquals("sessions.answerBotTargetAccess", channel.lastRequest?.method)
        assertEquals("allow_permanent", channel.lastRequest?.params?.str("decision"))

        val sshReq = ThreadRequest.BotSshAccess(
            BotSshAccessEntry(id = "e-ssh", botId = "b1", serverId = "srv-1", alias = "prod", level = BotSshGrantLevel.EXEC),
        )
        assertTrue(answerAllows(sshReq, "allow_once", emptyMap()))
        answerCall("s-main", sshReq, "allow_once", mapOf("level" to BotSshGrantLevel.EXEC))!!.invoke(client)
        assertEquals("sessions.answerBotSshAccess", channel.lastRequest?.method)
        assertEquals("exec", channel.lastRequest?.params?.str("level"))

        val replyReq = ThreadRequest.BotChannelReply(
            BotChannelReplyEntry(id = "e-reply", botId = "b1", replyId = "rep-1", channelKey = "plugin:tg:bot", body = "Done"),
        )
        assertTrue(answerAllows(replyReq, "send", emptyMap()))
        assertFalse(answerAllows(replyReq, "keep", emptyMap()))
        answerCall("s-main", replyReq, "send", mapOf("text" to "Updated"))!!.invoke(client)
        assertEquals("bots.channelReplyAnswer", channel.lastRequest?.method)
        assertEquals("send", channel.lastRequest?.params?.str("action"))

        val perm = PendingPermission(
            requestId = "perm-99",
            options = listOf(PendingPermission.Option("opt-allow", "Allow", PermissionKind.ALLOW_ONCE)),
        )
        val workReq = ThreadRequest.BotWorkRequest(
            BotWorkRequestEntry(id = "e-work", workSessionId = "s-work", permission = perm),
        )
        assertEquals("perm-99", workReq.answerKey)
        assertTrue(answerAllows(workReq, "allow_once", emptyMap()))
        answerCall("s-main", workReq, "allow_once", emptyMap())!!.invoke(client)
        assertEquals("permissions.respond", channel.lastRequest?.method)
        assertEquals("s-work", channel.lastRequest?.params?.str("sessionId"))

        val deliveryReq = ThreadRequest.BotDelivery(
            BotDeliveryEntry(
                id = "e-del",
                botId = "b1",
                requestId = "req-1",
                title = "Fix",
                projectName = "app",
                delivery = BotDelivery(summary = "Ready", rule = null, reportedAt = 10.0),
            ),
        )
        assertFalse(answerAllows(deliveryReq, "push_pr", emptyMap()))
        answerCall("s-main", deliveryReq, "push_pr", emptyMap())!!.invoke(client)
        assertEquals("bots.deliveryAction", channel.lastRequest?.method)
        assertEquals("push_pr", channel.lastRequest?.params?.str("action"))
    }
}
