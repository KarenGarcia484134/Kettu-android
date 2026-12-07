package sh.kettu.android.ui.terminal

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionRef
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuMonoFont
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.DropdownMenu
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.android.ui.common.SiteIconBadge
import sh.kettu.android.ui.main.SecondaryTopBar
import sh.kettu.kit.core.str
import sh.kettu.kit.model.SessionBrowserTab
import sh.kettu.kit.model.TerminalEvent
import sh.kettu.kit.model.TerminalFlow
import sh.kettu.kit.model.TerminalInfo
import sh.kettu.kit.model.TerminalTabs

// ============================================================================
// 主机终端面板（1:1 复刻 iOS TerminalPage / TerminalScreen / KeyBar / TerminalLock）
// ============================================================================

private val TerminalBg = Color(0xFF0E1015)
private val TerminalSurface = Color(0xFF171A21)
private val TerminalLine = Color(0xFF282D38)
private val TerminalFg = Color(0xFFE6EAF0)
private val TerminalMuted = Color(0xFF8B94A6)

/**
 * 远程主机终端面板。
 *
 * 支持生物识别安全锁（离开超过 5 分钟自动加锁）、多标签终端管理与新建、ANSI SGR/光标控制序列完整彩色渲染、
 * Agent 占用时的 Take over / Hand back 接管控制、字号/清屏以及键盘上方专业终端快捷键条。
 */
@Composable
fun TerminalPanelScreen(
    app: AppModel,
    host: HostModel,
    sessionRef: SessionRef,
    onBack: () -> Unit,
) {
    val colors = Palette.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val hostUi by host.state.collectAsState()
    val browserTabs = hostUi.browserTabsBySession[sessionRef.sessionId].orEmpty()
    var showBrowserTabs by remember(sessionRef) { mutableStateOf(false) }
    LaunchedEffect(browserTabs.isEmpty()) {
        if (browserTabs.isEmpty()) showBrowserTabs = false
    }

    val sessionSummary = remember(hostUi.sessions, sessionRef.sessionId) {
        hostUi.sessions.firstOrNull { it.id == sessionRef.sessionId }
    }
    val projectPath = sessionSummary?.folder
        ?: hostUi.projects.firstOrNull()?.path
        ?: ""

    // 终端生物识别锁状态
    var locked by remember { mutableStateOf(app.lock.isTerminalLocked()) }

    val tabsState = remember(host.id, projectPath) { TerminalTabs() }
    var terminals by remember(host.id, projectPath) { mutableStateOf<List<TerminalInfo>>(emptyList()) }
    var staleIds by remember(host.id, projectPath) { mutableStateOf<Set<String>>(emptySet()) }
    var selectedId by remember(host.id, projectPath) { mutableStateOf<String?>(null) }

    // 每个终端独立的 ANSI 屏幕解析缓冲与版本号（触发 Compose 重绘）
    val screens = remember(host.id) { HashMap<String, AnsiTerminalBuffer>() }
    val screenRevisions = remember(host.id) { mutableStateMapOf<String, Int>() }
    val unackedChars = remember(host.id) { HashMap<String, Int>() }

    var loading by remember(host.id, projectPath) { mutableStateOf(true) }
    var errorText by remember(host.id, projectPath) { mutableStateOf<String?>(null) }
    var switchingControl by remember { mutableStateOf(false) }

    var fontSizeSp by remember { mutableIntStateOf(13) }
    var ctrlSticky by remember { mutableStateOf(false) }
    var altSticky by remember { mutableStateOf(false) }
    var commandInput by remember { mutableStateOf("") }

    var renamingTarget by remember { mutableStateOf<TerminalInfo?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    fun publishTabs() {
        terminals = tabsState.terminals
        staleIds = tabsState.stale
        if (selectedId == null || terminals.none { it.id == selectedId }) {
            selectedId = terminals.firstOrNull { it.sessionId == sessionRef.sessionId }?.id
                ?: terminals.firstOrNull()?.id
        }
    }

    fun bufferOf(id: String): AnsiTerminalBuffer =
        screens.getOrPut(id) { AnsiTerminalBuffer() }

    fun bumpRevision(id: String) {
        screenRevisions[id] = (screenRevisions[id] ?: 0) + 1
    }

    suspend fun attachTerminal(id: String) {
        runCatching {
            val replay = host.terminals.attach(id)
            val buf = bufferOf(id)
            buf.clear()
            if (replay.isNotEmpty()) buf.feed(replay)
            bumpRevision(id)
        }.onFailure { err ->
            errorText = err.message
        }
    }

    suspend fun createNewTerminal() {
        runCatching {
            val created = host.terminals.create(
                projectPath = projectPath,
                cols = 90,
                rows = 30,
                sessionId = sessionRef.sessionId,
            )
            tabsState.upsert(created)
            publishTabs()
            selectedId = created.id
            attachTerminal(created.id)
        }.onFailure { err ->
            errorText = err.message ?: KettuStrings.t("Could not create terminal")
        }
    }

    suspend fun loadTerminals() {
        loading = terminals.isEmpty()
        errorText = null
        runCatching {
            val list = host.terminals.list(projectPath.takeIf { it.isNotBlank() })
            tabsState.listed(list)
            publishTabs()
            if (tabsState.terminals.isEmpty() && projectPath.isNotBlank()) {
                createNewTerminal()
            } else {
                selectedId?.let { attachTerminal(it) }
            }
        }.onFailure { err ->
            errorText = err.message ?: KettuStrings.t("Terminals are unavailable")
        }
        loading = false
    }

    // 离开终端页面时记录时间戳，供 5 分钟超时重锁机制使用
    DisposableEffect(Unit) {
        onDispose {
            app.lock.onLeaveTerminal()
        }
    }

    // Load terminals and open browser tabs attached to this session on entry.
    LaunchedEffect(host.id, projectPath, sessionRef.sessionId) {
        host.refreshBrowserTabs(sessionRef.sessionId)
        loadTerminals()
    }

    // 切换当前标签时自动附着流
    LaunchedEffect(selectedId) {
        val id = selectedId ?: return@LaunchedEffect
        if (id !in screens) {
            attachTerminal(id)
        }
    }

    // 订阅主机终端事件流（terminal.data / terminal.replay / terminal.info / terminal.removed）
    LaunchedEffect(host.id) {
        host.channel.events.collect { raw ->
            val obj = raw.payload as? JsonObject ?: return@collect
            val type = obj.str("type") ?: raw.name
            if (!type.startsWith("terminal.")) return@collect
            val event = runCatching { TerminalEvent.fromJson(obj) }.getOrNull() ?: return@collect
            when (event) {
                is TerminalEvent.Data -> {
                    bufferOf(event.id).feed(event.data)
                    bumpRevision(event.id)
                    val total = (unackedChars[event.id] ?: 0) + TerminalFlow.count(event.data)
                    if (total >= TerminalFlow.ACK_CHARS) {
                        unackedChars[event.id] = 0
                        scope.launch { runCatching { host.terminals.ack(event.id, total) } }
                    } else {
                        unackedChars[event.id] = total
                    }
                }
                is TerminalEvent.Replay -> {
                    val buf = bufferOf(event.id)
                    buf.clear()
                    buf.feed(event.replay)
                    bumpRevision(event.id)
                }
                is TerminalEvent.Info -> {
                    if (projectPath.isBlank() || event.info.projectPath == projectPath) {
                        tabsState.upsert(event.info)
                        publishTabs()
                    }
                }
                is TerminalEvent.Removed -> {
                    tabsState.remove(event.id)
                    screens.remove(event.id)
                    publishTabs()
                }
                is TerminalEvent.Other -> Unit
            }
        }
    }

    val activeTerminal = remember(terminals, selectedId) {
        terminals.firstOrNull { it.id == selectedId }
    }
    val activeHeldByAgent = activeTerminal?.control?.heldByAgent == true
    val activeHeldByYou = activeTerminal?.control?.heldByYou == true
    val activeIsStale = activeTerminal != null && (activeTerminal.exitCode != null || activeTerminal.id in staleIds)

    fun sendBytes(raw: String) {
        val term = activeTerminal ?: return
        if (locked || activeHeldByAgent || activeIsStale) return
        val transformed = applyStickyModifiers(raw, ctrlSticky, altSticky)
        if (ctrlSticky || altSticky) {
            ctrlSticky = false
            altSticky = false
        }
        scope.launch {
            runCatching { host.terminals.input(term.id, transformed) }
                .onFailure { err -> app.showToast(err.message ?: KettuStrings.t("Failed to send input")) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        SecondaryTopBar(
            title = if (showBrowserTabs) KettuStrings.t("Browser tabs") else KettuStrings.t("Terminal"),
            subtitle = projectPath.substringAfterLast('/').ifBlank { hostUi.name },
            onBack = onBack,
            trailing = {
                if (!showBrowserTabs) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Decrease / increase terminal font size
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colors.card)
                                .border(0.5.dp, colors.line, CircleShape)
                                .clickable { fontSizeSp = (fontSizeSp - 1).coerceAtLeast(10) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("A-", style = KettuType.tag, color = colors.ink)
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colors.card)
                                .border(0.5.dp, colors.line, CircleShape)
                                .clickable { fontSizeSp = (fontSizeSp + 1).coerceAtMost(18) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("A+", style = KettuType.tag, color = colors.ink)
                        }
                        // Clear active terminal buffer
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colors.card)
                                .border(0.5.dp, colors.line, CircleShape)
                                .clickable {
                                    activeTerminal?.let { t ->
                                        bufferOf(t.id).clear()
                                        bumpRevision(t.id)
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            KettuIconView(icon = KettuIcon.Trash, size = 15.dp, tint = colors.ink)
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(colors.card)
                            .border(0.5.dp, colors.line, CircleShape)
                            .clickable { host.refreshBrowserTabs(sessionRef.sessionId) },
                        contentAlignment = Alignment.Center,
                    ) {
                        KettuIconView(icon = KettuIcon.Refresh, size = 15.dp, tint = colors.ink)
                    }
                }
            },
        )

        // Terminal and session browser tab strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.app)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            terminals.forEach { term ->
                val isSelected = !showBrowserTabs && term.id == selectedId
                val isEnded = term.exitCode != null || term.id in staleIds
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) TerminalSurface else colors.subtle)
                        .border(
                            0.5.dp,
                            if (isSelected) colors.control.copy(alpha = 0.65f) else colors.line,
                            RoundedCornerShape(10.dp),
                        )
                        .clickable {
                            if (isSelected) {
                                renamingTarget = term
                                renameDraft = term.name
                            } else {
                                showBrowserTabs = false
                                selectedId = term.id
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (term.owner != null) {
                        AgentMark(agentId = term.owner!!.agentId, size = 13.dp)
                    } else {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isEnded -> colors.faint
                                        term.busy -> colors.fox
                                        else -> colors.online
                                    },
                                ),
                        )
                    }
                    Text(
                        text = term.name,
                        style = KettuType.tag.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium),
                        color = if (isSelected) Color.White else colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isSelected) {
                        KettuIconView(
                            icon = KettuIcon.Close,
                            size = 12.dp,
                            tint = TerminalMuted,
                            modifier = Modifier.clickable {
                                scope.launch {
                                    runCatching { host.terminals.kill(term.id) }
                                    tabsState.remove(term.id)
                                    screens.remove(term.id)
                                    publishTabs()
                                }
                            },
                        )
                    }
                }
            }

            // 新建终端按钮
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(colors.primaryBg)
                    .clickable(enabled = !locked) {
                        showBrowserTabs = false
                        scope.launch { createNewTerminal() }
                    },
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Plus, size = 15.dp, tint = colors.primaryInk)
            }

            // Open desktop browser tabs surface switcher (shown whenever the session has open browser tabs)
            if (browserTabs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (showBrowserTabs) colors.controlTint else colors.subtle)
                        .border(
                            0.5.dp,
                            if (showBrowserTabs) colors.control.copy(alpha = 0.65f) else colors.line,
                            RoundedCornerShape(10.dp),
                        )
                        .clickable { showBrowserTabs = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    KettuIconView(
                        icon = KettuIcon.Browser,
                        size = 13.dp,
                        tint = if (showBrowserTabs) colors.control else colors.ink2,
                    )
                    Text(
                        text = KettuStrings.tf("Browser (%lld)", browserTabs.size),
                        style = KettuType.tag.copy(
                            fontWeight = if (showBrowserTabs) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (showBrowserTabs) colors.control else colors.ink,
                        maxLines = 1,
                    )
                }
            }
        }

        if (showBrowserTabs) {
            BrowserTabsSurface(
                tabs = browserTabs,
                onMention = { tab ->
                    host.sessionModel(sessionRef.sessionId).referenceBrowserTab(tab)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    app.showToast(KettuStrings.tf("Referenced %@", tab.mentionToken))
                    onBack()
                },
                onOpenUrl = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }.onFailure {
                        app.showToast(KettuStrings.t("Cannot open link"))
                    }
                },
                onCopyUrl = { url ->
                    clipboard.setText(AnnotatedString(url))
                    app.showToast(KettuStrings.t("Copied"))
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        } else {
        // Agent 占用 / 用户接管 控制状态条
        if (activeTerminal != null && !locked && (activeTerminal.owner != null || activeHeldByAgent || activeHeldByYou)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (activeHeldByAgent) colors.attTint else colors.controlTint)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                activeTerminal.owner?.let { owner ->
                    AgentMark(agentId = owner.agentId, size = 16.dp)
                }
                Text(
                    text = when {
                        activeHeldByAgent -> KettuStrings.t("Agent is using this terminal")
                        activeHeldByYou -> KettuStrings.t("You took over this terminal")
                        else -> KettuStrings.t("Opened by agent")
                    },
                    style = KettuType.facts,
                    color = if (activeHeldByAgent) colors.att else colors.primaryInk,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (activeHeldByAgent) {
                    KettuButton(
                        text = KettuStrings.t("Take over"),
                        style = KettuButtonStyle.Primary,
                        compact = true,
                        enabled = !switchingControl,
                        onClick = {
                            switchingControl = true
                            scope.launch {
                                runCatching { host.terminals.takeOver(activeTerminal.id) }
                                    .onFailure { app.showToast(it.message ?: KettuStrings.t("Failed")) }
                                switchingControl = false
                            }
                        },
                    )
                } else if (activeHeldByYou) {
                    KettuButton(
                        text = KettuStrings.t("Hand back"),
                        style = KettuButtonStyle.Subtle,
                        compact = true,
                        enabled = !switchingControl,
                        onClick = {
                            switchingControl = true
                            scope.launch {
                                runCatching { host.terminals.handBack(activeTerminal.id) }
                                    .onFailure { app.showToast(it.message ?: KettuStrings.t("Failed")) }
                                switchingControl = false
                            }
                        },
                    )
                }
            }
        }

        // 终端主输出视口（叠加安全锁遮罩）
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(TerminalBg),
        ) {
            when {
                loading && activeTerminal == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        DotMatrix(size = 18.dp, color = colors.fox, animated = true)
                    }
                }
                activeTerminal == null -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            KettuIconView(icon = KettuIcon.Terminal, size = 34.dp, tint = TerminalMuted)
                            SelectionContainer {
                                Text(
                                    text = errorText ?: KettuStrings.t("No terminals open"),
                                    style = KettuType.body,
                                    color = TerminalFg,
                                )
                            }
                            KettuButton(
                                text = KettuStrings.t("New terminal"),
                                icon = KettuIcon.Plus,
                                compact = true,
                                onClick = { scope.launch { createNewTerminal() } },
                            )
                        }
                    }
                }
                else -> {
                    val rev = screenRevisions[activeTerminal.id] ?: 0
                    val lines = remember(activeTerminal.id, rev) {
                        bufferOf(activeTerminal.id).snapshotAnnotatedLines()
                    }
                    val listState = rememberLazyListState()
                    val nearBottom by remember {
                        derivedStateOf {
                            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                            lastVisible >= (lines.size - 3).coerceAtLeast(0)
                        }
                    }

                    LaunchedEffect(lines.size, rev) {
                        if (lines.isNotEmpty() && nearBottom) {
                            listState.scrollToItem(lines.lastIndex)
                        }
                    }

                    SelectionContainer(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (locked) Modifier.blur(12.dp) else Modifier),
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            if (lines.isEmpty()) {
                                item(key = "empty_prompt") {
                                    Text(
                                        text = "${activeTerminal.shell} — ${KettuStrings.t("Ready")}",
                                        fontFamily = KettuMonoFont,
                                        fontSize = fontSizeSp.sp,
                                        color = TerminalMuted,
                                    )
                                }
                            } else {
                                itemsIndexed(lines, key = { idx, _ -> idx }) { _, annotatedLine ->
                                    Text(
                                        text = annotatedLine,
                                        fontFamily = KettuMonoFont,
                                        fontSize = fontSizeSp.sp,
                                        lineHeight = (fontSizeSp * 1.38f).sp,
                                        color = TerminalFg,
                                    )
                                }
                            }
                        }
                    }

                    // 终端已退出时提供重启横幅
                    if (activeIsStale && !locked) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(TerminalSurface)
                                .border(0.5.dp, TerminalLine, RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = activeTerminal.exitCode?.let { KettuStrings.tf("Process exited (%lld)", it) }
                                    ?: KettuStrings.t("Terminal disconnected"),
                                style = KettuType.facts,
                                color = TerminalMuted,
                                modifier = Modifier.weight(1f),
                            )
                            KettuButton(
                                text = KettuStrings.t("Restart"),
                                icon = KettuIcon.Refresh,
                                compact = true,
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            val restarted = host.terminals.restart(activeTerminal.id)
                                            tabsState.upsert(restarted)
                                            publishTabs()
                                            attachTerminal(restarted.id)
                                        }.onFailure { err ->
                                            app.showToast(err.message ?: KettuStrings.t("Restart failed"))
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // 生物识别安全锁卡片覆盖层
            if (locked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(colors.controlTint),
                                contentAlignment = Alignment.Center,
                            ) {
                                KettuIconView(icon = KettuIcon.Lock, size = 24.dp, tint = colors.control)
                            }
                            Text(
                                text = KettuStrings.t("Terminal is locked"),
                                style = KettuType.navTitle,
                                color = colors.ink,
                            )
                            Text(
                                text = KettuStrings.t("Verify your identity to view and type in your computer's terminal."),
                                style = KettuType.facts,
                                color = colors.ink3,
                            )
                            KettuButton(
                                text = KettuStrings.t("Unlock terminal"),
                                icon = KettuIcon.Fingerprint,
                                onClick = {
                                    val act = context.findFragmentActivity()
                                    if (act != null) {
                                        app.lock.unlockTerminal(act, KettuStrings.t("Unlock terminal")) {
                                            locked = false
                                        }
                                    } else {
                                        locked = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }

        // 底部快捷键条与命令输入发送栏
        if (!locked) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TerminalSurface)
                    .border(0.5.dp, TerminalLine),
            ) {
                // 可横滑终端快捷键条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TerminalShortcutKey("Esc") {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sendBytes("\u001B")
                    }
                    TerminalShortcutKey("Tab") {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sendBytes("\t")
                    }
                    TerminalShortcutKey("Ctrl", active = ctrlSticky) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ctrlSticky = !ctrlSticky
                    }
                    TerminalShortcutKey("Alt", active = altSticky) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        altSticky = !altSticky
                    }
                    TerminalShortcutKey("↑") { sendBytes("\u001B[A") }
                    TerminalShortcutKey("↓") { sendBytes("\u001B[B") }
                    TerminalShortcutKey("←") { sendBytes("\u001B[D") }
                    TerminalShortcutKey("→") { sendBytes("\u001B[C") }
                    TerminalShortcutKey("^C", danger = true) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        sendBytes("\u0003")
                    }
                    TerminalShortcutKey("^D") { sendBytes("\u0004") }
                    TerminalShortcutKey("|") { sendBytes("|") }
                    TerminalShortcutKey("/") { sendBytes("/") }
                    TerminalShortcutKey("-") { sendBytes("-") }
                    TerminalShortcutKey("~") { sendBytes("~") }
                }

                HorizontalDivider(thickness = 0.5.dp, color = TerminalLine)

                // 命令文本输入发送栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val canType = activeTerminal != null && !activeHeldByAgent && !activeIsStale
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(TerminalBg)
                            .border(0.5.dp, TerminalLine, RoundedCornerShape(10.dp))
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                    ) {
                        if (commandInput.isEmpty()) {
                            Text(
                                text = when {
                                    activeHeldByAgent -> KettuStrings.t("Tap Take over to type…")
                                    ctrlSticky -> KettuStrings.t("Ctrl+ active — type a key…")
                                    altSticky -> KettuStrings.t("Alt+ active — type a key…")
                                    else -> KettuStrings.t("Type a command…")
                                },
                                fontFamily = KettuMonoFont,
                                fontSize = 13.sp,
                                color = TerminalMuted,
                            )
                        }
                        BasicTextField(
                            value = commandInput,
                            onValueChange = { next ->
                                // Ctrl 或 Alt 粘滞键打开时，键入单字符立刻发送控制序列
                                if ((ctrlSticky || altSticky) && next.length == 1 && commandInput.isEmpty()) {
                                    sendBytes(next)
                                    commandInput = ""
                                } else {
                                    commandInput = next
                                }
                            },
                            enabled = canType,
                            singleLine = true,
                            textStyle = KettuType.code.copy(color = TerminalFg),
                            cursorBrush = SolidColor(colors.control),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    val payload = commandInput
                                    commandInput = ""
                                    sendBytes("$payload\r")
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    // 发送并回车按钮
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (canType) colors.control else TerminalLine)
                            .clickable(enabled = canType) {
                                val payload = commandInput
                                commandInput = ""
                                sendBytes("$payload\r")
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        KettuIconView(icon = KettuIcon.Send, size = 16.dp, tint = Color.White)
                    }
                }
            }
        }
        }
    }

    // 重命名终端标签弹窗
    if (renamingTarget != null) {
        val target = renamingTarget!!
        AlertDialog(
            onDismissRequest = { renamingTarget = null },
            containerColor = colors.card,
            title = { Text(KettuStrings.t("Rename terminal"), style = KettuType.navTitle, color = colors.ink) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    placeholder = { Text(target.shell) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val nextName = renameDraft.trim()
                        renamingTarget = null
                        scope.launch {
                            runCatching {
                                val updated = host.terminals.rename(target.id, nextName)
                                tabsState.upsert(updated)
                                publishTabs()
                            }
                        }
                    },
                ) {
                    Text(KettuStrings.t("Save"), color = colors.control)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingTarget = null }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowserTabsSurface(
    tabs: List<SessionBrowserTab>,
    onMention: (SessionBrowserTab) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .background(colors.desk),
    ) {
        Text(
            text = KettuStrings.t("Tap a tab to reference it in your message."),
            style = KettuType.facts,
            color = colors.ink3,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(items = tabs, key = { it.id }) { tab ->
                var menuOpen by remember(tab.id) { mutableStateOf(false) }
                Box {
                    KettuCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = { onMention(tab) },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    menuOpen = true
                                },
                            ),
                        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SiteIconBadge(
                                url = tab.webUrl,
                                size = 24.dp,
                                cornerRadius = 6.dp,
                                fallbackIcon = KettuIcon.Browser,
                                fallbackTint = colors.ink2,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = tab.displayName,
                                        style = KettuType.rowTitle.copy(fontSize = 14.5.sp),
                                        color = colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (tab.active) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(colors.online),
                                        )
                                    }
                                    when (tab.opener) {
                                        SessionBrowserTab.Opener.USER -> KettuTag(
                                            text = KettuStrings.t("Opened by you"),
                                            color = colors.paneYouInk,
                                            background = colors.controlTint,
                                        )
                                        SessionBrowserTab.Opener.AGENT -> KettuTag(
                                            text = KettuStrings.t("Opened by agent"),
                                            color = colors.paneAgentInk,
                                            background = colors.attTint,
                                        )
                                        else -> Unit
                                    }
                                }
                                tab.subtitle?.let { sub ->
                                    Text(
                                        text = sub,
                                        style = KettuType.tag,
                                        color = colors.ink3,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Text(
                                text = tab.mentionToken,
                                style = KettuType.code.copy(fontSize = 11.sp),
                                color = colors.control,
                                maxLines = 1,
                            )
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable { menuOpen = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                KettuIconView(icon = KettuIcon.More, size = 15.dp, tint = colors.ink3)
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        modifier = Modifier.background(colors.card),
                    ) {
                        DropdownMenuItem(
                            text = { Text(KettuStrings.t("Reference in message"), style = KettuType.body, color = colors.ink) },
                            leadingIcon = { KettuIconView(icon = KettuIcon.At, size = 16.dp, tint = colors.control) },
                            onClick = {
                                menuOpen = false
                                onMention(tab)
                            },
                        )
                        tab.webUrl?.let { webUrl ->
                            DropdownMenuItem(
                                text = { Text(KettuStrings.t("Open in browser"), style = KettuType.body, color = colors.ink) },
                                leadingIcon = { KettuIconView(icon = KettuIcon.External, size = 16.dp, tint = colors.iconInk) },
                                onClick = {
                                    menuOpen = false
                                    onOpenUrl(webUrl)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(KettuStrings.t("Copy link"), style = KettuType.body, color = colors.ink) },
                                leadingIcon = { KettuIconView(icon = KettuIcon.Copy, size = 16.dp, tint = colors.iconInk) },
                                onClick = {
                                    menuOpen = false
                                    onCopyUrl(webUrl)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalShortcutKey(
    label: String,
    active: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    val bg = when {
        active -> colors.control
        danger -> colors.dangerStrong.copy(alpha = 0.22f)
        else -> Color(0xFF252A36)
    }
    val fg = when {
        active -> Color.White
        danger -> Color(0xFFFF8080)
        else -> TerminalFg
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(0.5.dp, if (active) colors.control else TerminalLine, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontFamily = KettuMonoFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
        )
    }
}

private fun applyStickyModifiers(input: String, ctrl: Boolean, alt: Boolean): String {
    if (input.isEmpty() || (!ctrl && !alt)) return input
    val ch = input[0]
    val rest = input.substring(1)
    val base = if (ctrl) {
        val upper = ch.uppercaseChar()
        if (upper in '@'..'_' || upper in 'A'..'Z') {
            (upper.code and 0x1F).toChar().toString()
        } else {
            ch.toString()
        }
    } else {
        ch.toString()
    }
    return (if (alt) "\u001B$base" else base) + rest
}

private fun Context.findFragmentActivity(): FragmentActivity? {
    var cur: Context? = this
    while (cur is ContextWrapper) {
        if (cur is FragmentActivity) return cur
        cur = cur.baseContext
    }
    return cur as? FragmentActivity
}

// ============================================================================
// ANSI / VT100 终端转义序列状态机与彩色行渲染器
// ============================================================================

/**
 * 轻量高性能终端 ANSI 字符流解析器。
 * 支持 SGR 30-37 / 90-97 / 40-47 / 100-107 / 256色 / 真彩色、粗体/斜体/下划线/反色、
 * `\r` 回车覆盖当前行、`\b` 退格、CSI 清屏/清行以及自动忽略 OSC 标题序列。
 */
private class AnsiTerminalBuffer(private val maxLines: Int = 2500) {
    private data class StyledCell(val ch: Char, val style: SpanStyle?)

    private val lines = ArrayList<MutableList<StyledCell>>().apply { add(ArrayList()) }
    private var curRow = 0
    private var curCol = 0

    // 当前 SGR 画笔状态
    private var fg: Color? = null
    private var bg: Color? = null
    private var bold = false
    private var dim = false
    private var italic = false
    private var underline = false
    private var inverse = false

    // 跨分片残余转义序列状态
    private var parseMode = 0 // 0=normal, 1=ESC, 2=CSI, 3=OSC, 4=OSC_ESC
    private val escBuf = StringBuilder()

    @Synchronized
    fun clear() {
        lines.clear()
        lines.add(ArrayList())
        curRow = 0
        curCol = 0
        parseMode = 0
        escBuf.clear()
    }

    @Synchronized
    fun feed(chunk: String) {
        for (ch in chunk) {
            when (parseMode) {
                0 -> when (ch) {
                    '\u001B' -> {
                        parseMode = 1
                        escBuf.clear()
                    }
                    '\r' -> curCol = 0
                    '\n' -> newLine()
                    '\b' -> if (curCol > 0) curCol--
                    '\t' -> {
                        val spaces = 4 - (curCol % 4)
                        repeat(spaces) { writeChar(' ') }
                    }
                    '\u0007' -> Unit // BEL 忽略
                    else -> if (ch.code >= 0x20) writeChar(ch)
                }
                1 -> when (ch) {
                    '[' -> {
                        parseMode = 2
                        escBuf.clear()
                    }
                    ']' -> {
                        parseMode = 3
                        escBuf.clear()
                    }
                    '(', ')' -> {
                        // 字符集选择序列，直接恢复普通态
                        parseMode = 0
                    }
                    else -> parseMode = 0
                }
                2 -> {
                    if (ch in '@'..'~') {
                        handleCsi(escBuf.toString(), ch)
                        parseMode = 0
                    } else {
                        escBuf.append(ch)
                    }
                }
                3 -> {
                    when (ch) {
                        '\u0007' -> parseMode = 0
                        '\u001B' -> parseMode = 4
                    }
                }
                4 -> {
                    parseMode = if (ch == '\\') 0 else 3
                }
            }
        }
    }

    private fun newLine() {
        curRow++
        curCol = 0
        while (lines.size <= curRow) {
            lines.add(ArrayList())
        }
        if (lines.size > maxLines) {
            val drop = lines.size - maxLines
            repeat(drop) { lines.removeAt(0) }
            curRow = (curRow - drop).coerceAtLeast(0)
        }
    }

    private fun writeChar(ch: Char) {
        val row = lines[curRow]
        val style = currentSpanStyle()
        while (row.size < curCol) row.add(StyledCell(' ', null))
        if (curCol == row.size) {
            row.add(StyledCell(ch, style))
        } else {
            row[curCol] = StyledCell(ch, style)
        }
        curCol++
    }

    private fun handleCsi(paramsRaw: String, cmd: Char) {
        val cleaned = paramsRaw.trimStart('?', '>', '!')
        val params = if (cleaned.isEmpty()) {
            emptyList()
        } else {
            cleaned.split(';').map { it.toIntOrNull() ?: 0 }
        }
        when (cmd) {
            'm' -> applySgr(params.ifEmpty { listOf(0) })
            'J' -> {
                val mode = params.firstOrNull() ?: 0
                if (mode == 2 || mode == 3) {
                    lines.clear()
                    lines.add(ArrayList())
                    curRow = 0
                    curCol = 0
                } else if (mode == 0) {
                    val row = lines[curRow]
                    if (curCol < row.size) row.subList(curCol, row.size).clear()
                    while (lines.size > curRow + 1) lines.removeAt(lines.lastIndex)
                }
            }
            'K' -> {
                val mode = params.firstOrNull() ?: 0
                val row = lines[curRow]
                when (mode) {
                    0 -> if (curCol < row.size) row.subList(curCol, row.size).clear()
                    1 -> for (i in 0 until curCol.coerceAtMost(row.size)) row[i] = StyledCell(' ', null)
                    2 -> row.clear()
                }
            }
            'H', 'f' -> {
                val targetCol = (params.getOrNull(1) ?: 1) - 1
                curCol = targetCol.coerceAtLeast(0)
            }
            'G' -> curCol = ((params.firstOrNull() ?: 1) - 1).coerceAtLeast(0)
            'C' -> curCol += (params.firstOrNull() ?: 1).coerceAtLeast(1)
            'D' -> curCol = (curCol - (params.firstOrNull() ?: 1).coerceAtLeast(1)).coerceAtLeast(0)
        }
    }

    private fun applySgr(codes: List<Int>) {
        var i = 0
        while (i < codes.size) {
            when (val code = codes[i]) {
                0 -> {
                    fg = null; bg = null; bold = false; dim = false; italic = false; underline = false; inverse = false
                }
                1 -> bold = true
                2 -> dim = true
                3 -> italic = true
                4 -> underline = true
                7 -> inverse = true
                22 -> { bold = false; dim = false }
                23 -> italic = false
                24 -> underline = false
                27 -> inverse = false
                in 30..37 -> fg = ANSI_STD_COLORS[code - 30]
                39 -> fg = null
                in 40..47 -> bg = ANSI_STD_COLORS[code - 40]
                49 -> bg = null
                in 90..97 -> fg = ANSI_BRIGHT_COLORS[code - 90]
                in 100..107 -> bg = ANSI_BRIGHT_COLORS[code - 100]
                38, 48 -> {
                    val isFg = code == 38
                    val mode = codes.getOrNull(i + 1)
                    if (mode == 5 && i + 2 < codes.size) {
                        val c = ansi256Color(codes[i + 2])
                        if (isFg) fg = c else bg = c
                        i += 2
                    } else if (mode == 2 && i + 4 < codes.size) {
                        val c = Color(
                            codes[i + 2].coerceIn(0, 255),
                            codes[i + 3].coerceIn(0, 255),
                            codes[i + 4].coerceIn(0, 255),
                        )
                        if (isFg) fg = c else bg = c
                        i += 4
                    }
                }
            }
            i++
        }
    }

    private fun currentSpanStyle(): SpanStyle? {
        if (fg == null && bg == null && !bold && !dim && !italic && !underline && !inverse) return null
        val resolvedFg = if (inverse) (bg ?: TerminalBg) else (fg ?: TerminalFg)
        val resolvedBg = if (inverse) (fg ?: TerminalFg) else bg
        return SpanStyle(
            color = if (dim) resolvedFg.copy(alpha = 0.6f) else resolvedFg,
            background = resolvedBg ?: Color.Unspecified,
            fontWeight = if (bold) FontWeight.Bold else null,
            fontStyle = if (italic) FontStyle.Italic else null,
            textDecoration = if (underline) TextDecoration.Underline else null,
        )
    }

    @Synchronized
    fun snapshotAnnotatedLines(): List<AnnotatedString> {
        return lines.map { row ->
            if (row.isEmpty()) {
                AnnotatedString("")
            } else {
                buildAnnotatedString {
                    var runStart = 0
                    var runStyle = row[0].style
                    for (idx in row.indices) {
                        append(row[idx].ch)
                        val nextStyle = row[idx].style
                        if (nextStyle != runStyle) {
                            if (runStyle != null) addStyle(runStyle, runStart, idx)
                            runStart = idx
                            runStyle = nextStyle
                        }
                    }
                    if (runStyle != null) addStyle(runStyle, runStart, row.size)
                }
            }
        }
    }

    companion object {
        private val ANSI_STD_COLORS = arrayOf(
            Color(0xFF1F2329), // 30 黑
            Color(0xFFF87171), // 31 红
            Color(0xFF4ADE80), // 32 绿
            Color(0xFFFACC15), // 33 黄
            Color(0xFF60A5FA), // 34 蓝
            Color(0xFFC084FC), // 35 紫
            Color(0xFF22D3EE), // 36 青
            Color(0xFFE5E7EB), // 37 白
        )
        private val ANSI_BRIGHT_COLORS = arrayOf(
            Color(0xFF6B7280), // 90 亮黑
            Color(0xFFFCA5A5), // 91 亮红
            Color(0xFF86EFAC), // 92 亮绿
            Color(0xFFFDE047), // 93 亮黄
            Color(0xFF93C5FD), // 94 亮蓝
            Color(0xFFD8B4FE), // 95 亮紫
            Color(0xFF67E8F9), // 96 亮青
            Color(0xFFFFFFFF), // 97 亮白
        )

        private fun ansi256Color(index: Int): Color {
            val n = index.coerceIn(0, 255)
            return when {
                n < 8 -> ANSI_STD_COLORS[n]
                n < 16 -> ANSI_BRIGHT_COLORS[n - 8]
                n < 232 -> {
                    val v = n - 16
                    val r = (v / 36) * 51
                    val g = ((v / 6) % 6) * 51
                    val b = (v % 6) * 51
                    Color(r, g, b)
                }
                else -> {
                    val gray = 8 + (n - 232) * 10
                    Color(gray, gray, gray)
                }
            }
        }
    }
}
