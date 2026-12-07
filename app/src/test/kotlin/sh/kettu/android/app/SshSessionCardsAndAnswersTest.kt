package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.android.ui.common.isRejectRequestDecision
import sh.kettu.android.ui.session.humanizeToolTitle
import sh.kettu.android.ui.session.isSshCanaryFailed
import sh.kettu.android.ui.session.normalizeSshLeaseDuration
import sh.kettu.android.ui.session.sshAccessHeadline
import sh.kettu.android.ui.session.sshExecHeadline
import sh.kettu.android.ui.session.sshRolloutHeadline
import sh.kettu.android.ui.session.toolTargetSummary
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.bool
import sh.kettu.kit.core.int
import sh.kettu.kit.core.str
import sh.kettu.kit.model.DeviceCache
import sh.kettu.kit.model.SshAccessEntry
import sh.kettu.kit.model.SshAccessLevel
import sh.kettu.kit.model.SshEntryTarget
import sh.kettu.kit.model.SshExecEntry
import sh.kettu.kit.model.SshExecNodeOutcome
import sh.kettu.kit.model.SshExecNodeStatus
import sh.kettu.kit.model.SshExecPhase
import sh.kettu.kit.model.SshServerTier
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.ToolEntry
import sh.kettu.kit.remote.KnownHost
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 验证普通会话托管 SSH 在 App 层的 RequestAnswers 路由、HostModel 实时租约同步与撤销、
 * 辅助展示函数及 4 个内置 SSH MCP 工具的双语标题与摘要映射。
 */
class SshSessionCardsAndAnswersTest {

    private val previousLocale = KettuStrings.currentLocale

    @AfterEach
    fun restoreLocale() {
        KettuStrings.currentLocale = previousLocale
    }

    private class FakeChannel(
        private val handler: suspend (String, JsonObject) -> JsonElement?,
    ) : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        val recorded = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        override val events: Flow<HostEvent> = _events

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            recorded.add(method to params)
            return handler(method, params)
        }

        suspend fun emitEvent(rawJson: String) {
            val payload = KettuJson.parseToJsonElement(rawJson)
            val name = (payload as? JsonObject)?.str("type") ?: "event"
            _events.emit(HostEvent(name = name, payload = payload))
        }
    }

    private fun testHost(): KnownHost = KnownHost(
        name = "Studio Mac",
        publicKey = ByteArray(32) { (it + 3).toByte() },
        platform = "darwin",
        version = "0.1.54",
    )

    @Test
    fun `RequestAnswers 正确路由 SshAccess、SshExec 与 SshRollout 并隔离同条目两阶段 answerKey`() = runBlocking {
        val channel = FixtureChannel()
            .respondOk("sessions.answerSshAccess")
            .respondOk("sessions.answerSshExec")
            .respondOk("sessions.answerSshRollout")
        val client = HostClient(channel)

        // 1. SshAccess：allow / allow_readonly 均需审批权限且携带时长；deny 不带时长
        val accessReq = ThreadRequest.SshAccess(
            SshAccessEntry(
                id = "e-acc",
                targets = listOf(SshEntryTarget("s1", "prod-1", "ops@10.0.0.1:22", SshServerTier.PRODUCTION)),
                requestedLevel = SshAccessLevel.EXEC,
                reason = "排查服务",
            ),
        )
        assertTrue(answerAllows(accessReq, "allow", emptyMap()))
        assertTrue(answerAllows(accessReq, "allow_readonly", emptyMap()))
        assertFalse(answerAllows(accessReq, "deny", emptyMap()))

        answerCall("sid-1", accessReq, "allow_readonly", mapOf("durationMinutes" to 15))!!.invoke(client)
        assertEquals("sessions.answerSshAccess", channel.lastRequest?.method)
        assertEquals("allow_readonly", channel.lastRequest?.params?.str("decision"))
        assertEquals(15, channel.lastRequest?.params?.int("durationMinutes"))

        answerCall("sid-1", accessReq, "deny", mapOf("durationMinutes" to 30))!!.invoke(client)
        assertEquals("deny", channel.lastRequest?.params?.str("decision"))
        assertFalse(channel.lastRequest?.params?.containsKey("durationMinutes") == true)

        // 2. 同一个 ssh_exec 条目的 exec 阶段与 rollout 阶段必须拥有不同 answerKey
        val execEntry = SshExecEntry(
            id = "e-exec",
            targets = listOf(
                SshEntryTarget("s1", "web-1", "ops@10.0.0.1:22"),
                SshEntryTarget("s2", "web-2", "ops@10.0.0.2:22"),
            ),
            command = "systemctl reload nginx",
            phase = SshExecPhase.PENDING_EXEC,
        )
        val execReq = ThreadRequest.SshExec(execEntry)
        val rolloutReq = ThreadRequest.SshRollout(execEntry.copy(phase = SshExecPhase.PENDING_ROLLOUT))
        assertNotEquals(execReq.answerKey, rolloutReq.answerKey)

        // 回答第一阶段后隐藏集合不得误伤第二阶段
        val afterFirst = SessionAnswers(hidden = setOf(execReq.answerKey))
        assertTrue(afterFirst.hides(execReq))
        assertFalse(afterFirst.hides(rolloutReq))

        // 3. SshExec 路由与参数校验
        assertTrue(answerAllows(execReq, "run", emptyMap()))
        assertFalse(answerAllows(execReq, "deny", emptyMap()))
        val execCall = answerCall(
            "sid-1",
            execReq,
            "run",
            mapOf("canary" to true, "canaryAlias" to "web-1"),
        )
        assertNotNull(execCall)
        execCall!!.invoke(client)
        assertEquals("sessions.answerSshExec", channel.lastRequest?.method)
        assertEquals("run", channel.lastRequest?.params?.str("decision"))
        assertEquals(true, channel.lastRequest?.params?.bool("canary"))
        assertEquals("web-1", channel.lastRequest?.params?.str("canaryAlias"))

        answerCall("sid-1", execReq, "deny", mapOf("canary" to true, "canaryAlias" to "web-1"))!!.invoke(client)
        assertEquals("deny", channel.lastRequest?.params?.str("decision"))
        assertFalse(channel.lastRequest?.params?.containsKey("canary") == true)
        assertFalse(channel.lastRequest?.params?.containsKey("canaryAlias") == true)

        // 4. SshRollout 路由与拒绝对话触感校验
        assertTrue(answerAllows(rolloutReq, "continue", emptyMap()))
        assertFalse(answerAllows(rolloutReq, "stop", emptyMap()))
        assertTrue(isRejectRequestDecision("stop"))
        answerCall("sid-1", rolloutReq, "stop", emptyMap())!!.invoke(client)
        assertEquals("sessions.answerSshRollout", channel.lastRequest?.method)
        assertEquals("stop", channel.lastRequest?.params?.str("decision"))
    }

    @Test
    fun `HostModel 实时接收 ssh leases 事件、按会话拉取并支持乐观撤销租约`(@TempDir tempDir: File) = runBlocking<Unit> {
        val channel = FakeChannel { method, _ ->
            when (method) {
                "ssh.listLeases" -> KettuJson.parseToJsonElement(
                    """[
                      {"id":"lease-s1","sessionId":"s1","agentName":"Claude","serverIds":["srv-1"],"serverAliases":["prod-1"],"tier":"production","level":"exec","createdAt":100,"expiresAt":900,"approvedByDevice":"Phone"}
                    ]""",
                )
                "ssh.revokeLease" -> KettuJson.parseToJsonElement("""{"revoked":1}""")
                else -> JsonNull
            }
        }

        val host = HostModel(
            knownHost = testHost(),
            channel = channel,
            deviceCache = DeviceCache(folder = tempDir, delayMillis = 10L),
            dispatcher = Dispatchers.Unconfined,
        )

        // 实时事件推送 2 条跨会话租约
        channel.emitEvent(
            """{"type":"ssh.leases","leases":[
              {"id":"lease-old","sessionId":"s1","agentName":"Claude","serverIds":["srv-1"],"serverAliases":["prod-1"],"tier":"production","level":"read","createdAt":50,"expiresAt":null,"approvedByDevice":"Mac"},
              {"id":"lease-other","sessionId":"s2","agentName":"Codex","serverIds":["srv-2"],"serverAliases":["dev-1"],"tier":"standard","level":"read","createdAt":60,"expiresAt":null,"approvedByDevice":"Mac"}
            ]}""",
        )
        yield()
        assertEquals(setOf("lease-old", "lease-other"), host.state.value.activeSshLeaseIds)

        // 按 s1 刷新租约：替换 s1 租约且保留 s2 租约
        val fetched = host.refreshSshLeases(sessionId = "s1").getOrThrow()
        assertEquals(listOf("lease-s1"), fetched.map { it.id })
        assertEquals(setOf("lease-s1", "lease-other"), host.state.value.activeSshLeaseIds)

        // 撤销 lease-s1：乐观从活跃集合移除
        val revoked = host.revokeSshLease(leaseId = "lease-s1").getOrThrow()
        assertEquals(1, revoked)
        assertEquals(setOf("lease-other"), host.state.value.activeSshLeaseIds)

        host.stop()
    }

    @Test
    fun `内置四个 SSH MCP 工具正确映射中英文标题与参数摘要`() {
        val listTool = ToolEntry(
            id = "t1",
            title = "mcp__kettu__ssh_list_servers",
            rawInput = """{"group":"prod","query":"nginx"}""",
        )
        val accessTool = ToolEntry(
            id = "t2",
            title = "kettu:ssh_request_access",
            rawInput = """{"servers":["prod-web-1","prod-web-2"],"level":"exec"}""",
        )
        val readTool = ToolEntry(
            id = "t3",
            title = "mcp__kettu__call_kettu_tool",
            rawInput = """{"tool":"ssh_read_file","arguments":{"server":"prod-1","path":"/etc/nginx/nginx.conf"}}""",
        )
        val execTool = ToolEntry(
            id = "t4",
            title = "mcp_kettu_ssh_exec",
            rawInput = """{"servers":["prod-1"],"command":"systemctl status nginx"}""",
        )

        // 英文环境校验
        KettuStrings.currentLocale = "en"
        assertEquals("List managed SSH servers", humanizeToolTitle(listTool))
        assertEquals("prod", toolTargetSummary(listTool, ""))
        assertEquals("Request SSH access", humanizeToolTitle(accessTool))
        assertEquals("prod-web-1, prod-web-2", toolTargetSummary(accessTool, ""))
        assertEquals("Read remote SSH file", humanizeToolTitle(readTool))
        assertEquals("/etc/nginx/nginx.conf", toolTargetSummary(readTool, ""))
        assertEquals("Run SSH command", humanizeToolTitle(execTool))
        assertEquals("systemctl status nginx", toolTargetSummary(execTool, ""))

        // 简体中文环境校验（与桌面端 zh-CN/session.json 一致）
        KettuStrings.currentLocale = "zh-CN"
        assertEquals("列出托管 SSH 服务器", humanizeToolTitle(listTool))
        assertEquals("申请 SSH 访问授权", humanizeToolTitle(accessTool))
        assertEquals("读取远程 SSH 文件", humanizeToolTitle(readTool))
        assertEquals("执行 SSH 命令", humanizeToolTitle(execTool))
    }

    @Test
    fun `SSH 卡片辅助判断与双语标题行为正确`() {
        assertEquals(15, normalizeSshLeaseDuration(15))
        assertEquals(30, normalizeSshLeaseDuration(30))
        assertEquals(0, normalizeSshLeaseDuration(0))
        assertEquals(30, normalizeSshLeaseDuration(45))

        assertTrue(isSshCanaryFailed(null))
        assertTrue(isSshCanaryFailed(SshExecNodeOutcome(status = SshExecNodeStatus.FAILED, exitCode = 1)))
        assertTrue(isSshCanaryFailed(SshExecNodeOutcome(status = SshExecNodeStatus.OK, exitCode = 2)))
        assertFalse(isSshCanaryFailed(SshExecNodeOutcome(status = SshExecNodeStatus.OK, exitCode = 0)))

        KettuStrings.currentLocale = "zh-CN"
        val accessEntry = SshAccessEntry(
            id = "a1",
            targets = listOf(SshEntryTarget("s1", "prod-1", "ops@10.0.0.1:22")),
        )
        assertEquals("SSH 访问 · prod-1", sshAccessHeadline(accessEntry))

        val execEntry = SshExecEntry(
            id = "x1",
            targets = listOf(
                SshEntryTarget("s1", "prod-1", "ops@10.0.0.1:22"),
                SshEntryTarget("s2", "prod-2", "ops@10.0.0.2:22"),
            ),
            canaryTargetAlias = "prod-1",
            canaryResult = SshExecNodeOutcome(alias = "prod-1", status = SshExecNodeStatus.FAILED, exitCode = 1),
        )
        assertEquals("在 2 台服务器执行 SSH 命令", sshExecHeadline(execEntry))
        assertEquals("prod-1 试跑失败", sshRolloutHeadline(execEntry))
    }
}
