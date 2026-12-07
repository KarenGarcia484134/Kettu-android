package sh.kettu.android.ui.bots

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.resolveBotModeOption
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.BotAvatar
import sh.kettu.kit.model.BotAvatarPalette
import sh.kettu.kit.model.BotAvatarPreset
import sh.kettu.kit.model.BotChat
import sh.kettu.kit.model.BotChatChannel
import sh.kettu.kit.model.BotChatKind
import sh.kettu.kit.model.BotDelivery
import sh.kettu.kit.model.BotDeliveryAction
import sh.kettu.kit.model.BotDeliveryChoice
import sh.kettu.kit.model.BotDeliveryStep
import sh.kettu.kit.model.BotDeliveryStepKind
import sh.kettu.kit.model.BotDeliveryStepState
import sh.kettu.kit.model.BotExampleSpec
import sh.kettu.kit.model.BotGrant
import sh.kettu.kit.model.BotGrantLevel
import sh.kettu.kit.model.BotSshGrantLevel
import sh.kettu.kit.model.BotStatus
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.ConfigOption
import sh.kettu.kit.model.ConfigValue

class BotV2UiTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun allTwelveOrigamiPresetsHaveDistinctFiguresAndBilingualLabels() {
        val prevLocale = KettuStrings.currentLocale
        try {
            assertEquals(12, BotAvatarPreset.ALL_PRESETS.size)
            val seenFigures = mutableSetOf<BotOrigamiFigure>()
            for (preset in BotAvatarPreset.ALL_PRESETS) {
                val figure = BotOrigamiFigure.forPreset(preset)
                assertTrue(figure.nodes.isNotEmpty(), "Preset ${preset.rawValue} should have nodes")
                assertTrue(figure.fit > 0f, "Preset ${preset.rawValue} should have fit > 0")
                assertTrue(seenFigures.add(figure), "Preset ${preset.rawValue} should be unique")

                KettuStrings.currentLocale = "en"
                val enLabel = preset.displayLabel()
                assertTrue(enLabel.isNotBlank())

                KettuStrings.currentLocale = "zh-CN"
                val zhLabel = preset.displayLabel()
                assertTrue(zhLabel.isNotBlank())
                assertNotEquals(enLabel, zhLabel, "Preset ${preset.rawValue} should have distinct zh-Hans label")
            }
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun allEightPalettesProvideDistinctColorsAndMix() {
        assertEquals(8, BotAvatarPalette.entries.size)
        val swatches = mutableSetOf<Color>()
        for (palette in BotAvatarPalette.entries) {
            val colors = BotOrigamiPaletteColors.forPalette(palette)
            assertNotEquals(colors.color(BotOrigamiFigure.Tone.L), colors.color(BotOrigamiFigure.Tone.D))
            assertNotEquals(colors.color(BotOrigamiFigure.Tone.M), colors.color(BotOrigamiFigure.Tone.INK))
            assertNotEquals(palette.tileBackground(isDark = false), palette.tileBackground(isDark = true))
            assertNotEquals(palette.ink(isDark = false), palette.ink(isDark = true))
            assertTrue(swatches.add(palette.swatchColor()), "Swatch should be distinct for $palette")
        }

        assertEquals(Color.White, BotOrigamiPaletteColors.mix(Color.Black, 0f, Color.White))
        assertEquals(Color.Black, BotOrigamiPaletteColors.mix(Color.Black, 1f, Color.White))
        val mid = BotOrigamiPaletteColors.mix(Color.Black, 0.5f, Color.White)
        assertEquals(0.5f, mid.red, 0.01f)
    }

    @Test
    fun svgPathTokenizerHandlesAbsoluteAndNegativeRelativeCommands() {
        val tokens = tokenizeOrigamiSvgPath("M45.5 23 q6 -3 5 -9 L50,30 V12.5 Q10 20 30 40")
        assertEquals(
            listOf("M", "45.5", "23", "q", "6", "-3", "5", "-9", "L", "50", "30", "V", "12.5", "Q", "10", "20", "30", "40"),
            tokens,
        )
    }

    @Test
    fun resolveEyeStyleMapsAllBotStates() {
        assertEquals(BotOrigamiEyeStyle.SLEEPING, resolveEyeStyle(BotStatus.PAUSED, unread = false))
        assertEquals(BotOrigamiEyeStyle.SLEEPING, resolveEyeStyle(BotStatus.PAUSED, unread = true))
        assertEquals(BotOrigamiEyeStyle.FOCUSED, resolveEyeStyle(BotStatus.RUNNING, unread = false))
        assertEquals(BotOrigamiEyeStyle.ALERT, resolveEyeStyle(BotStatus.NEEDS_YOU, unread = false))
        assertEquals(BotOrigamiEyeStyle.HAPPY, resolveEyeStyle(BotStatus.IDLE, unread = true))
        assertEquals(BotOrigamiEyeStyle.NORMAL, resolveEyeStyle(BotStatus.IDLE, unread = false))
        assertEquals(BotOrigamiEyeStyle.NORMAL, resolveEyeStyle(null, unread = false))
    }

    @Test
    fun resolveBotModeOptionRespectsOutsideGroupCeilingAndPersonalFreedom() {
        val modeOption = ConfigOption(
            id = "mode",
            name = "Mode",
            category = ConfigOption.Category.MODE,
            type = "select",
            value = ConfigValue.Text("default"),
            choices = listOf(
                ConfigOption.Choice(value = "plan", name = "Plan"),
                ConfigOption.Choice(value = "default", name = "Default"),
                ConfigOption.Choice(value = "acceptEdits", name = "Accept edits"),
                ConfigOption.Choice(value = "bypassPermissions", name = "Bypass permissions"),
            ),
        )
        val agentOpts = listOf(AgentOptions(agentId = "claude-code", config = listOf(modeOption)))
        val bot = BotView(
            id = "bot-1",
            name = "Fox",
            handle = "fox",
            agentId = "claude-code",
            chatLevel = BotGrantLevel.COMMANDS,
        )

        // Personal chat allows switching all the way up to bypassPermissions.
        val personalChat = BotChat(id = "main", kind = BotChatKind.USER)
        val personalResolved = resolveBotModeOption(
            bot = bot,
            chat = personalChat,
            sessionOptions = emptyList(),
            agentOptions = agentOpts,
            preSessionPicks = mapOf("mode" to ConfigValue.Text("bypassPermissions")),
        )
        assertEquals(ConfigValue.Text("bypassPermissions"), personalResolved?.value)

        // Outside group chat defaults to READ ceiling and rejects bypassPermissions.
        val groupChat = BotChat(
            id = "grp-1",
            kind = BotChatKind.CHANNEL,
            channel = BotChatChannel(channelKey = "feishu", chatId = "oc_1", direct = false),
            level = BotGrantLevel.READ,
        )
        val groupResolved = resolveBotModeOption(
            bot = bot,
            chat = groupChat,
            sessionOptions = emptyList(),
            agentOptions = agentOpts,
            preSessionPicks = mapOf("mode" to ConfigValue.Text("bypassPermissions")),
        )
        assertNotNull(groupResolved)
        assertNotEquals(ConfigValue.Text("bypassPermissions"), groupResolved?.value)
    }

    @Test
    fun botV2LabelsFormatSizesDurationsGrantsDeliveriesAndExamples() {
        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "en"
            assertEquals("512 B", BotV2Labels.formatBytes(512))
            assertTrue(BotV2Labels.formatBytes(2048).contains("KB"))
            assertTrue(BotV2Labels.formatBytes(3L * 1024 * 1024).contains("MB"))

            assertEquals("45s", BotV2Labels.formatDurationMs(45_000.0))
            assertEquals("2m 5s", BotV2Labels.formatDurationMs(125_000.0))
            assertEquals("1h 1m", BotV2Labels.formatDurationMs(3_660_000.0))

            KettuStrings.currentLocale = "zh-CN"
            assertEquals("45 秒", BotV2Labels.formatDurationMs(45_000.0))
            assertEquals("2 分 5 秒", BotV2Labels.formatDurationMs(125_000.0))
            assertEquals("1 小时 1 分钟", BotV2Labels.formatDurationMs(3_660_000.0))
            KettuStrings.currentLocale = "en"

            assertEquals("…/Dev/app", BotV2Labels.shortenGrantPath("/Users/alice/Dev/app"))
            assertEquals(
                "kettu",
                BotV2Labels.grantTitle(
                    BotGrant.Project(hostId = null, path = "/Users/alice/kettu", level = BotGrantLevel.WRITE),
                ),
            )
            assertEquals(
                "prod-db",
                BotV2Labels.grantTitle(
                    BotGrant.Ssh(serverId = "s1", name = "prod-db", level = BotSshGrantLevel.READ),
                ),
            )

            assertEquals("Push & open PR", BotV2Labels.deliveryActionLabel(BotDeliveryAction.PUSH_PR))
            assertEquals("No code changes", BotV2Labels.deliveryHeadline(BotDelivery(empty = true)))
            assertEquals(
                "PR opened",
                BotV2Labels.deliveryHeadline(
                    BotDelivery(
                        choice = BotDeliveryChoice.PUSH_PR,
                        steps = listOf(
                            BotDeliveryStep(
                                kind = BotDeliveryStepKind.PR,
                                state = BotDeliveryStepState.DONE,
                                pr = 1,
                            ),
                        ),
                    ),
                ),
            )

            assertEquals(3, BotExampleSpec.ALL.size)
            for (spec in BotExampleSpec.ALL) {
                assertTrue(BotV2Labels.exampleTitle(spec).isNotBlank())
                assertTrue(BotV2Labels.exampleSubtitle(spec).isNotBlank())
                assertTrue(BotV2Labels.exampleRoleMarkdown(spec).isNotBlank())
            }
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun allBotsV2AppRoutesRoundTripViaKotlinxSerialization() {
        val prefill = NewBotPrefill(
            name = "Release Fox",
            handle = "release",
            description = "Manages releases",
            avatar = BotAvatar.Preset(BotAvatarPreset.Fox, BotAvatarPalette.FOX),
            agentId = "claude-code",
            defaultChatLevel = BotGrantLevel.COMMANDS,
            roleMarkdown = "# Role",
            grants = listOf(
                BotGrant.Project(hostId = "h1", path = "/repo", level = BotGrantLevel.WRITE),
            ),
            changeRequestId = "req-1",
            changeSessionId = "sess-1",
        )
        val routes: List<AppRoute> = listOf(
            AppRoute.BotPage("h1", "b1"),
            AppRoute.BotChat("h1", "b1", chatId = "chat-2", draftQuote = "About work:"),
            AppRoute.BotPanel("h1", "b1", section = BotPanelSection.Memory),
            AppRoute.BotWorkRecord("h1", "b1"),
            AppRoute.BotDoneIssues("h1", "b1"),
            AppRoute.BotTaskDetail("h1", "b1", requestId = "r-42"),
            AppRoute.BotSettings("h1", "b1", tab = BotSettingsTab.Entries),
            AppRoute.BotChannelEntry("h1", "b1", channelKey = "plugin:telegram"),
            AppRoute.BotWebhookDetail("h1", "b1", webhookId = "wh-9"),
            AppRoute.NewBot(hostId = "h1", prefill = prefill),
        )

        for (route in routes) {
            val encoded = json.encodeToString<AppRoute>(route)
            val decoded = json.decodeFromString<AppRoute>(encoded)
            assertEquals(route, decoded, "Round-trip mismatch for $route")
            assertFalse(encoded.isBlank())
        }
    }

    @Test
    fun botOptionalLimitHelpersIncludeUnlimitedAndFormatBilingually() {
        val prevLocale = KettuStrings.currentLocale
        try {
            // 默认无限制时首项为 null，其余按预设升序
            assertEquals(listOf(null, 1, 2, 3, 4, 5, 6, 8, 10), botLimitChoicesWithCurrent(BOT_CONCURRENT_CHOICES, null))
            // 当前值在预设中不重复
            assertEquals(listOf(null, 5, 10, 20, 50), botLimitChoicesWithCurrent(BOT_UNATTENDED_ROUND_CHOICES, 10))
            // 当前值为非预设自定义值时合并排序保留
            assertEquals(listOf(null, 5, 10, 15, 20, 50), botLimitChoicesWithCurrent(BOT_UNATTENDED_ROUND_CHOICES, 15))

            KettuStrings.currentLocale = "en"
            assertEquals("15 minutes", formatBotTimeLimitMinutes(15))
            assertEquals("1 hour", formatBotTimeLimitMinutes(60))
            assertEquals("2 hours", formatBotTimeLimitMinutes(120))
            assertEquals("Unlimited", KettuStrings.t("Unlimited"))
            assertEquals("1 round", KettuStrings.tf("^[%lld round](inflect: true)", 1L))
            assertEquals("10 rounds", KettuStrings.tf("^[%lld round](inflect: true)", 10L))

            KettuStrings.currentLocale = "zh-CN"
            assertEquals("15 分钟", formatBotTimeLimitMinutes(15))
            assertEquals("1 小时", formatBotTimeLimitMinutes(60))
            assertEquals("2 小时", formatBotTimeLimitMinutes(120))
            assertEquals("无限制", KettuStrings.t("Unlimited"))
            assertEquals("10 轮", KettuStrings.tf("^[%lld round](inflect: true)", 10L))
            assertEquals("今天 3", KettuStrings.tf("Today %lld", 3L))
            assertEquals("在做 2", KettuStrings.tf("Running %lld", 2L))
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }
}
