package sh.kettu.android.system

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.settings.formatReportFailure
import sh.kettu.kit.account.AccountNetworkException
import sh.kettu.kit.account.AccountNotSignedInException
import sh.kettu.kit.account.AccountServiceException
import sh.kettu.kit.model.ReportNotBuiltException
import sh.kettu.kit.model.ReportNotSubmittedException
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Path
import java.util.zip.ZipInputStream

class DiagnosticBundleTest {

    private lateinit var savedLocale: String

    @BeforeEach
    fun setUp() {
        savedLocale = KettuStrings.currentLocale
        KettuStrings.currentLocale = "en"
    }

    @AfterEach
    fun tearDown() {
        KettuStrings.currentLocale = savedLocale
    }

    @Test
    fun `packDiagnosticBundle writes device json and starts with zip local file header when no logs exist`(@TempDir tempDir: Path) {
        val missingLog = File(tempDir.toFile(), "app.log")
        val missingCrash = File(tempDir.toFile(), "last_crash.txt")
        val facts = mapOf(
            "app" to "0.0.11 (11)",
            "system" to "Android 15 (API 35)",
            "model" to "Google Pixel 9",
        )

        val zip = packDiagnosticBundle(
            deviceFacts = facts,
            logFile = missingLog,
            crashFile = missingCrash,
            includeLog = true,
            includeCrash = false,
        )

        assertZipLocalHeader(zip)
        val entries = unzipEntries(zip)
        assertEquals(setOf("device.json"), entries.keys)
        val parsed = Json.parseToJsonElement(entries.getValue("device.json").toString(Charsets.UTF_8)).jsonObject
        assertEquals("0.0.11 (11)", parsed["app"]?.jsonPrimitive?.content)
        assertEquals("Android 15 (API 35)", parsed["system"]?.jsonPrimitive?.content)
        assertEquals("Google Pixel 9", parsed["model"]?.jsonPrimitive?.content)
    }

    @Test
    fun `packDiagnosticBundle respects includeLog and includeCrash toggles`(@TempDir tempDir: Path) {
        val logFile = File(tempDir.toFile(), "app.log").apply { writeText("12:00:00 [relay] connected\n") }
        val crashFile = File(tempDir.toFile(), "last_crash.txt").apply { writeText("java.lang.IllegalStateException\n") }
        val facts = mapOf("app" to "0.0.11 (11)", "system" to "Android 15", "model" to "Pixel")

        val factsOnly = packDiagnosticBundle(
            deviceFacts = facts,
            logFile = logFile,
            crashFile = crashFile,
            includeLog = false,
            includeCrash = false,
        )
        assertZipLocalHeader(factsOnly)
        assertEquals(setOf("device.json"), unzipEntries(factsOnly).keys)

        val logOnly = packDiagnosticBundle(
            deviceFacts = facts,
            logFile = logFile,
            crashFile = crashFile,
            includeLog = true,
            includeCrash = false,
        )
        assertZipLocalHeader(logOnly)
        val logOnlyEntries = unzipEntries(logOnly)
        assertEquals(setOf("device.json", "android.log"), logOnlyEntries.keys)
        assertEquals("12:00:00 [relay] connected\n", logOnlyEntries.getValue("android.log").toString(Charsets.UTF_8))

        val full = packDiagnosticBundle(
            deviceFacts = facts,
            logFile = logFile,
            crashFile = crashFile,
            includeLog = true,
            includeCrash = true,
        )
        assertZipLocalHeader(full)
        val fullEntries = unzipEntries(full)
        assertEquals(setOf("device.json", "android.log", "crash.txt"), fullEntries.keys)
        assertEquals("java.lang.IllegalStateException\n", fullEntries.getValue("crash.txt").toString(Charsets.UTF_8))
    }

    @Test
    fun `formatReportFailure maps account and host submission errors to localized copy`() {
        assertEquals(
            "Too many reports for now. Try again later.",
            formatReportFailure(AccountServiceException("rate_limited", "Slow down", 429)),
        )
        assertEquals(
            "The bundle is too large to send.",
            formatReportFailure(AccountServiceException("report_too_large", "Too big", 413)),
        )
        assertEquals(
            "The report wasn't sent. Try again.",
            formatReportFailure(AccountServiceException("invalid_request", "bad zip", 400)),
        )
        assertEquals(
            "Couldn't reach Kettu. Try again.",
            formatReportFailure(AccountNetworkException("timeout")),
        )
        assertEquals(
            "Sign in to Kettu under You to send a report from this device.",
            formatReportFailure(AccountNotSignedInException()),
        )
        val hostSignedOut = formatReportFailure(ReportNotSubmittedException("signed_out"), hostName = "Mac Studio")
        assertTrue(hostSignedOut.contains("Mac Studio"))
        assertFalse(hostSignedOut.contains("提交诊断报告失败"))

        val hostPackFailed = formatReportFailure(ReportNotBuiltException("too_large"), hostName = "Mac Studio")
        assertEquals("The bundle is too large. Pick a shorter range or fewer extras.", hostPackFailed)
    }

    private fun assertZipLocalHeader(bytes: ByteArray) {
        assertTrue(bytes.size >= 4, "ZIP archive must contain at least 4 bytes")
        assertEquals(0x50.toByte(), bytes[0], "Expected ZIP local file header byte 0 ('P')")
        assertEquals(0x4b.toByte(), bytes[1], "Expected ZIP local file header byte 1 ('K')")
        assertEquals(0x03.toByte(), bytes[2], "Expected ZIP local file header byte 2 (0x03)")
        assertEquals(0x04.toByte(), bytes[3], "Expected ZIP local file header byte 3 (0x04)")
    }

    private fun unzipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return entries
    }
}
