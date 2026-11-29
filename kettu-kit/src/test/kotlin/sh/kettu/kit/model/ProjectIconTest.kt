package sh.kettu.kit.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson
import java.nio.file.Files

class ProjectIconTest {

    @Test
    fun `matches desktop canonical built-in icon names and preset color tokens`() {
        val expectedNames = listOf(
            "folder", "code", "terminal", "git-branch", "bug", "wrench", "settings",
            "globe", "server", "database", "cloud", "cpu", "smartphone", "laptop",
            "sparkles", "brain", "robot", "flask", "rocket", "bolt", "palette",
            "layers", "cube", "package", "file", "book", "notebook", "briefcase",
            "chart", "shield", "lock", "compass", "home", "star", "heart", "flame",
            "bulb", "coffee", "gamepad", "music", "camera", "bookmark",
        )
        val expectedColors = listOf(
            "red", "orange", "yellow", "green", "blue", "purple", "pink", "slate",
        )

        assertEquals(expectedNames, ProjectIconName.entries.map { it.wireName })
        assertEquals(expectedColors, ProjectIconColor.entries.map { it.wireName })

        for (name in expectedNames) {
            assertTrue(ProjectIconName.isSupported(name), "Expected built-in icon: $name")
            assertEquals(name, ProjectIconName.fromWire(name)?.wireName)
        }
        for (color in expectedColors) {
            assertTrue(ProjectIconColor.isSupported(color), "Expected preset color: $color")
            assertEquals(color, ProjectIconColor.fromWire(color)?.wireName)
        }

        assertFalse(ProjectIconName.isSupported("unknown-icon"))
        assertFalse(ProjectIconName.isSupported(""))
        assertFalse(ProjectIconName.isSupported(null))
        assertFalse(ProjectIconColor.isSupported("magenta"))
        assertFalse(ProjectIconColor.isSupported("#ff0000"))
        assertFalse(ProjectIconColor.isSupported(null))
    }

    @Test
    fun `accepts single emoji graphemes including ZWJ, skin tones, flags, keycaps, and whitespace padding`() {
        val valid = listOf(
            "🚀",
            "👨‍💻",
            "🇨🇳",
            "🏳️‍🌈",
            "1️⃣",
            "1⃣",
            "⚙️",
            "❤️",
            "👍🏽",
            "🦊",
            "  ✨  ",
            "👨‍👩‍👧‍👦",
            "🏴󠁧󠁢󠁥󠁮󠁧󠁿",
        )
        for (raw in valid) {
            assertTrue(ProjectIcon.isValidEmoji(raw), "Expected valid emoji: $raw")
            assertEquals(raw.trim(), ProjectIcon.extractSingleEmoji(raw))
        }
    }

    @Test
    fun `rejects non-emoji, multi-grapheme, empty, control-character, and overlong inputs`() {
        val invalid = listOf(
            "",
            "   ",
            "a",
            "code",
            "project",
            "1",
            "#",
            "🚀🔥",
            "🚀a",
            "a🚀",
            "🇨🇳🇺🇸",
            "1️⃣2️⃣",
            "\u0000🚀",
            "🚀\n",
            "🚀\u200Da",
            "🚀".repeat(PROJECT_ICON_EMOJI_MAX),
        )
        for (raw in invalid) {
            assertFalse(ProjectIcon.isValidEmoji(raw), "Expected invalid emoji: $raw")
            assertNull(ProjectIcon.extractSingleEmoji(raw), "Expected null for: $raw")
        }
    }

    @Test
    fun `strictly validates untrusted JSON icon payloads`() {
        assertEquals(
            ProjectIconValidation.Valid(ProjectIcon.Icon(ProjectIconName.Terminal, null)),
            ProjectIcon.validate(KettuJson.parseToJsonElement("""{"kind":"icon","value":"terminal"}""")),
        )
        assertEquals(
            ProjectIconValidation.Valid(ProjectIcon.Icon(ProjectIconName.Terminal, null)),
            ProjectIcon.validate(KettuJson.parseToJsonElement("""{"kind":"icon","value":"terminal","color":null}""")),
        )
        assertEquals(
            ProjectIconValidation.Valid(ProjectIcon.Icon(ProjectIconName.Globe, ProjectIconColor.Green)),
            ProjectIcon.validate(KettuJson.parseToJsonElement("""{"kind":"icon","value":"globe","color":"green"}""")),
        )
        assertEquals(
            ProjectIconValidation.Valid(ProjectIcon.Emoji("🦊")),
            ProjectIcon.validate(KettuJson.parseToJsonElement("""{"kind":"emoji","value":" 🦊 "}""")),
        )

        val badPayloads = listOf(
            null,
            JsonNull,
            JsonPrimitive("terminal"),
            JsonArray(emptyList()),
            JsonObject(emptyMap()),
            KettuJson.parseToJsonElement("""{"kind":"svg","value":"<svg/>"}"""),
            KettuJson.parseToJsonElement("""{"kind":"icon","value":"not-a-real-icon"}"""),
            KettuJson.parseToJsonElement("""{"kind":"icon","value":"code","color":"#123456"}"""),
            KettuJson.parseToJsonElement("""{"kind":"emoji","value":"not-emoji"}"""),
            KettuJson.parseToJsonElement("""{"kind":"emoji","value":"🚀🔥"}"""),
            KettuJson.parseToJsonElement("""{"kind":"emoji","value":"🚀","color":"red"}"""),
            KettuJson.parseToJsonElement("""{"kind":"emoji","value":123}"""),
        )
        for (bad in badPayloads) {
            assertTrue(ProjectIcon.validate(bad) is ProjectIconValidation.Invalid, "Expected invalid for $bad")
        }
    }

    @Test
    fun `leniently parses stored icons and preserves valid icons when color is unrecognized`() {
        assertEquals(
            ProjectIcon.Icon(ProjectIconName.Flask, ProjectIconColor.Purple),
            ProjectIcon.parse(KettuJson.parseToJsonElement("""{"kind":"icon","value":"flask","color":"purple"}""")),
        )
        assertEquals(
            ProjectIcon.Icon(ProjectIconName.Flask, null),
            ProjectIcon.parse(KettuJson.parseToJsonElement("""{"kind":"icon","value":"flask","color":"neon"}""")),
        )
        assertEquals(
            ProjectIcon.Emoji("🧪"),
            ProjectIcon.parse(KettuJson.parseToJsonElement("""{"kind":"emoji","value":"🧪"}""")),
        )
        assertNull(ProjectIcon.parse(KettuJson.parseToJsonElement("""{"kind":"icon","value":"removed-icon"}""")))
        assertNull(ProjectIcon.parse(KettuJson.parseToJsonElement("""{"kind":"emoji","value":"abc"}""")))
        assertNull(ProjectIcon.parse(JsonPrimitive("bad")))
    }

    @Test
    fun `compares icons structurally`() {
        assertTrue(ProjectIcon.equalsNormalized(null, null))
        assertTrue(
            ProjectIcon.equalsNormalized(
                ProjectIcon.Icon(ProjectIconName.Code),
                ProjectIcon.Icon(ProjectIconName.Code, null),
            ),
        )
        assertFalse(
            ProjectIcon.equalsNormalized(
                ProjectIcon.Icon(ProjectIconName.Code, ProjectIconColor.Blue),
                ProjectIcon.Icon(ProjectIconName.Code, null),
            ),
        )
        assertFalse(
            ProjectIcon.equalsNormalized(
                ProjectIcon.Emoji("🦊"),
                ProjectIcon.Emoji("🚀"),
            ),
        )
    }

    @Test
    fun `decodes Project icon safely across legacy hosts, unknown fields, and malformed icons`() {
        val legacy = KettuJson.decodeFromString<Project>("""{"path":"/work/a","name":"a"}""")
        assertNull(legacy.icon)

        val colored = KettuJson.decodeFromString<Project>(
            """{"path":"/work/b","name":"b","icon":{"kind":"icon","value":"rocket","color":"orange","extra":true}}""",
        )
        assertEquals(ProjectIcon.Icon(ProjectIconName.Rocket, ProjectIconColor.Orange), colored.icon)

        val unknownColor = KettuJson.decodeFromString<Project>(
            """{"path":"/work/c","name":"c","icon":{"kind":"icon","value":"cpu","color":"infrared"}}""",
        )
        assertEquals(ProjectIcon.Icon(ProjectIconName.Cpu, null), unknownColor.icon)

        val unknownFutureIcon = KettuJson.decodeFromString<Project>(
            """{"path":"/work/d","name":"d","icon":{"kind":"icon","value":"future-hologram","color":"blue"}}""",
        )
        assertNull(unknownFutureIcon.icon)

        val invalidEmoji = KettuJson.decodeFromString<Project>(
            """{"path":"/work/e","name":"e","icon":{"kind":"emoji","value":"not-emoji"}}""",
        )
        assertNull(invalidEmoji.icon)

        val wrongType = KettuJson.decodeFromString<Project>(
            """{"path":"/work/f","name":"f","icon":"corrupted"}""",
        )
        assertNull(wrongType.icon)

        val emojiProject = KettuJson.decodeFromString<Project>(
            """{"path":"/work/g","name":"g","icon":{"kind":"emoji","value":" 🦊 "}}""",
        )
        assertEquals(ProjectIcon.Emoji("🦊"), emojiProject.icon)

        // Round-trip serialization omits color key when null.
        val plainWire = ProjectIcon.Icon(ProjectIconName.Code).toWireJson()
        assertEquals(buildJsonObject { put("kind", "icon"); put("value", "code") }, plainWire)

        val reEncoded = KettuJson.encodeToString(colored)
        val reDecoded = KettuJson.decodeFromString<Project>(reEncoded)
        assertEquals(colored.icon, reDecoded.icon)
    }

    @Test
    fun `persists and restores project icons through HostCache, DeviceCache, and projects changed events`() {
        val dir = Files.createTempDirectory("kettu-project-icon-cache").toFile()
        val deviceCache = DeviceCache(dir)
        try {
            val cache = HostCache()
            val icon = ProjectIcon.Icon(ProjectIconName.GitBranch, ProjectIconColor.Purple)
            cache.loadProjects(listOf(Project(path = "/work/kettu", name = "Kettu", icon = icon)))
            deviceCache.save(cache.cached(1000L), "host-1")
            deviceCache.flushNow()

            val restored = HostCache()
            val saved = deviceCache.lists("host-1")
            assertNotNull(saved)
            restored.loadCached(saved!!)
            assertEquals(icon, restored.projects.single().icon)

            val changedEvent = HostEventMessage.fromJson(
                KettuJson.parseToJsonElement(
                    """
                    {
                      "type": "projects.changed",
                      "projects": [
                        { "path": "/work/kettu", "name": "Kettu", "icon": { "kind": "emoji", "value": "🚀" } }
                      ]
                    }
                    """.trimIndent(),
                ),
            )
            restored.apply(changedEvent)
            assertEquals(ProjectIcon.Emoji("🚀"), restored.projects.single().icon)

            restored.upsertProject(Project(path = "/work/kettu", name = "Kettu", icon = null))
            assertNull(restored.projects.single().icon)
        } finally {
            deviceCache.close()
        }
    }
}
