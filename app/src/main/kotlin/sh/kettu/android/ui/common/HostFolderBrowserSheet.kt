package sh.kettu.android.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.kit.client.completePath
import sh.kettu.kit.model.PathCompletion

// ============================================================================
// 电脑文件夹浏览器（1:1 复刻 iOS HostFolderBrowser.swift）
// 通过主机 `paths.complete` 实时逐级浏览任意目录，支持 Git 仓库标识、手动路径直达、
// 显示隐藏目录、返回上一级与一键打开/添加为项目。
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostFolderBrowserSheet(
    host: HostModel,
    actionLabel: String = KettuStrings.t("Open"),
    verbLabel: String = KettuStrings.t("Opens"),
    note: String? = null,
    onDismiss: () -> Unit,
    onChoose: suspend (String) -> Unit,
) {
    val colors = Palette.colors
    var opening by remember(host.id) { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !opening },
    )

    ModalBottomSheet(
        onDismissRequest = { if (!opening) onDismiss() },
        sheetState = sheetState,
        containerColor = colors.app,
        dragHandle = null,
        // 底部安全距与软键盘抬升由内部 bottomSafeWithImePadding 统一管理，避免双重留白
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        HostFolderBrowserContent(
            host = host,
            actionLabel = actionLabel,
            verbLabel = verbLabel,
            note = note,
            opening = opening,
            onOpeningChange = { opening = it },
            onDismiss = onDismiss,
            onChoose = onChoose,
        )
    }
}

@Composable
private fun HostFolderBrowserContent(
    host: HostModel,
    actionLabel: String,
    verbLabel: String,
    note: String?,
    opening: Boolean,
    onOpeningChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onChoose: suspend (String) -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val hostState by host.state.collectAsState()
    // 主机 welcome.platform 上报 Node process.platform（"win32" / "darwin" / "linux"），同时兼容 "Windows*"
    val isWindows = remember(hostState.platform) {
        val p = hostState.platform
        p.equals("win32", ignoreCase = true) || p?.startsWith("Windows", ignoreCase = true) == true
    }
    val homeListing = if (isWindows) "~\\" else "~/"

    var currentDir by remember(host.id) { mutableStateOf(homeListing) }
    var homePath by remember(host.id) { mutableStateOf<String?>(null) }
    var completion by remember(host.id) { mutableStateOf<PathCompletion?>(null) }
    var lastQueriedRaw by remember(host.id) { mutableStateOf("") }
    var loading by remember(host.id) { mutableStateOf(true) }
    var loadError by remember(host.id) { mutableStateOf<String?>(null) }
    var attempt by remember(host.id) { mutableIntStateOf(0) }
    var requestSeq by remember(host.id) { mutableIntStateOf(0) }

    // 选中但尚未进入的子目录（点击行选中，再次点击或点右侧箭头进入；null 表示底部按钮将打开当前目录）
    var pickedPath by remember(currentDir) { mutableStateOf<String?>(null) }
    var showHidden by remember(host.id) { mutableStateOf(false) }

    // 可选：手动路径跳转/过滤框
    var editingPath by remember(host.id) { mutableStateOf(false) }
    var typedPath by remember(host.id) { mutableStateOf("") }
    var actionError by remember(host.id) { mutableStateOf<String?>(null) }

    // 合并常规目录浏览与手动路径输入为单一请求流，通过递增 requestSeq 丢弃乱序响应
    LaunchedEffect(host.id, currentDir, editingPath, typedPath, showHidden, attempt) {
        val rawQuery = if (editingPath) {
            val trimmed = typedPath.trim()
            if (trimmed.isEmpty()) return@LaunchedEffect
            delay(280)
            trimmed
        } else {
            val sep = folderSeparatorOf(currentDir)
            if (currentDir.endsWith(sep)) currentDir else "$currentDir$sep"
        }

        val seq = ++requestSeq
        loading = true
        loadError = null
        val sep = folderSeparatorOf(rawQuery)
        // 主机 paths.complete 仅当段前缀以 '.' 开头时才返回隐藏目录，故开启 showHidden 时并发请求 "<dir>." 合并去重
        val needsHiddenFetch = showHidden && rawQuery.endsWith(sep)

        val result = runCatching {
            coroutineScope {
                val mainDeferred = async { host.client.completePath(rawQuery) }
                val hiddenDeferred = if (needsHiddenFetch) {
                    async { runCatching { host.client.completePath("$rawQuery.") }.getOrNull() }
                } else {
                    null
                }
                val mainRes = mainDeferred.await()
                val hiddenRes = hiddenDeferred?.await()
                mergePathCompletions(mainRes, hiddenRes)
            }
        }

        if (seq != requestSeq) return@LaunchedEffect
        result
            .onSuccess { res ->
                if (!editingPath && currentDir.startsWith("~")) {
                    homePath = res.folder
                }
                completion = res
                lastQueriedRaw = rawQuery
                loadError = null
                if (editingPath) pickedPath = null
            }
            .onFailure { err ->
                loadError = err.message ?: KettuStrings.t("Could not read this folder")
            }
        loading = false
    }

    // 手动输入不带尾斜杠的精确子目录时，优先识别 res.exact 并结合查询末段定位该目录（避免误把父目录当成当前目标）
    val exactFolderPath = remember(completion, lastQueriedRaw, editingPath) {
        val comp = completion ?: return@remember null
        if (!editingPath) return@remember null
        val exact = comp.exact?.takeIf { it.kind == "folder" } ?: return@remember null
        val querySep = folderSeparatorOf(lastQueriedRaw)
        if (lastQueriedRaw.endsWith(querySep)) return@remember null
        val tailSegment = lastQueriedRaw.substringAfterLast(querySep)
        if (tailSegment.isEmpty() || tailSegment == "~" || tailSegment == "." || tailSegment == "..") {
            return@remember null
        }
        joinFolderPath(comp.folder, tailSegment)
    }
    val shownDir = exactFolderPath ?: completion?.folder ?: currentDir
    val sep = folderSeparatorOf(shownDir)
    val parentDir = remember(shownDir) { parentFolderOf(shownDir) }
    val targetPath = pickedPath ?: exactFolderPath ?: completion?.folder

    // 系统返回键优先退出路径编辑框或退回上一级目录，避免一步关闭整个目录浏览器
    BackHandler(enabled = !opening && (editingPath || parentDir != null)) {
        if (editingPath) {
            editingPath = false
        } else if (parentDir != null) {
            currentDir = parentDir
        }
    }

    val folderItems = remember(completion, showHidden) {
        val comp = completion ?: return@remember emptyList()
        comp.entries
            .filter { entry ->
                entry.kind == "folder" && (showHidden || !entry.name.startsWith("."))
            }
            .sortedBy { it.name.lowercase() }
            .map { entry ->
                BrowserFolderEntry(
                    name = entry.name,
                    path = joinFolderPath(comp.folder, entry.name),
                    repo = entry.repo == true,
                )
            }
    }

    val headerTitle = remember(shownDir, homePath) {
        val trimmed = if (shownDir.length > 1 && shownDir.endsWith(sep)) shownDir.dropLast(1) else shownDir
        when {
            homePath != null && trimmed == homePath -> if (KettuStrings.isChinese()) "主目录" else "Home"
            trimmed == "~" -> if (KettuStrings.isChinese()) "主目录" else "Home"
            else -> trimmed.substringAfterLast(sep).ifEmpty { trimmed }
        }
    }
    val shortShownPath = remember(shownDir, homePath) { shortenWithHome(shownDir, homePath) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bottomSafeWithImePadding(minBottomWhenNoNavBar = 14.dp),
    ) {
        // 顶部标题栏：关闭 + 目录名/路径 + 返回上一级 / 手动路径切换
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.card)
                    .border(0.5.dp, colors.line, CircleShape)
                    .clickable(enabled = !opening, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Close, size = 15.dp, tint = colors.ink)
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headerTitle,
                    style = KettuType.navTitle,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = shortShownPath,
                    style = KettuType.code.copy(fontSize = 11.5.sp),
                    color = colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 切换手动路径输入框：预填带尾随分隔符的目录路径，防止防抖后被主机按末斜杠切回父目录
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (editingPath) colors.primaryBg else colors.card)
                    .border(0.5.dp, if (editingPath) colors.control else colors.line, CircleShape)
                    .clickable(enabled = !opening) {
                        editingPath = !editingPath
                        if (editingPath) {
                            typedPath = if (shownDir.endsWith(sep)) shownDir else "$shownDir$sep"
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(
                    icon = KettuIcon.Search,
                    size = 15.dp,
                    tint = if (editingPath) colors.control else colors.ink2,
                )
            }

            // 返回上一级目录按钮
            if (parentDir != null) {
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(CircleShape)
                        .background(colors.card)
                        .border(0.5.dp, colors.line, CircleShape)
                        .clickable(enabled = !opening) {
                            editingPath = false
                            currentDir = parentDir
                        }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KettuIconView(icon = KettuIcon.ArrowUp, size = 14.dp, tint = colors.ink)
                    Text(
                        text = KettuStrings.t("Up one folder"),
                        style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                        color = colors.ink,
                    )
                }
            }
        }

        // 可选路径输入直达栏
        if (editingPath) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.card)
                    .border(0.5.dp, colors.control, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 主目录快捷跳转胶囊
                Text(
                    text = "~",
                    style = KettuType.code.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.control,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.primaryBg)
                        .clickable { typedPath = homeListing }
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (typedPath.isEmpty()) {
                        Text(
                            text = if (isWindows) "C:\\Projects\\" else "~/Projects/",
                            style = KettuType.code.copy(fontSize = 13.sp),
                            color = colors.faint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = typedPath,
                        onValueChange = { typedPath = it },
                        singleLine = true,
                        textStyle = KettuType.code.copy(fontSize = 13.sp, color = colors.ink),
                        cursorBrush = SolidColor(colors.control),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (typedPath.isNotEmpty()) {
                    KettuIconView(
                        icon = KettuIcon.Close,
                        size = 14.dp,
                        tint = colors.faint,
                        modifier = Modifier.clickable { typedPath = "" },
                    )
                }
            }
        }

        // 提示语 + 目录数量头 + 隐藏文件夹切换 + 已有缓存时的独立错误提示条
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!note.isNullOrBlank()) {
                Text(
                    text = note,
                    style = KettuType.facts,
                    color = colors.ink3,
                )
            }
            if (loadError != null && completion != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.dangerTint)
                        .border(0.5.dp, colors.dangerBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KettuIconView(icon = KettuIcon.Alert, size = 14.dp, tint = colors.dangerStrong)
                    SelectionContainer(modifier = Modifier.weight(1f)) {
                        Text(
                            text = loadError!!,
                            style = KettuType.tag,
                            color = colors.dangerStrong,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = KettuStrings.t("Try again"),
                        style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.dangerStrong,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { attempt++ }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = buildString {
                        append(KettuStrings.t("Folders"))
                        if (completion != null) append("  ${folderItems.size}")
                    },
                    style = KettuType.tag.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink3,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (showHidden) {
                        if (KettuStrings.isChinese()) "隐藏 . 目录" else "Hide hidden"
                    } else {
                        if (KettuStrings.isChinese()) "显示 . 目录" else "Show hidden"
                    },
                    style = KettuType.tag,
                    color = colors.control,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { showHidden = !showHidden }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // 中部文件夹列表（对齐 iOS HostFolderPage）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 380.dp)
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(colors.subtle)
                .border(0.5.dp, colors.lineSubtle, RoundedCornerShape(15.dp)),
        ) {
            when {
                loading && completion == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = colors.control,
                        )
                    }
                }
                loadError != null && completion == null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = loadError!!,
                                    style = KettuType.facts,
                                    color = colors.dangerStrong,
                                )
                                Text(
                                    text = KettuStrings.t("You can go up, or try again."),
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                )
                            }
                        }
                        KettuButton(
                            text = KettuStrings.t("Try again"),
                            style = KettuButtonStyle.Subtle,
                            onClick = { attempt++ },
                        )
                    }
                }
                folderItems.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = KettuStrings.t("No folders here."),
                            style = KettuType.body,
                            color = colors.ink2,
                        )
                        Text(
                            text = KettuStrings.t("You can still open this folder."),
                            style = KettuType.facts,
                            color = colors.ink3,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                    ) {
                        items(folderItems, key = { it.path }) { item ->
                            val selected = item.path == pickedPath
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(if (selected) colors.card else Color.Transparent)
                                    .then(
                                        if (selected) Modifier.border(0.5.dp, colors.line, RoundedCornerShape(11.dp))
                                        else Modifier,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // 左侧主点击区：单击选中该目录；再次单击已选中项则直接进入
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                        .clickable(enabled = !opening) {
                                            if (selected) {
                                                editingPath = false
                                                currentDir = item.path
                                            } else {
                                                pickedPath = item.path
                                            }
                                        }
                                        .padding(start = 12.dp, end = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    KettuIconView(
                                        icon = if (item.repo) KettuIcon.FolderOpen else KettuIcon.Folder,
                                        size = 18.dp,
                                        tint = if (item.repo) colors.control else colors.folder,
                                    )
                                    Text(
                                        text = item.name,
                                        style = KettuType.body.copy(
                                            fontSize = 15.sp,
                                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        ),
                                        color = colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (item.repo) {
                                        Text(
                                            text = KettuStrings.t("Git repository"),
                                            style = KettuType.tag,
                                            color = colors.ink3,
                                            maxLines = 1,
                                        )
                                    }
                                }

                                // 右侧箭头独立热区：一键进入该子目录
                                Box(
                                    modifier = Modifier
                                        .size(width = 40.dp, height = 46.dp)
                                        .clickable(enabled = !opening) {
                                            editingPath = false
                                            currentDir = item.path
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    KettuIconView(
                                        icon = KettuIcon.ChevronRight,
                                        size = 14.dp,
                                        tint = colors.faint,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)

        // 底部操作区：待打开路径预览芯片 + 全宽主按钮
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.card)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!actionError.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    KettuIconView(icon = KettuIcon.Alert, size = 14.dp, tint = colors.dangerStrong)
                    SelectionContainer(modifier = Modifier.weight(1f)) {
                        Text(
                            text = actionError!!,
                            style = KettuType.tag,
                            color = colors.dangerStrong,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                val previewPath = shortenWithHome(targetPath ?: shownDir, homePath)
                val previewSep = folderSeparatorOf(previewPath)
                val lastSepIdx = previewPath.dropLast(1).lastIndexOf(previewSep)
                val head = if (lastSepIdx >= 0) previewPath.substring(0, lastSepIdx + 1) else ""
                val tail = if (lastSepIdx >= 0) previewPath.substring(lastSepIdx + 1) else previewPath
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = verbLabel,
                        style = KettuType.facts,
                        color = colors.ink3,
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.subtle)
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        KettuIconView(icon = KettuIcon.Folder, size = 13.dp, tint = colors.folder)
                        Text(
                            text = buildAnnotatedString {
                                if (head.isNotEmpty()) {
                                    withStyle(SpanStyle(color = colors.ink3)) { append(head) }
                                }
                                withStyle(SpanStyle(color = colors.ink, fontWeight = FontWeight.Medium)) { append(tail) }
                            },
                            style = KettuType.code.copy(fontSize = 12.5.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            KettuButton(
                text = if (opening) KettuStrings.t("Opening…") else actionLabel,
                enabled = !opening && loadError == null && targetPath != null && completion != null,
                onClick = {
                    val chosen = targetPath ?: return@KettuButton
                    onOpeningChange(true)
                    actionError = null
                    scope.launch {
                        runCatching { onChoose(chosen) }
                            .onSuccess {
                                onOpeningChange(false)
                                onDismiss()
                            }
                            .onFailure { err ->
                                actionError = err.message ?: KettuStrings.t("Could not open this folder")
                                onOpeningChange(false)
                            }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private data class BrowserFolderEntry(
    val name: String,
    val path: String,
    val repo: Boolean,
)

private fun mergePathCompletions(base: PathCompletion, hidden: PathCompletion?): PathCompletion {
    if (hidden == null || hidden.folder != base.folder) return base
    val seen = LinkedHashSet<String>()
    val merged = ArrayList<PathCompletion.Entry>(base.entries.size + hidden.entries.size)
    for (entry in base.entries) {
        if (seen.add(entry.name)) merged.add(entry)
    }
    for (entry in hidden.entries) {
        if (seen.add(entry.name)) merged.add(entry)
    }
    return base.copy(entries = merged)
}

private fun folderSeparatorOf(path: String): Char =
    if (path.contains('\\') && !path.contains('/')) '\\' else '/'

private fun joinFolderPath(folder: String, name: String): String {
    val sep = folderSeparatorOf(folder)
    return if (folder.endsWith(sep)) "$folder$name" else "$folder$sep$name"
}

private fun parentFolderOf(folder: String): String? {
    val sep = folderSeparatorOf(folder)
    var trimmed = folder
    while (trimmed.length > 1 && trimmed.endsWith(sep)) {
        trimmed = trimmed.dropLast(1)
    }
    val cut = trimmed.lastIndexOf(sep)
    if (cut < 0) return null
    val parent = trimmed.substring(0, cut + 1)
    if (parent == trimmed || parent.isEmpty()) return null
    return if (parent.length > 1 && !parent.endsWith(":\\")) parent.dropLast(1) else parent
}

private fun shortenWithHome(path: String, home: String?): String {
    if (home.isNullOrBlank()) return path
    val sep = folderSeparatorOf(home)
    return when {
        path == home -> "~"
        path.startsWith("$home$sep") -> "~${path.removePrefix(home)}"
        else -> path
    }
}
