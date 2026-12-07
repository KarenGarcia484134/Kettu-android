package sh.kettu.android.ui.marketplace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.YouSubPage
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuSectionHeader
import sh.kettu.android.ui.common.KettuSegmentedControl
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.kit.client.checkFolder
import sh.kettu.kit.client.deleteListing
import sh.kettu.kit.client.discardPublishDraft
import sh.kettu.kit.client.publishFolder
import sh.kettu.kit.client.setPublisher
import sh.kettu.kit.client.updateListing
import sh.kettu.kit.client.versionFiles
import sh.kettu.kit.client.withdrawVersion
import sh.kettu.kit.model.ListingChange
import sh.kettu.kit.model.ListingVisibility
import sh.kettu.kit.model.MarketAccount
import sh.kettu.kit.model.MarketPublished
import sh.kettu.kit.model.MarketVersionFiles
import sh.kettu.kit.model.MineListing
import sh.kettu.kit.model.PublishDraft
import sh.kettu.kit.model.PublishPlan
import sh.kettu.kit.model.VersionStatus
import java.util.Locale

// ============================================================================
// Published 空间：未登录引导卡 + checkFolder / publishFolder + 审核态管理
// ============================================================================

/** 从当前登录账号推导出默认建议的发布者 handle（用户首次发布前可微调）。 */
internal fun suggestDefaultHandle(account: MarketAccount?): String {
    val raw = account?.name?.takeIf { it.isNotBlank() }
        ?: account?.email?.substringBefore('@')
        ?: return ""
    return raw.lowercase(Locale.ROOT)
        .replace(Regex("""[^a-z0-9-]+"""), "-")
        .replace(Regex("""-{2,}"""), "-")
        .trim('-')
        .take(30)
}

/** 渲染 Published 创作者空间主内容。 */
@Composable
internal fun PublishedTabContent(
    app: AppModel,
    host: HostModel,
    published: MarketPublished?,
    onReload: () -> Unit,
    onSelectListing: (MineListing) -> Unit,
    onOpenPublishFolder: (initialPath: String?, draftId: String?) -> Unit,
    onOpenAccountSettings: () -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val suggested = remember(published?.account) { suggestDefaultHandle(published?.account) }
    var handleDraft by remember(suggested) { mutableStateOf(suggested) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!error.isNullOrBlank()) MarketBanner(text = error!!, tone = "danger")

        if (published == null) {
            MarketLoadingCard(KettuStrings.t("Loading published listings…"))
            return
        }

        // 未登录时始终保留入口，展示清晰友好的登录引导卡
        if (published.account == null) {
            KettuCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    KettuIconView(icon = KettuIcon.Upload, size = 22.dp, tint = colors.primaryInk)
                    Text(
                        text = KettuStrings.t("Sign in to publish"),
                        style = KettuType.navTitle,
                        color = colors.ink,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = KettuStrings.t("Sign in to your Kettu account on this computer to publish plugins, skills, workflows, or MCP servers. Public listings are reviewed before appearing in Discover; Only me items sync privately across your computers."),
                    style = KettuType.body,
                    color = colors.ink2,
                )
                Spacer(Modifier.height(12.dp))
                KettuButton(
                    text = KettuStrings.t("Account settings"),
                    icon = KettuIcon.User,
                    style = KettuButtonStyle.Subtle,
                    onClick = onOpenAccountSettings,
                )
            }
            return
        }

        val mine = published.mine
        if (!published.error.isNullOrBlank()) {
            MarketBanner(text = published.error!!, tone = "warn")
        }

        // 1. 发布者账号、Handle 与“从文件夹发布”入口
        KettuCard(modifier = Modifier.fillMaxWidth()) {
            val pub = mine?.publisher
            if (pub == null) {
                Text(
                    text = KettuStrings.t("Choose your publisher handle"),
                    style = KettuType.rowTitle,
                    color = colors.ink,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = KettuStrings.tf("Publishing as %@. Public submissions go through Kettu review.", published.account!!.email),
                    style = KettuType.facts,
                    color = colors.ink3,
                )
                Spacer(Modifier.height(8.dp))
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "@${pub.handle}", style = KettuType.navTitle, color = colors.ink)
                        Text(
                            text = published.account!!.email,
                            style = KettuType.facts,
                            color = colors.ink3,
                        )
                    }
                    KettuButton(
                        text = KettuStrings.t("Publish folder"),
                        icon = KettuIcon.Upload,
                        compact = true,
                        onClick = { onOpenPublishFolder(null, null) },
                    )
                }
                if (mine.storage.limit > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = KettuStrings.tf(
                            "%@ of %@ cloud storage used",
                            formatMarketBytes(mine.storage.bytes),
                            formatMarketBytes(mine.storage.limit),
                        ),
                        style = KettuType.tag,
                        color = colors.ink3,
                    )
                }
            }
        }

        // 2. 草稿与被拒待处理区
        if (published.drafts.isNotEmpty()) {
            KettuSectionHeader(title = KettuStrings.t("Drafts & needs attention"), count = published.drafts.size)
            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                published.drafts.forEachIndexed { idx, draft ->
                    if (idx > 0) MarketCardDivider()
                    PublishDraftRow(
                        draft = draft,
                        onReviewAndPublish = { onOpenPublishFolder(draft.path, draft.id) },
                        onDiscard = {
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

        // 3. 已发布条目清单（清晰区分 Published / In review / Not approved / Only me / Taken down）
        val listings = mine?.listings.orEmpty()
        KettuSectionHeader(title = KettuStrings.t("Your listings"), count = listings.size)
        if (listings.isEmpty()) {
            KettuCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = KettuStrings.t("Nothing published yet. Pick a folder containing plugin.json, SKILL.md, or workflow.yaml to publish."),
                    style = KettuType.facts,
                    color = colors.ink3,
                )
            }
        } else {
            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                listings.forEachIndexed { idx, listing ->
                    if (idx > 0) MarketCardDivider()
                    val (statusLabel, statusTone, statusPositive) = listingStatusBadge(listing)
                    val refusedNote = listing.reviewVersions.firstOrNull { it.status == VersionStatus.REFUSED }?.effectiveRefusal?.reason
                    val sub = buildList {
                        add(kindLabel(listing.kind))
                        listing.current?.let { add("v$it") }
                        add(visibilityLabel(listing.visibility))
                        if (listing.installs.total > 0) add(KettuStrings.tf("%lld installs", listing.installs.total))
                        if (!refusedNote.isNullOrBlank()) add(refusedNote)
                    }.joinToString(" · ")
                    val iconUrl = published.icons?.get(listing.id) ?: listing.icon?.url
                    val rowIcon = when (listing.kind) {
                        "workflow" -> KettuIcon.Workflow
                        "skill" -> KettuIcon.Sparkles
                        "mcp-server" -> KettuIcon.Mcp
                        else -> KettuIcon.Puzzle
                    }
                    MarketRowItem(
                        title = listing.name,
                        subtitle = sub,
                        icon = rowIcon,
                        iconUrl = iconUrl,
                        useInitialFallback = listing.kind == "agent-plugin" || listing.kind == "plugin",
                        official = listing.official == true,
                        tag = statusLabel,
                        tagPositive = statusPositive,
                        tagTone = statusTone,
                        onClick = { onSelectListing(listing) },
                    )
                }
            }
        }
    }
}

/** 根据条目下架态、审核态与可见性生成清晰的状态标签。 */
internal fun listingStatusBadge(listing: MineListing): Triple<String, String?, Boolean> {
    if (listing.takenDown != null) {
        return Triple(KettuStrings.t("Taken down"), "danger", false)
    }
    val hasRefused = listing.reviewVersions.any { it.status == VersionStatus.REFUSED }
    if (hasRefused) {
        return Triple(KettuStrings.t("Not approved"), "danger", false)
    }
    val hasHeld = listing.reviewVersions.any { it.status == VersionStatus.HELD }
    if (hasHeld) {
        return Triple(KettuStrings.t("In review"), "warn", false)
    }
    if (listing.visibility == ListingVisibility.ONLY_ME) {
        return Triple(KettuStrings.t("Only me"), "muted", false)
    }
    if (listing.visibility == ListingVisibility.UNLISTED) {
        return Triple(KettuStrings.t("Unlisted"), "muted", false)
    }
    return Triple(KettuStrings.t("Published"), null, true)
}

@Composable
private fun PublishDraftRow(
    draft: PublishDraft,
    onReviewAndPublish: () -> Unit,
    onDiscard: () -> Unit,
) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = draft.manifest.name, style = KettuType.rowTitle, color = colors.ink)
                if (draft.error != null) {
                    SelectionContainer {
                        Text(
                            text = draft.error!!,
                            style = KettuType.facts,
                            color = colors.dangerStrong,
                            maxLines = 3,
                        )
                    }
                } else {
                    Text(
                        text = "${kindLabel(draft.manifest.kind)} · v${draft.manifest.version} · ${draft.path}",
                        style = KettuType.facts,
                        color = colors.ink3,
                        maxLines = 2,
                    )
                }
            }
            KettuTag(
                text = if (draft.refused) KettuStrings.t("Not approved") else KettuStrings.t("Draft"),
                color = if (draft.refused) colors.dangerStrong else colors.warning,
                background = if (draft.refused) colors.dangerTint else colors.warningTint,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KettuButton(
                text = KettuStrings.t("Check & publish"),
                style = KettuButtonStyle.Subtle,
                compact = true,
                onClick = onReviewAndPublish,
            )
            KettuButton(
                text = KettuStrings.t("Discard"),
                style = KettuButtonStyle.Danger,
                compact = true,
                onClick = onDiscard,
            )
        }
    }
}

/**
 * 从主机本地文件夹检查并发布到 Kettu Marketplace（接通 `checkFolder` + `publishFolder`）。
 * 支持检测 `plugin.json` / `SKILL.md` / `workflow.yaml` / `server.json`，默认带出当前账号与 handle，
 * 并明示公开条目提交后进入 Kettu 后台审核。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PublishFolderSheet(
    app: AppModel,
    host: HostModel,
    account: MarketAccount?,
    existingHandle: String?,
    initialPath: String? = null,
    draftId: String? = null,
    onDismiss: () -> Unit,
    onPublished: () -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    var folderPath by remember(initialPath) { mutableStateOf(initialPath.orEmpty()) }
    var checking by remember { mutableStateOf(false) }
    var publishing by remember { mutableStateOf(false) }
    var plan by remember { mutableStateOf<PublishPlan?>(null) }
    var visibility by remember { mutableStateOf(ListingVisibility.EVERYONE) }
    var notes by remember { mutableStateOf("") }
    var handle by remember(existingHandle, account) {
        mutableStateOf(existingHandle ?: suggestDefaultHandle(account))
    }
    var error by remember { mutableStateOf<String?>(null) }

    fun runCheck() {
        val path = folderPath.trim()
        if (path.isEmpty()) return
        checking = true
        error = null
        scope.launch {
            runCatching { host.client.checkFolder(path = path, draftId = draftId) }
                .onSuccess { res ->
                    plan = res
                    res.ask?.let { ask ->
                        visibility = ask.visibility
                        if (notes.isBlank() && !ask.notes.isNullOrBlank()) notes = ask.notes!!
                    }
                }
                .onFailure { error = it.message ?: KettuStrings.t("Could not check folder") }
            checking = false
        }
    }

    LaunchedEffect(initialPath) {
        if (!initialPath.isNullOrBlank()) runCheck()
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
            Text(text = KettuStrings.t("Publish from folder"), style = KettuType.navTitle, color = colors.ink)
            Text(
                text = KettuStrings.t("Enter a folder on this computer containing plugin.json, SKILL.md, workflow.yaml, or server.json."),
                style = KettuType.facts,
                color = colors.ink3,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MarketTextField(
                    value = folderPath,
                    onValueChange = {
                        folderPath = it
                        plan = null
                    },
                    placeholder = "/path/to/plugin-or-skill",
                    mono = true,
                    modifier = Modifier.weight(1f),
                )
                KettuButton(
                    text = KettuStrings.t("Check"),
                    compact = true,
                    enabled = !checking && folderPath.trim().isNotEmpty(),
                    onClick = { runCheck() },
                )
            }

            if (checking) {
                MarketInlineLoading(KettuStrings.t("Checking folder…"))
            }

            if (!error.isNullOrBlank()) MarketBanner(text = error!!, tone = "danger")

            plan?.let { checked ->
                if (checked.problems.isNotEmpty()) {
                    MarketBanner(
                        text = checked.problems.joinToString("\n") { p ->
                            if (p.path.isNullOrBlank()) p.message else "${p.path}: ${p.message}"
                        },
                        tone = "danger",
                    )
                }

                val ask = checked.ask
                if (ask != null) {
                    KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.subtle) {
                        Text(text = ask.item.name, style = KettuType.rowTitle, color = colors.ink)
                        val meta = buildList {
                            add(kindLabel(ask.item.kind))
                            ask.version?.takeIf { it.isNotBlank() }?.let { add("v$it") }
                            add(KettuStrings.tf("%lld files · %@", ask.files.size, formatMarketBytes(ask.bytes)))
                        }.joinToString(" · ")
                        Text(text = meta, style = KettuType.facts, color = colors.ink3)
                        if (ask.item.description.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(text = ask.item.description, style = KettuType.facts, color = colors.ink2)
                        }
                        if (ask.adds.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            ask.adds.forEach { group ->
                                Text(
                                    text = "${group.label}: ${group.items.joinToString(", ")}",
                                    style = KettuType.tag,
                                    color = colors.ink2,
                                )
                            }
                        }
                    }

                    // 首次发布展示默认建议 handle
                    if (existingHandle.isNullOrBlank()) {
                        Text(text = KettuStrings.t("Publisher handle"), style = KettuType.section, color = colors.ink3)
                        MarketTextField(
                            value = handle,
                            onValueChange = { handle = it },
                            placeholder = "your-handle",
                            mono = true,
                        )
                    } else {
                        Text(
                            text = KettuStrings.tf("Publishing under @%@", existingHandle),
                            style = KettuType.facts,
                            color = colors.ink2,
                        )
                    }

                    Text(text = KettuStrings.t("Visibility"), style = KettuType.section, color = colors.ink3)
                    KettuSegmentedControl(
                        options = listOf(
                            ListingVisibility.EVERYONE to KettuStrings.t("Public"),
                            ListingVisibility.ONLY_ME to KettuStrings.t("Only me"),
                        ),
                        selected = if (visibility == ListingVisibility.ONLY_ME) ListingVisibility.ONLY_ME else ListingVisibility.EVERYONE,
                        onSelect = { visibility = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = if (visibility == ListingVisibility.ONLY_ME) {
                            KettuStrings.t("Private to your Kettu account for syncing across your own computers.")
                        } else {
                            KettuStrings.t("Public submissions are submitted to Kettu backend review before listing in Discover.")
                        },
                        style = KettuType.tag,
                        color = colors.ink3,
                    )

                    MarketTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        placeholder = KettuStrings.t("Release notes (optional)"),
                        singleLine = false,
                        minLines = 2,
                    )

                    KettuButton(
                        text = if (publishing) KettuStrings.t("Publishing…") else KettuStrings.t("Submit & publish"),
                        icon = KettuIcon.Upload,
                        enabled = !publishing && checked.problems.isEmpty() && (existingHandle != null || handle.trim().length >= 2),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            publishing = true
                            error = null
                            scope.launch {
                                runCatching {
                                    val result = host.client.publishFolder(
                                        path = folderPath.trim(),
                                        draftId = draftId,
                                        visibility = visibility,
                                        notes = notes.trim().ifBlank { null },
                                        handle = if (existingHandle == null) handle.trim() else null,
                                    )
                                    val msg = if (!result.held.isNullOrBlank()) {
                                        KettuStrings.tf("%@ %@ is waiting for review", result.listing.name, result.held!!)
                                    } else {
                                        KettuStrings.tf("%@ is out", result.listing.name)
                                    }
                                    app.showToast(msg)
                                    onPublished()
                                }.onFailure { error = it.message ?: KettuStrings.t("Could not publish folder") }
                                publishing = false
                            }
                        },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

/** 已发布条目管理弹窗（编辑资料/可见性、查看版本文件、审核原因、撤回版本与删除条目）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MineListingManageSheet(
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MarketIconTile(
                    title = listing.name,
                    iconUrl = listing.icon?.url,
                    fallbackIcon = KettuIcon.Upload,
                    useInitialFallback = listing.kind == "agent-plugin",
                    size = 40.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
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
                }
            }

            listing.takenDown?.let { td ->
                MarketBanner(text = KettuStrings.tf("Taken down: %@", td.reason), tone = "danger")
            }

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
                    ListingVisibility.ONLY_ME to KettuStrings.t("Only me"),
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
                val verStatusLabel = when (ver.status) {
                    VersionStatus.LIVE -> KettuStrings.t("Published")
                    VersionStatus.HELD -> KettuStrings.t("In review")
                    VersionStatus.REFUSED -> KettuStrings.t("Not approved")
                    VersionStatus.WITHDRAWN -> KettuStrings.t("Withdrawn")
                    VersionStatus.UNKNOWN -> ver.status.rawValue
                }
                KettuCard(modifier = Modifier.fillMaxWidth(), backgroundColor = colors.subtle) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "v${ver.version} · $verStatusLabel", style = KettuType.rowTitle, color = colors.ink)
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
                    Text(
                        text = KettuStrings.tf("Files in v%@", v),
                        style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink,
                    )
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
