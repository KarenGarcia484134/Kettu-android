package sh.kettu.android.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import sh.kettu.android.app.KettuStrings
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.kettu.android.app.HostModel
import sh.kettu.kit.client.deleteTask
import sh.kettu.kit.model.DustPieceSource
import sh.kettu.kit.model.DustRGBA
import sh.kettu.kit.model.DustSimulation
import java.nio.IntBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Key namespace for rows participating in dust-dissolve deletion. */
object DustKey {
    fun session(hostId: String, sessionId: String): String = "session:$hostId/$sessionId"
    fun task(hostId: String, taskId: String): String = "task:$hostId/$taskId"
    fun botChat(hostId: String, botId: String, chatId: String): String = "bot_chat:$hostId/$botId/$chatId"
}

/** Ordering role for pieces belonging to one dissolving item (parent row first, expanded children next). */
enum class DustPart(val order: Int) {
    Primary(0),
    Children(1),
}

/** Visual phase of a row undergoing dust-dissolve deletion. */
enum class DustRowPhase {
    Preparing,
    Dissolving,
}

internal class DustAnchorEntry(
    val id: Long,
    val layer: GraphicsLayer,
    val part: DustPart,
    var boundsInRoot: Rect = Rect.Zero,
    var background: DustRGBA,
    var density: Float,
)

internal class ActiveDustBurst(
    val key: String,
    val simulation: DustSimulation,
    val originRootPxX: Int,
    val originRootPxY: Int,
    val destWidthPx: Int,
    val destHeightPx: Int,
    val bufferWidth: Int,
    val bufferHeight: Int,
    val pixels: IntArray,
    val bitmap: Bitmap,
    var startNanos: Long = -1L,
)

/**
 * Coordinates row anchor capture, Compose Canvas dust particle playback, haptic pulse,
 * Reduce Motion fallback, and 3-phase optimistic deletion with rollback on host failure.
 */
class DustCoordinator(
    private val scope: CoroutineScope,
) {
    private var nextAnchorId: Long = 1L
    private val anchors = LinkedHashMap<String, MutableList<DustAnchorEntry>>()
    private val inFlight = HashSet<String>()

    internal val phases = mutableStateMapOf<String, DustRowPhase>()
    internal val activeBursts = mutableStateListOf<ActiveDustBurst>()

    fun phaseFor(key: String): DustRowPhase? = phases[key]

    internal fun register(key: String, entry: DustAnchorEntry) {
        val list = anchors.getOrPut(key) { mutableListOf() }
        list.removeAll { it.id == entry.id }
        list.add(entry)
    }

    internal fun unregister(key: String, entryId: Long) {
        val list = anchors[key] ?: return
        list.removeAll { it.id == entryId }
        if (list.isEmpty()) anchors.remove(key)
    }

    internal fun allocateAnchorId(): Long = nextAnchorId++

    /** Deletes a session with dust-dissolve playback (or quiet immediate delete under Reduce Motion). */
    fun deleteSession(
        host: HostModel,
        sessionId: String,
        context: Context,
        onFinished: () -> Unit = {},
    ) {
        val key = DustKey.session(host.id, sessionId)
        if (!inFlight.add(key)) return

        scope.launch {
            try {
                performDelete(
                    key = key,
                    context = context,
                    hold = { host.holdDeleteSession(sessionId).first },
                    commit = { token -> host.commitDeleteSession(sessionId, token) },
                    deleteImmediate = { host.deleteSessionNow(sessionId) },
                    performRpc = { host.client.delete(sessionId) },
                    settle = { token, deleted -> host.settleDeleteSession(sessionId, token, deleted) },
                    onError = { err -> host.reportActionError(err.message) },
                )
            } finally {
                inFlight.remove(key)
                onFinished()
            }
        }
    }

    /** Deletes a workflow task with dust-dissolve playback (or quiet immediate delete under Reduce Motion). */
    fun deleteTask(
        host: HostModel,
        taskId: String,
        context: Context,
        onFinished: () -> Unit = {},
    ) {
        val key = DustKey.task(host.id, taskId)
        if (!inFlight.add(key)) return

        scope.launch {
            try {
                performDelete(
                    key = key,
                    context = context,
                    hold = { host.holdDeleteTask(taskId).first },
                    commit = { token -> host.commitDeleteTask(taskId, token) },
                    deleteImmediate = { host.deleteTaskNow(taskId) },
                    performRpc = { host.client.deleteTask(taskId) },
                    settle = { token, deleted -> host.settleDeleteTask(taskId, token, deleted) },
                    onError = { err -> host.reportActionError(err.message) },
                )
            } finally {
                inFlight.remove(key)
                onFinished()
            }
        }
    }

    /** Deletes a Bot chat row with dust-dissolve playback (or quiet immediate delete under Reduce Motion). */
    fun deleteBotChat(
        host: HostModel,
        botId: String,
        chatId: String,
        context: Context,
        onError: (String) -> Unit = {},
        onFinished: (Boolean) -> Unit = {},
    ) {
        val key = DustKey.botChat(host.id, botId, chatId)
        if (!inFlight.add(key)) return

        scope.launch {
            var succeeded = false
            try {
                performDelete(
                    key = key,
                    context = context,
                    hold = { 0.0 },
                    commit = {},
                    deleteImmediate = { 0.0 },
                    performRpc = {
                        host.deleteBotChat(botId, chatId).getOrThrow()
                        succeeded = true
                    },
                    settle = { _, _ -> },
                    onError = { err ->
                        val msg = err.message ?: KettuStrings.t("Failed to delete chat")
                        host.reportActionError(msg)
                        onError(msg)
                    },
                )
            } finally {
                inFlight.remove(key)
                onFinished(succeeded)
            }
        }
    }

    private suspend fun performDelete(
        key: String,
        context: Context,
        hold: () -> Double,
        commit: (Double) -> Unit,
        deleteImmediate: () -> Double,
        performRpc: suspend () -> Unit,
        settle: (Double, Boolean) -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        if (isReduceMotionEnabled(context)) {
            val token = deleteImmediate()
            try {
                performRpc()
                settle(token, true)
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                settle(token, false)
                onError(err)
            }
            return
        }

        phases[key] = DustRowPhase.Preparing
        // Let any confirmation dialog exit cleanly before capturing row pixels.
        delay(90L)

        val burst = captureBurst(key)
        if (burst == null) {
            phases.remove(key)
            val token = deleteImmediate()
            try {
                performRpc()
                settle(token, true)
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                settle(token, false)
                onError(err)
            }
            return
        }

        // Hide original row and hold cache entry on the same frame the dust burst mounts.
        phases[key] = DustRowPhase.Dissolving
        val token = hold()
        activeBursts.add(burst)
        playDustHaptic(context)

        val rpcDeferred = scope.async {
            runCatching { performRpc() }
        }

        val collapseDelayMs = burst.simulation.sweepPassedMs(burst.simulation.pieceCount - 1).roundToInt().toLong()
        val collapseJob = scope.launch {
            delay(max(0L, collapseDelayMs))
            commit(token)
            delay(260L)
            if (phases[key] == DustRowPhase.Dissolving) {
                phases.remove(key)
            }
        }

        val rpcResult = rpcDeferred.await()
        if (rpcResult.isSuccess) {
            collapseJob.join()
            settle(token, true)
        } else {
            collapseJob.cancel()
            burst.simulation.stopAll()
            activeBursts.remove(burst)
            phases.remove(key)
            settle(token, false)
            rpcResult.exceptionOrNull()?.let(onError)
        }
    }

    private suspend fun captureBurst(key: String): ActiveDustBurst? {
        val entries = anchors[key]
            ?.filter { it.boundsInRoot.width >= 2f && it.boundsInRoot.height >= 2f }
            ?.sortedWith(compareBy<DustAnchorEntry> { it.part.order }.thenBy { it.boundsInRoot.top })
            .orEmpty()
        if (entries.isEmpty()) return null

        val density = entries.first().density.coerceAtLeast(1f)
        // Cap raster scale at 2.0 px/dp to keep high-DPI Android devices blazing fast at 120Hz.
        val renderScale = min(density.toDouble(), 2.0)

        data class CapturedPiece(
            val boundsDp: Rect,
            val argb: IntArray,
            val pixelW: Int,
            val pixelH: Int,
            val background: DustRGBA,
        )

        val captured = mutableListOf<CapturedPiece>()
        var minLeftDp = Double.POSITIVE_INFINITY
        var minTopDp = Double.POSITIVE_INFINITY
        var maxRightDp = Double.NEGATIVE_INFINITY
        var maxBottomDp = Double.NEGATIVE_INFINITY

        for (entry in entries) {
            val bitmap = runCatching { entry.layer.toImageBitmap() }.getOrNull() ?: continue
            val rawW = bitmap.width
            val rawH = bitmap.height
            if (rawW <= 1 || rawH <= 1) continue

            val boundsDp = Rect(
                left = entry.boundsInRoot.left / density,
                top = entry.boundsInRoot.top / density,
                right = entry.boundsInRoot.right / density,
                bottom = entry.boundsInRoot.bottom / density,
            )

            // Downsample huge 3x/4x bitmaps to <= renderScale before sampling.
            val targetW = max(1, (boundsDp.width * renderScale).roundToInt())
            val targetH = max(1, (boundsDp.height * renderScale).roundToInt())
            val argb: IntArray
            val sampleW: Int
            val sampleH: Int
            if (rawW > targetW * 1.25 || rawH > targetH * 1.25) {
                val rawPixels = IntArray(rawW * rawH)
                bitmap.readPixels(rawPixels)
                sampleW = targetW
                sampleH = targetH
                argb = IntArray(sampleW * sampleH)
                for (y in 0 until sampleH) {
                    val sy = (y * rawH) / sampleH
                    val srcRow = sy * rawW
                    val dstRow = y * sampleW
                    for (x in 0 until sampleW) {
                        val sx = (x * rawW) / sampleW
                        argb[dstRow + x] = rawPixels[srcRow + sx]
                    }
                }
            } else {
                sampleW = rawW
                sampleH = rawH
                argb = IntArray(rawW * rawH)
                bitmap.readPixels(argb)
            }

            captured.add(CapturedPiece(boundsDp, argb, sampleW, sampleH, entry.background))
            minLeftDp = min(minLeftDp, boundsDp.left.toDouble())
            minTopDp = min(minTopDp, boundsDp.top.toDouble())
            maxRightDp = max(maxRightDp, boundsDp.right.toDouble())
            maxBottomDp = max(maxBottomDp, boundsDp.bottom.toDouble())
        }

        if (captured.isEmpty()) return null

        val canvasLeftDp = max(0.0, floor(minLeftDp - DustSimulation.ROOM_LEFT))
        val canvasTopDp = max(0.0, floor(minTopDp - DustSimulation.ROOM_ABOVE))
        val canvasRightDp = ceil(maxRightDp + DustSimulation.ROOM_RIGHT)
        val canvasBottomDp = ceil(maxBottomDp + DustSimulation.ROOM_BELOW)
        val canvasWidthDp = max(2.0, canvasRightDp - canvasLeftDp)
        val canvasHeightDp = max(2.0, canvasBottomDp - canvasTopDp)

        val sources = captured.map { item ->
            DustPieceSource.fromArgbPixels(
                originX = item.boundsDp.left.toDouble() - canvasLeftDp,
                originY = item.boundsDp.top.toDouble() - canvasTopDp,
                widthDp = item.boundsDp.width.toDouble(),
                heightDp = item.boundsDp.height.toDouble(),
                pixelWidth = item.pixelW,
                pixelHeight = item.pixelH,
                argbPixels = item.argb,
                background = item.background,
            )
        }

        val sim = DustSimulation.create(pieces = sources, renderScale = renderScale) ?: return null
        val bufW = max(1, (canvasWidthDp * renderScale).roundToInt())
        val bufH = max(1, (canvasHeightDp * renderScale).roundToInt())
        val pixels = IntArray(bufW * bufH)
        val bmp = Bitmap.createBitmap(bufW, bufH, Bitmap.Config.ARGB_8888)
        sim.renderAndroidRgba(0.0, pixels, bufW, bufH)
        bmp.copyPixelsFromBuffer(IntBuffer.wrap(pixels))

        return ActiveDustBurst(
            key = key,
            simulation = sim,
            originRootPxX = (canvasLeftDp * density).roundToInt(),
            originRootPxY = (canvasTopDp * density).roundToInt(),
            destWidthPx = (canvasWidthDp * density).roundToInt(),
            destHeightPx = (canvasHeightDp * density).roundToInt(),
            bufferWidth = bufW,
            bufferHeight = bufH,
            pixels = pixels,
            bitmap = bmp,
        )
    }

    private fun isReduceMotionEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)

    private fun playDustHaptic(context: Context) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(18L, 80))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(18L)
            }
        }
    }
}

val LocalDustCoordinator = compositionLocalOf<DustCoordinator?> { null }

@Composable
fun rememberDustCoordinator(): DustCoordinator {
    val scope = rememberCoroutineScope()
    return remember(scope) { DustCoordinator(scope) }
}

/**
 * Registers a list row (or expanded child block) as a dust-dissolve capture anchor.
 * While [DustRowPhase.Dissolving], the row remains laid out to preserve scroll geometry while
 * drawing transparent so the dust particle overlay seamlessly takes over.
 */
fun Modifier.dustAnchor(
    key: String,
    part: DustPart = DustPart.Primary,
    background: Color,
): Modifier = composed {
    val coordinator = LocalDustCoordinator.current ?: return@composed this
    val density = LocalDensity.current.density
    val layer = rememberGraphicsLayer()
    val bgRgba = remember(background) { background.toDustRgba() }
    val entry = remember(key, part, layer) {
        DustAnchorEntry(
            id = coordinator.allocateAnchorId(),
            layer = layer,
            part = part,
            background = bgRgba,
            density = density,
        )
    }
    entry.background = bgRgba
    entry.density = density

    DisposableEffect(coordinator, key, entry.id) {
        coordinator.register(key, entry)
        onDispose { coordinator.unregister(key, entry.id) }
    }

    val phase = coordinator.phaseFor(key)
    this
        .onGloballyPositioned { coords ->
            entry.boundsInRoot = coords.boundsInRoot()
        }
        .drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            if (phase != DustRowPhase.Dissolving) {
                drawLayer(layer)
            }
        }
}

/** Full-screen touch-passthrough overlay rendering active dust particle sweeps at display refresh rate. */
@Composable
fun RowDustHostOverlay(
    coordinator: DustCoordinator,
    modifier: Modifier = Modifier,
) {
    val hasBursts = coordinator.activeBursts.isNotEmpty()
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(hasBursts) {
        while (coordinator.activeBursts.isNotEmpty()) {
            withFrameNanos { frameNanos ->
                val finished = mutableListOf<ActiveDustBurst>()
                for (burst in coordinator.activeBursts) {
                    if (burst.startNanos < 0L) burst.startNanos = frameNanos
                    val elapsedMs = (frameNanos - burst.startNanos) / 1_000_000.0
                    val alive = burst.simulation.renderAndroidRgba(
                        elapsedMs = elapsedMs,
                        pixels = burst.pixels,
                        width = burst.bufferWidth,
                        height = burst.bufferHeight,
                    )
                    if (alive) {
                        burst.bitmap.copyPixelsFromBuffer(IntBuffer.wrap(burst.pixels))
                    } else {
                        finished.add(burst)
                    }
                }
                if (finished.isNotEmpty()) {
                    coordinator.activeBursts.removeAll(finished)
                }
                frameTick = frameNanos
            }
        }
    }

    if (!hasBursts) return

    Canvas(modifier = modifier.fillMaxSize()) {
        // Read frameTick so Compose redraws every frame while particles drift.
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick
        for (burst in coordinator.activeBursts) {
            drawImage(
                image = burst.bitmap.asImageBitmap(),
                dstOffset = IntOffset(burst.originRootPxX, burst.originRootPxY),
                dstSize = IntSize(burst.destWidthPx, burst.destHeightPx),
            )
        }
    }
}

private fun Color.toDustRgba(): DustRGBA {
    val argb = toArgb()
    return DustRGBA(
        r = (argb ushr 16) and 0xFF,
        g = (argb ushr 8) and 0xFF,
        b = argb and 0xFF,
        a = (argb ushr 24) and 0xFF,
    )
}
