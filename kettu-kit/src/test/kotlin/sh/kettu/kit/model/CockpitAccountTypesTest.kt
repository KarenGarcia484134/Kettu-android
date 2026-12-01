package sh.kettu.kit.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.RecordedRequest
import sh.kettu.kit.client.readCockpitAccounts
import sh.kettu.kit.client.readCockpitAccountsAnalytics
import sh.kettu.kit.client.redeemCockpitResetCredit
import sh.kettu.kit.client.switchCockpitAccount
import sh.kettu.kit.client.syncUsagePrices
import sh.kettu.kit.client.usagePriceStatus

class CockpitAccountTypesTest {
    @Test
    fun `decodes snapshot and account card fields`() {
        val raw = """
            {
              "available": true,
              "automationConnected": true,
              "platforms": ["codex", "antigravity", "claude", "grok"],
              "accounts": [
                {
                  "id": "codex_1",
                  "platform": "codex",
                  "email": "user@example.com",
                  "name": "Team Alpha",
                  "userId": "user-123",
                  "authLabel": "Google",
                  "plan": "team",
                  "isCurrent": true,
                  "tags": ["main"],
                  "speedMode": "standard",
                  "proxyEnabled": true,
                  "subscriptionActiveUntil": "2026-12-18T10:11:12Z",
                  "lastSwitchedAt": 1796008743000,
                  "quotaUpdatedAt": 1796050000000,
                  "windows": [
                    { "id": "5h", "label": "5h", "remainingPercent": 63, "resetsAt": 1796060791000, "cost": { "actualUsd": 4.25, "estimatedCapUsd": 11.49, "estimateNote": null, "pricedTokens": 1250000, "windowStart": 1796042791000, "windowMinutes": 300 } }
                  ],
                  "resetCredits": {
                    "availableCount": 5,
                    "nextExpiresAt": 1796070779000,
                    "detailsState": "read",
                    "items": [
                      { "id": "cred_1", "expiresAt": 1796070779000 },
                      { "id": "cred_2", "expiresAt": null }
                    ]
                  }
                }
              ],
              "readAt": 1796050500000,
              "refreshed": false,
              "warnings": []
            }
        """.trimIndent()
        val snapshot = ModelJson.decodeFromString<CockpitAccountsSnapshot>(raw)
        assertTrue(snapshot.available)
        assertTrue(snapshot.automationConnected)
        assertEquals(4, snapshot.platforms.size)
        assertEquals(1, snapshot.accounts.size)
        val acc = snapshot.accounts.first()
        assertEquals("codex_1", acc.id)
        assertEquals(5, acc.resetCredits?.availableCount)
        assertEquals("read", acc.resetCredits?.detailsState)
        assertEquals(listOf("cred_1", "cred_2"), acc.resetCredits?.items?.map { it.id })
        assertEquals(63.0, acc.windows.first().remainingPercent, 0.001)
        assertEquals(4.25, acc.windows.first().cost?.actualUsd ?: 0.0, 0.001)
        assertEquals(11.49, acc.windows.first().cost?.estimatedCapUsd ?: 0.0, 0.001)
        assertEquals(300, acc.windows.first().cost?.windowMinutes)
    }

    @Test
    fun `analytics and price sync RPCs decode payloads`() = runTest {
        val channel = FixtureChannel()
            .respondJson(
                "cockpit.accounts.analytics",
                """{"days":60,"platform":"codex","generatedAt":1796060791000,"retentionDays":60,"totalActualUsd":42.5,"totalTokens":15000000,"avgFiveHourCapUsd":12.4,"avgWeeklyCapUsd":96.0,"daily":[{"day":"2026-12-01","actualUsd":10.5,"tokens":3000000,"byPlatform":{"codex":10.5}}],"accounts":[{"platform":"codex","accountId":"codex_1","email":"u@example.com","plan":"team","actualUsd":42.5,"tokens":15000000,"avgFiveHourCapUsd":12.4,"fiveHourSamples":3,"avgWeeklyCapUsd":96.0,"weeklySamples":1,"latestFiveHourUsd":4.25,"latestWeeklyUsd":31.0}],"recentWindows":[]}""",
            )
            .respondJson(
                "usage.priceStatus",
                """{"asOf":"2026-12-01","modelCount":1820,"source":"synced","syncedAt":1796060790000}""",
            )
            .respondJson(
                "usage.syncPrices",
                """{"asOf":"2026-12-01","modelCount":1825,"source":"synced","syncedAt":1796060795000}""",
            )
        val client = HostClient(channel)

        val analytics = client.readCockpitAccountsAnalytics(days = 60, platform = "codex")
        assertEquals(60, analytics.days)
        assertEquals(42.5, analytics.totalActualUsd, 0.001)
        assertEquals(12.4, analytics.avgFiveHourCapUsd ?: 0.0, 0.001)
        assertEquals(1, analytics.accounts.size)

        val status = client.usagePriceStatus()
        assertEquals(1820, status.modelCount)
        assertEquals("synced", status.source)

        val synced = client.syncUsagePrices()
        assertEquals(1825, synced.modelCount)
    }

    @Test
    fun `read, switch and redeem client methods send expected RPC payloads`() = runTest {
        val channel = FixtureChannel()
            .respondJson("cockpit.accounts.read", """{"available":true,"automationConnected":true,"platforms":["codex"],"accounts":[],"readAt":123,"refreshed":false,"warnings":[]}""")
            .respondJson("cockpit.accounts.switch", """{"ok":true,"platform":"codex","accountId":"codex_1","effect":"client_credentials_applied","warnings":[],"snapshot":{"available":true,"automationConnected":true,"platforms":["codex"],"accounts":[],"readAt":124,"refreshed":false,"warnings":[]}}""")
            .respondJson("cockpit.accounts.redeemResetCredit", """{"ok":true,"code":"reset","platform":"codex","accountId":"codex_1","creditId":"cred_1","warnings":[],"snapshot":{"available":true,"automationConnected":true,"platforms":["codex"],"accounts":[],"readAt":125,"refreshed":true,"warnings":[]}}""")
        val client = HostClient(channel)

        val snap = client.readCockpitAccounts(platform = "codex", refresh = true, accountId = "codex_1")
        assertTrue(snap.available)
        val res = client.switchCockpitAccount("codex", "codex_1")
        assertTrue(res.ok)
        assertEquals("client_credentials_applied", res.effect)
        val redeemed = client.redeemCockpitResetCredit("codex_1", "cred_1", "req-1")
        assertTrue(redeemed.ok)
        assertEquals("reset", redeemed.code)

        assertEquals(
            listOf(
                RecordedRequest(
                    "cockpit.accounts.read",
                    buildJsonObject {
                        put("platform", "codex")
                        put("refresh", true)
                        put("accountId", "codex_1")
                    },
                ),
                RecordedRequest(
                    "cockpit.accounts.switch",
                    buildJsonObject {
                        put("platform", "codex")
                        put("accountId", "codex_1")
                    },
                ),
                RecordedRequest(
                    "cockpit.accounts.redeemResetCredit",
                    buildJsonObject {
                        put("platform", "codex")
                        put("accountId", "codex_1")
                        put("creditId", "cred_1")
                        put("requestId", "req-1")
                    },
                ),
            ),
            channel.recorded,
        )
    }
}
