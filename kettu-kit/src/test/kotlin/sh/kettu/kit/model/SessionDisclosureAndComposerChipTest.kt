package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SessionDisclosureAndComposerChipTest {

    @Test
    fun `SessionDisclosureStore tracks independent per-ID toggles and clears cleanly`() {
        val store = SessionDisclosureStore()
        assertFalse(store.isEntryExpanded("t1"))
        assertTrue(store.isEntryExpanded("t2", defaultExpanded = true))

        assertTrue(store.toggleEntry("t1"))
        assertTrue(store.isEntryExpanded("t1"))
        assertTrue(store.isEntryExpanded("t2", defaultExpanded = true))

        assertTrue(store.toggleWorkGroup("wg1"))
        assertTrue(store.isWorkGroupExpanded("wg1"))
        assertFalse(store.isWorkGroupExpanded("wg2"))

        assertTrue(store.toggleChangesShowAll("chg1"))
        assertTrue(store.toggleChangesFile("chg1:app/Foo.kt"))
        assertTrue(store.isChangesShowAll("chg1"))
        assertTrue(store.isChangesFileExpanded("chg1:app/Foo.kt"))

        store.clear()
        assertFalse(store.isEntryExpanded("t1"))
        assertFalse(store.isWorkGroupExpanded("wg1"))
        assertFalse(store.isChangesShowAll("chg1"))
        assertFalse(store.isChangesFileExpanded("chg1:app/Foo.kt"))
    }

    @Test
    fun `ComposerChipExtractor extracts deduplicated GitHub PR and issue URLs and removes cleanly`() {
        val draft = "Please review https://github.com/KettuAI/android/pull/142 and " +
            "https://github.com/KettuAI/android/issues/88. Also duplicate " +
            "https://github.com/kettuai/android/pull/142#discussion_r1"
        val chips = ComposerChipExtractor.extractGitHubLinks(draft)
        assertEquals(2, chips.size)
        assertEquals(GitHubReference.Kind.PULL, chips[0].reference.kind)
        assertEquals("#142", chips[0].numberLabel)
        assertEquals(GitHubReference.Kind.ISSUE, chips[1].reference.kind)
        assertEquals("#88", chips[1].numberLabel)

        val removed = ComposerChipExtractor.removeLinkFromDraft(
            "Check https://github.com/KettuAI/android/pull/142 please",
            chips[0].rawUrl,
        )
        assertEquals("Check please", removed)
        assertTrue(ComposerChipExtractor.clampedChipMaxWidthDp(320f) <= 280f)
        assertEquals(120f, ComposerChipExtractor.clampedChipMaxWidthDp(100f))
    }

    @Test
    fun `waitingPermissionCountElsewhere, ComposerTrayFoldPolicy, and ThreadScrollSettlePlan behave deterministically`() {
        assertEquals(3, SessionNavigationHelpers.waitingPermissionCountElsewhere(totalCount = 5, excludedCount = 2))
        assertEquals(0, SessionNavigationHelpers.waitingPermissionCountElsewhere(totalCount = 1, excludedCount = 4))
        assertNull(SessionNavigationHelpers.formatWaitingBadge(0))
        assertEquals("99", SessionNavigationHelpers.formatWaitingBadge(99))
        assertEquals("99+", SessionNavigationHelpers.formatWaitingBadge(100))

        // Docked soft IME folds footer; hardware keyboard (softImeVisible=false) keeps footer visible.
        assertTrue(ComposerTrayFoldPolicy.shouldFoldFooter(softImeVisible = true))
        assertFalse(ComposerTrayFoldPolicy.shouldFoldFooter(softImeVisible = false))

        // Jump-to-bottom settle loop verifies stability across re-measuring tail rows and cancels on drag.
        val notAtBottom = ThreadScrollSettlePlan.TailMetrics(
            totalItemCount = 40,
            lastVisibleIndex = 39,
            lastVisibleEndPx = 1280,
            viewportEndPx = 1200,
        )
        assertEquals(
            ThreadScrollSettlePlan.Action.SCROLL_TO_TAIL,
            ThreadScrollSettlePlan.nextAction(notAtBottom, userDragging = false, pass = 0, consecutiveStablePasses = 0),
        )
        val atBottom = notAtBottom.copy(lastVisibleEndPx = 1202)
        assertEquals(
            ThreadScrollSettlePlan.Action.VERIFY_STABLE,
            ThreadScrollSettlePlan.nextAction(atBottom, userDragging = false, pass = 1, consecutiveStablePasses = 0),
        )
        assertEquals(
            ThreadScrollSettlePlan.Action.DONE,
            ThreadScrollSettlePlan.nextAction(atBottom, userDragging = false, pass = 2, consecutiveStablePasses = 1),
        )
        assertEquals(
            ThreadScrollSettlePlan.Action.CANCELLED,
            ThreadScrollSettlePlan.nextAction(atBottom, userDragging = true, pass = 1, consecutiveStablePasses = 0),
        )
    }
}
