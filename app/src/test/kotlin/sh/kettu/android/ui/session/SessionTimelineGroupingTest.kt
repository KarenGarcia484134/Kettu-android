package sh.kettu.android.ui.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.AgentEntry
import sh.kettu.kit.model.ContentDigest
import sh.kettu.kit.model.GitEntry
import sh.kettu.kit.model.PlanEntry
import sh.kettu.kit.model.PlanItem
import sh.kettu.kit.model.StopReason
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.ThoughtEntry
import sh.kettu.kit.model.ToolContent
import sh.kettu.kit.model.ToolEntry
import sh.kettu.kit.model.TurnEndEntry
import sh.kettu.kit.model.TurnRunState
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.model.UserEntry

/**
 * 验证会话时间线分组与工作组语义汇总：
 * 1. 连续的思考与普通工具调用折叠为一个 WorkGroup；
 * 2. 中间穿插 Plan 更新、审批回执 User(approval=true)、空文本 Agent 时绝不截断工作组；
 * 3. 一轮对话仅在末尾生成唯一 TurnFooter（多 TurnEnd 累加耗时）；
 * 4. 工作组摘要按中英文语义汇总，杜绝英文单数漏翻。
 */
class SessionTimelineGroupingTest {

    @Test
    fun `pairs turn end with final agent reply only`() {
        val entries = listOf(
            ThreadEntry.User(UserEntry(id = "u1", content = listOf(UserContent.Text("检查一下")))),
            ThreadEntry.Thought(ThoughtEntry(id = "th1", markdown = "先查看文件", durationMs = 2400.0)),
            ThreadEntry.Tool(ToolEntry(id = "t1", title = "Read file", toolKind = ToolEntry.Kind.READ, status = ToolEntry.Status.COMPLETED)),
            ThreadEntry.Agent(AgentEntry(id = "a1", markdown = "我先看看这里。")),
            ThreadEntry.Tool(ToolEntry(id = "t2", title = "Edit file", toolKind = ToolEntry.Kind.EDIT, status = ToolEntry.Status.COMPLETED)),
            ThreadEntry.Agent(AgentEntry(id = "a2", markdown = "已经全部修好了。")),
            ThreadEntry.TurnEnd(TurnEndEntry(id = "te1", stopReason = StopReason.END_TURN, durationMs = 14200.0)),
        )

        val items = groupSessionTimeline(entries, emptyList())

        val footers = items.filterIsInstance<SessionTimelineItem.TurnFooter>()
        assertEquals(1, footers.size)
        assertEquals("te1", footers.first().id)
        assertEquals("a2", footers.first().reply.id)
        assertEquals(14200.0, footers.first().durationMs)

        val workGroups = items.filterIsInstance<SessionTimelineItem.WorkGroup>()
        assertEquals(2, workGroups.size)
        assertEquals(2, workGroups[0].steps.size)
        assertEquals(1, workGroups[1].steps.size)
    }

    @Test
    fun `plan updates and silent entries never split adjacent tool calls`() {
        val entries = listOf(
            ThreadEntry.User(UserEntry(id = "u1", content = listOf(UserContent.Text("发吧，然后该部署的都部署了吧")))),
            ThreadEntry.Tool(ToolEntry(id = "t1", title = "Checked download deploy state", toolKind = ToolEntry.Kind.EXECUTE, status = ToolEntry.Status.COMPLETED)),
            ThreadEntry.Plan(PlanEntry(id = "p1", items = listOf(PlanItem(content = "发布 relay 0.1.2", status = PlanItem.Status.IN_PROGRESS)))),
            ThreadEntry.Agent(AgentEntry(id = "a_empty", markdown = "   ", streaming = false)),
            ThreadEntry.User(UserEntry(id = "u_approval", content = listOf(UserContent.Text("approved")), approval = true)),
            ThreadEntry.Tool(ToolEntry(id = "t2", title = "Deployed download Worker", toolKind = ToolEntry.Kind.EXECUTE, status = ToolEntry.Status.COMPLETED)),
            ThreadEntry.Agent(AgentEntry(id = "a1", markdown = "下载服务已部署。")),
        )

        val items = groupSessionTimeline(entries, emptyList())

        val workGroups = items.filterIsInstance<SessionTimelineItem.WorkGroup>()
        assertEquals(1, workGroups.size, "中间穿插 Plan/空回复/审批回执不应将连续工具调用拆成多个独立组")
        assertEquals(listOf("t1", "t2"), workGroups.first().steps.map { it.id })
    }

    @Test
    fun `multiple turn ends in one user turn merge duration into one footer`() {
        val entries = listOf(
            ThreadEntry.User(UserEntry(id = "u1", content = listOf(UserContent.Text("部署一下")))),
            ThreadEntry.Agent(AgentEntry(id = "a1", markdown = "第一步完成")),
            ThreadEntry.TurnEnd(TurnEndEntry(id = "te1", stopReason = StopReason.END_TURN, durationMs = 5000.0)),
            ThreadEntry.Agent(AgentEntry(id = "a2", markdown = "全部完成")),
            ThreadEntry.TurnEnd(TurnEndEntry(id = "te2", stopReason = StopReason.END_TURN, durationMs = 7000.0)),
        )

        val items = groupSessionTimeline(entries, emptyList())

        val footers = items.filterIsInstance<SessionTimelineItem.TurnFooter>()
        assertEquals(1, footers.size)
        assertEquals("te2", footers.first().id)
        assertEquals("a2", footers.first().reply.id)
        assertEquals(12000.0, footers.first().durationMs)
    }

    @Test
    fun `new user message resets pending turn reply binding`() {
        val entries = listOf(
            ThreadEntry.User(UserEntry(id = "u1", content = listOf(UserContent.Text("第一轮")))),
            ThreadEntry.Agent(AgentEntry(id = "a1", markdown = "第一轮回复")),
            ThreadEntry.User(UserEntry(id = "u2", content = listOf(UserContent.Text("第二轮")))),
            ThreadEntry.Tool(ToolEntry(id = "t1", title = "Run test", toolKind = ToolEntry.Kind.EXECUTE, status = ToolEntry.Status.COMPLETED)),
            ThreadEntry.TurnEnd(TurnEndEntry(id = "te2", stopReason = StopReason.CANCELLED, durationMs = 3000.0)),
        )

        val items = groupSessionTimeline(entries, emptyList())

        assertTrue(items.none { it is SessionTimelineItem.TurnFooter })
        val last = items.last() as SessionTimelineItem.Entry
        assertTrue(last.entry is ThreadEntry.TurnEnd)
        assertEquals("te2", last.entry.id)
    }

    @Test
    fun `work group summary uses semantic localization in zh and en`() {
        val steps = listOf(
            ThreadEntry.Tool(ToolEntry(id = "t1", title = "cmd1", toolKind = ToolEntry.Kind.EXECUTE, status = ToolEntry.Status.COMPLETED)),
            ThreadEntry.Tool(ToolEntry(id = "t2", title = "cmd2", toolKind = ToolEntry.Kind.EXECUTE, status = ToolEntry.Status.COMPLETED)),
        )
        val savedLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            val zh = buildWorkGroupSummary(steps)
            assertEquals("运行了 2 条命令", zh.primaryText)
            assertEquals(0, zh.failedCount)

            KettuStrings.currentLocale = "en"
            val en = buildWorkGroupSummary(steps)
            assertEquals("Ran 2 commands", en.primaryText)
            assertEquals(0, en.failedCount)
        } finally {
            KettuStrings.currentLocale = savedLocale
        }
    }

    @Test
    fun `incremental timeline grouper reuses earlier turns during streaming and matches full grouping`() {
        val grouper = IncrementalTimelineGrouper()

        val turn1 = listOf<ThreadEntry>(
            ThreadEntry.User(UserEntry(id = "u1", content = listOf(UserContent.Text("第一轮问题")))),
            ThreadEntry.Thought(ThoughtEntry(id = "th1", markdown = "思考一", durationMs = 1200.0)),
            ThreadEntry.Tool(ToolEntry(id = "t1", title = "Read", toolKind = ToolEntry.Kind.READ, status = ToolEntry.Status.COMPLETED)),
            ThreadEntry.Agent(AgentEntry(id = "a1", markdown = "第一轮回答")),
            ThreadEntry.TurnEnd(TurnEndEntry(id = "te1", stopReason = StopReason.END_TURN, durationMs = 4500.0)),
        )
        val turn2User = ThreadEntry.User(UserEntry(id = "u2", content = listOf(UserContent.Text("第二轮问题"))))
        val turn2Tool = ThreadEntry.Tool(ToolEntry(id = "t2", title = "Edit", toolKind = ToolEntry.Kind.EDIT, status = ToolEntry.Status.COMPLETED))
        val turn2ReplyChunk1 = ThreadEntry.Agent(AgentEntry(id = "a2", markdown = "第二轮", streaming = true))
        val turn2ReplyChunk2 = ThreadEntry.Agent(AgentEntry(id = "a2", markdown = "第二轮完整回答", streaming = false))
        val turn2End = ThreadEntry.TurnEnd(TurnEndEntry(id = "te2", stopReason = StopReason.END_TURN, durationMs = 3100.0))

        // 1. 首帧完整分组（两轮）
        val frame1 = turn1 + listOf(turn2User, turn2Tool, turn2ReplyChunk1)
        val res1 = grouper.group(frame1, emptyList())
        assertEquals(groupSessionTimeline(frame1, emptyList()), res1.items)
        assertEquals(listOf("u1", "u2"), res1.localOutline.map { it.entryId })
        assertEquals(listOf(0, 5), res1.localOutline.map { it.pos })
        assertEquals(frame1.size, grouper.lastRecomputedEntries)

        // 2. 流式更新第二轮末尾回复：第一轮（5 条）必须整段复用，只重算第二轮（3 条）
        val frame2 = turn1 + listOf(turn2User, turn2Tool, turn2ReplyChunk2)
        val res2 = grouper.group(frame2, emptyList())
        assertEquals(groupSessionTimeline(frame2, emptyList()), res2.items)
        assertEquals(3, grouper.lastRecomputedEntries)
        assertSame(res1.items[0], res2.items[0])
        assertSame(res1.items[1], res2.items[1])

        // 3. 同一轮追加 TurnEnd：仍只重算第二轮（4 条）
        val frame3 = frame2 + turn2End
        val res3 = grouper.group(frame3, emptyList())
        assertEquals(groupSessionTimeline(frame3, emptyList()), res3.items)
        assertEquals(4, grouper.lastRecomputedEntries)

        // 4. 追加第三轮：前两轮（9 条）全部复用，只算第三轮（2 条）
        val frame4 = frame3 + listOf(
            ThreadEntry.User(UserEntry(id = "u3", content = listOf(UserContent.Text("第三轮")))),
            ThreadEntry.Agent(AgentEntry(id = "a3", markdown = "收到", streaming = true)),
        )
        val res4 = grouper.group(frame4, emptyList())
        assertEquals(groupSessionTimeline(frame4, emptyList()), res4.items)
        assertEquals(2, grouper.lastRecomputedEntries)
        assertEquals(listOf("u1", "u2", "u3"), res4.localOutline.map { it.entryId })

        // 5. 同一列表引用再次调用直接短路
        val res4Again = grouper.group(frame4, emptyList())
        assertEquals(0, grouper.lastRecomputedEntries)
        assertSame(res4.items, res4Again.items)

        // 6. 向前加载更早一页（prepend）：安全重算全表并保持大纲下标精确
        val earlier = listOf<ThreadEntry>(
            ThreadEntry.User(UserEntry(id = "u0", content = listOf(UserContent.Text("更早")))),
            ThreadEntry.Agent(AgentEntry(id = "a0", markdown = "更早回复")),
        )
        val frame5 = earlier + frame4
        val res5 = grouper.group(frame5, emptyList())
        assertEquals(groupSessionTimeline(frame5, emptyList()), res5.items)
        assertEquals(listOf("u0", "u1", "u2", "u3"), res5.localOutline.map { it.entryId })
        assertEquals(listOf(0, 2, 7, 11), res5.localOutline.map { it.pos })
    }

    @Test
    fun `defers ChangesCard and TurnFooter while running and settles once idle`() {
        val grouper = IncrementalTimelineGrouper()
        val turn1 = listOf<ThreadEntry>(
            ThreadEntry.User(UserEntry(id = "u1", content = listOf(UserContent.Text("First")))),
            ThreadEntry.Agent(AgentEntry(id = "a1", markdown = "Done")),
            ThreadEntry.TurnEnd(TurnEndEntry(id = "te1", stopReason = StopReason.END_TURN, durationMs = 2000.0)),
        )
        val editToolSmall = ToolEntry(
            id = "t_small",
            title = "Edit",
            toolKind = ToolEntry.Kind.EDIT,
            status = ToolEntry.Status.COMPLETED,
            content = listOf(ToolContent.Diff(path = "/repo/Small.kt", oldText = "a\n", newText = "a\nb\n")),
        )
        val editToolBig = ToolEntry(
            id = "t_big",
            title = "Edit",
            toolKind = ToolEntry.Kind.EDIT,
            status = ToolEntry.Status.COMPLETED,
            content = listOf(
                ToolContent.Digest(ContentDigest(of = ContentDigest.Of.DIFF, path = "/repo/Big.kt", size = 500, added = 20, removed = 5)),
            ),
        )
        val turn2 = listOf<ThreadEntry>(
            ThreadEntry.User(UserEntry(id = "u2", content = listOf(UserContent.Text("Refactor")))),
            ThreadEntry.Tool(editToolSmall),
            ThreadEntry.Tool(editToolBig),
            ThreadEntry.Agent(AgentEntry(id = "a2", markdown = "Refactored both files.")),
            ThreadEntry.Git(GitEntry(id = "g1", event = "commit", commits = listOf(GitEntry.Commit("abc1234", "refactor: clean up")))),
            ThreadEntry.TurnEnd(TurnEndEntry(id = "te2", stopReason = StopReason.END_TURN, durationMs = 6400.0)),
        )
        val all = turn1 + turn2

        // While actively running, turn 2 closing items (ChangesCard + TurnFooter) stay deferred,
        // while completed turn 1 keeps its TurnFooter.
        val runningRes = grouper.group(all, emptyList(), lastTurnRunState = TurnRunState.RUNNING)
        val runningFooters = runningRes.items.filterIsInstance<SessionTimelineItem.TurnFooter>()
        assertEquals(listOf("te1"), runningFooters.map { it.id })
        assertTrue(runningRes.items.none { it is SessionTimelineItem.Changes })

        // Once the turn transitions to IDLE, only turn 2 recomputes; ChangesCard ranks Big.kt before Small.kt
        // and lands immediately before the trailing Git row.
        val settledRes = grouper.group(all, emptyList(), lastTurnRunState = TurnRunState.IDLE)
        assertEquals(turn2.size, grouper.lastRecomputedEntries)
        val settledFooters = settledRes.items.filterIsInstance<SessionTimelineItem.TurnFooter>()
        assertEquals(listOf("te1", "te2"), settledFooters.map { it.id })

        val changes = settledRes.items.filterIsInstance<SessionTimelineItem.Changes>()
        assertEquals(1, changes.size)
        assertEquals(listOf("/repo/Big.kt", "/repo/Small.kt"), changes.first().files.map { it.path })
        assertEquals(20, changes.first().files[0].added)
        assertEquals(5, changes.first().files[0].removed)
        assertEquals(listOf("t_big"), changes.first().files[0].digestedToolIds)

        val changesIdx = settledRes.items.indexOfFirst { it is SessionTimelineItem.Changes }
        val gitIdx = settledRes.items.indexOfFirst { (it as? SessionTimelineItem.Entry)?.entry?.id == "g1" }
        assertTrue(changesIdx in 0 until gitIdx, "ChangesCard must appear before trailing Git event")
    }
}
