package sh.kettu.android.ui.newsession

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostModel
import sh.kettu.android.ui.composer.applySlashCommandSelection
import sh.kettu.android.ui.composer.filterSlashCommands
import sh.kettu.android.ui.composer.findActiveSlashTrigger
import sh.kettu.android.ui.composer.reconcileComposerDraft
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.model.CommandOrigin
import sh.kettu.kit.model.KettuCommand
import sh.kettu.kit.model.PreparedInfo
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.SlashCommand
import sh.kettu.kit.remote.KnownHost

/**
 * 覆盖 KettuAI/android#115 新建会话与已有会话的 `/` 斜杠命令候选解析、过滤、
 * 以及带正文草稿插入 Skill / 替换 `/prefix` 触发段时的草稿保留与光标行为。
 */
class NewSessionSlashSkillFlowTest {

    private val skillReview = SlashCommand(
        name = "code-review",
        description = "Review local code changes",
        kind = "skill",
    )
    private val skillAudit = SlashCommand(
        name = "security-audit",
        description = "Audit repository security",
        kind = "skill",
    )
    private val skillDesign = SlashCommand(
        name = "frontend-design",
        description = "Create polished visual review",
        kind = "skill",
    )
    private val cmdCompact = SlashCommand(
        name = "compact",
        description = "Compact conversation history",
        kind = "command",
    )
    private val cmdPlan = SlashCommand(
        name = "plan",
        description = "Enter planning mode",
        kind = "command",
    )
    private val cmdLegacyNoKind = SlashCommand(
        name = "legacy-review",
        description = "Command reported without kind by older host",
    )

    private val sampleCommands = listOf(
        skillReview,
        skillAudit,
        skillDesign,
        cmdCompact,
        cmdPlan,
        cmdLegacyNoKind,
    )

    private class FakeHostChannel(
        private val handler: suspend (method: String, params: JsonObject, emit: suspend (HostEvent) -> Unit) -> JsonElement?,
    ) : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = _events

        suspend fun emit(name: String, payload: JsonElement) {
            _events.emit(HostEvent(name = name, payload = payload))
        }

        override suspend fun request(method: String, params: JsonObject): JsonElement? =
            handler(method, params) { event -> _events.emit(event) }

        override suspend fun request(
            method: String,
            params: JsonObject,
            binaryUploads: Map<String, ByteArray>,
        ): JsonElement? = request(method, params)
    }

    private fun knownHost() = KnownHost(
        name = "Studio Mac",
        publicKey = ByteArray(32) { (it + 19).toByte() },
        platform = "darwin",
        version = "0.1.55",
    )

    @Test
    fun `新建会话按电脑项目与智能体解析可用斜杠命令与 Skill，过滤 btw 并在 Workflow 模式关闭`() {
        val expectedKey = newSessionStartKey("host-1", "claude-code", "/work/app")
        val prepared = SessionSummary(
            id = "prep-1",
            agentId = "claude-code",
            projectPath = "/work/app",
            status = SessionStatus.READY,
            prepared = PreparedInfo(
                openedAt = 1000.0,
                commands = listOf(
                    SlashCommand(name = "btw", description = "Side question", kind = "command"),
                    skillReview,
                    cmdCompact,
                ),
            ),
        )
        val kettu = listOf(
            KettuCommand(name = "btw", description = "Duplicate btw", origin = CommandOrigin.User),
            KettuCommand(name = "ship", description = "Ship changes", origin = CommandOrigin.User),
        )

        val resolved = resolveNewSessionSlashCommands(
            prepared = prepared,
            preparedForKey = expectedKey,
            expectedKey = expectedKey,
            agentId = "claude-code",
            kettuCommands = kettu,
            isWorkflowMode = false,
        )
        assertEquals(listOf("ship", "code-review", "compact"), resolved.map { it.name })

        // 切换项目后在旧 prepared 未匹配新 key 时，不应串用旧项目的 Agent 命令
        val otherProjectKey = newSessionStartKey("host-1", "claude-code", "/work/other")
        val afterProjectSwitch = resolveNewSessionSlashCommands(
            prepared = prepared,
            preparedForKey = expectedKey,
            expectedKey = otherProjectKey,
            agentId = "claude-code",
            kettuCommands = kettu,
            isWorkflowMode = false,
        )
        assertEquals(listOf("ship"), afterProjectSwitch.map { it.name })

        // Workflow 模式不展示任何斜杠命令
        val inWorkflow = resolveNewSessionSlashCommands(
            prepared = prepared,
            preparedForKey = expectedKey,
            expectedKey = expectedKey,
            agentId = "claude-code",
            kettuCommands = kettu,
            isWorkflowMode = true,
        )
        assertTrue(inWorkflow.isEmpty())
    }

    @Test
    fun `预热会话异步上报 commands 与主机 kettuCommands 后新建会话立即拿到完整候选列表`() = runBlocking {
        val initialPrepared = SessionSummary(
            id = "prep-live-1",
            agentId = "claude-code",
            projectPath = "/work/app",
            status = SessionStatus.READY,
            prepared = PreparedInfo(openedAt = 2000.0, commands = emptyList()),
        )
        val updatedPrepared = initialPrepared.copy(
            prepared = PreparedInfo(
                openedAt = 2000.0,
                commands = listOf(skillReview, cmdCompact),
            ),
        )
        val kettuCommands = listOf(
            KettuCommand(
                name = "release",
                description = "Publish release",
                origin = CommandOrigin.Plugin(id = "plg-1", name = "dev", title = "Dev"),
            ),
        )

        val channel = FakeHostChannel { method, _, _ ->
            when (method) {
                "sessions.prepare" -> KettuJson.encodeToJsonElement(initialPrepared)
                "commands.list" -> buildJsonObject {
                    put("commands", buildJsonArray {
                        kettuCommands.forEach { add(KettuJson.encodeToJsonElement(it)) }
                    })
                }
                else -> JsonObject(emptyMap())
            }
        }
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = NewSessionPreparedSessionController(uiScope)
        try {
            val key = newSessionStartKey(host.id, "claude-code", "/work/app")
            controller.syncTarget(
                host = host,
                agentId = "claude-code",
                projectPath = "/work/app",
                isOnline = true,
                connectionEpoch = 1L,
            )
            host.refreshKettuCommands()

            // 初始 prepare 返回空 Agent 命令，先可见主机 Kettu 命令
            val beforePush = resolveNewSessionSlashCommands(
                prepared = host.state.value.prepared,
                preparedForKey = controller.state.value.preparedForKey,
                expectedKey = key,
                agentId = "claude-code",
                kettuCommands = host.state.value.kettuCommands,
                isWorkflowMode = false,
            )
            assertEquals(listOf("release"), beforePush.map { it.name })

            // 模拟 Agent 启动完成后推送 session.summary 更新 prepared.commands
            channel.emit(
                name = "session.summary",
                payload = buildJsonObject {
                    put("type", "session.summary")
                    put("summary", KettuJson.encodeToJsonElement(updatedPrepared))
                },
            )
            val afterPush = resolveNewSessionSlashCommands(
                prepared = host.state.value.prepared,
                preparedForKey = controller.state.value.preparedForKey,
                expectedKey = key,
                agentId = "claude-code",
                kettuCommands = host.state.value.kettuCommands,
                isWorkflowMode = false,
            )
            assertEquals(listOf("release", "code-review", "compact"), afterPush.map { it.name })
        } finally {
            controller.dispose()
            uiScope.cancel()
            host.stop()
        }
    }

    @Test
    fun `斜杠触发解析支持开头、空白后、换行后与中文正文后，不误触路径与 URL`() {
        // 开头单独输入 `/`
        val rootSlash = findActiveSlashTrigger(TextFieldValue("/", TextRange(1)), sampleCommands)
        assertNotNull(rootSlash)
        assertEquals(0, rootSlash!!.start)
        assertEquals(1, rootSlash.end)
        assertEquals("", rootSlash.query)

        // 正文空白后输入 `/rev`
        val afterSpace = findActiveSlashTrigger(
            TextFieldValue("请帮我检查这段代码 /rev", TextRange(14)),
            sampleCommands,
        )
        assertNotNull(afterSpace)
        assertEquals(10, afterSpace!!.start)
        assertEquals(14, afterSpace.end)
        assertEquals("rev", afterSpace.query)

        // 中文正文后紧跟 `/`（无空格）也能触发
        val afterCjk = findActiveSlashTrigger(
            TextFieldValue("请帮我检查这段代码/co", TextRange(12)),
            sampleCommands,
        )
        assertNotNull(afterCjk)
        assertEquals(9, afterCjk!!.start)
        assertEquals(12, afterCjk.end)
        assertEquals("co", afterCjk.query)

        // 换行后输入 `/`
        val afterNewline = findActiveSlashTrigger(
            TextFieldValue("第一行正文\n/sec", TextRange(10)),
            sampleCommands,
        )
        assertNotNull(afterNewline)
        assertEquals(6, afterNewline!!.start)
        assertEquals("sec", afterNewline.query)

        // 光标停留在词段中间 `/co|de` 也能捕获完整词段
        val midToken = findActiveSlashTrigger(
            TextFieldValue("请帮我 /code 检查", TextRange(7)),
            sampleCommands,
        )
        assertNotNull(midToken)
        assertEquals(4, midToken!!.start)
        assertEquals(9, midToken.end)
        assertEquals("code", midToken.query)

        // 路径、URL、框选状态与已精确补全后带空格的词尾均不应误触发
        assertNull(findActiveSlashTrigger(TextFieldValue("请看 src/main/App.kt", TextRange(18)), sampleCommands))
        assertNull(findActiveSlashTrigger(TextFieldValue("访问 https://kettu.sh/docs", TextRange(24)), sampleCommands))
        assertNull(findActiveSlashTrigger(TextFieldValue("/rev", TextRange(0, 4)), sampleCommands))
        assertNull(findActiveSlashTrigger(TextFieldValue("/code-review 请检查", TextRange(12)), sampleCommands))
    }

    @Test
    fun `候选实时过滤按前缀优先、名称包含次之、描述包含再次之排序并支持上限截断`() {
        val allLimited = filterSlashCommands(sampleCommands, query = "", limit = 3)
        assertEquals(listOf("code-review", "security-audit", "frontend-design"), allLimited.map { it.name })

        // `review`：名称包含 `code-review` / `legacy-review` 排在仅描述包含的 `frontend-design` 之前
        val byReview = filterSlashCommands(sampleCommands, query = "review")
        assertEquals(listOf("code-review", "legacy-review", "frontend-design"), byReview.map { it.name })

        // `co`：前缀匹配的 `code-review`、`compact` 排在仅描述包含 `Command` 的 `legacy-review` 之前
        val byPrefix = filterSlashCommands(sampleCommands, query = "co")
        assertEquals(listOf("code-review", "compact", "legacy-review"), byPrefix.map { it.name })

        // 三层优先级同测：前缀匹配 > 名称包含 > 描述包含
        val cmdReviewDiff = SlashCommand(name = "review-diff", description = "Inspect diff", kind = "skill")
        val ordered = filterSlashCommands(
            listOf(skillDesign, skillReview, cmdReviewDiff),
            query = "review",
        )
        assertEquals(listOf("review-diff", "code-review", "frontend-design"), ordered.map { it.name })

        // 无匹配前缀返回空列表
        assertTrue(filterSlashCommands(sampleCommands, query = "not-exist").isEmpty())
    }

    @Test
    fun `先输入正文再手动点选 Skill 时完整保留原草稿并按光标位置精确插入`() {
        // 1. 光标位于正文末尾（对应 issue #115 复现步骤 B）
        val atEnd = TextFieldValue(
            text = "请帮我检查这段代码",
            selection = TextRange(9),
            composition = TextRange(7, 9),
        )
        val afterEndPick = applySlashCommandSelection(atEnd, skillReview, sampleCommands)
        assertEquals("请帮我检查这段代码 /code-review ", afterEndPick.text)
        assertEquals(TextRange(afterEndPick.text.length), afterEndPick.selection)
        assertNull(afterEndPick.composition)

        // 模拟继续输入后续正文并发送，包含原正文、所选 Skill 与续写内容
        val continued = afterEndPick.text + "重点看并发问题"
        assertEquals("请帮我检查这段代码 /code-review 重点看并发问题", continued)

        // 2. 光标位于正文中间
        val inMiddle = TextFieldValue(text = "请帮我检查这段代码", selection = TextRange(3))
        val afterMiddlePick = applySlashCommandSelection(inMiddle, skillReview, sampleCommands)
        assertEquals("请帮我 /code-review 检查这段代码", afterMiddlePick.text)
        assertEquals(TextRange("请帮我 /code-review ".length), afterMiddlePick.selection)

        // 3. 光标位于正文开头
        val atStart = TextFieldValue(text = "请帮我检查这段代码", selection = TextRange(0))
        val afterStartPick = applySlashCommandSelection(atStart, skillReview, sampleCommands)
        assertEquals("/code-review 请帮我检查这段代码", afterStartPick.text)
        assertEquals(TextRange("/code-review ".length), afterStartPick.selection)

        // 4. 连续堆叠多个 Skill 不互相覆盖
        val stacked = applySlashCommandSelection(afterEndPick, skillAudit, sampleCommands)
        assertEquals("请帮我检查这段代码 /code-review /security-audit ", stacked.text)
        assertEquals(TextRange(stacked.text.length), stacked.selection)
    }

    @Test
    fun `带正文输入斜杠前缀后从候选点选 Skill 仅替换触发词段并保留前后正文`() {
        // 1. 正文末尾带空格触发 `/co`
        val trailingTrigger = TextFieldValue(
            text = "请帮我检查这段代码 /co",
            selection = TextRange(13),
            composition = TextRange(11, 13),
        )
        val replacedTrailing = applySlashCommandSelection(trailingTrigger, skillReview, sampleCommands)
        assertEquals("请帮我检查这段代码 /code-review ", replacedTrailing.text)
        assertEquals(TextRange(replacedTrailing.text.length), replacedTrailing.selection)
        assertNull(replacedTrailing.composition)

        // 2. 中文正文紧跟 `/co`（无空格）
        val cjkTrigger = TextFieldValue(text = "请帮我检查这段代码/co", selection = TextRange(12))
        val replacedCjk = applySlashCommandSelection(cjkTrigger, skillReview, sampleCommands)
        assertEquals("请帮我检查这段代码/code-review ", replacedCjk.text)
        assertEquals(TextRange(replacedCjk.text.length), replacedCjk.selection)

        // 3. 正文中间 `/co|de` 替换且不产生双空格、不留残余字符
        val middleTrigger = TextFieldValue(text = "请帮我 /code 检查这段代码", selection = TextRange(7))
        val replacedMiddle = applySlashCommandSelection(middleTrigger, skillReview, sampleCommands)
        assertEquals("请帮我 /code-review 检查这段代码", replacedMiddle.text)
        assertEquals(TextRange("请帮我 /code-review ".length), replacedMiddle.selection)

        // 4. 开头 `/co` 后面已有正文
        val leadingTrigger = TextFieldValue(text = "/co 请帮我检查这段代码", selection = TextRange(3))
        val replacedLeading = applySlashCommandSelection(leadingTrigger, skillReview, sampleCommands)
        assertEquals("/code-review 请帮我检查这段代码", replacedLeading.text)
        assertEquals(TextRange("/code-review ".length), replacedLeading.selection)
    }

    @Test
    fun `点选独占前导命令或旧宿主无 kind 命令时同样保留原正文并避免重复拼接`() {
        // 1. 先输正文再从列表手动点选独占命令 / 旧宿主无 kind 命令
        val plainBody = TextFieldValue(text = "请帮我检查这段代码", selection = TextRange(9))
        val withCompact = applySlashCommandSelection(plainBody, cmdCompact, sampleCommands)
        assertEquals("/compact 请帮我检查这段代码", withCompact.text)
        assertEquals(TextRange(withCompact.text.length), withCompact.selection)

        val withLegacy = applySlashCommandSelection(plainBody, cmdLegacyNoKind, sampleCommands)
        assertEquals("/legacy-review 请帮我检查这段代码", withLegacy.text)
        assertEquals(TextRange(withLegacy.text.length), withLegacy.selection)

        // 2. 正文后键入 `/com` 点选独占命令：移除触发段与多余空格，完整保留原正文
        val bodyWithSlash = TextFieldValue(text = "请帮我检查这段代码 /com", selection = TextRange(14))
        val placedFromBody = applySlashCommandSelection(bodyWithSlash, cmdCompact, sampleCommands)
        assertEquals("/compact 请帮我检查这段代码", placedFromBody.text)
        assertEquals(TextRange(placedFromBody.text.length), placedFromBody.selection)

        // 3. 已有前导独占命令 `/plan` 时点选 `/compact`，仅替换旧独占命令，原正文不丢失
        val withPlan = TextFieldValue(text = "/plan 请帮我检查这段代码", selection = TextRange(15))
        val replacedPlan = applySlashCommandSelection(withPlan, cmdCompact, sampleCommands)
        assertEquals("/compact 请帮我检查这段代码", replacedPlan.text)

        // 4. 再次点选相同独占命令保持幂等，不会拼出 `/compact /compact`
        val idempotent = applySlashCommandSelection(replacedPlan, cmdCompact, sampleCommands)
        assertEquals("/compact 请帮我检查这段代码", idempotent.text)

        // 5. 开头已有 Skill 时点选独占命令，保留原有 Skill 与正文
        val withSkillFirst = TextFieldValue(text = "/code-review 请帮我检查", selection = TextRange(18))
        val withCmdAndSkill = applySlashCommandSelection(withSkillFirst, cmdCompact, sampleCommands)
        assertEquals("/compact /code-review 请帮我检查", withCmdAndSkill.text)

        // 6. 命令名本身携带前导 `/` 时不会生成双斜杠 `//`
        val prefixedNameCmd = SlashCommand(name = "/review-pr", description = "Review PR", kind = "skill")
        val noDoubleSlash = applySlashCommandSelection(
            TextFieldValue(text = "/rev", selection = TextRange(4)),
            prefixedNameCmd,
            listOf(prefixedNameCmd),
        )
        assertEquals("/review-pr ", noDoubleSlash.text)
    }

    @Test
    fun `在正文中间插入 Skill 后已有会话草稿协调器保持中间光标不回跳`() {
        val inserted = applySlashCommandSelection(
            current = TextFieldValue(text = "请帮我检查这段代码", selection = TextRange(3)),
            chosen = skillReview,
            availableCommands = sampleCommands,
        )
        assertEquals("请帮我 /code-review 检查这段代码", inserted.text)
        val expectedCursor = "请帮我 /code-review ".length
        assertEquals(TextRange(expectedCursor), inserted.selection)

        val synced = reconcileComposerDraft(
            current = inserted,
            composedDraft = inserted.text,
            latestModelDraft = inserted.text,
        )
        assertEquals(inserted, synced.value)
        assertFalse(synced.shouldCommit)
    }
}
