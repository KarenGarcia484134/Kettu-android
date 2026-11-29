package sh.kettu.android.ui.requests

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.model.ProblemReportEntry
import sh.kettu.kit.model.ReportContext
import sh.kettu.kit.model.ReportExtra
import sh.kettu.kit.model.ReportNotBuiltException
import sh.kettu.kit.model.ReportNotSubmittedException
import sh.kettu.kit.model.ReportRange
import sh.kettu.kit.model.SubmittedReport
import java.util.Base64

class ProblemReportActionsTest {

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
    fun `saveOnly is true in Local mode, when host cloud is disabled, or when host is not signed in`() {
        // Local mode forces Save locally even if the host is signed in and cloud is enabled.
        assertTrue(problemReportSaveOnly(localMode = true, hostCloudEnabled = true, hostAccountId = "acc-1"))
        assertEquals(
            ProblemReportPrimaryAction.SAVE_LOCALLY,
            problemReportPrimaryAction(localMode = true, hostCloudEnabled = true, hostAccountId = "acc-1"),
        )

        // Host with cloud disabled cannot send to Kettu cloud.
        assertTrue(problemReportSaveOnly(localMode = false, hostCloudEnabled = false, hostAccountId = "acc-1"))
        assertEquals(
            ProblemReportPrimaryAction.SAVE_LOCALLY,
            problemReportPrimaryAction(localMode = false, hostCloudEnabled = false, hostAccountId = "acc-1"),
        )

        // Computer not signed in to a Kettu cloud account can only save locally.
        assertTrue(problemReportSaveOnly(localMode = false, hostCloudEnabled = true, hostAccountId = null))
        assertTrue(problemReportSaveOnly(localMode = false, hostCloudEnabled = true, hostAccountId = "   "))
        assertEquals(
            ProblemReportPrimaryAction.SAVE_LOCALLY,
            problemReportPrimaryAction(localMode = false, hostCloudEnabled = true, hostAccountId = null),
        )

        // Cloud submission is offered only when Local mode is off and the host is signed in with cloud enabled.
        assertFalse(problemReportSaveOnly(localMode = false, hostCloudEnabled = true, hostAccountId = "acc-1"))
        assertEquals(
            ProblemReportPrimaryAction.SEND_TO_KETTU,
            problemReportPrimaryAction(localMode = false, hostCloudEnabled = true, hostAccountId = "acc-1"),
        )
    }

    @Test
    fun `createProblemReportDraft combines title and details and preserves session context`() {
        val entry = ProblemReportEntry(
            id = "rpt-entry-1",
            title = "Relay handshake stalled",
            details = "Timed out after 15 seconds while opening the session.",
            error = "Error: ETIMEDOUT",
        )

        val draft = createProblemReportDraft(
            sessionId = "sess-42",
            agentId = "claude-code",
            entry = entry,
        )

        assertEquals("rpt-entry-1", draft.entryId)
        assertEquals("sess-42", draft.sessionId)
        assertEquals(
            "Relay handshake stalled\n\nTimed out after 15 seconds while opening the session.",
            draft.description,
        )
        assertEquals(
            ReportContext(sessionId = "sess-42", agentId = "claude-code", error = "Error: ETIMEDOUT"),
            draft.context,
        )
    }

    @Test
    fun `problemReportDraftDescription handles blank title or details without stray newlines`() {
        val titleOnly = ProblemReportEntry(id = "e1", title = "Crash on startup", details = "   ")
        val detailsOnly = ProblemReportEntry(id = "e2", title = "", details = "Logs show OOM")

        assertEquals("Crash on startup", problemReportDraftDescription(titleOnly))
        assertEquals("Logs show OOM", problemReportDraftDescription(detailsOnly))
    }

    @Test
    fun `sendDraftedProblemReport packs edited description, submits, and answers entry with report id`() = runBlocking {
        val zipBase64 = Base64.getEncoder().encodeToString(byteArrayOf(0x50, 0x4B, 0x03, 0x04))
        val channel = FixtureChannel()
            .respondJson(
                "host.report",
                """
                {
                  "ok": true,
                  "ref": "bundle-99",
                  "size": 4,
                  "files": [{ "path": "host.log", "size": 4 }],
                  "zip": "$zipBase64"
                }
                """.trimIndent(),
            )
            .respondJson(
                "host.submitReport",
                """
                {
                  "ok": true,
                  "id": "KR-7F3K2Q",
                  "version": "0.1.25",
                  "system": "macOS 15.4"
                }
                """.trimIndent(),
            )
            .respondOk("sessions.answerReport")

        val submitted = sendDraftedProblemReport(
            client = HostClient(channel),
            sessionId = "sess-1",
            entryId = "entry-7",
            description = "  Edited title\n\nEdited details before sending.  ",
            range = ReportRange.TODAY,
            extras = listOf(ReportExtra.TITLES, ReportExtra.VERBOSE),
            context = ReportContext(sessionId = "sess-1", agentId = "codex", error = "exit 1"),
        )

        assertEquals("KR-7F3K2Q", submitted.id)
        assertEquals(listOf("host.report", "host.submitReport", "sessions.answerReport"), channel.recorded.map { it.method })

        val reportReq = channel.recorded[0].params["request"]!!.jsonObject
        assertEquals("Edited title\n\nEdited details before sending.", reportReq["description"]!!.jsonPrimitive.content)
        assertEquals("today", reportReq["range"]!!.jsonObject["kind"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("titles", "verbose"),
            reportReq["extras"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("codex", reportReq["context"]!!.jsonObject["agentId"]!!.jsonPrimitive.content)

        val submitParams = channel.recorded[1].params
        assertEquals("bundle-99", submitParams["ref"]!!.jsonPrimitive.content)

        val answerParams = channel.recorded[2].params
        assertEquals("sess-1", answerParams["sessionId"]!!.jsonPrimitive.content)
        assertEquals("entry-7", answerParams["entryId"]!!.jsonPrimitive.content)
        assertEquals("sent", answerParams["outcome"]!!.jsonObject["kind"]!!.jsonPrimitive.content)
        assertEquals("KR-7F3K2Q", answerParams["outcome"]!!.jsonObject["reportId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `sendDraftedProblemReport does not mark sent when host is signed out`() = runBlocking {
        val zipBase64 = Base64.getEncoder().encodeToString(byteArrayOf(0x50, 0x4B, 0x03, 0x04))
        val channel = FixtureChannel()
            .respondJson(
                "host.report",
                """{ "ok": true, "ref": "bundle-1", "size": 4, "files": [], "zip": "$zipBase64" }""",
            )
            .respondJson("host.submitReport", """{ "ok": false, "reason": "signed_out" }""")

        val err = assertThrows(ReportNotSubmittedException::class.java) {
            runBlocking {
                sendDraftedProblemReport(
                    client = HostClient(channel),
                    sessionId = "sess-1",
                    entryId = "entry-7",
                    description = "Draft",
                )
            }
        }
        assertTrue(isReportSignedOutError(err))
        assertEquals(listOf("host.report", "host.submitReport"), channel.recorded.map { it.method })
    }

    @Test
    fun `markProblemReportSaved sends saved outcome and ignores already answered not_found`() = runBlocking {
        val okChannel = FixtureChannel().respondOk("sessions.answerReport")
        markProblemReportSaved(HostClient(okChannel), "sess-1", "entry-2")
        val params = okChannel.recorded.single().params
        assertEquals("saved", params["outcome"]!!.jsonObject["kind"]!!.jsonPrimitive.content)

        val alreadyAnswered = FixtureChannel().fail("sessions.answerReport", "not_found", "already answered")
        markProblemReportSaved(HostClient(alreadyAnswered), "sess-1", "entry-2")
        assertEquals(1, alreadyAnswered.recorded.size)
    }

    @Test
    fun `formatProblemReportFailure returns clear messages in English and Chinese`() {
        assertEquals(
            "Studio isn't signed in to a Kettu account. Share the file instead.",
            formatProblemReportFailure(ReportNotSubmittedException("signed_out"), "Studio"),
        )
        assertEquals(
            "The bundle is too large. Pick a shorter range or fewer extras.",
            formatProblemReportFailure(ReportNotBuiltException("too_large"), "Studio"),
        )
        assertEquals(
            "Studio couldn't pack its logs.",
            formatProblemReportFailure(ReportNotBuiltException("failed"), "Studio"),
        )
        assertEquals(
            "Studio isn't connected. Try again once it's back.",
            formatProblemReportFailure(HostRpcException("offline", "offline"), "Studio"),
        )

        KettuStrings.currentLocale = "zh-CN"
        assertEquals("修改…", KettuStrings.t("Edit…"))
        assertEquals("不提交", KettuStrings.t("Don't send"))
        assertEquals("发送给 Kettu", KettuStrings.t("Send to Kettu"))
        assertEquals("存到本地", KettuStrings.t("Save locally"))
        assertEquals("正在发送…", KettuStrings.t("Sending…"))
        assertEquals(
            "Studio 没有登录 Kettu 账号。改为分享文件。",
            formatProblemReportFailure(ReportNotSubmittedException("signed_out"), "Studio"),
        )
    }

    @Test
    fun `buildProblemReportIssueUrl encodes report metadata for GitHub bug template`() {
        val url = buildProblemReportIssueUrl(
            SubmittedReport(id = "KR-7F3K2Q", version = "0.1.25", system = "macOS 15.4"),
        )
        assertTrue(url.startsWith("https://github.com/KettuAI/Kettu/issues/new?template=bug.yml"))
        assertTrue(url.contains("version=0.1.25"))
        assertTrue(url.contains("os=macOS+15.4"))
        assertTrue(url.contains("logs=Problem+report+KR-7F3K2Q"))
    }
}
