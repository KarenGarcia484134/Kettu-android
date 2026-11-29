package sh.kettu.android.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.str
import sh.kettu.kit.model.Attachment
import sh.kettu.kit.model.ContentRef
import sh.kettu.kit.model.QueuedPrompt
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.remote.KnownHost

/**
 * Unit tests for queued prompt Edit, Remove, Send now (with in-flight guard), and Resume actions
 * on [SessionModel].
 */
class SessionQueueActionsTest {

    private class RecordingChannel(
        private val handler: suspend (method: String, params: JsonObject) -> JsonElement? = { _, _ -> null },
    ) : HostChannel {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        override val events: Flow<HostEvent> = MutableSharedFlow()

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            calls += method to params
            return handler(method, params)
        }

        override suspend fun request(
            method: String,
            params: JsonObject,
            binaryUploads: Map<String, ByteArray>,
        ): JsonElement? = request(method, params)
    }

    private fun knownHost() = KnownHost(
        name = "Work Mac",
        publicKey = ByteArray(32) { (it + 3).toByte() },
        platform = "darwin",
        version = "0.1.37",
    )

    @Test
    fun `editQueuedPrompt unqueues first and restores text, attachments, and file links into draft`() {
        val channel = RecordingChannel()
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-1")
            session.updateDraft("existing note")
            channel.calls.clear()
            val attachment = Attachment(id = "att-1", type = "image", name = "shot.png")
            val prompt = QueuedPrompt(
                id = "q-1",
                content = listOf(
                    UserContent.Text("queued follow-up"),
                    UserContent.Ref(ContentRef.AttachmentRef(attachment)),
                    UserContent.Ref(ContentRef.Link(uri = "src/App.kt", name = "App.kt")),
                ),
            )

            session.editQueuedPrompt(prompt)

            assertEquals(1, channel.calls.size)
            assertEquals("sessions.unqueue", channel.calls[0].first)
            assertEquals("sess-1", channel.calls[0].second.str("sessionId"))
            assertEquals("q-1", channel.calls[0].second.str("itemId"))
            val state = session.state.value
            assertEquals("queued follow-up\nexisting note", state.draft)
            assertEquals(listOf(attachment), state.attachments)
            assertEquals(listOf("src/App.kt"), state.pendingFiles)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `editQueuedPrompt leaves draft unchanged when unqueue RPC fails`() {
        val channel = RecordingChannel { method, _ ->
            if (method == "sessions.unqueue") error("network down")
            null
        }
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-1")
            session.updateDraft("keep me")
            val prompt = QueuedPrompt(
                id = "q-fail",
                content = listOf(UserContent.Text("should not duplicate")),
            )

            session.editQueuedPrompt(prompt)

            assertEquals("keep me", session.state.value.draft)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `removeQueuedPrompt unqueues and removes uploaded attachments`() {
        val channel = RecordingChannel()
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            channel.calls.clear()
            val session = host.sessionModel("sess-1")
            val attachment = Attachment(id = "att-9", type = "file", name = "dump.log")
            val prompt = QueuedPrompt(
                id = "q-rm",
                content = listOf(UserContent.Ref(ContentRef.AttachmentRef(attachment))),
            )

            session.removeQueuedPrompt(prompt)

            assertEquals(listOf("sessions.unqueue", "attachments.remove"), channel.calls.map { it.first })
            assertEquals("q-rm", channel.calls[0].second.str("itemId"))
            assertEquals("att-9", channel.calls[1].second.str("id"))
        } finally {
            host.stop()
        }
    }

    @Test
    fun `sendQueuedNow guards against concurrent duplicate clicks and resumeQueue sends RPC`() {
        val gate = CompletableDeferred<Unit>()
        val channel = RecordingChannel { method, _ ->
            if (method == "sessions.sendNow") gate.await()
            null
        }
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            channel.calls.clear()
            val session = host.sessionModel("sess-1")
            session.sendQueuedNow("q-1")
            // Second tap while first RPC is in flight must be ignored.
            session.sendQueuedNow("q-2")
            assertEquals("q-1", session.state.value.sendingQueuedPromptId)
            assertEquals(1, channel.calls.size)
            assertEquals("sessions.sendNow", channel.calls[0].first)
            assertEquals("q-1", channel.calls[0].second.str("itemId"))

            gate.complete(Unit)
            assertNull(session.state.value.sendingQueuedPromptId)

            session.resumeQueue()
            assertEquals("sessions.resumeQueue", channel.calls.last().first)
            assertEquals("sess-1", channel.calls.last().second.str("sessionId"))
        } finally {
            host.stop()
        }
    }
}
