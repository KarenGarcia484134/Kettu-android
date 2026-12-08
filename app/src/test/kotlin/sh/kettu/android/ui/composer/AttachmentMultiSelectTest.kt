package sh.kettu.android.ui.composer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.remote.KnownHost

/**
 * Unit tests for multi-select attachment batch planning, validation, image normalization,
 * and SessionModel multi-select upload/send wiring.
 */
class AttachmentMultiSelectTest {

    @BeforeEach
    fun resetLocale() {
        KettuStrings.currentLocale = "en"
    }

    private class RecordingUploadChannel : HostChannel {
        val uploadedNames = mutableListOf<String>()
        val uploadedMimes = mutableListOf<String>()
        val promptCalls = mutableListOf<JsonObject>()
        override val events: Flow<HostEvent> = MutableSharedFlow()

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            if (method == "sessions.prompt") {
                promptCalls += params
                return jsonObj("ok" to true)
            }
            return null
        }

        override suspend fun request(
            method: String,
            params: JsonObject,
            binaryUploads: Map<String, ByteArray>,
        ): JsonElement? {
            if (method != "attachments.add") return null
            val source = params.getValue("source").jsonObject
            val name = source.getValue("name").jsonPrimitive.content
            val mime = source.getValue("mimeType").jsonPrimitive.content
            val idx = uploadedNames.size
            uploadedNames += name
            uploadedMimes += mime
            val bytes = binaryUploads.getValue("bytes")
            return jsonObj(
                "id" to "att-$idx",
                "type" to if (mime.startsWith("image/")) "image" else "file",
                "name" to name,
                "mimeType" to mime,
                "size" to bytes.size,
            )
        }
    }

    private fun knownHost() = KnownHost(
        name = "Studio Mac",
        publicKey = ByteArray(32) { (it + 11).toByte() },
        platform = "darwin",
        version = "0.1.40",
    )

    @Test
    fun `planAttachmentBatch accepts full batch within limit and truncates with notice when over limit`() {
        val within = planAttachmentBatch(
            picked = listOf("a", "b", "c"),
            existingCount = 2,
            uploadingCount = 1,
            maxCount = 20,
        )
        assertEquals(listOf("a", "b", "c"), within.accepted)
        assertEquals(0, within.droppedCount)
        assertNull(within.limitMessage)

        val truncated = planAttachmentBatch(
            picked = listOf("1", "2", "3", "4", "5"),
            existingCount = 17,
            uploadingCount = 1,
            maxCount = 20,
        )
        assertEquals(listOf("1", "2"), truncated.accepted)
        assertEquals(3, truncated.droppedCount)
        assertEquals(
            "Only the first 2 attachments were added (limit 20).",
            truncated.limitMessage,
        )

        val full = planAttachmentBatch(
            picked = listOf("x"),
            existingCount = 20,
            uploadingCount = 0,
            maxCount = 20,
        )
        assertTrue(full.accepted.isEmpty())
        assertEquals(1, full.droppedCount)
        assertEquals("Up to 20 attachments per message.", full.limitMessage)
    }

    @Test
    fun `validatePickedAttachmentMetadata rejects oversized, empty, folder, and non-image picks in image mode`() {
        val tooLarge = assertThrows(AttachmentValidationException::class.java) {
            validatePickedAttachmentMetadata(
                fileName = "archive.zip",
                reportedMime = "application/zip",
                reportedSizeBytes = MAX_ATTACHMENT_BYTES.toLong() + 1L,
                mode = AttachmentPickMode.FILE,
            )
        }
        assertEquals(AttachmentFailureReason.TOO_LARGE, tooLarge.reason)
        assertTrue(tooLarge.message!!.contains("archive.zip"))
        assertTrue(tooLarge.message!!.contains("20 MB"))

        val empty = assertThrows(AttachmentValidationException::class.java) {
            validatePickedAttachmentMetadata(
                fileName = "blank.log",
                reportedMime = "text/plain",
                reportedSizeBytes = 0L,
                mode = AttachmentPickMode.FILE,
            )
        }
        assertEquals(AttachmentFailureReason.EMPTY, empty.reason)

        val folder = assertThrows(AttachmentValidationException::class.java) {
            validatePickedAttachmentMetadata(
                fileName = "logs",
                reportedMime = "vnd.android.document/directory",
                reportedSizeBytes = null,
                mode = AttachmentPickMode.FILE,
            )
        }
        assertEquals(AttachmentFailureReason.UNSUPPORTED_TYPE, folder.reason)

        val wrongImage = assertThrows(AttachmentValidationException::class.java) {
            validatePickedAttachmentMetadata(
                fileName = "clip.mp4",
                reportedMime = "video/mp4",
                reportedSizeBytes = 1024L,
                mode = AttachmentPickMode.IMAGE,
            )
        }
        assertEquals(AttachmentFailureReason.UNSUPPORTED_TYPE, wrongImage.reason)

        // Non-image files are allowed in FILE mode.
        validatePickedAttachmentMetadata(
            fileName = "report.pdf",
            reportedMime = "application/pdf",
            reportedSizeBytes = 1024L,
            mode = AttachmentPickMode.FILE,
        )
    }

    @Test
    fun `preparePickedAttachmentBytes transcodes non-native images to JPEG and rejects unsupported ones`() {
        val fakeHeic = "fake-heic-payload".toByteArray()
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2)

        val (convertedBytes, convertedMime, convertedName) = preparePickedAttachmentBytes(
            bytes = fakeHeic,
            reportedMime = "image/heic",
            fileName = "IMG_1024.HEIC",
            mode = AttachmentPickMode.IMAGE,
            transcodeImageToJpeg = { fakeJpeg },
        )
        assertEquals("image/jpeg", convertedMime)
        assertEquals("IMG_1024.jpg", convertedName)
        assertEquals(fakeJpeg.size, convertedBytes.size)

        val unsupported = assertThrows(AttachmentValidationException::class.java) {
            preparePickedAttachmentBytes(
                bytes = fakeHeic,
                reportedMime = "image/heic",
                fileName = "broken.heic",
                mode = AttachmentPickMode.IMAGE,
                transcodeImageToJpeg = { null },
            )
        }
        assertEquals(AttachmentFailureReason.UNSUPPORTED_TYPE, unsupported.reason)
        assertTrue(unsupported.message!!.contains("broken.heic"))

        // Native PNG passes through untouched without transcoding.
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 1)
        val (pngOut, pngMime, pngName) = preparePickedAttachmentBytes(
            bytes = png,
            reportedMime = "image/png",
            fileName = "shot.png",
            mode = AttachmentPickMode.IMAGE,
            transcodeImageToJpeg = { error("Native PNG should not be transcoded") },
        )
        assertEquals("image/png", pngMime)
        assertEquals("shot.png", pngName)
        assertEquals(png.size, pngOut.size)
    }

    @Test
    fun `formatAttachmentBatchError summarizes single and multiple errors concisely`() {
        assertNull(formatAttachmentBatchError(emptyList()))
        assertEquals("big.zip exceeds the 20 MB limit.", formatAttachmentBatchError(listOf("big.zip exceeds the 20 MB limit.")))

        val multi = formatAttachmentBatchError(
            listOf(
                "a.zip exceeds the 20 MB limit.",
                "b.txt is empty.",
                "c.heic is unsupported.",
            ),
        )
        assertNotNull(multi)
        assertTrue(multi!!.contains("3 files couldn't be added:"))
        assertTrue(multi.contains("a.zip exceeds the 20 MB limit."))
        assertTrue(multi.contains("and 1 more"))
    }

    @Test
    fun `formatAttachmentSize formats bytes, kilobytes, and megabytes cleanly`() {
        assertNull(formatAttachmentSize(null))
        assertEquals("512 B", formatAttachmentSize(512))
        assertEquals("24 KB", formatAttachmentSize(24 * 1024))
        assertEquals("2.5 MB", formatAttachmentSize((2.5 * 1024 * 1024).toInt()))
    }

    @Test
    fun `SessionModel attachBatch uploads multiple attachments, tolerates partial failures, and sends them in one prompt`(): Unit = runBlocking {
        val channel = RecordingUploadChannel()
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-multi")
            var addedCallbacks = 0
            session.attachBatch(
                loads = listOf(
                    suspend { Triple("img-1".toByteArray(), "image/png", "shot1.png") },
                    suspend {
                        throw AttachmentValidationException(
                            reason = AttachmentFailureReason.TOO_LARGE,
                            fileName = "huge.mp4",
                            message = "huge.mp4 exceeds the 20 MB limit.",
                        )
                    },
                    suspend { Triple("log-data".toByteArray(), "text/plain", "crash.log") },
                    suspend {
                        throw AttachmentValidationException(
                            reason = AttachmentFailureReason.UNSUPPORTED_TYPE,
                            fileName = "bad.heic",
                            message = "Unsupported image format: bad.heic",
                        )
                    },
                    suspend { Triple("img-2".toByteArray(), "image/jpeg", "shot2.jpg") },
                ),
                onAdded = { addedCallbacks += 1 },
            )
            yield()

            assertEquals(0, session.state.value.uploading)
            assertEquals(1, addedCallbacks)
            assertEquals(listOf("shot1.png", "crash.log", "shot2.jpg"), session.state.value.attachments.map { it.name })
            assertEquals(2, session.state.value.attachmentErrors.size)
            assertTrue(session.state.value.attachmentErrors[0].contains("huge.mp4"))
            assertTrue(session.state.value.attachmentErrors[1].contains("bad.heic"))

            session.dismissAttachmentErrors()
            assertTrue(session.state.value.attachmentErrors.isEmpty())

            // Send text together with all 3 valid attachments in one message.
            session.updateDraft("Please inspect these 3 items")
            session.send()
            yield()

            assertTrue(session.state.value.attachments.isEmpty())
            assertEquals("", session.state.value.draft)
            assertEquals(1, channel.promptCalls.size)
            val content = channel.promptCalls.single().getValue("content").jsonArray
            assertEquals(4, content.size)
            assertEquals("text", content[0].jsonObject["type"]?.jsonPrimitive?.content)
            assertEquals("Please inspect these 3 items", content[0].jsonObject["text"]?.jsonPrimitive?.content)
            val attachedNames = content.drop(1).map {
                it.jsonObject["ref"]!!.jsonObject["attachment"]!!.jsonObject["name"]!!.jsonPrimitive.content
            }
            assertEquals(listOf("shot1.png", "crash.log", "shot2.jpg"), attachedNames)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `SessionModel attachBatch rejects uploads when per-message limit is reached`(): Unit = runBlocking {
        val channel = RecordingUploadChannel()
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-cap")
            val firstBatch = (1..22).map { i ->
                suspend { Triple("b$i".toByteArray(), "image/png", "img$i.png") }
            }
            session.attachBatch(firstBatch)
            yield()

            assertEquals(MAX_ATTACHMENTS_PER_MESSAGE, session.state.value.attachments.size)
            assertEquals(MAX_ATTACHMENTS_PER_MESSAGE, channel.uploadedNames.size)
            assertFalse(session.state.value.attachmentErrors.isEmpty())
            assertTrue(session.state.value.attachmentErrors.single().contains("limit 20"))

            // Attempting another upload when already at 20 does not upload anything.
            session.attachBatch(listOf(suspend { Triple("extra".toByteArray(), "image/png", "extra.png") }))
            yield()
            assertEquals(MAX_ATTACHMENTS_PER_MESSAGE, channel.uploadedNames.size)
            assertEquals("Up to 20 attachments per message.", session.state.value.attachmentErrors.single())
        } finally {
            host.stop()
        }
    }

    @Test
    fun `preparePickedAttachmentBytes scales oversized native JPEG or PNG images and rejects still-oversized ones`() {
        val fakeSmallJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)

        // 原生 JPEG 像素超 2000px 时必须触发缩放重编码
        var normalizedCalled = false
        val (scaledBytes, scaledMime, scaledName) = preparePickedAttachmentBytes(
            bytes = fakeSmallJpeg,
            reportedMime = "image/jpeg",
            fileName = "camera.jpg",
            mode = AttachmentPickMode.IMAGE,
            inspectImageBounds = { ImageBoundsInfo(width = 4000, height = 3000) },
            normalizeImage = {
                normalizedCalled = true
                fakeSmallJpeg to "image/jpeg"
            },
        )
        assertTrue(normalizedCalled)
        assertEquals("image/jpeg", scaledMime)
        assertEquals("camera.jpg", scaledName)
        assertEquals(fakeSmallJpeg.size, scaledBytes.size)

        // 原生 PNG 超过 3.75 MB 时触发压缩，若重编码为 JPEG 则后缀同步为 .jpg
        val oversizedPng = ByteArray(IMAGE_MAX_BYTES + 1024).also {
            it[0] = 0x89.toByte()
            it[1] = 0x50
            it[2] = 0x4E
            it[3] = 0x47
            it[4] = 0x0D
            it[5] = 0x0A
            it[6] = 0x1A
            it[7] = 0x0A
        }
        val (compressedBytes, compressedMime, compressedName) = preparePickedAttachmentBytes(
            bytes = oversizedPng,
            reportedMime = "image/png",
            fileName = "screen.png",
            mode = AttachmentPickMode.IMAGE,
            inspectImageBounds = { ImageBoundsInfo(width = 1800, height = 1200) },
            normalizeImage = { fakeSmallJpeg to "image/jpeg" },
        )
        assertEquals("image/jpeg", compressedMime)
        assertEquals("screen.jpg", compressedName)
        assertEquals(fakeSmallJpeg.size, compressedBytes.size)

        // 缩放后依然超过 3.75 MB 或无法缩小应报 TOO_LARGE
        val stillTooLarge = assertThrows(AttachmentValidationException::class.java) {
            preparePickedAttachmentBytes(
                bytes = oversizedPng,
                reportedMime = "image/png",
                fileName = "huge.png",
                mode = AttachmentPickMode.IMAGE,
                inspectImageBounds = { ImageBoundsInfo(width = 4000, height = 4000) },
                normalizeImage = { null },
            )
        }
        assertEquals(AttachmentFailureReason.TOO_LARGE, stillTooLarge.reason)
    }

    @Test
    fun `estimatePromptBytes excludes large XML files sent as links and counts images in base64`() {
        val largeXml = sh.kettu.kit.model.Attachment(
            id = "xml-1",
            type = "file",
            name = "payload.xml",
            mimeType = "application/xml",
            size = 15 * 1024 * 1024,
        )
        val smallXml = sh.kettu.kit.model.Attachment(
            id = "xml-2",
            type = "text",
            name = "sample.xml",
            mimeType = "application/xml",
            size = 64 * 1024,
        )
        val maxImage = sh.kettu.kit.model.Attachment(
            id = "img-1",
            type = "image",
            name = "photo.jpg",
            mimeType = "image/jpeg",
            size = IMAGE_MAX_BYTES,
        )

        // 15 MB 大 XML 以文件链接发送，不计入 prompt 体积
        assertEquals(5L, estimatePromptBytes("hello", listOf(largeXml)))
        // 64 KB 小 XML 会内联，计入真实字节
        assertEquals(5L + 64L * 1024L, estimatePromptBytes("hello", listOf(smallXml)))
        // 3 张 3.75 MB 图片（base64 共 15 MB）在 20 MB 预算内，5 张（25 MB）超限
        assertTrue(estimatePromptBytes("hello", listOf(maxImage, maxImage, maxImage)) <= MAX_PROMPT_BYTES)
        assertTrue(estimatePromptBytes("hello", List(5) { maxImage }) > MAX_PROMPT_BYTES)
    }
}
