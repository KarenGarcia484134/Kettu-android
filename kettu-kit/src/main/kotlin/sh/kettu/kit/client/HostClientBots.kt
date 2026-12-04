package sh.kettu.kit.client

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.bool
import sh.kettu.kit.core.int
import sh.kettu.kit.core.str
import sh.kettu.kit.model.BotChangeEntry
import sh.kettu.kit.model.BotChanges
import sh.kettu.kit.model.BotChannelBinding
import sh.kettu.kit.model.BotChannelTestResult
import sh.kettu.kit.model.BotChannelView
import sh.kettu.kit.model.BotDraft
import sh.kettu.kit.model.BotHostTarget
import sh.kettu.kit.model.BotList
import sh.kettu.kit.model.BotPairingCode
import sh.kettu.kit.model.BotRequest
import sh.kettu.kit.model.BotSendMainResult
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.ModelJson
import sh.kettu.kit.model.UserContent

// ============================================================================
// HostClient RPC extensions for Kettu Bots and plugin-provided Bot channels
// ============================================================================

/** True when the connected host predates Bots RPC support. */
internal val HostRpcException.isMethodUnavailable: Boolean
    get() = code == "unknown_method" || code == "method_not_found"

/**
 * Lists all Bots, requests, and installed plugin Bot channels on this host.
 * Returns an empty list without throwing on older hosts that do not support Bots yet.
 */
suspend fun HostClient.bots(): BotList = try {
    call("bots.list")
} catch (e: HostRpcException) {
    if (e.isMethodUnavailable) BotList.EMPTY else throw e
}

/** Creates a new Bot on this host (`bots.create`). */
suspend fun HostClient.createBot(draft: BotDraft): BotView = call(
    "bots.create",
    draft.toJsonObject(),
)

/** Updates an existing Bot's identity, runtime, scope, limits, or ROLE.md (`bots.update`). */
suspend fun HostClient.updateBot(botId: String, changes: BotChanges): BotView = call(
    "bots.update",
    buildJsonObject {
        put("botId", botId)
        put("changes", changes.toJsonObject())
    },
)

/** Deletes a Bot on this host, optionally keeping historical work sessions (`bots.delete`). */
suspend fun HostClient.deleteBot(botId: String, keepSessions: Boolean = true) {
    send(
        "bots.delete",
        buildJsonObject {
            put("botId", botId)
            put("keepSessions", keepSessions)
        },
    )
}

/**
 * Fetches available local and paired computer targets with their projects (`bots.listTargets`).
 * Degrades to an empty list on older hosts without Bots target RPC support.
 */
suspend fun HostClient.botTargets(botId: String? = null): List<BotHostTarget> = try {
    val result = channel.request(
        "bots.listTargets",
        buildJsonObject {
            if (!botId.isNullOrBlank()) put("botId", botId)
        },
    ) as? JsonObject
    val rawTargets = result?.get("targets") as? JsonArray ?: return emptyList()
    ModelJson.decodeFromJsonElement<List<BotHostTarget>>(rawTargets)
} catch (e: HostRpcException) {
    if (e.isMethodUnavailable) emptyList() else throw e
}

/** Sends a message to a Bot's isolated main conversation, creating the main session lazily if needed. */
suspend fun HostClient.sendBotMain(
    botId: String,
    text: String,
    content: List<UserContent>? = null,
    sourceSessionId: String? = null,
    sourceHostId: String? = null,
): BotSendMainResult = call(
    "bots.sendMain",
    buildJsonObject {
        put("botId", botId)
        put("text", text)
        if (content != null) put("content", ModelJson.encodeToJsonElement(content))
        if (sourceSessionId != null) put("sourceSessionId", sourceSessionId)
        if (sourceHostId != null) put("sourceHostId", sourceHostId)
    },
)

/** Pauses or resumes a Bot's dispatch activity. */
suspend fun HostClient.setBotPaused(botId: String, paused: Boolean): BotView = call(
    "bots.setPaused",
    buildJsonObject {
        put("botId", botId)
        put("paused", paused)
    },
)

/** Detaches a single Bot work session and promotes it into a regular user project session. */
suspend fun HostClient.detachBotSession(sessionId: String): Boolean {
    val result = channel.request(
        "bots.detachSession",
        buildJsonObject { put("sessionId", sessionId) },
    ) as? JsonObject
    return result?.bool("ok") ?: true
}

/** Retries an offline pending or failed Bot dispatch request immediately. */
suspend fun HostClient.retryPendingBotRequest(requestId: String): BotRequest = call(
    "bots.retryPending",
    buildJsonObject { put("requestId", requestId) },
)

/** Cancels an active or pending Bot dispatch request. */
suspend fun HostClient.cancelBotRequest(requestId: String): BotRequest = call(
    "bots.cancelRequest",
    buildJsonObject { put("requestId", requestId) },
)

/** Archives all completed Bot dispatch requests for a Bot and returns the archived count. */
suspend fun HostClient.archiveDoneBotRequests(botId: String): Int {
    val result = channel.request(
        "bots.archiveDone",
        buildJsonObject { put("botId", botId) },
    ) as? JsonObject
    return result?.int("archived") ?: 0
}

/** Confirms or declines a Bot creation/update/delete/role-edit confirmation card. */
suspend fun HostClient.answerBotChange(
    sessionId: String,
    entryId: String,
    decision: BotChangeEntry.Decision,
    keepSessions: Boolean? = null,
) {
    send(
        "bots.answerChange",
        buildJsonObject {
            put("sessionId", sessionId)
            put("entryId", entryId)
            put("decision", decision.rawValue)
            if (keepSessions != null) put("keepSessions", keepSessions)
        },
    )
}

/**
 * Lists all installed plugin Bot channels with host-level config and live connection state.
 * Returns an empty list without throwing on older hosts.
 */
suspend fun HostClient.botChannelsList(): List<BotChannelView> = try {
    call("bots.channelsList")
} catch (e: HostRpcException) {
    if (e.isMethodUnavailable) emptyList() else throw e
}

/**
 * Updates host-level shared config (`enabled`, `defaultBotId`, `ownerIds`, group rules)
 * for an installed plugin Bot channel.
 */
suspend fun HostClient.configureBotChannel(
    channelKey: String,
    enabled: Boolean? = null,
    defaultBotId: String? = null,
    clearDefaultBotId: Boolean = false,
    ownerIds: List<String>? = null,
    allowGroupMention: Boolean? = null,
    allowedChatIds: List<String>? = null,
): BotChannelView = call(
    "bots.channelConfigure",
    buildJsonObject {
        put("channelKey", channelKey)
        put(
            "config",
            buildJsonObject {
                if (enabled != null) put("enabled", enabled)
                if (clearDefaultBotId) {
                    put("defaultBotId", JsonNull)
                } else if (defaultBotId != null) {
                    put("defaultBotId", defaultBotId)
                }
                if (ownerIds != null) put("ownerIds", ModelJson.encodeToJsonElement(ownerIds))
                if (allowGroupMention != null) put("allowGroupMention", allowGroupMention)
                if (allowedChatIds != null) put("allowedChatIds", ModelJson.encodeToJsonElement(allowedChatIds))
            },
        )
    },
)

/** Updates a single Bot's binding (`enabled`, `replyMode`, `scope`) for a plugin channel. */
suspend fun HostClient.bindBotChannel(
    botId: String,
    channelKey: String,
    binding: BotChannelBinding,
): BotView = call(
    "bots.channelBind",
    buildJsonObject {
        put("botId", botId)
        put("channelKey", channelKey)
        put(
            "binding",
            buildJsonObject {
                put("enabled", binding.enabled)
                if (binding.replyMode != null) put("replyMode", binding.replyMode)
                if (binding.scope != null) put("scope", ModelJson.encodeToJsonElement(binding.scope))
            },
        )
    },
)

/** Runs the channel plugin's `botChannel.test` hook to verify its configured credentials. */
suspend fun HostClient.testBotChannel(channelKey: String): BotChannelTestResult = call(
    "bots.channelTest",
    buildJsonObject { put("channelKey", channelKey) },
)

/** Generates a 6-digit `/pair <code>` token shared across all Bots using this channel plugin. */
suspend fun HostClient.startBotChannelPairing(channelKey: String): BotPairingCode = call(
    "bots.channelPairStart",
    buildJsonObject { put("channelKey", channelKey) },
)

/**
 * Reads a custom uploaded Bot avatar as a data URL (`data:image/...;base64,...`).
 * Returns null on older hosts or when the Bot has no custom uploaded image.
 */
suspend fun HostClient.readBotAvatar(botId: String): String? = try {
    val raw = channel.request("bots.readAvatar", buildJsonObject { put("botId", botId) })
    if (raw == null || raw is JsonNull) null else (raw as? JsonObject)?.str("dataUrl")
} catch (e: HostRpcException) {
    if (e.isMethodUnavailable) null else throw e
}
