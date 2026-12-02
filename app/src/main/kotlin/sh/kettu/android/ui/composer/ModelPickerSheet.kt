package sh.kettu.android.ui.composer

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionModel
import sh.kettu.android.system.AppLockController
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.ConcentricLimitRings
import sh.kettu.android.ui.common.ContextPie
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuSegmentedControl
import sh.kettu.android.ui.common.KettuSwitch
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.newsession.shouldShowCodexSpeedUnavailableNotice
import sh.kettu.kit.client.autoCompact
import sh.kettu.kit.client.context
import sh.kettu.kit.client.contextEstimates
import sh.kettu.kit.client.modelRequestsOverview
import sh.kettu.kit.model.ActiveSpeed
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.AutoCompactSettings
import sh.kettu.kit.model.CardWindow
import sh.kettu.kit.model.ConfigOption
import sh.kettu.kit.model.ConfigValue
import sh.kettu.kit.model.ContextBreakdown
import sh.kettu.kit.model.ContextEstimates
import sh.kettu.kit.model.ContextList
import sh.kettu.kit.model.ModelRating
import sh.kettu.kit.model.ModelRequestsOverview
import sh.kettu.kit.model.OutputSpeed
import sh.kettu.kit.model.PlanLimit
import sh.kettu.kit.model.PlanLimitLevel
import sh.kettu.kit.model.SessionUsage
import sh.kettu.kit.model.cardGroups
import sh.kettu.kit.model.cardWindows
import sh.kettu.kit.model.hasTimedBasePool
import sh.kettu.kit.model.resolvePromptCacheSnapshot
import sh.kettu.kit.model.dialStops
import sh.kettu.kit.model.isStale
import sh.kettu.kit.model.menuAgents
import sh.kettu.kit.model.modelConfigSelects
import sh.kettu.kit.model.planTier
import sh.kettu.kit.model.switches
import sh.kettu.kit.model.tightest
import sh.kettu.kit.model.usesModelGroupPresentation
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

// ============================================================================
// 桌面同款 Model Picker 卡片、权限模式卡片与 SessionInfoSheet
// 1:1 复刻 iOS ModelMenu.swift / ComposerMenus.swift / ContextSheet.swift
// ============================================================================

private enum class ModelPickerLevel { Main, More, Agents }

/**
 * 桌面同款 Model Picker 底部卡片：
 * - 顶部 4 个推荐模型，每行严格还原「供应商图标 + 模型名/描述 + SPEED/QUALITY/COST 三项五格评分短条 + 蓝色勾选」
 * - 二级「More models」页面：带实时搜索框与按供应商分组的全量模型列表
 * - 底部思考强度分段选择器（`KettuSegmentedControl`）、Fast mode / Ultracode 等开关条（`KettuSwitch`）
 * - 最底部「Switch agent」二级页面，支持切换主机上的任意可用 Agent
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerSheet(
    agentId: String,
    host: HostModel,
    options: List<ConfigOption>,
    running: Boolean,
    onSetOption: (String, ConfigValue) -> Unit,
    onSwitchAgent: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
    isOnline: Boolean = true,
    loading: Boolean = false,
    footerNote: String? = null,
) {
    val colors = Palette.colors
    val haptic = LocalHapticFeedback.current
    val hostState by host.state.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var level by remember { mutableStateOf(ModelPickerLevel.Main) }
    var searchQuery by remember { mutableStateOf("") }
    var footHint by remember { mutableStateOf<String?>(null) }

    val modelOption = remember(options) {
        options.firstOrNull { it.category == ConfigOption.Category.MODEL && !it.isBoolean }
    }
    val effortOption = remember(options) {
        options.firstOrNull { it.category == ConfigOption.Category.THOUGHT_LEVEL && !it.isBoolean }
    }
    val modelConfigSelects = remember(options) { options.modelConfigSelects() }
    val switchOptions = remember(options) { options.switches() }
    val ultracodeOn = remember(switchOptions) {
        switchOptions.any {
            it.id.contains("ultra", ignoreCase = true) && (it.value as? ConfigValue.Bool)?.value == true
        }
    }

    val allChoices = modelOption?.choices.orEmpty()
    val currentModelValue = (modelOption?.value as? ConfigValue.Text)?.value
    val shownModels = remember(allChoices, currentModelValue) {
        val firstFour = allChoices.take(4)
        val chosen = allChoices.firstOrNull { it.value == currentModelValue }
        if (chosen != null && firstFour.none { it.value == chosen.value }) {
            allChoices.take(3) + chosen
        } else {
            firstFour
        }
    }
    val moreModels = remember(allChoices, shownModels) {
        val shownValues = shownModels.map { it.value }.toSet()
        allChoices.filter { it.value !in shownValues }
    }
    val activeChoice = remember(allChoices, currentModelValue) {
        allChoices.firstOrNull { it.value == currentModelValue }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.raised,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(colors.lineStrong),
            )
        },
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (ultracodeOn && level == ModelPickerLevel.Main) {
                        Modifier.background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, colors.ultra.copy(alpha = 0.08f)),
                            ),
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 10.dp)
                .padding(bottom = 18.dp),
        ) {
            AnimatedContent(
                targetState = level,
                transitionSpec = {
                    val forward = targetState != ModelPickerLevel.Main
                    (slideInHorizontally { if (forward) it / 3 else -it / 3 } + fadeIn(tween(180)))
                        .togetherWith(slideOutHorizontally { if (forward) -it / 3 else it / 3 } + fadeOut(tween(150)))
                },
                label = "modelPickerLevel",
            ) { currentLevel ->
                when (currentLevel) {
                    ModelPickerLevel.Main -> {
                        val hasAnyRating = shownModels.any { ModelRating.ofRow(it) != null }
                        val modelLocked = !isOnline || (modelOption?.idleOnly == true && running)
                        val effortDial = remember(effortOption) { effortOption?.let { dialStops(it) } }
                        val effortStops = effortDial?.stops.orEmpty()
                        val hasControls = shownModels.isNotEmpty() ||
                            effortStops.isNotEmpty() ||
                            modelConfigSelects.isNotEmpty() ||
                            switchOptions.isNotEmpty() ||
                            onSwitchAgent != null

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            if (!hasControls) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (loading && isOnline) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                            color = colors.control,
                                        )
                                        Text(
                                            text = KettuStrings.t("Loading models…"),
                                            style = KettuType.facts,
                                            color = colors.ink3,
                                            textAlign = TextAlign.Center,
                                        )
                                    } else {
                                        Text(
                                            text = if (!isOnline) {
                                                KettuStrings.t("Computer is offline")
                                            } else {
                                                KettuStrings.t("No selectable models are available yet.")
                                            },
                                            style = KettuType.body.copy(fontWeight = FontWeight.Medium),
                                            color = colors.ink,
                                            textAlign = TextAlign.Center,
                                        )
                                        if (!isOnline) {
                                            Text(
                                                text = KettuStrings.t("Reconnect to switch models."),
                                                style = KettuType.facts,
                                                color = colors.ink3,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            }

                            // Model table header: MODEL + SPEED / QUALITY / COST
                            if (modelOption != null && shownModels.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = KettuStrings.t("MODEL").uppercase(),
                                        style = KettuType.tag.copy(
                                            fontSize = 10.sp,
                                            letterSpacing = 0.6.sp,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = colors.faint,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (hasAnyRating) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            MetricHeaderLabel(KettuStrings.t("SPEED"))
                                            MetricHeaderLabel(KettuStrings.t("QUALITY"))
                                            MetricHeaderLabel(KettuStrings.t("COST"))
                                        }
                                    }
                                }

                                // Recommended models list
                                shownModels.forEach { choice ->
                                    val chosen = currentModelValue == choice.value
                                    DesktopModelRow(
                                        agentId = agentId,
                                        choice = choice,
                                        chosen = chosen,
                                        rated = hasAnyRating,
                                        locked = modelLocked,
                                        onClick = {
                                            if (!isOnline) {
                                                footHint = KettuStrings.t("Computer is offline")
                                            } else if (modelLocked) {
                                                footHint = KettuStrings.t("Changes between turns")
                                            } else {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSetOption(modelOption.id, ConfigValue.Text(choice.value))
                                                onDismiss()
                                            }
                                        },
                                    )
                                }

                                // More models drill-down entry
                                if (moreModels.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(13.dp))
                                            .clickable {
                                                searchQuery = ""
                                                footHint = null
                                                level = ModelPickerLevel.More
                                            }
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = KettuStrings.t("More models"),
                                            style = KettuType.body.copy(fontSize = 15.sp),
                                            color = colors.ink2,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = moreModels.size.toString(),
                                            style = KettuType.facts,
                                            color = colors.faint,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        KettuIconView(icon = KettuIcon.ChevronRight, size = 14.dp, tint = colors.faint)
                                    }
                                }
                            }

                            // Effort, model-config selects (e.g. Speed tiers), switches, and Switch agent
                            val showCodexSpeedNotice = shouldShowCodexSpeedUnavailableNotice(
                                agentId = agentId,
                                options = options,
                                isOnline = isOnline,
                                loadingOptions = loading,
                            )
                            val hasSettingsSection = effortStops.isNotEmpty() ||
                                modelConfigSelects.isNotEmpty() ||
                                switchOptions.isNotEmpty() ||
                                showCodexSpeedNotice ||
                                onSwitchAgent != null
                            if (shownModels.isNotEmpty() && hasSettingsSection) {
                                HorizontalDivider(
                                    color = colors.lineSubtle,
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(vertical = 4.dp),
                                )
                            }

                            // Effort segmented control with normalized stop labels
                            if (effortOption != null && effortStops.isNotEmpty()) {
                                val effortLocked = !isOnline || (effortOption.idleOnly == true && running)
                                val effortSelected = effortDial?.shown.orEmpty()
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (effortLocked) 0.45f else 1f)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Text(
                                        text = effortOption.name,
                                        style = KettuType.facts,
                                        color = colors.ink2,
                                    )
                                    KettuSegmentedControl(
                                        options = effortStops.map { it.value to it.name },
                                        selected = effortSelected,
                                        onSelect = { nextVal ->
                                            if (!isOnline) {
                                                footHint = KettuStrings.t("Computer is offline")
                                            } else if (effortLocked) {
                                                footHint = KettuStrings.t("Changes between turns")
                                            } else {
                                                footHint = KettuStrings.t("Higher thinks longer, uses more of your plan")
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSetOption(effortOption.id, ConfigValue.Text(nextVal))
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }

                            // Model-configuration segmented selects (e.g. Codex service-tier: Standard / Fast / Ultrafast)
                            modelConfigSelects.forEach { selectOpt ->
                                val choices = selectOpt.choices.orEmpty()
                                if (choices.isEmpty()) return@forEach
                                val locked = !isOnline || (selectOpt.idleOnly == true && running)
                                val selectedValue = selectOpt.stringValue.orEmpty()
                                val currentChoice = selectOpt.activeChoice
                                val choiceHint = currentChoice?.description?.takeIf { it.isNotBlank() }
                                val lockedMessage = if (!isOnline) {
                                    KettuStrings.t("Computer is offline")
                                } else {
                                    KettuStrings.t("Changes between turns")
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (locked) 0.45f else 1f)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = selectOpt.name,
                                            style = KettuType.facts,
                                            color = colors.ink2,
                                            maxLines = 1,
                                        )
                                        if (choiceHint != null) {
                                            Text(
                                                text = choiceHint,
                                                style = KettuType.tag.copy(fontWeight = FontWeight.Normal),
                                                color = colors.faint,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                    KettuSegmentedControl(
                                        options = choices.map { it.value to it.name },
                                        selected = selectedValue,
                                        onSelect = { nextVal ->
                                            val picked = choices.firstOrNull { it.value == nextVal }
                                            if (locked) {
                                                footHint = lockedMessage
                                            } else {
                                                footHint = picked?.description?.takeIf { it.isNotBlank() }
                                                    ?: selectOpt.description?.takeIf { it.isNotBlank() }
                                                    ?: picked?.name
                                                    ?: selectOpt.name
                                                if (nextVal != selectedValue) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onSetOption(selectOpt.id, ConfigValue.Text(nextVal))
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .semantics {
                                                contentDescription = selectOpt.name
                                                stateDescription = buildString {
                                                    append(currentChoice?.name ?: selectedValue)
                                                    val detail = if (locked) {
                                                        lockedMessage
                                                    } else {
                                                        choiceHint ?: selectOpt.description?.takeIf { it.isNotBlank() }
                                                    }
                                                    if (!detail.isNullOrBlank()) {
                                                        append(", ")
                                                        append(detail)
                                                    }
                                                }
                                            },
                                    )
                                }
                            }

                            if (showCodexSpeedNotice) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = KettuStrings.t("Speed"),
                                        style = KettuType.facts,
                                        color = colors.ink2,
                                    )
                                    Text(
                                        text = KettuStrings.t(
                                            "Not available for this model. Switch to a Codex model that supports speed tiers, or update Kettu on your computer.",
                                        ),
                                        style = KettuType.tag.copy(fontWeight = FontWeight.Normal),
                                        color = colors.faint,
                                    )
                                }
                            }

                            // Boolean switches such as Fast mode / Ultracode
                            switchOptions.forEach { opt ->
                                val checked = (opt.value as? ConfigValue.Bool)?.value == true
                                val isUltra = opt.id.contains("ultra", ignoreCase = true)
                                val locked = !isOnline || (opt.idleOnly == true && running)
                                val icon = when {
                                    isUltra -> KettuIcon.Workflow
                                    opt.isFast -> KettuIcon.Bolt
                                    else -> KettuIcon.Sliders
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (locked) 0.45f else 1f)
                                        .clip(RoundedCornerShape(13.dp))
                                        .clickable {
                                            if (!isOnline) {
                                                footHint = KettuStrings.t("Computer is offline")
                                            } else if (locked) {
                                                footHint = KettuStrings.t("Changes between turns")
                                            } else {
                                                footHint = opt.description ?: opt.name
                                                onSetOption(opt.id, ConfigValue.Bool(!checked))
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    KettuIconView(
                                        icon = icon,
                                        size = 19.dp,
                                        tint = if (isUltra && checked) colors.ultra else if (checked) colors.ink else colors.iconInk,
                                    )
                                    Text(
                                        text = opt.name,
                                        style = KettuType.body.copy(
                                            fontWeight = if (isUltra && checked) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                        color = if (isUltra && checked) colors.ultra else colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    KettuSwitch(
                                        checked = checked,
                                        enabled = !locked,
                                        onCheckedChange = { next ->
                                            footHint = opt.description ?: opt.name
                                            onSetOption(opt.id, ConfigValue.Bool(next))
                                        },
                                    )
                                }
                            }

                            // Switch agent entry (shown only when caller supports agent handoff)
                            if (onSwitchAgent != null) {
                                val switchLocked = !isOnline || running
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (switchLocked) 0.45f else 1f)
                                        .clip(RoundedCornerShape(13.dp))
                                        .clickable {
                                            if (!isOnline) {
                                                footHint = KettuStrings.t("Computer is offline")
                                            } else if (running) {
                                                footHint = KettuStrings.t("Switch between turns")
                                            } else {
                                                searchQuery = ""
                                                footHint = null
                                                level = ModelPickerLevel.Agents
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    KettuIconView(icon = KettuIcon.Relay, size = 19.dp, tint = colors.iconInk)
                                    Text(
                                        text = KettuStrings.t("Switch agent…"),
                                        style = KettuType.body,
                                        color = colors.ink,
                                        modifier = Modifier.weight(1f),
                                    )
                                    KettuIconView(icon = KettuIcon.ChevronRight, size = 14.dp, tint = colors.faint)
                                }
                            }

                            // Footer hint line
                            val footerLine = footHint
                                ?: if (!isOnline && hasControls) KettuStrings.t("Reconnect to switch models.") else null
                                ?: footerNote
                                ?: activeChoice?.let { splitModelChoice(it).second ?: it.name }
                                ?: ""
                            if (footerLine.isNotBlank()) {
                                HorizontalDivider(
                                    color = colors.lineSubtle,
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Text(
                                    text = footerLine,
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }

                    ModelPickerLevel.More -> {
                        val filtered = remember(allChoices, moreModels, searchQuery) {
                            val q = searchQuery.trim()
                            if (q.isEmpty()) moreModels
                            else allChoices.filter {
                                it.name.contains(q, ignoreCase = true) ||
                                    it.value.contains(q, ignoreCase = true) ||
                                    it.group?.contains(q, ignoreCase = true) == true ||
                                    it.description?.contains(q, ignoreCase = true) == true
                            }
                        }
                        val grouped = remember(filtered) {
                            val map = LinkedHashMap<String, MutableList<ConfigOption.Choice>>()
                            filtered.forEach { ch ->
                                val key = ch.group?.takeIf { it.isNotBlank() }
                                    ?: inferVendorGroupName(ch)
                                map.getOrPut(key) { mutableListOf() }.add(ch)
                            }
                            map.entries.toList()
                        }
                        val moreLocked = !isOnline || (modelOption?.idleOnly == true && running)

                        Column(modifier = Modifier.fillMaxWidth()) {
                            PickerSubLevelHeader(
                                title = KettuStrings.t("More models"),
                                trailing = if (searchQuery.isBlank()) {
                                    moreModels.size.toString()
                                } else {
                                    "${filtered.size} / ${allChoices.size}"
                                },
                                onBack = {
                                    searchQuery = ""
                                    level = ModelPickerLevel.Main
                                },
                            )
                            PickerSearchField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = KettuStrings.t("Search models"),
                            )
                            Spacer(Modifier.height(6.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 240.dp, max = 420.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                if (filtered.isEmpty()) {
                                    Text(
                                        text = KettuStrings.t("No models match"),
                                        style = KettuType.facts,
                                        color = colors.ink3,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 28.dp),
                                    )
                                } else {
                                    grouped.forEach { (groupName, items) ->
                                        if (grouped.size > 1 && groupName.isNotBlank()) {
                                            Text(
                                                text = if (groupName == "Other") {
                                                    KettuStrings.t("Other")
                                                } else {
                                                    groupName.uppercase()
                                                },
                                                style = KettuType.tag.copy(
                                                    fontSize = 10.sp,
                                                    letterSpacing = 0.6.sp,
                                                ),
                                                color = colors.faint,
                                                modifier = Modifier.padding(
                                                    start = 12.dp,
                                                    end = 12.dp,
                                                    top = 10.dp,
                                                    bottom = 4.dp,
                                                ),
                                            )
                                        }
                                        items.forEach { choice ->
                                            val chosen = currentModelValue == choice.value
                                            val rating = ModelRating.ofRow(choice)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .alpha(if (moreLocked) 0.45f else 1f)
                                                    .clip(RoundedCornerShape(13.dp))
                                                    .background(if (chosen) colors.selected else Color.Transparent)
                                                    .clickable(enabled = !moreLocked) {
                                                        if (modelOption != null) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onSetOption(modelOption.id, ConfigValue.Text(choice.value))
                                                            onDismiss()
                                                        }
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                AgentMark(
                                                    agentId = resolveModelVendorMark(choice, agentId),
                                                    size = 20.dp,
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = choice.name,
                                                        style = KettuType.rowTitle.copy(fontSize = 15.sp),
                                                        color = colors.ink,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    if (!choice.description.isNullOrBlank()) {
                                                        Text(
                                                            text = choice.description!!,
                                                            style = KettuType.facts,
                                                            color = colors.ink3,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                                if (rating != null) {
                                                    ModelRatingBars(rating = rating, lit = chosen)
                                                }
                                                if (chosen) {
                                                    KettuIconView(
                                                        icon = KettuIcon.Check,
                                                        size = 15.dp,
                                                        tint = colors.control,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ModelPickerLevel.Agents -> {
                        val availableAgents = remember(hostState.agents) {
                            hostState.agents.menuAgents().ifEmpty { hostState.agents }
                        }
                        val filteredAgents = remember(availableAgents, searchQuery) {
                            val q = searchQuery.trim()
                            if (q.isEmpty()) availableAgents
                            else availableAgents.filter { it.name.contains(q, ignoreCase = true) }
                        }

                        Column(modifier = Modifier.fillMaxWidth()) {
                            PickerSubLevelHeader(
                                title = KettuStrings.t("Switch agent"),
                                trailing = "",
                                onBack = {
                                    searchQuery = ""
                                    level = ModelPickerLevel.Main
                                },
                            )
                            if (availableAgents.size > 6) {
                                PickerSearchField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = KettuStrings.t("Search agents"),
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 360.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                val nowMs = System.currentTimeMillis().toDouble()
                                filteredAgents.forEach { item ->
                                    val isCurrent = item.id == agentId
                                    val tightest = item.limits.tightest(nowMs)
                                    val warnTag: Pair<String, Boolean>? = when {
                                        item.signIn == "required" -> KettuStrings.t("Sign in") to false
                                        tightest != null && (tightest.reached || tightest.percent >= 100) ->
                                            KettuStrings.tf("%@ used up", tightest.limit.label) to true
                                        tightest != null && tightest.percent >= 90 ->
                                            "${tightest.limit.label} ${tightest.percent}%" to false
                                        else -> null
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(13.dp))
                                            .background(if (isCurrent) colors.selected else Color.Transparent)
                                            .clickable {
                                                if (!isCurrent) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onSwitchAgent?.invoke(item.id)
                                                }
                                                onDismiss()
                                            }
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        AgentMark(agentId = item.id, size = 22.dp)
                                        Text(
                                            text = item.name,
                                            style = KettuType.rowTitle,
                                            color = colors.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (warnTag != null) {
                                            Text(
                                                text = warnTag.first,
                                                style = KettuType.facts,
                                                color = if (warnTag.second) colors.dangerStrong else colors.warning,
                                            )
                                        }
                                        if (isCurrent) {
                                            KettuIconView(icon = KettuIcon.Check, size = 16.dp, tint = colors.control)
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(
                                color = colors.lineSubtle,
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            Text(
                                text = KettuStrings.t("Takes over from your next message"),
                                style = KettuType.facts,
                                color = colors.ink3,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricHeaderLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = KettuType.tag.copy(
            fontSize = 9.sp,
            letterSpacing = 0.2.sp,
            fontWeight = FontWeight.Medium,
        ),
        color = Palette.colors.faint,
        maxLines = 1,
        modifier = Modifier.width(44.dp),
    )
}

@Composable
private fun DesktopModelRow(
    agentId: String,
    choice: ConfigOption.Choice,
    chosen: Boolean,
    rated: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    val rating = remember(choice) { ModelRating.ofRow(choice) }
    val (shortName, subtitle) = remember(choice) { splitModelChoice(choice) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (locked) 0.45f else 1f)
            .clip(RoundedCornerShape(15.dp))
            .background(if (chosen) colors.selected else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AgentMark(agentId = resolveModelVendorMark(choice, agentId), size = 20.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = shortName,
                    style = KettuType.rowTitle.copy(fontSize = 15.5.sp),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (chosen) {
                    KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control)
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = KettuType.facts,
                    color = colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (rating != null) {
            ModelRatingBars(rating = rating, lit = chosen)
        } else if (rated) {
            Text(
                text = KettuStrings.t("Varies"),
                style = KettuType.facts,
                color = colors.faint,
                modifier = Modifier.width(144.dp),
            )
        }
    }
}

/** 桌面同款 SPEED / QUALITY / COST 三列五格小短条指示器。 */
@Composable
fun ModelRatingBars(
    rating: ModelRating,
    lit: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val activeDefault = if (colors.isDark) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.22f)
    val inactiveTrack = if (colors.isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.07f)
    val litColor by animateColorAsState(
        targetValue = if (lit) colors.control.copy(alpha = 0.85f) else activeDefault,
        animationSpec = tween(180),
        label = "ratingBarLit",
    )

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(rating.speed, rating.quality, rating.cost).forEach { level ->
            Row(
                modifier = Modifier.width(44.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (step in 0 until 5) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(1.5.dp))
                            .background(if (step < level) litColor else inactiveTrack),
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerSubLevelHeader(
    title: String,
    trailing: String,
    onBack: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onBack)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        KettuIconView(icon = KettuIcon.ChevronLeft, size = 18.dp, tint = colors.ink3)
        Text(
            text = title,
            style = KettuType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
            color = colors.ink,
            modifier = Modifier.weight(1f),
        )
        if (trailing.isNotBlank()) {
            Text(text = trailing, style = KettuType.facts, color = colors.faint)
        }
    }
}

@Composable
private fun PickerSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .height(40.dp)
            .clip(shape)
            .background(colors.hover)
            .border(0.5.dp, colors.line, shape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KettuIconView(icon = KettuIcon.Search, size = 16.dp, tint = colors.faint)
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(placeholder, style = KettuType.body.copy(fontSize = 15.sp), color = colors.faint)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = KettuType.body.copy(fontSize = 15.sp, color = colors.ink),
                cursorBrush = SolidColor(colors.control),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            KettuIconView(
                icon = KettuIcon.XCircle,
                size = 16.dp,
                tint = colors.faint,
                modifier = Modifier.clickable { onValueChange("") },
            )
        }
    }
}

// ============================================================================
// PermissionModeSheet：权限模式卡片（1:1 复刻 ModeMenu）
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionModeSheet(
    option: ConfigOption,
    running: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val choices = option.choices.orEmpty()
    val currentVal = (option.value as? ConfigValue.Text)?.value
    val plainChoices = remember(choices) { choices.filterNot { isFullAccessMode(it.value, it.name) } }
    val dangerChoices = remember(choices) { choices.filter { isFullAccessMode(it.value, it.name) } }
    val locked = option.idleOnly == true && running

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.raised,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (locked) 0.5f else 1f)
                .padding(horizontal = 12.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = KettuStrings.t("Permission mode"),
                style = KettuType.section,
                color = colors.ink3,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
            plainChoices.forEach { ch ->
                PermissionModeRow(
                    choice = ch,
                    selected = currentVal == ch.value,
                    dangerous = false,
                    enabled = !locked,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(ch.value)
                        onDismiss()
                    },
                )
            }
            if (dangerChoices.isNotEmpty()) {
                if (plainChoices.isNotEmpty()) {
                    HorizontalDivider(
                        color = colors.lineSubtle,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
                dangerChoices.forEach { ch ->
                    PermissionModeRow(
                        choice = ch,
                        selected = currentVal == ch.value,
                        dangerous = true,
                        enabled = !locked,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSelect(ch.value)
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionModeRow(
    choice: ConfigOption.Choice,
    selected: Boolean,
    dangerous: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    val fg = if (dangerous) colors.dangerStrong else colors.ink
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.hover else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KettuIconView(
            icon = permissionModeIcon(choice.value, choice.name),
            size = 18.dp,
            tint = if (dangerous) colors.dangerStrong else colors.iconInk,
            modifier = Modifier.padding(top = 2.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = choice.name,
                style = KettuType.body.copy(fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
                color = fg,
            )
            if (!choice.description.isNullOrBlank()) {
                Text(
                    text = choice.description!!,
                    style = KettuType.facts,
                    color = if (dangerous) colors.dangerStrong.copy(alpha = 0.85f) else colors.ink3,
                )
            }
        }
        if (selected) {
            KettuIconView(
                icon = KettuIcon.Check,
                size = 16.dp,
                tint = colors.control,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

// ============================================================================
// SessionInfoSheet：上下文 Token 分类进度条、输出速度、套餐限额与会话元信息
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionInfoSheet(
    sessionModel: SessionModel,
    host: HostModel,
    onNavigate: (AppRoute) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val sessionState by sessionModel.state.collectAsState()
    val hostState by host.state.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val view = sessionState.sessionView
    val summary = sessionState.summary
    val usage = sessionState.sessionUsage
    val agentId = view?.agentId ?: summary?.agentId
    val agent = remember(agentId, hostState.agents) {
        agentId?.let { id -> hostState.agents.firstOrNull { it.id == id } }
    }
    val promptCacheSnapshot = remember(view, summary, agent?.account) {
        resolvePromptCacheSnapshot(
            session = view,
            summary = summary,
            account = agent?.account,
        )
    }
    var cacheNowMs by remember(promptCacheSnapshot.expiry) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(promptCacheSnapshot.expiry) {
        val expiry = promptCacheSnapshot.expiry ?: return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            cacheNowMs = now
            val waitMs = nextPromptCacheTickDelayMs(expiry, now) ?: break
            delay(waitMs)
        }
    }
    val promptCacheInfo = remember(
        promptCacheSnapshot,
        sessionState.isRunning,
        cacheNowMs,
        KettuStrings.currentLocale,
    ) {
        buildPromptCacheInfoPresentation(
            snapshot = promptCacheSnapshot,
            running = sessionState.isRunning,
            nowMs = cacheNowMs,
        )
    }

    var breakdown by remember { mutableStateOf(sessionState.contextBreakdown) }
    var estimates by remember { mutableStateOf<ContextEstimates?>(null) }
    var autoCompact by remember { mutableStateOf<AutoCompactSettings?>(null) }
    var overview by remember { mutableStateOf<ModelRequestsOverview?>(null) }
    var openedContextList by remember { mutableStateOf<ContextList?>(null) }

    LaunchedEffect(view?.id, usage?.used, sessionState.isRunning) {
        if (view != null && host.isOnline) {
            if (!sessionState.isRunning) {
                runCatching { host.client.context(view.id) }.onSuccess { if (it != null) breakdown = it }
            }
            runCatching { host.client.contextEstimates(view.id) }.onSuccess { estimates = it }
            runCatching { host.client.autoCompact(view.agentId) }.onSuccess { autoCompact = it }
            runCatching { host.client.modelRequestsOverview(view.id) }.onSuccess { overview = it }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
    ) {
        val listDetail = openedContextList
        if (listDetail != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PickerSubLevelHeader(
                    title = listDetail.name,
                    trailing = listDetail.items.size.toString(),
                    onBack = { openedContextList = null },
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    listDetail.items.forEachIndexed { idx, item ->
                        if (idx > 0) HorizontalDivider(color = colors.lineSubtle, thickness = 0.5.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, style = KettuType.code, color = colors.ink, maxLines = 2)
                                if (!item.detail.isNullOrBlank()) {
                                    Text(item.detail!!, style = KettuType.facts, color = colors.ink3)
                                }
                            }
                            Text(item.tokens, style = KettuType.facts, color = colors.ink2)
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 标题头：Agent 标志 + Session info + 模型/请求数摘要
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (view != null) {
                        AgentMark(agentId = view.agentId, size = 24.dp)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(KettuStrings.t("Session info"), style = KettuType.navTitle, color = colors.ink)
                        val subtitle = buildList {
                            agent?.name?.let { add(it) }
                            view?.config?.firstOrNull { it.category == ConfigOption.Category.MODEL }?.valueName?.let { add(it) }
                            overview?.requests?.let { add(KettuStrings.tf("%lld requests", it)) }
                        }.joinToString(" · ")
                        if (subtitle.isNotBlank()) {
                            Text(subtitle, style = KettuType.facts, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                // 1. Context 分区
                if (usage != null && usage.size > 0) {
                    val fraction = usage.share.toFloat()
                    val sources = remember(breakdown) {
                        breakdown?.sources?.filter { it.tokens > 0 }.orEmpty()
                    }
                    val bufferTokens = breakdown?.buffer ?: 0

                    InfoSectionBlock(
                        title = KettuStrings.t("Context"),
                        detail = "${formatCompactTokenCount(usage.used)} / ${formatCompactTokenCount(usage.size)} · ${(fraction * 100f).roundToInt()}%",
                        leading = { ContextPie(fraction = fraction, size = 15.dp) },
                    ) {
                        // 堆叠色条
                        ContextStackedBar(
                            sources = sources,
                            bufferTokens = bufferTokens,
                            used = usage.used,
                            size = usage.size,
                        )

                        if (sources.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                sources.forEachIndexed { idx, cat ->
                                    val dotColor = colors.contextSources[idx % colors.contextSources.size]
                                    val subList = breakdown?.listFor(cat)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .then(if (subList != null) Modifier.clickable { openedContextList = subList } else Modifier)
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(RoundedCornerShape(2.5.dp))
                                                .background(dotColor),
                                        )
                                        Text(
                                            text = cat.name,
                                            style = KettuType.facts.copy(fontSize = 14.sp),
                                            color = colors.ink,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (subList != null) {
                                            KettuIconView(icon = KettuIcon.ChevronRight, size = 13.dp, tint = colors.faint)
                                        }
                                        Text(
                                            text = formatCompactTokenCount(cat.tokens),
                                            style = KettuType.facts,
                                            color = colors.ink,
                                        )
                                        Text(
                                            text = "${((cat.tokens.toDouble() / usage.size) * 100).roundToInt()}%",
                                            style = KettuType.facts,
                                            color = colors.ink3,
                                            modifier = Modifier.width(34.dp),
                                        )
                                    }
                                }
                                if (bufferTokens > 0) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(RoundedCornerShape(2.5.dp))
                                                .background(colors.lineStrong),
                                        )
                                        Text(
                                            text = KettuStrings.t("Autocompact buffer"),
                                            style = KettuType.facts,
                                            color = colors.ink2,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(formatCompactTokenCount(bufferTokens), style = KettuType.facts, color = colors.ink2)
                                    }
                                }
                            }
                        } else if (sessionState.isRunning) {
                            Text(
                                text = KettuStrings.t("What fills the context shows between turns."),
                                style = KettuType.facts,
                                color = colors.ink3,
                            )
                        }

                        // Skills / MCP 估算
                        val estSkills = estimates?.skills?.mapNotNull { it.tokens }?.sum() ?: 0
                        val estMcp = estimates?.mcpServers?.mapNotNull { it.tokens }?.sum() ?: 0
                        if (estSkills > 0) {
                            InfoKeyValRow(KettuStrings.t("Skills, estimated"), "~${formatCompactTokenCount(estSkills)}")
                        }
                        if (estMcp > 0) {
                            InfoKeyValRow(KettuStrings.t("MCP servers, estimated"), "~${formatCompactTokenCount(estMcp)}")
                        }

                        // Compact now 与自动压缩阈值
                        val canCompact = view?.commands?.any { it.name == "compact" } == true
                        val compactAt = autoCompact?.let { ac ->
                            val curModel = (view?.config?.firstOrNull { it.category == ConfigOption.Category.MODEL }?.value as? ConfigValue.Text)?.value
                            val threshold = ac.models?.firstOrNull { it.model == curModel }?.value ?: ac.all
                            threshold?.let {
                                when (ac.unit) {
                                    "percent" -> KettuStrings.tf("Auto-compacts at %lld%% full", it)
                                    else -> KettuStrings.tf("Auto-compacts at %@", formatCompactTokenCount(it))
                                }
                            }
                        }
                        if (canCompact || compactAt != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (canCompact) {
                                    KettuButton(
                                        text = KettuStrings.t("Compact now"),
                                        onClick = {
                                            sessionModel.sendCommand("/compact")
                                            onDismiss()
                                        },
                                        style = KettuButtonStyle.Subtle,
                                        icon = KettuIcon.Compact,
                                        enabled = !sessionState.isRunning && host.isOnline,
                                        compact = true,
                                    )
                                }
                                if (compactAt != null) {
                                    Text(compactAt, style = KettuType.facts, color = colors.ink3)
                                }
                            }
                        }
                    }
                }

                // 2. Prompt cache section (hit rate, TTL status, and token breakdown)
                if (promptCacheInfo != null) {
                    PromptCacheSection(info = promptCacheInfo)
                }

                // 3. Output speed section (latest rate and recent trend bars)
                val speed = sessionState.outputSpeed
                if (speed != null) {
                    InfoSectionBlock(
                        title = KettuStrings.t("Output speed"),
                        detail = KettuStrings.t("Last 12 requests"),
                        leading = { KettuIconView(icon = KettuIcon.Speed, size = 15.dp, tint = colors.ink2) },
                    ) {
                        OutputSpeedSection(speed = speed)
                    }
                }

                // 4. Plan limits section (grouped by model pool when applicable, flat for single base-pool plans)
                val nowMs = System.currentTimeMillis().toDouble()
                val limits = agent?.limits.orEmpty()
                val windows = remember(limits, nowMs) { limits.cardWindows(nowMs) }
                val limitsPresentation = remember(limits, nowMs) {
                    buildSessionPlanLimitsPresentation(limits, nowMs)
                }
                if (windows.isNotEmpty()) {
                    InfoSectionBlock(
                        title = KettuStrings.t("Plan limits"),
                        detail = agent?.account?.label ?: agent?.name.orEmpty(),
                        leading = {
                            ConcentricLimitRings(
                                ratios = windows.map { it.percent / 100f },
                                size = 16.dp,
                                strokeWidth = 2.dp,
                            )
                        },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onDismiss()
                                    onNavigate(AppRoute.Usage(host.id))
                                },
                        ) {
                            when (limitsPresentation) {
                                is SessionPlanLimitsPresentation.Flat -> {
                                    limitsPresentation.rows.forEachIndexed { idx, row ->
                                        if (idx > 0) {
                                            HorizontalDivider(color = colors.lineSubtle, thickness = 0.5.dp)
                                        }
                                        SessionPlanLimitWindowRow(row = row, nowMs = nowMs)
                                    }
                                }
                                is SessionPlanLimitsPresentation.Grouped -> {
                                    limitsPresentation.sections.forEachIndexed { groupIdx, section ->
                                        if (groupIdx > 0) {
                                            HorizontalDivider(
                                                color = colors.line,
                                                thickness = 0.5.dp,
                                                modifier = Modifier.padding(vertical = 4.dp),
                                            )
                                        }
                                        if (!section.title.isNullOrBlank()) {
                                            Text(
                                                text = section.title,
                                                style = KettuType.tag.copy(fontWeight = FontWeight.SemiBold),
                                                color = colors.ink2,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(
                                                    top = if (groupIdx == 0) 2.dp else 4.dp,
                                                    bottom = 2.dp,
                                                ),
                                            )
                                        }
                                        section.rows.forEachIndexed { rowIdx, row ->
                                            if (rowIdx > 0) {
                                                HorizontalDivider(color = colors.lineSubtle, thickness = 0.5.dp)
                                            }
                                            SessionPlanLimitWindowRow(row = row, nowMs = nowMs)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. This session 会话 Token 汇总与元信息
                if (usage?.tokens != null) {
                    val t = usage.tokens!!
                    val totalIn = t.input.toLong() + (t.cacheRead ?: 0).toLong() + (t.cacheWrite ?: 0).toLong()
                    val cacheRead = t.cacheRead?.toLong()
                    val costLabel = when {
                        usage.cost != null && agent?.account?.planTier == null ->
                            String.format(Locale.US, "$%.3f", usage.cost!!.amount)
                        overview?.costUsd != null ->
                            String.format(Locale.US, "$%.3f", overview!!.costUsd!!)
                        else -> ""
                    }
                    InfoSectionBlock(
                        title = KettuStrings.t("This session"),
                        detail = costLabel,
                        leading = { KettuIconView(icon = KettuIcon.Info, size = 15.dp, tint = colors.ink2) },
                    ) {
                        val parts = buildList {
                            add(KettuStrings.tf("%@ in", formatCompactTokenCount(totalIn)))
                            if (cacheRead != null && cacheRead > 0L) {
                                add(KettuStrings.tf("%@ cached", formatCompactTokenCount(cacheRead)))
                            }
                            add(KettuStrings.tf("%@ out", formatCompactTokenCount(t.output.toLong())))
                            if (cacheRead != null && totalIn > 0L) {
                                val hitPct = ((cacheRead.toDouble() * 100.0) / totalIn.toDouble()).roundToInt().coerceIn(0, 100)
                                add(if (KettuStrings.isChinese()) "缓存率 $hitPct%" else "Cache hit $hitPct%")
                            }
                        }
                        Text(parts.joinToString(" · "), style = KettuType.facts, color = colors.ink2)
                        if (view != null) {
                            InfoKeyValRow(KettuStrings.t("Session ID"), view.id.take(12))
                            val projectPath = formatSessionInfoProjectPath(view.projectPath)
                            if (projectPath.isNotEmpty()) {
                                InfoKeyValRow(
                                    label = KettuStrings.t("Project"),
                                    value = projectPath,
                                    stacked = true,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoSectionBlock(
    title: String,
    detail: String,
    leading: @Composable () -> Unit,
    detailColor: Color = Color.Unspecified,
    content: @Composable () -> Unit,
) {
    val colors = Palette.colors
    val resolvedDetailColor = if (detailColor == Color.Unspecified) colors.ink3 else detailColor
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = colors.lineSubtle, thickness = 0.5.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            leading()
            Text(title, style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink, modifier = Modifier.weight(1f))
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    style = KettuType.facts,
                    color = resolvedDetailColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        content()
    }
}

@Composable
private fun PromptCacheSection(info: PromptCacheInfoPresentation) {
    val colors = Palette.colors
    val isWarning = info.detailTone == PromptCacheTone.WARNING
    val headerIcon = when (info.iconKind) {
        PromptCacheIconKind.TIMER -> KettuIcon.Timer
        PromptCacheIconKind.DATABASE -> KettuIcon.Database
    }
    InfoSectionBlock(
        title = KettuStrings.t("Prompt cache"),
        detail = info.detail,
        detailColor = if (isWarning) colors.warning else colors.ink3,
        leading = {
            KettuIconView(
                icon = headerIcon,
                size = 15.dp,
                tint = if (isWarning) colors.warning else colors.ink2,
            )
        },
    ) {
        PromptCacheProgressBar(
            share = info.progressShare,
            tone = info.progressTone,
        )
        val statusSummary = info.statusSummary
        if (!statusSummary.isNullOrBlank()) {
            Text(
                text = statusSummary,
                style = KettuType.facts,
                color = if (isWarning) colors.warning else colors.ink2,
            )
        }
        val dropNotice = info.dropNotice
        if (dropNotice != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.warningTint)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuIconView(
                    icon = KettuIcon.Alert,
                    size = 14.dp,
                    tint = colors.warning,
                    modifier = Modifier.padding(top = 2.dp),
                )
                SelectionContainer(modifier = Modifier.weight(1f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = dropNotice.title,
                            style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                            color = colors.warning,
                        )
                        Text(
                            text = dropNotice.detail,
                            style = KettuType.tag,
                            color = colors.ink2,
                        )
                    }
                }
            }
        }
        if (info.rows.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                info.rows.forEach { row ->
                    InfoKeyValRow(label = row.label, value = row.value)
                }
            }
        }
        val footnote = info.footnote
        if (!footnote.isNullOrBlank()) {
            Text(
                text = footnote,
                style = KettuType.tag,
                color = colors.ink3,
            )
        }
    }
}

@Composable
private fun PromptCacheProgressBar(
    share: Float,
    tone: PromptCacheTone,
) {
    val colors = Palette.colors
    val clamped = share.coerceIn(0f, 1f)
    val fillColor = if (tone == PromptCacheTone.WARNING) colors.limitWarn else colors.control
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(colors.selected),
    ) {
        if (clamped <= 0f) return@Canvas
        drawRect(
            color = fillColor,
            topLeft = Offset.Zero,
            size = androidx.compose.ui.geometry.Size(size.width * clamped, size.height),
        )
    }
}

@Composable
private fun ContextStackedBar(
    sources: List<ContextBreakdown.Category>,
    bufferTokens: Int,
    used: Int,
    size: Int,
) {
    val colors = Palette.colors
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(9.dp)
            .clip(CircleShape)
            .background(colors.selected),
    ) {
        if (size <= 0) return@Canvas
        val w = this.size.width
        val h = this.size.height
        var x = 0f
        if (sources.isNotEmpty()) {
            sources.forEachIndexed { idx, cat ->
                val segW = max(2f, w * (cat.tokens.toFloat() / size.toFloat()))
                drawRect(
                    color = colors.contextSources[idx % colors.contextSources.size],
                    topLeft = Offset(x, 0f),
                    size = androidx.compose.ui.geometry.Size(segW.coerceAtMost(w - x), h),
                )
                x += segW + 1.5f
            }
            if (bufferTokens > 0 && x < w) {
                val segW = max(2f, w * (bufferTokens.toFloat() / size.toFloat()))
                drawRect(
                    color = colors.lineStrong,
                    topLeft = Offset(x, 0f),
                    size = androidx.compose.ui.geometry.Size(segW.coerceAtMost(w - x), h),
                )
            }
        } else {
            val frac = (used.toFloat() / size.toFloat()).coerceIn(0f, 1f)
            val fill = when {
                frac >= 0.95f -> colors.usageRed
                frac >= 0.80f -> colors.usageOrange
                frac >= 0.50f -> colors.usageBlue
                else -> colors.usageGreen
            }
            drawRect(
                color = fill,
                topLeft = Offset.Zero,
                size = androidx.compose.ui.geometry.Size(w * frac, h),
            )
        }
    }
}

@Composable
private fun OutputSpeedSection(speed: OutputSpeed) {
    val colors = Palette.colors
    val lastRate = if (speed.last.ms > 0.0) speed.last.tokens * 1000.0 / speed.last.ms else 0.0
    val topRate = max(1.0, speed.recent.maxOfOrNull { it.rate } ?: 1.0)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "${if (speed.last.approx) "~" else ""}${lastRate.roundToInt()}",
                        style = KettuType.hello,
                        color = colors.ink,
                    )
                    Text(
                        text = "tok/s",
                        style = KettuType.facts,
                        color = colors.ink3,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                Text(
                    text = KettuStrings.tf(
                        "%@ tokens in %@ s",
                        formatCompactTokenCount(speed.last.tokens),
                        String.format(Locale.US, "%.1f", speed.last.ms / 1000.0),
                    ),
                    style = KettuType.tag,
                    color = colors.ink3,
                )
            }

            // 最近 12 次速率趋势柱状图
            Row(
                modifier = Modifier.height(28.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                speed.recent.takeLast(12).forEachIndexed { idx, reading ->
                    val isNewest = idx == speed.recent.takeLast(12).lastIndex
                    val barH: Dp = max(3f, (26.0 * reading.rate / topRate).toFloat()).dp
                    Box(
                        modifier = Modifier
                            .width(7.dp)
                            .height(barH)
                            .clip(RoundedCornerShape(1.5.dp))
                            .background(if (isNewest) colors.ink else colors.lineStrong),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (speed.last.firstTokenMs != null) {
                SpeedStatCell(
                    value = String.format(Locale.US, "%.1f s", speed.last.firstTokenMs!! / 1000.0),
                    label = KettuStrings.t("First token"),
                )
            }
            SpeedStatCell(
                value = "${if (speed.turn.approx > 0) "~" else ""}${speed.turn.rate.roundToInt()} tok/s",
                label = KettuStrings.t("This turn"),
            )
            SpeedStatCell(
                value = "${if (speed.session.approx > 0) "~" else ""}${speed.session.rate.roundToInt()} tok/s",
                label = KettuStrings.t("This session"),
            )
        }
    }
}

@Composable
private fun SpeedStatCell(value: String, label: String) {
    val colors = Palette.colors
    Column {
        Text(value, style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold), color = colors.ink)
        Text(label, style = KettuType.tag, color = colors.ink3)
    }
}

private val INFO_KEY_VAL_INLINE_GAP = 12.dp
private val INFO_KEY_VAL_STACKED_GAP = 2.dp
private val WINDOWS_DRIVE_ROOT_REGEX = Regex("""^[A-Za-z]:[/\\]+$""")
private const val ZERO_WIDTH_SPACE = '\u200B'

/**
 * Layout mode for a session info metadata row.
 */
internal enum class InfoKeyValLayoutMode {
    /** Label on the leading edge and value on the trailing edge in a single row. */
    Inline,

    /** Label stacked above a full-width value so long values wrap without squeezing the label. */
    Stacked,
}

/**
 * Resolved non-overlapping placement geometry for a session info metadata row.
 */
internal data class InfoKeyValLayoutPlan(
    val mode: InfoKeyValLayoutMode,
    val totalWidthPx: Int,
    val totalHeightPx: Int,
    val labelX: Int,
    val labelY: Int,
    val valueX: Int,
    val valueY: Int,
)

/**
 * Normalizes a session project path for display in the Session info sheet.
 * Preserves full POSIX, Windows drive, and UNC paths while trimming surrounding whitespace
 * and redundant trailing separators outside root paths.
 */
internal fun formatSessionInfoProjectPath(rawPath: String): String {
    val trimmed = rawPath.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.all { it == '/' }) return "/"
    if (trimmed.all { it == '\\' }) return if (trimmed.length >= 2) "\\\\" else "\\"
    if (trimmed.all { it == '/' || it == '\\' }) return trimmed.first().toString()
    if (WINDOWS_DRIVE_ROOT_REGEX.matches(trimmed)) {
        return trimmed.substring(0, 3)
    }
    return trimmed.trimEnd('/', '\\')
}

/**
 * Inserts zero-width line-break opportunities after Windows backslash separators so Android text
 * layout wraps deep Windows paths cleanly at directory boundaries rather than breaking right after
 * the drive colon or splitting directory segments mid-word.
 */
internal fun formatWrappablePathForDisplay(path: String): String {
    if ('\\' !in path) return path
    val out = StringBuilder(path.length + 16)
    for (i in path.indices) {
        val ch = path[i]
        out.append(ch)
        if (ch == '\\' && i + 1 < path.length) {
            val next = path[i + 1]
            if (next != '\\' && next != '/' && next != ZERO_WIDTH_SPACE && !next.isWhitespace()) {
                out.append(ZERO_WIDTH_SPACE)
            }
        }
    }
    return out.toString()
}

/**
 * Decides whether a key-value metadata row can fit inline with [inlineGapPx] or must stack
 * vertically so the value never crushes the label into vertical wrapping.
 */
internal fun resolveInfoKeyValMode(
    maxWidthPx: Int,
    labelIntrinsicWidthPx: Int,
    valueIntrinsicWidthPx: Int,
    inlineGapPx: Int,
    forceStacked: Boolean,
): InfoKeyValLayoutMode {
    if (forceStacked) return InfoKeyValLayoutMode.Stacked
    val safeMax = maxWidthPx.coerceAtLeast(0)
    val safeLabel = labelIntrinsicWidthPx.coerceAtLeast(0)
    val safeValue = valueIntrinsicWidthPx.coerceAtLeast(0)
    val safeGap = inlineGapPx.coerceAtLeast(0)
    return if (safeLabel + safeGap + safeValue <= safeMax) {
        InfoKeyValLayoutMode.Inline
    } else {
        InfoKeyValLayoutMode.Stacked
    }
}

/**
 * Computes non-overlapping coordinates and bounds for the measured label and value placeables.
 * Falls back to [InfoKeyValLayoutMode.Stacked] if the measured widths exceed [containerWidthPx].
 */
internal fun resolveInfoKeyValPlacement(
    containerWidthPx: Int,
    labelWidthPx: Int,
    labelHeightPx: Int,
    valueWidthPx: Int,
    valueHeightPx: Int,
    inlineGapPx: Int,
    stackedGapPx: Int,
    preferredMode: InfoKeyValLayoutMode,
): InfoKeyValLayoutPlan {
    val safeContainer = containerWidthPx.coerceAtLeast(0)
    val safeLabelW = labelWidthPx.coerceAtLeast(0)
    val safeLabelH = labelHeightPx.coerceAtLeast(0)
    val safeValueW = valueWidthPx.coerceAtLeast(0)
    val safeValueH = valueHeightPx.coerceAtLeast(0)
    val safeInlineGap = inlineGapPx.coerceAtLeast(0)
    val safeStackedGap = stackedGapPx.coerceAtLeast(0)

    val canPlaceInline = preferredMode == InfoKeyValLayoutMode.Inline &&
        safeLabelW + safeInlineGap + safeValueW <= safeContainer

    return if (canPlaceInline) {
        val totalHeight = max(safeLabelH, safeValueH)
        InfoKeyValLayoutPlan(
            mode = InfoKeyValLayoutMode.Inline,
            totalWidthPx = safeContainer,
            totalHeightPx = totalHeight,
            labelX = 0,
            labelY = (totalHeight - safeLabelH) / 2,
            valueX = (safeContainer - safeValueW).coerceAtLeast(safeLabelW + safeInlineGap),
            valueY = (totalHeight - safeValueH) / 2,
        )
    } else {
        val totalWidth = max(safeContainer, max(safeLabelW, safeValueW))
        val totalHeight = safeLabelH + safeStackedGap + safeValueH
        InfoKeyValLayoutPlan(
            mode = InfoKeyValLayoutMode.Stacked,
            totalWidthPx = totalWidth,
            totalHeightPx = totalHeight,
            labelX = 0,
            labelY = 0,
            valueX = 0,
            valueY = safeLabelH + safeStackedGap,
        )
    }
}

/**
 * Measure policy for [InfoKeyValRow] that keeps short key-value pairs inline with a guaranteed gap
 * and stacks label over full-width value when [forceStacked] is true or inline placement would
 * squeeze the label.
 */
internal fun infoKeyValMeasurePolicy(forceStacked: Boolean): MeasurePolicy =
    MeasurePolicy { measurables, constraints ->
        require(measurables.size == 2) {
            "InfoKeyValRow requires exactly 2 children (label and value)"
        }
        val labelMeasurable = measurables[0]
        val valueMeasurable = measurables[1]
        val inlineGapPx = INFO_KEY_VAL_INLINE_GAP.roundToPx()
        val stackedGapPx = INFO_KEY_VAL_STACKED_GAP.roundToPx()

        val boundedWidth = constraints.hasBoundedWidth
        val maxChildWidth = if (boundedWidth) constraints.maxWidth else Constraints.Infinity
        val childConstraints = Constraints(
            minWidth = 0,
            maxWidth = maxChildWidth,
            minHeight = 0,
            maxHeight = constraints.maxHeight,
        )

        val preferredMode = when {
            forceStacked -> InfoKeyValLayoutMode.Stacked
            !boundedWidth -> InfoKeyValLayoutMode.Inline
            else -> resolveInfoKeyValMode(
                maxWidthPx = constraints.maxWidth,
                labelIntrinsicWidthPx = labelMeasurable.maxIntrinsicWidth(Constraints.Infinity),
                valueIntrinsicWidthPx = valueMeasurable.maxIntrinsicWidth(Constraints.Infinity),
                inlineGapPx = inlineGapPx,
                forceStacked = false,
            )
        }

        val labelPlaceable = labelMeasurable.measure(childConstraints)
        val valuePlaceable = valueMeasurable.measure(childConstraints)

        val containerWidthPx = if (boundedWidth) {
            constraints.maxWidth
        } else {
            val naturalWidth = if (preferredMode == InfoKeyValLayoutMode.Stacked) {
                max(labelPlaceable.width, valuePlaceable.width)
            } else {
                labelPlaceable.width + inlineGapPx + valuePlaceable.width
            }
            naturalWidth.coerceAtLeast(constraints.minWidth)
        }

        val plan = resolveInfoKeyValPlacement(
            containerWidthPx = containerWidthPx,
            labelWidthPx = labelPlaceable.width,
            labelHeightPx = labelPlaceable.height,
            valueWidthPx = valuePlaceable.width,
            valueHeightPx = valuePlaceable.height,
            inlineGapPx = inlineGapPx,
            stackedGapPx = stackedGapPx,
            preferredMode = preferredMode,
        )

        val layoutWidth = plan.totalWidthPx.coerceIn(constraints.minWidth, constraints.maxWidth)
        val layoutHeight = plan.totalHeightPx.coerceIn(constraints.minHeight, constraints.maxHeight)

        layout(layoutWidth, layoutHeight) {
            labelPlaceable.placeRelative(plan.labelX, plan.labelY)
            valuePlaceable.placeRelative(plan.valueX, plan.valueY)
        }
    }

@Composable
private fun InfoKeyValRow(
    label: String,
    value: String,
    stacked: Boolean = false,
) {
    val colors = Palette.colors
    val displayValue = remember(value) { formatWrappablePathForDisplay(value) }
    val measurePolicy = remember(stacked) { infoKeyValMeasurePolicy(forceStacked = stacked) }

    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Text(
                text = label,
                style = KettuType.facts,
                color = colors.ink3,
            )
            Text(
                text = displayValue,
                style = KettuType.code.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = colors.ink,
            )
        },
        measurePolicy = measurePolicy,
    )
}

// ============================================================================
// 共享工具函数（1:1 复刻 ModelVendor / ModelMenu.split / ModeIcon）
// ============================================================================

private val VENDOR_MARK_RULES: List<Pair<Regex, List<String>>> = listOf(
    Regex("""(?i)claude|\bfable\b|\bopus\b|\bsonnet\b|\bhaiku\b""") to listOf("claude-code"),
    Regex("""(?i)deepseek""") to listOf("deepseek"),
    Regex("""(?i)gemini|gemma""") to listOf("antigravity", "gemini"),
    Regex("""(?i)kimi|moonshot""") to listOf("kimi"),
    Regex("""(?i)\bglm|zhipu""") to listOf("glm"),
    Regex("""(?i)grok""") to listOf("grok"),
    Regex("""(?i)minimax""") to listOf("minimax"),
    Regex("""(?i)qwen""") to listOf("qwen"),
    Regex("""(?i)mistral|devstral|codestral|magistral""") to listOf("mistral-vibe"),
    Regex("""(?i)\bmuse\b""") to listOf("muse"),
    Regex("""(?i)gpt|openai|codex|\bo[1-9]\b|\bastra\b|\bsol\b|\bterra\b|\bluna\b""") to listOf("codex"),
)

internal fun resolveModelVendorMark(choice: ConfigOption.Choice, agentId: String): String {
    val own = agentId.substringBefore("~")
    val baseName = choice.name.split(Regex("""\s+[·(]""")).firstOrNull() ?: choice.name
    for (text in listOf(baseName, choice.value)) {
        val agents = VENDOR_MARK_RULES.firstOrNull { it.first.containsMatchIn(text) }?.second
        if (agents != null) {
            return if (own in agents) agentId else agents.first()
        }
    }
    return agentId
}

private fun inferVendorGroupName(choice: ConfigOption.Choice): String {
    val text = "${choice.name} ${choice.value}".lowercase(Locale.ROOT)
    return when {
        "claude" in text || "opus" in text || "sonnet" in text || "haiku" in text -> "Anthropic"
        "gpt" in text || "openai" in text || "codex" in text || Regex("""\bo[1-9]\b""").containsMatchIn(text) -> "OpenAI"
        "gemini" in text || "gemma" in text -> "Google"
        "deepseek" in text -> "DeepSeek"
        "qwen" in text -> "Qwen"
        "kimi" in text || "moonshot" in text -> "Moonshot"
        "glm" in text -> "Zhipu"
        "grok" in text -> "xAI"
        "mistral" in text -> "Mistral"
        else -> "Other"
    }
}

/** 拆分模型名称与限定词（如 "Opus 4.5 (1M context)" → "Opus 4.5" + "1M context"）。 */
internal fun splitModelChoice(choice: ConfigOption.Choice): Pair<String, String?> {
    val name = choice.name
    val match = Regex("""\s+(?:·|\()""").find(name) ?: return name to choice.description
    val head = name.substring(0, match.range.first)
    var rest = name.substring(match.range.first).trim()
    if (rest.startsWith("·")) rest = rest.removePrefix("·").trim()
    if (rest.startsWith("(") && rest.endsWith(")")) rest = rest.substring(1, rest.length - 1).trim()
    val qualifier = rest.replaceFirstChar { it.uppercase() }
    val combined = listOfNotNull(
        qualifier.takeIf { it.isNotEmpty() },
        choice.description?.takeIf { it.isNotEmpty() },
    ).joinToString(" · ")
    return head to combined.ifEmpty { null }
}

internal fun isFullAccessMode(value: String, name: String): Boolean {
    val text = "$value $name".lowercase(Locale.ROOT)
    return listOf("bypass", "full", "yolo", "danger").any { it in text }
}

/** Picks a permission mode at once, or Full access once verified when the user asked for that. */
internal fun CoroutineScope.pickMode(
    lock: AppLockController?,
    choice: ConfigOption.Choice,
    current: String?,
    pick: () -> Unit,
) {
    if (lock == null || choice.value == current || !isFullAccessMode(choice.value, choice.name)) {
        pick()
        return
    }
    launch { if (lock.mayChooseFullAccess()) pick() }
}

internal fun permissionModeIcon(value: String, name: String): KettuIcon {
    val text = "$value $name".lowercase(Locale.ROOT)
    return when {
        isFullAccessMode(value, name) -> KettuIcon.Alert
        "plan" in text || "read" in text -> KettuIcon.Eye
        "accept" in text || "edit" in text -> KettuIcon.Edit
        "auto" in text -> KettuIcon.ShieldCheck
        else -> KettuIcon.Shield
    }
}

internal fun formatCompactTokenCount(count: Int): String = formatCompactTokenCount(count.toLong())

internal fun formatCompactTokenCount(count: Long): String = when {
    count >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", count / 1_000_000_000.0)
    count >= 1_000_000L -> String.format(Locale.US, "%.2fM", count / 1_000_000.0)
    count >= 1_000L -> String.format(Locale.US, "%.1fk", count / 1_000.0)
    else -> count.toString()
}

internal fun formatCountdownMs(remainMs: Double): String {
    val sec = (remainMs / 1000.0).toLong().coerceAtLeast(0L)
    val hours = sec / 3600L
    val mins = (sec % 3600L) / 60L
    return when {
        hours >= 24L -> "${hours / 24L}d ${hours % 24L}h"
        hours > 0L -> "${hours}h ${mins}m"
        else -> "${mins.coerceAtLeast(1L)}m"
    }
}

internal data class SessionPlanLimitRow(
    val window: CardWindow,
    val label: String,
)

internal data class SessionPlanLimitSection(
    val title: String?,
    val rows: List<SessionPlanLimitRow>,
)

internal sealed interface SessionPlanLimitsPresentation {
    data class Flat(val rows: List<SessionPlanLimitRow>) : SessionPlanLimitsPresentation
    data class Grouped(val sections: List<SessionPlanLimitSection>) : SessionPlanLimitsPresentation
}

/**
 * Formats a concise localized period label for a window inside a titled model group section in
 * [SessionInfoSheet] (e.g. "7-day" or "5-hour").
 */
internal fun sessionPlanWindowPeriodLabel(limit: PlanLimit): String = when {
    limit.window == "five_hour" || limit.window == "rolling" || limit.window.startsWith("five_hour_") ->
        KettuStrings.t("5-hour")
    limit.window == "seven_day" || limit.window == "weekly" || limit.window.startsWith("seven_day_") ->
        KettuStrings.t("7-day")
    limit.window == "daily" || limit.window == "1_day" ->
        KettuStrings.t("Daily")
    limit.window == "monthly" ->
        KettuStrings.t("Monthly")
    limit.window == "annual" ->
        KettuStrings.t("Annual")
    else -> limit.label.substringBefore(" · ").ifBlank { limit.window }
}

/**
 * Builds the presentation model for the Plan limits section in [SessionInfoSheet].
 *
 * Accounts composed of multi-window model groups without a plan-wide base pool (such as Google
 * Antigravity) render grouped sections in upstream model-group order with longer periods first
 * inside each group; single base-pool accounts (such as Claude Code, Codex, and OpenCode) keep
 * their flat window list.
 */
internal fun buildSessionPlanLimitsPresentation(
    limits: List<PlanLimit>,
    nowMs: Double,
): SessionPlanLimitsPresentation {
    val groups = limits.cardGroups(nowMs)
    if (groups.isEmpty()) return SessionPlanLimitsPresentation.Flat(emptyList())
    if (!groups.usesModelGroupPresentation()) {
        val windows = limits.cardWindows(nowMs)
        return SessionPlanLimitsPresentation.Flat(
            rows = windows.map { window ->
                SessionPlanLimitRow(
                    window = window,
                    label = window.limit.label.ifBlank { sessionPlanWindowPeriodLabel(window.limit) },
                )
            },
        )
    }

    val hasBasePool = groups.hasTimedBasePool()
    val sections = groups.map { group ->
        val title = when {
            group.scope != null -> group.scope
            hasBasePool -> KettuStrings.t("All models")
            else -> null
        }
        val rows = group.windows.map { window ->
            val label = if (title != null) {
                sessionPlanWindowPeriodLabel(window.limit)
            } else {
                window.limit.label.ifBlank { sessionPlanWindowPeriodLabel(window.limit) }
            }
            SessionPlanLimitRow(window = window, label = label)
        }
        SessionPlanLimitSection(title = title, rows = rows)
    }
    return SessionPlanLimitsPresentation.Grouped(sections)
}

@Composable
private fun SessionPlanLimitWindowRow(
    row: SessionPlanLimitRow,
    nowMs: Double,
) {
    val colors = Palette.colors
    val w = row.window
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ConcentricLimitRings(
            ratios = listOf(w.percent / 100f),
            size = 20.dp,
            strokeWidth = 2.5.dp,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(row.label, style = KettuType.facts.copy(fontSize = 14.sp), color = colors.ink)
            val reset = w.limit.resetsAt
            if (reset != null && !w.limit.isStale(nowMs)) {
                Text(
                    text = KettuStrings.tf("Resets in %@", formatCountdownMs(reset - nowMs)),
                    style = KettuType.tag,
                    color = colors.ink3,
                )
            }
        }
        Text(
            text = "${w.percent}%",
            style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
            color = when (w.level) {
                PlanLimitLevel.BAD -> colors.planBadText
                PlanLimitLevel.WARN -> colors.planWarnText
                PlanLimitLevel.OK -> colors.ink
            },
        )
    }
}
