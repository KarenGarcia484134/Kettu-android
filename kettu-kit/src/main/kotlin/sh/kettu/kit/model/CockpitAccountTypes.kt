package sh.kettu.kit.model

import kotlinx.serialization.Serializable

@Serializable
data class CockpitQuotaWindow(
    val id: String = "",
    val label: String = "",
    val remainingPercent: Double = 0.0,
    val resetsAt: Long? = null,
)

@Serializable
data class CockpitResetCredits(
    val availableCount: Int = 0,
    val nextExpiresAt: Long? = null,
)

@Serializable
data class CockpitAccountCard(
    val id: String = "",
    val platform: String = "codex",
    val email: String = "",
    val name: String? = null,
    val userId: String? = null,
    val authLabel: String? = null,
    val plan: String? = null,
    val isCurrent: Boolean = false,
    val tags: List<String> = emptyList(),
    val speedMode: String? = null,
    val proxyEnabled: Boolean = false,
    val subscriptionActiveUntil: String? = null,
    val lastSwitchedAt: Long? = null,
    val quotaUpdatedAt: Long? = null,
    val windows: List<CockpitQuotaWindow> = emptyList(),
    val resetCredits: CockpitResetCredits? = null,
    val extraNote: String? = null,
)

@Serializable
data class CockpitAccountsSnapshot(
    val available: Boolean = false,
    val automationConnected: Boolean = false,
    val platforms: List<String> = emptyList(),
    val accounts: List<CockpitAccountCard> = emptyList(),
    val readAt: Long = 0L,
    val refreshed: Boolean = false,
    val warnings: List<String> = emptyList(),
)

@Serializable
data class CockpitAccountSwitchResult(
    val ok: Boolean = false,
    val platform: String = "codex",
    val accountId: String = "",
    val effect: String? = null,
    val warnings: List<String> = emptyList(),
    val snapshot: CockpitAccountsSnapshot = CockpitAccountsSnapshot(),
)
