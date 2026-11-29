package sh.kettu.kit.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.cancelUpdate
import sh.kettu.kit.client.confirmUpdate
import sh.kettu.kit.client.downloadUpdate
import sh.kettu.kit.client.restartToUpdate
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.str

/**
 * 远程更新全生命周期协议解码、RPC 请求与纯 Kotlin 状态机和解测试，
 * 严格对齐桌面端 `src/shared/updates.ts` 与 `src/main/host-admin.ts`。
 */
class RemoteUpdateTest {

    private val deviceA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    private val deviceB = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

    private fun decodeStatus(rawJson: String): HostUpdateStatus =
        ModelJson.decodeFromJsonElement(KettuJson.parseToJsonElement(rawJson))

    @Test
    fun `解码新版主机完整更新生命周期与 HostDetails 能力标记`() {
        val details = ModelJson.decodeFromJsonElement<HostDetails>(
            KettuJson.parseToJsonElement(
                """
                {
                  "name": "Win-PC",
                  "version": "0.1.32",
                  "system": "Windows 11 (x64)",
                  "sharing": true,
                  "updates": true,
                  "remoteUpdateFlow": true,
                  "remoteSwitch": true,
                  "remoteReset": true
                }
                """.trimIndent(),
            ),
        )
        assertEquals(true, details.remoteUpdateFlow)

        val awaiting = decodeStatus(
            """
            {
              "state": { "kind": "ready", "version": "0.1.33", "notes": { "en": ["Faster startup"], "zh-CN": ["启动更快"] } },
              "mode": "install",
              "readOnly": false,
              "current": "0.1.32",
              "updatedFrom": null,
              "dismissed": null,
              "restartWhenIdle": null,
              "phase": "awaiting_confirmation",
              "requestId": "req-1",
              "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" },
              "confirmation": {
                "requestId": "req-1",
                "version": "0.1.33",
                "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" },
                "busy": { "sessions": 2, "waitableSessions": 1, "terminals": 1, "unsavedFiles": 0 },
                "choices": ["now", "whenIdle", "cancel"],
                "requestedAt": 1764000000000
              },
              "hostConfirmation": null,
              "outcome": null,
              "progress": null
            }
            """.trimIndent(),
        )
        assertEquals(HostUpdateStatus.Phase.AwaitingConfirmation, awaiting.effectivePhase)
        assertEquals("req-1", awaiting.requestId)
        assertEquals("0.1.33", awaiting.targetVersion)
        val confirmation = awaiting.confirmation
        assertNotNull(confirmation)
        assertEquals("req-1", confirmation!!.requestId)
        assertEquals(
            HostUpdateStatus.BusySummary(sessions = 2, waitableSessions = 1, terminals = 1, unsavedFiles = 0),
            confirmation.busy,
        )
        assertEquals(
            listOf(
                UpdateConfirmationAction.NOW,
                UpdateConfirmationAction.WHEN_IDLE,
                UpdateConfirmationAction.CANCEL,
            ),
            confirmation.choices,
        )
        assertTrue(confirmation.allowsWhenIdle)
        assertTrue(confirmation.allowsNow)
        assertTrue(confirmation.allowsCancel)
        assertTrue(confirmation.canAnswer(deviceA))
        assertFalse(confirmation.canAnswer(deviceB))
        assertFalse(confirmation.canAnswer(null))
        assertTrue(awaiting.canCancel(deviceA))
        assertFalse(awaiting.canCancel(deviceB))

        val waiting = decodeStatus(
            """
            {
              "state": { "kind": "ready", "version": "0.1.33" },
              "mode": "install",
              "readOnly": false,
              "current": "0.1.32",
              "restartWhenIdle": { "sessions": 1, "terminals": 2 },
              "phase": "waiting_for_idle",
              "requestId": "req-1",
              "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" }
            }
            """.trimIndent(),
        )
        assertEquals(HostUpdateStatus.Phase.WaitingForIdle, waiting.effectivePhase)
        assertEquals(HostUpdateStatus.RestartWhenIdle(sessions = 1, terminals = 2), waiting.restartWhenIdle)
        assertEquals(3, waiting.restartWhenIdle?.total)
        assertTrue(waiting.canCancel(deviceA))
        assertFalse(waiting.canCancel(deviceB))

        val hostConfirm = decodeStatus(
            """
            {
              "state": { "kind": "ready", "version": "0.1.33" },
              "mode": "install",
              "readOnly": false,
              "current": "0.1.32",
              "phase": "awaiting_host_confirmation",
              "requestId": "req-1",
              "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" },
              "hostConfirmation": {
                "platform": "win32",
                "kind": "windows_system",
                "version": "0.1.33",
                "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" },
                "startedAt": 1764000005000
              }
            }
            """.trimIndent(),
        )
        assertEquals(HostUpdateStatus.Phase.AwaitingHostConfirmation, hostConfirm.effectivePhase)
        assertEquals("win32", hostConfirm.hostConfirmation?.platform)
        assertEquals(HostUpdateStatus.HostConfirmation.Kind.WindowsSystem, hostConfirm.hostConfirmation?.kind)
        assertEquals("0.1.33", hostConfirm.hostConfirmation?.version)

        val failed = decodeStatus(
            """
            {
              "state": { "kind": "ready", "version": "0.1.33" },
              "mode": "install",
              "readOnly": false,
              "current": "0.1.32",
              "phase": "failed",
              "requestId": "req-1",
              "outcome": {
                "kind": "failed",
                "code": "host_confirmation_failed",
                "message": "Elevation timed out",
                "requestId": "req-1",
                "by": "host",
                "at": 1764000020000
              }
            }
            """.trimIndent(),
        )
        assertEquals(HostUpdateStatus.Phase.Failed, failed.effectivePhase)
        assertEquals(HostUpdateStatus.Outcome.Code.HostConfirmationFailed, failed.outcome?.code)
        assertEquals("Elevation timed out", failed.outcome?.message)
        assertEquals(HostUpdateStatus.Outcome.Source.Host, failed.outcome?.by)
    }

    @Test
    fun `向后兼容旧版主机负载并优雅容忍未来未知阶段与枚举值`() {
        val legacyWait = decodeStatus(
            """
            {
              "state": { "kind": "ready", "version": "0.1.31" },
              "mode": "install",
              "readOnly": false,
              "current": "0.1.30",
              "updatedFrom": null,
              "dismissed": null,
              "restartWhenIdle": { "sessions": 2 }
            }
            """.trimIndent(),
        )
        assertNull(legacyWait.phase)
        assertEquals(HostUpdateStatus.Phase.WaitingForIdle, legacyWait.effectivePhase)
        assertEquals(HostUpdateStatus.RestartWhenIdle(sessions = 2, terminals = 0), legacyWait.restartWhenIdle)
        // 旧版主机无 initiator 时允许授权设备取消等待
        assertTrue(legacyWait.canCancel(deviceA))

        val legacyError = decodeStatus(
            """
            {
              "state": { "kind": "error", "message": "Move failed", "manual": true, "move": true, "githubUnreachable": true },
              "current": "0.1.30"
            }
            """.trimIndent(),
        )
        assertEquals(HostUpdateStatus.Phase.Failed, legacyError.effectivePhase)
        assertTrue(legacyError.moveFailed)
        assertTrue(legacyError.githubUnreachable)

        val futureWithStructuredConfirmation = decodeStatus(
            """
            {
              "state": { "kind": "ready", "version": "0.2.0" },
              "mode": "install",
              "current": "0.1.99",
              "phase": "verifying_signature",
              "confirmation": {
                "requestId": "req-future",
                "version": "0.2.0",
                "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" },
                "busy": { "sessions": 0, "waitableSessions": 0, "terminals": 0, "unsavedFiles": 2 },
                "choices": ["now", "scheduleTomorrow", "cancel"],
                "requestedAt": 1764000000000
              },
              "outcome": { "kind": "cancelled", "code": "future_code", "by": "policy", "at": 1764000000001 }
            }
            """.trimIndent(),
        )
        assertEquals(HostUpdateStatus.Phase.Unknown("verifying_signature"), futureWithStructuredConfirmation.phase)
        // 携带结构化 confirmation 时优先识别为 AwaitingConfirmation，同时静默过滤未知 choice
        assertEquals(HostUpdateStatus.Phase.AwaitingConfirmation, futureWithStructuredConfirmation.effectivePhase)
        assertEquals(
            listOf(UpdateConfirmationAction.NOW, UpdateConfirmationAction.CANCEL),
            futureWithStructuredConfirmation.confirmation?.choices,
        )
        assertEquals(false, futureWithStructuredConfirmation.confirmation?.allowsWhenIdle)
        assertEquals(
            HostUpdateStatus.Outcome.Code.Unknown("future_code"),
            futureWithStructuredConfirmation.outcome?.code,
        )
        assertEquals(
            HostUpdateStatus.Outcome.Source.Unknown("policy"),
            futureWithStructuredConfirmation.outcome?.by,
        )

        val pureUnknownJson = """
            {
              "state": { "kind": "idle", "checkedAt": null },
              "mode": "install",
              "current": "0.2.0",
              "phase": "custom_future_phase"
            }
        """.trimIndent()
        val pureUnknown = decodeStatus(pureUnknownJson)
        assertEquals(HostUpdateStatus.Phase.Unknown("custom_future_phase"), pureUnknown.effectivePhase)

        // 验证 updates.changed 事件同样能完整解码新版负载
        val eventJson = KettuJson.parseToJsonElement(
            """{ "type": "updates.changed", "status": $pureUnknownJson }""",
        ).jsonObject
        val event = HostAdminEvent.fromJson(eventJson)
        assertEquals(HostAdminEvent.UpdatesChanged(pureUnknown), event)
    }

    @Test
    fun `updates_confirm 请求编码正确且新旧主机 download_restart_cancel 返回值均兼容`() = runTest {
        val modernChannel = FixtureChannel()
            .respondJson(
                "updates.download",
                """
                {
                  "state": { "kind": "available", "version": "0.1.33", "mode": "install" },
                  "mode": "install",
                  "readOnly": false,
                  "current": "0.1.32",
                  "phase": "accepted",
                  "requestId": "req-dl"
                }
                """.trimIndent(),
            )
            .respondJson(
                "updates.restart",
                """
                {
                  "state": { "kind": "ready", "version": "0.1.33" },
                  "mode": "install",
                  "readOnly": false,
                  "current": "0.1.32",
                  "phase": "restarting",
                  "requestId": "req-rs"
                }
                """.trimIndent(),
            )
            .respondJson(
                "updates.confirm",
                """
                {
                  "state": { "kind": "ready", "version": "0.1.33" },
                  "mode": "install",
                  "readOnly": false,
                  "current": "0.1.32",
                  "phase": "waiting_for_idle",
                  "restartWhenIdle": { "sessions": 1, "terminals": 0 },
                  "requestId": "req-rs"
                }
                """.trimIndent(),
            )
            .respondJson(
                "updates.cancel",
                """
                {
                  "state": { "kind": "ready", "version": "0.1.33" },
                  "mode": "install",
                  "readOnly": false,
                  "current": "0.1.32",
                  "phase": "cancelled",
                  "outcome": { "kind": "cancelled", "code": "user_cancelled", "by": "remote", "at": 1764000000000 }
                }
                """.trimIndent(),
            )
        val modernClient = HostClient(modernChannel)

        val dl = modernClient.downloadUpdate()
        val rs = modernClient.restartToUpdate()
        val cf = modernClient.confirmUpdate(requestId = "req-rs", action = UpdateConfirmationAction.WHEN_IDLE)
        val cn = modernClient.cancelUpdate()

        assertEquals(HostUpdateStatus.Phase.Accepted, dl?.effectivePhase)
        assertEquals(HostUpdateStatus.Phase.Restarting, rs?.effectivePhase)
        assertEquals(HostUpdateStatus.Phase.WaitingForIdle, cf.effectivePhase)
        assertEquals(HostUpdateStatus.Phase.Cancelled, cn?.effectivePhase)
        assertEquals(
            listOf("updates.download", "updates.restart", "updates.confirm", "updates.cancel"),
            modernChannel.recorded.map { it.method },
        )
        assertEquals("req-rs", modernChannel.recorded[2].params.str("requestId"))
        assertEquals("whenIdle", modernChannel.recorded[2].params.str("action"))

        // 旧版主机对 download / restart / cancel 返回 null，客户端必须安全返回 null 而不抛异常
        val legacyChannel = FixtureChannel()
            .respondOk("updates.download")
            .respondOk("updates.restart")
            .respondOk("updates.cancel")
        val legacyClient = HostClient(legacyChannel)
        assertNull(legacyClient.downloadUpdate())
        assertNull(legacyClient.restartToUpdate())
        assertNull(legacyClient.cancelUpdate())
    }

    @Test
    fun `HostUpdateTracker 完整追踪点击受理、下载进度、时机确认、等待空闲、系统确认、重启断连与重连升级`() {
        val t0 = 1_764_000_000_000L
        var tracker = HostUpdateTracker()

        // 1. 初始可用状态
        tracker = tracker.apply(
            status = HostUpdateStatus(
                state = HostUpdateStatus.State.Available("0.1.33", "install", null),
                current = "0.1.32",
                phase = HostUpdateStatus.Phase.Available,
            ),
            nowMs = t0,
        )
        assertEquals(HostUpdateStatus.Phase.Available, tracker.status?.effectivePhase)

        // 2. 点击更新 -> 瞬时提交态 -> 主机同步返回 accepted
        tracker = tracker.beginAction(HostUpdateTracker.PendingAction.Downloading)
        assertEquals(HostUpdateTracker.PendingAction.Downloading, tracker.pendingAction)
        tracker = tracker.finishAction(
            returnedStatus = HostUpdateStatus(
                state = HostUpdateStatus.State.Available("0.1.33", "install", null),
                current = "0.1.32",
                phase = HostUpdateStatus.Phase.Accepted,
                requestId = "req-1",
            ),
            nowMs = t0 + 1_000L,
        )
        assertNull(tracker.pendingAction)
        assertEquals(HostUpdateStatus.Phase.Accepted, tracker.status?.effectivePhase)

        // 3. 下载进度推送
        tracker = tracker.apply(
            status = HostUpdateStatus(
                state = HostUpdateStatus.State.Downloading("0.1.33", 55.0),
                current = "0.1.32",
                manual = true,
                phase = HostUpdateStatus.Phase.Downloading,
                requestId = "req-1",
                progress = 55.0,
            ),
            nowMs = t0 + 5_000L,
        )
        assertEquals(55.0, tracker.status?.downloadPercent)

        // 4. 下载完毕进入时机确认
        val initiator = HostUpdateStatus.Initiator(
            kind = HostUpdateStatus.Initiator.Kind.Remote,
            deviceId = deviceA,
            deviceName = "Pixel",
        )
        val confirmReq = HostUpdateStatus.ConfirmationRequest(
            requestId = "req-1",
            version = "0.1.33",
            initiator = initiator,
            busy = HostUpdateStatus.BusySummary(sessions = 1, waitableSessions = 1, terminals = 0, unsavedFiles = 0),
            choices = listOf(
                UpdateConfirmationAction.NOW,
                UpdateConfirmationAction.WHEN_IDLE,
                UpdateConfirmationAction.CANCEL,
            ),
            requestedAt = (t0 + 10_000L).toDouble(),
        )
        tracker = tracker.apply(
            status = HostUpdateStatus(
                state = HostUpdateStatus.State.Ready("0.1.33", emptyMap()),
                current = "0.1.32",
                phase = HostUpdateStatus.Phase.AwaitingConfirmation,
                requestId = "req-1",
                initiator = initiator,
                confirmation = confirmReq,
            ),
            nowMs = t0 + 10_000L,
        )
        assertEquals(HostUpdateStatus.Phase.AwaitingConfirmation, tracker.status?.effectivePhase)
        assertEquals(true, tracker.status?.confirmation?.allowsWhenIdle)

        // 5. 选择等待空闲 -> 进入 waiting_for_idle
        tracker = tracker.beginAction(HostUpdateTracker.PendingAction.Confirming(UpdateConfirmationAction.WHEN_IDLE))
        assertEquals(
            HostUpdateTracker.PendingAction.Confirming(UpdateConfirmationAction.WHEN_IDLE),
            tracker.pendingAction,
        )
        tracker = tracker.finishAction(
            returnedStatus = HostUpdateStatus(
                state = HostUpdateStatus.State.Ready("0.1.33", emptyMap()),
                current = "0.1.32",
                restartWhenIdle = HostUpdateStatus.RestartWhenIdle(sessions = 1, terminals = 0),
                phase = HostUpdateStatus.Phase.WaitingForIdle,
                requestId = "req-1",
                initiator = initiator,
            ),
            nowMs = t0 + 11_000L,
        )
        assertNull(tracker.pendingAction)
        assertEquals(HostUpdateStatus.Phase.WaitingForIdle, tracker.status?.effectivePhase)

        // 6. 空闲后在 Windows 弹出 UAC -> awaiting_host_confirmation
        val winConfirm = HostUpdateStatus.HostConfirmation(
            platform = "win32",
            kind = HostUpdateStatus.HostConfirmation.Kind.WindowsSystem,
            version = "0.1.33",
            initiator = initiator,
            startedAt = (t0 + 20_000L).toDouble(),
        )
        tracker = tracker.apply(
            status = HostUpdateStatus(
                state = HostUpdateStatus.State.Ready("0.1.33", emptyMap()),
                current = "0.1.32",
                phase = HostUpdateStatus.Phase.AwaitingHostConfirmation,
                requestId = "req-1",
                initiator = initiator,
                hostConfirmation = winConfirm,
            ),
            nowMs = t0 + 20_000L,
        )
        assertEquals(HostUpdateStatus.Phase.AwaitingHostConfirmation, tracker.status?.effectivePhase)
        assertFalse(tracker.isRestarting)

        // 7. 电脑上点击允许 -> 进入 restarting -> 预期断连
        tracker = tracker.apply(
            status = HostUpdateStatus(
                state = HostUpdateStatus.State.Ready("0.1.33", emptyMap()),
                current = "0.1.32",
                phase = HostUpdateStatus.Phase.Restarting,
                requestId = "req-1",
            ),
            nowMs = t0 + 25_000L,
        )
        assertTrue(tracker.isRestarting)
        assertEquals("0.1.32", tracker.restartSession?.fromVersion)
        assertEquals("0.1.33", tracker.restartSession?.targetVersion)
        assertEquals(false, tracker.restartSession?.sawDisconnect)

        tracker = tracker.connectionChanged(connected = false, nowMs = t0 + 26_000L)
        assertTrue(tracker.isRestarting)
        assertEquals(true, tracker.restartSession?.sawDisconnect)
        assertNull(tracker.completedUpdate) // 断连绝不能误判为更新成功
        assertFalse(tracker.isRestartTimedOut(nowMs = t0 + 40_000L))
        assertTrue(tracker.isRestartTimedOut(nowMs = t0 + 330_000L))

        // 8. 重连后主机升级到 0.1.33 -> 清理重启态并生成升级完成提示
        val upgraded = HostUpdateStatus(
            state = HostUpdateStatus.State.Idle(checkedAt = null),
            current = "0.1.33",
            updatedFrom = "0.1.32",
            phase = HostUpdateStatus.Phase.Idle,
        )
        tracker = tracker.reconciledAfterReconnect(
            detailsVersion = "0.1.33",
            status = upgraded,
            nowMs = t0 + 45_000L,
        )
        assertFalse(tracker.isRestarting)
        assertNull(tracker.restartSession)
        assertEquals(
            HostUpdateTracker.CompletedUpdate(
                fromVersion = "0.1.32",
                toVersion = "0.1.33",
                completedAtMs = t0 + 45_000L,
            ),
            tracker.completedUpdate,
        )

        tracker = tracker.dismissCompletedUpdate()
        assertNull(tracker.completedUpdate)
    }

    @Test
    fun `重连后版本未升级且失败回退时清理重启态并保留错误原因，以及旧主机仅靠版本号和解`() {
        val t0 = 1_764_000_000_000L
        var tracker = HostUpdateTracker()

        // 1. 兼容旧主机：updates.restart 返回 null 但 expectedRestart = true 时进入重启会话
        tracker = tracker.apply(
            status = HostUpdateStatus(
                state = HostUpdateStatus.State.Ready("0.1.33", emptyMap()),
                current = "0.1.32",
            ),
            nowMs = t0,
        )
        tracker = tracker.beginAction(HostUpdateTracker.PendingAction.Restarting)
        tracker = tracker.finishAction(returnedStatus = null, expectedRestart = true, nowMs = t0 + 1_000L)
        assertTrue(tracker.isRestarting)
        assertEquals("0.1.32", tracker.restartSession?.fromVersion)

        // 若安装失败回退到同一版本，重启会话应结束并展示真实失败原因
        val failed = HostUpdateStatus(
            state = HostUpdateStatus.State.Ready("0.1.33", emptyMap()),
            current = "0.1.32",
            phase = HostUpdateStatus.Phase.Failed,
            outcome = HostUpdateStatus.Outcome(
                kind = HostUpdateStatus.Outcome.Kind.Failed,
                code = HostUpdateStatus.Outcome.Code.InstallFailed,
                message = "Installer exited 1",
                by = HostUpdateStatus.Outcome.Source.Host,
                at = 1.0,
            ),
        )
        tracker = tracker.reconciledAfterReconnect(detailsVersion = "0.1.32", status = failed, nowMs = t0 + 15_000L)
        assertFalse(tracker.isRestarting)
        assertNull(tracker.completedUpdate)
        assertEquals(HostUpdateStatus.Phase.Failed, tracker.status?.effectivePhase)
        assertEquals(HostUpdateStatus.Outcome.Code.InstallFailed, tracker.status?.outcome?.code)

        // 2. macOS 只读卷移动授权重启后仅凭 host.info 新版本号和解
        var macTracker = HostUpdateTracker()
        val macAuth = decodeStatus(
            """
            {
              "state": { "kind": "moving", "version": "0.1.33" },
              "mode": "install",
              "readOnly": true,
              "current": "0.1.32",
              "phase": "awaiting_host_confirmation",
              "requestId": "req-mac",
              "hostConfirmation": {
                "platform": "darwin",
                "kind": "macos_authorization",
                "version": "0.1.33",
                "initiator": { "kind": "remote", "deviceId": "$deviceA", "deviceName": "Pixel" },
                "startedAt": 1764000003000
              }
            }
            """.trimIndent(),
        )
        assertEquals(HostUpdateStatus.Phase.AwaitingHostConfirmation, macAuth.effectivePhase)
        assertEquals(HostUpdateStatus.HostConfirmation.Kind.MacosAuthorization, macAuth.hostConfirmation?.kind)
        assertTrue(macAuth.readOnly)

        macTracker = macTracker.apply(macAuth, nowMs = t0 + 3_000L)
        macTracker = macTracker.apply(
            HostUpdateStatus(
                state = HostUpdateStatus.State.Moving("0.1.33"),
                current = "0.1.32",
                readOnly = true,
                phase = HostUpdateStatus.Phase.Restarting,
                requestId = "req-mac",
            ),
            nowMs = t0 + 8_000L,
        )
        macTracker = macTracker.connectionChanged(connected = false, nowMs = t0 + 9_000L)
        macTracker = macTracker.reconciledAfterReconnect(detailsVersion = "0.1.33", status = null, nowMs = t0 + 20_000L)
        assertFalse(macTracker.isRestarting)
        assertEquals("0.1.32", macTracker.completedUpdate?.fromVersion)
        assertEquals("0.1.33", macTracker.completedUpdate?.toVersion)
        assertEquals("0.1.33", macTracker.status?.current)
        assertEquals("0.1.32", macTracker.status?.updatedFrom)
    }
}
