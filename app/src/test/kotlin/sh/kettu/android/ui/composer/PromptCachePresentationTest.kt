package sh.kettu.android.ui.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.KnownPromptCacheExpiry
import sh.kettu.kit.model.PromptCacheDrop
import sh.kettu.kit.model.PromptCacheHit
import sh.kettu.kit.model.PromptCacheSnapshot
import java.util.TimeZone

/**
 * Unit tests for prompt cache formatting, countdown ticking, composer footer indicator,
 * and Session Info Prompt cache section presentation across English and Simplified Chinese.
 */
class PromptCachePresentationTest {

    private fun withLocale(locale: String, block: () -> Unit) {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = locale
            block()
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun `formats compact countdowns, info remaining labels, lifetimes, and UTC clock times`() {
        assertEquals("0:00", formatPromptCacheCountdown(0L))
        assertEquals("0:01", formatPromptCacheCountdown(1L))
        assertEquals("0:45", formatPromptCacheCountdown(44_200L))
        assertEquals("4:12", formatPromptCacheCountdown(251_500L))
        assertEquals("5:00", formatPromptCacheCountdown(300_000L))
        assertEquals("5m", formatPromptCacheCountdown(300_001L))
        assertEquals("42m", formatPromptCacheCountdown(42L * 60_000L + 10_000L))
        assertEquals("1h", formatPromptCacheCountdown(60L * 60_000L))

        val utc = TimeZone.getTimeZone("UTC")
        // 1970-01-01T14:32:00Z
        val epochMs = (14L * 3600L + 32L * 60L) * 1_000L
        assertEquals("14:32", formatPromptCacheClockTime(epochMs, utc))

        withLocale("en") {
            assertEquals("4:12", formatPromptCacheInfoRemaining(251_500L))
            assertEquals("42 min", formatPromptCacheInfoRemaining(42L * 60_000L + 10_000L))
            assertEquals(
                "Lasts 5 min",
                formatPromptCacheLifetime(KnownPromptCacheExpiry(1_000L, 5L * 60_000L, 301_000L, estimate = false)),
            )
            assertEquals(
                "Lasts 1 hour",
                formatPromptCacheLifetime(KnownPromptCacheExpiry(1_000L, 60L * 60_000L, 3_601_000L, estimate = false)),
            )
            assertEquals(
                "Lasts about 30 min",
                formatPromptCacheLifetime(KnownPromptCacheExpiry(1_000L, 30L * 60_000L, 1_801_000L, estimate = true)),
            )
        }

        withLocale("zh-CN") {
            assertEquals("42 \u5206\u949F", formatPromptCacheInfoRemaining(42L * 60_000L))
            assertEquals(
                "\u6709\u6548 5 \u5206\u949F",
                formatPromptCacheLifetime(KnownPromptCacheExpiry(1_000L, 5L * 60_000L, 301_000L, estimate = false)),
            )
            assertEquals(
                "\u7EA6\u6709\u6548 30 \u5206\u949F",
                formatPromptCacheLifetime(KnownPromptCacheExpiry(1_000L, 30L * 60_000L, 1_801_000L, estimate = true)),
            )
        }
    }

    @Test
    fun `computes deterministic countdown tick delays and stops after expiry`() {
        val expiry = KnownPromptCacheExpiry(
            lastRequestAtMs = 1_000_000L,
            ttlMs = 30L * 60_000L,
            expiresAtMs = 1_000_000L + 30L * 60_000L,
            estimate = false,
        )
        assertNull(nextPromptCacheTickDelayMs(null, 1_000_000L))
        // Expired returns null so no coroutine loop keeps running.
        assertNull(nextPromptCacheTickDelayMs(expiry, expiry.expiresAtMs))
        assertNull(nextPromptCacheTickDelayMs(expiry, expiry.expiresAtMs + 5_000L))

        // Within last 5 minutes ticks on ~1s intervals.
        val insideSeconds = nextPromptCacheTickDelayMs(expiry, expiry.expiresAtMs - 90_000L)
        assertNotNull(insideSeconds)
        assertTrue(insideSeconds!! in 200L..1_000L)

        // Above 5 minutes ticks coarsely (at most 15s) to stay battery-friendly.
        val coarse = nextPromptCacheTickDelayMs(expiry, expiry.expiresAtMs - 20L * 60_000L)
        assertNotNull(coarse)
        assertTrue(coarse!! in 250L..15_000L)
    }

    @Test
    fun `builds footer indicator for timed cache across warm, ending, expired, and running states`() {
        val base = 10_000_000L
        val expiry = KnownPromptCacheExpiry(
            lastRequestAtMs = base,
            ttlMs = 5L * 60_000L,
            expiresAtMs = base + 5L * 60_000L,
            estimate = false,
        )
        val hit = PromptCacheHit(
            atMs = base,
            cacheRead = 92_000,
            cacheWrite = 2_000,
            uncachedInput = 6_000,
            totalInput = 100_000,
            share = 0.92,
            source = PromptCacheHit.Source.LAST_REQUEST,
        )
        val snapshot = PromptCacheSnapshot(
            expiry = expiry,
            hit = hit,
            drop = null,
            cachedContextTokens = 92_000,
        )

        withLocale("en") {
            val warm = buildPromptCacheFooterIndicator(snapshot, running = false, nowMs = base + 48_000L)
            assertNotNull(warm)
            assertEquals("Cache 92% \u00B7 4:12", warm!!.label)
            assertEquals("92% \u00B7 4:12", warm.compactLabel)
            assertEquals(PromptCacheIconKind.TIMER, warm.iconKind)
            assertEquals(PromptCacheTone.NEUTRAL, warm.tone)
            assertTrue(warm.hasCountdown)

            // Last minute warns when idle, stays neutral while a turn runs.
            val endingIdle = buildPromptCacheFooterIndicator(snapshot, running = false, nowMs = expiry.expiresAtMs - 45_000L)
            assertEquals("Cache 92% \u00B7 0:45", endingIdle!!.label)
            assertEquals(PromptCacheTone.WARNING, endingIdle.tone)

            val endingRunning = buildPromptCacheFooterIndicator(snapshot, running = true, nowMs = expiry.expiresAtMs - 45_000L)
            assertEquals(PromptCacheTone.NEUTRAL, endingRunning!!.tone)

            // Expired warns when idle and switches to neutral once a new turn runs.
            val expiredIdle = buildPromptCacheFooterIndicator(snapshot, running = false, nowMs = expiry.expiresAtMs + 1_000L)
            assertEquals("Cache expired", expiredIdle!!.label)
            assertEquals("Expired", expiredIdle.compactLabel)
            assertEquals(PromptCacheTone.WARNING, expiredIdle.tone)

            val expiredRunning = buildPromptCacheFooterIndicator(snapshot, running = true, nowMs = expiry.expiresAtMs + 1_000L)
            assertEquals(PromptCacheTone.NEUTRAL, expiredRunning!!.tone)
        }

        withLocale("zh-CN") {
            val warmZh = buildPromptCacheFooterIndicator(snapshot, running = false, nowMs = base + 48_000L)
            assertEquals("\u7F13\u5B58 92% \u00B7 4:12", warmZh!!.label)

            val expiredZh = buildPromptCacheFooterIndicator(snapshot, running = false, nowMs = expiry.expiresAtMs)
            assertEquals("\u7F13\u5B58\u5DF2\u8FC7\u671F", expiredZh!!.label)
            assertEquals("\u5DF2\u8FC7\u671F", expiredZh.compactLabel)
        }
    }

    @Test
    fun `builds footer indicator for hit-rate-only models, ttl-only sessions, cache drops, and missing data`() {
        val base = 10_000_000L
        val empty = PromptCacheSnapshot(expiry = null, hit = null, drop = null, cachedContextTokens = 0)
        assertNull(buildPromptCacheFooterIndicator(empty, running = false, nowMs = base))
        assertNull(buildPromptCacheInfoPresentation(empty, running = false, nowMs = base))

        // Hit-rate-only model (e.g. Antigravity Gemini with dynamic server-managed cache).
        val hitOnly = PromptCacheSnapshot(
            expiry = null,
            hit = PromptCacheHit(
                atMs = base,
                cacheRead = 88_000,
                cacheWrite = 0,
                uncachedInput = 12_000,
                totalInput = 100_000,
                share = 0.88,
                source = PromptCacheHit.Source.LAST_REQUEST,
            ),
            drop = null,
            cachedContextTokens = 100_000,
        )
        withLocale("en") {
            val indicator = buildPromptCacheFooterIndicator(hitOnly, running = false, nowMs = base)
            assertNotNull(indicator)
            assertEquals("Cache 88%", indicator!!.label)
            assertEquals("88%", indicator.compactLabel)
            assertEquals(PromptCacheIconKind.DATABASE, indicator.iconKind)
            assertEquals(PromptCacheTone.NEUTRAL, indicator.tone)
            assertFalse(indicator.hasCountdown)
        }

        // Sharp cache hit drop elevates hit-rate-only pill to gentle warning tone when idle.
        val withDrop = hitOnly.copy(
            drop = PromptCacheDrop(
                at = base.toDouble(),
                baselineShare = 0.92,
                currentShare = 0.20,
                baselineCacheRead = 92_000,
                currentCacheRead = 20_000,
                currentTotalInput = 100_000,
                missedTokens = 80_000,
                reason = PromptCacheDrop.Reason.MODEL_CHANGED,
            ),
        )
        withLocale("en") {
            val dropped = buildPromptCacheFooterIndicator(withDrop, running = false, nowMs = base)
            assertEquals(PromptCacheTone.WARNING, dropped!!.tone)
        }

        // TTL-only session with estimated retention (no hit metrics yet) prefixes time with ~.
        val ttlOnly = PromptCacheSnapshot(
            expiry = KnownPromptCacheExpiry(
                lastRequestAtMs = base,
                ttlMs = 30L * 60_000L,
                expiresAtMs = base + 30L * 60_000L,
                estimate = true,
            ),
            hit = null,
            drop = null,
            cachedContextTokens = 40_000,
        )
        withLocale("en") {
            val est = buildPromptCacheFooterIndicator(ttlOnly, running = false, nowMs = base + 2L * 60_000L)
            assertNotNull(est)
            assertEquals("Cache ~28m", est!!.label)
            assertEquals("~28m", est.compactLabel)
            assertEquals(PromptCacheIconKind.TIMER, est.iconKind)
            assertEquals(PromptCacheTone.NEUTRAL, est.tone)
        }
    }

    @Test
    fun `builds Session Info Prompt cache section for timed, expired, dynamic, and dropped states`() {
        val utc = TimeZone.getTimeZone("UTC")
        val atMs = (9L * 3600L + 15L * 60L) * 1_000L // 09:15 UTC

        // 1. Timed cache with hit breakdown + drop notice.
        val timedSnapshot = PromptCacheSnapshot(
            expiry = KnownPromptCacheExpiry(
                lastRequestAtMs = atMs,
                ttlMs = 5L * 60_000L,
                expiresAtMs = atMs + 5L * 60_000L,
                estimate = false,
            ),
            hit = PromptCacheHit(
                atMs = atMs,
                cacheRead = 80_000,
                cacheWrite = 5_000,
                uncachedInput = 15_000,
                totalInput = 100_000,
                share = 0.80,
                source = PromptCacheHit.Source.LAST_REQUEST,
            ),
            drop = PromptCacheDrop(
                at = atMs.toDouble(),
                baselineShare = 0.95,
                currentShare = 0.20,
                baselineCacheRead = 95_000,
                currentCacheRead = 20_000,
                currentTotalInput = 100_000,
                missedTokens = 80_000,
                reason = PromptCacheDrop.Reason.COMPACTED,
            ),
            cachedContextTokens = 85_000,
        )
        withLocale("en") {
            val info = buildPromptCacheInfoPresentation(
                snapshot = timedSnapshot,
                running = false,
                nowMs = atMs + 60_000L,
                timeZone = utc,
            )
            assertNotNull(info)
            assertEquals("80% hit \u00B7 4:00 remaining", info!!.detail)
            assertEquals(PromptCacheTone.WARNING, info.detailTone) // drop notice present
            assertEquals(0.8f, info.progressShare, 1e-4f)
            assertEquals("4:00 left \u00B7 85.0k tokens cached", info.statusSummary)
            assertNotNull(info.dropNotice)
            assertEquals("Prompt cache hit dropped", info.dropNotice!!.title)
            assertEquals("95% \u2192 20% \u00B7 Context compacted", info.dropNotice!!.detail)
            assertEquals(
                listOf(
                    PromptCacheInfoRow("Cache hit", "80% (80.0k / 100.0k)"),
                    PromptCacheInfoRow("Cache read", "80.0k"),
                    PromptCacheInfoRow("Cache write", "5.0k"),
                    PromptCacheInfoRow("Uncached input", "15.0k"),
                    PromptCacheInfoRow("Retention", "Lasts 5 min"),
                    PromptCacheInfoRow("Last request", "09:15"),
                ),
                info.rows,
            )
            assertEquals(
                "Reply before it runs out and the cached part costs about a tenth as much.",
                info.footnote,
            )

            // Expired state updates detail, progress, and cost summary.
            val expiredInfo = buildPromptCacheInfoPresentation(
                snapshot = timedSnapshot.copy(drop = null),
                running = false,
                nowMs = atMs + 6L * 60_000L,
                timeZone = utc,
            )
            assertEquals("Expired", expiredInfo!!.detail)
            assertEquals(PromptCacheTone.WARNING, expiredInfo.detailTone)
            assertEquals(0f, expiredInfo.progressShare)
            assertEquals(
                "The next message reads about 85.0k tokens again at full price.",
                expiredInfo.statusSummary,
            )
            assertNull(expiredInfo.footnote)
        }

        // 2. Dynamic hit-rate-only model with zero cacheWrite (Cache write row omitted) and SESSION_TOTALS fallback.
        val dynamicSnapshot = PromptCacheSnapshot(
            expiry = null,
            hit = PromptCacheHit(
                atMs = null,
                cacheRead = 90_000,
                cacheWrite = 0,
                uncachedInput = 10_000,
                totalInput = 100_000,
                share = 0.90,
                source = PromptCacheHit.Source.SESSION_TOTALS,
            ),
            drop = null,
            cachedContextTokens = 90_000,
        )
        withLocale("zh-CN") {
            val dynamicZh = buildPromptCacheInfoPresentation(
                snapshot = dynamicSnapshot,
                running = false,
                nowMs = atMs,
                timeZone = utc,
            )
            assertNotNull(dynamicZh)
            assertEquals(PromptCacheIconKind.DATABASE, dynamicZh!!.iconKind)
            assertEquals("\u547D\u4E2D 90%", dynamicZh.detail)
            assertEquals(0.9f, dynamicZh.progressShare, 1e-4f)
            assertNull(dynamicZh.statusSummary)
            assertEquals(
                listOf(
                    PromptCacheInfoRow(KettuStrings.t("Session cache hit"), "90% (90.0k / 100.0k)"),
                    PromptCacheInfoRow(KettuStrings.t("Cache read"), "90.0k"),
                    PromptCacheInfoRow(KettuStrings.t("Uncached input"), "10.0k"),
                    PromptCacheInfoRow(KettuStrings.t("Retention"), KettuStrings.t("Dynamic lifetime")),
                ),
                dynamicZh.rows,
            )
            assertEquals(
                KettuStrings.t(
                    "This model's cache lifetime is managed dynamically by the server, with no fixed countdown.",
                ),
                dynamicZh.footnote,
            )
        }
    }
}
