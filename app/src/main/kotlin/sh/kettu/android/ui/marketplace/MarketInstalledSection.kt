package sh.kettu.android.ui.marketplace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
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
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.kit.model.AgentOwnPlugins
import sh.kettu.kit.model.BuiltInSkill
import sh.kettu.kit.model.CommunityIds
import sh.kettu.kit.model.CommunityInstalled
import sh.kettu.kit.model.InstalledKettuPlugin
import sh.kettu.kit.model.MarketAgents
import sh.kettu.kit.model.MarketConnection
import sh.kettu.kit.model.MarketServer
import sh.kettu.kit.model.MarketSettings
import sh.kettu.kit.model.MarketSkill
import sh.kettu.kit.model.MarketSkills
import sh.kettu.kit.model.McpCheck
import sh.kettu.kit.model.McpDiscovery
import sh.kettu.kit.model.McpDiscoveryRow
import sh.kettu.kit.model.McpServerInsight
import sh.kettu.kit.model.McpStatus
import sh.kettu.kit.model.McpTerminalApps
import sh.kettu.kit.model.McpTerminalRow
import sh.kettu.kit.model.McpToolChanges
import sh.kettu.kit.model.WorkflowApproval
import sh.kettu.kit.model.WorkflowEntry

// ============================================================================
// Installed 空间：Needs attention + Plugins + MCP 三段平铺 + Skills + Workflows
// ============================================================================

/** Installed 空间子品类筛选枚举（对齐高保真：Overview / Plugins / MCP / Skills / Workflows）。 */
internal enum class InstalledKindFilter { Overview, Plugins, Mcp, Skills, Workflows }

/** 计算 Installed 空间待办总数与摘要，仅在存在待办时渲染顶部 Needs attention 条。 */
internal data class InstalledAttentionSummary(
    val total: Int,
    val text: String,
    val primaryCategory: InstalledKindFilter,
)

internal fun computeInstalledAttention(
    plugins: List<InstalledKettuPlugin>,
    servers: List<MarketServer>,
    connections: Map<String, MarketConnection>,
    toolChanges: Map<String, McpToolChanges>,
    discovery: McpDiscovery?,
    terminalRows: List<McpTerminalRow>,
    workflows: List<WorkflowEntry>,
): InstalledAttentionSummary? {
    val pluginsNeedAttention = plugins.count {
        it.state == InstalledKettuPlugin.State.NEEDS_SETUP ||
            it.state == InstalledKettuPlugin.State.ERROR ||
            it.held != null
    }
    val mcpToolReviewCount = toolChanges.values.count { it.count > 0 }
    val mcpReconnectCount = servers.count { srv ->
        srv.on && srv.spec.oauthFlow != null && connections[srv.id] !is MarketConnection.Connected
    }
    val foundMcpCount = discovery?.servers?.count { it.listedAsFound } ?: 0
    val driftCount = terminalRows.count { it.changed > 0 }
    val workflowsNeedApproval = workflows.count {
        it.approval == WorkflowApproval.PENDING || it.approval == WorkflowApproval.CHANGED
    }

    val total = pluginsNeedAttention + mcpToolReviewCount + mcpReconnectCount + foundMcpCount + driftCount + workflowsNeedApproval
    if (total == 0) return null

    val parts = buildList {
        if (pluginsNeedAttention > 0) add(KettuStrings.tf("%lld plugins need setup", pluginsNeedAttention))
        if (mcpToolReviewCount > 0) add(KettuStrings.tf("%lld MCP tool changes", mcpToolReviewCount))
        if (mcpReconnectCount > 0) add(KettuStrings.tf("%lld MCP need sign-in", mcpReconnectCount))
        if (foundMcpCount > 0) add(KettuStrings.tf("%lld MCP found", foundMcpCount))
        if (driftCount > 0) add(KettuStrings.tf("%lld terminal drift", driftCount))
        if (workflowsNeedApproval > 0) add(KettuStrings.tf("%lld workflows need approval", workflowsNeedApproval))
    }
    val primary = when {
        pluginsNeedAttention > 0 -> InstalledKindFilter.Plugins
        mcpToolReviewCount > 0 || mcpReconnectCount > 0 || foundMcpCount > 0 || driftCount > 0 -> InstalledKindFilter.Mcp
        else -> InstalledKindFilter.Workflows
    }
    return InstalledAttentionSummary(
        total = total,
        text = parts.joinToString(" · "),
        primaryCategory = primary,
    )
}

/** 渲染 Installed 空间的全部内容。 */
internal fun LazyListScope.installedSectionItems(
    locale: String,
    hostName: String,
    agentNames: Map<String, String>,
    selectedFilter: InstalledKindFilter,
    onSelectFilter: (InstalledKindFilter) -> Unit,
    attention: InstalledAttentionSummary?,
    installedPlugins: List<InstalledKettuPlugin>,
    ownPlugins: AgentOwnPlugins?,
    settings: MarketSettings,
    connections: Map<String, MarketConnection>,
    mcpStatus: McpStatus?,
    mcpChecks: Map<String, McpCheck>,
    mcpInsights: Map<String, McpServerInsight>,
    mcpToolChanges: Map<String, McpToolChanges>,
    mcpDiscovery: McpDiscovery?,
    mcpTerminalRows: List<McpTerminalRow>,
    skillsCatalog: MarketSkills?,
    communityInstalled: CommunityInstalled?,
    workflows: List<WorkflowEntry>,
    onCheckPluginUpdates: () -> Unit,
    onTogglePlugin: (InstalledKettuPlugin, Boolean) -> Unit,
    onOpenPluginHome: (InstalledKettuPlugin) -> Unit,
    onToggleServer: (MarketServer, Boolean) -> Unit,
    onOpenServerDetail: (MarketServer) -> Unit,
    onConnectServer: (MarketServer) -> Unit,
    onRetryBuiltinMcp: () -> Unit,
    onImportDiscoveryRow: (McpDiscoveryRow) -> Unit,
    onImportAllDiscovered: () -> Unit,
    onDismissDiscoveryNotice: (String) -> Unit,
    onToggleTerminal: (McpTerminalRow, Boolean) -> Unit,
    onOpenTerminalDrift: (McpTerminalRow) -> Unit,
    onOpenTerminalBackups: (McpTerminalRow) -> Unit,
    onToggleSkill: (MarketSkill, Boolean) -> Unit,
    onRemoveSkill: (MarketSkill) -> Unit,
    onToggleBuiltInSkill: (BuiltInSkill, Boolean) -> Unit,
    onToggleWorkflow: (WorkflowEntry, Boolean) -> Unit,
    onOpenWorkflowDetail: (WorkflowEntry) -> Unit,
) {
    // 1. 子分类筛选胶囊：Overview / Plugins / MCP / Skills / Workflows
    item(key = "installed_filter_row") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                Triple(InstalledKindFilter.Overview, KettuStrings.t("Overview"), null),
                Triple(InstalledKindFilter.Plugins, KettuStrings.t("Plugins"), installedPlugins.size),
                Triple(InstalledKindFilter.Mcp, "MCP", settings.mcp.size + (mcpStatus?.servers?.count { it.builtIn } ?: 0)),
                Triple(InstalledKindFilter.Skills, KettuStrings.t("Skills"), settings.skills.size),
                Triple(InstalledKindFilter.Workflows, KettuStrings.t("Workflows"), workflows.size),
            ).forEach { (kind, label, count) ->
                MarketFilterChip(
                    label = label,
                    selected = selectedFilter == kind,
                    count = count,
                    onClick = { onSelectFilter(kind) },
                )
            }
        }
    }

    // 2. 顶部克制的 Needs attention 待办条（仅存在待办时出现）
    if (attention != null) {
        item(key = "installed_attention_bar") {
            MarketAttentionBar(
                summary = attention.text,
                onClick = { onSelectFilter(attention.primaryCategory) },
            )
        }
    }

    // 3. Plugins 板块
    if (selectedFilter == InstalledKindFilter.Overview || selectedFilter == InstalledKindFilter.Plugins) {
        item(key = "installed_plugins") {
            KettuSectionHeader(
                title = KettuStrings.t("Plugins"),
                count = installedPlugins.size,
                trailing = {
                    KettuButton(
                        text = KettuStrings.t("Check updates"),
                        style = KettuButtonStyle.Ghost,
                        compact = true,
                        onClick = onCheckPluginUpdates,
                    )
                },
            )
            Spacer(Modifier.height(4.dp))
            if (installedPlugins.isEmpty()) {
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = KettuStrings.t("No Kettu plugins installed on this computer."),
                        style = KettuType.facts,
                        color = Palette.colors.ink3,
                    )
                }
            } else {
                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    installedPlugins.forEachIndexed { idx, plugin ->
                        if (idx > 0) MarketCardDivider()
                        InstalledPluginRow(
                            plugin = plugin,
                            locale = locale,
                            onToggle = { on -> onTogglePlugin(plugin, on) },
                            onClick = { onOpenPluginHome(plugin) },
                        )
                    }
                }
            }
        }
    }

    // 4. MCP 板块（三段平铺：Your servers -> Found elsewhere -> Terminal & apps）
    if (selectedFilter == InstalledKindFilter.Overview || selectedFilter == InstalledKindFilter.Mcp) {
        val builtinServer = mcpStatus?.servers?.firstOrNull { it.builtIn }
        val foundRows = mcpDiscovery?.servers?.filter { it.listedAsFound }.orEmpty()

        // 4A. Your servers（Kettu 内置 MCP 置顶第一行）
        item(key = "installed_mcp_yours") {
            KettuSectionHeader(
                title = KettuStrings.t("Your servers"),
                count = settings.mcp.size + if (builtinServer != null) 1 else 0,
            )
            Spacer(Modifier.height(4.dp))
            if (builtinServer == null && settings.mcp.isEmpty()) {
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = KettuStrings.t("No MCP servers installed yet."),
                        style = KettuType.facts,
                        color = Palette.colors.ink3,
                    )
                }
            } else {
                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    var idx = 0
                    // Kettu 内置 MCP 强制置顶第一行，不可卸载
                    if (builtinServer != null) {
                        idx++
                        BuiltinMcpRow(
                            server = builtinServer,
                            onRetry = onRetryBuiltinMcp,
                        )
                    }
                    settings.mcp.forEach { srv ->
                        if (idx++ > 0) MarketCardDivider()
                        InstalledMcpServerRow(
                            server = srv,
                            connection = connections[srv.id],
                            check = mcpChecks[srv.id],
                            insight = mcpInsights[srv.id],
                            toolChanges = mcpToolChanges[srv.id],
                            onToggle = { on -> onToggleServer(srv, on) },
                            onConnect = { onConnectServer(srv) },
                            onClick = { onOpenServerDetail(srv) },
                        )
                    }
                }
            }
        }

        // 4B. Found elsewhere（无待导入项且无读取错误时自动隐藏）
        val discoveryErrors = mcpDiscovery?.errors.orEmpty()
        if (foundRows.isNotEmpty() || discoveryErrors.isNotEmpty()) {
            item(key = "installed_mcp_found") {
                KettuSectionHeader(
                    title = KettuStrings.t("Found elsewhere"),
                    count = foundRows.size,
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            mcpDiscovery?.notice?.let { noticeId ->
                                KettuButton(
                                    text = KettuStrings.t("Dismiss"),
                                    style = KettuButtonStyle.Ghost,
                                    compact = true,
                                    onClick = { onDismissDiscoveryNotice(noticeId) },
                                )
                            }
                            if (foundRows.size > 1) {
                                KettuButton(
                                    text = KettuStrings.t("Import all"),
                                    style = KettuButtonStyle.Ghost,
                                    compact = true,
                                    onClick = onImportAllDiscovered,
                                )
                            }
                        }
                    },
                )
                Spacer(Modifier.height(4.dp))
                if (foundRows.isNotEmpty()) {
                    KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                        foundRows.forEachIndexed { idx, row ->
                            if (idx > 0) MarketCardDivider()
                            val fromSummary = row.sources.mapNotNull { src ->
                                src.app?.let { McpTerminalApps.NAMES[it] ?: it }
                                    ?: src.agentId?.let { agentNames[it] ?: it }
                                    ?: src.project
                            }.distinct().joinToString(", ").ifBlank { row.spec.runs }
                            val warnSuffix = when {
                                row.differentKeys.isNotEmpty() -> KettuStrings.t("Different keys")
                                row.nameConflict -> KettuStrings.t("Name in use")
                                else -> null
                            }
                            MarketRowItem(
                                title = row.name,
                                subtitle = listOfNotNull(fromSummary, warnSuffix).joinToString(" · "),
                                icon = KettuIcon.Mcp,
                                siteUrl = row.spec.url,
                                trailing = {
                                    KettuButton(
                                        text = KettuStrings.t("Import"),
                                        style = KettuButtonStyle.Subtle,
                                        compact = true,
                                        onClick = { onImportDiscoveryRow(row) },
                                    )
                                },
                                showChevron = false,
                                onClick = { onImportDiscoveryRow(row) },
                            )
                        }
                    }
                }
                if (discoveryErrors.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    MarketBanner(
                        text = KettuStrings.tf(
                            "Could not read %lld config files: %@",
                            discoveryErrors.size,
                            discoveryErrors.joinToString(", ") { "${it.source.path} (${it.reason})" },
                        ),
                        tone = "warn",
                    )
                }
            }
        }

        // 4C. Terminal & apps（终端 CLI 与第三方应用托管开关，远程主机同样可见）
        if (mcpTerminalRows.isNotEmpty()) {
            item(key = "installed_mcp_terminal") {
                KettuSectionHeader(
                    title = KettuStrings.t("Terminal & apps"),
                    count = mcpTerminalRows.size,
                )
                Spacer(Modifier.height(4.dp))
                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    mcpTerminalRows.forEachIndexed { idx, row ->
                        if (idx > 0) MarketCardDivider()
                        TerminalTakeoverRow(
                            row = row,
                            agentNames = agentNames,
                            onToggle = { on -> onToggleTerminal(row, on) },
                            onResolveDrift = { onOpenTerminalDrift(row) },
                            onOpenBackups = { onOpenTerminalBackups(row) },
                        )
                    }
                }
            }
        }
    }

    // 5. Skills 板块（托管 Skills + 内置 kettu-* Skills + 外部只读 Skills）
    if (selectedFilter == InstalledKindFilter.Overview || selectedFilter == InstalledKindFilter.Skills) {
        val builtInSkills = skillsCatalog?.builtIn.orEmpty()
        val builtInOff = settings.builtInSkillsOff.orEmpty().toSet()
        val ownSkills = skillsCatalog?.own.orEmpty()

        item(key = "installed_skills") {
            KettuSectionHeader(title = KettuStrings.t("Your skills"), count = settings.skills.size)
            Spacer(Modifier.height(4.dp))
            if (settings.skills.isEmpty()) {
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = KettuStrings.t("No Marketplace skills installed yet."),
                        style = KettuType.facts,
                        color = Palette.colors.ink3,
                    )
                }
            } else {
                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    settings.skills.forEachIndexed { idx, sk ->
                        if (idx > 0) MarketCardDivider()
                        val listingId = CommunityIds.listingOf(sk.id)
                        val updateVer = listingId?.let { communityInstalled?.standings?.get(it)?.updateFrom(sk.version) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            MarketIconTile(
                                title = sk.name,
                                fallbackIcon = KettuIcon.Sparkles,
                                size = 34.dp,
                                cornerRadius = 8.dp,
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = sk.name,
                                    style = KettuType.rowTitle,
                                    color = Palette.colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sub = buildList {
                                    if (sk.description.isNotBlank()) add(sk.description)
                                    if (updateVer != null) add(KettuStrings.tf("Update v%@", updateVer))
                                }.joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    Text(
                                        text = sub,
                                        style = KettuType.facts,
                                        color = if (updateVer != null) Palette.colors.primaryInk else Palette.colors.ink3,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            KettuSwitch(
                                checked = sk.on,
                                onCheckedChange = { on -> onToggleSkill(sk, on) },
                            )
                            MarketIconButton(
                                icon = KettuIcon.Trash,
                                tint = Palette.colors.dangerStrong,
                                onClick = { onRemoveSkill(sk) },
                            )
                        }
                    }
                }
            }
        }

        if (builtInSkills.isNotEmpty() && selectedFilter == InstalledKindFilter.Skills) {
            item(key = "installed_builtin_skills") {
                KettuSectionHeader(title = KettuStrings.t("Built-in skills"), count = builtInSkills.size)
                Spacer(Modifier.height(4.dp))
                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    builtInSkills.forEachIndexed { idx, sk ->
                        if (idx > 0) MarketCardDivider()
                        val isOn = sk.name !in builtInOff && sk.isEnabled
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
                                    Text(text = sk.name, style = KettuType.rowTitle, color = Palette.colors.ink)
                                    KettuTag(
                                        text = KettuStrings.t("Built-in"),
                                        color = Palette.colors.ink3,
                                        background = Palette.colors.subtle,
                                    )
                                }
                                if (sk.description.isNotBlank()) {
                                    Text(
                                        text = sk.description,
                                        style = KettuType.facts,
                                        color = Palette.colors.ink3,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            KettuSwitch(
                                checked = isOn,
                                onCheckedChange = { on -> onToggleBuiltInSkill(sk, on) },
                            )
                        }
                    }
                }
            }
        }

        if (ownSkills.isNotEmpty() && selectedFilter == InstalledKindFilter.Skills) {
            val deduped = ownSkills.distinctBy { it.path.ifBlank { "${it.agentId}:${it.name}" } }
            item(key = "installed_own_skills") {
                KettuSectionHeader(title = KettuStrings.t("Agent skills (read-only)"), count = deduped.size)
                Spacer(Modifier.height(4.dp))
                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    deduped.forEachIndexed { idx, sk ->
                        if (idx > 0) MarketCardDivider()
                        val agName = agentNames[sk.agentId] ?: sk.agentId
                        MarketRowItem(
                            title = sk.name,
                            subtitle = listOfNotNull(agName, sk.description.takeIf { it.isNotBlank() }).joinToString(" · "),
                            icon = KettuIcon.Sparkles,
                            tag = if (sk.enabled) null else KettuStrings.t("Off"),
                            tagTone = "muted",
                            showChevron = false,
                            onClick = {},
                        )
                    }
                }
            }
        }
    }

    // 6. Workflows 板块（统一归位 Installed › Workflows，含启停开关）
    if (selectedFilter == InstalledKindFilter.Overview || selectedFilter == InstalledKindFilter.Workflows) {
        item(key = "installed_workflows") {
            KettuSectionHeader(title = KettuStrings.t("Workflows"), count = workflows.size)
            Spacer(Modifier.height(4.dp))
            if (workflows.isEmpty()) {
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = KettuStrings.t("No workflows on this computer yet. Tap + to add one by URL or paste YAML."),
                        style = KettuType.facts,
                        color = Palette.colors.ink3,
                    )
                }
            } else {
                KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    workflows.forEachIndexed { idx, wf ->
                        if (idx > 0) MarketCardDivider()
                        val stepCount = wf.workflow?.steps?.size ?: 0
                        val statusTone = when {
                            !wf.enabled -> "idle"
                            wf.approval == WorkflowApproval.PENDING || wf.approval == WorkflowApproval.CHANGED -> "warn"
                            wf.problems.isNotEmpty() -> "danger"
                            else -> "ok"
                        }
                        val statusText = when {
                            !wf.enabled -> KettuStrings.t("Off")
                            wf.approval == WorkflowApproval.PENDING -> KettuStrings.t("Needs approval")
                            wf.approval == WorkflowApproval.CHANGED -> KettuStrings.t("Changed")
                            wf.approval == WorkflowApproval.OFFICIAL -> KettuStrings.t("Official")
                            else -> KettuStrings.t("Approved")
                        }
                        val sub = buildList {
                            add(statusText)
                            if (stepCount > 0) add(KettuStrings.tf("%lld steps", stepCount))
                            if (wf.problems.isNotEmpty()) add(KettuStrings.tf("%lld issues", wf.problems.size))
                        }.joinToString(" · ")
                        MarketRowItem(
                            title = wf.name,
                            subtitle = sub,
                            icon = KettuIcon.Workflow,
                            statusDotTone = statusTone,
                            trailing = {
                                KettuSwitch(
                                    checked = wf.enabled,
                                    onCheckedChange = { on -> onToggleWorkflow(wf, on) },
                                )
                            },
                            onClick = { onOpenWorkflowDetail(wf) },
                        )
                    }
                }
            }
        }
    }

    // 7. 沉底只读区：Built-in & External（Claude Code / Codex 代理自带的旧式插件）
    val externalPlugins = ownPlugins?.plugins.orEmpty()
    if (externalPlugins.isNotEmpty() && (selectedFilter == InstalledKindFilter.Plugins || selectedFilter == InstalledKindFilter.Overview)) {
        item(key = "installed_external_plugins") {
            KettuSectionHeader(
                title = KettuStrings.t("Agent's own plugins"),
                count = externalPlugins.size,
            )
            Spacer(Modifier.height(4.dp))
            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                externalPlugins.forEachIndexed { idx, op ->
                    if (idx > 0) MarketCardDivider()
                    val agName = agentNames[op.agentId] ?: op.agentId
                    val sub = listOfNotNull(
                        agName,
                        op.version?.let { "v$it" },
                        KettuStrings.t("Managed by agent"),
                    ).joinToString(" · ")
                    MarketRowItem(
                        title = op.name,
                        subtitle = sub,
                        icon = KettuIcon.Puzzle,
                        tag = if (op.enabled) null else KettuStrings.t("Off"),
                        tagTone = "muted",
                        showChevron = false,
                        onClick = {},
                    )
                }
            }
        }
    }
}

@Composable
private fun InstalledPluginRow(
    plugin: InstalledKettuPlugin,
    locale: String,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val state = plugin.state
    val subParts = buildList {
        add(pluginStateLabel(state))
        plugin.status?.takeIf { it.isNotBlank() }?.let { add(it) }
            ?: run {
                val botsCount = plugin.declaredBotChannels.size
                if (botsCount > 0) add(KettuStrings.tf("%lld bot channels", botsCount))
                else plugin.contents.version?.let { add("v$it") }
            }
        if (plugin.held != null) add(KettuStrings.t("Update waits"))
    }
    MarketRowItem(
        title = plugin.contents.shownTitle(locale),
        subtitle = subParts.joinToString(" · "),
        icon = KettuIcon.Puzzle,
        iconUrl = plugin.contents.icon,
        useInitialFallback = true,
        statusDotTone = pluginStateTone(state),
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state == InstalledKettuPlugin.State.NEEDS_SETUP) {
                    KettuButton(
                        text = KettuStrings.t("Set up (action)"),
                        compact = true,
                        onClick = onClick,
                    )
                }
                KettuSwitch(
                    checked = plugin.enabled,
                    onCheckedChange = onToggle,
                )
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun BuiltinMcpRow(
    server: McpStatus.Server,
    onRetry: () -> Unit,
) {
    val colors = Palette.colors
    val tone = when {
        server.error != null -> "danger"
        server.running -> "ok"
        else -> "idle"
    }
    val sub = server.error ?: KettuStrings.tf("%lld tools · Built-in", server.tools.size)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MarketIconTile(
            title = server.title.ifBlank { server.name },
            fallbackIcon = KettuIcon.Mcp,
            accentBackground = colors.primaryBg,
            accentTint = colors.primaryInk,
            size = 36.dp,
            cornerRadius = 9.dp,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = server.title.ifBlank { "Kettu" },
                    style = KettuType.rowTitle,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                KettuTag(
                    text = KettuStrings.t("Built-in"),
                    color = colors.primaryInk,
                    background = colors.primaryBg,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                MarketStatusDot(tone = tone, size = 6.5.dp)
                if (server.error != null) {
                    SelectionContainer {
                        Text(
                            text = sub,
                            style = KettuType.facts,
                            color = colors.dangerStrong,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = sub,
                        style = KettuType.facts,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (server.error != null || !server.running) {
            KettuButton(
                text = KettuStrings.t("Retry"),
                style = KettuButtonStyle.Subtle,
                compact = true,
                onClick = onRetry,
            )
        }
    }
}

@Composable
private fun InstalledMcpServerRow(
    server: MarketServer,
    connection: MarketConnection?,
    check: McpCheck?,
    insight: McpServerInsight?,
    toolChanges: McpToolChanges?,
    onToggle: (Boolean) -> Unit,
    onConnect: () -> Unit,
    onClick: () -> Unit,
) {
    val shownCheck = McpCheck.shown(check = check, oauth = server.spec.oauthFlow != null, connection = connection)
    val needsSignIn = server.on && server.spec.oauthFlow != null && connection !is MarketConnection.Connected
    val hasChanges = (toolChanges?.count ?: 0) > 0
    val tone = when {
        !server.on -> "idle"
        hasChanges -> "warn"
        else -> mcpCheckTone(shownCheck, server.on)
    }
    val sub = buildList {
        if (hasChanges) {
            add(KettuStrings.tf("%lld tools changed", toolChanges!!.count))
        } else if (shownCheck != null) {
            add(mcpCheckSummary(shownCheck, server.on))
        } else if (insight?.tools != null) {
            add(KettuStrings.tf("%lld tools", insight.tools!!.size))
        } else {
            add(if (server.on) KettuStrings.t("Idle") else KettuStrings.t("Off"))
        }
        val agentSummary = when (val a = server.agents) {
            MarketAgents.All -> KettuStrings.t("All agents")
            is MarketAgents.Some -> KettuStrings.tf("%lld agents", a.ids.size)
        }
        add(agentSummary)
        server.pluginTitle?.let { add(it) }
    }.joinToString(" · ")

    // 固定行尾槽位顺序：条件操作 -> 开关 -> 右箭头
    MarketRowItem(
        title = server.title.ifBlank { server.name },
        subtitle = sub,
        icon = KettuIcon.Mcp,
        siteUrl = server.spec.url,
        statusDotTone = tone,
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    needsSignIn -> {
                        KettuButton(
                            text = KettuStrings.t("Connect"),
                            compact = true,
                            onClick = onConnect,
                        )
                    }
                    hasChanges -> {
                        KettuTag(
                            text = KettuStrings.t("Review (step)"),
                            color = Palette.colors.warning,
                            background = Palette.colors.warningTint,
                        )
                    }
                }
                KettuSwitch(
                    checked = server.on,
                    onCheckedChange = onToggle,
                )
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun TerminalTakeoverRow(
    row: McpTerminalRow,
    agentNames: Map<String, String>,
    onToggle: (Boolean) -> Unit,
    onResolveDrift: () -> Unit,
    onOpenBackups: () -> Unit,
) {
    val colors = Palette.colors
    val title = McpTerminalApps.displayName(row.target, agentNames[row.target])
    val tone = when {
        row.error != null -> "danger"
        row.changed > 0 -> "warn"
        row.on -> "ok"
        else -> "idle"
    }
    val sub = buildList {
        when {
            row.unsupported == "no-bridge" -> add(KettuStrings.t("Bridge unavailable"))
            row.unsupported != null -> add(KettuStrings.t("Format not supported"))
            row.error != null -> add(KettuStrings.tf("Cannot read config (%@)", row.error!!))
            row.changed > 0 -> add(KettuStrings.tf("%lld entries changed outside Kettu", row.changed))
            row.on -> add(KettuStrings.t("Using Kettu's servers"))
            row.own > 0 -> add(KettuStrings.tf("%lld own servers", row.own))
            else -> add(row.file)
        }
        row.shared?.takeIf { it.isNotEmpty() }?.let { sh ->
            add(KettuStrings.tf("Shared with %@", sh.joinToString(", ") { McpTerminalApps.NAMES[it] ?: it }))
        }
    }.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = row.backedUpAt != null || row.changed > 0) {
                if (row.changed > 0) onResolveDrift() else if (row.backedUpAt != null) onOpenBackups()
            }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MarketIconTile(
                title = title,
                fallbackIcon = if (McpTerminalApps.appOf(row.target) != null) KettuIcon.Apps else KettuIcon.Terminal,
                size = 34.dp,
                cornerRadius = 8.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = title, style = KettuType.rowTitle, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    MarketStatusDot(tone = tone, size = 6.5.dp)
                    Text(
                        text = sub,
                        style = KettuType.facts,
                        color = if (row.error != null) colors.dangerStrong else colors.ink3,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            KettuSwitch(
                checked = row.on,
                enabled = !row.switchDisabled,
                onCheckedChange = onToggle,
            )
        }
        if (row.changed > 0 || row.backedUpAt != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (row.changed > 0) {
                    KettuButton(
                        text = KettuStrings.t("Resolve changes"),
                        style = KettuButtonStyle.Subtle,
                        compact = true,
                        onClick = onResolveDrift,
                    )
                }
                if (row.backedUpAt != null) {
                    KettuButton(
                        text = KettuStrings.t("Backups"),
                        style = KettuButtonStyle.Ghost,
                        compact = true,
                        onClick = onOpenBackups,
                    )
                }
            }
        }
    }
}
