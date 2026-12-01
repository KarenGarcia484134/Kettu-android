package sh.kettu.kit.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.str

/**
 * Unit tests for multi-tier Codex speed selection (`service-tier`), legacy boolean fast toggles,
 * start-config persistence/validation, and `sessions.setConfigOption` payload formatting.
 */
class ConfigOptionSpeedTierTest {

    private fun decodeOptions(json: String): List<ConfigOption> =
        KettuJson.decodeFromString(json)

    private fun codexMultiTierJson(
        model: String = "gpt-5.4",
        tier: String = "default",
        idleOnly: Boolean? = null,
    ): String {
        val idleField = if (idleOnly != null) """, "idleOnly": $idleOnly""" else ""
        return """
            [
              {
                "id": "mode",
                "name": "Mode",
                "category": "mode",
                "type": "select",
                "value": "auto",
                "choices": [
                  { "value": "read-only", "name": "Read only" },
                  { "value": "auto", "name": "Auto" }
                ]
              },
              {
                "id": "collaboration_mode",
                "name": "Collaboration",
                "category": "other",
                "type": "select",
                "value": "default",
                "choices": [
                  { "value": "default", "name": "Default" },
                  { "value": "plan", "name": "Plan" }
                ]
              },
              {
                "id": "model",
                "name": "Model",
                "category": "model",
                "type": "select",
                "value": "$model",
                "choices": [
                  { "value": "gpt-5.4", "name": "GPT-5.4" },
                  { "value": "gpt-5.4-mini", "name": "GPT-5.4 Mini" }
                ]
              },
              {
                "id": "reasoning_effort",
                "name": "Reasoning effort",
                "category": "thought_level",
                "type": "select",
                "value": "medium",
                "choices": [
                  { "value": "low", "name": "Low" },
                  { "value": "medium", "name": "Medium" },
                  { "value": "high", "name": "High" }
                ]
              },
              {
                "id": "service-tier",
                "name": "Speed",
                "description": "Processing speed tier for the session",
                "category": "model_config",
                "type": "select",
                "value": "$tier"$idleField,
                "choices": [
                  { "value": "default", "name": "Standard", "description": "Standard speed and usage" },
                  { "value": "priority", "name": "Fast", "description": "1.5x speed, more usage" },
                  { "value": "ultrafast", "name": "Ultrafast", "description": "Fastest available responses, highest usage" }
                ]
              }
            ]
        """.trimIndent()
    }

    private fun legacyBooleanFastJson(optionId: String = "fast-mode", enabled: Boolean = true): String = """
        [
          {
            "id": "model",
            "name": "Model",
            "category": "model",
            "type": "select",
            "value": "gpt-5.3",
            "choices": [
              { "value": "gpt-5.3", "name": "GPT-5.3" }
            ]
          },
          {
            "id": "$optionId",
            "name": "Fast mode",
            "description": "1.5x speed, more usage",
            "category": "model_config",
            "type": "boolean",
            "value": $enabled
          }
        ]
    """.trimIndent()

    @Test
    fun `parses service-tier select and separates modelConfigSelects from boolean switches`() {
        val multi = decodeOptions(codexMultiTierJson(tier = "priority", idleOnly = true))
        assertTrue(multi.switches().isEmpty())
        assertEquals(listOf("service-tier"), multi.modelConfigSelects().map { it.id })

        val speed = multi.modelConfigSelects().single()
        assertTrue(speed.isSelect)
        assertTrue(speed.isModelConfigSelect)
        assertTrue(speed.isSpeedSelect)
        assertFalse(speed.isBoolean)
        assertFalse(speed.isFast)
        assertEquals(true, speed.idleOnly)
        assertEquals("priority", speed.stringValue)
        assertEquals("Fast", speed.activeChoice?.name)
        assertEquals("1.5x speed, more usage", speed.activeChoice?.description)

        // Legacy boolean fast-mode remains a switch and never appears in modelConfigSelects.
        val legacy = decodeOptions(legacyBooleanFastJson(optionId = "fast-mode", enabled = true))
        assertEquals(listOf("fast-mode"), legacy.switches().map { it.id })
        assertTrue(legacy.modelConfigSelects().isEmpty())
        assertTrue(legacy.switches().single().isFast)
    }

    @Test
    fun `detects active speed across standard, fast, ultrafast, localized labels, legacy boolean, and non-speed selects`() {
        val standard = decodeOptions(codexMultiTierJson(tier = "default"))
        assertNull(standard.activeSpeed())
        assertFalse(standard.isFastOn())

        val fast = decodeOptions(codexMultiTierJson(tier = "priority"))
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.FAST, label = "Fast", isSelect = true),
            fast.activeSpeed(),
        )
        assertFalse(fast.activeSpeed()!!.isUltrafast)
        assertTrue(fast.isFastOn())

        val ultrafast = decodeOptions(codexMultiTierJson(tier = "ultrafast"))
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.ULTRAFAST, label = "Ultrafast", isSelect = true),
            ultrafast.activeSpeed(),
        )
        assertTrue(ultrafast.activeSpeed()!!.isUltrafast)
        assertTrue(ultrafast.isFastOn())

        // Localized Chinese host labels and alias tier values (standard / fast / ultra_fast / ultra-fast).
        val localized = decodeOptions(
            """
            [
              {
                "id": "service-tier",
                "name": "速度",
                "category": "model_config",
                "type": "select",
                "value": "ultra_fast",
                "choices": [
                  { "value": "standard", "name": "标准", "description": "标准速度与用量" },
                  { "value": "fast", "name": "快速", "description": "1.5 倍速度，用量更多" },
                  { "value": "ultra_fast", "name": "极速", "description": "最快响应速度，用量最高" },
                  { "value": "tier-turbo", "name": "Ultra-Fast", "description": "Peak speed" }
                ]
              }
            ]
            """.trimIndent(),
        )
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.ULTRAFAST, label = "极速", isSelect = true),
            localized.activeSpeed(),
        )
        assertNull(localized.showing(mapOf("service-tier" to ConfigValue.Text("standard"))).activeSpeed())
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.FAST, label = "快速", isSelect = true),
            localized.showing(mapOf("service-tier" to ConfigValue.Text("fast"))).activeSpeed(),
        )
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.ULTRAFAST, label = "Ultra-Fast", isSelect = true),
            localized.showing(mapOf("service-tier" to ConfigValue.Text("tier-turbo"))).activeSpeed(),
        )

        // Legacy boolean fast / fast-mode switches still report active non-select speed when enabled.
        val legacyOn = decodeOptions(legacyBooleanFastJson(optionId = "fast-mode", enabled = true))
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.FAST, label = "Fast mode", isSelect = false),
            legacyOn.activeSpeed(),
        )
        val claudeOff = decodeOptions(legacyBooleanFastJson(optionId = "fast", enabled = false))
        assertNull(claudeOff.activeSpeed())
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.FAST, label = "Fast mode", isSelect = false),
            claudeOff.showing(mapOf("fast" to ConfigValue.Bool(true))).activeSpeed(),
        )

        // Non-speed model_config selects render in modelConfigSelects without triggering speed indicators.
        val nonSpeed = decodeOptions(
            """
            [
              {
                "id": "model",
                "name": "Model",
                "category": "model",
                "type": "select",
                "value": "gpt-5.4",
                "choices": [{ "value": "gpt-5.4", "name": "GPT-5.4" }]
              },
              {
                "id": "reasoning-summary",
                "name": "Reasoning summary",
                "category": "model_config",
                "type": "select",
                "value": "detailed",
                "choices": [
                  { "value": "auto", "name": "Auto" },
                  { "value": "detailed", "name": "Detailed" }
                ]
              }
            ]
            """.trimIndent(),
        )
        assertEquals(listOf("reasoning-summary"), nonSpeed.modelConfigSelects().map { it.id })
        assertFalse(nonSpeed.modelConfigSelects().single().isSpeedSelect)
        assertNull(nonSpeed.activeSpeed())
    }

    @Test
    fun `carries remembered and picked service-tier through startConfig, showing, startValues, and HostCache`() {
        val baseConfig = decodeOptions(codexMultiTierJson(tier = "default"))
        val entry = AgentOptions(
            agentId = "codex",
            config = baseConfig,
            remembered = mapOf("service-tier" to ConfigValue.Text("ultrafast")),
            observedAt = 1.0,
        )

        val rememberedShown = entry.startConfig()
        assertEquals(
            ConfigValue.Text("ultrafast"),
            rememberedShown.first { it.id == "service-tier" }.value,
        )
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.ULTRAFAST, label = "Ultrafast", isSelect = true),
            rememberedShown.activeSpeed(),
        )
        assertEquals(
            ConfigValue.Text("ultrafast"),
            rememberedShown.startValues(emptyMap())["service-tier"],
        )

        // Explicit user pick overrides remembered value cleanly.
        val pickedStandard = entry.startConfig(mapOf("service-tier" to ConfigValue.Text("default")))
        assertEquals(
            ConfigValue.Text("default"),
            pickedStandard.first { it.id == "service-tier" }.value,
        )
        assertNull(pickedStandard.activeSpeed())
        assertEquals(
            ConfigValue.Text("default"),
            rememberedShown.startValues(mapOf("service-tier" to ConfigValue.Text("default")))["service-tier"],
        )

        val pickedFast = rememberedShown.showing(mapOf("service-tier" to ConfigValue.Text("priority")))
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.FAST, label = "Fast", isSelect = true),
            pickedFast.activeSpeed(),
        )

        // Invalid choice values and wrong value types are ignored safely.
        val invalidChoice = rememberedShown.showing(mapOf("service-tier" to ConfigValue.Text("unknown")))
        assertEquals(
            ConfigValue.Text("ultrafast"),
            invalidChoice.first { it.id == "service-tier" }.value,
        )
        val wrongType = rememberedShown.showing(mapOf("service-tier" to ConfigValue.Bool(true)))
        assertEquals(
            ConfigValue.Text("ultrafast"),
            wrongType.first { it.id == "service-tier" }.value,
        )

        // HostCache applies agent.options events preserving service-tier selects and remembered picks.
        val cache = HostCache()
        val eventJson = KettuJson.parseToJsonElement(
            """
            {
              "type": "agent.options",
              "options": {
                "agentId": "codex",
                "config": ${codexMultiTierJson(tier = "ultrafast")},
                "levels": {},
                "remembered": { "service-tier": "ultrafast" },
                "observedAt": 3
              }
            }
            """.trimIndent(),
        )
        val event = HostEventMessage.fromJson(eventJson)
        cache.apply(event)
        val cached = cache.agentOptions.firstOrNull { it.agentId == "codex" }
        assertNotNull(cached)
        assertEquals(listOf("service-tier"), cached!!.config.modelConfigSelects().map { it.id })
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.ULTRAFAST, label = "Ultrafast", isSelect = true),
            cached.config.activeSpeed(),
        )
    }

    @Test
    fun `setConfigOption formats string service-tier and boolean fast payloads accurately`() = runTest {
        val channel = FixtureChannel().respondOk("sessions.setConfigOption")
        val client = HostClient(channel)

        client.setConfigOption("s1", "service-tier", ConfigValue.Text("ultrafast"))
        client.setConfigOption("s1", "service-tier", ConfigValue.Text("default"))
        client.setConfigOption("s1", "fast-mode", ConfigValue.Bool(true))
        client.setConfigOption("s1", "fast", ConfigValue.Bool(false))

        assertEquals(4, channel.recorded.size)

        val r0 = channel.recorded[0]
        assertEquals("sessions.setConfigOption", r0.method)
        assertEquals("s1", r0.params.str("sessionId"))
        assertEquals("service-tier", r0.params.str("optionId"))
        assertEquals(JsonPrimitive("ultrafast"), r0.params["value"])
        assertTrue((r0.params["value"] as JsonPrimitive).isString)

        val r1 = channel.recorded[1]
        assertEquals("sessions.setConfigOption", r1.method)
        assertEquals("service-tier", r1.params.str("optionId"))
        assertEquals(JsonPrimitive("default"), r1.params["value"])
        assertTrue((r1.params["value"] as JsonPrimitive).isString)

        val r2 = channel.recorded[2]
        assertEquals("sessions.setConfigOption", r2.method)
        assertEquals("fast-mode", r2.params.str("optionId"))
        assertEquals(true, (r2.params["value"] as JsonPrimitive).booleanOrNull)
        assertFalse((r2.params["value"] as JsonPrimitive).isString)

        val r3 = channel.recorded[3]
        assertEquals("sessions.setConfigOption", r3.method)
        assertEquals("fast", r3.params.str("optionId"))
        assertEquals(false, (r3.params["value"] as JsonPrimitive).booleanOrNull)
        assertFalse((r3.params["value"] as JsonPrimitive).isString)
    }

    @Test
    fun `matches all Codex and adapter speed-select id and category variants without false positives`() {
        val variants = decodeOptions(
            """
            [
              {
                "id": "service-tier",
                "name": "Speed",
                "category": "model_config",
                "type": "select",
                "value": "priority",
                "choices": [
                  { "value": "default", "name": "Standard" },
                  { "value": "priority", "name": "Fast" },
                  { "value": "flex", "name": "Flex" }
                ]
              },
              {
                "id": "service_tier",
                "name": "Service tier",
                "category": "service_tier",
                "type": "select",
                "value": "flex",
                "choices": [
                  { "value": "standard", "name": "Standard" },
                  { "value": "flex", "name": "Flex" },
                  { "value": "fast", "name": "Fast" }
                ]
              },
              {
                "id": "serviceTier",
                "name": "Speed",
                "category": "other",
                "type": "select",
                "value": "fast",
                "choices": [
                  { "value": "default", "name": "Standard" },
                  { "value": "fast", "name": "Fast" }
                ]
              },
              {
                "id": "speed",
                "name": "Speed",
                "category": "speed",
                "type": "select",
                "value": "ultrafast",
                "choices": [
                  { "value": "standard", "name": "Standard" },
                  { "value": "fast", "name": "Fast" },
                  { "value": "ultrafast", "name": "Ultrafast" }
                ]
              },
              {
                "id": "speed_tier",
                "name": "Speed tier",
                "category": "other",
                "type": "select",
                "value": "default",
                "choices": [
                  { "value": "default", "name": "Standard" },
                  { "value": "priority", "name": "Fast" }
                ]
              },
              {
                "id": "fast-mode",
                "name": "Fast mode",
                "category": "model_config",
                "type": "select",
                "value": "on",
                "choices": [
                  { "value": "off", "name": "Off" },
                  { "value": "on", "name": "On" }
                ]
              }
            ]
            """.trimIndent(),
        )

        variants.forEach { option ->
            assertTrue(option.isSpeedSelect, "Expected ${option.id} (${option.category}) to match isSpeedSelect")
            assertTrue(option.isSpeedOption, "Expected ${option.id} to match isSpeedOption")
        }
        // `service_tier` and `speed` raw categories normalize into MODEL_CONFIG.
        assertEquals(ConfigOption.Category.MODEL_CONFIG, variants[1].category)
        assertEquals(ConfigOption.Category.MODEL_CONFIG, variants[3].category)
        // Flex is a non-standard tier choice preserved in activeSpeed and startValues.
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.FAST, label = "Flex", isSelect = true),
            variants[1].activeSpeed,
        )
        assertEquals(ConfigValue.Text("flex"), listOf(variants[1]).startValues(emptyMap())["service_tier"])
        assertEquals(ConfigValue.Text("fast"), listOf(variants[2]).startValues(emptyMap())["serviceTier"])
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.ULTRAFAST, label = "Ultrafast", isSelect = true),
            variants[3].activeSpeed,
        )
        assertEquals(
            ActiveSpeed(tier = ActiveSpeed.Tier.FAST, label = "On", isSelect = true),
            variants[5].activeSpeed,
        )

        // Core categories (model, mode, thought_level) and unrelated model_config selects never match isSpeedSelect.
        val nonSpeed = decodeOptions(
            """
            [
              {
                "id": "speed",
                "name": "Model",
                "category": "model",
                "type": "select",
                "value": "fast",
                "choices": [{ "value": "fast", "name": "Fast" }]
              },
              {
                "id": "speed",
                "name": "Mode",
                "category": "mode",
                "type": "select",
                "value": "fast",
                "choices": [{ "value": "fast", "name": "Fast" }]
              },
              {
                "id": "speed",
                "name": "Effort",
                "category": "thought_level",
                "type": "select",
                "value": "low",
                "choices": [{ "value": "low", "name": "Low" }]
              },
              {
                "id": "collaboration_mode",
                "name": "Collaboration",
                "category": "other",
                "type": "select",
                "value": "default",
                "choices": [{ "value": "default", "name": "Default" }]
              }
            ]
            """.trimIndent(),
        )
        nonSpeed.forEach { option ->
            assertFalse(option.isSpeedSelect, "Expected ${option.id} (${option.category}) NOT to match isSpeedSelect")
        }
    }

    @Test
    fun `translates cross-form speed picks between service-tier select and fast-mode boolean cleanly`() {
        val multiConfig = decodeOptions(codexMultiTierJson(tier = "default"))
        val fastOnlyConfig = decodeOptions(legacyBooleanFastJson(optionId = "fast-mode", enabled = false))

        // Remembered boolean fast-mode carries onto a multi-tier service-tier model as Fast (`priority`).
        val multiFromLegacy = AgentOptions(
            agentId = "codex",
            config = multiConfig,
            remembered = mapOf("fast-mode" to ConfigValue.Bool(true)),
        ).startConfig()
        assertEquals(ConfigValue.Text("priority"), multiFromLegacy.first { it.id == "service-tier" }.value)

        // Explicit user pick overrides remembered peer speed key.
        val overridden = AgentOptions(
            agentId = "codex",
            config = multiConfig,
            remembered = mapOf("fast-mode" to ConfigValue.Bool(true)),
        ).startConfig(mapOf("service-tier" to ConfigValue.Text("default")))
        assertEquals(ConfigValue.Text("default"), overridden.first { it.id == "service-tier" }.value)

        // Remembered service-tier `priority` maps to boolean fast-mode = true, `default` maps to false,
        // and unsupported tiers (`ultrafast`, `flex`) do not force fast-mode on.
        val fastFromPriority = fastOnlyConfig.showing(mapOf("service-tier" to ConfigValue.Text("priority")))
        assertEquals(ConfigValue.Bool(true), fastFromPriority.first { it.id == "fast-mode" }.value)

        val fastFromDefault = decodeOptions(legacyBooleanFastJson(optionId = "fast-mode", enabled = true))
            .showing(mapOf("service-tier" to ConfigValue.Text("default")))
        assertEquals(ConfigValue.Bool(false), fastFromDefault.first { it.id == "fast-mode" }.value)

        val fastFromUltrafast = fastOnlyConfig.showing(mapOf("service-tier" to ConfigValue.Text("ultrafast")))
        assertEquals(ConfigValue.Bool(false), fastFromUltrafast.first { it.id == "fast-mode" }.value)

        val fastFromFlex = fastOnlyConfig.showing(mapOf("service-tier" to ConfigValue.Text("flex")))
        assertEquals(ConfigValue.Bool(false), fastFromFlex.first { it.id == "fast-mode" }.value)

        // startValues preserves speed toggles even when an adapter tags them with category `other`,
        // while still keeping non-speed `other` toggles (e.g. `__ultracode`) opt-in only.
        val otherCategoryToggles = decodeOptions(
            """
            [
              {
                "id": "fast",
                "name": "Fast mode",
                "category": "other",
                "type": "boolean",
                "value": true
              },
              {
                "id": "__ultracode",
                "name": "Ultracode",
                "category": "other",
                "type": "boolean",
                "value": false
              }
            ]
            """.trimIndent(),
        )
        val plainValues = otherCategoryToggles.startValues(emptyMap())
        assertEquals(ConfigValue.Bool(true), plainValues["fast"])
        assertNull(plainValues["__ultracode"])
        assertEquals(
            ConfigValue.Bool(true),
            otherCategoryToggles.startValues(mapOf("__ultracode" to ConfigValue.Bool(true)))["__ultracode"],
        )
    }

    @Test
    fun `applyConfigOptionPick reconciles peer speed keys and carries effort levels on model switches`() {
        val base = decodeOptions(codexMultiTierJson(model = "gpt-5.4", tier = "default"))
        val miniEffort = ConfigOption(
            id = "reasoning_effort",
            name = "Reasoning effort",
            category = ConfigOption.Category.THOUGHT_LEVEL,
            type = "select",
            value = ConfigValue.Text("medium"),
            choices = listOf(
                ConfigOption.Choice("low", "Low"),
                ConfigOption.Choice("medium", "Medium"),
            ),
        )
        val levels = mapOf("gpt-5.4-mini" to miniEffort)

        // Picking service-tier clears any stale peer fast-mode pick.
        val afterSpeed = applyConfigOptionPick(
            picks = mapOf("fast-mode" to ConfigValue.Bool(true), "reasoning_effort" to ConfigValue.Text("high")),
            options = base,
            levels = levels,
            optionId = "service-tier",
            value = ConfigValue.Text("ultrafast"),
        )
        assertNull(afterSpeed["fast-mode"])
        assertEquals(ConfigValue.Text("ultrafast"), afterSpeed["service-tier"])

        // Switching to a model with narrower effort choices steps high -> medium while keeping speed pick.
        val afterModelSwitch = applyConfigOptionPick(
            picks = afterSpeed,
            options = base,
            levels = levels,
            optionId = "model",
            value = ConfigValue.Text("gpt-5.4-mini"),
        )
        assertEquals(ConfigValue.Text("gpt-5.4-mini"), afterModelSwitch["model"])
        assertEquals(ConfigValue.Text("medium"), afterModelSwitch["reasoning_effort"])
        assertEquals(ConfigValue.Text("ultrafast"), afterModelSwitch["service-tier"])

        // Dependency order puts model first, speed/model_config next, effort third, and mode last.
        assertEquals(
            listOf("model", "service-tier", "reasoning_effort", "collaboration_mode", "mode"),
            orderStartOptionIds(
                base,
                listOf("mode", "collaboration_mode", "reasoning_effort", "service-tier", "model"),
            ),
        )
    }

    @Test
    fun `prepareSession and createSession encode preparedId and speed options accurately`() = runTest {
        val summaryJson = """
            {
              "id": "prep-1",
              "agentId": "codex",
              "projectPath": "/work/app",
              "status": "ready",
              "prepared": {
                "openedAt": 1000,
                "config": ${codexMultiTierJson(model = "gpt-5.4", tier = "priority")}
              }
            }
        """.trimIndent()
        val channel = FixtureChannel()
            .respond("sessions.prepare", KettuJson.parseToJsonElement(summaryJson))
            .respond("sessions.create", KettuJson.parseToJsonElement(summaryJson))
        val client = HostClient(channel)

        val prepared = client.prepareSession(
            agentId = "codex",
            projectPath = "/work/app",
            options = mapOf("service-tier" to ConfigValue.Text("priority")),
            replace = true,
        )
        assertEquals("prep-1", prepared.id)
        assertEquals(listOf("service-tier"), prepared.prepared?.config?.modelConfigSelects()?.map { it.id })

        client.createSession(
            agentId = "codex",
            projectPath = "/work/app",
            options = mapOf(
                "model" to ConfigValue.Text("gpt-5.4"),
                "service-tier" to ConfigValue.Text("ultrafast"),
            ),
            prompt = listOf(UserContent.Text("Hello")),
            preparedId = "prep-1",
        )

        val prepReq = channel.recorded[0]
        assertEquals("sessions.prepare", prepReq.method)
        assertEquals("codex", prepReq.params.str("agentId"))
        assertEquals("/work/app", prepReq.params.str("projectPath"))
        assertEquals(JsonPrimitive(true), prepReq.params["replace"])

        val createReq = channel.recorded[1]
        assertEquals("sessions.create", createReq.method)
        assertEquals("prep-1", createReq.params.str("preparedId"))
    }
}
