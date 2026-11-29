package sh.kettu.android.ui.session

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostModel
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.core.str
import sh.kettu.kit.model.AgentEntry
import sh.kettu.kit.model.Attachment
import sh.kettu.kit.model.ContentRef
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.ToolContent
import sh.kettu.kit.model.ToolEntry
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.model.UserEntry
import sh.kettu.kit.remote.KnownHost
import java.util.Base64

/**
 * Unit tests for image attachment detection, conversation image gallery collection,
 * viewer opening state, blob/attachment loading fallbacks, and bounded blob caching.
 */
class SessionImagesTest {

    private class RecordingMediaChannel(
        private val blobs: Map<Pair<String, String>, Pair<String, ByteArray>> = emptyMap(),
        private val attachments: Map<String, Pair<String, ByteArray>> = emptyMap(),
    ) : HostChannel {
        val calls = mutableListOf<String>()
        override val events: Flow<HostEvent> = MutableSharedFlow()

        override suspend fun request(method: String, params: JsonObject): JsonElement {
            return when (method) {
                "sessions.blob" -> {
                    calls += method
                    val sessionId = params.str("sessionId").orEmpty()
                    val hash = params.str("hash").orEmpty()
                    val found = blobs[sessionId to hash]
                        ?: throw HostRpcException("not_found", "Blob not found")
                    jsonObj(
                        "mimeType" to found.first,
                        "bytes" to Base64.getEncoder().encodeToString(found.second),
                    )
                }
                "attachments.read" -> {
                    calls += method
                    val id = params.str("id").orEmpty()
                    val found = attachments[id]
                        ?: throw HostRpcException("not_found", "Attachment not found")
                    jsonObj(
                        "mimeType" to found.first,
                        "bytes" to Base64.getEncoder().encodeToString(found.second),
                    )
                }
                else -> throw HostRpcException("method_not_found", "Unexpected method: $method")
            }
        }
    }

    private fun testHost(channel: HostChannel): HostModel = HostModel(
        knownHost = KnownHost(
            name = "Work Mac",
            publicKey = ByteArray(32) { (it + 7).toByte() },
            platform = "darwin",
            version = "0.1.25",
        ),
        channel = channel,
        deviceCache = null,
        dispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun `detects image attachments by type, mime type, or extension while rejecting non-images`() {
        val typedImage = Attachment(id = "a1", type = "image", name = "screenshot", mimeType = null, blob = "hash-1")
        val mimeImage = Attachment(id = "a2", type = "file", name = "photo", mimeType = "image/webp", blob = "hash-2")
        val extImage = Attachment(id = "a3", type = "file", name = "diagram.PNG", mimeType = "application/octet-stream", blob = "hash-3")
        val pdfFile = Attachment(id = "a4", type = "file", name = "spec.pdf", mimeType = "application/pdf")
        val textSnippet = Attachment(id = "a5", type = "text", name = "snippet.png", mimeType = "text/plain")
        val folder = Attachment(id = "a6", type = "folder", name = "images.png", mimeType = null)

        assertTrue(typedImage.isImageAttachment())
        assertTrue(mimeImage.isImageAttachment())
        assertTrue(extImage.isImageAttachment())
        assertFalse(pdfFile.isImageAttachment())
        assertFalse(textSnippet.isImageAttachment())
        assertFalse(folder.isImageAttachment())
    }

    @Test
    fun `allows opening image attachments backed by blob, thumbnail, or pending upload id`() {
        val thumb = "data:image/png;base64," + Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4))

        val blobBacked = Attachment(id = "a1", type = "image", name = "shot.png", mimeType = "image/png", sent = "image", blob = "sha-1")
        val thumbOnly = Attachment(id = "a2", type = "image", name = "cached.png", mimeType = "image/png", sent = "image", thumb = thumb, blob = null)
        val pendingUpload = Attachment(id = "a3", type = "image", name = "queued.jpg", mimeType = "image/jpeg", sent = null, blob = null)
        val sentWithoutBytes = Attachment(id = "a4", type = "file", name = "huge.heic", mimeType = "image/heic", sent = "linked", thumb = null, blob = null)
        val nonImage = Attachment(id = "a5", type = "file", name = "notes.txt", mimeType = "text/plain", sent = "linked", blob = "sha-text")

        assertTrue(blobBacked.canOpenInImageViewer())
        assertTrue(thumbOnly.canOpenInImageViewer())
        assertTrue(pendingUpload.canOpenInImageViewer())
        assertFalse(sentWithoutBytes.canOpenInImageViewer())
        assertFalse(nonImage.canOpenInImageViewer())
    }

    @Test
    fun `decodes valid image data urls and ignores invalid payloads`() {
        val raw = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2)
        val encoded = Base64.getEncoder().encodeToString(raw)

        assertArrayEquals(raw, decodeImageDataUrl("data:image/png;base64,$encoded"))
        assertArrayEquals(raw, decodeImageDataUrl("DATA:IMAGE/JPEG;charset=utf-8;base64,$encoded"))
        assertNull(decodeImageDataUrl(null))
        assertNull(decodeImageDataUrl("data:text/plain;base64,$encoded"))
        assertNull(decodeImageDataUrl("data:image/png,$encoded"))
        assertNull(decodeImageDataUrl("https://example.com/a.png"))
    }

    @Test
    fun `conversationImages includes user image attachments, inline images, agent images, and expanded tool images in order`() {
        val userPhoto = Attachment(id = "att-1", type = "image", name = "screen.png", mimeType = "image/png", sent = "image", blob = "blob-u1")
        val userDoc = Attachment(id = "att-2", type = "file", name = "report.pdf", mimeType = "application/pdf", sent = "linked")
        val userInline = ContentRef.Image(mimeType = "image/jpeg", blob = "blob-u2")
        val agentImg = ContentRef.Image(mimeType = "image/webp", blob = "blob-a1")
        val toolImg = ContentRef.Image(mimeType = "image/png", blob = "blob-t1")

        val entries = listOf(
            ThreadEntry.User(
                UserEntry(
                    id = "u1",
                    content = listOf(
                        UserContent.Text("Look at this screenshot"),
                        UserContent.Ref(ContentRef.AttachmentRef(userDoc)),
                        UserContent.Ref(ContentRef.Image(mimeType = "image/jpeg", blob = "blob-u2")),
                        UserContent.Ref(ContentRef.AttachmentRef(userPhoto)),
                    ),
                ),
            ),
            ThreadEntry.Agent(
                AgentEntry(
                    id = "a1",
                    markdown = "Checked it.",
                    attachments = listOf(agentImg),
                ),
            ),
            ThreadEntry.Tool(
                ToolEntry(id = "t1", title = "Screenshot", content = emptyList()),
            ),
        )
        val expandedTools = mapOf(
            "t1" to ToolEntry(
                id = "t1",
                title = "Screenshot",
                content = listOf(ToolContent.Ref(toolImg)),
            ),
        )

        val images = conversationImages(entries, expandedTools)

        assertEquals(4, images.size)
        assertEquals(ConversationImage.Attached(userPhoto), images[0])
        assertEquals(ConversationImage.Inline(userInline), images[1])
        assertEquals(ConversationImage.Inline(agentImg), images[2])
        assertEquals(ConversationImage.Inline(toolImg), images[3])
    }

    @Test
    fun `buildViewerGallery focuses tapped sent image attachment with title, preview thumbnail, and preloaded bytes`() = runBlocking {
        val thumbBytes = byteArrayOf(10, 20, 30)
        val thumbUrl = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(thumbBytes)
        val fullBytes = byteArrayOf(1, 2, 3, 4, 5, 6)
        val firstPhoto = Attachment(id = "att-1", type = "image", name = "first.png", mimeType = "image/png", sent = "image", blob = "b1")
        val secondPhoto = Attachment(id = "att-2", type = "image", name = "second.jpg", mimeType = "image/jpeg", sent = "image", thumb = thumbUrl, blob = "b2")
        val entries = listOf(
            ThreadEntry.User(
                UserEntry(
                    id = "u1",
                    content = listOf(
                        UserContent.Ref(ContentRef.AttachmentRef(firstPhoto)),
                        UserContent.Ref(ContentRef.AttachmentRef(secondPhoto)),
                    ),
                ),
            ),
        )

        val picked = ConversationImage.Attached(secondPhoto)
        val (gallery, startIndex) = buildViewerGallery(
            entries = entries,
            expandedTools = emptyMap(),
            picked = picked,
            preloadedFullBytes = null,
            loadBytes = { fullBytes },
        )

        assertEquals(2, gallery.size)
        assertEquals(1, startIndex)
        assertEquals("second.jpg", gallery[1].title)
        assertEquals("image/jpeg", gallery[1].mimeType)
        assertNull(gallery[1].bytes)
        assertArrayEquals(thumbBytes, gallery[1].previewBytes)
        assertArrayEquals(fullBytes, gallery[1].load())
    }

    @Test
    fun `loadConversationImageBytes loads from blob with cache, falls back to attachments read, and handles thumb fallback`() = runBlocking {
        val blobBytes = byteArrayOf(11, 22, 33, 44)
        val pendingBytes = byteArrayOf(55, 66, 77)
        val thumbBytes = byteArrayOf(88, 99)
        val thumbUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(thumbBytes)

        val channel = RecordingMediaChannel(
            blobs = mapOf(("sess-1" to "hash-1") to ("image/png" to blobBytes)),
            attachments = mapOf("att-pending" to ("image/jpeg" to pendingBytes)),
        )
        val host = testHost(channel)
        val cache = SessionBlobCache()
        try {
            val sentAtt = ConversationImage.Attached(
                Attachment(id = "att-sent", type = "image", name = "sent.png", mimeType = "image/png", sent = "image", blob = "hash-1"),
            )
            assertArrayEquals(blobBytes, loadConversationImageBytes(host, "sess-1", sentAtt, cache))
            // Second read hits cache without another RPC.
            assertArrayEquals(blobBytes, loadConversationImageBytes(host, "sess-1", sentAtt, cache))
            assertEquals(listOf("sessions.blob"), channel.calls)

            val pendingAtt = ConversationImage.Attached(
                Attachment(id = "att-pending", type = "image", name = "pending.jpg", mimeType = "image/jpeg", sent = null, blob = null),
            )
            assertArrayEquals(pendingBytes, loadConversationImageBytes(host, "sess-1", pendingAtt, cache))
            assertEquals(listOf("sessions.blob", "attachments.read"), channel.calls)

            val thumbOnlyAtt = ConversationImage.Attached(
                Attachment(id = "att-thumb", type = "image", name = "offline.png", mimeType = "image/png", sent = "image", thumb = thumbUrl, blob = null),
            )
            assertArrayEquals(thumbBytes, loadConversationImageBytes(host, "sess-1", thumbOnlyAtt, cache))
        } finally {
            host.stop()
        }
    }

    @Test
    fun `SessionBlobCache evicts least recently used entries and rejects oversized images`() {
        val cache = SessionBlobCache(maxTotalBytes = 10L, maxEntryBytes = 8)
        cache.put("a", ByteArray(4) { 1 })
        cache.put("b", ByteArray(4) { 2 })
        // Touch "a" so "b" becomes least recently used.
        assertArrayEquals(ByteArray(4) { 1 }, cache.get("a"))

        cache.put("c", ByteArray(4) { 3 })
        assertNull(cache.get("b"))
        assertArrayEquals(ByteArray(4) { 1 }, cache.get("a"))
        assertArrayEquals(ByteArray(4) { 3 }, cache.get("c"))
        assertEquals(8L, cache.sizeBytes())

        // Oversized entry is ignored rather than evicting valid entries or blowing memory budget.
        cache.put("huge", ByteArray(9) { 9 })
        assertNull(cache.get("huge"))
        assertEquals(8L, cache.sizeBytes())
    }

    @Test
    fun `computeInSampleSize keeps downsampled decode bounds safe for large images`() {
        assertEquals(1, computeInSampleSize(200, 150, 224))
        assertEquals(2, computeInSampleSize(800, 600, 224))
        assertEquals(16, computeInSampleSize(4032, 3024, 224))
    }
}
