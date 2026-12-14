package sh.kettu.kit.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.arr
import sh.kettu.kit.core.bool
import sh.kettu.kit.core.bytes
import sh.kettu.kit.core.double
import sh.kettu.kit.core.int
import sh.kettu.kit.core.long
import sh.kettu.kit.core.obj
import sh.kettu.kit.core.str

/** Stream quality tier negotiated with the host remote desktop service. */
enum class RemoteDesktopQuality(val rawValue: String) {
    AUTO("auto"),
    SMOOTH("smooth"),
    CRISP("crisp"),
    NATIVE("native");

    companion object {
        fun fromRaw(raw: String?): RemoteDesktopQuality =
            entries.firstOrNull { it.rawValue == raw } ?: AUTO
    }
}

/** Viewer control privilege mode under the host's single-controller mutex. */
enum class RemoteDesktopMode(val rawValue: String) {
    CONTROL("control"),
    VIEW("view");

    companion object {
        fun fromRaw(raw: String?): RemoteDesktopMode =
            entries.firstOrNull { it.rawValue == raw } ?: VIEW
    }
}

/** Negotiated video codec for a remote desktop viewer stream. */
enum class RemoteDesktopCodec(val rawValue: String) {
    H264("h264"),
    JPEG("jpeg");

    companion object {
        fun fromRaw(raw: String?): RemoteDesktopCodec =
            entries.firstOrNull { it.rawValue == raw } ?: H264
    }
}

/** OS permission snapshot reported by the host desktop helper. */
data class RemoteDesktopPermissions(
    val screenRecording: Boolean = false,
    val accessibility: Boolean = false,
) {
    companion object {
        fun fromJson(obj: JsonObject?): RemoteDesktopPermissions = RemoteDesktopPermissions(
            screenRecording = obj.bool("screenRecording") ?: false,
            accessibility = obj.bool("accessibility") ?: false,
        )
    }
}

/** Metadata describing one physical or virtual display on the host computer. */
data class RemoteDesktopDisplay(
    val id: Int,
    val index: Int,
    val name: String,
    val width: Int,
    val height: Int,
    val scaleFactor: Double = 1.0,
    val primary: Boolean = false,
) {
    companion object {
        fun fromJson(obj: JsonObject): RemoteDesktopDisplay = RemoteDesktopDisplay(
            id = obj.int("id") ?: 0,
            index = obj.int("index") ?: 0,
            name = obj.str("name") ?: "",
            width = obj.int("width") ?: 0,
            height = obj.int("height") ?: 0,
            scaleFactor = obj.double("scaleFactor") ?: 1.0,
            primary = obj.bool("primary") ?: false,
        )

        fun listFromJson(arr: JsonArray?): List<RemoteDesktopDisplay> =
            arr?.mapNotNull { (it as? JsonObject)?.let(::fromJson) } ?: emptyList()
    }
}

/** Information about the device currently holding active input control. */
data class RemoteDesktopControllerInfo(
    val viewerId: String,
    val deviceId: String,
    val deviceName: String,
    val via: String = "direct",
) {
    companion object {
        fun fromJson(obj: JsonObject?): RemoteDesktopControllerInfo? {
            if (obj == null) return null
            val viewerId = obj.str("viewerId") ?: return null
            return RemoteDesktopControllerInfo(
                viewerId = viewerId,
                deviceId = obj.str("deviceId") ?: "",
                deviceName = obj.str("deviceName") ?: "",
                via = obj.str("via") ?: "direct",
            )
        }
    }
}

/** Information about an agent currently operating the host desktop via Computer Use. */
data class RemoteDesktopAgentOperator(
    val sessionId: String,
    val agentName: String,
) {
    companion object {
        fun fromJson(obj: JsonObject?): RemoteDesktopAgentOperator? {
            if (obj == null) return null
            val sessionId = obj.str("sessionId") ?: return null
            return RemoteDesktopAgentOperator(
                sessionId = sessionId,
                agentName = obj.str("agentName") ?: "",
            )
        }
    }
}

/** Host-level remote desktop capability, permissions, and active viewer snapshot. */
data class RemoteDesktopHostStatus(
    val supported: Boolean,
    val installed: Boolean,
    val enabled: Boolean,
    val permissions: RemoteDesktopPermissions,
    val permissionsReady: Boolean,
    val hardwareEncoder: Boolean,
    val displays: List<RemoteDesktopDisplay>,
    val activeController: RemoteDesktopControllerInfo?,
    val viewerCount: Int,
    val agentOperator: RemoteDesktopAgentOperator?,
) {
    /** True when this host can immediately accept a remote desktop viewer session. */
    val isReady: Boolean
        get() = supported && installed && enabled && permissionsReady

    companion object {
        fun fromJson(obj: JsonObject): RemoteDesktopHostStatus {
            val permissions = RemoteDesktopPermissions.fromJson(obj.obj("permissions"))
            val permissionsReady = obj.bool("permissionsReady")
                ?: (permissions.screenRecording && permissions.accessibility)
            return RemoteDesktopHostStatus(
                supported = obj.bool("supported") ?: false,
                installed = obj.bool("installed") ?: false,
                enabled = obj.bool("enabled") ?: false,
                permissions = permissions,
                permissionsReady = permissionsReady,
                hardwareEncoder = obj.bool("hardwareEncoder") ?: false,
                displays = RemoteDesktopDisplay.listFromJson(obj.arr("displays")),
                activeController = RemoteDesktopControllerInfo.fromJson(obj.obj("activeController")),
                viewerCount = obj.int("viewerCount") ?: 0,
                agentOperator = RemoteDesktopAgentOperator.fromJson(obj.obj("agentOperator")),
            )
        }
    }
}

/** Result returned by `remoteDesktop.open`. */
data class RemoteDesktopOpenResult(
    val viewerId: String,
    val mode: RemoteDesktopMode,
    val displays: List<RemoteDesktopDisplay>,
    val activeDisplayIndex: Int,
    val codec: RemoteDesktopCodec,
    val hardwareEncoder: Boolean,
    val width: Int,
    val height: Int,
    val activeController: RemoteDesktopControllerInfo?,
) {
    companion object {
        fun fromJson(obj: JsonObject): RemoteDesktopOpenResult? {
            val viewerId = obj.str("viewerId") ?: return null
            return RemoteDesktopOpenResult(
                viewerId = viewerId,
                mode = RemoteDesktopMode.fromRaw(obj.str("mode")),
                displays = RemoteDesktopDisplay.listFromJson(obj.arr("displays")),
                activeDisplayIndex = obj.int("activeDisplayIndex") ?: 0,
                codec = RemoteDesktopCodec.fromRaw(obj.str("codec")),
                hardwareEncoder = obj.bool("hardwareEncoder") ?: false,
                width = obj.int("width") ?: 0,
                height = obj.int("height") ?: 0,
                activeController = RemoteDesktopControllerInfo.fromJson(obj.obj("activeController")),
            )
        }
    }
}

/** Result returned by `remoteDesktop.takeOver` and `remoteDesktop.setMode`. */
data class RemoteDesktopModeResult(
    val mode: RemoteDesktopMode,
    val activeController: RemoteDesktopControllerInfo?,
) {
    companion object {
        fun fromJson(obj: JsonObject): RemoteDesktopModeResult = RemoteDesktopModeResult(
            mode = RemoteDesktopMode.fromRaw(obj.str("mode")),
            activeController = RemoteDesktopControllerInfo.fromJson(obj.obj("activeController")),
        )
    }
}

/** Result returned by `remoteDesktop.selectDisplay`. */
data class RemoteDesktopSelectDisplayResult(
    val activeDisplayIndex: Int,
    val display: RemoteDesktopDisplay?,
) {
    companion object {
        fun fromJson(obj: JsonObject): RemoteDesktopSelectDisplayResult = RemoteDesktopSelectDisplayResult(
            activeDisplayIndex = obj.int("activeDisplayIndex") ?: 0,
            display = obj.obj("display")?.let(RemoteDesktopDisplay::fromJson),
        )
    }
}

/** Authoritative cursor coordinates and shape pushed from the host. */
data class RemoteDesktopCursorState(
    val x: Double,
    val y: Double,
    val visible: Boolean,
    val shape: String = "arrow",
)

/** Keyboard modifier flags accepted by mouse and key input events. */
enum class RemoteDesktopModifier(val rawValue: String) {
    META("meta"),
    CTRL("ctrl"),
    ALT("alt"),
    SHIFT("shift");

    companion object {
        fun fromRaw(raw: String?): RemoteDesktopModifier? =
            entries.firstOrNull { it.rawValue == raw }
    }
}

/** Mouse button identifiers for remote desktop input events. */
enum class RemoteDesktopMouseButton(val rawValue: String) {
    LEFT("left"),
    RIGHT("right"),
    MIDDLE("middle"),
}

/** Mouse button action verbs for remote desktop input events. */
enum class RemoteDesktopMouseAction(val rawValue: String) {
    DOWN("down"),
    UP("up"),
    CLICK("click"),
    DOUBLE_CLICK("doubleClick"),
}

/** Key action verbs for W3C `KeyboardEvent.code` events. */
enum class RemoteDesktopKeyAction(val rawValue: String) {
    DOWN("down"),
    UP("up"),
    PRESS("press"),
}

/**
 * Typed remote desktop input event serialized over `remoteDesktop.input`.
 */
sealed class RemoteDesktopInputEvent {
    /** Absolute cursor move with coordinates normalized and clamped to `[0.0, 1.0]`. */
    data class MouseMove(
        val x: Double,
        val y: Double,
    ) : RemoteDesktopInputEvent() {
        override fun toJson(): JsonObject = buildJsonObject {
            put("kind", "mouseMove")
            put("x", clampUnit(x))
            put("y", clampUnit(y))
        }
    }

    /** Relative logical-point cursor move for mobile trackpad mode. */
    data class MouseMoveRel(
        val dx: Double,
        val dy: Double,
    ) : RemoteDesktopInputEvent() {
        override fun toJson(): JsonObject = buildJsonObject {
            put("kind", "mouseMoveRel")
            put("dx", sanitizeFinite(dx))
            put("dy", sanitizeFinite(dy))
        }
    }

    /** Mouse button press, release, click, or double-click with optional normalized position and modifiers. */
    data class MouseButton(
        val button: RemoteDesktopMouseButton,
        val action: RemoteDesktopMouseAction,
        val x: Double? = null,
        val y: Double? = null,
        val modifiers: List<RemoteDesktopModifier> = emptyList(),
    ) : RemoteDesktopInputEvent() {
        override fun toJson(): JsonObject = buildJsonObject {
            put("kind", "mouseButton")
            put("button", button.rawValue)
            put("action", action.rawValue)
            if (x != null) put("x", clampUnit(x))
            if (y != null) put("y", clampUnit(y))
            if (modifiers.isNotEmpty()) {
                put("modifiers", buildJsonArray { modifiers.forEach { add(JsonPrimitive(it.rawValue)) } })
            }
        }
    }

    /** Scroll wheel event with optional normalized cursor position. */
    data class Wheel(
        val deltaX: Double,
        val deltaY: Double,
        val x: Double? = null,
        val y: Double? = null,
    ) : RemoteDesktopInputEvent() {
        override fun toJson(): JsonObject = buildJsonObject {
            put("kind", "wheel")
            put("deltaX", sanitizeFinite(deltaX))
            put("deltaY", sanitizeFinite(deltaY))
            if (x != null) put("x", clampUnit(x))
            if (y != null) put("y", clampUnit(y))
        }
    }

    /** Physical keyboard event using W3C `KeyboardEvent.code` identifiers. */
    data class Key(
        val code: String,
        val action: RemoteDesktopKeyAction = RemoteDesktopKeyAction.PRESS,
        val modifiers: List<RemoteDesktopModifier> = emptyList(),
    ) : RemoteDesktopInputEvent() {
        override fun toJson(): JsonObject = buildJsonObject {
            put("kind", "key")
            put("code", code)
            put("action", action.rawValue)
            if (modifiers.isNotEmpty()) {
                put("modifiers", buildJsonArray { modifiers.forEach { add(JsonPrimitive(it.rawValue)) } })
            }
        }
    }

    /** Atomic Unicode text injection for IME, CJK, and voice dictation commits. */
    data class Text(
        val text: String,
    ) : RemoteDesktopInputEvent() {
        override fun toJson(): JsonObject = buildJsonObject {
            put("kind", "text")
            put("text", text)
        }
    }

    abstract fun toJson(): JsonObject

    companion object {
        private fun clampUnit(value: Double): Double =
            if (value.isFinite()) value.coerceIn(0.0, 1.0) else 0.0

        private fun sanitizeFinite(value: Double): Double =
            if (value.isFinite()) value else 0.0
    }
}

/** Frame payload type emitted in `remoteDesktop.frame` events. */
enum class RemoteDesktopFrameKind(val rawValue: String) {
    CONFIG("config"),
    KEY("key"),
    DELTA("delta"),
    JPEG("jpeg");

    companion object {
        fun fromRaw(raw: String?): RemoteDesktopFrameKind? =
            entries.firstOrNull { it.rawValue == raw }
    }
}

/** Single video frame pushed over `remoteDesktop.frame`. */
data class RemoteDesktopFrame(
    val viewerId: String,
    val kind: RemoteDesktopFrameKind,
    val displayIndex: Int,
    val seq: Int,
    val timestampUs: Long,
    val width: Int,
    val height: Int,
    val cursorIncluded: Boolean,
    val hardwareEncoded: Boolean,
    val data: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteDesktopFrame) return false
        return viewerId == other.viewerId &&
            kind == other.kind &&
            displayIndex == other.displayIndex &&
            seq == other.seq &&
            timestampUs == other.timestampUs &&
            width == other.width &&
            height == other.height &&
            cursorIncluded == other.cursorIncluded &&
            hardwareEncoded == other.hardwareEncoded &&
            data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var r = viewerId.hashCode()
        r = 31 * r + kind.hashCode()
        r = 31 * r + displayIndex
        r = 31 * r + seq
        r = 31 * r + timestampUs.hashCode()
        r = 31 * r + width
        r = 31 * r + height
        r = 31 * r + cursorIncluded.hashCode()
        r = 31 * r + hardwareEncoded.hashCode()
        r = 31 * r + data.contentHashCode()
        return r
    }
}

/** Asynchronous events pushed by the host over `HostChannel.events`. */
sealed class RemoteDesktopEvent {
    data class Status(val status: RemoteDesktopHostStatus) : RemoteDesktopEvent()
    data class Frame(val frame: RemoteDesktopFrame) : RemoteDesktopEvent()
    data class Cursor(val viewerId: String, val cursor: RemoteDesktopCursorState) : RemoteDesktopEvent()
    data class Displays(
        val viewerId: String,
        val displays: List<RemoteDesktopDisplay>,
        val activeDisplayIndex: Int,
    ) : RemoteDesktopEvent()

    data class ModeChanged(
        val viewerId: String,
        val mode: RemoteDesktopMode,
        val activeController: RemoteDesktopControllerInfo?,
    ) : RemoteDesktopEvent()

    data class Notice(
        val viewerId: String,
        val code: String,
        val message: String,
    ) : RemoteDesktopEvent()

    data class Closed(
        val viewerId: String,
        val reason: String,
    ) : RemoteDesktopEvent()

    /** Viewer identifier for viewer-scoped events, or null for host-wide status updates. */
    val viewerIdOrNull: String?
        get() = when (this) {
            is Status -> null
            is Frame -> frame.viewerId
            is Cursor -> viewerId
            is Displays -> viewerId
            is ModeChanged -> viewerId
            is Notice -> viewerId
            is Closed -> viewerId
        }

    companion object {
        fun isRemoteDesktopEvent(type: String): Boolean = type.startsWith("remoteDesktop.")

        fun fromHostEvent(event: HostEvent): RemoteDesktopEvent? {
            val payload = event.payload as? JsonObject ?: return null
            return fromJson(payload, fallbackType = event.name)
        }

        fun fromJson(json: JsonObject, fallbackType: String? = null): RemoteDesktopEvent? {
            val type = json.str("type") ?: fallbackType ?: return null
            if (!isRemoteDesktopEvent(type)) return null
            return when (type) {
                "remoteDesktop.status" -> {
                    val statusObj = json.obj("status") ?: return null
                    Status(RemoteDesktopHostStatus.fromJson(statusObj))
                }

                "remoteDesktop.frame" -> {
                    val viewerId = json.str("viewerId") ?: return null
                    val kind = RemoteDesktopFrameKind.fromRaw(json.str("kind")) ?: return null
                    val seq = json.int("seq") ?: return null
                    // Decodes both stream `$bytes` objects and standard/URL-safe base64 strings.
                    val data = json.bytes("data") ?: return null
                    Frame(
                        RemoteDesktopFrame(
                            viewerId = viewerId,
                            kind = kind,
                            displayIndex = json.int("displayIndex") ?: 0,
                            seq = seq,
                            timestampUs = json.long("timestampUs") ?: 0L,
                            width = json.int("width") ?: 0,
                            height = json.int("height") ?: 0,
                            cursorIncluded = json.bool("cursorIncluded") ?: false,
                            hardwareEncoded = json.bool("hardwareEncoded") ?: false,
                            data = data,
                        ),
                    )
                }

                "remoteDesktop.cursor" -> {
                    val viewerId = json.str("viewerId") ?: return null
                    val x = json.double("x") ?: return null
                    val y = json.double("y") ?: return null
                    Cursor(
                        viewerId = viewerId,
                        cursor = RemoteDesktopCursorState(
                            x = x.coerceIn(0.0, 1.0),
                            y = y.coerceIn(0.0, 1.0),
                            visible = json.bool("visible") ?: true,
                            shape = json.str("shape") ?: "arrow",
                        ),
                    )
                }

                "remoteDesktop.displays" -> {
                    val viewerId = json.str("viewerId") ?: return null
                    Displays(
                        viewerId = viewerId,
                        displays = RemoteDesktopDisplay.listFromJson(json.arr("displays")),
                        activeDisplayIndex = json.int("activeDisplayIndex") ?: 0,
                    )
                }

                "remoteDesktop.modeChanged" -> {
                    val viewerId = json.str("viewerId") ?: return null
                    ModeChanged(
                        viewerId = viewerId,
                        mode = RemoteDesktopMode.fromRaw(json.str("mode")),
                        activeController = RemoteDesktopControllerInfo.fromJson(json.obj("activeController")),
                    )
                }

                "remoteDesktop.notice" -> {
                    val viewerId = json.str("viewerId") ?: return null
                    val code = json.str("code") ?: return null
                    Notice(
                        viewerId = viewerId,
                        code = code,
                        message = json.str("message") ?: "",
                    )
                }

                "remoteDesktop.closed" -> {
                    val viewerId = json.str("viewerId") ?: return null
                    Closed(
                        viewerId = viewerId,
                        reason = json.str("reason") ?: "host_disconnected",
                    )
                }

                else -> null
            }
        }
    }
}

/** Coalesced ACK payload tracking the newest decoded frame sequence and optional decode timing. */
data class RemoteDesktopAckPayload(
    val seq: Int,
    val decodeMs: Double?,
)

/**
 * Thread-safe coalescer for `remoteDesktop.ack` messages.
 *
 * When multiple frames finish decoding while an ACK RPC is already in flight, intermediate
 * sequence numbers collapse so only the newest `(seq, decodeMs)` is dispatched.
 */
class RemoteDesktopAckCoalescer {
    private val lock = Any()
    private var pending: RemoteDesktopAckPayload? = null

    /** Records a decoded/processed frame. Returns true if the caller should schedule an ACK flush. */
    fun record(seq: Int, decodeMs: Double? = null): Boolean = synchronized(lock) {
        val current = pending
        val shouldSchedule = current == null
        if (current == null || seq >= current.seq) {
            pending = RemoteDesktopAckPayload(
                seq = seq,
                decodeMs = decodeMs?.takeIf { it.isFinite() && it >= 0.0 },
            )
        }
        shouldSchedule
    }

    /** Atomically takes and clears the pending ACK payload. */
    fun take(): RemoteDesktopAckPayload? = synchronized(lock) {
        val current = pending
        pending = null
        current
    }

    /** Drops any unsent ACK (for stream reset or viewer close). */
    fun reset() = synchronized(lock) {
        pending = null
    }
}

/**
 * Keyframe gate for H.264 streams.
 *
 * Drops H.264 `DELTA` frames after initialization, surface recreation, or codec reconfiguration
 * until the next `KEY` frame arrives, preventing corrupted reference frames in `MediaCodec`.
 */
class RemoteDesktopFrameGate {
    private var hasConfig: Boolean = false
    private var needsKeyFrame: Boolean = true

    val awaitingKeyFrame: Boolean
        get() = needsKeyFrame

    fun onConfigReceived() {
        hasConfig = true
        needsKeyFrame = true
    }

    fun onSurfaceOrCodecReset(preserveConfig: Boolean = true) {
        if (!preserveConfig) {
            hasConfig = false
        }
        needsKeyFrame = true
    }

    /** Returns true if a frame of [kind] should be forwarded to the decoder right now. */
    fun shouldDecode(kind: RemoteDesktopFrameKind): Boolean = when (kind) {
        RemoteDesktopFrameKind.JPEG -> true
        RemoteDesktopFrameKind.CONFIG -> true
        RemoteDesktopFrameKind.KEY -> {
            if (!hasConfig) {
                false
            } else {
                needsKeyFrame = false
                true
            }
        }
        RemoteDesktopFrameKind.DELTA -> hasConfig && !needsKeyFrame
    }
}

/**
 * Buffers viewer-scoped `remoteDesktop.*` events that arrive while `remoteDesktop.open` is still
 * in flight, then replays matching events synchronously once `open` resolves with its `viewerId`.
 */
class RemoteDesktopOpenEventBuffer(
    private val maxBuffered: Int = DEFAULT_MAX_BUFFERED,
) {
    private val lock = Any()
    private val limit = maxBuffered.coerceAtLeast(0)
    private var settled = false
    private var activeViewerId: String? = null
    private val buffered = ArrayList<RemoteDesktopEvent>()

    val pendingCount: Int
        get() = synchronized(lock) { buffered.size }

    fun push(event: RemoteDesktopEvent, dispatch: (RemoteDesktopEvent) -> Unit) {
        val eventViewerId = event.viewerIdOrNull
        if (eventViewerId == null) {
            dispatch(event)
            return
        }
        val shouldDispatch = synchronized(lock) {
            if (!settled && activeViewerId == null) {
                if (buffered.size < limit) {
                    buffered.add(event)
                }
                false
            } else {
                activeViewerId != null && eventViewerId == activeViewerId
            }
        }
        if (shouldDispatch) {
            dispatch(event)
        }
    }

    fun resolve(viewerId: String, dispatch: (RemoteDesktopEvent) -> Unit): Int {
        val queued = synchronized(lock) {
            settled = true
            activeViewerId = viewerId
            val copy = buffered.toList()
            buffered.clear()
            copy
        }
        var replayed = 0
        for (event in queued) {
            val stillActive = synchronized(lock) { activeViewerId == viewerId }
            if (!stillActive) break
            if (event.viewerIdOrNull == viewerId) {
                dispatch(event)
                replayed += 1
            }
        }
        return replayed
    }

    fun clear() = synchronized(lock) {
        settled = true
        activeViewerId = null
        buffered.clear()
    }

    fun reset() = synchronized(lock) {
        settled = false
        activeViewerId = null
        buffered.clear()
    }

    companion object {
        const val DEFAULT_MAX_BUFFERED = 64
    }
}
