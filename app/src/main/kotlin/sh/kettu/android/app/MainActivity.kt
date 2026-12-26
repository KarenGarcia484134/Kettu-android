package sh.kettu.android.app

import android.content.ComponentCallbacks
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import sh.kettu.android.BuildConfig
import sh.kettu.android.system.AppIconSwitcher
import sh.kettu.android.system.AppLockController
import sh.kettu.android.system.AppShortcutsController
import sh.kettu.android.system.AppUpdateDownloadService
import sh.kettu.android.system.BiometricHelper
import sh.kettu.android.system.InternalIntentAuth
import sh.kettu.android.system.KettuLockCoverScreen
import sh.kettu.android.system.KettuNotificationManager
import sh.kettu.android.system.LiveUpdatesController
import sh.kettu.android.system.RecentsPrivacyBlurOverlay
import sh.kettu.android.system.SplashThemeSync
import sh.kettu.android.system.Traces
import sh.kettu.android.system.openDeviceSecuritySettings
import sh.kettu.android.theme.KettuTheme
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.SystemBarsFollowTheme
import sh.kettu.android.theme.SystemDarkThemeTracker
import sh.kettu.android.ui.common.AppOrientationLock
import sh.kettu.android.ui.common.LocalAppLocked
import sh.kettu.android.ui.settings.createSecureScreenObserver
import sh.kettu.kit.model.ExternalShortcutDestination
import sh.kettu.kit.push.PushNotice

/**
 * Kettu Android 主 Activity。
 * 支持 Edge-to-Edge 全屏绘制、预测性返回、OAuth/AppLinks 深度链接、生物识别锁屏遮罩与 0.2s 后台模糊保护。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        /** The saved instance state's key for the tab in front. */
        private const val SECTION = "section"

        /** Deep-link extras used by Glance widgets and shortcuts. */
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_OPEN_USAGE_HOST_ID = "open_usage_host_id"
        const val EXTRA_OPEN_ROUTINES_HOST_ID = "open_routines_host_id"
        const val EXTRA_OPEN_NEW_SESSION = "open_new_session"
    }

    private val appModel: AppModel
        get() = (application as KettuApplication).appModel

    private val secureScreen by lazy { createSecureScreenObserver(this) }

    /**
     * Tracks the OS dark/light mode explicitly because `MainActivity` handles `uiMode` in
     * `android:configChanges`; Compose's `LocalConfiguration` can miss `uiMode` transitions that
     * occur while the activity is stopped in the background.
     */
    private var systemDarkTheme by mutableStateOf(false)
    private lateinit var systemDarkTracker: SystemDarkThemeTracker

    private val appConfigCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            if (::systemDarkTracker.isInitialized) {
                val next = systemDarkTracker.onApplicationConfig(newConfig.uiMode)
                if (systemDarkTheme != next) systemDarkTheme = next
            }
        }

        @Deprecated("Required by ComponentCallbacks")
        override fun onLowMemory() = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Traces.section(Traces.START_ACTIVITY) {
            installSplashScreen()
            super.onCreate(savedInstanceState)
            systemDarkTracker = SystemDarkThemeTracker(
                initialActivityUiMode = resources.configuration.uiMode,
                initialApplicationUiMode = applicationContext.resources.configuration.uiMode,
            )
            systemDarkTheme = systemDarkTracker.isDark
            application.registerComponentCallbacks(appConfigCallbacks)
            // 手机默认锁定竖屏，仅在查看器内动态放开横屏；平板自由旋转（对齐 iOS OrientationLock）
            AppOrientationLock.apply(this)
            AppIconSwitcher.onStart(applicationContext, launchedFrom = intent.component)
            enableEdgeToEdge()
            secureScreen.sync()
            loadDemoHost(intent)
            if (savedInstanceState == null) {
                handleIntent(intent)
            } else {
                // Recreated, as after a font size change or a process death: its intent was handled
                // before, and the pages come back from the saved state, the tab in front from here.
                savedInstanceState.getString(SECTION)
                    ?.let { name -> AppSection.entries.firstOrNull { it.name == name } }
                    ?.takeIf { it != appModel.state.value.section }
                    ?.let(appModel::setSection)
            }
        }

        setContent {
            val ui by appModel.state.collectAsState()
            LaunchedEffect(ui.appIcon) { SplashThemeSync.sync(this@MainActivity, ui.appIcon) }

            KettuTheme(
                appearance = ui.appearance,
                textSizeStep = ui.textSizeStep,
                languageVersion = ui.languageVersion,
                appIcon = ui.appIcon,
                systemDarkTheme = systemDarkTheme,
                themeStore = appModel.themeStore,
            ) {
                SystemBarsFollowTheme(this@MainActivity)
                // The benches find views by their test tags.
                AppLockGate(
                    lock = appModel.lock,
                    activity = this@MainActivity,
                    modifier = Modifier.semantics { testTagsAsResourceId = true },
                ) {
                    KettuRootEntry(app = appModel, activity = this@MainActivity)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        syncSystemDarkTheme()
        secureScreen.start()
        appModel.lock.attach(this)
        appModel.onActivityStarted()
    }

    override fun onResume() {
        super.onResume()
        syncSystemDarkTheme()
        secureScreen.sync()
        appModel.onActivityResumed()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            syncSystemDarkTheme()
        }
    }

    override fun onDestroy() {
        application.unregisterComponentCallbacks(appConfigCallbacks)
        super.onDestroy()
    }

    private fun syncSystemDarkTheme() {
        if (!::systemDarkTracker.isInitialized) return
        val next = systemDarkTracker.reconcile(
            activityUiMode = resources.configuration.uiMode,
            applicationUiMode = applicationContext.resources.configuration.uiMode,
        )
        if (systemDarkTheme != next) {
            systemDarkTheme = next
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        appModel.onActivityLeavingForeground()
    }

    override fun onStop() {
        secureScreen.stop()
        appModel.lock.detach(this)
        if (!isChangingConfigurations) {
            appModel.onActivityLeavingForeground()
        }
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SECTION, appModel.state.value.section.name)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::systemDarkTracker.isInitialized) {
            val next = systemDarkTracker.onActivityConfig(newConfig.uiMode)
            if (systemDarkTheme != next) systemDarkTheme = next
        }
        // Re-evaluate portrait lock when unfolding/folding a foldable or resizing into tablet width.
        AppOrientationLock.apply(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        loadDemoHost(intent)
        handleIntent(intent)
    }

    /** The demo computer of Debug and bench builds, which a recreated activity's pages need too. */
    private fun loadDemoHost(intent: Intent?) {
        if ((BuildConfig.DEBUG || BuildConfig.BENCH) && intent?.getBooleanExtra("kettu_demo", false) == true) {
            appModel.loadDemoHostIfEmpty(bench = intent.getBooleanExtra("kettu_bench", false))
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        if ((BuildConfig.DEBUG || BuildConfig.BENCH) && intent.getBooleanExtra("kettu_bench_stream", false)) {
            appModel.playBenchTurn()
        }
        intent.data?.let { uri ->
            if (appModel.handleShortcutUri(uri.toString())) return
            appModel.handleIncomingUri(uri)
            return
        }
        // Only honor extra-driven actions when signed by Kettu's own notifications or widgets.
        if (!InternalIntentAuth.verify(this, intent)) return
        val shortcutId = intent.getStringExtra(AppShortcutsController.EXTRA_SHORTCUT_ID)
        if (!shortcutId.isNullOrBlank() && appModel.handleShortcutUri(shortcutId)) {
            return
        }
        val discoveryHostId = intent.getStringExtra(KettuNotificationManager.EXTRA_DISCOVERY_HOST_ID)
        if (!discoveryHostId.isNullOrBlank()) {
            appModel.openDiscoveryRequest(discoveryHostId)
            return
        }
        val pushRaw = intent.getStringExtra(PushNotice.USER_INFO_KEY)
        if (!pushRaw.isNullOrBlank()) {
            val notice = PushNotice.fromUserInfo(mapOf(PushNotice.USER_INFO_KEY to pushRaw))
            if (notice?.kind == PushNotice.Kind.DISCOVERY_REQUEST) {
                appModel.openDiscoveryRequest(notice.host)
                return
            }
        }
        if (intent.getBooleanExtra(AppShortcutsController.EXTRA_OPEN_SEARCH, false)) {
            appModel.openExternalShortcut(ExternalShortcutDestination.Search())
            return
        }
        if (intent.getBooleanExtra(AppShortcutsController.EXTRA_OPEN_PAIRING, false)) {
            appModel.openExternalShortcut(ExternalShortcutDestination.ScanPairingCode)
            return
        }
        if (intent.getBooleanExtra(LiveUpdatesController.EXTRA_OPEN_OVERVIEW, false)) {
            appModel.navigateTo(AppRoute.Overview)
            return
        }
        if (intent.getBooleanExtra(AppUpdateDownloadService.EXTRA_OPEN_APP_UPDATE, false)) {
            val autoInstall = intent.getBooleanExtra(AppUpdateDownloadService.EXTRA_AUTO_INSTALL_UPDATE, false)
            appModel.openAppUpdateFromNotification(autoLaunchInstaller = autoInstall)
            return
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_NEW_SESSION, false)) {
            val preferredHost = intent.getStringExtra(KettuNotificationManager.EXTRA_HOST_ID)?.takeIf { it.isNotBlank() }
            appModel.navigateTo(AppRoute.NewSession(NewSessionTarget(hostId = preferredHost)))
            return
        }
        if (intent.hasExtra(EXTRA_OPEN_USAGE_HOST_ID)) {
            val usageHostId = intent.getStringExtra(EXTRA_OPEN_USAGE_HOST_ID)?.takeIf { it.isNotBlank() }
            appModel.openExternalUsage(usageHostId)
            return
        }
        if (intent.hasExtra(EXTRA_OPEN_ROUTINES_HOST_ID)) {
            val routinesHostId = intent.getStringExtra(EXTRA_OPEN_ROUTINES_HOST_ID)?.takeIf { it.isNotBlank() }
            appModel.openExternalRoutines(routinesHostId)
            return
        }
        val hostId = intent.getStringExtra(KettuNotificationManager.EXTRA_HOST_ID)
        val taskId = intent.getStringExtra(EXTRA_TASK_ID)
        if (!hostId.isNullOrBlank() && !taskId.isNullOrBlank()) {
            appModel.openExternalTask(hostId, taskId)
            return
        }
        val sessionId = intent.getStringExtra(KettuNotificationManager.EXTRA_SESSION_ID)
        if (!hostId.isNullOrBlank() && !sessionId.isNullOrBlank()) {
            val typed = intent.getStringExtra(KettuNotificationManager.EXTRA_TYPED_ANSWER)
            val requestId = intent.getStringExtra(KettuNotificationManager.EXTRA_REQUEST_ID)
            if (typed != null && requestId != null) {
                appModel.openTypedAnswer(hostId, sessionId, requestId, typed)
                return
            }
            appModel.openExternalSession(hostId, sessionId)
        }
    }
}

/**
 * Kettu's screens behind the app lock: blurred while Kettu is out of sight or locked, under the
 * lock cover while locked, asking to unlock as soon as it locks.
 */
@Composable
internal fun AppLockGate(
    lock: AppLockController,
    activity: FragmentActivity,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val locked by lock.locked.collectAsState()
    val obscured by lock.obscured.collectAsState()
    val lockFailure by lock.lockFailure.collectAsState()
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // When returning from Android security settings after setting up a screen lock, clear the
    // unavailability notice and immediately prompt to unlock.
    DisposableEffect(lifecycleOwner, activity, lock) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME &&
                lock.locked.value &&
                lock.lockFailure.value?.needsDeviceSetup == true &&
                BiometricHelper.isAvailable(activity)
            ) {
                lock.clearLockFailure()
                lock.unlock(activity, KettuStrings.t("Unlock Kettu"))
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (obscured || locked) Modifier.blur(20.dp) else Modifier)
                .then(if (locked) Modifier.clearAndSetSemantics { } else Modifier),
        ) {
            CompositionLocalProvider(LocalAppLocked provides locked) {
                content()
            }
        }

        // Modifier.blur draws nothing before Android 12, so the content is hidden outright there.
        if ((obscured || locked) && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Box(modifier = Modifier.fillMaxSize().background(Palette.colors.app))
        }

        RecentsPrivacyBlurOverlay(lock = lock)

        AnimatedVisibility(
            visible = locked,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            KettuLockCoverScreen(
                onUnlock = { lock.unlock(activity, KettuStrings.t("Unlock Kettu")) },
                failure = lockFailure,
                onOpenSecuritySettings = { openDeviceSecuritySettings(activity) },
            )
        }

        LaunchedEffect(locked) {
            if (locked) {
                // A field under the cover would keep the keyboard and take what is typed.
                focusManager.clearFocus(force = true)
                lock.unlock(activity, KettuStrings.t("Unlock Kettu"))
            }
        }
    }
}

/**
 * 根界面入口委托，由 `ui/main/MainScreen.kt` 替换实现。
 */
@Composable
internal fun KettuRootEntry(app: AppModel, activity: AppCompatActivity) {
    sh.kettu.android.ui.main.KettuAppRoot(app = app, activity = activity)
}
