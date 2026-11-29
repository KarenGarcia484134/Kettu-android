package sh.kettu.android.system

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import sh.kettu.android.R
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.MainActivity

/**
 * 纯逻辑：判断是否需要开启或保持后台长连接保活服务。
 * 仅在“允许应用通知 + 用户开启后台保活 + 具备通知权限 + 应用处于后台 + 存在运行中会话或待处理请求”同时成立时才启动，
 * 回到前台、权限缺失、关闭开关或所有会话空闲后立即停止，避免常驻耗电与系统限制异常。
 */
internal object KeepAlivePolicy {
    fun shouldRun(
        notificationsEnabled: Boolean = true,
        featureEnabled: Boolean,
        hasNotificationPermission: Boolean = true,
        inBackground: Boolean,
        runningSessions: Int,
        waitingRequests: Int,
    ): Boolean =
        notificationsEnabled &&
            featureEnabled &&
            hasNotificationPermission &&
            inBackground &&
            (runningSessions > 0 || waitingRequests > 0)
}

/** 保活服务生命周期状态。 */
internal sealed interface KeepAliveState {
    data object Idle : KeepAliveState

    data class Starting(
        val runningCount: Int,
        val waitingCount: Int,
        val cancelPending: Boolean = false,
    ) : KeepAliveState

    data class Running(
        val runningCount: Int,
        val waitingCount: Int,
    ) : KeepAliveState
}

/** `sync()` 计算出的外部副作用指令。 */
internal sealed interface KeepAliveSyncAction {
    data object NoOp : KeepAliveSyncAction

    data class StartService(
        val runningCount: Int,
        val waitingCount: Int,
    ) : KeepAliveSyncAction

    data class UpdateNotification(
        val runningCount: Int,
        val waitingCount: Int,
    ) : KeepAliveSyncAction

    data object StopService : KeepAliveSyncAction
}

/** `onStartCommand()` 需要执行的动作。 */
internal sealed interface KeepAliveCommandAction {
    data class PromoteToForeground(
        val runningCount: Int,
        val waitingCount: Int,
    ) : KeepAliveCommandAction

    data class StopSelf(
        val wasForeground: Boolean,
    ) : KeepAliveCommandAction
}

/** 调用 `startForeground()` 后的后续动作。 */
internal sealed interface KeepAlivePromoteAction {
    data object KeepRunning : KeepAlivePromoteAction

    data class StopSelf(
        val wasForeground: Boolean,
    ) : KeepAlivePromoteAction
}

/**
 * 纯 Kotlin 可单测状态机，用于协调保活服务的启停、通知原地刷新与并发取消，
 * 避免重复启动、`Starting` 阶段提前 `stopService()` 竞态以及深后台误拉起。
 */
internal class KeepAliveStateMachine {
    var state: KeepAliveState = KeepAliveState.Idle
        private set

    fun sync(
        shouldRun: Boolean,
        allowStart: Boolean,
        runningCount: Int,
        waitingCount: Int,
    ): KeepAliveSyncAction {
        val current = state
        if (!shouldRun) {
            return when (current) {
                KeepAliveState.Idle -> KeepAliveSyncAction.NoOp
                is KeepAliveState.Starting -> {
                    // 服务仍在启动途中，记录取消意图，待 onStartCommand 到达后立即自停，避免与 stopService 竞态
                    state = current.copy(cancelPending = true)
                    KeepAliveSyncAction.NoOp
                }
                is KeepAliveState.Running -> {
                    state = KeepAliveState.Idle
                    KeepAliveSyncAction.StopService
                }
            }
        }

        return when (current) {
            is KeepAliveState.Running -> {
                if (current.runningCount != runningCount || current.waitingCount != waitingCount) {
                    state = KeepAliveState.Running(runningCount = runningCount, waitingCount = waitingCount)
                    KeepAliveSyncAction.UpdateNotification(
                        runningCount = runningCount,
                        waitingCount = waitingCount,
                    )
                } else {
                    KeepAliveSyncAction.NoOp
                }
            }
            is KeepAliveState.Starting -> {
                // 已在启动中：仅刷新最新计数并清除取消标记，绝不重复派发 startService
                state = KeepAliveState.Starting(
                    runningCount = runningCount,
                    waitingCount = waitingCount,
                    cancelPending = false,
                )
                KeepAliveSyncAction.NoOp
            }
            KeepAliveState.Idle -> {
                if (allowStart) {
                    state = KeepAliveState.Starting(
                        runningCount = runningCount,
                        waitingCount = waitingCount,
                        cancelPending = false,
                    )
                    KeepAliveSyncAction.StartService(
                        runningCount = runningCount,
                        waitingCount = waitingCount,
                    )
                } else {
                    // 已进入深后台且当前未运行，不尝试新起服务
                    KeepAliveSyncAction.NoOp
                }
            }
        }
    }

    /** `context.startService()` 派发失败时将 `Starting` 复位回 `Idle`。 */
    fun onStartDispatchFailed() {
        if (state is KeepAliveState.Starting) {
            state = KeepAliveState.Idle
        }
    }

    /** 服务收到 `onStartCommand()` 时的状态决策。 */
    fun onServiceStartCommand(
        isStopAction: Boolean,
        fallbackRunning: Int,
        fallbackWaiting: Int,
    ): KeepAliveCommandAction {
        val current = state
        if (isStopAction) {
            state = KeepAliveState.Idle
            return KeepAliveCommandAction.StopSelf(wasForeground = current is KeepAliveState.Running)
        }
        return when (current) {
            KeepAliveState.Idle -> KeepAliveCommandAction.StopSelf(wasForeground = false)
            is KeepAliveState.Starting -> {
                if (current.cancelPending) {
                    state = KeepAliveState.Idle
                    KeepAliveCommandAction.StopSelf(wasForeground = false)
                } else {
                    val hasStoredCounts = current.runningCount > 0 || current.waitingCount > 0
                    KeepAliveCommandAction.PromoteToForeground(
                        runningCount = if (hasStoredCounts) current.runningCount else fallbackRunning,
                        waitingCount = if (hasStoredCounts) current.waitingCount else fallbackWaiting,
                    )
                }
            }
            is KeepAliveState.Running -> {
                val hasStoredCounts = current.runningCount > 0 || current.waitingCount > 0
                KeepAliveCommandAction.PromoteToForeground(
                    runningCount = if (hasStoredCounts) current.runningCount else fallbackRunning,
                    waitingCount = if (hasStoredCounts) current.waitingCount else fallbackWaiting,
                )
            }
        }
    }

    /** `ServiceCompat.startForeground()` 执行完毕后推进状态机并处理晋升期间的并发取消。 */
    fun onPromoteResult(succeeded: Boolean): KeepAlivePromoteAction {
        if (!succeeded) {
            state = KeepAliveState.Idle
            return KeepAlivePromoteAction.StopSelf(wasForeground = false)
        }
        return when (val current = state) {
            is KeepAliveState.Starting -> {
                if (current.cancelPending) {
                    state = KeepAliveState.Idle
                    KeepAlivePromoteAction.StopSelf(wasForeground = true)
                } else {
                    state = KeepAliveState.Running(
                        runningCount = current.runningCount,
                        waitingCount = current.waitingCount,
                    )
                    KeepAlivePromoteAction.KeepRunning
                }
            }
            is KeepAliveState.Running -> KeepAlivePromoteAction.KeepRunning
            KeepAliveState.Idle -> KeepAlivePromoteAction.StopSelf(wasForeground = true)
        }
    }

    /** 服务被系统销毁时复位状态。 */
    fun onServiceDestroyed() {
        state = KeepAliveState.Idle
    }
}

/**
 * Kettu Android 按需后台长连接保活服务（`foregroundServiceType="remoteMessaging"`）。
 *
 * 仅在 Activity 离开前台的窗口内通过普通 `startService()` 启动，并在 `onStartCommand()` 中晋升为前台服务，
 * 以极低打扰的静默通知保持加密长连接不断线，避免触发 Android 12+ 的 `ForegroundServiceDidNotStartInTimeException`；
 * 应用回到前台、全部会话空闲、通知关闭或用户点按「停止保活」后自动安全退出。
 */
class KettuKeepAliveService : Service() {

    companion object {
        const val CHANNEL_KEEP_ALIVE = "kettu_keep_alive"
        const val NOTIFICATION_ID = 90002
        const val ACTION_STOP_BROADCAST = "sh.kettu.android.keepalive.STOP_BROADCAST"

        private const val TAG = "KettuKeepAliveService"
        private const val ACTION_SYNC = "sh.kettu.android.keepalive.SYNC"
        private const val ACTION_STOP = "sh.kettu.android.keepalive.STOP"
        private const val EXTRA_RUNNING_COUNT = "running_count"
        private const val EXTRA_WAITING_COUNT = "waiting_count"

        private val lock = Any()
        private val stateMachine = KeepAliveStateMachine()
        private var activeService: KettuKeepAliveService? = null

        /** 注册静默低优保活通知渠道（Android 8.0+）。 */
        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_KEEP_ALIVE,
                KettuStrings.t("Background connection"),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = KettuStrings.t("Keeps live host links active while sessions run in the background")
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }

        /**
         * 根据当前前后台状态、通知权限与活跃会话数按需启停或原地更新保活通知。
         * 仅在 `allowStart == true`（离开前台窗口）且服务处于空闲时通过 `context.startService()` 拉起，
         * 已运行时只原地更新通知，绝不调用 `startForegroundService()`。
         */
        fun sync(
            context: Context,
            notificationsEnabled: Boolean,
            featureEnabled: Boolean,
            hasNotificationPermission: Boolean,
            inBackground: Boolean,
            allowStart: Boolean,
            runningSessions: Int,
            waitingRequests: Int,
        ) {
            val shouldRun = KeepAlivePolicy.shouldRun(
                notificationsEnabled = notificationsEnabled,
                featureEnabled = featureEnabled,
                hasNotificationPermission = hasNotificationPermission,
                inBackground = inBackground,
                runningSessions = runningSessions,
                waitingRequests = waitingRequests,
            )
            val syncAction = synchronized(lock) {
                val next = stateMachine.sync(
                    shouldRun = shouldRun,
                    allowStart = allowStart,
                    runningCount = runningSessions,
                    waitingCount = waitingRequests,
                )
                if (next is KeepAliveSyncAction.StopService) {
                    activeService = null
                }
                next
            }
            executeSyncAction(context, syncAction)
        }

        /** 安全停止后台保活服务（若仍在启动途中则记录取消待决，避免与 `onStartCommand` 竞态）。 */
        fun stop(context: Context) {
            val syncAction = synchronized(lock) {
                val next = stateMachine.sync(
                    shouldRun = false,
                    allowStart = false,
                    runningCount = 0,
                    waitingCount = 0,
                )
                if (next is KeepAliveSyncAction.StopService) {
                    activeService = null
                }
                next
            }
            executeSyncAction(context, syncAction)
        }

        private fun executeSyncAction(context: Context, syncAction: KeepAliveSyncAction) {
            when (syncAction) {
                KeepAliveSyncAction.NoOp -> Unit
                is KeepAliveSyncAction.StartService -> {
                    val intent = Intent(context, KettuKeepAliveService::class.java).apply {
                        action = ACTION_SYNC
                        putExtra(EXTRA_RUNNING_COUNT, syncAction.runningCount)
                        putExtra(EXTRA_WAITING_COUNT, syncAction.waitingCount)
                    }
                    // 使用普通 startService()，避免 AMS 强制要求 startForeground 契约而引发崩溃
                    val dispatched = try {
                        context.startService(intent) != null
                    } catch (t: Throwable) {
                        Log.w(TAG, "Failed to start keep-alive service", t)
                        false
                    }
                    if (!dispatched) {
                        synchronized(lock) {
                            stateMachine.onStartDispatchFailed()
                        }
                    }
                }
                is KeepAliveSyncAction.UpdateNotification -> {
                    postNotificationUpdate(context, syncAction.runningCount, syncAction.waitingCount)
                }
                KeepAliveSyncAction.StopService -> {
                    runCatching {
                        context.stopService(Intent(context, KettuKeepAliveService::class.java))
                    }.onFailure { t ->
                        Log.w(TAG, "Failed to stop keep-alive service", t)
                    }
                }
            }
        }

        private fun hasNotificationPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }

        @SuppressLint("MissingPermission")
        private fun postNotificationUpdate(context: Context, runningCount: Int, waitingCount: Int) {
            if (!hasNotificationPermission(context)) return
            ensureChannel(context)
            val notification = buildNotification(context, runningCount, waitingCount)
            runCatching {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            }.onFailure { t ->
                Log.w(TAG, "Failed to update keep-alive notification", t)
            }
        }

        private fun buildNotification(
            context: Context,
            runningCount: Int,
            waitingCount: Int,
        ): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPi = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            // 通过广播接收器停止保活，避免在进程已退后台且服务已停时触发 PendingIntent.getService 失败
            val stopIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_STOP_BROADCAST
            }
            val stopPi = PendingIntent.getBroadcast(
                context,
                NOTIFICATION_ID + 1,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val isZh = KettuStrings.isChinese()
            val title = if (isZh) "Kettu 正在保持后台连接" else "Kettu is keeping connections active"
            val parts = buildList {
                if (runningCount > 0) {
                    add(if (isZh) "$runningCount 个会话运行中" else "$runningCount running")
                }
                if (waitingCount > 0) {
                    add(if (isZh) "$waitingCount 个请求待审批" else "$waitingCount waiting")
                }
            }
            val body = if (parts.isNotEmpty()) {
                parts.joinToString(" · ")
            } else {
                if (isZh) "空闲后将自动断开保活" else "Stops automatically when idle"
            }
            val stopLabel = if (isZh) "停止保活" else "Stop"

            return NotificationCompat.Builder(context, CHANNEL_KEEP_ALIVE)
                .setSmallIcon(R.drawable.ic_notification_icon)
                .setContentTitle(title)
                .setContentText(body)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setContentIntent(openPi)
                .addAction(0, stopLabel, stopPi)
                .build()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val isStopAction = intent?.action == ACTION_STOP
        val fallbackRunning = intent?.getIntExtra(EXTRA_RUNNING_COUNT, 0) ?: 0
        val fallbackWaiting = intent?.getIntExtra(EXTRA_WAITING_COUNT, 0) ?: 0

        val commandAction = synchronized(lock) {
            stateMachine.onServiceStartCommand(
                isStopAction = isStopAction,
                fallbackRunning = fallbackRunning,
                fallbackWaiting = fallbackWaiting,
            )
        }

        when (commandAction) {
            is KeepAliveCommandAction.StopSelf -> {
                stopServiceCleanly(wasForeground = commandAction.wasForeground, startId = startId)
                return START_NOT_STICKY
            }
            is KeepAliveCommandAction.PromoteToForeground -> {
                ensureChannel(this)
                val notification = buildNotification(
                    context = this,
                    runningCount = commandAction.runningCount,
                    waitingCount = commandAction.waitingCount,
                )
                val promoted = try {
                    val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
                    } else {
                        0
                    }
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
                    true
                } catch (t: Throwable) {
                    // 服务由 startService() 拉起，晋升失败时仅记录日志并安全退出，不会触发系统崩溃
                    Log.w(TAG, "Failed to promote keep-alive service to foreground", t)
                    false
                }

                val postPromoteAction: KeepAlivePromoteAction
                var refreshCounts: Pair<Int, Int>? = null
                synchronized(lock) {
                    postPromoteAction = stateMachine.onPromoteResult(succeeded = promoted)
                    when (postPromoteAction) {
                        KeepAlivePromoteAction.KeepRunning -> {
                            activeService = this
                            val running = stateMachine.state as? KeepAliveState.Running
                            if (running != null &&
                                (running.runningCount != commandAction.runningCount ||
                                    running.waitingCount != commandAction.waitingCount)
                            ) {
                                refreshCounts = running.runningCount to running.waitingCount
                            }
                        }
                        is KeepAlivePromoteAction.StopSelf -> {
                            if (activeService === this) {
                                activeService = null
                            }
                        }
                    }
                }

                when (postPromoteAction) {
                    KeepAlivePromoteAction.KeepRunning -> {
                        refreshCounts?.let { (runningCount, waitingCount) ->
                            postNotificationUpdate(this, runningCount, waitingCount)
                        }
                    }
                    is KeepAlivePromoteAction.StopSelf -> {
                        stopServiceCleanly(wasForeground = postPromoteAction.wasForeground, startId = startId)
                    }
                }
                return START_NOT_STICKY
            }
        }
    }

    private fun stopServiceCleanly(wasForeground: Boolean, startId: Int) {
        if (wasForeground) {
            runCatching {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
        }
        synchronized(lock) {
            if (activeService === this) {
                activeService = null
            }
        }
        stopSelf(startId)
    }

    override fun onDestroy() {
        synchronized(lock) {
            if (activeService === this) {
                activeService = null
                stateMachine.onServiceDestroyed()
            }
        }
        super.onDestroy()
    }
}
