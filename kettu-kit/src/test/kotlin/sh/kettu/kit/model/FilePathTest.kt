package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FilePathTest {

    @Test
    fun `joins project root and relative apk filename into absolute POSIX path`() {
        assertEquals(
            "/Users/alice/project/kettu/Kettu-quosparr.apk",
            FilePath.absolutePath("/Users/alice/project/kettu", "Kettu-quosparr.apk"),
        )
        assertEquals(
            "/Users/alice/project/kettu/Kettu-quosparr.apk",
            FilePath.absolutePath("/Users/alice/project/kettu/", "Kettu-quosparr.apk"),
        )
        assertEquals(
            "/Users/alice/project/kettu/build/outputs/apk/release/app-release.apk",
            FilePath.absolutePath("/Users/alice/project/kettu", "build/outputs/apk/release/app-release.apk"),
        )
    }

    @Test
    fun `joins project root and relative path using Windows separator for Windows projects`() {
        assertEquals(
            """C:\Users\alice\project\kettu\Kettu-quosparr.apk""",
            FilePath.absolutePath("""C:\Users\alice\project\kettu""", "Kettu-quosparr.apk"),
        )
        assertEquals(
            """C:\Users\alice\project\kettu\dist\app.apk""",
            FilePath.absolutePath("""C:\Users\alice\project\kettu\""", "dist/app.apk"),
        )
    }

    @Test
    fun `preserves already absolute file paths verbatim`() {
        assertEquals(
            "/tmp/Kettu-quosparr.apk",
            FilePath.absolutePath("/Users/alice/project/kettu", "/tmp/Kettu-quosparr.apk"),
        )
        assertEquals(
            """D:\builds\Kettu-quosparr.apk""",
            FilePath.absolutePath("""C:\Users\alice\project\kettu""", """D:\builds\Kettu-quosparr.apk"""),
        )
        assertEquals(
            """\\server\share\Kettu-quosparr.apk""",
            FilePath.absolutePath("""C:\Users\alice\project\kettu""", """\\server\share\Kettu-quosparr.apk"""),
        )
    }

    @Test
    fun `preserves leading spaces, literal backslashes, and colon directories in POSIX paths`() {
        assertEquals(
            "/Users/alice/project/ app.apk",
            FilePath.absolutePath("/Users/alice/project", " app.apk"),
        )
        assertEquals(
            """/tmp/a\b/Kettu-quosparr.apk""",
            FilePath.absolutePath("""/tmp/a\b""", "Kettu-quosparr.apk"),
        )
        assertEquals(
            "/tmp/project/C:/app.apk",
            FilePath.absolutePath("/tmp/project", "C:/app.apk"),
        )
    }
}
