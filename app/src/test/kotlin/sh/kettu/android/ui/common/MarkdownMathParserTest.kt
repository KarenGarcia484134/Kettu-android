package sh.kettu.android.ui.common

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit tests for block-level and inline Markdown maths parsing (`$$...$$` and currency-safe
 * `$...$`), code span/fence exclusion, display maths boundaries, error source splitting, and
 * inline baseline alignment math.
 */
class MarkdownMathParserTest {

    @Test
    fun `parses inline double-dollar maths inside prose`() {
        val nodes = parseInlineMarkdown("The circle equation is \$\$x^2 + y^2 = r^2\$\$ in 2D.")
        assertEquals(
            listOf(
                InlineMdNode.Text("The circle equation is "),
                InlineMdNode.Math("x^2 + y^2 = r^2"),
                InlineMdNode.Text(" in 2D."),
            ),
            nodes,
        )
    }

    @Test
    fun `parses multiple inline double-dollar formulas on the same line`() {
        val line = "\$\$x^2\$\$ and \$\$y^2\$\$ yield \$\$x^2 + y^2\$\$"
        val blocks = parseMarkdownBlocks(line)
        assertEquals(listOf(MdBlock.Paragraph(line)), blocks)

        val nodes = parseInlineMarkdown(line)
        assertEquals(
            listOf(
                InlineMdNode.Math("x^2"),
                InlineMdNode.Text(" and "),
                InlineMdNode.Math("y^2"),
                InlineMdNode.Text(" yield "),
                InlineMdNode.Math("x^2 + y^2"),
            ),
            nodes,
        )
    }

    @Test
    fun `keeps line starting with inline double-dollar maths in paragraph instead of swallowing lines`() {
        val md = listOf(
            "\$\$x^2 + y^2\$\$ is the squared radius.",
            "Next line continues the paragraph.",
        ).joinToString("\n")
        val blocks = parseMarkdownBlocks(md)
        assertEquals(1, blocks.size)
        val paragraph = blocks.single() as MdBlock.Paragraph
        assertEquals(md, paragraph.text)

        val inline = parseInlineMarkdown(paragraph.text)
        assertEquals(InlineMdNode.Math("x^2 + y^2"), inline.first())
    }

    @Test
    fun `parses standalone single-line and multi-line double-dollar display blocks`() {
        val md = listOf(
            "Intro paragraph with \$\$a + b\$\$ inline.",
            "",
            "\$\$ E = mc^2 \$\$",
            "",
            "\$\$",
            "\\int_0^\\infty e^{-x^2}\\,dx = \\frac{\\sqrt{\\pi}}{2}",
            "\$\$",
            "",
            "Outro.",
        ).joinToString("\n")

        val blocks = parseMarkdownBlocks(md)
        assertEquals(
            listOf(
                MdBlock.Paragraph("Intro paragraph with \$\$a + b\$\$ inline."),
                MdBlock.MathBlock("E = mc^2"),
                MdBlock.MathBlock("\\int_0^\\infty e^{-x^2}\\,dx = \\frac{\\sqrt{\\pi}}{2}"),
                MdBlock.Paragraph("Outro."),
            ),
            blocks,
        )
    }

    @Test
    fun `keeps unclosed multi-line display maths as plain text while streaming`() {
        val streaming = "Before\n\$\$\n\\sum_{i=1}^n i"
        val blocks = parseMarkdownBlocks(streaming)
        assertTrue(blocks.none { it is MdBlock.MathBlock })
    }

    @Test
    fun `skips double-dollar and single-dollar maths inside fenced code blocks`() {
        val md = listOf(
            "```tex",
            "\$\$x^2 + y^2\$\$",
            "\$a + b\$",
            "```",
            "",
            "~~~bash",
            "echo \$\$",
            "echo \"\$10 and \$20\"",
            "~~~",
        ).joinToString("\n")

        val blocks = parseMarkdownBlocks(md)
        assertEquals(
            listOf(
                MdBlock.CodeBlock("tex", "\$\$x^2 + y^2\$\$\n\$a + b\$"),
                MdBlock.CodeBlock("bash", "echo \$\$\necho \"\$10 and \$20\""),
            ),
            blocks,
        )
    }

    @Test
    fun `parses table cells containing inline double-dollar and single-dollar maths`() {
        val md = listOf(
            "| Term | Value |",
            "| --- | --- |",
            "| \$\$x^2\$\$ | \$y + 1\$ |",
            "| Price | \$10 |",
        ).joinToString("\n")

        val blocks = parseMarkdownBlocks(md)
        assertEquals(1, blocks.size)
        val table = blocks.single() as MdBlock.Table
        assertEquals(listOf(InlineMdNode.Math("x^2")), parseInlineMarkdown(table.rows[0][0]))
        assertEquals(listOf(InlineMdNode.Math("y + 1")), parseInlineMarkdown(table.rows[0][1]))
        assertEquals(listOf(InlineMdNode.Text("\$10")), parseInlineMarkdown(table.rows[1][1]))
    }

    @Test
    fun `skips double-dollar and single-dollar maths inside inline code spans`() {
        val nodes = parseInlineMarkdown(
            "Use `\$\$x^2\$\$` or `` `\$y\$` `` for raw syntax, but render \$\$z^2\$\$ and \$w\$.",
        )
        assertEquals(
            listOf(
                InlineMdNode.Text("Use "),
                InlineMdNode.Code("\$\$x^2\$\$"),
                InlineMdNode.Text(" or "),
                InlineMdNode.Code("`\$y\$`"),
                InlineMdNode.Text(" for raw syntax, but render "),
                InlineMdNode.Math("z^2"),
                InlineMdNode.Text(" and "),
                InlineMdNode.Math("w"),
                InlineMdNode.Text("."),
            ),
            nodes,
        )
    }

    @Test
    fun `parses currency-safe single-dollar inline maths including CJK text`() {
        assertEquals(
            listOf(
                InlineMdNode.Text("where "),
                InlineMdNode.Math("f(x)"),
                InlineMdNode.Text(" is smooth"),
            ),
            parseInlineMarkdown("where \$f(x)\$ is smooth"),
        )
        assertEquals(
            listOf(
                InlineMdNode.Text("设函数"),
                InlineMdNode.Math("f(x)"),
                InlineMdNode.Text("在点"),
                InlineMdNode.Math("x_0"),
                InlineMdNode.Text("处有"),
                InlineMdNode.Math("n"),
                InlineMdNode.Text("阶导数"),
            ),
            parseInlineMarkdown("设函数\$f(x)\$在点\$x_0\$处有\$n\$阶导数"),
        )
    }

    @Test
    fun `keeps currency prices and standalone dollar signs as plain text`() {
        val cases = listOf(
            "It costs \$10 and \$20.",
            "\$5 to \$10",
            "It costs \$660.",
            "costs \$5, or \$8 with tax",
            "\$ x\$ and \$x \$",
            "\$x\$5",
            "from \$5/\$10 a month",
            "Price range \$10-\$20",
            "Empty \$\$\$\$ and \$\$   \$\$ stay raw",
            "Unclosed \$\$x^2 stays raw",
        )
        for (sample in cases) {
            val nodes = parseInlineMarkdown(sample)
            assertTrue(
                nodes.none { it is InlineMdNode.Math },
                "Expected no maths nodes for: $sample, but got $nodes",
            )
        }
    }

    @Test
    fun `does not cross code span when currency precedes code variable`() {
        val nodes = parseInlineMarkdown("costs \$5. Use `\$HOME` here")
        assertEquals(
            listOf(
                InlineMdNode.Text("costs \$5. Use "),
                InlineMdNode.Code("\$HOME"),
                InlineMdNode.Text(" here"),
            ),
            nodes,
        )
    }

    @Test
    fun `keeps escaped dollars literal while still parsing subsequent maths`() {
        assertEquals(
            listOf(InlineMdNode.Text("\$x\$")),
            parseInlineMarkdown("\\\$x\\\$"),
        )
        assertEquals(
            listOf(
                InlineMdNode.Text("\$5 and "),
                InlineMdNode.Math("y"),
            ),
            parseInlineMarkdown("\\\$5 and \$y\$"),
        )
        assertEquals(
            listOf(InlineMdNode.Math("\\\$5 + \\\$10")),
            parseInlineMarkdown("\$\$\\\$5 + \\\$10\$\$"),
        )
    }

    @Test
    fun `preserves operators inside inline maths and parses maths inside bold`() {
        assertEquals(
            listOf(InlineMdNode.Math("a * b ** c ~ d")),
            parseInlineMarkdown("\$\$a * b ** c ~ d\$\$"),
        )
        assertEquals(
            listOf(
                InlineMdNode.Bold(
                    listOf(
                        InlineMdNode.Text("Result: "),
                        InlineMdNode.Math("x^2 + 1"),
                    ),
                ),
            ),
            parseInlineMarkdown("**Result: \$\$x^2 + 1\$\$**"),
        )
    }

    @Test
    fun `recognizes display math helpers and escapes accurately`() {
        assertTrue(isSingleLineDisplayMath("\$\$a + b\$\$"))
        assertFalse(isSingleLineDisplayMath("\$\$a\$\$ and \$\$b\$\$"))
        assertFalse(isSingleLineDisplayMath("\$\$   \$\$"))
        assertFalse(isSingleLineDisplayMath("\$\$a + \\\$\$"))
        assertTrue(isSingleLineDisplayMath("\$\$a + \\\$\$\$"))
    }

    @Test
    fun `splits failed math source at KaTeX error index`() {
        assertEquals("\\frac{1}" to "\\invalid", splitMathErrorSource("\\frac{1}\\invalid", 8))
        assertEquals("" to "bad", splitMathErrorSource("bad", 99))
        assertEquals("" to "", splitMathErrorSource("", 0))
    }

    @Test
    fun `computes bounded baseline shift for inline maths`() {
        // Formula with tall superscript (large baseline relative to height) shifts upward (negative).
        val supShift = computeInlineMathVerticalShiftDp(heightDp = 22f, baselineDp = 19f, fontSizeDp = 15.5f)
        assertTrue(supShift < 0f, "Expected upward shift for superscript formula, got $supShift")

        // Formula with deep subscript (smaller baseline relative to height) shifts downward (positive).
        val subShift = computeInlineMathVerticalShiftDp(heightDp = 22f, baselineDp = 12f, fontSizeDp = 15.5f)
        assertTrue(subShift > 0f, "Expected downward shift for subscript formula, got $subShift")

        // Degenerate dimensions yield zero shift.
        assertEquals(0f, computeInlineMathVerticalShiftDp(0f, 0f, 15.5f))
    }

    @Test
    fun `incremental markdown parser matches full parse at every streaming chunk and caches stable prefix`() {
        val full = listOf(
            "# Streaming Report",
            "",
            "First paragraph with inline `code` and \$x^2\$ math.",
            "",
            "> Quoted line 1",
            "> Quoted line 2",
            "",
            "- Item one",
            "- Item two",
            "",
            "| Col A | Col B |",
            "| --- | --- |",
            "| 1 | 2 |",
            "",
            "```kotlin",
            "val x = 1",
            "",
            "println(x)",
            "```",
            "",
            "\$\$",
            "a = 1",
            "",
            "b = 2",
            "\$\$",
            "",
            "---",
            "",
            "Final paragraph that keeps growing token by token.",
        ).joinToString("\n")

        val parser = IncrementalMarkdownParser()
        var pos = 0
        var step = 0
        while (pos < full.length) {
            val chunkSize = 3 + (step % 5)
            pos = (pos + chunkSize).coerceAtMost(full.length)
            val prefix = full.substring(0, pos)
            val actual = parser.parse(prefix)
            val expected = parseMarkdownBlocks(prefix)
            assertEquals(expected, actual, "流式前缀长度 $pos 处增量解析结果与全量解析不一致")
            step++
        }

        // 最后一段追加时只应解析末尾很小一段，而不是重扫整篇文档
        assertTrue(
            parser.lastParsedTailLength < full.length / 4,
            "期望只重解析尾部片段，实际扫描长度=${parser.lastParsedTailLength}，全文=${full.length}",
        )

        // 相同文本再次解析直接命中缓存
        assertEquals(parseMarkdownBlocks(full), parser.parse(full))
        assertEquals(0, parser.lastParsedTailLength)

        // 切换为非前缀文本时自动清空前缀缓存并准确解析新内容
        val replaced = "## Replaced\r\n\r\nNew body"
        assertEquals(parseMarkdownBlocks(replaced), parser.parse(replaced))
    }

    @Test
    fun `parses local file links with angle brackets, balanced parentheses, and optional titles`() {
        assertEquals(
            listOf(
                InlineMdNode.Text("See "),
                InlineMdNode.Link("README.md", "file:///home/alice/My Notes/README.md"),
                InlineMdNode.Text(" and "),
                InlineMdNode.Link("helper", "src/foo(1).kt#L10-L20"),
                InlineMdNode.Text(" plus "),
                InlineMdNode.Link("Kettu", "https://kettu.sh"),
            ),
            parseInlineMarkdown(
                "See [README.md](<file:///home/alice/My Notes/README.md>) and " +
                    "[helper](src/foo(1).kt#L10-L20) plus [Kettu](https://kettu.sh \"Kettu Home\")",
            ),
        )
    }

    @Test
    fun `parses bare and markdown kettu links and trims trailing prose punctuation`() {
        val url = "kettu://artifact/art_01M8YG41KWYR99RSENN8EMKZHW"

        assertEquals(
            listOf(
                InlineMdNode.Text("Open "),
                InlineMdNode.Link(url, url),
                InlineMdNode.Text("."),
            ),
            parseInlineMarkdown("Open $url."),
        )
        assertEquals(
            listOf(
                InlineMdNode.Text("查看"),
                InlineMdNode.Link(url, url),
                InlineMdNode.Text("，非常清晰。"),
            ),
            parseInlineMarkdown("查看$url，非常清晰。"),
        )
        assertEquals(
            listOf(
                InlineMdNode.Text("Report: "),
                InlineMdNode.Link("Q4 Deck", "$url/slide/2-summary"),
            ),
            parseInlineMarkdown("Report: [Q4 Deck]($url/slide/2-summary)"),
        )
        // Bare scheme with no host/path stays plain text, and links inside inline code stay code.
        assertEquals(
            listOf(InlineMdNode.Text("Empty kettu:// stays text")),
            parseInlineMarkdown("Empty kettu:// stays text"),
        )
        assertEquals(
            listOf(InlineMdNode.Code(url)),
            parseInlineMarkdown("`$url`"),
        )
    }

    @Test
    fun `extracts clickable kettu and web links from plain user chat messages without parsing markdown emphasis`() {
        val artUrl = "kettu://artifact/art_01M8YG41KWYR99RSENN8EMKZHW"
        assertEquals(
            listOf(
                InlineMdNode.Text("**raw** "),
                InlineMdNode.Link(artUrl, artUrl),
                InlineMdNode.Text(" and "),
                InlineMdNode.Link("View", artUrl),
                InlineMdNode.Text(" (\$10)"),
            ),
            parsePlainTextLinks("**raw** $artUrl and [View]($artUrl) (\$10)"),
        )
    }
}
