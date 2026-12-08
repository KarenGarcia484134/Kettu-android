package sh.kettu.android.ui.common

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Regression checks verifying that user-facing warning and error banners/cards across the UI
 * wrap their text regions in Jetpack Compose [SelectionContainer] without trapping interactive
 * buttons or nesting selection containers.
 */
class SelectableWarningErrorTextTest {

    private data class BannerTarget(
        val relativePath: String,
        val functionName: String,
    )

    private val uiRoot: File by lazy {
        val candidates = listOf(
            File("src/main/kotlin/sh/kettu/android/ui"),
            File("app/src/main/kotlin/sh/kettu/android/ui"),
        )
        candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate Android UI source directory from working dir: ${File(".").absolutePath}")
    }

    @Test
    fun `core warning and error banners wrap text in SelectionContainer`() {
        val targets = listOf(
            BannerTarget("session/SessionTimelineItems.kt", "NoticeCard"),
            BannerTarget("session/SessionTimelineItems.kt", "WorktreeStatusCard"),
            BannerTarget("session/SessionTimelineItems.kt", "PluginDenialCard"),
            BannerTarget("session/SessionScreen.kt", "StatusStripBanner"),
            BannerTarget("session/SessionScreen.kt", "SessionOpenFailure"),
            BannerTarget("composer/ComposerAttachments.kt", "AttachmentErrorNotice"),
            BannerTarget("composer/ComposerTray.kt", "UnsentMessagesStrip"),
            BannerTarget("composer/ModelPickerSheet.kt", "PromptCacheSection"),
            BannerTarget("hosts/HostsAndPairingScreens.kt", "HostBanner"),
            BannerTarget("hosts/HostManageAndSettingsScreens.kt", "OwnRelayStatusRow"),
            BannerTarget("home/HomeScreen.kt", "OfflineHostBanner"),
            BannerTarget("home/HomeScreen.kt", "RestartingHostBanner"),
            BannerTarget("main/KettuAppRoot.kt", "CrashReportBanner"),
            BannerTarget("genui/GenUiNodes.kt", "CalloutNodeView"),
            BannerTarget("requests/RequestDockAndCards.kt", "RequestCodePreviewBox"),
            BannerTarget("common/AppUpdateDialog.kt", "AppUpdateDialogHost"),
            BannerTarget("common/KettuControls.kt", "KettuToastBar"),
            BannerTarget("marketplace/MarketComponents.kt", "MarketBanner"),
            BannerTarget("tasks/TaskScreen.kt", "TaskCenteredState"),
        )

        for (target in targets) {
            val file = File(uiRoot, target.relativePath)
            assertTrue(file.isFile, "Missing UI source file: ${target.relativePath}")
            val body = extractFunctionBody(file.readText(), target.functionName)
            val blocks = extractSelectionContainerBlocks(body)
            assertTrue(
                blocks.isNotEmpty(),
                "Expected ${target.functionName} in ${target.relativePath} to wrap warning/error copy in SelectionContainer",
            )
        }
    }

    @Test
    fun `warning and error SelectionContainer blocks keep interactive buttons outside selection`() {
        val auditedFiles = listOf(
            "artifacts/ArtifactViewerScreen.kt",
            "artifacts/ArtifactsScreen.kt",
            "board/BoardAndSubScreens.kt",
            "bots/BotChannelsSheet.kt",
            "bots/BotChatScreen.kt",
            "bots/BotComponents.kt",
            "bots/BotEditorSheet.kt",
            "bots/BotProjectsSheet.kt",
            "changes/ChangesScreen.kt",
            "common/AppUpdateDialog.kt",
            "common/HostFolderBrowserSheet.kt",
            "common/KettuControls.kt",
            "common/ProjectIconComponents.kt",
            "composer/ComposerAttachments.kt",
            "composer/ComposerTray.kt",
            "composer/ModelPickerSheet.kt",
            "devices/DevicesScreen.kt",
            "files/FilesScreen.kt",
            "genui/GenUiCard.kt",
            "genui/GenUiNodes.kt",
            "home/HomeScreen.kt",
            "hosts/HostManageAndSettingsScreens.kt",
            "hosts/HostsAndPairingScreens.kt",
            "main/KettuAppRoot.kt",
            "marketplace/MarketComponents.kt",
            "marketplace/MarketDiscoverSection.kt",
            "marketplace/MarketInstalledSection.kt",
            "marketplace/MarketListingScreen.kt",
            "marketplace/MarketPublishWizardSheet.kt",
            "marketplace/MarketYouScreen.kt",
            "marketplace/McpServerDetailScreen.kt",
            "marketplace/PluginHomeScreen.kt",
            "marketplace/WorkflowDetailScreen.kt",
            "newsession/NewSessionScreen.kt",
            "requests/RequestDockAndCards.kt",
            "routines/RoutinesScreen.kt",
            "session/SessionScreen.kt",
            "session/SessionTimelineItems.kt",
            "settings/PhoneReportAndMoreScreens.kt",
            "settings/YouAndSettingsScreens.kt",
            "tasks/TaskScreen.kt",
            "terminal/TerminalScreen.kt",
            "usage/UsageScreen.kt",
            "welcome/WelcomeScreen.kt",
        )

        val forbiddenPatterns = listOf(
            Regex("""\bKettuButton\s*\("""),
            Regex("""\bTextButton\s*\("""),
            Regex("""\.clickable\s*[({]"""),
        )

        for (relativePath in auditedFiles) {
            val file = File(uiRoot, relativePath)
            assertTrue(file.isFile, "Missing audited UI source file: $relativePath")
            val source = file.readText()
            val blocks = extractSelectionContainerBlocks(source)
            assertTrue(
                blocks.isNotEmpty(),
                "Expected at least one SelectionContainer in audited file $relativePath",
            )
            blocks.forEachIndexed { index, block ->
                val sanitized = stripCommentsAndStrings(block)
                for (pattern in forbiddenPatterns) {
                    assertFalse(
                        pattern.containsMatchIn(sanitized),
                        "SelectionContainer #$index in $relativePath should not wrap interactive controls matching ${pattern.pattern}",
                    )
                }
            }
        }
    }

    @Test
    fun `ui sources do not nest SelectionContainer blocks`() {
        val ktFiles = uiRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(ktFiles.isNotEmpty(), "Expected Kotlin UI source files under ${uiRoot.path}")

        for (file in ktFiles) {
            val source = file.readText()
            val blocks = extractSelectionContainerBlocks(source)
            blocks.forEachIndexed { index, block ->
                val sanitized = stripCommentsAndStrings(block)
                assertFalse(
                    Regex("""\bSelectionContainer\b""").containsMatchIn(sanitized),
                    "Found nested SelectionContainer in ${file.relativeTo(uiRoot)} (block #$index)",
                )
            }
        }
    }

    private fun extractFunctionBody(source: String, functionName: String): String {
        val pattern = Regex("""\bfun\s+$functionName\s*\(""")
        val match = pattern.find(source)
            ?: error("Could not find function $functionName")
        val openParen = source.indexOf('(', match.range.first)
        val closeParen = findMatchingDelimiter(source, openParen, '(', ')')
        val openBrace = source.indexOf('{', closeParen + 1)
        require(openBrace >= 0) { "Could not locate body for function $functionName" }
        val closeBrace = findMatchingDelimiter(source, openBrace, '{', '}')
        return source.substring(openBrace + 1, closeBrace)
    }

    private fun extractSelectionContainerBlocks(source: String): List<String> {
        val blocks = mutableListOf<String>()
        val sanitized = stripCommentsAndStrings(source)
        val pattern = Regex("""\bSelectionContainer\b""")
        var searchFrom = 0
        while (searchFrom < sanitized.length) {
            val match = pattern.find(sanitized, searchFrom) ?: break
            var cursor = match.range.last + 1
            while (cursor < sanitized.length && sanitized[cursor].isWhitespace()) cursor++
            if (cursor < sanitized.length && sanitized[cursor] == '(') {
                cursor = findMatchingDelimiter(sanitized, cursor, '(', ')') + 1
                while (cursor < sanitized.length && sanitized[cursor].isWhitespace()) cursor++
            }
            if (cursor < sanitized.length && sanitized[cursor] == '{') {
                val closeBrace = findMatchingDelimiter(sanitized, cursor, '{', '}')
                blocks += source.substring(cursor + 1, closeBrace)
                searchFrom = closeBrace + 1
            } else {
                searchFrom = match.range.last + 1
            }
        }
        return blocks
    }

    private fun findMatchingDelimiter(text: String, openIndex: Int, open: Char, close: Char): Int {
        var depth = 0
        var i = openIndex
        while (i < text.length) {
            when (text[i]) {
                open -> depth++
                close -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        error("Unbalanced $open..$close starting at index $openIndex")
    }

    private fun stripCommentsAndStrings(code: String): String {
        val out = StringBuilder(code.length)
        var i = 0
        while (i < code.length) {
            val ch = code[i]
            val next = code.getOrNull(i + 1)
            when {
                ch == '/' && next == '/' -> {
                    while (i < code.length && code[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }
                ch == '/' && next == '*' -> {
                    out.append("  ")
                    i += 2
                    while (i < code.length && !(code[i] == '*' && code.getOrNull(i + 1) == '/')) {
                        out.append(if (code[i] == '\n') '\n' else ' ')
                        i++
                    }
                    if (i < code.length) {
                        out.append("  ")
                        i += 2
                    }
                }
                ch == '"' && next == '"' && code.getOrNull(i + 2) == '"' -> {
                    out.append("   ")
                    i += 3
                    while (i < code.length && !(code[i] == '"' && code.getOrNull(i + 1) == '"' && code.getOrNull(i + 2) == '"')) {
                        out.append(if (code[i] == '\n') '\n' else ' ')
                        i++
                    }
                    if (i < code.length) {
                        out.append("   ")
                        i += 3
                    }
                }
                ch == '"' -> {
                    out.append(' ')
                    i++
                    while (i < code.length && code[i] != '"') {
                        if (code[i] == '\\' && i + 1 < code.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (code[i] == '\n') '\n' else ' ')
                            i++
                        }
                    }
                    if (i < code.length) {
                        out.append(' ')
                        i++
                    }
                }
                ch == '\'' -> {
                    out.append(' ')
                    i++
                    while (i < code.length && code[i] != '\'') {
                        if (code[i] == '\\' && i + 1 < code.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(' ')
                            i++
                        }
                    }
                    if (i < code.length) {
                        out.append(' ')
                        i++
                    }
                }
                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }
}
