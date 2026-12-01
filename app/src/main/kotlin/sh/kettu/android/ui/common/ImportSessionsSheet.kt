package sh.kettu.android.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionRef
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.kit.client.importSession
import sh.kettu.kit.client.importableSessions
import sh.kettu.kit.model.ImportableSession
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionSummary
import kotlin.math.max

/**
 * 导入项目外部会话底栏（对齐桌面端 `import-sessions.tsx`）：
 * 支持按 Agent 切换、当前项目 / 全部目录范围切换、搜索过滤、分页加载、多选批量导入，以及对外部终端占用会话导入副本。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSessionsSheet(
    app: AppModel,
    host: HostModel,
    project: Project,
    onDismiss: () -> Unit,
    onOpenSession: (SessionRef) -> Unit,
) {
    val colors = Palette.colors
    val isZh = KettuStrings.isChinese()
    val hostUi by host.state.collectAsState()
    val online = hostUi.linkVisual == HostLinkVisual.Online
    val scope = rememberCoroutineScope()

    val eligibleAgents = remember(hostUi.agents) {
        hostUi.agents.filter { it.isListed && it.canStart && it.capabilities?.listSessions == true }
    }
    // 仅按 (host.id, project.path) 记忆用户显式选择的 Agent，避免主机状态推送重置选中项。
    var chosenAgentId by remember(host.id, project.path) { mutableStateOf<String?>(null) }
    val activeAgentId = remember(eligibleAgents, chosenAgentId) {
        chosenAgentId?.takeIf { id -> eligibleAgents.any { it.id == id } }
            ?: eligibleAgents.firstOrNull { it.isDefault == true }?.id
            ?: eligibleAgents.firstOrNull()?.id
    }
    val selectedAgent = remember(eligibleAgents, activeAgentId) {
        eligibleAgents.firstOrNull { it.id == activeAgentId }
    }
    val canListAll = selectedAgent?.capabilities?.listAllSessions == true
    var allFolders by remember(host.id, project.path) { mutableStateOf(false) }
    val effectiveAllFolders = canListAll && allFolders

    var query by remember(host.id, project.path) { mutableStateOf("") }
    var sessions by remember { mutableStateOf<List<ImportableSession>>(emptyList()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var loadedScopeKey by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var loadGeneration by remember { mutableIntStateOf(0) }

    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var importing by remember { mutableStateOf(false) }
    var activeImportId by remember { mutableStateOf<String?>(null) }
    val failedReasons = remember { mutableStateMapOf<String, String>() }

    val currentScopeKey = activeAgentId?.let { "${host.id}|${project.path}|$it|$effectiveAllFolders" }
    val listMatchesScope = currentScopeKey != null && loadedScopeKey == currentScopeKey

    // 切换主机、项目、Agent 或目录范围时立即清空旧列表与选择，杜绝跨范围错提交。
    LaunchedEffect(currentScopeKey) {
        loadGeneration++
        sessions = emptyList()
        nextCursor = null
        loadedScopeKey = null
        loadError = null
        loadingMore = false
        selectedIds = emptySet()
        failedReasons.clear()
    }

    // 拉取首屏（断线重连与手动刷新不清空未完成的重试选择与失败原因，只同步已完成项）。
    LaunchedEffect(currentScopeKey, online, reloadNonce) {
        val agentId = activeAgentId
        val scopeKey = currentScopeKey
        if (!online || agentId == null || scopeKey == null) {
            loading = false
            loadingMore = false
            return@LaunchedEffect
        }
        if (importing) return@LaunchedEffect
        val reqGen = ++loadGeneration
        loading = true
        loadingMore = false
        loadError = null
        try {
            val page = host.client.importableSessions(
                agentId = agentId,
                projectPath = project.path,
                cursor = null,
                allFolders = effectiveAllFolders,
            )
            if (loadGeneration == reqGen) {
                sessions = page.sessions
                nextCursor = page.nextCursor
                loadedScopeKey = scopeKey
                val alreadyImported = page.sessions.filter { it.imported }.mapTo(HashSet()) { it.acpSessionId }
                if (alreadyImported.isNotEmpty()) {
                    selectedIds = selectedIds - alreadyImported
                    alreadyImported.forEach { failedReasons.remove(it) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (loadGeneration == reqGen) {
                loadError = e.message ?: if (isZh) "读取会话列表失败" else "Could not load sessions"
            }
        } finally {
            if (loadGeneration == reqGen) {
                loading = false
            }
        }
    }

    val filteredSessions = remember(sessions, query, listMatchesScope) {
        if (!listMatchesScope) {
            emptyList()
        } else {
            val q = query.trim().lowercase()
            if (q.isEmpty()) {
                sessions
            } else {
                sessions.filter { s ->
                    (s.title?.lowercase()?.contains(q) == true) ||
                        s.acpSessionId.lowercase().contains(q) ||
                        (s.cwd?.lowercase()?.contains(q) == true)
                }
            }
        }
    }

    val selectableVisibleIds = remember(filteredSessions) {
        filteredSessions.filter { !it.imported && it.held != true }.map { it.acpSessionId }
    }
    val allVisibleSelected = selectableVisibleIds.isNotEmpty() && selectableVisibleIds.all { it in selectedIds }

    fun loadMore() {
        val agentId = activeAgentId ?: return
        val scopeKey = currentScopeKey ?: return
        val cursor = nextCursor ?: return
        if (loading || loadingMore || !online || !listMatchesScope) return
        val expectedGen = loadGeneration
        val expectedAll = effectiveAllFolders
        loadingMore = true
        scope.launch {
            try {
                val page = host.client.importableSessions(
                    agentId = agentId,
                    projectPath = project.path,
                    cursor = cursor,
                    allFolders = expectedAll,
                )
                if (loadGeneration == expectedGen && currentScopeKey == scopeKey) {
                    val seen = sessions.mapTo(HashSet()) { it.acpSessionId }
                    val appended = page.sessions.filter { seen.add(it.acpSessionId) }
                    sessions = sessions + appended
                    nextCursor = page.nextCursor
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (loadGeneration == expectedGen) {
                    app.showToast(e.message ?: if (isZh) "加载更多失败" else "Could not load more")
                }
            } finally {
                if (loadGeneration == expectedGen) {
                    loadingMore = false
                }
            }
        }
    }

    // 仅对外部终端占用的未导入会话导入副本（与桌面端 import-sessions.tsx 保持一致）。
    fun forkCopy(item: ImportableSession) {
        val agentId = activeAgentId ?: return
        val scopeKey = currentScopeKey ?: return
        if (importing || loading || !online || !listMatchesScope) return
        importing = true
        activeImportId = item.acpSessionId
        failedReasons.remove(item.acpSessionId)
        scope.launch {
            try {
                val summary = host.client.importSession(
                    agentId = agentId,
                    projectPath = project.path,
                    acpSessionId = item.acpSessionId,
                    fork = true,
                )
                runCatching { host.refreshAll() }
                if (currentScopeKey == scopeKey) {
                    onDismiss()
                    onOpenSession(SessionRef(host.id, summary.id))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val msg = e.message ?: if (isZh) "导入副本失败" else "Could not import copy"
                failedReasons[item.acpSessionId] = msg
                app.showToast(msg)
            } finally {
                activeImportId = null
                importing = false
            }
        }
    }

    fun importSelected() {
        val agentId = activeAgentId ?: return
        val scopeKey = currentScopeKey ?: return
        if (importing || loading || !online || !listMatchesScope) return
        val ordered = sessions.filter { it.acpSessionId in selectedIds && !it.imported && it.held != true }
        if (ordered.isEmpty()) return
        importing = true
        ordered.forEach { failedReasons.remove(it.acpSessionId) }
        scope.launch {
            val importedList = mutableListOf<SessionSummary>()
            var failCount = 0
            try {
                for (item in ordered) {
                    if (currentScopeKey != scopeKey) break
                    activeImportId = item.acpSessionId
                    try {
                        val summary = host.client.importSession(
                            agentId = agentId,
                            projectPath = project.path,
                            acpSessionId = item.acpSessionId,
                            fork = false,
                        )
                        importedList += summary
                        selectedIds = selectedIds - item.acpSessionId
                        failedReasons.remove(item.acpSessionId)
                        sessions = sessions.map { existing ->
                            if (existing.acpSessionId == item.acpSessionId) {
                                existing.copy(imported = true, importedProjectPath = project.path)
                            } else {
                                existing
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        failCount++
                        failedReasons[item.acpSessionId] = e.message ?: if (isZh) "导入失败" else "Import failed"
                    }
                }
                if (importedList.isNotEmpty()) {
                    runCatching { host.refreshAll() }
                }
                if (failCount == 0 && importedList.isNotEmpty()) {
                    if (importedList.size == 1) {
                        onDismiss()
                        onOpenSession(SessionRef(host.id, importedList.first().id))
                    } else {
                        app.showToast(
                            if (isZh) "已导入 ${importedList.size} 个会话" else "Imported ${importedList.size} sessions",
                        )
                        onDismiss()
                    }
                } else if (importedList.isNotEmpty()) {
                    app.showToast(
                        if (isZh) {
                            "已导入 ${importedList.size} 个，失败 $failCount 个"
                        } else {
                            "Imported ${importedList.size}, failed $failCount"
                        },
                    )
                }
            } finally {
                activeImportId = null
                importing = false
            }
        }
    }

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !importing || it != SheetValue.Hidden },
    )

    ModalBottomSheet(
        onDismissRequest = { if (!importing) onDismiss() },
        sheetState = sheetState,
        containerColor = colors.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = KettuStrings.t("Import sessions"),
                        style = KettuType.navTitle,
                        color = colors.ink,
                    )
                    Text(
                        text = project.name,
                        style = KettuType.facts,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(colors.subtle)
                        .clickable(enabled = !importing && !loading && online) { reloadNonce++ },
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(KettuIcon.Refresh, size = 16.dp, tint = colors.ink2)
                }
            }

            if (!online) {
                ImportEmptyNotice(
                    text = KettuStrings.t("This computer is offline."),
                )
            } else if (eligibleAgents.isEmpty()) {
                ImportEmptyNotice(
                    text = if (isZh) {
                        "当前电脑暂无支持导入会话的已安装 Agent。"
                    } else {
                        "No installed agents on this computer support importing sessions."
                    },
                )
            } else {
                // Agent selector pills
                if (eligibleAgents.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        eligibleAgents.forEach { agent ->
                            val active = agent.id == activeAgentId
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (active) colors.primaryBg else colors.subtle)
                                    .border(
                                        width = 0.5.dp,
                                        color = if (active) colors.control else colors.line,
                                        shape = RoundedCornerShape(999.dp),
                                    )
                                    .clickable(enabled = !importing) { chosenAgentId = agent.id }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AgentMark(agent.id, size = 15.dp)
                                Text(
                                    text = agent.name,
                                    style = KettuType.facts.copy(
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (active) colors.primaryInk else colors.ink2,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // Scope switch (This project / All folders) if agent supports it
                if (canListAll) {
                    KettuSegmentedControl(
                        options = listOf(
                            false to KettuStrings.t("This project"),
                            true to (if (isZh) "全部目录" else "All folders"),
                        ),
                        selected = effectiveAllFolders,
                        onSelect = { next -> if (!importing) allFolders = next },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Search bar + select-all link
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.subtle)
                            .border(0.5.dp, colors.line, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        KettuIconView(KettuIcon.Search, size = 15.dp, tint = colors.ink3)
                        Box(modifier = Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text(
                                    text = if (isZh) "搜索会话标题或目录…" else "Search sessions…",
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                enabled = !importing,
                                textStyle = KettuType.facts.copy(color = colors.ink),
                                cursorBrush = SolidColor(colors.control),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (query.isNotEmpty()) {
                            KettuIconView(
                                icon = KettuIcon.Close,
                                size = 14.dp,
                                tint = colors.ink3,
                                modifier = Modifier.clickable(enabled = !importing) { query = "" },
                            )
                        }
                    }
                    if (selectableVisibleIds.isNotEmpty()) {
                        Text(
                            text = if (allVisibleSelected) {
                                if (isZh) "取消全选" else "Clear"
                            } else {
                                if (isZh) "全选" else "Select all"
                            },
                            style = KettuType.buttonSmall,
                            color = colors.control,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !importing && !loading) {
                                    selectedIds = if (allVisibleSelected) {
                                        selectedIds - selectableVisibleIds.toSet()
                                    } else {
                                        selectedIds + selectableVisibleIds
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                        )
                    }
                }

                // List body
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 380.dp),
                ) {
                    when {
                        loading && !listMatchesScope -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(26.dp),
                                    strokeWidth = 2.4.dp,
                                    color = colors.control,
                                )
                            }
                        }
                        loadError != null && sessions.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = loadError!!,
                                    style = KettuType.facts,
                                    color = colors.dangerStrong,
                                )
                                KettuButton(
                                    text = if (isZh) "重试" else "Retry",
                                    icon = KettuIcon.Refresh,
                                    style = KettuButtonStyle.Subtle,
                                    compact = true,
                                    onClick = { reloadNonce++ },
                                )
                            }
                        }
                        filteredSessions.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = when {
                                        nextCursor != null && query.isNotBlank() -> {
                                            if (isZh) "已加载页暂无匹配，可继续加载更多" else "No matches in loaded pages"
                                        }
                                        nextCursor != null -> {
                                            if (isZh) "当前页暂无可导入会话，可继续加载" else "No sessions on this page"
                                        }
                                        query.isNotBlank() -> {
                                            if (isZh) "没有匹配的会话" else "No matching sessions"
                                        }
                                        else -> {
                                            if (isZh) "该项目下暂无可导入的外部会话" else "No importable sessions found"
                                        }
                                    },
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                                if (nextCursor != null && listMatchesScope) {
                                    KettuButton(
                                        text = if (loadingMore) {
                                            if (isZh) "加载中…" else "Loading…"
                                        } else {
                                            if (isZh) "加载更多" else "Load more"
                                        },
                                        style = KettuButtonStyle.Subtle,
                                        compact = true,
                                        enabled = !loadingMore && !loading && !importing,
                                        onClick = { loadMore() },
                                    )
                                }
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(vertical = 2.dp),
                            ) {
                                items(filteredSessions, key = { it.acpSessionId }) { item ->
                                    val isSelected = item.acpSessionId in selectedIds
                                    val isBusy = activeImportId == item.acpSessionId
                                    val failReason = failedReasons[item.acpSessionId]
                                    ImportSessionRow(
                                        item = item,
                                        projectPath = project.path,
                                        selected = isSelected,
                                        busy = isBusy,
                                        disabled = importing || loading,
                                        errorText = failReason,
                                        isZh = isZh,
                                        onToggle = {
                                            if (!item.imported && item.held != true && !importing && !loading) {
                                                selectedIds = if (isSelected) {
                                                    selectedIds - item.acpSessionId
                                                } else {
                                                    selectedIds + item.acpSessionId
                                                }
                                            }
                                        },
                                        onFork = { forkCopy(item) },
                                    )
                                    HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                                }
                                if (nextCursor != null && listMatchesScope) {
                                    item(key = "load_more") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 10.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            KettuButton(
                                                text = if (loadingMore) {
                                                    if (isZh) "加载中…" else "Loading…"
                                                } else {
                                                    if (isZh) "加载更多" else "Load more"
                                                },
                                                style = KettuButtonStyle.Subtle,
                                                compact = true,
                                                enabled = !loadingMore && !loading && !importing,
                                                onClick = { loadMore() },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Footer action button
                val count = if (listMatchesScope) {
                    sessions.count { it.acpSessionId in selectedIds && !it.imported && it.held != true }
                } else {
                    0
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    KettuButton(
                        text = KettuStrings.t("Cancel"),
                        style = KettuButtonStyle.Subtle,
                        enabled = !importing,
                        modifier = Modifier.weight(0.38f),
                        onClick = onDismiss,
                    )
                    KettuButton(
                        text = when {
                            importing -> if (isZh) "导入中…" else "Importing…"
                            count > 0 -> if (isZh) "导入 $count 个会话" else "Import $count"
                            else -> KettuStrings.t("Import sessions")
                        },
                        icon = if (importing) null else KettuIcon.Download,
                        enabled = count > 0 && !importing && !loading && online && listMatchesScope,
                        modifier = Modifier.weight(0.62f),
                        onClick = { importSelected() },
                    )
                }
            }
            if (!online || eligibleAgents.isEmpty()) {
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ImportEmptyNotice(text: String) {
    val colors = Palette.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = KettuType.facts,
            color = colors.ink3,
        )
    }
}

@Composable
private fun ImportSessionRow(
    item: ImportableSession,
    projectPath: String,
    selected: Boolean,
    busy: Boolean,
    disabled: Boolean,
    errorText: String?,
    isZh: Boolean,
    onToggle: () -> Unit,
    onFork: () -> Unit,
) {
    val colors = Palette.colors
    val heldUnimported = !item.imported && item.held == true
    val selectable = !item.imported && !heldUnimported
    val title = item.title?.trim()?.takeIf { it.isNotEmpty() }
        ?: item.acpSessionId.take(12)
    val timeLabel = remember(item.updatedAt, isZh) {
        item.updatedTime?.let { formatImportRelativeTime(it, isZh) }
    }
    val showCwd = !item.cwd.isNullOrBlank() && item.cwd != projectPath
    val importedOtherProject = item.imported &&
        !item.importedProjectPath.isNullOrBlank() &&
        item.importedProjectPath != projectPath

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = selectable && !disabled, onClick = onToggle)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Checkbox or status indicator
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(
                    when {
                        item.imported -> colors.subtle
                        selected -> colors.control
                        else -> colors.card
                    },
                )
                .border(
                    width = 1.dp,
                    color = when {
                        item.imported -> colors.line
                        selected -> colors.control
                        heldUnimported -> colors.limitWarn
                        else -> colors.line
                    },
                    shape = RoundedCornerShape(6.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                busy -> CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.8.dp,
                    color = if (selected) Color.White else colors.control,
                )
                item.imported -> KettuIconView(KettuIcon.Check, size = 12.dp, tint = colors.ink3)
                selected -> KettuIconView(KettuIcon.Check, size = 12.dp, tint = Color.White)
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = KettuType.facts.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = if (item.imported) colors.ink2 else colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!timeLabel.isNullOrBlank()) {
                    Text(
                        text = timeLabel,
                        style = KettuType.tag,
                        color = colors.ink3,
                    )
                }
                if (importedOtherProject) {
                    val otherName = item.importedProjectPath!!.trimEnd('/', '\\').substringAfterLast('/')
                    Text(
                        text = if (isZh) "已导入到 $otherName" else "Imported in $otherName",
                        style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (item.imported) {
                    Text(
                        text = if (isZh) "已导入" else "Imported",
                        style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                        color = colors.ink3,
                    )
                } else if (heldUnimported) {
                    Text(
                        text = if (isZh) "外部占用中" else "Open elsewhere",
                        style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                        color = colors.planWarnText,
                    )
                }
            }
            if (showCwd) {
                Text(
                    text = item.cwd!!,
                    style = KettuType.code.copy(fontSize = 11.sp),
                    color = colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!errorText.isNullOrBlank()) {
                Text(
                    text = errorText,
                    style = KettuType.tag,
                    color = colors.dangerStrong,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (heldUnimported) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.subtle)
                    .border(0.5.dp, colors.line, RoundedCornerShape(8.dp))
                    .clickable(enabled = !disabled, onClick = onFork)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) {
                Text(
                    text = if (isZh) "导入副本" else "Import copy",
                    style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink2,
                )
            }
        }
    }
}

private fun formatImportRelativeTime(epochMs: Double, isZh: Boolean): String {
    val diffSec = max(0L, ((System.currentTimeMillis() - epochMs.toLong()) / 1000L))
    return when {
        diffSec < 60L -> if (isZh) "刚刚" else "Just now"
        diffSec < 3600L -> {
            val m = diffSec / 60L
            if (isZh) "${m}分钟前" else "${m}m ago"
        }
        diffSec < 86_400L -> {
            val h = diffSec / 3600L
            if (isZh) "${h}小时前" else "${h}h ago"
        }
        else -> {
            val d = diffSec / 86_400L
            if (isZh) "${d}天前" else "${d}d ago"
        }
    }
}
