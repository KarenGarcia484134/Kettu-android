package sh.kettu.kit.model

import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

class AgentOptionsNoLevelsTest {

    private fun select(
        id: String,
        category: ConfigOption.Category,
        value: String,
        choices: List<String>,
    ): ConfigOption = ConfigOption(
        id = id,
        name = id,
        category = category,
        type = "select",
        value = ConfigValue.Text(value),
        choices = choices.map { ConfigOption.Choice(value = it, name = it.replaceFirstChar(Char::uppercase)) },
    )

    @Test
    fun `hides thought_level for noLevels models and restores when switching back`() {
        val levelOpt = select(
            id = "thought_level",
            category = ConfigOption.Category.THOUGHT_LEVEL,
            value = "high",
            choices = listOf("low", "medium", "high"),
        )
        val agyConfig = listOf(
            select(
                id = "model",
                category = ConfigOption.Category.MODEL,
                value = "gemini-4-neon",
                choices = listOf("gemini-4-neon", "gemini-pro-orchestrator-neon"),
            ),
            levelOpt,
        )
        val entry = AgentOptions(
            agentId = "antigravity",
            config = agyConfig,
            levels = mapOf("gemini-4-neon" to levelOpt),
            noLevels = listOf("gemini-pro-orchestrator-neon"),
            remembered = mapOf("thought_level" to ConfigValue.Text("medium")),
            observedAt = 1.0,
        )

        assertTrue(entry.hasNoLevels("gemini-pro-orchestrator-neon"))
        assertFalse(entry.hasNoLevels("gemini-4-neon"))
        assertFalse(entry.hasNoLevels(null))
        assertNull(entry.effortOption("gemini-pro-orchestrator-neon"))
        assertEquals("thought_level", entry.effortOption("gemini-4-neon")?.id)
        assertEquals(setOf("thought_level"), entry.thoughtLevelIds)

        // Switching to a noLevels model hides thought_level from startConfig, showing, and startValues.
        val orchPicks = mapOf("model" to ConfigValue.Text("gemini-pro-orchestrator-neon"))
        val orchShown = entry.startConfig(orchPicks)
        assertNull(orchShown.firstOrNull { it.category == ConfigOption.Category.THOUGHT_LEVEL })
        assertNull(orchShown.startValues(orchPicks)["thought_level"])

        val preparedShown = entry.config.showing(
            picks = orchPicks,
            levels = entry.levels.orEmpty(),
            noLevels = entry.noLevels.orEmpty(),
        )
        assertNull(preparedShown.firstOrNull { it.category == ConfigOption.Category.THOUGHT_LEVEL })

        // Reverse: when default model has no thought_level, switching to a model in levels restores it
        // and carries remembered effort.
        val orchDefault = AgentOptions(
            agentId = "antigravity",
            config = listOf(
                select(
                    id = "model",
                    category = ConfigOption.Category.MODEL,
                    value = "gemini-pro-orchestrator-neon",
                    choices = listOf("gemini-4-neon", "gemini-pro-orchestrator-neon"),
                ),
            ),
            levels = mapOf("gemini-4-neon" to levelOpt),
            noLevels = listOf("gemini-pro-orchestrator-neon"),
            remembered = mapOf("thought_level" to ConfigValue.Text("medium")),
            observedAt = 2.0,
        )
        val restored = orchDefault.startConfig(mapOf("model" to ConfigValue.Text("gemini-4-neon")))
        assertEquals(ConfigValue.Text("medium"), restored.firstOrNull { it.id == "thought_level" }?.value)
        // Inserted directly after model option.
        assertEquals(listOf("model", "thought_level"), restored.map { it.id })
    }

    @Test
    fun `decodes noLevels from wire JSON and omits cleanly for legacy hosts`() {
        val rawWithNoLevels = """
            {
              "agentId": "antigravity",
              "config": [
                {"id": "model", "name": "Model", "category": "model", "type": "select", "value": "gemini-4-neon",
                 "choices": [{"value": "gemini-4-neon", "name": "Gemini 4 Neon"}, {"value": "orchestrator", "name": "Orchestrator"}]}
              ],
              "noLevels": ["orchestrator"],
              "remembered": {},
              "observedAt": 100
            }
        """.trimIndent()
        val parsed = KettuJson.decodeFromJsonElement<AgentOptions>(KettuJson.parseToJsonElement(rawWithNoLevels))
        assertEquals(listOf("orchestrator"), parsed.noLevels)
        assertTrue(parsed.hasNoLevels("orchestrator"))

        val legacy = """
            {
              "agentId": "claude-code",
              "config": [],
              "remembered": {},
              "observedAt": 100
            }
        """.trimIndent()
        val parsedLegacy = KettuJson.decodeFromJsonElement<AgentOptions>(KettuJson.parseToJsonElement(legacy))
        assertNull(parsedLegacy.noLevels)
        assertFalse(parsedLegacy.hasNoLevels("sonnet"))
    }

    @Test
    fun `applyConfigOptionPick drops stale thought_level when switching to noLevels model`() {
        val levelOpt = select("thought_level", ConfigOption.Category.THOUGHT_LEVEL, "high", listOf("low", "high"))
        val modelOpt = select("model", ConfigOption.Category.MODEL, "gemini-4-neon", listOf("gemini-4-neon", "orch"))
        val options = listOf(modelOpt, levelOpt)

        val updated = applyConfigOptionPick(
            picks = mapOf("thought_level" to ConfigValue.Text("low")),
            options = options,
            levels = mapOf("gemini-4-neon" to levelOpt),
            optionId = "model",
            value = ConfigValue.Text("orch"),
            noLevels = listOf("orch"),
        )
        assertEquals(ConfigValue.Text("orch"), updated["model"])
        assertNull(updated["thought_level"])
    }
}
