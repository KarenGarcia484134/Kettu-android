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
                "Prompt cache TTL" to "Prompt cache 时长",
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
    fun `设置与主机管理页面的全部词条均具备简体中文翻译`() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            val moduleDir = listOf(File("."), File("app")).firstOrNull {
                File(it, "src/main/kotlin/sh/kettu/android/ui/settings").isDirectory
            } ?: error("未找到 app 源码目录")

            val auditedPaths = listOf(
                "src/main/kotlin/sh/kettu/android/ui/settings/YouAndSettingsScreens.kt",
                "src/main/kotlin/sh/kettu/android/ui/settings/PhoneReportAndMoreScreens.kt",
                "src/main/kotlin/sh/kettu/android/ui/hosts/HostManageAndSettingsScreens.kt",
                "src/main/kotlin/sh/kettu/android/ui/hosts/HostsAndPairingScreens.kt",
                "src/main/kotlin/sh/kettu/android/ui/hosts/HostDashboardAndProjectsScreens.kt",
                "src/main/kotlin/sh/kettu/android/ui/hosts/HostLoadPowerUi.kt",
                "src/main/kotlin/sh/kettu/android/ui/composer/ComposerQueuePanel.kt",
                "src/main/kotlin/sh/kettu/android/ui/common/KettuControls.kt",
                "src/main/kotlin/sh/kettu/android/ui/common/HostFolderBrowserSheet.kt",
                "src/main/kotlin/sh/kettu/android/system/KettuNotificationManager.kt",
                "src/main/kotlin/sh/kettu/android/app/AppModel.kt",
                "src/main/kotlin/sh/kettu/android/app/HostModel.kt",
                "src/main/kotlin/sh/kettu/android/ui/main/KettuAppRoot.kt",
                "src/main/kotlin/sh/kettu/android/ui/main/SecondaryRouteHost.kt",
                "src/main/kotlin/sh/kettu/android/ui/welcome/WelcomeScreen.kt",
                "src/main/kotlin/sh/kettu/android/ui/composer/ModelPickerSheet.kt",
                "src/main/kotlin/sh/kettu/android/share/ShareActivity.kt",
                "src/main/kotlin/sh/kettu/android/ui/bots/BotComponents.kt",
                "src/main/kotlin/sh/kettu/android/ui/bots/BotChannelsSheet.kt",
                "src/main/kotlin/sh/kettu/android/ui/bots/BotsListScreen.kt",
                "src/main/kotlin/sh/kettu/android/ui/bots/BotChatScreen.kt",
            )

            // 明确允许在中英文间保持一致的技术专有名词或品牌名
            val allowedSameAsEnglish = setOf(
                "API key",
                "Bot",
                "Bots",
                "Cloudflare Workers",
                "Git",
                "GitHub",
                "Harness",
                "Harnesses",
                "Kettu",
                "Kettu daemon",
                "Kettu daemon %@",
                "MCP",
                "OAuth",
                "SSH",
                "URL",
                "tokens",
            )

            val callRegex = Regex("""KettuStrings\.tf?\(\s*"((?:\\.|[^"\\])*)"(?:\s*,|\s*\))""")
            val hasAsciiWord = Regex("""[A-Za-z]{2,}""")
            val untranslated = mutableListOf<String>()

            for (rel in auditedPaths) {
                val file = File(moduleDir, rel)
                assertTrue(file.isFile, "审计目标文件不存在：$rel")
                val text = file.readText()
                for (match in callRegex.findAll(text)) {
                    val raw = match.groupValues[1]
                    // 忽略包含非转义 Kotlin 字符串插值的字面量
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
                "以下设置/主机管理页面词条缺少简体中文翻译：\n" + untranslated.distinct().joinToString("\n"),
            )
            // 同时验证切换到英文时原样返回英文词条
            KettuStrings.currentLocale = "en"
            assertFalse(KettuStrings.isChinese())
            assertEquals("Host settings", KettuStrings.t("Host settings"))
        } finally {
            KettuStrings.currentLocale = prev
        }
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
