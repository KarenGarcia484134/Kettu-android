package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

/**
 * 验证预热会话（PreparedInfo）携带斜杠命令与 Skill 列表的编解码、向后兼容及合并去重行为。
 */
class PreparedSlashCommandTest {

    @Test
    fun `PreparedInfo 正确反序列化预热会话的 commands 与 kind 字段并兼容旧宿主省略字段`() {
        val modernJson = """
            {
              "config": [],
              "openedAt": 1733550000000,
              "commands": [
                {
                  "name": "code-review",
                  "description": "Review local changes",
                  "kind": "skill"
                },
                {
                  "name": "compact",
                  "description": "Compact conversation context",
                  "inputHint": "<focus>",
                  "kind": "command"
                },
                {
                  "name": "plan",
                  "description": "Legacy command without kind"
                }
              ]
            }
        """.trimIndent()

        val modern = KettuJson.decodeFromString<PreparedInfo>(modernJson)
        assertEquals(3, modern.commands.size)
        assertEquals("code-review", modern.commands[0].name)
        assertTrue(modern.commands[0].isSkill)
        assertEquals("compact", modern.commands[1].name)
        assertEquals("<focus>", modern.commands[1].inputHint)
        assertFalse(modern.commands[1].isSkill)
        assertEquals("plan", modern.commands[2].name)
        assertFalse(modern.commands[2].isSkill)

        // 旧宿主响应不含 commands 字段时应平稳回退为空列表
        val legacyJson = """{"config":[],"openedAt":1733550000000}"""
        val legacy = KettuJson.decodeFromString<PreparedInfo>(legacyJson)
        assertTrue(legacy.commands.isEmpty())
    }

    @Test
    fun `mergedWithKettu 合并主机 Kettu 命令、处理重名限定前缀并对 Agent 重复项稳定去重`() {
        val agentCommands = listOf(
            SlashCommand(name = "code-review", description = "Agent review", kind = "skill"),
            SlashCommand(name = "code-review", description = "Duplicate from older host", kind = "skill"),
            SlashCommand(name = "compact", description = "Compact context", kind = "command"),
        )
        val kettuCommands = listOf(
            KettuCommand(
                name = "compact",
                description = "User compact",
                origin = CommandOrigin.User,
            ),
            KettuCommand(
                name = "deploy",
                description = "Plugin A deploy",
                origin = CommandOrigin.Plugin(id = "p-a", name = "ops", title = "Ops"),
            ),
            KettuCommand(
                name = "deploy",
                description = "User deploy",
                origin = CommandOrigin.User,
            ),
            KettuCommand(
                name = "release-notes",
                description = "Generate release notes",
                origin = CommandOrigin.User,
            ),
        )

        val merged = agentCommands.mergedWithKettu(kettuCommands)

        assertEquals(
            listOf("user:compact", "ops:deploy", "user:deploy", "release-notes", "code-review", "compact"),
            merged.map { it.name },
        )
        assertEquals("Agent review", merged.first { it.name == "code-review" }.description)
        assertTrue(merged.first { it.name == "code-review" }.isSkill)
    }

    @Test
    fun `HostCache 在预热会话后续推送 commands 更新时实时刷新缓存的 prepared 命令列表`() {
        val cache = HostCache()
        val initial = SessionSummary(
            id = "prep-1",
            agentId = "claude-code",
            projectPath = "/work/app",
            status = SessionStatus.READY,
            prepared = PreparedInfo(config = emptyList(), openedAt = 1000.0, commands = emptyList()),
        )
        cache.apply(HostEventMessage.SessionSummaryUpdated(initial))
        assertNotNull(cache.prepared)
        assertTrue(cache.prepared!!.prepared!!.commands.isEmpty())

        val updated = initial.copy(
            prepared = PreparedInfo(
                config = emptyList(),
                openedAt = 1000.0,
                commands = listOf(
                    SlashCommand(name = "frontend-design", description = "UI polish", kind = "skill"),
                ),
            ),
        )
        cache.apply(HostEventMessage.SessionSummaryUpdated(updated))
        assertEquals(listOf("frontend-design"), cache.prepared!!.prepared!!.commands.map { it.name })
    }
}
