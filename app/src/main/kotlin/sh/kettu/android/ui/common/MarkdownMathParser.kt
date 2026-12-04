package sh.kettu.android.ui.common

import kotlin.math.abs

/**
 * Structured inline token produced by [parseInlineMarkdown].
 * Code spans and maths spans are tokenized before emphasis and link markup so operators like `*`,
 * `_`, `~`, or URLs inside formulas never break into nested formatting.
 */
internal sealed interface InlineMdNode {
    data class Text(val text: String) : InlineMdNode
    data class Code(val code: String) : InlineMdNode
    data class Math(val latex: String) : InlineMdNode
    data class Bold(val children: List<InlineMdNode>) : InlineMdNode
    data class Strike(val children: List<InlineMdNode>) : InlineMdNode
    data class Link(val label: String, val url: String) : InlineMdNode
}

/**
 * Result of classifying a touch drag gesture started on an embedded rich block (maths / diagram)
 * inside a vertically scrolling session thread.
 */
internal enum class NestedDragDecision {
    /** Finger movement has not yet exceeded touch slop. */
    UNDECIDED,

    /** Gesture is vertical (or horizontal scrolling is unavailable): let the parent thread scroll. */
    PASS_TO_PARENT_VERTICAL,

    /** Gesture is clearly horizontal and the block can scroll sideways. */
    CONSUME_HORIZONTAL,
}

/**
 * Classifies a pointer drag vector ([dxPx], [dyPx]) relative to [touchSlopPx].
 * Vertical drags always yield to the enclosing session thread so dragging on maths or diagram
 * blocks scrolls the conversation smoothly, while wide blocks retain horizontal panning.
 */
internal fun classifyNestedTouchDrag(
    dxPx: Float,
    dyPx: Float,
    touchSlopPx: Float,
    canScrollHorizontally: Boolean,
): NestedDragDecision {
    val absX = abs(dxPx)
    val absY = abs(dyPx)
    val slop = touchSlopPx.coerceAtLeast(1f)
    if (absX < slop && absY < slop) {
        return NestedDragDecision.UNDECIDED
    }
    if (canScrollHorizontally && absX > absY * 1.15f) {
        return NestedDragDecision.CONSUME_HORIZONTAL
    }
    return NestedDragDecision.PASS_TO_PARENT_VERTICAL
}

/**
 * Returns the opening fence marker (e.g. "```" or "~~~") when [trimmedLine] starts a fenced code
 * block, or null otherwise.
 */
internal fun codeFencePrefix(trimmedLine: String): String? {
    if (trimmedLine.length < 3) return null
    val marker = trimmedLine[0]
    if (marker != '`' && marker != '~') return null
    var count = 0
    while (count < trimmedLine.length && trimmedLine[count] == marker) {
        count++
    }
    if (count < 3) return null
    val rest = trimmedLine.substring(count)
    // CommonMark forbids backticks in the info string of a backtick code fence.
    if (marker == '`' && rest.contains('`')) return null
    return trimmedLine.substring(0, count)
}

/** Returns true when [trimmedLine] closes a fenced code block opened by [openFence]. */
internal fun isClosingCodeFence(trimmedLine: String, openFence: String): Boolean {
    if (openFence.isEmpty() || trimmedLine.length < openFence.length) return false
    val marker = openFence[0]
    var count = 0
    while (count < trimmedLine.length && trimmedLine[count] == marker) {
        count++
    }
    return count >= openFence.length && trimmedLine.substring(count).isBlank()
}

/**
 * Returns true when [trimmedLine] is a standalone single-line display maths block (`$$...$$`).
 * Lines containing multiple inline formulas (e.g. `$$x^2$$ and $$y^2$$`) or prose next to a
 * formula (e.g. `$$x^2$$ holds`) return false so they stay in a paragraph and parse inline.
 */
internal fun isSingleLineDisplayMath(trimmedLine: String): Boolean {
    if (trimmedLine.length <= 4) return false
    if (!trimmedLine.startsWith("$$") || !trimmedLine.endsWith("$$")) return false
    if (isEscapedAt(trimmedLine, trimmedLine.length - 2)) return false
    val inner = trimmedLine.substring(2, trimmedLine.length - 2)
    if (inner.isBlank()) return false
    return findClosingDoubleDollar(inner, 0) < 0
}

/**
 * Finds the matching closing `$$` line for a multi-line display maths block opened on [openIndex],
 * or returns -1 when no closing delimiter exists yet (for example while a reply is streaming).
 */
internal fun findClosingDisplayMathLine(lines: List<String>, openIndex: Int): Int {
    if (openIndex !in lines.indices || lines[openIndex].trim() != "$$") return -1
    var idx = openIndex + 1
    while (idx < lines.size) {
        if (lines[idx].trim() == "$$") return idx
        idx++
    }
    return -1
}

/**
 * Returns true when `lines[index]` starts a display maths block (either a standalone single-line
 * `$$...$$` or a closed multi-line `$$\n...\n$$`).
 */
internal fun isDisplayMathBlockStart(lines: List<String>, index: Int): Boolean {
    if (index !in lines.indices) return false
    val trimmed = lines[index].trim()
    if (isSingleLineDisplayMath(trimmed)) return true
    if (trimmed == "$$") {
        val close = findClosingDisplayMathLine(lines, index)
        if (close > index + 1) {
            val hasNonBlank = (index + 1 until close).any { lines[it].isNotBlank() }
            if (hasNonBlank) return true
        }
    }
    return false
}

/**
 * Tokenizes inline Markdown text into structured [InlineMdNode] runs.
 *
 * Rules:
 * - Backtick code spans (single or multi-backtick) take precedence and protect any `$` / `$$` inside.
 * - Escaped `\$` emits a literal `$` and never opens a maths span.
 * - Inline `$$...$$` renders as inline maths whenever non-blank and closed on the same line.
 * - Single-dollar `$...$` follows Pandoc's currency-safe rule (aligned with Kettu desktop):
 *   the opening `$` cannot be followed by whitespace, `$`, or a backtick; the closing `$` cannot
 *   be preceded by whitespace, cannot cross a line break or backtick, and cannot be followed by a
 *   digit (so `$10 and $20`, `$10-$20`, `$5/$10`, and `costs $5. Use \`$HOME\`` remain text).
 */
internal fun parseInlineMarkdown(text: String): List<InlineMdNode> =
    parseInlineMarkdownDepth(text, depth = 0)

private fun parseInlineMarkdownDepth(text: String, depth: Int): List<InlineMdNode> {
    if (text.isEmpty()) return emptyList()
    val out = ArrayList<InlineMdNode>()
    val plain = StringBuilder()

    fun flushPlain() {
        if (plain.isNotEmpty()) {
            out.add(InlineMdNode.Text(plain.toString()))
            plain.setLength(0)
        }
    }

    var i = 0
    val len = text.length
    while (i < len) {
        val ch = text[i]

        // Escaped dollar sign (`\$`) stays literal text.
        if (ch == '\\' && i + 1 < len && text[i + 1] == '$') {
            plain.append('$')
            i += 2
            continue
        }

        // Inline code spans (CommonMark matching backtick runs).
        if (ch == '`') {
            val codeSpan = matchCodeSpan(text, i)
            if (codeSpan != null) {
                flushPlain()
                out.add(InlineMdNode.Code(codeSpan.content))
                i = codeSpan.endExclusive
                continue
            }
            var tickEnd = i
            while (tickEnd < len && text[tickEnd] == '`') tickEnd++
            plain.append(text, i, tickEnd)
            i = tickEnd
            continue
        }

        // Inline double-dollar maths: `$$...$$`.
        if (ch == '$' && i + 1 < len && text[i + 1] == '$') {
            val close = findClosingDoubleDollar(text, i + 2)
            if (close >= 0) {
                val raw = text.substring(i + 2, close)
                val trimmed = raw.trim()
                if (trimmed.isNotEmpty()) {
                    flushPlain()
                    out.add(InlineMdNode.Math(trimmed))
                } else {
                    plain.append(text, i, close + 2)
                }
                i = close + 2
            } else {
                // Keep both dollars literal so an unclosed `$$` never degenerates into single `$`.
                plain.append("$$")
                i += 2
            }
            continue
        }

        // Inline single-dollar maths (`$...$`) using Pandoc's currency-safe rules.
        if (ch == '$') {
            val close = findClosingSingleDollar(text, i)
            if (close >= 0) {
                val latex = text.substring(i + 1, close)
                flushPlain()
                out.add(InlineMdNode.Math(latex))
                i = close + 1
                continue
            }
            plain.append('$')
            i += 1
            continue
        }

        // Bold `**...**` (may wrap inline maths or code spans).
        if (depth < 2 && ch == '*' && i + 1 < len && text[i + 1] == '*') {
            val close = findClosingMarker(text, i + 2, "**")
            if (close > i + 2) {
                flushPlain()
                val inner = text.substring(i + 2, close)
                out.add(InlineMdNode.Bold(parseInlineMarkdownDepth(inner, depth + 1)))
                i = close + 2
                continue
            }
        }

        // Strikethrough `~~...~~` (may wrap inline maths or code spans).
        if (depth < 2 && ch == '~' && i + 1 < len && text[i + 1] == '~') {
            val close = findClosingMarker(text, i + 2, "~~")
            if (close > i + 2) {
                flushPlain()
                val inner = text.substring(i + 2, close)
                out.add(InlineMdNode.Strike(parseInlineMarkdownDepth(inner, depth + 1)))
                i = close + 2
                continue
            }
        }

        // Markdown link `[label](url)`.
        if (ch == '[') {
            val link = matchMarkdownLink(text, i)
            if (link != null) {
                flushPlain()
                out.add(InlineMdNode.Link(link.label, link.url))
                i = link.endExclusive
                continue
            }
        }

        // Bare HTTP/HTTPS or Kettu link.
        val bareSchemeLen = matchBareUrlSchemeLength(text, i)
        if (bareSchemeLen > 0) {
            val urlEnd = findBareUrlEnd(text, i)
            if (urlEnd > i + bareSchemeLen) {
                val url = text.substring(i, urlEnd)
                flushPlain()
                out.add(InlineMdNode.Link(url, url))
                i = urlEnd
                continue
            }
        }

        plain.append(ch)
        i += 1
    }

    flushPlain()
    return out
}

/**
 * Splits a failed formula at KaTeX's error offset into `(validPrefix, errorTail)`, matching the
 * iOS `MathSource.split` behavior so parse errors highlight from where KaTeX stopped.
 */
internal fun splitMathErrorSource(tex: String, errorStart: Int): Pair<String, String> {
    if (tex.isEmpty()) return "" to ""
    val index = if (errorStart in tex.indices) errorStart else 0
    return tex.substring(0, index) to tex.substring(index)
}

/**
 * Computes the vertical translation in dp needed to align a rendered inline formula image with the
 * surrounding text baseline when the inline placeholder uses [PlaceholderVerticalAlign.TextCenter].
 */
internal fun computeInlineMathVerticalShiftDp(
    heightDp: Float,
    baselineDp: Float,
    fontSizeDp: Float,
): Float {
    if (heightDp <= 0f || fontSizeDp <= 0f) return 0f
    // Approximate distance from text vertical center down to the alphabetic baseline (~0.28em).
    val centerToBaselineDp = fontSizeDp * 0.28f
    val rawShift = (heightDp * 0.5f) + centerToBaselineDp - baselineDp
    val maxShift = (heightDp * 0.45f).coerceAtLeast(4f)
    return rawShift.coerceIn(-maxShift, maxShift)
}

private data class CodeSpanMatch(val content: String, val endExclusive: Int)

private fun matchCodeSpan(text: String, openIndex: Int): CodeSpanMatch? {
    val len = text.length
    var tickCount = 0
    while (openIndex + tickCount < len && text[openIndex + tickCount] == '`') {
        tickCount++
    }
    var j = openIndex + tickCount
    while (j < len) {
        if (text[j] == '`') {
            var run = 0
            while (j + run < len && text[j + run] == '`') run++
            if (run == tickCount) {
                var inner = text.substring(openIndex + tickCount, j)
                if (inner.length >= 2 && inner.startsWith(' ') && inner.endsWith(' ') && inner.any { it != ' ' }) {
                    inner = inner.substring(1, inner.length - 1)
                }
                if (inner.isNotEmpty()) {
                    return CodeSpanMatch(inner, j + run)
                }
                return null
            }
            j += run
        } else {
            j += 1
        }
    }
    return null
}

/**
 * Finds the next unescaped `$$` on the same line starting at [startIndex], or returns -1.
 */
internal fun findClosingDoubleDollar(text: String, startIndex: Int): Int {
    val len = text.length
    var j = startIndex
    while (j + 1 < len) {
        val c = text[j]
        if (c == '\n') return -1
        if (c == '\\') {
            j += 2
            continue
        }
        if (c == '$' && text[j + 1] == '$') {
            return j
        }
        j += 1
    }
    return -1
}

/**
 * Finds the closing single `$` for an opening `$` at [openIndex] using Pandoc's rule, or returns -1.
 */
private fun findClosingSingleDollar(text: String, openIndex: Int): Int {
    val len = text.length
    if (openIndex + 1 >= len) return -1
    val first = text[openIndex + 1]
    if (first.isWhitespace() || first == '$' || first == '`') return -1

    var j = openIndex + 1
    while (j < len) {
        val c = text[j]
        if (c == '\n' || c == '`') return -1
        if (c == '\\' && j + 1 < len) {
            // Keep escaped characters inside the formula without letting `\$` close it prematurely.
            if (text[j + 1] == '\n' || text[j + 1] == '`') return -1
            j += 2
            continue
        }
        if (c == '$') {
            // Reject when preceded by whitespace (e.g. `$5 to $10`), followed by another `$`,
            // or followed by a digit (e.g. `$10-$20`, `$5/$10`, `$x$5`).
            if (text[j - 1].isWhitespace()) return -1
            if (j + 1 < len && (text[j + 1] == '$' || text[j + 1].isDigit())) return -1
            return j
        }
        j += 1
    }
    return -1
}

private fun isEscapedAt(text: String, index: Int): Boolean {
    var backslashes = 0
    var pos = index - 1
    while (pos >= 0 && text[pos] == '\\') {
        backslashes++
        pos--
    }
    return backslashes % 2 == 1
}

private fun findClosingMarker(text: String, startIndex: Int, marker: String): Int {
    val len = text.length
    var j = startIndex
    while (j + marker.length <= len) {
        val c = text[j]
        if (c == '\n') return -1
        if (c == '`') {
            val span = matchCodeSpan(text, j)
            if (span != null) {
                j = span.endExclusive
                continue
            }
            return -1
        }
        if (c == '$' && j + 1 < len && text[j + 1] == '$') {
            val closeMath = findClosingDoubleDollar(text, j + 2)
            if (closeMath >= 0) {
                j = closeMath + 2
                continue
            }
        }
        if (text.startsWith(marker, j)) return j
        j += 1
    }
    return -1
}

private data class LinkMatch(val label: String, val url: String, val endExclusive: Int)

private fun matchMarkdownLink(text: String, openBracket: Int): LinkMatch? {
    val len = text.length
    val closeBracket = text.indexOf(']', openBracket + 1)
    if (closeBracket <= openBracket + 1 || closeBracket + 1 >= len || text[closeBracket + 1] != '(') {
        return null
    }
    val label = text.substring(openBracket + 1, closeBracket)
    if (label.contains('\n')) return null

    var pos = closeBracket + 2
    while (pos < len && (text[pos] == ' ' || text[pos] == '\t')) pos++
    if (pos >= len) return null

    if (text[pos] == '<') {
        val closeAngle = text.indexOf('>', pos + 1)
        if (closeAngle <= pos + 1) return null
        val url = text.substring(pos + 1, closeAngle).trim()
        if (url.isEmpty() || '\n' in url) return null
        val closeParen = findClosingLinkParenAfterDestination(text, closeAngle + 1) ?: return null
        return LinkMatch(label = label, url = url, endExclusive = closeParen + 1)
    }

    var parenDepth = 0
    var quoteChar: Char? = null
    var j = pos
    while (j < len) {
        val c = text[j]
        if (c == '\n') return null
        if (quoteChar != null) {
            if (c == '\\' && j + 1 < len) {
                j += 2
                continue
            }
            if (c == quoteChar) {
                quoteChar = null
            }
            j += 1
            continue
        }
        when (c) {
            '(' -> parenDepth += 1
            ')' -> {
                if (parenDepth == 0) {
                    val rawDest = text.substring(pos, j).trim()
                    val url = stripOptionalLinkTitle(rawDest)
                    if (url.isEmpty()) return null
                    return LinkMatch(label = label, url = url, endExclusive = j + 1)
                }
                parenDepth -= 1
            }
            '"', '\'' -> {
                if (j > pos && text[j - 1].isWhitespace()) {
                    quoteChar = c
                }
            }
        }
        j += 1
    }
    return null
}

private fun findClosingLinkParenAfterDestination(text: String, startIndex: Int): Int? {
    val len = text.length
    var j = startIndex
    while (j < len && (text[j] == ' ' || text[j] == '\t')) j++
    if (j >= len) return null
    if (text[j] == ')') return j
    if (text[j] == '"' || text[j] == '\'') {
        val quote = text[j]
        j += 1
        while (j < len) {
            val c = text[j]
            if (c == '\n') return null
            if (c == '\\' && j + 1 < len) {
                j += 2
                continue
            }
            if (c == quote) {
                j += 1
                break
            }
            j += 1
        }
        while (j < len && (text[j] == ' ' || text[j] == '\t')) j++
        if (j < len && text[j] == ')') return j
    }
    return null
}

private fun stripOptionalLinkTitle(rawDest: String): String {
    if (rawDest.length < 4) return rawDest
    val quote = rawDest.last()
    if (quote != '"' && quote != '\'') return rawDest
    var i = rawDest.lastIndex - 1
    while (i > 0) {
        if (rawDest[i] == quote && !isEscapedAt(rawDest, i) && rawDest[i - 1].isWhitespace()) {
            return rawDest.substring(0, i).trimEnd()
        }
        i -= 1
    }
    return rawDest
}

/**
 * Extracts clickable links (`http://`, `https://`, and `kettu://`, either bare or written as
 * `[label](url)`) from plain user-authored chat text without altering other Markdown syntax.
 */
internal fun parsePlainTextLinks(text: String): List<InlineMdNode> {
    if (text.isEmpty()) return emptyList()
    val out = ArrayList<InlineMdNode>()
    val plain = StringBuilder()

    fun flushPlain() {
        if (plain.isNotEmpty()) {
            out.add(InlineMdNode.Text(plain.toString()))
            plain.setLength(0)
        }
    }

    var i = 0
    val len = text.length
    while (i < len) {
        val ch = text[i]
        if (ch == '[') {
            val link = matchMarkdownLink(text, i)
            if (link != null && isClickablePlainLinkDestination(link.url)) {
                flushPlain()
                out.add(InlineMdNode.Link(link.label, link.url))
                i = link.endExclusive
                continue
            }
        }
        val bareSchemeLen = matchBareUrlSchemeLength(text, i)
        if (bareSchemeLen > 0) {
            val urlEnd = findBareUrlEnd(text, i)
            if (urlEnd > i + bareSchemeLen) {
                val url = text.substring(i, urlEnd)
                flushPlain()
                out.add(InlineMdNode.Link(url, url))
                i = urlEnd
                continue
            }
        }
        plain.append(ch)
        i += 1
    }

    flushPlain()
    return out
}

private fun isClickablePlainLinkDestination(url: String): Boolean {
    val trimmed = url.trim()
    return trimmed.startsWith("https://", ignoreCase = true) ||
        trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("kettu://", ignoreCase = true)
}

private fun matchBareUrlSchemeLength(text: String, startIndex: Int): Int {
    if (startIndex > 0) {
        val prev = text[startIndex - 1]
        if (prev in 'a'..'z' || prev in 'A'..'Z' || prev in '0'..'9') {
            return 0
        }
    }
    return when {
        text.regionMatches(startIndex, "https://", 0, 8, ignoreCase = true) -> 8
        text.regionMatches(startIndex, "http://", 0, 7, ignoreCase = true) -> 7
        text.regionMatches(startIndex, "kettu://", 0, 8, ignoreCase = true) -> 8
        else -> 0
    }
}

private fun findBareUrlEnd(text: String, startIndex: Int): Int {
    val len = text.length
    var j = startIndex
    while (j < len) {
        val c = text[j]
        if (
            c.isWhitespace() ||
            c == ')' ||
            c == '`' ||
            c == '<' ||
            c == '>' ||
            c == '"' ||
            c == '\'' ||
            c in "，。；：！？、（）【】《》“”‘’"
        ) {
            break
        }
        j += 1
    }
    while (j > startIndex && text[j - 1] in ".,;:!?]") {
        j -= 1
    }
    return j
}
