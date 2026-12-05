package sh.kettu.android.ui.main

import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.AppSection
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionPanelKind
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.accounts.AccountsTabScreen
import sh.kettu.android.ui.artifacts.ArtifactViewerScreen
import sh.kettu.android.ui.artifacts.ArtifactsTabScreen
import sh.kettu.android.ui.artifacts.SessionArtifactsPanelScreen
import sh.kettu.android.ui.board.BoardPanelScreen
import sh.kettu.android.ui.board.ModelRequestsPanelScreen
import sh.kettu.android.ui.board.NewSubSessionScreen
import sh.kettu.android.ui.board.SubSessionsPanelScreen
import sh.kettu.android.ui.bots.BotChatScreen
import sh.kettu.android.ui.bots.BotsListScreen
import sh.kettu.android.ui.changes.ChangesPanelScreen
import sh.kettu.android.ui.changes.DiffViewerScreen
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.devices.DevicesPanelScreen
import sh.kettu.android.ui.files.FileViewerScreen
import sh.kettu.android.ui.files.FilesPanelScreen
import sh.kettu.android.ui.home.HomeScreen
import sh.kettu.android.ui.hosts.AddComputerScreen
import sh.kettu.android.ui.hosts.AgentDetailScreen
import sh.kettu.android.ui.hosts.ArchivedSessionsScreen
import sh.kettu.android.ui.hosts.HostDashboardScreen
import sh.kettu.android.ui.hosts.HostLoadScreen
import sh.kettu.android.ui.hosts.HostManageScreen
import sh.kettu.android.ui.hosts.HostNotificationsScreen
import sh.kettu.android.ui.hosts.HostProjectsScreen
import sh.kettu.android.ui.hosts.HostSessionsScreen
import sh.kettu.android.ui.hosts.HostSettingsScreen
import sh.kettu.android.ui.hosts.HostsListScreen
import sh.kettu.android.ui.hosts.PairingScreen
import sh.kettu.android.ui.hosts.ProjectDetailScreen
import sh.kettu.android.ui.marketplace.MarketplaceScreen
import sh.kettu.android.ui.marketplace.WorkflowDetailScreen
import sh.kettu.android.ui.routines.NewRoutineScreen
import sh.kettu.android.ui.routines.RoutineDetailScreen
import sh.kettu.android.ui.routines.RoutinesTabScreen
import sh.kettu.android.ui.settings.LanguageScreen
import sh.kettu.android.ui.settings.PhoneReportScreen
import sh.kettu.android.ui.settings.YouScreen
import sh.kettu.android.ui.settings.YouSubPageScreen
import sh.kettu.android.ui.tasks.TaskDocumentScreen
import sh.kettu.android.ui.tasks.TaskScreen
import sh.kettu.android.ui.terminal.TerminalPanelScreen
import sh.kettu.android.ui.usage.PlanLimitsDetailScreen
import sh.kettu.android.ui.usage.UsageTabScreen

/**
 * 全量主 Tab 内容分发入口（Sessions / Artifacts / Routines / Usage 全部已真实接线）。
 */
@Composable
fun SecondaryTabPlaceholder(
    section: AppSection,
    app: AppModel,
    onNavigate: (AppRoute) -> Unit,
) {
    // 监听语言版本号确保语言切换时即时重组
    @Suppress("UNUSED_VARIABLE")
    val langVersion = LocalLanguageVersion.current

    when (section) {
        AppSection.Sessions -> HomeScreen(app = app, onNavigate = onNavigate)
        AppSection.Bots -> BotsListScreen(app = app, onBack = {}, onNavigate = onNavigate, isTabRoot = true)
        AppSection.Artifacts -> ArtifactsTabScreen(app = app, onNavigate = onNavigate)
        AppSection.Usage -> UsageTabScreen(app = app, onNavigate = onNavigate)
        AppSection.Accounts -> AccountsTabScreen(app = app)
    }
}

/**
 * 全应用二级与功能路由统一分发容器（1:1 覆盖所有 `AppRoute` 真实页面，零占位页面）。
 */
@Composable
fun SecondaryRouteHost(
    app: AppModel,
    route: AppRoute,
    activity: AppCompatActivity,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val langVersion = LocalLanguageVersion.current
    val appState by app.state.collectAsState()

    fun resolveHost(hostId: String) = appState.hosts.firstOrNull { it.id == hostId } ?: app.hostById(hostId)

    when (route) {
        is AppRoute.SessionPanel -> {
            val host = resolveHost(route.ref.hostId)
            if (host == null) {
                HostMissingFallback(onBack = onBack)
            } else {
                val summary = host.sessionSummary(route.ref.sessionId)
                val sessionModel = host.sessionModel(route.ref.sessionId)
                val sessionUi by sessionModel.state.collectAsState()
                val hostUi by host.state.collectAsState()
                val projectPath = summary?.folder
                    ?: sessionUi.sessionView?.projectPath
                    ?: hostUi.projects.firstOrNull()?.path
                    ?: ""
                when (route.kind) {
                    SessionPanelKind.Files -> FilesPanelScreen(
                        app = app,
                        host = host,
                        projectPath = projectPath,
                        onBack = onBack,
                        onNavigate = onNavigate,
                    )
                    SessionPanelKind.Changes -> ChangesPanelScreen(
                        app = app,
                        host = host,
                        projectPath = projectPath,
                        onBack = onBack,
                        onNavigate = onNavigate,
                    )
                    SessionPanelKind.Terminal -> TerminalPanelScreen(
                        app = app,
                        host = host,
                        sessionRef = route.ref,
                        onBack = onBack,
                    )
                    SessionPanelKind.Devices -> DevicesPanelScreen(
                        app = app,
                        host = host,
                        sessionRef = route.ref,
                        onBack = onBack,
                    )
                    SessionPanelKind.Board -> BoardPanelScreen(
                        app = app,
                        host = host,
                        sessionRef = route.ref,
                        onBack = onBack,
                        onNavigate = onNavigate,
                    )
                    SessionPanelKind.SubSessions -> SubSessionsPanelScreen(
                        app = app,
                        host = host,
                        sessionRef = route.ref,
                        onBack = onBack,
                        onNavigate = onNavigate,
                    )
                    SessionPanelKind.Requests -> ModelRequestsPanelScreen(
                        app = app,
                        host = host,
                        sessionRef = route.ref,
                        onBack = onBack,
                    )
                    SessionPanelKind.Artifacts -> SessionArtifactsPanelScreen(
                        app = app,
                        host = host,
                        sessionRef = route.ref,
                        onBack = onBack,
                        onNavigate = onNavigate,
                    )
                }
            }
        }

        is AppRoute.FileViewer -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                FileViewerScreen(
                    app = app,
                    host = host,
                    projectPath = route.projectPath,
                    filePath = route.filePath,
                    initialLine = route.line,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.DiffViewer -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                DiffViewerScreen(
                    app = app,
                    host = host,
                    projectPath = route.projectPath,
                    filePath = route.filePath,
                    onBack = onBack,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.Task -> {
            val host = resolveHost(route.ref.hostId)
            if (host != null) {
                TaskScreen(
                    app = app,
                    host = host,
                    taskRef = route.ref,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.TaskDocument -> {
            val host = resolveHost(route.ref.hostId)
            if (host != null) {
                TaskDocumentScreen(
                    app = app,
                    host = host,
                    taskRef = route.ref,
                    roundId = route.roundId,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.NewSubSession -> {
            val host = resolveHost(route.parent.hostId)
            if (host != null) {
                NewSubSessionScreen(
                    app = app,
                    host = host,
                    parentRef = route.parent,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.PhoneReport -> PhoneReportScreen(
            app = app,
            includeCrash = route.includeCrash,
            onBack = onBack,
        )

        is AppRoute.Hosts -> HostsListScreen(
            app = app,
            onBack = onBack,
            onNavigate = onNavigate,
        )

        is AppRoute.AddComputer -> AddComputerScreen(
            app = app,
            onBack = onBack,
            onNavigate = onNavigate,
        )

        is AppRoute.Pairing -> PairingScreen(
            app = app,
            activity = activity,
            initialLink = route.initialLink,
            onBack = onBack,
            onNavigate = onNavigate,
        )

        is AppRoute.Host -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                HostDashboardScreen(app = app, host = host, onBack = onBack, onNavigate = onNavigate)
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.HostProjects -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                HostProjectsScreen(app = app, host = host, onBack = onBack, onNavigate = onNavigate)
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.HostSessions -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                HostSessionsScreen(
                    app = app,
                    host = host,
                    filter = route.filter,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.HostSettings -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                HostSettingsScreen(app = app, host = host, onBack = onBack, onNavigate = onNavigate)
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.ArchivedSessions -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                ArchivedSessionsScreen(
                    app = app,
                    host = host,
                    projectPath = route.projectPath,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.HostManage -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                HostManageScreen(
                    app = app,
                    host = host,
                    page = route.page,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.AgentDetail -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                AgentDetailScreen(app = app, host = host, agentId = route.agentId, onBack = onBack)
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.HostNotifications -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                HostNotificationsScreen(app = app, host = host, onBack = onBack)
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.HostLoad -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                HostLoadScreen(app = app, host = host, onBack = onBack)
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.Project -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                ProjectDetailScreen(
                    app = app,
                    host = host,
                    projectPath = route.path,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.Routines -> RoutinesTabScreen(
            app = app,
            hostIdFilter = route.hostId,
            onBack = onBack,
            onNavigate = onNavigate,
        )

        is AppRoute.RoutineDetail -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                RoutineDetailScreen(
                    app = app,
                    host = host,
                    routineId = route.routineId,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.NewRoutine -> NewRoutineScreen(
            app = app,
            initialHostId = route.hostId,
            onBack = onBack,
            onNavigate = onNavigate,
        )

        is AppRoute.Usage -> UsageTabScreen(
            app = app,
            hostIdFilter = route.hostId,
            onBack = onBack,
            onNavigate = onNavigate,
        )

        is AppRoute.PlanLimits -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                PlanLimitsDetailScreen(
                    app = app,
                    host = host,
                    cardKey = route.cardKey,
                    onBack = onBack,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.Marketplace -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                MarketplaceScreen(
                    app = app,
                    host = host,
                    initialTab = route.tab,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.WorkflowDetail -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                WorkflowDetailScreen(
                    app = app,
                    host = host,
                    workflowId = route.workflowId,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.Artifact -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                ArtifactViewerScreen(
                    app = app,
                    host = host,
                    artifactId = route.artifactId,
                    initialSheet = route.initialSheet,
                    initialPlace = route.initialPlace,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        is AppRoute.You -> YouScreen(
            app = app,
            activity = activity,
            onBack = onBack,
            onNavigate = onNavigate,
        )

        is AppRoute.YouPage -> YouSubPageScreen(
            app = app,
            activity = activity,
            page = route.page,
            onBack = onBack,
            onNavigate = onNavigate,
        )

        is AppRoute.Language -> LanguageScreen(
            app = app,
            onBack = onBack,
        )

        is AppRoute.Bots -> BotsListScreen(
            app = app,
            onBack = onBack,
            onNavigate = onNavigate,
        )

        is AppRoute.BotChat -> {
            val host = resolveHost(route.hostId)
            if (host != null) {
                BotChatScreen(
                    app = app,
                    host = host,
                    botId = route.botId,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                HostMissingFallback(onBack = onBack)
            }
        }

        // 以下主路由已由 KettuAppRoot.RouteDispatcher 优先处理，此处保底返回
        is AppRoute.Session,
        is AppRoute.Search,
        is AppRoute.Overview,
        is AppRoute.OverviewDetail,
        is AppRoute.NewSession,
        -> HostMissingFallback(onBack = onBack)
    }
}

/** 通用二级页顶栏（供各面板与详情页共享）。 */
@Composable
internal fun SecondaryTopBar(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.app)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val backLabel = KettuStrings.t("Back")
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        contentDescription = backLabel
                        role = Role.Button
                    }
                    .clip(CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(colors.card)
                        .border(0.5.dp, colors.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Back, size = 18.dp, tint = colors.ink)
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = title,
                    style = KettuType.navTitle,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = KettuType.tag,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else {
                Spacer(Modifier.size(38.dp))
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
    }
}

/** 当目标电脑已移除或不可用时的安全回退页。 */
@Composable
private fun HostMissingFallback(onBack: () -> Unit) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
    ) {
        SecondaryTopBar(title = KettuStrings.t("Computer"), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            KettuIconView(icon = KettuIcon.Laptop, size = 34.dp, tint = colors.ink3)
            Spacer(Modifier.height(12.dp))
            Text(
                text = KettuStrings.t("This computer is no longer paired."),
                style = KettuType.rowTitle,
                color = colors.ink,
            )
            Spacer(Modifier.height(16.dp))
            KettuButton(
                text = KettuStrings.t("Back"),
                style = KettuButtonStyle.Subtle,
                onClick = onBack,
            )
        }
    }
}
