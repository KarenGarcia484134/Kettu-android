package sh.kettu.kit.model

import kotlin.math.max

/** Top-level tabs reachable from external entry points (notifications, live updates, widgets, deep links). */
enum class ExternalNavTab {
    SESSIONS,
    ARTIFACTS,
    ROUTINES,
    USAGE,
}

/** Pure UI-independent route nodes for contextual back-stack planning. */
sealed class ExternalNavRoute {
    data class Project(val hostId: String, val path: String) : ExternalNavRoute()
    data class NoProject(val hostId: String) : ExternalNavRoute()
    data class Session(val hostId: String, val sessionId: String) : ExternalNavRoute()
    data class Task(val hostId: String, val taskId: String) : ExternalNavRoute()
    data class Bot(val hostId: String, val botId: String) : ExternalNavRoute()
    data class Routine(val hostId: String, val routineId: String) : ExternalNavRoute()
    data class RoutineRun(val hostId: String, val sessionId: String) : ExternalNavRoute()
    /** Any non-container screen (search, overview, settings, etc.). */
    data object Other : ExternalNavRoute()
}

/** Known ownership metadata for a session opened from an external entry point. */
data class ExternalSessionContext(
    val hostId: String,
    val sessionId: String,
    val origin: SessionOrigin,
    val projectPath: String = "",
    val scratch: Boolean = false,
    val parentId: String? = null,
    val taskId: String? = null,
    val botId: String? = null,
    /** Owning host id for cross-host dispatched Bot work; defaults to [hostId]. */
    val botHomeHostId: String? = null,
    val routineId: String? = null,
    /** True when the project exists and is not archived on its host. */
    val projectKnown: Boolean = false,
    /** True when the owning Bot still exists on its home host. */
    val botKnown: Boolean = false,
)

/** Planned navigation action for an external entry point. */
sealed class ExternalNavigationAction {
    /** User is already viewing the target; keep the current stack untouched. */
    data object KeepCurrent : ExternalNavigationAction()

    /** Switch to [tab] and install [stack]; [needsBackfill] requests silent parent backfill once details load. */
    data class Replace(
        val tab: ExternalNavTab,
        val stack: List<ExternalNavRoute>,
        val needsBackfill: Boolean,
    ) : ExternalNavigationAction()
}

/**
 * Pure planner that synthesizes contextual back stacks for notifications, live updates, widgets,
 * and deep links while preserving existing stacks on warm launches.
 */
object ExternalNavigationPlanner {
    private data class DesiredTarget(
        val tab: ExternalNavTab,
        val parents: List<ExternalNavRoute>,
        val leaf: ExternalNavRoute,
        val needsBackfill: Boolean,
    )

    /**
     * 规划从外部入口（通知、实时活动、小组件、深链）打开会话时的目标 Tab 与返回栈。
     *
     * 当 [projectStyle] 为 [HomeProjectStyle.TREE] 时，普通项目与无项目会话直接落回 Home，
     * 不再强行插入 `Project` / `NoProject` 中间层（由首页展开树承接上下文）。
     */
    fun planSession(
        currentTab: ExternalNavTab,
        currentStacks: Map<ExternalNavTab, List<ExternalNavRoute>>,
        hostId: String,
        sessionId: String,
        context: ExternalSessionContext?,
        hintRoutine: Boolean = false,
        projectStyle: HomeProjectStyle = HomeProjectStyle.DRILLDOWN,
    ): ExternalNavigationAction {
        val target = desiredSessionTarget(hostId, sessionId, context, hintRoutine, projectStyle)
        val currentStack = currentStacks[currentTab].orEmpty()

        // Rule 1: Already viewing the target page — keep the existing back stack intact.
        if (isViewingSameSession(currentStack.lastOrNull(), hostId, sessionId, context)) {
            return ExternalNavigationAction.KeepCurrent
        }

        // Rule 2: Already on target tab with a matching parent — preserve parent context.
        if (currentTab == target.tab) {
            val parentId = context?.parentId
            if (parentId != null &&
                currentStack.lastOrNull() == ExternalNavRoute.Session(hostId, parentId) &&
                target.leaf is ExternalNavRoute.Session
            ) {
                return ExternalNavigationAction.Replace(
                    tab = target.tab,
                    stack = currentStack + target.leaf,
                    needsBackfill = target.needsBackfill,
                )
            }

            val directParent = target.parents.lastOrNull()
            val parentIndex = if (directParent != null) currentStack.lastIndexOf(directParent) else -1
            if (parentIndex >= 0) {
                val preserved = currentStack.subList(0, parentIndex + 1)
                return ExternalNavigationAction.Replace(
                    tab = target.tab,
                    stack = preserved + target.leaf,
                    needsBackfill = target.needsBackfill,
                )
            }
        }

        // Rule 3: Cold launch or cross-context jump — synthesize complete ownership stack.
        return ExternalNavigationAction.Replace(
            tab = target.tab,
            stack = target.parents + target.leaf,
            needsBackfill = target.needsBackfill,
        )
    }

    /**
     * 规划从外部入口打开工作流任务时的目标 Tab 与返回栈。
     * 展开树模式下直接 `[Task]` 落回 Home，两层列表模式下保留 `[Project, Task]`。
     */
    fun planTask(
        currentTab: ExternalNavTab,
        currentStacks: Map<ExternalNavTab, List<ExternalNavRoute>>,
        hostId: String,
        taskId: String,
        projectPath: String?,
        projectKnown: Boolean,
        projectStyle: HomeProjectStyle = HomeProjectStyle.DRILLDOWN,
    ): ExternalNavigationAction {
        val leaf = ExternalNavRoute.Task(hostId, taskId)
        val currentStack = currentStacks[currentTab].orEmpty()
        if (currentStack.lastOrNull() == leaf) {
            return ExternalNavigationAction.KeepCurrent
        }

        val parent = if (projectStyle == HomeProjectStyle.DRILLDOWN && !projectPath.isNullOrEmpty() && projectKnown) {
            ExternalNavRoute.Project(hostId, projectPath)
        } else {
            null
        }

        if (currentTab == ExternalNavTab.SESSIONS && parent != null) {
            val parentIndex = currentStack.lastIndexOf(parent)
            if (parentIndex >= 0) {
                val preserved = currentStack.subList(0, parentIndex + 1)
                return ExternalNavigationAction.Replace(
                    tab = ExternalNavTab.SESSIONS,
                    stack = preserved + leaf,
                    needsBackfill = false,
                )
            }
        }

        val stack = if (parent != null) listOf(parent, leaf) else listOf(leaf)
        return ExternalNavigationAction.Replace(
            tab = ExternalNavTab.SESSIONS,
            stack = stack,
            needsBackfill = false,
        )
    }

    /**
     * 冷启动会话元数据到达后静默补全父级路由。
     * 展开树模式下不会为普通项目或无项目会话回填 `Project` / `NoProject` 中间层。
     */
    fun backfillSession(
        tab: ExternalNavTab,
        currentStack: List<ExternalNavRoute>,
        context: ExternalSessionContext,
        projectStyle: HomeProjectStyle = HomeProjectStyle.DRILLDOWN,
    ): List<ExternalNavRoute>? {
        if (currentStack.size != 1) return null
        val only = currentStack.first()
        val matchesLeaf = when (only) {
            is ExternalNavRoute.Session -> only.hostId == context.hostId && only.sessionId == context.sessionId
            is ExternalNavRoute.RoutineRun -> only.hostId == context.hostId && only.sessionId == context.sessionId
            else -> false
        }
        if (!matchesLeaf) return null

        val target = desiredSessionTarget(
            hostId = context.hostId,
            sessionId = context.sessionId,
            context = context,
            hintRoutine = tab == ExternalNavTab.ROUTINES,
            projectStyle = projectStyle,
        )
        if (target.tab != tab || target.parents.isEmpty()) return null
        return target.parents + only
    }

    /**
     * Returns true when opening a host-scoped Usage / Routines entry requires pushing a dedicated
     * host page because the user's current computer filter points to a different host.
     */
    fun needsHostScopedPush(targetHostId: String?, currentHostFilter: String?): Boolean {
        if (targetHostId.isNullOrEmpty() || currentHostFilter.isNullOrEmpty()) return false
        return currentHostFilter != targetHostId
    }

    /** Non-negative count of waiting permissions outside the currently focused session or project. */
    fun waitingPermissionCountElsewhere(totalCount: Int, excludedCount: Int): Int =
        max(0, totalCount - max(0, excludedCount))

    private fun desiredSessionTarget(
        hostId: String,
        sessionId: String,
        context: ExternalSessionContext?,
        hintRoutine: Boolean,
        projectStyle: HomeProjectStyle,
    ): DesiredTarget {
        if (context == null) {
            return if (hintRoutine) {
                DesiredTarget(
                    tab = ExternalNavTab.ROUTINES,
                    parents = emptyList(),
                    leaf = ExternalNavRoute.RoutineRun(hostId, sessionId),
                    needsBackfill = true,
                )
            } else {
                DesiredTarget(
                    tab = ExternalNavTab.SESSIONS,
                    parents = emptyList(),
                    leaf = ExternalNavRoute.Session(hostId, sessionId),
                    needsBackfill = true,
                )
            }
        }

        return when (context.origin) {
            SessionOrigin.BOT_MAIN -> {
                val botId = context.botId
                if (!botId.isNullOrEmpty() && context.botKnown) {
                    DesiredTarget(
                        tab = ExternalNavTab.SESSIONS,
                        parents = emptyList(),
                        leaf = ExternalNavRoute.Bot(context.botHomeHostId ?: hostId, botId),
                        needsBackfill = false,
                    )
                } else {
                    DesiredTarget(
                        tab = ExternalNavTab.SESSIONS,
                        parents = emptyList(),
                        leaf = ExternalNavRoute.Session(hostId, sessionId),
                        needsBackfill = false,
                    )
                }
            }
            SessionOrigin.BOT_WORK -> {
                val leaf = ExternalNavRoute.Session(hostId, sessionId)
                val botId = context.botId
                if (!botId.isNullOrEmpty() && context.botKnown) {
                    DesiredTarget(
                        tab = ExternalNavTab.SESSIONS,
                        parents = listOf(ExternalNavRoute.Bot(context.botHomeHostId ?: hostId, botId)),
                        leaf = leaf,
                        needsBackfill = false,
                    )
                } else {
                    DesiredTarget(
                        tab = ExternalNavTab.SESSIONS,
                        parents = emptyList(),
                        leaf = leaf,
                        needsBackfill = false,
                    )
                }
            }
            SessionOrigin.ROUTINE -> {
                val leaf = ExternalNavRoute.RoutineRun(hostId, sessionId)
                val routineId = context.routineId
                if (!routineId.isNullOrEmpty()) {
                    DesiredTarget(
                        tab = ExternalNavTab.ROUTINES,
                        parents = listOf(ExternalNavRoute.Routine(hostId, routineId)),
                        leaf = leaf,
                        needsBackfill = false,
                    )
                } else {
                    DesiredTarget(
                        tab = ExternalNavTab.ROUTINES,
                        parents = emptyList(),
                        leaf = leaf,
                        needsBackfill = true,
                    )
                }
            }
            SessionOrigin.TASK -> {
                val leaf = ExternalNavRoute.Session(hostId, sessionId)
                val parents = mutableListOf<ExternalNavRoute>()
                if (projectStyle == HomeProjectStyle.DRILLDOWN &&
                    !context.scratch &&
                    context.projectPath.isNotEmpty() &&
                    context.projectKnown
                ) {
                    parents.add(ExternalNavRoute.Project(hostId, context.projectPath))
                }
                if (!context.taskId.isNullOrEmpty()) {
                    parents.add(ExternalNavRoute.Task(hostId, context.taskId))
                }
                DesiredTarget(
                    tab = ExternalNavTab.SESSIONS,
                    parents = parents,
                    leaf = leaf,
                    needsBackfill = false,
                )
            }
            SessionOrigin.USER, SessionOrigin.SUBAGENT, SessionOrigin.UNKNOWN -> {
                val leaf = ExternalNavRoute.Session(hostId, sessionId)
                if (projectStyle == HomeProjectStyle.TREE) {
                    // 展开树模式下直接返回首页（由首页自动展开所属项目）
                    DesiredTarget(
                        tab = ExternalNavTab.SESSIONS,
                        parents = emptyList(),
                        leaf = leaf,
                        needsBackfill = false,
                    )
                } else if (context.scratch) {
                    DesiredTarget(
                        tab = ExternalNavTab.SESSIONS,
                        parents = listOf(ExternalNavRoute.NoProject(hostId)),
                        leaf = leaf,
                        needsBackfill = false,
                    )
                } else if (context.projectPath.isNotEmpty() && context.projectKnown) {
                    DesiredTarget(
                        tab = ExternalNavTab.SESSIONS,
                        parents = listOf(ExternalNavRoute.Project(hostId, context.projectPath)),
                        leaf = leaf,
                        needsBackfill = false,
                    )
                } else {
                    DesiredTarget(
                        tab = ExternalNavTab.SESSIONS,
                        parents = emptyList(),
                        leaf = leaf,
                        needsBackfill = false,
                    )
                }
            }
        }
    }

    private fun isViewingSameSession(
        top: ExternalNavRoute?,
        hostId: String,
        sessionId: String,
        context: ExternalSessionContext?,
    ): Boolean = when (top) {
        is ExternalNavRoute.Session -> top.hostId == hostId && top.sessionId == sessionId
        is ExternalNavRoute.RoutineRun -> top.hostId == hostId && top.sessionId == sessionId
        is ExternalNavRoute.Bot -> {
            val botId = context?.botId
            context?.origin == SessionOrigin.BOT_MAIN &&
                botId != null &&
                top.hostId == (context.botHomeHostId ?: hostId) &&
                top.botId == botId
        }
        else -> false
    }
}
