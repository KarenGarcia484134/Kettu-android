package sh.kettu.android.ui.composer

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 覆盖已有会话输入框程序化补全（Skill / slash 命令 / `@` 提及 / 历史回填）与外部草稿同步的选区行为：
 * - 点选长于当前前缀的 Skill 候选后，光标应折叠到补全文本（含尾随空格）末尾并清除 IME composing；
 * - 正常输入、光标位于正文中间、退格与 IME composing 期间的草稿回显不应破坏选区或打断拼写；
 * - 外部草稿更新（发送清空、编辑排队/离线消息、回退恢复）与快速连续输入的中间帧竞态均能正确处理。
 */
class ComposerDraftSelectionTest {

    @Test
    fun `点选比旧前缀更长的 Skill 候选后光标折叠到尾随空格末尾并清除 IME composing`() {
        val before = TextFieldValue(
            text = "/sk",
            selection = TextRange(3),
            composition = TextRange(1, 3),
        )
        val completedText = slashCommandDraftText("skill-code-review")
        assertEquals("/skill-code-review ", completedText)

        val after = programmaticDraftValue(completedText)
        assertEquals("/skill-code-review ", after.text)
        assertEquals(TextRange(completedText.length), after.selection)
        assertTrue(after.selection.collapsed)
        assertNull(after.composition)

        // 模拟随后在光标处直接续写中文或英文正文，应追加在尾随空格之后而非插入技能名称中间
        val inserted = after.text.substring(0, after.selection.start) + "请检查本次变更"
        assertEquals("/skill-code-review 请检查本次变更", inserted)
        assertTrue(after.selection.start > before.selection.start)
    }

    @Test
    fun `命令名自带前导斜杠时不会拼接出双斜杠`() {
        assertEquals("/compact ", slashCommandDraftText("/compact"))
        assertEquals("/plan ", slashCommandDraftText("plan"))
    }

    @Test
    fun `点选文件或内联提及补全时准确替换尾部查询并推进光标到尾随空格后`() {
        val inlineReplaced = replaceTrailingAtQuery("请查看 @Comp", "@app/ComposerTray.kt ")
        assertEquals("请查看 @app/ComposerTray.kt ", inlineReplaced)
        val inlineValue = programmaticDraftValue(inlineReplaced)
        assertEquals(TextRange(inlineReplaced.length), inlineValue.selection)
        assertNull(inlineValue.composition)

        val appendedBlank = appendFileMentionDraftText("", "README.md")
        assertEquals("@README.md ", appendedBlank)
        assertEquals(TextRange(appendedBlank.length), programmaticDraftValue(appendedBlank).selection)

        val appendedWithBody = appendFileMentionDraftText("分析这个文件", "src/Main.kt")
        assertEquals("分析这个文件 @src/Main.kt ", appendedWithBody)
        assertEquals(TextRange(appendedWithBody.length), programmaticDraftValue(appendedWithBody).selection)

        val appendedAfterSpace = appendFileMentionDraftText("分析 ", "src/Main.kt")
        assertEquals("分析 @src/Main.kt ", appendedAfterSpace)
    }

    @Test
    fun `正常输入、中间编辑、退格与 IME composing 时不覆写当前选区与拼写区间`() {
        val midEdit = TextFieldValue(
            text = "/skill-review 你好世界",
            selection = TextRange(16),
            composition = TextRange(14, 16),
        )

        // 当 composedDraft 追平本地输入后的文本时，应保留原始 TextFieldValue（含选区与 composing）
        val synced = reconcileComposerDraft(
            current = midEdit,
            composedDraft = "/skill-review 你好世界",
            latestModelDraft = "/skill-review 你好世界",
        )
        assertEquals(midEdit, synced.value)
        assertFalse(synced.shouldCommit)
    }

    @Test
    fun `快速连续输入时尚未追平最新模型草稿的旧帧不会回退本地输入与光标`() {
        val current = TextFieldValue(
            text = "/skill-review ab",
            selection = TextRange(16),
            composition = TextRange(14, 16),
        )

        // 模拟重组先收到前一个字符的旧 composedDraft，但 SessionModel 最新值已是当前文本
        val staleFrame = reconcileComposerDraft(
            current = current,
            composedDraft = "/skill-review a",
            latestModelDraft = "/skill-review ab",
        )
        assertEquals(current, staleFrame.value)
        assertFalse(staleFrame.shouldCommit)
    }

    @Test
    fun `外部模型草稿变更如发送清空或编辑排队消息时同步推进光标到末尾`() {
        val beforeSend = TextFieldValue(
            text = "/skill-review 检查日志",
            selection = TextRange(10),
            composition = TextRange(14, 18),
        )

        // 1. 发送成功后模型草稿清空
        val cleared = reconcileComposerDraft(
            current = beforeSend,
            composedDraft = "",
            latestModelDraft = "",
        )
        assertTrue(cleared.shouldCommit)
        assertEquals("", cleared.value.text)
        assertEquals(TextRange(0), cleared.value.selection)
        assertNull(cleared.value.composition)

        // 2. 点击编辑排队消息或离线消息，外部回填长草稿
        val restoredText = "之前排队的完整说明文本"
        val restored = reconcileComposerDraft(
            current = cleared.value,
            composedDraft = restoredText,
            latestModelDraft = restoredText,
        )
        assertTrue(restored.shouldCommit)
        assertEquals(restoredText, restored.value.text)
        assertEquals(TextRange(restoredText.length), restored.value.selection)
        assertNull(restored.value.composition)
    }
}
