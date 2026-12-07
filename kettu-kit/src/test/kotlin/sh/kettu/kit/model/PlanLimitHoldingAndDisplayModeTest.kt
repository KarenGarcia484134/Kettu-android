package sh.kettu.kit.model

import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

class PlanLimitHoldingAndDisplayModeTest {

    private val now = 1_000_000_000.0
    private val hour = 3_600_000.0

    private fun limit(
        window: String,
        label: String = window,
        used: Double?,
        resetsIn: Double?,
        state: PlanLimit.State = PlanLimit.State.OK,
        models: List<String>? = null,
    ): PlanLimit = PlanLimit(
        window = window,
        label = label,
        usedPercent = used,
        resetsAt = resetsIn?.let { now + it },
        state = state,
        observedAt = now,
        models = models,
    )

    private fun modelOption(
        value: String,
        choices: List<ConfigOption.Choice> = listOf(
            ConfigOption.Choice(value = "gemini-4-neon", name = "Gemini 4 Neon"),
            ConfigOption.Choice(value = "gemini-4-carbon", name = "Gemini 4 Carbon"),
            ConfigOption.Choice(value = "gemini-4-hydrogen", name = "Gemini 4 Hydrogen"),
            ConfigOption.Choice(value = "gemini-3.1-pro", name = "Gemini 3.1 Pro"),
            ConfigOption.Choice(value = "gemini-3-flash", name = "Gemini 3 Flash"),
            ConfigOption.Choice(value = "gemini-pro-orchestrator-neon", name = "Orchestrator (Neon)"),
            ConfigOption.Choice(value = "claude-opus-5-5", name = "Claude Opus 5.5"),
            ConfigOption.Choice(value = "claude-sonnet-5-5", name = "Claude Sonnet 5.5"),
            ConfigOption.Choice(value = "gpt-oss-120b", name = "GPT-OSS 120B"),
        ),
    ): ConfigOption = ConfigOption(
        id = "model",
        name = "Model",
        category = ConfigOption.Category.MODEL,
        type = "select",
        value = ConfigValue.Text(value),
        choices = choices,
    )

    @Test
    fun `decodes optional PlanLimit models and ConfigOption Choice modelId`() {
        val groupedJson = """
            {"window":"five_hour_gemini_models","label":"5-hour · Gemini Models","usedPercent":16,"resetsAt":1010800000,"state":"ok","observedAt":1000000000,"models":["Gemini 3 Pro","Gemini 3 Flash"]}
        """.trimIndent()
        val grouped = KettuJson.decodeFromJsonElement<PlanLimit>(KettuJson.parseToJsonElement(groupedJson))
        assertEquals(listOf("Gemini 3 Pro", "Gemini 3 Flash"), grouped.models)

        val legacyJson = """
            {"window":"five_hour","label":"5-hour","usedPercent":25,"resetsAt":1003600000,"state":"ok","observedAt":1000000000}
        """.trimIndent()
        val legacy = KettuJson.decodeFromJsonElement<PlanLimit>(KettuJson.parseToJsonElement(legacyJson))
        assertNull(legacy.models)

        val modernChoice = KettuJson.decodeFromJsonElement<ConfigOption.Choice>(
            KettuJson.parseToJsonElement("""{"value":"opus","name":"Opus 4.6","modelId":"claude-opus-4-6"}"""),
        )
        assertEquals("claude-opus-4-6", modernChoice.modelId)
    }

    @Test
    fun `holding isolates model families and keeps whole-plan windows`() {
        val wholePlan = limit("five_hour", label = "5-hour", used = 25.0, resetsIn = 2 * hour)
        val gemini = limit("five_hour_gemini", label = "5-hour · Gemini", used = 15.0, resetsIn = 3 * hour)
        val fable = limit("seven_day_fable", label = "Weekly · Fable", used = 80.0, resetsIn = 3 * hour)
        val claudeGpt = limit(
            "five_hour_claude_and_gpt_models",
            label = "5-hour · Claude and GPT models",
            used = 100.0,
            resetsIn = 3 * hour,
            state = PlanLimit.State.REACHED,
        )
        val choices = listOf(
            ConfigOption.Choice(value = "gemini-4-neon", name = "Gemini 4 Neon"),
            ConfigOption.Choice(value = "fable", name = "Fable 5.2"),
        )
        val matchedGemini = listOf(wholePlan, gemini, fable, claudeGpt).holding(modelOption("gemini-4-neon", choices))
        assertEquals(listOf("five_hour", "five_hour_gemini"), matchedGemini.map { it.window })
        assertEquals("five_hour", matchedGemini.tightest(now)?.limit?.window)
        assertEquals(false, matchedGemini.tightest(now)?.reached)

        val matchedFable = listOf(wholePlan, gemini, fable, claudeGpt).holding(modelOption("fable", choices))
        assertEquals(
            listOf("five_hour", "seven_day_fable", "five_hour_claude_and_gpt_models"),
            matchedFable.map { it.window },
        )
        assertEquals(true, matchedFable.tightest(now)?.reached)
    }

    @Test
    fun `holding excludes exhausted Claude and GPT pool for Gemini models`() {
        val geminiModels = listOf(
            "Gemini 4 Neon",
            "Gemini 4 Carbon",
            "Gemini 4 Hydrogen",
            "Gemini 3.1 Pro",
            "Gemini 3 Flash",
            "Orchestrator (Neon)",
            "Orchestrator (Carbon)",
            "Orchestrator (Argon)",
        )
        val claudeGptModels = listOf("Claude Opus 5.5", "Claude Sonnet 5.5", "GPT-OSS 120B")
        val limits = listOf(
            limit("seven_day_gemini_models", "Weekly · Gemini Models", 12.0, 144 * hour, models = geminiModels),
            limit("five_hour_gemini_models", "5-hour · Gemini Models", 16.0, 3 * hour, models = geminiModels),
            limit(
                "seven_day_claude_and_gpt_models",
                "Weekly · Claude and GPT models",
                100.0,
                144 * hour,
                state = PlanLimit.State.REACHED,
                models = claudeGptModels,
            ),
            limit(
                "five_hour_claude_and_gpt_models",
                "5-hour · Claude and GPT models",
                100.0,
                2 * hour,
                state = PlanLimit.State.REACHED,
                models = claudeGptModels,
            ),
        )

        for (value in listOf("gemini-4-neon-high", "gemini-4-neon-medium", "Gemini 3.1 Pro (High)", "gemini-3-flash")) {
            val filtered = limits.holding(modelOption(value))
            assertEquals(listOf("seven_day_gemini_models", "five_hour_gemini_models"), filtered.map { it.window })
            assertEquals(false, filtered.tightest(now)?.reached)
        }

        val synthetic = ConfigOption.modelOption(null, "gemini-4-neon-high")
        assertNotNull(synthetic)
        assertEquals(
            listOf("seven_day_gemini_models", "five_hour_gemini_models"),
            limits.holding(synthetic).map { it.window },
        )
        assertNull(ConfigOption.modelOption(null, null))
        assertNull(ConfigOption.modelOption(null, "   "))

        for (value in listOf("claude-opus-5-5", "claude-sonnet-5-5", "gpt-oss-120b")) {
            val filtered = limits.holding(modelOption(value))
            assertEquals(
                listOf("seven_day_claude_and_gpt_models", "five_hour_claude_and_gpt_models"),
                filtered.map { it.window },
            )
            assertEquals(true, filtered.tightest(now)?.reached)
        }

        val opusAlias = modelOption("opus-5-5", listOf(ConfigOption.Choice("opus-5-5", "Opus 5.5")))
        assertEquals(
            listOf("seven_day_claude_and_gpt_models", "five_hour_claude_and_gpt_models"),
            limits.holding(opusAlias).map { it.window },
        )
    }

    @Test
    fun `holding handles unlisted models, version normalization, orchestrator codenames, and disjoint isolation`() {
        val legacy = listOf(
            limit("seven_day_gemini_models", "Weekly · Gemini Models", 12.0, 144 * hour),
            limit("five_hour_gemini_models", "5-hour · Gemini Models", 16.0, 3 * hour),
            limit("seven_day_claude_and_gpt_models", "Weekly · Claude and GPT models", 100.0, 144 * hour, PlanLimit.State.REACHED),
            limit("five_hour_claude_and_gpt_models", "5-hour · Claude and GPT models", 100.0, 2 * hour, PlanLimit.State.REACHED),
        )
        val orchestrator = modelOption(
            "orchestrator-neon",
            listOf(
                ConfigOption.Choice("orchestrator-neon", "Orchestrator (Neon)"),
                ConfigOption.Choice("claude-opus-5-5", "Claude Opus 5.5"),
            ),
        )
        assertEquals(
            listOf("seven_day_gemini_models", "five_hour_gemini_models"),
            legacy.holding(orchestrator).map { it.window },
        )

        // When only Claude and GPT pool is reported, Gemini models must never inherit it.
        val claudeOnly = legacy.takeLast(2)
        assertTrue(claudeOnly.holding(modelOption("gemini-4-neon")).isEmpty())

        // Misleading description mentioning another family must not hijack pool matching.
        val misleading = modelOption(
            "gemini-4-neon",
            listOf(
                ConfigOption.Choice("gemini-4-neon", "Gemini 4 Neon", description = "Fast alternative to Claude and GPT"),
                ConfigOption.Choice("claude-opus-5-5", "Claude Opus 5.5"),
            ),
        )
        assertEquals(
            listOf("seven_day_gemini_models", "five_hour_gemini_models"),
            legacy.holding(misleading).map { it.window },
        )

        // Version normalization (4.0 -> 4) and effort suffix stripping in group model list.
        val suffixedGroup = listOf(
            limit("seven_day_gemini_models", "Weekly · Gemini Models", 20.0, 144 * hour, models = listOf("Gemini 4.0 Neon (High)")),
            legacy[2],
        )
        assertEquals(listOf("seven_day_gemini_models"), suffixedGroup.holding(modelOption("gemini-4-neon")).map { it.window })
    }

    @Test
    fun `holding preserves Claude Code and Codex model scoping`() {
        val claudeLimits = listOf(
            limit("five_hour", "5-hour", 20.0, 2 * hour),
            limit("seven_day", "Weekly", 30.0, 100 * hour),
            limit("seven_day_opus", "Weekly · Opus", 100.0, 100 * hour, PlanLimit.State.REACHED),
            limit("seven_day_sonnet", "Weekly · Sonnet", 40.0, 100 * hour),
            limit("seven_day_oauth_apps", "Weekly · OAuth apps", 10.0, 100 * hour),
        )
        val claudeChoices = listOf(
            ConfigOption.Choice("default", "Default", description = "Sonnet 4.6 for everyday tasks"),
            ConfigOption.Choice("opus", "Opus 4.6", modelId = "claude-opus-4-6"),
            ConfigOption.Choice("sonnet", "Sonnet 4.6", modelId = "claude-sonnet-4-6"),
        )
        assertEquals(
            listOf("five_hour", "seven_day", "seven_day_sonnet", "seven_day_oauth_apps"),
            claudeLimits.holding(modelOption("default", claudeChoices)).map { it.window },
        )
        assertEquals(
            listOf("five_hour", "seven_day", "seven_day_opus", "seven_day_oauth_apps"),
            claudeLimits.holding(modelOption("claude-opus-4-6", claudeChoices)).map { it.window },
        )

        val codexLimits = listOf(
            limit("five_hour", "5-hour", 20.0, 2 * hour),
            limit("seven_day", "Weekly", 30.0, 100 * hour),
            limit("gpt_5_3_codex_spark_five_hour", "5-hour · GPT-5.3-Codex-Spark", 100.0, 2 * hour, PlanLimit.State.REACHED),
            limit("gpt_5_3_codex_spark_seven_day", "Weekly · GPT-5.3-Codex-Spark", 100.0, 100 * hour, PlanLimit.State.REACHED),
        )
        val codexChoices = listOf(
            ConfigOption.Choice("gpt-5.4", "GPT-5.4"),
            ConfigOption.Choice("gpt-5.3-codex-spark", "GPT-5.3-Codex-Spark"),
        )
        assertEquals(listOf("five_hour", "seven_day"), codexLimits.holding(modelOption("gpt-5.4", codexChoices)).map { it.window })
        assertEquals(
            listOf("five_hour", "seven_day", "gpt_5_3_codex_spark_five_hour", "gpt_5_3_codex_spark_seven_day"),
            codexLimits.holding(modelOption("gpt-5.3-codex-spark", codexChoices)).map { it.window },
        )
    }

    @Test
    fun `PlanLimitDisplayMode computes used and left percentages, shares, and CardWindow formatting`() {
        assertFalse(PlanLimitDisplayMode.USED.showsRemaining)
        assertTrue(PlanLimitDisplayMode.LEFT.showsRemaining)

        assertEquals(72, PlanLimitDisplayMode.USED.shownPercent(72))
        assertEquals(28, PlanLimitDisplayMode.LEFT.shownPercent(72))
        assertEquals("72%", PlanLimitDisplayMode.USED.formattedPercent(72))
        assertEquals("28%", PlanLimitDisplayMode.LEFT.formattedPercent(72))
        assertEquals(0.72, PlanLimitDisplayMode.USED.shownShare(72), 1e-9)
        assertEquals(0.28, PlanLimitDisplayMode.LEFT.shownShare(72), 1e-9)

        assertEquals(0, PlanLimitDisplayMode.USED.shownPercent(-12))
        assertEquals(100, PlanLimitDisplayMode.LEFT.shownPercent(-12))
        assertEquals(100, PlanLimitDisplayMode.USED.shownPercent(125))
        assertEquals(0, PlanLimitDisplayMode.LEFT.shownPercent(125))

        assertEquals(100, PlanLimitDisplayMode.USED.shownPercent(95, reached = true))
        assertEquals(0, PlanLimitDisplayMode.LEFT.shownPercent(95, reached = true))
        assertEquals("0%", PlanLimitDisplayMode.LEFT.formattedPercent(95, reached = true))

        assertEquals(PlanLimitDisplayMode.USED, PlanLimitDisplayMode.resolve(null))
        assertEquals(PlanLimitDisplayMode.USED, PlanLimitDisplayMode.resolve("unknown"))
        assertEquals(PlanLimitDisplayMode.USED, PlanLimitDisplayMode.resolve("used"))
        assertEquals(PlanLimitDisplayMode.LEFT, PlanLimitDisplayMode.resolve("left"))

        val active = listOf(limit("seven_day", "Weekly", 72.4, 24 * hour)).cardWindows(now).first()
        assertEquals(72, active.shownPercent(PlanLimitDisplayMode.USED))
        assertEquals(28, active.shownPercent(PlanLimitDisplayMode.LEFT))
        assertEquals(PlanLimitLevel.WARN, active.level)

        val stale = listOf(limit("five_hour", "5-hour", 95.0, -hour)).cardWindows(now).first()
        assertEquals(0, stale.shownPercent(PlanLimitDisplayMode.USED))
        assertEquals(100, stale.shownPercent(PlanLimitDisplayMode.LEFT))
        assertEquals(1.0, stale.shownShare(PlanLimitDisplayMode.LEFT), 1e-9)
    }
}
