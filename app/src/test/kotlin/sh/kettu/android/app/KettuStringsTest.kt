package sh.kettu.android.app

import java.io.File
import java.util.Locale
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 验证 Apple/iOS 风格多语言模板占位符及全量设置页中文翻译覆盖。 */
class KettuStringsTest {

    @Test
    fun `中文首页问候语位置占位符正常格式化`() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            val result = KettuStrings.tf("%@, %@", "夜深了", "Alex")
            assertEquals("夜深了，Alex", result)
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun `中文删除确认与多参数位置占位符正常格式化`() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            val deleted = KettuStrings.tf(
                "“%@” and its conversation are deleted on %@.",
                "Android 优化",
                "MacBook Pro",
            )
            assertEquals("“Android 优化”和它的对话会从 MacBook Pro 上删除。", deleted)

            val fourArgs = KettuStrings.tf(
                "**%@** can send it back to **%@** (%@), up to %lld times.",
                "Review",
                "Build",
                "失败时",
                3,
            )
            assertEquals("**Review** 可以退回给 **Build**（失败时），最多 3 次。", fourArgs)
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun `百分号转义与整型占位符组合正常格式化`() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            val usage = KettuStrings.tf("%@ %lld%%, resets %@", "Claude", 82, "14:00")
            assertEquals("Claude 82%，14:00 重置", usage)
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun `英文复数标注语法自动去除外壳并区分单复数`() {
        val one = KettuStrings.formatAppleTemplate("^[%lld line](inflect: true)", Locale.US, 1)
        val many = KettuStrings.formatAppleTemplate("^[%lld line](inflect: true)", Locale.US, 5)
        val entries = KettuStrings.formatAppleTemplate("^[%lld entry](inflect: true)", Locale.US, 2)
        assertEquals("1 line", one)
        assertEquals("5 lines", many)
        assertEquals("2 entries", entries)
    }

    @Test
    fun `异常模板降级替换不暴露原始占位符`() {
        val fallback = KettuStrings.formatAppleTemplate("已用 90%，剩余 %1\$@ 和 %2\$lld", Locale.SIMPLIFIED_CHINESE, "2 小时", 3)
        assertEquals("已用 90%，剩余 2 小时 和 3", fallback)
    }

    @Test
    fun `核心设置项与描述在简体中文下返回地道中文译文`() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            val expectedSamples = mapOf(
                "Host settings" to "电脑设置",
                "Auto-generate session titles" to "自动生成会话标题",
                "Use a fast background model to name new sessions" to "使用快速的后台模型为新会话自动命名",
                "Light tasks model" to "轻量任务的模型",
                "Release idle sessions" to "释放空闲会话",
                "Cloud, network & remote" to "云服务、网络与远程",
                "Remote Access" to "远程访问",
                "Enable host memory" to "启用电脑记忆",
                "Usage tracking" to "用量统计",
                "Suggest workflows automatically" to "自动建议工作流",
                "Git & Worktrees" to "Git 与工作树",
                "Background git fetch" to "后台自动执行 git fetch",
                "Allow direct LAN connections" to "允许局域网直连",
                "Allow remote terminal" to "允许远程终端",
                "Prompt cache TTL" to "提示词缓存时长",
                "Permissions & questions" to "权限审批与提问",
                "Only when away from computer" to "仅离开电脑时提醒",
                "Your choices are kept. They apply once Android lets Kettu notify you." to "你的选择会保留，一旦在 Android 中允许 Kettu 发送通知就会生效。",
            )
            for ((en, zh) in expectedSamples) {
                assertEquals(zh, KettuStrings.t(en), "设置词条中文翻译不匹配：$en")
            }

            // 带参数模板格式化核对（含位置参数重排）
            assertEquals("正在监听端口 9443", KettuStrings.tf("Listening on port %lld", 9443))
            assertEquals("正在下载 0.1.25（68%）", KettuStrings.tf("Downloading %@ (%lld%%)", "0.1.25", 68))
            assertEquals("MacBook 上的 Kettu 0.1.25 已准备好安装", KettuStrings.tf("Kettu %@ is ready to install on %@", "0.1.25", "MacBook"))
            assertEquals("最大并行工作步骤数：4", KettuStrings.tf("Max parallel working steps: %lld", 4))
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun composerPlusSheetAndKeyNewStringsHaveSimplifiedChineseTranslations() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            val composerPlusSheet = mapOf(
                "Add to message" to "添加到消息",
                "Photo library" to "相册",
                "Attach an image from this device" to "从本设备添加图片",
                "Choose file" to "选择文件",
                "Upload a file to the host" to "上传文件到主机",
                "Mention project file" to "引用项目文件",
                "Fuzzy search files in this workspace" to "模糊搜索工作区文件",
                "Slash commands" to "斜杠命令",
                "Browse available session commands" to "浏览当前会话可用命令",
                "Sent history" to "发送历史",
                "Reuse a previous message" to "复用之前发过的消息",
                "Ask in side chat" to "在侧聊中提问",
                "Ask a quick /btw question without interrupting" to "不打断当前任务，快速发起 /btw 提问",
            )
            for ((en, zh) in composerPlusSheet) {
                assertEquals(zh, KettuStrings.t(en), "Unexpected zh-Hans translation for composer sheet key: $en")
            }

            val keyNewSamples = mapOf(
                "Attachments and tools" to "附件与工具",
                "Queue next" to "排队发送",
                "Steer now" to "立即插入",
                "Auto-edit" to "接受编辑",
                "Bypass" to "完全访问",
                "Summarize context" to "总结上下文",
                "Working tree is clean" to "工作区很干净，没有改动",
                "Commit & Push" to "提交并推送",
                "Render timed out" to "渲染超时",
                "Settings › Remote access" to "设置 › 远程访问",
                "Kettu · Plan limits" to "Kettu · 套餐限额",
                "Open Kettu to sync limits" to "打开 Kettu 以同步限额",
                "All quiet across your computers" to "你的电脑目前一切安静",
                "Skill" to "Skill",
                "Skills" to "Skills",
                "Instructions" to "指令",
                "Other" to "其他",
                "Customize icon" to "自定义图标",
                "Icons" to "图标",
                "Emoji" to "表情符号",
                "Reset to default" to "恢复默认",
                "Search icons…" to "搜索图标…",
                "No matching icons." to "没有匹配的图标。",
                "Icon color" to "图标颜色",
                "Type or paste an emoji…" to "输入或粘贴单个 Emoji…",
                "Enter a single emoji." to "请输入单个 Emoji。",
                "Project icon updated" to "项目图标已更新",
                "Project icon reset" to "已恢复默认项目图标",
                "Project details" to "项目详情",
                "Edit from here" to "从这里重新编辑",
                "Edit from here?" to "从这里重新编辑？",
                "File changes since stay as they are" to "之后的文件改动保持原样",
                "Files changed since go back as they were; Put back restores them" to "之后改过的文件会退回原样，放回原处可以恢复",
                "Put back" to "放回原处",
                "Rewound 1 turn" to "已回退 1 轮",
                "Sort bots" to "排序 Bot",
                "Last conversation" to "按最后对话时间",
                "Status priority" to "按状态优先",
                "Pin Bot" to "置顶 Bot",
                "Unpin Bot" to "取消置顶 Bot",
                "New Bot" to "新建 Bot",
                "Edit Bot" to "编辑 Bot",
                "Create Bot" to "创建 Bot",
                "Delete Bot" to "删除 Bot",
                "Delete Bot (Keep sessions)" to "删除 Bot（保留会话）",
                "Delete Bot & sessions" to "删除 Bot 并移除会话",
                "Managed projects" to "受管项目",
                "Permission ceiling" to "权限上限",
                "Dev Manager" to "研发管家",
                "PR Reviewer" to "PR 审查官",
                "CI On-Call" to "CI 值班员",
                "Screenshots" to "截图",
                "Add screenshots" to "添加截图",
                "Processing screenshot…" to "正在处理截图…",
                "Couldn't read the selected image." to "无法读取所选图片。",
                "The selected image is corrupted or unsupported." to "所选图片已损坏或格式不受支持。",
                "The selected image is too large to compress under 2 MB." to "所选图片过大，无法压缩至 2 MB 以内。",
                "Not enough memory to process the selected image." to "内存不足，无法处理所选图片。",
                "No photo picker is available on this device." to "这台设备上没有可用的系统图片选择器。",
                "Tap a thumbnail to preview before sending. Compressed screenshots are uploaded alongside logs." to "发送前可轻点缩略图预览检查。上传时会将压缩后的截图随日志一并发送。",
            )
            for ((en, zh) in keyNewSamples) {
                assertEquals(zh, KettuStrings.t(en), "Unexpected zh-Hans translation for key: $en")
            }

            assertEquals("最多可附带 4 张截图", KettuStrings.tf("Up to %lld screenshots", 4))
            assertEquals("每份报告最多可附带 4 张截图。", KettuStrings.tf("Up to %lld screenshots per report.", 4))
            assertEquals("仅添加了前 2 张截图（上限 4 张）。", KettuStrings.tf("Only the first %lld screenshots were added (limit %lld).", 2, 4))
            assertEquals("截图 1", KettuStrings.tf("Screenshot %lld", 1))
            assertEquals("移除截图 2", KettuStrings.tf("Remove screenshot %lld", 2))
            assertEquals("预览截图 3", KettuStrings.tf("Preview screenshot %lld", 3))

            assertEquals("1.2k token，耗时 3.5 秒", KettuStrings.tf("%@ tokens in %@ s", "1.2k", "3.5"))
            assertEquals("@kettu/demo · 累计 42 次（本周 7 次）", KettuStrings.tf("@%@/%@ · %lld total (%lld this week)", "kettu", "demo", 42, 7))
            assertEquals("未提交：2 · 未推送：1 · 已合并：是", KettuStrings.tf("Uncommitted: %lld · Unpushed: %lld · Merged: %@", 2, 1, KettuStrings.t("Yes")))
            assertEquals("提交 3 个回答", KettuStrings.tf("Submit %d answers", 3))
            assertEquals("第 2 轮", KettuStrings.tf("R%lld", 2))
            assertEquals("2 个运行中", KettuStrings.tf("%lld running", 2))

            KettuStrings.currentLocale = "en"
            for (en in composerPlusSheet.keys) {
                assertEquals(en, KettuStrings.t(en), "English locale should return original key: $en")
            }
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun allAppKotlinSourcesHaveSimplifiedChineseTranslations() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            val moduleDir = listOf(File("."), File("app")).firstOrNull {
                File(it, "src/main/kotlin/sh/kettu/android/ui/settings").isDirectory
            } ?: error("App source directory not found")

            val sourceRoot = File(moduleDir, "src/main/kotlin")
            val kotlinFiles = sourceRoot
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" && it.name != "KettuStrings.kt" }
                .sortedBy { it.relativeTo(moduleDir).path }
                .toList()
            assertTrue(kotlinFiles.isNotEmpty(), "Expected Kotlin source files under ${sourceRoot.path}")

            // Brand names, protocol abbreviations, and canonical product view labels shared across locales.
            val allowedSameAsEnglish = setOf(
                "API key",
                "Bot",
                "Bots",
                "CLI",
                "Cloudflare Workers",
                "Computer use",
                "DevTools Protocol",
                "Flow",
                "Git",
                "GitHub",
                "Harness",
                "Harnesses",
                "Inbox",
                "Kettu",
                "Kettu daemon",
                "Kettu daemon %@",
                "MCP",
                "OAuth",
                "PR",
                "SSH",
                "Skill",
                "Skills",
                "URL",
                "Webhook",
            )

            val callRegex = Regex("""KettuStrings\.tf?\(\s*"((?:\\.|[^"\\])*)"(?:\s*,|\s*\))""")
            val hasAsciiWord = Regex("""[A-Za-z]{2,}""")
            val untranslated = mutableListOf<String>()

            for (file in kotlinFiles) {
                val rel = file.relativeTo(moduleDir).path
                val text = file.readText()
                for (match in callRegex.findAll(text)) {
                    val raw = match.groupValues[1]
                    if (Regex("""(?<!\\)\$""").containsMatchIn(raw)) continue
                    val key = unescapeKotlinString(raw)
                    if (!hasAsciiWord.containsMatchIn(key)) continue
                    if (key in allowedSameAsEnglish) continue

                    val translated = KettuStrings.t(key)
                    if (translated.isBlank() || translated == key) {
                        untranslated += "$rel -> $key"
                    }
                }
            }

            assertTrue(
                untranslated.isEmpty(),
                "Missing zh-Hans translations for KettuStrings calls:\n" + untranslated.distinct().joinToString("\n"),
            )

            KettuStrings.currentLocale = "en"
            assertFalse(KettuStrings.isChinese())
            assertEquals("Host settings", KettuStrings.t("Host settings"))
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun relativeTimeNowKeyIsNotShadowedByRestartActionTranslation() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            assertEquals("刚刚", KettuStrings.t("Now"))
            assertEquals("刚刚", KettuStrings.t("Just now"))
            assertEquals("立即重启", KettuStrings.t("Restart now"))
            assertEquals("进行中", KettuStrings.t("Now (board section)"))

            KettuStrings.currentLocale = "en"
            assertEquals("Now", KettuStrings.t("Now"))
            assertEquals("Just now", KettuStrings.t("Just now"))
            assertEquals("Restart now", KettuStrings.t("Restart now"))
            assertEquals("Now", KettuStrings.t("Now (board section)"))
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun disambiguatedDomainKeysResolveDistinctZhAndEnStrings() {
        val prev = KettuStrings.currentLocale
        try {
            val expectedPairs = listOf(
                Triple("Pinned", "Pinned", "已置顶"),
                Triple("Certificate pinned", "Pinned", "已固定证书"),
                Triple("Pinned model", "Pinned", "指定模型"),
                Triple("Small model", "Small", "轻量模型"),
                Triple("Set up (action)", "Set up", "配置"),
                Triple("Memory", "Memory", "记忆"),
                Triple("Memory (RAM)", "Memory", "内存"),
                Triple("Plan limit display: Left", "Left", "剩余"),
                Triple("Plan limit display: Used", "Used", "已用"),
                Triple("Plan limit: Full", "Full", "已满"),
                Triple("Open (state)", "Open", "开放"),
                Triple("Subscription plan", "Plan", "套餐"),
                Triple("Now (board section)", "Now", "进行中"),
                Triple("Now (axis)", "Now", "现在"),
                Triple("Earlier (board section)", "Earlier", "已结束"),
                Triple("Waiting for you (board)", "Waiting for you", "等你处理"),
                Triple("This computer", "This computer", "这台电脑"),
                Triple("Load (action)", "Load", "加载"),
                Triple("Source (code)", "Source", "源码"),
                Triple("Read (mark read)", "Read", "已读"),
                Triple("Read (preview)", "Read", "阅读"),
                Triple("Current (branch)", "Current", "当前"),
                Triple("Runs (mode)", "Runs", "运行方式"),
                Triple("Ask (permission)", "Ask", "询问"),
                Triple("Bot task", "Task", "任务"),
                Triple("Routine", "Routine", "定时任务"),
                Triple("Pace", "Pace", "节奏"),
                Triple("Timeline", "Timeline", "时间线"),
                Triple("Flowchart", "Flowchart", "流程图"),
                Triple("Enabled", "Enabled", "启用"),
                Triple("Enabled (status)", "Enabled", "已启用"),
                Triple("New (added)", "New", "新增"),
                Triple("New (create)", "New", "新建"),
                Triple("Notes", "Notes", "笔记"),
                Triple("Task notes", "Notes", "备注"),
                Triple("Needs confirm (tag)", "Confirm", "需确认"),
                Triple("Confirm", "Confirm", "确认"),
                Triple("Review (step)", "Review", "审阅"),
                Triple("Active (tasks)", "Active", "进行中"),
                Triple("Home (button)", "Home", "主屏幕"),
                Triple("Schedule (routine)", "Schedule", "执行计划"),
                Triple("Forget computer (action)", "Forget", "忘记"),
                Triple("Testing connection…", "Testing…", "测试中…"),
                Triple("Up (folder)", "Up", "上一级"),
                Triple("Submit abuse report", "Send report", "提交举报"),
            )

            KettuStrings.currentLocale = "zh-CN"
            for ((key, _, expectedZh) in expectedPairs) {
                assertEquals(expectedZh, KettuStrings.t(key), "zh-CN mismatch for key: $key")
            }
            assertEquals("举报 Demo", KettuStrings.tf("Report listing: %@", "Demo"))
            assertEquals("token", KettuStrings.t("tokens"))

            KettuStrings.currentLocale = "en"
            for ((key, expectedEn, _) in expectedPairs) {
                assertEquals(expectedEn, KettuStrings.t(key), "en mismatch for key: $key")
            }
            assertEquals("Report Demo", KettuStrings.tf("Report listing: %@", "Demo"))
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun androidXmlStringResourcesStayInSyncForSimplifiedChinese() {
        val moduleDir = listOf(File("."), File("app")).firstOrNull {
            File(it, "src/main/res/values/strings.xml").isFile
        } ?: error("App resources directory not found")

        val enXml = File(moduleDir, "src/main/res/values/strings.xml").readText()
        val zhXml = File(moduleDir, "src/main/res/values-zh-rCN/strings.xml").readText()

        val entryRegex = Regex("""<string\s+name="([^"]+)">([^<]*)</string>""")
        val enEntries = entryRegex.findAll(enXml).associate { it.groupValues[1] to it.groupValues[2] }
        val zhEntries = entryRegex.findAll(zhXml).associate { it.groupValues[1] to it.groupValues[2] }

        val allowedSameInXml = setOf("app_name", "share_to_kettu")
        val missingKeys = enEntries.keys - zhEntries.keys
        assertTrue(missingKeys.isEmpty(), "Missing keys in values-zh-rCN/strings.xml: $missingKeys")

        val untranslatedKeys = enEntries.entries
            .filter { (name, enVal) ->
                name !in allowedSameInXml && (zhEntries[name].isNullOrBlank() || zhEntries[name] == enVal)
            }
            .map { it.key }
        assertTrue(untranslatedKeys.isEmpty(), "Untranslated keys in values-zh-rCN/strings.xml: $untranslatedKeys")
    }

    @Test
    fun `相同生效语言切换不会触发无谓全量重组`() {
        val zhHansCn = Locale.forLanguageTag("zh-Hans-CN")

        // 简体中文系统下：system 与 zh-CN 展示语言一致，互切不触发全量重组
        assertFalse(effectiveLanguageChanged("system", "system", Locale.SIMPLIFIED_CHINESE))
        assertFalse(effectiveLanguageChanged("system", "zh-CN", Locale.SIMPLIFIED_CHINESE))
        assertFalse(effectiveLanguageChanged("zh-CN", "system", zhHansCn))
        assertTrue(effectiveLanguageChanged("system", "en", Locale.SIMPLIFIED_CHINESE))
        assertTrue(effectiveLanguageChanged("en", "system", Locale.SIMPLIFIED_CHINESE))

        // 英文系统下：system 与 en 展示语言一致，互切不触发全量重组
        assertFalse(effectiveLanguageChanged("system", "en", Locale.US))
        assertFalse(effectiveLanguageChanged("en", "system", Locale.US))
        assertTrue(effectiveLanguageChanged("system", "zh-CN", Locale.US))

        // 繁体中文系统下：system 与 zh-CN 区域标签不同，需触发刷新
        assertTrue(effectiveLanguageChanged("system", "zh-CN", Locale.TRADITIONAL_CHINESE))
    }

    /** 反转义 Kotlin 字符串字面量中的常见转义序列，还原真实查表键。 */
    private fun unescapeKotlinString(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '$' -> sb.append('$')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
