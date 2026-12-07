package sh.kettu.android.ui.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.settings.formatClientLastSeen

/**
 * Unit tests for relative timestamp formatting used by Home Bots cards, sessions,
 * and account device lists across English and Simplified Chinese locales.
 */
class HomeRelativeTimeFormatTest {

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
    fun formatShortAgoShowsJustNowForRecentActivityInChineseAndEnglish() {
        val nowMs = 1_764_584_100_000L
        val tenSecondsAgo = (nowMs - 10_000L).toDouble()
        val fiveMinutesAgo = (nowMs - 5 * 60_000L).toDouble()
        val twoHoursAgo = (nowMs - 2 * 3_600_000L).toDouble()
        val threeDaysAgo = (nowMs - 3 * 86_400_000L).toDouble()

        withLocale("zh-CN") {
            val recent = formatShortAgo(tenSecondsAgo, nowMs = nowMs)
            assertEquals("刚刚", recent)
            assertNotEquals("立即重启", recent)
            assertEquals("5 分钟", formatShortAgo(fiveMinutesAgo, nowMs = nowMs))
            assertEquals("2 小时", formatShortAgo(twoHoursAgo, nowMs = nowMs))
            assertEquals("3 天", formatShortAgo(threeDaysAgo, nowMs = nowMs))
            assertEquals("", formatShortAgo(0.0, nowMs = nowMs))
        }

        withLocale("en") {
            assertEquals("Now", formatShortAgo(tenSecondsAgo, nowMs = nowMs))
            assertEquals("5 min", formatShortAgo(fiveMinutesAgo, nowMs = nowMs))
            assertEquals("2 h", formatShortAgo(twoHoursAgo, nowMs = nowMs))
            assertEquals("3 d", formatShortAgo(threeDaysAgo, nowMs = nowMs))
            assertEquals("", formatShortAgo(0.0, nowMs = nowMs))
        }
    }

    @Test
    fun formatRelativeClockShowsJustNowForRecentActivityInChineseAndEnglish() {
        val nowMs = 1_764_584_100_000L
        val twentySecondsAgo = (nowMs - 20_000L).toDouble()
        val tenMinutesAgo = (nowMs - 10 * 60_000L).toDouble()
        val twoDaysAgo = (nowMs - 2 * 86_400_000L).toDouble()

        withLocale("zh-CN") {
            val recent = formatRelativeClock(twentySecondsAgo, nowMs = nowMs)
            assertEquals("刚刚", recent)
            assertNotEquals("立即重启", recent)
            assertEquals("10 分钟", formatRelativeClock(tenMinutesAgo, nowMs = nowMs))
            assertEquals("2 天", formatRelativeClock(twoDaysAgo, nowMs = nowMs))
            assertEquals("", formatRelativeClock(0.0, nowMs = nowMs))
        }

        withLocale("en") {
            assertEquals("Now", formatRelativeClock(twentySecondsAgo, nowMs = nowMs))
            assertEquals("10 min", formatRelativeClock(tenMinutesAgo, nowMs = nowMs))
            assertEquals("2 d", formatRelativeClock(twoDaysAgo, nowMs = nowMs))
            assertEquals("", formatRelativeClock(0.0, nowMs = nowMs))
        }
    }

    @Test
    fun formatClientLastSeenUsesJustNowRatherThanRestartActionInChinese() {
        val recentMs = System.currentTimeMillis() - 10_000L

        withLocale("zh-CN") {
            val label = formatClientLastSeen(recentMs)
            assertEquals("刚刚", label)
            assertNotEquals("立即重启", label)
        }

        withLocale("en") {
            assertEquals("Now", formatClientLastSeen(recentMs))
        }
    }
}
