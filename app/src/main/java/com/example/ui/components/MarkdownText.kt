package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.example.ui.theme.IbmPlexMonoFamily

/**
 * Lightweight, safe inline Markdown formatter for AI Accountant chat bubbles.
 * Converts headings (#), bullets (- / *), **bold**, __bold__, *italic*, and `code`
 * into Compose [AnnotatedString] spans without stripping normal punctuation or Unicode.
 */
fun buildMarkdownAnnotatedString(
    raw: String,
    codeBackground: Color = Color(0x181B4D3E),
    codeForeground: Color = Color(0xFF1B4D3E)
): AnnotatedString = buildAnnotatedString {
    val lines = raw.split('\n')
    lines.forEachIndexed { lineIdx, origLine ->
        if (lineIdx > 0) append('\n')

        val headingMatch = Regex("^\\s{0,3}#{1,6}\\s+(.+)$").matchEntire(origLine)
        if (headingMatch != null) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlineMarkdown(headingMatch.groupValues[1], codeBackground, codeForeground)
            }
            return@forEachIndexed
        }

        val bulletMatch = Regex("^(\\s*)[-*]\\s+(.+)$").matchEntire(origLine)
        if (bulletMatch != null) {
            append(bulletMatch.groupValues[1])
            append("• ")
            appendInlineMarkdown(bulletMatch.groupValues[2], codeBackground, codeForeground)
            return@forEachIndexed
        }

        appendInlineMarkdown(origLine, codeBackground, codeForeground)
    }
}

private fun AnnotatedString.Builder.appendInlineMarkdown(
    line: String,
    codeBackground: Color,
    codeForeground: Color
) {
    var i = 0
    val n = line.length
    while (i < n) {
        when {
            // Inline code `...`
            line[i] == '`' -> {
                val close = line.indexOf('`', i + 1)
                if (close > i + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = IbmPlexMonoFamily,
                            background = codeBackground,
                            color = codeForeground
                        )
                    ) {
                        append(line.substring(i + 1, close))
                    }
                    i = close + 1
                } else {
                    append('`')
                    i++
                }
            }
            // Bold **...**
            line.startsWith("**", i) -> {
                val close = line.indexOf("**", i + 2)
                if (close > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        appendInlineMarkdown(line.substring(i + 2, close), codeBackground, codeForeground)
                    }
                    i = close + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            // Bold __...__
            line.startsWith("__", i) -> {
                val close = line.indexOf("__", i + 2)
                if (close > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        appendInlineMarkdown(line.substring(i + 2, close), codeBackground, codeForeground)
                    }
                    i = close + 2
                } else {
                    append("__")
                    i += 2
                }
            }
            // Italic *...* (only when not ** and bounded by non-whitespace)
            line[i] == '*' && i + 1 < n && !line[i + 1].isWhitespace() && line[i + 1] != '*' -> {
                val close = findClosingSingleAsterisk(line, i + 1)
                if (close > i + 1 && !line[close - 1].isWhitespace()) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(line.substring(i + 1, close))
                    }
                    i = close + 1
                } else {
                    append('*')
                    i++
                }
            }
            else -> {
                append(line[i])
                i++
            }
        }
    }
}

private fun findClosingSingleAsterisk(line: String, start: Int): Int {
    var idx = start
    while (idx < line.length) {
        if (line[idx] == '*') {
            val isDouble = (idx + 1 < line.length && line[idx + 1] == '*') ||
                (idx > 0 && line[idx - 1] == '*')
            if (!isDouble) return idx
        }
        idx++
    }
    return -1
}
