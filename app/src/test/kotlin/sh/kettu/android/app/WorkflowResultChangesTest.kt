package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.remote.KnownHost
import java.io.IOException

class WorkflowResultChangesTest {
    private class ChangesChannel : HostChannel {
        override val events: Flow<HostEvent> = emptyFlow()
        var answer: () -> JsonElement = { JsonArray(listOf(jsonObj("path" to "src/total.ts", "status" to "modified"))) }
        var asked = 0

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            if (method != "git.changes") return null
            asked++
            return answer()
        }
    }

    @Test
    fun `a result asks for its files once, and again only when the computer did not answer`() = runBlocking {
        val channel = ChangesChannel()
        val host = HostModel(
            knownHost = KnownHost(name = "Studio", publicKey = ByteArray(32) { 0x23 }),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            // Later than this phone's clock, as another computer's may be.
            val endedAt = System.currentTimeMillis() + 60_000.0
            val changes = channel.answer
            channel.answer = { throw IOException("not connected") }
            host.readChangesOnce("t", "/work", endedAt)
            assertNull(host.knownChanges.value["/work"])

            channel.answer = changes
            host.readChangesOnce("t", "/work", endedAt)
            host.readChangesOnce("t", "/work", endedAt)
            assertEquals(2, channel.asked)
            val known = host.knownChanges.value.getValue("/work")
            assertEquals(listOf("src/total.ts"), known.files.map { it.path })
            assertTrue(known.readAt >= endedAt)

            // A folder that is no repository says so once.
            channel.answer = { throw HostRpcException("invalid", "No repository") }
            repeat(2) { host.readChangesOnce("t2", "/notes", endedAt) }
            assertEquals(3, channel.asked)

            // One that was started again has a new end, and files of its own.
            channel.answer = changes
            host.readChangesOnce("t", "/work", endedAt + 1)
            assertEquals(4, channel.asked)
        } finally {
            host.stop()
        }
    }
}
