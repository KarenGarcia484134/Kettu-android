package sh.kettu.android.ui.marketplace

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.common.SiteIconBadge
import sh.kettu.android.ui.main.ComputerDot
import sh.kettu.kit.model.InstalledKettuPlugin
import sh.kettu.kit.model.ListingVisibility
import sh.kettu.kit.model.McpCheck
import java.util.Collections
import java.util.Locale
import kotlin.math.abs

// ============================================================================
// Marketplace 共享基础组件（零转圈 spinner，统一使用 3×3 九点阵 DotMatrix）
// ============================================================================

/** 内存中对 data URL 插件图标位图的轻量 LRU 缓存，避免滑动反复解码。 */
internal object MarketDataUrlImageCache {
    private const val MAX_ENTRIES = 96
    private val map = Collections.synchronizedMap(
        object : LinkedHashMap<String, ImageBitmap>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                size > MAX_ENTRIES
        },
    )

    fun peek(key: String): ImageBitmap? = synchronized(map) { map[key] }

    suspend fun decode(dataUrl: String): ImageBitmap? {
        peek(dataUrl)?.let { return it }
        val comma = dataUrl.indexOf(',')
        if (comma <= 0) return null
        val header = dataUrl.substring(0, comma)
        if (!header.contains(";base64", ignoreCase = true)) return null
        val encoded = dataUrl.substring(comma + 1)
        val bitmap = withContext(Dispatchers.Default) {
            runCatching {
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        } ?: return null
        synchronized(map) { map[dataUrl] = bitmap }
        return bitmap
    }
}

/** 市场页面顶部导航栏（支持在配对 ≥2 台主机时展示显性主机切换胶囊）。 */
@Composable
internal fun MarketTopBar(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    hostSwitcher: (@Composable () -> Unit)? = null,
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
                .height(54.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                modifier = Modifier.weight(1f),
                horizontalAlignment = if (hostSwitcher != null) Alignment.Start else Alignment.CenterHorizontally,
            ) {
                Text(
                    text = title,
                    style = KettuType.navTitle,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (hostSwitcher == null && !subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = KettuType.tag,
                        color = colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (hostSwitcher != null) {
                hostSwitcher()
            }
            if (trailing != null) {
                trailing()
            } else if (hostSwitcher == null) {
                Spacer(Modifier.size(38.dp))
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.lineSubtle)
    }
}

/** 顶栏显性主机切换胶囊（配对 ≥2 台主机时展示，点击切换市场目标主机）。 */
@Composable
internal fun MarketHostSwitchCapsule(
    host: HostModel,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    val hostUi by host.state.collectAsState()
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(colors.card)
            .border(0.5.dp, colors.line, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ComputerDot(hostState = hostUi, size = 7.dp)
        Text(
            text = hostUi.name,
            style = KettuType.tag.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 104.dp),
        )
        KettuIconView(icon = KettuIcon.ChevronDown, size = 12.dp, tint = colors.ink3)
    }
}

/** 市场目标主机选择 BottomSheet。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarketHostSwitchSheet(
    hosts: List<HostModel>,
    selectedHostId: String,
    onSelect: (HostModel) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.desk,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = KettuStrings.t("Switch computer"),
                style = KettuType.navTitle,
                color = colors.ink,
            )
            Text(
                text = KettuStrings.t("Marketplace installs and manages plugins, MCP servers, skills, and workflows on the selected computer."),
                style = KettuType.facts,
                color = colors.ink3,
            )
            Spacer(Modifier.height(2.dp))
            KettuCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                hosts.forEachIndexed { idx, candidate ->
                    if (idx > 0) MarketCardDivider()
                    val st by candidate.state.collectAsState()
                    val selected = candidate.id == selectedHostId
                    val online = st.effectiveLinkVisual() == HostLinkVisual.Online
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelect(candidate)
                                onDismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ComputerDot(hostState = st, size = 8.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = st.name,
                                style = KettuType.rowTitle,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (online) KettuStrings.t("Online") else KettuStrings.t("Offline"),
                                style = KettuType.tag,
                                color = if (online) colors.success else colors.ink3,
                            )
                        }
                        if (selected) {
                            KettuIconView(icon = KettuIcon.Check, size = 16.dp, tint = colors.control)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
internal fun MarketIconButton(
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
internal fun MarketSearchField(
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
                Text(
                    text = placeholder,
                    style = KettuType.body,
                    color = colors.faint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
internal fun MarketTextField(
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
            Text(
                text = placeholder,
                style = if (mono) KettuType.code else KettuType.body,
                color = colors.faint,
            )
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
internal fun MarketFilterChip(
    label: String,
    selected: Boolean,
    count: Int? = null,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) colors.primaryBg else colors.card)
            .border(0.5.dp, if (selected) colors.control else colors.line, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = label,
            style = KettuType.buttonSmall,
            color = if (selected) colors.primaryInk else colors.ink2,
        )
        if (count != null && count > 0) {
            Text(
                text = count.toString(),
                style = KettuType.tag.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = if (selected) colors.primaryInk else colors.ink3,
            )
        }
    }
}

/**
 * 市场条目统一图标块：
 * 优先渲染宿主预检缓存的 `data:image/...` 真实插件图标，其次加载云端 HTTPS 图标，
 * 再其次尝试远程站点 Favicon，最后优雅回退到语义图标或首字母徽章。
 */
@Composable
internal fun MarketIconTile(
    title: String,
    iconUrl: String? = null,
    siteUrl: String? = null,
    fallbackIcon: KettuIcon = KettuIcon.Puzzle,
    size: Dp = 36.dp,
    cornerRadius: Dp = 9.dp,
    accentBackground: Color? = null,
    accentTint: Color? = null,
    useInitialFallback: Boolean = false,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(cornerRadius)
    val bg = accentBackground ?: colors.subtle
    val tint = accentTint ?: colors.primaryInk
    val trimmedIcon = iconUrl?.trim()?.takeIf { it.isNotEmpty() }

    @Composable
    fun FallbackContent() {
        val letter = title.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()
        if (useInitialFallback && letter != null) {
            Text(
                text = letter.toString(),
                style = KettuType.rowTitle.copy(fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.SemiBold),
                color = tint,
            )
        } else {
            KettuIconView(icon = fallbackIcon, size = size * 0.52f, tint = tint)
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(bg)
            .border(0.5.dp, colors.lineSubtle, shape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            trimmedIcon != null && trimmedIcon.startsWith("data:image/", ignoreCase = true) -> {
                val decoded by produceState<ImageBitmap?>(
                    initialValue = MarketDataUrlImageCache.peek(trimmedIcon),
                    key1 = trimmedIcon,
                ) {
                    if (value == null) {
                        value = MarketDataUrlImageCache.decode(trimmedIcon)
                    }
                }
                val bmp = decoded
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(size)
                            .clip(shape),
                    )
                } else {
                    FallbackContent()
                }
            }
            trimmedIcon != null && (trimmedIcon.startsWith("https://") || trimmedIcon.startsWith("http://")) -> {
                SubcomposeAsyncImage(
                    model = trimmedIcon,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(size)
                        .clip(shape),
                    loading = { FallbackContent() },
                    error = { FallbackContent() },
                )
            }
            !siteUrl.isNullOrBlank() -> {
                SiteIconBadge(
                    url = siteUrl,
                    size = size * 0.62f,
                    cornerRadius = 5.dp,
                    fallbackIcon = fallbackIcon,
                    fallbackTint = tint,
                )
            }
            else -> FallbackContent()
        }
    }
}

/** 官方发布者认证角标。 */
@Composable
internal fun MarketOfficialBadge(size: Dp = 13.dp) {
    KettuIconView(icon = KettuIcon.BadgeCheck, size = size, tint = Palette.colors.control)
}

/** 行内运行状态圆点（ok / warn / danger / idle）。 */
@Composable
internal fun MarketStatusDot(tone: String, size: Dp = 7.dp) {
    val colors = Palette.colors
    val color = when (tone) {
        "ok" -> colors.online
        "warn" -> colors.warning
        "danger" -> colors.dangerStrong
        else -> colors.faint
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}

/** Installed 顶部克制的待办摘要条（仅存在待处理事项时展示）。 */
@Composable
internal fun MarketAttentionBar(
    summary: String,
    actionLabel: String? = null,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.warningTint)
            .border(0.5.dp, colors.warning.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KettuIconView(icon = KettuIcon.Alert, size = 15.dp, tint = colors.warning)
        Text(
            text = summary,
            style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!actionLabel.isNullOrBlank()) {
            Text(
                text = actionLabel,
                style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                color = colors.warning,
            )
        }
        KettuIconView(icon = KettuIcon.ChevronRight, size = 14.dp, tint = colors.warning)
    }
}

/**
 * 全站统一安静单列平铺列表行。
 * 遵循高保真规范：左图标块 + 中标题/元信息行（可选状态点、官方标） + 右固定槽位（操作/标签/开关/箭头）。
 */
@Composable
internal fun MarketRowItem(
    title: String,
    subtitle: String,
    icon: KettuIcon,
    iconUrl: String? = null,
    siteUrl: String? = null,
    useInitialFallback: Boolean = false,
    official: Boolean = false,
    statusDotTone: String? = null,
    tag: String? = null,
    tagPositive: Boolean = false,
    tagTone: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MarketIconTile(
            title = title,
            iconUrl = iconUrl,
            siteUrl = siteUrl,
            fallbackIcon = icon,
            size = 36.dp,
            cornerRadius = 9.dp,
            useInitialFallback = useInitialFallback,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = KettuType.rowTitle,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (official) {
                    MarketOfficialBadge(size = 13.dp)
                }
            }
            if (subtitle.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (statusDotTone != null) {
                        MarketStatusDot(tone = statusDotTone, size = 6.5.dp)
                    }
                    Text(
                        text = subtitle,
                        style = KettuType.facts,
                        color = colors.ink3,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (trailing != null) {
            trailing()
        } else if (!tag.isNullOrBlank()) {
            val (fg, bg) = when (tagTone) {
                "warn" -> colors.warning to colors.warningTint
                "danger" -> colors.dangerStrong to colors.dangerTint
                "muted" -> colors.ink3 to colors.subtle
                else -> if (tagPositive) colors.success to colors.successTint else colors.primaryInk to colors.primaryBg
            }
            KettuTag(text = tag, color = fg, background = bg)
        }
        if (showChevron) {
            KettuIconView(icon = KettuIcon.ChevronRight, size = 15.dp, tint = colors.faint)
        }
    }
}

@Composable
internal fun MarketCardDivider(startIndent: Dp = 14.dp) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startIndent),
        thickness = 0.5.dp,
        color = Palette.colors.lineSubtle,
    )
}

/** 警告/错误/信息提示横幅（文案包裹在 SelectionContainer 内且不包裹任何按钮）。 */
@Composable
internal fun MarketBanner(text: String, tone: String = "danger") {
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

/** 市场加载卡片（严禁圆圈 spinner，统一使用 Kettu 原生 3×3 九点阵 DotMatrix）。 */
@Composable
internal fun MarketLoadingCard(text: String) {
    val colors = Palette.colors
    KettuCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DotMatrix(size = 16.dp, color = colors.fox, animated = true)
            Text(text = text, style = KettuType.facts, color = colors.ink2)
        }
    }
}

/** 行内轻量九点阵加载指示器（用于弹窗/按钮/等待授权态）。 */
@Composable
internal fun MarketInlineLoading(text: String, color: Color = Palette.colors.fox) {
    val colors = Palette.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DotMatrix(size = 14.dp, color = color, animated = true)
        Text(text = text, style = KettuType.facts, color = colors.ink3)
    }
}

@Composable
internal fun WorkflowStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = Palette.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.subtle)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = value, style = KettuType.navTitle, color = colors.ink)
        Text(text = label, style = KettuType.tag, color = colors.ink3)
    }
}

internal fun kindLabel(kind: String): String = when (kind) {
    "workflow" -> KettuStrings.t("Workflow")
    "skill" -> KettuStrings.t("Skill")
    "mcp-server" -> "MCP"
    "agent-plugin", "plugin" -> KettuStrings.t("Plugin")
    else -> kind
}

internal fun visibilityLabel(v: ListingVisibility): String = when (v) {
    ListingVisibility.EVERYONE -> KettuStrings.t("Public")
    ListingVisibility.UNLISTED -> KettuStrings.t("Unlisted")
    ListingVisibility.ONLY_ME -> KettuStrings.t("Only me")
}

internal fun runtimeTierLabel(tier: String?): String? = when (tier?.lowercase(Locale.ROOT)) {
    "content", "tier1" -> KettuStrings.t("Content pack")
    "sandbox", "tier2" -> KettuStrings.t("Sandboxed script")
    "native", "tier3" -> KettuStrings.t("Client native")
    else -> null
}

internal fun pluginStateTone(state: InstalledKettuPlugin.State): String = when (state) {
    InstalledKettuPlugin.State.READY -> "ok"
    InstalledKettuPlugin.State.NEEDS_SETUP -> "warn"
    InstalledKettuPlugin.State.ERROR -> "danger"
    InstalledKettuPlugin.State.OFF -> "idle"
}

internal fun pluginStateLabel(state: InstalledKettuPlugin.State): String = when (state) {
    InstalledKettuPlugin.State.READY -> KettuStrings.t("Ready")
    InstalledKettuPlugin.State.NEEDS_SETUP -> KettuStrings.t("Needs setup")
    InstalledKettuPlugin.State.ERROR -> KettuStrings.t("Error")
    InstalledKettuPlugin.State.OFF -> KettuStrings.t("Off")
}

internal fun mcpCheckTone(check: McpCheck?, on: Boolean): String {
    if (!on) return "idle"
    return when (check) {
        is McpCheck.Connected -> "ok"
        is McpCheck.NeedsSignIn -> "warn"
        is McpCheck.Error -> "danger"
        is McpCheck.ProjectOnly, is McpCheck.Checking, null -> "idle"
    }
}

internal fun mcpCheckSummary(check: McpCheck?, on: Boolean): String {
    if (!on) return KettuStrings.t("Off")
    return when (check) {
        is McpCheck.Checking -> KettuStrings.t("Checking…")
        is McpCheck.Connected -> KettuStrings.tf("%lld tools", check.tools)
        is McpCheck.NeedsSignIn -> KettuStrings.t("Needs sign-in")
        is McpCheck.ProjectOnly -> KettuStrings.t("Project folder only")
        is McpCheck.Error -> when (check.reason) {
            "command-not-found" -> KettuStrings.t("Command not found")
            "timeout" -> KettuStrings.t("Timed out")
            "http" -> check.status?.let { "HTTP $it" } ?: KettuStrings.t("HTTP error")
            "cannot-connect" -> KettuStrings.t("Cannot connect")
            "missing-variable" -> KettuStrings.t("Missing environment variable")
            else -> check.detail?.lineSequence()?.firstOrNull()?.take(60)?.takeIf { it.isNotBlank() }
                ?: KettuStrings.t("Exited with error")
        }
        null -> KettuStrings.t("Idle")
    }
}

internal fun formatMarketBytes(bytes: Int): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

internal fun formatRelativeMillis(epochMs: Double, nowMs: Double = System.currentTimeMillis().toDouble()): String {
    val diffSec = abs(((nowMs - epochMs) / 1000.0).toLong())
    val isZh = KettuStrings.isChinese()
    return when {
        diffSec < 60L -> if (isZh) "刚刚" else "just now"
        diffSec < 3600L -> if (isZh) "${diffSec / 60L} 分钟前" else "${diffSec / 60L}m ago"
        diffSec < 86_400L -> if (isZh) "${diffSec / 3600L} 小时前" else "${diffSec / 3600L}h ago"
        else -> if (isZh) "${diffSec / 86_400L} 天前" else "${diffSec / 86_400L}d ago"
    }
}

internal fun openMarketExternalUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
