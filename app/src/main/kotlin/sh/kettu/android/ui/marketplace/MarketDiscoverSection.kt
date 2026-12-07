package sh.kettu.android.ui.marketplace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuSectionHeader
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.kit.model.CatalogServer
import sh.kettu.kit.model.CatalogSkill
import sh.kettu.kit.model.CommunityDirectory
import sh.kettu.kit.model.CommunityIds
import sh.kettu.kit.model.CommunityInstalled
import sh.kettu.kit.model.CommunityItem
import sh.kettu.kit.model.InstalledKettuPlugin
import sh.kettu.kit.model.MarketCatalog
import sh.kettu.kit.model.MarketServer
import sh.kettu.kit.model.MarketSettings
import sh.kettu.kit.model.MarketSkills
import sh.kettu.kit.model.PluginSource
import sh.kettu.kit.model.WorkflowEntry
import sh.kettu.kit.model.WorkflowOrigin
import sh.kettu.kit.model.fingerprint

// ============================================================================
// Discover 空间：公开只读浏览 + 全品类平铺列表 + 同源指纹匹配已安装态
// ============================================================================

/** Discover 空间品类筛选枚举（对齐三端 IA：All / Plugins / Skills / MCP / Workflows）。 */
internal enum class DiscoverKindFilter { All, Plugins, Skills, Mcp, Workflows }

/**
 * 构建 MCP 服务器同源匹配表：按服务器 ID 与标准化 [McpFingerprint] 双轨匹配，
 * 确保手动添加或外部导入的 MCP 在 Discover › MCP 中自动识别为已安装。
 */
internal fun findInstalledServerMatch(
    server: CatalogServer,
    keptServers: List<MarketServer>,
): MarketServer? {
    keptServers.firstOrNull { it.id == server.id }?.let { return it }
    val fp = server.spec.fingerprint ?: return null
    return keptServers.firstOrNull { it.spec.fingerprint == fp }
}

/** 查找社区条目对应的本地已安装状态（支持 Plugins / MCP / Skills / Workflows）。 */
internal sealed interface DiscoverInstalledMatch {
    data class Plugin(val plugin: InstalledKettuPlugin) : DiscoverInstalledMatch
    data class Server(val server: MarketServer) : DiscoverInstalledMatch
    data class Skill(val skillId: String, val version: String?) : DiscoverInstalledMatch
    data class Workflow(val workflow: WorkflowEntry) : DiscoverInstalledMatch
}

internal fun findInstalledCommunityMatch(
    item: CommunityItem,
    settings: MarketSettings,
    installedPlugins: List<InstalledKettuPlugin>,
    workflows: List<WorkflowEntry>,
): DiscoverInstalledMatch? {
    val keptId = CommunityIds.kept(item.id)
    when (item.kind) {
        "agent-plugin", "plugin" -> {
            val plugin = installedPlugins.firstOrNull { p ->
                (p.source is PluginSource.Kettu && (p.source as PluginSource.Kettu).id == item.id) ||
                    p.origin == "@${item.handle}/${item.slug}" ||
                    p.id == item.id
            }
            if (plugin != null) return DiscoverInstalledMatch.Plugin(plugin)
        }
        "mcp-server" -> {
            val srv = settings.mcp.firstOrNull { it.id == keptId || it.id == item.id }
            if (srv != null) return DiscoverInstalledMatch.Server(srv)
        }
        "skill" -> {
            val sk = settings.skills.firstOrNull { it.id == keptId || it.id == item.id }
            if (sk != null) return DiscoverInstalledMatch.Skill(sk.id, sk.version)
        }
        "workflow" -> {
            val wf = workflows.firstOrNull { w ->
                (w.origin as? WorkflowOrigin.Community)?.listingId == item.id || w.id == keptId
            }
            if (wf != null) return DiscoverInstalledMatch.Workflow(wf)
        }
    }
    return null
}

/** 渲染 Discover 空间的全部平铺分区。 */
internal fun LazyListScope.discoverSectionItems(
    locale: String,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    kindFilter: DiscoverKindFilter,
    onKindFilterChange: (DiscoverKindFilter) -> Unit,
    loading: Boolean,
    catalog: MarketCatalog?,
    searchResults: List<CatalogServer>?,
    skillsCatalog: MarketSkills?,
    community: CommunityDirectory?,
    communityItems: List<CommunityItem>,
    communityNext: String?,
    loadingMoreCommunity: Boolean,
    communityInstalled: CommunityInstalled?,
    settings: MarketSettings,
    installedPlugins: List<InstalledKettuPlugin>,
    workflows: List<WorkflowEntry>,
    onOpenServerDetail: (CatalogServer) -> Unit,
    onOpenInstalledServer: (MarketServer) -> Unit,
    onOpenSkillDetail: (CatalogSkill) -> Unit,
    onOpenCommunityDetail: (CommunityItem) -> Unit,
    onOpenInstalledPlugin: (InstalledKettuPlugin) -> Unit,
    onOpenInstalledWorkflow: (WorkflowEntry) -> Unit,
    onLoadMoreCommunity: () -> Unit,
    onRetryCatalog: () -> Unit,
) {
    // 1. 搜索框 + 5 枚品类筛选胶囊
    item(key = "discover_controls") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MarketSearchField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = KettuStrings.t("Search Marketplace"),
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
                    DiscoverKindFilter.Skills to KettuStrings.t("Skills"),
                    DiscoverKindFilter.Mcp to "MCP",
                    DiscoverKindFilter.Workflows to KettuStrings.t("Workflows"),
                ).forEach { (kind, label) ->
                    MarketFilterChip(
                        label = label,
                        selected = kindFilter == kind,
                        onClick = { onKindFilterChange(kind) },
                    )
                }
            }
        }
    }

    if (loading && catalog == null && community == null && skillsCatalog == null) {
        item(key = "discover_loading") {
            MarketLoadingCard(KettuStrings.t("Loading Marketplace…"))
        }
        return
    }

    val query = searchQuery.trim()
    val installedSkillIds = settings.skills.map { it.id }.toSet()

    // 2. All 视图顶部：全品类均衡精选（安静单列平铺行，禁用大卡片）
    if (query.isEmpty() && kindFilter == DiscoverKindFilter.All) {
        val officialPlugins = communityItems.filter {
            (it.kind == "agent-plugin" || it.kind == "plugin") && it.official == true
        }.take(3)
        val featuredMcp = catalog?.sections
            ?.firstOrNull { it.id.equals("featured", ignoreCase = true) }
            ?.items.orEmpty()
            .take(3)
        val featuredSkills = skillsCatalog?.catalog.orEmpty()
            .filter { it.isOfficial }
            .take(2)
        val officialWorkflows = communityItems.filter {
            it.kind == "workflow" && it.official == true
        }.take(2)

        val hasFeatured = officialPlugins.isNotEmpty() || featuredMcp.isNotEmpty() ||
            featuredSkills.isNotEmpty() || officialWorkflows.isNotEmpty()
        if (hasFeatured) {
            item(key = "discover_featured") {
                KettuSectionHeader(title = KettuStrings.t("Featured"))
                Spacer(Modifier.height(4.dp))
                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    var rendered = 0
                    officialPlugins.forEach { ci ->
                        if (rendered++ > 0) MarketCardDivider()
                        DiscoverCommunityRow(
                            item = ci,
                            locale = locale,
                            match = findInstalledCommunityMatch(ci, settings, installedPlugins, workflows),
                            communityInstalled = communityInstalled,
                            onOpenDetail = { onOpenCommunityDetail(ci) },
                            onOpenPlugin = onOpenInstalledPlugin,
                            onOpenServer = onOpenInstalledServer,
                            onOpenWorkflow = onOpenInstalledWorkflow,
                        )
                    }
                    featuredSkills.forEach { sk ->
                        if (rendered++ > 0) MarketCardDivider()
                        DiscoverSkillRow(
                            skill = sk,
                            locale = locale,
                            installed = sk.id in installedSkillIds,
                            onClick = { onOpenSkillDetail(sk) },
                        )
                    }
                    featuredMcp.forEach { srv ->
                        if (rendered++ > 0) MarketCardDivider()
                        val match = findInstalledServerMatch(srv, settings.mcp)
                        DiscoverServerRow(
                            server = srv,
                            locale = locale,
                            installedMatch = match,
                            onClick = { if (match != null) onOpenInstalledServer(match) else onOpenServerDetail(srv) },
                        )
                    }
                    officialWorkflows.forEach { ci ->
                        if (rendered++ > 0) MarketCardDivider()
                        DiscoverCommunityRow(
                            item = ci,
                            locale = locale,
                            match = findInstalledCommunityMatch(ci, settings, installedPlugins, workflows),
                            communityInstalled = communityInstalled,
                            onOpenDetail = { onOpenCommunityDetail(ci) },
                            onOpenPlugin = onOpenInstalledPlugin,
                            onOpenServer = onOpenInstalledServer,
                            onOpenWorkflow = onOpenInstalledWorkflow,
                        )
                    }
                }
            }
        }
    }

    // 3. 官方 & 社区条目（支持 Plugins / Workflows / Skills / MCP，未登录亦可公开只读浏览）
    val filteredCommunity = communityItems.filter { item ->
        when (kindFilter) {
            DiscoverKindFilter.All -> true
            DiscoverKindFilter.Plugins -> item.kind == "agent-plugin" || item.kind == "plugin"
            DiscoverKindFilter.Skills -> item.kind == "skill"
            DiscoverKindFilter.Mcp -> item.kind == "mcp-server"
            DiscoverKindFilter.Workflows -> item.kind == "workflow"
        }
    }

    if (kindFilter == DiscoverKindFilter.Plugins || kindFilter == DiscoverKindFilter.Workflows || filteredCommunity.isNotEmpty() || community?.error != null) {
        val sectionTitle = when (kindFilter) {
            DiscoverKindFilter.Plugins -> KettuStrings.t("Plugins")
            DiscoverKindFilter.Workflows -> KettuStrings.t("Workflows")
            DiscoverKindFilter.All -> KettuStrings.t("Official & Popular")
            else -> KettuStrings.t("Kettu Marketplace")
        }
        item(key = "discover_community_${kindFilter.name}") {
            KettuSectionHeader(title = sectionTitle, count = filteredCommunity.size)
            Spacer(Modifier.height(4.dp))
            if (filteredCommunity.isEmpty()) {
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    val msg = community?.error ?: KettuStrings.t("No listings match this filter.")
                    SelectionContainer {
                        Text(text = msg, style = KettuType.facts, color = Palette.colors.ink3)
                    }
                    if (community?.error != null) {
                        Spacer(Modifier.height(8.dp))
                        KettuButton(
                            text = KettuStrings.t("Try again"),
                            style = KettuButtonStyle.Subtle,
                            compact = true,
                            onClick = onRetryCatalog,
                        )
                    }
                }
            } else {
                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    filteredCommunity.forEachIndexed { idx, ci ->
                        if (idx > 0) MarketCardDivider()
                        DiscoverCommunityRow(
                            item = ci,
                            locale = locale,
                            match = findInstalledCommunityMatch(ci, settings, installedPlugins, workflows),
                            communityInstalled = communityInstalled,
                            onOpenDetail = { onOpenCommunityDetail(ci) },
                            onOpenPlugin = onOpenInstalledPlugin,
                            onOpenServer = onOpenInstalledServer,
                            onOpenWorkflow = onOpenInstalledWorkflow,
                        )
                    }
                }
                if (!communityNext.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    if (loadingMoreCommunity) {
                        MarketLoadingCard(KettuStrings.t("Loading more…"))
                    } else {
                        KettuButton(
                            text = KettuStrings.t("Load more"),
                            style = KettuButtonStyle.Subtle,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onLoadMoreCommunity,
                        )
                    }
                }
            }
        }
    }

    // 4. MCP 官方 Registry 目录（支持搜索与同源指纹已安装识别）
    if (kindFilter == DiscoverKindFilter.All || kindFilter == DiscoverKindFilter.Mcp) {
        val dirServers = searchResults ?: catalog?.sections.orEmpty()
            .flatMap { it.items }
            .distinctBy { it.id }
        if (dirServers.isNotEmpty() || (kindFilter == DiscoverKindFilter.Mcp && catalog?.error != null)) {
            item(key = "discover_mcp_registry") {
                KettuSectionHeader(title = KettuStrings.t("MCP Directory"), count = dirServers.size)
                Spacer(Modifier.height(4.dp))
                if (dirServers.isEmpty()) {
                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                        SelectionContainer {
                            Text(
                                text = catalog?.error ?: KettuStrings.t("Could not load MCP Registry."),
                                style = KettuType.facts,
                                color = Palette.colors.ink3,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        KettuButton(
                            text = KettuStrings.t("Try again"),
                            style = KettuButtonStyle.Subtle,
                            compact = true,
                            onClick = onRetryCatalog,
                        )
                    }
                } else {
                    val limit = if (kindFilter == DiscoverKindFilter.Mcp) 40 else 12
                    KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                        dirServers.take(limit).forEachIndexed { idx, srv ->
                            if (idx > 0) MarketCardDivider()
                            val match = findInstalledServerMatch(srv, settings.mcp)
                            DiscoverServerRow(
                                server = srv,
                                locale = locale,
                                installedMatch = match,
                                onClick = { if (match != null) onOpenInstalledServer(match) else onOpenServerDetail(srv) },
                            )
                        }
                    }
                }
            }
        }
    }

    // 5. Skills 统一目录（按场景与官方信任标展示，不做 12 仓库堆砌）
    if (kindFilter == DiscoverKindFilter.All || kindFilter == DiscoverKindFilter.Skills) {
        val dirSkills = skillsCatalog?.catalog.orEmpty().filter { s ->
            query.isEmpty() ||
                s.name.contains(query, ignoreCase = true) ||
                s.description.contains(query, ignoreCase = true) ||
                s.publisher.contains(query, ignoreCase = true) ||
                s.category?.contains(query, ignoreCase = true) == true
        }
        if (dirSkills.isNotEmpty() || (kindFilter == DiscoverKindFilter.Skills && skillsCatalog?.error != null)) {
            item(key = "discover_skills_dir") {
                KettuSectionHeader(title = KettuStrings.t("Skills Directory"), count = dirSkills.size)
                Spacer(Modifier.height(4.dp))
                if (dirSkills.isEmpty()) {
                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                        SelectionContainer {
                            Text(
                                text = skillsCatalog?.error ?: KettuStrings.t("No skills match this filter."),
                                style = KettuType.facts,
                                color = Palette.colors.ink3,
                            )
                        }
                    }
                } else {
                    val limit = if (kindFilter == DiscoverKindFilter.Skills) 40 else 12
                    KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                        dirSkills.take(limit).forEachIndexed { idx, sk ->
                            if (idx > 0) MarketCardDivider()
                            DiscoverSkillRow(
                                skill = sk,
                                locale = locale,
                                installed = sk.id in installedSkillIds,
                                onClick = { onOpenSkillDetail(sk) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverInstalledCheckmark() {
    val colors = Palette.colors
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(colors.successTint)
            .border(0.5.dp, colors.successEdge, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.success)
    }
}

@Composable
private fun DiscoverServerRow(
    server: CatalogServer,
    locale: String,
    installedMatch: MarketServer?,
    onClick: () -> Unit,
) {
    val actionLabel = when {
        server.spec.oauthFlow != null -> KettuStrings.t("Connect")
        server.spec.inputs.isNotEmpty() -> KettuStrings.t("Set up (action)")
        else -> KettuStrings.t("Install")
    }
    val sub = buildList {
        add("MCP")
        if (server.publisher.isNotBlank()) add(server.publisher)
        server.category?.takeIf { it.isNotBlank() }?.let { add(it) }
    }.joinToString(" · ")
    MarketRowItem(
        title = server.shownTitle(locale),
        subtitle = sub,
        icon = KettuIcon.Mcp,
        siteUrl = server.website?.takeIf { it.isNotBlank() } ?: server.spec.url,
        official = server.official,
        trailing = {
            if (installedMatch != null) {
                DiscoverInstalledCheckmark()
            } else {
                KettuTag(
                    text = actionLabel,
                    color = Palette.colors.ink2,
                    background = Palette.colors.subtle,
                )
            }
        },
        showChevron = false,
        onClick = onClick,
    )
}

@Composable
private fun DiscoverSkillRow(
    skill: CatalogSkill,
    locale: String,
    installed: Boolean,
    onClick: () -> Unit,
) {
    val sub = buildList {
        add(KettuStrings.t("Skill"))
        if (skill.publisher.isNotBlank()) add(skill.publisher)
        skill.category?.takeIf { it.isNotBlank() }?.let { add(it) }
    }.joinToString(" · ")
    MarketRowItem(
        title = skill.shownName(locale),
        subtitle = sub,
        icon = KettuIcon.Sparkles,
        official = skill.isOfficial,
        trailing = {
            if (installed) {
                DiscoverInstalledCheckmark()
            } else {
                KettuTag(
                    text = KettuStrings.t("Add"),
                    color = Palette.colors.ink2,
                    background = Palette.colors.subtle,
                )
            }
        },
        showChevron = false,
        onClick = onClick,
    )
}

@Composable
private fun DiscoverCommunityRow(
    item: CommunityItem,
    locale: String,
    match: DiscoverInstalledMatch?,
    communityInstalled: CommunityInstalled?,
    onOpenDetail: () -> Unit,
    onOpenPlugin: (InstalledKettuPlugin) -> Unit,
    onOpenServer: (MarketServer) -> Unit,
    onOpenWorkflow: (WorkflowEntry) -> Unit,
) {
    val icon = when (item.kind) {
        "workflow" -> KettuIcon.Workflow
        "skill" -> KettuIcon.Sparkles
        "mcp-server" -> KettuIcon.Mcp
        else -> KettuIcon.Puzzle
    }
    val standing = communityInstalled?.standings?.get(item.id)
    val installedVersion = when (match) {
        is DiscoverInstalledMatch.Server -> match.server.version
        is DiscoverInstalledMatch.Skill -> match.version
        is DiscoverInstalledMatch.Plugin -> match.plugin.contents.version
        else -> null
    }
    val updateTarget = standing?.updateFrom(installedVersion)
    val sub = buildList {
        add(kindLabel(item.kind))
        add("@${item.handle}")
        if (item.kind == "workflow" && !item.steps.isNullOrEmpty()) {
            add(KettuStrings.tf("%lld steps", item.steps!!.size))
        } else {
            runtimeTierLabel(item.runtimeTier)?.let { add(it) }
        }
    }.joinToString(" · ")

    val actionLabel = when (item.kind) {
        "skill", "workflow" -> KettuStrings.t("Add")
        else -> KettuStrings.t("Install")
    }

    MarketRowItem(
        title = item.shownName(locale),
        subtitle = sub,
        icon = icon,
        iconUrl = item.icon,
        useInitialFallback = item.kind == "agent-plugin" || item.kind == "plugin",
        official = item.official == true,
        trailing = {
            when {
                updateTarget != null -> {
                    KettuTag(
                        text = KettuStrings.t("Update"),
                        color = Palette.colors.primaryInk,
                        background = Palette.colors.primaryBg,
                    )
                }
                match != null -> DiscoverInstalledCheckmark()
                else -> {
                    KettuTag(
                        text = actionLabel,
                        color = Palette.colors.ink2,
                        background = Palette.colors.subtle,
                    )
                }
            }
        },
        showChevron = false,
        onClick = {
            when {
                updateTarget != null -> onOpenDetail()
                match is DiscoverInstalledMatch.Plugin -> onOpenPlugin(match.plugin)
                match is DiscoverInstalledMatch.Server -> onOpenServer(match.server)
                match is DiscoverInstalledMatch.Workflow -> onOpenWorkflow(match.workflow)
                else -> onOpenDetail()
            }
        },
    )
}
