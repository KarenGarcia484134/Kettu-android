package sh.kettu.android.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.kit.account.DaemonDelegationMode
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.MobileDeviceClient
import sh.kettu.kit.client.SessionListDelta
import sh.kettu.kit.client.TerminalClient
import sh.kettu.kit.client.archiveDoneBotRequests
import sh.kettu.kit.client.bindBotChannel
import sh.kettu.kit.client.botChannelsList
import sh.kettu.kit.client.botTargets
import sh.kettu.kit.client.bots
import sh.kettu.kit.client.cancelBotRequest
import sh.kettu.kit.client.cancelUpdate
import sh.kettu.kit.client.checkForUpdate
import sh.kettu.kit.client.configureBotChannel
import sh.kettu.kit.client.confirmUpdate
import sh.kettu.kit.client.createBot
import sh.kettu.kit.client.deleteBot
import sh.kettu.kit.client.detachBotSession
import sh.kettu.kit.client.dismissUpdate
import sh.kettu.kit.client.downloadUpdate
import sh.kettu.kit.client.hostDetails
import sh.kettu.kit.client.readBotAvatar
import sh.kettu.kit.client.restartToUpdate
import sh.kettu.kit.client.retryPendingBotRequest
import sh.kettu.kit.client.sendBotMain
import sh.kettu.kit.client.setBotPaused
import sh.kettu.kit.client.startBotChannelPairing
import sh.kettu.kit.client.tasks
import sh.kettu.kit.client.testBotChannel
import sh.kettu.kit.client.unwatchLoad
import sh.kettu.kit.client.updateBot
import sh.kettu.kit.client.updateProject
import sh.kettu.kit.client.updateProjectIcon
import sh.kettu.kit.client.updateStatus
import sh.kettu.kit.client.watchLoad
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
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
import sh.kettu.kit.model.CachedThread
import sh.kettu.kit.model.DeviceCache
import sh.kettu.kit.model.DraftStore
import sh.kettu.kit.model.FieldPatch
import sh.kettu.kit.model.HostAdminEvent
import sh.kettu.kit.model.HostCache
import sh.kettu.kit.model.HostDetails
import sh.kettu.kit.model.HostEventMessage
import sh.kettu.kit.model.HostLoad
import sh.kettu.kit.model.HostLoadProtocol
import sh.kettu.kit.model.HostUpdateStatus
import sh.kettu.kit.model.HostUpdateTracker
import sh.kettu.kit.model.LiveLoad
import sh.kettu.kit.model.OpenRequests
import sh.kettu.kit.model.PlanLimit
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.ProjectIcon
import sh.kettu.kit.model.SessionDraft
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.ThreadState
import sh.kettu.kit.model.UpdateConfirmationAction
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.model.filterActiveUserSessions
import sh.kettu.kit.model.filterArchivedSessions
import sh.kettu.kit.model.filterVisibleSessions
import sh.kettu.kit.model.isSessionArchived
import sh.kettu.kit.push.HostAttention
import sh.kettu.kit.push.NotificationChoices
import sh.kettu.kit.remote.ChannelMessage
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.ConnectionFailure
import sh.kettu.kit.remote.ConnectionState
import sh.kettu.kit.remote.DirectAddress
import sh.kettu.kit.remote.HostReach
import sh.kettu.kit.remote.HostRelay
import sh.kettu.kit.remote.HostRelayPreference
import sh.kettu.kit.remote.KnownHost
import sh.kettu.kit.remote.OwnRelay
import sh.kettu.kit.remote.OwnRelayEndpoint
import sh.kettu.kit.remote.Relay
import sh.kettu.kit.remote.RelayProblem
import sh.kettu.kit.remote.RelayRegionService
import sh.kettu.kit.remote.RemoteChannel
import sh.kettu.kit.remote.SESSION_LIST_DELTA_FEATURE

/** 电脑列表与管理入口展示的更新实时徽标。 */
data class HostUpdateBadge(
    val label: String,
    val tone: Tone,
) {
    enum class Tone { Blue, Fox }
}

/** 单台已配对电脑的响应式 UI 状态快照。 */
data class HostUiState(
    val id: String,
    val name: String,
    val platform: String? = null,
    val version: String? = null,
    val deviceName: String? = null,
    val accountId: String? = null,
    val linkVisual: HostLinkVisual = HostLinkVisual.Offline,
    val reach: HostReach? = null,
    val reachLabel: String = "",
    /** Own relay origin when the computer configures a host-run relay; null when none. */
    val ownRelay: String? = null,
    /** Short display name (host or host:port) for the own relay; null when none. */
    val ownRelayName: String? = null,
    /** Whether the configured owner-hosted relay endpoint carries a TLS SPKI certificate pin. */
    val ownRelayPinned: Boolean = false,
    /** Whether this host can also be reached through official Kettu relays. */
    val usesKettuRelay: Boolean = true,
    /** Whether the official relay can currently be used for this host (host supports + account signed in + toggle on). */
    val officialRelayActive: Boolean = usesKettuRelay,
    /** Per-host relay route preference (auto, own, or official). */
    val relayRoutePreference: HostRelayPreference = HostRelayPreference.AUTO,
    /** Direct LAN/VPN addresses last reported by this host. */
    val directAddresses: List<DirectAddress> = emptyList(),
    /** 最近一次连接失败或离线时的中继归因。 */
    val missedProblem: RelayProblem? = null,
    /** Structured failure reason for the latest failed connection/reconnection attempt. */
    val failureReason: ConnectionFailure? = null,
    /** 主机主动关闭连接时的终止原因（如已移除、需升级版本等）。 */
    val closingReason: ClosingReason? = null,
    val lastOnlineMs: Long? = null,
    val retryAttempt: Int = 0,
    val retryUntilMs: Long = 0L,
    val terminalAllowed: Boolean = false,
    val updateReadyVersion: String? = null,
    /** 主机 `host.info` 详情与能力标记（含 `updates`、`remoteUpdateFlow` 等）。 */
    val hostDetails: HostDetails? = null,
    /** 远程更新全生命周期客户端状态机（含瞬时操作态、跨断连重启会话与升级完成提示）。 */
    val updateTracker: HostUpdateTracker = HostUpdateTracker(),
    val load: HostLoad? = null,
    val liveLoad: LiveLoad? = null,
    val sessions: List<SessionSummary> = emptyList(),
    val tasks: List<TaskSummary> = emptyList(),
    val bots: List<BotView> = emptyList(),
    val botRequests: List<BotRequest> = emptyList(),
    val botChannels: List<BotChannelView> = emptyList(),
    val botTargets: List<BotHostTarget> = emptyList(),
    val projects: List<Project> = emptyList(),
    val agents: List<AgentStatus> = emptyList(),
    val agentOptions: List<AgentOptions> = emptyList(),
    /** Connection-scoped prepared session used by New Session to discover live model options. */
    val prepared: SessionSummary? = null,
    /** Increments on each fresh online connection so screens can re-open prepared sessions. */
    val connectionEpoch: Long = 0L,
    val openRequests: List<OpenRequests> = emptyList(),
    val planLimits: List<PlanLimit> = emptyList(),
    val loaded: Boolean = false,
    val actionError: String? = null,
) {
    /** True when both an official Kettu relay and an owner-hosted relay are available for this host. */
    val hasDualRelay: Boolean
        get() = ownRelay != null && usesKettuRelay

    /** Current direct LAN/VPN address if connected directly, or the first saved direct address. */
    val primaryDirectAddress: DirectAddress?
        get() = (reach as? HostReach.Direct)?.address ?: directAddresses.firstOrNull()

    /** Looks up a project's custom icon by its primary folder path, or null for the default folder. */
    fun projectIcon(path: String?): ProjectIcon? {
        if (path.isNullOrBlank()) return null
        return projects.firstOrNull { it.path == path }?.icon
    }
    /** 主机最近一次上报的更新状态。 */
    val updateStatus: HostUpdateStatus?
        get() = updateTracker.status

    /** 正在提交中的远程更新操作（用于点击瞬间提供加载反馈）。 */
    val pendingUpdateAction: HostUpdateTracker.PendingAction?
        get() = updateTracker.pendingAction

    /** 重启安装更新期间的跨断连会话。 */
    val updateRestartSession: HostUpdateTracker.RestartSession?
        get() = updateTracker.restartSession

    /** 重启重连后确认版本号升级的一次性完成提示。 */
    val completedUpdate: HostUpdateTracker.CompletedUpdate?
        get() = updateTracker.completedUpdate

    /** 当前是否正处于更新重启安装流程中。 */
    val isRestartingForUpdate: Boolean
        get() = updateTracker.isRestarting

    /** 当前是否处于尚未超时的更新重启安装流程中（超时后恢复常规断连判定）。 */
    fun isActivelyRestartingForUpdate(nowMs: Long = System.currentTimeMillis()): Boolean =
        updateTracker.isRestarting && !updateTracker.isRestartTimedOut(nowMs)

    /** 主机是否支持新版远程更新生命周期与时机确认协议（旧版主机回退本地兼容逻辑）。 */
    val supportsRemoteUpdateFlow: Boolean
        get() = hostDetails?.remoteUpdateFlow == true || updateStatus?.phase != null

    /** 主机当前展示版本号（优先取最新 `host.info` 或 `updates.status` 返回值）。 */
    val effectiveVersion: String?
        get() = hostDetails?.version ?: updateStatus?.current ?: version

    /** 对外展示的连接状态灯：更新重启预期断连期间柔和展示为重连中，不误报红色失败或离线。 */
    fun effectiveLinkVisual(nowMs: Long = System.currentTimeMillis()): HostLinkVisual =
        if (linkVisual != HostLinkVisual.Online && isActivelyRestartingForUpdate(nowMs)) {
            HostLinkVisual.Reconnecting
        } else {
            linkVisual
        }

    /** 电脑列表与仪表盘管理入口展示的 Kettu 更新实时徽标。 */
    fun updateBadge(): HostUpdateBadge? {
        if (isRestartingForUpdate) {
            return HostUpdateBadge(KettuStrings.t("Restarting…"), HostUpdateBadge.Tone.Blue)
        }
        val status = updateStatus ?: return updateReadyVersion?.takeIf { it.isNotBlank() }?.let {
            HostUpdateBadge(KettuStrings.t("Update ready"), HostUpdateBadge.Tone.Blue)
        }
        val readyNotDismissed = (status.state as? HostUpdateStatus.State.Ready)
            ?.let { it.version.isNotEmpty() && status.dismissed != it.version } == true
        val availableNotDismissed = (status.state as? HostUpdateStatus.State.Available)
            ?.let { it.version.isNotEmpty() && status.dismissed != it.version } == true
        return when (status.effectivePhase) {
            HostUpdateStatus.Phase.AwaitingHostConfirmation ->
                HostUpdateBadge(KettuStrings.t("Confirm on computer"), HostUpdateBadge.Tone.Fox)
            HostUpdateStatus.Phase.AwaitingConfirmation ->
                HostUpdateBadge(KettuStrings.t("Confirm update"), HostUpdateBadge.Tone.Fox)
            HostUpdateStatus.Phase.WaitingForIdle ->
                HostUpdateBadge(KettuStrings.t("Waiting to restart"), HostUpdateBadge.Tone.Blue)
            HostUpdateStatus.Phase.Downloading ->
                HostUpdateBadge(KettuStrings.t("Downloading"), HostUpdateBadge.Tone.Blue)
            HostUpdateStatus.Phase.Accepted, HostUpdateStatus.Phase.Moving ->
                HostUpdateBadge(KettuStrings.t("Updating…"), HostUpdateBadge.Tone.Blue)
            HostUpdateStatus.Phase.Ready ->
                if (readyNotDismissed) HostUpdateBadge(KettuStrings.t("Update ready"), HostUpdateBadge.Tone.Blue) else null
            HostUpdateStatus.Phase.Available ->
                if (availableNotDismissed) HostUpdateBadge(KettuStrings.t("Update"), HostUpdateBadge.Tone.Blue) else null
            else -> when {
                readyNotDismissed -> HostUpdateBadge(KettuStrings.t("Update ready"), HostUpdateBadge.Tone.Blue)
                availableNotDismissed -> HostUpdateBadge(KettuStrings.t("Update"), HostUpdateBadge.Tone.Blue)
                else -> null
            }
        }
    }
    /** 当前快照下的会话 ID 索引表，用于高效递归检测祖先归档状态。 */
    private val sessionsById: Map<String, SessionSummary> by lazy(LazyThreadSafetyMode.NONE) {
        sessions.associateBy { it.id }
    }

    /** 判断指定会话自身或其任一祖先是否已归档（桌面端整树归档仅在父会话记录 `archivedAt`）。 */
    fun isSessionArchived(sessionId: String): Boolean =
        isSessionArchived(sessionsById, sessionId)

    /** 默认会话列表展示的顶层未归档会话（排除已归档、祖先已归档、预热会话及 Routine/Task）。 */
    val visibleSessions: List<SessionSummary>
        get() = filterVisibleSessions(sessionsById)

    /** 全部活跃的用户发起会话（包含未随父归档的子会话，排除预热会话与 Subagent/Routine/Task）。 */
    val activeUserSessions: List<SessionSummary>
        get() = filterActiveUserSessions(sessionsById)

    /** 归档会话页展示的会话列表（按归档时间降序，排除 Subagent 与随父一并隐藏的子会话）。 */
    val archivedSessions: List<SessionSummary>
        get() = filterArchivedSessions(sessionsById)

    /** 处于活跃等待用户回答的请求总数（排除自身或祖先已归档及预热会话）。 */
    val waitingCount: Int
        get() = sessions.filter { it.prepared == null && !isSessionArchived(it.id) }.sumOf { it.permissionCount }

    /** 正在运行（且不含等你的）活跃会话数（排除自身或祖先已归档及预热会话）。 */
    val runningCount: Int
        get() = sessions.count {
            it.status.isRunning && it.permissionCount == 0 && it.prepared == null && !isSessionArchived(it.id)
        }

    /** 当前是否正在经由直连接入。 */
    val isDirectReach: Boolean
        get() = reach is HostReach.Direct

    /**
     * Formats the detailed host connection subtitle using the active UI locale and verified signed
     * relay [regionSnapshot].
     */
    fun displayReachLabel(
        regionSnapshot: RelayRegionService.Snapshot = RelayRegionService.Snapshot(),
        main: String = Relay.MAIN,
    ): String = RelayDisplay.formatHostReachLabel(
        hostUi = this,
        snapshot = regionSnapshot,
        main = main,
    )

    /**
     * Formats the compact host connection label for You -> Computers and Connection -> Each computer
     * now, resolving signed relay regions (including pinned bare-IP nodes) by localized region name.
     */
    fun displayConnectionShort(
        regionSnapshot: RelayRegionService.Snapshot = RelayRegionService.Snapshot(),
        main: String = Relay.MAIN,
    ): String = RelayDisplay.formatHostReachShort(
        hostUi = this,
        snapshot = regionSnapshot,
        main = main,
    )

    /** Whether tapping Retry can attempt a reconnection (false while online or permanently forgotten). */
    val canRetry: Boolean
        get() = linkVisual != HostLinkVisual.Online && closingReason?.forgetsDevice != true

    /**
     * Produces a clear, specific explanation when the computer is offline or reconnection fails.
     */
    fun displayNotice(): String? {
        if (linkVisual != HostLinkVisual.Online && isActivelyRestartingForUpdate()) {
            return KettuStrings.t("Restarting to install update…")
        }
        when (closingReason) {
            ClosingReason.REMOVED -> return KettuStrings.t("Removed on this computer")
            ClosingReason.REJECTED -> return KettuStrings.t("Pairing was declined on this computer")
            ClosingReason.UPDATE_CLIENT -> return KettuStrings.t("Update Kettu on this device to connect")
            ClosingReason.UPDATE_HOST -> return KettuStrings.t("Update Kettu on this computer to connect")
            ClosingReason.REMOTE_OFF -> return KettuStrings.t("Remote access is off on this computer")
            ClosingReason.OTHER_ACCOUNT -> return KettuStrings.t("Signed in to another Kettu account")
            ClosingReason.STOPPING -> return KettuStrings.t("Kettu is restarting on this computer")
            ClosingReason.UNAVAILABLE -> return KettuStrings.t("Kettu on this computer is temporarily unavailable")
            ClosingReason.INVALID -> return KettuStrings.t("Connection rejected by this computer")
            null -> Unit
        }
        val ownName = ownRelayName
        when (failureReason) {
            ConnectionFailure.TOKEN_REFRESH_FAILED ->
                return KettuStrings.t("Couldn't refresh account session. Check your network and try again.")
            ConnectionFailure.RELAY_DISABLED ->
                return KettuStrings.t("Kettu relay is off. Connect to the same network or turn Relay back on.")
            ConnectionFailure.RELAY_TOO_MANY ->
                return KettuStrings.t("Too many active connections on the relay. Try again shortly.")
            ConnectionFailure.RELAY_TIMEOUT ->
                return KettuStrings.t("Relay connection timed out. Check your network and try again.")
            ConnectionFailure.TLS_PIN_MISMATCH ->
                return if (ownName != null) {
                    KettuStrings.tf("Certificate fingerprint mismatch for %@", ownName)
                } else {
                    KettuStrings.t("Relay certificate fingerprint mismatch")
                }
            ConnectionFailure.HANDSHAKE_REFUSED ->
                return KettuStrings.t("Handshake refused by this computer. Pair this device again if it was reset.")
            ConnectionFailure.WELCOME_TIMEOUT ->
                return KettuStrings.t("Connection dropped before this computer responded")
            ConnectionFailure.DIRECT_UNREACHABLE ->
                return KettuStrings.t("Can't reach this computer on your local network")
            ConnectionFailure.NO_ROUTES ->
                return KettuStrings.t("No network address or relay saved for this computer")
            ConnectionFailure.RELAY_UNREACHABLE, null -> Unit
        }
        val problem = missedProblem ?: (reach as? HostReach.Missed)?.relay
        if (!officialRelayActive && ownName != null) {
            return when (problem) {
                RelayProblem.HOST_OFFLINE -> KettuStrings.tf("This computer isn't connected to %@", ownName)
                RelayProblem.UNREACHABLE, RelayProblem.WRONG_ACCOUNT, RelayProblem.SIGNED_OUT ->
                    KettuStrings.tf("Can't reach %@", ownName)
                null -> if (linkVisual == HostLinkVisual.Offline) {
                    KettuStrings.tf("This computer isn't connected to %@", ownName)
                } else {
                    null
                }
            }
        }
        return when (problem) {
            RelayProblem.SIGNED_OUT -> KettuStrings.t("Sign in to connect away from your network")
            RelayProblem.WRONG_ACCOUNT -> KettuStrings.t("Signed in to another Kettu account")
            RelayProblem.HOST_OFFLINE -> KettuStrings.t("This computer isn't signed in to the relay")
            RelayProblem.UNREACHABLE -> KettuStrings.t("Can't reach the relay")
            null -> null
        }
    }
}

/**
 * 单台 Kettu 主机的运行时控制器（1:1 复刻 iOS HostModel.swift）。
 * 封装加密通道 `RemoteChannel`（或测试 `FixtureChannel`）、`HostClient`、离线缓存、会话状态池与实时负载轮询。
 */
class HostModel(
    val knownHost: KnownHost,
    val channel: HostChannel,
    private val deviceCache: DeviceCache?,
    var app: AppModel? = null,
    internal val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val drafts: DraftStore? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    /** 持续在线期间回前台跳过冗余全量刷新的保鲜窗口（毫秒，默认 5 分钟）。 */
    private val foregroundRefreshIntervalMs: Long = FOREGROUND_REFRESH_STALE_MS,
    /** 测试注入的设备 ID 覆盖值（真实运行环境自动取 `remote?.ownDeviceId`）。 */
    private val deviceIdOverride: String? = null,
) {
    companion object {
        internal const val FOREGROUND_REFRESH_STALE_MS = 5 * 60_000L
        internal const val MAX_RETAINED_SESSION_MODELS = 6
        internal const val MAX_RESIDENT_OFFSCREEN_THREADS = 4
        internal const val STALE_SESSION_TTL_MS = 3 * 60_000L

        private fun isExpectedRestartDisconnect(error: HostRpcException): Boolean =
            error.code == "offline" || error.code == "host_restarted"
    }

    val id: String = knownHost.id
    val remote: RemoteChannel? = channel as? RemoteChannel
    val client = HostClient(channel)
    val terminals = TerminalClient(channel)
    val devices = MobileDeviceClient(channel)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val hostCache = HostCache()
    private val sessionModels = LinkedHashMap<String, SessionModel>()
    private val shownSessionIds = LinkedHashSet<String>()
    private var lastReportedShownIds: List<String>? = null
    private var isAppForeground = true
    private val refreshMutex = Mutex()
    private var refreshJob: Job? = null
    private var refreshPending = false
    private var updateAdminRefreshJob: Job? = null
    private val daemonBackfillMutex = Mutex()
    private var daemonBackfillJob: Job? = null
    private var daemonBackfillAttempts = 0
    private var daemonBackfillLimitHit = false
    private var listEventRevision = 0L
    /** 已同步到的主机 `sessions.list` 修订号（支持 `session-list-delta` 时用于增量拉取；清空/移除时重置为 null）。 */
    internal var sessionsRevision: Long? = null
        private set
    private var hasLiveLists = false
    private var lastListsSyncAtMs = 0L
    private var stayedOnlineSinceSync = false
    private var resuming = false
    private var loadWatchCount = 0
    private var loadRenewJob: Job? = null
    private var savesDrafts = true
    private var notificationChoices: NotificationChoices? = null
    private var notificationChoicesPreloadJob: Job? = null
    /** Target key (`hostId\nagentId\nprojectPath`) associated with the held prepared session. */
    private var preparedKey: String? = null
    /** Reference counts of screens currently claiming a prepared session per target key. */
    private val preparedClaims = HashMap<String, Int>()

    /** Callback notified whenever a fresh [HostUpdateStatus] arrives, used by fleet updates. */
    @Volatile
    var onUpdateStatusChanged: ((HostUpdateStatus) -> Unit)? = null

    /** 本设备在当前主机上的稳定设备标识（由设备静态公钥派生，非远程通道时为 null）。 */
    internal val ownDeviceId: String?
        get() = deviceIdOverride ?: remote?.ownDeviceId

    /** 最新已知主机信息（随远程通道 welcome 与运行时 relay/改名事件实时更新，替代静态构造入参）。 */
    val currentKnownHost: KnownHost
        get() = remote?.host ?: knownHost

    /** Relay host ID used for matching multi-host discovery pairing groups, or null if direct-only. */
    val relayId: String?
        get() = currentKnownHost.relay?.id

    private fun currentRelayMain(): String =
        app?.regions?.main ?: Relay.MAIN

    private fun usesOfficialRelay(relay: HostRelay?, main: String): Boolean =
        relay != null && relay.officialUrls(main).isNotEmpty()

    /** Owner-hosted relay endpoint configured on this computer, if any. */
    val ownRelayEndpoint: OwnRelayEndpoint?
        get() = currentKnownHost.relay?.ownEndpoint(currentRelayMain())

    /** True when this host uses an owner-hosted relay exclusively (no official relay URLs). */
    val isOwnRelay: Boolean
        get() = currentKnownHost.relay?.isOwn(currentRelayMain()) == true

    private val initialOwnEndpoint: OwnRelayEndpoint? = ownRelayEndpoint
    private val initialOwnOrigin: String? = initialOwnEndpoint?.url
    private val initialUsesKettu: Boolean = usesOfficialRelay(currentKnownHost.relay, currentRelayMain())

    private fun computeOfficialRelayActive(usesKettu: Boolean): Boolean {
        val currentApp = app ?: return usesKettu
        val signedIn = currentApp.account.status.value is sh.kettu.kit.account.AccountStatus.SignedIn
        val ui = currentApp.state.value
        return usesKettu && signedIn && !ui.localMode && ui.relayEnabled
    }

    /** Updates this computer's per-host relay route preference (auto, own, or official). */
    fun setRelayRoutePreference(preference: HostRelayPreference) {
        _state.update { it.copy(relayRoutePreference = preference) }
        remote?.setRelayRoutePreference(preference)
    }

    /** Recomputes effective official-relay eligibility when account sign-in or device relay settings change. */
    fun refreshRelayPolicy() {
        val snapshot = currentRegionSnapshot()
        val main = currentRelayMain()
        _state.update { cur ->
            val active = computeOfficialRelayActive(cur.usesKettuRelay)
            if (cur.officialRelayActive == active) return@update cur
            val updated = cur.copy(officialRelayActive = active)
            updated.copy(reachLabel = updated.displayReachLabel(snapshot, main))
        }
    }

    private val _state = MutableStateFlow(
        HostUiState(
            id = knownHost.id,
            name = currentKnownHost.name,
            platform = currentKnownHost.platform,
            version = currentKnownHost.version,
            deviceName = currentKnownHost.deviceName,
            accountId = currentKnownHost.accountId,
            linkVisual = if (remote == null) HostLinkVisual.Online else HostLinkVisual.Connecting,
            reach = remote?.reachState?.value,
            reachLabel = if (remote == null) KettuStrings.t("LAN") else "",
            ownRelay = initialOwnOrigin,
            ownRelayName = initialOwnOrigin?.let { OwnRelay.name(it) },
            ownRelayPinned = !initialOwnEndpoint?.pin.isNullOrBlank(),
            usesKettuRelay = initialUsesKettu,
            officialRelayActive = computeOfficialRelayActive(initialUsesKettu),
            relayRoutePreference = currentKnownHost.relayRoutePreference,
            directAddresses = currentKnownHost.addresses,
        ),
    )
    val state: StateFlow<HostUiState> = _state.asStateFlow()

    /** Answers to this computer's requests, the same whether given in a session, on Home or on a notification. */
    val answers = RequestAnswerer(
        client = client,
        scope = scope,
        mayAllow = { app?.lock?.mayAllow() ?: true },
        computerName = { _state.value.name },
        answered = { sessionId -> app?.notifications?.cancelForSession(id, sessionId) },
        changed = { sessionId, answers -> sessionModels[sessionId]?.applyAnswers(answers) },
    )

    val isOnline: Boolean
        get() = _state.value.linkVisual == HostLinkVisual.Online

    init {
        loadFromOfflineCache()
        observeHostEvents()
        observeRegionSnapshot()
        if (remote != null) {
            observeRemote(remote)
        } else {
            scheduleRefresh()
            scheduleUpdateAdminRefresh()
            app?.onHostConnectedForPairing(this)
        }
    }

    private fun currentRegionSnapshot(): RelayRegionService.Snapshot =
        app?.regionSnapshot?.value ?: RelayRegionService.Snapshot()

    private fun observeRegionSnapshot() {
        val snapshotFlow = app?.regionSnapshot ?: return
        scope.launch {
            snapshotFlow.collect { snapshot ->
                val main = currentRelayMain()
                _state.update { cur ->
                    val nextLabel = cur.displayReachLabel(snapshot, main)
                    if (cur.reachLabel == nextLabel) cur else cur.copy(reachLabel = nextLabel)
                }
            }
        }
    }

    private fun loadFromOfflineCache() {
        val cached = deviceCache?.lists(id) ?: return
        hostCache.loadCached(cached)
        publishCache()
    }

    /**
     * 应用返回前台时触发：恢复底层通道前台保活并重新上报在屏会话；
     * 若连接一直在线未中断且列表数据仍在保鲜窗口内，则跳过冗余的全量 5-RPC 刷新。
     */
    fun onEnterForeground() {
        isAppForeground = true
        remote?.setForeground(true)
        syncShownSessions()
        if (!isOnline) return
        val stale = !hasLiveLists ||
            !stayedOnlineSinceSync ||
            nowMs() - lastListsSyncAtMs >= foregroundRefreshIntervalMs
        if (stale) {
            scheduleRefresh()
        }
        sessionModels.values.toList().forEach { model ->
            runCatching { model.onHostResumed() }
        }
        if (_state.value.updateStatus != null || _state.value.isRestartingForUpdate) {
            scope.launch { refreshUpdateStatus() }
        }
    }

    /** 应用退入后台时触发：切为后台保活节奏、向主机声明当前无在屏会话并裁剪过期会话内存。 */
    fun onEnterBackground() {
        isAppForeground = false
        remote?.setForeground(false)
        syncShownSessions()
        trimOldSessionModels()
    }

    /** 记录会话进入前台屏幕并去重发送 `sessions.show`，防止空闲 Agent 被主机提前释放。 */
    internal fun onSessionShown(sessionId: String) {
        if (shownSessionIds.add(sessionId)) {
            syncShownSessions()
            runCatching { app?.syncWidgetsAndLiveNotifications() }
        }
    }

    /** 记录会话离开屏幕，更新 `sessions.show` 并顺带裁剪超限离线线程内存。 */
    internal fun onSessionHidden(sessionId: String) {
        if (shownSessionIds.remove(sessionId)) {
            syncShownSessions()
            runCatching { app?.syncWidgetsAndLiveNotifications() }
        }
        trimOldSessionModels()
    }

    private fun syncShownSessions() {
        if (!isOnline) return
        val desired = if (isAppForeground) shownSessionIds.toList() else emptyList()
        if (desired == lastReportedShownIds) return
        // 首次上线且当前无在屏会话时主机默认为空集合，无需多发一条空列表 RPC
        if (lastReportedShownIds == null && desired.isEmpty()) {
            lastReportedShownIds = emptyList()
            return
        }
        lastReportedShownIds = desired
        scope.launch { runCatching { client.show(desired) } }
    }

    /** 安排一次去重的后台全量刷新（若已有刷新在途则合并为结束后再刷一轮）。 */
    fun scheduleRefresh() {
        if (refreshJob?.isActive == true) {
            refreshPending = true
            return
        }
        refreshJob = scope.launch {
            do {
                refreshPending = false
                refreshAll()
            } while (refreshPending && isActive)
        }
    }

    private fun applyConnectionState(st: ConnectionState, shouldRefreshIfOnline: Boolean) {
        val visual = when (st) {
            is ConnectionState.Online -> HostLinkVisual.Online
            is ConnectionState.Connecting -> HostLinkVisual.Connecting
            is ConnectionState.Reconnecting -> HostLinkVisual.Reconnecting
            is ConnectionState.Failed -> HostLinkVisual.Failed
            is ConnectionState.Offline -> HostLinkVisual.Offline
        }
        val offlineSince = (st as? ConnectionState.Offline)?.sinceMs
        val failedReason = (st as? ConnectionState.Failed)?.reason
        val failedProblem = (st as? ConnectionState.Failed)?.problem
        val failedDetail = (st as? ConnectionState.Failed)?.failure
        _state.update { cur ->
            val nextClosing = when (st) {
                is ConnectionState.Online,
                is ConnectionState.Connecting,
                is ConnectionState.Offline,
                -> null
                is ConnectionState.Failed -> failedReason
                is ConnectionState.Reconnecting -> cur.closingReason
            }
            val nextProblem = when (st) {
                is ConnectionState.Online,
                is ConnectionState.Connecting,
                -> null
                is ConnectionState.Offline -> RelayProblem.HOST_OFFLINE
                is ConnectionState.Failed -> failedProblem
                is ConnectionState.Reconnecting -> cur.missedProblem
            }
            val nextFailure = when (st) {
                is ConnectionState.Online,
                is ConnectionState.Connecting,
                is ConnectionState.Offline,
                -> null
                is ConnectionState.Failed -> failedDetail
                is ConnectionState.Reconnecting -> cur.failureReason
            }
            val updated = cur.copy(
                linkVisual = visual,
                lastOnlineMs = offlineSince ?: cur.lastOnlineMs,
                closingReason = nextClosing,
                missedProblem = nextProblem,
                failureReason = nextFailure,
            )
            updated.copy(reachLabel = updated.displayReachLabel(currentRegionSnapshot(), currentRelayMain()))
        }
        if (st is ConnectionState.Online) {
            if (shouldRefreshIfOnline) {
                preparedKey = null
                hostCache.clearPrepared()
                _state.update { it.copy(prepared = null, connectionEpoch = it.connectionEpoch + 1L) }
                lastReportedShownIds = null
                scheduleRefresh()
                scheduleUpdateAdminRefresh()
            } else if (_state.value.updateStatus != null || _state.value.isRestartingForUpdate) {
                scope.launch { refreshUpdateStatus() }
            }
            if (shownSessionIds.isNotEmpty() || lastReportedShownIds == null) {
                syncShownSessions()
            }
            sessionModels.values.toList().forEach { model ->
                if (shouldRefreshIfOnline) {
                    runCatching { model.onHostReconnected() }
                } else {
                    runCatching { model.onHostResumed() }
                }
            }
            maybeBackfillDaemonAccount()
            preloadNotificationChoicesIfNeeded()
            app?.onHostConnectedForPairing(this)
        } else {
            daemonBackfillJob?.cancel()
            daemonBackfillJob = null
            stayedOnlineSinceSync = false
            preparedKey = null
            hostCache.clearPrepared()
            _state.update { it.copy(prepared = null) }
            updateTrackerState { it.connectionChanged(connected = false, nowMs = nowMs()) }
            app?.onHostDisconnectedForPairing(id)
        }
        runCatching { app?.syncWidgetsAndLiveNotifications() }
    }

    private fun observeRemote(ch: RemoteChannel) {
        // 先对齐订阅前的当前连接态（例如刚配对完接管的已在线通道，其首个 State(Online) 已在订阅前发出）
        val initialState = ch.connectionState.value
        applyConnectionState(initialState, shouldRefreshIfOnline = initialState is ConnectionState.Online)

        scope.launch {
            ch.hostState.collect { h ->
                val main = currentRelayMain()
                val ownEndpoint = h.relay?.ownEndpoint(main)
                val ownOrigin = ownEndpoint?.url
                val usesOfficial = usesOfficialRelay(h.relay, main)
                _state.update { cur ->
                    val updated = cur.copy(
                        name = h.name,
                        platform = h.platform ?: cur.platform,
                        version = h.version ?: cur.version,
                        deviceName = h.deviceName ?: cur.deviceName,
                        accountId = h.accountId,
                        ownRelay = ownOrigin,
                        ownRelayName = ownOrigin?.let { OwnRelay.name(it) },
                        ownRelayPinned = !ownEndpoint?.pin.isNullOrBlank(),
                        usesKettuRelay = usesOfficial,
                        officialRelayActive = computeOfficialRelayActive(usesOfficial),
                        relayRoutePreference = h.relayRoutePreference,
                        directAddresses = h.addresses,
                    )
                    updated.copy(reachLabel = updated.displayReachLabel(currentRegionSnapshot(), main))
                }
                app?.syncOwnRelays()
            }
        }
        scope.launch {
            ch.reachState.collect { reach ->
                _state.update { cur ->
                    val nextProblem = when (reach) {
                        is HostReach.Direct, is HostReach.Relay -> null
                        is HostReach.Missed -> reach.relay
                        null -> cur.missedProblem
                    }
                    val updated = cur.copy(
                        reach = reach,
                        missedProblem = nextProblem,
                    )
                    updated.copy(reachLabel = updated.displayReachLabel(currentRegionSnapshot(), currentRelayMain()))
                }
            }
        }
        scope.launch {
            ch.welcomeState.collect { welcome ->
                if (welcome != null) {
                    daemonBackfillLimitHit = false
                    daemonBackfillAttempts = 0
                    maybeBackfillDaemonAccount()
                }
            }
        }
        // 统一消费非合流的 ChannelMessage 流（1:1 对齐 iOS HostModel.handle）：
        // 避免 StateFlow 合流吞掉静默断线未恢复重连时的 Reconnecting -> Online 过渡导致永远不刷新
        scope.launch {
            ch.messages.collect { msg ->
                handleChannelMessage(msg)
            }
        }
    }

    /** 存量已配对但尚未登录账号的 daemon 在线后，后台静默以 existing 模式补登入账（超额不断连、不踢人）。 */
    fun maybeBackfillDaemonAccount() {
        val ch = remote ?: return
        val currentApp = app ?: return
        if (!isOnline || daemonBackfillLimitHit) return
        val initialWelcome = ch.welcomeState.value ?: return
        if (!currentApp.needsDaemonAccountAttach(initialWelcome)) return
        if (daemonBackfillJob?.isActive == true) return
        daemonBackfillJob = scope.launch {
            daemonBackfillMutex.withLock {
                val backoffsMs = longArrayOf(30_000L, 120_000L, 600_000L, 3_600_000L)
                while (isActive && isOnline && !daemonBackfillLimitHit) {
                    val welcome = ch.welcomeState.value ?: break
                    if (!currentApp.needsDaemonAccountAttach(welcome)) break
                    if (daemonBackfillAttempts > 0) {
                        val waitMs = backoffsMs[(daemonBackfillAttempts - 1).coerceAtMost(backoffsMs.lastIndex)]
                        delay(waitMs)
                        if (!isActive || !isOnline || daemonBackfillLimitHit) break
                    }
                    val latestWelcome = ch.welcomeState.value ?: break
                    if (!currentApp.needsDaemonAccountAttach(latestWelcome)) break
                    when (currentApp.attachDaemonAccount(ch, latestWelcome, DaemonDelegationMode.EXISTING)) {
                        is AppModel.DaemonAttachOutcome.Attached,
                        is AppModel.DaemonAttachOutcome.NotNeeded,
                        is AppModel.DaemonAttachOutcome.OtherAccount,
                        -> {
                            daemonBackfillAttempts = 0
                            break
                        }
                        is AppModel.DaemonAttachOutcome.DeviceLimit -> {
                            // 存量主机超额时仅停止本连接周期重试，不踢人、不断连
                            daemonBackfillLimitHit = true
                            break
                        }
                        is AppModel.DaemonAttachOutcome.Failed -> {
                            daemonBackfillAttempts += 1
                        }
                    }
                }
            }
        }
    }

    /** 处理来自 RemoteChannel 的单条非合流通道消息（状态切换、会话恢复、重同步与关闭）。 */
    internal fun handleChannelMessage(msg: ChannelMessage) {
        when (msg) {
            is ChannelMessage.Resumed -> {
                resuming = true
            }
            is ChannelMessage.State -> {
                val shouldRefresh = msg.state is ConnectionState.Online && !resuming
                if (msg.state is ConnectionState.Online) {
                    resuming = false
                }
                applyConnectionState(msg.state, shouldRefreshIfOnline = shouldRefresh)
            }
            is ChannelMessage.Features -> {
                if (SESSION_LIST_DELTA_FEATURE !in msg.features) {
                    sessionsRevision = null
                }
            }
            is ChannelMessage.Terminal -> _state.update { it.copy(terminalAllowed = msg.allowed) }
            is ChannelMessage.Waiting -> _state.update {
                it.copy(retryAttempt = msg.attempt, retryUntilMs = msg.untilEpochMs)
            }
            is ChannelMessage.Closing -> {
                _state.update { cur ->
                    val updated = cur.copy(closingReason = msg.reason)
                    updated.copy(reachLabel = updated.displayReachLabel(currentRegionSnapshot(), currentRelayMain()))
                }
                if (msg.reason.forgetsDevice) {
                    val modelReason = sh.kettu.kit.model.ClosingReason.fromRaw(msg.reason.rawValue)
                        ?: sh.kettu.kit.model.ClosingReason.REMOVED
                    hostCache.closed(modelReason)
                    sessionsRevision = null
                    hasLiveLists = false
                    stayedOnlineSinceSync = false
                    shownSessionIds.clear()
                    lastReportedShownIds = null
                    sessionModels.clear()
                    publishCache()
                    deviceCache?.remove(id)
                    stopSavingDrafts()
                    drafts?.remove(id)
                }
            }
            is ChannelMessage.Resync -> {
                stayedOnlineSinceSync = false
                scheduleRefresh()
                sessionModels.values.toList().forEach { model ->
                    runCatching { model.resync() }
                }
            }
            else -> Unit
        }
    }

    private fun observeHostEvents() {
        scope.launch {
            channel.events.collect { raw ->
                // 单条事件解析失败必须安全忽略，绝不能让异常杀死整个主机的实时事件订阅协程
                val parsed = HostEventMessage.fromJsonOrNull(raw.payload, raw.name) ?: return@collect
                val affectsLists = when (parsed) {
                    is HostEventMessage.SessionSummaryUpdated,
                    is HostEventMessage.SessionRemoved,
                    is HostEventMessage.AgentStatusUpdated,
                    is HostEventMessage.AgentRemoved,
                    is HostEventMessage.AgentOptionsUpdated,
                    is HostEventMessage.ProjectsChanged,
                    is HostEventMessage.TaskChanged,
                    is HostEventMessage.TaskRemoved,
                    is HostEventMessage.BotChanged,
                    is HostEventMessage.BotRemoved,
                    is HostEventMessage.BotRequestUpdated,
                    is HostEventMessage.BotChannelsChanged,
                    -> true
                    is HostEventMessage.SessionPatches,
                    is HostEventMessage.Other,
                    -> false
                }
                if (affectsLists) {
                    listEventRevision += 1L
                    hostCache.apply(parsed)
                    publishCache()
                    persistLists()
                }
                if (parsed is HostEventMessage.SessionSummaryUpdated) {
                    val eventRev = parsed.rev
                    val currentRev = sessionsRevision
                    // 仅在已完成基线同步后推进修订号，避免首次全量拉取前跳过存量会话
                    if (eventRev != null && currentRev != null) {
                        sessionsRevision = maxOf(currentRev, eventRev)
                    }
                    app?.notifications?.sessionChanged(id, parsed.summary)
                }
                if (parsed is HostEventMessage.SessionRemoved) {
                    val eventRev = parsed.rev
                    val currentRev = sessionsRevision
                    if (eventRev != null && currentRev != null) {
                        sessionsRevision = maxOf(currentRev, eventRev)
                    }
                    sessionModels.remove(parsed.sessionId)
                    if (shownSessionIds.remove(parsed.sessionId)) {
                        syncShownSessions()
                    }
                    saveDraft(parsed.sessionId, SessionDraft())
                    app?.notifications?.cancelForSession(id, parsed.sessionId)
                }
                sessionModels.values.toList().forEach { model ->
                    runCatching { model.handleHostEvent(parsed) }
                }
                if (parsed is HostEventMessage.Other) {
                    val hostLoad = HostLoad.fromEvent(parsed.json)
                    if (hostLoad != null) {
                        recordLoad(hostLoad)
                    }
                    HostAttention.fromEvent(parsed.json)?.let { app?.onAttention(this@HostModel, it) }
                    val adminEvent = (parsed.json as? JsonObject)?.let { HostAdminEvent.fromJson(it) }
                    if (adminEvent is HostAdminEvent.UpdatesChanged) {
                        applyUpdateStatus(adminEvent.status)
                    } else if (adminEvent is HostAdminEvent.Discovery || adminEvent is HostAdminEvent.DeviceJoined) {
                        app?.onHostAdminPairingEvent(this@HostModel, adminEvent)
                    }
                }
                if (affectsLists) {
                    runCatching { app?.syncWidgetsAndLiveNotifications() }
                }
            }
        }
    }

    private fun persistLists() {
        // 仅当内存缓存已建立完整列表且处于在线或实时数据态时写盘，避免覆盖已有完整离线快照
        if (hostCache.loaded && (hasLiveLists || isOnline || remote == null)) {
            deviceCache?.save(hostCache.cached(), id)
        }
    }

    private fun recordLoad(next: HostLoad) {
        _state.update { cur ->
            val updatedLive = cur.liveLoad?.receive(next) ?: LiveLoad.create(next)
            cur.copy(load = next, liveLoad = updatedLive)
        }
    }

    /** 拉取主机全部基础列表（会话、项目、Agents、选项、Tasks），带部分容错与实时事件竞态保护。 */
    suspend fun refreshAll() {
        refreshMutex.withLock {
            refreshOnce(allowRetryOnConcurrentEvent = true)
        }
    }

    private suspend fun refreshOnce(allowRetryOnConcurrentEvent: Boolean) {
        val startRevision = listEventRevision
        val supportsDelta = channel.hasFeature(SESSION_LIST_DELTA_FEATURE)
        val requestSince = if (supportsDelta) (sessionsRevision ?: 0L) else null
        val fetched = coroutineScope {
            val sessionsDeferred = async {
                runCatching {
                    if (requestSince != null) {
                        SessionsFetchResult.Delta(client.sessionsDelta(since = requestSince))
                    } else {
                        SessionsFetchResult.Legacy(client.sessionsAndRunState())
                    }
                }
            }
            val projectsDeferred = async { runCatching { client.projects() } }
            val agentsDeferred = async { runCatching { client.agents() } }
            val optionsDeferred = async { runCatching { client.agentOptions() } }
            val tasksDeferred = async { runCatching { client.tasks() } }
            val botsDeferred = async { runCatching { client.bots() } }
            FetchedLists(
                sessions = sessionsDeferred.await(),
                projects = projectsDeferred.await(),
                agents = agentsDeferred.await(),
                options = optionsDeferred.await(),
                tasks = tasksDeferred.await(),
                bots = botsDeferred.await(),
            )
        }

        // 若拉取在途期间收到实时列表变更事件（如刚删除项目或归档会话），不得用可能陈旧的快照覆盖内存，重拉一轮对齐
        if (listEventRevision != startRevision) {
            if (allowRetryOnConcurrentEvent) {
                refreshOnce(allowRetryOnConcurrentEvent = false)
            } else {
                persistLists()
            }
            return
        }

        val anySucceeded = fetched.sessions.isSuccess ||
            fetched.projects.isSuccess ||
            fetched.agents.isSuccess ||
            fetched.options.isSuccess ||
            fetched.tasks.isSuccess ||
            fetched.bots.isSuccess
        if (!anySucceeded) return

        // Replace only sections that succeeded; preserve existing data for any failed RPC.
        val keepPrepared = stayedOnlineSinceSync && isOnline
        fetched.sessions.onSuccess { result ->
            when (result) {
                is SessionsFetchResult.Delta -> {
                    val delta = result.delta
                    hostCache.applySessionsDelta(
                        full = delta.full,
                        changed = delta.changed,
                        removed = delta.removed,
                        clearPreparedOnFull = !keepPrepared,
                    )
                    if (!delta.full && delta.removed.isNotEmpty()) {
                        var shownChanged = false
                        for (removedId in delta.removed) {
                            sessionModels.remove(removedId)
                            if (shownSessionIds.remove(removedId)) shownChanged = true
                            saveDraft(removedId, SessionDraft())
                            app?.notifications?.cancelForSession(id, removedId)
                        }
                        if (shownChanged) syncShownSessions()
                    }
                    // Reset baseline on full=true (handles host restarts with smaller revisions and legacy rev=0).
                    sessionsRevision = if (delta.full) {
                        delta.revision.takeIf { it > 0L }
                    } else {
                        maxOf(sessionsRevision ?: 0L, delta.revision)
                    }
                }
                is SessionsFetchResult.Legacy -> {
                    hostCache.loadSessions(result.data.sessions, clearPrepared = !keepPrepared)
                    sessionsRevision = null
                }
            }
        }
        fetched.projects.onSuccess { hostCache.loadProjects(it) }
        fetched.agents.onSuccess { hostCache.loadAgents(it) }
        fetched.options.onSuccess { hostCache.loadAgentOptions(it) }
        fetched.tasks.onSuccess { hostCache.loadTasks(it) }
        fetched.bots.onSuccess { hostCache.loadBots(it) }

        hasLiveLists = true
        lastListsSyncAtMs = nowMs()
        stayedOnlineSinceSync = isOnline
        publishCache()
        persistLists()
        runCatching { app?.syncWidgetsAndLiveNotifications() }
    }

    private sealed class SessionsFetchResult {
        data class Delta(val delta: SessionListDelta) : SessionsFetchResult()
        data class Legacy(val data: sh.kettu.kit.client.SessionsWithRunState) : SessionsFetchResult()
    }

    private data class FetchedLists(
        val sessions: Result<SessionsFetchResult>,
        val projects: Result<List<Project>>,
        val agents: Result<List<AgentStatus>>,
        val options: Result<List<AgentOptions>>,
        val tasks: Result<List<TaskSummary>>,
        val bots: Result<BotList>,
    )

    private fun publishCache() {
        val visibleAgents = hostCache.agents.filter { it.disabled != true && it.hidden != true }
        val limits = visibleAgents.flatMap { it.limits }
        _state.update {
            it.copy(
                sessions = hostCache.summaries.values.toList(),
                tasks = hostCache.tasks.values.toList(),
                bots = BotView.homeOrdered(hostCache.bots.values.toList()),
                botRequests = hostCache.botRequests.values.sortedByDescending { req -> req.updatedAt },
                botChannels = hostCache.botChannels,
                projects = hostCache.projects,
                agents = visibleAgents,
                agentOptions = hostCache.agentOptions,
                prepared = hostCache.prepared,
                planLimits = limits,
                loaded = hostCache.loaded,
            )
        }
    }

    /** Records a freshly prepared session summary immediately, before its push event arrives. */
    fun holdPrepared(summary: SessionSummary, key: String) {
        hostCache.apply(HostEventMessage.SessionSummaryUpdated(summary))
        preparedKey = key
        publishCache()
    }

    /** Registers an active New Session screen claiming a prepared session for [key]. */
    fun claimPrepared(key: String) {
        preparedClaims[key] = (preparedClaims[key] ?: 0) + 1
    }

    /** Returns true when another screen besides the caller still claims a prepared session for [key]. */
    fun preparedClaimedByOthers(key: String): Boolean = (preparedClaims[key] ?: 0) > 1

    /** Releases a New Session screen's claim on [key], discarding the held prepared session once unreferenced. */
    fun releasePrepared(key: String) {
        val remaining = (preparedClaims[key] ?: 1) - 1
        if (remaining > 0) {
            preparedClaims[key] = remaining
            return
        }
        preparedClaims.remove(key)
        if (preparedKey != key) return
        preparedKey = null
        val held = hostCache.prepared ?: return
        hostCache.clearPrepared()
        publishCache()
        scope.launch { runCatching { client.discardSession(held.id) } }
    }

    /** Clears local prepared tracking after `sessions.create` adopts the prepared session. */
    fun adoptPrepared(sessionId: String) {
        if (hostCache.prepared?.id == sessionId) {
            hostCache.clearPrepared()
            preparedKey = null
            publishCache()
        }
    }

    fun sessionSummary(sessionId: String): SessionSummary? = hostCache.summaries[sessionId]

    /** Whether the session's page is open, which shows it while the app is in front. */
    fun isShowing(sessionId: String): Boolean = sessionModels[sessionId]?.isOnScreen == true

    /** Cached per-host notification choices for synchronous checks such as Live Updates reduction. */
    val cachedNotificationChoices: NotificationChoices
        get() = notificationChoices ?: NotificationChoices()

    /**
     * This device's notification choices on this computer, read once and kept as Settings changes
     * them; the computer's defaults stand in while they cannot be read.
     */
    suspend fun notificationChoices(): NotificationChoices {
        notificationChoices?.let { return it }
        val link = remote ?: return NotificationChoices()
        return runCatching { link.notifications().choices }
            .onSuccess { notificationChoices = it }
            .onFailure {
                app?.crashReports?.log("notifications", "Could not read the notification choices: ${it.message}")
            }
            .getOrDefault(NotificationChoices())
    }

    private fun preloadNotificationChoicesIfNeeded() {
        if (notificationChoices != null || remote == null) return
        if (notificationChoicesPreloadJob?.isActive == true) return
        notificationChoicesPreloadJob = scope.launch {
            notificationChoices()
            if (notificationChoices != null) {
                runCatching { app?.syncWidgetsAndLiveNotifications() }
            }
        }
    }

    fun rememberNotificationChoices(choices: NotificationChoices) {
        notificationChoices = choices
        runCatching { app?.syncWidgetsAndLiveNotifications() }
    }

    /**
     * Answers a request from its notification. Allow once takes the option the computer offered
     * with the notification; Deny reads the request's own options first, since agents name them
     * differently. An answer that does not get through is said in a notification of its own.
     */
    fun answerFromNotification(sessionId: String, requestId: String, allowOptionId: String?, allow: Boolean) {
        val notSent = { words: String -> app?.notifications?.showAnswerNotSent(id, sessionId, words) }
        // A notification posted before verification was turned on may still offer Allow.
        if (allow && app?.lock?.confirmApprovals?.value == true) {
            notSent(KettuStrings.t("Open Kettu to allow this request."))
            return
        }
        val didNotGet = {
            notSent(KettuStrings.tf("%@ didn't get your answer. Open the request to answer it.", _state.value.name))
        }
        if (allow && allowOptionId != null) {
            answers.send(
                sessionId = sessionId,
                requestId = requestId,
                allows = true,
                call = { it.respondToPermission(sessionId, requestId, allowOptionId) },
                onFailed = { didNotGet() },
            )
            return
        }
        scope.launch {
            val request = try {
                waitingRequest(sessionId, requestId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                didNotGet()
                return@launch
            } ?: return@launch
            val decision = if (allow) "allow_once" else "reject_once"
            if (answerCall(sessionId, request, decision, emptyMap()) == null) {
                didNotGet()
                return@launch
            }
            answers.answer(sessionId, request, decision, onFailed = { didNotGet() })
        }
    }

    /** The request [requestId] names while it still waits: from the session's thread, else read from the computer. */
    private suspend fun waitingRequest(sessionId: String, requestId: String): ThreadRequest? {
        sessionModels[sessionId]?.state?.value?.waitingRequests
            ?.firstOrNull { it.answerKey == requestId }
            ?.let { return it }
        val read = client.requests(sessionId)
        return waitingRequests(read.entries.map { ThreadEntry.fromJson(it) }).firstOrNull { it.answerKey == requestId }
    }

    /** 获取或创建会话状态模型，按上限与 TTL 淘汰过期模型并限制离屏常驻线程数。 */
    fun sessionModel(sessionId: String): SessionModel {
        val existing = sessionModels[sessionId]
        if (existing != null) return existing
        val created = SessionModel(SessionRef(id, sessionId), this, nowMs = nowMs)
        sessionModels[sessionId] = created
        trimOldSessionModels()
        return created
    }

    /** 已缓存的会话模型数量（仅供测试断言淘汰上限）。 */
    internal fun cachedSessionModelCount(): Int = sessionModels.size

    /** 清理已过期或超出上限的离屏会话模型，并释放多余离屏会话的线程内存以抑制长时间使用后的堆增长。 */
    internal fun trimOldSessionModels() {
        val now = nowMs()
        // 1. 先移除超过 TTL 的已关闭闲置模型
        val expiredKeys = sessionModels.entries
            .filter {
                !it.value.isOnScreen &&
                    !it.value.holdsUnsentWork &&
                    it.value.lastClosedAtMs > 0L &&
                    now - it.value.lastClosedAtMs > STALE_SESSION_TTL_MS
            }
            .map { it.key }
        expiredKeys.forEach { sessionModels.remove(it)?.releaseThreadIfIdle() }

        // 2. 若总数仍超过上限，按最早关闭顺序淘汰离屏闲置模型
        if (sessionModels.size > MAX_RETAINED_SESSION_MODELS) {
            val evictable = sessionModels.entries
                .filter { !it.value.isOnScreen && !it.value.holdsUnsentWork && it.value.lastClosedAtMs > 0L }
                .sortedBy { it.value.lastClosedAtMs }
            var excess = sessionModels.size - MAX_RETAINED_SESSION_MODELS
            for (entry in evictable) {
                if (excess <= 0) break
                sessionModels.remove(entry.key)?.releaseThreadIfIdle()
                excess--
            }
        }

        // 3. 限制离屏会话仍保留在内存中的 ThreadState 数量（超过上限时释放最旧关闭会话的线程体）
        val residentOffscreen = sessionModels.values
            .filter { !it.isOnScreen && !it.holdsUnsentWork && it.lastClosedAtMs > 0L && it.state.value.thread != null }
            .sortedBy { it.lastClosedAtMs }
        val toRelease = residentOffscreen.size - MAX_RESIDENT_OFFSCREEN_THREADS
        if (toRelease > 0) {
            for (idx in 0 until toRelease) {
                residentOffscreen[idx].releaseThreadIfIdle()
            }
        }
    }

    fun readCachedThread(sessionId: String): CachedThread? = deviceCache?.thread(sessionId, id)

    fun readDraft(sessionId: String): SessionDraft? = drafts?.read(id, sessionId)

    fun saveDraft(sessionId: String, draft: SessionDraft) {
        if (savesDrafts) drafts?.save(id, sessionId, draft)
    }

    /** Keeps a session still on screen from saving drafts again once they are removed with the computer. */
    fun stopSavingDrafts() {
        savesDrafts = false
    }

    fun cacheThread(thread: ThreadState) {
        deviceCache?.save(thread, id)
    }

    /** 仅在用户注视电脑仪表盘或负载详情页时申请 `host.load.watch` 租约并按协议定期续约，离开即退订。 */
    fun startWatchingLoad() {
        loadWatchCount++
        if (loadWatchCount == 1) {
            loadRenewJob = scope.launch {
                runCatching { client.watchLoad() }.onSuccess { recordLoad(it.load) }
                val renewMs = (HostLoadProtocol.RENEW_SECONDS * 1000.0).toLong().coerceAtLeast(5_000L)
                while (isActive) {
                    delay(renewMs)
                    if (!isOnline) continue
                    runCatching { client.watchLoad() }.onSuccess { recordLoad(it.load) }
                }
            }
        }
    }

    fun stopWatchingLoad() {
        loadWatchCount = (loadWatchCount - 1).coerceAtLeast(0)
        if (loadWatchCount == 0) {
            loadRenewJob?.cancel()
            loadRenewJob = null
            scope.launch { runCatching { client.unwatchLoad() } }
        }
    }

    fun archiveSession(sessionId: String, cascadeChildren: Boolean = true) {
        val at = System.currentTimeMillis().toDouble()
        hostCache.archiveNow(sessionId, subSessions = cascadeChildren, at = at)
        publishCache()
        scope.launch {
            runCatching {
                client.archive(sessionId, subSessions = cascadeChildren)
                hostCache.archiveSettled(sessionId, at = at, archived = true)
                publishCache()
                persistLists()
                refreshAll()
                app?.showToast(
                    message = KettuStrings.t("Session archived"),
                    actionLabel = KettuStrings.t("Undo"),
                    onAction = { unarchiveSession(sessionId) },
                )
            }.onFailure {
                hostCache.archiveSettled(sessionId, at = at, archived = false)
                publishCache()
                reportActionError(it.message)
            }
        }
    }

    fun unarchiveSession(sessionId: String) {
        scope.launch {
            runCatching {
                client.unarchive(sessionId)
                refreshAll()
            }.onFailure { reportActionError(it.message) }
        }
    }

    fun deleteSession(sessionId: String) {
        scope.launch {
            runCatching {
                client.delete(sessionId)
                refreshAll()
            }.onFailure { reportActionError(it.message) }
        }
    }

    fun togglePinSession(sessionId: String, pinned: Boolean) {
        scope.launch {
            runCatching {
                client.pin(sessionId, pinned)
                refreshAll()
            }.onFailure { reportActionError(it.message) }
        }
    }

    fun markSessionUnread(sessionId: String, unread: Boolean) {
        scope.launch {
            runCatching {
                client.markUnread(sessionId, unread)
                refreshAll()
            }.onFailure { reportActionError(it.message) }
        }
    }

    fun renameSession(sessionId: String, title: String) {
        scope.launch {
            runCatching {
                client.rename(sessionId, title.ifBlank { null })
                refreshAll()
            }.onFailure { reportActionError(it.message) }
        }
    }

    // ------------------------------------------------------------------------
    // 远程更新全生命周期控制（与桌面端 #2999 和 iOS HostAdminModel 严格对齐）
    // ------------------------------------------------------------------------

    /** 安排一次异步主机详情与更新状态拉取，用于首连或重启重连后的版本和解。 */
    fun scheduleUpdateAdminRefresh() {
        updateAdminRefreshJob?.cancel()
        updateAdminRefreshJob = scope.launch {
            refreshUpdateAdminState()
        }
    }

    /** 并发读取 `host.info` 与 `updates.status`，并对跨断连重启会话执行版本升级和解。 */
    suspend fun refreshUpdateAdminState() {
        val details = runCatching { client.hostDetails() }.getOrNull()
        if (details != null) {
            _state.update { cur ->
                cur.copy(
                    hostDetails = details,
                    version = details.version.takeIf { it.isNotBlank() } ?: cur.version,
                )
            }
        }
        val supportsUpdates = details?.updates ?: _state.value.hostDetails?.updates ?: true
        val latest = if (supportsUpdates) {
            runCatching { client.updateStatus() }.getOrNull()
        } else {
            null
        }
        val detailsVersion = details?.version?.takeIf { it.isNotBlank() } ?: _state.value.version
        updateTrackerState { tracker ->
            tracker.reconciledAfterReconnect(
                detailsVersion = detailsVersion,
                status = latest,
                nowMs = nowMs(),
            )
        }
        if (latest != null) {
            onUpdateStatusChanged?.invoke(latest)
        }
    }

    /** 主动拉取一次主机更新状态并应用到状态机。 */
    suspend fun refreshUpdateStatus(): Result<HostUpdateStatus?> {
        if (!isOnline) return Result.success(_state.value.updateStatus)
        val details = runCatching { client.hostDetails() }.getOrNull()
        if (details != null) {
            _state.update { cur ->
                cur.copy(
                    hostDetails = details,
                    version = details.version.takeIf { it.isNotBlank() } ?: cur.version,
                )
            }
            if (!details.updates) {
                updateTrackerState { it.reconciledAfterReconnect(details.version, null, nowMs()) }
                return Result.success(null)
            }
        }
        return runCatching {
            val status = client.updateStatus()
            applyUpdateStatus(status)
            status
        }
    }

    /** 主动检查 Kettu 新版本并同步最新状态。 */
    suspend fun checkForUpdate(): Result<HostUpdateStatus> {
        updateTrackerState { it.dismissCompletedUpdate() }
        return runCatching {
            val status = client.checkForUpdate()
            applyUpdateStatus(status)
            status
        }
    }

    /** 触发下载更新，点击瞬间进入提交态，并在 RPC 返回时应用同步状态（兼容旧主机返回 null）。 */
    suspend fun downloadUpdate(): Result<HostUpdateStatus?> {
        updateTrackerState { it.beginAction(HostUpdateTracker.PendingAction.Downloading) }
        return try {
            val returned = client.downloadUpdate()
            updateTrackerState { it.finishAction(returnedStatus = returned, nowMs = nowMs()) }
            Result.success(returned)
        } catch (e: CancellationException) {
            updateTrackerState { it.failAction() }
            throw e
        } catch (e: Throwable) {
            updateTrackerState { it.failAction() }
            Result.failure(e)
        }
    }

    /** 触发重启以安装已就绪更新；若主机在应答前退出安装，自动进入重启重连等待而非报错。 */
    suspend fun restartToUpdate(): Result<HostUpdateStatus?> {
        val expectLegacyRestart = !_state.value.supportsRemoteUpdateFlow
        updateTrackerState { it.beginAction(HostUpdateTracker.PendingAction.Restarting) }
        return try {
            val returned = client.restartToUpdate()
            updateTrackerState {
                it.finishAction(
                    returnedStatus = returned,
                    expectedRestart = expectLegacyRestart,
                    nowMs = nowMs(),
                )
            }
            Result.success(returned)
        } catch (e: CancellationException) {
            updateTrackerState { it.failAction() }
            throw e
        } catch (e: HostRpcException) {
            if (isExpectedRestartDisconnect(e)) {
                val now = nowMs()
                updateTrackerState {
                    it.finishAction(returnedStatus = null, expectedRestart = true, nowMs = now)
                        .connectionChanged(connected = false, nowMs = now)
                }
                Result.success(null)
            } else {
                updateTrackerState { it.failAction() }
                Result.failure(e)
            }
        } catch (e: Throwable) {
            updateTrackerState { it.failAction() }
            Result.failure(e)
        }
    }

    /** 响应主机更新时机确认（立即重启 / 空闲后重启 / 取消），并发冲突时自动拉取最新状态对齐。 */
    suspend fun confirmUpdate(
        requestId: String,
        action: UpdateConfirmationAction,
    ): Result<HostUpdateStatus?> {
        updateTrackerState { it.beginAction(HostUpdateTracker.PendingAction.Confirming(action)) }
        return try {
            val returned = client.confirmUpdate(requestId, action)
            updateTrackerState {
                it.finishAction(
                    returnedStatus = returned,
                    expectedRestart = action == UpdateConfirmationAction.NOW,
                    nowMs = nowMs(),
                )
            }
            Result.success(returned)
        } catch (e: CancellationException) {
            updateTrackerState { it.failAction() }
            throw e
        } catch (e: HostRpcException) {
            when {
                e.code == "conflict" -> {
                    // 另一端（如桌面弹窗）刚先回答了同一条确认请求：静默拉取最新状态以解除旧卡片。
                    updateTrackerState { it.failAction() }
                    val latest = runCatching { client.updateStatus() }.getOrNull()
                    if (latest != null) applyUpdateStatus(latest)
                    Result.success(latest)
                }
                action == UpdateConfirmationAction.NOW && isExpectedRestartDisconnect(e) -> {
                    val now = nowMs()
                    updateTrackerState {
                        it.finishAction(returnedStatus = null, expectedRestart = true, nowMs = now)
                            .connectionChanged(connected = false, nowMs = now)
                    }
                    Result.success(null)
                }
                else -> {
                    updateTrackerState { it.failAction() }
                    Result.failure(e)
                }
            }
        } catch (e: Throwable) {
            updateTrackerState { it.failAction() }
            Result.failure(e)
        }
    }

    /** 取消正在进行的下载、待确认请求或空闲等待重启，并同步返回的最新状态。 */
    suspend fun cancelUpdate(): Result<HostUpdateStatus?> {
        updateTrackerState { it.beginAction(HostUpdateTracker.PendingAction.Cancelling) }
        return try {
            val returned = client.cancelUpdate()
            updateTrackerState { it.finishAction(returnedStatus = returned, nowMs = nowMs()) }
            Result.success(returned)
        } catch (e: CancellationException) {
            updateTrackerState { it.failAction() }
            throw e
        } catch (e: Throwable) {
            updateTrackerState { it.failAction() }
            Result.failure(e)
        }
    }

    /** 推迟当前版本的更新提醒。 */
    suspend fun dismissUpdate(): Result<Unit> = runCatching {
        client.dismissUpdate()
        refreshUpdateStatus()
        Unit
    }

    /** 关闭升级成功后的一次性完成提示横幅。 */
    fun dismissCompletedUpdate() {
        updateTrackerState { it.dismissCompletedUpdate() }
    }

    private fun applyUpdateStatus(status: HostUpdateStatus) {
        updateTrackerState { it.apply(status = status, nowMs = nowMs()) }
        onUpdateStatusChanged?.invoke(status)
    }

    private fun updateTrackerState(transform: (HostUpdateTracker) -> HostUpdateTracker) {
        _state.update { cur ->
            val nextTracker = transform(cur.updateTracker)
            val status = nextTracker.status
            val readyVer = when (val st = status?.state) {
                is HostUpdateStatus.State.Ready -> st.version.takeIf { it.isNotEmpty() && status.dismissed != it }
                else -> null
            }
            val nextVersion = status?.current?.takeIf { it.isNotBlank() } ?: cur.version
            cur.copy(
                updateTracker = nextTracker,
                updateReadyVersion = readyVer,
                version = nextVersion,
            )
        }
    }

    private val botAvatarCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Loads and caches a Bot's custom uploaded avatar data URL from the host. */
    suspend fun loadBotAvatarDataUrl(botId: String, cacheKey: String): String? {
        val fullKey = "$botId:$cacheKey"
        botAvatarCache[fullKey]?.let { return it }
        if (!isOnline) return null
        val url = runCatching { client.readBotAvatar(botId) }.getOrNull()
        if (!url.isNullOrBlank()) {
            botAvatarCache[fullKey] = url
        }
        return url
    }

    /** Refreshes cached agent configuration options from the host when online. */
    suspend fun refreshAgentOptions(): Result<List<AgentOptions>> =
        runCatching {
            val options = client.agentOptions()
            hostCache.loadAgentOptions(options)
            publishCache()
            persistLists()
            options
        }

    /** Creates a new Bot on this host and updates cached state immediately. */
    suspend fun createBot(draft: BotDraft): Result<BotView> =
        runCatching {
            val created = client.createBot(draft)
            hostCache.apply(HostEventMessage.BotChanged(created))
            publishCache()
            persistLists()
            created
        }

    /** Updates an existing Bot on this host and updates cached state immediately. */
    suspend fun updateBot(botId: String, changes: BotChanges): Result<BotView> =
        runCatching {
            val updated = client.updateBot(botId, changes)
            if (changes.avatar != null) {
                botAvatarCache.keys.removeAll { it.startsWith("$botId:") }
            }
            hostCache.apply(HostEventMessage.BotChanged(updated))
            publishCache()
            persistLists()
            updated
        }

    /** Deletes a Bot on this host, removes it from cache immediately, and refreshes sessions. */
    suspend fun deleteBot(botId: String, keepSessions: Boolean = true): Result<Unit> =
        runCatching {
            client.deleteBot(botId, keepSessions = keepSessions)
            botAvatarCache.keys.removeAll { it.startsWith("$botId:") }
            hostCache.apply(HostEventMessage.BotRemoved(botId))
            publishCache()
            persistLists()
            scheduleRefresh()
        }

    /** Refreshes available local and paired computer project targets (`bots.listTargets`). */
    suspend fun refreshBotTargets(botId: String? = null): Result<List<BotHostTarget>> =
        runCatching {
            val targets = client.botTargets(botId)
            if (botId.isNullOrBlank()) {
                _state.update { it.copy(botTargets = targets) }
            }
            targets
        }

    /** Sends a prompt (and optional attachment content blocks) to a Bot's isolated main conversation. */
    suspend fun sendBotMain(
        botId: String,
        text: String,
        content: List<UserContent>? = null,
    ): Result<BotSendMainResult> =
        runCatching {
            val result = client.sendBotMain(botId = botId, text = text, content = content)
            hostCache.apply(HostEventMessage.BotChanged(result.bot))
            publishCache()
            persistLists()
            result
        }

    /** Pauses or resumes a Bot on this host and updates cached state immediately. */
    fun setBotPaused(botId: String, paused: Boolean) {
        scope.launch {
            runCatching {
                val updated = client.setBotPaused(botId, paused)
                hostCache.apply(HostEventMessage.BotChanged(updated))
                publishCache()
                persistLists()
            }.onFailure { reportActionError(it.message) }
        }
    }

    /** Detaches a Bot work session into a regular user project session (D9). */
    fun detachBotSession(sessionId: String, onSuccess: (() -> Unit)? = null) {
        scope.launch {
            runCatching {
                client.detachBotSession(sessionId)
                refreshAll()
                onSuccess?.invoke()
            }.onFailure { reportActionError(it.message) }
        }
    }

    /** Retries an offline pending or failed Bot dispatch request. */
    fun retryPendingBotRequest(requestId: String) {
        scope.launch {
            runCatching {
                val updated = client.retryPendingBotRequest(requestId)
                hostCache.apply(HostEventMessage.BotRequestUpdated(updated))
                publishCache()
                persistLists()
            }.onFailure { reportActionError(it.message) }
        }
    }

    /** Cancels an active or pending Bot dispatch request. */
    fun cancelBotRequest(requestId: String) {
        scope.launch {
            runCatching {
                val updated = client.cancelBotRequest(requestId)
                hostCache.apply(HostEventMessage.BotRequestUpdated(updated))
                publishCache()
                persistLists()
            }.onFailure { reportActionError(it.message) }
        }
    }

    /** Archives all completed Bot dispatch requests for a Bot. */
    fun archiveDoneBotRequests(botId: String, onDone: ((Int) -> Unit)? = null) {
        scope.launch {
            runCatching {
                val archived = client.archiveDoneBotRequests(botId)
                refreshAll()
                onDone?.invoke(archived)
            }.onFailure { reportActionError(it.message) }
        }
    }

    /** Refreshes the list of installed plugin Bot channels from the host. */
    suspend fun refreshBotChannels(): Result<List<BotChannelView>> =
        runCatching {
            val channels = client.botChannelsList()
            hostCache.apply(HostEventMessage.BotChannelsChanged(channels))
            publishCache()
            persistLists()
            channels
        }

    /** Updates host-level shared config for an installed plugin Bot channel. */
    suspend fun configureBotChannel(
        channelKey: String,
        enabled: Boolean? = null,
        defaultBotId: String? = null,
        clearDefaultBotId: Boolean = false,
        ownerIds: List<String>? = null,
        allowGroupMention: Boolean? = null,
        allowedChatIds: List<String>? = null,
    ): Result<BotChannelView> =
        runCatching {
            val updated = client.configureBotChannel(
                channelKey = channelKey,
                enabled = enabled,
                defaultBotId = defaultBotId,
                clearDefaultBotId = clearDefaultBotId,
                ownerIds = ownerIds,
                allowGroupMention = allowGroupMention,
                allowedChatIds = allowedChatIds,
            )
            hostCache.upsertBotChannel(updated)
            publishCache()
            persistLists()
            updated
        }

    /** Updates a single Bot's binding (`enabled`, `replyMode`, `scope`) for a plugin channel. */
    suspend fun bindBotChannel(
        botId: String,
        channelKey: String,
        binding: BotChannelBinding,
    ): Result<BotView> =
        runCatching {
            val updated = client.bindBotChannel(botId, channelKey, binding)
            hostCache.apply(HostEventMessage.BotChanged(updated))
            publishCache()
            persistLists()
            updated
        }

    /** Runs the plugin's `botChannel.test` hook to validate configured credentials. */
    suspend fun testBotChannel(channelKey: String): Result<BotChannelTestResult> =
        runCatching { client.testBotChannel(channelKey) }

    /** Generates a 6-digit `/pair <code>` token shared across all Bots using this channel plugin. */
    suspend fun startBotChannelPairing(channelKey: String): Result<BotPairingCode> =
        runCatching {
            val code = client.startBotChannelPairing(channelKey)
            val existing = hostCache.botChannels.firstOrNull { it.channelKey == channelKey }
            if (existing != null) {
                hostCache.upsertBotChannel(existing.copy(pairingCode = code))
                publishCache()
                persistLists()
            }
            code
        }

    /** Updates a project's custom icon (or resets it to the default folder when [icon] is null). */
    suspend fun updateProjectIcon(projectPath: String, icon: ProjectIcon?): Result<Project> =
        runCatching {
            val updated = client.updateProjectIcon(projectPath, icon)
            hostCache.upsertProject(updated)
            publishCache()
            persistLists()
            updated
        }

    /** Updates project metadata (display name, folders, or custom icon) on the host. */
    suspend fun updateProject(
        projectPath: String,
        name: FieldPatch<String?> = FieldPatch.Unchanged,
        folders: List<String>? = null,
        icon: FieldPatch<ProjectIcon?> = FieldPatch.Unchanged,
    ): Result<Project> =
        runCatching {
            val updated = client.updateProject(
                path = projectPath,
                name = name,
                folders = folders,
                icon = icon,
            )
            hostCache.upsertProject(updated)
            publishCache()
            persistLists()
            updated
        }

    fun reportActionError(message: String?) {
        if (!message.isNullOrBlank()) {
            _state.update { it.copy(actionError = message) }
        }
    }

    fun clearActionError() {
        _state.update { it.copy(actionError = null) }
    }

    fun stop() {
        app?.onHostDisconnectedForPairing(id)
        sessionsRevision = null
        loadRenewJob?.cancel()
        refreshJob?.cancel()
        updateAdminRefreshJob?.cancel()
        notificationChoicesPreloadJob?.cancel()
        scope.cancel()
        remote?.stop()
    }
}
