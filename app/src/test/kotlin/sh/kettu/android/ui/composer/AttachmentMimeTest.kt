package sh.kettu.android.ui.composer

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

/**
 * Unit tests for composer attachment MIME sniffing and bounded stream reading.
 */
class AttachmentMimeTest {

    @Test
    fun `detects PNG and JPEG MIME types from magic bytes even when provider reports generic or mismatched image MIME`() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0)
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0)
        val gif = "GIF89a1234".toByteArray(Charsets.US_ASCII)
        val webp = "RIFF1234WEBP".toByteArray(Charsets.US_ASCII)

        assertEquals("image/png", resolveAttachmentMimeType(png, null, "Screenshot_1", "image/jpeg"))
        assertEquals("image/jpeg", resolveAttachmentMimeType(jpeg, null, "IMG_0001.jpg", "image/png"))
        assertEquals("image/jpeg", resolveAttachmentMimeType(jpeg, "image/png", "photo", "image/png"))
        assertEquals("image/jpeg", resolveAttachmentMimeType(jpeg, "application/octet-stream", "photo.bin", "application/octet-stream"))
        assertEquals("image/gif", resolveAttachmentMimeType(gif, "image/*", "anim.gif", "image/png"))
        assertEquals("image/webp", resolveAttachmentMimeType(webp, null, "pic.webp", "image/png"))
    }

    @Test
    fun `falls back to reported MIME, extension, and fallback for non-image files`() {
        val text = "hello world".toByteArray(Charsets.UTF_8)

        assertEquals("text/plain", resolveAttachmentMimeType(text, "text/plain", "notes.txt", "application/octet-stream"))
        assertEquals("application/pdf", resolveAttachmentMimeType(text, null, "spec.pdf", "application/octet-stream"))
        assertEquals("application/json", resolveAttachmentMimeType(text, "application/octet-stream", "config.json", "application/octet-stream"))
        assertEquals("application/octet-stream", resolveAttachmentMimeType(text, null, "blob", "application/octet-stream"))
    }

    @Test
    fun `readBoundedBytes reads up to limit and rejects oversized streams`() {
        val exact = ByteArray(1024) { it.toByte() }
        assertArrayEquals(exact, readBoundedBytes(ByteArrayInputStream(exact), maxBytes = 1024))

        val tooLarge = ByteArray(1025) { it.toByte() }
        assertThrows(IllegalStateException::class.java) {
            readBoundedBytes(ByteArrayInputStream(tooLarge), maxBytes = 1024)
        }
    }
}
