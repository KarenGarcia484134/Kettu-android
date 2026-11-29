package sh.kettu.kit.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.str
import sh.kettu.kit.remote.ClientInfo
import sh.kettu.kit.remote.TOOL_OUTPUT_APPEND_FEATURE
import sh.kettu.kit.remote.helloMessage

/**
 * 验证 `tool-output-append` 增量工具输出补丁协议：
 * - 围栏包裹/还原与嵌套反引号升级；
 * - 多段流式追加的换行保留（trailingNewline）；
 * - 超过 64 KiB 的尾窗滑窗截断；
 * - `coalesce` 合并与裁剪；
 * - 未知 entryId 与非工具条目的降级/异常回滚。
 */
class ToolOutputAppendTest {

    private fun obj(raw: String): JsonObject = KettuJson.parseToJsonElement(raw).jsonObject

    private fun sampleSessionJson(): JsonObject = obj(
        """
        {
          "id": "s-tool",
          "agentId": "claude-code",
          "projectPath": "/workspace/app",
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
    )

    private fun toolEntryJson(id: String = "t:1", content: String = "[]"): JsonObject = obj(
        """
        {
          "id": "$id",
          "kind": "tool",
          "title": "Run shell",
          "toolKind": "execute",
          "status": "in_progress",
          "content": $content
        }
        """.trimIndent(),
    )

    @Test
    fun `helloMessage 在声明 toolOutputAppend 时包含 tool-output-append 特性`() {
        val client = ClientInfo(kind = "android", version = "0.0.11", platform = "android")
        val legacyFeatures = helloMessage(client)["features"]!!.jsonArray.map { it.toString().trim('"') }
        assertFalse(TOOL_OUTPUT_APPEND_FEATURE in legacyFeatures)

        val modernFeatures = helloMessage(client, toolOutputAppend = true)["features"]!!
            .jsonArray.map { it.toString().trim('"') }
        assertTrue(TOOL_OUTPUT_APPEND_FEATURE in modernFeatures)
    }

    @Test
    fun `ToolContent Markdown 兼容 trailingNewline 可选字段序列化与旧数据反序列化`() {
        // 旧主机不带 trailingNewline 字段
        val legacy = KettuJson.decodeFromString<ToolContent>("""{ "type": "markdown", "markdown": "```\nhi\n```" }""")
        assertEquals(ToolContent.Markdown(markdown = "```\nhi\n```", trailingNewline = null), legacy)
        val encodedLegacy = KettuJson.parseToJsonElement(KettuJson.encodeToString(legacy)).jsonObject
        assertFalse("trailingNewline" in encodedLegacy)

        // 新数据带 trailingNewline: true
        val modern = KettuJson.decodeFromString<ToolContent>(
            """{ "type": "markdown", "markdown": "```\nhi\n```", "trailingNewline": true }""",
        )
        assertEquals(ToolContent.Markdown(markdown = "```\nhi\n```", trailingNewline = true), modern)
        val encodedModern = KettuJson.parseToJsonElement(KettuJson.encodeToString(modern)).jsonObject
        assertEquals("true", encodedModern["trailingNewline"].toString())
    }

    @Test
    fun `多段追加保留换行与嵌套反引号并正确还原围栏`() {
        val state = ThreadState.fromSnapshot(
            SessionSnapshot(
                session = sampleSessionJson(),
                entries = listOf(toolEntryJson("t:1")),
                seq = 1,
            ),
        )

        state.apply(
            listOf(
                Patch.EntryAppendOutput("t:1", "line1\n"),
                Patch.EntryAppendOutput("t:1", "```\nline2\n"),
                Patch.EntryAppendOutput("t:1", "line3"),
            ),
        )

        val tool = (state.entries.single() as ThreadEntry.Tool).entry
        assertEquals(1, tool.content.size)
        val md = tool.content.single() as ToolContent.Markdown
        // 正文包含行首三个反引号，外层围栏应升级为 4 个反引号
        assertEquals("````\nline1\n```\nline2\nline3\n````", md.markdown)
        assertNull(md.trailingNewline)
        assertEquals("line1\n```\nline2\nline3", unwrapFencedOutput(md.markdown))

        // 验证末尾带换行的分段追加不丢换行（a\n + b\n -> a\nb\n）
        val newlineState = ThreadState.fromSnapshot(
            SessionSnapshot(session = sampleSessionJson(), entries = listOf(toolEntryJson("t:2")), seq = 1),
        )
        newlineState.applyPatch(Patch.EntryAppendOutput("t:2", "a\n"))
        val afterA = ((newlineState.entries.single() as ThreadEntry.Tool).entry.content.single() as ToolContent.Markdown)
        assertEquals("```\na\n```", afterA.markdown)
        assertEquals(true, afterA.trailingNewline)

        newlineState.applyPatch(Patch.EntryAppendOutput("t:2", "b\n"))
        val afterB = ((newlineState.entries.single() as ThreadEntry.Tool).entry.content.single() as ToolContent.Markdown)
        assertEquals("```\na\nb\n```", afterB.markdown)
        assertEquals(true, afterB.trailingNewline)

        // 带缩进的四反引号同样需要升级为五反引号围栏
        val indentedFence = fenceToolOutput("  ````\ncode\n  ````\n")
        assertTrue(indentedFence.startsWith("`````\n"))
        assertTrue(indentedFence.endsWith("\n`````"))
        assertEquals("  ````\ncode\n  ````", unwrapFencedOutput(indentedFence))
    }

    @Test
    fun `超过 64 KiB 尾窗截断与整段一次追加结果逐字符一致`() {
        val chunkA = "a".repeat(30_000) + "\n"
        val chunkB = "b".repeat(30_000) + "\n"
        val chunkC = "c".repeat(12_000) + "\n"

        val multi = ThreadState.fromSnapshot(
            SessionSnapshot(session = sampleSessionJson(), entries = listOf(toolEntryJson("t:1")), seq = 1),
        )
        multi.applyPatch(Patch.EntryAppendOutput("t:1", chunkA))
        multi.applyPatch(Patch.EntryAppendOutput("t:1", chunkB))
        multi.applyPatch(Patch.EntryAppendOutput("t:1", chunkC))

        val single = ThreadState.fromSnapshot(
            SessionSnapshot(session = sampleSessionJson(), entries = listOf(toolEntryJson("t:1")), seq = 1),
        )
        single.applyPatch(Patch.EntryAppendOutput("t:1", chunkA + chunkB + chunkC))

        val multiMd = ((multi.entries.single() as ThreadEntry.Tool).entry.content.single() as ToolContent.Markdown)
        val singleMd = ((single.entries.single() as ThreadEntry.Tool).entry.content.single() as ToolContent.Markdown)

        assertEquals(singleMd, multiMd)
        val rawBody = unwrapFencedOutput(multiMd.markdown) + if (multiMd.trailingNewline == true) "\n" else ""
        assertTrue(rawBody.startsWith("…\n"))
        assertEquals(TOOL_OUTPUT_LIMIT + 2, rawBody.length)
        assertEquals(cutToolOutput(chunkA + chunkB + chunkC), rawBody)
    }

    @Test
    fun `Patch 序列化反序列化与 coalesce 相邻合并及超长裁剪正确`() {
        val raw = """{ "op": "entry.appendOutput", "id": "t:1", "text": "hello\n" }"""
        val decoded = KettuJson.decodeFromString<Patch>(raw)
        assertEquals(Patch.EntryAppendOutput("t:1", "hello\n"), decoded)
        assertEquals("entry.appendOutput", decoded.toJson().str("op"))

        val merged = coalesce(
            listOf(
                Patch.EntryAppendOutput("t:1", "a\n"),
                Patch.EntryAppendOutput("t:1", "b\n"),
                Patch.EntryAppendOutput("t:2", "c"),
            ),
        )
        assertEquals(
            listOf(
                Patch.EntryAppendOutput("t:1", "a\nb\n"),
                Patch.EntryAppendOutput("t:2", "c"),
            ),
            merged,
        )

        val capped = coalesce(
            listOf(
                Patch.EntryAppendOutput("t:1", "x".repeat(TOOL_OUTPUT_LIMIT)),
                Patch.EntryAppendOutput("t:1", "y".repeat(TOOL_OUTPUT_LIMIT)),
                Patch.EntryAppendOutput("t:1", "z".repeat(100)),
            ),
        )
        val singleCapped = capped.single() as Patch.EntryAppendOutput
        assertEquals(TOOL_OUTPUT_LIMIT + 1, singleCapped.text.length)
        assertTrue(singleCapped.text.endsWith("z".repeat(100)))
    }

    @Test
    fun `非 markdown 尾部内容新建块、空增量无副作用、未知 entryId 降级与非 tool 报错回滚`() {
        val diffTool = toolEntryJson(
            id = "t:1",
            content = """[{ "type": "diff", "path": "App.kt", "oldText": "a", "newText": "b" }]""",
        )
        val agent = obj("""{ "id": "m:1", "kind": "agent", "markdown": "hi", "streaming": false }""")
        val state = ThreadState.fromSnapshot(
            SessionSnapshot(session = sampleSessionJson(), entries = listOf(agent, diffTool), seq = 1),
        )
        val agentBefore = state.entries[0]

        // 空文本增量不触发修订号增长
        val revBeforeEmpty = state.revision
        state.applyPatch(Patch.EntryAppendOutput("t:1", ""))
        assertEquals(revBeforeEmpty, state.revision)

        // 末尾是 Diff 块时追加新 Markdown 块，且不改变前面 agent 条目的对象引用
        state.applyPatch(Patch.EntryAppendOutput("t:1", "ok\n"))
        assertSame(agentBefore, state.entries[0])
        val updatedTool = (state.entries[1] as ThreadEntry.Tool).entry
        assertEquals(2, updatedTool.content.size)
        assertTrue(updatedTool.content[0] is ToolContent.Diff)
        assertEquals("```\nok\n```", (updatedTool.content[1] as ToolContent.Markdown).markdown)

        // partial = true 时未知 entryId 静默跳过
        val revBeforePartial = state.revision
        state.apply(listOf(Patch.EntryAppendOutput("t:missing", "ignored")), partial = true)
        assertEquals(revBeforePartial, state.revision)

        // partial = false 时未知 entryId 抛 UnknownEntryException 并完整回滚同批次前序改动
        assertThrows(UnknownEntryException::class.java) {
            state.apply(
                listOf(
                    Patch.EntryAppendOutput("t:1", "should-rollback\n"),
                    Patch.EntryAppendOutput("t:missing", "boom"),
                ),
                partial = false,
            )
        }
        assertEquals("```\nok\n```", ((state.entries[1] as ThreadEntry.Tool).entry.content[1] as ToolContent.Markdown).markdown)

        // 对非 tool 条目应用 entry.appendOutput 抛出 PatchException
        assertThrows(PatchException::class.java) {
            state.apply(listOf(Patch.EntryAppendOutput("m:1", "nope")), partial = false)
        }
    }
}
