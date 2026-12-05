package sh.kettu.kit.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import sh.kettu.kit.core.str
import java.util.Locale

// ============================================================================
// Kettu Bots protocol models (aligned with src/shared/bots.ts and plugin-bot-channels.ts)
// ============================================================================

/** Flagship origami animal presets for Bot avatars (never reusing agent vendor logos). */
@Serializable(with = BotAvatarPresetSerializer::class)
sealed class BotAvatarPreset {
    data object Architect : BotAvatarPreset()
    data object Owl : BotAvatarPreset()
    data object Sentinel : BotAvatarPreset()
    data object Scribe : BotAvatarPreset()
    data object Courier : BotAvatarPreset()
    data object Compass : BotAvatarPreset()
    data object Anvil : BotAvatarPreset()
    data object Spark : BotAvatarPreset()
    data class Other(val value: String) : BotAvatarPreset()

    val rawValue: String
        get() = when (this) {
            Architect -> "architect"
            Owl -> "owl"
            Sentinel -> "sentinel"
            Scribe -> "scribe"
            Courier -> "courier"
            Compass -> "compass"
            Anvil -> "anvil"
            Spark -> "spark"
            is Other -> value
        }

    /** Bundled origami animal basename mapped from each flagship preset. */
    val animalName: String
        get() = when (this) {
            Architect -> "fox"
            Owl -> "owl"
            Sentinel -> "penguin"
            Scribe -> "bear"
            Courier -> "rabbit"
            Compass -> "shiba"
            Anvil -> "cat"
            Spark -> "koala"
            is Other -> "fox"
        }

    companion object {
        val ALL_PRESETS: List<BotAvatarPreset> = listOf(
            Architect,
            Owl,
            Sentinel,
            Scribe,
            Courier,
            Compass,
            Anvil,
            Spark,
        )

        fun fromRaw(raw: String?): BotAvatarPreset = when (raw) {
            "architect" -> Architect
            "owl" -> Owl
            "sentinel" -> Sentinel
            "scribe" -> Scribe
            "courier" -> Courier
            "compass" -> Compass
            "anvil" -> Anvil
            "spark" -> Spark
            null, "" -> Architect
            else -> Other(raw)
        }
    }
}

private object BotAvatarPresetSerializer : KSerializer<BotAvatarPreset> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotAvatarPreset", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotAvatarPreset) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotAvatarPreset =
        BotAvatarPreset.fromRaw(decoder.decodeString())
}

/** Curated background palettes shared by preset and monogram Bot avatars. */
@Serializable(with = BotAvatarPaletteSerializer::class)
enum class BotAvatarPalette(val rawValue: String) {
    FOX("fox"),
    SLATE("slate"),
    SAGE("sage"),
    INDIGO("indigo"),
    AMBER("amber"),
    ROSE("rose"),
    CYAN("cyan"),
    PLUM("plum");

    companion object {
        fun fromRaw(raw: String?): BotAvatarPalette =
            entries.firstOrNull { it.rawValue == raw } ?: FOX
    }
}

private object BotAvatarPaletteSerializer : KSerializer<BotAvatarPalette> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotAvatarPalette", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotAvatarPalette) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotAvatarPalette =
        BotAvatarPalette.fromRaw(decoder.decodeString())
}

/** Bot avatar descriptor: bundled origami preset, monogram tile, or custom uploaded image. */
@Serializable(with = BotAvatarSerializer::class)
sealed class BotAvatar {
    @Serializable
    data class Crop(
        val x: Double = 0.0,
        val y: Double = 0.0,
        val scale: Double = 1.0,
    )

    data class Preset(
        val preset: BotAvatarPreset = BotAvatarPreset.Architect,
        val palette: BotAvatarPalette = BotAvatarPalette.FOX,
    ) : BotAvatar()

    data class Monogram(
        val text: String,
        val palette: BotAvatarPalette = BotAvatarPalette.FOX,
    ) : BotAvatar()

    data class Image(
        val file: String,
        val crop: Crop? = null,
    ) : BotAvatar()

    companion object {
        val DEFAULT: BotAvatar = Preset(BotAvatarPreset.Architect, BotAvatarPalette.FOX)
    }
}

private object BotAvatarSerializer : KSerializer<BotAvatar> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("BotAvatar")

    override fun serialize(encoder: Encoder, value: BotAvatar) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("BotAvatar supports JSON encoding only")
        val obj = when (value) {
            is BotAvatar.Preset -> buildJsonObject {
                put("kind", "preset")
                put("preset", value.preset.rawValue)
                put("palette", value.palette.rawValue)
            }
            is BotAvatar.Monogram -> buildJsonObject {
                put("kind", "monogram")
                put("text", value.text)
                put("palette", value.palette.rawValue)
            }
            is BotAvatar.Image -> buildJsonObject {
                put("kind", "image")
                put("file", value.file)
                value.crop?.let { put("crop", ModelJson.encodeToJsonElement(it)) }
            }
        }
        jsonEncoder.encodeJsonElement(obj)
    }

    override fun deserialize(decoder: Decoder): BotAvatar {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("BotAvatar supports JSON decoding only")
        val obj = jsonDecoder.decodeJsonElement() as? JsonObject
            ?: return BotAvatar.DEFAULT
        return when (obj.str("kind")) {
            "monogram" -> BotAvatar.Monogram(
                text = obj.str("text")?.takeIf { it.isNotBlank() } ?: "B",
                palette = BotAvatarPalette.fromRaw(obj.str("palette")),
            )
            "image" -> BotAvatar.Image(
                file = obj.str("file") ?: "",
                crop = obj["crop"]?.takeIf { it !is JsonNull }?.let {
                    runCatching { ModelJson.decodeFromJsonElement<BotAvatar.Crop>(it) }.getOrNull()
                },
            )
            else -> BotAvatar.Preset(
                preset = BotAvatarPreset.fromRaw(obj.str("preset")),
                palette = BotAvatarPalette.fromRaw(obj.str("palette")),
            )
        }
    }
}

/** Aggregate visual status of a Bot, prioritized as needs_you > running > paused > idle. */
@Serializable(with = BotStatusSerializer::class)
enum class BotStatus(val rawValue: String) {
    NEEDS_YOU("needs_you"),
    RUNNING("running"),
    PAUSED("paused"),
    IDLE("idle");

    companion object {
        fun fromRaw(raw: String?): BotStatus =
            entries.firstOrNull { it.rawValue == raw } ?: IDLE
    }
}

private object BotStatusSerializer : KSerializer<BotStatus> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotStatus", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotStatus) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotStatus =
        BotStatus.fromRaw(decoder.decodeString())
}

// ============================================================================
// Pure plugin-based Bot channels (zero hardcoded external platforms)
// ============================================================================

/** Standard reply modes supported by plugin-provided Bot channels. */
object BotChannelReplyModes {
    const val REVIEW_FIRST = "review_first"
    const val AUTO = "auto"
    const val KETTU_ONLY = "kettu_only"
    const val SUMMARY = "summary"
    const val FULL = "full"

    val ALL: List<String> = listOf(REVIEW_FIRST, AUTO, KETTU_ONLY, SUMMARY, FULL)
}

/** Live connection state of a plugin-provided Bot channel. */
@Serializable(with = BotChannelConnectionStateSerializer::class)
enum class BotChannelConnectionState(val rawValue: String) {
    OFF("off"),
    CONNECTING("connecting"),
    CONNECTED("connected"),
    RECONNECTING("reconnecting"),
    ERROR("error");

    companion object {
        fun fromRaw(raw: String?): BotChannelConnectionState =
            entries.firstOrNull { it.rawValue == raw } ?: OFF
    }
}

private object BotChannelConnectionStateSerializer : KSerializer<BotChannelConnectionState> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotChannelConnectionState", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotChannelConnectionState) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotChannelConnectionState =
        BotChannelConnectionState.fromRaw(decoder.decodeString())
}

/** Per-Bot lightweight binding to an installed plugin Bot channel (`plugin:<pluginId>:<channelId>`). */
@Serializable
data class BotChannelBinding(
    val enabled: Boolean = false,
    val replyMode: String? = null,
    val scope: List<String>? = null,
)

/** Per-Bot channel bindings keyed by `plugin:<pluginId>:<channelId>`. */
typealias BotChannelsConfig = Map<String, BotChannelBinding>

/**
 * Tolerant serializer for `BotChannelsConfig` that ignores malformed or legacy entries
 * when reading older cached snapshots.
 */
object BotChannelsConfigSerializer : KSerializer<BotChannelsConfig> {
    private val delegate = MapSerializer(String.serializer(), BotChannelBinding.serializer())
    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: BotChannelsConfig) {
        delegate.serialize(encoder, value)
    }

    override fun deserialize(decoder: Decoder): BotChannelsConfig {
        val jsonDecoder = decoder as? JsonDecoder ?: return delegate.deserialize(decoder)
        val obj = jsonDecoder.decodeJsonElement() as? JsonObject ?: return emptyMap()
        val out = linkedMapOf<String, BotChannelBinding>()
        for ((key, value) in obj) {
            if (!key.startsWith("plugin:")) continue
            val entry = value as? JsonObject ?: continue
            val decoded = runCatching {
                ModelJson.decodeFromJsonElement<BotChannelBinding>(entry)
            }.getOrNull() ?: continue
            out[key] = decoded
        }
        return out
    }
}

/** Capability flags declared by a plugin Bot channel manifest. */
@Serializable
data class BotChannelCapabilities(
    val direct: Boolean? = null,
    val group: Boolean? = null,
    val pairing: Boolean? = null,
    val replyModes: List<String>? = null,
    val scopes: Boolean? = null,
)

/** Host-level shared configuration for one plugin Bot channel (persisted once across all Bots). */
@Serializable
data class BotChannelConfig(
    val enabled: Boolean = false,
    val defaultBotId: String? = null,
    val ownerIds: List<String> = emptyList(),
    val allowGroupMention: Boolean = false,
    val allowedChatIds: List<String> = emptyList(),
)

/** Active 6-digit owner pairing code generated for a channel on the Home Host. */
@Serializable
data class BotPairingCode(
    val code: String,
    val expiresAt: Long,
)

/** Live snapshot of an installed Bot channel plugin broadcast to desktop and mobile clients. */
@Serializable
data class BotChannelView(
    val channelKey: String,
    val pluginId: String = "",
    val pluginName: String = "",
    val pluginTitle: String = "",
    val pluginIcon: String? = null,
    val channelId: String = "",
    val title: Map<String, String> = emptyMap(),
    val description: Map<String, String>? = null,
    val shortLabel: String = "",
    val capabilities: BotChannelCapabilities = BotChannelCapabilities(),
    val howToAsk: String = "",
    val missingRequiredSettings: List<String> = emptyList(),
    val config: BotChannelConfig = BotChannelConfig(),
    val state: BotChannelConnectionState = BotChannelConnectionState.OFF,
    val detail: String? = null,
    val connectedAt: Long? = null,
    val pairingCode: BotPairingCode? = null,
) {
    /** Resolves the localized channel title for the active locale with English and ID fallback. */
    fun localizedTitle(locale: String): String =
        resolvePluginText(title, pluginTitle.ifBlank { channelId.ifBlank { channelKey } }, locale)

    /** Resolves the localized channel description, or null if none was provided. */
    fun localizedDescription(locale: String): String? {
        val map = description ?: return null
        if (map.isEmpty()) return null
        return resolvePluginText(map, "", locale).takeIf { it.isNotBlank() }
    }

    /** Compact badge text used on Bot rows, headers, and dispatch cards. */
    val displayShortLabel: String
        get() = shortLabel.trim().takeIf { it.isNotEmpty() }
            ?: channelId.trim().uppercase(Locale.ROOT).take(6).takeIf { it.isNotEmpty() }
            ?: pluginTitle.trim().take(6).ifEmpty { "CH" }

    /** Formats `howToAsk` with the given Bot handle replacing `{{handle}}`. */
    fun formatHowToAsk(handle: String): String =
        howToAsk.replace(Regex("""\{\{\s*handle\s*\}\}"""), handle)

    companion object {
        /** Picks the best matching text for a BCP-47 locale tag, matching desktop's `pluginText`. */
        fun resolvePluginText(texts: Map<String, String>, fallback: String, locale: String): String {
            if (texts.isEmpty()) return fallback
            val normalized = locale.replace('_', '-')
            val short = normalized.substringBefore('-')
            return texts[normalized]
                ?: texts[short]
                ?: (if (short.equals("zh", ignoreCase = true)) texts["zh-CN"] ?: texts["zh-Hans"] else null)
                ?: texts["en"]
                ?: texts.values.firstOrNull { it.isNotBlank() }
                ?: fallback
        }
    }
}

/** Result returned by `bots.channelTest`. */
@Serializable
data class BotChannelTestResult(
    val ok: Boolean = false,
    val label: String? = null,
    val error: String? = null,
)

/** Target authorization mode controlling which computers and projects a Bot may dispatch to. */
@Serializable(with = BotTargetModeSerializer::class)
sealed class BotTargetMode {
    data object Local : BotTargetMode()
    data object Selected : BotTargetMode()
    data object All : BotTargetMode()
    data class Other(val value: String) : BotTargetMode()

    val rawValue: String
        get() = when (this) {
            Local -> "local"
            Selected -> "selected"
            All -> "all"
            is Other -> value
        }

    companion object {
        fun fromRaw(raw: String?): BotTargetMode = when (raw) {
            "local" -> Local
            "selected" -> Selected
            "all" -> All
            null, "" -> Local
            else -> Other(raw)
        }
    }
}

private object BotTargetModeSerializer : KSerializer<BotTargetMode> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotTargetMode", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotTargetMode) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotTargetMode =
        BotTargetMode.fromRaw(decoder.decodeString())
}

/** Per-computer project authorization granularity for explicit Bot host allowlists. */
@Serializable(with = BotHostProjectModeSerializer::class)
enum class BotHostProjectMode(val rawValue: String) {
    ALL_PROJECTS("all_projects"),
    SELECTED_PROJECTS("selected_projects");

    companion object {
        fun fromRaw(raw: String?): BotHostProjectMode =
            entries.firstOrNull { it.rawValue == raw } ?: SELECTED_PROJECTS
    }
}

private object BotHostProjectModeSerializer : KSerializer<BotHostProjectMode> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotHostProjectMode", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotHostProjectMode) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotHostProjectMode =
        BotHostProjectMode.fromRaw(decoder.decodeString())
}

/** Policy applied when a Bot targets an unauthorized computer or project. */
@Serializable(with = BotUnassignedTargetPolicySerializer::class)
sealed class BotUnassignedTargetPolicy {
    data object Ask : BotUnassignedTargetPolicy()
    data object Deny : BotUnassignedTargetPolicy()
    data class Other(val value: String) : BotUnassignedTargetPolicy()

    val rawValue: String
        get() = when (this) {
            Ask -> "ask"
            Deny -> "deny"
            is Other -> value
        }

    companion object {
        fun fromRaw(raw: String?): BotUnassignedTargetPolicy = when (raw) {
            "ask" -> Ask
            "deny" -> Deny
            null, "" -> Ask
            else -> Other(raw)
        }
    }
}

private object BotUnassignedTargetPolicySerializer : KSerializer<BotUnassignedTargetPolicy> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotUnassignedTargetPolicy", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotUnassignedTargetPolicy) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotUnassignedTargetPolicy =
        BotUnassignedTargetPolicy.fromRaw(decoder.decodeString())
}

/** Single authorized project entry under a Bot's explicit computer authorization record. */
@Serializable
data class BotAuthorizedProject(
    val path: String,
    val name: String? = null,
)

/** Explicit authorization record for one computer (`hostId == null` refers to the local Home Host). */
@Serializable(with = BotAuthorizedHostSerializer::class)
data class BotAuthorizedHost(
    val hostId: String? = null,
    val hostName: String? = null,
    val projectMode: BotHostProjectMode = BotHostProjectMode.SELECTED_PROJECTS,
    val projects: List<BotAuthorizedProject> = emptyList(),
) {
    /** Serializes with an explicit JSON null for `hostId` when targeting the local Home Host. */
    fun toJsonObject(): JsonObject = buildJsonObject {
        if (hostId == null) {
            put("hostId", JsonNull)
        } else {
            put("hostId", hostId)
        }
        if (hostName != null) put("hostName", hostName)
        put("projectMode", projectMode.rawValue)
        put(
            "projects",
            buildJsonArray {
                for (project in projects) {
                    add(
                        buildJsonObject {
                            put("path", project.path)
                            if (project.name != null) put("name", project.name)
                        },
                    )
                }
            },
        )
    }
}

private object BotAuthorizedHostSerializer : KSerializer<BotAuthorizedHost> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("BotAuthorizedHost")

    override fun serialize(encoder: Encoder, value: BotAuthorizedHost) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("BotAuthorizedHost supports JSON encoding only")
        jsonEncoder.encodeJsonElement(value.toJsonObject())
    }

    override fun deserialize(decoder: Decoder): BotAuthorizedHost {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("BotAuthorizedHost supports JSON decoding only")
        val obj = jsonDecoder.decodeJsonElement() as? JsonObject
            ?: return BotAuthorizedHost()
        val rawProjects = obj["projects"] as? JsonArray
        val projects = rawProjects?.mapNotNull { elem ->
            runCatching { ModelJson.decodeFromJsonElement<BotAuthorizedProject>(elem) }.getOrNull()
        } ?: emptyList()
        return BotAuthorizedHost(
            hostId = obj.str("hostId"),
            hostName = obj.str("hostName"),
            projectMode = BotHostProjectMode.fromRaw(obj.str("projectMode")),
            projects = projects,
        )
    }
}

/** Single managed project target; null `hostId` refers to the Bot's local Home Host. */
@Serializable(with = BotTargetRefSerializer::class)
data class BotTargetRef(
    val hostId: String? = null,
    val projectPath: String,
    val projectName: String? = null,
) {
    /** Serializes with an explicit JSON null for `hostId` as required by host target validation. */
    fun toJsonObject(): JsonObject = buildJsonObject {
        if (hostId == null) {
            put("hostId", JsonNull)
        } else {
            put("hostId", hostId)
        }
        put("projectPath", projectPath)
        if (projectName != null) put("projectName", projectName)
    }
}

private object BotTargetRefSerializer : KSerializer<BotTargetRef> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("BotTargetRef")

    override fun serialize(encoder: Encoder, value: BotTargetRef) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("BotTargetRef supports JSON encoding only")
        jsonEncoder.encodeJsonElement(value.toJsonObject())
    }

    override fun deserialize(decoder: Decoder): BotTargetRef {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("BotTargetRef supports JSON decoding only")
        val obj = jsonDecoder.decodeJsonElement() as? JsonObject
            ?: throw SerializationException("BotTargetRef must be a JSON object")
        return BotTargetRef(
            hostId = obj.str("hostId"),
            projectPath = obj.str("projectPath") ?: "",
            projectName = obj.str("projectName"),
        )
    }
}

/** Per-Bot configurable runtime guardrails. */
@Serializable
data class BotLimits(
    val maxConcurrent: Int = 3,
    val maxDaily: Int = 50,
    val timeLimitMinutes: Int = 60,
    val maxUnattendedRounds: Int = 10,
) {
    companion object {
        val STANDARD: BotLimits = BotLimits()
    }
}

/** Full Bot view sent by the Home Host, combining configuration, ROLE.md, and live counts. */
@Serializable
data class BotView(
    val id: String,
    val name: String,
    val handle: String = "",
    val description: String = "",
    val avatar: BotAvatar = BotAvatar.DEFAULT,
    val agentId: String = "claude-code",
    val model: String? = null,
    val effort: String? = null,
    val authorizedHosts: List<BotAuthorizedHost>? = null,
    val unassignedTargetPolicy: BotUnassignedTargetPolicy? = null,
    val targetMode: BotTargetMode? = null,
    val targets: List<BotTargetRef> = emptyList(),
    val scope: PermissionScope = PermissionScope.STANDARD,
    val limits: BotLimits = BotLimits.STANDARD,
    @Serializable(with = BotChannelsConfigSerializer::class)
    val channels: BotChannelsConfig? = null,
    val paused: Boolean = false,
    val mainSessionId: String? = null,
    val createdAt: Double = 0.0,
    val updatedAt: Double = 0.0,
    val roleMarkdown: String = "",
    val status: BotStatus = BotStatus.IDLE,
    val activeCount: Int = 0,
    val needsYouCount: Int = 0,
    val pendingHostCount: Int = 0,
    val todayCount: Int = 0,
    val memoryCount: Int = 0,
    val lastActivityAt: Double? = null,
) {
    /** Effective aggregate status, ensuring paused flag is reflected when idle. */
    val effectiveStatus: BotStatus
        get() = when {
            needsYouCount > 0 || status == BotStatus.NEEDS_YOU -> BotStatus.NEEDS_YOU
            activeCount > 0 || status == BotStatus.RUNNING -> BotStatus.RUNNING
            paused || status == BotStatus.PAUSED -> BotStatus.PAUSED
            else -> BotStatus.IDLE
        }

    /** Most recent activity timestamp, falling back to `updatedAt`. */
    val sortTimestamp: Double get() = lastActivityAt ?: updatedAt

    /** Priority rank for Home ordering: needs-you first, then active/running, then idle, paused last. */
    val homePriority: Int
        get() = when {
            needsYouCount > 0 || status == BotStatus.NEEDS_YOU -> 0
            activeCount > 0 || status == BotStatus.RUNNING -> 1
            !paused -> 2
            else -> 3
        }

    /** Channel keys explicitly enabled on this Bot. */
    val enabledChannelKeys: Set<String>
        get() = channels?.filterValues { it.enabled }?.keys ?: emptySet()

    companion object {
        /** Sorts Bots for Home's pinned contacts section: waiting approval, active, then recency. */
        fun homeOrdered(bots: List<BotView>): List<BotView> =
            bots.sortedWith(
                compareBy<BotView> { it.homePriority }
                    .thenByDescending { it.needsYouCount }
                    .thenByDescending { it.sortTimestamp }
                    .thenBy { it.name.lowercase(Locale.ROOT) },
            )
    }
}

/** Payload for creating a new Bot via `bots.create`. */
data class BotDraft(
    val name: String,
    val handle: String,
    val description: String? = null,
    val avatar: BotAvatar? = null,
    val agentId: String = "claude-code",
    val model: String? = null,
    val effort: String? = null,
    val authorizedHosts: List<BotAuthorizedHost>? = null,
    val unassignedTargetPolicy: BotUnassignedTargetPolicy? = null,
    val targetMode: BotTargetMode? = null,
    val targets: List<BotTargetRef>? = null,
    val scope: PermissionScope? = null,
    val limits: BotLimits? = null,
    val roleMarkdown: String? = null,
) {
    /** Encodes fields matching the host `bots.create` validator contract. */
    fun toJsonObject(): JsonObject = buildJsonObject {
        put("name", name)
        put("handle", handle)
        if (description != null) put("description", description)
        if (avatar != null) put("avatar", ModelJson.encodeToJsonElement(BotAvatar.serializer(), avatar))
        put("agentId", agentId)
        model?.takeIf { it.isNotBlank() }?.let { put("model", it) }
        effort?.takeIf { it.isNotBlank() }?.let { put("effort", it) }
        if (authorizedHosts != null) {
            put("authorizedHosts", buildJsonArray { authorizedHosts.forEach { add(it.toJsonObject()) } })
        }
        if (unassignedTargetPolicy != null) put("unassignedTargetPolicy", unassignedTargetPolicy.rawValue)
        if (targetMode != null) put("targetMode", targetMode.rawValue)
        if (targets != null) {
            put("targets", buildJsonArray { targets.forEach { add(it.toJsonObject()) } })
        }
        if (scope != null) put("scope", ModelJson.encodeToJsonElement(PermissionScope.serializer(), scope))
        if (limits != null) put("limits", ModelJson.encodeToJsonElement(BotLimits.serializer(), limits))
        if (roleMarkdown != null) put("roleMarkdown", roleMarkdown)
    }
}

/** Partial update payload for `bots.update` supporting explicit null clearing for model and effort. */
data class BotChanges(
    val name: String? = null,
    val handle: String? = null,
    val description: String? = null,
    val avatar: BotAvatar? = null,
    val agentId: String? = null,
    val model: String? = null,
    val effort: String? = null,
    val clearModel: Boolean = false,
    val clearEffort: Boolean = false,
    val authorizedHosts: List<BotAuthorizedHost>? = null,
    val unassignedTargetPolicy: BotUnassignedTargetPolicy? = null,
    val targetMode: BotTargetMode? = null,
    val targets: List<BotTargetRef>? = null,
    val scope: PermissionScope? = null,
    val limits: BotLimits? = null,
    val roleMarkdown: String? = null,
    val paused: Boolean? = null,
) {
    /** Encodes only populated keys accepted by the host `bots.update` validator. */
    fun toJsonObject(): JsonObject = buildJsonObject {
        if (name != null) put("name", name)
        if (handle != null) put("handle", handle)
        if (description != null) put("description", description)
        if (avatar != null) put("avatar", ModelJson.encodeToJsonElement(BotAvatar.serializer(), avatar))
        if (agentId != null) put("agentId", agentId)
        if (clearModel) {
            put("model", JsonNull)
        } else {
            model?.takeIf { it.isNotBlank() }?.let { put("model", it) }
        }
        if (clearEffort) {
            put("effort", JsonNull)
        } else {
            effort?.takeIf { it.isNotBlank() }?.let { put("effort", it) }
        }
        if (authorizedHosts != null) {
            put("authorizedHosts", buildJsonArray { authorizedHosts.forEach { add(it.toJsonObject()) } })
        }
        if (unassignedTargetPolicy != null) put("unassignedTargetPolicy", unassignedTargetPolicy.rawValue)
        if (targetMode != null) put("targetMode", targetMode.rawValue)
        if (targets != null) {
            put("targets", buildJsonArray { targets.forEach { add(it.toJsonObject()) } })
        }
        if (scope != null) put("scope", ModelJson.encodeToJsonElement(PermissionScope.serializer(), scope))
        if (limits != null) put("limits", ModelJson.encodeToJsonElement(BotLimits.serializer(), limits))
        if (roleMarkdown != null) put("roleMarkdown", roleMarkdown)
        if (paused != null) put("paused", paused)
    }
}

/** Single managed project entry reported by `bots.listTargets`. */
@Serializable
data class BotHostProject(
    val path: String,
    val name: String = "",
)

/** Available agent summary on a local or paired computer target. */
@Serializable
data class BotHostAgent(
    val id: String,
    val name: String = "",
    val ready: Boolean = false,
    val mcp: Boolean = false,
)

/** Live load snapshot for a computer target reported by `bots.listTargets`. */
@Serializable
data class BotHostLoad(
    val cpuPct: Double? = null,
    val memPct: Double? = null,
    val workingSessions: Int = 0,
)

/** Local or paired computer target with its discoverable projects (`bots.listTargets`). */
@Serializable
data class BotHostTarget(
    val hostId: String? = null,
    val name: String = "",
    val platform: String = "darwin",
    val online: Boolean = false,
    @SerialName("self")
    val isSelf: Boolean = false,
    val projects: List<BotHostProject> = emptyList(),
    val agents: List<BotHostAgent> = emptyList(),
    val load: BotHostLoad? = null,
) {
    val stableId: String get() = hostId ?: "__self__"
}

/** Lifecycle status of a Bot dispatch or offline pending work request. */
@Serializable(with = BotRequestStatusSerializer::class)
sealed class BotRequestStatus {
    data object Received : BotRequestStatus()
    data object Queued : BotRequestStatus()
    data object WaitingHost : BotRequestStatus()
    data object Running : BotRequestStatus()
    data object WaitingUser : BotRequestStatus()
    data object Delivered : BotRequestStatus()
    data object Failed : BotRequestStatus()
    data object Cancelled : BotRequestStatus()
    data object Expired : BotRequestStatus()
    data class Other(val value: String) : BotRequestStatus()

    val rawValue: String
        get() = when (this) {
            Received -> "received"
            Queued -> "queued"
            WaitingHost -> "waiting_host"
            Running -> "running"
            WaitingUser -> "waiting_user"
            Delivered -> "delivered"
            Failed -> "failed"
            Cancelled -> "cancelled"
            Expired -> "expired"
            is Other -> value
        }

    /** True while the request is actively executing or waiting for user approval. */
    val isWorking: Boolean
        get() = this == Received || this == Queued || this == Running || this == WaitingUser

    /** True once the request has reached an end state. */
    val isTerminal: Boolean
        get() = this == Delivered || this == Failed || this == Cancelled || this == Expired

    companion object {
        fun fromRaw(raw: String?): BotRequestStatus = when (raw) {
            "received" -> Received
            "queued" -> Queued
            "waiting_host" -> WaitingHost
            "running" -> Running
            "waiting_user" -> WaitingUser
            "delivered" -> Delivered
            "failed" -> Failed
            "cancelled" -> Cancelled
            "expired" -> Expired
            else -> Other(raw ?: "")
        }
    }
}

private object BotRequestStatusSerializer : KSerializer<BotRequestStatus> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotRequestStatus", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotRequestStatus) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotRequestStatus =
        BotRequestStatus.fromRaw(decoder.decodeString())
}

/** Trigger origin for a Bot request or external work thread. */
@Serializable(with = BotRequestSourceKindSerializer::class)
sealed class BotRequestSourceKind {
    data object Main : BotRequestSourceKind()
    data object Mention : BotRequestSourceKind()
    data object Handoff : BotRequestSourceKind()
    data object Channel : BotRequestSourceKind()
    data object Routine : BotRequestSourceKind()
    data class Other(val value: String) : BotRequestSourceKind()

    val rawValue: String
        get() = when (this) {
            Main -> "main"
            Mention -> "mention"
            Handoff -> "handoff"
            Channel -> "channel"
            Routine -> "routine"
            is Other -> value
        }

    /** True when triggered by an external plugin channel or scheduled routine rather than in-app chat. */
    val isExternal: Boolean
        get() = this == Channel || this == Routine

    companion object {
        fun fromRaw(raw: String?): BotRequestSourceKind = when (raw) {
            "main" -> Main
            "mention" -> Mention
            "handoff" -> Handoff
            "channel" -> Channel
            "routine" -> Routine
            else -> Other(raw ?: "main")
        }
    }
}

private object BotRequestSourceKindSerializer : KSerializer<BotRequestSourceKind> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotRequestSourceKind", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotRequestSourceKind) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotRequestSourceKind =
        BotRequestSourceKind.fromRaw(decoder.decodeString())
}

/** Provenance metadata attached to a Bot request for UI badges and external reply routing. */
@Serializable
data class BotRequestSource(
    val kind: BotRequestSourceKind = BotRequestSourceKind.Main,
    val sessionId: String? = null,
    val hostId: String? = null,
    val channelKey: String? = null,
    val channelTitle: String? = null,
    val channelShortLabel: String? = null,
    val deliveryId: String? = null,
    val chatId: String? = null,
    val threadId: String? = null,
    val messageId: String? = null,
    val senderLabel: String? = null,
    val routineId: String? = null,
    val runId: String? = null,
    val externalUrl: String? = null,
    val repliedAt: Double? = null,
) {
    /** Compact external channel badge text supplied by the originating channel plugin. */
    val badgeLabel: String?
        get() = channelShortLabel?.takeIf { it.isNotBlank() }
            ?: channelTitle?.takeIf { it.isNotBlank() }
}

/** Single dispatched work session or offline pending item tracked in the Home Host ledger. */
@Serializable
data class BotRequest(
    val id: String,
    val botId: String,
    val title: String = "",
    val prompt: String = "",
    val source: BotRequestSource = BotRequestSource(),
    val targetHostId: String? = null,
    val targetHostName: String = "",
    val targetPlatform: String = "darwin",
    val projectPath: String = "",
    val projectName: String = "",
    val agentId: String = "claude-code",
    val model: String? = null,
    val scope: PermissionScope = PermissionScope.STANDARD,
    val worktree: Boolean = false,
    val branch: String? = null,
    val sessionId: String? = null,
    val status: BotRequestStatus = BotRequestStatus.Queued,
    val summary: String? = null,
    val error: String? = null,
    val dedupKey: String? = null,
    val createdAt: Double = 0.0,
    val updatedAt: Double = 0.0,
    val startedAt: Double? = null,
    val endedAt: Double? = null,
    val archivedAt: Double? = null,
)

/** Bot ownership metadata carried on SessionSummary and SessionView. */
@Serializable
data class BotSessionRef(
    val botId: String,
    val role: Role = Role.WORK,
    val requestId: String? = null,
    val homeHostId: String? = null,
    val botName: String? = null,
    val botHandle: String? = null,
    val sourceKind: BotRequestSourceKind? = null,
    val channelShortLabel: String? = null,
    val channelTitle: String? = null,
) {
    val badgeLabel: String?
        get() = channelShortLabel?.takeIf { it.isNotBlank() }
            ?: channelTitle?.takeIf { it.isNotBlank() }

    @Serializable(with = BotSessionRoleSerializer::class)
    enum class Role(val rawValue: String) {
        MAIN("main"),
        WORK("work");

        companion object {
            fun fromRaw(raw: String?): Role =
                entries.firstOrNull { it.rawValue == raw } ?: WORK
        }
    }
}

private object BotSessionRoleSerializer : KSerializer<BotSessionRef.Role> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotSessionRole", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotSessionRef.Role) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotSessionRef.Role =
        BotSessionRef.Role.fromRaw(decoder.decodeString())
}

/** Response payload for bots.list. */
@Serializable
data class BotList(
    val bots: List<BotView> = emptyList(),
    val requests: List<BotRequest> = emptyList(),
    val channels: List<BotChannelView> = emptyList(),
) {
    companion object {
        val EMPTY: BotList = BotList()
    }
}

/** Result returned by bots.sendMain. */
@Serializable
data class BotSendMainResult(
    val sessionId: String,
    val bot: BotView,
)

// ============================================================================
// Thread entries for Bot dispatches, handoffs, and self-management cards
// ============================================================================

/** Dispatch card inside a Bot's main conversation tracking a local or cross-computer session. */
@Serializable
data class BotDispatchEntry(
    val id: String,
    val requestId: String,
    val botId: String,
    val title: String = "",
    val targetHostId: String? = null,
    val targetHostName: String = "",
    val targetPlatform: String = "darwin",
    val projectPath: String = "",
    val projectName: String = "",
    val agentId: String = "claude-code",
    val model: String? = null,
    val branch: String? = null,
    val scope: PermissionScope = PermissionScope.STANDARD,
    val sessionId: String? = null,
    val status: BotRequestStatus = BotRequestStatus.Queued,
    val sourceKind: BotRequestSourceKind? = null,
    val sourceLabel: String? = null,
    val repliedAt: Double? = null,
    val summary: String? = null,
    val error: String? = null,
    val after: String? = null,
)

/** Lightweight inline row inside a normal session showing an @Bot handoff and its summary. */
@Serializable
data class BotHandoffEntry(
    val id: String,
    val botId: String,
    val botName: String = "",
    val botHandle: String = "",
    val botSessionId: String? = null,
    val prompt: String = "",
    val status: Status = Status.SENT,
    val summary: String? = null,
    val after: String? = null,
) {
    @Serializable(with = BotHandoffStatusSerializer::class)
    enum class Status(val rawValue: String) {
        SENT("sent"),
        COMPLETED("completed"),
        FAILED("failed");

        companion object {
            fun fromRaw(raw: String?): Status =
                entries.firstOrNull { it.rawValue == raw } ?: SENT
        }
    }
}

private object BotHandoffStatusSerializer : KSerializer<BotHandoffEntry.Status> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotHandoffStatus", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotHandoffEntry.Status) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotHandoffEntry.Status =
        BotHandoffEntry.Status.fromRaw(decoder.decodeString())
}

/** Confirmation card proposed by an agent to create, update, or delete a Bot or edit ROLE.md. */
@Serializable
data class BotChangeEntry(
    val id: String,
    val action: Action,
    val botId: String? = null,
    val bot: CardFields,
    val before: CardFields? = null,
    val sessions: Int? = null,
    val expiresAt: Double = 0.0,
    val outcome: Outcome? = null,
    val device: FromDevice? = null,
    val after: String? = null,
) {
    @Serializable(with = BotChangeActionSerializer::class)
    enum class Action(val rawValue: String) {
        CREATE("create"),
        UPDATE("update"),
        DELETE("delete"),
        ROLE_EDIT("role_edit");

        companion object {
            fun fromRaw(raw: String?): Action =
                entries.firstOrNull { it.rawValue == raw } ?: UPDATE
        }
    }

    enum class Decision(val rawValue: String) {
        CONFIRM("confirm"),
        DECLINE("decline"),
    }

    @Serializable
    data class CardFields(
        val name: String = "",
        val handle: String = "",
        val description: String = "",
        val avatar: BotAvatar = BotAvatar.DEFAULT,
        val agentId: String = "claude-code",
        val model: String? = null,
        val effort: String? = null,
        val targets: List<BotTargetRef> = emptyList(),
        val scope: PermissionScope = PermissionScope.STANDARD,
        val limits: BotLimits = BotLimits.STANDARD,
        val roleMarkdown: String? = null,
        val keepSessions: Boolean? = null,
    )

    @Serializable(with = BotChangeOutcomeSerializer::class)
    sealed class Outcome {
        data class Done(val botId: String) : Outcome()
        data object Declined : Outcome()
        data object Expired : Outcome()
        data object Ended : Outcome()
        data class Failed(val message: String) : Outcome()
    }
}

private object BotChangeActionSerializer : KSerializer<BotChangeEntry.Action> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BotChangeAction", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BotChangeEntry.Action) =
        encoder.encodeString(value.rawValue)

    override fun deserialize(decoder: Decoder): BotChangeEntry.Action =
        BotChangeEntry.Action.fromRaw(decoder.decodeString())
}

private object BotChangeOutcomeSerializer : KSerializer<BotChangeEntry.Outcome> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("BotChangeOutcome")

    override fun serialize(encoder: Encoder, value: BotChangeEntry.Outcome) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("BotChangeOutcome supports JSON encoding only")
        val obj = when (value) {
            is BotChangeEntry.Outcome.Done -> buildJsonObject {
                put("kind", "done")
                put("botId", value.botId)
            }
            BotChangeEntry.Outcome.Declined -> buildJsonObject { put("kind", "declined") }
            BotChangeEntry.Outcome.Expired -> buildJsonObject { put("kind", "expired") }
            BotChangeEntry.Outcome.Ended -> buildJsonObject { put("kind", "ended") }
            is BotChangeEntry.Outcome.Failed -> buildJsonObject {
                put("kind", "failed")
                put("message", value.message)
            }
        }
        jsonEncoder.encodeJsonElement(obj)
    }

    override fun deserialize(decoder: Decoder): BotChangeEntry.Outcome {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("BotChangeOutcome supports JSON decoding only")
        val obj = jsonDecoder.decodeJsonElement() as? JsonObject
            ?: throw SerializationException("BotChangeOutcome must be a JSON object")
        return when (obj.str("kind")) {
            "done" -> BotChangeEntry.Outcome.Done(botId = obj.str("botId") ?: "")
            "declined" -> BotChangeEntry.Outcome.Declined
            "expired" -> BotChangeEntry.Outcome.Expired
            "ended" -> BotChangeEntry.Outcome.Ended
            "failed" -> BotChangeEntry.Outcome.Failed(message = obj.str("message") ?: "")
            else -> BotChangeEntry.Outcome.Ended
        }
    }
}
