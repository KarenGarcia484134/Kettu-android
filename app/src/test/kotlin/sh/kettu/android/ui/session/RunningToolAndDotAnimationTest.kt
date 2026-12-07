package sh.kettu.android.ui.session

import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.common.DOT_ANIMATION_FPS
import sh.kettu.android.ui.common.DOT_FRAME_INTERVAL_MS
import sh.kettu.android.ui.common.quantizedCyclePhase
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.model.Patch
import sh.kettu.kit.model.SessionSnapshot
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.ThreadState
import sh.kettu.kit.model.ToolContent

/**
 * 验证点阵动画 30 fps 相位量化与运行中长工具调用折叠摘要的纯逻辑：
 * 1. `quantizedCyclePhase` 按 33 ms 步进锁定 30 fps；
 * 2. `stripToolMarkdownFence` 与 `extractToolOutputTailPreview` 剥离围栏反引号并提取最新 1–2 行非空尾行；
 * 3. `formatExpandedToolOutput` 剥离围栏并保留最新尾窗；
 * 4. `IncrementalTimelineGrouper` 在连续 `entry.appendOutput` 刷新时不重算前序轮次。
 */
class RunningToolAndDotAnimationTest {

    @Test
    fun `点阵动画时钟严格锁定 30 fps 且同一帧窗内相位保持稳定`() {
        assertEquals(30, DOT_ANIMATION_FPS)
        assertEquals(33L, DOT_FRAME_INTERVAL_MS)

        // 同一 33 ms 帧窗（0..32 ms）量化为相同相位 0f
        assertEquals(0f, quantizedCyclePhase(0L, periodMs = 1100L))
        assertEquals(0f, quantizedCyclePhase(16L, periodMs = 1100L))
        assertEquals(0f, quantizedCyclePhase(32L, periodMs = 1100L))

        // 进入下一 33 ms 帧窗（33..65 ms）步进一次，且 33 与 65 相位一致
        val frame1 = quantizedCyclePhase(33L, periodMs = 1100L)
        val frame1Late = quantizedCyclePhase(65L, periodMs = 1100L)
        assertTrue(frame1 > 0f)
        assertEquals(frame1, frame1Late)

        // 完整周期后回绕至 [0f, range)
        val wrapped = quantizedCyclePhase(1100L + 33L, periodMs = 1100L, range = 3f)
        assertTrue(wrapped in 0f..3f)
    }

    @Test
    fun `运行中工具输出尾行预览剥离围栏反引号并提取最新两行非空输出`() {
        val fenced = ToolContent.Markdown(
            markdown = "````\nline 1\n```\n\nBuilding :kettu-kit:compileKotlin\n   \n> Task :app:compileDebugKotlin UP-TO-DATE\n\n````",
            trailingNewline = true,
        )
        val preview = extractToolOutputTailPreview(listOf(fenced), maxLines = 2)
        assertEquals(
            listOf(
                "Building :kettu-kit:compileKotlin",
                "> Task :app:compileDebugKotlin UP-TO-DATE",
            ),
            preview,
        )

        // 带语言标签的围栏同样剥离
        val bashFenced = ToolContent.Markdown(markdown = "```bash\nfirst\nsecond\nthird\n```")
        assertEquals("first\nsecond\nthird", stripToolMarkdownFence(bashFenced.markdown))
        assertEquals(listOf("second", "third"), extractToolOutputTailPreview(listOf(bashFenced), maxLines = 2))

        // 仅空白或纯围栏行时返回空列表
        val emptyFenced = ToolContent.Markdown(markdown = "```\n   \n\n```")
        assertTrue(extractToolOutputTailPreview(listOf(emptyFenced)).isEmpty())
    }

    @Test
    fun `展开态输出格式化剥离围栏并在超长时保留最新尾窗与实时耗时格式化准确`() {
        val longBody = "A".repeat(200) + "\nTAIL_LINE"
        val formatted = formatExpandedToolOutput("```\n$longBody\n```", maxChars = 20)
        assertTrue(formatted.startsWith("…\n"))
        assertTrue(formatted.endsWith("TAIL_LINE"))

        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "en"
            assertEquals("0s", formatLiveElapsedDuration(400L))
            assertEquals("12s", formatLiveElapsedDuration(12_800L))
            assertEquals("1m 5s", formatLiveElapsedDuration(65_000L))

            KettuStrings.currentLocale = "zh-CN"
            assertEquals("0 秒", formatLiveElapsedDuration(400L))
            assertEquals("12 秒", formatLiveElapsedDuration(12_800L))
            assertEquals("1 分 5 秒", formatLiveElapsedDuration(65_000L))
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun `连续 entry_appendOutput 流式追加仅触发尾部轮次增量分组，不重算前序已完成轮次`() {
        val sessionJson = KettuJson.parseToJsonElement(
            """
            {
              "id": "s-inc",
              "agentId": "claude-code",
              "projectPath": "/work/app",
              "status": "running",
              "config": [],
              "commands": [],
              "createdAt": 1000,
              "updatedAt": 1000,
              "origin": "user",
              "queue": [],
              "queuePaused": false
            }
            """.trimIndent(),
        ).jsonObject
        val state = ThreadState.fromSnapshot(
            SessionSnapshot(
                session = sessionJson,
                entries = listOf(
                    KettuJson.parseToJsonElement("""{ "id": "u1", "kind": "user", "content": [{ "type": "text", "text": "第一轮" }] }""").jsonObject,
                    KettuJson.parseToJsonElement("""{ "id": "a1", "kind": "agent", "markdown": "完成", "streaming": false }""").jsonObject,
                    KettuJson.parseToJsonElement("""{ "id": "u2", "kind": "user", "content": [{ "type": "text", "text": "跑编译" }] }""").jsonObject,
                    KettuJson.parseToJsonElement("""{ "id": "t2", "kind": "tool", "title": "Gradle build", "toolKind": "execute", "status": "in_progress", "content": [] }""").jsonObject,
                ),
                seq = 1,
            ),
        )
        val grouper = IncrementalTimelineGrouper()
        val first = grouper.group(state.entries, emptyList())
        assertEquals(4, grouper.lastRecomputedEntries)

        // 追加流式工具输出后：仅重算第二轮（2 条），第一轮条目直接按引用复用
        state.applyPatch(Patch.EntryAppendOutput("t2", "compiling module A\n"))
        val second = grouper.group(state.entries, emptyList())
        assertEquals(2, grouper.lastRecomputedEntries)
        assertSame(first.items[0], second.items[0])
        assertSame(first.items[1], second.items[1])

        val toolGroup = second.items.last() as SessionTimelineItem.WorkGroup
        val updatedTool = (toolGroup.steps.single() as ThreadEntry.Tool).entry
        assertEquals(listOf("compiling module A"), extractToolOutputTailPreview(updatedTool.content))
    }
}
