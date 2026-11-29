package sh.kettu.android.ui.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.EditFromFacts
import sh.kettu.kit.model.KnownPromptCacheExpiry

class EditFromHerePresentationTest {

    @Test
    fun `distinguishes conversation-only rewind from file-reverting rewind in English and Simplified Chinese`() {
        val prevLocale = KettuStrings.currentLocale
        try {
            val piFileFacts = EditFromFacts(
                entryId = "u-1",
                turns = 2,
                files = 1,
                filesBack = false,
                commands = false,
                running = true,
                tasks = 1,
                keptTokens = 24_500,
            )
            val clineCommandFacts = EditFromFacts(
                entryId = "u-1",
                turns = 1,
                files = 0,
                filesBack = false,
                commands = true,
                running = false,
                tasks = 2,
                keptTokens = 0,
            )
            val openCodeFacts = EditFromFacts(
                entryId = "u-1",
                turns = 1,
                files = 3,
                filesBack = true,
                commands = true,
                running = false,
                tasks = 0,
                keptTokens = null,
            )
            val warmCache = KnownPromptCacheExpiry(
                lastRequestAtMs = 1_000_000L,
                ttlMs = 3_600_000L,
                expiresAtMs = 4_600_000L,
                estimate = false,
            )
            val expiredCache = KnownPromptCacheExpiry(
                lastRequestAtMs = 1_000_000L,
                ttlMs = 300_000L,
                expiresAtMs = 1_300_000L,
                estimate = true,
            )

            KettuStrings.currentLocale = "en"
            val piEn = buildEditConfirmPresentation(piFileFacts, expiredCache, nowMs = 2_000_000L)
            assertEquals("Edit from here?", piEn.title)
            assertTrue(piEn.body.contains("2 turns in all"))
            assertTrue(piEn.rows.any { it.text == "Stops the running turn" })
            assertTrue(piEn.rows.any { it.text == "Stops 1 background task" })
            assertTrue(piEn.rows.any { it.text == "1 file changed since stays as it is" })
            assertTrue(piEn.rows.any { it.text == "Prompt cache expired · 24.5k tokens sent again" && it.warn })

            val clineEn = buildEditConfirmPresentation(clineCommandFacts, warmCache, nowMs = 1_600_000L)
            assertTrue(clineEn.body.contains("1 turn in all"))
            assertTrue(clineEn.rows.any { it.text == "Stops 2 background tasks" })
            assertTrue(clineEn.rows.any { it.text == "File changes since stay as they are" })
            assertTrue(clineEn.rows.any { it.text == "Prompt cache kept · 50 min left" && !it.warn })

            val openCodeEn = buildEditConfirmPresentation(openCodeFacts, expiredCache, nowMs = 2_000_000L)
            assertTrue(openCodeEn.rows.any { it.text == "Files changed since go back as they were; Put back restores them" })
            assertTrue(openCodeEn.rows.any { it.text == "Prompt cache expired" && it.warn })
            assertEquals("Rewound 1 turn", formatRewoundTurnsLabel(1))
            assertEquals("Rewound 3 turns", formatRewoundTurnsLabel(3))

            KettuStrings.currentLocale = "zh-CN"
            val piZh = buildEditConfirmPresentation(piFileFacts, expiredCache, nowMs = 2_000_000L)
            assertEquals("从这里重新编辑？", piZh.title)
            assertTrue(piZh.body.contains("一共 2 轮"))
            assertTrue(piZh.rows.any { it.text == "会停掉正在跑的一轮" })
            assertTrue(piZh.rows.any { it.text == "会停掉 1 个后台任务" })
            assertTrue(piZh.rows.any { it.text == "之后改过的 1 个文件保持原样" })
            assertTrue(piZh.rows.any { it.text == "提示词缓存已过期 · 会重新发送 24.5k 个 token" && it.warn })

            val clineZh = buildEditConfirmPresentation(clineCommandFacts, warmCache, nowMs = 4_480_000L)
            assertTrue(clineZh.rows.any { it.text == "会停掉 2 个后台任务" })
            assertTrue(clineZh.rows.any { it.text == "之后的文件改动保持原样" })
            assertTrue(clineZh.rows.any { it.text == "提示词缓存还在 · 还剩 2:00" && !it.warn })

            val openCodeZh = buildEditConfirmPresentation(openCodeFacts, expiredCache, nowMs = 2_000_000L)
            assertTrue(openCodeZh.rows.any { it.text == "之后改过的文件会退回原样，放回原处可以恢复" })
            assertTrue(openCodeZh.rows.any { it.text == "提示词缓存已过期" && it.warn })
            assertEquals("已回退 1 轮", formatRewoundTurnsLabel(1))
            assertEquals("已回退 3 轮", formatRewoundTurnsLabel(3))
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun `formats countdown seconds within five minutes and compact token counts`() {
        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "en"
            assertEquals("10 min", formatCacheTimeLeft(10L * 60_000L))
            assertEquals("5:00", formatCacheTimeLeft(5L * 60_000L))
            assertEquals("1:05", formatCacheTimeLeft(64_100L))
            assertEquals("0:00", formatCacheTimeLeft(0L))

            assertEquals("850", formatCompactTokens(850))
            assertEquals("12k", formatCompactTokens(12_000))
            assertEquals("12.4k", formatCompactTokens(12_400))
            assertEquals("1.2M", formatCompactTokens(1_200_000))
            assertFalse(formatCompactTokens(2_000_000).contains(".0"))
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }
}
