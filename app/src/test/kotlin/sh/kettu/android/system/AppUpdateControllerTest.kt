package sh.kettu.android.system

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.BufferedSource
import okio.Timeout
import okio.buffer
import okio.source
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.android.ui.common.formatApkSize
import sh.kettu.kit.update.AndroidReleaseInfo
import sh.kettu.kit.update.AppUpdateHelper
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class AppUpdateControllerTest {

    private class InMemoryUpdatePrefs : AppUpdatePrefs {
        private val longs = mutableMapOf<String, Long>()
        private val strings = mutableMapOf<String, String>()

        override fun getLong(key: String, defaultValue: Long): Long = longs[key] ?: defaultValue
        override fun putLong(key: String, value: Long) {
            longs[key] = value
        }

        override fun getString(key: String, defaultValue: String?): String? = strings[key] ?: defaultValue
        override fun putString(key: String, value: String) {
            strings[key] = value
        }
    }

    /**
     * Fake OkHttp [Call] whose response stream delivers one initial chunk and then blocks on the
     * second read until [cancel] aborts the underlying I/O or [unblock] releases it.
     */
    private class BlockingDownloadCall(
        private val req: Request,
        private val firstChunk: ByteArray,
        private val remainingChunk: ByteArray,
        private val throwOnCancel: Boolean = true,
    ) : Call {
        val firstChunkRead = CountDownLatch(1)
        val enteredBlockingRead = CountDownLatch(1)
        val streamClosed = CountDownLatch(1)
        val cancelInvoked = CountDownLatch(1)
        private val releaseBlockingRead = CountDownLatch(1)
        private val executed = AtomicBoolean(false)
        private val canceled = AtomicBoolean(false)

        fun unblock() {
            releaseBlockingRead.countDown()
        }

        override fun request(): Request = req

        override fun execute(): Response {
            executed.set(true)
            if (canceled.get() && throwOnCancel) {
                throw IOException("Canceled")
            }
            val totalLength = (firstChunk.size + remainingChunk.size).toLong()
            val stream = object : InputStream() {
                private var stage = 0

                override fun read(): Int {
                    val single = ByteArray(1)
                    val count = read(single, 0, 1)
                    return if (count < 0) -1 else single[0].toInt() and 0xff
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    return when (stage) {
                        0 -> {
                            stage = 1
                            val count = minOf(len, firstChunk.size)
                            System.arraycopy(firstChunk, 0, b, off, count)
                            firstChunkRead.countDown()
                            count
                        }
                        1 -> {
                            stage = 2
                            enteredBlockingRead.countDown()
                            releaseBlockingRead.await(5, TimeUnit.SECONDS)
                            if (canceled.get() && throwOnCancel) {
                                throw IOException("Canceled")
                            }
                            if (remainingChunk.isEmpty()) return -1
                            val count = minOf(len, remainingChunk.size)
                            System.arraycopy(remainingChunk, 0, b, off, count)
                            count
                        }
                        else -> -1
                    }
                }

                override fun close() {
                    streamClosed.countDown()
                }
            }
            val body = object : ResponseBody() {
                override fun contentType(): MediaType = "application/vnd.android.package-archive".toMediaType()
                override fun contentLength(): Long = totalLength
                override fun source(): BufferedSource = stream.source().buffer()
            }
            return Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body)
                .build()
        }

        override fun enqueue(responseCallback: Callback) {
            throw UnsupportedOperationException("Async enqueue not used in unit tests")
        }

        override fun cancel() {
            canceled.set(true)
            cancelInvoked.countDown()
            releaseBlockingRead.countDown()
        }

        override fun isExecuted(): Boolean = executed.get()
        override fun isCanceled(): Boolean = canceled.get()
        override fun timeout(): Timeout = Timeout.NONE
        override fun clone(): Call = BlockingDownloadCall(req, firstChunk, remainingChunk, throwOnCancel)
    }

    /** Fake OkHttp [Call] that immediately serves an in-memory payload or fails with an exception. */
    private class ImmediateCall(
        private val req: Request,
        private val payload: ByteArray? = null,
        private val failure: IOException? = null,
    ) : Call {
        private val executed = AtomicBoolean(false)
        private val canceled = AtomicBoolean(false)

        override fun request(): Request = req

        override fun execute(): Response {
            executed.set(true)
            if (canceled.get()) throw IOException("Canceled")
            if (failure != null) throw failure
            val bytes = payload ?: ByteArray(0)
            val body = object : ResponseBody() {
                override fun contentType(): MediaType = "application/vnd.android.package-archive".toMediaType()
                override fun contentLength(): Long = bytes.size.toLong()
                override fun source(): BufferedSource = ByteArrayInputStream(bytes).source().buffer()
            }
            return Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body)
                .build()
        }

        override fun enqueue(responseCallback: Callback) {
            throw UnsupportedOperationException("Async enqueue not used in unit tests")
        }

        override fun cancel() {
            canceled.set(true)
        }

        override fun isExecuted(): Boolean = executed.get()
        override fun isCanceled(): Boolean = canceled.get()
        override fun timeout(): Timeout = Timeout.NONE
        override fun clone(): Call = ImmediateCall(req, payload, failure)
    }

    private fun testController(
        updatesDir: File,
        callFactory: Call.Factory,
        canInstallPackages: Boolean = true,
        launchedApks: MutableList<File> = CopyOnWriteArrayList(),
    ): AppUpdateController = AppUpdateController(
        updatesDir = updatesDir,
        latestUrl = AppUpdateHelper.DEFAULT_LATEST_URL,
        callFactoryProvider = { callFactory },
        mainDispatcher = Dispatchers.Default,
        ioDispatcher = Dispatchers.IO,
        prefs = InMemoryUpdatePrefs(),
        canInstallPackages = { canInstallPackages },
        launchInstaller = { _, file ->
            launchedApks.add(file)
            Result.success(Unit)
        },
        openPermissionSettingsAction = {},
        userAgentProvider = { "Kettu/0.0.18 (android; arm64_v8a)" },
        currentVersionProvider = { "0.0.18" },
        autoCleanupOnInit = false,
    )

    private fun testRelease(version: String, payload: ByteArray): AndroidReleaseInfo = AndroidReleaseInfo(
        version = version,
        tag = "v$version",
        publishedAtMs = 1_764_000_000_000L,
        url = "https://download.kettu.sh/android/download/v$version/Kettu.apk",
        sizeBytes = payload.size.toLong(),
        sha256 = AppUpdateHelper.sha256Hex(payload),
        notes = null,
    )

    private suspend fun awaitCondition(timeoutMs: Long = 3_000L, condition: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!condition()) {
                delay(10L)
            }
        }
    }

    @Test
    fun `cancelDownload aborts active OkHttp Call, removes part file, and never reverts state to Downloading or Failed`(
        @TempDir tempDir: Path,
    ) = runBlocking {
        val updatesDir = File(tempDir.toFile(), "updates")
        val firstChunk = ByteArray(1024) { 0x11 }
        val secondChunk = ByteArray(2048) { 0x22 }
        val fullPayload = firstChunk + secondChunk
        val release = testRelease("0.0.19", fullPayload)

        val activeCallDeferred = CompletableDeferred<BlockingDownloadCall>()
        val controller = testController(
            updatesDir = updatesDir,
            callFactory = Call.Factory { req ->
                BlockingDownloadCall(req, firstChunk, secondChunk, throwOnCancel = true).also {
                    activeCallDeferred.complete(it)
                }
            },
        )

        val statesAfterCancel = CopyOnWriteArrayList<AppUpdateState>()
        val canceledFlag = AtomicBoolean(false)
        val collector = launch(Dispatchers.Default) {
            controller.state.collect { st ->
                if (canceledFlag.get()) {
                    statesAfterCancel.add(st)
                }
            }
        }

        try {
            controller.downloadAndInstall(release)
            val activeCall = withTimeout(3_000L) { activeCallDeferred.await() }
            assertTrue(activeCall.enteredBlockingRead.await(3, TimeUnit.SECONDS), "Download should reach blocking read")
            awaitCondition {
                controller.state.value is AppUpdateState.Downloading &&
                    updatesDir.listFiles().orEmpty().any { it.name.endsWith(".apk.part") }
            }

            canceledFlag.set(true)
            controller.cancelDownload()

            assertTrue(activeCall.cancelInvoked.await(2, TimeUnit.SECONDS), "Active OkHttp Call must be cancelled")
            assertTrue(activeCall.isCanceled(), "Active OkHttp Call should report canceled")
            assertTrue(activeCall.streamClosed.await(2, TimeUnit.SECONDS), "Blocked download stream should close promptly")
            assertEquals(AppUpdateState.Available(release), controller.state.value)

            // Wait past the 120ms progress emit throttle to verify no late state overwrite occurs.
            delay(250L)

            assertEquals(AppUpdateState.Available(release), controller.state.value)
            assertFalse(
                statesAfterCancel.any {
                    it is AppUpdateState.Downloading ||
                        it is AppUpdateState.Verifying ||
                        it is AppUpdateState.ReadyToInstall ||
                        it is AppUpdateState.Failed
                },
                "Cancelled download must not revert state to Downloading/Verifying/ReadyToInstall/Failed: $statesAfterCancel",
            )
            assertTrue(
                updatesDir.listFiles().orEmpty().none { it.name.endsWith(".part") },
                "Partial .apk.part files should be cleaned up after cancellation",
            )
            assertFalse(
                File(updatesDir, "Kettu-${release.version}.apk").exists(),
                "Cancelled download must not leave a final APK",
            )
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun `cancelDownload drops late stream chunks even when underlying stream returns data instead of throwing`(
        @TempDir tempDir: Path,
    ) = runBlocking {
        val updatesDir = File(tempDir.toFile(), "updates")
        val firstChunk = ByteArray(1024) { 0x33 }
        val secondChunk = ByteArray(1024) { 0x44 }
        val fullPayload = firstChunk + secondChunk
        val release = testRelease("0.0.20", fullPayload)

        val activeCallDeferred = CompletableDeferred<BlockingDownloadCall>()
        val controller = testController(
            updatesDir = updatesDir,
            callFactory = Call.Factory { req ->
                BlockingDownloadCall(req, firstChunk, secondChunk, throwOnCancel = false).also {
                    activeCallDeferred.complete(it)
                }
            },
        )

        val statesAfterCancel = CopyOnWriteArrayList<AppUpdateState>()
        val canceledFlag = AtomicBoolean(false)
        val collector = launch(Dispatchers.Default) {
            controller.state.collect { st ->
                if (canceledFlag.get()) {
                    statesAfterCancel.add(st)
                }
            }
        }

        try {
            controller.downloadAndInstall(release)
            val activeCall = withTimeout(3_000L) { activeCallDeferred.await() }
            assertTrue(activeCall.enteredBlockingRead.await(3, TimeUnit.SECONDS))
            awaitCondition { controller.state.value is AppUpdateState.Downloading }

            // Wait > 120ms so a naive loop without generation checks would emit another Downloading state.
            delay(150L)
            canceledFlag.set(true)
            controller.cancelDownload()

            assertTrue(activeCall.streamClosed.await(2, TimeUnit.SECONDS))
            delay(200L)

            assertEquals(AppUpdateState.Available(release), controller.state.value)
            assertFalse(
                statesAfterCancel.any {
                    it is AppUpdateState.Downloading ||
                        it is AppUpdateState.Verifying ||
                        it is AppUpdateState.ReadyToInstall ||
                        it is AppUpdateState.Failed
                },
                "Late chunks after cancellation must never overwrite state: $statesAfterCancel",
            )
            assertTrue(updatesDir.listFiles().orEmpty().none { it.name.endsWith(".part") })
            assertFalse(File(updatesDir, "Kettu-${release.version}.apk").exists())
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun `starting a new download supersedes active Call, cleans old part file, and completes new download`(
        @TempDir tempDir: Path,
    ) = runBlocking {
        val updatesDir = File(tempDir.toFile(), "updates")
        val oldPayload = ByteArray(2048) { 0x55 }
        val newPayload = ByteArray(1536) { 0x66 }
        val oldRelease = testRelease("0.0.21", oldPayload)
        val newRelease = testRelease("0.0.22", newPayload)

        val callCount = AtomicInteger(0)
        val firstCallDeferred = CompletableDeferred<BlockingDownloadCall>()
        val launchedApks = CopyOnWriteArrayList<File>()
        val controller = testController(
            updatesDir = updatesDir,
            callFactory = Call.Factory { req ->
                if (callCount.getAndIncrement() == 0) {
                    BlockingDownloadCall(
                        req = req,
                        firstChunk = oldPayload.copyOfRange(0, 512),
                        remainingChunk = oldPayload.copyOfRange(512, oldPayload.size),
                        throwOnCancel = true,
                    ).also { firstCallDeferred.complete(it) }
                } else {
                    ImmediateCall(req = req, payload = newPayload)
                }
            },
            launchedApks = launchedApks,
        )

        controller.downloadAndInstall(oldRelease)
        val firstCall = withTimeout(3_000L) { firstCallDeferred.await() }
        assertTrue(firstCall.enteredBlockingRead.await(3, TimeUnit.SECONDS))
        awaitCondition { updatesDir.listFiles().orEmpty().any { it.name.endsWith(".apk.part") } }

        controller.downloadAndInstall(newRelease)

        assertTrue(firstCall.cancelInvoked.await(2, TimeUnit.SECONDS), "Superseded Call must be cancelled")
        assertTrue(firstCall.streamClosed.await(2, TimeUnit.SECONDS))
        awaitCondition { controller.state.value is AppUpdateState.ReadyToInstall }

        val ready = controller.state.value as AppUpdateState.ReadyToInstall
        assertEquals(newRelease, ready.release)
        assertTrue(ready.apkFile.isFile)
        assertArrayEquals(newPayload, ready.apkFile.readBytes())
        assertEquals(listOf(ready.apkFile), launchedApks)
        assertTrue(updatesDir.listFiles().orEmpty().none { it.name.endsWith(".part") })
    }

    @Test
    fun `non-cancellation IO failure transitions to Failed and removes incomplete part file`(
        @TempDir tempDir: Path,
    ) = runBlocking {
        val updatesDir = File(tempDir.toFile(), "updates")
        val payload = ByteArray(1024) { 0x77 }
        val release = testRelease("0.0.23", payload)

        val controller = testController(
            updatesDir = updatesDir,
            callFactory = Call.Factory { req ->
                ImmediateCall(req = req, failure = IOException("Connection reset by peer"))
            },
        )

        controller.downloadAndInstall(release)
        awaitCondition { controller.state.value is AppUpdateState.Failed }

        val failed = controller.state.value as AppUpdateState.Failed
        assertEquals("Connection reset by peer", failed.message)
        assertEquals(release, failed.release)
        assertTrue(updatesDir.listFiles().orEmpty().none { it.name.endsWith(".part") })
    }

    @Test
    fun `formatApkSize returns 0 B for zero bytes and formats B, KB, and MB cleanly`() {
        assertEquals("0 B", formatApkSize(0L))
        assertEquals("512 B", formatApkSize(512L))
        assertEquals("1023 B", formatApkSize(1023L))
        assertEquals("1 KB", formatApkSize(1024L))
        assertEquals("512 KB", formatApkSize(512L * 1024L))
        assertEquals("1.0 MB", formatApkSize(1024L * 1024L))
        assertEquals("14.3 MB", formatApkSize(15_000_000L))
        assertEquals("", formatApkSize(-1L))
        assertEquals(
            "0 B / 14.3 MB (0%)",
            "${formatApkSize(0L)} / ${formatApkSize(15_000_000L)} (0%)",
        )
    }
}
