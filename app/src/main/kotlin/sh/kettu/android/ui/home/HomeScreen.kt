package sh.kettu.android.ui.home

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.AppSection
import sh.kettu.android.app.BotSortMode
import sh.kettu.android.app.HOME_DEFAULT_VISIBLE_BOTS
import sh.kettu.android.app.HomeGroupMode
import sh.kettu.android.app.HostManagePage
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.NewSessionTarget
import sh.kettu.android.app.SessionAnswers
import sh.kettu.android.app.SessionRef
import sh.kettu.android.app.TaskRef
import sh.kettu.android.app.selectHomeVisibleBots
import sh.kettu.android.app.waitingRequests
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.HostSystemIcon
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.bots.BotActionSheet
import sh.kettu.android.ui.bots.BotAvatarView
import sh.kettu.android.ui.bots.BotChannelPill
import sh.kettu.android.ui.bots.BotDeleteConfirmDialog
import sh.kettu.android.ui.bots.BotEditorSheet
import sh.kettu.android.ui.bots.BotSortMenuButton
import sh.kettu.android.ui.bots.BotSourceTag
import sh.kettu.android.ui.bots.BotWorkAttributionChip
import sh.kettu.android.ui.bots.ScopedBotItem
import sh.kettu.android.ui.bots.buildOrderedScopedBots
import sh.kettu.android.ui.bots.resolveBotSessionSourceLabel
import sh.kettu.android.ui.bots.resolvedBotChannels
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.AttentionCountBadge
import sh.kettu.android.ui.common.AttentionDot
import sh.kettu.android.ui.common.ConnectionStatusDot
import sh.kettu.android.ui.common.ImportSessionsSheet
import sh.kettu.android.ui.common.DropdownMenu
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.kit.account.AccountStatus
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuSectionHeader
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.common.PlanProgressRing
import sh.kettu.android.ui.common.ProjectIconMark
import sh.kettu.android.ui.common.ProjectIconPickerSheet
import sh.kettu.android.ui.common.SegmentStepState
import sh.kettu.android.ui.common.SwipeRevealRow
import sh.kettu.android.ui.common.SwipeRowAction
import sh.kettu.android.ui.common.TypingDotsCapsule
import sh.kettu.android.ui.common.WorkflowSegmentedRing
import sh.kettu.android.ui.hosts.PendingPairingBanner
import sh.kettu.android.ui.requests.InlinePendingRequestCard
import sh.kettu.android.ui.routines.routineChangeTargetSummary
import sh.kettu.kit.model.BotRequest
import sh.kettu.kit.model.BotRequestStatus
import sh.kettu.kit.model.BotStatus
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.OpenRequests
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.ProjectIcon
import sh.kettu.kit.model.RoutineChangeEntry
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.StepState
import sh.kettu.kit.model.TaskStatus
import sh.kettu.kit.model.TaskStepSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.WorkflowSuggestion
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ============================================================================
// Home 树形数据模型（与 iOS HomeTree.swift 1:1 对齐，同时供 Overview 与角标复用）
// ============================================================================

/** 父会话/任务下的子节点：子会话或已开始执行的 Workflow 步骤。 */
internal data class HomeChild(
    val session: SessionSummary? = null,
    val step: TaskStepSummary? = null,
    val level: Int = 1,
    val subagents: List<SessionSummary> = emptyList(),
    val startedHere: Boolean = false,
) {
    val id: String
        get() = when {
            step != null -> "step/${step.id}"
            session != null -> session.id
            else -> ""
        }

    val sessionId: String?
        get() = step?.sessionId ?: session?.id

    val agentId: String?
        get() = session?.agentId ?: step?.agentId

    val asking: SessionSummary?
        get() {
            if (session != null && session.isWaitingUser) return session
            return subagents.firstOrNull { it.isWaitingUser }
        }

    val waits: Boolean get() = asking != null

    val running: Boolean
        get() {
            val own = when {
                step != null -> step.state == StepState.RUNNING
                session != null -> session.isWorking
                else -> false
            }
            return own || subagents.any { it.isWorking }
        }
}

/** Home 分组优先级：NeedsYou > Running > Recent。 */
internal enum class HomeGroup { NeedsYou, Running, Recent }

/** Home 顶层树节点：顶层用户会话或 Workflow 需求任务。 */
internal data class HomeNode(
    val host: HostModel,
    val hostState: HostUiState,
    val session: SessionSummary? = null,
    val task: TaskSummary? = null,
    val children: List<HomeChild> = emptyList(),
    val subagents: List<SessionSummary> = emptyList(),
) {
    val parentId: String get() = session?.id ?: task?.id ?: ""
    val id: String get() = "${host.id}/$parentId"
    val isTask: Boolean get() = task != null

    val updatedAt: Double
        get() = when {
            session != null -> session.updatedAt
            task != null -> maxOf(task.updatedAt, children.firstOrNull { it.startedHere }?.session?.updatedAt ?: 0.0)
            else -> 0.0
        }

    val pinnedAt: Double?
        get() = session?.pinnedAt ?: task?.pinnedAt

    val projectPath: String
        get() = session?.projectPath ?: task?.projectPath ?: ""

    val scratch: Boolean
        get() = session?.scratch == true

    val ownWaits: Boolean
        get() = when {
            session != null -> session.isWaitingUser
            task != null -> task.status == TaskStatus.RUNNING && task.needsYou
            else -> false
        }

    val ownRuns: Boolean
        get() = when {
            session != null -> session.isWorking
            task != null -> task.status == TaskStatus.RUNNING && task.running
            else -> false
        }

    val askingSubagent: SessionSummary? get() = subagents.firstOrNull { it.isWaitingUser }

    val needsYou: Boolean get() = ownWaits || askingSubagent != null || children.any { it.waits }

    val running: Boolean get() = ownRuns || subagents.any { it.isWorking } || children.any { it.running }

    val group: HomeGroup
        get() = when {
            needsYou -> HomeGroup.NeedsYou
            running || task?.status == TaskStatus.RUNNING -> HomeGroup.Running
            else -> HomeGroup.Recent
        }

    /** 汇总该节点及所有子节点等待用户处理的请求条数。 */
    val requestsCount: Int
        get() {
            var count = children.count { child ->
                if (child.step != null) child.session?.isWaitingUser == false && child.waits
                else child.waits
            }
            count += subagents.count { it.isWaitingUser }
            when {
                session != null && session.isWaitingUser -> count += 1
                task != null && task.status == TaskStatus.RUNNING && task.needsYou -> {
                    count += maxOf(1, task.steps.count { it.state == StepState.NEEDS_YOU })
                }
            }
            return count
        }

    val requestAgents: List<String>
        get() = buildList {
            if (session != null && session.isWaitingUser) add(session.agentId)
            if (task != null && task.status == TaskStatus.RUNNING) {
                addAll(task.steps.filter { it.state == StepState.NEEDS_YOU }.mapNotNull { it.agentId })
            }
            addAll(subagents.filter { it.isWaitingUser }.map { it.agentId })
            addAll(children.mapNotNull { it.asking?.agentId })
        }

    val runningAgents: List<String>
        get() = buildList {
            if (session != null && ownRuns) add(session.agentId)
            if (task != null && task.status == TaskStatus.RUNNING) {
                addAll(task.steps.filter { it.state == StepState.RUNNING || it.state == StepState.NEEDS_YOU }.mapNotNull { it.agentId })
            }
            addAll(subagents.filter { it.isWorking }.map { it.agentId })
            addAll(children.filter { it.running }.mapNotNull { it.agentId })
        }

    /** 会话有子会话在跑或等你时默认自动展开，Workflow 需求默认收起。 */
    val defaultOpen: Boolean
        get() = !isTask && children.any { it.running || it.waits }
}

internal val SessionSummary.isWaitingUser: Boolean
    get() = permissionCount > 0 || attention == SessionAttention.PERMISSION

internal val SessionSummary.isWorking: Boolean
    get() = status.isRunning || status == SessionStatus.STARTING

internal val SessionSummary.displayTitle: String
    get() = title?.takeIf { it.isNotBlank() } ?: KettuStrings.t("Untitled session")

/** 为单台主机建立 Home 树（过滤自身或祖先已归档及预热会话，挂载子会话与已启动步骤）。 */
internal fun buildHostHomeTree(host: HostModel, state: HostUiState): List<HomeNode> {
    // D9: Exclude bot_main and active bot_work sessions from regular Home project/status lists.
    val liveSessions = state.sessions.filter {
        it.prepared == null && !state.isSessionArchived(it.id) && !it.isHiddenFromNormalProjectList
    }
    val byId = liveSessions.associateBy { it.id }

    val kids = mutableMapOf<String, MutableList<SessionSummary>>()
    val agents = mutableMapOf<String, MutableList<SessionSummary>>()

    for (s in liveSessions) {
        val parent = s.parentId ?: continue
        when (s.origin) {
            SessionOrigin.USER -> kids.getOrPut(parent) { mutableListOf() }.add(s)
            SessionOrigin.SUBAGENT -> agents.getOrPut(parent) { mutableListOf() }.add(s)
            else -> Unit
        }
    }
    kids.values.forEach { list -> list.sortWith(compareBy<SessionSummary> { it.createdAt }.thenBy { it.id }) }
    agents.values.forEach { list -> list.sortWith(compareBy<SessionSummary> { it.createdAt }.thenBy { it.id }) }

    fun collectChildren(parentId: String, level: Int, seen: MutableSet<String>): List<HomeChild> {
        val out = mutableListOf<HomeChild>()
        for (child in kids[parentId].orEmpty()) {
            if (!seen.add(child.id)) continue
            out.add(HomeChild(session = child, level = level, subagents = agents[child.id].orEmpty()))
            out.addAll(collectChildren(child.id, 2, seen))
        }
        for (sub in agents[parentId].orEmpty()) {
            if (!seen.add(sub.id)) continue
            out.addAll(collectChildren(sub.id, level, seen))
        }
        return out
    }

    val liveTasks = state.tasks.filter { it.archivedAt == null }
    val stepSessionIds = state.tasks.flatMap { it.steps.mapNotNull { st -> st.sessionId } }.toSet()

    // 从顶层会话启动的任务接管该顶层行，原会话挂在其第一位子节点
    val startedFrom = mutableMapOf<String, String>()
    for (task in liveTasks.sortedByDescending { it.createdAt }) {
        val originId = task.from?.sessionId ?: continue
        if (originId in startedFrom) continue
        val originSession = byId[originId] ?: continue
        if (originSession.origin == SessionOrigin.USER && originSession.parentId == null) {
            startedFrom[originId] = task.id
        }
    }
    val taskOrigins = startedFrom.entries.associate { (sid, tid) -> tid to sid }

    val nodes = mutableListOf<HomeNode>()
    for (s in liveSessions) {
        if (s.origin != SessionOrigin.USER) continue
        val parent = s.parentId
        if (parent != null && (parent in byId || parent in stepSessionIds)) continue
        if (s.id in startedFrom) continue
        val seen = mutableSetOf(s.id)
        val childRows = collectChildren(s.id, 1, seen)
        nodes.add(
            HomeNode(
                host = host,
                hostState = state,
                session = s,
                children = childRows,
                subagents = agents[s.id].orEmpty(),
            ),
        )
    }

    for (task in liveTasks) {
        val seen = mutableSetOf<String>()
        val childRows = mutableListOf<HomeChild>()
        val originId = taskOrigins[task.id]
        val originSummary = originId?.let { byId[it] }
        if (originSummary != null) {
            seen.add(originSummary.id)
            childRows.add(
                HomeChild(
                    session = originSummary,
                    level = 1,
                    subagents = agents[originSummary.id].orEmpty(),
                    startedHere = true,
                ),
            )
            childRows.addAll(collectChildren(originSummary.id, 2, seen))
        }
        val startedSteps = task.steps
            .filter { it.rounds > 0 && it.startedAt != null }
            .sortedWith(compareBy<TaskStepSummary> { it.startedAt ?: 0.0 }.thenBy { it.id })
        for (step in startedSteps) {
            val stepSession = step.sessionId?.let { byId[it] }
            val stepSubagents = step.sessionId?.let { agents[it].orEmpty() } ?: emptyList()
            childRows.add(HomeChild(session = stepSession, step = step, level = 1, subagents = stepSubagents))
            val sid = step.sessionId
            if (sid != null && seen.add(sid)) {
                childRows.addAll(collectChildren(sid, 2, seen))
            }
        }
        nodes.add(HomeNode(host = host, hostState = state, task = task, children = childRows))
    }

    return nodes.sortedByDescending { it.updatedAt }
}

/** 根据项目路径查找显示名。 */
internal fun HostUiState.projectDisplayName(path: String): String {
    if (path.isBlank()) return KettuStrings.t("No project")
    return projects.firstOrNull { it.path == path }?.name
        ?: path.trimEnd('/').substringAfterLast('/').ifBlank { path }
}

/** 按项目分组视图中的单个项目分组（对齐 iOS HomeByProject：以 `hostState.projects` 为权威真源，外加 No project）。 */
internal data class HomeProjectGroup(
    val path: String,
    val scratch: Boolean,
    val name: String,
    val nodes: List<HomeNode>,
    val icon: ProjectIcon? = null,
    val project: Project? = null,
)

private data class HomeProjectFilterItem(
    val path: String,
    val name: String,
    val icon: ProjectIcon?,
)

/**
 * 构建单台主机在「按项目」视图下的分组列表：
 * - 先展示无项目（Scratch）活跃会话（未限定具体项目筛选时）；
 * - 随后按主机返回的现存 `hostState.projects` 顺序逐项分组，已从桌面端删除的项目不会因残留任务路径而继续出现。
 */
internal fun buildHomeProjectGroups(
    hostState: HostUiState,
    hostNodes: List<HomeNode>,
    projectFilter: String?,
): List<HomeProjectGroup> {
    val groups = mutableListOf<HomeProjectGroup>()
    val scratchNodes = hostNodes.filter { it.scratch }
    if (scratchNodes.isNotEmpty() && projectFilter == null) {
        groups.add(
            HomeProjectGroup(
                path = "",
                scratch = true,
                name = KettuStrings.t("No project"),
                nodes = scratchNodes,
            ),
        )
    }
    for (project in hostState.projects) {
        if (projectFilter != null && project.path != projectFilter) continue
        val nodesForProject = hostNodes.filter { !it.scratch && it.projectPath == project.path }
        groups.add(
            HomeProjectGroup(
                path = project.path,
                scratch = false,
                name = project.name,
                nodes = nodesForProject,
                icon = project.icon,
                project = project,
            ),
        )
    }
    return groups
}

/** 聚合 NeedsYou 卡片条目。 */
private data class HomeNeedItem(
    val id: String,
    val host: HostModel,
    val hostState: HostUiState,
    val node: HomeNode,
    val session: SessionSummary? = null,
    val task: TaskSummary? = null,
    val parentTitle: String? = null,
    val askedAt: Double,
) {
    val title: String
        get() = session?.displayTitle ?: task?.title ?: ""
}

// ============================================================================
// Home 主屏幕
// ============================================================================

/**
 * Kettu Home 会话主页（1:1 复刻 iOS HomeView + NeedsYouCard + HomeGreeting + HomeTree + HomeByProject）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    app: AppModel,
    onNavigate: (AppRoute) -> Unit,
) {
    val langVersion = LocalLanguageVersion.current
    val _langGuard = langVersion

    val ui by app.state.collectAsState()
    val accountStatus by app.account.status.collectAsState()
    val regionSnapshot by app.regionSnapshot.collectAsState()
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val hostStates = ui.hosts.map { it to it.state.collectAsState().value }
    // Startup counts as fully drawn once every computer on Home has its sessions.
    ReportDrawnWhen { hostStates.all { it.second.loaded } }
    val filteredPair = remember(hostStates, ui.hostFilter) {
        ui.hostFilter?.let { id -> hostStates.firstOrNull { it.first.id == id } }
    }
    val scopedPairs = remember(hostStates, filteredPair) {
        if (filteredPair != null) listOf(filteredPair) else hostStates
    }

    val allNodes = remember(scopedPairs) {
        scopedPairs.flatMap { (host, st) -> buildHostHomeTree(host, st) }
            .sortedByDescending { it.updatedAt }
    }
    // Collect Bots across scoped hosts with pinned Bots fixed at the top and sorted by user preference.
    val scopedBots = remember(scopedPairs, ui.pinnedBots, ui.botSortMode) {
        buildOrderedScopedBots(
            scopedHostPairs = scopedPairs,
            pinnedBots = ui.pinnedBots,
            sortMode = ui.botSortMode,
        )
    }
    val needsYouNodes = remember(allNodes) { allNodes.filter { it.group == HomeGroup.NeedsYou } }
    val runningNodes = remember(allNodes) { allNodes.filter { it.group == HomeGroup.Running } }
    val recentNodes = remember(allNodes) {
        allNodes.filter { it.group == HomeGroup.Recent }.sortedWith(
            compareBy<HomeNode> { it.pinnedAt == null }
                .thenBy { it.pinnedAt ?: Double.MAX_VALUE }
                .thenByDescending { it.updatedAt },
        )
    }

    // NeedsYou 展开请求数据缓存（会话 ID -> OpenRequests）
    val openRequestsMap = remember { mutableStateMapOf<String, OpenRequests>() }
    var expandedNeedId by remember { mutableStateOf<String?>(null) }
    var projectFilter by remember(ui.hostFilter) { mutableStateOf<String?>(null) }
    var viewMenuOpen by remember { mutableStateOf(false) }

    // 交互弹窗与列表侧滑展开状态：子 Agent Sheet、长按菜单、归档三选一、删除确认、重命名、当前侧滑展开行 Key
    var subagentSheetData by remember { mutableStateOf<Pair<HostModel, List<SessionSummary>>?>(null) }
    var actionTarget by remember { mutableStateOf<Pair<HostModel, SessionSummary>?>(null) }
    var archiveConfirmTarget by remember { mutableStateOf<Triple<HostModel, SessionSummary, Int>?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<Pair<HostModel, SessionSummary>?>(null) }
    var renameTarget by remember { mutableStateOf<Pair<HostModel, SessionSummary>?>(null) }
    var projectActionTarget by remember { mutableStateOf<Pair<HostModel, Project>?>(null) }
    var iconPickerTarget by remember { mutableStateOf<Pair<HostModel, Project>?>(null) }
    var importSessionsTarget by remember { mutableStateOf<Pair<HostModel, Project>?>(null) }
    var botActionTarget by remember { mutableStateOf<ScopedBotItem?>(null) }
    var botEditorTarget by remember { mutableStateOf<Pair<HostModel, BotView>?>(null) }
    var botDeleteTarget by remember { mutableStateOf<Pair<HostModel, BotView>?>(null) }
    var openedSwipeKey by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    // 列表开始纵向滚动时，自动收回已展开的侧滑操作按钮
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && openedSwipeKey != null) {
            openedSwipeKey = null
        }
    }

    // 汇总 NeedsYou 卡片条目
    val needItems = remember(needsYouNodes, scopedPairs, openRequestsMap.size) {
        val out = mutableListOf<HomeNeedItem>()
        val seenIds = mutableSetOf<String>()
        for (node in needsYouNodes) {
            val parentTitle = node.session?.displayTitle ?: node.task?.title
            fun addSession(s: SessionSummary, under: String?) {
                val itemId = "${node.host.id}/${s.id}"
                if (!seenIds.add(itemId)) return
                val askedAt = openRequestsMap[itemId]?.askedAt?.values?.maxOrNull() ?: s.updatedAt
                out.add(
                    HomeNeedItem(
                        id = itemId,
                        host = node.host,
                        hostState = node.hostState,
                        node = node,
                        session = s,
                        parentTitle = under,
                        askedAt = askedAt,
                    ),
                )
            }
            if (node.session != null && node.session.isWaitingUser) {
                addSession(node.session, null)
            } else if (node.task != null && node.ownWaits) {
                val itemId = "${node.host.id}/task/${node.task.id}"
                if (seenIds.add(itemId)) {
                    out.add(
                        HomeNeedItem(
                            id = itemId,
                            host = node.host,
                            hostState = node.hostState,
                            node = node,
                            task = node.task,
                            askedAt = node.task.updatedAt,
                        ),
                    )
                }
            }
            node.subagents.filter { it.isWaitingUser }.forEach { addSession(it, parentTitle) }
            node.children.forEach { child ->
                val asking = child.asking
                if (asking != null) {
                    val under = if (child.session?.id == asking.id) parentTitle else child.session?.displayTitle
                    addSession(asking, under)
                }
            }
        }
        // D9: Keep waiting approvals from bot_work / bot_main surfaced in Needs you.
        for ((host, hostState) in scopedPairs) {
            for (s in hostState.sessions) {
                if (!s.isBotWork && !s.isBotMain) continue
                if (s.prepared != null || hostState.isSessionArchived(s.id) || !s.isWaitingUser) continue
                val itemId = "${host.id}/${s.id}"
                if (!seenIds.add(itemId)) continue
                val askedAt = openRequestsMap[itemId]?.askedAt?.values?.maxOrNull() ?: s.updatedAt
                out.add(
                    HomeNeedItem(
                        id = itemId,
                        host = host,
                        hostState = hostState,
                        node = HomeNode(host = host, hostState = hostState, session = s),
                        session = s,
                        askedAt = askedAt,
                    ),
                )
            }
        }
        out.sortedByDescending { it.askedAt }
    }

    // 异步拉取待处理会话的详细请求内容（用于 NeedsYou 卡片内就地审批）
    val askFetchKey = remember(needItems) {
        needItems.mapNotNull { item ->
            item.session?.let { "${item.host.id}/${it.id}/${it.updatedAt}/${item.hostState.linkVisual}" }
        }.joinToString(";")
    }
    LaunchedEffect(askFetchKey) {
        coroutineScope {
            needItems
                .filter { it.session != null && it.hostState.linkVisual == HostLinkVisual.Online }
                .map { item ->
                    async {
                        val sid = item.session!!.id
                        runCatching { item.host.client.requests(sid) }.onSuccess { req ->
                            openRequestsMap["${item.host.id}/$sid"] = req
                        }
                    }
                }
                .awaitAll()
        }
    }

    val isGlobalEmpty = ui.hosts.isEmpty() || (allNodes.isEmpty() && needItems.isEmpty() && scopedPairs.any { it.second.loaded })
    val multiHost = ui.hosts.size > 1 && filteredPair == null

    val distinctProjects = remember(scopedPairs) {
        val seen = mutableSetOf<String>()
        scopedPairs.flatMap { (_, st) -> st.projects }.mapNotNull { project ->
            if (!seen.add(project.path)) null else HomeProjectFilterItem(project.path, project.name, project.icon)
        }
    }
    // 当桌面端删除当前正在筛选的项目时，自动清空筛选避免界面卡在已删除项目上
    LaunchedEffect(distinctProjects, projectFilter) {
        val activeFilter = projectFilter ?: return@LaunchedEffect
        if (distinctProjects.none { it.path == activeFilter }) {
            projectFilter = null
        }
    }

    fun isNodeExpanded(node: HomeNode): Boolean {
        val toggled = node.id in ui.foldedParents
        return if (node.defaultOpen) !toggled else toggled
    }

    fun requestArchive(host: HostModel, summary: SessionSummary, activeChildrenCount: Int) {
        if (activeChildrenCount > 0) {
            archiveConfirmTarget = Triple(host, summary, activeChildrenCount)
        } else {
            host.archiveSession(summary.id, cascadeChildren = false)
        }
    }

    val pairingState by app.pairingRequests.state.collectAsState()

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
        contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
    ) {
        if (pairingState.dismissedCards.isNotEmpty()) {
            item(key = "pending_pairing_banner") {
                PendingPairingBanner(
                    app = app,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }

        // 顶部两行问候语
        item(key = "greeting") {
            val botActiveCount = scopedBots.sumOf { it.bot.activeCount }
            HomeGreetingHeader(
                accountName = (accountStatus as? AccountStatus.SignedIn)?.account?.profile?.name,
                filteredHost = filteredPair?.second,
                allHosts = scopedPairs.map { it.second },
                needsCount = needItems.size,
                requestAgents = needItems.mapNotNull { it.session?.agentId } + needsYouNodes.flatMap { it.requestAgents },
                runningCount = runningNodes.size + botActiveCount,
                runningAgents = runningNodes.flatMap { it.runningAgents },
                readyCount = allNodes.count { it.group == HomeGroup.Recent && it.session?.isUnread == true },
                isEmpty = allNodes.isEmpty() && scopedBots.isEmpty() && needItems.isEmpty(),
            )
        }

        // 正在为安装更新而重启的电脑显示温和的蓝色重启横幅，不与常规离线/失败横幅混淆。
        val restartingPairs = scopedPairs.filter {
            it.second.linkVisual != HostLinkVisual.Online && it.second.isActivelyRestartingForUpdate()
        }
        restartingPairs.forEach { (restartHost, restartState) ->
            item(key = "restarting_banner_${restartHost.id}") {
                RestartingHostBanner(
                    hostState = restartState,
                    onOpenUpdates = { onNavigate(AppRoute.HostManage(restartHost.id, HostManagePage.Updates)) },
                )
            }
        }

        // Show clear reconnection failure or offline banners with a Retry action for any disconnected
        // computer in the current scope (both single-computer and all-computers views).
        val disconnectedPairs = scopedPairs.filter {
            (it.second.linkVisual == HostLinkVisual.Offline || it.second.linkVisual == HostLinkVisual.Failed) &&
                !it.second.isActivelyRestartingForUpdate()
        }
        disconnectedPairs.forEach { (discHost, discState) ->
            item(key = "offline_banner_${discHost.id}") {
                OfflineHostBanner(
                    hostState = discState,
                    showHostPrefix = filteredPair == null && scopedPairs.size > 1,
                    onRetry = if (discState.canRetry && discHost.remote != null) {
                        { discHost.remote.retry() }
                    } else {
                        null
                    },
                )
            }
        }

        // D7: Render Bots section only when at least one Bot exists across scoped hosts.
        if (scopedBots.isNotEmpty()) {
            item(key = "home_bots_section") {
                HomeBotsSection(
                    bots = scopedBots,
                    sortMode = ui.botSortMode,
                    openedSwipeKey = openedSwipeKey,
                    onOpenedSwipeKeyChange = { openedSwipeKey = it },
                    onSelectSortMode = app::setBotSortMode,
                    onOpenBot = { hostId, botId -> onNavigate(AppRoute.BotChat(hostId, botId)) },
                    onTogglePinBot = { hostId, botId -> app.togglePinBot(hostId, botId) },
                    onLongPressBot = { item ->
                        openedSwipeKey = null
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        botActionTarget = item
                    },
                    onOpenAllBots = { app.setSection(AppSection.Bots) },
                )
            }
        }

        // 空状态：无电脑或无会话（按项目视图只要电脑仍有现存项目就继续显示项目分组，不误落到空状态页）
        val hasAnyProjects = scopedPairs.any { it.second.projects.isNotEmpty() }
        if (ui.hosts.isEmpty()) {
            item(key = "no_computers") {
                HomeNoComputerCard(onAddComputer = { onNavigate(AppRoute.AddComputer) })
            }
        } else if (ui.homeGroupMode == HomeGroupMode.Project && (hasAnyProjects || allNodes.isNotEmpty())) {
            // 按项目分组视图（电脑 -> 项目 -> 会话三层）
            item(key = "project_header") {
                KettuSectionHeader(
                    title = KettuStrings.t("By project"),
                    trailing = {
                        HomeViewMenuButton(
                            groupMode = ui.homeGroupMode,
                            projectFilter = projectFilter,
                            projects = distinctProjects,
                            hosts = scopedPairs,
                            showFinishedSubAgents = ui.showFinishedSubAgents,
                            expanded = viewMenuOpen,
                            onExpandedChange = { viewMenuOpen = it },
                            onSelectGroup = { app.setHomeGroupMode(it) },
                            onSelectProject = { projectFilter = it },
                            onToggleFinishedSubAgents = { app.setShowFinishedSubAgents(it) },
                            onOpenArchived = { hostId -> onNavigate(AppRoute.ArchivedSessions(hostId)) },
                        )
                    },
                )
            }

            scopedPairs.forEach { (host, hostState) ->
                val hostNodes = allNodes.filter { it.host.id == host.id }
                val projectGroups = buildHomeProjectGroups(hostState, hostNodes, projectFilter)
                if (projectGroups.isNotEmpty() || scopedPairs.size == 1) {
                    item(key = "proj_host_${host.id}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigate(AppRoute.Host(host.id)) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HostSystemIcon(system = hostState.platform, size = 15.dp, tint = colors.ink2)
                            Text(
                                text = hostState.name,
                                style = KettuType.section.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.ink,
                            )
                            ConnectionStatusDot(state = hostState.linkVisual, size = 6.dp)
                            Text(
                                text = hostState.displayReachLabel(regionSnapshot, app.regions.main).ifBlank { hostState.linkVisual.name },
                                style = KettuType.facts,
                                color = colors.ink3,
                            )
                        }
                    }

                    projectGroups.forEach { group ->
                        val projPath = group.path
                        val projName = group.name
                        val projectModel = group.project
                        val projGroupKey = "project:${host.id}:$projPath"
                        val projCollapsed = projGroupKey in ui.collapsedHomeGroups
                        item(key = "proj_${host.id}_$projPath") {
                            val canOpenProject = !group.scratch && projPath.isNotEmpty()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .combinedClickable(
                                            enabled = group.nodes.isNotEmpty() || canOpenProject || projectModel != null,
                                            onClick = {
                                                if (group.nodes.isNotEmpty()) {
                                                    openedSwipeKey = null
                                                    app.toggleHomeGroup(projGroupKey)
                                                } else if (canOpenProject) {
                                                    onNavigate(AppRoute.Project(host.id, projPath))
                                                }
                                            },
                                            onLongClick = {
                                                if (projectModel != null) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    projectActionTarget = host to projectModel
                                                }
                                            },
                                        )
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (group.scratch) {
                                        KettuIconView(
                                            icon = KettuIcon.Chat,
                                            size = 15.dp,
                                            tint = colors.ink3,
                                        )
                                    } else {
                                        ProjectIconMark(
                                            icon = group.icon,
                                            size = 16.dp,
                                            defaultTint = colors.folder,
                                            iconDefaultTint = colors.iconInk,
                                        )
                                    }
                                    Text(
                                        text = projName,
                                        style = KettuType.buttonSmall.copy(fontWeight = FontWeight.Medium),
                                        color = colors.ink2,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (group.nodes.isNotEmpty()) {
                                        Text(
                                            text = group.nodes.size.toString(),
                                            style = KettuType.tag,
                                            color = colors.ink3,
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (canOpenProject) {
                                        val detailsLabel = "${KettuStrings.t("Project details")}: $projName"
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .semantics {
                                                    contentDescription = detailsLabel
                                                    role = Role.Button
                                                }
                                                .clickable {
                                                    onNavigate(AppRoute.Project(host.id, projPath))
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            KettuIconView(icon = KettuIcon.More, size = 15.dp, tint = colors.ink3)
                                        }
                                    }
                                    val newSessionLabel = KettuStrings.t("New session in this project")
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .semantics {
                                                contentDescription = newSessionLabel
                                                role = Role.Button
                                            }
                                            .clickable {
                                                onNavigate(
                                                    AppRoute.NewSession(
                                                        NewSessionTarget(
                                                            hostId = host.id,
                                                            projectPath = if (group.scratch) null else projPath.ifEmpty { null },
                                                        ),
                                                    ),
                                                )
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        KettuIconView(icon = KettuIcon.Plus, size = 15.dp, tint = colors.ink3)
                                    }
                                }
                            }
                        }
                        if (!projCollapsed) {
                            items(group.nodes, key = { "bp_${it.id}" }) { node ->
                                HomeTreeNodeBlock(
                                    node = node,
                                    swipeKeyPrefix = "bp_${node.id}",
                                    openedSwipeKey = openedSwipeKey,
                                    onOpenedSwipeKeyChange = { openedSwipeKey = it },
                                    showHostTag = false,
                                    expanded = isNodeExpanded(node),
                                    showFinishedSubAgents = ui.showFinishedSubAgents,
                                    onToggleFold = { app.toggleFoldParent(node.id) },
                                    onOpenSession = { h, sid -> onNavigate(AppRoute.Session(SessionRef(h.id, sid))) },
                                    onOpenTask = { h, tid -> onNavigate(AppRoute.Task(TaskRef(h.id, tid))) },
                                    onOpenSubagents = { h, list -> subagentSheetData = h to list },
                                    onLongPressSession = { h, s -> actionTarget = h to s },
                                    onSwipePin = { h, s -> h.togglePinSession(s.id, !s.isPinned) },
                                    onSwipeToggleUnread = { h, s -> h.markSessionUnread(s.id, !s.isUnread) },
                                    onSwipeArchive = { h, s, kids -> requestArchive(h, s, kids) },
                                    onSwipeDelete = { h, s -> deleteConfirmTarget = h to s },
                                )
                            }
                        }
                    }
                }
            }
        } else if (isGlobalEmpty && allNodes.isEmpty()) {
            item(key = "no_sessions") {
                HomeEmptySessionsCard(
                    filteredHost = filteredPair?.second,
                    onNewSession = {
                        onNavigate(AppRoute.NewSession(NewSessionTarget(hostId = filteredPair?.first?.id)))
                    },
                )
            }
        } else {
            // 按状态分组视图：Needs you -> Running -> Recent（含 Pinned 置顶项）
            val needsCollapsed = "status:needs_you" in ui.collapsedHomeGroups
            val runningCollapsed = "status:running" in ui.collapsedHomeGroups
            val recentCollapsed = "status:recent" in ui.collapsedHomeGroups

            if (needItems.isNotEmpty()) {
                item(key = "sec_needs_you") {
                    KettuSectionHeader(
                        title = KettuStrings.t("Needs you"),
                        count = needItems.size,
                        onToggleCollapse = {
                            openedSwipeKey = null
                            app.toggleHomeGroup("status:needs_you")
                        },
                    )
                }
                if (!needsCollapsed) {
                    item(key = "needs_you_card") {
                        val activeId = needItems.firstOrNull { it.id == expandedNeedId }?.id ?: needItems.first().id
                        NeedsYouAggregateCard(
                            items = needItems,
                            expandedId = activeId,
                            openRequestsMap = openRequestsMap,
                            multiHost = multiHost,
                            onSelectItem = { expandedNeedId = it },
                            onAnswer = { item, request, decision, payload ->
                                item.session?.let { s ->
                                    item.host.answers.answer(s.id, request, decision, payload) {
                                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                    }
                                }
                            },
                            onOpenItem = { item ->
                                when {
                                    item.session != null && item.session.isBotMain && item.session.bot != null -> onNavigate(
                                        AppRoute.BotChat(item.host.id, item.session.bot!!.botId),
                                    )
                                    item.session != null -> onNavigate(
                                        AppRoute.Session(SessionRef(item.host.id, item.session.id)),
                                    )
                                    item.task != null -> onNavigate(
                                        AppRoute.Task(TaskRef(item.host.id, item.task.id)),
                                    )
                                }
                            },
                        )
                    }
                    // 存在子会话的 NeedsYou 父节点紧随卡片下方展开，保留树形上下文
                    val parentNeedNodes = needsYouNodes.filter { it.children.isNotEmpty() }
                    items(parentNeedNodes, key = { "ny_${it.id}" }) { node ->
                        HomeTreeNodeBlock(
                            node = node,
                            swipeKeyPrefix = "ny_${node.id}",
                            openedSwipeKey = openedSwipeKey,
                            onOpenedSwipeKeyChange = { openedSwipeKey = it },
                            showHostTag = multiHost,
                            expanded = isNodeExpanded(node),
                            showFinishedSubAgents = ui.showFinishedSubAgents,
                            onToggleFold = { app.toggleFoldParent(node.id) },
                            onOpenSession = { h, sid -> onNavigate(AppRoute.Session(SessionRef(h.id, sid))) },
                            onOpenTask = { h, tid -> onNavigate(AppRoute.Task(TaskRef(h.id, tid))) },
                            onOpenSubagents = { h, list -> subagentSheetData = h to list },
                            onLongPressSession = { h, s -> actionTarget = h to s },
                            onSwipePin = { h, s -> h.togglePinSession(s.id, !s.isPinned) },
                            onSwipeToggleUnread = { h, s -> h.markSessionUnread(s.id, !s.isUnread) },
                            onSwipeArchive = { h, s, kids -> requestArchive(h, s, kids) },
                            onSwipeDelete = { h, s -> deleteConfirmTarget = h to s },
                        )
                    }
                }
            }

            if (runningNodes.isNotEmpty()) {
                item(key = "sec_running") {
                    Spacer(Modifier.height(6.dp))
                    KettuSectionHeader(
                        title = KettuStrings.t("Running"),
                        count = runningNodes.size,
                        onToggleCollapse = {
                            openedSwipeKey = null
                            app.toggleHomeGroup("status:running")
                        },
                    )
                }
                if (!runningCollapsed) {
                    items(runningNodes, key = { "run_${it.id}" }) { node ->
                        HomeTreeNodeBlock(
                            node = node,
                            swipeKeyPrefix = "run_${node.id}",
                            openedSwipeKey = openedSwipeKey,
                            onOpenedSwipeKeyChange = { openedSwipeKey = it },
                            showHostTag = multiHost,
                            expanded = isNodeExpanded(node),
                            showFinishedSubAgents = ui.showFinishedSubAgents,
                            onToggleFold = { app.toggleFoldParent(node.id) },
                            onOpenSession = { h, sid -> onNavigate(AppRoute.Session(SessionRef(h.id, sid))) },
                            onOpenTask = { h, tid -> onNavigate(AppRoute.Task(TaskRef(h.id, tid))) },
                            onOpenSubagents = { h, list -> subagentSheetData = h to list },
                            onLongPressSession = { h, s -> actionTarget = h to s },
                            onSwipePin = { h, s -> h.togglePinSession(s.id, !s.isPinned) },
                            onSwipeToggleUnread = { h, s -> h.markSessionUnread(s.id, !s.isUnread) },
                            onSwipeArchive = { h, s, kids -> requestArchive(h, s, kids) },
                            onSwipeDelete = { h, s -> deleteConfirmTarget = h to s },
                        )
                    }
                }
            }

            val visibleRecent = recentNodes.filter { projectFilter == null || it.projectPath == projectFilter }
            item(key = "sec_recent") {
                Spacer(Modifier.height(6.dp))
                KettuSectionHeader(
                    title = KettuStrings.t("Recent"),
                    count = visibleRecent.size,
                    onToggleCollapse = if (visibleRecent.isNotEmpty()) {
                        {
                            openedSwipeKey = null
                            app.toggleHomeGroup("status:recent")
                        }
                    } else {
                        null
                    },
                    trailing = {
                        HomeViewMenuButton(
                            groupMode = ui.homeGroupMode,
                            projectFilter = projectFilter,
                            projects = distinctProjects,
                            hosts = scopedPairs,
                            showFinishedSubAgents = ui.showFinishedSubAgents,
                            expanded = viewMenuOpen,
                            onExpandedChange = { viewMenuOpen = it },
                            onSelectGroup = { app.setHomeGroupMode(it) },
                            onSelectProject = { projectFilter = it },
                            onToggleFinishedSubAgents = { app.setShowFinishedSubAgents(it) },
                            onOpenArchived = { hostId -> onNavigate(AppRoute.ArchivedSessions(hostId)) },
                        )
                    },
                )
            }
            if (!recentCollapsed) {
                items(visibleRecent, key = { "rec_${it.id}" }) { node ->
                    HomeTreeNodeBlock(
                        node = node,
                        swipeKeyPrefix = "rec_${node.id}",
                        openedSwipeKey = openedSwipeKey,
                        onOpenedSwipeKeyChange = { openedSwipeKey = it },
                        showHostTag = multiHost,
                        expanded = isNodeExpanded(node),
                        showFinishedSubAgents = ui.showFinishedSubAgents,
                        onToggleFold = { app.toggleFoldParent(node.id) },
                        onOpenSession = { h, sid -> onNavigate(AppRoute.Session(SessionRef(h.id, sid))) },
                        onOpenTask = { h, tid -> onNavigate(AppRoute.Task(TaskRef(h.id, tid))) },
                        onOpenSubagents = { h, list -> subagentSheetData = h to list },
                        onLongPressSession = { h, s -> actionTarget = h to s },
                        onSwipePin = { h, s -> h.togglePinSession(s.id, !s.isPinned) },
                        onSwipeToggleUnread = { h, s -> h.markSessionUnread(s.id, !s.isUnread) },
                        onSwipeArchive = { h, s, kids -> requestArchive(h, s, kids) },
                        onSwipeDelete = { h, s -> deleteConfirmTarget = h to s },
                    )
                }
            }
        }
    }

    // 子 Agent BottomSheet
    subagentSheetData?.let { (host, subagents) ->
        ModalBottomSheet(
            onDismissRequest = { subagentSheetData = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.card,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = KettuStrings.t("Sub-agents"),
                        style = KettuType.navTitle,
                        color = colors.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = KettuStrings.t("Show finished"),
                        style = KettuType.facts,
                        color = colors.ink2,
                    )
                    Spacer(Modifier.width(8.dp))
                    KettuSwitch(
                        checked = ui.showFinishedSubAgents,
                        onCheckedChange = { app.setShowFinishedSubAgents(it) },
                    )
                }
                Spacer(Modifier.height(10.dp))
                val shownSubs = if (ui.showFinishedSubAgents) {
                    subagents.sortedWith(compareByDescending<SessionSummary> { it.isWorking }.thenByDescending { it.createdAt })
                } else {
                    subagents.filter { it.isWorking || it.isWaitingUser }.sortedByDescending { it.createdAt }
                }
                if (shownSubs.isEmpty()) {
                    Text(
                        text = KettuStrings.t("No running sub-agents"),
                        style = KettuType.facts,
                        color = colors.ink3,
                        modifier = Modifier.padding(vertical = 18.dp),
                    )
                } else {
                    shownSubs.forEach { sub ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    subagentSheetData = null
                                    onNavigate(AppRoute.Session(SessionRef(host.id, sub.id)))
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            when {
                                sub.isWaitingUser -> AttentionDot(size = 8.dp)
                                sub.isWorking -> TypingDotsCapsule(compact = true)
                                sub.status == SessionStatus.FAILED -> KettuIconView(KettuIcon.Alert, size = 16.dp, tint = colors.dangerStrong)
                                else -> KettuIconView(KettuIcon.CheckCircle, size = 16.dp, tint = colors.ok)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sub.displayTitle,
                                    style = KettuType.rowTitle.copy(fontSize = 15.sp),
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = formatRelativeClock(sub.updatedAt),
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                            }
                            KettuIconView(icon = KettuIcon.ChevronRight, size = 15.dp, tint = colors.faint)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    // 会话长按操作 BottomSheet
    actionTarget?.let { (host, summary) ->
        val hostStateSnapshot = host.state.value
        val activeKidsCount = hostStateSnapshot.sessions.count {
            it.parentId == summary.id &&
                it.prepared == null &&
                !hostStateSnapshot.isSessionArchived(it.id) &&
                it.origin == SessionOrigin.USER
        }
        ModalBottomSheet(
            onDismissRequest = { actionTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.card,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = summary.displayTitle,
                    style = KettuType.navTitle,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
                HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                if (summary.parentId == null) {
                    SessionMenuRow(
                        icon = if (summary.isPinned) KettuIcon.Unpin else KettuIcon.Pin,
                        label = if (summary.isPinned) KettuStrings.t("Unpin") else KettuStrings.t("Pin"),
                        onClick = {
                            host.togglePinSession(summary.id, !summary.isPinned)
                            actionTarget = null
                        },
                    )
                }
                SessionMenuRow(
                    icon = KettuIcon.Mail,
                    label = if (summary.isUnread) KettuStrings.t("Mark as read") else KettuStrings.t("Mark as unread"),
                    onClick = {
                        host.markSessionUnread(summary.id, !summary.isUnread)
                        actionTarget = null
                    },
                )
                SessionMenuRow(
                    icon = KettuIcon.Rename,
                    label = KettuStrings.t("Rename"),
                    onClick = {
                        actionTarget = null
                        renameTarget = host to summary
                    },
                )
                if (summary.parentId == null) {
                    SessionMenuRow(
                        icon = KettuIcon.Archive,
                        label = KettuStrings.t("Archive"),
                        onClick = {
                            actionTarget = null
                            requestArchive(host, summary, activeKidsCount)
                        },
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                SessionMenuRow(
                    icon = KettuIcon.Trash,
                    label = KettuStrings.t("Delete"),
                    destructive = true,
                    onClick = {
                        actionTarget = null
                        deleteConfirmTarget = host to summary
                    },
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // 含未归档子会话的父会话归档三选一确认弹窗
    archiveConfirmTarget?.let { (host, summary, kidsCount) ->
        AlertDialog(
            onDismissRequest = { archiveConfirmTarget = null },
            containerColor = colors.card,
            title = {
                Text(text = KettuStrings.t("Archive sub-sessions too?"), style = KettuType.navTitle, color = colors.ink)
            },
            text = {
                Text(
                    text = KettuStrings.tf(
                        "“%@” has %lld sub-sessions. You can archive only this session or archive all of them together.",
                        summary.displayTitle,
                        kidsCount,
                    ),
                    style = KettuType.body,
                    color = colors.ink2,
                )
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        host.archiveSession(summary.id, cascadeChildren = true)
                        archiveConfirmTarget = null
                    }) {
                        Text(KettuStrings.t("Archive all"), color = colors.control)
                    }
                    TextButton(onClick = {
                        host.archiveSession(summary.id, cascadeChildren = false)
                        archiveConfirmTarget = null
                    }) {
                        Text(KettuStrings.t("Archive only this session"), color = colors.ink)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { archiveConfirmTarget = null }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink3)
                }
            },
        )
    }

    // 删除会话确认弹窗
    deleteConfirmTarget?.let { (host, summary) ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            containerColor = colors.card,
            title = {
                Text(text = KettuStrings.t("Delete session?"), style = KettuType.navTitle, color = colors.ink)
            },
            text = {
                Text(
                    text = KettuStrings.tf("“%@” and its conversation are deleted on %@.", summary.displayTitle, host.state.value.name),
                    style = KettuType.body,
                    color = colors.ink2,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    host.deleteSession(summary.id)
                    deleteConfirmTarget = null
                }) {
                    Text(KettuStrings.t("Delete"), color = colors.dangerStrong)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
        )
    }

    // 重命名会话对话框
    renameTarget?.let { (host, summary) ->
        var text by remember(summary.id) { mutableStateOf(summary.title.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = colors.card,
            title = {
                Text(text = KettuStrings.t("Rename session"), style = KettuType.navTitle, color = colors.ink)
            },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text(KettuStrings.t("Session title")) },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { host.renameSession(summary.id, text.trim()) }
                    renameTarget = null
                }) {
                    Text(KettuStrings.t("Save"), color = colors.control)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
        )
    }

    // Long-press quick menu for project rows in By-project view.
    projectActionTarget?.let { (targetHost, targetProject) ->
        val hostOnline = targetHost.state.collectAsState().value.linkVisual == HostLinkVisual.Online
        ModalBottomSheet(
            onDismissRequest = { projectActionTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.card,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ProjectIconMark(
                        icon = targetProject.icon,
                        size = 18.dp,
                        defaultTint = colors.folder,
                        iconDefaultTint = colors.iconInk,
                    )
                    Text(
                        text = targetProject.name,
                        style = KettuType.navTitle,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                SessionMenuRow(
                    icon = KettuIcon.Paint,
                    label = KettuStrings.t("Customize icon"),
                    onClick = {
                        projectActionTarget = null
                        if (hostOnline) {
                            iconPickerTarget = targetHost to targetProject
                        } else {
                            app.showToast(KettuStrings.t("This computer is offline."))
                        }
                    },
                )
                SessionMenuRow(
                    icon = KettuIcon.NewSession,
                    label = KettuStrings.t("New session in this project"),
                    onClick = {
                        projectActionTarget = null
                        onNavigate(
                            AppRoute.NewSession(
                                NewSessionTarget(hostId = targetHost.id, projectPath = targetProject.path),
                            ),
                        )
                    },
                )
                if (!targetProject.missing) {
                    SessionMenuRow(
                        icon = KettuIcon.Download,
                        label = KettuStrings.t("Import sessions…"),
                        onClick = {
                            projectActionTarget = null
                            if (hostOnline) {
                                importSessionsTarget = targetHost to targetProject
                            } else {
                                app.showToast(KettuStrings.t("This computer is offline."))
                            }
                        },
                    )
                }
                SessionMenuRow(
                    icon = KettuIcon.Folder,
                    label = KettuStrings.t("Project details"),
                    onClick = {
                        projectActionTarget = null
                        onNavigate(AppRoute.Project(targetHost.id, targetProject.path))
                    },
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Custom project icon picker sheet opened from Home By-project rows.
    iconPickerTarget?.let { (targetHost, targetProject) ->
        val hostSnapshot by targetHost.state.collectAsState()
        val liveProject = hostSnapshot.projects.firstOrNull { it.path == targetProject.path } ?: targetProject
        val hostOnline = hostSnapshot.linkVisual == HostLinkVisual.Online
        ProjectIconPickerSheet(
            project = liveProject,
            online = hostOnline,
            onDismiss = { iconPickerTarget = null },
            onSave = { nextIcon -> targetHost.updateProjectIcon(liveProject.path, nextIcon) },
            onSaved = { nextIcon ->
                iconPickerTarget = null
                app.showToast(
                    if (nextIcon == null) {
                        KettuStrings.t("Project icon reset")
                    } else {
                        KettuStrings.t("Project icon updated")
                    },
                )
            },
        )
    }

    importSessionsTarget?.let { (targetHost, targetProject) ->
        val hostSnapshot by targetHost.state.collectAsState()
        val liveProject = hostSnapshot.projects.firstOrNull { it.path == targetProject.path } ?: targetProject
        ImportSessionsSheet(
            app = app,
            host = targetHost,
            project = liveProject,
            onDismiss = { importSessionsTarget = null },
            onOpenSession = { ref -> onNavigate(AppRoute.Session(ref)) },
        )
    }

    // Long-press quick menu for Bot rows on Home (Pin/Unpin, Open chat, Edit, Pause/Resume, Delete).
    botActionTarget?.let { target ->
        val liveItem = scopedBots.firstOrNull { it.stableKey == target.stableKey } ?: target
        BotActionSheet(
            item = liveItem,
            onDismiss = { botActionTarget = null },
            onTogglePin = { app.togglePinBot(liveItem.host.id, liveItem.bot.id) },
            onOpenChat = { onNavigate(AppRoute.BotChat(liveItem.host.id, liveItem.bot.id)) },
            onEdit = { botEditorTarget = liveItem.host to liveItem.bot },
            onTogglePaused = { liveItem.host.setBotPaused(liveItem.bot.id, !liveItem.bot.paused) },
            onDelete = { botDeleteTarget = liveItem.host to liveItem.bot },
        )
    }

    botEditorTarget?.let { (targetHost, targetBot) ->
        BotEditorSheet(
            app = app,
            initialHost = targetHost,
            editingBot = targetBot,
            onSaved = { _, _ -> app.showToast(KettuStrings.t("Bot updated")) },
            onDismiss = { botEditorTarget = null },
        )
    }

    botDeleteTarget?.let { (targetHost, targetBot) ->
        BotDeleteConfirmDialog(
            bot = targetBot,
            host = targetHost,
            onDeleted = {
                botDeleteTarget = null
                app.setBotPinned(targetHost.id, targetBot.id, pinned = false)
                app.showToast(KettuStrings.t("Bot deleted"))
            },
            onDismiss = { botDeleteTarget = null },
        )
    }
}

// ============================================================================
// 顶部问候语与内联 AgentMark 徽标
// ============================================================================

@Composable
private fun HomeGreetingHeader(
    accountName: String?,
    filteredHost: HostUiState?,
    allHosts: List<HostUiState>,
    needsCount: Int,
    requestAgents: List<String>,
    runningCount: Int,
    runningAgents: List<String>,
    readyCount: Int,
    isEmpty: Boolean,
) {
    val colors = Palette.colors
    val langVersion = LocalLanguageVersion.current
    val title = remember(filteredHost?.name, accountName, langVersion) {
        if (filteredHost != null) {
            KettuStrings.tf("On %@", filteredHost.name)
        } else {
            greetingForNow(accountName)
        }
    }

    val anyConnected = allHosts.any { it.linkVisual == HostLinkVisual.Online }
    val busyHosts = allHosts.filter {
        it.linkVisual == HostLinkVisual.Connecting || it.linkVisual == HostLinkVisual.Reconnecting
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = title,
            style = KettuType.hello,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.heightIn(min = 22.dp),
        ) {
            when {
                allHosts.isEmpty() -> {
                    Text(text = KettuStrings.t("No computers yet"), style = KettuType.facts, color = colors.ink2)
                }
                !anyConnected && filteredHost == null -> {
                    ConnectionStatusDot(
                        state = (busyHosts.firstOrNull() ?: allHosts.first()).linkVisual,
                        size = 8.dp,
                    )
                    val label = when {
                        busyHosts.size == 1 -> KettuStrings.tf("Connecting to %@…", busyHosts.first().name)
                        busyHosts.size > 1 -> KettuStrings.tf("Connecting to %lld computers…", busyHosts.size)
                        else -> KettuStrings.t("None of your computers is connected")
                    }
                    Text(text = label, style = KettuType.facts, color = colors.ink2)
                }
                isEmpty -> {
                    Text(text = KettuStrings.t("No sessions yet"), style = KettuType.facts, color = colors.ink2)
                }
                else -> {
                    val hasStatus = needsCount > 0 || runningCount > 0 || readyCount > 0
                    if (!hasStatus) {
                        // 默认安静态，同时内联展示当前可用 Agent 标志（去重）
                        val availableAgents = allHosts.flatMap { it.agents }
                            .map { it.harnessId ?: it.id.substringBefore('~') }
                            .distinct()
                            .take(4)
                        if (availableAgents.isNotEmpty()) {
                            InlineAgentMarks(availableAgents)
                        }
                        Text(
                            text = KettuStrings.t("Nothing needs you here"),
                            style = KettuType.facts,
                            color = colors.ink2,
                        )
                    } else {
                        if (needsCount > 0) {
                            InlineAgentMarks(requestAgents)
                            Text(
                                text = KettuStrings.tf("%lld need you", needsCount),
                                style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                                color = colors.ink,
                            )
                        }
                        if (runningCount > 0) {
                            if (needsCount > 0) Text("·", style = KettuType.facts, color = colors.ink3)
                            InlineAgentMarks(runningAgents)
                            Text(
                                text = KettuStrings.tf("%lld running", runningCount),
                                style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                                color = colors.ink,
                            )
                        }
                        if (readyCount > 0) {
                            if (needsCount > 0 || runningCount > 0) Text("·", style = KettuType.facts, color = colors.ink3)
                            Text(
                                text = KettuStrings.tf("%lld ready", readyCount),
                                style = KettuType.facts,
                                color = colors.ink2,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 按 Harness 去重后内联绘制最多 3 枚 AgentMark 小圆标。 */
@Composable
private fun InlineAgentMarks(agentIds: List<String>) {
    val distinctHarnesses = remember(agentIds) {
        agentIds.map { it.substringBefore('~') }.distinct().take(3)
    }
    if (distinctHarnesses.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        distinctHarnesses.forEach { harness ->
            AgentMark(agentId = harness, size = 15.dp)
        }
    }
}

internal fun greetingForNow(name: String?): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val base = when (hour) {
        in 5..11 -> KettuStrings.t("Good morning")
        in 12..17 -> KettuStrings.t("Good afternoon")
        in 18..22 -> KettuStrings.t("Good evening")
        else -> KettuStrings.t("Up late")
    }
    val clean = name?.trim()?.takeIf { it.isNotEmpty() } ?: return base
    return KettuStrings.tf("%@, %@", base, clean)
}

// ============================================================================
// NeedsYou 聚合展开/收起卡片（支持就地 Allow once / Deny / Open）
// ============================================================================

@Composable
private fun NeedsYouAggregateCard(
    items: List<HomeNeedItem>,
    expandedId: String,
    openRequestsMap: Map<String, OpenRequests>,
    multiHost: Boolean,
    onSelectItem: (String) -> Unit,
    onAnswer: (HomeNeedItem, ThreadRequest, String, Map<String, Any?>) -> Unit,
    onOpenItem: (HomeNeedItem) -> Unit,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(20.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .border(0.5.dp, colors.line, shape),
        shape = shape,
        color = colors.card,
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            items.forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        thickness = 0.5.dp,
                        color = colors.line,
                    )
                }
                val isOpen = item.id == expandedId
                val openReqs = openRequestsMap[item.id]
                key(item.id) {
                    val answersBySession by item.host.answers.state.collectAsState()
                    val answers = item.session?.let { answersBySession[it.id] } ?: SessionAnswers()
                    val waiting = remember(openReqs) {
                        openReqs?.entries?.let { entries -> waitingRequests(entries.map { ThreadEntry.fromJson(it) }) }
                            .orEmpty()
                    }
                    val parsedRequest = answers.showing(waiting).firstOrNull()
                    val waitingSuggestion = openReqs?.suggestions?.firstOrNull {
                        it.answer is WorkflowSuggestion.Answer.Waiting && it.id !in answers.hidden
                    }

                    NeedsYouItemRow(
                        item = item,
                        expanded = isOpen,
                        request = parsedRequest,
                        failure = parsedRequest?.let { answers.failure(it) },
                        suggestion = waitingSuggestion,
                        multiHost = multiHost,
                        onClickHeader = {
                            if (isOpen) onOpenItem(item) else onSelectItem(item.id)
                        },
                        onAnswer = { request, decision, payload -> onAnswer(item, request, decision, payload) },
                        onOpen = { onOpenItem(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun NeedsYouItemRow(
    item: HomeNeedItem,
    expanded: Boolean,
    request: ThreadRequest?,
    failure: String?,
    suggestion: WorkflowSuggestion?,
    multiHost: Boolean,
    onClickHeader: () -> Unit,
    onAnswer: (ThreadRequest, String, Map<String, Any?>) -> Unit,
    onOpen: () -> Unit,
) {
    val colors = Palette.colors
    val summaryText = remember(item, request, suggestion) {
        when {
            item.task != null -> {
                val activeStep = item.task.steps.firstOrNull { it.state == StepState.NEEDS_YOU }?.name
                if (activeStep != null) KettuStrings.tf("%@ is waiting for your review", activeStep)
                else KettuStrings.t("Waiting for your review")
            }
            suggestion != null -> KettuStrings.tf("Suggests a workflow: %@", suggestion.title ?: suggestion.task)
            request is ThreadRequest.Permission -> request.tool.title.ifBlank { KettuStrings.t("Permission requested") }
            request is ThreadRequest.Questions -> request.questions.firstOrNull()?.question ?: KettuStrings.t("Question waiting")
            request is ThreadRequest.PlanApproval -> KettuStrings.t("Plan waiting for approval")
            request is ThreadRequest.SettingsChange -> KettuStrings.t("Wants to change Kettu's settings")
            request is ThreadRequest.BotChange -> KettuStrings.t("Bot change awaiting confirmation")
            request is ThreadRequest.RoutineChange -> routineChangeTargetSummary(
                request.entry.action,
                request.entry.routine.name,
            )
            request is ThreadRequest.GenUi -> request.entry.title.ifBlank { KettuStrings.t("Interactive UI waiting") }
            request != null -> KettuStrings.t("Waiting for your answer")
            item.hostState.linkVisual == HostLinkVisual.Online -> KettuStrings.t("Reading the request…")
            else -> KettuStrings.t("Waiting for you")
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 卡片头部
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClickHeader)
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.padding(top = 2.dp)) {
                if (item.task != null) {
                    WorkflowSegmentedRing(steps = item.task.toSegmentStates(), size = 28.dp, strokeWidth = 3.dp)
                } else {
                    SessionAgentBubble(agentId = item.session?.agentId.orEmpty())
                }
                AttentionDot(
                    size = 7.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 3.dp, y = (-3).dp),
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = item.title,
                        style = KettuType.rowTitle,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    item.session?.bot?.let { botRef ->
                        BotWorkAttributionChip(
                            ref = botRef,
                            sourceBadgeLabel = resolveBotSessionSourceLabel(botRef, item.hostState.botRequests),
                        )
                    }
                    if (item.node.pinnedAt != null) {
                        KettuIconView(icon = KettuIcon.Pin, size = 12.dp, tint = colors.faint)
                    }
                    Text(
                        text = formatShortAgo(item.askedAt),
                        style = KettuType.facts,
                        color = colors.ink3,
                    )
                }

                if (expanded) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val projectText = when {
                            item.parentTitle != null -> item.parentTitle
                            item.session?.scratch == true -> KettuStrings.t("No project")
                            else -> item.hostState.projectDisplayName(item.node.projectPath)
                        }
                        if (item.parentTitle != null) {
                            KettuIconView(
                                icon = KettuIcon.Subsession,
                                size = 12.dp,
                                tint = colors.ink3,
                            )
                        } else if (item.session?.scratch == true) {
                            KettuIconView(
                                icon = KettuIcon.Chat,
                                size = 12.dp,
                                tint = colors.ink3,
                            )
                        } else {
                            ProjectIconMark(
                                icon = item.hostState.projectIcon(item.node.projectPath),
                                size = 12.dp,
                                defaultTint = colors.ink3,
                                iconDefaultTint = colors.ink3,
                            )
                        }
                        Text(
                            text = projectText,
                            style = KettuType.facts,
                            color = colors.ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (multiHost) {
                            Text("·", style = KettuType.facts, color = colors.ink3)
                            Text(
                                text = item.hostState.name,
                                style = KettuType.facts,
                                color = colors.ink3,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        KettuIconView(
                            icon = if (item.task != null) KettuIcon.Review else KettuIcon.Clock,
                            size = 13.dp,
                            tint = colors.attDot,
                        )
                        Text(
                            text = summaryText,
                            style = KettuType.facts.copy(fontSize = 14.sp),
                            color = colors.ink2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        KettuIconView(icon = KettuIcon.ChevronDown, size = 13.dp, tint = colors.faint)
                    }
                }
            }
        }

        // 展开后的请求详情与就地操作按钮
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            val online = item.hostState.linkVisual == HostLinkVisual.Online
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Offline, the request is a saved copy that can't be answered.
                if (request != null && item.session != null && online && suggestion == null) {
                    InlinePendingRequestCard(
                        request = request,
                        failure = failure,
                        onAnswer = { decision, payload -> onAnswer(request, decision, payload) },
                        onOpenSession = onOpen,
                        hostState = item.hostState,
                    )
                } else {
                    // 请求主体预览块
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.subtle)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = summaryText,
                            style = KettuType.buttonSmall,
                            color = colors.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val detailLine = when (request) {
                            is ThreadRequest.Permission -> request.tool.description ?: request.tool.rawInput
                            is ThreadRequest.PlanApproval -> request.plan.markdown.lineSequence().firstOrNull { it.isNotBlank() }
                            is ThreadRequest.Questions -> request.questions.firstOrNull()?.options?.joinToString(" · ") { it.label }
                            is ThreadRequest.RoutineChange -> if (request.entry.action == RoutineChangeEntry.Action.RUN) {
                                null
                            } else {
                                request.entry.routine.schedule.describe(
                                    if (KettuStrings.isChinese()) Locale.SIMPLIFIED_CHINESE else Locale.ENGLISH,
                                )
                            }
                            else -> null
                        }
                        if (!detailLine.isNullOrBlank()) {
                            Text(
                                text = detailLine.trim(),
                                style = KettuType.code,
                                color = colors.ink2,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    KettuButton(
                        text = if (item.task != null) KettuStrings.t("Open task") else KettuStrings.t("Open session"),
                        icon = KettuIcon.External,
                        style = KettuButtonStyle.Primary,
                        compact = true,
                        onClick = onOpen,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

// ============================================================================
// 树形父节点与子节点行（支持两段式侧滑归档/删除与置顶/未读、长按菜单、折叠动画、子 Agent 胶囊）
// ============================================================================

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeTreeNodeBlock(
    node: HomeNode,
    swipeKeyPrefix: String,
    openedSwipeKey: String?,
    onOpenedSwipeKeyChange: (String?) -> Unit,
    showHostTag: Boolean,
    expanded: Boolean,
    showFinishedSubAgents: Boolean,
    onToggleFold: () -> Unit,
    onOpenSession: (HostModel, String) -> Unit,
    onOpenTask: (HostModel, String) -> Unit,
    onOpenSubagents: (HostModel, List<SessionSummary>) -> Unit,
    onLongPressSession: (HostModel, SessionSummary) -> Unit,
    onSwipePin: (HostModel, SessionSummary) -> Unit,
    onSwipeToggleUnread: (HostModel, SessionSummary) -> Unit,
    onSwipeArchive: (HostModel, SessionSummary, Int) -> Unit,
    onSwipeDelete: (HostModel, SessionSummary) -> Unit,
) {
    val colors = Palette.colors
    val hasChildren = node.children.isNotEmpty()
    val offlineAlpha = if (node.hostState.linkVisual == HostLinkVisual.Offline) 0.55f else 1f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(offlineAlpha),
    ) {
        if (node.session != null) {
            val summary = node.session
            val activeChildrenCount = node.children.count { it.session != null && it.session.origin == SessionOrigin.USER }
            // The computer pins and archives only top-level sessions; a sub-session goes with its parent.
            val topLevel = summary.parentId == null
            val leadingActions = listOfNotNull(
                SwipeRowAction(
                    icon = if (summary.isPinned) KettuIcon.Unpin else KettuIcon.Pin,
                    label = if (summary.isPinned) KettuStrings.t("Unpin") else KettuStrings.t("Pin"),
                    backgroundColor = colors.usageOrange,
                    onClick = { onSwipePin(node.host, summary) },
                ).takeIf { topLevel },
                SwipeRowAction(
                    icon = KettuIcon.Mail,
                    label = if (summary.isUnread) KettuStrings.t("Mark as read") else KettuStrings.t("Mark as unread"),
                    backgroundColor = colors.control,
                    onClick = { onSwipeToggleUnread(node.host, summary) },
                ),
            )
            val trailingActions = listOfNotNull(
                SwipeRowAction(
                    icon = KettuIcon.Archive,
                    label = KettuStrings.t("Archive"),
                    backgroundColor = colors.violet,
                    onClick = { onSwipeArchive(node.host, summary, activeChildrenCount) },
                ).takeIf { topLevel },
                SwipeRowAction(
                    icon = KettuIcon.Trash,
                    label = KettuStrings.t("Delete"),
                    backgroundColor = colors.dangerStrong,
                    onClick = { onSwipeDelete(node.host, summary) },
                ),
            )

            SwipeRevealRow(
                itemKey = swipeKeyPrefix,
                openedKey = openedSwipeKey,
                onOpenedKeyChange = onOpenedSwipeKeyChange,
                leadingActions = leadingActions,
                trailingActions = trailingActions,
                contentBackground = colors.app,
            ) { isRevealed, close ->
                SessionParentRow(
                    node = node,
                    summary = summary,
                    showHostTag = showHostTag,
                    hasChildren = hasChildren,
                    expanded = expanded,
                    showFinishedSubAgents = showFinishedSubAgents,
                    onToggleFold = {
                        if (openedSwipeKey != null) {
                            onOpenedSwipeKeyChange(null)
                        } else {
                            onToggleFold()
                        }
                    },
                    onOpen = {
                        if (isRevealed || openedSwipeKey != null) {
                            close()
                            onOpenedSwipeKeyChange(null)
                        } else {
                            onOpenSession(node.host, summary.id)
                        }
                    },
                    onLongPress = {
                        onOpenedSwipeKeyChange(null)
                        onLongPressSession(node.host, summary)
                    },
                    onOpenSubagents = {
                        onOpenedSwipeKeyChange(null)
                        onOpenSubagents(node.host, node.subagents)
                    },
                )
            }
        } else if (node.task != null) {
            TaskParentRow(
                node = node,
                task = node.task,
                showHostTag = showHostTag,
                hasChildren = hasChildren,
                expanded = expanded,
                onToggleFold = onToggleFold,
                onOpen = { onOpenTask(node.host, node.task.id) },
            )
        }

        // 子会话 / 步骤树形缩进列表
        if (hasChildren) {
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    // 左侧连接父行图标的竖向树线
                    Canvas(
                        modifier = Modifier
                            .matchParentSize()
                            .padding(start = 30.dp),
                    ) {
                        drawLine(
                            color = colors.line,
                            start = Offset(0f, 0f),
                            end = Offset(0f, size.height - 10.dp.toPx()),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        node.children.forEach { child ->
                            val childSession = child.session
                            if (childSession != null && child.step == null) {
                                val childKey = "${swipeKeyPrefix}_child_${childSession.id}"
                                val childTopLevel = childSession.parentId == null
                                SwipeRevealRow(
                                    itemKey = childKey,
                                    openedKey = openedSwipeKey,
                                    onOpenedKeyChange = onOpenedSwipeKeyChange,
                                    leadingActions = listOfNotNull(
                                        SwipeRowAction(
                                            icon = if (childSession.isPinned) KettuIcon.Unpin else KettuIcon.Pin,
                                            label = if (childSession.isPinned) KettuStrings.t("Unpin") else KettuStrings.t("Pin"),
                                            backgroundColor = colors.usageOrange,
                                            onClick = { onSwipePin(node.host, childSession) },
                                        ).takeIf { childTopLevel },
                                    ),
                                    trailingActions = listOfNotNull(
                                        SwipeRowAction(
                                            icon = KettuIcon.Archive,
                                            label = KettuStrings.t("Archive"),
                                            backgroundColor = colors.violet,
                                            onClick = { onSwipeArchive(node.host, childSession, 0) },
                                        ).takeIf { childTopLevel },
                                        SwipeRowAction(
                                            icon = KettuIcon.Trash,
                                            label = KettuStrings.t("Delete"),
                                            backgroundColor = colors.dangerStrong,
                                            onClick = { onSwipeDelete(node.host, childSession) },
                                        ),
                                    ),
                                    contentBackground = colors.app,
                                    idleBackground = Color.Transparent,
                                ) { childRevealed, closeChild ->
                                    HomeTreeChildRow(
                                        host = node.host,
                                        hostState = node.hostState,
                                        child = child,
                                        showFinishedSubAgents = showFinishedSubAgents,
                                        onOpenSession = { sid ->
                                            if (childRevealed || openedSwipeKey != null) {
                                                closeChild()
                                                onOpenedSwipeKeyChange(null)
                                            } else {
                                                onOpenSession(node.host, sid)
                                            }
                                        },
                                        onOpenSubagents = { list ->
                                            onOpenedSwipeKeyChange(null)
                                            onOpenSubagents(node.host, list)
                                        },
                                    )
                                }
                            } else {
                                HomeTreeChildRow(
                                    host = node.host,
                                    hostState = node.hostState,
                                    child = child,
                                    showFinishedSubAgents = showFinishedSubAgents,
                                    onOpenSession = { sid ->
                                        if (openedSwipeKey != null) {
                                            onOpenedSwipeKeyChange(null)
                                        } else {
                                            onOpenSession(node.host, sid)
                                        }
                                    },
                                    onOpenSubagents = { list -> onOpenSubagents(node.host, list) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionParentRow(
    node: HomeNode,
    summary: SessionSummary,
    showHostTag: Boolean,
    hasChildren: Boolean,
    expanded: Boolean,
    showFinishedSubAgents: Boolean,
    onToggleFold: () -> Unit,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    onOpenSubagents: () -> Unit,
) {
    val colors = Palette.colors
    val isRunning = summary.isWorking || node.subagents.any { it.isWorking }
    val runningSubCount = node.subagents.count { it.isWorking }
    val showSubBadge = runningSubCount > 0 || (showFinishedSubAgents && node.subagents.isNotEmpty())

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.app)
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
            .padding(start = 4.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // 左侧折叠箭头槽位
        Box(
            modifier = Modifier
                .width(16.dp)
                .height(30.dp)
                .then(if (hasChildren) Modifier.clickable(onClick = onToggleFold) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (hasChildren) {
                KettuIconView(
                    icon = if (expanded) KettuIcon.ChevronDown else KettuIcon.ChevronRight,
                    size = 11.dp,
                    tint = colors.faint,
                )
            }
        }

        // 28dp 圆形状态/Agent 标志
        Box(modifier = Modifier.padding(top = 1.dp)) {
            SessionLeadingMark(summary = summary, isRunning = isRunning, online = node.hostState.linkVisual == HostLinkVisual.Online)
        }

        Spacer(Modifier.width(11.dp))

        // 两行固定信息区（标题行 + 事实行）
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = summary.displayTitle,
                        style = KettuType.rowTitle.copy(
                            fontWeight = if (summary.isUnread) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (showSubBadge) {
                        SubagentCountPill(
                            count = if (runningSubCount > 0) runningSubCount else node.subagents.size,
                            running = runningSubCount > 0,
                            onClick = onOpenSubagents,
                        )
                    }
                }
                if (summary.isPinned) {
                    KettuIconView(icon = KettuIcon.Pin, size = 12.dp, tint = colors.faint)
                }
                if (isRunning && summary.plan != null && summary.plan!!.total > 0) {
                    PlanProgressRing(
                        completed = summary.plan!!.done,
                        total = summary.plan!!.total,
                        size = 13.dp,
                    )
                }
                Text(
                    text = if (isRunning && summary.turnStartedAt != null) {
                        formatElapsedSince(summary.turnStartedAt!!)
                    } else {
                        formatRelativeClock(summary.updatedAt)
                    },
                    style = KettuType.facts,
                    color = colors.ink3,
                    maxLines = 1,
                )
                if (summary.isUnread) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.control),
                    )
                }
            }

            // Second line: abnormal turn ending, or project + PR/branch + host name.
            LocalLanguageVersion.current
            val endingLine = if (isRunning) null else formatAbnormalTurnLine(summary.lastTurn)
            if (endingLine != null) {
                Text(
                    text = endingLine.first,
                    style = KettuType.facts,
                    color = if (endingLine.second) colors.danger else colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 项目名
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        if (summary.scratch) {
                            KettuIconView(
                                icon = KettuIcon.Chat,
                                size = 12.dp,
                                tint = colors.ink3,
                            )
                        } else {
                            ProjectIconMark(
                                icon = node.hostState.projectIcon(summary.projectPath),
                                size = 12.dp,
                                defaultTint = colors.ink3,
                                iconDefaultTint = colors.ink3,
                            )
                        }
                        Text(
                            text = if (summary.scratch) KettuStrings.t("No project") else node.hostState.projectDisplayName(summary.projectPath),
                            style = KettuType.facts,
                            color = colors.ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // 折叠子行数量、PR 编号或分支名
                    if (hasChildren && !expanded) {
                        Text(
                            text = "↳ ${node.children.size}",
                            style = KettuType.facts,
                            color = colors.ink3,
                        )
                    } else if (summary.pr != null) {
                        val pr = summary.pr!!
                        val prColor = when (pr.state.lowercase()) {
                            "merged" -> colors.ghMerged
                            "closed" -> colors.ghClosed
                            "draft" -> colors.ghDraft
                            else -> colors.ghOpen
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            KettuIconView(icon = KettuIcon.Pr, size = 12.dp, tint = prColor)
                            Text(text = "#${pr.number}", style = KettuType.facts, color = prColor, maxLines = 1)
                        }
                    } else if (!summary.branch.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            KettuIconView(icon = KettuIcon.Branch, size = 12.dp, tint = colors.ink3)
                            Text(
                                text = summary.branch!!,
                                style = KettuType.facts,
                                color = colors.ink3,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    if (showHostTag) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            HostSystemIcon(system = node.hostState.platform, size = 11.dp, tint = colors.ink3)
                            Text(
                                text = node.hostState.name,
                                style = KettuType.facts,
                                color = colors.ink3,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Workflow 需求任务父行（左侧分段环 WorkflowSegmentedRing）。 */
@Composable
private fun TaskParentRow(
    node: HomeNode,
    task: TaskSummary,
    showHostTag: Boolean,
    hasChildren: Boolean,
    expanded: Boolean,
    onToggleFold: () -> Unit,
    onOpen: () -> Unit,
) {
    val colors = Palette.colors
    val runningSteps = task.steps.filter { it.state == StepState.RUNNING || it.state == StepState.NEEDS_YOU }
    val activeStepText = when {
        runningSteps.size > 1 -> "${runningSteps.first().name} +${runningSteps.size - 1}"
        runningSteps.size == 1 -> runningSteps.first().name
        else -> task.workflowName
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 4.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .width(16.dp)
                .height(30.dp)
                .then(if (hasChildren) Modifier.clickable(onClick = onToggleFold) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (hasChildren) {
                KettuIconView(
                    icon = if (expanded) KettuIcon.ChevronDown else KettuIcon.ChevronRight,
                    size = 11.dp,
                    tint = colors.faint,
                )
            }
        }

        WorkflowSegmentedRing(
            steps = task.toSegmentStates(),
            size = 28.dp,
            strokeWidth = 3.dp,
            modifier = Modifier.padding(top = 1.dp),
        )

        Spacer(Modifier.width(11.dp))

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = task.title,
                    style = KettuType.rowTitle.copy(
                        fontWeight = if (task.unread) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (task.pinnedAt != null) {
                    KettuIconView(icon = KettuIcon.Pin, size = 12.dp, tint = colors.faint)
                }
                val stepProgress = task.at?.let { "$it/${task.steps.size}" }
                val meta = listOfNotNull(stepProgress, formatRelativeClock(task.updatedAt)).joinToString(" · ")
                Text(text = meta, style = KettuType.facts, color = colors.ink3, maxLines = 1)
                if (task.unread) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.control),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    ProjectIconMark(
                        icon = node.hostState.projectIcon(task.projectPath),
                        size = 12.dp,
                        defaultTint = colors.ink3,
                        iconDefaultTint = colors.ink3,
                    )
                    Text(
                        text = node.hostState.projectDisplayName(task.projectPath),
                        style = KettuType.facts,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    KettuIconView(icon = KettuIcon.Workflow, size = 12.dp, tint = colors.ink3)
                    Text(
                        text = activeStepText,
                        style = KettuType.facts,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (showHostTag) {
                    Text(
                        text = node.hostState.name,
                        style = KettuType.facts,
                        color = colors.ink3,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 树形子节点紧凑单行（子会话或步骤会话，缩进至父行标题处）。 */
@Composable
private fun HomeTreeChildRow(
    host: HostModel,
    hostState: HostUiState,
    child: HomeChild,
    showFinishedSubAgents: Boolean,
    onOpenSession: (String) -> Unit,
    onOpenSubagents: (List<SessionSummary>) -> Unit,
) {
    val colors = Palette.colors
    val indentStart = if (child.level >= 2) 66.dp else 54.dp
    val title = child.step?.name ?: child.session?.displayTitle ?: KettuStrings.t("Step")
    val runningSubCount = child.subagents.count { it.isWorking }
    val showSubBadge = runningSubCount > 0 || (showFinishedSubAgents && child.subagents.isNotEmpty())

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = child.sessionId != null) {
                child.sessionId?.let(onOpenSession)
            }
            .padding(start = indentStart, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            if (!child.agentId.isNullOrBlank()) {
                AgentMark(agentId = child.agentId!!, size = 18.dp)
            } else {
                KettuIconView(icon = KettuIcon.Subsession, size = 16.dp, tint = colors.ink3)
            }
            if (child.running) {
                TypingDotsCapsule(
                    connected = hostState.linkVisual == HostLinkVisual.Online,
                    compact = true,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 4.dp, y = 3.dp),
                )
            }
        }

        Text(
            text = title,
            style = KettuType.facts.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Normal),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )

        if (showSubBadge) {
            SubagentCountPill(
                count = if (runningSubCount > 0) runningSubCount else child.subagents.size,
                running = runningSubCount > 0,
                onClick = { onOpenSubagents(child.subagents) },
            )
        }

        Spacer(Modifier.weight(1f))

        // 行尾状态：Waiting / Running / Error / Done
        when {
            child.waits -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AttentionDot(size = 6.dp)
                    Text(text = KettuStrings.t("Waiting"), style = KettuType.facts, color = colors.att)
                }
            }
            child.running -> {
                val started = child.session?.turnStartedAt ?: child.step?.startedAt
                Text(
                    text = if (started != null) formatElapsedSince(started) else KettuStrings.t("Running"),
                    style = KettuType.facts,
                    color = colors.ink3,
                )
            }
            child.step?.state == StepState.ERROR || child.session?.status == SessionStatus.FAILED -> {
                KettuIconView(icon = KettuIcon.Alert, size = 14.dp, tint = colors.dangerStrong)
            }
            child.step?.state == StepState.DONE || child.session?.lastTurn?.reason == LastTurn.Reason.END_TURN -> {
                KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.ok)
            }
        }
    }
}

/** 28dp 会话行左侧标志：运行中角标贴三点胶囊，异常结束显示对应语义图标。 */
@Composable
private fun SessionLeadingMark(
    summary: SessionSummary,
    isRunning: Boolean,
    online: Boolean,
) {
    val colors = Palette.colors
    Box {
        when {
            isRunning -> SessionAgentBubble(agentId = summary.agentId)
            summary.lastTurn?.reason == LastTurn.Reason.LIMIT -> {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.dangerTint),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.size(16.dp)) {
                        drawCircle(color = colors.limitBad, style = Stroke(width = 2.5.dp.toPx()))
                    }
                }
            }
            summary.lastTurn?.reason == LastTurn.Reason.FAILED || summary.status == SessionStatus.FAILED -> {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.dangerTint),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Alert, size = 15.dp, tint = colors.dangerStrong)
                }
            }
            summary.lastTurn?.reason == LastTurn.Reason.CANCELLED -> {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.subtle),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Stop, size = 13.dp, tint = colors.ink3)
                }
            }
            else -> SessionAgentBubble(agentId = summary.agentId)
        }

        if (isRunning) {
            TypingDotsCapsule(
                connected = online,
                compact = true,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 4.dp, y = 3.dp),
            )
        }
    }
}

@Composable
internal fun SessionAgentBubble(agentId: String) {
    val colors = Palette.colors
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(colors.subtle),
        contentAlignment = Alignment.Center,
    ) {
        AgentMark(agentId = agentId, size = 17.dp)
    }
}

/** 子 Agent 数量胶囊（点击弹出子 Agent 列表 Sheet）。 */
@Composable
private fun SubagentCountPill(
    count: Int,
    running: Boolean,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (running) colors.attTint else colors.subtle)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (running) {
            CircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                strokeWidth = 1.5.dp,
                color = colors.fox,
            )
        } else {
            KettuIconView(icon = KettuIcon.Bot, size = 11.dp, tint = colors.ink3)
        }
        Text(
            text = count.toString(),
            style = KettuType.tag,
            color = if (running) colors.att else colors.ink2,
        )
    }
}

/** 分组、筛选、已归档与“显示已结束子 Agent”菜单。 */
@Composable
private fun HomeViewMenuButton(
    groupMode: HomeGroupMode,
    projectFilter: String?,
    projects: List<HomeProjectFilterItem>,
    hosts: List<Pair<HostModel, HostUiState>>,
    showFinishedSubAgents: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelectGroup: (HomeGroupMode) -> Unit,
    onSelectProject: (String?) -> Unit,
    onToggleFinishedSubAgents: (Boolean) -> Unit,
    onOpenArchived: (String) -> Unit,
) {
    val colors = Palette.colors
    val active = groupMode == HomeGroupMode.Project || projectFilter != null || showFinishedSubAgents

    Box {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { onExpandedChange(true) }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            KettuIconView(
                icon = KettuIcon.Filter,
                size = 16.dp,
                tint = if (active) colors.control else colors.ink3,
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            containerColor = colors.raised,
        ) {
            DropdownMenuItem(
                text = { MenuChoiceRow(KettuIcon.List, KettuStrings.t("Group by status"), groupMode == HomeGroupMode.Status) },
                onClick = {
                    onSelectGroup(HomeGroupMode.Status)
                    onExpandedChange(false)
                },
            )
            DropdownMenuItem(
                text = { MenuChoiceRow(KettuIcon.Folder, KettuStrings.t("Group by project"), groupMode == HomeGroupMode.Project) },
                onClick = {
                    onSelectGroup(HomeGroupMode.Project)
                    onExpandedChange(false)
                },
            )
            if (projects.size > 1 || projectFilter != null) {
                HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                DropdownMenuItem(
                    text = { MenuChoiceRow(KettuIcon.Layers, KettuStrings.t("All projects"), projectFilter == null) },
                    onClick = {
                        onSelectProject(null)
                        onExpandedChange(false)
                    },
                )
                projects.take(6).forEach { projectItem ->
                    DropdownMenuItem(
                        text = {
                            ProjectMenuChoiceRow(
                                icon = projectItem.icon,
                                label = projectItem.name,
                                selected = projectFilter == projectItem.path,
                            )
                        },
                        onClick = {
                            onSelectProject(projectItem.path)
                            onExpandedChange(false)
                        },
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.line)
            DropdownMenuItem(
                text = {
                    MenuChoiceRow(
                        KettuIcon.Bot,
                        KettuStrings.t("Show finished sub-agents"),
                        showFinishedSubAgents,
                    )
                },
                onClick = {
                    onToggleFinishedSubAgents(!showFinishedSubAgents)
                    onExpandedChange(false)
                },
            )
            if (hosts.isNotEmpty()) {
                HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                hosts.forEach { (host, st) ->
                    val label = if (hosts.size == 1) {
                        KettuStrings.t("Archived sessions")
                    } else {
                        "${KettuStrings.t("Archived sessions")} · ${st.name}"
                    }
                    DropdownMenuItem(
                        text = { MenuChoiceRow(KettuIcon.Archive, label, false) },
                        onClick = {
                            onExpandedChange(false)
                            onOpenArchived(host.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuChoiceRow(icon: KettuIcon, label: String, selected: Boolean) {
    val colors = Palette.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.width(210.dp),
    ) {
        KettuIconView(icon = icon, size = 15.dp, tint = colors.ink2)
        Text(
            text = label,
            style = KettuType.buttonSmall,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            KettuIconView(icon = KettuIcon.Check, size = 15.dp, tint = colors.control)
        }
    }
}

@Composable
private fun ProjectMenuChoiceRow(icon: ProjectIcon?, label: String, selected: Boolean) {
    val colors = Palette.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.width(210.dp),
    ) {
        ProjectIconMark(
            icon = icon,
            size = 15.dp,
            defaultTint = colors.folder,
            iconDefaultTint = colors.iconInk,
        )
        Text(
            text = label,
            style = KettuType.buttonSmall,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            KettuIconView(icon = KettuIcon.Check, size = 15.dp, tint = colors.control)
        }
    }
}

@Composable
private fun SessionMenuRow(
    icon: KettuIcon,
    label: String,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    val tint = if (destructive) colors.dangerStrong else colors.ink
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KettuIconView(icon = icon, size = 18.dp, tint = if (destructive) colors.dangerStrong else colors.ink2)
        Text(text = label, style = KettuType.body, color = tint)
    }
}

/** 电脑正在为安装更新而重启时的温和横幅提示，可点击进入更新页查看实时状态。 */
@Composable
private fun RestartingHostBanner(
    hostState: HostUiState,
    onOpenUpdates: () -> Unit,
) {
    val colors = Palette.colors
    KettuCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clickable(onClick = onOpenUpdates),
        backgroundColor = colors.primaryBg,
        borderColor = colors.control.copy(alpha = 0.22f),
        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            ConnectionStatusDot(state = HostLinkVisual.Reconnecting, size = 8.dp)
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = KettuStrings.tf("%@ is restarting to install an update.", hostState.name),
                        style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.primaryInk,
                    )
                    Text(
                        text = KettuStrings.t("This device will reconnect automatically once it finishes."),
                        style = KettuType.facts,
                        color = colors.ink2,
                    )
                }
            }
            KettuIconView(icon = KettuIcon.ChevronRight, size = 16.dp, tint = colors.primaryInk)
        }
    }
}

/** Banner displaying an offline or failed computer's specific reason along with a Retry button. */
@Composable
private fun OfflineHostBanner(
    hostState: HostUiState,
    showHostPrefix: Boolean = false,
    onRetry: (() -> Unit)? = null,
) {
    val colors = Palette.colors
    val notice = hostState.displayNotice()
    val detailText = when {
        !notice.isNullOrBlank() -> if (showHostPrefix) "${hostState.name} · $notice" else notice
        hostState.linkVisual == HostLinkVisual.Failed ->
            KettuStrings.tf("Couldn't connect to %@", hostState.name)
        hostState.lastOnlineMs != null ->
            KettuStrings.tf("%@ is offline since %@", hostState.name, formatRelativeClock(hostState.lastOnlineMs.toDouble()))
        else -> KettuStrings.tf("%@ is offline. Showing cached sessions.", hostState.name)
    }

    KettuCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        backgroundColor = colors.subtle,
        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            ConnectionStatusDot(state = hostState.linkVisual, size = 8.dp)
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Text(
                    text = detailText,
                    style = KettuType.facts,
                    color = colors.ink2,
                )
            }
            if (onRetry != null) {
                KettuButton(
                    text = KettuStrings.t("Retry"),
                    icon = KettuIcon.Refresh,
                    style = KettuButtonStyle.Subtle,
                    compact = true,
                    onClick = onRetry,
                )
            }
        }
    }
}

/** 无已配对电脑引导卡片。 */
@Composable
private fun HomeNoComputerCard(onAddComputer: () -> Unit) {
    val colors = Palette.colors
    KettuCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(colors.subtle),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Computer, size = 20.dp, tint = colors.ink2)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = KettuStrings.t("Connect your first computer"),
                    style = KettuType.rowTitle,
                    color = colors.ink,
                )
                Text(
                    text = KettuStrings.t("Pair a Mac, Windows or Linux computer running Kettu."),
                    style = KettuType.facts,
                    color = colors.ink3,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        KettuButton(
            text = KettuStrings.t("Add a computer"),
            icon = KettuIcon.Plus,
            onClick = onAddComputer,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 无会话空状态卡片。 */
@Composable
private fun HomeEmptySessionsCard(
    filteredHost: HostUiState?,
    onNewSession: () -> Unit,
) {
    val colors = Palette.colors
    KettuCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        val notice = filteredHost?.displayNotice()
        Text(
            text = when {
                filteredHost != null && !notice.isNullOrBlank() &&
                    (filteredHost.linkVisual == HostLinkVisual.Offline || filteredHost.linkVisual == HostLinkVisual.Failed) ->
                    notice
                filteredHost != null && filteredHost.linkVisual == HostLinkVisual.Offline ->
                    KettuStrings.tf("%@ is offline. Its sessions show here once it is back.", filteredHost.name)
                filteredHost != null && filteredHost.linkVisual == HostLinkVisual.Failed ->
                    KettuStrings.tf("Couldn't connect to %@", filteredHost.name)
                else ->
                    KettuStrings.t("Start a session to work with your coding agents from anywhere.")
            },
            style = KettuType.body,
            color = colors.ink2,
        )
        Spacer(Modifier.height(14.dp))
        KettuButton(
            text = KettuStrings.t("New session"),
            icon = KettuIcon.NewSession,
            enabled = filteredHost == null || filteredHost.linkVisual == HostLinkVisual.Online,
            onClick = onNewSession,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ============================================================================
// 工具函数（供 Home / Overview 共享）
// ============================================================================

internal fun TaskSummary.toSegmentStates(): List<SegmentStepState> =
    if (steps.isEmpty()) {
        listOf(SegmentStepState.Pending)
    } else {
        steps.map { step ->
            when (step.state) {
                StepState.DONE -> SegmentStepState.Done
                StepState.RUNNING -> SegmentStepState.Running
                StepState.NEEDS_YOU -> SegmentStepState.Waiting
                StepState.ERROR -> SegmentStepState.Failed
                StepState.WAITING, StepState.NOT_REACHED, StepState.UNKNOWN -> SegmentStepState.Pending
            }
        }
    }

private val RESET_SAME_DAY_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val RESET_CROSS_DAY_ZH_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.SIMPLIFIED_CHINESE)
private val RESET_CROSS_DAY_EN_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US)

/**
 * Formats a future plan-limit reset timestamp in [zoneId] and the active app locale.
 * Same-day resets format as `HH:mm`; cross-day resets include the localized date and `HH:mm`.
 * Returns `null` when [resetsAtMs] is invalid or not strictly after [nowMs].
 */
internal fun formatLimitResetTime(
    resetsAtMs: Double,
    nowMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
    isChinese: Boolean = KettuStrings.isChinese(),
): String? {
    if (
        !resetsAtMs.isFinite() ||
        resetsAtMs <= 0.0 ||
        resetsAtMs <= nowMs.toDouble() ||
        resetsAtMs >= Long.MAX_VALUE.toDouble()
    ) {
        return null
    }
    val resetEpochMs = resetsAtMs.toLong()
    if (resetEpochMs <= nowMs) return null
    return runCatching {
        val nowDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val target = Instant.ofEpochMilli(resetEpochMs).atZone(zoneId)
        val formatter = when {
            target.toLocalDate() == nowDate -> RESET_SAME_DAY_FORMATTER
            isChinese -> RESET_CROSS_DAY_ZH_FORMATTER
            else -> RESET_CROSS_DAY_EN_FORMATTER
        }
        target.format(formatter).takeIf { it.isNotBlank() }
    }.getOrNull()
}

internal fun formatAbnormalTurnLine(
    lastTurn: LastTurn?,
    nowMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): Pair<String, Boolean>? {
    if (lastTurn == null) return null
    return when (lastTurn.reason) {
        LastTurn.Reason.LIMIT -> {
            val label = lastTurn.limit?.label?.takeIf { it.isNotBlank() } ?: KettuStrings.t("Plan")
            val reset = lastTurn.limit?.resetsAt
                ?.let { formatLimitResetTime(it, nowMs = nowMs, zoneId = zoneId) }
                ?.takeIf { it.isNotBlank() }
            val text = if (reset != null) {
                KettuStrings.tf("%@ full until %@", label, reset)
            } else {
                KettuStrings.tf("%@ limit reached", label)
            }
            text to true
        }
        LastTurn.Reason.FAILED -> {
            val firstLine = lastTurn.error?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
                ?: KettuStrings.t("The last turn failed")
            firstLine to true
        }
        LastTurn.Reason.CANCELLED -> KettuStrings.t("Cancelled") to false
        else -> null
    }
}

internal fun formatRelativeClock(epochMs: Double): String {
    if (epochMs <= 0.0) return ""
    val now = System.currentTimeMillis()
    val diffSec = ((now - epochMs.toLong()) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> KettuStrings.t("Now")
        diffSec < 3600L -> KettuStrings.tf("%lld min", diffSec / 60L)
        diffSec < 86_400L -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs.toLong()))
        diffSec < 7 * 86_400L -> KettuStrings.tf("%lld d", diffSec / 86_400L)
        else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(epochMs.toLong()))
    }
}

internal fun formatShortAgo(epochMs: Double): String {
    if (epochMs <= 0.0) return ""
    val diffSec = ((System.currentTimeMillis() - epochMs.toLong()) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> KettuStrings.t("Now")
        diffSec < 3600L -> "${diffSec / 60L}m"
        diffSec < 86_400L -> "${diffSec / 3600L}h"
        else -> "${diffSec / 86_400L}d"
    }
}

internal fun formatElapsedSince(startedAtMs: Double): String {
    val diffSec = ((System.currentTimeMillis() - startedAtMs.toLong()) / 1000L).coerceAtLeast(0L)
    val mins = diffSec / 60L
    val secs = diffSec % 60L
    return when {
        mins >= 60L -> "${mins / 60L}h ${mins % 60L}m"
        mins > 0L -> "${mins}m ${secs}s"
        else -> "${secs}s"
    }
}

// ============================================================================
// Pinned Bots contact section on Home (D7: hidden when total Bots == 0)
// ============================================================================

@Composable
private fun HomeBotsSection(
    bots: List<ScopedBotItem>,
    sortMode: BotSortMode,
    openedSwipeKey: String?,
    onOpenedSwipeKeyChange: (String?) -> Unit,
    onSelectSortMode: (BotSortMode) -> Unit,
    onOpenBot: (hostId: String, botId: String) -> Unit,
    onTogglePinBot: (hostId: String, botId: String) -> Unit,
    onLongPressBot: (ScopedBotItem) -> Unit,
    onOpenAllBots: () -> Unit,
) {
    val colors = Palette.colors
    val visibleBots = remember(bots) {
        selectHomeVisibleBots(
            orderedEntries = bots,
            isPinned = { it.isPinned },
            defaultLimit = HOME_DEFAULT_VISIBLE_BOTS,
        )
    }
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
    ) {
        KettuSectionHeader(
            title = KettuStrings.t("Bots"),
            count = bots.size,
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BotSortMenuButton(
                        sortMode = sortMode,
                        onSelectSortMode = onSelectSortMode,
                    )
                    if (bots.size > visibleBots.size) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onOpenAllBots)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = KettuStrings.tf("All (%lld)", bots.size),
                                style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                                color = colors.control,
                            )
                            KettuIconView(icon = KettuIcon.ChevronRight, size = 13.dp, tint = colors.control)
                        }
                    }
                }
            },
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .clip(shape)
                .border(0.5.dp, colors.line, shape),
            shape = shape,
            color = colors.card,
            shadowElevation = 2.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                visibleBots.forEachIndexed { idx, item ->
                    if (idx > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 70.dp),
                            thickness = 0.5.dp,
                            color = colors.lineSubtle,
                        )
                    }
                    val swipeKey = "home_bot_${item.stableKey}"
                    SwipeRevealRow(
                        itemKey = swipeKey,
                        openedKey = openedSwipeKey,
                        onOpenedKeyChange = onOpenedSwipeKeyChange,
                        leadingActions = listOf(
                            SwipeRowAction(
                                icon = if (item.isPinned) KettuIcon.Unpin else KettuIcon.Pin,
                                label = if (item.isPinned) KettuStrings.t("Unpin") else KettuStrings.t("Pin"),
                                backgroundColor = colors.usageOrange,
                                onClick = { onTogglePinBot(item.host.id, item.bot.id) },
                            ),
                        ),
                        contentBackground = colors.card,
                        idleBackground = colors.card,
                    ) { isRevealed, close ->
                        HomeBotContactRow(
                            item = item,
                            onClick = {
                                if (isRevealed || openedSwipeKey != null) {
                                    close()
                                    onOpenedSwipeKeyChange(null)
                                } else {
                                    onOpenBot(item.host.id, item.bot.id)
                                }
                            },
                            onLongClick = { onLongPressBot(item) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeBotContactRow(
    item: ScopedBotItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = Palette.colors
    val bot = item.bot
    val channels = remember(bot, item.channels) {
        resolvedBotChannels(bot, item.channels)
    }
    val latestRequest: BotRequest? = remember(item.hostState.botRequests, bot.id) {
        val active = item.hostState.botRequests.filter { it.botId == bot.id && it.archivedAt == null }
        active.firstOrNull { it.status == BotRequestStatus.WaitingUser }
            ?: active.firstOrNull { it.status.isWorking }
            ?: active.maxByOrNull { it.updatedAt }
    }
    val subtitleText = remember(bot, latestRequest) {
        when {
            bot.paused -> KettuStrings.t("Paused")
            bot.needsYouCount > 0 -> {
                val reqTitle = latestRequest?.takeIf { it.status == BotRequestStatus.WaitingUser }?.title
                if (!reqTitle.isNullOrBlank()) {
                    KettuStrings.tf("Needs approval · %@", reqTitle)
                } else {
                    KettuStrings.tf("%lld waiting for approval", bot.needsYouCount)
                }
            }
            bot.activeCount > 0 -> {
                val reqTitle = latestRequest?.takeIf { it.status.isWorking }?.title
                if (!reqTitle.isNullOrBlank()) {
                    reqTitle
                } else {
                    KettuStrings.tf("%lld running", bot.activeCount)
                }
            }
            !latestRequest?.summary.isNullOrBlank() -> latestRequest!!.summary!!
            !latestRequest?.title.isNullOrBlank() -> latestRequest!!.title
            bot.description.isNotBlank() -> bot.description
            else -> KettuStrings.t("Ready")
        }
    }
    val subtitleColor = when {
        bot.needsYouCount > 0 -> colors.att
        bot.paused -> colors.ink3
        else -> colors.ink2
    }
    val clockMs = item.displayTimestamp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .alpha(if (item.hostState.linkVisual == HostLinkVisual.Offline) 0.6f else 1f)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BotAvatarView(
            avatar = bot.avatar,
            name = bot.name,
            size = 44.dp,
            botId = bot.id,
            host = item.host,
            status = bot.effectiveStatus,
            showStatusDot = true,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = bot.name,
                    style = KettuType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                channels.take(2).forEach { channel ->
                    BotChannelPill(
                        shortLabel = channel.displayShortLabel,
                        connectionState = channel.state,
                        showStateDot = false,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (item.isPinned) {
                    KettuIconView(icon = KettuIcon.Pin, size = 12.dp, tint = colors.usageOrange)
                }
                if (clockMs > 0.0) {
                    Text(
                        text = formatShortAgo(clockMs),
                        style = KettuType.tag,
                        color = colors.ink3,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val externalSource = latestRequest?.source?.kind?.takeIf { it.isExternal }
                if (externalSource != null) {
                    BotSourceTag(kind = externalSource, label = latestRequest.source.badgeLabel)
                }
                Text(
                    text = subtitleText,
                    style = KettuType.facts,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                when {
                    bot.needsYouCount > 0 -> AttentionCountBadge(count = bot.needsYouCount)
                    bot.effectiveStatus == BotStatus.RUNNING -> Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(colors.fox),
                    )
                }
            }
        }
    }
}
