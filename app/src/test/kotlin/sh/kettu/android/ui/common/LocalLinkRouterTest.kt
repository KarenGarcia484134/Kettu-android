package sh.kettu.android.ui.common

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LocalLinkRouterTest {

    @Test
    fun `session thread routes project file URIs and relative paths directly to FileViewer`() {
        val project = "/home/alice/Downloads/kettu-issues"

        assertEquals(
            LinkTapDecision.OpenProjectFile("README.md", null),
            routeLinkTap("file:///home/alice/Downloads/kettu-issues/README.md", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.OpenProjectFile("src/Main.kt", 10),
            routeLinkTap("file:///home/alice/Downloads/kettu-issues/src/Main.kt#L10-L20", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.OpenProjectFile("docs/plan.md", 42),
            routeLinkTap("./docs/plan.md:42", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.OpenProjectFile("docs/README.md", null),
            routeLinkTap("docs/README.md#overview", projectPath = project),
        )
    }

    @Test
    fun `session thread routes image links to in-app viewer and handles video or audio safely`() {
        val project = "/Users/alice/work/shop"

        // In-project image resolves to a normalized project-relative path.
        assertEquals(
            LinkTapDecision.OpenMediaImage(path = "assets/shot.png", title = "shot.png"),
            routeLinkTap("file:///Users/alice/work/shop/assets/shot.png", projectPath = project),
        )
        // Out-of-project image mentioned in the session thread stays openable via media.read.
        assertEquals(
            LinkTapDecision.OpenMediaImage(path = "file:///tmp/shots/qa-1.jpg", title = "qa-1.jpg"),
            routeLinkTap("file:///tmp/shots/qa-1.jpg#L1", projectPath = project),
        )
        // In-project video/audio opens in FileViewer; out-of-project shows clear in-app notice.
        assertEquals(
            LinkTapDecision.OpenProjectFile("demos/run.mp4", null),
            routeLinkTap("demos/run.mp4", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("Can't play this here"),
            routeLinkTap("/tmp/demos/run.mp4", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("Can't play this here"),
            routeLinkTap("/tmp/audio/clip.mp3", projectPath = project),
        )
    }

    @Test
    fun `session thread blocks out-of-project and traversal paths with clear in-app notices`() {
        val project = "/Users/alice/work/shop"

        assertEquals(
            LinkTapDecision.ShowNotice("This file is outside the project."),
            routeLinkTap("file:///etc/passwd", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("This file is outside the project."),
            routeLinkTap("~/secret.md", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("Can't open this file link."),
            routeLinkTap("../../etc/passwd", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("Can't open this file link."),
            routeLinkTap("file://evil.example/share/README.md", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("Can't open this file link."),
            routeLinkTap("file:///Users/alice/work/shop/README.md", projectPath = ""),
        )
    }

    @Test
    fun `only http, https, and mailto URLs prompt external confirmation`() {
        val project = "/Users/alice/work/shop"

        assertEquals(
            LinkTapDecision.ConfirmExternalUrl("https://kettu.sh/docs"),
            routeLinkTap("https://kettu.sh/docs", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ConfirmExternalUrl("http://localhost:8080"),
            routeLinkTap("http://localhost:8080", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ConfirmExternalUrl("mailto:hi@kettu.sh"),
            routeLinkTap("mailto:hi@kettu.sh", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ConfirmExternalUrl("https://kettu.sh"),
            routeLinkTap("https://kettu.sh", projectPath = ""),
        )
        assertEquals(
            LinkTapDecision.Ignore,
            routeLinkTap("#section-1", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.Ignore,
            routeLinkTap("   ", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("Cannot open link"),
            routeLinkTap("javascript:alert(1)", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("Cannot open link"),
            routeLinkTap("intent://scan/#Intent;end", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("Cannot open link"),
            routeLinkTap("vscode://file/tmp/a.kt", projectPath = project),
        )
    }

    @Test
    fun `markdown file preview resolves sibling and parent paths and enforces project boundary on media`() {
        val project = "/Users/alice/work/shop"
        val currentFile = "docs/guide.md"

        assertEquals(
            LinkTapDecision.OpenProjectFile("docs/api.md", 20),
            routeLinkTap(
                rawUrl = "./api.md#L20-L30",
                projectPath = project,
                relativeToFile = currentFile,
                allowOutOfProjectMedia = false,
            ),
        )
        assertEquals(
            LinkTapDecision.OpenProjectFile("README.md", null),
            routeLinkTap(
                rawUrl = "../README.md",
                projectPath = project,
                relativeToFile = currentFile,
                allowOutOfProjectMedia = false,
            ),
        )
        assertEquals(
            LinkTapDecision.OpenMediaImage(path = "docs/images/diagram.png", title = "diagram.png"),
            routeLinkTap(
                rawUrl = "./images/diagram.png",
                projectPath = project,
                relativeToFile = currentFile,
                allowOutOfProjectMedia = false,
            ),
        )
        assertEquals(
            LinkTapDecision.OpenMediaImage(path = "assets/hero.png", title = "hero.png"),
            routeLinkTap(
                rawUrl = "../assets/hero.png",
                projectPath = project,
                relativeToFile = currentFile,
                allowOutOfProjectMedia = false,
            ),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("This file is outside the project."),
            routeLinkTap(
                rawUrl = "file:///tmp/outside.png",
                projectPath = project,
                relativeToFile = currentFile,
                allowOutOfProjectMedia = false,
            ),
        )
        assertEquals(
            LinkTapDecision.ShowNotice("Can't open this file link."),
            routeLinkTap(
                rawUrl = "../../outside.png",
                projectPath = project,
                relativeToFile = currentFile,
                allowOutOfProjectMedia = false,
            ),
        )
    }

    @Test
    fun `routes kettu URIs directly to in-app deep link handling instead of Cannot open link`() {
        val project = "/Users/alice/work/shop"

        assertEquals(
            LinkTapDecision.OpenKettuUri("kettu://artifact/art_01M8YG41KWYR99RSENN8EMKZHW"),
            routeLinkTap("kettu://artifact/art_01M8YG41KWYR99RSENN8EMKZHW", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.OpenKettuUri("kettu://artifact/art_01M8YG41KWYR99RSENN8EMKZHW/page/p1"),
            routeLinkTap(
                rawUrl = "  kettu://artifact/art_01M8YG41KWYR99RSENN8EMKZHW/page/p1  ",
                projectPath = null,
            ),
        )
        assertEquals(
            LinkTapDecision.OpenKettuUri("kettu://unknown/path"),
            routeLinkTap("kettu://unknown/path", projectPath = project),
        )
        assertEquals(
            LinkTapDecision.OpenProjectFile("reports/summary.html", null),
            routeLinkTap("reports/summary.html", projectPath = project),
        )
    }
}
