package sh.kettu.android.ui.files

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.theme.LightKettuColors

class FilePreviewSupportTest {

    @Test
    fun `detects markdown, html, htm, and svg preview kinds case-insensitively`() {
        assertEquals(FilePreviewKind.MARKDOWN, filePreviewKind("README.md"))
        assertEquals(FilePreviewKind.MARKDOWN, filePreviewKind("docs/guide.MDX"))
        assertEquals(FilePreviewKind.HTML, filePreviewKind("reports/q4/index.html"))
        assertEquals(FilePreviewKind.HTML, filePreviewKind("demo/PAGE.HTM"))
        assertEquals(FilePreviewKind.SVG, filePreviewKind("assets/diagram.svg"))
        assertNull(filePreviewKind("src/Main.kt"))
        assertNull(filePreviewKind("reports/data.json"))
        assertNull(filePreviewKind("html"))
    }

    @Test
    fun `persists preview preference per kind with preview enabled by default`() {
        val map = HashMap<String, Boolean>()
        val backend = object : FilePreviewPreferencesBackend {
            override fun readBoolean(key: String, defaultValue: Boolean): Boolean = map[key] ?: defaultValue
            override fun writeBoolean(key: String, value: Boolean) {
                map[key] = value
            }
        }
        val firstSession = FilePreviewPreferencesStore(backend)
        assertTrue(firstSession.preferPreview(FilePreviewKind.HTML))
        assertTrue(firstSession.preferPreview(FilePreviewKind.MARKDOWN))
        assertTrue(firstSession.preferPreview(FilePreviewKind.SVG))

        firstSession.setPreferPreview(FilePreviewKind.HTML, false)

        // Simulating app restart with a fresh store instance backed by the same storage.
        val afterRestart = FilePreviewPreferencesStore(backend)
        assertFalse(afterRestart.preferPreview(FilePreviewKind.HTML))
        assertTrue(afterRestart.preferPreview(FilePreviewKind.MARKDOWN))

        afterRestart.setPreferPreview(FilePreviewKind.HTML, true)
        assertTrue(FilePreviewPreferencesStore(backend).preferPreview(FilePreviewKind.HTML))
    }

    @Test
    fun `allows same-directory css, js, image assets and data or blob URLs while blocking external and file URLs`() {
        val entry = "reports/q4/index.html"
        val base = buildFilePreviewBaseUrl(entry)
        assertEquals("https://kettu-file-preview.local/_kettu_file/reports/q4/index.html", base)

        assertEquals(
            PreviewSubresourceDecision.ServeProjectFile("reports/q4/style.css", "text/css", isMedia = false),
            classifyPreviewSubresource(entry, "https://kettu-file-preview.local/_kettu_file/reports/q4/style.css"),
        )
        assertEquals(
            PreviewSubresourceDecision.ServeProjectFile("reports/q4/js/chart.js", "text/javascript", isMedia = false),
            classifyPreviewSubresource(entry, "https://kettu-file-preview.local/_kettu_file/reports/q4/js/chart.js?v=2"),
        )
        assertEquals(
            PreviewSubresourceDecision.ServeProjectFile("reports/q4/img/hero banner.png", "image/png", isMedia = true),
            classifyPreviewSubresource(entry, "https://kettu-file-preview.local/_kettu_file/reports/q4/img/hero%20banner.png"),
        )
        assertEquals(
            PreviewSubresourceDecision.ServeProjectFile("reports/q4/icon.svg", "image/svg+xml", isMedia = false),
            classifyPreviewSubresource(entry, "https://kettu-file-preview.local/_kettu_file/reports/q4/icon.svg"),
        )

        assertEquals(
            PreviewSubresourceDecision.PassThrough,
            classifyPreviewSubresource(entry, "data:image/png;base64,AAAA"),
        )
        assertEquals(
            PreviewSubresourceDecision.PassThrough,
            classifyPreviewSubresource(entry, "blob:https://kettu-file-preview.local/abc-123"),
        )
        assertEquals(
            PreviewSubresourceDecision.PassThrough,
            classifyPreviewSubresource(entry, "about:blank"),
        )

        // External network, file://, content://, parent directory escapes, and non-asset files must be blocked.
        val blockedUrls = listOf(
            "https://cdn.example.com/app.js",
            "http://localhost:8080/style.css",
            "file:///etc/passwd",
            "file:///Users/alice/work/reports/q4/style.css",
            "content://com.android.providers/file",
            "https://kettu-file-preview.local/_kettu_file/reports/other.css",
            "https://kettu-file-preview.local/_kettu_file/reports/q4/../secret.js",
            "https://kettu-file-preview.local/_kettu_file/reports/q4/..%2Fsecret.js",
            "https://kettu-file-preview.local/_kettu_file/reports/q4/.env",
            "https://kettu-file-preview.local/_kettu_file/reports/q4/source.kt",
            "https://kettu-file-preview.local:8443/_kettu_file/reports/q4/style.css",
            "https://kettu-file-preview.local/etc/passwd",
        )
        for (url in blockedUrls) {
            assertEquals(
                PreviewSubresourceDecision.Block,
                classifyPreviewSubresource(entry, url),
                "Expected subresource to be blocked: $url",
            )
        }
    }

    @Test
    fun `classifies top-level preview links safely across anchors, relative files, kettu URIs, and external links`() {
        val entry = "reports/index.html"

        assertEquals(
            PreviewNavigationDecision.AllowInPageAnchor,
            classifyPreviewNavigation(entry, "https://kettu-file-preview.local/_kettu_file/reports/index.html#summary"),
        )
        assertEquals(
            PreviewNavigationDecision.OpenProjectFile("reports/detail.html"),
            classifyPreviewNavigation(entry, "https://kettu-file-preview.local/_kettu_file/reports/detail.html"),
        )
        assertEquals(
            PreviewNavigationDecision.OpenKettuUri("kettu://artifact/art_01M8YG41KWYR99RSENN8EMKZHW"),
            classifyPreviewNavigation(entry, "kettu://artifact/art_01M8YG41KWYR99RSENN8EMKZHW"),
        )
        assertEquals(
            PreviewNavigationDecision.ConfirmExternalUrl("https://kettu.sh/docs"),
            classifyPreviewNavigation(entry, "https://kettu.sh/docs"),
        )
        assertEquals(
            PreviewNavigationDecision.Block,
            classifyPreviewNavigation(entry, "file:///etc/passwd"),
        )
        assertEquals(
            PreviewNavigationDecision.Block,
            classifyPreviewNavigation(entry, "javascript:alert(1)"),
        )
        assertEquals(
            PreviewNavigationDecision.Block,
            classifyPreviewNavigation(entry, "https://kettu-file-preview.local/outside"),
        )
    }

    @Test
    fun `injects strict CSP into HTML and disables scripts in SVG wrapper`() {
        val withHead = buildSandboxedHtmlPreviewDocument("<!doctype html><html><head><title>Hi</title></head><body>OK</body></html>")
        assertTrue(withHead.contains(FILE_PREVIEW_HTML_CSP))
        assertTrue(withHead.contains("""name="viewport""""))

        val withOwnViewport = buildSandboxedHtmlPreviewDocument(
            """<html><head><meta name="viewport" content="width=800"></head><body>Wide</body></html>""",
        )
        assertTrue(withOwnViewport.contains(FILE_PREVIEW_HTML_CSP))
        assertEquals(1, Regex("""name\s*=\s*["']viewport["']""").findAll(withOwnViewport).count())

        val fragment = buildSandboxedHtmlPreviewDocument("<h1>Hello</h1>")
        assertTrue(fragment.contains(FILE_PREVIEW_HTML_CSP))
        assertTrue(fragment.contains("<h1>Hello</h1>"))

        val svgDoc = buildSandboxedSvgPreviewDocument(
            rawSvg = """<svg viewBox="0 0 10 10"><circle cx="5" cy="5" r="4"/></svg>""",
            useLightPaper = true,
            colors = LightKettuColors,
        )
        assertTrue(svgDoc.contains("script-src 'none'"))
        assertTrue(svgDoc.contains("background: #FFFFFF"))
    }
}
