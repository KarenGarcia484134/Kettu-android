package sh.kettu.android.system

import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.PlanItem
import sh.kettu.kit.model.PlanProgress
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.push.HostAttention
import sh.kettu.kit.push.NotificationChoices

/** Live Update lifecycle phases ordered by display priority: WAITING > RUNNING > ERROR > DONE > IDLE. */
enum class LiveUpdatePhase {
    IDLE,
    WAITING,
    RUNNING,
    DONE,
    ERROR,
}

/** Tap destination when the user opens a Live Update notification. */
sealed interface LiveTapTarget {
    data class Session(val hostId: String, val sessionId: String) : LiveTapTarget
    data object Overview : LiveTapTarget
}

/** 单会话待审批请求的快捷操作载荷与可读摘要（来源于主机 Attention 提醒或活跃会话待办）。 */
data class LivePendingApproval(
    val allowOnce: HostAttention.AllowOnce? = null,
    val summary: String? = null,
)

/** Pure JVM snapshot of a single session used as input to [LiveUpdateReducer]. */
data class LiveSessionSnapshot(
    val hostId: String,
    val hostName: String,
    val sessionId: String,
    val agentId: String,
    val agentName: String? = null,
    val title: String? = null,
    val description: String? = null,
    val status: SessionStatus,
    val attention: SessionAttention = SessionAttention.NONE,
    val permissionCount: Int = 0,
    val origin: SessionOrigin = SessionOrigin.USER,
    val missing: Boolean = false,
    val archived: Boolean = false,
    val prepared: Boolean = false,
    val updatedAtMs: Long = 0L,
    val turnStartedAtMs: Long? = null,
    val plan: PlanProgress? = null,
    val lastTurn: LastTurn? = null,
    val isShowingInForeground: Boolean = false,
    val choices: NotificationChoices = NotificationChoices(),
    val hostOnline: Boolean = true,
    val pendingApproval: LivePendingApproval? = null,
) {
    val key: String get() = "$hostId:$sessionId"

    val harness: String get() = agentId.substringBefore("~").ifBlank { agentId }

    val isWaiting: Boolean
        get() = permissionCount > 0 || status == SessionStatus.AWAITING_PERMISSION

    val effectivePermissionCount: Int
        get() = if (permissionCount > 0) permissionCount else if (status == SessionStatus.AWAITING_PERMISSION) 1 else 0

    val isActiveRunning: Boolean
        get() = status == SessionStatus.RUNNING && !isWaiting
}

/** On-demand fetched digest data for a single lead session. */
data class LiveSessionDigest(
    val userPrompt: String? = null,
    val promptTurnKey: String? = null,
    val replySummary: String? = null,
    val replyTurnKey: String? = null,
    val planItems: List<PlanItem> = emptyList(),
    val planSignature: String? = null,
)

/** Compact representation of one active session in a multi-agent aggregation card. */
data class LiveActiveSessionItem(
    val key: String,
    val hostId: String,
    val sessionId: String,
    val hostName: String,
    val agentId: String,
    val agentName: String?,
    val title: String?,
    val isWaiting: Boolean,
    val permissionCount: Int,
    val plan: PlanProgress?,
    val startedAtMs: Long,
    val redacted: Boolean,
)

/** Reduced, render-ready Live Update state produced by [LiveUpdateReducer]. */
data class LiveUpdateState(
    val phase: LiveUpdatePhase = LiveUpdatePhase.IDLE,
    val leadKey: String? = null,
    val leadHostId: String? = null,
    val leadHostName: String? = null,
    val leadSessionId: String? = null,
    val leadAgentId: String? = null,
    val leadAgentName: String? = null,
    val leadTitle: String? = null,
    val leadDescription: String? = null,
    val leadUserPrompt: String? = null,
    val leadReplySummary: String? = null,
    val leadPlan: PlanProgress? = null,
    val leadPlanItems: List<PlanItem> = emptyList(),
    val leadError: String? = null,
    val limitLabel: String? = null,
    val limitResetsAtMs: Long? = null,
    val startedAtMs: Long = 0L,
    val endedAtMs: Long? = null,
    val expiresAtMs: Long? = null,
    val waitingSessionCount: Int = 0,
    val waitingRequestCount: Int = 0,
    val runningSessionCount: Int = 0,
    val totalActiveCount: Int = 0,
    val activeItems: List<LiveActiveSessionItem> = emptyList(),
    val isHeterogeneous: Boolean = false,
    val tapTarget: LiveTapTarget? = null,
    val redacted: Boolean = false,
    val leadAllowOnce: HostAttention.AllowOnce? = null,
    val leadApprovalSummary: String? = null,
    val requireBiometricForAllow: Boolean = false,
    val canFetchDigest: Boolean = false,
    val digestTurnKey: String? = null,
    val digestPlanSignature: String? = null,
    val digestTerminalKey: String? = null,
) {
    val isActive: Boolean
        get() = phase == LiveUpdatePhase.WAITING || phase == LiveUpdatePhase.RUNNING

    val isTransient: Boolean
        get() = phase == LiveUpdatePhase.DONE || phase == LiveUpdatePhase.ERROR

    val isMultiAgent: Boolean
        get() = isActive && totalActiveCount >= 2

    companion object {
        val Idle = LiveUpdateState()
    }
}

/** Pure Markdown-to-plain-text summarizer for notification prompts and reply digests. */
object LiveUpdateMarkdown {
    private val FENCED_CODE_REGEX = Regex("""```[^\n]*\n?[\s\S]*?```""")
    private val IMAGE_REGEX = Regex("""!\[([^]]*)]\([^)]*\)""")
    private val LINK_REGEX = Regex("""\[([^]]+)]\([^)]*\)""")
    private val INLINE_CODE_REGEX = Regex("""`([^`]+)`""")
    private val HEADING_REGEX = Regex("""(?m)^\s{0,3}#{1,6}\s+""")
    private val BLOCKQUOTE_REGEX = Regex("""(?m)^\s*>\s?""")
    private val LIST_PREFIX_REGEX = Regex("""(?m)^\s*(?:[-*+]|\d+\.)\s+""")
    private val EMPHASIS_REGEX = Regex("""(\*\*|__|~~|\*|_)""")
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val HORIZONTAL_RULE_REGEX = Regex("""(?m)^\s*([-*_]){3,}\s*$""")
    private val MULTISPACE_REGEX = Regex("""\s+""")

    /** Strips Markdown syntax and collapses whitespace into a concise single-line summary. */
    fun summarize(raw: String?, maxChars: Int = 180): String {
        if (raw.isNullOrBlank()) return ""
        var text = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        text = FENCED_CODE_REGEX.replace(text, " ")
        text = IMAGE_REGEX.replace(text) { it.groupValues[1] }
        text = LINK_REGEX.replace(text) { it.groupValues[1] }
        text = INLINE_CODE_REGEX.replace(text) { it.groupValues[1] }
        text = HORIZONTAL_RULE_REGEX.replace(text, " ")
        text = HEADING_REGEX.replace(text, "")
        text = BLOCKQUOTE_REGEX.replace(text, "")
        text = LIST_PREFIX_REGEX.replace(text, "")
        text = HTML_TAG_REGEX.replace(text, " ")
        text = EMPHASIS_REGEX.replace(text, "")
        text = MULTISPACE_REGEX.replace(text, " ").trim()
        return truncate(text, maxChars)
    }

    /** Cleans a short prompt or step line without stripping benign punctuation. */
    fun cleanSingleLine(raw: String?, maxChars: Int = 120): String {
        if (raw.isNullOrBlank()) return ""
        val collapsed = MULTISPACE_REGEX.replace(raw, " ").trim()
        return truncate(collapsed, maxChars)
    }

    private fun truncate(text: String, maxChars: Int): String {
        if (maxChars <= 1 || text.length <= maxChars) return text
        return text.take(maxChars - 1).trimEnd() + "…"
    }
}

/**
 * Pure JVM state machine reducing all hosts' sessions into a single Android 16+ Live Update state.
 *
 * Enforces:
 * - Priority preemption: WAITING > RUNNING > ERROR > DONE > IDLE.
 * - Sticky lead selection when >= 2 sessions are active to prevent thrashing on streaming updates.
 * - Per-host [NotificationChoices] (muted, permission, turnEnded, errors, details, host-level off)
 *   and global Lock Screen redaction.
 * - Foreground suppression when the active session is currently visible on screen.
 * - Filtering out [SessionOrigin.SUBAGENT], missing, archived, and prepared sessions.
 * - Single-celebration completed-Todo suppression across subsequent turns.
 * - Strict turn-isolated reply summaries and bounded transient TTL / swipe dismissal.
 */
class LiveUpdateReducer {
    companion object {
        const val DONE_TTL_MS = 30_000L
        const val ERROR_TTL_MS = 45_000L
        const val MAX_ACTIVE_SUMMARY_ITEMS = 3

        /** Computes a stable signature for a session's current plan so plan updates can be detected. */
        fun planSignature(plan: PlanProgress?, items: List<PlanItem> = emptyList()): String? {
            if (items.isNotEmpty()) {
                return items.joinToString("|") { "${it.status.rawValue}:${it.content.trim()}" }
            }
            if (plan == null || plan.total <= 0) return null
            val step = plan.current?.let { "${it.index}:${it.text.trim()}" }.orEmpty()
            return "${plan.done}/${plan.total}/$step"
        }

        /** Formats a remaining rate-limit reset duration for card body display, or null if expired. */
        fun formatLimitCountdown(resetsAtMs: Long?, nowMs: Long): String? {
            if (resetsAtMs == null) return null
            val remainMs = resetsAtMs - nowMs
            if (remainMs <= 0L) return null
            val totalMinutes = (remainMs + 59_999L) / 60_000L
            val days = totalMinutes / (24L * 60L)
            val hours = (totalMinutes % (24L * 60L)) / 60L
            val minutes = totalMinutes % 60L
            val isZh = KettuStrings.isChinese()
            return when {
                days > 0L -> if (isZh) {
                    if (hours > 0L) "${days} 天 ${hours} 小时" else "${days} 天"
                } else {
                    if (hours > 0L) "${days}d ${hours}h" else "${days}d"
                }
                hours > 0L -> if (isZh) {
                    if (minutes > 0L) "${hours} 小时 ${minutes} 分钟" else "${hours} 小时"
                } else {
                    if (minutes > 0L) "${hours}h ${minutes}m" else "${hours}h"
                }
                else -> {
                    val m = minutes.coerceAtLeast(1L)
                    if (isZh) "${m} 分钟" else "${m}m"
                }
            }
        }

        /** Formats a compact rate-limit reset chip (<= 7 chars) for the Android 16 status bar capsule. */
        fun formatShortLimitCountdown(resetsAtMs: Long?, nowMs: Long): String? {
            if (resetsAtMs == null) return null
            val remainMs = resetsAtMs - nowMs
            if (remainMs <= 0L) return null
            val totalMinutes = (remainMs + 59_999L) / 60_000L
            val days = totalMinutes / (24L * 60L)
            val hours = (totalMinutes % (24L * 60L)) / 60L
            val minutes = totalMinutes % 60L
            val isZh = KettuStrings.isChinese()
            return when {
                days > 0L -> if (isZh) {
                    if (hours > 0L) "${days}天${hours}时" else "${days}天"
                } else {
                    "${days}d${hours}h"
                }
                hours > 0L -> if (isZh) {
                    if (minutes > 0L) "${hours}时${minutes}分" else "${hours}时"
                } else {
                    if (minutes > 0L) "${hours}h${minutes}m" else "${hours}h"
                }
                else -> {
                    val m = minutes.coerceAtLeast(1L)
                    if (isZh) "${m}分" else "${m}m"
                }
            }
        }
    }

    private data class TrackedActive(
        val key: String,
        val hostId: String,
        val startedAtMs: Long,
        val turnStartedAtMs: Long?,
        val planSignature: String?,
        val planCompleted: Boolean,
    )

    private data class CompletedPlanRecord(
        val signature: String,
        val celebratedTurnStartedAtMs: Long?,
    )

    private data class TransientRecord(
        val phase: LiveUpdatePhase,
        val key: String,
        val hostId: String,
        val hostName: String,
        val sessionId: String,
        val agentId: String,
        val agentName: String?,
        val title: String?,
        val description: String?,
        val error: String?,
        val limitLabel: String?,
        val limitResetsAtMs: Long?,
        val startedAtMs: Long,
        val endedAtMs: Long,
        val expiresAtMs: Long,
        val promptTurnKey: String,
        val terminalKey: String,
        val plan: PlanProgress?,
        val planItems: List<PlanItem>,
        val hostOnline: Boolean,
        val hostDetailsAllowed: Boolean,
    )

    private val trackedActive = LinkedHashMap<String, TrackedActive>()
    private val dismissedTerminals = LinkedHashMap<String, String>()
    private val completedPlansByKey = LinkedHashMap<String, CompletedPlanRecord>()
    private var stickyLeadKey: String? = null
    private var transient: TransientRecord? = null

    /** Reduces the latest cross-host session snapshot into a single renderable [LiveUpdateState]. */
    fun reduce(
        sessions: List<LiveSessionSnapshot>,
        digests: Map<String, LiveSessionDigest> = emptyMap(),
        appInForeground: Boolean,
        showLockScreenDetails: Boolean,
        nowMs: Long,
        requireBiometricForAllow: Boolean = false,
    ): LiveUpdateState {
        val byKey = LinkedHashMap<String, LiveSessionSnapshot>(sessions.size)
        for (s in sessions) {
            byKey[s.key] = s
        }

        // Drop state for sessions that disappeared completely.
        pruneRemovedSessions(byKey.keys)

        // 1. Detect transitions from previously tracked active sessions into terminal states.
        var newestTransition: TransientRecord? = null
        val trackedKeys = trackedActive.keys.toList()
        for (key in trackedKeys) {
            val prev = trackedActive[key] ?: continue
            val current = byKey[key]
            if (current == null || isExcludedSession(current)) {
                trackedActive.remove(key)
                continue
            }
            if (current.isWaiting || current.isActiveRunning) {
                continue
            }

            // Session left active running/waiting state.
            trackedActive.remove(key)

            // Foreground suppression: if the user is looking directly at this session, do not celebrate.
            if (appInForeground && current.isShowingInForeground) {
                val endedAt = current.lastTurn?.endedAt?.toLong() ?: nowMs
                dismissedTerminals[key] = terminalId(endedAt, current.lastTurn?.reason)
                recordCompletedPlanIfFull(key, current.plan, digests[key]?.planItems.orEmpty(), prev.turnStartedAtMs)
                continue
            }

            // Cancelled turns do not pop a transient completion/error card.
            if (current.lastTurn?.reason == LastTurn.Reason.CANCELLED) {
                continue
            }

            val isError = isTerminalError(current)
            val allowedByHost = if (isError) current.choices.errors else current.choices.turnEnded
            if (!allowedByHost) {
                continue
            }

            val endedAt = current.lastTurn?.endedAt?.toLong()?.takeIf { it > 0L } ?: nowMs
            val tId = terminalId(endedAt, current.lastTurn?.reason)
            if (dismissedTerminals[key] == tId) {
                continue
            }

            val phase = if (isError) LiveUpdatePhase.ERROR else LiveUpdatePhase.DONE
            val ttl = if (isError) ERROR_TTL_MS else DONE_TTL_MS
            val digest = digests[key]
            val planItems = digest?.planItems.orEmpty()
            val showCompletedPlan = shouldShowPlanOnTerminal(key, current.plan, planItems, prev.turnStartedAtMs)
            recordCompletedPlanIfFull(key, current.plan, planItems, prev.turnStartedAtMs)

            val candidate = TransientRecord(
                phase = phase,
                key = key,
                hostId = current.hostId,
                hostName = current.hostName,
                sessionId = current.sessionId,
                agentId = current.agentId,
                agentName = current.agentName,
                title = current.title,
                description = current.description,
                error = current.lastTurn?.error,
                limitLabel = current.lastTurn?.limit?.label,
                limitResetsAtMs = current.lastTurn?.limit?.resetsAt?.toLong(),
                startedAtMs = prev.startedAtMs,
                endedAtMs = endedAt,
                expiresAtMs = nowMs + ttl,
                promptTurnKey = "$key:${buildActiveTurnKey(current.turnStartedAtMs ?: prev.turnStartedAtMs)}",
                terminalKey = "$key:$tId",
                plan = if (showCompletedPlan) current.plan else null,
                planItems = if (showCompletedPlan) planItems else emptyList(),
                hostOnline = current.hostOnline,
                hostDetailsAllowed = current.choices.details,
            )

            // Prefer ERROR over DONE if multiple finished in the same tick; otherwise newer endedAt.
            if (newestTransition == null ||
                (candidate.phase == LiveUpdatePhase.ERROR && newestTransition.phase != LiveUpdatePhase.ERROR) ||
                (candidate.phase == newestTransition.phase && candidate.endedAtMs >= newestTransition.endedAtMs)
            ) {
                newestTransition = candidate
            }
        }

        if (newestTransition != null) {
            transient = newestTransition
        }

        // 2. Collect all currently eligible active sessions (WAITING + RUNNING).
        val waitingList = ArrayList<LiveSessionSnapshot>()
        val runningList = ArrayList<LiveSessionSnapshot>()
        for (session in sessions) {
            if (isExcludedSession(session)) continue
            if (!hostAllowsAnyAlerts(session.choices)) continue
            if (!session.isWaiting && !session.isActiveRunning) continue

            // Track even if currently foreground-suppressed so leaving foreground or finishing works smoothly,
            // EXCEPT when permission alerts are disabled for a waiting session.
            val isWaitingEligible = session.isWaiting && session.choices.permission
            val isRunningEligible = session.isActiveRunning
            if (!isWaitingEligible && !isRunningEligible) continue

            val existing = trackedActive[session.key]
            val startedAt = resolveStartTime(session, existing, nowMs)
            val digestItems = digests[session.key]?.planItems.orEmpty()
            val sig = planSignature(session.plan, digestItems)
            val completed = isPlanFullyCompleted(session.plan, digestItems)

            // If a new turn started with a different plan, clear stale completed-plan suppression.
            val prevCompleted = completedPlansByKey[session.key]
            if (prevCompleted != null && (!completed || (sig != null && sig != prevCompleted.signature))) {
                completedPlansByKey.remove(session.key)
            }
            // If an active session transitions to a new turn without passing through IDLE, remember
            // a previously completed plan so it does not falsely celebrate 100% during the new turn.
            if (existing != null &&
                existing.planCompleted &&
                existing.planSignature != null &&
                existing.turnStartedAtMs != null &&
                session.turnStartedAtMs != null &&
                session.turnStartedAtMs != existing.turnStartedAtMs &&
                completed &&
                sig == existing.planSignature
            ) {
                completedPlansByKey[session.key] = CompletedPlanRecord(
                    signature = existing.planSignature,
                    celebratedTurnStartedAtMs = existing.turnStartedAtMs,
                )
            }

            trackedActive[session.key] = TrackedActive(
                key = session.key,
                hostId = session.hostId,
                startedAtMs = startedAt,
                turnStartedAtMs = session.turnStartedAtMs,
                planSignature = sig,
                planCompleted = completed,
            )

            // Clear stale transient if this same session became active again.
            if (transient?.key == session.key) {
                transient = null
            }

            // Foreground suppression: skip presenting sessions the user is actively viewing on screen.
            if (appInForeground && session.isShowingInForeground) {
                continue
            }

            if (isWaitingEligible) {
                waitingList.add(session)
            } else {
                runningList.add(session)
            }
        }

        // 3. If any active sessions exist, active always preempts transient (WAITING > RUNNING).
        val allActive = waitingList + runningList
        if (allActive.isNotEmpty()) {
            // Active sessions clear any prior transient celebration.
            transient = null

            val phase = if (waitingList.isNotEmpty()) LiveUpdatePhase.WAITING else LiveUpdatePhase.RUNNING
            val leadPool = if (waitingList.isNotEmpty()) waitingList else runningList
            val lead = selectStickyLead(leadPool)
            stickyLeadKey = lead.key

            val leadTracked = trackedActive[lead.key]
            val leadDigest = digests[lead.key]
            val leadRedacted = !showLockScreenDetails || !lead.choices.details
            val sortedActive = sortActiveSessions(waitingList, runningList, lead.key)
            val distinctHarnesses = allActive.map { it.harness }.toSet()
            val anyItemRedacted = !showLockScreenDetails || allActive.any { !it.choices.details }
            val isHeterogeneous = anyItemRedacted || distinctHarnesses.size > 1
            val activeItems = sortedActive.map { item ->
                val itemRedacted = !showLockScreenDetails || !item.choices.details
                val itemStartedAt = trackedActive[item.key]?.startedAtMs
                    ?: item.turnStartedAtMs
                    ?: item.updatedAtMs.takeIf { it > 0L }
                    ?: nowMs
                LiveActiveSessionItem(
                    key = item.key,
                    hostId = item.hostId,
                    sessionId = item.sessionId,
                    hostName = item.hostName,
                    agentId = item.agentId,
                    agentName = if (itemRedacted) null else item.agentName,
                    title = if (itemRedacted) null else item.title,
                    isWaiting = item.isWaiting,
                    permissionCount = item.effectivePermissionCount,
                    plan = if (itemRedacted) null else effectiveActivePlan(item, digests[item.key]),
                    startedAtMs = itemStartedAt,
                    redacted = itemRedacted,
                )
            }

            val tapTarget: LiveTapTarget = when {
                allActive.size == 1 -> LiveTapTarget.Session(lead.hostId, lead.sessionId)
                waitingList.size == 1 -> LiveTapTarget.Session(waitingList[0].hostId, waitingList[0].sessionId)
                else -> LiveTapTarget.Overview
            }

            val effectivePlan = if (leadRedacted) null else effectiveActivePlan(lead, leadDigest)
            val currentPlanSig = if (effectivePlan != null) planSignature(effectivePlan) else null
            val effectivePlanItems = if (leadRedacted || effectivePlan == null) {
                emptyList()
            } else {
                val items = leadDigest?.planItems.orEmpty()
                val matchesCurrent = leadDigest?.planSignature == null ||
                    currentPlanSig == null ||
                    leadDigest.planSignature == currentPlanSig
                if (matchesCurrent) items else emptyList()
            }
            val leadTurnKey = "${lead.key}:${buildActiveTurnKey(lead.turnStartedAtMs ?: leadTracked?.turnStartedAtMs)}"
            val userPrompt = if (leadRedacted) {
                null
            } else {
                leadDigest?.userPrompt?.takeIf {
                    it.isNotBlank() && (leadDigest.promptTurnKey == null || leadDigest.promptTurnKey == leadTurnKey)
                }
            }

            val waitingRequests = waitingList.sumOf { it.effectivePermissionCount }
            val startedAtMs = leadTracked?.startedAtMs ?: lead.turnStartedAtMs ?: nowMs
            // Always fetch lead-session digest while online & unredacted so multi-session cards
            // still show the lead session's real active plan step or prompt (1:1 iOS Live Activity).
            val canFetchDigest = !leadRedacted && lead.hostOnline
            // 仅在未隐藏敏感内容且存在唯一待审批请求时透出快捷「允许一次 / 拒绝」载荷
            val leadAllowOnce = if (phase == LiveUpdatePhase.WAITING && !leadRedacted && waitingRequests == 1) {
                lead.pendingApproval?.allowOnce
            } else {
                null
            }
            val leadApprovalSummary = if (phase == LiveUpdatePhase.WAITING && !leadRedacted) {
                lead.pendingApproval?.summary?.takeIf { it.isNotBlank() }
            } else {
                null
            }

            return LiveUpdateState(
                phase = phase,
                leadKey = lead.key,
                leadHostId = lead.hostId,
                leadHostName = lead.hostName,
                leadSessionId = lead.sessionId,
                leadAgentId = if (leadRedacted) null else lead.agentId,
                leadAgentName = if (leadRedacted) null else lead.agentName,
                leadTitle = if (leadRedacted) null else lead.title,
                leadDescription = if (leadRedacted) null else lead.description,
                leadUserPrompt = userPrompt,
                leadReplySummary = null, // Never leak previous turn's reply while active.
                leadPlan = effectivePlan,
                leadPlanItems = effectivePlanItems,
                startedAtMs = startedAtMs,
                waitingSessionCount = waitingList.size,
                waitingRequestCount = waitingRequests,
                runningSessionCount = runningList.size,
                totalActiveCount = allActive.size,
                activeItems = activeItems,
                isHeterogeneous = isHeterogeneous,
                tapTarget = tapTarget,
                redacted = leadRedacted,
                leadAllowOnce = leadAllowOnce,
                leadApprovalSummary = leadApprovalSummary,
                requireBiometricForAllow = requireBiometricForAllow,
                canFetchDigest = canFetchDigest,
                digestTurnKey = if (canFetchDigest) leadTurnKey else null,
                digestPlanSignature = if (canFetchDigest && currentPlanSig != null) "${lead.key}:$currentPlanSig" else null,
                digestTerminalKey = null,
            )
        }

        // No active sessions: release sticky lead lock.
        stickyLeadKey = null

        // 4. Evaluate transient DONE / ERROR state if still valid and unexpired.
        val currentTransient = transient ?: return LiveUpdateState.Idle
        if (nowMs >= currentTransient.expiresAtMs) {
            transient = null
            return LiveUpdateState.Idle
        }

        val liveSession = byKey[currentTransient.key]
        if (liveSession != null) {
            // Re-check foreground suppression, muting, and per-host alert toggles dynamically.
            val stillAllowed = !isExcludedSession(liveSession) &&
                if (currentTransient.phase == LiveUpdatePhase.ERROR) {
                    liveSession.choices.errors
                } else {
                    liveSession.choices.turnEnded
                }
            if (!stillAllowed || (appInForeground && liveSession.isShowingInForeground)) {
                dismissedTerminals[currentTransient.key] = currentTransient.terminalKey.substringAfterLast(':')
                transient = null
                return LiveUpdateState.Idle
            }
        }

        val effectiveHostDetails = liveSession?.choices?.details ?: currentTransient.hostDetailsAllowed
        val effectiveHostOnline = liveSession?.hostOnline ?: currentTransient.hostOnline
        val redacted = !showLockScreenDetails || !effectiveHostDetails
        val digest = digests[currentTransient.key]
        val replySummary = if (redacted) {
            null
        } else {
            digest?.replySummary?.takeIf {
                it.isNotBlank() && digest.replyTurnKey == currentTransient.terminalKey
            }
        }
        val userPrompt = if (redacted) {
            null
        } else {
            digest?.userPrompt?.takeIf {
                it.isNotBlank() && (digest.promptTurnKey == null || digest.promptTurnKey == currentTransient.promptTurnKey)
            }
        }
        val canFetchDigest = !redacted && effectiveHostOnline

        return LiveUpdateState(
            phase = currentTransient.phase,
            leadKey = currentTransient.key,
            leadHostId = currentTransient.hostId,
            leadHostName = liveSession?.hostName ?: currentTransient.hostName,
            leadSessionId = currentTransient.sessionId,
            leadAgentId = if (redacted) null else currentTransient.agentId,
            leadAgentName = if (redacted) null else currentTransient.agentName,
            leadTitle = if (redacted) null else (liveSession?.title ?: currentTransient.title),
            leadDescription = if (redacted) null else (liveSession?.description ?: currentTransient.description),
            leadUserPrompt = userPrompt,
            leadReplySummary = replySummary,
            leadPlan = if (redacted) null else currentTransient.plan,
            leadPlanItems = if (redacted) emptyList() else currentTransient.planItems,
            leadError = if (redacted) null else currentTransient.error,
            limitLabel = if (redacted) null else currentTransient.limitLabel,
            limitResetsAtMs = currentTransient.limitResetsAtMs,
            startedAtMs = currentTransient.startedAtMs,
            endedAtMs = currentTransient.endedAtMs,
            expiresAtMs = currentTransient.expiresAtMs,
            tapTarget = LiveTapTarget.Session(currentTransient.hostId, currentTransient.sessionId),
            redacted = redacted,
            canFetchDigest = canFetchDigest,
            digestTurnKey = null,
            digestPlanSignature = null,
            digestTerminalKey = if (canFetchDigest) currentTransient.terminalKey else null,
        )
    }

    /** Records manual dismissal of the current transient DONE/ERROR notification so it does not re-appear. */
    fun dismissTransient(key: String? = null) {
        val current = transient ?: return
        if (key != null && current.key != key) return
        dismissedTerminals[current.key] = current.terminalKey.substringAfterLast(':')
        transient = null
    }

    /** Clears all cached state belonging to a removed or disconnected host. */
    fun removeHost(hostId: String) {
        val prefix = "$hostId:"
        trackedActive.keys.removeAll { it.startsWith(prefix) }
        dismissedTerminals.keys.removeAll { it.startsWith(prefix) }
        completedPlansByKey.keys.removeAll { it.startsWith(prefix) }
        if (stickyLeadKey?.startsWith(prefix) == true) {
            stickyLeadKey = null
        }
        if (transient?.hostId == hostId) {
            transient = null
        }
    }

    /** Prunes per-session maps for sessions that are no longer present in any visible host. */
    fun pruneRemovedSessions(presentKeys: Set<String>) {
        trackedActive.keys.retainAll(presentKeys)
        dismissedTerminals.keys.retainAll(presentKeys)
        completedPlansByKey.keys.retainAll(presentKeys)
        if (stickyLeadKey != null && stickyLeadKey !in presentKeys) {
            stickyLeadKey = null
        }
        if (transient != null && transient!!.key !in presentKeys) {
            transient = null
        }
    }

    /** Resets all internal state (used when notifications or Live Updates are turned off). */
    fun reset() {
        trackedActive.clear()
        dismissedTerminals.clear()
        completedPlansByKey.clear()
        stickyLeadKey = null
        transient = null
    }

    private fun isExcludedSession(session: LiveSessionSnapshot): Boolean =
        session.prepared ||
            session.archived ||
            session.missing ||
            session.origin == SessionOrigin.SUBAGENT ||
            session.sessionId in session.choices.muted

    private fun hostAllowsAnyAlerts(choices: NotificationChoices): Boolean =
        choices.permission || choices.turnEnded || choices.errors || choices.routines

    private fun isTerminalError(session: LiveSessionSnapshot): Boolean =
        session.status == SessionStatus.FAILED ||
            session.attention == SessionAttention.ERROR ||
            session.lastTurn?.reason in setOf(
                LastTurn.Reason.FAILED,
                LastTurn.Reason.LIMIT,
                LastTurn.Reason.REFUSAL,
            )

    private fun resolveStartTime(
        session: LiveSessionSnapshot,
        existing: TrackedActive?,
        nowMs: Long,
    ): Long {
        val turnStart = session.turnStartedAtMs?.takeIf { it > 0L }
        if (turnStart != null) return turnStart
        if (existing != null && existing.startedAtMs > 0L) return existing.startedAtMs
        return nowMs
    }

    private fun selectStickyLead(pool: List<LiveSessionSnapshot>): LiveSessionSnapshot {
        val sticky = stickyLeadKey
        if (sticky != null) {
            pool.firstOrNull { it.key == sticky }?.let { return it }
        }
        // Stable deterministic ordering by turn start time (ascending) then key, avoiding updatedAt thrashing.
        return pool.minWith(
            compareBy<LiveSessionSnapshot>(
                { it.turnStartedAtMs ?: trackedActive[it.key]?.startedAtMs ?: Long.MAX_VALUE },
                { it.key },
            ),
        )
    }

    private fun sortActiveSessions(
        waiting: List<LiveSessionSnapshot>,
        running: List<LiveSessionSnapshot>,
        leadKey: String,
    ): List<LiveSessionSnapshot> {
        val comparator = compareBy<LiveSessionSnapshot>(
            { if (it.isWaiting) 0 else 1 },
            { if (it.key == leadKey) 0 else 1 },
            { it.turnStartedAtMs ?: trackedActive[it.key]?.startedAtMs ?: Long.MAX_VALUE },
            { it.key },
        )
        return (waiting + running).sortedWith(comparator)
    }

    private fun isPlanFullyCompleted(plan: PlanProgress?, items: List<PlanItem>): Boolean {
        if (items.isNotEmpty()) {
            return items.all { it.status == PlanItem.Status.COMPLETED }
        }
        return plan != null && plan.total > 0 && plan.done >= plan.total
    }

    private fun effectiveActivePlan(session: LiveSessionSnapshot, digest: LiveSessionDigest?): PlanProgress? {
        val plan = session.plan ?: return null
        if (plan.total <= 0) return null
        val items = digest?.planItems.orEmpty()
        val sig = planSignature(plan, items)
        val completedRecord = completedPlansByKey[session.key]
        if (completedRecord != null &&
            isPlanFullyCompleted(plan, items) &&
            sig == completedRecord.signature
        ) {
            // Suppress stale 100%-completed Todo list carried over from an earlier turn.
            return null
        }
        return plan
    }

    private fun shouldShowPlanOnTerminal(
        key: String,
        plan: PlanProgress?,
        items: List<PlanItem>,
        turnStartedAtMs: Long?,
    ): Boolean {
        if (plan == null || plan.total <= 0) return false
        val sig = planSignature(plan, items) ?: return false
        val prior = completedPlansByKey[key]
        if (prior != null && isPlanFullyCompleted(plan, items) && prior.signature == sig) {
            // Already celebrated this completed plan on an earlier turn.
            return prior.celebratedTurnStartedAtMs == turnStartedAtMs
        }
        return true
    }

    private fun recordCompletedPlanIfFull(
        key: String,
        plan: PlanProgress?,
        items: List<PlanItem>,
        turnStartedAtMs: Long?,
    ) {
        if (!isPlanFullyCompleted(plan, items)) return
        val sig = planSignature(plan, items) ?: return
        completedPlansByKey[key] = CompletedPlanRecord(
            signature = sig,
            celebratedTurnStartedAtMs = turnStartedAtMs,
        )
    }

    private fun buildActiveTurnKey(turnStartedAtMs: Long?): String =
        "turn:${turnStartedAtMs ?: 0L}"

    private fun terminalId(endedAtMs: Long, reason: LastTurn.Reason?): String =
        "$endedAtMs:${reason?.rawValue ?: "done"}"
}
