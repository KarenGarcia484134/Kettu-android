package sh.kettu.kit.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.RecordedRequest
import sh.kettu.kit.client.readQuosparr

class QuosparrTypesTest {
    @Test
    fun `decodes snapshot and cost data with numeric and string amounts`() {
        val result = ModelJson.decodeFromString<QuosparrReadResult>(
            """
            {
              "snapshot": {
                "generatedAt": "2026-11-30T12:00:00Z",
                "schemaVersion": 1,
                "providers": [
                  {
                    "provider": "codex",
                    "availability": "available",
                    "quota": [
                      {"title": "5-hour", "source": "standard", "windowMinutes": 300,
                       "usedPercent": 25.5, "remainingPercent": 74.5, "resetsAt": "2026-11-30T16:00:00Z"},
                      {"title": "Relay balance", "source": "standard", "usedPercent": 0,
                       "remainingPercent": 0, "valueText": "120 credits"}
                    ],
                    "balanceUSD": 12.5,
                    "apiEquivalentCostUSD": "1.25",
                    "dailyTokens": [{"date": "2026-11-30", "tokens": 3000000000}],
                    "resetCredits": {"availableCount": 2, "expiringCount": 1}
                  },
                  {
                    "provider": "claude", "availability": "available", "quota": [],
                    "balanceUSD": "4.50", "apiEquivalentCostUSD": 0.75, "dailyTokens": []
                  }
                ],
                "resetToday": {
                  "state": "yes",
                  "fetchedAt": "2026-11-30T12:00:00Z",
                  "lastSuccessfulCheckAt": "2026-11-30T12:00:00Z",
                  "timeline": [{"effectiveAt": "2026-11-30T10:00:00Z", "state": "yes", "reason": "quota reset"}]
                }
              },
              "cost": {
                "window": {"start": "2026-11-30T00:00:00Z", "duration": 25235.90209388733},
                "estimatedUSD": "2.00",
                "totals": {"totalTokens": 3000002000, "uncachedInputTokens": 1000,
                           "cachedInputTokens": 3000000000, "outputTokens": 1000, "turns": 3, "threads": 2},
                "dailyRows": [
                  {"date": "2026-11-30", "estimatedUSD": 2,
                   "totals": {"totalTokens": 3000002000, "uncachedInputTokens": 1000,
                              "cachedInputTokens": 3000000000, "outputTokens": 1000, "turns": 3, "threads": 2}}
                ],
                "modelRows": [
                  {"name": "gpt-5", "estimatedUSD": "1.25",
                   "totals": {"totalTokens": 3000000000, "uncachedInputTokens": 500,
                              "cachedInputTokens": 2999999000, "outputTokens": 500, "turns": 2, "threads": 1}}
                ],
                "clientRows": []
              },
              "stale": false,
              "canRefreshApp": true,
              "refreshed": true,
              "readAt": 1796040000000
            }
            """.trimIndent(),
        )

        val snapshot = requireNotNull(result.snapshot)
        val (codex, claude) = snapshot.providers
        assertEquals(12.5, codex.balanceUSD)
        assertEquals(4.5, claude.balanceUSD)
        assertEquals(1.25, codex.apiEquivalentCostUSD)
        assertEquals(0.75, claude.apiEquivalentCostUSD)
        assertEquals(74.5, codex.quota.first().remainingPercent)
        assertEquals("120 credits", codex.quota.last().valueText)
        assertEquals(3_000_000_000L, codex.dailyTokens.single().tokens)
        assertEquals(QuosparrResetCredits(2, 1), codex.resetCredits)
        assertEquals(
            QuosparrResetToday(
                state = "yes",
                fetchedAt = "2026-11-30T12:00:00Z",
                lastSuccessfulCheckAt = "2026-11-30T12:00:00Z",
                timeline = listOf(QuosparrResetTodayEvent("2026-11-30T10:00:00Z", "yes", "quota reset")),
            ),
            snapshot.resetToday,
        )

        val cost = requireNotNull(result.cost)
        assertEquals(QuosparrCostWindow("2026-11-30T00:00:00Z", 25_235.90209388733), cost.window)
        assertEquals(3_000_002_000L, cost.totals.totalTokens)
        assertEquals(2.0, cost.estimatedUSD)
        assertEquals(2.0, cost.dailyRows.single().estimatedUSD)
        assertEquals(1.25, cost.modelRows.single().estimatedUSD)
        assertTrue(result.canRefreshApp)
        assertTrue(result.refreshed)
        assertEquals(1_796_040_000_000L, result.readAt)
    }

    @Test
    fun `decodes null snapshot and cost with default metadata`() {
        assertEquals(
            QuosparrReadResult(),
            ModelJson.decodeFromString<QuosparrReadResult>("""{"snapshot":null,"cost":null}"""),
        )
    }

    @Test
    fun `flexible amounts accept only finite values and encode as numbers or null`() {
        for (value in listOf("null", "\" \"", "\"NaN\"", "\"Infinity\"", "1e309")) {
            assertNull(ModelJson.decodeFromString(FlexibleDoubleSerializer, value), value)
        }
        assertEquals("12.5", ModelJson.encodeToString(FlexibleDoubleSerializer, 12.5))
        assertEquals("null", ModelJson.encodeToString(FlexibleDoubleSerializer, null))
    }

    @Test
    fun `readQuosparr sends only supplied options and decodes the response`() = runTest {
        val channel = FixtureChannel().respondJson("quosparr.read", """{"canRefreshApp":true,"readAt":123}""")
        val client = HostClient(channel)

        assertEquals(QuosparrReadResult(canRefreshApp = true, readAt = 123L), client.readQuosparr())
        client.readQuosparr(refresh = true)
        client.readQuosparr(provider = "codex")
        client.readQuosparr(refresh = true, provider = "claude")

        assertEquals(
            listOf(
                RecordedRequest("quosparr.read", buildJsonObject {}),
                RecordedRequest("quosparr.read", buildJsonObject { put("refresh", true) }),
                RecordedRequest("quosparr.read", buildJsonObject { put("provider", "codex") }),
                RecordedRequest("quosparr.read", buildJsonObject {
                    put("refresh", true)
                    put("provider", "claude")
                }),
            ),
            channel.recorded,
        )

        client.readQuosparr(refresh = true, provider = "custom-relay")
        assertEquals(RecordedRequest("quosparr.read", buildJsonObject { put("refresh", true) }), channel.recorded.last())
    }
}
