package sh.kettu.android.ui.projects

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.common.BlockSheetDragNestedScrollConnection
import sh.kettu.android.ui.common.isFolderBrowserUnreadable
import sh.kettu.kit.model.HostFolderPath
import sh.kettu.kit.model.HostFolderPlatform
import sh.kettu.kit.model.PathCompletion

class ProjectFolderBrowserLogicTest {

    @Test
    fun `buildProjectFolderItems filters out files, respects showHidden, sorts case-insensitively, and builds paths`() {
        val completion = PathCompletion(
            folder = "/Users/alice",
            entries = listOf(
                PathCompletion.Entry(name = "notes.txt", kind = "file"),
                PathCompletion.Entry(name = "project", kind = "folder", repo = true),
                PathCompletion.Entry(name = "Applications", kind = "folder", repo = false),
                PathCompletion.Entry(name = ".ssh", kind = "folder", repo = false),
                PathCompletion.Entry(name = ".zshrc", kind = "file"),
            ),
            exact = PathCompletion.Exact(kind = "folder"),
        )

        val visible = buildProjectFolderItems(
            completion = completion,
            showHidden = false,
            platform = HostFolderPlatform.MACOS,
        )
        assertEquals(
            listOf(
                ProjectBrowserFolderEntry(name = "Applications", path = "/Users/alice/Applications", repo = false),
                ProjectBrowserFolderEntry(name = "project", path = "/Users/alice/project", repo = true),
            ),
            visible,
        )

        val withHidden = buildProjectFolderItems(
            completion = completion,
            showHidden = true,
            platform = HostFolderPlatform.MACOS,
        )
        assertEquals(listOf(".ssh", "Applications", "project"), withHidden.map { it.name })
    }

    @Test
    fun `buildProjectFolderItems preserves root separators on POSIX and Windows`() {
        val posixRoot = buildProjectFolderItems(
            completion = PathCompletion(
                folder = "/",
                entries = listOf(PathCompletion.Entry(name = "Users", kind = "folder")),
            ),
            showHidden = false,
            platform = HostFolderPlatform.MACOS,
        )
        assertEquals(listOf("/Users"), posixRoot.map { it.path })

        val winRoot = buildProjectFolderItems(
            completion = PathCompletion(
                folder = """C:\""",
                entries = listOf(PathCompletion.Entry(name = "Projects", kind = "folder")),
            ),
            showHidden = false,
            platform = HostFolderPlatform.WINDOWS,
        )
        assertEquals(listOf("""C:\Projects"""), winRoot.map { it.path })
    }

    @Test
    fun `prefillEditableFolderPath appends trailing separator so search stays inside current folder`() {
        assertEquals("/Users/alice/", prefillEditableFolderPath("/Users/alice", atDrives = false, platform = HostFolderPlatform.MACOS))
        assertEquals("/", prefillEditableFolderPath("/", atDrives = false, platform = HostFolderPlatform.MACOS))
        assertEquals("""C:\Users\alice\""", prefillEditableFolderPath("""C:\Users\alice""", atDrives = false, platform = HostFolderPlatform.WINDOWS))
        assertEquals("""C:\""", prefillEditableFolderPath("""C:\""", atDrives = false, platform = HostFolderPlatform.WINDOWS))
        assertEquals("", prefillEditableFolderPath("drives:", atDrives = true, platform = HostFolderPlatform.WINDOWS))
    }

    @Test
    fun `resolveBrowserFolder uses failed currentDir on load error so Go up steps back one level`() {
        val previous = PathCompletion(folder = "/Users/alice/Projects", exact = PathCompletion.Exact("folder"))
        val failedDir = resolveBrowserFolder(
            completion = previous,
            currentDir = "/Users/alice/Projects/repo",
            atDrives = false,
            hasLoadError = true,
        )
        assertEquals("/Users/alice/Projects/repo", failedDir)
        assertEquals("/Users/alice/Projects", HostFolderPath.parent(failedDir, HostFolderPlatform.MACOS))

        val loadedDir = resolveBrowserFolder(
            completion = previous,
            currentDir = "~/",
            atDrives = false,
            hasLoadError = false,
        )
        assertEquals("/Users/alice/Projects", loadedDir)

        val failedManualQuery = resolveBrowserFolder(
            completion = previous,
            currentDir = "~/",
            atDrives = false,
            hasLoadError = true,
            editingPath = true,
            typedPath = "/Volumes/Work/repo/",
        )
        assertEquals("/Volumes/Work/repo/", failedManualQuery)
        assertEquals("/Volumes/Work", HostFolderPath.parent(failedManualQuery, HostFolderPlatform.MACOS))
    }

    @Test
    fun `isFolderBrowserUnreadable distinguishes non-matching search prefix from unreadable directories`() {
        val unmatchedPrefix = PathCompletion(folder = "/Users/alice", entries = emptyList(), exact = null, error = null)
        assertFalse(
            isFolderBrowserUnreadable(
                completion = unmatchedPrefix,
                lastQueriedRaw = "/Users/alice/zzz",
                atDrives = false,
                editingPath = true,
                platform = HostFolderPlatform.MACOS,
            ),
        )

        val deniedPrefix = PathCompletion(folder = "/Volumes/Blocked", entries = emptyList(), exact = null, error = "denied")
        assertTrue(
            isFolderBrowserUnreadable(
                completion = deniedPrefix,
                lastQueriedRaw = "/Volumes/Blocked/foo",
                atDrives = false,
                editingPath = true,
                platform = HostFolderPlatform.MACOS,
            ),
        )

        val legacyUnreadableListing = PathCompletion(folder = "/Volumes/Missing", entries = emptyList(), exact = null, error = null)
        assertTrue(
            isFolderBrowserUnreadable(
                completion = legacyUnreadableListing,
                lastQueriedRaw = "/Volumes/Missing/",
                atDrives = false,
                editingPath = true,
                platform = HostFolderPlatform.MACOS,
            ),
        )
        assertTrue(
            isFolderBrowserUnreadable(
                completion = legacyUnreadableListing,
                lastQueriedRaw = "/Volumes/Missing/",
                atDrives = false,
                editingPath = false,
                platform = HostFolderPlatform.MACOS,
            ),
        )
    }

    @Test
    fun `BlockSheetDragNestedScrollConnection absorbs downward drag and fling while preserving upward bottom overscroll`() = runTest {
        assertEquals(
            Offset.Zero,
            BlockSheetDragNestedScrollConnection.onPreScroll(
                available = Offset(12f, 48f),
                source = NestedScrollSource.UserInput,
            ),
        )
        assertEquals(
            Velocity.Zero,
            BlockSheetDragNestedScrollConnection.onPreFling(available = Velocity(100f, 1800f)),
        )
        // Downward pull at top edge is absorbed so the sheet never drags or closes.
        assertEquals(
            Offset(0f, 64f),
            BlockSheetDragNestedScrollConnection.onPostScroll(
                consumed = Offset(0f, 10f),
                available = Offset(12f, 64f),
                source = NestedScrollSource.UserInput,
            ),
        )
        // Upward pull at bottom edge passes through so Android stretch overscroll remains intact.
        assertEquals(
            Offset.Zero,
            BlockSheetDragNestedScrollConnection.onPostScroll(
                consumed = Offset.Zero,
                available = Offset(-5f, -32f),
                source = NestedScrollSource.UserInput,
            ),
        )
        assertEquals(
            Velocity(0f, 2400f),
            BlockSheetDragNestedScrollConnection.onPostFling(
                consumed = Velocity(0f, 300f),
                available = Velocity(150f, 2400f),
            ),
        )
        assertEquals(
            Velocity.Zero,
            BlockSheetDragNestedScrollConnection.onPostFling(
                consumed = Velocity.Zero,
                available = Velocity(0f, -1800f),
            ),
        )
    }
}
