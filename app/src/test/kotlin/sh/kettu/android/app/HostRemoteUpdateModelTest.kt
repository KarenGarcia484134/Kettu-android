package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.hosts.formatUpdateBusySummary
import sh.kettu.android.ui.hosts.formatUpdateOutcomeHeadline
import sh.kettu.android.ui.hosts.formatWaitingForIdleDetail
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.str
import sh.kettu.kit.model.HostUpdateStatus
import sh.kettu.kit.model.HostUpdateTracker
import sh.kettu.kit.model.UpdateConfirmationAction
import sh.kettu.kit.remote.ChannelMessage
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.ConnectionState
import sh.kettu.kit.remote.KnownHost
import java.util.concurrent.atomic.AtomicLong

/**
 * 验证 HostModel 远程更新控制流、冲突对齐、跨断连重启表现、重连版本和解、实时徽标及中英文文案格式化。
 */
class HostRemoteUpdateModelTest {

    private val deviceA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

    private fun testKnownHost(): KnownHost = KnownHost(
        name = "Studio Win",
        publicKey = ByteArray(32) { (it + 7).toByte() },
        platform = "win32",
        version = "0.1.32",
    )

    private fun baseChannel(): FixtureChannel = FixtureChannel()
        .respond("sessions.list", JsonArray(emptyList()))
        .respond("projects.list", JsonArray(emptyList()))
        .respond("agents.list", JsonArray(emptyList()))
        .respond("agents.options", JsonArray(emptyList()))
        .respond("tasks.list", JsonArray(emptyList()))

    @Test
    fun `HostModel 串联下载、实时事件、冲突同步、重启预期断连与重连升级和解`() = runBlocking {
        val clock = AtomicLong(1_764_000_000_000L)
        var hostVersion = "0.1.32"
        var latestStatusJson = """
            {
              "state": { "kind": "available", "version": "0.1.33", "mode": "install" },
              "mode": "install",
              "readOnly": false,
              "current": "0.1.32",
              "phase": "available"
            }
        """.trimIndent()
        var confirmShouldConflict = false
        var restartShouldDropConnection = false

        val channel = baseChannel()
            .handle("host.info") {
                KettuJson.parseToJsonElement(
                    """
                    {
                      "name": "Studio Win",
                      "version": "$hostVersion",
                      "system": "Windows 11 (x64)",
                      "sharing": true,
                      "updates": true,
                      "remoteUpdateFlow": true,
                      "remoteSwitch": true,
                      "remoteReset": true
                    }
                    """.trimIndent(),
                )
            }
            .handle("updates.status") { KettuJson.parseToJsonElement(latestStatusJson) }
            .handle("updates.download") {
                latestStatusJson = """
                    {
                      "state": { "kind": "available", "version": "0.1.33", "mode": "install" },
                      "mode": "install",
                      "readOnly": false,
                      "current": "0.1.32",
                      "phase": "accepted",
                      "requestId": "req-1"
                    }
                """.trimIndent()
                KettuJson.parseToJsonElement(latestStatusJson)
            }
            .handle("updates.confirm") { params ->
                if (confirmShouldConflict) {
                    throw HostRpcException("conflict", "Confirmation already settled")
                }
                val action = params.str("action")
                if (action == "whenIdle") {
                    latestStatusJson = """
                        {
                          "state": { "kind": "ready", "version": "0.1.33" },
                          "mode": "install",
                          "readOnly": false,
                          "current": "0.1.32",
                          "phase": "waiting_for_idle",
                          "restartWhenIdle": { "sessions": 1, "terminals": 1 },
                          "requestId": "req-1",
                          "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" }
                        }
                    """.trimIndent()
                }
                KettuJson.parseToJsonElement(latestStatusJson)
            }
            .handle("updates.restart") {
                if (restartShouldDropConnection) {
                    throw HostRpcException("host_restarted", "Host shutting down for update")
                }
                latestStatusJson = """
                    {
                      "state": { "kind": "ready", "version": "0.1.33" },
                      "mode": "install",
                      "readOnly": false,
                      "current": "0.1.32",
                      "phase": "restarting",
                      "requestId": "req-1"
                    }
                """.trimIndent()
                KettuJson.parseToJsonElement(latestStatusJson)
            }

        val hostModel = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
            nowMs = { clock.get() },
            deviceIdOverride = deviceA,
        )
        try {
            yield()
            assertTrue(hostModel.state.value.supportsRemoteUpdateFlow)
            assertEquals(HostUpdateStatus.Phase.Available, hostModel.state.value.updateStatus?.effectivePhase)

            // 1. 点击下载 -> 主机同步返回 accepted
            val dlResult = hostModel.downloadUpdate()
            assertTrue(dlResult.isSuccess)
            assertEquals(HostUpdateStatus.Phase.Accepted, hostModel.state.value.updateStatus?.effectivePhase)
            assertEquals(HostUpdateBadge.Tone.Blue, hostModel.state.value.updateBadge()?.tone)

            // 2. 实时收到 updates.changed 进入 awaiting_confirmation
            channel.emitEvent(
                "updates.changed",
                KettuJson.parseToJsonElement(
                    """
                    {
                      "type": "updates.changed",
                      "status": {
                        "state": { "kind": "ready", "version": "0.1.33" },
                        "mode": "install",
                        "current": "0.1.32",
                        "phase": "awaiting_confirmation",
                        "requestId": "req-1",
                        "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" },
                        "confirmation": {
                          "requestId": "req-1",
                          "version": "0.1.33",
                          "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" },
                          "busy": { "sessions": 1, "waitableSessions": 1, "terminals": 1, "unsavedFiles": 0 },
                          "choices": ["now", "whenIdle", "cancel"],
                          "requestedAt": 1764000001000
                        }
                      }
                    }
                    """.trimIndent(),
                ),
            )
            yield()
            assertEquals(HostUpdateStatus.Phase.AwaitingConfirmation, hostModel.state.value.updateStatus?.effectivePhase)
            assertEquals(HostUpdateBadge.Tone.Fox, hostModel.state.value.updateBadge()?.tone)

            // 3. 提交确认选择 whenIdle -> 进入 waiting_for_idle
            val cfResult = hostModel.confirmUpdate("req-1", UpdateConfirmationAction.WHEN_IDLE)
            assertTrue(cfResult.isSuccess)
            assertEquals(HostUpdateStatus.Phase.WaitingForIdle, hostModel.state.value.updateStatus?.effectivePhase)
            assertEquals(2, hostModel.state.value.updateStatus?.restartWhenIdle?.total)

            // 4. 模拟另一端已抢答导致 updates.confirm 返回 conflict -> 静默刷新最新状态而不报错
            confirmShouldConflict = true
            latestStatusJson = """
                {
                  "state": { "kind": "ready", "version": "0.1.33" },
                  "mode": "install",
                  "current": "0.1.32",
                  "phase": "awaiting_host_confirmation",
                  "requestId": "req-1",
                  "hostConfirmation": {
                    "platform": "win32",
                    "kind": "windows_system",
                    "version": "0.1.33",
                    "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" },
                    "startedAt": 1764000005000
                  }
                }
            """.trimIndent()
            val conflictResult = hostModel.confirmUpdate("req-1", UpdateConfirmationAction.NOW)
            assertTrue(conflictResult.isSuccess)
            assertEquals(HostUpdateStatus.Phase.AwaitingHostConfirmation, hostModel.state.value.updateStatus?.effectivePhase)
            assertEquals(HostUpdateBadge.Tone.Fox, hostModel.state.value.updateBadge()?.tone)

            // 5. 触发立即重启时主机直接断开 -> 平滑进入重启跟踪，且断连态柔和呈现为重连中
            restartShouldDropConnection = true
            val rsResult = hostModel.restartToUpdate()
            assertTrue(rsResult.isSuccess)
            assertTrue(hostModel.state.value.isRestartingForUpdate)

            hostModel.handleChannelMessage(
                ChannelMessage.State(ConnectionState.Failed(reason = ClosingReason.STOPPING)),
            )
            val duringRestart = hostModel.state.value
            assertEquals(HostLinkVisual.Reconnecting, duringRestart.effectiveLinkVisual(clock.get()))
            assertTrue(duringRestart.updateRestartSession?.sawDisconnect == true)
            assertNotNull(duringRestart.displayNotice())
            assertTrue(RelayDisplay.formatHostReachShort(duringRestart).isNotBlank())
            assertTrue(RelayDisplay.formatHostReachLabel(duringRestart).isNotBlank())

            // 6. 重连后主机升级到 0.1.33 -> 重启会话结束并生成升级完成提示
            clock.addAndGet(30_000L)
            hostVersion = "0.1.33"
            latestStatusJson = """
                {
                  "state": { "kind": "idle", "checkedAt": null },
                  "mode": "install",
                  "current": "0.1.33",
                  "updatedFrom": "0.1.32",
                  "phase": "idle"
                }
            """.trimIndent()
            hostModel.handleChannelMessage(ChannelMessage.State(ConnectionState.Online))
            yield()

            val afterUpgrade = hostModel.state.value
            assertFalse(afterUpgrade.isRestartingForUpdate)
            assertEquals("0.1.33", afterUpgrade.effectiveVersion)
            assertEquals("0.1.32", afterUpgrade.completedUpdate?.fromVersion)
            assertEquals("0.1.33", afterUpgrade.completedUpdate?.toVersion)

            hostModel.dismissCompletedUpdate()
            assertNull(hostModel.state.value.completedUpdate)
        } finally {
            hostModel.stop()
        }
    }

    @Test
    fun `远程更新忙碌摘要、空闲等待与全部结果码在中英文下均清晰本地化且无裸占位符`() {
        val prev = KettuStrings.currentLocale
        try {
            val busyAll = HostUpdateStatus.BusySummary(sessions = 2, waitableSessions = 1, terminals = 1, unsavedFiles = 3)
            val waitBoth = HostUpdateStatus.RestartWhenIdle(sessions = 2, terminals = 1)
            val allCodes = listOf(
                HostUpdateStatus.Outcome.Code.UserCancelled,
                HostUpdateStatus.Outcome.Code.InitiatorDisconnected,
                HostUpdateStatus.Outcome.Code.PermissionRevoked,
                HostUpdateStatus.Outcome.Code.DownloadFailed,
                HostUpdateStatus.Outcome.Code.CheckFailed,
                HostUpdateStatus.Outcome.Code.MoveFailed,
                HostUpdateStatus.Outcome.Code.HostConfirmationCancelled,
                HostUpdateStatus.Outcome.Code.HostConfirmationFailed,
                HostUpdateStatus.Outcome.Code.InstallFailed,
                HostUpdateStatus.Outcome.Code.RestartFailed,
                HostUpdateStatus.Outcome.Code.Unsupported,
                HostUpdateStatus.Outcome.Code.Unknown("custom"),
            )

            KettuStrings.currentLocale = "en"
            val busyEn = formatUpdateBusySummary("Win-PC", busyAll)
            val waitEn = formatWaitingForIdleDetail(waitBoth)
            assertTrue(busyEn.contains("2 running sessions"))
            assertTrue(busyEn.contains("1 running terminal"))
            assertTrue(busyEn.contains("3 unsaved files"))
            assertFalse(busyEn.contains("%"))
            assertTrue(waitEn.contains("2 sessions"))
            assertTrue(waitEn.contains("1 terminal"))

            KettuStrings.currentLocale = "zh-CN"
            val busyZh = formatUpdateBusySummary("Win-PC", busyAll)
            val waitZh = formatWaitingForIdleDetail(waitBoth)
            assertNotEquals(busyEn, busyZh)
            assertNotEquals(waitEn, waitZh)
            assertFalse(busyZh.contains("%"))
            assertFalse(waitZh.contains("%"))

            for (code in allCodes) {
                val outcome = HostUpdateStatus.Outcome(
                    kind = if (code == HostUpdateStatus.Outcome.Code.UserCancelled) {
                        HostUpdateStatus.Outcome.Kind.Cancelled
                    } else {
                        HostUpdateStatus.Outcome.Kind.Failed
                    },
                    code = code,
                    by = HostUpdateStatus.Outcome.Source.Local,
                )
                KettuStrings.currentLocale = "en"
                val en = formatUpdateOutcomeHeadline("Win-PC", outcome)
                KettuStrings.currentLocale = "zh-CN"
                val zh = formatUpdateOutcomeHeadline("Win-PC", outcome)
                assertTrue(en.isNotBlank())
                assertTrue(zh.isNotBlank())
                assertNotEquals(en, zh, "Outcome code $code 缺少中文翻译")
                assertFalse(en.contains("%@"))
                assertFalse(zh.contains("%@"))
            }
        } finally {
            KettuStrings.currentLocale = prev
        }
    }
}
