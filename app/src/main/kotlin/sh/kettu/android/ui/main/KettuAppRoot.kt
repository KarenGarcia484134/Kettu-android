package sh.kettu.android.ui.main

import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppPhase
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.AppSection
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.NewSessionTarget
import sh.kettu.android.system.BiometricHelper
import sh.kettu.android.theme.KettuBrandIcon
import sh.kettu.android.theme.HostSystemIcon
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.AttentionCountBadge
import sh.kettu.android.ui.common.AppUpdateDialogHost
import sh.kettu.android.ui.common.ConnectionStatusDot
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuToastBar
import sh.kettu.android.ui.common.bottomSafeInsetPadding
import sh.kettu.android.ui.home.HomeScreen
import sh.kettu.android.ui.hosts.PairingRequestSheetHost
import sh.kettu.kit.remote.RelayRegionService
import sh.kettu.android.ui.newsession.NewSessionScreen
import sh.kettu.android.ui.overview.OverviewDetailScreen
import sh.kettu.android.ui.overview.OverviewScreen
import sh.kettu.android.ui.overview.computeOverviewAttentionCount
import sh.kettu.android.ui.search.SearchScreen
import sh.kettu.android.ui.session.SessionScreen
import sh.kettu.android.ui.welcome.WelcomeScreen
import sh.kettu.kit.account.AccountProfile
import sh.kettu.kit.core.KettuJson

private fun emptyBackStacks(): SnapshotStateMap<AppSection, List<AppRoute>> =
    mutableStateMapOf<AppSection, List<AppRoute>>().apply { AppSection.entries.forEach { put(it, emptyList()) } }

/** Each tab's pages, kept for a recreated activity, as after a font size change, and a process death. */
private val BackStacksSaver = Saver<SnapshotStateMap<AppSection, List<AppRoute>>, String>(
    save = { KettuJson.encodeToString<Map<AppSection, List<AppRoute>>>(it.toMap()) },
    restore = { saved ->
        // Pages another build saved and this one can't read start over at each tab's first page.
        val stacks = runCatching { KettuJson.decodeFromString<Map<AppSection, List<AppRoute>>>(saved) }.getOrNull()
        emptyBackStacks().apply { stacks?.let(::putAll) }
    },
)

/**
 * Kettu Android 全局根入口与外壳（1:1 复刻 iOS MainView.swift + TabTopBar.swift + ComputerMenu.swift）。
 * - 统一管理 4-Tab 独立返回栈、`BackHandler` 返回手势与 `app.pendingRoute` 深链路由
 * - 窄屏（Phone < 720dp）：顶部用户头像/电脑胶囊/总览/搜索顶栏 + 底部悬浮毛玻璃 4-Tab 胶囊栏与独立圆形新建按钮
 * - 宽屏（Tablet >= 720dp）：左侧持久化导航列（4-Tab + 电脑列表 + 新建）+ 右侧内容/分屏详情
 * - 全局覆盖层：实色 ComputerMenuCard 菜单、崩溃报告提示横幅、主机操作错误弹窗、悬浮 KettuToastBar、生物识别锁屏遮罩
 */
@Composable
fun KettuAppRoot(
    app: AppModel,
    activity: AppCompatActivity,
) {
    val langVersion = LocalLanguageVersion.current
    val _langGuard = langVersion
    val ui by app.state.collectAsState()
    val accountStatus by app.account.status.collectAsState()
    val regionSnapshot by app.regionSnapshot.collectAsState()
    val locked by app.lock.locked.collectAsState()
    val crashNotice by app.crashReports.notice.collectAsState()
    val pendingRoute by app.pendingRoute.collectAsState()
    val colors = Palette.colors

    // 为 4 个主 Tab 各自维护独立的返回栈
    val backStacks = rememberSaveable(saver = BackStacksSaver) { emptyBackStacks() }

    val currentStack = backStacks[ui.section].orEmpty()
    val activeRoute = currentStack.lastOrNull()

    fun pushRoute(route: AppRoute) {
        app.setComputerMenuOpen(false)
        val stack = backStacks[ui.section].orEmpty()
        if (stack.lastOrNull() == route) return
        backStacks[ui.section] = stack + route
    }

    fun popRoute() {
        val stack = backStacks[ui.section].orEmpty()
        if (stack.isNotEmpty()) {
            backStacks[ui.section] = stack.dropLast(1)
        }
    }

    fun selectSection(targetSection: AppSection) {
        app.setComputerMenuOpen(false)
        if (ui.section == targetSection) {
            // 再次点击当前 Tab 返回该 Tab 根目录
            backStacks[targetSection] = emptyList()
        } else {
            app.setSection(targetSection)
        }
    }

    // 响应外部深链或通知快捷跳转
    LaunchedEffect(pendingRoute) {
        val target = pendingRoute ?: return@LaunchedEffect
        if (ui.phase == AppPhase.Welcome && target !is AppRoute.Pairing) {
            app.finishWelcome()
        }
        if (target is AppRoute.Session) {
            // A session opened from a notification or the share sheet opens over the session list, as
            // on iPhone, so Back lands there.
            app.setSection(AppSection.Sessions)
            backStacks[AppSection.Sessions] = listOf(target)
        } else {
            pushRoute(target)
        }
        app.consumePendingRoute()
    }

    // 顶部悬浮 Toast 自动消失（带操作按钮停留 4.5 秒，普通提示停留 2.6 秒）
    LaunchedEffect(ui.toast?.id) {
        val t = ui.toast ?: return@LaunchedEffect
        val durationMs = if (t.actionLabel != null && t.onAction != null) 4500L else 2600L
        delay(durationMs)
        if (app.state.value.toast?.id == t.id) {
            app.dismissToast()
        }
    }

    // Android 14+ 预测性返回手势进度（二级页栈跟手缩放预览；根页自动交还系统展示返回桌面动效）
    var backProgress by remember { mutableFloatStateOf(0f) }
    var backSwipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    PredictiveBackHandler(
        enabled = ui.phase == AppPhase.Main && !ui.computerMenuOpen && currentStack.isNotEmpty(),
    ) { progressFlow ->
        try {
            progressFlow.collect { event ->
                backProgress = event.progress.coerceIn(0f, 1f)
                backSwipeEdge = event.swipeEdge
            }
            backProgress = 0f
            popRoute()
        } catch (e: CancellationException) {
            backProgress = 0f
            throw e
        }
    }

    // 电脑切换弹窗与非首页根 Tab 的常规返回键处理
    BackHandler(enabled = ui.phase == AppPhase.Main && (ui.computerMenuOpen || (currentStack.isEmpty() && ui.section != AppSection.Sessions))) {
        when {
            ui.computerMenuOpen -> app.setComputerMenuOpen(false)
            ui.section != AppSection.Sessions -> app.setSection(AppSection.Sessions)
        }
    }

    // 采集全部主机状态，供顶栏、底栏角标、电脑菜单与错误弹窗复用
    val hostPairs: List<Pair<HostModel, HostUiState>> = ui.hosts.map { it to it.state.collectAsState().value }
    val totalWaiting = remember(hostPairs) { hostPairs.sumOf { it.second.waitingCount } }
    val totalBotWaiting = remember(hostPairs) {
        hostPairs.sumOf { pair -> pair.second.bots.sumOf { it.needsYouCount } }
    }
    val overviewAttention = remember(hostPairs) { computeOverviewAttentionCount(hostPairs) }
    val firstActionError = remember(hostPairs) {
        hostPairs.firstOrNull { !it.second.actionError.isNullOrBlank() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
    ) {
        if (ui.phase == AppPhase.Welcome) {
            WelcomeScreen(app = app, activity = activity)
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isTablet = maxWidth >= 720.dp
                val isWideSplit = maxWidth >= 1040.dp

                if (isTablet) {
                    TabletMainShell(
                        app = app,
                        activity = activity,
                        section = ui.section,
                        hostFilter = ui.hostFilter,
                        hostPairs = hostPairs,
                        profile = accountStatus.accountOrNull?.profile,
                        totalWaiting = totalWaiting,
                        totalBotWaiting = totalBotWaiting,
                        overviewAttention = overviewAttention,
                        activeRoute = activeRoute,
                        wideSplit = isWideSplit,
                        onSelectSection = ::selectSection,
                        onSelectHost = { app.setHostFilter(it) },
                        onNavigate = ::pushRoute,
                        onBack = ::popRoute,
                    )
                } else {
                    PhoneMainShell(
                        app = app,
                        activity = activity,
                        section = ui.section,
                        hostFilter = ui.hostFilter,
                        computerMenuOpen = ui.computerMenuOpen,
                        showTabBarLabels = ui.showTabBarLabels,
                        hostPairs = hostPairs,
                        profile = accountStatus.accountOrNull?.profile,
                        totalWaiting = totalWaiting,
                        totalBotWaiting = totalBotWaiting,
                        overviewAttention = overviewAttention,
                        activeRoute = activeRoute,
                        predictiveBackProgress = backProgress,
                        predictiveBackSwipeEdge = backSwipeEdge,
                        onSelectSection = ::selectSection,
                        onOpenComputerMenu = { app.setComputerMenuOpen(true) },
                        onNavigate = ::pushRoute,
                        onBack = ::popRoute,
                    )
                }
            }
        }

        // 电脑切换弹窗遮罩（实色 ComputerMenuCard + 半透明压暗背景）
        AnimatedVisibility(
            visible = ui.phase == AppPhase.Main && ui.computerMenuOpen,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            ComputerMenuOverlay(
                hostPairs = hostPairs,
                selectedHostId = ui.hostFilter,
                regionSnapshot = regionSnapshot,
                relayMain = app.regions.main,
                onSelectHost = { app.setHostFilter(it) },
                onManageComputers = {
                    app.setComputerMenuOpen(false)
                    pushRoute(AppRoute.Hosts)
                },
                onAddComputer = {
                    app.setComputerMenuOpen(false)
                    pushRoute(AppRoute.AddComputer)
                },
                onDismiss = { app.setComputerMenuOpen(false) },
            )
        }

        // 全局悬浮 Toast：固定在顶部状态栏下方居中弹出，避免遮挡引导页/配对页底部按钮与软键盘
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 10.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            AnimatedVisibility(
                visible = ui.toast != null,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
            ) {
                ui.toast?.let { toast ->
                    KettuToastBar(
                        toast = toast,
                        onDismiss = { app.dismissToast() },
                        modifier = Modifier.widthIn(max = 520.dp),
                    )
                }
            }
        }

        // 崩溃报告提示横幅（仅在主页根视图底部胶囊上方展示，避免遮挡二级页操作按钮）
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 86.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                visible = ui.phase == AppPhase.Main && activeRoute == null && crashNotice,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                CrashReportBanner(
                    onSend = { pushRoute(AppRoute.PhoneReport(includeCrash = true)) },
                    onDismiss = { app.crashReports.closeNotice() },
                )
            }
        }

        // 全局应用内在线更新对话框（支持下载进度、SHA-256 校验与系统安装权限引导）
        AppUpdateDialogHost(updater = app.updater)

        // Global same-account discovery pairing approval sheet above all tabs and overlays.
        PairingRequestSheetHost(app = app, activity = activity)

        // 主机操作错误统一提示弹窗
        if (firstActionError != null) {
            val (errHost, errState) = firstActionError
            AlertDialog(
                onDismissRequest = { errHost.clearActionError() },
                containerColor = colors.card,
                title = {
                    Text(
                        text = errState.name,
                        style = KettuType.navTitle,
                        color = colors.ink,
                    )
                },
                text = {
                    SelectionContainer {
                        Text(
                            text = errState.actionError.orEmpty(),
                            style = KettuType.body,
                            color = colors.ink2,
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { errHost.clearActionError() }) {
                        Text(KettuStrings.t("OK"), color = colors.control)
                    }
                },
            )
        }

        // 生物识别锁由 MainActivity 统一挂载 LockCoverScreen 与 20dp 高斯模糊保护，避免重复弹窗
    }
}

// ============================================================================
// 窄屏 Phone 主外壳（统一顶栏 + 内容区 + 底部毛玻璃胶囊栏与圆形新建按钮）
// ============================================================================

@Composable
private fun PhoneMainShell(
    app: AppModel,
    activity: AppCompatActivity,
    section: AppSection,
    hostFilter: String?,
    computerMenuOpen: Boolean,
    showTabBarLabels: Boolean,
    hostPairs: List<Pair<HostModel, HostUiState>>,
    profile: AccountProfile?,
    totalWaiting: Int,
    totalBotWaiting: Int,
    overviewAttention: Int,
    activeRoute: AppRoute?,
    predictiveBackProgress: Float,
    predictiveBackSwipeEdge: Int,
    onSelectSection: (AppSection) -> Unit,
    onOpenComputerMenu: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val colors = Palette.colors

    if (activeRoute != null) {
        val progress = predictiveBackProgress.coerceIn(0f, 1f)
        val scale = 1f - progress * 0.06f
        val corner = (progress * 24f).dp
        val edgeSign = if (predictiveBackSwipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.desk)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = edgeSign * progress * 24.dp.toPx()
                    shape = RoundedCornerShape(corner)
                    clip = progress > 0.001f
                },
        ) {
            RouteDispatcher(
                app = app,
                route = activeRoute,
                activity = activity,
                onBack = onBack,
                onNavigate = onNavigate,
            )
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PhoneUnifiedTopBar(
                hostFilter = hostFilter,
                computerMenuOpen = computerMenuOpen,
                hostPairs = hostPairs,
                profile = profile,
                overviewAttention = overviewAttention,
                onOpenYou = { onNavigate(AppRoute.You) },
                onOpenComputerMenu = onOpenComputerMenu,
                onOpenOverview = { onNavigate(AppRoute.Overview) },
                onOpenSearch = { onNavigate(AppRoute.Search) },
            )
            Box(modifier = Modifier.weight(1f)) {
                PrimarySectionContent(
                    section = section,
                    app = app,
                    onNavigate = onNavigate,
                )
            }
        }

        // 底部悬浮毛玻璃胶囊栏（默认纯图标，可在外观设置中开启文字标签）+ 右侧同材质圆形新建按钮
        PhoneFloatingBottomBar(
            section = section,
            waitingBadge = totalWaiting,
            botWaitingBadge = totalBotWaiting,
            showLabels = showTabBarLabels,
            onSelectSection = onSelectSection,
            onNewSession = { onNavigate(AppRoute.NewSession(NewSessionTarget(hostId = hostFilter))) },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .bottomSafeInsetPadding(minBottomWhenNoNavBar = 10.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun PhoneUnifiedTopBar(
    hostFilter: String?,
    computerMenuOpen: Boolean,
    hostPairs: List<Pair<HostModel, HostUiState>>,
    profile: AccountProfile?,
    overviewAttention: Int,
    onOpenYou: () -> Unit,
    onOpenComputerMenu: () -> Unit,
    onOpenOverview: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    val colors = Palette.colors
    val selectedPair = remember(hostFilter, hostPairs) {
        hostFilter?.let { id -> hostPairs.firstOrNull { it.first.id == id } }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.app)
            .statusBarsPadding()
            .height(54.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 左侧用户头像按钮（进 AppRoute.You）
        UserAvatarButton(profile = profile, onClick = onOpenYou)

        // 紧邻头像的电脑范围选择胶囊（1:1 复刻 iOS TabTopBar.ComputerScope：默认始终显示「所有电脑」）
        Row(
            modifier = Modifier
                .height(38.dp)
                .shadow(elevation = 3.dp, shape = CircleShape, ambientColor = Color.Black.copy(alpha = 0.08f))
                .clip(CircleShape)
                .background(colors.card.copy(alpha = 0.94f))
                .border(0.5.dp, colors.line, CircleShape)
                .clickable(onClick = onOpenComputerMenu)
                .padding(start = 10.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (selectedPair != null) {
                HostSystemIcon(
                    system = selectedPair.second.platform,
                    size = 15.dp,
                    tint = colors.ink.copy(alpha = if (selectedPair.second.linkVisual == HostLinkVisual.Offline) 0.45f else 1f),
                )
                Text(
                    text = selectedPair.second.name,
                    style = KettuType.buttonSmall.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 126.dp),
                )
                ConnectionStatusDot(state = selectedPair.second.linkVisual, size = 7.dp)
            } else {
                KettuIconView(icon = KettuIcon.Layers, size = 16.dp, tint = colors.ink)
                Text(
                    text = KettuStrings.t("All computers"),
                    style = KettuType.buttonSmall.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 140.dp),
                )
            }
            KettuIconView(
                icon = if (computerMenuOpen) KettuIcon.ChevronUp else KettuIcon.ChevronDown,
                size = 13.dp,
                tint = colors.ink3,
            )
        }

        Spacer(Modifier.weight(1f))

        // 右侧 Overview 总览圆钮（含待办角标）+ Search 搜索圆钮（48dp 触控热区 + TalkBack 语义）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val overviewLabel = KettuStrings.t("Overview")
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        contentDescription = overviewLabel
                        role = Role.Button
                    }
                    .clip(CircleShape)
                    .clickable(onClick = onOpenOverview),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .shadow(elevation = 3.dp, shape = CircleShape, ambientColor = Color.Black.copy(alpha = 0.08f))
                        .clip(CircleShape)
                        .background(colors.card.copy(alpha = 0.94f))
                        .border(0.5.dp, colors.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Overview, size = 17.dp, tint = colors.ink)
                    if (overviewAttention > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 6.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(colors.attDot),
                        )
                    }
                }
            }
            val searchLabel = KettuStrings.t("Search")
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        contentDescription = searchLabel
                        role = Role.Button
                    }
                    .clip(CircleShape)
                    .clickable(onClick = onOpenSearch),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .shadow(elevation = 3.dp, shape = CircleShape, ambientColor = Color.Black.copy(alpha = 0.08f))
                        .clip(CircleShape)
                        .background(colors.card.copy(alpha = 0.94f))
                        .border(0.5.dp, colors.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Search, size = 17.dp, tint = colors.ink)
                }
            }
        }
    }
}

@Composable
private fun UserAvatarButton(
    profile: AccountProfile?,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    val accountLabel = KettuStrings.t("Account")
    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics {
                contentDescription = accountLabel
                role = Role.Button
            }
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(colors.subtle)
                .border(0.5.dp, colors.line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val avatar = profile?.avatarUrl
            if (!avatar.isNullOrBlank()) {
                AsyncImage(
                    model = avatar,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (profile != null) {
                val initial = profile.displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "K"
                Text(
                    text = initial,
                    style = KettuType.buttonSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                )
            } else {
                KettuIconView(icon = KettuIcon.User, size = 18.dp, tint = colors.ink2)
            }
        }
    }
}

/** 底部悬浮毛玻璃 4-Tab 胶囊栏（默认纯图标，支持设置项开启文字）+ 右侧同材质圆形 `+` 新建按钮（1:1 复刻 iOS 浮动底栏）。 */
@Composable
private fun PhoneFloatingBottomBar(
    section: AppSection,
    waitingBadge: Int,
    botWaitingBadge: Int,
    showLabels: Boolean,
    onSelectSection: (AppSection) -> Unit,
    onNewSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val tabs = listOf(
        Triple(AppSection.Sessions, KettuStrings.t("Sessions"), KettuIcon.Sessions),
        Triple(AppSection.Bots, KettuStrings.t("Bots"), KettuIcon.Bot),
        Triple(AppSection.Artifacts, KettuStrings.t("Artifacts"), KettuIcon.Artifacts),
        Triple(AppSection.Usage, KettuStrings.t("Usage"), KettuIcon.Usage),
        Triple(AppSection.Accounts, KettuStrings.t("Accounts"), KettuIcon.Users),
    )
    val dockHeight = if (showLabels) 58.dp else 54.dp

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 左侧 4-Tab 浅色半透毛玻璃感胶囊
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(dockHeight)
                .shadow(elevation = 10.dp, shape = CircleShape, ambientColor = Color.Black.copy(alpha = 0.12f))
                .border(0.5.dp, colors.line, CircleShape),
            shape = CircleShape,
            color = colors.card.copy(alpha = 0.94f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                tabs.forEach { (tabSection, label, icon) ->
                    val selected = section == tabSection
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .semantics {
                                contentDescription = label
                                role = Role.Tab
                                this.selected = selected
                            }
                            .clip(CircleShape)
                            .background(if (selected) colors.subtle else Color.Transparent)
                            .clickable { onSelectSection(tabSection) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                KettuIconView(
                                    icon = icon,
                                    size = if (showLabels) 19.dp else 21.dp,
                                    tint = if (selected) colors.ink else colors.ink3,
                                )
                                val showBadgeDot = when (tabSection) {
                                    AppSection.Sessions -> waitingBadge > 0
                                    AppSection.Bots -> botWaitingBadge > 0
                                    else -> false
                                }
                                if (showBadgeDot) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(colors.attDot),
                                    )
                                }
                            }
                            if (showLabels) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = label,
                                    style = KettuType.tag.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (selected) colors.ink else colors.ink3,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 右侧独立圆形新建会话 `+` 按钮：与左侧 Tab 胶囊保持完全一致的浅/深色半透玻璃材质
        val newSessionLabel = KettuStrings.t("New session")
        Surface(
            modifier = Modifier
                .size(dockHeight)
                .semantics {
                    contentDescription = newSessionLabel
                    role = Role.Button
                }
                .shadow(elevation = 10.dp, shape = CircleShape, ambientColor = Color.Black.copy(alpha = 0.12f))
                .border(0.5.dp, colors.line, CircleShape)
                .clip(CircleShape)
                .clickable(onClick = onNewSession),
            shape = CircleShape,
            color = colors.card.copy(alpha = 0.94f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                KettuIconView(icon = KettuIcon.Plus, size = 23.dp, tint = colors.ink)
            }
        }
    }
}

// ============================================================================
// 宽屏 Tablet 持久化左侧导航列 + 右侧分屏内容外壳
// ============================================================================

@Composable
private fun TabletMainShell(
    app: AppModel,
    activity: AppCompatActivity,
    section: AppSection,
    hostFilter: String?,
    hostPairs: List<Pair<HostModel, HostUiState>>,
    profile: AccountProfile?,
    totalWaiting: Int,
    totalBotWaiting: Int,
    overviewAttention: Int,
    activeRoute: AppRoute?,
    wideSplit: Boolean,
    onSelectSection: (AppSection) -> Unit,
    onSelectHost: (String?) -> Unit,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val colors = Palette.colors
    val isDetailRoute = activeRoute is AppRoute.Session ||
        activeRoute is AppRoute.BotChat ||
        activeRoute is AppRoute.Task ||
        activeRoute is AppRoute.OverviewDetail ||
        activeRoute is AppRoute.Artifact ||
        activeRoute is AppRoute.RoutineDetail ||
        activeRoute is AppRoute.FileViewer ||
        activeRoute is AppRoute.DiffViewer

    Row(modifier = Modifier.fillMaxSize()) {
        // 左侧持久化导航列（264dp）
        Column(
            modifier = Modifier
                .width(264.dp)
                .fillMaxHeight()
                .background(colors.desk)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 品牌头 + 头像按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KettuBrandIcon(size = 28.dp, elevated = false)
                Text(
                    text = "Kettu",
                    style = KettuType.navTitle,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                UserAvatarButton(profile = profile, onClick = { onNavigate(AppRoute.You) })
            }

            // 快捷新建会话按钮
            KettuButton(
                text = KettuStrings.t("New session"),
                icon = KettuIcon.Plus,
                style = KettuButtonStyle.InkFill,
                onClick = { onNavigate(AppRoute.NewSession(NewSessionTarget(hostId = hostFilter))) },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(4.dp))

            // 4 个主 Tab + Overview / Search
            val navItems = listOf(
                Triple(AppSection.Sessions, KettuStrings.t("Sessions"), KettuIcon.Sessions),
                Triple(AppSection.Bots, KettuStrings.t("Bots"), KettuIcon.Bot),
                Triple(AppSection.Artifacts, KettuStrings.t("Artifacts"), KettuIcon.Artifacts),
                Triple(AppSection.Usage, KettuStrings.t("Usage"), KettuIcon.Usage),
                Triple(AppSection.Accounts, KettuStrings.t("Accounts"), KettuIcon.Users),
            )
            navItems.forEach { (tabSection, label, icon) ->
                val selected = section == tabSection && activeRoute == null
                val tabBadge = when (tabSection) {
                    AppSection.Sessions -> totalWaiting
                    AppSection.Bots -> totalBotWaiting
                    else -> 0
                }
                TabletNavRow(
                    label = label,
                    icon = icon,
                    selected = selected,
                    badge = tabBadge,
                    onClick = { onSelectSection(tabSection) },
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = colors.line)

            TabletNavRow(
                label = KettuStrings.t("Overview"),
                icon = KettuIcon.Overview,
                selected = activeRoute is AppRoute.Overview,
                badge = overviewAttention,
                onClick = { onNavigate(AppRoute.Overview) },
            )
            TabletNavRow(
                label = KettuStrings.t("Search"),
                icon = KettuIcon.Search,
                selected = activeRoute is AppRoute.Search,
                badge = 0,
                onClick = { onNavigate(AppRoute.Search) },
            )

            HorizontalDivider(thickness = 0.5.dp, color = colors.line)

            // 电脑范围列表
            Text(
                text = KettuStrings.t("Computers"),
                style = KettuType.tag,
                color = colors.ink3,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (hostPairs.size > 1) {
                    item(key = "tablet_all_hosts") {
                        val selected = hostFilter == null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) colors.selected else Color.Transparent)
                                .clickable { onSelectHost(null) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KettuIconView(icon = KettuIcon.Devices, size = 16.dp, tint = colors.ink2)
                            Text(
                                text = KettuStrings.t("All computers"),
                                style = KettuType.buttonSmall,
                                color = colors.ink,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control)
                            }
                        }
                    }
                }
                items(hostPairs, key = { it.first.id }) { (host, st) ->
                    val selected = hostFilter == host.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) colors.selected else Color.Transparent)
                            .clickable { onSelectHost(host.id) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HostSystemIcon(system = st.platform, size = 15.dp, tint = colors.ink2)
                        Text(
                            text = st.name,
                            style = KettuType.buttonSmall,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (st.waitingCount > 0) {
                            AttentionCountBadge(count = st.waitingCount)
                        }
                        ConnectionStatusDot(state = st.linkVisual, size = 6.5.dp)
                    }
                }
            }

            // 底部添加电脑入口
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onNavigate(AppRoute.AddComputer) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuIconView(icon = KettuIcon.Plus, size = 16.dp, tint = colors.control)
                Text(
                    text = KettuStrings.t("Add a computer"),
                    style = KettuType.buttonSmall,
                    color = colors.control,
                )
            }
        }

        VerticalDivider(thickness = 0.5.dp, color = colors.line)

        // 右侧主内容 / 分屏详情区
        if (wideSplit && activeRoute != null && isDetailRoute) {
            Box(
                modifier = Modifier
                    .width(360.dp)
                    .fillMaxHeight()
                    .statusBarsPadding(),
            ) {
                PrimarySectionContent(section = section, app = app, onNavigate = onNavigate)
            }
            VerticalDivider(thickness = 0.5.dp, color = colors.line)
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                RouteDispatcher(
                    app = app,
                    route = activeRoute,
                    activity = activity,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(if (activeRoute == null) Modifier.statusBarsPadding() else Modifier),
            ) {
                if (activeRoute != null) {
                    RouteDispatcher(
                        app = app,
                        route = activeRoute,
                        activity = activity,
                        onBack = onBack,
                        onNavigate = onNavigate,
                    )
                } else {
                    PrimarySectionContent(section = section, app = app, onNavigate = onNavigate)
                }
            }
        }
    }
}

@Composable
private fun TabletNavRow(
    label: String,
    icon: KettuIcon,
    selected: Boolean,
    badge: Int,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.selected else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        KettuIconView(
            icon = icon,
            size = 18.dp,
            tint = if (selected) colors.ink else colors.ink2,
        )
        Text(
            text = label,
            style = KettuType.buttonSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) colors.ink else colors.ink2,
            modifier = Modifier.weight(1f),
        )
        if (badge > 0) {
            AttentionCountBadge(count = badge)
        }
    }
}

// ============================================================================
// 实色 ComputerMenuCard 弹窗菜单（1:1 复刻 iOS ComputerMenu.swift）
// ============================================================================

@Composable
private fun ComputerMenuOverlay(
    hostPairs: List<Pair<HostModel, HostUiState>>,
    selectedHostId: String?,
    regionSnapshot: RelayRegionService.Snapshot,
    relayMain: String,
    onSelectHost: (String?) -> Unit,
    onManageComputers: () -> Unit,
    onAddComputer: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val interaction = remember { MutableInteractionSource() }
    val onlineCount = hostPairs.count { it.second.linkVisual == HostLinkVisual.Online }
    val totalWait = hostPairs.sumOf { it.second.waitingCount }
    val totalRun = hostPairs.sumOf { it.second.runningCount }
    val cardShape = RoundedCornerShape(22.dp)
    val rowShape = RoundedCornerShape(15.dp)
    val tileShape = RoundedCornerShape(10.dp)
    val footBtnShape = RoundedCornerShape(13.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (colors.isDark) 0.42f else 0.14f))
            .clickable(interactionSource = interaction, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.TopStart,
    ) {
        Surface(
            modifier = Modifier
                .statusBarsPadding()
                .padding(top = 56.dp, start = 16.dp, end = 16.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .shadow(elevation = 20.dp, shape = cardShape, ambientColor = Color.Black.copy(alpha = 0.2f))
                .border(0.5.dp, colors.line, cardShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = cardShape,
            color = colors.raised,
        ) {
            Column(
                modifier = Modifier.padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // 首行始终展示「所有电脑」（1:1 对齐 iOS ComputerMenuCard，即使仅绑定 1 台电脑也保留）
                val allSelected = selectedHostId == null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .background(if (allSelected) colors.hover else Color.Transparent)
                        .clickable { onSelectHost(null) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(tileShape)
                            .background(colors.subtle)
                            .border(0.5.dp, colors.lineSubtle, tileShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        KettuIconView(icon = KettuIcon.Layers, size = 18.dp, tint = colors.ink)
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = KettuStrings.t("All computers"),
                            style = KettuType.rowTitle.copy(fontWeight = FontWeight.Medium),
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (hostPairs.isNotEmpty()) {
                            Text(
                                text = KettuStrings.tf("%lld of %lld online", onlineCount, hostPairs.size),
                                style = KettuType.tag,
                                color = colors.ink3,
                                maxLines = 1,
                            )
                        }
                    }
                    if (totalWait > 0 || totalRun > 0) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (totalWait > 0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(colors.attDot),
                                    )
                                    Text(
                                        text = KettuStrings.tf("%lld need you", totalWait),
                                        style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                                        color = colors.att,
                                    )
                                }
                            }
                            if (totalRun > 0) {
                                Text(
                                    text = KettuStrings.tf("%lld running", totalRun),
                                    style = KettuType.tag,
                                    color = colors.ink3,
                                )
                            }
                        }
                    }
                    Box(modifier = Modifier.width(18.dp), contentAlignment = Alignment.Center) {
                        if (allSelected) {
                            KettuIconView(icon = KettuIcon.Check, size = 17.dp, tint = colors.control)
                        }
                    }
                }

                // 每台已绑定电脑行（36dp 圆角磁贴 + 连接状态 + 待办/运行计数 + 蓝勾）
                hostPairs.forEach { (host, st) ->
                    val chosen = selectedHostId == host.id
                    val offline = st.linkVisual == HostLinkVisual.Offline
                    val contentAlpha = if (offline) 0.5f else 1f
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(if (chosen) colors.hover else Color.Transparent)
                            .clickable { onSelectHost(host.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(tileShape)
                                .background(colors.subtle)
                                .border(0.5.dp, colors.lineSubtle, tileShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            HostSystemIcon(
                                system = st.platform,
                                size = 18.dp,
                                tint = colors.ink.copy(alpha = contentAlpha),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = st.name,
                                style = KettuType.rowTitle.copy(fontWeight = FontWeight.Medium),
                                color = colors.ink.copy(alpha = contentAlpha),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                ConnectionStatusDot(state = st.linkVisual, size = 6.5.dp)
                                Text(
                                    text = st.displayReachLabel(regionSnapshot, relayMain).ifBlank { st.linkVisual.name },
                                    style = KettuType.tag,
                                    color = colors.ink3.copy(alpha = contentAlpha),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (st.waitingCount > 0 || st.runningCount > 0) {
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                if (st.waitingCount > 0) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(colors.attDot),
                                        )
                                        Text(
                                            text = KettuStrings.tf("%lld need you", st.waitingCount),
                                            style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                                            color = colors.att,
                                        )
                                    }
                                }
                                if (st.runningCount > 0) {
                                    Text(
                                        text = KettuStrings.tf("%lld running", st.runningCount),
                                        style = KettuType.tag,
                                        color = colors.ink3,
                                    )
                                }
                            }
                        }
                        Box(modifier = Modifier.width(18.dp), contentAlignment = Alignment.Center) {
                            if (chosen) {
                                KettuIconView(icon = KettuIcon.Check, size = 17.dp, tint = colors.control)
                            }
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    thickness = 0.5.dp,
                    color = colors.line,
                )

                // 底部并排圆角操作按钮：管理 + 添加电脑（1:1 复刻 iOS ComputerMenuFootButton）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(footBtnShape)
                            .background(colors.subtle)
                            .clickable(onClick = onManageComputers)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    ) {
                        KettuIconView(icon = KettuIcon.Computer, size = 16.dp, tint = colors.iconInk)
                        Text(
                            text = KettuStrings.t("Manage"),
                            style = KettuType.buttonSmall.copy(fontWeight = FontWeight.Medium),
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(footBtnShape)
                            .background(colors.subtle)
                            .clickable(onClick = onAddComputer)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    ) {
                        KettuIconView(icon = KettuIcon.Plus, size = 16.dp, tint = colors.iconInk)
                        Text(
                            text = KettuStrings.t("Add a computer"),
                            style = KettuType.buttonSmall.copy(fontWeight = FontWeight.Medium),
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
// 主内容区与全量路由分发
// ============================================================================

@Composable
private fun PrimarySectionContent(
    section: AppSection,
    app: AppModel,
    onNavigate: (AppRoute) -> Unit,
) {
    when (section) {
        AppSection.Sessions -> HomeScreen(app = app, onNavigate = onNavigate)
        AppSection.Bots,
        AppSection.Artifacts,
        AppSection.Usage,
        AppSection.Accounts -> SecondaryTabPlaceholder(
            section = section,
            app = app,
            onNavigate = onNavigate,
        )
    }
}

@Composable
private fun RouteDispatcher(
    app: AppModel,
    route: AppRoute,
    activity: AppCompatActivity,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    when (route) {
        is AppRoute.Session -> {
            val host = remember(route.ref.hostId) { app.hostById(route.ref.hostId) }
            if (host != null) {
                SessionScreen(
                    app = app,
                    host = host,
                    sessionRef = route.ref,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                MissingHostFallback(onBack = onBack)
            }
        }
        is AppRoute.Search -> SearchScreen(
            app = app,
            onBack = onBack,
            onNavigate = onNavigate,
        )
        is AppRoute.Overview -> OverviewScreen(
            app = app,
            onBack = onBack,
            onNavigate = onNavigate,
        )
        is AppRoute.OverviewDetail -> OverviewDetailScreen(
            app = app,
            hostId = route.hostId,
            parentId = route.parentId,
            onBack = onBack,
            onNavigate = onNavigate,
        )
        is AppRoute.NewSession -> NewSessionScreen(
            app = app,
            target = route.target,
            onBack = onBack,
            onNavigate = onNavigate,
        )
        else -> SecondaryRouteHost(
            app = app,
            route = route,
            activity = activity,
            onBack = onBack,
            onNavigate = onNavigate,
        )
    }
}

@Composable
private fun MissingHostFallback(onBack: () -> Unit) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.desk)
            .navigationBarsPadding(),
    ) {
        SecondaryTopBar(title = KettuStrings.t("Session"), onBack = onBack)
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = KettuStrings.t("Computer is no longer paired"),
                style = KettuType.body,
                color = colors.ink3,
            )
        }
    }
}

// ============================================================================
// 崩溃报告横幅与生物识别锁屏遮罩
// ============================================================================

@Composable
private fun CrashReportBanner(
    onSend: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    KettuCard(
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        borderColor = colors.warning,
        padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KettuIconView(icon = KettuIcon.AlertCircle, size = 18.dp, tint = colors.warning)
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Column {
                    Text(
                        text = KettuStrings.t("Kettu closed unexpectedly last time"),
                        style = KettuType.buttonSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink,
                    )
                    Text(
                        text = KettuStrings.t("Send the diagnostic log to help fix it."),
                        style = KettuType.tag,
                        color = colors.ink3,
                    )
                }
            }
            KettuButton(
                text = KettuStrings.t("Report"),
                compact = true,
                onClick = onSend,
            )
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Close, size = 14.dp, tint = colors.faint)
            }
        }
    }
}
