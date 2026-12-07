package sh.kettu.kit.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.computerStatus
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.remote.DevicePlatform

class HostCloudAndComputerUseTest {

    private class StubChannel(private val results: Map<String, JsonElement>) : HostChannel {
        val methods = mutableListOf<String>()
        override val events: Flow<HostEvent> = emptyFlow()
        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            methods.add(method)
            return results[method]
        }
    }

    private fun baseSettingsJson(extra: String = ""): String = """
        {
          "general": {"sessionTitles": true},
          "agents": {},
          "addedAgents": [],
          "disabledAgents": [],
          "proxy": {"mode": "environment"},
          "terminal": {},
          "git": {"backgroundFetch": false},
          "mcp": {"kettu": {"off": []}},
          "startModes": {},
          "updates": {"automatic": "download"},
          "usage": {"fromComputer": false},
          "remote": {"enabled": true, "direct": {"enabled": true, "port": 51760, "addresses": []}, "terminal": false, "relay": true}
          ${if (extra.isNotEmpty()) ", $extra" else ""}
        }
    """.trimIndent()

    @Test
    fun `decodes read-only cloud setting and defaults missing to enabled`() {
        val older = KettuJson.decodeFromJsonElement<HostSettings>(KettuJson.parseToJsonElement(baseSettingsJson()))
        assertNull(older.cloud)
        assertTrue(older.cloudEnabled)

        val off = KettuJson.decodeFromJsonElement<HostSettings>(
            KettuJson.parseToJsonElement(baseSettingsJson(""""cloud": {"enabled": false}""")),
        )
        assertEquals(HostSettings.Cloud(enabled = false), off.cloud)
        assertFalse(off.cloudEnabled)

        val on = KettuJson.decodeFromJsonElement<HostSettings>(
            KettuJson.parseToJsonElement(baseSettingsJson(""""cloud": {"enabled": true}""")),
        )
        assertEquals(HostSettings.Cloud(enabled = true), on.cloud)
        assertTrue(on.cloudEnabled)

        // settings.changed broadcast preserves cloud state.
        val eventJson = KettuJson.parseToJsonElement(
            """{"type": "settings.changed", "settings": ${baseSettingsJson(""""cloud": {"enabled": false}""")}}""",
        ).jsonObject
        val event = HostAdminEvent.fromJson(eventJson) as? HostAdminEvent.SettingsChanged
        assertNotNull(event)
        assertFalse(event!!.settings.cloudEnabled)
    }

    @Test
    fun `decodes HostDetails computerUse support and sanitized ComputerUse settings`() {
        assertEquals(ComputerUseSupport.LOADING, ComputerUseSupport.from(null))
        val desktop = KettuJson.decodeFromJsonElement<HostDetails>(
            KettuJson.parseToJsonElement(
                """{"name":"Mac","version":"0.1.40","system":"macOS 15 (arm64)","sharing":true,"updates":true,"remoteSwitch":true,"remoteReset":true,"computerUse":true}""",
            ),
        )
        assertEquals(ComputerUseSupport.SUPPORTED, ComputerUseSupport.from(desktop))

        val daemon = KettuJson.decodeFromJsonElement<HostDetails>(
            KettuJson.parseToJsonElement(
                """{"name":"Box","version":"0.1.40","system":"Linux 6.8","sharing":false,"updates":false,"remoteSwitch":false,"remoteReset":true,"computerUse":false}""",
            ),
        )
        assertEquals(ComputerUseSupport.UNSUPPORTED, ComputerUseSupport.from(daemon))

        val older = KettuJson.decodeFromJsonElement<HostDetails>(
            KettuJson.parseToJsonElement(
                """{"name":"Old","version":"0.1.30","system":"macOS 15","sharing":true,"updates":true,"remoteSwitch":true,"remoteReset":true}""",
            ),
        )
        assertEquals(ComputerUseSupport.OLDER, ComputerUseSupport.from(older))

        // Invalid shortcut falls back to empty, duplicate or invalid apps are dropped.
        val settings = KettuJson.decodeFromJsonElement<HostSettings>(
            KettuJson.parseToJsonElement(
                baseSettingsJson(
                    """"computerUse": {
                      "enabled": true,
                      "pauseOnUse": false,
                      "stopShortcut": "Command+.",
                      "allowedApps": [
                        {"id": "com.apple.Notes", "name": "Notes"},
                        {"id": "com.apple.Notes", "name": "Notes Duplicate"},
                        {"id": "", "name": "Empty"},
                        {"id": "com.apple.TextEdit", "name": "TextEdit"}
                      ]
                    }""",
                ),
            ),
        )
        assertEquals(true, settings.computerUse?.enabled)
        assertEquals(false, settings.computerUse?.pauseOnUse)
        assertEquals("", settings.computerUse?.stopShortcut)
        assertEquals(
            listOf(
                HostSettings.ComputerUse.App("com.apple.Notes", "Notes"),
                HostSettings.ComputerUse.App("com.apple.TextEdit", "TextEdit"),
            ),
            settings.computerUse?.allowedApps,
        )
    }

    @Test
    fun `validates and formats ComputerUse stop shortcuts per host OS`() {
        assertTrue(ComputerUseShortcut.isValid(""))
        assertTrue(ComputerUseShortcut.isValid("Control+Alt+Command+."))
        assertTrue(ComputerUseShortcut.isValid("Control+Shift+F12"))
        assertFalse(ComputerUseShortcut.isValid("Command+."))
        assertFalse(ComputerUseShortcut.isValid("Control+Control+A"))
        assertFalse(ComputerUseShortcut.isValid("Control+Alt+Escape"))
        assertFalse(ComputerUseShortcut.isValid("Control+Alt+a"))
        assertFalse(ComputerUseShortcut.isValid("Control+Alt++"))

        assertEquals(listOf("⌃", "⌥", "⌘", "."), ComputerUseShortcut.keys("", DevicePlatform.HostOS.MACOS))
        assertEquals("⌃⌥⌘.", ComputerUseShortcut.displayText("", DevicePlatform.HostOS.MACOS))
        assertEquals(listOf("Ctrl", "Alt", "Shift", "."), ComputerUseShortcut.keys("", DevicePlatform.HostOS.WINDOWS))
        assertEquals("Ctrl+Alt+Shift+.", ComputerUseShortcut.displayText("", DevicePlatform.HostOS.LINUX))
        assertEquals(listOf("⌃", "⇧", "K"), ComputerUseShortcut.keys("Control+Shift+K", DevicePlatform.HostOS.MACOS))
        assertEquals(listOf("⌃", "⌥", "⌘", "."), ComputerUseShortcut.keys("invalid", DevicePlatform.HostOS.MACOS))
    }

    @Test
    fun `resolves platform display across macOS, Windows, and Linux and calls computer status RPC`() = runTest {
        val macPayload = KettuJson.parseToJsonElement(
            """{"driver":true,"accessibility":"granted","screenRecording":"not-determined"}""",
        )
        val channel = StubChannel(mapOf("computer.status" to macPayload))
        val client = HostClient(channel)
        val macStatus = client.computerStatus()
        assertEquals(listOf("computer.status"), channel.methods)
        assertEquals(true, macStatus.driver)
        assertEquals(
            ComputerUsePlatformDisplay.MacOSPermissions(
                accessibility = ComputerPermission.GRANTED,
                screenRecording = ComputerPermission.NOT_DETERMINED,
            ),
            ComputerUsePlatformDisplay.resolve(DevicePlatform.HostOS.MACOS, macStatus),
        )

        assertEquals(
            ComputerUsePlatformDisplay.Windows,
            ComputerUsePlatformDisplay.resolve(DevicePlatform.HostOS.WINDOWS, null),
        )
        assertEquals(
            ComputerUsePlatformDisplay.Linux(ComputerUsePlatformDisplay.LinuxDesktop.X11("XFCE")),
            ComputerUsePlatformDisplay.resolve(
                DevicePlatform.HostOS.LINUX,
                ComputerUseStatus(driver = true, sessionType = ComputerSessionType.X11, desktop = "XFCE"),
            ),
        )
        assertEquals(
            ComputerUsePlatformDisplay.Linux(ComputerUsePlatformDisplay.LinuxDesktop.WaylandGNOME("ubuntu:GNOME")),
            ComputerUsePlatformDisplay.resolve(
                DevicePlatform.HostOS.LINUX,
                ComputerUseStatus(driver = true, sessionType = ComputerSessionType.Wayland, desktop = "ubuntu:GNOME"),
            ),
        )
        assertEquals(
            ComputerUsePlatformDisplay.Linux(ComputerUsePlatformDisplay.LinuxDesktop.WaylandKDE("KDE")),
            ComputerUsePlatformDisplay.resolve(
                DevicePlatform.HostOS.LINUX,
                ComputerUseStatus(driver = true, sessionType = ComputerSessionType.Wayland, desktop = "KDE"),
            ),
        )
        assertEquals(
            ComputerUsePlatformDisplay.Linux(ComputerUsePlatformDisplay.LinuxDesktop.WaylandOther("Sway")),
            ComputerUsePlatformDisplay.resolve(
                DevicePlatform.HostOS.LINUX,
                ComputerUseStatus(driver = true, sessionType = ComputerSessionType.Wayland, desktop = "Sway"),
            ),
        )
        assertEquals(
            ComputerUsePlatformDisplay.Linux(ComputerUsePlatformDisplay.LinuxDesktop.None),
            ComputerUsePlatformDisplay.resolve(
                DevicePlatform.HostOS.LINUX,
                ComputerUseStatus(driver = true, sessionType = null, desktop = null),
            ),
        )
        assertEquals(
            ComputerUsePlatformDisplay.None,
            ComputerUsePlatformDisplay.resolve(DevicePlatform.HostOS.MACOS, null),
        )
    }
}
