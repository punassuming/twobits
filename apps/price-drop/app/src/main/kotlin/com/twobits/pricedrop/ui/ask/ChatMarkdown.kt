package com.twobits.pricedrop.ui.ask

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle

/**
 * Turns the light Markdown that chat models answer in into styled text, so Ask shows bold, lists
 * and links instead of raw `**` marks (Rich, Dec 27). Covers what replies actually use: `**bold**`,
 * `*italic*` and `_italic_`, `` `code` ``, `[text](url)`, bare web addresses, `#` headings and
 * `-`/`*` bullets. Anything else stays as written.
 */
fun chatMarkdown(text: String): AnnotatedString =
    buildAnnotatedString {
        val lines = text.replace("\r\n", "\n").split('\n')
        lines.forEachIndexed { index, rawLine ->
            val heading = HEADING.matchEntire(rawLine)
            val bullet = BULLET.matchEntire(rawLine)
            when {
                heading != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(heading.groupValues[1]) }
                bullet != null -> {
                    append(bullet.groupValues[1])
                    append("• ")
                    appendInline(bullet.groupValues[2])
                }
                else -> appendInline(rawLine)
            }
            if (index < lines.lastIndex) append('\n')
        }
    }

private val HEADING = Regex("""^\s{0,3}#{1,6}\s+(.*?)\s*#*\s*$""")
private val BULLET = Regex("""^(\s*)[-*+]\s+(.*)$""")

private val LINK_STYLES = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline))

/** Inline marks, read left to right; an unclosed mark is kept as plain text. */
private fun AnnotatedString.Builder.appendInline(line: String) {
    var i = 0
    while (i < line.length) {
        val rest = line.substring(i)
        val link = MD_LINK.matchAt(line, i)
        val bare = BARE_URL.matchAt(line, i)
        when {
            rest.startsWith("**") || rest.startsWith("__") -> {
                val mark = rest.take(2)
                val end = line.indexOf(mark, i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(line.substring(i + 2, end)) }
                    i = end + 2
                } else {
                    append(mark)
                    i += 2
                }
            }

            rest.startsWith("`") -> {
                val end = line.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(line.substring(i + 1, end)) }
                    i = end + 1
                } else {
                    append('`')
                    i += 1
                }
            }

            (rest.startsWith("*") || rest.startsWith("_")) && opensItalic(line, i) -> {
                val mark = line[i]
                val end = line.indexOf(mark, i + 1)
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInline(line.substring(i + 1, end)) }
                i = end + 1
            }

            link != null -> {
                val label = link.groupValues[1]
                val url = link.groupValues[2]
                withLink(LinkAnnotation.Url(url, LINK_STYLES)) { append(label) }
                i = link.range.last + 1
            }

            bare != null && (i == 0 || !line[i - 1].isLetterOrDigit()) -> {
                val url = bare.value.trimEnd('.', ',', ';', ':', '!', '?', ')')
                withLink(LinkAnnotation.Url(url, LINK_STYLES)) { append(url) }
                i += url.length
            }

            else -> {
                append(line[i])
                i += 1
            }
        }
    }
}

/** `*x*` or `_x_` with a closing mark on the same line and no space just inside either mark. */
private fun opensItalic(
    line: String,
    at: Int,
): Boolean {
    val mark = line[at]
    if (at + 1 >= line.length || line[at + 1].isWhitespace()) return false
    // snake_case and 2*3 aren't emphasis.
    if (mark == '_' && at > 0 && line[at - 1].isLetterOrDigit()) return false
    val end = line.indexOf(mark, at + 1)
    return end > at + 1 && !line[end - 1].isWhitespace()
}

private val MD_LINK = Regex("""\[([^\]\n]+)]\((https?://[^\s)]+)\)""")
private val BARE_URL = Regex("""https?://[^\s<>()\[\]]+""")
