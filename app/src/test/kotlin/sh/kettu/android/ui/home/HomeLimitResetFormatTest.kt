package sh.kettu.android.ui.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.LastTurn
import java.time.Instant
import java.time.ZoneId

/**
 * Unit tests for plan-limit reset time formatting and abnormal turn subtitle fallbacks
 * in HomeScreen across English and Simplified Chinese locales.
 */
class HomeLimitResetFormatTest {

    private fun withLocale(locale: String, block: () -> Unit) {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = locale
            block()
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    private fun limitTurn(
        label: String = "5-hour",
        resetsAt: Double? = null,
    ): LastTurn = LastTurn(
        reason = LastTurn.Reason.LIMIT,
        endedAt = 1_764_584_100_000.0,
        limit = LastTurn.Limit(
            window = "five_hour",
            label = label,
            account = "user@example.com",
            resetsAt = resetsAt,
        ),
    )

    @Test
    fun `formats same-day future reset time as HH mm instead of Now`() {
        val utc = ZoneId.of("UTC")
        val nowMs = Instant.parse("2026-12-01T10:15:00Z").toEpochMilli()
        val laterSameDayMs = Instant.parse("2026-12-01T15:30:00Z").toEpochMilli().toDouble()
        val thirtySecondsLaterMs = Instant.parse("2026-12-01T10:15:30Z").toEpochMilli().toDouble()

        assertEquals("15:30", formatLimitResetTime(laterSameDayMs, nowMs = nowMs, zoneId = utc, isChinese = false))
        assertEquals("15:30", formatLimitResetTime(laterSameDayMs, nowMs = nowMs, zoneId = utc, isChinese = true))
        assertEquals("10:15", formatLimitResetTime(thirtySecondsLaterMs, nowMs = nowMs, zoneId = utc, isChinese = false))

        withLocale("en") {
            val line = formatAbnormalTurnLine(limitTurn(resetsAt = laterSameDayMs), nowMs = nowMs, zoneId = utc)
            assertEquals("5-hour full until 15:30" to true, line)
            assertFalse(line!!.first.contains("Now"))

            val soonLine = formatAbnormalTurnLine(limitTurn(resetsAt = thirtySecondsLaterMs), nowMs = nowMs, zoneId = utc)
            assertEquals("5-hour full until 10:15" to true, soonLine)
            assertFalse(soonLine!!.first.contains("Now"))
        }

        withLocale("zh-CN") {
            val line = formatAbnormalTurnLine(limitTurn(resetsAt = laterSameDayMs), nowMs = nowMs, zoneId = utc)
            assertEquals("5-hour \u7528\u6EE1\uFF0C15:30 \u6062\u590D" to true, line)
            assertFalse(line!!.first.contains("\u521A\u521A"))
        }
    }

    @Test
    fun `formats cross-day future reset time with localized date and HH mm`() {
        val utc = ZoneId.of("UTC")
        val shanghai = ZoneId.of("Asia/Shanghai")

        // Ten minutes across midnight should include the date.
        val lateNightMs = Instant.parse("2026-12-01T23:55:00Z").toEpochMilli()
        val afterMidnightMs = Instant.parse("2026-12-02T00:05:00Z").toEpochMilli().toDouble()

        // Multi-day weekly window reset.
        val morningMs = Instant.parse("2026-12-01T10:00:00Z").toEpochMilli()
        val fiveDaysLaterMs = Instant.parse("2026-12-06T08:45:00Z").toEpochMilli().toDouble()

        assertEquals("Dec 2, 00:05", formatLimitResetTime(afterMidnightMs, nowMs = lateNightMs, zoneId = utc, isChinese = false))
        assertEquals("12\u67082\u65E5 00:05", formatLimitResetTime(afterMidnightMs, nowMs = lateNightMs, zoneId = utc, isChinese = true))

        withLocale("en") {
            assertEquals(
                "5-hour full until Dec 2, 00:05" to true,
                formatAbnormalTurnLine(limitTurn(resetsAt = afterMidnightMs), nowMs = lateNightMs, zoneId = utc),
            )
            assertEquals(
                "Weekly full until Dec 6, 08:45" to true,
                formatAbnormalTurnLine(limitTurn(label = "Weekly", resetsAt = fiveDaysLaterMs), nowMs = morningMs, zoneId = utc),
            )
        }

        withLocale("zh-CN") {
            assertEquals(
                "5-hour \u7528\u6EE1\uFF0C12\u67082\u65E5 00:05 \u6062\u590D" to true,
                formatAbnormalTurnLine(limitTurn(resetsAt = afterMidnightMs), nowMs = lateNightMs, zoneId = utc),
            )
            assertEquals(
                "Weekly \u7528\u6EE1\uFF0C12\u67086\u65E5 08:45 \u6062\u590D" to true,
                formatAbnormalTurnLine(limitTurn(label = "Weekly", resetsAt = fiveDaysLaterMs), nowMs = morningMs, zoneId = utc),
            )
        }

        // Same instants are same-day in UTC (15:30 -> 17:00) but cross-day in Asia/Shanghai (23:30 -> next day 01:00).
        val tzNowMs = Instant.parse("2026-12-01T15:30:00Z").toEpochMilli()
        val tzResetMs = Instant.parse("2026-12-01T17:00:00Z").toEpochMilli().toDouble()
        assertEquals("17:00", formatLimitResetTime(tzResetMs, nowMs = tzNowMs, zoneId = utc, isChinese = false))
        assertEquals("Dec 2, 01:00", formatLimitResetTime(tzResetMs, nowMs = tzNowMs, zoneId = shanghai, isChinese = false))
        assertEquals("12\u67082\u65E5 01:00", formatLimitResetTime(tzResetMs, nowMs = tzNowMs, zoneId = shanghai, isChinese = true))
    }

    @Test
    fun `falls back to limit reached when resetsAt is past, equal to now, zero, invalid, or null`() {
        val utc = ZoneId.of("UTC")
        val nowMs = Instant.parse("2026-12-01T10:15:00Z").toEpochMilli()

        val fallbackTimestamps: List<Double?> = listOf(
            null,
            0.0,
            -1_000.0,
            (nowMs - 60_000L).toDouble(),
            nowMs.toDouble(),
            nowMs.toDouble() + 0.4,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            Double.MAX_VALUE,
        )

        for (ts in fallbackTimestamps) {
            if (ts != null) {
                assertNull(formatLimitResetTime(ts, nowMs = nowMs, zoneId = utc, isChinese = false), "Expected null for $ts")
                assertNull(formatLimitResetTime(ts, nowMs = nowMs, zoneId = utc, isChinese = true), "Expected null for $ts")
            }

            withLocale("en") {
                val line = formatAbnormalTurnLine(limitTurn(resetsAt = ts), nowMs = nowMs, zoneId = utc)
                assertEquals("5-hour limit reached" to true, line, "Expected English fallback for $ts")
                assertFalse(line!!.first.contains("full until"), "Unexpected 'full until' for $ts")
                assertFalse(line.first.contains("Now"), "Unexpected 'Now' for $ts")
            }

            withLocale("zh-CN") {
                val line = formatAbnormalTurnLine(limitTurn(resetsAt = ts), nowMs = nowMs, zoneId = utc)
                assertEquals("5-hour \u9650\u989D\u5DF2\u7528\u5B8C" to true, line, "Expected Chinese fallback for $ts")
                assertFalse(line!!.first.contains("\u6062\u590D"), "Unexpected reset suffix for $ts")
                assertFalse(line.first.contains("\u521A\u521A"), "Unexpected 'Now' for $ts")
            }
        }
    }

    @Test
    fun `falls back to Plan label when limit metadata or label is missing and preserves other turn reasons`() {
        val utc = ZoneId.of("UTC")
        val nowMs = Instant.parse("2026-12-01T10:15:00Z").toEpochMilli()

        withLocale("en") {
            assertEquals(
                "Plan limit reached" to true,
                formatAbnormalTurnLine(LastTurn(reason = LastTurn.Reason.LIMIT, endedAt = nowMs.toDouble(), limit = null), nowMs = nowMs, zoneId = utc),
            )
            assertEquals(
                "Plan limit reached" to true,
                formatAbnormalTurnLine(limitTurn(label = "   ", resetsAt = null), nowMs = nowMs, zoneId = utc),
            )
            assertNull(formatAbnormalTurnLine(null, nowMs = nowMs, zoneId = utc))
            assertNull(formatAbnormalTurnLine(LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = nowMs.toDouble()), nowMs = nowMs, zoneId = utc))
            assertEquals(
                "Connection timed out" to true,
                formatAbnormalTurnLine(
                    LastTurn(reason = LastTurn.Reason.FAILED, endedAt = nowMs.toDouble(), error = "Connection timed out\nstack trace"),
                    nowMs = nowMs,
                    zoneId = utc,
                ),
            )
            assertEquals(
                "Cancelled" to false,
                formatAbnormalTurnLine(LastTurn(reason = LastTurn.Reason.CANCELLED, endedAt = nowMs.toDouble()), nowMs = nowMs, zoneId = utc),
            )
        }

        withLocale("zh-CN") {
            val missingLabelLine = formatAbnormalTurnLine(
                LastTurn(reason = LastTurn.Reason.LIMIT, endedAt = nowMs.toDouble(), limit = null),
                nowMs = nowMs,
                zoneId = utc,
            )
            assertTrue(missingLabelLine != null && missingLabelLine.second)
            assertEquals("\u8BA1\u5212 \u9650\u989D\u5DF2\u7528\u5B8C", missingLabelLine!!.first)
        }
    }
}
