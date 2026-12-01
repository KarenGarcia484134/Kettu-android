package sh.kettu.kit.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit tests for prompt cache protocol decoding, hit rate computation, TTL expiry resolution,
 * and unified snapshot aggregation.
 */
class PromptCacheTest {

    private fun sessionView(
        agentId: String = "claude-code",
        usage: SessionUsage? = null,
        lastRequest: LastRequest? = null,
        cacheDrop: PromptCacheDrop? = null,
        model: String? = null,
    ): SessionView = SessionView(
        id = "s-cache",
        agentId = agentId,
        projectPath = "/tmp/demo",
        status = SessionStatus.READY,
        config = if (model != null) {
            listOf(
                ConfigOption(
                    id = "model",
                    name = "Model",
                    category = ConfigOption.Category.MODEL,
                    type = "select",
                    value = ConfigValue.Text(model),
                ),
            )
        } else {
            emptyList()
        },
        usage = usage,
        lastRequest = lastRequest,
        cacheDrop = cacheDrop,
    )

    @Test
    fun `decodes SessionSummary cache, SessionUsage pending, and SessionView cacheDrop with backward compatibility`() {
        val summaryJson = """
            {
              "id": "s-1",
              "agentId": "claude-code",
              "projectPath": "/workspace/app",
              "status": "ready",
              "model": "claude-sonnet-4-6",
              "cache": { "lastRequestAt": 1700000000000, "ttl": 300000 }
            }
        """.trimIndent()
        val summary = ModelJson.decodeFromString<SessionSummary>(summaryJson)
        assertNotNull(summary.cache)
        assertEquals(1_700_000_000_000.0, summary.cache!!.lastRequestAt)
        assertEquals(300_000.0, summary.cache!!.ttl)

        val legacySummaryJson = """
            {
              "id": "s-legacy",
              "agentId": "claude-code",
              "projectPath": "/workspace/app",
              "status": "ready"
            }
        """.trimIndent()
        val legacySummary = ModelJson.decodeFromString<SessionSummary>(legacySummaryJson)
        assertNull(legacySummary.cache)

        val viewJson = """
            {
              "id": "s-1",
              "agentId": "antigravity",
              "projectPath": "/workspace/app",
              "status": "ready",
              "usage": {
                "used": 48000,
                "size": 200000,
                "pending": true,
                "cache": { "lastRequestAt": 1700000000000, "ttl": null }
              },
              "lastRequest": {
                "at": 1700000005000,
                "input": 4000,
                "cacheRead": 46000,
                "cacheWrite": 0,
                "output": 512,
                "ms": 1400
              },
              "cacheDrop": {
                "at": 1700000005000,
                "baselineShare": 0.92,
                "currentShare": 0.25,
                "baselineCacheRead": 46000,
                "currentCacheRead": 12500,
                "currentTotalInput": 50000,
                "missedTokens": 37500,
                "reason": "compacted",
                "extraCostUsd": 0.08
              }
            }
        """.trimIndent()
        val view = ModelJson.decodeFromString<SessionView>(viewJson)
        assertEquals(true, view.usage?.pending)
        assertNotNull(view.lastRequest)
        assertEquals(46_000, view.lastRequest?.cacheRead)
        assertNotNull(view.cacheDrop)
        assertEquals(PromptCacheDrop.Reason.COMPACTED, view.cacheDrop?.reason)
        assertEquals(0.92, view.cacheDrop?.baselineShare)
        assertEquals(0.25, view.cacheDrop?.currentShare)
        assertEquals(0.08, view.cacheDrop?.extraCostUsd)

        // Unknown future cacheDrop reason decodes safely to OTHER.
        val futureDropJson = """
            {
              "at": 1700000005000,
              "baselineShare": 0.9,
              "currentShare": 0.1,
              "baselineCacheRead": 40000,
              "currentCacheRead": 4000,
              "currentTotalInput": 40000,
              "missedTokens": 36000,
              "reason": "future_server_eviction",
              "extraCostUsd": null
            }
        """.trimIndent()
        val futureDrop = ModelJson.decodeFromString<PromptCacheDrop>(futureDropJson)
        assertEquals(PromptCacheDrop.Reason.OTHER, futureDrop.reason)
        assertNull(futureDrop.extraCostUsd)

        // Round-trip serialization preserves known enum wire value.
        val encoded = ModelJson.encodeToString(view.cacheDrop!!)
        assertTrue(encoded.contains("\"compacted\""))
    }

    @Test
    fun `computes prompt cache hit from completed LastRequest and rejects incomplete or invalid samples`() {
        val hit = promptCacheHitOf(
            LastRequest(
                at = 1_700_000_000_000.0,
                input = 3_000,
                cacheRead = 45_000,
                cacheWrite = 2_000,
                output = 800,
                ms = 1_500.0,
            ),
        )
        assertNotNull(hit)
        assertEquals(1_700_000_000_000L, hit!!.atMs)
        assertEquals(45_000, hit.cacheRead)
        assertEquals(2_000, hit.cacheWrite)
        assertEquals(3_000, hit.uncachedInput)
        assertEquals(50_000, hit.totalInput)
        assertEquals(0.9, hit.share, 1e-9)
        assertEquals(90, hit.percent)
        assertEquals(PromptCacheHit.Source.LAST_REQUEST, hit.source)

        // Zero cache hit with positive input still reports 0%.
        val zeroHit = promptCacheHitOf(
            LastRequest(at = 1_000.0, input = 10_000, cacheRead = 0, cacheWrite = null, output = 100),
        )
        assertNotNull(zeroHit)
        assertEquals(0, zeroHit!!.percent)
        assertNull(zeroHit.cacheWrite)

        // Running request (output == null) does not report a hit yet.
        assertNull(
            promptCacheHitOf(
                LastRequest(at = 1_000.0, input = 1_000, cacheRead = 9_000, cacheWrite = 0, output = null),
            ),
        )
        // Missing input or cacheRead returns null.
        assertNull(promptCacheHitOf(LastRequest(at = 1_000.0, input = null, cacheRead = 9_000, output = 100)))
        assertNull(promptCacheHitOf(LastRequest(at = 1_000.0, input = 1_000, cacheRead = null, output = 100)))
        // Zero total input or negative token counts return null.
        assertNull(promptCacheHitOf(LastRequest(at = 1_000.0, input = 0, cacheRead = 0, cacheWrite = 0, output = 50)))
        assertNull(promptCacheHitOf(LastRequest(at = 1_000.0, input = -1, cacheRead = 100, output = 50)))
        assertNull(promptCacheHitOf(null as LastRequest?))
    }

    @Test
    fun `prefers LastRequest over TokenTotals and falls back to session totals when LastRequest is absent`() {
        val withBoth = sessionView(
            usage = SessionUsage(
                used = 60_000,
                size = 200_000,
                tokens = TokenTotals(total = 200_000, input = 40_000, output = 10_000, cacheRead = 100_000, cacheWrite = 50_000),
            ),
            lastRequest = LastRequest(
                at = 2_000_000.0,
                input = 4_000,
                cacheRead = 46_000,
                cacheWrite = 0,
                output = 300,
            ),
        )
        val primary = resolvePromptCacheHit(withBoth)
        assertNotNull(primary)
        assertEquals(PromptCacheHit.Source.LAST_REQUEST, primary!!.source)
        assertEquals(92, primary.percent)

        val totalsOnly = sessionView(
            usage = SessionUsage(
                used = 60_000,
                size = 200_000,
                tokens = TokenTotals(total = 110_000, input = 10_000, output = 10_000, cacheRead = 80_000, cacheWrite = 10_000),
            ),
            lastRequest = null,
        )
        val fallback = resolvePromptCacheHit(totalsOnly)
        assertNotNull(fallback)
        assertEquals(PromptCacheHit.Source.SESSION_TOTALS, fallback!!.source)
        assertNull(fallback.atMs)
        assertEquals(80, fallback.percent)
        assertEquals(100_000, fallback.totalInput)

        // Totals without cacheRead reported yield null (agent does not report prompt caching).
        val noCacheTotals = sessionView(
            usage = SessionUsage(
                used = 60_000,
                size = 200_000,
                tokens = TokenTotals(total = 20_000, input = 15_000, output = 5_000, cacheRead = null),
            ),
        )
        assertNull(resolvePromptCacheHit(noCacheTotals))
    }

    @Test
    fun `resolves TTL expiry across providers, summary fallback, and invalid timestamp guards`() {
        val base = 10_000_000.0

        // Antigravity Gemini has no fixed TTL even when cache.lastRequestAt is present.
        val geminiSession = sessionView(
            agentId = "antigravity",
            model = "gemini-3-pro",
            usage = SessionUsage(used = 30_000, size = 1_000_000, cache = PromptCache(lastRequestAt = base, ttl = null)),
        )
        assertNull(knownPromptCacheExpiry(geminiSession, account = null))

        // Antigravity Claude estimates 5-minute Anthropic TTL.
        val agClaudeSession = sessionView(
            agentId = "antigravity",
            model = "claude-sonnet-4-6",
            usage = SessionUsage(used = 30_000, size = 200_000, cache = PromptCache(lastRequestAt = base, ttl = null)),
        )
        val agClaudeExpiry = knownPromptCacheExpiry(agClaudeSession, account = null)
        assertNotNull(agClaudeExpiry)
        assertTrue(agClaudeExpiry!!.estimate)
        assertEquals(5L * 60_000L, agClaudeExpiry.ttlMs)
        assertEquals(0.5, agClaudeExpiry.remainingShare(base.toLong() + 150_000L), 1e-9)

        // Falls back to SessionSummary.cache and SessionSummary.model when SessionView lacks them.
        val summary = SessionSummary(
            id = "s-sum",
            agentId = "codex",
            projectPath = "/tmp/p",
            status = SessionStatus.READY,
            model = "gpt-5.5",
            cache = PromptCache(lastRequestAt = base, ttl = null),
        )
        val fromSummary = knownPromptCacheExpiry(
            session = null,
            summary = summary,
            account = AgentAccount(kind = "account", label = "ChatGPT"),
        )
        assertNotNull(fromSummary)
        assertEquals(30L * 60_000L, fromSummary!!.ttlMs)
        assertTrue(fromSummary.estimate)

        // Guards against non-positive or non-finite values.
        assertNull(
            knownPromptCacheExpiry(
                agentId = "claude-code",
                cache = PromptCache(lastRequestAt = 0.0, ttl = 300_000.0),
                model = null,
                account = null,
            ),
        )
        assertNull(
            knownPromptCacheExpiry(
                agentId = "claude-code",
                cache = PromptCache(lastRequestAt = base, ttl = 0.0),
                model = null,
                account = null,
            ),
        )
        assertNull(
            knownPromptCacheExpiry(
                agentId = "claude-code",
                cache = PromptCache(lastRequestAt = Double.NaN, ttl = 300_000.0),
                model = null,
                account = null,
            ),
        )
    }

    @Test
    fun `builds PromptCacheSnapshot for timed, hit-only, and empty sessions`() {
        val base = 10_000_000.0
        val emptySnapshot = resolvePromptCacheSnapshot(session = null, summary = null, account = null)
        assertFalse(emptySnapshot.hasAnyData)
        assertEquals(0, emptySnapshot.cachedContextTokens)

        val geminiHitOnly = sessionView(
            agentId = "antigravity",
            model = "gemini-3-pro",
            usage = SessionUsage(used = 82_000, size = 1_000_000, cache = PromptCache(lastRequestAt = base, ttl = null)),
            lastRequest = LastRequest(at = base, input = 8_000, cacheRead = 92_000, cacheWrite = 0, output = 400),
        )
        val hitOnlySnapshot = resolvePromptCacheSnapshot(geminiHitOnly, summary = null, account = null)
        assertTrue(hitOnlySnapshot.hasAnyData)
        assertNull(hitOnlySnapshot.expiry)
        assertNotNull(hitOnlySnapshot.hit)
        assertEquals(92, hitOnlySnapshot.hit!!.percent)
        assertEquals(82_000, hitOnlySnapshot.cachedContextTokens)
    }
}
