package sh.kettu.android.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.remote.KnownHost

/** What another app shares reaches the computer as attachments, uploaded one at a time. */
class SharedAttachmentsTest {

    /** Takes `attachments.add` calls, each answered once the test lets it through. */
    private class UploadChannel(private val gates: List<CompletableDeferred<Unit>>) : HostChannel {
        val uploads = mutableListOf<Pair<String, ByteArray>>()
        override val events: Flow<HostEvent> = MutableSharedFlow()

        override suspend fun request(method: String, params: JsonObject): JsonElement? = null

        override suspend fun request(
            method: String,
            params: JsonObject,
            binaryUploads: Map<String, ByteArray>,
        ): JsonElement? {
            if (method != "attachments.add") return null
            val name = params.getValue("source").jsonObject.getValue("name").jsonPrimitive.content
            val index = uploads.size
            uploads += name to binaryUploads.getValue("bytes")
            gates[index].await()
            return jsonObj("id" to "att-$index", "type" to "file", "name" to name)
        }
    }

    private fun knownHost() = KnownHost(
        name = "Work Mac",
        publicKey = ByteArray(32) { (it + 5).toByte() },
        platform = "darwin",
        version = "0.1.25",
    )

    @Test
    fun `shared files upload one after another and hold the send until the last is added`(): Unit = runBlocking {
        val gates = List(2) { CompletableDeferred<Unit>() }
        val channel = UploadChannel(gates)
        val host = HostModel(knownHost = knownHost(), channel = channel, deviceCache = null, dispatcher = Dispatchers.Unconfined)
        try {
            val session = host.sessionModel("sess-1")
            session.attachShared(
                listOf(
                    suspend { Triple("one".toByteArray(), "text/plain", "one.txt") },
                    suspend { Triple("two".toByteArray(), "image/png", "two.png") },
                ),
            )
            assertEquals(2, session.state.value.uploading)
            assertEquals(listOf("one.txt"), channel.uploads.map { it.first })

            gates[0].complete(Unit)
            yield()
            assertEquals(1, session.state.value.uploading)
            assertEquals(listOf("one.txt", "two.png"), channel.uploads.map { it.first })
            assertArrayEquals("two".toByteArray(), channel.uploads[1].second)

            gates[1].complete(Unit)
            yield()
            assertEquals(0, session.state.value.uploading)
            assertEquals(listOf("one.txt", "two.png"), session.state.value.attachments.map { it.name })
        } finally {
            host.stop()
        }
    }

    @Test
    fun `a file that cannot be read is reported and the rest still upload`(): Unit = runBlocking {
        val gates = List(1) { CompletableDeferred<Unit>().apply { complete(Unit) } }
        val channel = UploadChannel(gates)
        val host = HostModel(knownHost = knownHost(), channel = channel, deviceCache = null, dispatcher = Dispatchers.Unconfined)
        try {
            val session = host.sessionModel("sess-1")
            session.attachShared(
                listOf(
                    suspend { throw IllegalStateException("Not a shared copy") },
                    suspend { Triple("two".toByteArray(), "text/plain", "two.txt") },
                ),
            )
            yield()
            assertEquals(0, session.state.value.uploading)
            assertEquals(listOf("two.txt"), session.state.value.attachments.map { it.name })
            assertTrue(host.state.value.actionError.orEmpty().contains("Not a shared copy"))
        } finally {
            host.stop()
        }
    }
}
