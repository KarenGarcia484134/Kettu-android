package sh.kettu.android.system

import android.content.pm.ActivityInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.common.OrientationPolicyState

/**
 * 验证 Android 第 4 批原生增强逻辑：
 * 1. 屏幕旋转策略对齐 iOS：手机默认锁竖屏、查看器令牌引用计数解锁横屏并在全部关闭后恢复、平板自由旋转；
 * 2. 按需后台保活服务策略：仅在开启开关 + 退后台 + 有运行中会话或待处理请求时启动，其余情况一律不启/即停。
 */
class Batch4BehaviorTest {

    @Test
    fun `手机端默认锁竖屏且支持嵌套查看器令牌解锁横屏，平板始终自由旋转`() {
        val policy = OrientationPolicyState()

        // 手机默认锁竖屏，平板始终自由旋转
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT, policy.desiredOrientation(isTablet = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, policy.desiredOrientation(isTablet = true))
        assertFalse(policy.allowsLandscape)

        // 进入 Artifact 查看器：手机放开横屏
        assertTrue(policy.allow("artifact"))
        assertTrue(policy.allowsLandscape)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, policy.desiredOrientation(isTablet = false))

        // 在 Artifact 查看器内再打开全屏图片查看器：嵌套令牌不重复触发切换
        assertFalse(policy.allow("image"))
        // 关闭图片查看器但 Artifact 仍在：手机继续允许横屏
        assertFalse(policy.disallow("image"))
        assertTrue(policy.allowsLandscape)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, policy.desiredOrientation(isTablet = false))

        // 退出最后一个查看器：手机自动恢复竖屏锁定，平板仍自由旋转
        assertTrue(policy.disallow("artifact"))
        assertFalse(policy.allowsLandscape)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT, policy.desiredOrientation(isTablet = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, policy.desiredOrientation(isTablet = true))
    }

    @Test
    fun `按需后台保活仅在开启开关且具备通知权限且退后台且有活跃任务时运行，空闲或回前台自动停止`() {
        // 前台时一律不启动保活服务
        assertFalse(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = true,
                featureEnabled = true,
                hasNotificationPermission = true,
                inBackground = false,
                runningSessions = 2,
                waitingRequests = 1,
            ),
        )

        // 后台但无运行中会话且无待审批请求：不启动（零空转耗电）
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

        // 用户关闭保活开关：即使后台有活跃任务也不启动
        assertFalse(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = true,
                featureEnabled = false,
                hasNotificationPermission = true,
                inBackground = true,
                runningSessions = 3,
                waitingRequests = 1,
            ),
        )

        // 用户关闭通知总开关：不启动保活
        assertFalse(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = false,
                featureEnabled = true,
                hasNotificationPermission = true,
                inBackground = true,
                runningSessions = 1,
                waitingRequests = 1,
            ),
        )

        // 系统未授予通知权限：不启动保活
        assertFalse(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = true,
                featureEnabled = true,
                hasNotificationPermission = false,
                inBackground = true,
                runningSessions = 1,
                waitingRequests = 1,
            ),
        )

        // 后台 + 仅存在运行中会话：启动保活
        assertTrue(
            KeepAlivePolicy.shouldRun(
                notificationsEnabled = true,
                featureEnabled = true,
                hasNotificationPermission = true,
                inBackground = true,
                runningSessions = 1,
                waitingRequests = 0,
            ),
        )

        // 后台 + 仅存在待审批请求：启动保活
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
}
