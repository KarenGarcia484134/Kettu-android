package sh.kettu.android.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 覆盖后台长连接保活策略与状态机的全量状态转移与并发边界，
 * 确保不会出现重复拉起、深后台误启、`Starting` 阶段竞态停止以及 `startForeground()` 失败残留。
 */
class KettuKeepAliveStateMachineTest {

    @Test
    fun `策略在通知总开关、保活开关、通知权限、后台态与活跃计数全部满足时才返回 true`() {
        assertFalse(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = true,
                featureEnabled = true,
                hasNotificationPermission = true,
                inBackground = false,
                runningSessions = 1,
                waitingRequests = 1,
            ),
        )
        assertFalse(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = true,
                featureEnabled = true,
                hasNotificationPermission = true,
                inBackground = true,
                runningSessions = 0,
                waitingRequests = 0,
            ),
        )
        assertFalse(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = false,
                featureEnabled = true,
                hasNotificationPermission = true,
                inBackground = true,
                runningSessions = 1,
                waitingRequests = 0,
            ),
        )
        assertFalse(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = true,
                featureEnabled = false,
                hasNotificationPermission = true,
                inBackground = true,
                runningSessions = 1,
                waitingRequests = 0,
            ),
        )
        assertFalse(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = true,
                featureEnabled = true,
                hasNotificationPermission = false,
                inBackground = true,
                runningSessions = 0,
                waitingRequests = 2,
            ),
        )
        assertTrue(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = true,
                featureEnabled = true,
                hasNotificationPermission = true,
                inBackground = true,
                runningSessions = 2,
                waitingRequests = 0,
            ),
        )
        assertTrue(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = true,
                featureEnabled = true,
                hasNotificationPermission = true,
                inBackground = true,
                runningSessions = 0,
                waitingRequests = 1,
            ),
        )
    }

    @Test
    fun `前台退出窗口允许启动且 Starting 期间重复 sync 绝不重复拉起服务`() {
        val sm = KeepAliveStateMachine()

        // 首次离开前台窗口：Idle -> Starting
        val start = sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 0)
        assertEquals(KeepAliveSyncAction.StartService(runningCount = 1, waitingCount = 0), start)
        assertEquals(KeepAliveState.Starting(runningCount = 1, waitingCount = 0, cancelPending = false), sm.state)

        // Starting 期间再次 sync（例如 onStop 紧跟 onUserLeaveHint 或 HostModel 推送更新）：不重复启动，仅刷新待展示计数
        val dup = sm.sync(shouldRun = true, allowStart = true, runningCount = 2, waitingCount = 1)
        assertEquals(KeepAliveSyncAction.NoOp, dup)
        assertEquals(KeepAliveState.Starting(runningCount = 2, waitingCount = 1, cancelPending = false), sm.state)

        // onStartCommand 到达时采用最新计数晋升前台服务
        val cmd = sm.onServiceStartCommand(isStopAction = false, fallbackRunning = 1, fallbackWaiting = 0)
        assertEquals(KeepAliveCommandAction.PromoteToForeground(runningCount = 2, waitingCount = 1), cmd)

        // 晋升成功后进入 Running
        assertEquals(KeepAlivePromoteAction.KeepRunning, sm.onPromoteResult(succeeded = true))
        assertEquals(KeepAliveState.Running(runningCount = 2, waitingCount = 1), sm.state)
    }

    @Test
    fun `深后台下 Idle 状态绝不启动新服务`() {
        val sm = KeepAliveStateMachine()

        val action = sm.sync(shouldRun = true, allowStart = false, runningCount = 3, waitingCount = 1)
        assertEquals(KeepAliveSyncAction.NoOp, action)
        assertEquals(KeepAliveState.Idle, sm.state)
    }

    @Test
    fun `Starting 期间迅速回到前台不触发 stopService 竞态，onStartCommand 到达后立即安全自停`() {
        val sm = KeepAliveStateMachine()

        assertEquals(
            KeepAliveSyncAction.StartService(runningCount = 1, waitingCount = 0),
            sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 0),
        )

        // 尚未收到 onStartCommand 时回到前台：仅标记 cancelPending，不发送 stopService
        assertEquals(
            KeepAliveSyncAction.NoOp,
            sm.sync(shouldRun = false, allowStart = false, runningCount = 1, waitingCount = 0),
        )
        assertEquals(KeepAliveState.Starting(runningCount = 1, waitingCount = 0, cancelPending = true), sm.state)

        // onStartCommand 到达后直接 StopSelf(wasForeground = false) 并回到 Idle
        assertEquals(
            KeepAliveCommandAction.StopSelf(wasForeground = false),
            sm.onServiceStartCommand(isStopAction = false, fallbackRunning = 1, fallbackWaiting = 0),
        )
        assertEquals(KeepAliveState.Idle, sm.state)
    }

    @Test
    fun `Starting 被标记取消后在 onStartCommand 到达前再次切回后台时复用启动并使用最新计数`() {
        val sm = KeepAliveStateMachine()

        sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 0)
        sm.sync(shouldRun = false, allowStart = false, runningCount = 1, waitingCount = 0)
        assertEquals(KeepAliveState.Starting(runningCount = 1, waitingCount = 0, cancelPending = true), sm.state)

        // 再次退入后台：清除 cancelPending 并刷新计数，不重复发 startService
        assertEquals(
            KeepAliveSyncAction.NoOp,
            sm.sync(shouldRun = true, allowStart = true, runningCount = 0, waitingCount = 3),
        )
        assertEquals(KeepAliveState.Starting(runningCount = 0, waitingCount = 3, cancelPending = false), sm.state)

        assertEquals(
            KeepAliveCommandAction.PromoteToForeground(runningCount = 0, waitingCount = 3),
            sm.onServiceStartCommand(isStopAction = false, fallbackRunning = 1, fallbackWaiting = 0),
        )
        assertEquals(KeepAlivePromoteAction.KeepRunning, sm.onPromoteResult(succeeded = true))
        assertEquals(KeepAliveState.Running(runningCount = 0, waitingCount = 3), sm.state)
    }

    @Test
    fun `Running 状态仅在计数变化时原地刷新通知，计数不变为 NoOp，空闲或回前台时停止服务`() {
        val sm = KeepAliveStateMachine()

        sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 0)
        sm.onServiceStartCommand(isStopAction = false, fallbackRunning = 1, fallbackWaiting = 0)
        sm.onPromoteResult(succeeded = true)

        // 计数未变化：NoOp
        assertEquals(
            KeepAliveSyncAction.NoOp,
            sm.sync(shouldRun = true, allowStart = false, runningCount = 1, waitingCount = 0),
        )

        // 计数变化：原地更新通知，绝不重启服务
        assertEquals(
            KeepAliveSyncAction.UpdateNotification(runningCount = 2, waitingCount = 1),
            sm.sync(shouldRun = true, allowStart = false, runningCount = 2, waitingCount = 1),
        )
        assertEquals(KeepAliveState.Running(runningCount = 2, waitingCount = 1), sm.state)

        // 全部空闲或回到前台：StopService 并回到 Idle
        assertEquals(
            KeepAliveSyncAction.StopService,
            sm.sync(shouldRun = false, allowStart = false, runningCount = 0, waitingCount = 0),
        )
        assertEquals(KeepAliveState.Idle, sm.state)

        // Idle 状态下再次停止：NoOp
        assertEquals(
            KeepAliveSyncAction.NoOp,
            sm.sync(shouldRun = false, allowStart = false, runningCount = 0, waitingCount = 0),
        )
    }

    @Test
    fun `startService 派发失败时复位回 Idle，下次离开前台可正常重试`() {
        val sm = KeepAliveStateMachine()

        assertEquals(
            KeepAliveSyncAction.StartService(runningCount = 1, waitingCount = 0),
            sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 0),
        )
        sm.onStartDispatchFailed()
        assertEquals(KeepAliveState.Idle, sm.state)

        // 下一次前台退出窗口允许重新发起启动
        assertEquals(
            KeepAliveSyncAction.StartService(runningCount = 1, waitingCount = 1),
            sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 1),
        )
    }

    @Test
    fun `startForeground 晋升失败时返回 StopSelf 且复位回 Idle`() {
        val sm = KeepAliveStateMachine()

        sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 0)
        assertEquals(
            KeepAliveCommandAction.PromoteToForeground(runningCount = 1, waitingCount = 0),
            sm.onServiceStartCommand(isStopAction = false, fallbackRunning = 1, fallbackWaiting = 0),
        )

        assertEquals(
            KeepAlivePromoteAction.StopSelf(wasForeground = false),
            sm.onPromoteResult(succeeded = false),
        )
        assertEquals(KeepAliveState.Idle, sm.state)
    }

    @Test
    fun `startForeground 晋升期间被并发取消时要求摘除前台通知并停止服务`() {
        val sm = KeepAliveStateMachine()

        sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 0)
        assertEquals(
            KeepAliveCommandAction.PromoteToForeground(runningCount = 1, waitingCount = 0),
            sm.onServiceStartCommand(isStopAction = false, fallbackRunning = 1, fallbackWaiting = 0),
        )

        // 模拟 startForeground 执行期间主线程/其他线程发起停止
        assertEquals(
            KeepAliveSyncAction.NoOp,
            sm.sync(shouldRun = false, allowStart = false, runningCount = 1, waitingCount = 0),
        )

        // startForeground 成功后发现已取消：必须摘除前台状态并停止自身
        assertEquals(
            KeepAlivePromoteAction.StopSelf(wasForeground = true),
            sm.onPromoteResult(succeeded = true),
        )
        assertEquals(KeepAliveState.Idle, sm.state)
    }

    @Test
    fun `ACTION_STOP 与 onServiceDestroyed 均安全清理并复位回 Idle`() {
        val sm = KeepAliveStateMachine()

        // Running 态收到 ACTION_STOP -> wasForeground = true
        sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 0)
        sm.onServiceStartCommand(isStopAction = false, fallbackRunning = 1, fallbackWaiting = 0)
        sm.onPromoteResult(succeeded = true)
        assertEquals(
            KeepAliveCommandAction.StopSelf(wasForeground = true),
            sm.onServiceStartCommand(isStopAction = true, fallbackRunning = 0, fallbackWaiting = 0),
        )
        assertEquals(KeepAliveState.Idle, sm.state)

        // Starting 态收到 ACTION_STOP -> wasForeground = false
        sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 0)
        assertEquals(
            KeepAliveCommandAction.StopSelf(wasForeground = false),
            sm.onServiceStartCommand(isStopAction = true, fallbackRunning = 0, fallbackWaiting = 0),
        )
        assertEquals(KeepAliveState.Idle, sm.state)

        // Idle 态意外收到普通 onStartCommand -> StopSelf(wasForeground = false)
        assertEquals(
            KeepAliveCommandAction.StopSelf(wasForeground = false),
            sm.onServiceStartCommand(isStopAction = false, fallbackRunning = 1, fallbackWaiting = 0),
        )
        assertEquals(KeepAliveState.Idle, sm.state)

        // Running 态被系统直接销毁 -> 复位回 Idle
        sm.sync(shouldRun = true, allowStart = true, runningCount = 1, waitingCount = 0)
        sm.onServiceStartCommand(isStopAction = false, fallbackRunning = 1, fallbackWaiting = 0)
        sm.onPromoteResult(succeeded = true)
        sm.onServiceDestroyed()
        assertEquals(KeepAliveState.Idle, sm.state)
    }

    @Test
    fun foregroundCoordinatorDetachesLiveUpdateIdAndSkipsDuplicateKeepAliveBanner() {
        // Attached to the standard keep-alive notification -> remove on stop and allow banner updates.
        assertFalse(KeepAliveForegroundCoordinator.shouldStopWithDetach(KettuKeepAliveService.NOTIFICATION_ID))
        assertFalse(KeepAliveForegroundCoordinator.shouldStopWithDetach(null))
        assertTrue(
            KeepAliveForegroundCoordinator.shouldPostKeepAliveBanner(
                activeForegroundNotificationId = KettuKeepAliveService.NOTIFICATION_ID,
                hasActiveLiveUpdate = true,
            ),
        )

        // Attached to the API 36+ promoted Live Update notification -> detach on stop and suppress 90002 banner.
        assertTrue(KeepAliveForegroundCoordinator.shouldStopWithDetach(LiveUpdatesController.LIVE_PROMOTED_NOTIFICATION_ID))
        assertFalse(
            KeepAliveForegroundCoordinator.shouldPostKeepAliveBanner(
                activeForegroundNotificationId = LiveUpdatesController.LIVE_PROMOTED_NOTIFICATION_ID,
                hasActiveLiveUpdate = true,
            ),
        )
        // If the Live Update notification disappears while keep-alive is still running, fall back to keep-alive banner.
        assertTrue(
            KeepAliveForegroundCoordinator.shouldPostKeepAliveBanner(
                activeForegroundNotificationId = LiveUpdatesController.LIVE_PROMOTED_NOTIFICATION_ID,
                hasActiveLiveUpdate = false,
            ),
        )
    }
}
