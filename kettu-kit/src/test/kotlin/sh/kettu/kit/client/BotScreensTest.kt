package sh.kettu.kit.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.str
import sh.kettu.kit.model.BotList
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.HostCache
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Verifies [BotScreenClaims], [BotScreens] serialized visibility sync across navigation races and
 * reconnect/resume transitions, and [HostCache.clearBotUnread].
 */
class BotScreensTest {

    private class BotScreensTestChannel : HostChannel {
        private val requests = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        private val failNext = AtomicBoolean(false)
        private val holdNext = AtomicBoolean(false)
        @Volatile
        private var entered = CompletableDeferred<Unit>()
        @Volatile
        private var gate = CompletableDeferred<Unit>()

        override val events: Flow<HostEvent> = emptyFlow()

        val showCalls: List<Pair<String?, String?>>
            get() = requests
                .filter { it.first == "bots.show" }
                .map { (_, params) -> params.str("botId") to params.str("chatSessionId") }

        fun setFailNext(fail: Boolean) {
            failNext.set(fail)
        }

        fun holdNextRequest() {
            entered = CompletableDeferred()
            gate = CompletableDeferred()
            holdNext.set(true)
        }

        suspend fun waitUntilHeld() {
            entered.await()
        }

        fun releaseHeld() {
            gate.complete(Unit)
        }

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            requests.add(method to params)
            val shouldFail = failNext.getAndSet(false)
            val shouldHold = holdNext.getAndSet(false)
            if (shouldHold) {
                entered.complete(Unit)
                gate.await()
            }
            if (shouldFail) {
                throw HostRpcException("disconnected", "connection lost")
            }
            return JsonNull
        }
    }

    @Test
    fun `BotScreenClaims keeps chat active when page disappears after push`() {
        val claims = BotScreenClaims()
        val page = UUID.randomUUID()
        val chat = UUID.randomUUID()

        assertEquals(BotScreenTarget("b-1", null), claims.appear(page, "b-1"))
        assertEquals(BotScreenTarget("b-1", "s-1"), claims.appear(chat, "b-1", "s-1"))
        // Old page disappears after chat appears — chat stays topmost.
        assertEquals(BotScreenTarget("b-1", "s-1"), claims.disappear(page))
        assertTrue(claims.isShowing("b-1"))
        assertNull(claims.disappear(chat))
        assertFalse(claims.isShowing("b-1"))
    }

    @Test
    fun `BotScreenClaims keeps page active when popping chat back regardless of lifecycle order`() {
        val claims = BotScreenClaims()
        val page = UUID.randomUUID()
        val chat = UUID.randomUUID()

        claims.appear(chat, "b-1", "s-1")
        assertEquals(BotScreenTarget("b-1", null), claims.appear(page, "b-1"))
        assertEquals(BotScreenTarget("b-1", null), claims.disappear(chat))
        assertTrue(claims.isShowing("b-1"))
    }

    @Test
    fun `BotScreenClaims updates same screen in place without a null gap`() {
        val claims = BotScreenClaims()
        val chat = UUID.randomUUID()

        assertEquals(BotScreenTarget("b-1", null), claims.appear(chat, "b-1", null))
        assertEquals(BotScreenTarget("b-1", "s-2"), claims.appear(chat, "b-1", "s-2"))
        assertEquals(setOf("b-1"), claims.shownBotIds)
    }

    @Test
    fun `navigation push race never overwrites active Bot with null`() = runBlocking {
        val channel = BotScreensTestChannel()
        val botScreens = BotScreens(HostClient(channel), this)
        botScreens.reconnected()

        val page = UUID.randomUUID()
        val chat = UUID.randomUUID()

        botScreens.appear(page, "b-1")
        botScreens.appear(chat, "b-1", "s-1")
        botScreens.disappear(page)
        botScreens.flush()

        assertEquals(listOf("b-1" to null, "b-1" to "s-1"), channel.showCalls)

        botScreens.disappear(chat)
        botScreens.flush()
        assertEquals(listOf("b-1" to null, "b-1" to "s-1", null to null), channel.showCalls)
    }

    @Test
    fun `offline open then reconnect resends active Bot`() = runBlocking {
        val channel = BotScreensTestChannel()
        val botScreens = BotScreens(HostClient(channel), this)
        val page = UUID.randomUUID()

        botScreens.appear(page, "b-1")
        botScreens.flush()
        assertTrue(channel.showCalls.isEmpty())

        botScreens.reconnected()
        botScreens.flush()
        assertEquals(listOf("b-1" to null), channel.showCalls)
    }

    @Test
    fun `reconnect while idle does not send redundant null`() = runBlocking {
        val channel = BotScreensTestChannel()
        val botScreens = BotScreens(HostClient(channel), this)

        botScreens.reconnected()
        botScreens.disconnected()
        botScreens.reconnected()
        botScreens.flush()
        assertTrue(channel.showCalls.isEmpty())
    }

    @Test
    fun `disconnect and reconnect resends visible Bot chat`() = runBlocking {
        val channel = BotScreensTestChannel()
        val botScreens = BotScreens(HostClient(channel), this)
        val chat = UUID.randomUUID()

        botScreens.reconnected()
        botScreens.appear(chat, "b-1", "s-9")
        botScreens.flush()
        assertEquals(1, channel.showCalls.size)

        botScreens.disconnected()
        botScreens.reconnected()
        botScreens.flush()

        assertEquals(listOf("b-1" to "s-9", "b-1" to "s-9"), channel.showCalls)
    }

    @Test
    fun `resumed syncs offline changes and retries failed send without extra idle RPCs`() = runBlocking {
        val channel = BotScreensTestChannel()
        val botScreens = BotScreens(HostClient(channel), this)
        val page = UUID.randomUUID()

        botScreens.reconnected()
        channel.setFailNext(true)
        botScreens.appear(page, "b-1")
        botScreens.flush()
        assertEquals(1, channel.showCalls.size)

        botScreens.disconnected()
        botScreens.resumed()
        botScreens.flush()
        assertEquals(2, channel.showCalls.size)
        assertEquals("b-1" to null, channel.showCalls[1])

        botScreens.disconnected()
        botScreens.disappear(page)
        botScreens.resumed()
        botScreens.flush()
        assertEquals(3, channel.showCalls.size)
        assertEquals(null to null, channel.showCalls[2])

        botScreens.disconnected()
        botScreens.resumed()
        botScreens.flush()
        assertEquals(3, channel.showCalls.size)
    }

    @Test
    fun `serialized queue preserves exact order under slow network`() = runBlocking {
        val channel = BotScreensTestChannel()
        val botScreens = BotScreens(HostClient(channel), this)
        botScreens.reconnected()

        val page = UUID.randomUUID()
        val chat = UUID.randomUUID()

        channel.holdNextRequest()
        botScreens.appear(page, "b-1")
        channel.waitUntilHeld()

        botScreens.appear(chat, "b-1", "s-1")
        botScreens.disappear(page)
        botScreens.disappear(chat)
        botScreens.appear(page, "b-2")

        channel.releaseHeld()
        botScreens.flush()

        assertEquals(
            listOf(
                "b-1" to null,
                "b-1" to "s-1",
                null to null,
                "b-2" to null,
            ),
            channel.showCalls,
        )
    }

    @Test
    fun `HostCache clearBotUnread updates only unread Bots idempotently`() {
        val cache = HostCache()
        cache.loadBots(
            BotList(
                bots = listOf(
                    BotView(id = "b-unread", name = "Dev", handle = "dev", unread = true),
                    BotView(id = "b-read", name = "QA", handle = "qa", unread = false),
                ),
            ),
        )

        assertTrue(cache.clearBotUnread("b-unread"))
        assertFalse(cache.bots["b-unread"]!!.unread)
        assertFalse(cache.clearBotUnread("b-unread"))
        assertFalse(cache.clearBotUnread("b-read"))
        assertFalse(cache.clearBotUnread("b-missing"))
    }
}
