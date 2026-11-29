package sh.kettu.kit.highlight

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CodeHighlighterTest {

    private fun assertValidSpans(code: String, spans: List<HighlightSpan>) {
        var prevEnd = 0
        for (span in spans) {
            assertTrue(span.start >= 0 && span.end <= code.length && span.start < span.end, "非法区间: $span")
            assertTrue(span.start >= prevEnd, "区间重叠或乱序: $span 在 $prevEnd 之前")
            prevEnd = span.end
        }
    }

    @Test
    fun `文件路径与围栏名称到 CodeLanguage 映射完整`() {
        assertEquals(CodeLanguage.KOTLIN, CodeLanguage.fromPath("src/App.kt"))
        assertEquals(CodeLanguage.JAVA, CodeLanguage.fromPath("Main.java"))
        assertEquals(CodeLanguage.SWIFT, CodeLanguage.fromPath("Session.swift"))
        assertEquals(CodeLanguage.TYPESCRIPT, CodeLanguage.fromPath("index.ts"))
        assertEquals(CodeLanguage.TSX, CodeLanguage.fromPath("App.tsx"))
        assertEquals(CodeLanguage.JAVASCRIPT, CodeLanguage.fromPath("util.mjs"))
        assertEquals(CodeLanguage.PYTHON, CodeLanguage.fromPath("train.py"))
        assertEquals(CodeLanguage.GO, CodeLanguage.fromPath("server.go"))
        assertEquals(CodeLanguage.RUST, CodeLanguage.fromPath("lib.rs"))
        assertEquals(CodeLanguage.JSON, CodeLanguage.fromPath("package.json"))
        assertEquals(CodeLanguage.YAML, CodeLanguage.fromPath("ci.yml"))
        assertEquals(CodeLanguage.BASH, CodeLanguage.fromPath(".zshrc"))
        assertEquals(CodeLanguage.CSS, CodeLanguage.fromPath("theme.css"))
        assertEquals(CodeLanguage.HTML, CodeLanguage.fromPath("index.html"))
        assertEquals(CodeLanguage.MARKDOWN, CodeLanguage.fromPath("README.md"))
        assertEquals(CodeLanguage.SQL, CodeLanguage.fromPath("schema.sql"))
        assertEquals(CodeLanguage.C, CodeLanguage.fromPath("main.c"))
        assertEquals(CodeLanguage.CPP, CodeLanguage.fromPath("engine.cpp"))

        assertEquals(CodeLanguage.CPP, CodeLanguage.fromName("c++"))
        assertEquals(CodeLanguage.BASH, CodeLanguage.fromName("shell"))
    }

    @Test
    fun `Kotlin、Swift、TSX、Python、Rust、JSON、YAML、HTML、CSS、Bash、SQL 高亮词元准确且互不重叠`() {
        val samples = mapOf(
            CodeLanguage.KOTLIN to """
                @Serializable
                data class User(val name: String, val age: Int = 18) {
                    // 单行注释
                    fun greet(): String = "Hello"
                }
            """.trimIndent(),
            CodeLanguage.SWIFT to """
                struct Item: Sendable {
                    /* 嵌套 /* 注释 */ 结束 */
                    let count: Int = 42
                    func run() { print("ok") }
                }
            """.trimIndent(),
            CodeLanguage.TSX to """
                export const Card = ({ title }: { title: string }) => <Panel id="main">{title}</Panel>;
            """.trimIndent(),
            CodeLanguage.PYTHON to """
                @dataclass
                def fib(n: int) -> int:
                    # 斐波那契
                    return 1 if n <= 1 else fib(n - 1) + fib(n - 2)
            """.trimIndent(),
            CodeLanguage.GO to """
                package main
                func add(a int, b int) int { return a + b }
            """.trimIndent(),
            CodeLanguage.RUST to """
                #[derive(Debug)]
                fn parse<'a>(input: &'a str) -> Option<usize> {
                    println!("len={}", input.len());
                    Some(0x10)
                }
            """.trimIndent(),
            CodeLanguage.JSON to """{ "name": "kettu", "version": 2, "ok": true }""",
            CodeLanguage.YAML to """
                name: kettu # 注释
                retries: 3
                enabled: true
            """.trimIndent(),
            CodeLanguage.HTML to """<!-- hi --><div class="box">Text</div>""",
            CodeLanguage.CSS to """.card { color: #ff6600; padding: 12px; }""",
            CodeLanguage.BASH to """export MODE="prod" && echo ${'$'}MODE --verbose # run""",
            CodeLanguage.SQL to """SELECT id, name FROM users WHERE age >= 18 ORDER BY id DESC;""",
            CodeLanguage.MARKDOWN to """
                # 标题
                - 查看 `CodeHighlighter.kt` 与 [文档](https://kettu.sh)
            """.trimIndent(),
            CodeLanguage.CPP to """
                #include <vector>
                int main() { std::vector<int> v{1, 2}; return 0; }
            """.trimIndent(),
        )

        for ((lang, code) in samples) {
            val spans = CodeHighlighter.highlight(code, lang)
            assertValidSpans(code, spans)
            assertTrue(spans.isNotEmpty(), "$lang 未生成高亮区间")
        }

        // 精细断言几种关键 token 类型
        val ktCode = samples[CodeLanguage.KOTLIN]!!
        val ktSpans = CodeHighlighter.highlight(ktCode, CodeLanguage.KOTLIN)
        assertTrue(ktSpans.any { it.type == HighlightTokenType.ATTR && ktCode.substring(it.start, it.end) == "@Serializable" })
        assertTrue(ktSpans.any { it.type == HighlightTokenType.KEYWORD && ktCode.substring(it.start, it.end) == "data" })
        assertTrue(ktSpans.any { it.type == HighlightTokenType.FUNCTION && ktCode.substring(it.start, it.end) == "greet" })
        assertTrue(ktSpans.any { it.type == HighlightTokenType.COMMENT })
        assertTrue(ktSpans.any { it.type == HighlightTokenType.STRING && ktCode.substring(it.start, it.end) == "\"Hello\"" })
        assertTrue(ktSpans.any { it.type == HighlightTokenType.NUMBER && ktCode.substring(it.start, it.end) == "18" })

        val htmlCode = samples[CodeLanguage.HTML]!!
        val htmlSpans = CodeHighlighter.highlight(htmlCode, CodeLanguage.HTML)
        assertTrue(htmlSpans.any { it.type == HighlightTokenType.TAG && htmlCode.substring(it.start, it.end) == "div" })
        assertTrue(htmlSpans.any { it.type == HighlightTokenType.ATTR && htmlCode.substring(it.start, it.end) == "class" })

        val jsonCode = samples[CodeLanguage.JSON]!!
        val jsonSpans = CodeHighlighter.highlight(jsonCode, CodeLanguage.JSON)
        assertTrue(jsonSpans.any { it.type == HighlightTokenType.PROPERTY && jsonCode.substring(it.start, it.end) == "\"name\"" })
        assertTrue(jsonSpans.any { it.type == HighlightTokenType.STRING && jsonCode.substring(it.start, it.end) == "\"kettu\"" })
        assertTrue(jsonSpans.any { it.type == HighlightTokenType.KEYWORD && jsonCode.substring(it.start, it.end) == "true" })
    }
}
