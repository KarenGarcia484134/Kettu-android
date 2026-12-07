package sh.kettu.android.ui.bots

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.HostSystemIcon
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuMonoFont
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.DropdownMenu
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuSegmentedControl
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.session.SessionBackButton
import sh.kettu.kit.model.BotChanges
import sh.kettu.kit.model.BotChannelMode
import sh.kettu.kit.model.BotCheckFolderResult
import sh.kettu.kit.model.BotCollab
import sh.kettu.kit.model.BotExportResult
import sh.kettu.kit.model.BotGrant
import sh.kettu.kit.model.BotGrantLevel
import sh.kettu.kit.model.BotHandoffStatus
import sh.kettu.kit.model.BotLimits
import sh.kettu.kit.model.BotNotify
import sh.kettu.kit.model.BotSshGrantLevel
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.BotWebhookSecretResult
import sh.kettu.kit.model.ConfigOption
import sh.kettu.kit.model.ManagedSshServer
import sh.kettu.kit.model.Routine
import sh.kettu.kit.model.menuAgents

/**
 * 5-tab instant-save Bot Settings screen matching iOS `BotSettingsView.swift`:
 * 1. Role (identity header + avatar picker, `ROLE.md` editor, Agent/Model/Effort/Default chat level)
 * 2. Resources (unified `BotGrant` list for Projects, Folders, Computers, Managed SSH + Full-access confirm)
 * 3. Collab (accept handoffs, Private Bot, exceptions list, recent handoffs)
 * 4. Entries (installed chat channels + Webhooks)
 * 5. Advanced (Notifications, Guardrails & limits, Move home computer, Reset main, Pause, Export `.zip`, Delete)
 */
@Composable
fun BotSettingsScreen(
    app: AppModel,
    host: HostModel,
    botId: String,
    initialTab: BotSettingsTab = BotSettingsTab.Role,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val _lang = LocalLanguageVersion.current
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val hostState by host.state.collectAsState()
    val bot = hostState.bot(botId)
    val isOnline = hostState.effectiveLinkVisual() == HostLinkVisual.Online

    var selectedTab by rememberSaveable(host.id, botId, initialTab) { mutableStateOf(initialTab) }

    LaunchedEffect(host.id, botId, isOnline) {
        if (isOnline) {
            host.refreshBot(botId)
            host.refreshBotTargets(botId)
            host.refreshSshServers()
            host.refreshBotChannels()
            if (hostState.agentOptions.isEmpty()) {
                host.refreshAgentOptions()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
    ) {
        // Top bar + 5 horizontal pill tabs
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.app)
                .statusBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SessionBackButton(otherWaitingCount = 0, onClick = onBack)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = KettuStrings.t("Bot settings"),
                        style = KettuType.navTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.ink,
                    )
                    if (bot != null) {
                        Text(
                            text = "${bot.name} · ${hostState.name}",
                            style = KettuType.tag,
                            color = colors.ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 5 pill tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BotSettingsTab.entries.forEach { tab ->
                    val selected = tab == selectedTab
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(if (selected) colors.primaryInk else colors.card)
                            .border(0.5.dp, if (selected) colors.primaryInk else colors.line, shape)
                            .clickable { selectedTab = tab }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = tab.localizedTitle(),
                            style = KettuType.tag.copy(
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (selected) Color.White else colors.ink2,
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
        }

        if (bot == null) {
            BotDetailEmptyStage(
                icon = KettuIcon.Bot,
                title = KettuStrings.t("Bot not found"),
            )
            return
        }

        fun instantUpdate(changes: BotChanges, successToast: String? = null) {
            if (!isOnline) return
            scope.launch {
                host.updateBot(bot.id, changes)
                    .onSuccess { if (successToast != null) app.showToast(successToast) }
                    .onFailure { app.showToast(it.message ?: KettuStrings.t("Save failed")) }
            }
        }

        when (selectedTab) {
            BotSettingsTab.Role -> BotSettingsRoleTab(
                app = app,
                host = host,
                hostState = hostState,
                bot = bot,
                isOnline = isOnline,
                onUpdate = ::instantUpdate,
            )

            BotSettingsTab.Resources -> BotSettingsResourcesTab(
                host = host,
                hostState = hostState,
                bot = bot,
                isOnline = isOnline,
                onUpdateGrants = { nextGrants ->
                    instantUpdate(BotChanges(grants = nextGrants))
                },
            )

            BotSettingsTab.Collab -> BotSettingsCollabTab(
                hostState = hostState,
                bot = bot,
                isOnline = isOnline,
                onUpdateCollab = { next -> instantUpdate(BotChanges(collab = next)) },
            )

            BotSettingsTab.Entries -> BotSettingsEntriesTab(
                app = app,
                host = host,
                hostState = hostState,
                bot = bot,
                isOnline = isOnline,
                onNavigate = onNavigate,
            )

            BotSettingsTab.Advanced -> BotSettingsAdvancedTab(
                app = app,
                host = host,
                hostState = hostState,
                bot = bot,
                isOnline = isOnline,
                onUpdate = ::instantUpdate,
                onDeleted = onDeleted,
            )
        }
    }
}

// ============================================================================
// Tab 1: Role (Identity, ROLE.md, Agent / Model / Effort / Default Chat Level)
// ============================================================================

@Composable
private fun BotSettingsRoleTab(
    app: AppModel,
    host: HostModel,
    hostState: HostUiState,
    bot: BotView,
    isOnline: Boolean,
    onUpdate: (BotChanges, String?) -> Unit,
) {
    val colors = Palette.colors
    var name by remember(bot.id, bot.name) { mutableStateOf(bot.name) }
    var handle by remember(bot.id, bot.handle) { mutableStateOf(bot.handle) }
    var description by remember(bot.id, bot.description) { mutableStateOf(bot.description) }
    var roleText by remember(bot.id, bot.roleMarkdown) { mutableStateOf(bot.roleMarkdown) }
    var avatarPickerOpen by remember { mutableStateOf(false) }
    var agentMenuOpen by remember { mutableStateOf(false) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var effortMenuOpen by remember { mutableStateOf(false) }
    var levelMenuOpen by remember { mutableStateOf(false) }

    val identityDirty = name.trim() != bot.name || handle.trim() != bot.handle || description.trim() != bot.description
    val roleDirty = roleText != bot.roleMarkdown

    val availableAgents = remember(hostState.agents) {
        val listed = hostState.agents.menuAgents()
        if (listed.isNotEmpty()) listed else hostState.agents
    }
    val agentEntry = remember(hostState.agentOptions, bot.agentId) {
        hostState.agentOptions.firstOrNull { it.agentId == bot.agentId }
    }
    val modelChoices = remember(agentEntry) {
        agentEntry?.config
            ?.firstOrNull { it.category == ConfigOption.Category.MODEL && !it.isBoolean }
            ?.choices
            .orEmpty()
    }
    // Respect noLevels: effortOption(effectiveModel) returns null for models without reasoning levels.
    val effectiveModelId = bot.model?.takeIf { it.isNotBlank() }
        ?: (agentEntry?.config?.firstOrNull { it.category == ConfigOption.Category.MODEL }?.value as? sh.kettu.kit.model.ConfigValue.Text)?.value
    val effortOption = remember(agentEntry, effectiveModelId) {
        agentEntry?.effortOption(effectiveModelId)
    }
    val effortChoices = effortOption?.choices.orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Identity card
        item(key = "role_identity") {
            BotFormSectionCard(title = KettuStrings.t("Identity")) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(enabled = isOnline) { avatarPickerOpen = true },
                        ) {
                            BotAvatarView(
                                avatar = bot.avatar,
                                name = bot.name,
                                size = 58.dp,
                                botId = bot.id,
                                host = host,
                                status = bot.effectiveStatus,
                                isPrivate = bot.isPrivate,
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            BotInlineField(
                                value = name,
                                onValueChange = { name = it.take(48) },
                                placeholder = KettuStrings.t("Bot name"),
                            )
                            BotInlineField(
                                value = handle,
                                onValueChange = { raw ->
                                    handle = raw.lowercase().filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(24)
                                },
                                placeholder = "@handle",
                                mono = true,
                            )
                        }
                    }
                    BotInlineField(
                        value = description,
                        onValueChange = { description = it.take(200) },
                        placeholder = KettuStrings.t("Summary"),
                    )
                    if (identityDirty && isOnline) {
                        KettuButton(
                            text = KettuStrings.t("Save identity"),
                            style = KettuButtonStyle.Primary,
                            compact = true,
                            enabled = name.trim().isNotEmpty(),
                            onClick = {
                                onUpdate(
                                    BotChanges(
                                        name = name.trim(),
                                        handle = handle.trim().takeIf { it.isNotEmpty() },
                                        description = description.trim(),
                                    ),
                                    KettuStrings.t("Saved"),
                                )
                            },
                        )
                    }
                }
            }
        }

        // ROLE.md card
        item(key = "role_md") {
            val updatedAt = BotV2Labels.formatRelativeTime(bot.roleChangedAt)
            BotFormSectionCard(
                title = "ROLE.md",
                headerTrailing = if (updatedAt.isNotBlank()) {
                    { Text(KettuStrings.tf("Updated %@", updatedAt), style = KettuType.tag, color = colors.faint) }
                } else null,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (roleText.isEmpty()) {
                            Text(
                                text = KettuStrings.t("Write instructions, boundaries, and delivery preferences…"),
                                style = KettuType.facts,
                                color = colors.faint,
                            )
                        }
                        BasicTextField(
                            value = roleText,
                            onValueChange = { roleText = it },
                            minLines = 5,
                            maxLines = 16,
                            textStyle = KettuType.code.copy(fontSize = 13.sp, color = colors.ink),
                            cursorBrush = SolidColor(colors.control),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (roleDirty && isOnline) {
                        KettuButton(
                            text = KettuStrings.t("Save ROLE.md"),
                            style = KettuButtonStyle.Primary,
                            compact = true,
                            onClick = { onUpdate(BotChanges(roleMarkdown = roleText), KettuStrings.t("ROLE.md saved")) },
                        )
                    }
                }
            }
        }

        // Default engine & chat level
        item(key = "role_engine") {
            BotFormSectionCard(title = KettuStrings.t("Defaults")) {
                // Agent
                Box {
                    val agentName = availableAgents.firstOrNull { it.id == bot.agentId }?.name ?: bot.agentId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = isOnline && availableAgents.isNotEmpty()) { agentMenuOpen = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AgentMark(agentId = bot.agentId, size = 18.dp)
                        Text(text = KettuStrings.t("Agent"), style = KettuType.facts, color = colors.ink3)
                        Spacer(Modifier.weight(1f))
                        Text(text = agentName, style = KettuType.facts.copy(fontWeight = FontWeight.Medium), color = colors.ink)
                        KettuIconView(icon = KettuIcon.ChevronDown, size = 14.dp, tint = colors.ink3)
                    }
                    DropdownMenu(
                        expanded = agentMenuOpen,
                        onDismissRequest = { agentMenuOpen = false },
                        containerColor = colors.raised,
                    ) {
                        availableAgents.forEach { a ->
                            DropdownMenuItem(
                                text = { Text(a.name, style = KettuType.facts, color = colors.ink) },
                                trailingIcon = if (a.id == bot.agentId) {
                                    { KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control) }
                                } else null,
                                onClick = {
                                    agentMenuOpen = false
                                    onUpdate(BotChanges(agentId = a.id, clearModel = true, clearEffort = true), null)
                                },
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)

                // Model
                Box {
                    val modelLabel = modelChoices.firstOrNull { it.value == bot.model }?.name
                        ?: bot.model?.takeIf { it.isNotBlank() }
                        ?: KettuStrings.t("Agent default")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = isOnline && modelChoices.isNotEmpty()) { modelMenuOpen = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(text = KettuStrings.t("Model"), style = KettuType.facts, color = colors.ink3)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = modelLabel,
                            style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (modelChoices.isNotEmpty()) {
                            KettuIconView(icon = KettuIcon.ChevronDown, size = 14.dp, tint = colors.ink3)
                        }
                    }
                    DropdownMenu(
                        expanded = modelMenuOpen,
                        onDismissRequest = { modelMenuOpen = false },
                        containerColor = colors.raised,
                    ) {
                        DropdownMenuItem(
                            text = { Text(KettuStrings.t("Agent default"), style = KettuType.facts, color = colors.ink) },
                            trailingIcon = if (bot.model.isNullOrBlank()) {
                                { KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control) }
                            } else null,
                            onClick = {
                                modelMenuOpen = false
                                onUpdate(BotChanges(clearModel = true, clearEffort = true), null)
                            },
                        )
                        modelChoices.forEach { ch ->
                            DropdownMenuItem(
                                text = { Text(ch.name, style = KettuType.facts, color = colors.ink) },
                                trailingIcon = if (ch.value == bot.model) {
                                    { KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control) }
                                } else null,
                                onClick = {
                                    modelMenuOpen = false
                                    onUpdate(BotChanges(model = ch.value, clearEffort = true), null)
                                },
                            )
                        }
                    }
                }

                // Effort (only when the model supports reasoning levels)
                if (effortChoices.isNotEmpty()) {
                    HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                    Box {
                        val effortLabel = effortChoices.firstOrNull { it.value == bot.effort }?.name
                            ?: bot.effort?.takeIf { it.isNotBlank() }
                            ?: KettuStrings.t("Default")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = isOnline) { effortMenuOpen = true }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(text = KettuStrings.t("Reasoning effort"), style = KettuType.facts, color = colors.ink3)
                            Spacer(Modifier.weight(1f))
                            Text(text = effortLabel, style = KettuType.facts.copy(fontWeight = FontWeight.Medium), color = colors.ink)
                            KettuIconView(icon = KettuIcon.ChevronDown, size = 14.dp, tint = colors.ink3)
                        }
                        DropdownMenu(
                            expanded = effortMenuOpen,
                            onDismissRequest = { effortMenuOpen = false },
                            containerColor = colors.raised,
                        ) {
                            DropdownMenuItem(
                                text = { Text(KettuStrings.t("Default"), style = KettuType.facts, color = colors.ink) },
                                trailingIcon = if (bot.effort.isNullOrBlank()) {
                                    { KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control) }
                                } else null,
                                onClick = {
                                    effortMenuOpen = false
                                    onUpdate(BotChanges(clearEffort = true), null)
                                },
                            )
                            effortChoices.forEach { ch ->
                                DropdownMenuItem(
                                    text = { Text(ch.name, style = KettuType.facts, color = colors.ink) },
                                    trailingIcon = if (ch.value == bot.effort) {
                                        { KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control) }
                                    } else null,
                                    onClick = {
                                        effortMenuOpen = false
                                        onUpdate(BotChanges(effort = ch.value), null)
                                    },
                                )
                            }
                        }
                    }
                }

                // Default chat level
                HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                Box {
                    val curLevel = bot.chatLevel ?: BotView.DEFAULT_CHAT_LEVEL
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = isOnline) { levelMenuOpen = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(text = KettuStrings.t("Default chat level"), style = KettuType.facts, color = colors.ink3)
                        Spacer(Modifier.weight(1f))
                        BotGrantLevelPill(curLevel)
                        KettuIconView(icon = KettuIcon.ChevronDown, size = 14.dp, tint = colors.ink3)
                    }
                    DropdownMenu(
                        expanded = levelMenuOpen,
                        onDismissRequest = { levelMenuOpen = false },
                        containerColor = colors.raised,
                    ) {
                        BotGrantLevel.entries.forEach { lvl ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            text = BotV2Labels.grantLevelLabel(lvl),
                                            style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                                            color = if (lvl == BotGrantLevel.FULL) colors.dangerStrong else colors.ink,
                                        )
                                        Text(text = BotV2Labels.grantLevelSummary(lvl), style = KettuType.tag, color = colors.ink3)
                                    }
                                },
                                trailingIcon = if (lvl == curLevel) {
                                    { KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control) }
                                } else null,
                                onClick = {
                                    levelMenuOpen = false
                                    onUpdate(BotChanges(chatLevel = lvl), null)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (avatarPickerOpen) {
        BotAvatarPickerSheet(
            initialAvatar = bot.avatar,
            botName = bot.name,
            host = host,
            botId = bot.id,
            onPick = { picked ->
                if (picked !is sh.kettu.kit.model.BotAvatar.Image) {
                    onUpdate(BotChanges(avatar = picked), KettuStrings.t("Avatar updated"))
                } else {
                    app.showToast(KettuStrings.t("Avatar updated"))
                }
            },
            onDismiss = { avatarPickerOpen = false },
        )
    }
}

// ============================================================================
// Tab 2: Resources (Unified BotGrant list + Full access danger confirm + Add)
// ============================================================================

@Composable
private fun BotSettingsResourcesTab(
    host: HostModel,
    hostState: HostUiState,
    bot: BotView,
    isOnline: Boolean,
    onUpdateGrants: (List<BotGrant>) -> Unit,
) {
    val colors = Palette.colors
    val grants = bot.effectiveGrants
    var addOpen by remember { mutableStateOf(false) }
    var pendingFullConfirm by remember { mutableStateOf<BotGrant?>(null) }

    fun applyLevel(grant: BotGrant, level: BotGrantLevel) {
        if (level == BotGrantLevel.FULL && !grant.isFullAccess) {
            pendingFullConfirm = grant
            return
        }
        val next = grants.map { if (it.id == grant.id) it.withLevel(level) else it }
        onUpdateGrants(next)
    }

    fun applySshLevel(grant: BotGrant.Ssh, level: BotSshGrantLevel) {
        val next = grants.map { if (it.id == grant.id) it.withSshLevel(level) else it }
        onUpdateGrants(next)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "res_add_cta") {
            KettuButton(
                text = KettuStrings.t("Add resource"),
                icon = KettuIcon.Plus,
                style = KettuButtonStyle.Primary,
                enabled = isOnline,
                modifier = Modifier.fillMaxWidth(),
                onClick = { addOpen = true },
            )
        }

        if (grants.isEmpty()) {
            item(key = "res_empty") {
                BotDetailEmptyStage(
                    icon = KettuIcon.Shield,
                    title = KettuStrings.t("No resources granted yet"),
                    subtitle = KettuStrings.tf(
                        "Grant %@ access to projects, folders, computers, or Managed SSH servers.",
                        bot.name,
                    ),
                )
            }
        } else {
            item(key = "res_list") {
                BotFormSectionCard(
                    title = KettuStrings.tf("Granted resources (%lld)", grants.size.toLong()),
                    footer = KettuStrings.t("Outside channels and webhooks never exceed Commands even if a resource has Full access."),
                ) {
                    grants.forEachIndexed { idx, grant ->
                        var levelMenuOpen by remember(grant.id) { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            KettuIconView(
                                icon = BotV2Labels.grantKindIcon(grant),
                                size = 17.dp,
                                tint = if (grant.isFullAccess) colors.dangerStrong else colors.ink2,
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = BotV2Labels.grantTitle(grant),
                                    style = KettuType.rowTitle.copy(fontSize = 14.5.sp),
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = BotV2Labels.grantSubtitle(grant, hostState.name),
                                    style = KettuType.tag,
                                    color = colors.ink3,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Box {
                                Box(
                                    modifier = Modifier.clickable(enabled = isOnline) { levelMenuOpen = true },
                                ) {
                                    when (grant) {
                                        is BotGrant.Ssh -> BotSshLevelPill(grant.level)
                                        is BotGrant.Project -> BotGrantLevelPill(grant.level)
                                        is BotGrant.Folder -> BotGrantLevelPill(grant.level)
                                        is BotGrant.Computer -> BotGrantLevelPill(grant.level)
                                    }
                                }
                                DropdownMenu(
                                    expanded = levelMenuOpen,
                                    onDismissRequest = { levelMenuOpen = false },
                                    containerColor = colors.raised,
                                ) {
                                    if (grant is BotGrant.Ssh) {
                                        BotSshGrantLevel.entries.forEach { lvl ->
                                            DropdownMenuItem(
                                                text = { Text(BotV2Labels.sshLevelLabel(lvl), style = KettuType.facts, color = colors.ink) },
                                                trailingIcon = if (grant.level == lvl) {
                                                    { KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control) }
                                                } else null,
                                                onClick = {
                                                    levelMenuOpen = false
                                                    applySshLevel(grant, lvl)
                                                },
                                            )
                                        }
                                    } else {
                                        BotGrantLevel.entries.forEach { lvl ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = BotV2Labels.grantLevelLabel(lvl),
                                                        style = KettuType.facts,
                                                        color = if (lvl == BotGrantLevel.FULL) colors.dangerStrong else colors.ink,
                                                    )
                                                },
                                                onClick = {
                                                    levelMenuOpen = false
                                                    applyLevel(grant, lvl)
                                                },
                                            )
                                        }
                                    }
                                    HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                                    DropdownMenuItem(
                                        text = { Text(KettuStrings.t("Remove"), style = KettuType.facts, color = colors.dangerStrong) },
                                        leadingIcon = { KettuIconView(icon = KettuIcon.Trash, size = 14.dp, tint = colors.dangerStrong) },
                                        onClick = {
                                            levelMenuOpen = false
                                            onUpdateGrants(grants.filterNot { it.id == grant.id })
                                        },
                                    )
                                }
                            }
                        }
                        if (idx < grants.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                        }
                    }
                }
            }
        }
    }

    if (addOpen) {
        BotAddResourceSheet(
            host = host,
            existingGrants = grants,
            onAdd = { added ->
                addOpen = false
                if (added.isFullAccess) {
                    pendingFullConfirm = added
                } else {
                    onUpdateGrants(BotGrant.merging(grants, listOf(added)))
                }
            },
            onDismiss = { addOpen = false },
        )
    }

    pendingFullConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingFullConfirm = null },
            containerColor = colors.card,
            title = { Text(KettuStrings.t("Grant Full access?"), style = KettuType.navTitle, color = colors.dangerStrong) },
            text = {
                Text(
                    text = KettuStrings.tf(
                        "%@ will be able to edit files and run commands in “%@” without asking for confirmation each step.",
                        bot.name,
                        BotV2Labels.grantTitle(target),
                    ),
                    style = KettuType.body,
                    color = colors.ink2,
                )
            },
            dismissButton = {
                TextButton(onClick = { pendingFullConfirm = null }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val g = target.withLevel(BotGrantLevel.FULL)
                        pendingFullConfirm = null
                        onUpdateGrants(BotGrant.merging(grants, listOf(g)))
                    },
                ) {
                    Text(KettuStrings.t("Grant Full access"), color = colors.dangerStrong)
                }
            },
        )
    }
}

// ============================================================================
// Tab 3: Collab (Handoffs, Private Bot, Exceptions, Recent Handoffs)
// ============================================================================

@Composable
private fun BotSettingsCollabTab(
    hostState: HostUiState,
    bot: BotView,
    isOnline: Boolean,
    onUpdateCollab: (BotCollab) -> Unit,
) {
    val colors = Palette.colors
    val collab = bot.collab ?: BotCollab.STANDARD
    val otherBots = remember(hostState.bots, bot.id) { hostState.bots.filter { it.id != bot.id } }
    val recentHandoffs = bot.handoffs.orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "collab_toggles") {
            BotFormSectionCard(
                title = KettuStrings.t("Collaboration"),
                footer = KettuStrings.t("Private Bots are hidden from other Bots and only work in direct chats."),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(text = KettuStrings.t("Accept handoffs"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink)
                        Text(text = KettuStrings.t("Allow other Bots on this computer to delegate work here."), style = KettuType.tag, color = colors.ink3)
                    }
                    KettuSwitch(
                        checked = collab.acceptHandoffs,
                        enabled = isOnline && !collab.isPrivate,
                        onCheckedChange = { onUpdateCollab(collab.copy(acceptHandoffs = it)) },
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(text = KettuStrings.t("Private Bot"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink)
                        Text(text = KettuStrings.t("Hidden from other Bots and outside group chats."), style = KettuType.tag, color = colors.ink3)
                    }
                    KettuSwitch(
                        checked = collab.isPrivate,
                        enabled = isOnline,
                        onCheckedChange = { priv ->
                            onUpdateCollab(
                                collab.copy(
                                    isPrivate = priv,
                                    acceptHandoffs = if (priv) false else collab.acceptHandoffs,
                                ),
                            )
                        },
                    )
                }
            }
        }

        if (otherBots.isNotEmpty() && !collab.isPrivate) {
            item(key = "collab_exceptions") {
                val title = if (collab.acceptHandoffs) {
                    KettuStrings.t("Blocked Bots")
                } else {
                    KettuStrings.t("Allowed exceptions")
                }
                BotFormSectionCard(title = title) {
                    otherBots.forEachIndexed { idx, other ->
                        val isException = other.id in collab.exceptions
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = isOnline) {
                                    val next = if (isException) {
                                        collab.exceptions - other.id
                                    } else {
                                        collab.exceptions + other.id
                                    }
                                    onUpdateCollab(collab.copy(exceptions = next))
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BotAvatarView(avatar = other.avatar, name = other.name, size = 28.dp)
                            Text(
                                text = other.name,
                                style = KettuType.rowTitle.copy(fontSize = 14.5.sp),
                                color = colors.ink,
                                modifier = Modifier.weight(1f),
                            )
                            if (isException) {
                                KettuIconView(icon = KettuIcon.Check, size = 16.dp, tint = colors.control)
                            }
                        }
                        if (idx < otherBots.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                        }
                    }
                }
            }
        }

        if (recentHandoffs.isNotEmpty()) {
            item(key = "collab_recent") {
                BotFormSectionCard(title = KettuStrings.t("Recent handoffs")) {
                    recentHandoffs.take(10).forEachIndexed { idx, ho ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = ho.title.ifBlank { KettuStrings.t("Handoff") },
                                    style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = BotV2Labels.formatRelativeTime(ho.createdAt),
                                    style = KettuType.tag,
                                    color = colors.ink3,
                                )
                            }
                            BotMiniTag(
                                text = when (ho.status) {
                                    BotHandoffStatus.RUNNING -> KettuStrings.t("Running")
                                    BotHandoffStatus.COMPLETED -> KettuStrings.t("Done")
                                    BotHandoffStatus.FAILED -> KettuStrings.t("Failed")
                                },
                                fg = when (ho.status) {
                                    BotHandoffStatus.RUNNING -> colors.fox
                                    BotHandoffStatus.COMPLETED -> colors.success
                                    BotHandoffStatus.FAILED -> colors.dangerStrong
                                },
                                bg = when (ho.status) {
                                    BotHandoffStatus.RUNNING -> colors.controlTint
                                    BotHandoffStatus.COMPLETED -> colors.successTint
                                    BotHandoffStatus.FAILED -> colors.dangerTint
                                },
                            )
                        }
                        if (idx < minOf(recentHandoffs.lastIndex, 9)) {
                            HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// Tab 4: Entries (Installed Chat Channels + Webhooks)
// ============================================================================

@Composable
private fun BotSettingsEntriesTab(
    app: AppModel,
    host: HostModel,
    hostState: HostUiState,
    bot: BotView,
    isOnline: Boolean,
    onNavigate: (AppRoute) -> Unit,
) {
    val colors = Palette.colors
    val locale = if (KettuStrings.isChinese()) "zh-CN" else "en"
    val channels = hostState.botChannels
    val webhooks = bot.webhooks.orEmpty()
    var newWebhookOpen by remember { mutableStateOf(false) }
    var secretResult by remember { mutableStateOf<BotWebhookSecretResult?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Installed chat channels
        item(key = "entries_channels") {
            BotFormSectionCard(title = KettuStrings.t("Chat channels")) {
                if (channels.isEmpty()) {
                    Text(
                        text = KettuStrings.t("No channel plugins installed on this computer. Install Telegram, Discord, Slack, or Feishu from Marketplace."),
                        style = KettuType.facts,
                        color = colors.ink3,
                        modifier = Modifier.padding(14.dp),
                    )
                } else {
                    channels.forEachIndexed { idx, ch ->
                        val conn = ch.connection(bot.id)
                        val binding = bot.binding(ch.channelKey)
                        val connected = if (ch.effectiveMode == BotChannelMode.CONNECTIONS) {
                            conn?.active == true
                        } else {
                            binding?.enabled == true
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onNavigate(AppRoute.BotChannelEntry(host.id, bot.id, ch.channelKey))
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BotPluginIconTile(label = ch.displayShortLabel, size = 34.dp)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = ch.localizedTitle(locale),
                                    style = KettuType.rowTitle.copy(fontSize = 15.sp),
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sub = when {
                                    conn?.conflict == true -> KettuStrings.t("Credential conflict")
                                    conn?.identity != null -> conn.identity!!.label
                                    connected -> KettuStrings.t("Connected")
                                    else -> KettuStrings.t("Not connected")
                                }
                                Text(
                                    text = sub,
                                    style = KettuType.tag,
                                    color = if (conn?.conflict == true) colors.dangerStrong else colors.ink3,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (connected) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(colors.success),
                                )
                            }
                            KettuIconView(icon = KettuIcon.ChevronRight, size = 14.dp, tint = colors.faint)
                        }
                        if (idx < channels.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                        }
                    }
                }
            }
        }

        // Webhooks
        item(key = "entries_webhooks") {
            BotFormSectionCard(
                title = KettuStrings.t("Webhooks"),
                headerTrailing = if (isOnline) {
                    {
                        Text(
                            text = KettuStrings.t("+ New"),
                            style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.control,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { newWebhookOpen = true }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                } else null,
            ) {
                if (webhooks.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = isOnline) { newWebhookOpen = true }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KettuIconView(icon = KettuIcon.PlusCircle, size = 17.dp, tint = colors.control)
                        Text(
                            text = KettuStrings.t("Create a signed webhook trigger (CI, GitHub, alerts)"),
                            style = KettuType.facts,
                            color = colors.ink2,
                        )
                    }
                } else {
                    webhooks.forEachIndexed { idx, wh ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onNavigate(AppRoute.BotWebhookDetail(host.id, bot.id, wh.id))
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            KettuIconView(
                                icon = KettuIcon.Bolt,
                                size = 17.dp,
                                tint = if (wh.enabled) colors.control else colors.ink3,
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = wh.name.ifBlank { wh.id },
                                    style = KettuType.rowTitle.copy(fontSize = 14.5.sp),
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (wh.enabled) KettuStrings.t("Enabled (status)") else KettuStrings.t("Disabled"),
                                    style = KettuType.tag,
                                    color = if (wh.enabled) colors.success else colors.ink3,
                                )
                            }
                            BotGrantLevelPill(wh.maxLevel)
                            KettuIconView(icon = KettuIcon.ChevronRight, size = 14.dp, tint = colors.faint)
                        }
                        if (idx < webhooks.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                        }
                    }
                }
            }
        }
    }

    if (newWebhookOpen) {
        BotNewWebhookSheet(
            host = host,
            bot = bot,
            onCreated = { secret ->
                newWebhookOpen = false
                secretResult = secret
            },
            onDismiss = { newWebhookOpen = false },
        )
    }

    secretResult?.let { secret ->
        BotWebhookSecretSheet(
            result = secret,
            onCopied = { app.showToast(KettuStrings.t("Copied")) },
            onDismiss = { secretResult = null },
        )
    }
}

// ============================================================================
// Tab 5: Advanced (Notify, Limits, Move Home, Reset Main, Pause, Export, Delete)
// ============================================================================

@Composable
private fun BotSettingsAdvancedTab(
    app: AppModel,
    host: HostModel,
    hostState: HostUiState,
    bot: BotView,
    isOnline: Boolean,
    onUpdate: (BotChanges, String?) -> Unit,
    onDeleted: () -> Unit,
) {
    val colors = Palette.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appState by app.state.collectAsState()

    val notify = bot.notify ?: BotNotify.STANDARD
    val limits = bot.limits
    val otherOnlineHosts = appState.hosts.filter {
        it.id != host.id && it.state.collectAsState().value.effectiveLinkVisual() == HostLinkVisual.Online
    }

    var moveMenuOpen by remember { mutableStateOf(false) }
    var confirmResetMain by remember { mutableStateOf(false) }
    var showDeleteSheet by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<BotExportResult?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val payload = pendingExport
        pendingExport = null
        if (payload == null || uri == null) {
            exporting = false
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(payload.bytes) }
                        ?: error("Cannot open output stream")
                }
            }.onSuccess {
                app.showToast(KettuStrings.t("Backup exported"))
            }.onFailure { err ->
                app.showToast(err.message ?: KettuStrings.t("Couldn't save it"))
            }
            exporting = false
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Notifications
        item(key = "adv_notify") {
            BotFormSectionCard(title = KettuStrings.t("Notifications")) {
                BotSwitchRow(
                    title = KettuStrings.t("Needs your approval"),
                    checked = notify.waiting,
                    enabled = isOnline,
                    onCheckedChange = { onUpdate(BotChanges(notify = notify.copy(waiting = it)), null) },
                )
                HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                BotSwitchRow(
                    title = KettuStrings.t("Task finished"),
                    checked = notify.done,
                    enabled = isOnline,
                    onCheckedChange = { onUpdate(BotChanges(notify = notify.copy(done = it)), null) },
                )
                HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                BotSwitchRow(
                    title = KettuStrings.t("Task failed"),
                    checked = notify.failed,
                    enabled = isOnline,
                    onCheckedChange = { onUpdate(BotChanges(notify = notify.copy(failed = it)), null) },
                )
            }
        }

        // 可选防跑飞限额（默认四项全部无限制，点击可按需切换上限或恢复无限制）
        item(key = "adv_limits") {
            BotFormSectionCard(title = KettuStrings.t("Optional limits")) {
                BotOptionalLimitRow(
                    title = KettuStrings.t("At the same time"),
                    hint = KettuStrings.t("Unlimited by default; set a cap to queue extra jobs first come, first served"),
                    value = limits.maxConcurrent,
                    choices = botLimitChoicesWithCurrent(BOT_CONCURRENT_CHOICES, limits.maxConcurrent),
                    formatValue = { count ->
                        if (count == null) {
                            KettuStrings.t("Unlimited")
                        } else {
                            KettuStrings.tf("^[%lld session](inflect: true)", count.toLong())
                        }
                    },
                    enabled = isOnline,
                    onChange = { onUpdate(BotChanges(limits = limits.copy(maxConcurrent = it)), null) },
                )
                HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                BotOptionalLimitRow(
                    title = KettuStrings.t("A day at most"),
                    hint = KettuStrings.t("Unlimited by default; caps unattended triggers only (your direct chats are never blocked)"),
                    value = limits.maxDaily,
                    choices = botLimitChoicesWithCurrent(BOT_DAILY_CHOICES, limits.maxDaily),
                    formatValue = { count ->
                        if (count == null) {
                            KettuStrings.t("Unlimited")
                        } else {
                            KettuStrings.tf("^[%lld session](inflect: true)", count.toLong())
                        }
                    },
                    enabled = isOnline,
                    onChange = { onUpdate(BotChanges(limits = limits.copy(maxDaily = it)), null) },
                )
                HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                BotOptionalLimitRow(
                    title = KettuStrings.t("Time limit for triggered sessions"),
                    hint = KettuStrings.t("Unlimited by default; counts working time only, not time waiting for you or a computer"),
                    value = limits.timeLimitMinutes,
                    choices = botLimitChoicesWithCurrent(Routine.TIME_LIMITS, limits.timeLimitMinutes),
                    formatValue = { minutes ->
                        if (minutes == null) {
                            KettuStrings.t("Unlimited")
                        } else {
                            formatBotTimeLimitMinutes(minutes)
                        }
                    },
                    enabled = isOnline,
                    onChange = { onUpdate(BotChanges(limits = limits.copy(timeLimitMinutes = it)), null) },
                )
                HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                BotOptionalLimitRow(
                    title = KettuStrings.t("Unattended back-and-forth"),
                    hint = KettuStrings.t("Unlimited by default; pauses unattended report wakeups after this many rounds"),
                    value = limits.maxUnattendedRounds,
                    choices = botLimitChoicesWithCurrent(BOT_UNATTENDED_ROUND_CHOICES, limits.maxUnattendedRounds),
                    formatValue = { rounds ->
                        if (rounds == null) {
                            KettuStrings.t("Unlimited")
                        } else {
                            KettuStrings.tf("^[%lld round](inflect: true)", rounds.toLong())
                        }
                    },
                    enabled = isOnline,
                    onChange = { onUpdate(BotChanges(limits = limits.copy(maxUnattendedRounds = it)), null) },
                )
            }
        }

        // Home computer + move home
        item(key = "adv_home") {
            BotFormSectionCard(title = KettuStrings.t("Home computer")) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HostSystemIcon(system = hostState.platform, size = 18.dp, tint = colors.ink2)
                    Text(
                        text = hostState.name,
                        style = KettuType.rowTitle.copy(fontSize = 15.sp),
                        color = colors.ink,
                        modifier = Modifier.weight(1f),
                    )
                    if (otherOnlineHosts.isNotEmpty() && isOnline) {
                        Box {
                            Text(
                                text = KettuStrings.t("Move…"),
                                style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.control,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .clickable { moveMenuOpen = true }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                            DropdownMenu(
                                expanded = moveMenuOpen,
                                onDismissRequest = { moveMenuOpen = false },
                                containerColor = colors.raised,
                            ) {
                                otherOnlineHosts.forEach { target ->
                                    DropdownMenuItem(
                                        text = { Text(target.state.value.name, style = KettuType.facts, color = colors.ink) },
                                        onClick = {
                                            moveMenuOpen = false
                                            scope.launch {
                                                host.moveBotHome(bot.id, target.id)
                                                    .onSuccess {
                                                        app.showToast(KettuStrings.tf("Moved to %@", target.state.value.name))
                                                        onDeleted()
                                                    }
                                                    .onFailure { app.showToast(it.message ?: KettuStrings.t("Move failed")) }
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

        // Actions: Pause, Reset main, Export .zip, Delete
        item(key = "adv_actions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KettuButton(
                    text = if (bot.paused) KettuStrings.t("Resume Bot") else KettuStrings.t("Pause Bot"),
                    icon = if (bot.paused) KettuIcon.Play else KettuIcon.Pause,
                    style = KettuButtonStyle.Subtle,
                    enabled = isOnline,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { host.setBotPaused(bot.id, !bot.paused) },
                )
                KettuButton(
                    text = KettuStrings.t("Reset default conversation"),
                    icon = KettuIcon.Refresh,
                    style = KettuButtonStyle.Subtle,
                    enabled = isOnline,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { confirmResetMain = true },
                )
                KettuButton(
                    text = if (exporting) KettuStrings.t("Exporting…") else KettuStrings.t("Export Bot backup (.zip)"),
                    icon = KettuIcon.Download,
                    style = KettuButtonStyle.Subtle,
                    enabled = isOnline && !exporting,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        exporting = true
                        scope.launch {
                            host.exportBot(bot.id)
                                .onSuccess { res ->
                                    pendingExport = res
                                    runCatching {
                                        saveLauncher.launch(res.fileName.ifBlank { "${bot.handle.ifBlank { bot.id }}.zip" })
                                    }.onFailure {
                                        pendingExport = null
                                        shareBotExportZip(context, res)
                                        exporting = false
                                        app.showToast(KettuStrings.t("Backup ready to share"))
                                    }
                                }
                                .onFailure { err ->
                                    exporting = false
                                    app.showToast(err.message ?: KettuStrings.t("Export failed"))
                                }
                        }
                    },
                )
                KettuButton(
                    text = KettuStrings.t("Delete Bot…"),
                    icon = KettuIcon.Trash,
                    style = KettuButtonStyle.Danger,
                    enabled = isOnline,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showDeleteSheet = true },
                )
            }
        }
    }

    if (confirmResetMain) {
        AlertDialog(
            onDismissRequest = { confirmResetMain = false },
            containerColor = colors.card,
            title = { Text(KettuStrings.t("Reset default conversation?"), style = KettuType.navTitle, color = colors.ink) },
            text = {
                Text(
                    text = KettuStrings.t("Starts a fresh default conversation. ROLE.md, memory, space, and previous work sessions stay untouched."),
                    style = KettuType.body,
                    color = colors.ink2,
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmResetMain = false }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmResetMain = false
                        scope.launch {
                            host.resetBotMain(bot.id)
                                .onSuccess { app.showToast(KettuStrings.t("Conversation reset")) }
                                .onFailure { app.showToast(it.message ?: KettuStrings.t("Reset failed")) }
                        }
                    },
                ) {
                    Text(KettuStrings.t("Reset"), color = colors.dangerStrong)
                }
            },
        )
    }

    if (showDeleteSheet) {
        BotDeleteSheet(
            bot = bot,
            host = host,
            onDeleted = {
                showDeleteSheet = false
                app.setBotPinned(host.id, bot.id, pinned = false)
                app.showToast(KettuStrings.t("Bot deleted"))
                onDeleted()
            },
            onToast = { app.showToast(it) },
            onDismiss = { showDeleteSheet = false },
        )
    }
}

@Composable
private fun BotSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = KettuType.rowTitle.copy(fontSize = 14.5.sp),
            color = colors.ink,
            modifier = Modifier.weight(1f),
        )
        KettuSwitch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

/** 同时运行会话数可选档位（与桌面端保持一致）。 */
internal val BOT_CONCURRENT_CHOICES: List<Int> = listOf(1, 2, 3, 4, 5, 6, 8, 10)

/** 每日无人值守派发上限可选档位（与桌面端保持一致）。 */
internal val BOT_DAILY_CHOICES: List<Int> = listOf(10, 20, 50, 100, 200, 500)

/** 无人值守来回唤醒次数可选档位（与桌面端保持一致）。 */
internal val BOT_UNATTENDED_ROUND_CHOICES: List<Int> = listOf(5, 10, 20, 50)

/**
 * 组合可选限额下拉选项：首项始终为 `null`（无限制），后续为升序去重档位；
 * 若当前值不在默认预设中也会合并保留，防止自定义值在菜单中丢失。
 */
internal fun botLimitChoicesWithCurrent(presets: List<Int>, current: Int?): List<Int?> {
    val numeric = if (current == null || current in presets) {
        presets
    } else {
        (presets + current).sorted()
    }
    return listOf<Int?>(null) + numeric
}

/** 格式化 Bot 触发会话单次时长上限文本（与定时任务时限格式一致）。 */
internal fun formatBotTimeLimitMinutes(minutes: Int): String = when {
    minutes == 60 -> KettuStrings.t("1 hour")
    minutes > 0 && minutes % 60 == 0 -> KettuStrings.tf("%lld hours", (minutes / 60).toLong())
    else -> KettuStrings.tf("%lld minutes", minutes.toLong())
}

/** 可选防跑飞限额配置行：首项提供「无限制（null）」，支持下拉选择预设档位。 */
@Composable
private fun BotOptionalLimitRow(
    title: String,
    hint: String,
    value: Int?,
    choices: List<Int?>,
    formatValue: (Int?) -> String,
    enabled: Boolean,
    onChange: (Int?) -> Unit,
) {
    val colors = Palette.colors
    var menuOpen by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled) { menuOpen = true }
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = KettuType.rowTitle.copy(fontSize = 14.5.sp),
                    color = colors.ink,
                )
                Text(
                    text = hint,
                    style = KettuType.tag,
                    color = colors.ink3,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = formatValue(value),
                    style = KettuType.facts.copy(
                        fontWeight = if (value == null) FontWeight.Normal else FontWeight.Medium,
                    ),
                    color = if (value == null) colors.ink3 else colors.ink,
                    maxLines = 1,
                )
                KettuIconView(icon = KettuIcon.ChevronDown, size = 14.dp, tint = colors.ink3)
            }
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            containerColor = colors.raised,
        ) {
            choices.forEach { choice ->
                val selected = choice == value
                DropdownMenuItem(
                    text = {
                        Text(
                            text = formatValue(choice),
                            style = KettuType.facts.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = colors.ink,
                        )
                    },
                    trailingIcon = if (selected) {
                        { KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control) }
                    } else null,
                    onClick = {
                        menuOpen = false
                        if (choice != value) {
                            onChange(choice)
                        }
                    },
                )
            }
        }
    }
}

// ============================================================================
// BotAddResourceSheet (Projects, Folders via bots.checkFolder, Whole Computer, Managed SSH)
// ============================================================================

private enum class ResourcePickerKind { Project, Folder, Computer, Ssh }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotAddResourceSheet(
    host: HostModel,
    existingGrants: List<BotGrant>,
    onAdd: (BotGrant) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val hostState by host.state.collectAsState()
    val targets = hostState.botTargets
    val sshServers: List<ManagedSshServer> = hostState.sshServers

    LaunchedEffect(host.id) {
        host.refreshBotTargets()
        host.refreshSshServers()
    }

    var kind by remember { mutableStateOf(ResourcePickerKind.Project) }
    var level by remember { mutableStateOf(BotGrantLevel.COMMANDS) }
    var sshLevel by remember { mutableStateOf(BotSshGrantLevel.READ) }
    var folderHostId by remember(targets) { mutableStateOf<String?>(null) }
    var folderPath by remember { mutableStateOf("") }
    var checkingFolder by remember { mutableStateOf(false) }
    var folderError by remember { mutableStateOf<String?>(null) }

    val existingIds = remember(existingGrants) { existingGrants.map { it.id }.toSet() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.app,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = KettuStrings.t("Add resource"),
                    style = KettuType.navTitle.copy(fontSize = 17.sp),
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            }

            KettuSegmentedControl(
                options = listOf(
                    ResourcePickerKind.Project to KettuStrings.t("Project"),
                    ResourcePickerKind.Folder to KettuStrings.t("Folder"),
                    ResourcePickerKind.Computer to KettuStrings.t("Computer"),
                    ResourcePickerKind.Ssh to "SSH",
                ),
                selected = kind,
                onSelect = {
                    kind = it
                    folderError = null
                },
                modifier = Modifier.fillMaxWidth(),
            )

            // Level picker
            if (kind == ResourcePickerKind.Ssh) {
                KettuSegmentedControl(
                    options = listOf(
                        BotSshGrantLevel.READ to BotV2Labels.sshLevelLabel(BotSshGrantLevel.READ),
                        BotSshGrantLevel.EXEC to BotV2Labels.sshLevelLabel(BotSshGrantLevel.EXEC),
                    ),
                    selected = sshLevel,
                    onSelect = { sshLevel = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                KettuSegmentedControl(
                    options = BotGrantLevel.entries.map { it to BotV2Labels.grantLevelLabel(it) },
                    selected = level,
                    onSelect = { level = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            when (kind) {
                ResourcePickerKind.Project -> {
                    val allProjects = targets.flatMap { t ->
                        t.projects.map { p -> Triple(t, p.path, p.name.ifBlank { p.path.substringAfterLast('/') }) }
                    }
                    if (allProjects.isEmpty()) {
                        Text(
                            text = KettuStrings.t("No projects registered on connected computers."),
                            style = KettuType.facts,
                            color = colors.ink3,
                        )
                    } else {
                        BotFormSectionCard {
                            allProjects.forEachIndexed { idx, (target, path, pName) ->
                                val candidate = BotGrant.Project(
                                    hostId = if (target.isSelf) null else target.hostId,
                                    hostName = target.name,
                                    path = path,
                                    name = pName,
                                    level = level,
                                )
                                val added = candidate.id in existingIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onAdd(candidate) }
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    KettuIconView(icon = KettuIcon.Branch, size = 16.dp, tint = colors.ink2)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(text = pName, style = KettuType.facts.copy(fontWeight = FontWeight.Medium), color = colors.ink)
                                        Text(text = "${target.name} · ${BotV2Labels.shortenGrantPath(path)}", style = KettuType.tag, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (added) {
                                        KettuIconView(icon = KettuIcon.Check, size = 15.dp, tint = colors.control)
                                    }
                                }
                                if (idx < allProjects.lastIndex) {
                                    HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                                }
                            }
                        }
                    }
                }

                ResourcePickerKind.Folder -> {
                    if (targets.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            targets.forEach { t ->
                                val tid = if (t.isSelf) null else t.hostId
                                val selected = folderHostId == tid
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) colors.primaryInk else colors.card)
                                        .border(0.5.dp, colors.line, RoundedCornerShape(10.dp))
                                        .clickable { folderHostId = tid }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = t.name,
                                        style = KettuType.tag,
                                        color = if (selected) Color.White else colors.ink2,
                                    )
                                }
                            }
                        }
                    }
                    BotInlineField(
                        value = folderPath,
                        onValueChange = {
                            folderPath = it
                            folderError = null
                        },
                        placeholder = "/Users/you/notes",
                        mono = true,
                    )
                    if (!folderError.isNullOrBlank()) {
                        Text(text = folderError!!, style = KettuType.tag, color = colors.dangerStrong)
                    }
                    KettuButton(
                        text = if (checkingFolder) KettuStrings.t("Checking…") else KettuStrings.t("Add folder"),
                        style = KettuButtonStyle.Primary,
                        enabled = folderPath.trim().isNotEmpty() && !checkingFolder,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val trimmed = folderPath.trim()
                            checkingFolder = true
                            folderError = null
                            scope.launch {
                                host.checkBotFolder(folderHostId, trimmed)
                                    .onSuccess { res ->
                                        checkingFolder = false
                                        when (res) {
                                            is BotCheckFolderResult.Ok -> {
                                                val hName = targets.firstOrNull { (if (it.isSelf) null else it.hostId) == folderHostId }?.name
                                                    ?: hostState.name
                                                onAdd(
                                                    BotGrant.Folder(
                                                        hostId = folderHostId,
                                                        hostName = hName,
                                                        path = res.path,
                                                        name = res.name.ifBlank { null },
                                                        level = level,
                                                    ),
                                                )
                                            }
                                            is BotCheckFolderResult.Denied -> {
                                                folderError = res.reason.ifBlank { KettuStrings.t("Folder cannot be added.") }
                                            }
                                        }
                                    }
                                    .onFailure { err ->
                                        checkingFolder = false
                                        folderError = err.message ?: KettuStrings.t("Check failed")
                                    }
                            }
                        },
                    )
                }

                ResourcePickerKind.Computer -> {
                    BotFormSectionCard {
                        targets.forEachIndexed { idx, target ->
                            val candidate = BotGrant.Computer(
                                hostId = if (target.isSelf) null else target.hostId,
                                hostName = target.name,
                                level = level,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onAdd(candidate) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                HostSystemIcon(system = target.platform, size = 17.dp, tint = colors.ink2)
                                Text(
                                    text = target.name,
                                    style = KettuType.rowTitle.copy(fontSize = 15.sp),
                                    color = colors.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                if (candidate.id in existingIds) {
                                    KettuIconView(icon = KettuIcon.Check, size = 15.dp, tint = colors.control)
                                }
                            }
                            if (idx < targets.lastIndex) {
                                HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                            }
                        }
                    }
                }

                ResourcePickerKind.Ssh -> {
                    if (sshServers.isEmpty()) {
                        Text(
                            text = KettuStrings.t("No Managed SSH servers configured on this computer."),
                            style = KettuType.facts,
                            color = colors.ink3,
                        )
                    } else {
                        BotFormSectionCard {
                            sshServers.forEachIndexed { idx, srv ->
                                val candidate = BotGrant.Ssh(
                                    serverId = srv.id,
                                    name = srv.alias.ifBlank { srv.endpoint },
                                    level = sshLevel,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onAdd(candidate) }
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    KettuIconView(
                                        icon = KettuIcon.Server,
                                        size = 16.dp,
                                        tint = if (srv.tier == ManagedSshServer.Tier.PRODUCTION) colors.dangerStrong else colors.ink2,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = srv.alias.ifBlank { srv.endpoint },
                                            style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                                            color = colors.ink,
                                        )
                                        Text(
                                            text = srv.endpoint,
                                            style = KettuType.tag.copy(fontFamily = KettuMonoFont),
                                            color = colors.ink3,
                                        )
                                    }
                                    if (srv.tier == ManagedSshServer.Tier.PRODUCTION) {
                                        BotMiniTag(
                                            text = KettuStrings.t("Production"),
                                            fg = colors.dangerStrong,
                                            bg = colors.dangerTint,
                                        )
                                    }
                                    if (candidate.id in existingIds) {
                                        KettuIconView(icon = KettuIcon.Check, size = 15.dp, tint = colors.control)
                                    }
                                }
                                if (idx < sshServers.lastIndex) {
                                    HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
