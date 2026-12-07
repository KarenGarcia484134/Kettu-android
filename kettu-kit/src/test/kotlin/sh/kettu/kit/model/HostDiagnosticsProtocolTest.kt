package sh.kettu.kit.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.buildReport
import sh.kettu.kit.client.clearVerboseRecords
import sh.kettu.kit.client.diagnosticsStatus
import sh.kettu.kit.client.restartNormally
import sh.kettu.kit.client.startDiagnosticsRecording
import sh.kettu.kit.client.stopDiagnosticsRecording
import sh.kettu.kit.client.updateHostSettings
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import java.util.Base64

class HostDiagnosticsProtocolTest {

    private class RecordingChannel(private val results: Map<String, JsonElement>) : HostChannel {
        val requests = mutableListOf<Pair<String, JsonObject>>()
        override val events: Flow<HostEvent> = emptyFlow()
        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            requests.add(method to params)
            return results[method] ?: JsonNull
        }
    }

    private val desktopDiagnosticsJson = """
        {
          "recording": {"startedAt": 1762000000000, "endsAt": 1762001800000},
          "debug": {
            "on": true,
            "cdp": 9222,
            "inspectors": [
              {"name": "main", "url": "ws://127.0.0.1:9229/main"},
              {"name": "agent-host", "url": "ws://127.0.0.1:9230/agent"}
            ],
            "file": "/Users/studio/Library/Logs/Kettu/debug-ports.json"
          },
          "canRecord": true,
          "canClearVerbose": true,
          "canRestartNormally": true
        }
    """.trimIndent()

    @Test
    fun `decodes HostDetails diagnostics and logsPath with graceful fallback`() {
        val newer = KettuJson.decodeFromJsonElement<HostDetails>(
            KettuJson.parseToJsonElement(
                """{"name":"Kettu","version":"0.1.34","system":"macOS 15 (arm64)","sharing":true,"updates":true,"remoteSwitch":true,"remoteReset":true,"logsPath":"/Users/studio/Library/Logs/Kettu","diagnostics":true}""",
            ),
        )
        assertEquals(true, newer.diagnostics)
        assertEquals("/Users/studio/Library/Logs/Kettu", newer.logsPath)

        val older = KettuJson.decodeFromJsonElement<HostDetails>(
            KettuJson.parseToJsonElement(
                """{"name":"Kettu","version":"0.1.30","system":"macOS 15 (arm64)","sharing":true,"updates":true,"remoteSwitch":true,"remoteReset":true}""",
            ),
        )
        assertNull(older.diagnostics)
        assertNull(older.logsPath)
    }

    @Test
    fun `computes verbose window activity, remaining hours, and settings patch`() = runTest {
        val now = 1_762_000_000_000.0
        val hour = 60.0 * 60.0 * 1000.0

        assertFalse(HostSettings.Diagnostics(null).isVerboseActive(now))
        assertNull(HostSettings.Diagnostics(null).verboseHoursLeft(now))
        assertFalse(HostSettings.Diagnostics(now).isVerboseActive(now))
        assertTrue(HostSettings.Diagnostics(now + 1_000.0).isVerboseActive(now))
        assertEquals(1, HostSettings.Diagnostics(now + 1_000.0).verboseHoursLeft(now))
        assertEquals(3, HostSettings.Diagnostics(now + 2.1 * hour).verboseHoursLeft(now))
        assertEquals(24, HostSettings.Diagnostics(now + HostSettings.Diagnostics.VERBOSE_DURATION_MS).verboseHoursLeft(now))
        assertFalse(HostSettings.Diagnostics(Double.NaN).isVerboseActive(now))

        val settingsResp = KettuJson.parseToJsonElement(
            """{"general":{"sessionTitles":true},"remote":{"enabled":true},"diagnostics":{"verboseUntil":1762086400000}}""",
        )
        val channel = RecordingChannel(mapOf("settings.update" to settingsResp))
        val client = HostClient(channel)
        client.updateHostSettings(HostSettingsPatch().verboseUntil(1_762_086_400_000.4))
        client.updateHostSettings(HostSettingsPatch().verboseUntil(null))

        assertEquals(
            KettuJson.parseToJsonElement("""{"patch":{"diagnostics":{"verboseUntil":1762086400000}}}"""),
            channel.requests[0].second,
        )
        assertEquals(
            KettuJson.parseToJsonElement("""{"patch":{"diagnostics":{"verboseUntil":null}}}"""),
            channel.requests[1].second,
        )
    }

    @Test
    fun `decodes HostDiagnosticsStatus variants, round-trips JSON, and handles events`() {
        val desktop = KettuJson.decodeFromJsonElement<HostDiagnosticsStatus>(
            KettuJson.parseToJsonElement(desktopDiagnosticsJson),
        )
        assertEquals(ReportRecording(1_762_000_000_000.0, 1_762_001_800_000.0), desktop.recording)
        assertTrue(desktop.debug.on)
        assertEquals(HostDebugStatus.CDP.Port(9222), desktop.debug.cdp)
        assertEquals("127.0.0.1:9222", desktop.debug.cdpAddress)
        assertEquals(listOf("main", "agent-host"), desktop.debug.inspectors.map { it.name })
        assertTrue(desktop.canRecord && desktop.canClearVerbose && desktop.canRestartNormally)
        assertTrue(desktop.showsCDP && desktop.showsDebugPorts)

        val roundTripped = KettuJson.decodeFromJsonElement<HostDiagnosticsStatus>(KettuJson.encodeToJsonElement(desktop))
        assertEquals(desktop, roundTripped)

        val pipe = KettuJson.decodeFromJsonElement<HostDebugStatus>(
            KettuJson.parseToJsonElement("""{"on":true,"cdp":"pipe","inspectors":[],"file":null}"""),
        )
        assertEquals(HostDebugStatus.CDP.Pipe, pipe.cdp)
        assertNull(pipe.cdpAddress)

        val failed = KettuJson.decodeFromJsonElement<HostDebugStatus>(
            KettuJson.parseToJsonElement("""{"on":true,"cdp":"failed","inspectors":[],"file":null}"""),
        )
        assertEquals(HostDebugStatus.CDP.Failed, failed.cdp)

        val unknown = KettuJson.decodeFromJsonElement<HostDebugStatus>(
            KettuJson.parseToJsonElement("""{"on":true,"cdp":"future","inspectors":[],"file":null}"""),
        )
        assertNull(unknown.cdp)

        // Event decoding & malformed rejection.
        val validEvent = HostAdminEvent.fromJson(
            KettuJson.parseToJsonElement("""{"type":"diagnostics.changed","status":$desktopDiagnosticsJson}""").jsonObject,
        )
        assertEquals(HostAdminEvent.DiagnosticsChanged(desktop), validEvent)
        assertNull(
            HostAdminEvent.fromJson(
                KettuJson.parseToJsonElement("""{"type":"diagnostics.changed","status":{}}""").jsonObject,
            ),
        )
        assertNull(
            HostAdminEvent.fromJson(
                KettuJson.parseToJsonElement("""{"type":"diagnostics.changed"}""").jsonObject,
            ),
        )
    }

    @Test
    fun `calls all five diagnostics RPCs and builds report with recorded span range`() = runTest {
        val stoppedStatus = """
            {"recording":null,"debug":{"on":false,"cdp":null,"inspectors":[],"file":null},"canRecord":true,"canClearVerbose":true,"canRestartNormally":true}
        """.trimIndent()
        val zipBase64 = Base64.getEncoder().encodeToString("PK".toByteArray())
        val channel = RecordingChannel(
            mapOf(
                "diagnostics.status" to KettuJson.parseToJsonElement(desktopDiagnosticsJson),
                "diagnostics.startRecording" to KettuJson.parseToJsonElement(desktopDiagnosticsJson),
                "diagnostics.stopRecording" to KettuJson.parseToJsonElement(
                    """{"status":$stoppedStatus,"span":{"from":1762000000000,"to":1762000045000}}""",
                ),
                "diagnostics.clearVerbose" to JsonNull,
                "diagnostics.restartNormally" to JsonNull,
                "host.report" to KettuJson.parseToJsonElement(
                    """{"ok":true,"zip":"$zipBase64","files":[{"path":"logs/verbose.log","size":256}],"size":2,"ref":"r-span"}""",
                ),
            ),
        )
        val client = HostClient(channel)

        assertEquals(HostDebugStatus.CDP.Port(9222), client.diagnosticsStatus().debug.cdp)
        assertNotNull(client.startDiagnosticsRecording().recording)
        val stopped = client.stopDiagnosticsRecording()
        assertNull(stopped.status.recording)
        assertEquals(RecordedSpan(1_762_000_000_000.0, 1_762_000_045_000.0), stopped.span)
        client.clearVerboseRecords()
        client.restartNormally()

        assertEquals(
            listOf(
                "diagnostics.status",
                "diagnostics.startRecording",
                "diagnostics.stopRecording",
                "diagnostics.clearVerbose",
                "diagnostics.restartNormally",
            ),
            channel.requests.map { it.first },
        )

        val report = client.buildReport(
            description = "Reproduced freeze",
            range = ReportRange.Span(from = 1_762_000_000_000.0, to = 1_762_000_045_000.0),
            extras = listOf(ReportExtra.VERBOSE),
        )
        assertEquals("r-span", report.ref)
        assertEquals(
            KettuJson.parseToJsonElement(
                """{"request":{"description":"Reproduced freeze","range":{"kind":"span","from":1762000000000,"to":1762000045000},"extras":["verbose"],"context":null}}""",
            ),
            channel.requests.last().second,
        )
    }

    @Test
    fun `formats recording elapsed time safely`() {
        val recording = ReportRecording(startedAt = 100_000.0, endsAt = 1_900_000.0)
        assertEquals("0:00", recording.elapsedText(90_000.0))
        assertEquals("0:00", recording.elapsedText(100_000.0))
        assertEquals("0:05", recording.elapsedText(105_900.0))
        assertEquals("1:05", recording.elapsedText(165_000.0))
        assertEquals("30:00", recording.elapsedText(1_900_000.0))
    }
}
