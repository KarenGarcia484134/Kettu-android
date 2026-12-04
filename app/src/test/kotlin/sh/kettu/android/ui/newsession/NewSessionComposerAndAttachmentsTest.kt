package sh.kettu.android.ui.newsession

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SharedFile
import sh.kettu.android.ui.composer.AttachmentFailureReason
import sh.kettu.android.ui.composer.AttachmentValidationException
import sh.kettu.android.ui.composer.MAX_ATTACHMENTS_PER_MESSAGE
import sh.kettu.android.ui.composer.discardCameraCaptureFile
import sh.kettu.android.ui.composer.prepareCameraCaptureFile
import sh.kettu.kit.model.ActiveSpeed
import sh.kettu.kit.model.Attachment
import sh.kettu.kit.model.ConfigOption
import sh.kettu.kit.model.ConfigValue
import java.io.File

/**
 * Unit tests for New Session split permission/model pills (including reasoning effort, speed tier,
 * Ultracode, and TalkBack labels), staged attachments lifecycle, and camera temp file hygiene.
 */
class NewSessionComposerAndAttachmentsTest {

    @BeforeEach
    fun resetLocale() {
        KettuStrings.currentLocale = "en"
    }

    private class FakeAttachmentStorage : NewSessionAttachmentStorage {
        val sharedBytes = linkedMapOf<String, Pair<ByteArray, String>>()
        val tempBytes = linkedMapOf<String, ByteArray>()
        val discardedShared = mutableListOf<String>()
        val discardedTemp = mutableListOf<String>()
        private var tempSeq = 0

        override fun readShared(file: SharedFile): Pair<ByteArray, String> =
            sharedBytes[file.path] ?: error("Missing shared file ${file.path}")

        override fun discardShared(file: SharedFile) {
            discardedShared += file.path
            sharedBytes.remove(file.path)
        }

        override fun saveTemp(
            bytes: ByteArray,
            mimeType: String,
            name: String,
        ): NewSessionPendingAttachment.Source.LocalTemp {
            val safeName = sanitizeStagedFileName(name)
            val path = "/fake/new-session-in/${++tempSeq}/$safeName"
            tempBytes[path] = bytes.copyOf()
            return NewSessionPendingAttachment.Source.LocalTemp(
                path = path,
                mimeType = mimeType,
                name = safeName,
            )
        }

        override fun readTemp(source: NewSessionPendingAttachment.Source.LocalTemp): ByteArray =
            tempBytes[source.path] ?: error("Missing temp file ${source.path}")

        override fun discardTemp(source: NewSessionPendingAttachment.Source.LocalTemp) {
            discardedTemp += source.path
            tempBytes.remove(source.path)
        }

        override fun createThumbnail(bytes: ByteArray, mimeType: String): String? =
            if (mimeType.startsWith("image/")) "data:image/jpeg;base64,thumb-${bytes.size}" else null
    }

    private fun modeOption(value: String = "default") = ConfigOption(
        id = "mode",
        name = "Permission mode",
        category = ConfigOption.Category.MODE,
        type = "select",
        value = ConfigValue.Text(value),
        choices = listOf(
            ConfigOption.Choice("default", "Default"),
            ConfigOption.Choice("acceptEdits", "Accept edits"),
            ConfigOption.Choice("plan", "Plan"),
            ConfigOption.Choice("bypassPermissions", "Full access"),
        ),
    )

    private fun modelOption(
        value: String = "gemini-4-neon",
        choices: List<ConfigOption.Choice> = listOf(
            ConfigOption.Choice("gemini-4-neon", "Gemini 4 Neon"),
            ConfigOption.Choice("opus-4.5", "Opus 4.5 (1M context)"),
            ConfigOption.Choice("gpt-5.4", "GPT-5.4"),
        ),
    ) = ConfigOption(
        id = "model",
        name = "Model",
        category = ConfigOption.Category.MODEL,
        type = "select",
        value = ConfigValue.Text(value),
        choices = choices,
    )

    private fun effortOption(
        value: String,
        heading: String = "Thinking",
        choices: List<ConfigOption.Choice>,
    ) = ConfigOption(
        id = "thought_level",
        name = heading,
        category = ConfigOption.Category.THOUGHT_LEVEL,
        type = "select",
        value = ConfigValue.Text(value),
        choices = choices,
    )

    private fun speedOption(tier: String) = ConfigOption(
        id = "service-tier",
        name = "Speed",
        category = ConfigOption.Category.MODEL_CONFIG,
        type = "select",
        value = ConfigValue.Text(tier),
        choices = listOf(
            ConfigOption.Choice("default", "Standard"),
            ConfigOption.Choice("priority", "Fast"),
            ConfigOption.Choice("ultrafast", "Ultrafast"),
        ),
    )

    private fun ultracodeSwitch(enabled: Boolean) = ConfigOption(
        id = "ultracode",
        name = "Ultracode",
        category = ConfigOption.Category.MODEL_CONFIG,
        type = "boolean",
        value = ConfigValue.Bool(enabled),
    )

    @Test
    fun `splits mode and model pills, displays non-default effort and speed, and fixes model accessibility label`() {
        val options = listOf(
            modeOption("bypassPermissions"),
            modelOption("gpt-5.4"),
            effortOption(
                value = "xhigh",
                choices = listOf(
                    ConfigOption.Choice("low", "Low"),
                    ConfigOption.Choice("medium", "Medium"),
                    ConfigOption.Choice("high", "High"),
                    ConfigOption.Choice("xhigh", "XHigh"),
                ),
            ),
            speedOption("ultrafast"),
        )

        val pills = resolveNewSessionComposerPills(
            options = options,
            agentId = "codex",
            agentName = "Codex",
            includeMode = true,
        )

        val mode = requireNotNull(pills.mode)
        assertEquals("bypassPermissions", mode.value)
        assertEquals("Full access", mode.rawLabel)
        assertEquals("Bypass", mode.label)
        assertTrue(mode.dangerous)

        val model = requireNotNull(pills.model)
        assertEquals("GPT-5.4", model.modelName)
        assertEquals(ActiveSpeed(ActiveSpeed.Tier.ULTRAFAST, "Ultrafast", isSelect = true), model.activeSpeed)
        assertEquals("XHigh", model.effortLabel)
        assertFalse(model.ultracodeOn)
        // Accessibility label describes model, speed, and effort — never permission mode.
        assertEquals("Model, GPT-5.4, Ultrafast, XHigh", model.accessibilityLabel)
        assertFalse(model.accessibilityLabel.contains("Full access"))
        assertFalse(model.accessibilityLabel.contains("Bypass"))

        // Model sheet excludes MODE because it has its own standalone pill and sheet.
        assertTrue(pills.modelSheetOptions.none { it.category == ConfigOption.Category.MODE })
        assertEquals(listOf("model", "thought_level", "service-tier"), pills.modelSheetOptions.map { it.id })
    }

    @Test
    fun `hides default effort suffix, strips Pi heading prefix, and prioritizes Ultracode over effort`() {
        val claudeDefault = resolveNewSessionComposerPills(
            options = listOf(
                modeOption("default"),
                modelOption("opus-4.5"),
                effortOption(
                    value = "default",
                    choices = listOf(
                        ConfigOption.Choice("default", "Default (High)"),
                        ConfigOption.Choice("low", "Low"),
                        ConfigOption.Choice("high", "High"),
                    ),
                ),
            ),
            agentId = "claude-code",
            agentName = "Claude Code",
        )
        assertEquals("Ask", claudeDefault.mode?.label)
        assertFalse(claudeDefault.mode?.dangerous == true)
        assertEquals("Opus 4.5", claudeDefault.model?.modelName)
        assertNull(claudeDefault.model?.effortLabel)
        assertEquals("Model, Opus 4.5", claudeDefault.model?.accessibilityLabel)

        val piEffort = resolveNewSessionComposerPills(
            options = listOf(
                modelOption("gemini-4-neon"),
                effortOption(
                    value = "high",
                    heading = "Thinking",
                    choices = listOf(
                        ConfigOption.Choice("low", "Thinking: low"),
                        ConfigOption.Choice("medium", "Thinking: medium"),
                        ConfigOption.Choice("high", "Thinking: high"),
                    ),
                ),
            ),
            agentId = "pi",
            agentName = "Pi",
        )
        assertNull(piEffort.mode)
        assertEquals("high", piEffort.model?.effortLabel)
        assertEquals("Model, Gemini 4 Neon, high", piEffort.model?.accessibilityLabel)

        val ultracode = resolveNewSessionComposerPills(
            options = listOf(
                modeOption("acceptEdits"),
                modelOption("opus-4.5"),
                effortOption(
                    value = "high",
                    choices = listOf(
                        ConfigOption.Choice("low", "Low"),
                        ConfigOption.Choice("high", "High"),
                    ),
                ),
                ultracodeSwitch(true),
            ),
            agentId = "claude-code",
            agentName = "Claude Code",
        )
        assertTrue(ultracode.model?.ultracodeOn == true)
        assertNull(ultracode.model?.effortLabel)
        assertEquals("Model, Opus 4.5, Ultracode", ultracode.model?.accessibilityLabel)
    }

    @Test
    fun `workflow mode omits permission pill and mode-only agent omits empty model pill`() {
        val workflowPills = resolveNewSessionComposerPills(
            options = listOf(modeOption("default"), modelOption("gpt-5.4")),
            agentId = "codex",
            agentName = "Codex",
            includeMode = false,
        )
        assertNull(workflowPills.mode)
        assertEquals("GPT-5.4", workflowPills.model?.modelName)
        assertTrue(workflowPills.modelSheetOptions.none { it.category == ConfigOption.Category.MODE })

        val modeOnly = resolveNewSessionComposerPills(
            options = listOf(modeOption("plan")),
            agentId = "custom",
            agentName = "Custom",
            includeMode = true,
        )
        assertEquals("Plan", modeOnly.mode?.label)
        assertNull(modeOnly.model)
        assertTrue(modeOnly.modelSheetOptions.isEmpty())
    }

    @Test
    fun `attachments controller stages shared and picked items, enforces cap, and tolerates partial failures`() = runBlocking {
        val storage = FakeAttachmentStorage()
        storage.sharedBytes["/cache/shared-in/1/shot.png"] = byteArrayOf(1, 2, 3, 4) to "image/png"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = NewSessionAttachmentsController(
            scope = scope,
            storage = storage,
            ioDispatcher = Dispatchers.Unconfined,
            maxCount = MAX_ATTACHMENTS_PER_MESSAGE,
        )
        try {
            val shared = SharedFile(path = "/cache/shared-in/1/shot.png", name = "shot.png", mimeType = "image/png")
            controller.importSharedFiles(listOf(shared))
            // Second call with the same shared file is idempotent.
            controller.importSharedFiles(listOf(shared))

            assertEquals(1, controller.state.value.items.size)
            val sharedPreview = controller.state.value.previewAttachments.single()
            assertEquals("image", sharedPreview.type)
            assertEquals("shot.png", sharedPreview.name)
            assertEquals(4, sharedPreview.size)
            assertEquals("data:image/jpeg;base64,thumb-4", sharedPreview.thumb)

            var addedHits = 0
            controller.addPickedBatch(
                loads = listOf(
                    suspend { Triple("hello".toByteArray(), "text/plain", "notes.txt") },
                    suspend {
                        throw AttachmentValidationException(
                            reason = AttachmentFailureReason.TOO_LARGE,
                            fileName = "big.zip",
                            message = "big.zip exceeds the 20 MB limit.",
                        )
                    },
                    suspend { Triple(ByteArray(10), "application/pdf", "spec.pdf") },
                ),
                onAdded = { addedHits += 1 },
            )

            assertEquals(1, addedHits)
            assertFalse(controller.state.value.isBusy)
            assertEquals(listOf("shot.png", "notes.txt", "spec.pdf"), controller.state.value.previewAttachments.map { it.name })
            assertEquals(listOf("image", "text", "file"), controller.state.value.previewAttachments.map { it.type })
            assertEquals(listOf("big.zip exceeds the 20 MB limit."), controller.state.value.errors)

            controller.dismissErrors()
            assertTrue(controller.state.value.errors.isEmpty())

            // Adding 19 more items when 3 are already staged caps at 20 and reports the truncation.
            val overflowLoads = (1..19).map { idx ->
                suspend { Triple(byteArrayOf(idx.toByte()), "image/jpeg", "img$idx.jpg") }
            }
            controller.addPickedBatch(overflowLoads)
            assertEquals(MAX_ATTACHMENTS_PER_MESSAGE, controller.state.value.items.size)
            assertEquals(
                listOf("Only the first 17 attachments were added (limit 20)."),
                controller.state.value.errors,
            )

            // Removing one staged local temp attachment deletes its cached file.
            val noteId = controller.state.value.items.first { it.preview.name == "notes.txt" }.id
            controller.remove(noteId)
            assertEquals(MAX_ATTACHMENTS_PER_MESSAGE - 1, controller.state.value.items.size)
            assertTrue(storage.discardedTemp.any { it.endsWith("/notes.txt") })
        } finally {
            controller.dispose()
            scope.cancel()
        }
    }

    @Test
    fun `uploadAll rolls back remote uploads on failure and preserves local staged items for retry or host switch`() = runBlocking {
        val storage = FakeAttachmentStorage()
        storage.sharedBytes["/cache/shared-in/a/shared.png"] = byteArrayOf(7, 8) to "image/png"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = NewSessionAttachmentsController(
            scope = scope,
            storage = storage,
            ioDispatcher = Dispatchers.Unconfined,
        )
        try {
            controller.importSharedFiles(listOf(SharedFile("/cache/shared-in/a/shared.png", "shared.png", "image/png")))
            controller.addPickedBatch(
                listOf(
                    suspend { Triple("pdf".toByteArray(), "application/pdf", "brief.pdf") },
                ),
            )
            assertEquals(2, controller.state.value.items.size)

            // First attempt fails on the second attachment: first remote upload is rolled back, local items stay intact.
            val rolledBack = mutableListOf<String>()
            var attempt = 0
            assertThrows(IllegalStateException::class.java) {
                runBlocking {
                    controller.uploadAll(
                        items = controller.state.value.items,
                        upload = { bytes, mime, name, thumb ->
                            attempt += 1
                            if (attempt == 2) error("Host disconnected")
                            Attachment(id = "remote-$attempt", type = "image", name = name, mimeType = mime, size = bytes.size, thumb = thumb)
                        },
                        rollback = { rolledBack += it },
                    )
                }
            }
            assertEquals(listOf("remote-1"), rolledBack)
            assertEquals(2, controller.state.value.items.size)

            // Retry (e.g., after switching target host) succeeds and markSent cleans both local and shared caches.
            val uploadedToNewHost = mutableListOf<String>()
            val snapshot = controller.state.value.items
            val uploaded = controller.uploadAll(
                items = snapshot,
                upload = { bytes, mime, name, thumb ->
                    uploadedToNewHost += name
                    Attachment(
                        id = "host2-${uploadedToNewHost.size}",
                        type = if (mime.startsWith("image/")) "image" else "file",
                        name = name,
                        mimeType = mime,
                        size = bytes.size,
                        thumb = thumb,
                    )
                },
                rollback = { error("Should not roll back on success") },
            )
            assertEquals(listOf("shared.png", "brief.pdf"), uploaded.map { it.name })
            controller.markSent(snapshot.map { it.id }.toSet())

            assertTrue(controller.state.value.isEmpty)
            assertEquals(listOf("/cache/shared-in/a/shared.png"), storage.discardedShared)
            assertTrue(storage.discardedTemp.any { it.endsWith("/brief.pdf") })
        } finally {
            controller.dispose()
            scope.cancel()
        }
    }

    @Test
    fun `dispose cleans unsent local temp files without deleting incoming shared files`() = runBlocking {
        val storage = FakeAttachmentStorage()
        storage.sharedBytes["/cache/shared-in/s/keep.png"] = byteArrayOf(1, 2) to "image/png"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = NewSessionAttachmentsController(
            scope = scope,
            storage = storage,
            ioDispatcher = Dispatchers.Unconfined,
        )
        controller.importSharedFiles(listOf(SharedFile("/cache/shared-in/s/keep.png", "keep.png", "image/png")))
        controller.addPickedBatch(listOf(suspend { Triple(byteArrayOf(3, 4), "image/jpeg", "camera.jpg") }))

        // Cancel compose scope before dispose to confirm cleanup still executes cleanly.
        scope.cancel()
        controller.dispose()

        assertTrue(storage.discardedShared.isEmpty())
        assertTrue(storage.discardedTemp.any { it.endsWith("/camera.jpg") })
    }

    @Test
    fun `camera capture file isolates per-capture folder, prunes stale captures, and refuses outside paths`(@TempDir tempDir: File) {
        val root = File(tempDir, "camera-captures")
        val staleFolder = File(root, "stale-id").apply { mkdirs() }
        val staleFile = File(staleFolder, "IMG_old.jpg").apply { writeBytes(byteArrayOf(1)) }
        staleFolder.setLastModified(1_000L)

        val nowMs = 1_000L + 48L * 60L * 60L * 1000L
        val created = prepareCameraCaptureFile(cacheDir = tempDir, nowMs = nowMs)
        assertFalse(staleFolder.exists())
        assertFalse(staleFile.exists())
        assertTrue(created.name.startsWith("IMG_"))
        assertTrue(created.name.endsWith(".jpg"))
        assertTrue(created.parentFile?.exists() == true)

        // Discarding removes the isolated capture folder.
        discardCameraCaptureFile(tempDir, created)
        assertFalse(created.parentFile?.exists() == true)

        // Discarding a file outside camera-captures must not delete it.
        val outsideDir = File(tempDir, "other").apply { mkdirs() }
        val outsideFile = File(outsideDir, "important.jpg").apply { writeBytes(byteArrayOf(9)) }
        discardCameraCaptureFile(tempDir, outsideFile)
        assertTrue(outsideFile.exists())
    }

    @Test
    fun `new camera strings have Simplified Chinese translations`() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            assertEquals("使用相机拍摄一张新照片", KettuStrings.t("Capture a new photo with the camera"))
            assertEquals("需要相机权限才能拍照。", KettuStrings.t("Camera access is needed to take a photo."))
            assertEquals("此设备上没有可用的相机。", KettuStrings.t("Camera is not available on this device."))
        } finally {
            KettuStrings.currentLocale = prev
        }
    }
}
