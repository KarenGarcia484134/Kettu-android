package sh.kettu.android.ui.requests

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.PendingPermission
import sh.kettu.kit.model.PermissionKind
import sh.kettu.kit.model.PermissionRisk
import sh.kettu.kit.model.ToolEntry
import java.io.File

class RequestCardLayoutTest {

    @Test
    fun `orderPermissionOptions prioritizes preferred or allow-once then secondary allows then destructive rejects`() {
        val options = listOf(
            PendingPermission.Option(id = "deny", name = "Deny", kind = PermissionKind.REJECT_ONCE),
            PendingPermission.Option(id = "always", name = "Always allow bash", kind = PermissionKind.ALLOW_ALWAYS),
            PendingPermission.Option(id = "once", name = "Allow once", kind = PermissionKind.ALLOW_ONCE),
            PendingPermission.Option(id = "never", name = "Always deny", kind = PermissionKind.REJECT_ALWAYS),
        )

        val ordered = orderPermissionOptions(options)
        assertEquals(listOf("once", "always", "deny", "never"), ordered.map { it.option.id })
        assertEquals(
            listOf(
                PermissionActionRole.Primary,
                PermissionActionRole.Secondary,
                PermissionActionRole.Destructive,
                PermissionActionRole.Destructive,
            ),
            ordered.map { it.role },
        )

        val preferred = listOf(
            PendingPermission.Option(id = "once", name = "Allow once", kind = PermissionKind.ALLOW_ONCE),
            PendingPermission.Option(
                id = "session",
                name = "Allow for this session",
                kind = PermissionKind.ALLOW_ALWAYS,
                preferred = true,
            ),
            PendingPermission.Option(id = "deny", name = "Deny", kind = PermissionKind.REJECT_ONCE),
        )
        val orderedPreferred = orderPermissionOptions(preferred)
        assertEquals(listOf("session", "once", "deny"), orderedPreferred.map { it.option.id })
        assertEquals(PermissionActionRole.Primary, orderedPreferred.first().role)
        assertEquals(PermissionActionRole.Secondary, orderedPreferred[1].role)
        assertEquals(PermissionActionRole.Destructive, orderedPreferred[2].role)

        assertEquals(emptyList<OrderedPermissionOption>(), orderPermissionOptions(emptyList()))
    }

    @Test
    fun `orderPermissionOptions removes Always allow and styles Allow once as DestructiveAllow for destructive risk`() {
        val options = listOf(
            PendingPermission.Option(id = "deny", name = "Deny", kind = PermissionKind.REJECT_ONCE),
            PendingPermission.Option(id = "always", name = "Always allow", kind = PermissionKind.ALLOW_ALWAYS, preferred = true),
            PendingPermission.Option(id = "once", name = "Allow once", kind = PermissionKind.ALLOW_ONCE),
        )

        val destructive = orderPermissionOptions(options, risk = PermissionRisk.DESTRUCTIVE)
        assertEquals(listOf("once", "deny"), destructive.map { it.option.id })
        assertEquals(
            listOf(PermissionActionRole.DestructiveAllow, PermissionActionRole.Destructive),
            destructive.map { it.role },
        )

        // Risky and safe keep the existing primary allow + Always allow options.
        val risky = orderPermissionOptions(options, risk = PermissionRisk.RISKY)
        assertEquals(listOf("always", "once", "deny"), risky.map { it.option.id })
        assertEquals(PermissionActionRole.Primary, risky.first().role)
    }

    @Test
    fun `buildPermissionRequestPresentation surfaces command, multi-file paths, and deduplicates repeated fields`() {
        val execTool = ToolEntry(
            id = "t-exec",
            title = "Bash",
            label = "Run shell command",
            toolKind = ToolEntry.Kind.EXECUTE,
            rawInput = "git status --short && ./gradlew :app:testDebugUnitTest",
            description = "Inspect workspace status and run Android unit tests",
        )
        val execPresentation = buildPermissionRequestPresentation(execTool)
        assertEquals("Run command", execPresentation.actionTagKey)
        assertEquals("Run shell command", execPresentation.headline)
        assertEquals("git status --short && ./gradlew :app:testDebugUnitTest", execPresentation.targetText)
        assertEquals("Inspect workspace status and run Android unit tests", execPresentation.reason)

        val editTool = ToolEntry(
            id = "t-edit",
            title = "Edit files",
            toolKind = ToolEntry.Kind.EDIT,
            locations = listOf(
                ToolEntry.Location("app/src/main/kotlin/A.kt"),
                ToolEntry.Location("app/src/main/kotlin/B.kt"),
                ToolEntry.Location("app/src/main/kotlin/A.kt"),
            ),
            description = "Update option cards",
        )
        val editPresentation = buildPermissionRequestPresentation(editTool)
        assertEquals("Edit file", editPresentation.actionTagKey)
        assertEquals("app/src/main/kotlin/A.kt\napp/src/main/kotlin/B.kt", editPresentation.targetText)
        assertEquals("Update option cards", editPresentation.reason)

        // When no rawInput or locations exist and title duplicates headline, omit redundant targetText.
        val minimalTool = ToolEntry(
            id = "t-min",
            title = "Switch permission mode",
            toolKind = ToolEntry.Kind.SWITCH_MODE,
            description = "Switch permission mode",
        )
        val minimalPresentation = buildPermissionRequestPresentation(minimalTool)
        assertEquals("Permission mode", minimalPresentation.actionTagKey)
        assertEquals("Switch permission mode", minimalPresentation.headline)
        assertNull(minimalPresentation.targetText)
        assertNull(minimalPresentation.reason)
    }

    @Test
    fun `every tool kind permission action tag key has a Simplified Chinese translation`() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            for (kind in ToolEntry.Kind.entries) {
                val key = permissionActionTagKey(kind)
                val translated = KettuStrings.t(key)
                assertTrue(
                    translated.isNotBlank() && translated != key,
                    "Expected zh-Hans translation for tool kind $kind key '$key', got '$translated'",
                )
            }
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun `shouldStackActionsVertically stacks long labels, descriptions, or more than two actions`() {
        assertFalse(shouldStackActionsVertically(listOf("Skip", "Next")))
        assertFalse(shouldStackActionsVertically(listOf("Reject", "Allow")))
        assertTrue(shouldStackActionsVertically(listOf("Allow once", "Always allow", "Deny")))
        assertTrue(
            shouldStackActionsVertically(
                listOf("Allow for this session (git status)", "Deny"),
            ),
        )
        assertTrue(
            shouldStackActionsVertically(
                listOf("本次会话始终允许此类操作", "拒绝"),
            ),
        )
        assertTrue(
            shouldStackActionsVertically(
                labels = listOf("Yes", "No"),
                hasDescriptions = true,
            ),
        )
        assertTrue(shouldStackActionsVertically(listOf("Line 1\nLine 2", "No")))
    }

    @Test
    fun `shouldOfferPreviewExpansion detects multiline and long single-line wrapped commands`() {
        assertFalse(shouldOfferPreviewExpansion("ls -la", collapsedMaxLines = 4))
        assertFalse(shouldOfferPreviewExpansion("line1\nline2\nline3", collapsedMaxLines = 4))
        assertTrue(shouldOfferPreviewExpansion("l1\nl2\nl3\nl4\nl5", collapsedMaxLines = 4))

        val longCommand = "git log --pretty=format:'%h %ad | %s%d [%an]' --graph --date=short " +
            "-- app/src/main/kotlin/sh/kettu/android/ui/requests/RequestDockAndCards.kt"
        assertTrue(shouldOfferPreviewExpansion(longCommand, collapsedMaxLines = 3, charsPerLine = 34))

        val longCjk = "这是一个非常长的权限说明文案，在窄屏手机上会自动折成很多行，需要允许用户展开查看完整内容而不被永久截断。"
        assertTrue(shouldOfferPreviewExpansion(longCjk, collapsedMaxLines = 2, charsPerLine = 34))
    }

    @Test
    fun `option card column and segmented layout helpers stack multi-option plan choices on narrow phones`() {
        val planLabels = listOf(
            "方案一：仅修改布局容器并保留现有主题样式",
            "方案二：全宽垂直堆叠卡片并支持长按复制命令",
            "方案三：重做整个底部停靠区并调整交互流程",
        )
        assertEquals(
            1,
            resolveOptionCardColumns(
                labels = planLabels,
                descriptions = listOf(null, null, null),
                availableWidthDp = 390f,
                requestedColumns = 3,
            ),
        )
        assertTrue(shouldStackSegmentedChoices(planLabels, availableWidthDp = 360f))

        // Short two-way labels like Plan / Changes stay horizontal.
        assertFalse(shouldStackSegmentedChoices(listOf("Plan", "Changes"), availableWidthDp = 340f))
        assertEquals(
            2,
            resolveOptionCardColumns(
                labels = listOf("Light", "Dark"),
                descriptions = listOf(null, null),
                availableWidthDp = 400f,
                requestedColumns = 2,
            ),
        )

        // Any option description forces full-width stacked cards even on wider screens.
        assertEquals(
            1,
            resolveOptionCardColumns(
                labels = listOf("Fast", "Safe"),
                descriptions = listOf("Quick edits", "Manual confirmation"),
                availableWidthDp = 600f,
                requestedColumns = 2,
            ),
        )
    }

    @Test
    fun `splitRecommendedOptionLabel handles English and Chinese suffixes`() {
        assertEquals("Auto-accept edits" to true, splitRecommendedOptionLabel("Auto-accept edits (Recommended)"))
        assertEquals("方案二" to true, splitRecommendedOptionLabel("方案二（推荐）"))
        assertEquals("方案三" to true, splitRecommendedOptionLabel("方案三 (推荐)"))
        assertEquals("Manual approval" to false, splitRecommendedOptionLabel("Manual approval"))
    }

    @Test
    fun `approval and option card composables enforce full-width multi-line readability without single-line clipping`() {
        val uiRoot = listOf(
            File("src/main/kotlin/sh/kettu/android/ui"),
            File("app/src/main/kotlin/sh/kettu/android/ui"),
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate Android UI source directory")

        val source = File(uiRoot, "requests/RequestDockAndCards.kt").readText()

        val selectableCardBody = extractFunctionBody(source, "SelectableOptionCard")
        assertTrue(selectableCardBody.contains(".fillMaxWidth()"))
        assertTrue(selectableCardBody.contains("heightIn(min = 44.dp)"))
        assertTrue(selectableCardBody.contains("softWrap = true"))
        assertFalse(selectableCardBody.contains("maxLines = 1"))
        assertFalse(selectableCardBody.contains("TextOverflow.Ellipsis"))

        val permissionButtonBody = extractFunctionBody(source, "PermissionActionCardButton")
        assertTrue(permissionButtonBody.contains(".fillMaxWidth()"))
        assertTrue(permissionButtonBody.contains("heightIn(min = 44.dp)"))
        assertTrue(permissionButtonBody.contains("softWrap = true"))
        assertFalse(permissionButtonBody.contains("maxLines = 1"))
        assertFalse(permissionButtonBody.contains("TextOverflow.Ellipsis"))

        val planApprovalBody = extractFunctionBody(source, "PlanApprovalRequestBody")
        assertTrue(planApprovalBody.contains("SelectableOptionCard("))
        assertFalse(
            planApprovalBody.contains("buildModes.map"),
            "PlanApprovalRequestBody must not cram buildModes into a horizontal KettuSegmentedControl",
        )

        val permissionBody = extractFunctionBody(source, "PermissionRequestBody")
        assertTrue(permissionBody.contains("PermissionActionCardButton("))
        assertTrue(permissionBody.contains("RequestCodePreviewBox("))
    }

    private fun extractFunctionBody(source: String, functionName: String): String {
        val match = Regex("""\bfun\s+$functionName\s*\(""").find(source)
            ?: error("Could not locate function $functionName")
        val openParen = source.indexOf('(', match.range.first)
        val closeParen = findMatching(source, openParen, '(', ')')
        val openBrace = source.indexOf('{', closeParen + 1)
        val closeBrace = findMatching(source, openBrace, '{', '}')
        return source.substring(openBrace + 1, closeBrace)
    }

    private fun findMatching(text: String, openIndex: Int, open: Char, close: Char): Int {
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
        error("Unbalanced $open..$close starting at $openIndex")
    }
}
