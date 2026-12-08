package sh.kettu.android.ui.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.AgentAccount
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.ConfigOption
import sh.kettu.kit.model.ConfigValue
import sh.kettu.kit.model.PlanLimit
import sh.kettu.kit.model.PlanLimitDisplayMode
import sh.kettu.kit.model.PlanLimitLevel

/**
 * 单元测试：验证会话处于待切换智能体状态（`pendingSwitchAgentId != null`）及取消切换后，
 * 底栏限额胶囊与会话信息页套餐限额均严格跟随目标智能体及其模型池，不再与旧智能体错配。
 */
class SessionPlanLimitTargetTest {

    private val now = 1_764_000_000_000.0
    private val hour = 3_600_000.0
    private val day = 24.0 * hour

    private fun makeLimit(
        window: String,
        label: String,
        usedPercent: Double,
        resetsAt: Double = now + 2.0 * hour,
        state: PlanLimit.State = PlanLimit.State.OK,
        models: List<String>? = null,
    ): PlanLimit = PlanLimit(
        window = window,
        label = label,
        usedPercent = usedPercent,
        resetsAt = resetsAt,
        state = state,
        observedAt = now,
        models = models,
    )

    private fun modelOption(
        selectedValue: String,
        choices: List<ConfigOption.Choice>,
    ): ConfigOption = ConfigOption(
        id = "model",
        name = "Model",
        category = ConfigOption.Category.MODEL,
        type = "select",
        value = ConfigValue.Text(selectedValue),
        choices = choices,
    )

    private val antigravityModelChoices = listOf(
        ConfigOption.Choice(value = "gemini-3-pro", name = "Gemini 3 Pro"),
        ConfigOption.Choice(value = "claude-opus-4-6", name = "Claude Opus 4.6"),
    )

    private val claudeCodeModelChoices = listOf(
        ConfigOption.Choice(value = "claude-sonnet-4-6", name = "Sonnet 4.6"),
        ConfigOption.Choice(value = "claude-opus-4-6", name = "Opus 4.6"),
    )

    private val antigravityAgent = AgentStatus(
        id = "antigravity",
        name = "Antigravity",
        state = "ready",
        account = AgentAccount(kind = "account", label = "Google Pro"),
        limits = listOf(
            makeLimit(
                window = "five_hour_gemini_models",
                label = "5-hour · Gemini Models",
                usedPercent = 20.0,
                resetsAt = now + 3.0 * hour,
                models = listOf("gemini-3-pro"),
            ),
            makeLimit(
                window = "seven_day_gemini_models",
                label = "Weekly · Gemini Models",
                usedPercent = 15.0,
                resetsAt = now + 5.0 * day,
                models = listOf("gemini-3-pro"),
            ),
            makeLimit(
                window = "five_hour_claude_and_gpt_models",
                label = "5-hour · Claude and GPT models",
                usedPercent = 100.0,
                resetsAt = now + 2.0 * hour,
                state = PlanLimit.State.REACHED,
                models = listOf("claude-opus-4-6"),
            ),
            makeLimit(
                window = "seven_day_claude_and_gpt_models",
                label = "Weekly · Claude and GPT models",
                usedPercent = 100.0,
                resetsAt = now + 5.0 * day,
                state = PlanLimit.State.REACHED,
                models = listOf("claude-opus-4-6"),
            ),
        ),
    )

    private val claudeCodeAgent = AgentStatus(
        id = "claude-code",
        name = "Claude Code",
        state = "ready",
        account = AgentAccount(kind = "account", label = "Claude Max"),
        limits = listOf(
            makeLimit(
                window = "five_hour",
                label = "5-hour",
                usedPercent = 18.0,
                resetsAt = now + 3.0 * hour,
            ),
            makeLimit(
                window = "seven_day",
                label = "Weekly",
                usedPercent = 32.0,
                resetsAt = now + 4.0 * day,
            ),
            makeLimit(
                window = "seven_day_opus",
                label = "Weekly · Opus",
                usedPercent = 42.0,
                resetsAt = now + 4.0 * day,
            ),
        ),
    )

    private val apiKeyAgent = AgentStatus(
        id = "deepseek",
        name = "DeepSeek",
        state = "ready",
        account = AgentAccount(kind = "api-key", label = "API Key"),
        limits = emptyList(),
    )

    private val allAgents = listOf(antigravityAgent, claudeCodeAgent, apiKeyAgent)

    private fun <T> withLocale(locale: String, block: () -> T): T {
        val previous = KettuStrings.currentLocale
        KettuStrings.currentLocale = locale
        return try {
            block()
        } finally {
            KettuStrings.currentLocale = previous
        }
    }

    @Test
    fun `待切换智能体时底栏与会话信息页均跟随目标智能体限额，不再误报旧智能体已耗尽池`() {
        val sessionGeminiOption = modelOption("gemini-3-pro", antigravityModelChoices)
        val claudeOptions = AgentOptions(
            agentId = "claude-code",
            config = listOf(modelOption("claude-sonnet-4-6", claudeCodeModelChoices)),
            remembered = mapOf("model" to ConfigValue.Text("claude-opus-4-6")),
        )

        // 进入待切换状态：原会话 Antigravity（Claude 池 100% 耗尽，Gemini 20%）→ 待切换至 Claude Code（Opus 42%）
        val pendingTarget = resolveSessionPlanLimitTarget(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "claude-code",
            agents = allAgents,
        )
        assertTrue(pendingTarget.isPendingSwitch)
        assertEquals("claude-code", pendingTarget.agentId)
        assertEquals("Claude Max", pendingTarget.detailLabel)
        assertEquals(claudeCodeAgent, pendingTarget.agent)

        val pendingTightest = resolveComposerTightestLimitWindow(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "claude-code",
            agents = allAgents,
            sessionModelOption = sessionGeminiOption,
            summaryModel = "gemini-3-pro",
            agentOptions = listOf(claudeOptions),
            nowMs = now,
        )
        assertNotNull(pendingTightest)
        assertEquals("seven_day_opus", pendingTightest!!.limit.window)
        assertEquals(42, pendingTightest.percent)
        assertFalse(pendingTightest.reached)
        assertEquals(PlanLimitLevel.OK, pendingTightest.level)

        // 底栏与会话信息页展示数据同步对齐 Claude Code
        withLocale("en") {
            val footer = buildComposerFooterModel(
                hostName = "Mac Studio",
                projectFolder = "/repos/kettu",
                tightestLimit = pendingTightest,
                planDisplayMode = PlanLimitDisplayMode.USED,
                usage = null,
            )
            val limitMetric = footer.metrics.single() as ComposerFooterMetric.Limit
            assertEquals(42, limitMetric.displayPercent)
            assertEquals("Opus 7d", limitMetric.fullName)

            val sheetPresentation = buildSessionPlanLimitsPresentation(
                pendingTarget.agent?.limits.orEmpty(),
                now,
            )
            assertTrue(sheetPresentation is SessionPlanLimitsPresentation.Flat)
            assertEquals(
                listOf("seven_day", "seven_day_opus", "five_hour"),
                (sheetPresentation as SessionPlanLimitsPresentation.Flat).rows.map { it.window.limit.window },
            )
        }

        // 取消切换后，完整恢复原智能体 Antigravity 及其 Gemini 限额池与分组卡片
        val cancelledTarget = resolveSessionPlanLimitTarget(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = null,
            agents = allAgents,
        )
        assertFalse(cancelledTarget.isPendingSwitch)
        assertEquals("antigravity", cancelledTarget.agentId)
        assertEquals("Google Pro", cancelledTarget.detailLabel)

        val restoredTightest = resolveComposerTightestLimitWindow(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = null,
            agents = allAgents,
            sessionModelOption = sessionGeminiOption,
            summaryModel = "gemini-3-pro",
            agentOptions = listOf(claudeOptions),
            nowMs = now,
        )
        assertNotNull(restoredTightest)
        assertEquals("five_hour_gemini_models", restoredTightest!!.limit.window)
        assertEquals(20, restoredTightest.percent)
        assertFalse(restoredTightest.reached)

        withLocale("en") {
            val sheetPresentation = buildSessionPlanLimitsPresentation(
                cancelledTarget.agent?.limits.orEmpty(),
                now,
            )
            assertTrue(sheetPresentation is SessionPlanLimitsPresentation.Grouped)
            assertEquals(
                listOf("Gemini", "Claude and GPT"),
                (sheetPresentation as SessionPlanLimitsPresentation.Grouped).sections.map { it.title },
            )
        }
    }

    @Test
    fun `反向待切换时不会拿旧智能体模型错配目标智能体的模型池`() {
        val sessionOpusOption = modelOption("claude-opus-4-6", claudeCodeModelChoices)
        val antigravityGeminiDefault = AgentOptions(
            agentId = "antigravity",
            config = listOf(modelOption("gemini-3-pro", antigravityModelChoices)),
        )

        // 原会话 Claude Code（当前模型 Opus）→ 待切换至默认跑 Gemini 的 Antigravity
        // 绝不能拿旧智能体的 Opus 去命中 Antigravity 已耗尽的 Claude and GPT 100% 池
        val geminiTightest = resolveComposerTightestLimitWindow(
            sessionAgentId = "claude-code",
            pendingSwitchAgentId = "antigravity",
            agents = allAgents,
            sessionModelOption = sessionOpusOption,
            summaryModel = "claude-opus-4-6",
            agentOptions = listOf(antigravityGeminiDefault),
            nowMs = now,
        )
        assertNotNull(geminiTightest)
        assertEquals("five_hour_gemini_models", geminiTightest!!.limit.window)
        assertEquals(20, geminiTightest.percent)
        assertFalse(geminiTightest.reached)

        // 当目标智能体 Antigravity 记住的启动模型确实是 Claude 时，准确命中其 Claude and GPT 100% 耗尽预警
        val antigravityClaudeRemembered = AgentOptions(
            agentId = "antigravity",
            config = listOf(modelOption("gemini-3-pro", antigravityModelChoices)),
            remembered = mapOf("model" to ConfigValue.Text("claude-opus-4-6")),
        )
        val claudePoolTightest = resolveComposerTightestLimitWindow(
            sessionAgentId = "claude-code",
            pendingSwitchAgentId = "antigravity",
            agents = allAgents,
            sessionModelOption = sessionOpusOption,
            summaryModel = "claude-opus-4-6",
            agentOptions = listOf(antigravityClaudeRemembered),
            nowMs = now,
        )
        assertNotNull(claudePoolTightest)
        assertTrue(claudePoolTightest!!.reached)
        assertEquals(100, claudePoolTightest.percent)
        assertTrue(claudePoolTightest.limit.window.contains("claude_and_gpt"))
    }

    @Test
    fun `目标智能体启动配置尚未加载时不复用旧模型，直接按目标智能体全部窗口取最紧窗口`() {
        val sessionGeminiOption = modelOption("gemini-3-pro", antigravityModelChoices)
        val activeModel = resolveActiveModelForPlanLimits(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "claude-code",
            sessionModelOption = sessionGeminiOption,
            summaryModel = "gemini-3-pro",
            agentOptions = emptyList(),
        )
        assertNull(activeModel)

        val tightest = resolveComposerTightestLimitWindow(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "claude-code",
            agents = allAgents,
            sessionModelOption = sessionGeminiOption,
            summaryModel = "gemini-3-pro",
            agentOptions = emptyList(),
            nowMs = now,
        )
        assertNotNull(tightest)
        assertEquals("seven_day_opus", tightest!!.limit.window)
        assertEquals(42, tightest.percent)
    }

    @Test
    fun `目标智能体无限额或不在列表中时不回退展示旧智能体限额`() {
        val sessionGeminiOption = modelOption("gemini-3-pro", antigravityModelChoices)

        // 切换到无套餐限额的 API key 智能体
        val apiTarget = resolveSessionPlanLimitTarget(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "deepseek",
            agents = allAgents,
        )
        assertEquals("deepseek", apiTarget.agentId)
        assertEquals("API Key", apiTarget.detailLabel)
        assertTrue(apiTarget.agent?.limits.orEmpty().isEmpty())
        assertNull(
            resolveComposerTightestLimitWindow(
                sessionAgentId = "antigravity",
                pendingSwitchAgentId = "deepseek",
                agents = allAgents,
                sessionModelOption = sessionGeminiOption,
                summaryModel = "gemini-3-pro",
                agentOptions = emptyList(),
                nowMs = now,
            ),
        )

        // 切换到尚未存在于 agents 列表中的目标智能体
        val missingTarget = resolveSessionPlanLimitTarget(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "unknown-agent",
            agents = allAgents,
        )
        assertTrue(missingTarget.isPendingSwitch)
        assertEquals("unknown-agent", missingTarget.agentId)
        assertNull(missingTarget.agent)
        assertEquals("", missingTarget.detailLabel)
        assertNull(
            resolveComposerTightestLimitWindow(
                sessionAgentId = "antigravity",
                pendingSwitchAgentId = "unknown-agent",
                agents = allAgents,
                sessionModelOption = sessionGeminiOption,
                summaryModel = "gemini-3-pro",
                agentOptions = emptyList(),
                nowMs = now,
            ),
        )
    }

    @Test
    fun `支持多账号实例精确匹配与显式待选模型覆盖，空白待切换 ID 自动忽略`() {
        val workAntigravity = antigravityAgent.copy(
            id = "antigravity~work",
            name = "Antigravity (Work)",
            account = AgentAccount(kind = "account", label = "Work Google"),
            limits = listOf(
                makeLimit(
                    window = "five_hour_gemini_models",
                    label = "5-hour · Gemini Models",
                    usedPercent = 5.0,
                    models = listOf("gemini-3-pro"),
                ),
            ),
        )
        val agentsWithMultiAccount = allAgents + workAntigravity
        val explicitTargetModel = modelOption("claude-sonnet-4-6", claudeCodeModelChoices)

        val multiTarget = resolveSessionPlanLimitTarget(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "antigravity~work",
            agents = agentsWithMultiAccount,
        )
        assertEquals("antigravity~work", multiTarget.agentId)
        assertEquals("Work Google", multiTarget.detailLabel)
        assertEquals(5, resolveComposerTightestLimitWindow(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "antigravity~work",
            agents = agentsWithMultiAccount,
            sessionModelOption = modelOption("claude-opus-4-6", antigravityModelChoices),
            summaryModel = "claude-opus-4-6",
            agentOptions = emptyList(),
            nowMs = now,
        )?.percent)

        // 若未来提供目标智能体显式选择的模型选项，优先于 agentOptions 默认模型生效
        val explicitSelected = resolveActiveModelForPlanLimits(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "claude-code",
            sessionModelOption = modelOption("gemini-3-pro", antigravityModelChoices),
            summaryModel = "gemini-3-pro",
            agentOptions = listOf(
                AgentOptions(
                    agentId = "claude-code",
                    config = listOf(modelOption("claude-opus-4-6", claudeCodeModelChoices)),
                ),
            ),
            pendingModelOption = explicitTargetModel,
        )
        assertEquals(explicitTargetModel, explicitSelected)

        // 空白 pendingSwitchAgentId 视为未处于待切换状态，安全回退到原会话智能体与 summaryModel
        val blankTarget = resolveSessionPlanLimitTarget(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "   ",
            agents = allAgents,
        )
        assertFalse(blankTarget.isPendingSwitch)
        assertEquals("antigravity", blankTarget.agentId)
        val fallbackModel = resolveActiveModelForPlanLimits(
            sessionAgentId = "antigravity",
            pendingSwitchAgentId = "   ",
            sessionModelOption = null,
            summaryModel = "gemini-3-pro",
        )
        assertEquals(ConfigValue.Text("gemini-3-pro"), fallbackModel?.value)
    }
}
