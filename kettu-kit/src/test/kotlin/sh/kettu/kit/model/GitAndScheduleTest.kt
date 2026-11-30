package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class GitAndScheduleTest {

    @Test
    fun `GitSteps 5步进度线与下一步决策计算准确`() {
        val ghRepo = GitStatus.GitHubRepository(owner = "KettuAI", repo = "Kettu")
        val base = GitStatus(
            projectPath = "/repo",
            repo = GitStatus.Repository(root = "/repo", gitDir = "/repo/.git"),
            head = GitStatus.Head(branch = "feat/android-kit", oid = "2222222", detached = false),
            upstream = GitStatus.Tracking(name = "origin/feat/android-kit", ahead = 2, behind = 0),
            base = GitStatus.Tracking(name = "main", ahead = 2, behind = 0),
            changes = GitStatus.Changes(staged = 0, unstaged = 2, untracked = 1, conflicted = 0, insertions = 30, deletions = 5),
            commits = listOf(
                CommitSummary(oid = "2222222", subject = "feat: step 2", authoredAt = 2000.0, pushed = false),
                CommitSummary(oid = "1111111", subject = "feat: step 1", authoredAt = 1000.0, pushed = false),
            ),
            remote = GitStatus.Remote(name = "origin", url = "https://github.com/KettuAI/Kettu.git", github = ghRepo),
            defaultBranch = "main",
            push = GitPushTarget(kind = "remote", remote = "origin", branch = "feat/android-kit", setUpstream = false, github = ghRepo),
        )
        assertEquals(3, base.changeCount)
        assertEquals(2, base.unpushedCount)
        assertEquals(
            "https://github.com/KettuAI/Kettu/compare/main...feat%2Fandroid-kit?expand=1",
            base.compareUrl,
        )

        // 1. 有未提交改动 -> 下一步应为提交
        val step1 = base.nextStep(pullRequest = null, gh = GitHubCLIState.READY)
        assertEquals(GitNextStep.Kind.COMMIT, step1.kind)
        assertEquals(3, step1.values.count)
        val journey1 = base.journey(pullRequest = null, gh = GitHubCLIState.READY)
        assertEquals(5, journey1.size)
        assertEquals(GitJourneyStep.Tone.HOLD, journey1[0].tone)
        assertEquals(GitJourneyStep.Tone.NOW, journey1[1].tone)

        // 2. 清空改动后仍有未推送提交 -> 下一步应为 Push
        val cleanAhead = base.copy(changes = GitStatus.Changes())
        val step2 = cleanAhead.nextStep(pullRequest = null, gh = GitHubCLIState.READY)
        assertEquals(GitNextStep.Kind.PUSH, step2.kind)
        assertEquals(2, step2.values.count)

        // 3. 已推送且尚无 PR -> 下一步为创建 PR
        val pushed = cleanAhead.copy(
            upstream = GitStatus.Tracking(name = "origin/feat/android-kit", ahead = 0, behind = 0),
            commits = cleanAhead.commits.map { it.copy(pushed = true) },
        )
        val step3 = pushed.nextStep(pullRequest = null, gh = GitHubCLIState.READY)
        assertEquals(GitNextStep.Kind.CREATE_PR, step3.kind)

        // 4. PR 已合并 -> 进度第 4 步 DONE、第 5 步 MERGED，下一步为 MERGED
        val mergedPr = PullRequest(
            owner = "KettuAI",
            repo = "Kettu",
            number = 42,
            url = "https://github.com/KettuAI/Kettu/pull/42",
            title = "Android KettuKit",
            state = PullRequest.State.MERGED,
            head = "feat/android-kit",
            base = "main",
            checks = PullRequest.Checks(state = PullRequest.Checks.State.PASSING, passed = 3, failed = 0, pending = 0),
            mergedAt = 3000.0,
            additions = 500,
            deletions = 10,
            changedFiles = 12,
        )
        assertEquals(GitNextStep.Kind.MERGED, pushed.nextStep(mergedPr, GitHubCLIState.READY).kind)
        val journey4 = pushed.journey(mergedPr, GitHubCLIState.READY)
        assertEquals(GitJourneyStep.Tone.DONE, journey4[3].tone)
        assertEquals(GitJourneyStep.Tone.MERGED, journey4[4].tone)
    }

    @Test
    fun `LineDiff LCS 计算与统一 Diff 解析准确`() {
        val diff = LineDiff.compute("line1\nold2\nline3", "line1\nnew2\nline3\nline4")
        assertTrue(diff.lines.any { it.kind == DiffLine.Kind.REMOVED && it.text == "old2" })
        assertTrue(diff.lines.any { it.kind == DiffLine.Kind.ADDED && it.text == "new2" })
        assertTrue(diff.lines.any { it.kind == DiffLine.Kind.ADDED && it.text == "line4" })
        assertEquals(2, diff.insertions)
        assertEquals(1, diff.deletions)

        val unified = """
            --- a/App.kt
            +++ b/App.kt
            @@ -1,3 +1,3 @@
             fun main() {
            -    println("old")
            +    println("new")
             }
        """.trimIndent()
        val parsed = LineDiff.parseUnified(unified)
        assertEquals(4, parsed.lines.size)
        assertEquals(1, parsed.hunks.size)
        assertEquals(DiffLine.Kind.REMOVED, parsed.lines[1].kind)
        assertEquals(2, parsed.lines[1].oldNumber)
        assertEquals(DiffLine.Kind.ADDED, parsed.lines[2].kind)
        assertEquals(2, parsed.lines[2].newNumber)
    }

    @Test
    fun `GitHubReference 解析 PR 和 Issue 链接以及正则提及准确`() {
        val prRef = GitHubReference.fromUrl("https://github.com/KettuAI/Kettu/pull/2558/files")
        assertNotNull(prRef)
        assertEquals("KettuAI", prRef!!.owner)
        assertEquals("Kettu", prRef.repo)
        assertEquals(2558, prRef.number)
        assertEquals(GitHubReference.Kind.PULL, prRef.kind)
        assertEquals("https://github.com/KettuAI/Kettu/pull/2558", prRef.url)

        val issueRef = GitHubReference.fromUrl("https://github.com/KettuAI/ios/issues/456#issuecomment-1")
        assertEquals(GitHubReference.Kind.ISSUE, issueRef?.kind)
        assertEquals(456, issueRef?.number)

        val repo = GitStatus.GitHubRepository(owner = "KettuAI", repo = "android")
        val text = "修复了 KettuAI/Kettu#2558 与 #42，并忽略实体 &#99;"
        val mentions = GitHubReference.mentions(text, repository = repo)
        assertEquals(2, mentions.size)
        assertEquals("KettuAI/Kettu#2558", mentions[0].reference.short(repo))
        assertEquals("#42", mentions[1].reference.short(repo))
        assertEquals("KettuAI/android#42", mentions[1].reference.short(null))
    }

    @Test
    fun `Schedule 描述与下三次运行时间计算准确`() {
        val utc = ZoneId.of("UTC")
        // 2026-11-25 08:30:00 UTC（星期三）
        val nowMs = ZonedDateTime.of(2026, 11, 25, 8, 30, 0, 0, utc).toInstant().toEpochMilli().toDouble()

        // 1. 每 30 分钟
        val every = Schedule.Every(minutes = 30, from = nowMs)
        val everyRuns = every.nextThreeRuns(nowMs, utc)
        assertEquals(3, everyRuns.size)
        assertEquals(nowMs + 30 * 60_000.0, everyRuns[0].at)
        assertEquals(nowMs + 60 * 60_000.0, everyRuns[1].at)
        assertEquals(nowMs + 90 * 60_000.0, everyRuns[2].at)
        assertTrue(every.describe(Locale.SIMPLIFIED_CHINESE).contains("30"))

        // 2. 工作日 09:00（周三 09:00 -> 周四 09:00 -> 周五 09:00）
        val weekly = Schedule.Weekly(days = listOf(1, 2, 3, 4, 5), time = "09:00")
        val weeklyRuns = weekly.nextThreeRuns(nowMs, utc)
        assertEquals(3, weeklyRuns.size)
        val dates = weeklyRuns.map { Instant.ofEpochMilli(it.at.toLong()).atZone(utc) }
        assertEquals(listOf(25, 26, 27), dates.map { it.dayOfMonth })
        assertTrue(dates.all { it.hour == 9 && it.minute == 0 })
        assertTrue(weekly.describe(Locale.SIMPLIFIED_CHINESE).contains("工作日"))

        // 3. Cron 表达式每小时 15 分
        val cron = Schedule.CronExpr("15 * * * *")
        assertNull(cron.problem(nowMs, utc))
        val cronRuns = cron.nextThreeRuns(nowMs, utc)
        assertEquals(3, cronRuns.size)
        val cronHours = cronRuns.map { Instant.ofEpochMilli(it.at.toLong()).atZone(utc) }
        assertEquals(listOf(9, 10, 11), cronHours.map { it.hour })
        assertTrue(cronHours.all { it.minute == 15 })
    }

    @Test
    fun `UsageCalendar 趋势、热力图分位数与 PlanLimit 窗口分级正确`() {
        val cal = UsageCalendar(zoneId = ZoneId.of("UTC"), firstWeekday = 1)
        val today = ZonedDateTime.of(2026, 11, 25, 0, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli().toDouble()
        val range = cal.range(UsageRange.Days(7), today = today, first = null)
        val starts = cal.dayStarts(range)
        assertEquals(8, starts.size)

        val summary = UsageSummary(
            days = listOf(
                DayUsage(day = 4, agentId = "claude-code", parts = TokenParts(input = 1000, output = 500, cacheRead = 500, cost = 0.02, requests = 2)),
                DayUsage(day = 5, agentId = "claude-code", parts = TokenParts(input = 2000, output = 1000, cacheRead = 1000, cost = 0.04, requests = 4)),
                DayUsage(day = 6, agentId = "codex", parts = TokenParts(input = 500, output = 500, cost = 0.01, requests = 1)),
            ),
            models = listOf(
                ModelUsage("claude-code", "claude-sonnet-4-6", TokenParts(input = 3000, output = 1500, cacheRead = 1500, cost = 0.06)),
                ModelUsage("codex", "gpt-5", TokenParts(input = 500, output = 500, cost = 0.01)),
            ),
            projects = emptyList(),
            sources = mapOf("claude-code" to UsageSource.Log),
            first = starts[4],
            agents = listOf("claude-code", "codex"),
            pricesAsOf = "2026-11-25",
        )

        val dayTotals = cal.dayTotals(summary, starts, agent = null)
        val figs = cal.figures(dayTotals, range, UsageMetric.TOKENS, UsageScope.COMPUTER)
        assertEquals(7000L, figs.tokens)
        assertEquals(3, figs.activeDays)
        assertEquals(3, cal.streaks(dayTotals, range, today).current)

        val trend = cal.trend(dayTotals, range)
        assertEquals(TrendUnit.DAY, trend.unit)
        assertEquals(7, trend.bars.size)

        val levels = UsageCalendar.heatLevels(listOf(0.0, 10.0, 20.0, 30.0, 40.0, 100.0))
        assertEquals(0, levels[0])
        assertEquals(4, levels[5])

        val limits = listOf(
            PlanLimit("five_hour", "5-hour", usedPercent = 45.0, resetsAt = today + 3_600_000.0, state = PlanLimit.State.OK, observedAt = today),
            PlanLimit("seven_day", "Weekly", usedPercent = 92.0, resetsAt = today + 86_400_000.0, state = PlanLimit.State.WARNING, observedAt = today),
            PlanLimit("seven_day_opus", "Weekly · Opus models", usedPercent = 75.0, resetsAt = today + 86_400_000.0, state = PlanLimit.State.WARNING, observedAt = today),
        )
        assertEquals("Opus", limits[2].scope)
        assertEquals(PlanLimitLevel.BAD, limits.tightest(today)?.level)
        assertFalse(limits[0].isReached(today))
        assertEquals(2, limits.cardGroups(today).size)
    }

    @Test
    fun `TokenParts 与 UsageCalendar 支持超过 32 位 Int 上限的多十亿 Token 汇总不溢出`() {
        val cal = UsageCalendar(zoneId = ZoneId.of("UTC"), firstWeekday = 1)
        val today = ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli().toDouble()
        val range = cal.range(UsageRange.Days(30), today = today, first = null)
        val starts = cal.dayStarts(range)

        val bigDayJson = """
            {"day":0,"agentId":"codex","input":100000000,"output":20000000,"reasoning":0,"cacheRead":2500000000,"cacheWrite":0,"requests":1000,"turns":500,"cost":120.5,"unpricedTokens":0,"cacheSaved":800.0}
        """.trimIndent()
        val decodedDay = ModelJson.decodeFromString<DayUsage>(bigDayJson)
        assertEquals(2_500_000_000L, decodedDay.parts.cacheRead)
        assertEquals(2_620_000_000L, decodedDay.parts.total)

        val summary = UsageSummary(
            days = listOf(
                decodedDay,
                DayUsage(day = 1, agentId = "antigravity", parts = TokenParts(input = 150_000_000L, output = 30_000_000L, cacheRead = 2_000_000_000L, cost = 100.0, requests = 800L)),
            ),
            models = listOf(
                ModelUsage("codex", "gpt-6.2-sol", decodedDay.parts),
                ModelUsage("antigravity", "gemini-4-neon", TokenParts(input = 150_000_000L, output = 30_000_000L, cacheRead = 2_000_000_000L, cost = 100.0)),
            ),
        )
        val dayTotals = cal.dayTotals(summary, starts, agent = null)
        val figs = cal.figures(dayTotals, range, UsageMetric.TOKENS, UsageScope.COMPUTER)
        assertEquals(4_800_000_000L, figs.tokens)
        assertEquals(4_500_000_000L, figs.parts.cacheRead)
        assertTrue((figs.cacheShare ?: 0.0) in 0.94..0.95)
    }
}
