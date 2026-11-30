package sh.kettu.kit.client

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import sh.kettu.kit.model.CockpitAccountSwitchResult
import sh.kettu.kit.model.CockpitAccountsSnapshot
import sh.kettu.kit.model.CockpitResetCreditRedeemResult

private val VALID_PLATFORMS = setOf("codex", "antigravity", "claude", "grok")

suspend fun HostClient.readCockpitAccounts(
    platform: String? = null,
    refresh: Boolean = false,
    accountId: String? = null,
): CockpitAccountsSnapshot = call(
    "cockpit.accounts.read",
    buildJsonObject {
        if (platform != null && platform in VALID_PLATFORMS) put("platform", platform)
        if (refresh) put("refresh", true)
        if (!accountId.isNullOrBlank()) put("accountId", accountId)
    },
)

suspend fun HostClient.switchCockpitAccount(
    platform: String,
    accountId: String,
): CockpitAccountSwitchResult = call(
    "cockpit.accounts.switch",
    buildJsonObject {
        put("platform", platform)
        put("accountId", accountId)
    },
)

suspend fun HostClient.redeemCockpitResetCredit(
    accountId: String,
    creditId: String,
    requestId: String,
): CockpitResetCreditRedeemResult = call(
    "cockpit.accounts.redeemResetCredit",
    buildJsonObject {
        put("platform", "codex")
        put("accountId", accountId)
        put("creditId", creditId)
        put("requestId", requestId)
    },
)
