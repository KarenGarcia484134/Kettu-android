package sh.kettu.android.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.kettu.android.BuildConfig
import sh.kettu.android.system.AndroidSecureStore
import sh.kettu.android.system.AppIconSwitcher
import sh.kettu.android.system.AppLockController
import sh.kettu.android.system.AppUpdateController
import sh.kettu.android.system.CrashReports
import sh.kettu.android.system.KettuAppIcon
import sh.kettu.android.system.KettuKeepAliveService
import sh.kettu.android.system.KettuNotificationManager
import sh.kettu.android.system.LiveSessionDigest
import sh.kettu.android.system.LiveSessionSnapshot
import sh.kettu.android.system.LiveUpdateMarkdown
import sh.kettu.android.system.LiveUpdateReducer
import sh.kettu.android.system.LiveUpdateState
import sh.kettu.android.system.LiveUpdatesController
import sh.kettu.android.system.NotificationActionReceiver
import sh.kettu.android.theme.AppearanceMode
import sh.kettu.android.theme.TextSizeStep
import sh.kettu.android.ui.common.KettuToast
import sh.kettu.android.ui.files.FilePreviewKind
import sh.kettu.android.ui.files.FilePreviewPreferencesBackend
import sh.kettu.android.ui.files.FilePreviewPreferencesStore
import sh.kettu.android.widget.WidgetPlanAccount
import sh.kettu.android.widget.WidgetPlanSnapshot
import sh.kettu.android.widget.WidgetSessionItem
import sh.kettu.android.widget.WidgetSessionsSnapshot
import sh.kettu.android.widget.WidgetSnapshotStore
import sh.kettu.kit.account.AccountClientInfo
import sh.kettu.kit.account.AccountService
import sh.kettu.kit.account.AccountServiceException
import sh.kettu.kit.account.AccountStatus
import sh.kettu.kit.account.AccountStore
import sh.kettu.kit.account.DaemonDelegationMode
import sh.kettu.kit.account.KettuAccount
import sh.kettu.kit.account.SignInCancelledException
import sh.kettu.kit.client.AccountAttachResult
import sh.kettu.kit.client.BenchThread
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.accountAttach
import sh.kettu.kit.client.outline
import sh.kettu.kit.client.removeDevice
import sh.kettu.kit.client.sessionOutputs
import sh.kettu.kit.model.DeviceCache
import sh.kettu.kit.model.DraftStore
import sh.kettu.kit.model.HostAdminEvent
import sh.kettu.kit.model.KettuLink
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.push.HostAttention
import sh.kettu.kit.remote.ACCOUNT_ATTACH_FEATURE
import sh.kettu.kit.remote.AccountComputer
import sh.kettu.kit.remote.AccountHosts
import sh.kettu.kit.remote.ClientInfo
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.DeviceKeyStore
import sh.kettu.kit.remote.DirectAddress
import sh.kettu.kit.remote.Discovery
import sh.kettu.kit.remote.KnownHost
import sh.kettu.kit.remote.KnownHostStore
import sh.kettu.kit.remote.NoiseKeyPair
import sh.kettu.kit.remote.OkHttpRelaySocket
import sh.kettu.kit.remote.OwnRelayEndpoint
import sh.kettu.kit.remote.PairingCode
import sh.kettu.kit.remote.ShortPairingCode
import sh.kettu.kit.remote.PairingDevice
import sh.kettu.kit.remote.PairingException
import sh.kettu.kit.remote.Relay
import sh.kettu.kit.remote.RelayEndpoint
import sh.kettu.kit.remote.RelayPreference
import sh.kettu.kit.remote.RelayRegionService
import sh.kettu.kit.remote.RemoteChannel
import sh.kettu.kit.remote.SecretStore
import sh.kettu.kit.remote.Welcome
import java.io.File

/** 应用顶层阶段：首次引导或主界面。 */
enum class AppPhase { Welcome, Main }

/** Home 分组方式（按状态或按项目）。 */
enum class HomeGroupMode { Status, Project }

/** 套餐限额与实时配额的百分比展示口径：已用百分比或剩余百分比。 */
enum class UsageLimitView { Used, Left }

/** 跨应用全局状态快照。 */
data class AppUiState(
    val phase: AppPhase = AppPhase.Welcome,
    val section: AppSection = AppSection.Sessions,
    val hostFilter: String? = null,
    val computerMenuOpen: Boolean = false,
    val homeGroupMode: HomeGroupMode = HomeGroupMode.Status,
    val showFinishedSubAgents: Boolean = false,
    val foldedParents: Set<String> = emptySet(),
    val collapsedHomeGroups: Set<String> = emptySet(),
    val usageLimitView: UsageLimitView = UsageLimitView.Used,
    val pinnedBots: Set<String> = emptySet(),
    val botSortMode: BotSortMode = BotSortMode.LastConversation,
    val localMode: Boolean = false,
    val relayEnabled: Boolean = true,
    val preferredRelay: RelayPreference = RelayPreference.Automatic,
    val appearance: AppearanceMode = AppearanceMode.System,
    val textSizeStep: TextSizeStep? = null,
    val showTabBarLabels: Boolean = true,
    val language: String = "system",
    val languageVersion: Int = 0,
    val appIcon: KettuAppIcon = KettuAppIcon.Default,
    val chosenDeviceName: String? = null,
    val toast: KettuToast? = null,
    val starDismissed: Boolean = false,
    val pendingAuthConfirmUrl: String? = null,
    /** A pairing link opened during the onboarding, for its pairing page to connect with. */
    val openedPairingLink: OpenedPairingLink? = null,
    val hosts: List<HostModel> = emptyList(),
    val otherAccountHostCount: Int = 0,
)

/** A pairing link another app opened: its code, or null for a link without one. */
data class OpenedPairingLink(val code: String?, val id: Long = System.nanoTime())

/** The account's computers with their state, and what the relay said of them. */
data class AccountComputerList(val rows: List<AccountComputer>, val relay: AccountHosts)

/**
 * 基于 AndroidKeyStore 的 `SecretStore` 适配，对接 `:kettu-kit` 的设备私钥与账号令牌管理。
 */
private class KeyStoreSecretBridge(private val vault: AndroidSecureStore) : SecretStore {
    private val lock = Any()
    override fun read(account: String): ByteArray? = synchronized(lock) { vault.getBytes(account) }
    override fun add(secret: ByteArray, account: String): ByteArray = synchronized(lock) {
        val existing = vault.getBytes(account)
        if (existing != null) return existing
        vault.putBytes(account, secret)
        secret.copyOf()
    }
    override fun write(secret: ByteArray, account: String) = synchronized(lock) { vault.putBytes(account, secret) }
    override fun delete(account: String) = synchronized(lock) { vault.remove(account) }
}

/**
 * Kettu Android 全局根状态管理器（1:1 复刻 iOS AppModel.swift）。
 * 统一管理多台主机连接、账号与中继、本地离线缓存、生物识别锁、通知/小组件联动与所有持久化设置。
 */
class AppModel(val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("kettu_app_prefs", Context.MODE_PRIVATE)
    private val botPrefsStore = BotPreferencesStore(
        object : BotPreferencesBackend {
            override fun readPinnedBots(): Set<String> =
                prefs.getStringSet(KEY_PINNED_BOTS, emptySet())?.toSet() ?: emptySet()

            override fun writePinnedBots(keys: Set<String>) {
                prefs.edit().putStringSet(KEY_PINNED_BOTS, HashSet(keys)).apply()
            }

            override fun readSortMode(): String? = prefs.getString(KEY_BOT_SORT_MODE, null)

            override fun writeSortMode(rawValue: String) {
                prefs.edit().putString(KEY_BOT_SORT_MODE, rawValue).apply()
            }
        },
    )
    private val filePreviewPrefs = FilePreviewPreferencesStore(
        object : FilePreviewPreferencesBackend {
            override fun readBoolean(key: String, defaultValue: Boolean): Boolean =
                prefs.getBoolean(key, defaultValue)

            override fun writeBoolean(key: String, value: Boolean) {
                prefs.edit().putBoolean(key, value).apply()
            }
        },
    )

    val secureStore = AndroidSecureStore(context)
    private val secretBridge = KeyStoreSecretBridge(secureStore)
    val deviceKeyStore = DeviceKeyStore(secretBridge)
    val knownHostStore = KnownHostStore(File(context.filesDir, "known_hosts.json"))
    val deviceCache = DeviceCache(File(context.cacheDir, "kettu_device_cache"))
    val drafts = DraftStore(File(context.filesDir, "drafts"))
    val lock = AppLockController(context)
    val notifications = KettuNotificationManager(context)
    val liveUpdates = LiveUpdatesController(
        context = context,
        scope = scope,
        onTransientExpired = { syncWidgetsAndLiveNotifications() },
    )
    val crashReports = CrashReports(context)
    val updater = AppUpdateController(context)
    val fleetUpdates = FleetUpdateController(this)
    val pairingRequests: PairingRequestsController = PairingRequestsController(
        scope = scope,
        hostsProvider = { hostModels.values.map { HostModelPairingHandle(it) } },
        onToast = { message -> showToast(message) },
        onNotifyDiscovery = { host, requestId, deviceName ->
            val inFront = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (!inFront || inBackground) {
                notifications.showDiscoveryRequestNotification(
                    hostId = host.id,
                    hostName = host.displayName,
                    requestId = requestId,
                    deviceName = deviceName,
                )
            }
        },
        onCancelDiscoveryNotice = { hostId, requestId ->
            notifications.cancelDiscoveryRequest(hostId, requestId)
        },
    )

    val accountService = AccountService()
    val account = KettuAccount(
        service = accountService,
        store = AccountStore(secretBridge),
        client = AccountClientInfo(
            name = Build.MODEL ?: "Android",
            os = "Android ${Build.VERSION.RELEASE}",
            arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a",
            version = BuildConfig.VERSION_NAME,
        ),
        language = { if (KettuStrings.isChinese()) "zh-CN" else "en" },
    )
    val regions = RelayRegionService(
        file = File(context.filesDir, "relay_regions.json"),
        accessToken = { refused -> account.accessToken(refused) },
        exchangeRelayToken = { account.relayToken() },
        initialPreference = RelayPreference.fromRawValue(prefs.getString("preferredRelay", null))
            .normalizeOfficialOnly(),
    )

    val clientInfo: ClientInfo
        get() = ClientInfo(
            kind = "android",
            version = BuildConfig.VERSION_NAME,
            platform = "android ${Build.VERSION.RELEASE}",
            account = (account.status.value as? AccountStatus.SignedIn)?.account?.profile?.id,
        )

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private val _regionSnapshot = MutableStateFlow(RelayRegionService.Snapshot())
    val regionSnapshot: StateFlow<RelayRegionService.Snapshot> = _regionSnapshot.asStateFlow()

    private val _navigationQueue = MutableStateFlow<AppRoute?>(null)
    val pendingRoute: StateFlow<AppRoute?> = _navigationQueue.asStateFlow()

    /** 等待系统浏览器 OAuth 重定向回调的挂起点。 */
    private var pendingOAuthCallback: CompletableDeferred<String>? = null
    private var oauthResumeCancelJob: Job? = null
    private var incomingLinkJob: Job? = null
    private val hostModels = LinkedHashMap<String, HostModel>()
    /** 正在扫码/粘贴配对且准备由 hostModels 直接接管的通道，避免保存 KnownHost 后触发双连接竞态。 */
    private val pendingAdoptedChannels = java.util.concurrent.ConcurrentHashMap<String, RemoteChannel>()
    private var demoHostId: String? = null
    private var demoChannel: FixtureChannel? = null
    /** 应用当前是否处于后台，用于控制按需后台长连接保活服务启停。 */
    private var inBackground: Boolean = false
    private val liveUpdateReducer = LiveUpdateReducer()
    private val liveDigestsByKey = LinkedHashMap<String, LiveSessionDigest>()
    private val liveOutlineFetchedTurnByKey = LinkedHashMap<String, String>()
    private val liveOutputsFetchedPlanByKey = LinkedHashMap<String, String>()
    private val liveOutputsFetchedTerminalByKey = LinkedHashMap<String, String>()
    private val liveDigestInFlightKeys = LinkedHashSet<String>()

    init {
        KettuStrings.currentLocale = _state.value.language
        crashReports.install()
        notifications.ensureChannels()
        wireNotificationQuickAnswer()
        wireLiveUpdatesHooks()
        observeRegions()
        observeAccountAndHosts()
        observeNetworkChanges()
        // 冷启动后延迟 2.5 秒静默检查 Android 新版本（6 小时内自动节流，不拖慢首屏绘制）
        scope.launch {
            // A bench build never asks, so no update dialog covers what the benches tap.
            if (BuildConfig.BENCH) return@launch
            delay(2_500L)
            updater.checkForUpdates(manual = false)
        }
    }

    private fun loadInitialState(): AppUiState {
        val welcomeDone = prefs.getBoolean("welcomeFinished", false) ||
            knownHostStore.hosts.isNotEmpty() ||
            // An onboarding left midway after signing in comes back to its step.
            (account.status.value is AccountStatus.SignedIn && !prefs.contains(ONBOARDING_STEPS))
        return AppUiState(
            phase = if (welcomeDone) AppPhase.Main else AppPhase.Welcome,
            homeGroupMode = if (prefs.getString("homeGroupMode", "status") == "project") HomeGroupMode.Project else HomeGroupMode.Status,
            showFinishedSubAgents = prefs.getBoolean("showFinishedSubAgents", false),
            foldedParents = prefs.getStringSet("foldedParents", emptySet())?.toSet() ?: emptySet(),
            collapsedHomeGroups = prefs.getStringSet("collapsedHomeGroups", emptySet())?.toSet() ?: emptySet(),
            usageLimitView = if (prefs.getString("usageLimitView", "used") == "left") UsageLimitView.Left else UsageLimitView.Used,
            pinnedBots = botPrefsStore.pinnedBots(),
            botSortMode = botPrefsStore.sortMode(),
            localMode = prefs.getBoolean("localMode", false),
            relayEnabled = prefs.getBoolean("relayEnabled", true),
            preferredRelay = loadNormalizedOfficialPreference(),
            appearance = AppearanceMode.fromKey(prefs.getString("appearance", "system")),
            textSizeStep = if (prefs.contains("textSizeStep")) TextSizeStep.fromIndex(prefs.getInt("textSizeStep", 3)) else null,
            showTabBarLabels = prefs.getBoolean("showTabBarLabels", true),
            language = prefs.getString("language", "system") ?: "system",
            appIcon = AppIconSwitcher.current(context),
            chosenDeviceName = prefs.getString("chosenDeviceName", null),
            starDismissed = prefs.getBoolean("starDismissed", false),
        )
    }

    private fun wireNotificationQuickAnswer() {
        NotificationActionReceiver.onQuickAnswer = { hostId, sessionId, requestId, optionId, allow ->
            hostModels[hostId]?.answerFromNotification(sessionId, requestId, optionId, allow)
        }
    }

    private fun wireLiveUpdatesHooks() {
        notifications.onCancelLiveUpdates = {
            liveUpdateReducer.reset()
            clearAllLiveDigests()
            liveUpdates.cancel()
        }
        KettuKeepAliveService.liveUpdateProvider = {
            liveUpdates.currentActiveNotification()
        }
        NotificationActionReceiver.onLiveUpdateDismissed = { dismissedKey ->
            scope.launch {
                liveUpdateReducer.dismissTransient(dismissedKey)
                syncWidgetsAndLiveNotifications()
            }
        }
    }

    /**
     * Shows what a computer says needs the user, as its own window would, while this process
     * lives: by this device's choices for that computer, never for the session on screen, and a
     * finished turn only when no one saw it end.
     */
    fun onAttention(host: HostModel, attention: HostAttention) {
        if (!notifications.enabled || !notifications.hasPermission()) return
        scope.launch {
            val choices = host.notificationChoices()
            val wanted = when (attention.kind) {
                HostAttention.Kind.PERMISSION -> choices.permission
                HostAttention.Kind.TURN_ENDED -> choices.turnEnded
                HostAttention.Kind.ERROR -> choices.errors
            }
            if (!wanted || attention.sessionId in choices.muted) return@launch
            val inFront = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (inFront && host.isShowing(attention.sessionId)) return@launch
            val summary = host.sessionSummary(attention.sessionId)
            if (attention.kind == HostAttention.Kind.TURN_ENDED &&
                summary != null && summary.attention != SessionAttention.UNREAD
            ) {
                return@launch
            }
            val hostName = host.state.value.name
            if (attention.kind == HostAttention.Kind.PERMISSION) {
                notifications.showApprovalNotification(
                    hostId = host.id,
                    hostName = hostName,
                    sessionId = attention.sessionId,
                    sessionTitle = attention.title,
                    summary = attention.body,
                    allowOnce = attention.allowOnce,
                    details = choices.details,
                    requireBiometricForAllow = lock.confirmApprovals.value,
                )
            } else {
                notifications.showSessionNotification(
                    hostId = host.id,
                    hostName = hostName,
                    sessionId = attention.sessionId,
                    title = attention.title,
                    body = attention.body,
                    kind = attention.kind,
                    details = choices.details,
                )
            }
            if (summary != null) notifications.sessionChanged(host.id, summary)
        }
    }

    private fun observeRegions() {
        scope.launch {
            _regionSnapshot.value = regions.snapshot()
            regions.changes().collect {
                _regionSnapshot.value = regions.snapshot()
            }
        }
    }

    private fun observeAccountAndHosts() {
        scope.launch {
            var lastAccountId: String? = (account.status.value as? AccountStatus.SignedIn)?.account?.profile?.id
            account.status.collect { status ->
                val signedIn = status is AccountStatus.SignedIn
                val newAccountId = (status as? AccountStatus.SignedIn)?.account?.profile?.id
                if (signedIn && _state.value.localMode) {
                    prefs.edit().putBoolean("localMode", false).apply()
                    _state.update { it.copy(localMode = false) }
                }
                val signedOutReason = (status as? AccountStatus.SignedOut)?.reason
                if (signedOutReason != null) {
                    crashReports.log("account", "signed_out reason=${signedOutReason.rawValue}")
                }
                // Wait for regions.setActive before rebuilding host channels so initial relay
                // dials never observe active == false on cold start or sign-in.
                applyRegionsActive()
                rebuildVisibleHosts()
                // Retry offline/failed hosts immediately once the user signs in or switches accounts.
                if (signedIn && newAccountId != lastAccountId) {
                    hostModels.values.toList().forEach { it.remote?.retry() }
                }
                lastAccountId = newAccountId
            }
        }
        scope.launch {
            knownHostStore.hostsFlow.collect {
                rebuildVisibleHosts()
            }
        }
    }

    private var regionsSyncJob: Job? = null

    private suspend fun applyRegionsActive() {
        val signedIn = account.status.value is AccountStatus.SignedIn
        val active = signedIn && !_state.value.localMode && _state.value.relayEnabled
        regions.setActive(active)
        hostModels.values.forEach {
            it.refreshRelayPolicy()
            it.maybeBackfillDaemonAccount()
        }
    }

    private fun syncRegionsActive() {
        regionsSyncJob?.cancel()
        regionsSyncJob = scope.launch {
            applyRegionsActive()
        }
    }

    private fun rebuildVisibleHosts(removedHostIds: Collection<String> = emptyList()) {
        val currentAccountId = (account.status.value as? AccountStatus.SignedIn)?.account?.profile?.id
        val groups = knownHostStore.accountGroups(currentAccountId)
        val desiredIds = groups.current.map { it.id }.toSet()

        // Stop host channels that are no longer visible under the active account.
        val toRemove = hostModels.keys.filter { it !in desiredIds && it != demoHostId }
        for (id in toRemove) {
            pairingRequests.onHostDropped(id)
            clearLiveUpdateStateForHost(id)
            hostModels.remove(id)?.stop()
        }

        // Start channels for newly visible hosts, adopting freshly paired channels to avoid duplicate dials.
        for (known in groups.current) {
            if (known.id !in hostModels) {
                val adopted = pendingAdoptedChannels.remove(known.id)
                val ch = adopted ?: RemoteChannel(
                    host = known,
                    client = clientInfo,
                    deviceKey = { deviceKeyStore.key() },
                    store = knownHostStore,
                    relay = buildRelayAccess(),
                    // Use elapsedRealtime() so Doze sleep counts toward host silence detection.
                    nowMonotonicMs = { SystemClock.elapsedRealtime() },
                ).apply {
                    setCellularOnly(lastCellularOnly)
                    start()
                }
                hostModels[known.id] = HostModel(known, ch, deviceCache, this, drafts = drafts)
            }
        }

        val otherCount = groups.otherAccounts.values.sumOf { it.size }
        _state.update {
            it.copy(
                hosts = hostModels.values.toList(),
                otherAccountHostCount = otherCount,
            )
        }
        syncOwnRelays((toRemove + removedHostIds).distinct())
        syncWidgetsAndLiveNotifications()
    }

    fun buildRelayAccess(): RemoteChannel.RelayAccess = RemoteChannel.RelayAccess(
        main = regions.main,
        // Matches iOS AccountModel: always obtain short-lived relay tokens through regions.token()
        // instead of sending account access tokens directly to relays.
        token = { refused -> regions.token(refused) },
        regions = regions,
        allowed = { !_state.value.localMode && _state.value.relayEnabled },
        isSignedIn = { account.status.value is AccountStatus.SignedIn },
    )

    private var lastNetworkNotifyMs: Long = 0L
    @Volatile
    private var lastCellularOnly: Boolean = false

    /** 根据当前默认网络能力判断是否处于仅蜂窝移动网络（无 Wi-Fi / 以太网 / VPN）。 */
    private fun isCellularOnlyCapabilities(caps: NetworkCapabilities?): Boolean {
        if (caps == null) return false
        val hasCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val hasLocalOrVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        return hasCellular && !hasLocalOrVpn
    }

    private fun isCellularOnlyNetwork(cm: ConnectivityManager): Boolean {
        val active = cm.activeNetwork ?: return false
        return isCellularOnlyCapabilities(cm.getNetworkCapabilities(active))
    }

    private fun handleNetworkTransition(cellularOnly: Boolean? = null) {
        // ConnectivityManager 回调运行在 binder 线程，需切回主线程读取 hostModels，并在 IO 线程清理旧连接池
        scope.launch(Dispatchers.IO) {
            runCatching { OkHttpRelaySocket.evictConnections() }
            runCatching { AccountService.evictConnections() }
            runCatching { RelayRegionService.evictConnections() }
            runCatching { Discovery.evictConnections() }
        }
        scope.launch {
            hostModels.values.toList().forEach { it.remote?.networkChanged(cellularOnly = cellularOnly) }
        }
    }

    private fun observeNetworkChanges() {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        lastCellularOnly = runCatching { isCellularOnlyNetwork(cm) }.getOrDefault(false)
        runCatching {
            cm.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val cellular = runCatching { isCellularOnlyNetwork(cm) }.getOrDefault(false)
                        lastCellularOnly = cellular
                        handleNetworkTransition(cellularOnly = cellular)
                    }

                    override fun onLost(network: Network) {
                        val cellular = runCatching { isCellularOnlyNetwork(cm) }.getOrDefault(false)
                        lastCellularOnly = cellular
                        handleNetworkTransition(cellularOnly = cellular)
                    }

                    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                        // 仅当「是否仅蜂窝」状态发生翻转时触发切网通知，避免信号强弱波动引起无意义重探
                        val cellular = isCellularOnlyCapabilities(networkCapabilities)
                        if (cellular != lastCellularOnly) {
                            lastCellularOnly = cellular
                            handleNetworkTransition(cellularOnly = cellular)
                        }
                    }

                    override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastNetworkNotifyMs < 1_000L) return
                        lastNetworkNotifyMs = now
                        val cellular = runCatching { isCellularOnlyNetwork(cm) }.getOrDefault(false)
                        lastCellularOnly = cellular
                        handleNetworkTransition(cellularOnly = cellular)
                    }
                },
            )
        }
    }

    /** 仅用于本地 Debug 演示/自动化截图验证：载入完整演示主机数据而不触碰用户真实主机列表。 */
    fun loadDemoHostIfEmpty(bench: Boolean = false) {
        if (hostModels.isNotEmpty()) return
        val demoChannel = FixtureChannel.demo(nowMs = System.currentTimeMillis().toDouble(), bench = bench)
        this.demoChannel = demoChannel
        val demoKnown = KnownHost(
            name = "MacBook Pro",
            publicKey = ByteArray(32) { (it + 1).toByte() },
            addresses = listOf(DirectAddress("192.168.1.42", 42420)),
            platform = "macOS",
            version = "0.1.22",
            deviceName = Build.MODEL ?: "Pixel 8",
        )
        val model = HostModel(demoKnown, demoChannel, null, this, drafts = drafts)
        demoHostId = model.id
        hostModels[model.id] = model
        _state.update {
            it.copy(
                phase = AppPhase.Main,
                hosts = hostModels.values.toList(),
            )
        }
    }

    /** Plays the rest of the bench session's running turn on the demo computer, at an agent's pace. */
    fun playBenchTurn() {
        val channel = demoChannel ?: return
        scope.launch(Dispatchers.Default) { BenchThread.play(channel, System.currentTimeMillis().toDouble()) }
    }

    fun hostById(id: String): HostModel? = hostModels[id]

    fun finishWelcome() {
        _state.update { it.copy(phase = AppPhase.Main, openedPairingLink = null) }
        scope.launch(Dispatchers.IO) {
            prefs.edit().putBoolean("welcomeFinished", true).remove(ONBOARDING_STEPS).commit()
        }
    }

    /** The onboarding's steps as last left, so a launch after Android ended the app comes back to them. */
    fun savedOnboardingSteps(): List<String> =
        prefs.getString(ONBOARDING_STEPS, null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

    fun saveOnboardingSteps(steps: List<String>) {
        if (_state.value.phase != AppPhase.Welcome) return
        prefs.edit().putString(ONBOARDING_STEPS, steps.joinToString(",")).apply()
    }

    fun setSection(section: AppSection) {
        _state.update { it.copy(section = section, computerMenuOpen = false) }
    }

    fun setHostFilter(hostId: String?) {
        _state.update { it.copy(hostFilter = hostId, computerMenuOpen = false) }
    }

    fun setComputerMenuOpen(open: Boolean) {
        _state.update { it.copy(computerMenuOpen = open) }
    }

    fun setHomeGroupMode(mode: HomeGroupMode) {
        prefs.edit().putString("homeGroupMode", if (mode == HomeGroupMode.Project) "project" else "status").apply()
        _state.update { it.copy(homeGroupMode = mode) }
    }

    fun toggleFoldParent(parentKey: String) {
        val next = _state.value.foldedParents.toMutableSet()
        if (!next.add(parentKey)) next.remove(parentKey)
        prefs.edit().putStringSet("foldedParents", HashSet(next)).apply()
        _state.update { it.copy(foldedParents = next) }
    }

    fun toggleHomeGroup(groupKey: String) {
        val next = _state.value.collapsedHomeGroups.toMutableSet()
        if (!next.add(groupKey)) next.remove(groupKey)
        prefs.edit().putStringSet("collapsedHomeGroups", HashSet(next)).apply()
        _state.update { it.copy(collapsedHomeGroups = next) }
    }

    fun setUsageLimitView(view: UsageLimitView) {
        prefs.edit().putString("usageLimitView", if (view == UsageLimitView.Left) "left" else "used").apply()
        _state.update { it.copy(usageLimitView = view) }
    }

    /** Toggles whether a Bot is pinned at the top of Bot lists on this device. */
    fun togglePinBot(hostId: String, botId: String) {
        val next = botPrefsStore.togglePin(hostId, botId)
        _state.update { it.copy(pinnedBots = next) }
    }

    /** Explicitly pins or unpins a Bot on this device. */
    fun setBotPinned(hostId: String, botId: String, pinned: Boolean) {
        val next = botPrefsStore.setPinned(hostId, botId, pinned)
        _state.update { it.copy(pinnedBots = next) }
    }

    /** Updates the Bot list sort order across Home and Bots screens. */
    fun setBotSortMode(mode: BotSortMode) {
        if (_state.value.botSortMode == mode) return
        val saved = botPrefsStore.setSortMode(mode)
        _state.update { it.copy(botSortMode = saved) }
    }

    fun setShowFinishedSubAgents(on: Boolean) {
        prefs.edit().putBoolean("showFinishedSubAgents", on).apply()
        _state.update { it.copy(showFinishedSubAgents = on) }
    }

    fun setLocalMode(on: Boolean) {
        prefs.edit().putBoolean("localMode", on).apply()
        _state.update { it.copy(localMode = on) }
        syncRegionsActive()
        hostModels.values.forEach { it.remote?.relayChanged() }
    }

    fun setRelayEnabled(on: Boolean) {
        prefs.edit().putBoolean("relayEnabled", on).apply()
        _state.update { it.copy(relayEnabled = on) }
        syncRegionsActive()
        hostModels.values.forEach { it.remote?.relayChanged() }
    }

    /** Persists the user's global official relay preference, normalizing any legacy own selection. */
    fun setPreferredRelay(preference: RelayPreference) {
        val normalized = RelayDisplay.normalizeGlobalOfficialPreference(preference)
        if (_state.value.preferredRelay == normalized &&
            prefs.getString("preferredRelay", null) == normalized.rawValue
        ) {
            return
        }
        prefs.edit().putString("preferredRelay", normalized.rawValue).apply()
        _state.update { it.copy(preferredRelay = normalized) }
        scope.launch { regions.setPreference(normalized) }
    }

    /** Loads and normalizes the global official relay preference, migrating legacy own entries. */
    private fun loadNormalizedOfficialPreference(): RelayPreference {
        val stored = RelayPreference.fromRawValue(prefs.getString("preferredRelay", null))
        val normalized = RelayDisplay.normalizeGlobalOfficialPreference(stored)
        if (stored != normalized) {
            prefs.edit().putString("preferredRelay", normalized.rawValue).apply()
        }
        return normalized
    }

    /** Clears removed hosts and registers active paired host own-relay endpoints with the region service. */
    fun syncOwnRelays(removedHostIds: Collection<String> = emptyList()) {
        val endpoints = hostModels.values.mapNotNull { it.ownRelayEndpoint }
        val removed = removedHostIds.toList()
        scope.launch {
            for (id in removed) {
                regions.removeHost(id)
            }
            regions.registerOwnRelays(endpoints)
        }
    }

    /** Refreshes latency measurements across all official regions and known own relays. */
    suspend fun refreshRelaySpeeds() {
        val endpoints = hostModels.values.mapNotNull { it.ownRelayEndpoint }
        regions.registerOwnRelays(endpoints)
        syncRegionsActive()
        regions.setForeground(true)
        regions.failed()
        regions.measureAll()
    }

    fun setAppearance(mode: AppearanceMode) {
        prefs.edit().putString("appearance", mode.key).apply()
        _state.update { it.copy(appearance = mode) }
    }

    fun setTextSizeStep(step: TextSizeStep?) {
        val editor = prefs.edit()
        if (step == null) editor.remove("textSizeStep") else editor.putInt("textSizeStep", step.index)
        editor.apply()
        _state.update { it.copy(textSizeStep = step) }
    }

    /** 控制手机端底部悬浮导航栏是否展示图标下方的文字标签（默认仅图标，与 iOS 一致）。 */
    fun setShowTabBarLabels(show: Boolean) {
        prefs.edit().putBoolean("showTabBarLabels", show).apply()
        _state.update { it.copy(showTabBarLabels = show) }
    }

    /** 切换语言（跟随系统 / English / 简体中文），当场触发全量 Compose 重组无需重启。 */
    fun setLanguage(localeCode: String) {
        KettuStrings.currentLocale = localeCode
        prefs.edit().putString("language", localeCode).apply()
        _state.update { it.copy(language = localeCode, languageVersion = it.languageVersion + 1) }
        notifications.ensureChannels()
        syncWidgetsAndLiveNotifications()
    }

    fun setAppIcon(icon: KettuAppIcon) {
        AppIconSwitcher.apply(context, icon)
        _state.update { it.copy(appIcon = icon) }
        showToast(KettuStrings.t("App icon updated"))
    }

    fun setChosenDeviceName(name: String?) {
        val trimmed = name?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit().putString("chosenDeviceName", trimmed).apply()
        _state.update { it.copy(chosenDeviceName = trimmed) }
    }

    fun dismissStar() {
        prefs.edit().putBoolean("starDismissed", true).apply()
        _state.update { it.copy(starDismissed = true) }
    }

    internal fun preferFilePreview(kind: FilePreviewKind): Boolean =
        filePreviewPrefs.preferPreview(kind)

    internal fun setPreferFilePreview(kind: FilePreviewKind, preferPreview: Boolean) {
        filePreviewPrefs.setPreferPreview(kind, preferPreview)
    }

    fun showToast(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        _state.update { it.copy(toast = KettuToast(message = message, actionLabel = actionLabel, onAction = onAction)) }
    }

    fun dismissToast() {
        _state.update { it.copy(toast = null) }
    }

    fun navigateTo(route: AppRoute) {
        _navigationQueue.value = route
    }

    fun consumePendingRoute() {
        _navigationQueue.value = null
    }

    /** Notifies the pairing controller when a host comes online so it can fetch pending discovery requests. */
    fun onHostConnectedForPairing(host: HostModel) {
        pairingRequests.onHostConnected(HostModelPairingHandle(host))
    }

    /** Clears pending discovery requests when a host disconnects or is removed. */
    fun onHostDisconnectedForPairing(hostId: String) {
        pairingRequests.onHostDropped(hostId)
    }

    /** Routes `remote.discovery` and `remote.deviceJoined` admin events to [pairingRequests]. */
    fun onHostAdminPairingEvent(host: HostModel, event: HostAdminEvent) {
        pairingRequests.receive(event, HostModelPairingHandle(host))
    }

    /**
     * Brings the pending discovery request for [hostRef] to the front of the approval queue.
     * Accepts a known host ID, Ed25519 push signing ID, or relay host ID.
     */
    fun openDiscoveryRequest(hostRef: String) {
        if (_state.value.phase == AppPhase.Welcome && hostModels.isNotEmpty()) {
            finishWelcome()
        }
        val matched = hostModels.values.firstOrNull { host ->
            host.id == hostRef ||
                host.currentKnownHost.signingId == hostRef ||
                host.relayId == hostRef
        }
        pairingRequests.bringForward(matched?.id ?: hostRef)
    }

    /** 通过系统 Chrome Custom Tabs 发起 Kettu 账号 OAuth PKCE 登录。 */
    suspend fun signInWithBrowser(activityContext: Context): AccountStatus {
        return account.signIn { authUrl ->
            oauthResumeCancelJob?.cancel()
            val deferred = CompletableDeferred<String>()
            pendingOAuthCallback = deferred
            try {
                val customTabs = CustomTabsIntent.Builder().setShowTitle(true).build()
                customTabs.launchUrl(activityContext, Uri.parse(authUrl))
                deferred.await()
            } finally {
                // Its page went away: a callback that comes later completes from the kept sign-in.
                if (pendingOAuthCallback === deferred) pendingOAuthCallback = null
            }
        }
    }

    private val _resumedSignIn = MutableStateFlow<AccountStatus?>(null)

    /** How a sign-in ended whose callback came with no page waiting for it, as after Android ended the app. */
    val resumedSignIn: StateFlow<AccountStatus?> = _resumedSignIn.asStateFlow()

    fun consumeResumedSignIn() {
        _resumedSignIn.value = null
    }

    /**
     * Handles incoming external deep links and in-app `kettu://` links (OAuth callbacks,
     * `https://app.kettu.sh/pair#...` pairing links, `kettu://artifact/<id>[/<place>]`, and
     * `kettu://session/...`).
     */
    fun handleIncomingUri(uri: Uri, preferredHostId: String? = null) {
        val str = uri.toString()
        val scheme = uri.scheme?.lowercase()
        if (scheme == "sh.kettu.android" || scheme == "sh.kettu.ios" || scheme == "kettu") {
            val isCallback = uri.host.equals("callback", ignoreCase = true) ||
                uri.path?.contains("callback", ignoreCase = true) == true ||
                uri.getQueryParameter("code") != null
            if (isCallback) {
                completeOAuthCallbackUri(str)
                return
            }
        }
        if (scheme == "kettu") {
            handleKettuDeepLink(str, preferredHostId)
            return
        }
        if (scheme == "https" && uri.host in PAIRING_HOSTS &&
            (uri.path == "/pair" || uri.path.orEmpty().startsWith("/pair/"))
        ) {
            val code = uri.encodedFragment?.takeIf { it.isNotEmpty() }
            if (_state.value.phase == AppPhase.Welcome) {
                // The onboarding opens it over its own step, which Back returns to.
                _state.update { it.copy(openedPairingLink = OpenedPairingLink(code)) }
            } else {
                navigateTo(AppRoute.Pairing(initialLink = code))
            }
        }
    }

    private fun completeOAuthCallbackUri(rawUri: String) {
        oauthResumeCancelJob?.cancel()
        val waiting = pendingOAuthCallback
        pendingOAuthCallback = null
        if (waiting == null || !waiting.complete(rawUri)) {
            scope.launch { account.completeSignIn(rawUri)?.let { _resumedSignIn.value = it } }
        }
    }

    private fun handleKettuDeepLink(rawUri: String, preferredHostId: String?) {
        val parsed = KettuLink.parse(rawUri)
        if (parsed == KettuLink.OAuthCallback) {
            completeOAuthCallbackUri(rawUri)
            return
        }
        incomingLinkJob?.cancel()
        incomingLinkJob = scope.launch {
            // On cold start from an external link, wait briefly for paired hosts to finish connecting.
            if (hostModels.isNotEmpty() && hostModels.values.none { it.isOnline }) {
                val deadlineMs = SystemClock.elapsedRealtime() + COLD_START_LINK_WAIT_MS
                while (hostModels.values.none { it.isOnline } && SystemClock.elapsedRealtime() < deadlineMs) {
                    delay(100L)
                }
            }
            val handles = hostModels.values.map(::HostModelLinkHandle)
            when (
                val resolution = resolveKettuLink(
                    rawUri = rawUri,
                    hosts = handles,
                    preferredHostId = preferredHostId,
                    hostFilter = _state.value.hostFilter,
                    otherAccountHostCount = _state.value.otherAccountHostCount,
                )
            ) {
                is KettuLinkResolution.OAuth -> completeOAuthCallbackUri(resolution.rawUri)
                is KettuLinkResolution.OpenRoute -> {
                    val notice = resolution.noticeKey?.let { key ->
                        val arg = resolution.noticeArg
                        if (arg != null) KettuStrings.tf(key, arg) else KettuStrings.t(key)
                    }
                    if (notice != null) showToast(notice)
                    navigateTo(resolution.route)
                }
                is KettuLinkResolution.Notice -> {
                    val msg = resolution.arg?.let { KettuStrings.tf(resolution.messageKey, it) }
                        ?: KettuStrings.t(resolution.messageKey)
                    showToast(msg)
                }
            }
        }
    }

    fun consumeOpenedPairingLink() {
        _state.update { it.copy(openedPairingLink = null) }
    }

    /** Activity 回到可见态时调用：立即退出后台态并停止按需保活服务。 */
    fun onActivityStarted() {
        inBackground = false
        KettuKeepAliveService.stop(context)
        syncWidgetsAndLiveNotifications()
    }

    /** Activity 回到前台时调用：确保保活已停、自动续装已获权的更新包，并复位手动关闭授权浏览器后挂起的登录态。 */
    fun onActivityResumed() {
        inBackground = false
        KettuKeepAliveService.stop(context)
        syncWidgetsAndLiveNotifications()
        updater.onActivityResumed()
        val pending = pendingOAuthCallback ?: return
        oauthResumeCancelJob?.cancel()
        oauthResumeCancelJob = scope.launch {
            delay(600L)
            if (pendingOAuthCallback === pending && !pending.isCompleted) {
                cancelPendingOAuth()
            }
        }
    }

    /**
     * Activity 即将离开前台时调用（`onUserLeaveHint` / 非配置变更的 `onStop`）：
     * 趁进程仍处于前台退出窗口内评估并按需启动保活服务，避免等到 `ProcessLifecycleOwner.onStop`（约 700ms 后）进入深后台。
     */
    fun onActivityLeavingForeground() {
        inBackground = true
        syncWidgetsAndLiveNotifications(allowKeepAliveStart = true)
    }

    fun cancelPendingOAuth() {
        oauthResumeCancelJob?.cancel()
        pendingOAuthCallback?.completeExceptionally(SignInCancelledException())
        pendingOAuthCallback = null
    }

    /** 为未登录 daemon 代签发并挂载账号凭证的执行结果。 */
    internal sealed class DaemonAttachOutcome {
        data object NotNeeded : DaemonAttachOutcome()
        data class Attached(val accountId: String) : DaemonAttachOutcome()
        data class DeviceLimit(val devices: Int?, val maxDevices: Int?) : DaemonAttachOutcome()
        data object OtherAccount : DaemonAttachOutcome()
        data class Failed(val cause: Throwable) : DaemonAttachOutcome()
    }

    /** 判断当前已登录客户端是否需要为目标未登录 daemon 代签发账号并纳入设备额度（纯自建中继豁免）。 */
    internal fun needsDaemonAccountAttach(welcome: Welcome?): Boolean {
        if (_state.value.localMode) return false
        if (account.status.value !is AccountStatus.SignedIn) return false
        if (welcome == null || welcome.account != null) return false
        if (ACCOUNT_ATTACH_FEATURE !in welcome.features) return false
        val daemon = welcome.daemon ?: return false
        return !daemon.ownRelayOnly
    }

    /**
     * 向账号服务申请独立 daemon 凭证并通过加密通道发给对端 daemon；
     * 任一失败、并发撞车或取消场景均立即吊销已签发 refresh_token，避免僵尸设备占用额度。
     */
    internal suspend fun attachDaemonAccount(
        channel: RemoteChannel,
        welcome: Welcome,
        mode: DaemonDelegationMode,
    ): DaemonAttachOutcome {
        if (!needsDaemonAccountAttach(welcome)) return DaemonAttachOutcome.NotNeeded
        val clientInfo = welcome.daemon?.clientInfo ?: return DaemonAttachOutcome.NotNeeded
        val delegated = try {
            account.delegateDaemon(clientInfo, mode)
        } catch (e: AccountServiceException) {
            if (e.code == "device_limit") {
                return DaemonAttachOutcome.DeviceLimit(e.devices, e.maxDevices)
            }
            return DaemonAttachOutcome.Failed(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return DaemonAttachOutcome.Failed(e)
        }

        var keepToken = false
        return try {
            val result = HostClient(channel).accountAttach(delegated)
            when (result.status) {
                AccountAttachResult.Status.ATTACHED -> {
                    keepToken = true
                    channel.markDaemonAccountAttached(delegated.account.id)
                    scope.launch { runCatching { account.check() } }
                    DaemonAttachOutcome.Attached(delegated.account.id)
                }
                AccountAttachResult.Status.ALREADY_SIGNED_IN -> {
                    result.accountId?.let { channel.markDaemonAccountAttached(it) }
                    DaemonAttachOutcome.NotNeeded
                }
                AccountAttachResult.Status.OTHER_ACCOUNT -> DaemonAttachOutcome.OtherAccount
                AccountAttachResult.Status.UNSUPPORTED -> DaemonAttachOutcome.NotNeeded
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            DaemonAttachOutcome.Failed(e)
        } finally {
            if (!keepToken) {
                withContext(NonCancellable) {
                    runCatching { account.revokeDaemon(delegated.refreshToken) }
                }
            }
        }
    }

    /**
     * Pairs via a scanned or pasted pairing link over Noise_IKpsk1 and adopts the established channel.
     * [onConfirming] receives the 6-digit out-of-band verification code once the handshake finishes.
     */
    suspend fun pairWithCode(
        rawCode: String,
        onConfirming: (verificationCode: String) -> Unit = {},
    ): Result<KnownHost> {
        val trimmed = rawCode.trim()
        val parsed = PairingCode.parseLink(trimmed) ?: PairingCode.parseFragment(trimmed) ?: run {
            val shortCode = ShortPairingCode.normalize(trimmed)
                ?: return Result.failure(IllegalArgumentException(KettuStrings.t("Not a valid Kettu pairing code")))
            when (val redeemed = ShortPairingCode.redeem(shortCode, baseUrl = accountService.baseUrl)) {
                is ShortPairingCode.RedeemResult.Ok -> redeemed.code
                is ShortPairingCode.RedeemResult.Failed -> {
                    val error = when (redeemed.reason) {
                        ShortPairingCode.RedeemFailure.INVALID ->
                            IllegalArgumentException(KettuStrings.t("Not a valid Kettu pairing code"))
                        ShortPairingCode.RedeemFailure.NOT_FOUND ->
                            PairingException.CodeNotValid()
                        ShortPairingCode.RedeemFailure.RATE_LIMITED,
                        ShortPairingCode.RedeemFailure.UNREACHABLE,
                        -> PairingException.Unreachable()
                    }
                    return Result.failure(error)
                }
            }
        }
        if (parsed.needsAccount(regions.main) && account.status.value !is AccountStatus.SignedIn) {
            return Result.failure(PairingException.SignedOut())
        }
        val suggestedName = _state.value.chosenDeviceName ?: (Build.MODEL ?: "Android")
        val pairingDevice = PairingDevice(name = suggestedName, model = Build.MODEL ?: "Android")
        val expectedHostId = KnownHost(name = "", publicKey = parsed.hostKey).id
        val alreadyKnown = knownHostStore.hosts.any { it.id == expectedHostId }
        val ch = RemoteChannel(
            pairingCode = parsed,
            device = pairingDevice,
            client = clientInfo,
            deviceKey = { deviceKeyStore.key() },
            store = knownHostStore,
            relay = buildRelayAccess(),
            nowMonotonicMs = { SystemClock.elapsedRealtime() },
        )
        // 先登记待接管通道，防止 ch.pair() 内部落盘后 hostsFlow 触发 rebuildVisibleHosts 创建第二条重复连接
        pendingAdoptedChannels[expectedHostId] = ch
        return try {
            val paired = ch.pair(confirming = onConfirming)
            val welcome = ch.welcomeState.value
            if (welcome != null && needsDaemonAccountAttach(welcome)) {
                val mode = if (alreadyKnown) DaemonDelegationMode.EXISTING else DaemonDelegationMode.NEW
                val outcome = attachDaemonAccount(ch, welcome, mode)
                suspend fun rollbackNewPairing() {
                    if (!alreadyKnown) {
                        withContext(NonCancellable) {
                            welcome.deviceId?.let { devId ->
                                runCatching { HostClient(ch).removeDevice(devId) }
                            }
                            knownHostStore.remove(paired.id)
                        }
                    }
                }
                when (outcome) {
                    is DaemonAttachOutcome.DeviceLimit -> {
                        rollbackNewPairing()
                        throw PairingException.DeviceLimit(outcome.devices, outcome.maxDevices)
                    }
                    is DaemonAttachOutcome.OtherAccount -> {
                        rollbackNewPairing()
                        throw PairingException.Closing(ClosingReason.OTHER_ACCOUNT)
                    }
                    is DaemonAttachOutcome.Failed -> {
                        if (!alreadyKnown) {
                            rollbackNewPairing()
                            throw PairingException.Unreachable()
                        }
                    }
                    is DaemonAttachOutcome.Attached,
                    is DaemonAttachOutcome.NotNeeded,
                    -> Unit
                }
            }
            val finalPaired = ch.host
            // 若该电脑此前已配对（重新配对），用新配对通道替换旧 HostModel
            val existing = hostModels[finalPaired.id]
            if (existing != null && existing.channel !== ch) {
                pendingAdoptedChannels.remove(finalPaired.id)
                hostModels.remove(finalPaired.id)?.stop()
                hostModels[finalPaired.id] = HostModel(finalPaired, ch, deviceCache, this, drafts = drafts)
            }
            knownHostStore.save(finalPaired)
            rebuildVisibleHosts()
            Result.success(finalPaired)
        } catch (e: Throwable) {
            // Closing the channel frees the code on the computer for another try, cancelled or not.
            pendingAdoptedChannels.remove(expectedHostId, ch)
            ch.stop()
            if (e is CancellationException) throw e
            Result.failure(e)
        }
    }

    /**
     * Every computer of the account with its state: the relay's list and the account's clients read
     * at once; null when the account's clients could not be read.
     */
    suspend fun accountComputers(): AccountComputerList? = coroutineScope {
        val listing = async { accountHosts() }
        val reading = async {
            try {
                account.clients()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
        val relay = listing.await()
        val clients = reading.await() ?: return@coroutineScope null
        val accountId = (account.status.value as? AccountStatus.SignedIn)?.account?.profile?.id
        AccountComputerList(
            rows = AccountComputer.merge(
                listed = (relay as? AccountHosts.Listed)?.hosts,
                clients = clients,
                known = knownHostStore.hosts,
                accountId = accountId,
            ),
            relay = relay,
        )
    }

    private var lastAutoHealAtMs: Long = 0L

    /** The account's computers the relay lists, the ones this device has among them. */
    private suspend fun accountHosts(): AccountHosts {
        if (_state.value.localMode || !_state.value.relayEnabled) return AccountHosts.Unavailable
        val snapshot = regions.snapshot()
        val mainOrigin = Relay.origin(regions.main) ?: regions.main
        val endpointsByOrigin = LinkedHashMap<String, RelayEndpoint>()
        val mainRegion = snapshot.findRegionByOrigin(mainOrigin)
        endpointsByOrigin[mainOrigin] = RelayEndpoint(origin = mainOrigin, pin = mainRegion?.pin)
        for (region in snapshot.regions) {
            val origin = Relay.origin(region.origin) ?: region.origin
            endpointsByOrigin.putIfAbsent(origin, RelayEndpoint(origin = origin, pin = region.pin))
        }
        val token = regions.token()
        // A region relay never gets the account's own token, only a relay token.
        val allowedOrigins = regions.allowed(endpointsByOrigin.keys.toList())
        val endpoints = allowedOrigins.mapNotNull { endpointsByOrigin[it] }
        val result = Discovery.accountHosts(endpoints = endpoints, token = token, pairedPublicKeys = emptySet())
        if (result is AccountHosts.Listed) {
            OfflineRelayAutoHeal.heal(
                discovered = result.hosts,
                knownHostStore = knownHostStore,
                regions = regions,
                main = mainOrigin,
                channelFor = { hostId ->
                    val model = hostModels[hostId]
                    val remote = model?.remote
                    if (remote != null) {
                        OfflineRelayAutoHeal.handle(remote) { model.isOnline }
                    } else {
                        null
                    }
                },
            )
        }
        return result
    }

    private fun healOfflineHostsIfNeeded() {
        if (account.status.value !is AccountStatus.SignedIn) return
        if (_state.value.localMode || !_state.value.relayEnabled) return
        val hasOfflineKnown = hostModels.values.any { !it.isOnline && !it.currentKnownHost.wasRemoved }
        if (!hasOfflineKnown) return
        val now = SystemClock.elapsedRealtime()
        if (lastAutoHealAtMs != 0L && (now - lastAutoHealAtMs) < OFFLINE_AUTO_HEAL_COOLDOWN_MS) return
        lastAutoHealAtMs = now
        scope.launch {
            runCatching { accountHosts() }
        }
    }

    /** Removes a paired host, clears its offline caches, and unregisters its own relay from probing. */
    fun removeHost(hostId: String) {
        pairingRequests.onHostDropped(hostId)
        clearLiveUpdateStateForHost(hostId)
        hostModels.remove(hostId)?.let {
            it.stopSavingDrafts()
            it.stop()
        }
        knownHostStore.remove(hostId)
        deviceCache.remove(hostId)
        drafts.remove(hostId)
        val prefix = "project:$hostId:"
        val remainingGroups = _state.value.collapsedHomeGroups.filterNot { it.startsWith(prefix) }.toSet()
        if (remainingGroups.size != _state.value.collapsedHomeGroups.size) {
            prefs.edit().putStringSet("collapsedHomeGroups", HashSet(remainingGroups)).apply()
            _state.update { it.copy(collapsedHomeGroups = remainingGroups) }
        }
        val remainingPinnedBots = botPrefsStore.removeHost(hostId)
        _state.update { it.copy(pinnedBots = remainingPinnedBots) }
        rebuildVisibleHosts(removedHostIds = listOf(hostId))
    }

    fun onEnterForeground() {
        inBackground = false
        KettuKeepAliveService.stop(context)
        lock.onEnterForeground()
        pairingRequests.expire()
        syncOwnRelays()
        scope.launch { regions.setForeground(true) }
        hostModels.values.forEach { it.onEnterForeground() }
        if (account.status.value is AccountStatus.SignedIn) {
            scope.launch { account.check() }
            healOfflineHostsIfNeeded()
        }
    }

    fun onEnterBackground() {
        inBackground = true
        lock.onEnterBackground()
        scope.launch { regions.setForeground(false) }
        hostModels.values.forEach { it.onEnterBackground() }
        // 退入后台前立即将防抖队列中的最新项目/会话变更刷入磁盘，防止进程被系统回收后复活旧缓存
        deviceCache.flush()
        drafts.flush()
        // ProcessLifecycleOwner.onStop 约延迟 700ms 才回调，此时已处深后台：仅维持/更新已启动的保活，不再新起服务
        syncWidgetsAndLiveNotifications(allowKeepAliveStart = false)
    }

    /** Synchronizes Android Live Updates, on-demand keep-alive service, and Glance widgets. */
    fun syncWidgetsAndLiveNotifications(allowKeepAliveStart: Boolean = false) {
        val nowMs = System.currentTimeMillis()
        val allHosts = hostModels.values.toList()
        val appInForeground = !inBackground

        val waitingSessions = allHosts.flatMap { h ->
            val hostState = h.state.value
            hostState.sessions
                .filter { it.permissionCount > 0 && it.prepared == null && !hostState.isSessionArchived(it.id) }
                .map { h to it }
        }
        val runningSessions = allHosts.flatMap { h ->
            val hostState = h.state.value
            hostState.sessions
                .filter { it.status.isRunning && it.prepared == null && !hostState.isSessionArchived(it.id) }
                .map { h to it }
        }
        val totalWaiting = waitingSessions.sumOf { it.second.permissionCount }

        val snapshots = ArrayList<LiveSessionSnapshot>()
        val presentKeys = LinkedHashSet<String>()
        for (h in allHosts) {
            val hostState = h.state.value
            val choices = h.cachedNotificationChoices
            val agentNames = hostState.agents.associate { it.id to it.name }
            for (s in hostState.sessions) {
                val snap = LiveSessionSnapshot(
                    hostId = h.id,
                    hostName = hostState.name,
                    sessionId = s.id,
                    agentId = s.agentId,
                    agentName = agentNames[s.agentId] ?: s.agentId.substringBefore("~"),
                    title = s.title,
                    description = s.description,
                    status = s.status,
                    attention = s.attention,
                    permissionCount = s.permissionCount,
                    origin = s.origin,
                    missing = s.missing,
                    archived = hostState.isSessionArchived(s.id),
                    prepared = s.prepared != null,
                    updatedAtMs = s.updatedAt.toLong(),
                    turnStartedAtMs = s.turnStartedAt?.toLong(),
                    plan = s.plan,
                    lastTurn = s.lastTurn,
                    isShowingInForeground = h.isShowing(s.id),
                    choices = choices,
                    hostOnline = h.isOnline,
                )
                snapshots.add(snap)
                presentKeys.add(snap.key)
            }
        }

        pruneLiveDigests(presentKeys)
        val liveFeatureEnabled = notifications.enabled && notifications.liveUpdatesEnabled && notifications.hasPermission()

        if (notifications.supportsPromotedLiveUpdates()) {
            notifications.cancelLegacyLiveWaiting()
            val reduced = if (liveFeatureEnabled) {
                liveUpdateReducer.reduce(
                    sessions = snapshots,
                    digests = liveDigestsByKey,
                    appInForeground = appInForeground,
                    showLockScreenDetails = notifications.showLockScreenDetails,
                    nowMs = nowMs,
                )
            } else {
                liveUpdateReducer.reset()
                clearAllLiveDigests()
                LiveUpdateState.Idle
            }
            liveUpdates.render(
                state = reduced,
                enabled = notifications.enabled && notifications.liveUpdatesEnabled,
                hasPermission = notifications.hasPermission(),
                nowMs = nowMs,
            )
            if (liveFeatureEnabled && reduced.canFetchDigest && notifications.canPostPromotedNotifications()) {
                maybeFetchLeadDigest(reduced)
            }
        } else {
            val eligibleWaiting = waitingSessions.filter { (h, s) ->
                val choices = h.cachedNotificationChoices
                choices.permission &&
                    s.id !in choices.muted &&
                    !s.missing &&
                    s.origin != SessionOrigin.SUBAGENT &&
                    !(appInForeground && h.isShowing(s.id))
            }
            val eligibleWaitingCount = eligibleWaiting.sumOf { it.second.permissionCount }
            val firstWaiting = eligibleWaiting.firstOrNull()
            notifications.updateLiveWaiting(
                waitingCount = eligibleWaitingCount,
                latestHostId = firstWaiting?.first?.id,
                latestHostName = firstWaiting?.first?.state?.value?.name,
                latestSessionId = firstWaiting?.second?.id,
                latestSessionTitle = firstWaiting?.second?.title,
                latestSummary = firstWaiting?.second?.description,
                details = firstWaiting?.first?.cachedNotificationChoices?.details ?: true,
            )
        }

        // Sync keep-alive AFTER LiveUpdatesController.render() so API 36+ backgrounding can attach
        // startForeground() directly to the promoted Live Update notification without duplicates.
        KettuKeepAliveService.sync(
            context = context,
            notificationsEnabled = notifications.enabled,
            featureEnabled = notifications.keepAliveInBackgroundEnabled,
            hasNotificationPermission = notifications.hasPermission(),
            inBackground = inBackground,
            allowStart = allowKeepAliveStart,
            runningSessions = runningSessions.size,
            waitingRequests = totalWaiting,
        )

        val topItems = (waitingSessions + runningSessions).distinctBy { it.second.id }.take(2).map { (h, s) ->
            WidgetSessionItem(
                title = s.title.orEmpty().ifBlank { KettuStrings.t("Untitled session") },
                hostName = h.state.value.name,
                waiting = s.permissionCount > 0,
                running = s.status.isRunning,
            )
        }
        val planAccounts = allHosts
            .flatMap { it.state.value.agents }
            .filter { it.limits.isNotEmpty() }
            .take(4)
            .map { agent ->
                val tightest = agent.limits.maxByOrNull { it.usedPercent ?: 0.0 }
                WidgetPlanAccount(
                    name = agent.name,
                    plan = agent.account?.tier ?: agent.account?.label.orEmpty(),
                    windowLabel = tightest?.label ?: "Weekly",
                    percent = tightest?.usedPercent?.toInt() ?: 0,
                    resetText = tightest?.resetsAt?.let { formatResetCountdown(it) }.orEmpty(),
                )
            }
        scope.launch(Dispatchers.IO) {
            WidgetSnapshotStore.saveSessions(
                context,
                WidgetSessionsSnapshot(
                    waitingCount = totalWaiting,
                    runningCount = runningSessions.size,
                    topSessions = topItems,
                ),
            )
            if (planAccounts.isNotEmpty()) {
                WidgetSnapshotStore.savePlan(
                    context,
                    WidgetPlanSnapshot(accounts = planAccounts),
                )
            }
        }
    }

    /**
     * Event-driven, on-demand digest fetcher for the single current lead session.
     * Runs only when promoted notifications are allowed, details are unredacted, and the host is
     * online: fetches `sessions.outline` at most once per turn start, and `sessions.outputs` only
     * when the plan signature changes or on terminal DONE/ERROR transitions.
     */
    private fun maybeFetchLeadDigest(state: LiveUpdateState) {
        val leadKey = state.leadKey ?: return
        val hostId = state.leadHostId ?: return
        val sessionId = state.leadSessionId ?: return
        val host = hostModels[hostId] ?: return
        if (!host.isOnline) return

        val turnKey = state.digestTurnKey
        if (turnKey != null && liveOutlineFetchedTurnByKey[leadKey] != turnKey) {
            val inflightId = "outline:$turnKey"
            if (liveDigestInFlightKeys.add(inflightId)) {
                liveOutlineFetchedTurnByKey[leadKey] = turnKey
                scope.launch {
                    try {
                        val entries = runCatching { host.client.outline(sessionId) }.getOrNull()
                        if (entries != null && hostModels[hostId] === host) {
                            val latestPrompt = entries.lastOrNull { it.text.isNotBlank() }?.text
                            val cleaned = LiveUpdateMarkdown.summarize(latestPrompt, 140).takeIf { it.isNotBlank() }
                            val prev = liveDigestsByKey[leadKey] ?: LiveSessionDigest()
                            liveDigestsByKey[leadKey] = prev.copy(
                                userPrompt = cleaned,
                                promptTurnKey = turnKey,
                            )
                            syncWidgetsAndLiveNotifications()
                        }
                    } finally {
                        liveDigestInFlightKeys.remove(inflightId)
                    }
                }
            }
        }

        val planSigKey = state.digestPlanSignature
        if (planSigKey != null && liveOutputsFetchedPlanByKey[leadKey] != planSigKey) {
            val inflightId = "outputs_plan:$planSigKey"
            if (liveDigestInFlightKeys.add(inflightId)) {
                liveOutputsFetchedPlanByKey[leadKey] = planSigKey
                val expectedPlanSig = LiveUpdateReducer.planSignature(state.leadPlan)
                scope.launch {
                    try {
                        val outputs = runCatching { host.client.sessionOutputs(sessionId) }.getOrNull()
                        if (outputs != null && hostModels[hostId] === host) {
                            val prev = liveDigestsByKey[leadKey] ?: LiveSessionDigest()
                            liveDigestsByKey[leadKey] = prev.copy(
                                planItems = outputs.plan.orEmpty(),
                                planSignature = expectedPlanSig,
                            )
                            syncWidgetsAndLiveNotifications()
                        }
                    } finally {
                        liveDigestInFlightKeys.remove(inflightId)
                    }
                }
            }
        }

        val terminalKey = state.digestTerminalKey
        if (terminalKey != null && liveOutputsFetchedTerminalByKey[leadKey] != terminalKey) {
            val inflightId = "outputs_terminal:$terminalKey"
            if (liveDigestInFlightKeys.add(inflightId)) {
                liveOutputsFetchedTerminalByKey[leadKey] = terminalKey
                scope.launch {
                    try {
                        val outputs = runCatching { host.client.sessionOutputs(sessionId) }.getOrNull()
                        if (outputs != null && hostModels[hostId] === host) {
                            val summary = LiveUpdateMarkdown.summarize(outputs.reply, 200).takeIf { it.isNotBlank() }
                            val prev = liveDigestsByKey[leadKey] ?: LiveSessionDigest()
                            liveDigestsByKey[leadKey] = prev.copy(
                                replySummary = summary,
                                replyTurnKey = terminalKey,
                                planItems = outputs.plan ?: prev.planItems,
                            )
                            syncWidgetsAndLiveNotifications()
                        }
                    } finally {
                        liveDigestInFlightKeys.remove(inflightId)
                    }
                }
            }
        }
    }

    private fun pruneLiveDigests(presentKeys: Set<String>) {
        liveDigestsByKey.keys.retainAll(presentKeys)
        liveOutlineFetchedTurnByKey.keys.retainAll(presentKeys)
        liveOutputsFetchedPlanByKey.keys.retainAll(presentKeys)
        liveOutputsFetchedTerminalByKey.keys.retainAll(presentKeys)
    }

    private fun clearLiveUpdateStateForHost(hostId: String) {
        val prefix = "$hostId:"
        liveUpdateReducer.removeHost(hostId)
        liveDigestsByKey.keys.removeAll { it.startsWith(prefix) }
        liveOutlineFetchedTurnByKey.keys.removeAll { it.startsWith(prefix) }
        liveOutputsFetchedPlanByKey.keys.removeAll { it.startsWith(prefix) }
        liveOutputsFetchedTerminalByKey.keys.removeAll { it.startsWith(prefix) }
        liveDigestInFlightKeys.removeAll { it.contains(prefix) }
    }

    private fun clearAllLiveDigests() {
        liveDigestsByKey.clear()
        liveOutlineFetchedTurnByKey.clear()
        liveOutputsFetchedPlanByKey.clear()
        liveOutputsFetchedTerminalByKey.clear()
        liveDigestInFlightKeys.clear()
    }

    private fun formatResetCountdown(resetsAtMs: Double): String {
        val remainSec = ((resetsAtMs - System.currentTimeMillis()) / 1000.0).toLong()
        if (remainSec <= 0L) return ""
        val hours = remainSec / 3600L
        val mins = (remainSec % 3600L) / 60L
        return when {
            hours >= 24L -> "${hours / 24L}d ${hours % 24L}h"
            hours > 0L -> "${hours}h ${mins}m"
            else -> "${mins.coerceAtLeast(1L)}m"
        }
    }

    /** 清理本机缓存目录（仅删本机副本，不影响电脑上的会话与设置）。 */
    fun clearCache(kind: String) {
        when (kind) {
            "sessions" -> deviceCache.removeAll()
            "artifacts" -> File(context.cacheDir, "artifacts").deleteRecursively()
            "favicons" -> File(context.cacheDir, "image_cache").deleteRecursively()
        }
        showToast(KettuStrings.t("Cleared"))
    }

    fun cacheSizeBytes(kind: String): Long {
        val target = when (kind) {
            "sessions" -> File(context.cacheDir, "kettu_device_cache")
            "artifacts" -> File(context.cacheDir, "artifacts")
            else -> File(context.cacheDir, "image_cache")
        }
        return directoryBytes(target)
    }

    private fun directoryBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    companion object {
        const val DEMO_HOST_ID = "demo-local-host"
        private const val ONBOARDING_STEPS = "onboardingSteps"
        private const val KEY_PINNED_BOTS = "pinnedBots"
        private const val KEY_BOT_SORT_MODE = "botSortMode"
        private const val OFFLINE_AUTO_HEAL_COOLDOWN_MS = 60_000L
        private const val COLD_START_LINK_WAIT_MS = 2_500L
        private val PAIRING_HOSTS = setOf("kettu.sh", "app.kettu.sh")
    }
}
