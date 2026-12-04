package sh.kettu.android.system

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.kettu.android.R
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.MainActivity
import sh.kettu.android.theme.DarkKettuColors
import sh.kettu.android.theme.KettuColors
import sh.kettu.android.theme.LightKettuColors
import sh.kettu.kit.model.PlanItem

/**
 * Renders Android 16+ (API 36) standard Promoted Ongoing Live Updates (`POST_PROMOTED_NOTIFICATIONS`
 * + `Notification.ProgressStyle` + `setShortCriticalText`) without any OEM SDKs or polling.
 *
 * Uses dedicated notification ID [LIVE_PROMOTED_NOTIFICATION_ID] so [KettuKeepAliveService] can
 * attach `startForeground()` directly to the active Live Update notification when backgrounded.
 */
class LiveUpdatesController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onTransientExpired: () -> Unit,
) {
    companion object {
        const val CHANNEL_LIVE_PROMOTED = "kettu_live_promoted"
        const val LIVE_PROMOTED_NOTIFICATION_ID = 90011
        const val ACTION_LIVE_UPDATE_DISMISSED = "sh.kettu.android.action.LIVE_UPDATE_DISMISSED"
        const val EXTRA_DISMISSED_KEY = "live_dismissed_key"
        const val EXTRA_OPEN_OVERVIEW = "open_overview"

        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
        private const val SEGMENT_UNIT = 100
        private const val MAX_PLAN_SEGMENTS = 12
        private const val MAX_MILESTONE_POINTS = 8
        private const val MAX_MULTI_SEGMENTS = 12
        private const val DISMISS_REQUEST_CODE = 90012

        /** Returns true on Android 16 (API 36) and later where Promoted Live Updates are supported. */
        fun supportsPromotedLiveUpdates(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

        /** Checks whether the user currently allows promoted live update notifications in Android settings. */
        fun canPostPromotedNotifications(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return false
            return runCatching {
                context.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications() == true
            }.getOrDefault(false)
        }

        /**
         * Registers the dedicated silent `IMPORTANCE_DEFAULT` promoted Live Updates channel on API 36+.
         * Sound and vibration remain exclusively on `CHANNEL_ATTENTION` and `CHANNEL_UPDATES`.
         */
        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_LIVE_PROMOTED,
                KettuStrings.t("Live updates"),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = KettuStrings.t("Live status for active sessions and pending requests")
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private data class RenderKey(
        val phase: LiveUpdatePhase,
        val leadKey: String?,
        val redacted: Boolean,
        val isHeterogeneous: Boolean,
        val title: String,
        val body: String,
        val subText: String?,
        val chipText: String,
        val planSignature: String?,
        val activeSignature: String,
        val startedAtMs: Long,
        val tapTarget: LiveTapTarget?,
        val localeTag: String,
        val isDark: Boolean,
    )

    private val iconRasterizer = LiveUpdateIconRasterizer(context)
    private val lock = Any()
    private var lastRenderKey: RenderKey? = null
    private var activeNotification: Notification? = null
    private var activeIsOngoingSession: Boolean = false
    private var expiryJob: Job? = null

    /** Returns the currently posted Live Update notification for [KettuKeepAliveService] single-island attach. */
    fun currentActiveNotification(): KettuKeepAliveService.ActiveLiveUpdate? = synchronized(lock) {
        val notif = activeNotification ?: return@synchronized null
        if (!activeIsOngoingSession) return@synchronized null
        KettuKeepAliveService.ActiveLiveUpdate(LIVE_PROMOTED_NOTIFICATION_ID, notif)
    }

    /** Renders or cancels the Android 16+ Promoted Live Update notification for [state]. */
    @SuppressLint("MissingPermission")
    fun render(
        state: LiveUpdateState,
        enabled: Boolean,
        hasPermission: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (!supportsPromotedLiveUpdates()) return

        if (!enabled || !hasPermission || state.phase == LiveUpdatePhase.IDLE) {
            cancel()
            return
        }

        ensureChannel(context)
        val isDark = isNightMode()
        val palette = if (isDark) DarkKettuColors else LightKettuColors
        val content = buildContent(state, nowMs)
        val planSig = LiveUpdateReducer.planSignature(state.leadPlan, state.leadPlanItems)
        val activeSig = if (state.isMultiAgent) {
            state.activeItems.take(MAX_MULTI_SEGMENTS).joinToString(",") {
                "${it.key}:${if (it.isWaiting) "w" else "r"}:${it.redacted}"
            }
        } else {
            ""
        }
        val key = RenderKey(
            phase = state.phase,
            leadKey = state.leadKey,
            redacted = state.redacted,
            isHeterogeneous = state.isHeterogeneous,
            title = content.title,
            body = content.body,
            subText = content.subText,
            chipText = content.chipText,
            planSignature = planSig,
            activeSignature = activeSig,
            startedAtMs = state.startedAtMs,
            tapTarget = state.tapTarget,
            localeTag = if (KettuStrings.isChinese()) "zh" else "en",
            isDark = isDark,
        )

        val shouldPost = synchronized(lock) {
            if (lastRenderKey == key && activeNotification != null) {
                false
            } else {
                lastRenderKey = key
                true
            }
        }
        scheduleExpiryIfNeeded(state.expiresAtMs, nowMs)
        if (!shouldPost) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val notification = buildPromotedNotification(state, content, palette, isDark, nowMs)
            synchronized(lock) {
                activeNotification = notification
                activeIsOngoingSession = state.isActive
            }
            runCatching {
                NotificationManagerCompat.from(context).notify(LIVE_PROMOTED_NOTIFICATION_ID, notification)
            }
            if (state.isActive) {
                KettuKeepAliveService.attachToLiveUpdateIfRunning(LIVE_PROMOTED_NOTIFICATION_ID, notification)
            }
        }
    }

    /** Detaches keep-alive if needed and cancels the promoted Live Update notification. */
    fun cancel() {
        expiryJob?.cancel()
        expiryJob = null
        val hadActive = synchronized(lock) {
            val prev = activeNotification != null || lastRenderKey != null
            lastRenderKey = null
            activeNotification = null
            activeIsOngoingSession = false
            prev
        }
        KettuKeepAliveService.detachIfUsing(LIVE_PROMOTED_NOTIFICATION_ID)
        if (hadActive || supportsPromotedLiveUpdates()) {
            runCatching {
                NotificationManagerCompat.from(context).cancel(LIVE_PROMOTED_NOTIFICATION_ID)
            }
        }
    }

    private fun scheduleExpiryIfNeeded(expiresAtMs: Long?, nowMs: Long) {
        expiryJob?.cancel()
        expiryJob = null
        if (expiresAtMs == null) return
        val remainingMs = (expiresAtMs - nowMs).coerceAtLeast(250L)
        expiryJob = scope.launch {
            delay(remainingMs)
            onTransientExpired()
        }
    }

    private data class RenderedContent(
        val title: String,
        val body: String,
        val expandedBody: String,
        val subText: String?,
        val chipText: String,
        val redactedTitle: String,
        val redactedBody: String,
    )

    private fun buildContent(state: LiveUpdateState, nowMs: Long): RenderedContent {
        val hostName = state.leadHostName.orEmpty().ifBlank { KettuStrings.t("Kettu") }
        val chip = buildShortCriticalChip(state, nowMs)
        val redactedTitle = buildRedactedTitle(state, hostName)
        val redactedBody = buildRedactedBody(state, nowMs)

        if (state.redacted) {
            return RenderedContent(
                title = redactedTitle,
                body = redactedBody,
                expandedBody = redactedBody,
                subText = null,
                chipText = chip,
                redactedTitle = redactedTitle,
                redactedBody = redactedBody,
            )
        }

        if (state.isMultiAgent) {
            val title = buildMultiAgentTitle(state)
            val compactBody = buildMultiAgentSummary(state)
            val distinctHosts = state.activeItems.map { it.hostName }.distinct()
            val subText = if (distinctHosts.size == 1) distinctHosts.first() else null
            return RenderedContent(
                title = title,
                body = compactBody,
                expandedBody = compactBody,
                subText = subText,
                chipText = chip,
                redactedTitle = redactedTitle,
                redactedBody = redactedBody,
            )
        }

        val sessionTitle = state.leadTitle.orEmpty().ifBlank { KettuStrings.t("Untitled session") }
        val agentLabel = state.leadAgentName?.takeIf { it.isNotBlank() }
        val subText = listOfNotNull(agentLabel, state.leadHostName?.takeIf { it.isNotBlank() })
            .joinToString(" · ")
            .ifBlank { null }

        return when (state.phase) {
            LiveUpdatePhase.WAITING -> {
                val detail = state.leadDescription?.takeIf { it.isNotBlank() }
                    ?: state.leadPlan?.current?.text?.takeIf { it.isNotBlank() }
                    ?: state.leadUserPrompt?.takeIf { it.isNotBlank() }
                    ?: KettuStrings.t("Waiting for approval")
                val body = LiveUpdateMarkdown.cleanSingleLine(detail, 140)
                RenderedContent(
                    title = sessionTitle,
                    body = body,
                    expandedBody = body,
                    subText = subText,
                    chipText = chip,
                    redactedTitle = redactedTitle,
                    redactedBody = redactedBody,
                )
            }

            LiveUpdatePhase.RUNNING -> {
                val plan = state.leadPlan
                val currentStepText = plan?.current?.text?.takeIf { it.isNotBlank() }
                    ?: state.leadPlanItems.firstOrNull { it.status == PlanItem.Status.IN_PROGRESS }?.content
                val body = when {
                    plan != null && plan.total > 0 && !currentStepText.isNullOrBlank() ->
                        KettuStrings.tf(
                            "Step %lld/%lld · %@",
                            (plan.done + 1).coerceAtMost(plan.total),
                            plan.total,
                            LiveUpdateMarkdown.cleanSingleLine(currentStepText, 96),
                        )
                    plan != null && plan.total > 0 ->
                        KettuStrings.tf("%lld/%lld steps", plan.done, plan.total)
                    !state.leadUserPrompt.isNullOrBlank() ->
                        LiveUpdateMarkdown.cleanSingleLine(state.leadUserPrompt, 140)
                    !state.leadDescription.isNullOrBlank() ->
                        LiveUpdateMarkdown.cleanSingleLine(state.leadDescription, 140)
                    else -> KettuStrings.t("Working…")
                }
                RenderedContent(
                    title = sessionTitle,
                    body = body,
                    expandedBody = body,
                    subText = subText,
                    chipText = chip,
                    redactedTitle = redactedTitle,
                    redactedBody = redactedBody,
                )
            }

            LiveUpdatePhase.DONE -> {
                val summary = state.leadReplySummary?.takeIf { it.isNotBlank() }
                    ?: state.leadPlan?.takeIf { it.total > 0 }?.let {
                        KettuStrings.tf("Completed %lld/%lld steps", it.done, it.total)
                    }
                    ?: KettuStrings.t("Turn finished")
                val expandedParts = buildList {
                    state.leadUserPrompt?.takeIf { it.isNotBlank() }?.let { prompt ->
                        if (summary != prompt) add(LiveUpdateMarkdown.cleanSingleLine(prompt, 90))
                    }
                    add(summary)
                }
                RenderedContent(
                    title = sessionTitle,
                    body = summary,
                    expandedBody = expandedParts.joinToString("\n"),
                    subText = subText,
                    chipText = chip,
                    redactedTitle = redactedTitle,
                    redactedBody = redactedBody,
                )
            }

            LiveUpdatePhase.ERROR -> {
                val countdown = LiveUpdateReducer.formatLimitCountdown(state.limitResetsAtMs, nowMs)
                val body = when {
                    !state.limitLabel.isNullOrBlank() && countdown != null ->
                        KettuStrings.tf("%@ limit reached · resets in %@", state.limitLabel, countdown)
                    !state.limitLabel.isNullOrBlank() ->
                        KettuStrings.tf("%@ limit reached", state.limitLabel)
                    state.limitResetsAtMs != null && countdown != null ->
                        KettuStrings.tf("Plan limit reached · resets in %@", countdown)
                    state.limitResetsAtMs != null ->
                        KettuStrings.t("Plan limit reached")
                    !state.leadError.isNullOrBlank() ->
                        LiveUpdateMarkdown.summarize(state.leadError, 160)
                    else -> KettuStrings.t("Session needs attention")
                }
                RenderedContent(
                    title = sessionTitle,
                    body = body,
                    expandedBody = body,
                    subText = subText,
                    chipText = chip,
                    redactedTitle = redactedTitle,
                    redactedBody = redactedBody,
                )
            }

            LiveUpdatePhase.IDLE -> RenderedContent(
                title = hostName,
                body = "",
                expandedBody = "",
                subText = null,
                chipText = "",
                redactedTitle = hostName,
                redactedBody = "",
            )
        }
    }

    private fun buildShortCriticalChip(state: LiveUpdateState, nowMs: Long): String {
        if (state.isMultiAgent) {
            return when {
                state.waitingSessionCount > 0 && state.runningSessionCount > 0 ->
                    KettuStrings.tf("%lldw·%lldr", state.waitingSessionCount, state.runningSessionCount)
                state.waitingSessionCount > 0 ->
                    KettuStrings.tf("%lld wait", state.waitingSessionCount)
                else ->
                    KettuStrings.tf("%lld run", state.runningSessionCount)
            }
        }
        return when (state.phase) {
            LiveUpdatePhase.WAITING -> KettuStrings.t("Needs OK")
            LiveUpdatePhase.RUNNING -> {
                val plan = state.leadPlan
                if (!state.redacted && plan != null && plan.total > 0) {
                    "${plan.done}/${plan.total}"
                } else {
                    KettuStrings.t("Running")
                }
            }
            LiveUpdatePhase.DONE -> KettuStrings.t("Done")
            LiveUpdatePhase.ERROR -> {
                val shortCountdown = LiveUpdateReducer.formatShortLimitCountdown(state.limitResetsAtMs, nowMs)
                when {
                    shortCountdown != null -> shortCountdown
                    state.limitResetsAtMs != null || !state.limitLabel.isNullOrBlank() -> KettuStrings.t("Limit")
                    else -> KettuStrings.t("Error")
                }
            }
            LiveUpdatePhase.IDLE -> ""
        }
    }

    private fun buildMultiAgentTitle(state: LiveUpdateState): String = when {
        state.waitingSessionCount > 0 && state.runningSessionCount > 0 ->
            KettuStrings.tf("%lld waiting · %lld running", state.waitingSessionCount, state.runningSessionCount)
        state.waitingSessionCount > 0 ->
            KettuStrings.tf("%lld sessions waiting", state.waitingSessionCount)
        else ->
            KettuStrings.tf("%lld sessions running", state.runningSessionCount)
    }

    private fun buildMultiAgentSummary(state: LiveUpdateState): String {
        val visible = state.activeItems.take(LiveUpdateReducer.MAX_ACTIVE_SUMMARY_ITEMS)
        val parts = visible.map { item ->
            val label = if (item.redacted) {
                item.hostName
            } else {
                LiveUpdateMarkdown.cleanSingleLine(
                    item.title.orEmpty().ifBlank { KettuStrings.t("Untitled session") },
                    maxChars = 32,
                )
            }
            when {
                item.isWaiting -> "$label (${KettuStrings.t("Needs OK")})"
                !item.redacted && item.plan != null && item.plan.total > 0 ->
                    "$label (${item.plan.done}/${item.plan.total})"
                else -> label
            }
        }.toMutableList()
        val remaining = state.activeItems.size - visible.size
        if (remaining > 0) {
            parts.add(KettuStrings.tf("+%lld more", remaining))
        }
        return parts.joinToString(" · ").ifBlank { KettuStrings.t("Tap to view in Kettu") }
    }

    private fun buildRedactedTitle(state: LiveUpdateState, hostName: String): String {
        if (state.isMultiAgent) return buildMultiAgentTitle(state)
        return when (state.phase) {
            LiveUpdatePhase.WAITING -> if (state.waitingRequestCount <= 1) {
                KettuStrings.t("1 request waiting")
            } else {
                KettuStrings.tf("%lld requests waiting", state.waitingRequestCount)
            }
            LiveUpdatePhase.RUNNING -> hostName
            LiveUpdatePhase.DONE -> hostName
            LiveUpdatePhase.ERROR -> hostName
            LiveUpdatePhase.IDLE -> hostName
        }
    }

    private fun buildRedactedBody(state: LiveUpdateState, nowMs: Long): String {
        if (state.isMultiAgent) return KettuStrings.t("Tap to view in Kettu")
        return when (state.phase) {
            LiveUpdatePhase.WAITING -> KettuStrings.t("Tap to answer in Kettu")
            LiveUpdatePhase.RUNNING -> KettuStrings.t("Session running")
            LiveUpdatePhase.DONE -> KettuStrings.t("Turn finished")
            LiveUpdatePhase.ERROR -> {
                val countdown = LiveUpdateReducer.formatLimitCountdown(state.limitResetsAtMs, nowMs)
                if (state.limitResetsAtMs != null && countdown != null) {
                    KettuStrings.tf("Plan limit reached · resets in %@", countdown)
                } else if (state.limitResetsAtMs != null) {
                    KettuStrings.t("Plan limit reached")
                } else {
                    KettuStrings.t("Session needs attention")
                }
            }
            LiveUpdatePhase.IDLE -> ""
        }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun buildPromotedNotification(
        state: LiveUpdateState,
        content: RenderedContent,
        palette: KettuColors,
        isDark: Boolean,
        nowMs: Long,
    ): Notification {
        val useBrandFallback = state.redacted || state.isHeterogeneous
        val contentPi = buildTapPendingIntent(state.tapTarget)
        val accentColor = accentColorFor(state.phase, palette)

        val builder = Notification.Builder(context, CHANNEL_LIVE_PROMOTED)
            .setSmallIcon(iconRasterizer.smallIcon(state.leadAgentId, useBrandFallback))
            .setLargeIcon(iconRasterizer.largeIcon(state.leadAgentId, useBrandFallback, isDark))
            .setContentTitle(content.title.ifBlank { KettuStrings.t("Kettu") })
            .setContentText(content.body)
            .setShortCriticalText(content.chipText)
            .setOngoing(true)
            .setColorized(false)
            .setOnlyAlertOnce(true)
            .setColor(accentColor)
            .setCategory(if (state.isActive) Notification.CATEGORY_PROGRESS else Notification.CATEGORY_STATUS)
            .setContentIntent(contentPi)
            .addExtras(Bundle().apply { putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true) })

        if (!content.subText.isNullOrBlank()) {
            builder.setSubText(content.subText)
        }

        val timestamp = if (state.isActive) {
            state.startedAtMs.takeIf { it > 0L } ?: nowMs
        } else {
            state.endedAtMs?.takeIf { it > 0L } ?: nowMs
        }
        builder
            .setWhen(timestamp)
            .setShowWhen(true)
            .setUsesChronometer(state.isActive)

        // Apply Android 16 ProgressStyle for active sessions (real segments or indeterminate),
        // and BigTextStyle for transient DONE/ERROR cards.
        if (state.isActive) {
            val trackerIcon = iconRasterizer.progressTrackerIcon(
                agentId = state.leadAgentId,
                useBrandFallback = useBrandFallback,
                accentColor = accentColor,
                isDark = isDark,
            )
            builder.setStyle(buildActiveProgressStyle(state, palette, trackerIcon))
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(content.expandedBody))
            val remainingMs = state.expiresAtMs?.let { (it - nowMs).coerceAtLeast(1_000L) }
            if (remainingMs != null) {
                builder.setTimeoutAfter(remainingMs)
            }
            builder.setDeleteIntent(buildDismissPendingIntent(state.leadKey))
        }

        // Lock Screen visibility: VISIBILITY_PUBLIC when details are explicitly enabled so Android 16
        // displays the Live Update card on Lock Screen/AOD; VISIBILITY_PRIVATE + redacted main & public
        // version when details are hidden.
        if (state.redacted) {
            val publicVersion = Notification.Builder(context, CHANNEL_LIVE_PROMOTED)
                .setSmallIcon(R.drawable.ic_notification_icon)
                .setContentTitle(content.redactedTitle.ifBlank { KettuStrings.t("Kettu") })
                .setContentText(content.redactedBody)
                .setOngoing(true)
                .setColorized(false)
                .setContentIntent(contentPi)
                .setWhen(timestamp)
                .setShowWhen(true)
                .setUsesChronometer(state.isActive)
                .build()
            builder
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
        } else {
            builder.setVisibility(Notification.VISIBILITY_PUBLIC)
        }

        return builder.build()
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun buildActiveProgressStyle(
        state: LiveUpdateState,
        palette: KettuColors,
        trackerIcon: android.graphics.drawable.Icon,
    ): Notification.ProgressStyle {
        val waitingColor = palette.limitWarn.toArgb()
        val runningColor = palette.control.toArgb()
        val completedColor = palette.ok.toArgb()
        val pendingColor = palette.track.toArgb()

        // Multi-agent aggregation: one colored segment per active session (Amber waiting, Blue running).
        if (state.isMultiAgent) {
            val style = Notification.ProgressStyle()
                .setStyledByProgress(false)
                .setProgress(0)
                .setProgressTrackerIcon(trackerIcon)
            val segments = state.activeItems.take(MAX_MULTI_SEGMENTS)
            for (item in segments) {
                val color = if (item.isWaiting) waitingColor else runningColor
                style.addProgressSegment(Notification.ProgressStyle.Segment(SEGMENT_UNIT).setColor(color))
            }
            return style
        }

        // Single active session with real detailed PlanItems (2..12 steps).
        val activeColor = if (state.phase == LiveUpdatePhase.WAITING) waitingColor else runningColor
        val items = state.leadPlanItems
        if (!state.redacted && items.size in 2..MAX_PLAN_SEGMENTS) {
            val style = Notification.ProgressStyle()
                .setStyledByProgress(false)
                .setProgressTrackerIcon(trackerIcon)
            var completedCount = 0
            var hasInProgress = false
            items.forEachIndexed { idx, item ->
                val segColor = when (item.status) {
                    PlanItem.Status.COMPLETED -> {
                        completedCount++
                        completedColor
                    }
                    PlanItem.Status.IN_PROGRESS -> {
                        hasInProgress = true
                        activeColor
                    }
                    PlanItem.Status.PENDING -> pendingColor
                }
                style.addProgressSegment(Notification.ProgressStyle.Segment(SEGMENT_UNIT).setColor(segColor))
                if (items.size <= MAX_MILESTONE_POINTS && idx < items.lastIndex) {
                    val pointColor = if (item.status == PlanItem.Status.COMPLETED) completedColor else pendingColor
                    style.addProgressPoint(
                        Notification.ProgressStyle.Point((idx + 1) * SEGMENT_UNIT).setColor(pointColor),
                    )
                }
            }
            val totalSpan = items.size * SEGMENT_UNIT
            val progressPos = (completedCount * SEGMENT_UNIT + if (hasInProgress) SEGMENT_UNIT / 2 else 0)
                .coerceIn(0, totalSpan)
            style.setProgress(progressPos)
            return style
        }

        // Single active session with summary PlanProgress (2..12 steps or >12 steps).
        val plan = state.leadPlan
        if (!state.redacted && plan != null && plan.total >= 2) {
            if (plan.total <= MAX_PLAN_SEGMENTS) {
                val done = plan.done.coerceIn(0, plan.total)
                val style = Notification.ProgressStyle()
                    .setStyledByProgress(false)
                    .setProgressTrackerIcon(trackerIcon)
                for (idx in 0 until plan.total) {
                    val segColor = when {
                        idx < done -> completedColor
                        idx == done -> activeColor
                        else -> pendingColor
                    }
                    style.addProgressSegment(Notification.ProgressStyle.Segment(SEGMENT_UNIT).setColor(segColor))
                    if (plan.total <= MAX_MILESTONE_POINTS && idx < plan.total - 1) {
                        val pointColor = if (idx < done) completedColor else pendingColor
                        style.addProgressPoint(
                            Notification.ProgressStyle.Point((idx + 1) * SEGMENT_UNIT).setColor(pointColor),
                        )
                    }
                }
                val totalSpan = plan.total * SEGMENT_UNIT
                val progressPos = (done * SEGMENT_UNIT + if (done < plan.total) SEGMENT_UNIT / 2 else 0)
                    .coerceIn(0, totalSpan)
                style.setProgress(progressPos)
                return style
            } else {
                val done = plan.done.coerceIn(0, plan.total)
                return Notification.ProgressStyle()
                    .setStyledByProgress(true)
                    .setProgressTrackerIcon(trackerIcon)
                    .addProgressSegment(Notification.ProgressStyle.Segment(plan.total).setColor(completedColor))
                    .setProgress(done)
            }
        }

        // No real multi-step plan: use native indeterminate ProgressStyle without fabricating percentages.
        return Notification.ProgressStyle()
            .setProgressIndeterminate(true)
            .setProgressTrackerIcon(trackerIcon)
    }

    private fun accentColorFor(phase: LiveUpdatePhase, palette: KettuColors): Int = when (phase) {
        LiveUpdatePhase.WAITING -> palette.limitWarn.toArgb()
        LiveUpdatePhase.RUNNING -> palette.control.toArgb()
        LiveUpdatePhase.DONE -> palette.ok.toArgb()
        LiveUpdatePhase.ERROR -> palette.dangerStrong.toArgb()
        LiveUpdatePhase.IDLE -> palette.fox.toArgb()
    }

    private fun buildTapPendingIntent(target: LiveTapTarget?): PendingIntent {
        val intent = when (target) {
            is LiveTapTarget.Session -> KettuNotificationManager.sessionIntent(context, target.hostId, target.sessionId)
            LiveTapTarget.Overview -> Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_OVERVIEW, true)
            }
            null -> Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
        return PendingIntent.getActivity(
            context,
            LIVE_PROMOTED_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildDismissPendingIntent(leadKey: String?): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_LIVE_UPDATE_DISMISSED
            if (leadKey != null) putExtra(EXTRA_DISMISSED_KEY, leadKey)
        }
        return PendingIntent.getBroadcast(
            context,
            DISMISS_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun isNightMode(): Boolean {
        val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return nightMask == Configuration.UI_MODE_NIGHT_YES
    }
}
