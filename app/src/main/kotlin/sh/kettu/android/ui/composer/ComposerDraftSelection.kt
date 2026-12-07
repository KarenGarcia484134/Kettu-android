package sh.kettu.android.ui.composer

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * 程序化改写草稿后用于更新输入框的 [TextFieldValue] 协调结果。
 *
 * @property value 本帧应交给 [androidx.compose.foundation.text.BasicTextField] 的编辑状态。
 * @property shouldCommit 是否需要在组合提交阶段将该值回写到本地 `textFieldValue` 状态。
 */
internal data class ComposerDraftSyncResult(
    val value: TextFieldValue,
    val shouldCommit: Boolean,
)

/**
 * 构造程序化改写草稿后的编辑状态：清空 IME 拼写区间（composing）并将光标折叠到新文本末尾。
 */
internal fun programmaticDraftValue(text: String): TextFieldValue =
    TextFieldValue(
        text = text,
        selection = TextRange(text.length),
        composition = null,
    )

/**
 * 构造点选斜杠命令 / Skill 候选后的完整补全文本（包含前导 `/` 与尾随空格）。
 */
internal fun slashCommandDraftText(commandName: String): String =
    "/${commandName.removePrefix("/")} "

/**
 * 在当前草稿末尾追加文件 `@` 引用文本（必要时自动补前导空格，且始终带尾随空格）。
 */
internal fun appendFileMentionDraftText(currentDraft: String, path: String): String {
    val suffix = if (currentDraft.isBlank() || currentDraft.endsWith(" ") || currentDraft.endsWith("\n")) {
        "@$path "
    } else {
        " @$path "
    }
    return currentDraft + suffix
}

/**
 * 将草稿末尾的 `@query` 替换为完整提及文本；若未命中尾部 `@` 则直接追加。
 */
internal fun replaceTrailingAtQuery(draft: String, replacement: String): String {
    val idx = draft.lastIndexOf('@')
    if (idx < 0) return draft + replacement
    return draft.substring(0, idx) + replacement
}

/**
 * 协调本地 [TextFieldValue]（含选区与 IME composing）与 [sh.kettu.android.app.SessionModel] 草稿的同步：
 * - 正常用户输入、光标移动、IME 拼写与程序化点选都会同步更新本地 [current] 与模型草稿 [latestModelDraft]；
 * - 只有当 [composedDraft] 已追平最新的 [latestModelDraft] 且文本不同于 [current] 时（例如发送后清空、
 *   编辑排队/离线消息、回退草稿或外部分享追加），才将编辑框重置为光标位于末尾的新 [TextFieldValue]；
 * - 当 [composedDraft] 仍是尚未追平 [latestModelDraft] 的旧帧时，保持 [current] 不动，防止回退或光标跳动。
 */
internal fun reconcileComposerDraft(
    current: TextFieldValue,
    composedDraft: String,
    latestModelDraft: String,
): ComposerDraftSyncResult {
    if (composedDraft == current.text) {
        return ComposerDraftSyncResult(value = current, shouldCommit = false)
    }
    if (composedDraft != latestModelDraft) {
        return ComposerDraftSyncResult(value = current, shouldCommit = false)
    }
    return ComposerDraftSyncResult(
        value = programmaticDraftValue(composedDraft),
        shouldCommit = true,
    )
}
