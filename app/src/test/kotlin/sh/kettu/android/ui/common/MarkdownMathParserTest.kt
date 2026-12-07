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

    @Test
    fun `parses backslash parens and brackets inline including screenshot bold list and table`() {
        val boldItem = "**二阶行列式因子 \\(D_2\\)** 取整个矩阵的行列式"
        assertEquals(
            listOf(
                InlineMdNode.Bold(
                    listOf(
                        InlineMdNode.Text("二阶行列式因子 "),
                        InlineMdNode.Math("D_2"),
                    ),
                ),
                InlineMdNode.Text(" 取整个矩阵的行列式"),
            ),
            parseInlineMarkdown(boldItem),
        )

        val paragraph = "把最高次项的系数化为 \\(1\\)。公因式只有非零常数时，\\(D_1\\) 就写成 \\(1\\)。"
        assertEquals(
            listOf(
                InlineMdNode.Text("把最高次项的系数化为 "),
                InlineMdNode.Math("1"),
                InlineMdNode.Text("。公因式只有非零常数时，"),
                InlineMdNode.Math("D_1"),
                InlineMdNode.Text(" 就写成 "),
                InlineMdNode.Math("1"),
                InlineMdNode.Text("。"),
            ),
            parseInlineMarkdown(paragraph),
        )

        val tableMd = listOf(
            "| 矩阵 | \\(D_1\\) | \\(D_2\\) |",
            "| --- | --- | --- |",
            "| \\(\\lambda I-M\\) | \\(1\\) | \\((\\lambda - 2)^2\\) |",
            "| \\(\\lambda I-D\\) | \\(\\lambda - 2\\) | \\((\\lambda - 2)^2\\) |",
        ).joinToString("\n")
        val blocks = parseMarkdownBlocks(tableMd)
        assertEquals(1, blocks.size)
        val table = blocks.single() as MdBlock.Table
        assertEquals(listOf(InlineMdNode.Math("D_1")), parseInlineMarkdown(table.headers[1]))
        assertEquals(listOf(InlineMdNode.Math("D_2")), parseInlineMarkdown(table.headers[2]))
        assertEquals(listOf(InlineMdNode.Math("\\lambda I-M")), parseInlineMarkdown(table.rows[0][0]))
        assertEquals(listOf(InlineMdNode.Math("1")), parseInlineMarkdown(table.rows[0][1]))
        assertEquals(listOf(InlineMdNode.Math("(\\lambda - 2)^2")), parseInlineMarkdown(table.rows[0][2]))
        assertEquals(listOf(InlineMdNode.Math("\\lambda - 2")), parseInlineMarkdown(table.rows[1][1]))
    }

    @Test
    fun `parses inline and display bracket maths and protects escapes and code`() {
        val inlineBrackets = "行内 \\[a + b\\] 与 \\[c + d\\] 都在同一行。"
        val inlineBlocks = parseMarkdownBlocks(inlineBrackets)
        assertEquals(listOf(MdBlock.Paragraph(inlineBrackets)), inlineBlocks)
        assertEquals(
            listOf(
                InlineMdNode.Text("行内 "),
                InlineMdNode.Math("a + b"),
                InlineMdNode.Text(" 与 "),
                InlineMdNode.Math("c + d"),
                InlineMdNode.Text(" 都在同一行。"),
            ),
            parseInlineMarkdown(inlineBrackets),
        )

        val displayMd = listOf(
            "推导：",
            "\\[ \\det(\\lambda I - M) = (\\lambda - 2)^2 \\]",
            "",
            "\\[",
            "A = \\begin{pmatrix} 2 & 1 \\\\ 0 & 2 \\end{pmatrix}",
            "\\]",
            "",
            "```tex",
            "\\[",
            "stay code",
            "\\]",
            "```",
        ).joinToString("\n")
        assertEquals(
            listOf(
                MdBlock.Paragraph("推导："),
                MdBlock.MathBlock("\\det(\\lambda I - M) = (\\lambda - 2)^2"),
                MdBlock.MathBlock("A = \\begin{pmatrix} 2 & 1 \\\\ 0 & 2 \\end{pmatrix}"),
                MdBlock.CodeBlock("tex", "\\[\nstay code\n\\]"),
            ),
            parseMarkdownBlocks(displayMd),
        )

        // 转义反斜杠与行内代码内的公式标记保持原文。
        val escaped = parseInlineMarkdown("代码 `\\(x\\)` 与转义 \\\\(y\\) 以及 \\\\[z\\\\] 和 \\\\\$w\$")
        assertEquals(
            listOf(
                InlineMdNode.Text("代码 "),
                InlineMdNode.Code("\\(x\\)"),
                InlineMdNode.Text(" 与转义 \\\\(y\\) 以及 \\\\[z\\\\] 和 \\\\"),
                InlineMdNode.Math("w"),
            ),
            escaped,
        )

        // 粗体与删除线内部包含 `*` / `~` 运算符的单 `$` 与 `\(...\)` 公式不会被截断。
        assertEquals(
            listOf(
                InlineMdNode.Bold(
                    listOf(
                        InlineMdNode.Text("乘法 "),
                        InlineMdNode.Math("a ** b"),
                        InlineMdNode.Text(" 与 "),
                        InlineMdNode.Math("c ** d"),
                    ),
                ),
            ),
            parseInlineMarkdown("**乘法 \$a ** b\$ 与 \\(c ** d\\)**"),
        )
    }

    @Test
    fun `incremental parser stays consistent across streaming bracket display and inline math`() {
        val full = listOf(
            "前面段落",
            "\\[",
            "x = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}",
            "\\]",
            "",
            "\\[a\\] and \\[b\\] stay inline.",
            "",
            "\\[ E = mc^2 \\]",
            "",
            "结尾段落。",
        ).joinToString("\n")

        val parser = IncrementalMarkdownParser()
        var pos = 0
        while (pos < full.length) {
            pos = (pos + 2).coerceAtMost(full.length)
            val prefix = full.substring(0, pos)
            assertEquals(
                parseMarkdownBlocks(prefix),
                parser.parse(prefix),
                "流式前缀长度 $pos 处增量解析结果与全量解析不一致",
            )
        }
    }

    @Test
    fun `parses italic bold-italic underscore protection and math code inside emphasis`() {
        assertEquals(
            listOf(
                InlineMdNode.Text("支持 "),
                InlineMdNode.Italic(listOf(InlineMdNode.Text("星号斜体"))),
                InlineMdNode.Text("、"),
                InlineMdNode.Italic(listOf(InlineMdNode.Text("下划线斜体"))),
                InlineMdNode.Text("、"),
                InlineMdNode.Bold(listOf(InlineMdNode.Text("双下划线粗体"))),
                InlineMdNode.Text(" 与 "),
                InlineMdNode.Bold(listOf(InlineMdNode.Italic(listOf(InlineMdNode.Text("粗斜体"))))),
                InlineMdNode.Text("。"),
            ),
            parseInlineMarkdown("支持 *星号斜体*、_下划线斜体_、__双下划线粗体__ 与 ***粗斜体***。"),
        )

        // 嵌套粗体与斜体
        assertEquals(
            listOf(
                InlineMdNode.Bold(
                    listOf(
                        InlineMdNode.Text("bold "),
                        InlineMdNode.Italic(listOf(InlineMdNode.Text("italic"))),
                    ),
                ),
            ),
            parseInlineMarkdown("**bold *italic***"),
        )
        assertEquals(
            listOf(
                InlineMdNode.Italic(
                    listOf(
                        InlineMdNode.Text("italic "),
                        InlineMdNode.Bold(listOf(InlineMdNode.Text("bold"))),
                    ),
                ),
            ),
            parseInlineMarkdown("*italic **bold***"),
        )

        // 保护词内下划线与乘号空格
        assertEquals(
            listOf(InlineMdNode.Text("变量 foo_bar_baz 和 foo__bar__baz 以及 3 * 4 * 5 不误解析")),
            parseInlineMarkdown("变量 foo_bar_baz 和 foo__bar__baz 以及 3 * 4 * 5 不误解析"),
        )

        // 斜体内含行内代码和公式
        assertEquals(
            listOf(
                InlineMdNode.Italic(
                    listOf(
                        InlineMdNode.Text("含 "),
                        InlineMdNode.Code("a*b"),
                        InlineMdNode.Text(" 与 "),
                        InlineMdNode.Math("x * y"),
                    ),
                ),
            ),
            parseInlineMarkdown("*含 `a*b` 与 \$x * y\$*"),
        )
    }

    @Test
    fun `parses code fence metadata titles and h1 to h6 headings`() {
        assertEquals(CodeFenceInfo("ts", "src/clock.ts"), parseCodeFenceInfo("ts title=\"src/clock.ts\""))
        assertEquals(CodeFenceInfo("python", "app.py"), parseCodeFenceInfo("python title='app.py'"))
        assertEquals(CodeFenceInfo("sh", "deploy.sh"), parseCodeFenceInfo("sh file=deploy.sh"))
        assertEquals(CodeFenceInfo("ts", "src/clock.ts"), parseCodeFenceInfo("ts:src/clock.ts"))
        assertEquals(CodeFenceInfo("ts", "src/clock.ts"), parseCodeFenceInfo("ts {1,3} showLineNumbers src/clock.ts"))
        assertEquals(CodeFenceInfo("", "README.md"), parseCodeFenceInfo("title=\"README.md\""))

        val md = listOf(
            "##### 五级标题 ###",
            "###### 六级标题",
            "```kotlin title=\"Main.kt\"",
            "fun main() = Unit",
            "```",
        ).joinToString("\n")
        assertEquals(
            listOf(
                MdBlock.Heading(5, "五级标题"),
                MdBlock.Heading(6, "六级标题"),
                MdBlock.CodeBlock(language = "kotlin", code = "fun main() = Unit", closed = true, title = "Main.kt"),
            ),
            parseMarkdownBlocks(md),
        )
    }

    @Test
    fun `parses nested lists ordered start numbers and gfm task checklists`() {
        val md = listOf(
            "- [x] 已完成任务",
            "- [ ] 待办任务",
            "  - 嵌套无序子项",
            "    3. 自定义序号三",
            "    4) 括号序号四",
            "+ 加号列表项",
        ).joinToString("\n")
        val blocks = parseMarkdownBlocks(md)
        assertEquals(1, blocks.size)
        val list = blocks.single() as MdBlock.BulletList
        assertEquals(
            listOf(
                MdListItem("已完成任务", depth = 0, ordered = false, ordinal = 1, taskChecked = true),
                MdListItem("待办任务", depth = 0, ordered = false, ordinal = 1, taskChecked = false),
                MdListItem("嵌套无序子项", depth = 1, ordered = false, ordinal = 1, taskChecked = null),
                MdListItem("自定义序号三", depth = 2, ordered = true, ordinal = 3, taskChecked = null),
                MdListItem("括号序号四", depth = 2, ordered = true, ordinal = 4, taskChecked = null),
                MdListItem("加号列表项", depth = 0, ordered = false, ordinal = 1, taskChecked = null),
            ),
            list.entries,
        )
    }

    @Test
    fun `parses tables with backtick pipes escaped pipes and column alignments`() {
        val md = listOf(
            "| 表达式 | 说明 | 数值 | 默认 |",
            "| :--- | :---: | ---: | --- |",
            "| `a | b` | 转义 \\| 竖线 | 42 | ok |",
            "| `x || y` | 末尾竖线 \\| | 99 | done |",
        ).joinToString("\n")
        val table = parseMarkdownBlocks(md).single() as MdBlock.Table
        assertEquals(listOf("表达式", "说明", "数值", "默认"), table.headers)
        assertEquals(listOf(TableAlign.LEFT, TableAlign.CENTER, TableAlign.RIGHT, null), table.alignments)
        assertEquals(
            listOf(
                listOf("`a | b`", "转义 | 竖线", "42", "ok"),
                listOf("`x || y`", "末尾竖线 |", "99", "done"),
            ),
            table.rows,
        )

        // 纯空竖线不构成合法表格分隔行
        assertEquals(false, isTableSeparatorLine("| | |"))
        assertEquals(true, isTableSeparatorLine("| :--- | :---: | ---: |"))
    }

    @Test
    fun `parses github alerts and keeps inline-text markers as normal quotes`() {
        val md = listOf(
            "> [!NOTE]",
            "> 第一行 **加粗**",
            "> 第二行",
            "",
            "> [!tip]",
            ">",
            "> 小技巧",
            "",
            "> [!IMPORTANT]",
            "> 重要说明",
            "",
            "> [!WARNING]",
            "> 警告内容",
            "",
            "> [!CAUTION]",
            "> 危险操作",
            "",
            "> [!NOTE] 同行正文不算 Alert",
        ).joinToString("\n")
        assertEquals(
            listOf(
                MdBlock.Quote(lines = listOf("第一行 **加粗**", "第二行"), alertKind = MarkdownAlertKind.NOTE),
                MdBlock.Quote(lines = listOf("小技巧"), alertKind = MarkdownAlertKind.TIP),
                MdBlock.Quote(lines = listOf("重要说明"), alertKind = MarkdownAlertKind.IMPORTANT),
                MdBlock.Quote(lines = listOf("警告内容"), alertKind = MarkdownAlertKind.WARNING),
                MdBlock.Quote(lines = listOf("危险操作"), alertKind = MarkdownAlertKind.CAUTION),
                MdBlock.Quote(lines = listOf("[!NOTE] 同行正文不算 Alert"), alertKind = null),
            ),
            parseMarkdownBlocks(md),
        )
    }

    @Test
    fun `parses bare svg blocks nested self-closing streaming and keeps code protected`() {
        val singleAndNested = listOf(
            "前文：",
            "<svg viewBox=\"0 0 20 20\"><svg x=\"2\"><circle r=\"4\"/></svg></svg> 后接说明",
            "",
            "<svg viewBox=\"0 0 10 10\" />",
            "",
            "```html",
            "<svg><rect width=\"10\" height=\"10\"/></svg>",
            "```",
        ).joinToString("\n")
        assertEquals(
            listOf(
                MdBlock.Paragraph("前文："),
                MdBlock.CodeBlock(
                    language = "svg",
                    code = "<svg viewBox=\"0 0 20 20\"><svg x=\"2\"><circle r=\"4\"/></svg></svg>",
                    closed = true,
                ),
                MdBlock.Paragraph("后接说明"),
                MdBlock.CodeBlock(
                    language = "svg",
                    code = "<svg viewBox=\"0 0 10 10\" />",
                    closed = true,
                ),
                MdBlock.CodeBlock(
                    language = "html",
                    code = "<svg><rect width=\"10\" height=\"10\"/></svg>",
                    closed = true,
                ),
            ),
            parseMarkdownBlocks(singleAndNested),
        )

        // 4 空格缩进的 `<svg>` 属于缩进代码，不触发裸 SVG
        val indented = "    <svg><rect/></svg>"
        assertEquals(listOf(MdBlock.Paragraph(indented)), parseMarkdownBlocks(indented))

        // 未闭合 `<svg>`：流式输出时渲染占位（closed = false），完成后按普通文本原样保留
        val partialSvg = "图示：\n<svg viewBox=\"0 0 100 100\">\n  <circle cx=\"50\" cy=\"50\" r=\"40\""
        assertEquals(
            listOf(
                MdBlock.Paragraph("图示："),
                MdBlock.CodeBlock(
                    language = "svg",
                    code = "<svg viewBox=\"0 0 100 100\">\n  <circle cx=\"50\" cy=\"50\" r=\"40\"",
                    closed = false,
                ),
            ),
            parseMarkdownBlocks(partialSvg, streaming = true),
        )
        assertEquals(
            listOf(MdBlock.Paragraph(partialSvg)),
            parseMarkdownBlocks(partialSvg, streaming = false),
        )

        // 增量解析器流式分块喂入多行裸 SVG 与 Alerts 保持全量一致
        val fullStreaming = listOf(
            "> [!TIP]",
            "> 看下图：",
            "",
            "<svg viewBox=\"0 0 64 64\">",
            "  <rect width=\"64\" height=\"64\" rx=\"8\" />",
            "</svg>",
            "",
            "渲染完成。",
        ).joinToString("\n")
        val inc = IncrementalMarkdownParser()
        var pos = 0
        while (pos < fullStreaming.length) {
            pos = (pos + 3).coerceAtMost(fullStreaming.length)
            val prefix = fullStreaming.substring(0, pos)
            assertEquals(
                parseMarkdownBlocks(prefix, streaming = true),
                inc.parse(prefix, streaming = true),
                "流式前缀长度 $pos 处增量解析不一致",
            )
        }
        assertEquals(parseMarkdownBlocks(fullStreaming, streaming = false), inc.parse(fullStreaming, streaming = false))
    }
}
