package sh.kettu.android.ui.marketplace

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuSectionHeader
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.android.ui.common.LinkConfirmationDialog
import sh.kettu.kit.client.acceptMcpTools
import sh.kettu.kit.client.checkMcp
import sh.kettu.kit.client.connectServer
import sh.kettu.kit.client.disconnectServer
import sh.kettu.kit.client.editMarketServers
import sh.kettu.kit.client.marketConnections
import sh.kettu.kit.client.marketKeys
import sh.kettu.kit.client.marketplace
import sh.kettu.kit.client.mcpCalls
import sh.kettu.kit.client.mcpChecks
import sh.kettu.kit.client.mcpInsight
import sh.kettu.kit.client.mcpInstances
import sh.kettu.kit.client.mcpLogs
import sh.kettu.kit.client.mcpToolChanges
import sh.kettu.kit.client.mcpToolDiff
import sh.kettu.kit.client.stopMcp
import sh.kettu.kit.model.ConnectStart
import sh.kettu.kit.model.MarketAgents
import sh.kettu.kit.model.MarketConnection
import sh.kettu.kit.model.MarketConnectionChange
import sh.kettu.kit.model.MarketServer
import sh.kettu.kit.model.MarketSettings
import sh.kettu.kit.model.McpCallRecord
import sh.kettu.kit.model.McpCheck
import sh.kettu.kit.model.McpCheckChange
import sh.kettu.kit.model.McpProjects
import sh.kettu.kit.model.McpRun
import sh.kettu.kit.model.McpServerInsight
import sh.kettu.kit.model.McpServerLog
import sh.kettu.kit.model.McpTerminalApps
import sh.kettu.kit.model.McpToolChanges
import sh.kettu.kit.model.McpToolDiff
import sh.kettu.kit.model.McpToolsChange
import sh.kettu.kit.model.McpInstanceInfo
import sh.kettu.kit.model.commandLine
import sh.kettu.kit.model.running
import sh.kettu.kit.model.withUrl
import kotlin.math.roundToInt

// ============================================================================
// McpServerDetailScreen：全来源合一的 5-Tab MCP 详情页
// （Overview / Tools 含变更 Diff 审阅 / Activity / Logs / Settings）
// ============================================================================

private enum class McpDetailTab { Overview, Tools, Activity, Logs, Settings }

@Composable
fun McpServerDetailScreen(
    app: AppModel,
    host: HostModel,
    serverId: String,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val _lang = LocalLanguageVersion.current
    val hostUi by host.state.collectAsState()
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val agentNames = remember(hostUi.agents) { hostUi.agents.associate { it.id to it.name } }

    var selectedTab by remember(serverId) { mutableStateOf(McpDetailTab.Overview) }
    var settings by remember(host.id) { mutableStateOf(MarketSettings()) }
    var connection by remember(host.id, serverId) { mutableStateOf<MarketConnection?>(null) }
    var keyNames by remember(host.id) { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var check by remember(host.id, serverId) { mutableStateOf<McpCheck?>(null) }
    var insight by remember(host.id, serverId) { mutableStateOf<McpServerInsight?>(null) }
    var instances by remember(host.id, serverId) { mutableStateOf<List<McpInstanceInfo>>(emptyList()) }
    var toolChanges by remember(host.id, serverId) { mutableStateOf<McpToolChanges?>(null) }
    var toolDiffs by remember(host.id, serverId) { mutableStateOf<List<McpToolDiff>>(emptyList()) }
    val selectedAcceptTools = remember(host.id, serverId) { mutableStateMapOf<String, Boolean>() }

    // Activity & Logs 状态
    var calls by remember(host.id, serverId) { mutableStateOf<List<McpCallRecord>>(emptyList()) }
    var callsFailedOnly by remember { mutableStateOf(false) }
    var callsQuery by remember { mutableStateOf("") }
    var callsDays by remember { mutableStateOf(7) }
    var loadingCalls by remember { mutableStateOf(false) }

    var logs by remember(host.id, serverId) { mutableStateOf<List<McpServerLog>>(emptyList()) }
    var loadingLogs by remember { mutableStateOf(false) }

    var loading by remember(host.id, serverId) { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showKeysSheet by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var confirmUrl by remember { mutableStateOf<String?>(null) }

    val server = remember(settings.mcp, serverId) { settings.mcp.firstOrNull { it.id == serverId } }

    suspend fun reloadDetail() {
        loading = true
        error = null
        runCatching {
            settings = runCatching { host.client.marketplace() }.getOrDefault(settings)
            val conns = runCatching { host.client.marketConnections() }.getOrDefault(emptyMap())
            connection = conns[serverId]
            keyNames = runCatching { host.client.marketKeys() }.getOrDefault(keyNames)
            check = runCatching { host.client.mcpChecks()[serverId] }.getOrNull()
            insight = runCatching { host.client.mcpInsight(serverId).firstOrNull() }.getOrNull()
            instances = runCatching { host.client.mcpInstances(serverId) }.getOrDefault(emptyList())
            val changes = runCatching { host.client.mcpToolChanges().firstOrNull { it.serverId == serverId } }.getOrNull()
            toolChanges = changes
            if (changes != null && changes.count > 0) {
                val diffs = runCatching { host.client.mcpToolDiff(serverId) }.getOrDefault(emptyList())
                toolDiffs = diffs
                diffs.filter { it.kind != McpToolDiff.Kind.REMOVED }.forEach { d ->
                    selectedAcceptTools.putIfAbsent(d.name, true)
                }
            } else {
                toolDiffs = emptyList()
            }
        }.onFailure { error = it.message ?: KettuStrings.t("Could not load MCP server") }
        loading = false
    }

    suspend fun loadCalls() {
        loadingCalls = true
        val since = System.currentTimeMillis() - callsDays.toLong() * 86_400_000L
        runCatching {
            calls = host.client.mcpCalls(
                serverId = serverId,
                failed = callsFailedOnly,
                since = since,
                query = callsQuery.trim().ifBlank { null },
            )
        }.onFailure { error = it.message }
        loadingCalls = false
    }

    suspend fun loadLogs() {
        loadingLogs = true
        runCatching {
            logs = host.client.mcpLogs(serverId)
        }.onFailure { error = it.message }
        loadingLogs = false
    }

    LaunchedEffect(host.id, serverId) { reloadDetail() }

    LaunchedEffect(selectedTab, callsFailedOnly, callsQuery, callsDays) {
        when (selectedTab) {
            McpDetailTab.Activity -> loadCalls()
            McpDetailTab.Logs -> loadLogs()
            else -> Unit
        }
    }

    // 实时监听连接、检查与工具变更事件
    LaunchedEffect(host.id, serverId) {
        host.channel.events.collect { raw ->
            val obj = raw.payload as? JsonObject ?: return@collect
            MarketConnectionChange.fromEvent(obj)?.takeIf { it.serverId == serverId }?.let {
                connection = it.connection
                return@collect
            }
            McpCheckChange.fromEvent(obj)?.takeIf { it.serverId == serverId }?.let {
                check = it.check
                if (it.check is McpCheck.Connected) {
                    insight = runCatching { host.client.mcpInsight(serverId).firstOrNull() }.getOrNull()
                }
                return@collect
            }
            McpToolsChange.fromEvent(obj)?.takeIf { it.serverId == serverId }?.let { change ->
                toolChanges = change.changes
                toolDiffs = if ((change.changes?.count ?: 0) > 0) {
                    runCatching { host.client.mcpToolDiff(serverId) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                return@collect
            }
        }
    }

    fun updateServer(updated: MarketServer, triggerRecheck: Boolean = false) {
        scope.launch {
            busy = true
            error = null
            runCatching {
                settings = host.client.editMarketServers(put = listOf(updated), kept = settings.mcp)
                if (triggerRecheck) {
                    runCatching { host.client.checkMcp(updated.id) }
                }
            }.onFailure { error = it.message }
            busy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.desk)
            .navigationBarsPadding(),
    ) {
        MarketTopBar(
            title = server?.title?.ifBlank { server.name } ?: serverId,
            subtitle = hostUi.name,
            onBack = onBack,
            trailing = {
                MarketIconButton(
                    icon = KettuIcon.Refresh,
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            runCatching { host.client.checkMcp(serverId) }
                            reloadDetail()
                            if (selectedTab == McpDetailTab.Activity) loadCalls()
                            if (selectedTab == McpDetailTab.Logs) loadLogs()
                        }
                    },
                )
            },
        )

        // 5-Tab 分段栏：Overview / Tools / Activity / Logs / Settings
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.app)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val changeCount = toolChanges?.count ?: 0
            listOf(
                Triple(McpDetailTab.Overview, KettuStrings.t("Overview"), null),
                Triple(McpDetailTab.Tools, KettuStrings.t("Tools"), changeCount.takeIf { it > 0 }),
                Triple(McpDetailTab.Activity, KettuStrings.t("Activity"), null),
                Triple(McpDetailTab.Logs, KettuStrings.t("Logs"), null),
                Triple(McpDetailTab.Settings, KettuStrings.t("Settings"), null),
            ).forEach { (tab, label, badge) ->
                MarketFilterChip(
                    label = label,
                    selected = selectedTab == tab,
                    count = badge,
                    onClick = { selectedTab = tab },
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!error.isNullOrBlank()) {
                item(key = "mcp_error") { MarketBanner(text = error!!, tone = "danger") }
            }

            if (loading && server == null) {
                item(key = "mcp_loading") { MarketLoadingCard(KettuStrings.t("Loading MCP server…")) }
                return@LazyColumn
            }

            if (server == null) {
                item(key = "mcp_missing") {
                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = KettuStrings.t("This MCP server is no longer in this computer's library."),
                            style = KettuType.body,
                            color = colors.ink3,
                        )
                    }
                }
                return@LazyColumn
            }

            val shownCheck = McpCheck.shown(check = check, oauth = server.spec.oauthFlow != null, connection = connection)

            // 固定页头摘要卡：图标、状态点、检查按钮、主开关
            item(key = "mcp_header_card") {
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MarketIconTile(
                            title = server.title.ifBlank { server.name },
                            siteUrl = server.spec.url,
                            fallbackIcon = KettuIcon.Mcp,
                            size = 44.dp,
                            cornerRadius = 11.dp,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = server.title.ifBlank { server.name },
                                style = KettuType.navTitle,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                MarketStatusDot(tone = mcpCheckTone(shownCheck, server.on), size = 7.dp)
                                Text(
                                    text = mcpCheckSummary(shownCheck, server.on),
                                    style = KettuType.facts,
                                    color = if (shownCheck is McpCheck.Error) colors.dangerStrong else colors.ink3,
                                )
                            }
                        }
                        KettuSwitch(
                            checked = server.on,
                            onCheckedChange = { on -> updateServer(server.copy(on = on)) },
                        )
                    }

                    // 快捷动作行：检查 / OAuth 连接或断开 / 配置密钥
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KettuButton(
                            text = if (shownCheck is McpCheck.Checking) KettuStrings.t("Checking…") else KettuStrings.t("Check"),
                            icon = KettuIcon.Refresh,
                            style = KettuButtonStyle.Subtle,
                            compact = true,
                            enabled = shownCheck !is McpCheck.Checking,
                            onClick = {
                                check = McpCheck.Checking
                                scope.launch {
                                    runCatching { host.client.checkMcp(server.id) }
                                        .onFailure { error = it.message }
                                }
                            },
                        )
                        if (server.spec.oauthFlow != null) {
                            when (val c = connection) {
                                is MarketConnection.Connected -> {
                                    KettuTag(
                                        text = c.account ?: KettuStrings.t("Connected"),
                                        color = colors.success,
                                        background = colors.successTint,
                                    )
                                    KettuButton(
                                        text = KettuStrings.t("Disconnect"),
                                        style = KettuButtonStyle.Subtle,
                                        compact = true,
                                        onClick = {
                                            scope.launch {
                                                runCatching {
                                                    host.client.disconnectServer(server.id)
                                                    connection = MarketConnection.Disconnected
                                                }.onFailure { error = it.message }
                                            }
                                        },
                                    )
                                }
                                else -> {
                                    KettuButton(
                                        text = KettuStrings.t("Connect"),
                                        icon = KettuIcon.Key,
                                        compact = true,
                                        onClick = {
                                            scope.launch {
                                                runCatching {
                                                    when (val start = host.client.connectServer(server.id)) {
                                                        is ConnectStart.Browser -> confirmUrl = start.url
                                                        is ConnectStart.Device -> {
                                                            clipboard.setText(AnnotatedString(start.userCode))
                                                            app.showToast(KettuStrings.tf("Code %@ copied", start.userCode))
                                                            confirmUrl = start.verificationUri
                                                        }
                                                        is ConnectStart.Open -> {
                                                            connection = MarketConnection.Connected()
                                                            app.showToast(KettuStrings.tf("%@ connected", server.title))
                                                        }
                                                    }
                                                }.onFailure { error = it.message }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        if (server.spec.inputs.isNotEmpty()) {
                            KettuButton(
                                text = KettuStrings.tf("Keys (%lld)", keyNames[server.id]?.size ?: 0),
                                icon = KettuIcon.Key,
                                style = KettuButtonStyle.Subtle,
                                compact = true,
                                onClick = { showKeysSheet = true },
                            )
                        }
                    }

                    // 工具定义变更审阅提示条
                    val changes = toolChanges
                    if (changes != null && changes.count > 0 && selectedTab != McpDetailTab.Tools) {
                        Spacer(Modifier.height(10.dp))
                        MarketAttentionBar(
                            summary = KettuStrings.tf("%lld tools changed — review before agents use them", changes.count),
                            actionLabel = KettuStrings.t("Review"),
                            onClick = { selectedTab = McpDetailTab.Tools },
                        )
                    }
                }
            }

            // 按 5 个 Tab 渲染主体
            when (selectedTab) {
                McpDetailTab.Overview -> {
                    // 归属插件提醒（点击直达插件主页）
                    if (server.isFromPlugin) {
                        item(key = "mcp_overview_plugin") {
                            KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.primaryBg) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = KettuStrings.tf("Included with plugin %@", server.pluginTitle ?: server.pluginId ?: ""),
                                            style = KettuType.rowTitle,
                                            color = colors.ink,
                                        )
                                        Text(
                                            text = KettuStrings.t("Manage or uninstall it from the plugin's home page."),
                                            style = KettuType.facts,
                                            color = colors.ink2,
                                        )
                                    }
                                    server.pluginId?.let { pid ->
                                        KettuButton(
                                            text = KettuStrings.t("Plugin home"),
                                            style = KettuButtonStyle.Subtle,
                                            compact = true,
                                            onClick = { onNavigate(AppRoute.PluginHome(host.id, pid)) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 连接与来源详情
                    item(key = "mcp_overview_endpoint") {
                        KettuSectionHeader(title = KettuStrings.t("Connection"))
                        Spacer(Modifier.height(4.dp))
                        KettuCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = if (server.spec.isRemote) KettuStrings.t("Remote HTTP") else KettuStrings.t("Local stdio command"),
                                style = KettuType.tag,
                                color = colors.ink3,
                            )
                            Spacer(Modifier.height(4.dp))
                            SelectionContainer {
                                Text(text = server.spec.commandLine, style = KettuType.code, color = colors.ink)
                            }
                            if (shownCheck is McpCheck.Connected) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = KettuStrings.tf(
                                        "Start %lld ms · Init %lld ms · Tools %lld ms",
                                        shownCheck.startMs.roundToInt(),
                                        shownCheck.initializeMs.roundToInt(),
                                        shownCheck.toolsMs.roundToInt(),
                                    ),
                                    style = KettuType.tag,
                                    color = colors.ink3,
                                )
                            }
                            if (server.importedFrom.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = KettuStrings.tf(
                                        "Imported from %@",
                                        server.importedFrom.joinToString(", ") { src ->
                                            src.app?.let { McpTerminalApps.NAMES[it] ?: it }
                                                ?: src.agentId?.let { agentNames[it] ?: it }
                                                ?: src.path
                                        },
                                    ),
                                    style = KettuType.tag,
                                    color = colors.ink3,
                                )
                            }
                        }
                    }

                    // 每 Agent 上下文占用
                    val costs = insight?.agents.orEmpty()
                    if (costs.isNotEmpty()) {
                        item(key = "mcp_overview_context") {
                            KettuSectionHeader(title = KettuStrings.t("Context per agent"), count = costs.size)
                            Spacer(Modifier.height(4.dp))
                            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                costs.forEachIndexed { idx, cost ->
                                    if (idx > 0) MarketCardDivider()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        AgentMark(agentId = cost.agentId, size = 20.dp)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(text = agentNames[cost.agentId] ?: cost.agentId, style = KettuType.rowTitle, color = colors.ink)
                                            Text(text = cost.carry, style = KettuType.tag, color = colors.ink3)
                                        }
                                        Text(
                                            text = KettuStrings.tf("~%lld tokens", cost.tokens),
                                            style = KettuType.code,
                                            color = colors.ink2,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 活跃运行实例
                    item(key = "mcp_overview_instances") {
                        KettuSectionHeader(title = KettuStrings.t("Running instances"), count = instances.size)
                        Spacer(Modifier.height(4.dp))
                        if (instances.isEmpty()) {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = KettuStrings.t("No active instances right now. Starts on demand when a session calls a tool."),
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                            }
                        } else {
                            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                instances.forEachIndexed { idx, inst ->
                                    if (idx > 0) MarketCardDivider()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        MarketStatusDot(tone = if (inst.running) "ok" else "idle")
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = inst.folder.ifBlank { inst.sharing },
                                                style = KettuType.rowTitle,
                                                color = colors.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val meta = buildList {
                                                add(inst.sharing)
                                                inst.lastCallAt?.let { add(formatRelativeMillis(it)) }
                                            }.joinToString(" · ")
                                            Text(text = meta, style = KettuType.tag, color = colors.ink3)
                                        }
                                        if (inst.running) {
                                            KettuButton(
                                                text = KettuStrings.t("Stop"),
                                                style = KettuButtonStyle.Danger,
                                                compact = true,
                                                onClick = {
                                                    scope.launch {
                                                        runCatching {
                                                            host.client.stopMcp(server.id, inst.id)
                                                            instances = host.client.mcpInstances(server.id)
                                                        }.onFailure { error = it.message }
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                McpDetailTab.Tools -> {
                    // 工具变更 Diff 审阅面板
                    val changes = toolChanges
                    if (changes != null && toolDiffs.isNotEmpty()) {
                        item(key = "mcp_tools_diff") {
                            KettuSectionHeader(title = KettuStrings.t("Tool changes to review"), count = toolDiffs.size)
                            Spacer(Modifier.height(4.dp))
                            KettuCard(
                                modifier = Modifier.fillMaxWidth(),
                                borderColor = colors.warning.copy(alpha = 0.4f),
                            ) {
                                Text(
                                    text = if (changes.holds) {
                                        KettuStrings.t("New or changed tools are held back from agents until you accept them.")
                                    } else {
                                        KettuStrings.t("Tool definitions changed since last accepted.")
                                    },
                                    style = KettuType.facts,
                                    color = colors.ink2,
                                )
                                Spacer(Modifier.height(8.dp))
                                toolDiffs.forEachIndexed { idx, diff ->
                                    if (idx > 0) {
                                        Spacer(Modifier.height(8.dp))
                                        MarketCardDivider(startIndent = 0.dp)
                                        Spacer(Modifier.height(8.dp))
                                    }
                                    val canAccept = diff.kind != McpToolDiff.Kind.REMOVED
                                    val checked = selectedAcceptTools[diff.name] ?: true
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(text = diff.name, style = KettuType.code.copy(fontWeight = FontWeight.SemiBold), color = colors.ink)
                                            KettuTag(
                                                text = diff.kind.rawValue,
                                                color = when (diff.kind) {
                                                    McpToolDiff.Kind.ADDED -> colors.success
                                                    McpToolDiff.Kind.REMOVED -> colors.dangerStrong
                                                    McpToolDiff.Kind.CHANGED -> colors.warning
                                                },
                                                background = when (diff.kind) {
                                                    McpToolDiff.Kind.ADDED -> colors.successTint
                                                    McpToolDiff.Kind.REMOVED -> colors.dangerTint
                                                    McpToolDiff.Kind.CHANGED -> colors.warningTint
                                                },
                                            )
                                        }
                                        if (canAccept) {
                                            KettuSwitch(
                                                checked = checked,
                                                onCheckedChange = { selectedAcceptTools[diff.name] = it },
                                            )
                                        }
                                    }
                                    diff.descriptionLines.forEach { line ->
                                        Text(
                                            text = "${if (line.added) "+" else "-"} ${line.text}",
                                            style = KettuType.facts,
                                            color = if (line.added) colors.success else colors.dangerStrong,
                                            modifier = Modifier.padding(top = 3.dp),
                                        )
                                    }
                                    diff.parameterLines.forEach { line ->
                                        Text(
                                            text = "${if (line.added) "+" else "-"} ${line.text}",
                                            style = KettuType.code.copy(fontSize = 11.sp),
                                            color = if (line.added) colors.success else colors.dangerStrong,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                val acceptList = toolDiffs.filter {
                                    it.kind != McpToolDiff.Kind.REMOVED && (selectedAcceptTools[it.name] ?: true)
                                }.map { it.name }
                                KettuButton(
                                    text = KettuStrings.tf("Accept %lld selected", acceptList.size),
                                    enabled = !busy && acceptList.isNotEmpty(),
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        busy = true
                                        scope.launch {
                                            runCatching {
                                                host.client.acceptMcpTools(server.id, acceptList)
                                                app.showToast(KettuStrings.t("Tools accepted"))
                                                reloadDetail()
                                            }.onFailure { error = it.message }
                                            busy = false
                                        }
                                    },
                                )
                            }
                        }
                    }

                    // 工具清单（含单工具启停开关）
                    val tools = insight?.tools
                    item(key = "mcp_tools_list") {
                        KettuSectionHeader(title = KettuStrings.t("Tools"), count = tools?.size ?: 0)
                        Spacer(Modifier.height(4.dp))
                        if (tools == null) {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = KettuStrings.t("Run Check above to load this server's tool list."),
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                            }
                        } else if (tools.isEmpty()) {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Text(text = KettuStrings.t("This server exposes no tools."), style = KettuType.facts, color = colors.ink3)
                            }
                        } else {
                            val offSet = server.toolsOff.toSet()
                            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                tools.forEachIndexed { idx, tool ->
                                    if (idx > 0) MarketCardDivider()
                                    val isOn = !tool.off && tool.name !in offSet
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = tool.name,
                                                    style = KettuType.code.copy(fontWeight = FontWeight.SemiBold),
                                                    color = colors.ink,
                                                )
                                                if (tool.isHeld) {
                                                    KettuTag(
                                                        text = KettuStrings.t("Held"),
                                                        color = colors.warning,
                                                        background = colors.warningTint,
                                                    )
                                                }
                                            }
                                            if (tool.summary.isNotBlank()) {
                                                Text(
                                                    text = tool.summary,
                                                    style = KettuType.facts,
                                                    color = colors.ink3,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            val meta = buildList {
                                                if (tool.bytes > 0) add(formatMarketBytes(tool.bytes))
                                                tool.tags.forEach { add(it) }
                                            }.joinToString(" · ")
                                            if (meta.isNotBlank()) {
                                                Text(text = meta, style = KettuType.tag, color = colors.faint)
                                            }
                                        }
                                        KettuSwitch(
                                            checked = isOn,
                                            onCheckedChange = { enabled ->
                                                val nextOff = offSet.toMutableSet()
                                                if (enabled) nextOff.remove(tool.name) else nextOff.add(tool.name)
                                                updateServer(server.withToolsOff(nextOff.sorted()))
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                McpDetailTab.Activity -> {
                    item(key = "mcp_activity_filters") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MarketSearchField(
                                value = callsQuery,
                                onValueChange = { callsQuery = it },
                                placeholder = KettuStrings.t("Filter by tool name…"),
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MarketFilterChip(
                                    label = KettuStrings.t("All calls"),
                                    selected = !callsFailedOnly,
                                    onClick = { callsFailedOnly = false },
                                )
                                MarketFilterChip(
                                    label = KettuStrings.t("Failed only"),
                                    selected = callsFailedOnly,
                                    onClick = { callsFailedOnly = true },
                                )
                                listOf(
                                    1 to if (KettuStrings.isChinese()) "24小时" else "24h",
                                    7 to KettuStrings.t("7d"),
                                    30 to KettuStrings.t("30d"),
                                ).forEach { (d, label) ->
                                    MarketFilterChip(
                                        label = label,
                                        selected = callsDays == d,
                                        onClick = { callsDays = d },
                                    )
                                }
                            }
                        }
                    }
                    item(key = "mcp_activity_list") {
                        if (loadingCalls) {
                            MarketLoadingCard(KettuStrings.t("Loading activity…"))
                        } else if (calls.isEmpty()) {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Text(text = KettuStrings.t("No tool calls recorded in this window."), style = KettuType.facts, color = colors.ink3)
                            }
                        } else {
                            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                calls.take(100).forEachIndexed { idx, rec ->
                                    if (idx > 0) MarketCardDivider()
                                    val isOk = rec.result == "ok"
                                    val caller = when {
                                        !rec.app.isNullOrBlank() -> McpTerminalApps.NAMES[rec.app] ?: rec.app!!
                                        !rec.folder.isNullOrBlank() -> KettuStrings.tf("Terminal · %@", rec.folder!!.substringAfterLast('/'))
                                        !rec.agentId.isNullOrBlank() -> agentNames[rec.agentId] ?: rec.agentId!!
                                        else -> KettuStrings.t("Session")
                                    }
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(text = rec.tool, style = KettuType.code.copy(fontWeight = FontWeight.SemiBold), color = colors.ink)
                                            KettuTag(
                                                text = rec.result,
                                                color = if (isOk) colors.success else colors.dangerStrong,
                                                background = if (isOk) colors.successTint else colors.dangerTint,
                                            )
                                        }
                                        Text(
                                            text = "$caller · ${rec.ms.roundToInt()} ms · ${formatMarketBytes(rec.bytes)} · ${formatRelativeMillis(rec.at)}",
                                            style = KettuType.tag,
                                            color = colors.ink3,
                                        )
                                        rec.error?.takeIf { it.isNotBlank() }?.let { errText ->
                                            SelectionContainer {
                                                Text(text = errText, style = KettuType.facts, color = colors.dangerStrong)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                McpDetailTab.Logs -> {
                    item(key = "mcp_logs_body") {
                        if (loadingLogs) {
                            MarketLoadingCard(KettuStrings.t("Loading logs…"))
                        } else if (server.spec.isRemote && logs.isEmpty()) {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = KettuStrings.t("Remote HTTP servers do not emit local stderr logs. Check Activity for call errors."),
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                            }
                        } else if (logs.isEmpty()) {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Text(text = KettuStrings.t("No stderr logs captured yet."), style = KettuType.facts, color = colors.ink3)
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                logs.forEach { log ->
                                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = log.folder.ifBlank { log.instance },
                                                    style = KettuType.rowTitle,
                                                    color = colors.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = if (log.running) KettuStrings.t("Running") else KettuStrings.t("Stopped"),
                                                    style = KettuType.tag,
                                                    color = if (log.running) colors.success else colors.ink3,
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                if (log.text.isNotBlank()) {
                                                    KettuButton(
                                                        text = KettuStrings.t("Copy"),
                                                        style = KettuButtonStyle.Ghost,
                                                        compact = true,
                                                        onClick = {
                                                            clipboard.setText(AnnotatedString(log.text))
                                                            app.showToast(KettuStrings.t("Copied"))
                                                        },
                                                    )
                                                }
                                                if (log.running) {
                                                    KettuButton(
                                                        text = KettuStrings.t("Stop"),
                                                        style = KettuButtonStyle.Danger,
                                                        compact = true,
                                                        onClick = {
                                                            scope.launch {
                                                                runCatching {
                                                                    host.client.stopMcp(server.id, log.instance)
                                                                    loadLogs()
                                                                }.onFailure { error = it.message }
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(colors.codeBlock)
                                                .border(0.5.dp, colors.line, RoundedCornerShape(10.dp))
                                                .padding(10.dp),
                                        ) {
                                            SelectionContainer {
                                                Text(
                                                    text = log.text.ifBlank { KettuStrings.t("(empty)") },
                                                    style = KettuType.code.copy(fontSize = 11.sp, lineHeight = 16.sp),
                                                    color = colors.ink2,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                McpDetailTab.Settings -> {
                    item(key = "mcp_settings_form") {
                        McpSettingsTabContent(
                            app = app,
                            server = server,
                            agents = hostUi.agents,
                            projects = hostUi.projects,
                            busy = busy,
                            onSaveServer = { updated, recheck ->
                                updateServer(updated, triggerRecheck = recheck)
                                app.showToast(KettuStrings.t("Settings saved"))
                            },
                            onOpenPluginHome = { pid -> onNavigate(AppRoute.PluginHome(host.id, pid)) },
                            onRequestDelete = { confirmRemove = true },
                        )
                    }
                }
            }
        }
    }

    if (showKeysSheet && server != null) {
        ServerKeysSheet(
            host = host,
            server = server,
            setKeys = keyNames[server.id].orEmpty().toSet(),
            onDismiss = { showKeysSheet = false },
            onSaved = { updatedKeys ->
                keyNames = updatedKeys
                showKeysSheet = false
                app.showToast(KettuStrings.t("Keys saved"))
                scope.launch { runCatching { host.client.checkMcp(server.id) } }
            },
        )
    }

    if (confirmRemove && server != null && !server.isFromPlugin) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            containerColor = colors.card,
            title = { Text(KettuStrings.tf("Remove %@?", server.title.ifBlank { server.name }), style = KettuType.navTitle, color = colors.ink) },
            text = { Text(KettuStrings.t("This MCP server and its stored secrets/tokens will be removed from this computer."), style = KettuType.facts, color = colors.ink2) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        scope.launch {
                            runCatching {
                                host.client.editMarketServers(remove = listOf(server.id), kept = settings.mcp)
                                app.showToast(KettuStrings.t("Server removed"))
                                onBack()
                            }.onFailure { error = it.message }
                        }
                    },
                ) { Text(KettuStrings.t("Remove"), color = colors.dangerStrong) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text(KettuStrings.t("Cancel"), color = colors.ink2) }
            },
        )
    }

    confirmUrl?.let { url ->
        LinkConfirmationDialog(
            url = url,
            onConfirm = {
                confirmUrl = null
                openMarketExternalUrl(context, url)
            },
            onDismiss = { confirmUrl = null },
        )
    }
}

/** MCP Settings 标签页：连接地址/命令编辑、Agent 分配、项目范围、运行模式与防插件误删保护。 */
@Composable
private fun McpSettingsTabContent(
    app: AppModel,
    server: MarketServer,
    agents: List<sh.kettu.kit.model.AgentStatus>,
    projects: List<sh.kettu.kit.model.ProjectInfo>,
    busy: Boolean,
    onSaveServer: (MarketServer, triggerRecheck: Boolean) -> Unit,
    onOpenPluginHome: (String) -> Unit,
    onRequestDelete: () -> Unit,
) {
    val colors = Palette.colors
    var endpointDraft by remember(server.id, server.spec) { mutableStateOf(server.spec.commandLine) }
    var endpointError by remember { mutableStateOf<String?>(null) }

    val canEditEndpoint = server.source == "manual" || server.source == "imported"
    val allAgents = server.agents is MarketAgents.All
    val selectedAgentIds = when (val a = server.agents) {
        MarketAgents.All -> agents.map { it.id }.toSet()
        is MarketAgents.Some -> a.ids.toSet()
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. 连接地址或启动命令（手动远程 HTTP 支持修改 URL 并自动重检）
        KettuSectionHeader(title = if (server.spec.isRemote) KettuStrings.t("Server URL") else KettuStrings.t("Command"))
        KettuCard(modifier = Modifier.fillMaxWidth()) {
            if (canEditEndpoint) {
                MarketTextField(
                    value = endpointDraft,
                    onValueChange = {
                        endpointDraft = it
                        endpointError = null
                    },
                    placeholder = if (server.spec.isRemote) "https://mcp.example.com/mcp" else "npx -y @org/server",
                    mono = true,
                )
                if (!endpointError.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    MarketBanner(text = endpointError!!, tone = "danger")
                }
                Spacer(Modifier.height(8.dp))
                KettuButton(
                    text = KettuStrings.t("Save & re-check"),
                    compact = true,
                    enabled = !busy && endpointDraft.trim() != server.spec.commandLine,
                    onClick = {
                        val nextSpec = if (server.spec.isRemote) {
                            server.spec.withUrl(endpointDraft)
                        } else {
                            server.spec.running(endpointDraft)
                        }
                        if (nextSpec == null) {
                            endpointError = KettuStrings.t("Invalid URL or command syntax.")
                        } else {
                            onSaveServer(server.copy(spec = nextSpec), true)
                        }
                    },
                )
            } else {
                SelectionContainer {
                    Text(text = server.spec.commandLine, style = KettuType.code, color = colors.ink2)
                }
            }
        }

        // 2. 分配给哪些 Agent
        KettuSectionHeader(title = KettuStrings.t("Agents"))
        KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = KettuStrings.t("Every agent"), style = KettuType.rowTitle, color = colors.ink)
                KettuSwitch(
                    checked = allAgents,
                    onCheckedChange = { all ->
                        val next = if (all) MarketAgents.All else MarketAgents.Some(agents.map { it.id })
                        onSaveServer(server.copy(agents = next), false)
                    },
                )
            }
            if (!allAgents) {
                agents.forEach { ag ->
                    MarketCardDivider()
                    val on = ag.id in selectedAgentIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AgentMark(agentId = ag.id, size = 20.dp)
                        Text(text = ag.name, style = KettuType.rowTitle, color = colors.ink, modifier = Modifier.weight(1f))
                        KettuSwitch(
                            checked = on,
                            onCheckedChange = { checked ->
                                val nextIds = if (checked) selectedAgentIds + ag.id else selectedAgentIds - ag.id
                                onSaveServer(server.copy(agents = MarketAgents.Some(nextIds.toList())), false)
                            },
                        )
                    }
                }
            }
        }

        // 3. 适用项目范围
        if (projects.isNotEmpty()) {
            val scopeMode = server.projects?.mode ?: "all"
            val scopePaths = server.projects?.paths.orEmpty().toSet()
            KettuSectionHeader(title = KettuStrings.t("Projects"))
            KettuCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "all" to KettuStrings.t("All projects"),
                        "only" to KettuStrings.t("Only selected"),
                        "except" to KettuStrings.t("All except"),
                    ).forEach { (m, label) ->
                        MarketFilterChip(
                            label = label,
                            selected = scopeMode == m,
                            onClick = {
                                val next = if (m == "all") null else McpProjects(mode = m, paths = scopePaths.toList())
                                onSaveServer(server.withProjects(next), false)
                            },
                        )
                    }
                }
                if (scopeMode != "all") {
                    Spacer(Modifier.height(8.dp))
                    projects.forEachIndexed { idx, p ->
                        if (idx > 0) MarketCardDivider(startIndent = 0.dp)
                        val checked = p.path in scopePaths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = p.name.ifBlank { p.path.substringAfterLast('/') },
                                style = KettuType.facts,
                                color = colors.ink,
                                modifier = Modifier.weight(1f),
                            )
                            KettuSwitch(
                                checked = checked,
                                onCheckedChange = { on ->
                                    val nextPaths = if (on) scopePaths + p.path else scopePaths - p.path
                                    onSaveServer(server.withProjects(McpProjects(mode = scopeMode, paths = nextPaths.toList())), false)
                                },
                            )
                        }
                    }
                }
            }
        }

        // 4. 运行模式（每会话一份 / 同目录共用 / 全部共用 / 直接交给 Agent）
        KettuSectionHeader(title = KettuStrings.t("How it runs"))
        KettuCard(modifier = Modifier.fillMaxWidth()) {
            val currentMode = server.runMode
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "session" to KettuStrings.t("Per session"),
                    "folder" to KettuStrings.t("Shared per folder"),
                    "all" to KettuStrings.t("Shared by all"),
                    "agent" to KettuStrings.t("Direct to agent"),
                ).forEach { (m, label) ->
                    MarketFilterChip(
                        label = label,
                        selected = currentMode == m,
                        onClick = {
                            val nextRun = (server.run ?: McpRun()).copy(mode = m)
                            onSaveServer(server.withRun(nextRun), false)
                        },
                    )
                }
            }
            if (currentMode == "agent") {
                Spacer(Modifier.height(8.dp))
                MarketBanner(
                    text = KettuStrings.t("Direct to agent bypasses Kettu's proxy. Secrets are passed at session start and calls/tool toggles are not filtered by Kettu."),
                    tone = "warn",
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = KettuStrings.tf("Idle timeout: %lld min · Start timeout: %lld s", server.idleMinutes, server.startSeconds),
                style = KettuType.tag,
                color = colors.ink3,
            )
        }

        // 5. 删除保护：插件附带 MCP 禁止单独删除并引导去插件主页
        if (server.isFromPlugin) {
            KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.subtle) {
                Text(
                    text = KettuStrings.tf(
                        "This MCP server belongs to plugin %@ and cannot be removed separately.",
                        server.pluginTitle ?: server.pluginId ?: "",
                    ),
                    style = KettuType.facts,
                    color = colors.ink2,
                )
                server.pluginId?.let { pid ->
                    Spacer(Modifier.height(8.dp))
                    KettuButton(
                        text = KettuStrings.t("Go to plugin home"),
                        icon = KettuIcon.Puzzle,
                        style = KettuButtonStyle.Subtle,
                        compact = true,
                        onClick = { onOpenPluginHome(pid) },
                    )
                }
            }
        } else {
            KettuButton(
                text = KettuStrings.t("Remove server"),
                icon = KettuIcon.Trash,
                style = KettuButtonStyle.Danger,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = onRequestDelete,
            )
        }
    }
}
