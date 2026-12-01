package sh.kettu.android.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.kettu.android.ui.composer.formatAttachmentBatchError
import sh.kettu.android.ui.composer.planAttachmentBatch
import sh.kettu.android.ui.composer.splitModelChoice
import sh.kettu.android.ui.session.createImageThumbnailDataUrl
import sh.kettu.kit.client.addAttachment
import sh.kettu.kit.client.removeAttachment
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.Attachment
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.ConfigOption
import sh.kettu.kit.model.ConfigValue
import sh.kettu.kit.model.ContentRef
import sh.kettu.kit.model.UserContent

/**
 * Resolves the config options displayed in a Bot conversation's model picker.
 *
 * When the Bot already has an active main session with live [sessionOptions], those session
 * options are returned directly so per-conversation model switches reflect the session state.
 * Before the main session is created (or before its snapshot arrives), options are derived from
 * [agentOptions] using the Bot's configured default model/effort overlaid with any local
 * [preSessionPicks] chosen for this conversation without mutating global Bot settings.
 */
internal fun resolveBotComposerOptions(
    bot: BotView,
    sessionOptions: List<ConfigOption>,
    agentOptions: List<AgentOptions>,
    preSessionPicks: Map<String, ConfigValue> = emptyMap(),
): List<ConfigOption> {
    if (sessionOptions.isNotEmpty()) {
        return sessionOptions.filterNot { it.category == ConfigOption.Category.MODE }
    }
    val entry = agentOptions.firstOrNull { it.agentId == bot.agentId } ?: return emptyList()
    val picks = LinkedHashMap<String, ConfigValue>()

    val modelOption = entry.config.firstOrNull {
        it.category == ConfigOption.Category.MODEL && !it.isBoolean
    }
    val botModel = bot.model?.takeIf { it.isNotBlank() }
    if (botModel != null && modelOption != null) {
        picks[modelOption.id] = ConfigValue.Text(botModel)
    }

    val pickedModel = modelOption?.id?.let { (preSessionPicks[it] as? ConfigValue.Text)?.value }
        ?.takeIf { it.isNotBlank() }
    val effectiveModel = pickedModel
        ?: botModel
        ?: (modelOption?.value as? ConfigValue.Text)?.value

    val baseEffortOption = entry.config.firstOrNull {
        it.category == ConfigOption.Category.THOUGHT_LEVEL && !it.isBoolean
    }
    val modelEffortOption = effectiveModel?.let { entry.levels?.get(it) } ?: baseEffortOption

    val botEffort = bot.effort?.takeIf { it.isNotBlank() }
    if (botEffort != null && modelEffortOption != null) {
        val candidate = ConfigValue.Text(botEffort)
        if (modelEffortOption.takes(candidate)) {
            picks[modelEffortOption.id] = candidate
            if (baseEffortOption != null && baseEffortOption.id != modelEffortOption.id) {
                picks[baseEffortOption.id] = candidate
            }
        }
    }

    for ((id, value) in preSessionPicks) {
        val isEffortPick = id == baseEffortOption?.id || id == modelEffortOption?.id
        if (isEffortPick && modelEffortOption != null && !modelEffortOption.takes(value)) {
            continue
        }
        picks[id] = value
    }

    return entry.startConfig(picks).filter { option ->
        option.category == ConfigOption.Category.MODEL ||
            option.category == ConfigOption.Category.MODEL_CONFIG ||
            option.category == ConfigOption.Category.THOUGHT_LEVEL ||
            option.isSpeedSelect ||
            option.isBoolean
    }
}

/**
 * Formats the active model label shown inside the Bot composer's model trigger pill.
 * Falls back gracefully to the Bot's configured model or agent name when options have not loaded
 * or the computer is offline.
 */
internal fun resolveBotActiveModelLabel(
    bot: BotView,
    options: List<ConfigOption>,
    agentDisplayName: String?,
): String {
    val modelOption = options.firstOrNull {
        it.category == ConfigOption.Category.MODEL && !it.isBoolean
    }
    if (modelOption != null) {
        val curVal = (modelOption.value as? ConfigValue.Text)?.value
        val choice = modelOption.choices?.firstOrNull { it.value == curVal }
        val resolved = if (choice != null) splitModelChoice(choice).first else modelOption.valueName
        if (resolved.isNotBlank()) return resolved
    }
    return bot.model?.takeIf { it.isNotBlank() }
        ?: agentDisplayName?.takeIf { it.isNotBlank() }
        ?: bot.agentId
}

/** Local composer state held for a Bot conversation before its first main session exists. */
data class BotPreSessionState(
    val draft: String = "",
    val attachments: List<Attachment> = emptyList(),
    val uploading: Int = 0,
    val attachmentErrors: List<String> = emptyList(),
    val preSessionPicks: Map<String, ConfigValue> = emptyMap(),
    val sending: Boolean = false,
) {
    /** True when the composer holds text or at least one uploaded attachment ready to send. */
    val hasPayload: Boolean
        get() = draft.isNotBlank() || attachments.isNotEmpty()
}

/**
 * State controller for a Bot conversation's first-message composer (before `bot.mainSessionId`
 * exists): manages multi-select attachment uploads, per-item removal, validation error notices,
 * temporary per-conversation model overrides, and `bots.sendMain` dispatch.
 *
 * Once `bot.mainSessionId` is created, `BotChatScreen` delegates composer text, attachments, and
 * model selection directly to the backing `SessionModel` so all session semantics match iOS and
 * Desktop. Neither path ever mutates the Bot's global configuration (`bots.update`).
 */
class BotComposerController(
    val botId: String,
    private val host: HostModel,
) {
    private val scope = CoroutineScope(SupervisorJob() + host.dispatcher)
    private val _state = MutableStateFlow(BotPreSessionState())
    val state: StateFlow<BotPreSessionState> = _state.asStateFlow()

    fun updateDraft(text: String) {
        _state.update { it.copy(draft = text) }
    }

    fun dismissAttachmentErrors() {
        _state.update { it.copy(attachmentErrors = emptyList()) }
    }

    /**
     * Stages a temporary model or model-option override for the upcoming Bot conversation without
     * overwriting the Bot's global default configuration.
     */
    fun pickPreSessionOption(
        optionId: String,
        value: ConfigValue,
        agentId: String,
        agentOptions: List<AgentOptions>,
    ) {
        _state.update { cur ->
            val next = LinkedHashMap(cur.preSessionPicks)
            next[optionId] = value

            val entry = agentOptions.firstOrNull { it.agentId == agentId }
            val modelOpt = entry?.config?.firstOrNull {
                it.category == ConfigOption.Category.MODEL && !it.isBoolean
            }
            if (modelOpt != null && optionId == modelOpt.id && value is ConfigValue.Text) {
                val baseEffort = entry.config.firstOrNull {
                    it.category == ConfigOption.Category.THOUGHT_LEVEL && !it.isBoolean
                }
                val nextEffort = entry.levels?.get(value.value) ?: baseEffort
                val effortIds = setOfNotNull(baseEffort?.id, nextEffort?.id)
                for (eid in effortIds) {
                    val existing = next[eid] ?: continue
                    if (nextEffort != null && !nextEffort.takes(existing)) {
                        next.remove(eid)
                    }
                }
            }
            cur.copy(preSessionPicks = next)
        }
    }

    /**
     * Uploads a multi-selected batch of images or files sequentially for the Bot's first message.
     * Enforces the per-message attachment cap and keeps valid items if part of the batch fails.
     */
    fun attachBatch(
        loads: List<suspend () -> Triple<ByteArray, String, String>>,
        onAdded: () -> Unit = {},
    ) {
        if (loads.isEmpty()) return
        if (!host.isOnline) {
            val offlineMsg = KettuStrings.t("Computer is offline")
            _state.update { it.copy(attachmentErrors = listOf(offlineMsg)) }
            host.reportActionError(offlineMsg)
            return
        }
        val cur = _state.value
        val plan = planAttachmentBatch(
            picked = loads,
            existingCount = cur.attachments.size,
            uploadingCount = cur.uploading,
        )
        val initialErrors = listOfNotNull(plan.limitMessage)
        if (plan.accepted.isEmpty()) {
            if (initialErrors.isNotEmpty()) {
                _state.update { it.copy(attachmentErrors = initialErrors) }
                host.reportActionError(formatAttachmentBatchError(initialErrors))
            }
            return
        }
        _state.update {
            it.copy(
                uploading = it.uploading + plan.accepted.size,
                attachmentErrors = initialErrors,
            )
        }
        scope.launch {
            var left = plan.accepted.size
            var addedCount = 0
            val errors = initialErrors.toMutableList()
            try {
                for (load in plan.accepted) {
                    val failure = uploadSingle(load)
                    if (failure == null) {
                        addedCount += 1
                    } else {
                        errors += failure
                    }
                    left -= 1
                    _state.update { it.copy(uploading = (it.uploading - 1).coerceAtLeast(0)) }
                }
            } finally {
                if (left > 0) {
                    _state.update { it.copy(uploading = (it.uploading - left).coerceAtLeast(0)) }
                }
            }
            if (addedCount > 0) {
                onAdded()
            }
            if (errors.isNotEmpty()) {
                val distinctErrors = errors.distinct()
                _state.update { it.copy(attachmentErrors = distinctErrors) }
                host.reportActionError(formatAttachmentBatchError(distinctErrors))
            }
        }
    }

    private suspend fun uploadSingle(load: suspend () -> Triple<ByteArray, String, String>): String? =
        try {
            val (bytes, mimeType, name) = load()
            val thumb = if (host.dispatcher == Dispatchers.Unconfined) {
                createImageThumbnailDataUrl(bytes, mimeType)
            } else {
                withContext(Dispatchers.Default) { createImageThumbnailDataUrl(bytes, mimeType) }
            }
            val record = host.client.addAttachment(bytes = bytes, mimeType = mimeType, name = name, thumb = thumb)
            _state.update { it.copy(attachments = it.attachments + record) }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            e.message?.takeIf { it.isNotBlank() } ?: KettuStrings.t("Failed to upload attachment")
        }

    /** Removes a single uploaded pre-session attachment locally and on the host. */
    fun removeAttachment(id: String) {
        _state.update { cur -> cur.copy(attachments = cur.attachments.filterNot { it.id == id }) }
        scope.launch { runCatching { host.client.removeAttachment(id) } }
    }

    /**
     * Sends the Bot's opening message (text, attachments, or both) via `bots.sendMain`.
     * Any temporary model options picked prior to sending are applied to the newly created main
     * session via `sessions.setConfigOption` without touching the Bot's global configuration.
     */
    fun sendFirstMessage(
        onSuccess: (sessionId: String) -> Unit = {},
        onFailure: (String) -> Unit = {},
    ) {
        val cur = _state.value
        if (!cur.hasPayload || cur.sending || cur.uploading > 0) return
        if (!host.isOnline) {
            onFailure(KettuStrings.t("Computer is offline"))
            return
        }

        val trimmed = cur.draft.trim()
        val savedDraft = cur.draft
        val savedAttachments = cur.attachments
        val savedPicks = cur.preSessionPicks
        val content = buildList {
            if (trimmed.isNotEmpty()) add(UserContent.Text(trimmed))
            savedAttachments.forEach { add(UserContent.Ref(ContentRef.AttachmentRef(it))) }
        }

        _state.update {
            it.copy(
                draft = "",
                attachments = emptyList(),
                attachmentErrors = emptyList(),
                sending = true,
            )
        }

        scope.launch {
            host.sendBotMain(botId = botId, text = trimmed, content = content)
                .onSuccess { result ->
                    _state.update { it.copy(sending = false, preSessionPicks = emptyMap()) }
                    if (savedPicks.isNotEmpty()) {
                        val sessionModel = host.sessionModel(result.sessionId)
                        savedPicks.forEach { (optId, value) ->
                            sessionModel.setConfigOption(optId, value)
                        }
                    }
                    onSuccess(result.sessionId)
                }
                .onFailure { err ->
                    _state.update { latest ->
                        val restoreDraft = if (latest.draft.isEmpty()) savedDraft else latest.draft
                        val restoreAttachments = if (latest.attachments.isEmpty()) {
                            savedAttachments
                        } else {
                            (savedAttachments + latest.attachments).distinctBy { it.id }
                        }
                        latest.copy(
                            draft = restoreDraft,
                            attachments = restoreAttachments,
                            sending = false,
                        )
                    }
                    onFailure(err.message ?: KettuStrings.t("Failed to send message"))
                }
        }
    }

    /** Cleans up any unsent uploaded attachments on the host and cancels in-flight coroutines. */
    fun dispose() {
        val unsentIds = _state.value.attachments.map { it.id }
        _state.update { it.copy(attachments = emptyList()) }
        if (unsentIds.isNotEmpty()) {
            val cleanupScope = CoroutineScope(SupervisorJob() + host.dispatcher)
            cleanupScope.launch {
                unsentIds.forEach { id -> runCatching { host.client.removeAttachment(id) } }
                cleanupScope.cancel()
            }
        }
        scope.cancel()
    }
}
