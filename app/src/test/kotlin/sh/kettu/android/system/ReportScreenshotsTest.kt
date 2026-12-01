package sh.kettu.android.system

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings

class ReportScreenshotsTest {

    private lateinit var savedLocale: String

    @BeforeEach
    fun setUp() {
        savedLocale = KettuStrings.currentLocale
        KettuStrings.currentLocale = "en"
    }

    @AfterEach
    fun tearDown() {
        KettuStrings.currentLocale = savedLocale
    }

    @Test
    fun `resolveScreenshotPickerMode routes single remaining slot to Single and 2 or more to Multiple`() {
        assertEquals(ScreenshotPickerMode.Multiple(4), resolveScreenshotPickerMode(attachedCount = 0))
        assertEquals(ScreenshotPickerMode.Multiple(3), resolveScreenshotPickerMode(attachedCount = 1))
        assertEquals(ScreenshotPickerMode.Multiple(2), resolveScreenshotPickerMode(attachedCount = 2))
        assertEquals(ScreenshotPickerMode.Single, resolveScreenshotPickerMode(attachedCount = 3))
        assertEquals(ScreenshotPickerMode.None, resolveScreenshotPickerMode(attachedCount = 4))
        assertEquals(ScreenshotPickerMode.None, resolveScreenshotPickerMode(attachedCount = 5))

        // Loading slots count against remaining capacity.
        assertEquals(ScreenshotPickerMode.Multiple(2), resolveScreenshotPickerMode(attachedCount = 1, loadingCount = 1))
        assertEquals(ScreenshotPickerMode.Single, resolveScreenshotPickerMode(attachedCount = 2, loadingCount = 1))
        assertEquals(ScreenshotPickerMode.None, resolveScreenshotPickerMode(attachedCount = 2, loadingCount = 2))

        // Negative values are clamped safely.
        assertEquals(4, remainingScreenshotSlots(attachedCount = -1, loadingCount = -2))

        // Multiple contract enforces AndroidX PickMultipleVisualMedia's maxItems >= 2 requirement.
        assertThrows(IllegalArgumentException::class.java) {
            ScreenshotPickerMode.Multiple(1)
        }
    }

    @Test
    fun `planReportScreenshotSelection deduplicates existing and in-batch URIs and caps at 4`() {
        val existing = setOf("content://media/1", "content://media/2")
        val plan = planReportScreenshotSelection(
            pickedUris = listOf(
                "content://media/2",
                "content://media/3",
                "content://media/3",
                "  ",
                "content://media/4",
                "content://media/5",
            ),
            existingUris = existing,
            occupiedCount = existing.size,
        )

        assertEquals(listOf("content://media/3", "content://media/4"), plan.acceptedUris)
        assertEquals(2, plan.duplicateCount)
        assertEquals(1, plan.truncatedCount)

        val notice = formatReportScreenshotBatchNotice(plan, emptyList())
        assertEquals(
            "Only the first 2 screenshots were added (limit 4). 2 screenshots were already attached.",
            notice,
        )
    }

    @Test
    fun `planReportScreenshotSelection handles full capacity and duplicate-only selections`() {
        val fullExisting = setOf("u1", "u2", "u3", "u4")
        val fullPlan = planReportScreenshotSelection(
            pickedUris = listOf("u5", "u6"),
            existingUris = fullExisting,
            occupiedCount = 4,
        )
        assertTrue(fullPlan.acceptedUris.isEmpty())
        assertEquals(0, fullPlan.duplicateCount)
        assertEquals(2, fullPlan.truncatedCount)
        assertEquals(
            "Up to 4 screenshots per report.",
            formatReportScreenshotBatchNotice(fullPlan, emptyList()),
        )

        val dupOnlyPlan = planReportScreenshotSelection(
            pickedUris = listOf("u1"),
            existingUris = setOf("u1"),
            occupiedCount = 1,
        )
        assertTrue(dupOnlyPlan.acceptedUris.isEmpty())
        assertEquals(1, dupOnlyPlan.duplicateCount)
        assertEquals(0, dupOnlyPlan.truncatedCount)
        assertEquals(
            "1 screenshot was already attached.",
            formatReportScreenshotBatchNotice(dupOnlyPlan, emptyList()),
        )
    }

    @Test
    fun `removeReportScreenshot deletes target item and restores slot capacity`() {
        val items = (1..4).map { idx ->
            ReportScreenshotAttachment(
                id = "id-$idx",
                sourceUri = "content://shot/$idx",
                displayName = "shot-$idx.png",
                mimeType = "image/png",
                fileExtension = "png",
                bytes = byteArrayOf(idx.toByte()),
                thumbnailBytes = byteArrayOf(idx.toByte()),
                width = 1080,
                height = 1920,
            )
        }
        assertEquals(ScreenshotPickerMode.None, resolveScreenshotPickerMode(items.size))

        val afterRemove = removeReportScreenshot(items, "id-2")
        assertEquals(listOf("id-1", "id-3", "id-4"), afterRemove.map { it.id })
        assertEquals(ScreenshotPickerMode.Single, resolveScreenshotPickerMode(afterRemove.size))

        val afterSecondRemove = removeReportScreenshot(afterRemove, "id-4")
        assertEquals(listOf("id-1", "id-3"), afterSecondRemove.map { it.id })
        assertEquals(ScreenshotPickerMode.Multiple(2), resolveScreenshotPickerMode(afterSecondRemove.size))
    }

    @Test
    fun `computeScaledDimensions and sample size respect 1920px long edge without upscaling`() {
        // Smaller than 1920px stays unchanged.
        assertEquals(ImageDimensions(1080, 1600), computeScaledDimensions(1080, 1600))
        assertEquals(1, computeReportScreenshotSampleSize(1080, 1600))

        // Tall phone screenshot downscales proportionally to 1920px height.
        assertEquals(ImageDimensions(864, 1920), computeScaledDimensions(1440, 3200))

        // Wide 4K landscape screenshot downscales proportionally to 1920px width.
        assertEquals(ImageDimensions(1920, 1080), computeScaledDimensions(3840, 2160))
        assertEquals(2, computeReportScreenshotSampleSize(3840, 2160))
        assertEquals(4, computeReportScreenshotSampleSize(8000, 6000))
    }

    @Test
    fun `encodeReportScreenshotWithinLimit keeps PNG when under 2 MB and falls back to JPEG when over`() {
        val smallPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        var jpegCalled = false
        val keptPng = encodeReportScreenshotWithinLimit(
            width = 1440,
            height = 3200,
            preferPng = true,
            encodePng = { w, h ->
                assertEquals(864, w)
                assertEquals(1920, h)
                smallPng
            },
            encodeJpeg = { _, _, _ ->
                jpegCalled = true
                ByteArray(100)
            },
        )
        assertFalse(jpegCalled)
        assertEquals("image/png", keptPng.mimeType)
        assertEquals("png", keptPng.fileExtension)
        assertEquals(864, keptPng.width)
        assertEquals(1920, keptPng.height)
        assertArrayEquals(smallPng, keptPng.bytes)

        // Oversized PNG falls back through the JPEG quality ladder until <= 2 MB.
        val triedQualities = mutableListOf<Int>()
        val fallbackJpeg = encodeReportScreenshotWithinLimit(
            width = 2000,
            height = 1000,
            preferPng = true,
            maxBytes = 1000,
            encodePng = { _, _ -> ByteArray(1500) },
            encodeJpeg = { w, h, quality ->
                assertEquals(1920, w)
                assertEquals(960, h)
                triedQualities += quality
                if (quality <= 66) ByteArray(800) { quality.toByte() } else ByteArray(1200)
            },
        )
        assertEquals(listOf(85, 76, 66), triedQualities)
        assertEquals("image/jpeg", fallbackJpeg.mimeType)
        assertEquals("jpg", fallbackJpeg.fileExtension)
        assertEquals(800, fallbackJpeg.bytes.size)
    }

    @Test
    fun `encodeReportScreenshotWithinLimit steps down dimensions when minimum JPEG quality still exceeds limit`() {
        val seenWidths = mutableListOf<Int>()
        val result = encodeReportScreenshotWithinLimit(
            width = 1920,
            height = 1080,
            preferPng = false,
            maxBytes = 500,
            encodePng = { _, _ -> error("PNG encoder should not be called when preferPng is false") },
            encodeJpeg = { w, _, _ ->
                seenWidths += w
                if (w <= 1440) ByteArray(420) else ByteArray(900)
            },
        )
        assertEquals("image/jpeg", result.mimeType)
        assertEquals("jpg", result.fileExtension)
        assertEquals(1440, result.width)
        assertEquals(810, result.height)
        assertEquals(420, result.bytes.size)
        assertTrue(seenWidths.contains(1920))
        assertTrue(seenWidths.contains(1440))
    }

    @Test
    fun `encodeReportScreenshotWithinLimit classifies oversized and corrupted failures cleanly`() {
        val tooLarge = assertThrows(ReportScreenshotException::class.java) {
            encodeReportScreenshotWithinLimit(
                width = 1920,
                height = 1080,
                preferPng = false,
                maxBytes = 100,
                encodePng = { _, _ -> null },
                encodeJpeg = { _, _, _ -> ByteArray(500) },
            )
        }
        assertEquals(ReportScreenshotError.TOO_LARGE, tooLarge.error)

        val corrupted = assertThrows(ReportScreenshotException::class.java) {
            encodeReportScreenshotWithinLimit(
                width = 1920,
                height = 1080,
                preferPng = true,
                encodePng = { _, _ -> null },
                encodeJpeg = { _, _, _ -> null },
            )
        }
        assertEquals(ReportScreenshotError.CORRUPTED, corrupted.error)

        val badDims = assertThrows(ReportScreenshotException::class.java) {
            encodeReportScreenshotWithinLimit(
                width = 0,
                height = 100,
                preferPng = false,
                encodePng = { _, _ -> null },
                encodeJpeg = { _, _, _ -> ByteArray(10) },
            )
        }
        assertEquals(ReportScreenshotError.CORRUPTED, badDims.error)
    }

    @Test
    fun `entry path normalization and PNG magic detection produce backend-safe paths`() {
        assertEquals("screenshots/screenshot-1.png", reportScreenshotEntryPath(0, "PNG"))
        assertEquals("screenshots/screenshot-2.jpg", reportScreenshotEntryPath(1, "jpeg"))
        assertEquals("screenshots/screenshot-3.jpg", reportScreenshotEntryPath(2, "../evil"))
        assertEquals("screenshots/screenshot-4.jpg", reportScreenshotEntryPath(3, "heic"))

        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00)
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertTrue(isPngMagic(pngBytes))
        assertFalse(isPngMagic(jpegBytes))
        assertFalse(isPngMagic(byteArrayOf()))
    }

    @Test
    fun `formatReportScreenshotError and batch notices localize in English and Simplified Chinese`() {
        val emptyPlan = ScreenshotSelectionPlan(emptyList(), duplicateCount = 0, truncatedCount = 0)
        assertNull(formatReportScreenshotBatchNotice(emptyPlan, emptyList()))
        assertEquals(
            "The selected image is corrupted or unsupported.",
            formatReportScreenshotBatchNotice(emptyPlan, listOf(ReportScreenshotError.CORRUPTED)),
        )
        assertEquals(
            "2 screenshots couldn't be attached.",
            formatReportScreenshotBatchNotice(
                emptyPlan,
                listOf(ReportScreenshotError.UNREADABLE, ReportScreenshotError.OUT_OF_MEMORY),
            ),
        )

        KettuStrings.currentLocale = "zh-CN"
        assertEquals("无法读取所选图片。", formatReportScreenshotError(ReportScreenshotError.UNREADABLE))
        assertEquals("内存不足，无法处理所选图片。", formatReportScreenshotError(ReportScreenshotError.OUT_OF_MEMORY))
        assertEquals(
            "有 2 张截图未能添加。",
            formatReportScreenshotBatchNotice(
                emptyPlan,
                listOf(ReportScreenshotError.UNREADABLE, ReportScreenshotError.TOO_LARGE),
            ),
        )
    }
}
