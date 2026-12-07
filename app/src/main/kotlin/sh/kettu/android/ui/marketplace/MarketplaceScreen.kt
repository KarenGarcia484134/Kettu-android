package sh.kettu.android.ui.marketplace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.MarketTabKind
import sh.kettu.android.app.YouSubPage
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuSegmentedControl
import sh.kettu.android.ui.common.LinkConfirmationDialog
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.kit.client.bundleCancel
import sh.kettu.kit.client.cancelConnect
import sh.kettu.kit.client.checkPluginUpdates
import sh.kettu.kit.client.communityInstalled
import sh.kettu.kit.client.connectServer
import sh.kettu.kit.client.discardPlugin
import sh.kettu.kit.client.discoverMcp
import sh.kettu.kit.client.dismissMcpNotice
import sh.kettu.kit.client.editMarketServers
import sh.kettu.kit.client.marketCatalog
import sh.kettu.kit.client.marketCommunity
import sh.kettu.kit.client.marketConnections
import sh.kettu.kit.client.marketKeys
import sh.kettu.kit.client.marketPublished
import sh.kettu.kit.client.marketSearch
import sh.kettu.kit.client.marketSkills
import sh.kettu.kit.client.marketplace
import sh.kettu.kit.client.mcpChecks
import sh.kettu.kit.client.mcpInsight
import sh.kettu.kit.client.mcpRetry
import sh.kettu.kit.client.mcpStatus
import sh.kettu.kit.client.mcpTerminal
import sh.kettu.kit.client.mcpToolChanges
import sh.kettu.kit.client.ownPlugins
import sh.kettu.kit.client.plugins
import sh.kettu.kit.client.setBuiltInSkillsOff
import sh.kettu.kit.client.setMarketSkills
import sh.kettu.kit.client.setPluginEnabled
import sh.kettu.kit.client.setWorkflowEnabled
import sh.kettu.kit.client.workflows
import sh.kettu.kit.core.str
import sh.kettu.kit.model.AgentOwnPlugins
import sh.kettu.kit.model.BundlePlan
import sh.kettu.kit.model.CatalogServer
import sh.kettu.kit.model.CommunityDirectory
import sh.kettu.kit.model.CommunityInstalled
import sh.kettu.kit.model.CommunityItem
import sh.kettu.kit.model.ConnectStart
import sh.kettu.kit.model.InstalledKettuPlugin
import sh.kettu.kit.model.MarketCatalog
import sh.kettu.kit.model.MarketConnection
import sh.kettu.kit.model.MarketConnectionChange
import sh.kettu.kit.model.MarketPublished
import sh.kettu.kit.model.MarketServer
import sh.kettu.kit.model.MarketSettings
import sh.kettu.kit.model.MarketSkills
import sh.kettu.kit.model.McpCheck
import sh.kettu.kit.model.McpCheckChange
import sh.kettu.kit.model.McpDiscovery
import sh.kettu.kit.model.McpDiscoveryRow
import sh.kettu.kit.model.McpServerInsight
import sh.kettu.kit.model.McpStatus
import sh.kettu.kit.model.McpTerminalRow
import sh.kettu.kit.model.McpToolChanges
import sh.kettu.kit.model.McpToolsChange
import sh.kettu.kit.model.MineListing
import sh.kettu.kit.model.PluginPlan
import sh.kettu.kit.model.WorkflowEntry

// ============================================================================
// MarketplaceScreen：唯一三空间顶层外壳（Discover / Installed / Published）
// ============================================================================

/** GitHub / 远程 MCP 设备码认证弹窗状态。 */
private data class DeviceAuthSession(
    val serverId: String,
    val title: String,
    val device: ConnectStart.Device,
)

/** MCP 导入或粘贴确认弹窗载荷。 */
private data class McpImportSheetState(
    val rows: List<McpDiscoveryRow>,
    val isAddMode: Boolean,
    val givenRowId: String? = null,
)

/** 本地文件夹发布弹窗初始参数。 */
private data class PublishFolderRequest(
    val initialPath: String? = null,
    val draftId: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketplaceScreen(
    app: AppModel,
    host: HostModel,
    initialTab: MarketTabKind = MarketTabKind.Discover,
    initialFilter: String? = null,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val _lang = LocalLanguageVersion.current
    val appState by app.state.collectAsState()
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val locale = if (KettuStrings.isChinese()) "zh-CN" else "en"

    // 支持配对 ≥2 台主机时在顶栏显性切换目标主机
    var activeHostId by remember(host.id) { mutableStateOf(host.id) }
    val activeHost = appState.hosts.firstOrNull { it.id == activeHostId } ?: host
    val hostUi by activeHost.state.collectAsState()
    val agentNames = remember(hostUi.agents) { hostUi.agents.associate { it.id to it.name } }

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var searchQuery by remember { mutableStateOf("") }
    var discoverFilter by remember(initialFilter) {
        mutableStateOf(
            when (initialFilter?.lowercase()) {
                "plugins" -> DiscoverKindFilter.Plugins
                "skills" -> DiscoverKindFilter.Skills
                "mcp" -> DiscoverKindFilter.Mcp
                "workflows" -> DiscoverKindFilter.Workflows
                else -> DiscoverKindFilter.All
            },
        )
    }
    var installedFilter by remember(initialFilter) {
        mutableStateOf(
            when (initialFilter?.lowercase()) {
                "plugins" -> InstalledKindFilter.Plugins
                "mcp" -> InstalledKindFilter.Mcp
                "skills" -> InstalledKindFilter.Skills
                "workflows" -> InstalledKindFilter.Workflows
                else -> InstalledKindFilter.Overview
            },
        )
    }

    // 市场核心数据状态
    var catalog by remember(activeHost.id) { mutableStateOf<MarketCatalog?>(null) }
    var searchResults by remember(activeHost.id) { mutableStateOf<List<CatalogServer>?>(null) }
    var skillsCatalog by remember(activeHost.id) { mutableStateOf<MarketSkills?>(null) }
    var community by remember(activeHost.id) { mutableStateOf<CommunityDirectory?>(null) }
    var communityItems by remember(activeHost.id) { mutableStateOf<List<CommunityItem>>(emptyList()) }
    var communityNext by remember(activeHost.id) { mutableStateOf<String?>(null) }
    var loadingMoreCommunity by remember(activeHost.id) { mutableStateOf(false) }
    var communityInstalledState by remember(activeHost.id) { mutableStateOf<CommunityInstalled?>(null) }

    var settings by remember(activeHost.id) { mutableStateOf(MarketSettings()) }
    var connections by remember(activeHost.id) { mutableStateOf<Map<String, MarketConnection>>(emptyMap()) }
    var keyNames by remember(activeHost.id) { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var mcpStatus by remember(activeHost.id) { mutableStateOf<McpStatus?>(null) }
    var mcpChecks by remember(activeHost.id) { mutableStateOf<Map<String, McpCheck>>(emptyMap()) }
    var mcpInsights by remember(activeHost.id) { mutableStateOf<Map<String, McpServerInsight>>(emptyMap()) }
    var mcpToolChanges by remember(activeHost.id) { mutableStateOf<Map<String, McpToolChanges>>(emptyMap()) }
    var mcpDiscovery by remember(activeHost.id) { mutableStateOf<McpDiscovery?>(null) }
    var mcpTerminalRows by remember(activeHost.id) { mutableStateOf<List<McpTerminalRow>>(emptyList()) }

    var installedPlugins by remember(activeHost.id) { mutableStateOf<List<InstalledKettuPlugin>>(emptyList()) }
    var ownPlugins by remember(activeHost.id) { mutableStateOf<AgentOwnPlugins?>(null) }
    var published by remember(activeHost.id) { mutableStateOf<MarketPublished?>(null) }
    var workflowList by remember(activeHost.id) { mutableStateOf<List<WorkflowEntry>>(emptyList()) }

    var loading by remember(activeHost.id) { mutableStateOf(true) }
    var error by remember(activeHost.id) { mutableStateOf<String?>(null) }

    // 弹窗协调状态
    var showHostPicker by remember { mutableStateOf(false) }
    var detailTarget by remember { mutableStateOf<MarketDetailTarget?>(null) }
    var bundlePlan by remember { mutableStateOf<Pair<CommunityItem, BundlePlan>?>(null) }
    var pluginPlan by remember { mutableStateOf<PluginPlan?>(null) }
    var mineListingTarget by remember { mutableStateOf<MineListing?>(null) }
    var publishFolderReq by remember { mutableStateOf<PublishFolderRequest?>(null) }
    var deviceAuth by remember { mutableStateOf<DeviceAuthSession?>(null) }
    var showAddSheet by remember { mutableStateOf(false) }
    var importSheetState by remember { mutableStateOf<McpImportSheetState?>(null) }
    var terminalSheetAction by remember { mutableStateOf<TerminalSheetAction?>(null) }
    var confirmUrl by remember { mutableStateOf<String?>(null) }

    fun kindQueryParam(filter: DiscoverKindFilter): String? = when (filter) {
        DiscoverKindFilter.Plugins -> "agent-plugin"
        DiscoverKindFilter.Skills -> "skill"
        DiscoverKindFilter.Mcp -> "mcp-server"
        DiscoverKindFilter.Workflows -> "workflow"
        DiscoverKindFilter.All -> null
    }

    suspend fun reloadMcpManaged() {
        mcpStatus = runCatching { activeHost.client.mcpStatus() }.getOrNull()
        mcpChecks = runCatching { activeHost.client.mcpChecks() }.getOrDefault(mcpChecks)
        mcpInsights = runCatching { activeHost.client.mcpInsight().associateBy { it.serverId } }.getOrDefault(mcpInsights)
        mcpToolChanges = runCatching { activeHost.client.mcpToolChanges().associateBy { it.serverId } }.getOrDefault(mcpToolChanges)
        mcpDiscovery = runCatching { activeHost.client.discoverMcp() }.getOrNull()
        mcpTerminalRows = runCatching { activeHost.client.mcpTerminal() }.getOrDefault(emptyList())
    }

    suspend fun reloadCore(refreshRemote: Boolean = false) {
        loading = true
        error = null
        runCatching {
            settings = runCatching { activeHost.client.marketplace() }.getOrDefault(settings)
            connections = runCatching { activeHost.client.marketConnections() }.getOrDefault(connections)
            keyNames = runCatching { activeHost.client.marketKeys() }.getOrDefault(keyNames)
            installedPlugins = runCatching { activeHost.client.plugins() }.getOrDefault(emptyList())
            ownPlugins = runCatching { activeHost.client.ownPlugins(refresh = refreshRemote) }.getOrNull()
            workflowList = runCatching { activeHost.client.workflows() }.getOrDefault(emptyList())
            reloadMcpManaged()
            catalog = runCatching { activeHost.client.marketCatalog(refresh = refreshRemote) }.getOrNull()
            skillsCatalog = runCatching { activeHost.client.marketSkills(refresh = refreshRemote) }.getOrNull()
            communityInstalledState = runCatching { activeHost.client.communityInstalled(refresh = refreshRemote) }.getOrNull()
            val comm = runCatching {
                activeHost.client.marketCommunity(
                    query = searchQuery.trim().ifBlank { null },
                    kind = kindQueryParam(discoverFilter),
                    refresh = refreshRemote,
                )
            }.getOrNull()
            if (comm != null) {
                community = comm
                communityItems = comm.items
                communityNext = comm.next
            }
            if (selectedTab == MarketTabKind.Published || published != null) {
                published = runCatching { activeHost.client.marketPublished() }.getOrNull()
            }
        }.onFailure { error = it.message ?: KettuStrings.t("Could not load Marketplace") }
        loading = false
    }

    LaunchedEffect(activeHost.id) { reloadCore() }

    LaunchedEffect(activeHost.id, selectedTab) {
        if (selectedTab == MarketTabKind.Published && published == null) {
            published = runCatching { activeHost.client.marketPublished() }.getOrNull()
        }
    }

    // 搜索词与品类筛选联动查询
    LaunchedEffect(activeHost.id, searchQuery, discoverFilter) {
        val q = searchQuery.trim()
        delay(240L)
        searchResults = if (q.isNotEmpty()) {
            runCatching { activeHost.client.marketSearch(q).items }.getOrNull()
        } else {
            null
        }
        runCatching {
            activeHost.client.marketCommunity(
                query = q.ifBlank { null },
                kind = kindQueryParam(discoverFilter),
            )
        }.onSuccess { res ->
            community = res
            communityItems = res.items
            communityNext = res.next
        }
    }

    // 实时监听连接、MCP 检查、工具变更与插件状态变化事件
    LaunchedEffect(activeHost.id) {
        activeHost.channel.events.collect { raw ->
            val obj = raw.payload as? JsonObject ?: return@collect
            MarketConnectionChange.fromEvent(obj)?.let { change ->
                connections = connections + (change.serverId to change.connection)
                val active = deviceAuth
                if (active != null && active.serverId == change.serverId) {
                    when (val conn = change.connection) {
                        is MarketConnection.Connected -> {
                            deviceAuth = null
                            app.showToast(KettuStrings.tf("%@ connected", active.title))
                        }
                        is MarketConnection.Error -> {
                            error = change.error ?: conn.message
                            deviceAuth = null
                        }
                        else -> Unit
                    }
                }
                return@collect
            }
            McpCheckChange.fromEvent(obj)?.let { change ->
                mcpChecks = mcpChecks + (change.serverId to change.check)
                return@collect
            }
            McpToolsChange.fromEvent(obj)?.let { change ->
                val nextChanges = change.changes
                mcpToolChanges = if (nextChanges == null) {
                    mcpToolChanges - change.serverId
                } else {
                    mcpToolChanges + (change.serverId to nextChanges)
                }
                return@collect
            }
            if (obj.str("type") == "plugins.changed") {
                installedPlugins = runCatching { activeHost.client.plugins() }.getOrDefault(installedPlugins)
            }
        }
    }

    // 设备码等待期间辅助轮询
    LaunchedEffect(deviceAuth?.device?.loginId) {
        val active = deviceAuth ?: return@LaunchedEffect
        while (isActive) {
            delay(2500L)
            val refreshed = runCatching { activeHost.client.marketConnections() }.getOrNull() ?: continue
            connections = refreshed
            if (refreshed[active.serverId] is MarketConnection.Connected) {
                deviceAuth = null
                app.showToast(KettuStrings.tf("%@ connected", active.title))
                break
            }
        }
    }

    fun startOAuthConnect(serverId: String, title: String) {
        scope.launch {
            runCatching { activeHost.client.connectServer(serverId) }
                .onSuccess { start ->
                    when (start) {
                        is ConnectStart.Device -> deviceAuth = DeviceAuthSession(serverId = serverId, title = title, device = start)
                        is ConnectStart.Browser -> confirmUrl = start.url
                        is ConnectStart.Open -> {
                            connections = runCatching { activeHost.client.marketConnections() }.getOrDefault(connections)
                            app.showToast(KettuStrings.tf("%@ connected", title))
                        }
                    }
                }
                .onFailure { error = it.message ?: KettuStrings.t("Could not start sign-in") }
        }
    }

    val attention = remember(
        installedPlugins,
        settings.mcp,
        connections,
        mcpToolChanges,
        mcpDiscovery,
        mcpTerminalRows,
        workflowList,
    ) {
        computeInstalledAttention(
            plugins = installedPlugins,
            servers = settings.mcp,
            connections = connections,
            toolChanges = mcpToolChanges,
            discovery = mcpDiscovery,
            terminalRows = mcpTerminalRows,
            workflows = workflowList,
        )
    }

    val installedLabel = if (attention != null && attention.total > 0) {
        "${KettuStrings.t("Installed")} (${attention.total})"
    } else {
        KettuStrings.t("Installed")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.desk)
            .navigationBarsPadding(),
    ) {
        MarketTopBar(
            title = KettuStrings.t("Marketplace"),
            subtitle = hostUi.name,
            onBack = onBack,
            hostSwitcher = if (appState.hosts.size >= 2) {
                {
                    MarketHostSwitchCapsule(
                        host = activeHost,
                        onClick = { showHostPicker = true },
                    )
                }
            } else {
                null
            },
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MarketIconButton(
                        icon = KettuIcon.Refresh,
                        enabled = !loading,
                        onClick = { scope.launch { reloadCore(refreshRemote = true) } },
                    )
                    MarketIconButton(
                        icon = KettuIcon.Plus,
                        onClick = { showAddSheet = true },
                    )
                }
            },
        )

        // 顶层唯一三空间：Discover / Installed / Published
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.app)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            KettuSegmentedControl(
                options = listOf(
                    MarketTabKind.Discover to KettuStrings.t("Discover"),
                    MarketTabKind.Installed to installedLabel,
                    MarketTabKind.Published to KettuStrings.t("Published"),
                ),
                selected = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!error.isNullOrBlank()) {
                item(key = "market_error_banner") { MarketBanner(text = error!!, tone = "danger") }
            }

            when (selectedTab) {
                MarketTabKind.Discover -> {
                    discoverSectionItems(
                        locale = locale,
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        kindFilter = discoverFilter,
                        onKindFilterChange = { discoverFilter = it },
                        loading = loading,
                        catalog = catalog,
                        searchResults = searchResults,
                        skillsCatalog = skillsCatalog,
                        community = community,
                        communityItems = communityItems,
                        communityNext = communityNext,
                        loadingMoreCommunity = loadingMoreCommunity,
                        communityInstalled = communityInstalledState,
                        settings = settings,
                        installedPlugins = installedPlugins,
                        workflows = workflowList,
                        onOpenServerDetail = { detailTarget = MarketDetailTarget.Server(it) },
                        onOpenInstalledServer = { srv -> onNavigate(AppRoute.McpServerDetail(activeHost.id, srv.id)) },
                        onOpenSkillDetail = { detailTarget = MarketDetailTarget.Skill(it) },
                        onOpenCommunityDetail = { detailTarget = MarketDetailTarget.Community(it) },
                        onOpenInstalledPlugin = { plugin -> onNavigate(AppRoute.PluginHome(activeHost.id, plugin.id)) },
                        onOpenInstalledWorkflow = { wf -> onNavigate(AppRoute.WorkflowDetail(activeHost.id, wf.id)) },
                        onLoadMoreCommunity = {
                            val cursor = communityNext ?: return@discoverSectionItems
                            loadingMoreCommunity = true
                            scope.launch {
                                runCatching {
                                    activeHost.client.marketCommunity(
                                        query = searchQuery.trim().ifBlank { null },
                                        kind = kindQueryParam(discoverFilter),
                                        cursor = cursor,
                                    )
                                }.onSuccess { more ->
                                    communityItems = (communityItems + more.items).distinctBy { it.id }
                                    communityNext = more.next
                                }.onFailure { error = it.message }
                                loadingMoreCommunity = false
                            }
                        },
                        onRetryCatalog = { scope.launch { reloadCore(refreshRemote = true) } },
                    )
                }

                MarketTabKind.Installed -> {
                    installedSectionItems(
                        locale = locale,
                        hostName = hostUi.name,
                        agentNames = agentNames,
                        selectedFilter = installedFilter,
                        onSelectFilter = { installedFilter = it },
                        attention = attention,
                        installedPlugins = installedPlugins,
                        ownPlugins = ownPlugins,
                        settings = settings,
                        connections = connections,
                        mcpStatus = mcpStatus,
                        mcpChecks = mcpChecks,
                        mcpInsights = mcpInsights,
                        mcpToolChanges = mcpToolChanges,
                        mcpDiscovery = mcpDiscovery,
                        mcpTerminalRows = mcpTerminalRows,
                        skillsCatalog = skillsCatalog,
                        communityInstalled = communityInstalledState,
                        workflows = workflowList,
                        onCheckPluginUpdates = {
                            scope.launch {
                                runCatching {
                                    installedPlugins = activeHost.client.checkPluginUpdates()
                                    app.showToast(KettuStrings.t("Checked plugin updates"))
                                }.onFailure { error = it.message }
                            }
                        },
                        onTogglePlugin = { plugin, on ->
                            scope.launch {
                                runCatching {
                                    val updated = activeHost.client.setPluginEnabled(plugin.id, on)
                                    installedPlugins = installedPlugins.map { if (it.id == updated.id) updated else it }
                                }.onFailure { error = it.message }
                            }
                        },
                        onOpenPluginHome = { plugin -> onNavigate(AppRoute.PluginHome(activeHost.id, plugin.id)) },
                        onToggleServer = { srv, on ->
                            val updatedSrv = srv.copy(on = on)
                            scope.launch {
                                runCatching {
                                    settings = activeHost.client.editMarketServers(put = listOf(updatedSrv), kept = settings.mcp)
                                }.onFailure { error = it.message }
                            }
                        },
                        onOpenServerDetail = { srv -> onNavigate(AppRoute.McpServerDetail(activeHost.id, srv.id)) },
                        onConnectServer = { srv -> startOAuthConnect(srv.id, srv.title.ifBlank { srv.name }) },
                        onRetryBuiltinMcp = {
                            scope.launch {
                                runCatching {
                                    mcpStatus = activeHost.client.mcpRetry()
                                    app.showToast(KettuStrings.t("Retried Kettu MCP"))
                                }.onFailure { error = it.message }
                            }
                        },
                        onImportDiscoveryRow = { row ->
                            importSheetState = McpImportSheetState(
                                rows = mcpDiscovery?.servers.orEmpty(),
                                isAddMode = false,
                                givenRowId = row.id,
                            )
                        },
                        onImportAllDiscovered = {
                            importSheetState = McpImportSheetState(
                                rows = mcpDiscovery?.servers.orEmpty(),
                                isAddMode = false,
                                givenRowId = null,
                            )
                        },
                        onDismissDiscoveryNotice = { noticeId ->
                            scope.launch {
                                runCatching {
                                    activeHost.client.dismissMcpNotice(noticeId)
                                    mcpDiscovery = mcpDiscovery?.copy(notice = null)
                                }.onFailure { error = it.message }
                            }
                        },
                        onToggleTerminal = { row, on ->
                            terminalSheetAction = if (on) TerminalSheetAction.TurnOn(row) else TerminalSheetAction.TurnOff(row)
                        },
                        onOpenTerminalDrift = { row -> terminalSheetAction = TerminalSheetAction.ResolveDrift(row) },
                        onOpenTerminalBackups = { row -> terminalSheetAction = TerminalSheetAction.Backups(row) },
                        onToggleSkill = { sk, on ->
                            val next = settings.skills.map { if (it.id == sk.id) it.copy(on = on) else it }
                            scope.launch {
                                runCatching { settings = activeHost.client.setMarketSkills(next) }
                                    .onFailure { error = it.message }
                            }
                        },
                        onRemoveSkill = { sk ->
                            val next = settings.skills.filterNot { it.id == sk.id }
                            scope.launch {
                                runCatching { settings = activeHost.client.setMarketSkills(next) }
                                    .onFailure { error = it.message }
                            }
                        },
                        onToggleBuiltInSkill = { sk, on ->
                            val currentOff = settings.builtInSkillsOff.orEmpty().toMutableSet()
                            if (on) currentOff.remove(sk.name) else currentOff.add(sk.name)
                            scope.launch {
                                runCatching { settings = activeHost.client.setBuiltInSkillsOff(currentOff.sorted()) }
                                    .onFailure { error = it.message }
                            }
                        },
                        onToggleWorkflow = { wf, on ->
                            scope.launch {
                                runCatching {
                                    val updated = activeHost.client.setWorkflowEnabled(wf.id, on)
                                    workflowList = workflowList.map { if (it.id == updated.id) updated else it }
                                }.onFailure { error = it.message }
                            }
                        },
                        onOpenWorkflowDetail = { wf -> onNavigate(AppRoute.WorkflowDetail(activeHost.id, wf.id)) },
                    )
                }

                MarketTabKind.Published -> {
                    item(key = "published_section") {
                        PublishedTabContent(
                            app = app,
                            host = activeHost,
                            published = published,
                            onReload = {
                                scope.launch {
                                    published = runCatching { activeHost.client.marketPublished() }.getOrNull()
                                }
                            },
                            onSelectListing = { mineListingTarget = it },
                            onOpenPublishFolder = { path, draftId ->
                                publishFolderReq = PublishFolderRequest(initialPath = path, draftId = draftId)
                            },
                            onOpenAccountSettings = { onNavigate(AppRoute.YouPage(YouSubPage.Account)) },
                        )
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------------
    // 弹窗协调区
    // ------------------------------------------------------------------------
    if (showHostPicker) {
        MarketHostSwitchSheet(
            hosts = appState.hosts,
            selectedHostId = activeHost.id,
            onSelect = { picked -> activeHostId = picked.id },
            onDismiss = { showHostPicker = false },
        )
    }

    detailTarget?.let { target ->
        MarketDetailSheet(
            app = app,
            host = activeHost,
            target = target,
            settings = settings,
            installedPlugins = installedPlugins,
            workflows = workflowList,
            onDismiss = { detailTarget = null },
            onSettingsUpdated = { settings = it },
            onStartOAuth = { id, title ->
                detailTarget = null
                startOAuthConnect(id, title)
            },
            onOpenBundleForm = { ci, plan ->
                detailTarget = null
                bundlePlan = ci to plan
            },
            onOpenPluginPlan = { plan ->
                detailTarget = null
                pluginPlan = plan
            },
            onOpenPluginHome = { plugin ->
                detailTarget = null
                onNavigate(AppRoute.PluginHome(activeHost.id, plugin.id))
            },
            onOpenServerDetail = { srv ->
                detailTarget = null
                onNavigate(AppRoute.McpServerDetail(activeHost.id, srv.id))
            },
            onWorkflowAdded = { entry ->
                detailTarget = null
                scope.launch { reloadCore() }
                onNavigate(AppRoute.WorkflowDetail(activeHost.id, entry.id))
            },
            onMutated = { scope.launch { reloadCore() } },
            onOpenUrl = { confirmUrl = it },
        )
    }

    bundlePlan?.let { (ci, plan) ->
        BundleConfigSheet(
            host = activeHost,
            item = ci,
            plan = plan,
            currentServers = settings.mcp,
            onDismiss = {
                bundlePlan = null
                plan.token?.let { t -> scope.launch { runCatching { activeHost.client.bundleCancel(t) } } }
            },
            onInstalled = { updated ->
                bundlePlan = null
                settings = updated
                app.showToast(KettuStrings.tf("%@ installed", ci.name))
                scope.launch { reloadCore() }
            },
        )
    }

    pluginPlan?.let { plan ->
        PluginInstallPlanSheet(
            host = activeHost,
            plan = plan,
            onDismiss = {
                pluginPlan = null
                scope.launch { runCatching { activeHost.client.discardPlugin(plan.token) } }
            },
            onInstalled = { installed ->
                pluginPlan = null
                installedPlugins = installedPlugins.filterNot { it.id == installed.id } + installed
                app.showToast(KettuStrings.t("Plugin installed"))
                scope.launch { reloadCore() }
                // 装好即进入插件单一家园，便于立即完成必填设置
                onNavigate(AppRoute.PluginHome(activeHost.id, installed.id))
            },
        )
    }

    mineListingTarget?.let { listing ->
        MineListingManageSheet(
            app = app,
            host = activeHost,
            listing = listing,
            onDismiss = { mineListingTarget = null },
            onChanged = {
                mineListingTarget = null
                scope.launch { published = runCatching { activeHost.client.marketPublished() }.getOrNull() }
            },
        )
    }

    publishFolderReq?.let { req ->
        PublishFolderSheet(
            app = app,
            host = activeHost,
            account = published?.account,
            existingHandle = published?.mine?.publisher?.handle,
            initialPath = req.initialPath,
            draftId = req.draftId,
            onDismiss = { publishFolderReq = null },
            onPublished = {
                publishFolderReq = null
                scope.launch { published = runCatching { activeHost.client.marketPublished() }.getOrNull() }
            },
        )
    }

    deviceAuth?.let { auth ->
        DisposableEffect(auth.device.loginId) {
            onDispose {
                if (connections[auth.serverId] !is MarketConnection.Connected) {
                    scope.launch { runCatching { activeHost.client.cancelConnect(auth.device.loginId) } }
                }
            }
        }
        ModalBottomSheet(
            onDismissRequest = { deviceAuth = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.card,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KettuIconView(icon = KettuIcon.Github, size = 32.dp, tint = colors.ink)
                Text(text = KettuStrings.tf("Connect %@", auth.title), style = KettuType.navTitle, color = colors.ink)
                Text(
                    text = KettuStrings.t("Copy this one-time code, open the verification page, and authorize Kettu."),
                    style = KettuType.facts,
                    color = colors.ink3,
                    textAlign = TextAlign.Center,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.subtle)
                        .border(0.5.dp, colors.line, RoundedCornerShape(14.dp))
                        .clickable {
                            clipboard.setText(AnnotatedString(auth.device.userCode))
                            app.showToast(KettuStrings.t("Device code copied"))
                        }
                        .padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = auth.device.userCode,
                        style = KettuType.code.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp),
                        color = colors.ink,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    KettuButton(
                        text = KettuStrings.t("Copy code"),
                        icon = KettuIcon.Copy,
                        style = KettuButtonStyle.Subtle,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            clipboard.setText(AnnotatedString(auth.device.userCode))
                            app.showToast(KettuStrings.t("Device code copied"))
                        },
                    )
                    KettuButton(
                        text = KettuStrings.t("Open verification"),
                        icon = KettuIcon.External,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            clipboard.setText(AnnotatedString(auth.device.userCode))
                            confirmUrl = auth.device.verificationUri
                        },
                    )
                }
                // 使用 3×3 九点阵替代转圈 spinner
                MarketInlineLoading(KettuStrings.t("Waiting for authorization…"))
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showAddSheet) {
        val defaultMode = when {
            selectedTab == MarketTabKind.Discover && discoverFilter == DiscoverKindFilter.Workflows -> "workflow"
            selectedTab == MarketTabKind.Installed && installedFilter == InstalledKindFilter.Workflows -> "workflow"
            selectedTab == MarketTabKind.Discover && discoverFilter == DiscoverKindFilter.Skills -> "skill"
            selectedTab == MarketTabKind.Installed && installedFilter == InstalledKindFilter.Skills -> "skill"
            selectedTab == MarketTabKind.Discover && discoverFilter == DiscoverKindFilter.Plugins -> "plugin"
            selectedTab == MarketTabKind.Installed && installedFilter == InstalledKindFilter.Plugins -> "plugin"
            else -> "mcp"
        }
        AddMarketItemSheet(
            host = activeHost,
            defaultMode = defaultMode,
            currentServers = settings.mcp,
            onDismiss = { showAddSheet = false },
            onWorkflowAdded = { entry ->
                showAddSheet = false
                app.showToast(KettuStrings.t("Workflow added"))
                scope.launch { reloadCore() }
                onNavigate(AppRoute.WorkflowDetail(activeHost.id, entry.id))
            },
            onSettingsUpdated = { updated ->
                showAddSheet = false
                settings = updated
                app.showToast(KettuStrings.t("Added"))
                scope.launch { reloadCore() }
            },
            onMcpPreviewReady = { previewRows ->
                showAddSheet = false
                importSheetState = McpImportSheetState(rows = previewRows, isAddMode = true)
            },
            onInspectPlugin = { plan ->
                showAddSheet = false
                pluginPlan = plan
            },
        )
    }

    importSheetState?.let { state ->
        McpImportSheet(
            app = app,
            host = activeHost,
            rows = state.rows,
            isAddMode = state.isAddMode,
            givenRowId = state.givenRowId,
            keptNames = settings.mcp.map { it.name },
            agentNames = agentNames,
            onDismiss = { importSheetState = null },
            onCompleted = {
                importSheetState = null
                scope.launch { reloadCore() }
            },
        )
    }

    terminalSheetAction?.let { action ->
        McpTerminalActionSheet(
            app = app,
            host = activeHost,
            action = action,
            agentNames = agentNames,
            onDismiss = { terminalSheetAction = null },
            onCompleted = {
                terminalSheetAction = null
                scope.launch { reloadMcpManaged() }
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
