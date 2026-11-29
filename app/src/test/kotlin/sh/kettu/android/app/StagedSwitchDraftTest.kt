package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.model.DraftStore
import sh.kettu.kit.remote.KnownHost
import java.io.File

/** An agent switch staged in the composer is part of the draft, so it outlives the app. */
class StagedSwitchDraftTest {

    private class SilentChannel : HostChannel {
        override val events: Flow<HostEvent> = MutableSharedFlow()

        override suspend fun request(method: String, params: JsonObject): JsonElement? = null

        override suspend fun request(
            method: String,
            params: JsonObject,
            binaryUploads: Map<String, ByteArray>,
        ): JsonElement? = null
    }

    private fun knownHost() = KnownHost(
        name = "Work Mac",
        publicKey = ByteArray(32) { (it + 9).toByte() },
        platform = "darwin",
        version = "0.1.25",
    )

    private fun host(drafts: DraftStore) = HostModel(
        knownHost = knownHost(),
        channel = SilentChannel(),
        deviceCache = null,
        dispatcher = Dispatchers.Unconfined,
        drafts = drafts,
    )

    private fun draftFiles(dir: File): List<File> = dir.walkTopDown().filter { it.isFile && it.extension == "json" }.toList()

    @Test
    fun `a staged switch comes back after a restart`(@TempDir dir: File) {
        val store = DraftStore(dir, delayMillis = 10L)
        val before = host(store)
        try {
            val session = before.sessionModel("sess-1")
            session.stageAgentSwitch("codex")
            session.setSummarizeBeforeSwitch(false)
        } finally {
            before.stop()
        }
        store.flushNow()

        val after = host(DraftStore(dir, delayMillis = 10L))
        try {
            val restored = after.sessionModel("sess-1").state.value
            assertEquals("codex", restored.pendingSwitchAgentId)
            assertFalse(restored.summarizeBeforeSwitch)
        } finally {
            after.stop()
        }
    }

    @Test
    fun `cancelling the staged switch removes the draft it alone kept`(@TempDir dir: File) {
        val store = DraftStore(dir, delayMillis = 10L)
        val host = host(store)
        try {
            val session = host.sessionModel("sess-1")
            session.stageAgentSwitch("codex")
            store.flushNow()
            assertTrue(draftFiles(dir).isNotEmpty())

            session.cancelAgentSwitch()
            store.flushNow()
            assertTrue(draftFiles(dir).isEmpty())
        } finally {
            host.stop()
        }

        val after = host(DraftStore(dir, delayMillis = 10L))
        try {
            assertNull(after.sessionModel("sess-1").state.value.pendingSwitchAgentId)
        } finally {
            after.stop()
        }
    }
}
