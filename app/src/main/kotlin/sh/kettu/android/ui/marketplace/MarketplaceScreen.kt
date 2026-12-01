package sh.kettu.android.ui.marketplace

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.MarketTabKind
import sh.kettu.android.app.NewSessionTarget
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuMarkdown
import sh.kettu.android.ui.common.KettuSectionHeader
import sh.kettu.android.ui.common.KettuSegmentedControl
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.android.ui.common.LinkConfirmationDialog
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.kit.client.addCommunityWorkflow
import sh.kettu.kit.client.addSkill
import sh.kettu.kit.client.addWorkflow
import sh.kettu.kit.client.applyPluginUpdate
import sh.kettu.kit.client.approveWorkflow
import sh.kettu.kit.client.bundleCancel
import sh.kettu.kit.client.bundleCommit
import sh.kettu.kit.client.bundlePrepare
import sh.kettu.kit.client.cancelConnect
import sh.kettu.kit.client.checkPluginUpdates
import sh.kettu.kit.client.communityListing
import sh.kettu.kit.client.connectServer
import sh.kettu.kit.client.declinePluginUpdate
import sh.kettu.kit.client.deleteListing
import sh.kettu.kit.client.detectSignIn
import sh.kettu.kit.client.discardPlugin
import sh.kettu.kit.client.discardPublishDraft
import sh.kettu.kit.client.disconnectServer
import sh.kettu.kit.client.inspectPlugin
import sh.kettu.kit.client.installPlugin
import sh.kettu.kit.client.marketCatalog
import sh.kettu.kit.client.marketCommunity
import sh.kettu.kit.client.marketConnections
import sh.kettu.kit.client.marketKeys
import sh.kettu.kit.client.marketPublished
import sh.kettu.kit.client.marketSearch
import sh.kettu.kit.client.marketSkills
import sh.kettu.kit.client.marketplace
import sh.kettu.kit.client.mcpStatus
import sh.kettu.kit.client.pinWorkflowStep
import sh.kettu.kit.client.plugins
import sh.kettu.kit.client.refreshWorkflow
import sh.kettu.kit.client.removeWorkflow
import sh.kettu.kit.client.rollBackPlugin
import sh.kettu.kit.client.setMarketKeys
import sh.kettu.kit.client.setMarketServers
import sh.kettu.kit.client.setMarketSkills
import sh.kettu.kit.client.setPluginEnabled
import sh.kettu.kit.client.setPluginSecret
import sh.kettu.kit.client.setPluginSetting
import sh.kettu.kit.client.setPublisher
import sh.kettu.kit.client.uninstallPlugin
import sh.kettu.kit.client.updateListing
import sh.kettu.kit.client.versionFiles
import sh.kettu.kit.client.withdrawVersion
import sh.kettu.kit.client.workflow
import sh.kettu.kit.client.workflows
import sh.kettu.kit.model.BundlePlan
import sh.kettu.kit.model.CatalogServer
import sh.kettu.kit.model.CatalogSkill
import sh.kettu.kit.model.CommunityDirectory
import sh.kettu.kit.model.CommunityIds
import sh.kettu.kit.model.CommunityItem
import sh.kettu.kit.model.CommunityListing
import sh.kettu.kit.model.ConnectStart
import sh.kettu.kit.model.InstalledKettuPlugin
import sh.kettu.kit.model.ListingChange
import sh.kettu.kit.model.ListingVisibility
import sh.kettu.kit.model.MarketCatalog
import sh.kettu.kit.model.MarketConnection
import sh.kettu.kit.model.MarketConnectionChange
import sh.kettu.kit.model.MarketPublished
import sh.kettu.kit.model.MarketServer
import sh.kettu.kit.model.MarketSettings
import sh.kettu.kit.model.MarketSkill
import sh.kettu.kit.model.MarketSkills
import sh.kettu.kit.model.MarketVersionFiles
import sh.kettu.kit.model.McpSpec
import sh.kettu.kit.model.McpStatus
import sh.kettu.kit.model.MineListing
import sh.kettu.kit.model.PluginPermission
import sh.kettu.kit.model.PluginPlan
import sh.kettu.kit.model.PluginRisk
import sh.kettu.kit.model.PluginSettingValue
import sh.kettu.kit.model.PluginSource
import sh.kettu.kit.model.PluginTag
import sh.kettu.kit.model.SkillSource
import sh.kettu.kit.model.StepBy
import sh.kettu.kit.model.StepPick
import sh.kettu.kit.model.VersionStatus
import sh.kettu.kit.model.WorkflowApproval
import sh.kettu.kit.model.WorkflowEntry
import sh.kettu.kit.model.WorkflowFile
import sh.kettu.kit.model.WorkflowOrigin
import sh.kettu.kit.model.WorkflowSource
import sh.kettu.kit.model.WorkflowStep
import java.util.Locale
import kotlin.math.roundToInt

// ============================================================================
// 1. MarketplaceScreen：Discover / Installed / Published / Workflows 完整市场页
// ============================================================================

/** Discover 页内种类过滤枚举。 */
private enum class DiscoverKindFilter { All, Plugins, Mcp, Skills, Workflows }

/** 详情 BottomSheet 承载的条目联合模型。 */
private sealed interface MarketDetailTarget {
    data class Server(val server: CatalogServer) : MarketDetailTarget
    data class Skill(val skill: CatalogSkill) : MarketDetailTarget
    data class Community(val item: CommunityItem) : MarketDetailTarget
}

/** GitHub / 远程 MCP 设备码认证弹窗状态。 */
private data class DeviceAuthSession(
    val serverId: String,
    val title: String,
    val device: ConnectStart.Device,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketplaceScreen(
    app: AppModel,
    host: HostModel,
    initialTab: MarketTabKind = MarketTabKind.Discover,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val _lang = LocalLanguageVersion.current
    val hostUi by host.state.collectAsState()
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var searchQuery by remember { mutableStateOf("") }
    var kindFilter by remember { mutableStateOf(DiscoverKindFilter.All) }

    // 市场核心数据状态
    var catalog by remember { mutableStateOf<MarketCatalog?>(null) }
    var searchResults by remember { mutableStateOf<List<CatalogServer>?>(null) }
    var skillsCatalog by remember { mutableStateOf<MarketSkills?>(null) }
    var community by remember { mutableStateOf<CommunityDirectory?>(null) }
    var communityItems by remember { mutableStateOf<List<CommunityItem>>(emptyList()) }
    var communityNext by remember { mutableStateOf<String?>(null) }
    var loadingMoreCommunity by remember { mutableStateOf(false) }

    var settings by remember { mutableStateOf(MarketSettings()) }
    var connections by remember { mutableStateOf<Map<String, MarketConnection>>(emptyMap()) }
    var keyNames by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var mcpStatus by remember { mutableStateOf<McpStatus?>(null) }
    var installedPlugins by remember { mutableStateOf<List<InstalledKettuPlugin>>(emptyList()) }
    var published by remember { mutableStateOf<MarketPublished?>(null) }
    var workflowList by remember { mutableStateOf<List<WorkflowEntry>>(emptyList()) }

    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    // 各类弹窗状态
    var detailTarget by remember { mutableStateOf<MarketDetailTarget?>(null) }
    var bundlePlan by remember { mutableStateOf<Pair<CommunityItem, BundlePlan>?>(null) }
    var pluginPlan by remember { mutableStateOf<PluginPlan?>(null) }
    var pluginConfigTarget by remember { mutableStateOf<InstalledKettuPlugin?>(null) }
    var serverKeysTarget by remember { mutableStateOf<MarketServer?>(null) }
    var mineListingTarget by remember { mutableStateOf<MineListing?>(null) }
    var deviceAuth by remember { mutableStateOf<DeviceAuthSession?>(null) }
    var showAddSheet by remember { mutableStateOf(false) }
    var confirmUrl by remember { mutableStateOf<String?>(null) }

    suspend fun reloadCore(refreshRemote: Boolean = false) {
        loading = true
        error = null
        runCatching {
            settings = runCatching { host.client.marketplace() }.getOrDefault(settings)
            connections = runCatching { host.client.marketConnections() }.getOrDefault(connections)
            keyNames = runCatching { host.client.marketKeys() }.getOrDefault(keyNames)
            mcpStatus = runCatching { host.client.mcpStatus() }.getOrNull()
            installedPlugins = runCatching { host.client.plugins() }.getOrDefault(emptyList())
            workflowList = runCatching { host.client.workflows() }.getOrDefault(emptyList())
            catalog = runCatching { host.client.marketCatalog(refresh = refreshRemote) }.getOrNull()
            skillsCatalog = runCatching { host.client.marketSkills(refresh = refreshRemote) }.getOrNull()
            val comm = runCatching {
                host.client.marketCommunity(
                    query = searchQuery.trim().ifBlank { null },
                    kind = when (kindFilter) {
                        DiscoverKindFilter.Plugins -> "agent-plugin"
                        DiscoverKindFilter.Mcp -> "mcp-server"
                        DiscoverKindFilter.Skills -> "skill"
                        DiscoverKindFilter.Workflows -> "workflow"
                        DiscoverKindFilter.All -> null
                    },
                    refresh = refreshRemote,
                )
            }.getOrNull()
            if (comm != null) {
                community = comm
                communityItems = comm.items
                communityNext = comm.next
            }
            if (selectedTab == MarketTabKind.Published || published != null) {
                published = runCatching { host.client.marketPublished() }.getOrNull()
            }
        }.onFailure { error = it.message ?: KettuStrings.t("Could not load Marketplace") }
        loading = false
    }

    LaunchedEffect(host.id) { reloadCore() }

    LaunchedEffect(selectedTab) {
        if (selectedTab == MarketTabKind.Published && published == null) {
            published = runCatching { host.client.marketPublished() }.getOrNull()
        }
    }

    // 搜索与种类筛选联动查询
    LaunchedEffect(searchQuery, kindFilter) {
        val q = searchQuery.trim()
        delay(260L)
        if (q.isNotEmpty()) {
            searchResults = runCatching { host.client.marketSearch(q).items }.getOrNull()
        } else {
            searchResults = null
        }
        val kindParam = when (kindFilter) {
            DiscoverKindFilter.Plugins -> "agent-plugin"
            DiscoverKindFilter.Mcp -> "mcp-server"
            DiscoverKindFilter.Skills -> "skill"
            DiscoverKindFilter.Workflows -> "workflow"
            DiscoverKindFilter.All -> null
        }
        runCatching { host.client.marketCommunity(query = q.ifBlank { null }, kind = kindParam) }
            .onSuccess { res ->
                community = res
                communityItems = res.items
                communityNext = res.next
            }
    }

    // 实时监听 OAuth / GitHub 设备码连接状态变更事件
    LaunchedEffect(host.id) {
        host.channel.events.collect { raw ->
            val obj = raw.payload as? JsonObject ?: return@collect
            val change = MarketConnectionChange.fromEvent(obj) ?: return@collect
            val conn = change.connection
            connections = connections + (change.serverId to conn)
            val active = deviceAuth
            if (active != null && active.serverId == change.serverId) {
                when (conn) {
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
        }
    }

    // 设备码等待期间辅助轮询，防止漏掉连接完成事件
    LaunchedEffect(deviceAuth?.device?.loginId) {
        val active = deviceAuth ?: return@LaunchedEffect
        while (isActive) {
            delay(2500L)
            val refreshed = runCatching { host.client.marketConnections() }.getOrNull() ?: continue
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
            runCatching { host.client.connectServer(serverId) }
                .onSuccess { start ->
                    when (start) {
                        is ConnectStart.Device -> {
                            deviceAuth = DeviceAuthSession(serverId = serverId, title = title, device = start)
                        }
                        is ConnectStart.Browser -> {
                            confirmUrl = start.url
                        }
                        is ConnectStart.Open -> {
                            connections = runCatching { host.client.marketConnections() }.getOrDefault(connections)
                            app.showToast(KettuStrings.tf("%@ connected", title))
                        }
                    }
                }
                .onFailure { error = it.message ?: KettuStrings.t("Could not start sign-in") }
        }
    }

    // 查找 GitHub MCP 服务器状态，用于在顶栏下方提供便捷的 GitHub 设备码认证入口
    val githubServer = remember(settings.mcp) {
        settings.mcp.firstOrNull {
            it.id.contains("github", ignoreCase = true) ||
                it.name.equals("github", ignoreCase = true) ||
                it.spec.oauthFlow == "device"
        }
    }
    val githubConnection = githubServer?.let { connections[it.id] ?: MarketConnection.Disconnected }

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

        // 顶部分段：Discover / Installed / Published / Workflows
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.app)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            KettuSegmentedControl(
                options = listOf(
                    MarketTabKind.Discover to KettuStrings.t("Discover"),
                    MarketTabKind.Installed to KettuStrings.t("Installed"),
                    MarketTabKind.Published to KettuStrings.t("Published"),
                    MarketTabKind.Workflows to KettuStrings.t("Workflows"),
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
                item { MarketBanner(text = error!!, tone = "danger") }
            }

            // GitHub / 设备码连接状态快捷横幅
            if (githubServer != null && githubConnection !is MarketConnection.Connected) {
                item {
                    KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.primaryBg) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            KettuIconView(icon = KettuIcon.Github, size = 20.dp, tint = colors.primaryInk)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = KettuStrings.tf("%@ needs sign-in", githubServer.title.ifBlank { githubServer.name }),
                                    style = KettuType.rowTitle,
                                    color = colors.ink,
                                )
                                Text(
                                    text = KettuStrings.t("Authenticate with a device code so agents can use its tools."),
                                    style = KettuType.facts,
                                    color = colors.ink2,
                                )
                            }
                            KettuButton(
                                text = KettuStrings.t("Connect"),
                                compact = true,
                                onClick = { startOAuthConnect(githubServer.id, githubServer.title.ifBlank { githubServer.name }) },
                            )
                        }
                    }
                }
            }

            when (selectedTab) {
                // ------------------------------------------------------------
                // Discover 分段
                // ------------------------------------------------------------
                MarketTabKind.Discover -> {
                    // 搜索框 + 种类过滤胶囊
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MarketSearchField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = KettuStrings.t("Search plugins, MCP servers, skills, workflows…"),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    DiscoverKindFilter.All to KettuStrings.t("All"),
                                    DiscoverKindFilter.Plugins to KettuStrings.t("Plugins"),
                                    DiscoverKindFilter.Mcp to KettuStrings.t("MCP"),
                                    DiscoverKindFilter.Skills to KettuStrings.t("Skills"),
                                    DiscoverKindFilter.Workflows to KettuStrings.t("Workflows"),
                                ).forEach { (kind, label) ->
                                    MarketFilterChip(
                                        label = label,
                                        selected = kindFilter == kind,
                                        onClick = { kindFilter = kind },
                                    )
                                }
                            }
                        }
                    }

                    if (loading && catalog == null && community == null) {
                        item { MarketLoadingCard(KettuStrings.t("Loading Marketplace…")) }
                    } else {
                        val installedServerIds = settings.mcp.map { it.id }.toSet()
                        val installedSkillIds = settings.skills.map { it.id }.toSet()
                        val installedPluginOrigins = installedPlugins.mapNotNull { it.origin }.toSet()

                        // Featured 横向精选区（无搜索词且在 All / Mcp 视图下显示）
                        val featuredServers = catalog?.sections
                            ?.firstOrNull { it.id.equals("featured", ignoreCase = true) }
                            ?.items.orEmpty()
                        if (searchQuery.isBlank() && featuredServers.isNotEmpty() &&
                            (kindFilter == DiscoverKindFilter.All || kindFilter == DiscoverKindFilter.Mcp)
                        ) {
                            item {
                                KettuSectionHeader(title = KettuStrings.t("Featured"), count = featuredServers.size)
                                Spacer(Modifier.height(6.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(featuredServers, key = { it.id }) { srv ->
                                        val kept = srv.id in installedServerIds
                                        KettuCard(
                                            modifier = Modifier
                                                .width(220.dp)
                                                .clickable { detailTarget = MarketDetailTarget.Server(srv) },
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                KettuTag(
                                                    text = if (srv.official) KettuStrings.t("Official") else "MCP",
                                                    color = colors.primaryInk,
                                                    background = colors.primaryBg,
                                                )
                                                if (kept) {
                                                    KettuTag(
                                                        text = KettuStrings.t("Installed"),
                                                        color = colors.success,
                                                        background = colors.successTint,
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                text = srv.title,
                                                style = KettuType.rowTitle,
                                                color = colors.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Spacer(Modifier.height(3.dp))
                                            Text(
                                                text = srv.description.ifBlank { srv.publisher },
                                                style = KettuType.facts,
                                                color = colors.ink3,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Directory：MCP 服务器目录（支持搜索结果覆盖）
                        if (kindFilter == DiscoverKindFilter.All || kindFilter == DiscoverKindFilter.Mcp) {
                            val dirServers = searchResults ?: catalog?.sections.orEmpty()
                                .filterNot { it.id.equals("featured", ignoreCase = true) }
                                .flatMap { it.items }
                                .distinctBy { it.id }
                            if (dirServers.isNotEmpty()) {
                                item {
                                    KettuSectionHeader(title = KettuStrings.t("MCP Directory"), count = dirServers.size)
                                    Spacer(Modifier.height(4.dp))
                                    KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                        dirServers.take(25).forEachIndexed { idx, srv ->
                                            if (idx > 0) MarketCardDivider()
                                            val kept = srv.id in installedServerIds
                                            MarketRowItem(
                                                title = srv.title,
                                                subtitle = srv.description.ifBlank { srv.publisher },
                                                icon = KettuIcon.Mcp,
                                                tag = if (kept) KettuStrings.t("Installed") else if (srv.official) KettuStrings.t("Official") else null,
                                                tagPositive = kept,
                                                onClick = { detailTarget = MarketDetailTarget.Server(srv) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Directory：Skills 目录
                        if (kindFilter == DiscoverKindFilter.All || kindFilter == DiscoverKindFilter.Skills) {
                            val q = searchQuery.trim()
                            val dirSkills = skillsCatalog?.catalog.orEmpty().filter { s ->
                                q.isEmpty() || s.name.contains(q, ignoreCase = true) ||
                                    s.description.contains(q, ignoreCase = true) ||
                                    s.publisher.contains(q, ignoreCase = true)
                            }
                            if (dirSkills.isNotEmpty()) {
                                item {
                                    KettuSectionHeader(title = KettuStrings.t("Skills Directory"), count = dirSkills.size)
                                    Spacer(Modifier.height(4.dp))
                                    KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                        dirSkills.take(25).forEachIndexed { idx, sk ->
                                            if (idx > 0) MarketCardDivider()
                                            val kept = sk.id in installedSkillIds
                                            MarketRowItem(
                                                title = sk.name,
                                                subtitle = sk.description.ifBlank { sk.publisher },
                                                icon = KettuIcon.Sparkles,
                                                tag = if (kept) KettuStrings.t("Installed") else if (sk.official) KettuStrings.t("Official") else null,
                                                tagPositive = kept,
                                                onClick = { detailTarget = MarketDetailTarget.Skill(sk) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Community 社区目录（支持分页加载）
                        item {
                            KettuSectionHeader(title = KettuStrings.t("Community"), count = communityItems.size)
                            Spacer(Modifier.height(4.dp))
                            if (communityItems.isEmpty()) {
                                KettuCard(modifier = Modifier.fillMaxWidth()) {
                                    SelectionContainer {
                                        Text(
                                            text = community?.error ?: KettuStrings.t("No community listings match this filter."),
                                            style = KettuType.facts,
                                            color = colors.ink3,
                                        )
                                    }
                                }
                            } else {
                                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                    communityItems.forEachIndexed { idx, ci ->
                                        if (idx > 0) MarketCardDivider()
                                        val kept = CommunityIds.kept(ci.id) in installedServerIds ||
                                            CommunityIds.kept(ci.id) in installedSkillIds ||
                                            ci.id in installedPluginOrigins
                                        val icon = when (ci.kind) {
                                            "workflow" -> KettuIcon.Workflow
                                            "skill" -> KettuIcon.Sparkles
                                            "mcp-server" -> KettuIcon.Mcp
                                            else -> KettuIcon.Puzzle
                                        }
                                        val meta = buildList {
                                            add("@${ci.handle}")
                                            add(kindLabel(ci.kind))
                                            ci.version?.let { add("v$it") }
                                            ci.installs?.takeIf { it > 0 }?.let { add("$it installs") }
                                        }.joinToString(" · ")
                                        MarketRowItem(
                                            title = ci.name,
                                            subtitle = if (ci.description.isNotBlank()) "${ci.description}\n$meta" else meta,
                                            icon = icon,
                                            tag = if (kept) KettuStrings.t("Installed") else if (ci.official == true) KettuStrings.t("Official") else null,
                                            tagPositive = kept,
                                            onClick = { detailTarget = MarketDetailTarget.Community(ci) },
                                        )
                                    }
                                }
                                if (!communityNext.isNullOrBlank()) {
                                    Spacer(Modifier.height(10.dp))
                                    KettuButton(
                                        text = if (loadingMoreCommunity) KettuStrings.t("Loading more…") else KettuStrings.t("Load more"),
                                        style = KettuButtonStyle.Subtle,
                                        enabled = !loadingMoreCommunity,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            val cursor = communityNext ?: return@KettuButton
                                            loadingMoreCommunity = true
                                            scope.launch {
                                                runCatching {
                                                    host.client.marketCommunity(
                                                        query = searchQuery.trim().ifBlank { null },
                                                        kind = when (kindFilter) {
                                                            DiscoverKindFilter.Plugins -> "agent-plugin"
                                                            DiscoverKindFilter.Mcp -> "mcp-server"
                                                            DiscoverKindFilter.Skills -> "skill"
                                                            DiscoverKindFilter.Workflows -> "workflow"
                                                            DiscoverKindFilter.All -> null
                                                        },
                                                        cursor = cursor,
                                                    )
                                                }.onSuccess { more ->
                                                    communityItems = (communityItems + more.items).distinctBy { it.id }
                                                    communityNext = more.next
                                                }.onFailure { error = it.message }
                                                loadingMoreCommunity = false
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // ------------------------------------------------------------
                // Installed 分段（Plugins / MCP Servers / Skills / 内置工具状态）
                // ------------------------------------------------------------
                MarketTabKind.Installed -> {
                    // 1. Plugins
                    item {
                        KettuSectionHeader(
                            title = KettuStrings.t("Plugins"),
                            count = installedPlugins.size,
                            trailing = {
                                KettuButton(
                                    text = KettuStrings.t("Check updates"),
                                    style = KettuButtonStyle.Ghost,
                                    compact = true,
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                installedPlugins = host.client.checkPluginUpdates()
                                                app.showToast(KettuStrings.t("Checked plugin updates"))
                                            }.onFailure { error = it.message }
                                        }
                                    },
                                )
                            },
                        )
                        Spacer(Modifier.height(4.dp))
                        if (installedPlugins.isEmpty()) {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = KettuStrings.t("No Kettu plugins installed on this computer."),
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                installedPlugins.forEach { plugin ->
                                    val locale = if (KettuStrings.isChinese()) "zh-CN" else "en"
                                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(colors.primaryBg),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                KettuIconView(icon = KettuIcon.Puzzle, size = 18.dp, tint = colors.primaryInk)
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = plugin.contents.shownTitle(locale),
                                                    style = KettuType.rowTitle,
                                                    color = colors.ink,
                                                )
                                                val meta = buildList {
                                                    plugin.contents.version?.let { add("v$it") }
                                                    plugin.scriptState?.let { add(it) }
                                                    add("${plugin.contents.itemCount} items")
                                                }.joinToString(" · ")
                                                Text(text = meta, style = KettuType.facts, color = colors.ink3)
                                            }
                                            KettuSwitch(
                                                checked = plugin.enabled,
                                                onCheckedChange = { on ->
                                                    scope.launch {
                                                        runCatching {
                                                            val updated = host.client.setPluginEnabled(plugin.id, on)
                                                            installedPlugins = installedPlugins.map { if (it.id == updated.id) updated else it }
                                                        }.onFailure { error = it.message }
                                                    }
                                                },
                                            )
                                        }

                                        plugin.held?.let { held ->
                                            Spacer(Modifier.height(8.dp))
                                            MarketBanner(
                                                text = KettuStrings.tf("Update %@ paused for permission review", held.version ?: held.revision.take(7)),
                                                tone = "warn",
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                KettuButton(
                                                    text = KettuStrings.t("Apply update"),
                                                    compact = true,
                                                    onClick = {
                                                        scope.launch {
                                                            runCatching {
                                                                val updated = host.client.applyPluginUpdate(plugin.id)
                                                                installedPlugins = installedPlugins.map { if (it.id == updated.id) updated else it }
                                                                app.showToast(KettuStrings.t("Plugin updated"))
                                                            }.onFailure { error = it.message }
                                                        }
                                                    },
                                                )
                                                KettuButton(
                                                    text = KettuStrings.t("Decline"),
                                                    style = KettuButtonStyle.Subtle,
                                                    compact = true,
                                                    onClick = {
                                                        scope.launch {
                                                            runCatching {
                                                                val updated = host.client.declinePluginUpdate(plugin.id)
                                                                installedPlugins = installedPlugins.map { if (it.id == updated.id) updated else it }
                                                            }.onFailure { error = it.message }
                                                        }
                                                    },
                                                )
                                            }
                                        }

                                        Spacer(Modifier.height(10.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (plugin.contents.settings.isNotEmpty()) {
                                                KettuButton(
                                                    text = KettuStrings.t("Configure"),
                                                    icon = KettuIcon.Settings,
                                                    style = KettuButtonStyle.Subtle,
                                                    compact = true,
                                                    onClick = { pluginConfigTarget = plugin },
                                                )
                                            }
                                            if (plugin.previous != null) {
                                                KettuButton(
                                                    text = KettuStrings.t("Roll back"),
                                                    style = KettuButtonStyle.Subtle,
                                                    compact = true,
                                                    onClick = {
                                                        scope.launch {
                                                            runCatching {
                                                                val updated = host.client.rollBackPlugin(plugin.id)
                                                                installedPlugins = installedPlugins.map { if (it.id == updated.id) updated else it }
                                                                app.showToast(KettuStrings.t("Rolled back"))
                                                            }.onFailure { error = it.message }
                                                        }
                                                    },
                                                )
                                            }
                                            Spacer(Modifier.weight(1f))
                                            KettuButton(
                                                text = KettuStrings.t("Uninstall"),
                                                style = KettuButtonStyle.Danger,
                                                compact = true,
                                                onClick = {
                                                    scope.launch {
                                                        runCatching {
                                                            host.client.uninstallPlugin(plugin.id)
                                                            installedPlugins = installedPlugins.filterNot { it.id == plugin.id }
                                                            app.showToast(KettuStrings.t("Plugin uninstalled"))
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

                    // 2. Installed MCP Servers
                    item {
                        KettuSectionHeader(title = KettuStrings.t("MCP Servers"), count = settings.mcp.size)
                        Spacer(Modifier.height(4.dp))
                        if (settings.mcp.isEmpty()) {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = KettuStrings.t("No MCP servers installed yet."),
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                settings.mcp.forEach { srv ->
                                    val conn = connections[srv.id]
                                    val hasInputs = srv.spec.inputs.isNotEmpty()
                                    val isOauth = srv.spec.oauthFlow != null
                                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(colors.subtle),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                KettuIconView(icon = KettuIcon.Mcp, size = 18.dp, tint = colors.ink2)
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = srv.title.ifBlank { srv.name },
                                                    style = KettuType.rowTitle,
                                                    color = colors.ink,
                                                )
                                                Text(
                                                    text = srv.spec.runs,
                                                    style = KettuType.code.copy(fontSize = 11.sp),
                                                    color = colors.ink3,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            KettuSwitch(
                                                checked = srv.on,
                                                onCheckedChange = { on ->
                                                    val next = settings.mcp.map { if (it.id == srv.id) it.copy(on = on) else it }
                                                    scope.launch {
                                                        runCatching { settings = host.client.setMarketServers(next) }
                                                            .onFailure { error = it.message }
                                                    }
                                                },
                                            )
                                        }

                                        Spacer(Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (isOauth) {
                                                when (conn) {
                                                    is MarketConnection.Connected -> {
                                                        KettuTag(
                                                            text = conn.account ?: KettuStrings.t("Connected"),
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
                                                                        host.client.disconnectServer(srv.id)
                                                                        connections = connections + (srv.id to MarketConnection.Disconnected)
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
                                                            onClick = { startOAuthConnect(srv.id, srv.title.ifBlank { srv.name }) },
                                                        )
                                                    }
                                                }
                                            }
                                            if (hasInputs) {
                                                val configuredCount = keyNames[srv.id]?.size ?: 0
                                                KettuButton(
                                                    text = KettuStrings.tf("Keys (%lld)", configuredCount),
                                                    icon = KettuIcon.Key,
                                                    style = KettuButtonStyle.Subtle,
                                                    compact = true,
                                                    onClick = { serverKeysTarget = srv },
                                                )
                                            }
                                            Spacer(Modifier.weight(1f))
                                            KettuButton(
                                                text = KettuStrings.t("Remove"),
                                                style = KettuButtonStyle.Danger,
                                                compact = true,
                                                onClick = {
                                                    val kept = settings.mcp.filterNot { it.id == srv.id }
                                                    scope.launch {
                                                        runCatching {
                                                            settings = host.client.setMarketServers(kept)
                                                            app.showToast(KettuStrings.t("Server removed"))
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

                    // 3. Installed Skills
                    item {
                        KettuSectionHeader(title = KettuStrings.t("Skills"), count = settings.skills.size)
                        Spacer(Modifier.height(4.dp))
                        if (settings.skills.isEmpty()) {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = KettuStrings.t("No Marketplace skills installed yet."),
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                            }
                        } else {
                            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                settings.skills.forEachIndexed { idx, sk ->
                                    if (idx > 0) MarketCardDivider()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(text = sk.name, style = KettuType.rowTitle, color = colors.ink)
                                            if (sk.description.isNotBlank()) {
                                                Text(
                                                    text = sk.description,
                                                    style = KettuType.facts,
                                                    color = colors.ink3,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        KettuSwitch(
                                            checked = sk.on,
                                            onCheckedChange = { on ->
                                                val next = settings.skills.map { if (it.id == sk.id) it.copy(on = on) else it }
                                                scope.launch {
                                                    runCatching { settings = host.client.setMarketSkills(next) }
                                                        .onFailure { error = it.message }
                                                }
                                            },
                                        )
                                        MarketIconButton(
                                            icon = KettuIcon.Trash,
                                            tint = colors.dangerStrong,
                                            onClick = {
                                                val kept = settings.skills.filterNot { it.id == sk.id }
                                                scope.launch {
                                                    runCatching { settings = host.client.setMarketSkills(kept) }
                                                        .onFailure { error = it.message }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. 运行时 MCP 状态概览
                    mcpStatus?.servers?.takeIf { it.isNotEmpty() }?.let { runtimeServers ->
                        item {
                            KettuSectionHeader(title = KettuStrings.t("Host MCP runtime"), count = runtimeServers.size)
                            Spacer(Modifier.height(4.dp))
                            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                runtimeServers.forEachIndexed { idx, srv ->
                                    if (idx > 0) MarketCardDivider()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(text = srv.title.ifBlank { srv.name }, style = KettuType.rowTitle, color = colors.ink)
                                            if (srv.error != null) {
                                                SelectionContainer {
                                                    Text(
                                                        text = srv.error!!,
                                                        style = KettuType.facts,
                                                        color = colors.dangerStrong,
                                                    )
                                                }
                                            } else {
                                                Text(
                                                    text = KettuStrings.tf("%lld tools exposed", srv.tools.size),
                                                    style = KettuType.facts,
                                                    color = colors.ink3,
                                                )
                                            }
                                        }
                                        KettuTag(
                                            text = if (srv.running) KettuStrings.t("Running") else KettuStrings.t("Idle"),
                                            color = if (srv.running) colors.success else colors.ink3,
                                            background = if (srv.running) colors.successTint else colors.subtle,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ------------------------------------------------------------
                // Published 分段（我发布的条目、Handle、配额与草稿管理）
                // ------------------------------------------------------------
                MarketTabKind.Published -> {
                    item {
                        PublishedTabContent(
                            app = app,
                            host = host,
                            published = published,
                            onReload = {
                                scope.launch {
                                    published = runCatching { host.client.marketPublished() }.getOrNull()
                                }
                            },
                            onSelectListing = { mineListingTarget = it },
                        )
                    }
                }

                // ------------------------------------------------------------
                // Workflows 分段（主机 Workflow 库，点进 WorkflowDetail）
                // ------------------------------------------------------------
                MarketTabKind.Workflows -> {
                    item {
                        KettuSectionHeader(title = KettuStrings.t("Host workflows"), count = workflowList.size)
                        Spacer(Modifier.height(4.dp))
                        if (workflowList.isEmpty()) {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = KettuStrings.t("No workflows on this computer yet. Tap + to add one by URL or paste YAML."),
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                            }
                        } else {
                            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                workflowList.forEachIndexed { idx, wf ->
                                    if (idx > 0) MarketCardDivider()
                                    val stepCount = wf.workflow?.steps?.size ?: 0
                                    val approvalTag = when (wf.approval) {
                                        WorkflowApproval.OFFICIAL -> KettuStrings.t("Official")
                                        WorkflowApproval.APPROVED -> KettuStrings.t("Approved")
                                        WorkflowApproval.PENDING -> KettuStrings.t("Needs approval")
                                        WorkflowApproval.CHANGED -> KettuStrings.t("Changed")
                                        WorkflowApproval.UNKNOWN -> null
                                    }
                                    val sub = buildList {
                                        if (stepCount > 0) add(KettuStrings.tf("%lld steps", stepCount))
                                        wf.workflow?.description?.takeIf { it.isNotBlank() }?.let { add(it) }
                                        if (wf.problems.isNotEmpty()) add(KettuStrings.tf("%lld issues", wf.problems.size))
                                    }.joinToString(" · ")
                                    MarketRowItem(
                                        title = wf.name,
                                        subtitle = sub,
                                        icon = KettuIcon.Workflow,
                                        tag = approvalTag,
                                        tagPositive = wf.usable,
                                        onClick = { onNavigate(AppRoute.WorkflowDetail(host.id, wf.id)) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------------
    // 弹窗 1：条目详情 BottomSheet（CatalogServer / CatalogSkill / CommunityItem）
    // ------------------------------------------------------------------------
    detailTarget?.let { target ->
        MarketDetailSheet(
            app = app,
            host = host,
            target = target,
            settings = settings,
            installedPlugins = installedPlugins,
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
            onWorkflowAdded = { entry ->
                detailTarget = null
                scope.launch { reloadCore() }
                onNavigate(AppRoute.WorkflowDetail(host.id, entry.id))
            },
            onMutated = { scope.launch { reloadCore() } },
            onOpenUrl = { confirmUrl = it },
        )
    }

    // ------------------------------------------------------------------------
    // 弹窗 2：.mcpb 参数配置表单（bundlePrepare -> bundleCommit）
    // ------------------------------------------------------------------------
    bundlePlan?.let { (ci, plan) ->
        BundleConfigSheet(
            host = host,
            item = ci,
            plan = plan,
            currentServers = settings.mcp,
            onDismiss = {
                bundlePlan = null
                plan.token?.let { t -> scope.launch { runCatching { host.client.bundleCancel(t) } } }
            },
            onInstalled = { updated ->
                bundlePlan = null
                settings = updated
                app.showToast(KettuStrings.tf("%@ installed", ci.name))
                scope.launch { reloadCore() }
            },
        )
    }

    // ------------------------------------------------------------------------
    // 弹窗 3：插件权限审计安装确认（inspectPlugin -> installPlugin）
    // ------------------------------------------------------------------------
    pluginPlan?.let { plan ->
        PluginInstallPlanSheet(
            host = host,
            plan = plan,
            onDismiss = {
                pluginPlan = null
                scope.launch { runCatching { host.client.discardPlugin(plan.token) } }
            },
            onInstalled = { installed ->
                pluginPlan = null
                installedPlugins = (installedPlugins.filterNot { it.id == installed.id }) + installed
                app.showToast(KettuStrings.t("Plugin installed"))
                scope.launch { reloadCore() }
            },
        )
    }

    // ------------------------------------------------------------------------
    // 弹窗 4：已安装插件设置编辑 Sheet
    // ------------------------------------------------------------------------
    pluginConfigTarget?.let { plugin ->
        PluginConfigSheet(
            host = host,
            plugin = plugin,
            onDismiss = { pluginConfigTarget = null },
            onUpdated = { updated ->
                installedPlugins = installedPlugins.map { if (it.id == updated.id) updated else it }
                pluginConfigTarget = updated
                app.showToast(KettuStrings.t("Settings saved"))
            },
        )
    }

    // ------------------------------------------------------------------------
    // 弹窗 5：已安装 MCP Server Keys 配置 Sheet
    // ------------------------------------------------------------------------
    serverKeysTarget?.let { srv ->
        ServerKeysSheet(
            host = host,
            server = srv,
            setKeys = keyNames[srv.id].orEmpty().toSet(),
            onDismiss = { serverKeysTarget = null },
            onSaved = { updatedKeys ->
                keyNames = updatedKeys
                serverKeysTarget = null
                app.showToast(KettuStrings.t("Keys saved"))
            },
        )
    }

    // ------------------------------------------------------------------------
    // 弹窗 6：我发布的条目管理 Sheet
    // ------------------------------------------------------------------------
    mineListingTarget?.let { listing ->
        MineListingManageSheet(
            app = app,
            host = host,
            listing = listing,
            onDismiss = { mineListingTarget = null },
            onChanged = {
                mineListingTarget = null
                scope.launch { published = runCatching { host.client.marketPublished() }.getOrNull() }
            },
        )
    }

    // ------------------------------------------------------------------------
    // 弹窗 7：GitHub / OAuth 设备码认证 Sheet（8 位大字 userCode + 跳转）
    // ------------------------------------------------------------------------
    deviceAuth?.let { auth ->
        DisposableEffect(auth.device.loginId) {
            onDispose {
                // 若非已连接而关闭弹窗则取消本次登录
                if (connections[auth.serverId] !is MarketConnection.Connected) {
                    scope.launch { runCatching { host.client.cancelConnect(auth.device.loginId) } }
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
                Text(
                    text = KettuStrings.tf("Connect %@", auth.title),
                    style = KettuType.navTitle,
                    color = colors.ink,
                )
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.control)
                    Text(
                        text = KettuStrings.t("Waiting for authorization…"),
                        style = KettuType.facts,
                        color = colors.ink3,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // ------------------------------------------------------------------------
    // 弹窗 8：右上角 `+` 添加自定义 Workflow / MCP / Skill / Plugin
    // ------------------------------------------------------------------------
    if (showAddSheet) {
        AddMarketItemSheet(
            host = host,
            defaultMode = if (selectedTab == MarketTabKind.Workflows) "workflow" else "mcp",
            currentServers = settings.mcp,
            onDismiss = { showAddSheet = false },
            onWorkflowAdded = { entry ->
                showAddSheet = false
                app.showToast(KettuStrings.t("Workflow added"))
                scope.launch { reloadCore() }
                onNavigate(AppRoute.WorkflowDetail(host.id, entry.id))
            },
            onSettingsUpdated = { updated ->
                showAddSheet = false
                settings = updated
                app.showToast(KettuStrings.t("Added"))
                scope.launch { reloadCore() }
            },
            onInspectPlugin = { plan ->
                showAddSheet = false
                pluginPlan = plan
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

// ============================================================================
// Published 分段内容与管理 Sheet
// ============================================================================

@Composable
private fun PublishedTabContent(
    app: AppModel,
    host: HostModel,
    published: MarketPublished?,
    onReload: () -> Unit,
    onSelectListing: (MineListing) -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    var handleDraft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!error.isNullOrBlank()) MarketBanner(text = error!!, tone = "danger")

        if (published == null) {
            MarketLoadingCard(KettuStrings.t("Loading published listings…"))
            return
        }

        if (published.account == null) {
            KettuCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = KettuStrings.t("Sign in to your Kettu account on this computer to publish skills, workflows, plugins, or MCP servers."),
                    style = KettuType.body,
                    color = colors.ink2,
                )
            }
            return
        }

        val mine = published.mine
        // 发布者 Handle 与配额卡
        KettuCard(modifier = Modifier.fillMaxWidth()) {
            val pub = mine?.publisher
            if (pub == null) {
                Text(text = KettuStrings.t("Choose your publisher handle"), style = KettuType.rowTitle, color = colors.ink)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MarketTextField(
                        value = handleDraft,
                        onValueChange = { handleDraft = it },
                        placeholder = "your-handle",
                        mono = true,
                        modifier = Modifier.weight(1f),
                    )
                    KettuButton(
                        text = KettuStrings.t("Claim"),
                        compact = true,
                        enabled = !busy && handleDraft.trim().length >= 2,
                        onClick = {
                            busy = true
                            error = null
                            scope.launch {
                                runCatching {
                                    host.client.setPublisher(handleDraft.trim())
                                    app.showToast(KettuStrings.t("Publisher handle saved"))
                                    onReload()
                                }.onFailure { error = it.message }
                                busy = false
                            }
                        },
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(text = "@${pub.handle}", style = KettuType.rowTitle, color = colors.ink)
                        Text(text = published.account!!.email, style = KettuType.facts, color = colors.ink3)
                    }
                    KettuTag(
                        text = KettuStrings.tf("%lld listings", mine.listings.size),
                        color = colors.primaryInk,
                        background = colors.primaryBg,
                    )
                }
                if (mine.storage.limit > 0) {
                    val ratio = (mine.storage.bytes.toFloat() / mine.storage.limit.toFloat()).coerceIn(0f, 1f)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = KettuStrings.tf("Storage: %@ / %@", formatMarketBytes(mine.storage.bytes), formatMarketBytes(mine.storage.limit)),
                        style = KettuType.facts,
                        color = colors.ink3,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.line),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(ratio)
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.control),
                        )
                    }
                }
            }
        }

        // 草稿与被拒记录
        if (published.drafts.isNotEmpty()) {
            KettuSectionHeader(title = KettuStrings.t("Drafts"), count = published.drafts.size)
            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                published.drafts.forEachIndexed { idx, draft ->
                    if (idx > 0) MarketCardDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = draft.manifest.name, style = KettuType.rowTitle, color = colors.ink)
                            if (draft.error != null) {
                                SelectionContainer {
                                    Text(
                                        text = draft.error!!,
                                        style = KettuType.facts,
                                        color = if (draft.refused) colors.dangerStrong else colors.ink3,
                                        maxLines = 2,
                                    )
                                }
                            } else {
                                Text(
                                    text = "${kindLabel(draft.manifest.kind)} · v${draft.manifest.version}",
                                    style = KettuType.facts,
                                    color = if (draft.refused) colors.dangerStrong else colors.ink3,
                                    maxLines = 2,
                                )
                            }
                        }
                        KettuButton(
                            text = KettuStrings.t("Discard"),
                            style = KettuButtonStyle.Danger,
                            compact = true,
                            onClick = {
                                scope.launch {
                                    runCatching {
                                        host.client.discardPublishDraft(draft.id)
                                        onReload()
                                    }.onFailure { error = it.message }
                                }
                            },
                        )
                    }
                }
            }
        }

        // 已发布条目清单
        val listings = mine?.listings.orEmpty()
        KettuSectionHeader(title = KettuStrings.t("Your listings"), count = listings.size)
        if (listings.isEmpty()) {
            KettuCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = KettuStrings.t("Nothing published yet."),
                    style = KettuType.facts,
                    color = colors.ink3,
                )
            }
        } else {
            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                listings.forEachIndexed { idx, listing ->
                    if (idx > 0) MarketCardDivider()
                    val sub = buildList {
                        add(kindLabel(listing.kind))
                        listing.current?.let { add("v$it") }
                        add(visibilityLabel(listing.visibility))
                        if (listing.installs.total > 0) add("${listing.installs.total} installs")
                    }.joinToString(" · ")
                    MarketRowItem(
                        title = listing.name,
                        subtitle = sub,
                        icon = KettuIcon.Upload,
                        tag = when {
                            listing.takenDown != null -> KettuStrings.t("Taken down")
                            listing.reviewVersions.isNotEmpty() -> KettuStrings.t("In review")
                            else -> null
                        },
                        tagPositive = false,
                        onClick = { onSelectListing(listing) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MineListingManageSheet(
    app: AppModel,
    host: HostModel,
    listing: MineListing,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    var nameDraft by remember(listing.id) { mutableStateOf(listing.name) }
    var descDraft by remember(listing.id) { mutableStateOf(listing.description) }
    var visibility by remember(listing.id) { mutableStateOf(listing.visibility) }
    var inspectedFiles by remember { mutableStateOf<Pair<String, MarketVersionFiles>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = listing.name, style = KettuType.navTitle, color = colors.ink)
            Text(
                text = KettuStrings.tf(
                    "@%@/%@ · %lld total (%lld this week)",
                    listing.handle,
                    listing.slug,
                    listing.installs.total,
                    listing.installs.week,
                ),
                style = KettuType.facts,
                color = colors.ink3,
            )

            MarketTextField(value = nameDraft, onValueChange = { nameDraft = it }, placeholder = KettuStrings.t("Name"))
            MarketTextField(
                value = descDraft,
                onValueChange = { descDraft = it },
                placeholder = KettuStrings.t("Description"),
                singleLine = false,
                minLines = 2,
            )
            KettuSegmentedControl(
                options = listOf(
                    ListingVisibility.EVERYONE to KettuStrings.t("Public"),
                    ListingVisibility.UNLISTED to KettuStrings.t("Unlisted"),
                    ListingVisibility.ONLY_ME to KettuStrings.t("Private"),
                ),
                selected = visibility,
                onSelect = { visibility = it },
                modifier = Modifier.fillMaxWidth(),
            )

            if (!error.isNullOrBlank()) MarketBanner(text = error!!, tone = "danger")

            KettuButton(
                text = if (busy) KettuStrings.t("Saving…") else KettuStrings.t("Save changes"),
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val change = ListingChange(
                        name = nameDraft.trim().takeIf { it != listing.name && it.isNotEmpty() },
                        description = descDraft.trim().takeIf { it != listing.description },
                        visibility = visibility.takeIf { it != listing.visibility },
                    )
                    if (change.isEmpty) {
                        onDismiss()
                        return@KettuButton
                    }
                    busy = true
                    scope.launch {
                        runCatching {
                            host.client.updateListing(listing.id, change)
                            app.showToast(KettuStrings.t("Listing updated"))
                            onChanged()
                        }.onFailure { error = it.message }
                        busy = false
                    }
                },
            )

            // 版本清单与文件查看/撤回
            Text(text = KettuStrings.t("Versions"), style = KettuType.section, color = colors.ink3)
            listing.versions.forEach { ver ->
                KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.subtle) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "v${ver.version} · ${ver.status.rawValue}", style = KettuType.rowTitle, color = colors.ink)
                            Text(
                                text = KettuStrings.tf("%lld files · %@", ver.files, formatMarketBytes(ver.bytes)),
                                style = KettuType.facts,
                                color = colors.ink3,
                            )
                            ver.effectiveRefusal?.let { ref ->
                                SelectionContainer {
                                    Text(text = ref.reason, style = KettuType.facts, color = colors.dangerStrong)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            KettuButton(
                                text = KettuStrings.t("Files"),
                                style = KettuButtonStyle.Ghost,
                                compact = true,
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            inspectedFiles = ver.version to host.client.versionFiles(listing.id, ver.version)
                                        }.onFailure { error = it.message }
                                    }
                                },
                            )
                            if (ver.status == VersionStatus.LIVE) {
                                KettuButton(
                                    text = KettuStrings.t("Withdraw"),
                                    style = KettuButtonStyle.Danger,
                                    compact = true,
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                host.client.withdrawVersion(listing.id, ver.version)
                                                app.showToast(KettuStrings.t("Version withdrawn"))
                                                onChanged()
                                            }.onFailure { error = it.message }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            inspectedFiles?.let { (v, vf) ->
                KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.codeBlock) {
                    Text(text = KettuStrings.tf("Files in v%@", v), style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold), color = colors.ink)
                    Spacer(Modifier.height(4.dp))
                    vf.files.forEach { f ->
                        Text(text = "${f.path} (${formatMarketBytes(f.size)})", style = KettuType.code, color = colors.ink2)
                    }
                }
            }

            KettuButton(
                text = KettuStrings.t("Delete listing"),
                icon = KettuIcon.Trash,
                style = KettuButtonStyle.Danger,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                onClick = { confirmDelete = true },
            )
            Spacer(Modifier.height(10.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = colors.card,
            title = { Text(KettuStrings.tf("Delete %@?", listing.name), style = KettuType.navTitle, color = colors.ink) },
            text = { Text(KettuStrings.t("All published versions will be permanently removed from Marketplace."), style = KettuType.facts, color = colors.ink2) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        scope.launch {
                            runCatching {
                                host.client.deleteListing(listing.id)
                                app.showToast(KettuStrings.t("Listing deleted"))
                                onChanged()
                            }.onFailure { error = it.message }
                        }
                    },
                ) { Text(KettuStrings.t("Delete"), color = colors.dangerStrong) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(KettuStrings.t("Cancel"), color = colors.ink2) }
            },
        )
    }
}

// ============================================================================
// 条目详情 BottomSheet / .mcpb 表单 / 插件权限审查 / 密钥与自定义添加 Sheet
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarketDetailSheet(
    app: AppModel,
    host: HostModel,
    target: MarketDetailTarget,
    settings: MarketSettings,
    installedPlugins: List<InstalledKettuPlugin>,
    onDismiss: () -> Unit,
    onSettingsUpdated: (MarketSettings) -> Unit,
    onStartOAuth: (serverId: String, title: String) -> Unit,
    onOpenBundleForm: (CommunityItem, BundlePlan) -> Unit,
    onOpenPluginPlan: (PluginPlan) -> Unit,
    onWorkflowAdded: (WorkflowEntry) -> Unit,
    onMutated: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    var communityDetail by remember(target) { mutableStateOf<CommunityListing?>(null) }
    var loadingDetail by remember(target) { mutableStateOf(target is MarketDetailTarget.Community) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val keyInputs = remember(target) { mutableStateMapOf<String, String>() }

    LaunchedEffect(target) {
        if (target is MarketDetailTarget.Community) {
            loadingDetail = true
            communityDetail = runCatching { host.client.communityListing(target.item.id) }.getOrNull()
            loadingDetail = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!error.isNullOrBlank()) MarketBanner(text = error!!, tone = "danger")

            when (target) {
                is MarketDetailTarget.Server -> {
                    val srv = target.server
                    val installed = settings.mcp.firstOrNull { it.id == srv.id }
                    Text(text = srv.title, style = KettuType.navTitle, color = colors.ink)
                    Text(
                        text = buildList {
                            add(srv.publisher)
                            if (srv.version.isNotBlank()) add("v${srv.version}")
                            if (srv.official) add(KettuStrings.t("Official"))
                        }.joinToString(" · "),
                        style = KettuType.facts,
                        color = colors.ink3,
                    )
                    if (srv.description.isNotBlank()) {
                        Text(text = srv.description, style = KettuType.body, color = colors.ink2)
                    }
                    KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.codeBlock) {
                        Text(text = srv.spec.runs, style = KettuType.code, color = colors.ink2)
                    }
                    if (srv.spec.inputs.isNotEmpty() && installed == null) {
                        Text(text = KettuStrings.t("Required configuration"), style = KettuType.section, color = colors.ink3)
                        srv.spec.inputs.forEach { inp ->
                            MarketTextField(
                                value = keyInputs[inp.name].orEmpty(),
                                onValueChange = { keyInputs[inp.name] = it },
                                placeholder = inp.description ?: inp.name,
                                mono = true,
                                secret = inp.secret,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (installed != null) {
                            if (srv.spec.oauthFlow != null) {
                                KettuButton(
                                    text = KettuStrings.t("Connect"),
                                    icon = KettuIcon.Key,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onStartOAuth(srv.id, srv.title) },
                                )
                            }
                            KettuButton(
                                text = KettuStrings.t("Remove"),
                                style = KettuButtonStyle.Danger,
                                modifier = Modifier.weight(1f),
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        runCatching {
                                            val updated = host.client.setMarketServers(settings.mcp.filterNot { it.id == srv.id })
                                            onSettingsUpdated(updated)
                                            app.showToast(KettuStrings.t("Removed"))
                                            onDismiss()
                                        }.onFailure { error = it.message }
                                        busy = false
                                    }
                                },
                            )
                        } else {
                            KettuButton(
                                text = if (busy) KettuStrings.t("Installing…") else KettuStrings.t("Install MCP server"),
                                icon = KettuIcon.Download,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    busy = true
                                    error = null
                                    scope.launch {
                                        runCatching {
                                            if (keyInputs.isNotEmpty()) {
                                                host.client.setMarketKeys(srv.id, keyInputs.mapValues { it.value.trim().ifBlank { null } })
                                            }
                                            val added = MarketServer(
                                                id = srv.id,
                                                name = MarketServer.nameFor(srv.id, settings.mcp),
                                                title = srv.title,
                                                source = "registry",
                                                version = srv.version.ifBlank { null },
                                                spec = srv.spec,
                                            )
                                            val updated = host.client.setMarketServers(settings.mcp + added)
                                            onSettingsUpdated(updated)
                                            app.showToast(KettuStrings.tf("%@ installed", srv.title))
                                            if (srv.spec.oauthFlow != null) {
                                                onStartOAuth(srv.id, srv.title)
                                            } else {
                                                onDismiss()
                                            }
                                        }.onFailure { error = it.message }
                                        busy = false
                                    }
                                },
                            )
                        }
                    }
                    srv.repository?.takeIf { it.isNotBlank() }?.let { repo ->
                        KettuButton(
                            text = KettuStrings.t("View repository"),
                            icon = KettuIcon.External,
                            style = KettuButtonStyle.Ghost,
                            compact = true,
                            onClick = { onOpenUrl(repo) },
                        )
                    }
                }

                is MarketDetailTarget.Skill -> {
                    val sk = target.skill
                    val installed = settings.skills.firstOrNull { it.id == sk.id }
                    Text(text = sk.name, style = KettuType.navTitle, color = colors.ink)
                    Text(
                        text = listOfNotNull(sk.publisher.takeIf { it.isNotBlank() }, sk.version?.let { "v$it" }).joinToString(" · "),
                        style = KettuType.facts,
                        color = colors.ink3,
                    )
                    if (sk.description.isNotBlank()) {
                        Text(text = sk.description, style = KettuType.body, color = colors.ink2)
                    }
                    if (installed != null) {
                        KettuButton(
                            text = KettuStrings.t("Remove skill"),
                            style = KettuButtonStyle.Danger,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    runCatching {
                                        val updated = host.client.setMarketSkills(settings.skills.filterNot { it.id == sk.id })
                                        onSettingsUpdated(updated)
                                        onDismiss()
                                    }.onFailure { error = it.message }
                                    busy = false
                                }
                            },
                        )
                    } else {
                        KettuButton(
                            text = if (busy) KettuStrings.t("Installing…") else KettuStrings.t("Install skill"),
                            icon = KettuIcon.Download,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    runCatching {
                                        host.client.addSkill(SkillSource.Catalog(sk.id))
                                        app.showToast(KettuStrings.tf("%@ installed", sk.name))
                                        onMutated()
                                        onDismiss()
                                    }.onFailure { error = it.message }
                                    busy = false
                                }
                            },
                        )
                    }
                }

                is MarketDetailTarget.Community -> {
                    val ci = target.item
                    val listed = communityDetail as? CommunityListing.Listed
                    Text(text = listed?.listing?.name ?: ci.name, style = KettuType.navTitle, color = colors.ink)
                    val meta = buildList {
                        add("@${ci.handle}")
                        add(kindLabel(ci.kind))
                        (listed?.listing?.version ?: ci.version)?.takeIf { it.isNotBlank() }?.let { add("v$it") }
                        val installs = listed?.listing?.installs ?: ci.installs ?: 0
                        if (installs > 0) add("$installs installs")
                    }.joinToString(" · ")
                    Text(text = meta, style = KettuType.facts, color = colors.ink3)

                    val tags = remember(listed?.listing?.adds, ci.adds) {
                        PluginTag.of(listed?.listing?.adds ?: ci.adds)
                    }
                    if (tags.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            tags.forEach { t ->
                                KettuTag(
                                    text = if (t.name != null) t.name!! else "${t.count} ${t.kind.rawValue}",
                                    color = colors.primaryInk,
                                    background = colors.primaryBg,
                                )
                            }
                        }
                    }

                    if (loadingDetail) {
                        MarketLoadingCard(KettuStrings.t("Loading details…"))
                    } else {
                        val about = listed?.listing?.about?.takeIf { it.isNotBlank() }
                            ?: listed?.listing?.description
                            ?: ci.description
                        if (about.isNotBlank()) {
                            KettuMarkdown(markdown = about, modifier = Modifier.fillMaxWidth(), onLinkClick = onOpenUrl)
                        }

                        if (communityDetail is CommunityListing.TakenDown || communityDetail is CommunityListing.Gone) {
                            MarketBanner(text = KettuStrings.t("This listing is no longer available."), tone = "warn")
                        } else {
                            KettuButton(
                                text = if (busy) KettuStrings.t("Preparing…") else KettuStrings.t("Install"),
                                icon = KettuIcon.Download,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    busy = true
                                    error = null
                                    scope.launch {
                                        runCatching {
                                            when {
                                                ci.kind == "workflow" -> {
                                                    val entry = host.client.addCommunityWorkflow(ci.id)
                                                    onWorkflowAdded(entry)
                                                }
                                                ci.kind == "skill" -> {
                                                    host.client.addSkill(SkillSource.Kettu(ci.id))
                                                    app.showToast(KettuStrings.tf("%@ installed", ci.name))
                                                    onMutated()
                                                    onDismiss()
                                                }
                                                ci.kind == "mcp-server" && listed?.bundle != null -> {
                                                    val plan = host.client.bundlePrepare(ci.id)
                                                    onOpenBundleForm(ci, plan)
                                                }
                                                ci.kind == "mcp-server" && listed?.server != null -> {
                                                    val srv = listed.server!!
                                                    val added = MarketServer(
                                                        id = CommunityIds.kept(ci.id),
                                                        name = MarketServer.nameFor(srv.id, settings.mcp),
                                                        title = srv.title,
                                                        source = "registry",
                                                        version = listed.listing.version.ifBlank { null },
                                                        spec = srv.spec,
                                                    )
                                                    val updated = host.client.setMarketServers(settings.mcp + added)
                                                    onSettingsUpdated(updated)
                                                    app.showToast(KettuStrings.tf("%@ installed", ci.name))
                                                    onDismiss()
                                                }
                                                else -> {
                                                    val plan = host.client.inspectPlugin(PluginSource.Kettu(ci.id))
                                                    onOpenPluginPlan(plan)
                                                }
                                            }
                                        }.onFailure { error = it.message }
                                        busy = false
                                    }
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BundleConfigSheet(
    host: HostModel,
    item: CommunityItem,
    plan: BundlePlan,
    currentServers: List<MarketServer>,
    onDismiss: () -> Unit,
    onInstalled: (MarketSettings) -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val values = remember(plan.token) {
        mutableStateMapOf<String, String>().apply {
            plan.inputs.forEach { inp ->
                val init = plan.previous?.get(inp.key) ?: inp.default.orEmpty()
                put(inp.key, init)
            }
        }
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = KettuStrings.tf("Configure %@", plan.name), style = KettuType.navTitle, color = colors.ink)
            Text(text = "${plan.type} · v${plan.version}", style = KettuType.facts, color = colors.ink3)
            if (!plan.blocked.isNullOrBlank()) {
                MarketBanner(text = plan.blocked!!, tone = "danger")
            }
            if (plan.runs.isNotBlank()) {
                KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.codeBlock) {
                    Text(text = plan.runs, style = KettuType.code, color = colors.ink2)
                }
            }
            plan.inputs.forEach { inp ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (inp.required) "${inp.title} *" else inp.title,
                        style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                        color = colors.ink,
                    )
                    if (!inp.description.isNullOrBlank()) {
                        Text(text = inp.description!!, style = KettuType.tag, color = colors.ink3)
                    }
                    if (inp.type == "boolean") {
                        val boolVal = values[inp.key].equals("true", ignoreCase = true)
                        KettuSwitch(
                            checked = boolVal,
                            onCheckedChange = { values[inp.key] = it.toString() },
                        )
                    } else {
                        MarketTextField(
                            value = values[inp.key].orEmpty(),
                            onValueChange = { values[inp.key] = it },
                            placeholder = inp.default ?: inp.key,
                            mono = inp.type == "directory" || inp.type == "file" || inp.secret,
                            secret = inp.secret,
                        )
                    }
                }
            }
            if (!error.isNullOrBlank()) MarketBanner(text = error!!, tone = "danger")
            KettuButton(
                text = if (busy) KettuStrings.t("Installing…") else KettuStrings.t("Install bundle"),
                enabled = !busy && plan.blocked == null && plan.token != null,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val missing = plan.inputs.firstOrNull { it.required && values[it.key].isNullOrBlank() }
                    if (missing != null) {
                        error = KettuStrings.tf("Please fill in %@", missing.title)
                        return@KettuButton
                    }
                    busy = true
                    error = null
                    scope.launch {
                        runCatching {
                            val split = plan.split(values.toMap())
                            val server = host.client.bundleCommit(plan.token!!, split.args)
                            if (split.env.isNotEmpty()) {
                                host.client.setMarketKeys(CommunityIds.kept(item.id), split.env)
                            }
                            val added = MarketServer(
                                id = CommunityIds.kept(item.id),
                                name = MarketServer.nameFor(server.id, currentServers),
                                title = server.title,
                                source = "registry",
                                version = plan.version.ifBlank { null },
                                spec = server.spec,
                            )
                            val updated = host.client.setMarketServers(currentServers.filterNot { it.id == added.id } + added)
                            onInstalled(updated)
                        }.onFailure { error = it.message }
                        busy = false
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PluginInstallPlanSheet(
    host: HostModel,
    plan: PluginPlan,
    onDismiss: () -> Unit,
    onInstalled: (InstalledKettuPlugin) -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val locale = if (KettuStrings.isChinese()) "zh-CN" else "en"
    val permissions = remember(plan.contents.permissions) { PluginPermission.listed(plan.contents.permissions) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = plan.contents.shownTitle(locale), style = KettuType.navTitle, color = colors.ink)
            Text(text = plan.contents.shownDescription(locale), style = KettuType.facts, color = colors.ink2)

            if (!plan.blocked.isNullOrBlank()) {
                MarketBanner(text = plan.blocked!!, tone = "danger")
            }
            if (plan.contents.warnings.isNotEmpty()) {
                plan.contents.warnings.forEach { w -> MarketBanner(text = w, tone = "warn") }
            }

            if (permissions.isNotEmpty()) {
                Text(text = KettuStrings.t("Requested permissions"), style = KettuType.section, color = colors.ink3)
                KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.subtle) {
                    permissions.forEach { perm ->
                        val riskColor = when (perm.risk) {
                            PluginRisk.HIGH -> colors.dangerStrong
                            PluginRisk.CAUTION -> colors.warning
                            PluginRisk.NORMAL -> colors.ink2
                        }
                        Text(
                            text = "• ${perm.raw}",
                            style = KettuType.code,
                            color = riskColor,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }

            if (!error.isNullOrBlank()) MarketBanner(text = error!!, tone = "danger")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KettuButton(
                    text = KettuStrings.t("Cancel"),
                    style = KettuButtonStyle.Subtle,
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
                KettuButton(
                    text = if (busy) KettuStrings.t("Installing…") else KettuStrings.t("Approve & install"),
                    enabled = !busy && plan.blocked == null,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        busy = true
                        scope.launch {
                            runCatching { host.client.installPlugin(plan.token) }
                                .onSuccess { onInstalled(it) }
                                .onFailure { error = it.message }
                            busy = false
                        }
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PluginConfigSheet(
    host: HostModel,
    plugin: InstalledKettuPlugin,
    onDismiss: () -> Unit,
    onUpdated: (InstalledKettuPlugin) -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val textValues = remember(plugin.id, plugin.values) {
        mutableStateMapOf<String, String>().apply {
            plugin.contents.settings.forEach { s ->
                val cur = plugin.setting(s.key) ?: s.defaultValue
                if (cur is PluginSettingValue.TextVal) put(s.key, cur.value)
            }
        }
    }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = KettuStrings.tf("%@ settings", plugin.contents.title), style = KettuType.navTitle, color = colors.ink)
            if (!error.isNullOrBlank()) MarketBanner(text = error!!, tone = "danger")
            plugin.contents.settings.forEach { setting ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = setting.title, style = KettuType.rowTitle, color = colors.ink)
                    setting.description?.let { Text(text = it, style = KettuType.facts, color = colors.ink3) }
                    when (setting.type) {
                        "boolean" -> {
                            val checked = ((plugin.setting(setting.key) ?: setting.defaultValue) as? PluginSettingValue.BoolVal)?.value ?: false
                            KettuSwitch(
                                checked = checked,
                                onCheckedChange = { on ->
                                    scope.launch {
                                        runCatching {
                                            onUpdated(host.client.setPluginSetting(plugin.id, setting.key, PluginSettingValue.BoolVal(on)))
                                        }.onFailure { error = it.message }
                                    }
                                },
                            )
                        }
                        "select" -> {
                            val current = ((plugin.setting(setting.key) ?: setting.defaultValue) as? PluginSettingValue.TextVal)?.value.orEmpty()
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                setting.options.orEmpty().forEach { opt ->
                                    MarketFilterChip(
                                        label = opt.title,
                                        selected = current == opt.value,
                                        onClick = {
                                            scope.launch {
                                                runCatching {
                                                    onUpdated(host.client.setPluginSetting(plugin.id, setting.key, PluginSettingValue.TextVal(opt.value)))
                                                }.onFailure { error = it.message }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        else -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                MarketTextField(
                                    value = textValues[setting.key].orEmpty(),
                                    onValueChange = { textValues[setting.key] = it },
                                    placeholder = if (setting.isSecret && plugin.secretIsSet(setting.key)) "••••••••" else setting.key,
                                    secret = setting.isSecret,
                                    mono = setting.isSecret,
                                    modifier = Modifier.weight(1f),
                                )
                                KettuButton(
                                    text = KettuStrings.t("Save"),
                                    compact = true,
                                    onClick = {
                                        val v = textValues[setting.key].orEmpty()
                                        scope.launch {
                                            runCatching {
                                                val updated = if (setting.isSecret) {
                                                    host.client.setPluginSecret(plugin.id, setting.key, v.ifBlank { null })
                                                } else {
                                                    host.client.setPluginSetting(plugin.id, setting.key, PluginSettingValue.TextVal(v))
                                                }
                                                onUpdated(updated)
                                            }.onFailure { error = it.message }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerKeysSheet(
    host: HostModel,
    server: MarketServer,
    setKeys: Set<String>,
    onDismiss: () -> Unit,
    onSaved: (Map<String, List<String>>) -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val drafts = remember(server.id) { mutableStateMapOf<String, String>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = KettuStrings.tf("%@ keys", server.title.ifBlank { server.name }), style = KettuType.navTitle, color = colors.ink)
            server.spec.inputs.forEach { inp ->
                Text(
                    text = inp.name + if (inp.name in setKeys) " (${KettuStrings.t("set")})" else "",
                    style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                )
                MarketTextField(
                    value = drafts[inp.name].orEmpty(),
                    onValueChange = { drafts[inp.name] = it },
                    placeholder = inp.description ?: inp.name,
                    mono = true,
                    secret = inp.secret,
                )
            }
            if (!error.isNullOrBlank()) MarketBanner(text = error!!, tone = "danger")
            KettuButton(
                text = if (busy) KettuStrings.t("Saving…") else KettuStrings.t("Save keys"),
                enabled = !busy && drafts.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    busy = true
                    scope.launch {
                        runCatching {
                            val updated = host.client.setMarketKeys(server.id, drafts.mapValues { it.value.trim().ifBlank { null } })
                            onSaved(updated)
                        }.onFailure { error = it.message }
                        busy = false
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddMarketItemSheet(
    host: HostModel,
    defaultMode: String,
    currentServers: List<MarketServer>,
    onDismiss: () -> Unit,
    onWorkflowAdded: (WorkflowEntry) -> Unit,
    onSettingsUpdated: (MarketSettings) -> Unit,
    onInspectPlugin: (PluginPlan) -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    var mode by remember(defaultMode) { mutableStateOf(defaultMode) }
    var workflowInputMode by remember { mutableStateOf("url") }
    var urlOrPath by remember { mutableStateOf("") }
    var titleOrFile by remember { mutableStateOf("") }
    var rawBody by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = KettuStrings.t("Add your own"), style = KettuType.navTitle, color = colors.ink)
            KettuSegmentedControl(
                options = listOf(
                    "workflow" to KettuStrings.t("Workflow"),
                    "mcp" to "MCP",
                    "skill" to KettuStrings.t("Skill"),
                    "plugin" to KettuStrings.t("Plugin"),
                ),
                selected = mode,
                onSelect = {
                    mode = it
                    error = null
                },
                modifier = Modifier.fillMaxWidth(),
            )

            when (mode) {
                "workflow" -> {
                    KettuSegmentedControl(
                        options = listOf(
                            "url" to KettuStrings.t("From URL"),
                            "yaml" to KettuStrings.t("Paste YAML / MD"),
                        ),
                        selected = workflowInputMode,
                        onSelect = { workflowInputMode = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (workflowInputMode == "url") {
                        MarketTextField(
                            value = urlOrPath,
                            onValueChange = { urlOrPath = it },
                            placeholder = "https://github.com/org/repo/blob/main/workflow.yaml",
                            mono = true,
                        )
                    } else {
                        MarketTextField(
                            value = titleOrFile,
                            onValueChange = { titleOrFile = it },
                            placeholder = "my-workflow.yaml",
                            mono = true,
                        )
                        MarketTextField(
                            value = rawBody,
                            onValueChange = { rawBody = it },
                            placeholder = KettuStrings.t("Paste workflow YAML or Markdown definition…"),
                            mono = true,
                            singleLine = false,
                            minLines = 6,
                        )
                    }
                }
                "mcp" -> {
                    MarketTextField(
                        value = titleOrFile,
                        onValueChange = { titleOrFile = it },
                        placeholder = KettuStrings.t("Server display name"),
                    )
                    MarketTextField(
                        value = urlOrPath,
                        onValueChange = { urlOrPath = it },
                        placeholder = "https://mcp.example.com/mcp",
                        mono = true,
                    )
                }
                "skill" -> {
                    MarketTextField(
                        value = urlOrPath,
                        onValueChange = { urlOrPath = it },
                        placeholder = KettuStrings.t("GitHub URL or host folder path (/path/to/skill)"),
                        mono = true,
                    )
                }
                "plugin" -> {
                    MarketTextField(
                        value = urlOrPath,
                        onValueChange = { urlOrPath = it },
                        placeholder = KettuStrings.t("GitHub URL or host folder path (/path/to/plugin)"),
                        mono = true,
                    )
                }
            }

            if (!error.isNullOrBlank()) MarketBanner(text = error!!, tone = "danger")

            KettuButton(
                text = if (busy) KettuStrings.t("Adding…") else KettuStrings.t("Add"),
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        runCatching {
                            when (mode) {
                                "workflow" -> {
                                    val entry = if (workflowInputMode == "url") {
                                        host.client.addWorkflow(urlOrPath.trim())
                                    } else {
                                        host.client.addWorkflow(
                                            fileName = titleOrFile.trim().ifBlank { "workflow.yaml" },
                                            text = rawBody,
                                        )
                                    }
                                    onWorkflowAdded(entry)
                                }
                                "mcp" -> {
                                    val endpoint = urlOrPath.trim()
                                    val oauthFlow = runCatching { host.client.detectSignIn(endpoint, emptyList()) }.getOrNull()
                                    val specJson = buildJsonObject {
                                        put("type", "http")
                                        put("url", endpoint)
                                        put("transport", "streamable-http")
                                        if (oauthFlow != null) {
                                            put("oauth", buildJsonObject { put("flow", oauthFlow) })
                                        }
                                    }
                                    val label = titleOrFile.trim().ifBlank { Uri.parse(endpoint).host ?: "Custom MCP" }
                                    val id = "manual:${System.currentTimeMillis()}"
                                    val srv = MarketServer(
                                        id = id,
                                        name = MarketServer.nameFor(label, currentServers),
                                        title = label,
                                        source = "manual",
                                        spec = McpSpec(specJson),
                                    )
                                    val updated = host.client.setMarketServers(currentServers + srv)
                                    onSettingsUpdated(updated)
                                }
                                "skill" -> {
                                    val raw = urlOrPath.trim()
                                    val src = if (raw.startsWith("http://") || raw.startsWith("https://")) {
                                        SkillSource.GitHub(raw)
                                    } else {
                                        SkillSource.Local(raw)
                                    }
                                    host.client.addSkill(src)
                                    val updated = host.client.marketplace()
                                    onSettingsUpdated(updated)
                                }
                                "plugin" -> {
                                    val raw = urlOrPath.trim()
                                    val src = if (raw.startsWith("http://") || raw.startsWith("https://")) {
                                        PluginSource.GitHub(raw)
                                    } else {
                                        PluginSource.Local(raw)
                                    }
                                    val plan = host.client.inspectPlugin(src)
                                    onInspectPlugin(plan)
                                }
                            }
                        }.onFailure { error = it.message ?: KettuStrings.t("Could not add item") }
                        busy = false
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

// ============================================================================
// 2. WorkflowDetailScreen：Workflow 详情页（流程图、步骤指派、依赖、审批与启动）
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkflowDetailScreen(
    app: AppModel,
    host: HostModel,
    workflowId: String,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val _lang = LocalLanguageVersion.current
    val hostUi by host.state.collectAsState()
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var file by remember { mutableStateOf<WorkflowFile?>(null) }
    var marketSettings by remember { mutableStateOf<MarketSettings?>(null) }
    var connections by remember { mutableStateOf<Map<String, MarketConnection>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sourceExpanded by remember { mutableStateOf(false) }
    var pinStepTarget by remember { mutableStateOf<WorkflowStep?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }

    suspend fun reload() {
        loading = true
        error = null
        runCatching {
            file = host.client.workflow(workflowId)
            marketSettings = runCatching { host.client.marketplace() }.getOrNull()
            connections = runCatching { host.client.marketConnections() }.getOrDefault(emptyMap())
        }.onFailure { error = it.message ?: KettuStrings.t("Could not load workflow") }
        loading = false
    }

    LaunchedEffect(host.id, workflowId) { reload() }

    val entry = file?.entry
    val workflow = entry?.workflow
    val locale = if (KettuStrings.isChinese()) "zh-CN" else "en"
    val canRefresh = entry?.origin is WorkflowOrigin.GitHub
    val canDelete = entry != null && entry.source != WorkflowSource.OFFICIAL

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.desk)
            .navigationBarsPadding(),
    ) {
        MarketTopBar(
            title = entry?.name ?: workflowId,
            subtitle = hostUi.name,
            onBack = onBack,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canRefresh) {
                        MarketIconButton(
                            icon = KettuIcon.Refresh,
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    runCatching {
                                        val res = host.client.refreshWorkflow(workflowId)
                                        file = file?.copy(entry = res.entry)
                                        app.showToast(
                                            if (res.changed) KettuStrings.t("Updated from GitHub — review and approve")
                                            else KettuStrings.t("Workflow is up to date"),
                                        )
                                    }.onFailure { error = it.message }
                                    busy = false
                                }
                            },
                        )
                    }
                    if (canDelete) {
                        MarketIconButton(
                            icon = KettuIcon.Trash,
                            tint = colors.dangerStrong,
                            enabled = !busy,
                            onClick = { confirmRemove = true },
                        )
                    }
                }
            },
        )

        Box(modifier = Modifier.weight(1f)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!error.isNullOrBlank()) {
                    item { MarketBanner(text = error!!, tone = "danger") }
                }

                if (loading && entry == null) {
                    item { MarketLoadingCard(KettuStrings.t("Loading workflow…")) }
                } else if (entry == null) {
                    item {
                        KettuCard(modifier = Modifier.fillMaxWidth()) {
                            Text(text = KettuStrings.t("Workflow not found."), style = KettuType.body, color = colors.ink3)
                        }
                    }
                } else {
                    val (shownTitle, shownDesc) = workflow?.text(locale) ?: (entry.name to "")

                    // 1. 头部概要与统计指标
                    item {
                        KettuCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(text = shownTitle, style = KettuType.pageTitle.copy(fontSize = 20.sp), color = colors.ink, modifier = Modifier.weight(1f))
                                KettuTag(
                                    text = entry.approval.rawValue.uppercase(Locale.ROOT),
                                    color = if (entry.usable) colors.success else colors.warning,
                                    background = if (entry.usable) colors.successTint else colors.warningTint,
                                )
                            }
                            if (shownDesc.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(text = shownDesc, style = KettuType.body, color = colors.ink2)
                            }
                            if (workflow != null) {
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    WorkflowStatPill(
                                        label = KettuStrings.t("Steps"),
                                        value = workflow.steps.size.toString(),
                                        modifier = Modifier.weight(1f),
                                    )
                                    WorkflowStatPill(
                                        label = KettuStrings.t("Reviews"),
                                        value = workflow.steps.count { it.youReview || it.by == StepBy.YOU }.toString(),
                                        modifier = Modifier.weight(1f),
                                    )
                                    WorkflowStatPill(
                                        label = KettuStrings.t("Send-back limit"),
                                        value = workflow.sendBackLimit.toString(),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    // 2. 审批横幅（Pending / Changed 时一键批准）
                    if (entry.approval == WorkflowApproval.PENDING || entry.approval == WorkflowApproval.CHANGED) {
                        item {
                            KettuCard(modifier = Modifier.fillMaxWidth(), borderColor = colors.warning.copy(alpha = 0.35f)) {
                                SelectionContainer {
                                    Text(
                                        text = if (entry.approval == WorkflowApproval.CHANGED) {
                                            KettuStrings.t("This workflow changed since you last approved it.")
                                        } else {
                                            KettuStrings.t("Review the steps below before letting agents run this workflow.")
                                        },
                                        style = KettuType.facts,
                                        color = colors.ink2,
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                KettuButton(
                                    text = if (busy) KettuStrings.t("Approving…") else KettuStrings.t("Approve & enable"),
                                    icon = KettuIcon.CheckCircle,
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        busy = true
                                        error = null
                                        scope.launch {
                                            runCatching {
                                                val approved = host.client.approveWorkflow(workflowId, entry.hash)
                                                file = file?.copy(entry = approved)
                                                app.showToast(KettuStrings.t("Workflow approved"))
                                            }.onFailure {
                                                error = it.message
                                                reload()
                                            }
                                            busy = false
                                        }
                                    },
                                )
                            }
                        }
                    }

                    // 3. 校验错误列表
                    if (entry.problems.isNotEmpty()) {
                        item {
                            KettuSectionHeader(title = KettuStrings.t("Validation issues"), count = entry.problems.size)
                            Spacer(Modifier.height(4.dp))
                            KettuCard(modifier = Modifier.fillMaxWidth(), borderColor = colors.dangerBorder) {
                                SelectionContainer {
                                    Column {
                                        entry.problems.forEachIndexed { idx, p ->
                                            if (idx > 0) {
                                                Spacer(Modifier.height(6.dp))
                                                MarketCardDivider(startIndent = 0.dp)
                                                Spacer(Modifier.height(6.dp))
                                            }
                                            Text(text = p.at, style = KettuType.code, color = colors.dangerStrong)
                                            Text(text = p.message, style = KettuType.facts, color = colors.ink2)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. 步骤流程图可视化预览
                    if (workflow != null) {
                        item {
                            val flowchart = remember(workflow, locale) { workflow.toFlowchart(locale = locale) }
                            KettuSectionHeader(title = KettuStrings.t("Flowchart"), count = flowchart.nodes.size)
                            Spacer(Modifier.height(4.dp))
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                flowchart.nodes.forEachIndexed { idx, node ->
                                    val outgoing = flowchart.edges.filter { it.from == node.id }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        // 左侧序号圆点与连线
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(if (node.by == StepBy.YOU) colors.warningTint else colors.primaryBg)
                                                    .border(
                                                        0.5.dp,
                                                        if (node.by == StepBy.YOU) colors.warning else colors.control,
                                                        CircleShape,
                                                    ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = "${idx + 1}",
                                                    style = KettuType.tag.copy(fontWeight = FontWeight.Bold),
                                                    color = if (node.by == StepBy.YOU) colors.warning else colors.primaryInk,
                                                )
                                            }
                                            if (idx < flowchart.nodes.lastIndex) {
                                                Canvas(modifier = Modifier.width(2.dp).height(28.dp)) {
                                                    drawLine(
                                                        color = colors.lineStrong,
                                                        start = Offset(size.width / 2f, 0f),
                                                        end = Offset(size.width / 2f, size.height),
                                                        strokeWidth = 2.dp.toPx(),
                                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)),
                                                    )
                                                }
                                            }
                                        }

                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(bottom = if (idx < flowchart.nodes.lastIndex) 10.dp else 0.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(text = node.name, style = KettuType.rowTitle, color = colors.ink)
                                                KettuTag(
                                                    text = if (node.by == StepBy.YOU) KettuStrings.t("You") else KettuStrings.t("Agent"),
                                                    color = if (node.by == StepBy.YOU) colors.warning else colors.primaryInk,
                                                    background = if (node.by == StepBy.YOU) colors.warningTint else colors.primaryBg,
                                                )
                                                if (node.youReview) {
                                                    KettuTag(
                                                        text = KettuStrings.t("Review"),
                                                        color = colors.violet,
                                                        background = colors.violetTint,
                                                    )
                                                }
                                            }
                                            if (outgoing.isNotEmpty()) {
                                                Spacer(Modifier.height(4.dp))
                                                outgoing.forEach { edge ->
                                                    val dest = if (edge.to != null) {
                                                        workflow.stepName(edge.to!!, locale)
                                                    } else {
                                                        edge.end?.rawValue?.uppercase(Locale.ROOT) ?: "END"
                                                    }
                                                    val arrowPrefix = if (edge.back) "↩ " else "→ "
                                                    Text(
                                                        text = "$arrowPrefix${edge.outcome}: $dest",
                                                        style = KettuType.facts,
                                                        color = if (edge.back) colors.warning else colors.ink3,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 5. Who does each step（步骤指派 Agent）
                        val agentSteps = workflow.steps.filter { it.by == StepBy.AGENT }
                        if (agentSteps.isNotEmpty()) {
                            item {
                                KettuSectionHeader(title = KettuStrings.t("Who does each step"), count = agentSteps.size)
                                Spacer(Modifier.height(4.dp))
                                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                                    agentSteps.forEachIndexed { idx, step ->
                                        if (idx > 0) MarketCardDivider()
                                        val pin = entry.pins[step.id]
                                        val pinnedName = pin?.let { p ->
                                            val agName = hostUi.agents.firstOrNull { it.id == p.agentId }?.name ?: p.agentId
                                            if (!p.model.isNullOrBlank()) "$agName · ${p.model}" else agName
                                        } ?: KettuStrings.t("Auto pick")
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { pinStepTarget = step }
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            if (pin != null) {
                                                AgentMark(agentId = pin.agentId, size = 20.dp)
                                            } else {
                                                KettuIconView(icon = KettuIcon.Sparkles, size = 18.dp, tint = colors.ink3)
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(text = workflow.stepName(step.id, locale), style = KettuType.rowTitle, color = colors.ink)
                                                Text(text = pinnedName, style = KettuType.facts, color = colors.ink3)
                                            }
                                            KettuIconView(icon = KettuIcon.ChevronRight, size = 16.dp, tint = colors.faint)
                                        }
                                    }
                                }
                            }
                        }

                        // 6. Uses 工具依赖清单
                        val neededMcp = workflow.steps.flatMap { it.tools.mcp }.distinct()
                        val neededSkills = workflow.steps.flatMap { it.tools.skills }.distinct()
                        if (neededMcp.isNotEmpty() || neededSkills.isNotEmpty()) {
                            item {
                                KettuSectionHeader(title = KettuStrings.t("Uses"))
                                Spacer(Modifier.height(4.dp))
                                KettuCard(modifier = Modifier.fillMaxWidth()) {
                                    neededMcp.forEach { name ->
                                        val srv = marketSettings?.mcp?.firstOrNull { it.name == name || it.id == name }
                                        val conn = srv?.let { connections[it.id] }
                                        val ready = srv != null && srv.on && (srv.spec.oauthFlow == null || conn is MarketConnection.Connected)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(text = "MCP: $name", style = KettuType.facts, color = colors.ink)
                                            KettuTag(
                                                text = if (ready) KettuStrings.t("Ready") else KettuStrings.t("Missing"),
                                                color = if (ready) colors.success else colors.warning,
                                                background = if (ready) colors.successTint else colors.warningTint,
                                            )
                                        }
                                    }
                                    neededSkills.forEach { name ->
                                        val sk = marketSettings?.skills?.firstOrNull { it.name == name || it.id == name }
                                        val ready = sk != null && sk.on
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(text = "Skill: $name", style = KettuType.facts, color = colors.ink)
                                            KettuTag(
                                                text = if (ready) KettuStrings.t("Ready") else KettuStrings.t("Missing"),
                                                color = if (ready) colors.success else colors.warning,
                                                background = if (ready) colors.successTint else colors.warningTint,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 7. 源码折叠预览
                    val rawSource = file?.text
                    if (!rawSource.isNullOrBlank()) {
                        item {
                            KettuCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { sourceExpanded = !sourceExpanded },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(text = KettuStrings.t("Workflow source"), style = KettuType.rowTitle, color = colors.ink)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        KettuButton(
                                            text = KettuStrings.t("Copy"),
                                            style = KettuButtonStyle.Ghost,
                                            compact = true,
                                            onClick = {
                                                clipboard.setText(AnnotatedString(rawSource))
                                                app.showToast(KettuStrings.t("Source copied"))
                                            },
                                        )
                                        KettuIconView(
                                            icon = if (sourceExpanded) KettuIcon.ChevronUp else KettuIcon.ChevronDown,
                                            size = 16.dp,
                                            tint = colors.ink3,
                                        )
                                    }
                                }
                                if (sourceExpanded) {
                                    Spacer(Modifier.height(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(colors.codeBlock)
                                            .horizontalScroll(rememberScrollState())
                                            .padding(10.dp),
                                    ) {
                                        Text(text = rawSource, style = KettuType.code.copy(fontSize = 11.5.sp), color = colors.ink2)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 底部吸底主操作按钮：使用该 Workflow 发起任务
            if (entry != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(colors.app)
                        .border(0.5.dp, colors.lineSubtle)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    KettuButton(
                        text = KettuStrings.t("Start task with this workflow"),
                        icon = KettuIcon.Play,
                        enabled = entry.usable,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            onNavigate(
                                AppRoute.NewSession(
                                    NewSessionTarget(
                                        hostId = host.id,
                                        draft = "Use workflow \"${entry.name}\": ",
                                    ),
                                ),
                            )
                        },
                    )
                }
            }
        }
    }

    // 步骤 Agent 指派 Sheet
    pinStepTarget?.let { step ->
        ModalBottomSheet(
            onDismissRequest = { pinStepTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.card,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = KettuStrings.tf("Assign agent for %@", workflow?.stepName(step.id, locale) ?: step.name),
                    style = KettuType.navTitle,
                    color = colors.ink,
                )
                KettuCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            pinStepTarget = null
                            scope.launch {
                                runCatching {
                                    val updated = host.client.pinWorkflowStep(workflowId, step.id, null)
                                    file = file?.copy(entry = updated)
                                }.onFailure { error = it.message }
                            }
                        },
                    backgroundColor = colors.subtle,
                ) {
                    Text(text = KettuStrings.t("Auto pick (recommended)"), style = KettuType.rowTitle, color = colors.ink)
                }
                hostUi.agents.forEach { ag ->
                    KettuCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                pinStepTarget = null
                                scope.launch {
                                    runCatching {
                                        val updated = host.client.pinWorkflowStep(workflowId, step.id, StepPick(agentId = ag.id))
                                        file = file?.copy(entry = updated)
                                    }.onFailure { error = it.message }
                                }
                            },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AgentMark(agentId = ag.id, size = 20.dp)
                            Text(text = ag.name, style = KettuType.rowTitle, color = colors.ink)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (confirmRemove && entry != null) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            containerColor = colors.card,
            title = { Text(KettuStrings.tf("Remove %@?", entry.name), style = KettuType.navTitle, color = colors.ink) },
            text = { Text(KettuStrings.t("This workflow will be deleted from this computer."), style = KettuType.facts, color = colors.ink2) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        scope.launch {
                            runCatching {
                                host.client.removeWorkflow(workflowId)
                                app.showToast(KettuStrings.t("Workflow removed"))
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
}

// ============================================================================
// Marketplace 内部共享基础组件
// ============================================================================

@Composable
private fun MarketTopBar(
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
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(colors.card)
                    .border(0.5.dp, colors.line, CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Back, size = 18.dp, tint = colors.ink)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = title, style = KettuType.navTitle, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(text = subtitle, style = KettuType.tag, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (trailing != null) trailing() else Spacer(Modifier.size(38.dp))
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
    }
}

@Composable
private fun MarketIconButton(
    icon: KettuIcon,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = Palette.colors.ink,
) {
    val colors = Palette.colors
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(colors.card)
            .border(0.5.dp, colors.line, CircleShape)
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        KettuIconView(icon = icon, size = 17.dp, tint = tint)
    }
}

@Composable
private fun MarketSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.card)
            .border(0.5.dp, colors.line, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KettuIconView(icon = KettuIcon.Search, size = 17.dp, tint = colors.ink3)
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(text = placeholder, style = KettuType.body, color = colors.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = KettuType.body.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.control),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            KettuIconView(
                icon = KettuIcon.Close,
                size = 16.dp,
                tint = colors.ink3,
                modifier = Modifier.clickable { onValueChange("") },
            )
        }
    }
}

@Composable
private fun MarketTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    secret: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
) {
    val colors = Palette.colors
    val style = (if (mono) KettuType.code else KettuType.body).copy(color = colors.ink)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.subtle)
            .border(0.5.dp, colors.line, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (value.isEmpty()) {
            Text(text = placeholder, style = if (mono) KettuType.code else KettuType.body, color = colors.faint)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = minLines,
            textStyle = style,
            cursorBrush = SolidColor(colors.control),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun MarketFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = Palette.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) colors.primaryBg else colors.card)
            .border(0.5.dp, if (selected) colors.control else colors.line, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text = label, style = KettuType.buttonSmall, color = if (selected) colors.primaryInk else colors.ink2)
    }
}

@Composable
private fun MarketRowItem(
    title: String,
    subtitle: String,
    icon: KettuIcon,
    tag: String? = null,
    tagPositive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(colors.subtle),
            contentAlignment = Alignment.Center,
        ) {
            KettuIconView(icon = icon, size = 18.dp, tint = colors.primaryInk)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = KettuType.rowTitle, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(text = subtitle, style = KettuType.facts, color = colors.ink3, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!tag.isNullOrBlank()) {
            KettuTag(
                text = tag,
                color = if (tagPositive) colors.success else colors.primaryInk,
                background = if (tagPositive) colors.successTint else colors.primaryBg,
            )
        }
        KettuIconView(icon = KettuIcon.ChevronRight, size = 16.dp, tint = colors.faint)
    }
}

@Composable
private fun MarketCardDivider(startIndent: androidx.compose.ui.unit.Dp = 14.dp) {
    HorizontalDivider(modifier = Modifier.padding(start = startIndent), thickness = 0.5.dp, color = Palette.colors.lineSubtle)
}

@Composable
private fun MarketBanner(text: String, tone: String = "danger") {
    val colors = Palette.colors
    val (bg, border, fg) = when (tone) {
        "warn" -> Triple(colors.warningTint, colors.warning.copy(alpha = 0.25f), colors.warning)
        "info" -> Triple(colors.primaryBg, colors.control.copy(alpha = 0.25f), colors.primaryInk)
        else -> Triple(colors.dangerTint, colors.dangerBorder, colors.dangerStrong)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(0.5.dp, border, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KettuIconView(icon = KettuIcon.AlertCircle, size = 17.dp, tint = fg)
        SelectionContainer(modifier = Modifier.weight(1f)) {
            Text(text = text, style = KettuType.facts, color = fg)
        }
    }
}

@Composable
private fun MarketLoadingCard(text: String) {
    val colors = Palette.colors
    KettuCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.control)
            Text(text = text, style = KettuType.facts, color = colors.ink2)
        }
    }
}

@Composable
private fun WorkflowStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = Palette.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.subtle)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = value, style = KettuType.rowTitle.copy(fontWeight = FontWeight.Bold), color = colors.ink)
        Text(text = label, style = KettuType.tag, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun kindLabel(kind: String): String = when (kind) {
    "mcp-server" -> KettuStrings.t("MCP")
    "skill" -> KettuStrings.t("Skill")
    "workflow" -> KettuStrings.t("Workflow")
    "agent-plugin", "plugin" -> KettuStrings.t("Plugin")
    else -> kind
}

private fun visibilityLabel(v: ListingVisibility): String = when (v) {
    ListingVisibility.EVERYONE -> KettuStrings.t("Public")
    ListingVisibility.UNLISTED -> KettuStrings.t("Unlisted")
    ListingVisibility.ONLY_ME -> KettuStrings.t("Private")
}

private fun formatMarketBytes(bytes: Int): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var i = 0
    while (value >= 1000.0 && i < units.lastIndex) {
        value /= 1000.0
        i++
    }
    return if (i == 0) "${value.roundToInt()} B" else String.format(Locale.US, "%.1f %s", value, units[i])
}

private fun openMarketExternalUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }
}
