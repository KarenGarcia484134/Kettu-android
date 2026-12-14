package sh.kettu.android.ui.remotedesktop

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AllowLandscapeEffect
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.rememberKettuHaptics
import sh.kettu.android.ui.common.topSafeInsetPadding
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.model.RemoteDesktopAckCoalescer
import sh.kettu.kit.model.RemoteDesktopCodec
import sh.kettu.kit.model.RemoteDesktopControllerInfo
import sh.kettu.kit.model.RemoteDesktopDisplay
import sh.kettu.kit.model.RemoteDesktopEvent
import sh.kettu.kit.model.RemoteDesktopInputEvent
import sh.kettu.kit.model.RemoteDesktopKeyAction
import sh.kettu.kit.model.RemoteDesktopMode
import sh.kettu.kit.model.RemoteDesktopModifier
import sh.kettu.kit.model.RemoteDesktopOpenEventBuffer
import sh.kettu.kit.model.RemoteDesktopQuality
import sh.kettu.kit.model.StickyModifierState
import sh.kettu.kit.model.TrackpadViewportState

private val HudGlassBg = Color(0xD614161B)
private val HudGlassBorder = Color(0x2BFFFFFF)
private val HudInk = Color(0xFFF5F7FA)
private val HudInkMuted = Color(0xB8E2E7F0)
private val SkyBannerBg = Color(0xEB0B263B)
private val SkyBannerBorder = Color(0x8038BDF8)
private val SkyBannerAccent = Color(0xFF38BDF8)
private val AmberBannerBg = Color(0xEB2F210B)
private val AmberBannerBorder = Color(0x80F59E0B)
private val AmberBannerAccent = Color(0xFFFBBF24)

/**
 * Full-screen native Remote Desktop viewer with hardware `MediaCodec` H.264 decoding,
 * JPEG fallback, dual mobile touch modes (Trackpad & Direct Touch), multi-display switching,
 * single-controller takeover banner, and collapsible dark glass control toolbar.
 */
@Composable
fun RemoteDesktopScreen(
    app: AppModel,
    host: HostModel,
    onBack: () -> Unit,
) {
    val _lang = LocalLanguageVersion.current
    val colors = Palette.colors
    val hostUi by host.state.collectAsState()
    val scope = rememberCoroutineScope()
    val haptics = rememberKettuHaptics()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current

    val isTablet = configuration.smallestScreenWidthDp >= 600
    val isMacHost = remember(hostUi.platform, hostUi.hostDetails?.system) {
        val sys = (hostUi.hostDetails?.system ?: hostUi.platform).orEmpty().lowercase()
        sys.contains("mac") || sys.contains("darwin")
    }

    // Unlock landscape orientation on phones during active viewing and hide system bars immersively.
    AllowLandscapeEffect()
    ImmersiveSystemBarsEffect(context)

    var viewerId by remember(host.id) { mutableStateOf<String?>(null) }
    var connecting by remember(host.id) { mutableStateOf(true) }
    var openError by remember(host.id) { mutableStateOf<String?>(null) }
    var closedReason by remember(host.id) { mutableStateOf<String?>(null) }
    var reconnectNonce by remember(host.id) { mutableIntStateOf(0) }
    var preferredCodec by remember(host.id) { mutableStateOf(RemoteDesktopCodec.H264) }

    var mode by remember(host.id) { mutableStateOf(RemoteDesktopMode.CONTROL) }
    var activeController by remember(host.id) { mutableStateOf<RemoteDesktopControllerInfo?>(null) }
    var displays by remember(host.id) { mutableStateOf<List<RemoteDesktopDisplay>>(emptyList()) }
    var activeDisplayIndex by remember(host.id) { mutableIntStateOf(0) }
    var quality by remember(host.id) { mutableStateOf(RemoteDesktopQuality.AUTO) }
    var activeCodec by remember(host.id) { mutableStateOf(RemoteDesktopCodec.H264) }

    var videoWidth by remember(host.id) { mutableIntStateOf(1920) }
    var videoHeight by remember(host.id) { mutableIntStateOf(1080) }
    var hasRenderedVideo by remember(host.id) { mutableStateOf(false) }
    var fallbackBitmap by remember(host.id) { mutableStateOf<Bitmap?>(null) }

    var touchMode by remember(host.id) {
        mutableStateOf(if (isTablet) RemoteDesktopTouchMode.DIRECT else RemoteDesktopTouchMode.TRACKPAD)
    }
    var localTouchLocked by remember(host.id) { mutableStateOf(false) }
    var toolbarExpanded by remember(host.id) { mutableStateOf(true) }
    var showDisplayMenu by remember { mutableStateOf(false) }
    var takingOver by remember { mutableStateOf(false) }

    var noticeCode by remember(host.id) { mutableStateOf<String?>(null) }
    var noticeMessage by remember(host.id) { mutableStateOf<String?>(null) }

    var viewport by remember(host.id) { mutableStateOf(TrackpadViewportState()) }
    var cursorShape by remember(host.id) { mutableStateOf("arrow") }
    var cursorVisible by remember(host.id) { mutableStateOf(true) }
    var isLocalDragging by remember(host.id) { mutableStateOf(false) }
    var stickyModifiers by remember(host.id) { mutableStateOf(StickyModifierState()) }

    val canControl = viewerId != null &&
        closedReason == null &&
        mode == RemoteDesktopMode.CONTROL &&
        !localTouchLocked

    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val ackCoalescer = remember(host.id) { RemoteDesktopAckCoalescer() }
    var ackDrainJob by remember { mutableStateOf<Job?>(null) }
    val lastKeyframeReqAtMs = remember(host.id) { longArrayOf(0L) }
    var pausedByLifecycle by remember(host.id) { mutableStateOf(false) }

    val latestViewerId = rememberUpdatedState(viewerId)
    val latestPreferredCodec = rememberUpdatedState(preferredCodec)
    val latestTouchMode = rememberUpdatedState(touchMode)
    val latestCanControl = rememberUpdatedState(canControl)
    val latestViewport = rememberUpdatedState(viewport)
    val latestStickyModifiers = rememberUpdatedState(stickyModifiers)
    val latestDesktopSize = rememberUpdatedState(videoWidth to videoHeight)
    val latestPausedByLifecycle = rememberUpdatedState(pausedByLifecycle)

    lateinit var decoder: RemoteDesktopVideoDecoder

    fun failRestricted(err: HostRpcException) {
        viewerId = null
        connecting = false
        closedReason = null
        openError = err.message?.takeIf { it.isNotBlank() } ?: KettuStrings.t("Couldn't start remote desktop")
        ackCoalescer.reset()
        decoder.reset()
    }

    fun requestFreshKeyframe() {
        val vid = latestViewerId.value ?: return
        if (latestPausedByLifecycle.value) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastKeyframeReqAtMs[0] < 1_200L) return
        lastKeyframeReqAtMs[0] = now
        scope.launch {
            runCatching {
                host.remoteDesktop.requestKeyframe(vid)
            }.onFailure { err ->
                if (latestViewerId.value != vid) return@onFailure
                if (err is HostRpcException && err.code == "restricted") {
                    failRestricted(err)
                    return@onFailure
                }
                // Older hosts without `remoteDesktop.requestKeyframe` re-emit config + keyframe on resume.
                runCatching {
                    host.remoteDesktop.pause(vid, true)
                    if (latestViewerId.value == vid) {
                        host.remoteDesktop.pause(vid, false)
                    }
                }.onFailure { fallbackErr ->
                    if (latestViewerId.value == vid && fallbackErr is HostRpcException && fallbackErr.code == "restricted") {
                        failRestricted(fallbackErr)
                    }
                }
            }
        }
    }

    fun scheduleAckDrain() {
        if (ackDrainJob?.isActive == true) return
        ackDrainJob = scope.launch {
            while (true) {
                val payload = ackCoalescer.take() ?: break
                val vid = latestViewerId.value ?: break
                runCatching {
                    host.remoteDesktop.ack(vid, payload.seq, payload.decodeMs)
                }.onFailure { err ->
                    if (latestViewerId.value == vid && err is HostRpcException && err.code == "restricted") {
                        failRestricted(err)
                        return@launch
                    }
                }
            }
        }
    }

    decoder = remember(host.id) {
        RemoteDesktopVideoDecoder(
            onVideoSizeChanged = { w, h ->
                mainHandler.post {
                    videoWidth = w
                    videoHeight = h
                }
            },
            onHardwareFrameRendered = {
                mainHandler.post {
                    hasRenderedVideo = true
                    if (fallbackBitmap != null) fallbackBitmap = null
                }
            },
            onJpegFrameDecoded = { bitmap, w, h ->
                mainHandler.post {
                    videoWidth = w
                    videoHeight = h
                    fallbackBitmap = bitmap
                    hasRenderedVideo = true
                }
            },
            onHardwareDecoderUnavailable = {
                mainHandler.post {
                    // Automatically reopen with JPEG fallback if H.264 MediaCodec cannot initialize.
                    if (latestPreferredCodec.value == RemoteDesktopCodec.H264 && latestViewerId.value != null) {
                        preferredCodec = RemoteDesktopCodec.JPEG
                        reconnectNonce += 1
                    }
                }
            },
            onKeyframeNeeded = {
                mainHandler.post { requestFreshKeyframe() }
            },
        )
    }

    DisposableEffect(decoder) {
        onDispose {
            ackCoalescer.reset()
            decoder.release()
        }
    }

    fun closeSessionAndExit() {
        val vid = viewerId
        viewerId = null
        ackCoalescer.reset()
        if (vid != null) {
            scope.launch {
                withContext(NonCancellable) {
                    runCatching { host.remoteDesktop.close(vid) }
                }
            }
        }
        onBack()
    }

    BackHandler { closeSessionAndExit() }

    // Open and own the remote desktop viewer session lifecycle, subscribing to pushed events
    // BEFORE `remoteDesktop.open` so initial H.264 config + keyframe events are buffered and
    // replayed synchronously once `viewerId` resolves.
    LaunchedEffect(host.id, reconnectNonce, preferredCodec) {
        connecting = true
        openError = null
        closedReason = null
        hasRenderedVideo = false
        fallbackBitmap = null
        lastKeyframeReqAtMs[0] = 0L
        ackCoalescer.reset()
        decoder.reset()

        val openBuffer = RemoteDesktopOpenEventBuffer()
        var resolvedViewerId: String? = null

        fun applyEvent(ev: RemoteDesktopEvent) {
            val currentId = resolvedViewerId ?: return
            when (ev) {
                is RemoteDesktopEvent.Frame -> {
                    val frame = ev.frame
                    if (frame.viewerId != currentId) return
                    decoder.submitFrame(frame) { seq, decodeMs, _ ->
                        if (ackCoalescer.record(seq, decodeMs)) {
                            mainHandler.post { scheduleAckDrain() }
                        }
                    }
                }

                is RemoteDesktopEvent.Cursor -> {
                    if (ev.viewerId != currentId) return
                    cursorShape = ev.cursor.shape
                    cursorVisible = ev.cursor.visible
                    if (!isLocalDragging) {
                        viewport = viewport.withRemoteCursor(
                            x = ev.cursor.x.toFloat(),
                            y = ev.cursor.y.toFloat(),
                            edgeFollow = latestTouchMode.value == RemoteDesktopTouchMode.TRACKPAD,
                        )
                    }
                }

                is RemoteDesktopEvent.Displays -> {
                    if (ev.viewerId != currentId) return
                    displays = ev.displays
                    activeDisplayIndex = ev.activeDisplayIndex
                }

                is RemoteDesktopEvent.ModeChanged -> {
                    if (ev.viewerId != currentId) return
                    mode = ev.mode
                    activeController = ev.activeController
                }

                is RemoteDesktopEvent.Notice -> {
                    if (ev.viewerId != currentId) return
                    noticeCode = ev.code
                    noticeMessage = localizedNoticeMessage(ev.code, ev.message)
                }

                is RemoteDesktopEvent.Closed -> {
                    if (ev.viewerId != currentId) return
                    openBuffer.clear()
                    resolvedViewerId = null
                    closedReason = ev.reason
                    viewerId = null
                    ackCoalescer.reset()
                }

                is RemoteDesktopEvent.Status -> Unit
            }
        }

        val eventJob = launch(start = CoroutineStart.UNDISPATCHED) {
            host.remoteDesktop.events.collect { ev ->
                openBuffer.push(ev, ::applyEvent)
            }
        }

        val result = runCatching {
            host.remoteDesktop.open(
                mode = RemoteDesktopMode.CONTROL,
                takeOver = false,
                quality = quality,
                codec = preferredCodec,
                displayIndex = activeDisplayIndex.takeIf { displays.isNotEmpty() },
                mapPrimaryModifier = true,
            )
        }

        result.onSuccess { opened ->
            resolvedViewerId = opened.viewerId
            viewerId = opened.viewerId
            mode = opened.mode
            displays = opened.displays
            activeDisplayIndex = opened.activeDisplayIndex
            activeCodec = opened.codec
            activeController = opened.activeController
            if (opened.width > 0 && opened.height > 0) {
                videoWidth = opened.width
                videoHeight = opened.height
                decoder.updateDimensionsHint(opened.width, opened.height)
            }
            connecting = false
            openBuffer.resolve(opened.viewerId, ::applyEvent)
            eventJob.join()
        }.onFailure { err ->
            openBuffer.clear()
            resolvedViewerId = null
            eventJob.cancel()
            viewerId = null
            connecting = false
            openError = err.message ?: KettuStrings.t("Couldn't start remote desktop")
        }
    }

    // Watchdog: if opened without a rendered first frame, ask the host for a fresh config + keyframe.
    LaunchedEffect(host.id, viewerId, hasRenderedVideo, closedReason, openError) {
        val activeId = viewerId ?: return@LaunchedEffect
        if (hasRenderedVideo || closedReason != null || openError != null) return@LaunchedEffect
        delay(1_500L)
        if (latestViewerId.value == activeId && !hasRenderedVideo && !latestPausedByLifecycle.value) {
            requestFreshKeyframe()
        }
        delay(2_500L)
        if (latestViewerId.value == activeId && !hasRenderedVideo && !latestPausedByLifecycle.value) {
            requestFreshKeyframe()
        }
    }

    // Close active viewer when leaving screen or switching codec/reconnecting.
    DisposableEffect(viewerId) {
        val openedId = viewerId
        onDispose {
            if (openedId != null) {
                scope.launch {
                    withContext(NonCancellable) {
                        runCatching { host.remoteDesktop.close(openedId) }
                    }
                }
            }
        }
    }

    // Pause capture stream in background and resume when returning to foreground.
    DisposableEffect(lifecycleOwner, viewerId) {
        val observer = LifecycleEventObserver { _, event ->
            val vid = latestViewerId.value ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    pausedByLifecycle = true
                    scope.launch { runCatching { host.remoteDesktop.pause(vid, true) } }
                }
                Lifecycle.Event.ON_START -> {
                    pausedByLifecycle = false
                    scope.launch {
                        runCatching { host.remoteDesktop.pause(vid, false) }.onFailure { err ->
                            if (latestViewerId.value == vid && err is HostRpcException && err.code == "restricted") {
                                failRestricted(err)
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun dispatchInput(event: RemoteDesktopInputEvent) {
        val vid = latestViewerId.value ?: return
        if (!latestCanControl.value) return
        scope.launch {
            runCatching { host.remoteDesktop.input(vid, event) }
        }
    }

    fun handleSendKey(code: String, extraModifiers: List<RemoteDesktopModifier>) {
        val combined = LinkedHashSet<RemoteDesktopModifier>().apply {
            addAll(stickyModifiers.activeModifiers())
            addAll(extraModifiers)
        }.toList()
        dispatchInput(
            RemoteDesktopInputEvent.Key(
                code = code,
                action = RemoteDesktopKeyAction.PRESS,
                modifiers = combined,
            ),
        )
        stickyModifiers = stickyModifiers.consumeOneShot()
    }

    fun handleTakeOver() {
        val vid = viewerId ?: return
        if (takingOver) return
        takingOver = true
        scope.launch {
            runCatching { host.remoteDesktop.takeOver(vid) }
                .onSuccess { res ->
                    mode = res.mode
                    activeController = res.activeController
                    localTouchLocked = false
                }
                .onFailure { err ->
                    app.showToast(err.message ?: KettuStrings.t("Couldn't take over control"))
                }
            takingOver = false
        }
    }

    fun handleRequestControl() {
        val vid = viewerId ?: return
        if (takingOver) return
        takingOver = true
        scope.launch {
            runCatching { host.remoteDesktop.setMode(vid, RemoteDesktopMode.CONTROL) }
                .onSuccess { res ->
                    mode = res.mode
                    activeController = res.activeController
                    localTouchLocked = false
                }
                .onFailure { err ->
                    app.showToast(err.message ?: KettuStrings.t("Couldn't switch to control mode"))
                }
            takingOver = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // 1. Full-screen video surface + gesture layer + local trackpad cursor overlay.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds(),
        ) {
            val density = LocalDensity.current
            val containerW = with(density) { maxWidth.toPx() }
            val containerH = with(density) { maxHeight.toPx() }
            val videoRect = remember(containerW, containerH, videoWidth, videoHeight) {
                computeLetterboxRect(containerW, containerH, videoWidth, videoHeight)
            }
            val latestVideoRect = rememberUpdatedState(videoRect)

            val translateX = (0.5f - viewport.panX) * videoRect.width * viewport.zoom
            val translateY = (0.5f - viewport.panY) * videoRect.height * viewport.zoom

            // Letterboxed hardware MediaCodec SurfaceView (hardware-composited zoom/pan).
            val surfaceWidthDp = with(density) { videoRect.width.toDp() }
            val surfaceHeightDp = with(density) { videoRect.height.toDp() }

            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(surfaceWidthDp, surfaceHeightDp)
                    .clipToBounds(),
            ) {
                if (activeCodec == RemoteDesktopCodec.H264 && fallbackBitmap == null) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            SurfaceView(ctx).apply {
                                holder.addCallback(
                                    object : SurfaceHolder.Callback {
                                        override fun surfaceCreated(holder: SurfaceHolder) {
                                            decoder.attachSurface(holder.surface, width, height)
                                        }

                                        override fun surfaceChanged(
                                            holder: SurfaceHolder,
                                            format: Int,
                                            width: Int,
                                            height: Int,
                                        ) {
                                            decoder.attachSurface(holder.surface, width, height)
                                        }

                                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                                            decoder.detachSurfaceBlocking()
                                        }
                                    },
                                )
                            }
                        },
                        update = { view ->
                            view.scaleX = viewport.zoom
                            view.scaleY = viewport.zoom
                            view.translationX = translateX
                            view.translationY = translateY
                        },
                    )
                }

                // Software JPEG fallback layer (when codec == jpeg or hardware decoder fell back).
                val bmp = fallbackBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = hostUi.name,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = viewport.zoom
                                scaleY = viewport.zoom
                                translationX = translateX
                                translationY = translateY
                            },
                    )
                }
            }

            // Full-canvas touch gesture capture surface.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(host.id) {
                        detectRemoteDesktopGestures(
                            coroutineScope = scope,
                            getTouchMode = { latestTouchMode.value },
                            getCanControl = { latestCanControl.value },
                            getViewport = { latestViewport.value },
                            setViewport = { viewport = it },
                            getVideoRect = { latestVideoRect.value },
                            getDesktopSize = { latestDesktopSize.value },
                            getActiveModifiers = { latestStickyModifiers.value.activeModifiers() },
                            onConsumeOneShotModifiers = {
                                stickyModifiers = stickyModifiers.consumeOneShot()
                            },
                            onSendInput = ::dispatchInput,
                            onSetLocalDragging = { isLocalDragging = it },
                            onHapticTick = { haptics.segmentTick() },
                            onReadOnlyTouchAttempt = {
                                if (localTouchLocked) {
                                    app.showToast(KettuStrings.t("Touch input is locked (read-only)"))
                                }
                            },
                        )
                    },
            )

            // Crisp local cursor overlay in Trackpad mode.
            if (touchMode == RemoteDesktopTouchMode.TRACKPAD && hasRenderedVideo && closedReason == null) {
                RemoteDesktopCursorOverlay(
                    viewport = viewport,
                    videoRect = videoRect,
                    shape = cursorShape,
                    visible = cursorVisible,
                )
            }
        }

        // 2. Top compact HUD pills + read-only takeover & notice banners.
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .topSafeInsetPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Back button pill.
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(HudGlassBg)
                        .border(0.75.dp, HudGlassBorder, CircleShape)
                        .clickable(onClick = ::closeSessionAndExit),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(
                        icon = KettuIcon.Back,
                        size = 16.dp,
                        tint = HudInk,
                        contentDescription = KettuStrings.t("Back"),
                    )
                }

                // Host status + resolution/quality summary pill.
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(CircleShape)
                        .background(HudGlassBg)
                        .border(0.75.dp, HudGlassBorder, CircleShape)
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    closedReason != null || openError != null -> colors.dangerStrong
                                    connecting -> colors.warning
                                    else -> colors.online
                                },
                            ),
                    )
                    Text(
                        text = hostUi.name,
                        style = KettuType.buttonSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = HudInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (videoHeight > 0 && !connecting && openError == null) {
                        Text(
                            text = "· ${videoHeight}p · ${localizedQualityLabel(quality)}",
                            style = KettuType.tag.copy(fontSize = 11.sp),
                            color = HudInkMuted,
                            maxLines = 1,
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                // Multi-display switcher pill (shown when host has > 1 display).
                if (displays.size > 1) {
                    Box {
                        val activeNumber = (displays.indexOfFirst { it.index == activeDisplayIndex }
                            .takeIf { it >= 0 } ?: 0) + 1
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(HudGlassBg)
                                .border(0.75.dp, HudGlassBorder, CircleShape)
                                .clickable { showDisplayMenu = true }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            KettuIconView(icon = KettuIcon.Computer, size = 14.dp, tint = HudInk)
                            Text(
                                text = KettuStrings.tf("Display %lld/%lld", activeNumber, displays.size),
                                style = KettuType.buttonSmall,
                                color = HudInk,
                                maxLines = 1,
                            )
                        }
                        DropdownMenu(
                            expanded = showDisplayMenu,
                            onDismissRequest = { showDisplayMenu = false },
                            containerColor = Color(0xFF1A1D24),
                        ) {
                            displays.forEachIndexed { idx, display ->
                                val isSelected = display.index == activeDisplayIndex
                                val label = display.name.ifBlank {
                                    KettuStrings.tf("Display %lld", idx + 1)
                                }
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = label,
                                                style = KettuType.rowTitle.copy(fontSize = 14.sp),
                                                color = if (isSelected) SkyBannerAccent else HudInk,
                                            )
                                            if (display.width > 0 && display.height > 0) {
                                                Text(
                                                    text = "${display.width} × ${display.height}",
                                                    style = KettuType.facts,
                                                    color = HudInkMuted,
                                                )
                                            }
                                        }
                                    },
                                    trailingIcon = if (isSelected) {
                                        { KettuIconView(icon = KettuIcon.Check, size = 15.dp, tint = SkyBannerAccent) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        showDisplayMenu = false
                                        val vid = viewerId ?: return@DropdownMenuItem
                                        scope.launch {
                                            runCatching { host.remoteDesktop.selectDisplay(vid, display.index) }
                                                .onSuccess { res ->
                                                    activeDisplayIndex = res.activeDisplayIndex
                                                    res.display?.let { d ->
                                                        if (d.width > 0 && d.height > 0) {
                                                            videoWidth = d.width
                                                            videoHeight = d.height
                                                        }
                                                    }
                                                    viewport = viewport.resetZoom()
                                                }
                                                .onFailure { err ->
                                                    app.showToast(err.message ?: KettuStrings.t("Couldn't switch display"))
                                                }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                // Touch mode switcher chip (Trackpad / Direct).
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(HudGlassBg)
                        .border(0.75.dp, HudGlassBorder, CircleShape)
                        .clickable {
                            haptics.segmentTick()
                            touchMode = if (touchMode == RemoteDesktopTouchMode.TRACKPAD) {
                                RemoteDesktopTouchMode.DIRECT
                            } else {
                                RemoteDesktopTouchMode.TRACKPAD
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    KettuIconView(
                        icon = if (touchMode == RemoteDesktopTouchMode.TRACKPAD) KettuIcon.Cursor else KettuIcon.Hand,
                        size = 14.dp,
                        tint = HudInk,
                    )
                    Text(
                        text = if (touchMode == RemoteDesktopTouchMode.TRACKPAD) {
                            KettuStrings.t("Trackpad")
                        } else {
                            KettuStrings.t("Direct (touch)")
                        },
                        style = KettuType.buttonSmall,
                        color = HudInk,
                        maxLines = 1,
                    )
                }
            }

            // Sky-blue Read-Only & Single-Controller Takeover Banner.
            AnimatedVisibility(
                visible = viewerId != null && closedReason == null && mode == RemoteDesktopMode.VIEW,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                val controllerName = activeController?.deviceName?.takeIf { it.isNotBlank() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SkyBannerBg)
                        .border(0.75.dp, SkyBannerBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    KettuIconView(icon = KettuIcon.Eye, size = 16.dp, tint = SkyBannerAccent)
                    Text(
                        text = if (controllerName != null) {
                            KettuStrings.tf("Viewing read-only · %@ is controlling", controllerName)
                        } else {
                            KettuStrings.t("Viewing read-only")
                        },
                        style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                        color = HudInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(SkyBannerAccent)
                            .clickable(enabled = !takingOver) {
                                if (controllerName != null) handleTakeOver() else handleRequestControl()
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (controllerName != null) {
                                KettuStrings.t("Take Over")
                            } else {
                                KettuStrings.t("Control (remote desktop)")
                            },
                            style = KettuType.buttonSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color(0xFF061522),
                            maxLines = 1,
                        )
                    }
                }
            }

            // Amber notice banner (e.g., uipi_blocked, permission_lost, encoder_fallback).
            AnimatedVisibility(
                visible = !noticeMessage.isNullOrBlank() && closedReason == null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(AmberBannerBg)
                        .border(0.75.dp, AmberBannerBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    KettuIconView(icon = KettuIcon.Alert, size = 16.dp, tint = AmberBannerAccent)
                    Text(
                        text = noticeMessage.orEmpty(),
                        style = KettuType.facts,
                        color = HudInk,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable {
                                noticeCode = null
                                noticeMessage = null
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        KettuIconView(icon = KettuIcon.Close, size = 13.dp, tint = HudInkMuted)
                    }
                }
            }
        }

        // 3. Connecting / Error / Closed overlays.
        if (connecting || (viewerId != null && !hasRenderedVideo && closedReason == null && openError == null)) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(18.dp))
                    .background(HudGlassBg)
                    .border(0.75.dp, HudGlassBorder, RoundedCornerShape(18.dp))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DotMatrix(size = 24.dp, color = SkyBannerAccent, animated = true)
                Text(
                    text = if (connecting) {
                        KettuStrings.tf("Connecting to %@…", hostUi.name)
                    } else {
                        KettuStrings.t("Waiting for video stream…")
                    },
                    style = KettuType.rowTitle,
                    color = HudInk,
                )
            }
        } else if (openError != null || closedReason != null) {
            val isClosed = closedReason != null
            val headline = if (isClosed) {
                KettuStrings.t("Remote desktop disconnected")
            } else {
                KettuStrings.t("Couldn't connect to remote desktop")
            }
            val detail = if (isClosed) {
                localizedClosedReason(closedReason.orEmpty(), hostUi.name)
            } else {
                openError.orEmpty()
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 360.dp)
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(HudGlassBg)
                    .border(0.75.dp, HudGlassBorder, RoundedCornerShape(20.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KettuIconView(
                    icon = if (isClosed) KettuIcon.Power else KettuIcon.AlertCircle,
                    size = 28.dp,
                    tint = if (isClosed) AmberBannerAccent else colors.dangerStrong,
                )
                Text(
                    text = headline,
                    style = KettuType.navTitle,
                    color = HudInk,
                )
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        style = KettuType.facts,
                        color = HudInkMuted,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KettuButton(
                        text = KettuStrings.t("Close"),
                        style = KettuButtonStyle.Subtle,
                        compact = true,
                        onClick = ::closeSessionAndExit,
                    )
                    KettuButton(
                        text = KettuStrings.t("Reconnect"),
                        icon = KettuIcon.Refresh,
                        compact = true,
                        onClick = { reconnectNonce += 1 },
                    )
                }
            }
        }

        // 4. Collapsible Floating Dark Glass Toolbar.
        if (viewerId != null && closedReason == null && openError == null) {
            RemoteDesktopFloatingToolbar(
                expanded = toolbarExpanded,
                onExpandedChange = { toolbarExpanded = it },
                isMacHost = isMacHost,
                canControl = canControl,
                touchLocked = localTouchLocked,
                onToggleTouchLock = {
                    val nextLocked = !localTouchLocked
                    haptics.toggle(nextLocked)
                    localTouchLocked = nextLocked
                },
                quality = quality,
                onSelectQuality = { nextQuality ->
                    quality = nextQuality
                    val vid = viewerId ?: return@RemoteDesktopFloatingToolbar
                    scope.launch {
                        runCatching { host.remoteDesktop.setQuality(vid, nextQuality) }
                            .onSuccess { applied -> quality = applied }
                    }
                },
                zoom = viewport.zoom,
                onResetZoom = { viewport = viewport.resetZoom() },
                stickyModifiers = stickyModifiers,
                onStickyModifiersChange = { stickyModifiers = it },
                onSendKey = ::handleSendKey,
                onSendText = { text ->
                    dispatchInput(RemoteDesktopInputEvent.Text(text))
                },
                onDisconnect = ::closeSessionAndExit,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun ImmersiveSystemBarsEffect(context: Context) {
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun localizedNoticeMessage(code: String, rawMessage: String): String = when (code) {
    "uipi_blocked" -> KettuStrings.t(
        "Windows blocked input to an elevated administrator window. Interact with it on the computer directly.",
    )
    "permission_lost" -> KettuStrings.t(
        "Screen Recording or Accessibility permission was revoked on the computer.",
    )
    "encoder_fallback" -> KettuStrings.t(
        "Hardware video encoder is unavailable; switched to compatibility encoding.",
    )
    else -> rawMessage.ifBlank { code }
}

private fun localizedClosedReason(reason: String, hostName: String): String = when (reason) {
    "kicked_by_owner" -> KettuStrings.tf("Disconnected from the computer on %@.", hostName)
    "disabled" -> KettuStrings.tf("Remote Desktop was turned off on %@.", hostName)
    "plugin_stopped" -> KettuStrings.tf("The Remote Desktop service stopped on %@.", hostName)
    else -> KettuStrings.tf("Connection to %@ ended.", hostName)
}
