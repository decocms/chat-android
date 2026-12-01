package cx.deco.android.features.docs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

// TODO(track C): features/chat (PR #4) has the app's Markdown renderer (chips, mentions, room
// links). Once it is in main, draw the doc's Markdown parts with it and delete this file's renderer.

/** A doc's Markdown, block by block: the minimal set a doc uses (headings, lists, checklists, quotes, code, tables). */
sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    /** A list item; [checked] is null for a plain bullet, [number] set for "1." lists. */
    data class Item(val text: String, val depth: Int, val checked: Boolean? = null, val number: String? = null) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Code(val text: String, val lang: String) : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

/** Inline runs: bold, italic, code, strike, links. */
data class MdSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
    val url: String? = null,
)

object DocMarkdown {
    private val HEADING = Regex("""^(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val BULLET = Regex("""^(\s*)[-*+]\s+(.*)$""")
    private val NUMBERED = Regex("""^(\s*)(\d{1,3})[.)]\s+(.*)$""")
    private val CHECK = Regex("""^\[( |x|X)]\s?(.*)$""")
    private val RULE = Regex("""^\s*([-*_])(\s*\1){2,}\s*$""")
    private val TABLE_SEP = Regex("""^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?\s*$""")

    fun parse(text: String): List<MdBlock> {
        val out = mutableListOf<MdBlock>()
        val lines = text.replace("\r\n", "\n").split("\n")
        val paragraph = mutableListOf<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) {
                out += MdBlock.Paragraph(paragraph.joinToString("\n").trim())
                paragraph.clear()
            }
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                trimmed.startsWith("```") -> {
                    flush()
                    val lang = trimmed.removePrefix("```").trim()
                    val code = mutableListOf<String>()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) code += lines[i++]
                    out += MdBlock.Code(code.joinToString("\n"), lang)
                }
                trimmed.isEmpty() -> flush()
                RULE.matches(line) && paragraph.isEmpty() -> out += MdBlock.Rule
                HEADING.matches(trimmed) -> {
                    flush()
                    val m = HEADING.find(trimmed)!!
                    out += MdBlock.Heading(m.groupValues[1].length, m.groupValues[2])
                }
                trimmed.startsWith(">") -> {
                    flush()
                    val quote = mutableListOf<String>()
                    while (i < lines.size && lines[i].trim().startsWith(">")) quote += lines[i++].trim().removePrefix(">").trimStart()
                    i--
                    out += MdBlock.Quote(quote.joinToString("\n"))
                }
                trimmed.startsWith("|") && i + 1 < lines.size && TABLE_SEP.matches(lines[i + 1]) -> {
                    flush()
                    val header = cells(trimmed)
                    i += 2
                    val rows = mutableListOf<List<String>>()
                    while (i < lines.size && lines[i].trim().startsWith("|")) rows += cells(lines[i++].trim())
                    i--
                    out += MdBlock.Table(header, rows)
                }
                BULLET.matches(line) -> {
                    flush()
                    val m = BULLET.find(line)!!
                    val depth = m.groupValues[1].replace("\t", "  ").length / 2
                    val check = CHECK.find(m.groupValues[2])
                    out += if (check != null) {
                        MdBlock.Item(check.groupValues[2], depth, checked = check.groupValues[1] != " ")
                    } else {
                        MdBlock.Item(m.groupValues[2], depth)
                    }
                }
                NUMBERED.matches(line) -> {
                    flush()
                    val m = NUMBERED.find(line)!!
                    out += MdBlock.Item(m.groupValues[3], m.groupValues[1].length / 2, number = m.groupValues[2])
                }
                else -> paragraph += line
            }
            i++
        }
        flush()
        return out
    }

    private fun cells(row: String): List<String> = row.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }

    /** Inline Markdown → runs: **bold**, *italic* / _italic_, `code`, ~~strike~~, [text](url) and bare links. */
    fun inline(text: String): List<MdSpan> {
        val out = mutableListOf<MdSpan>()
        val plain = StringBuilder()
        var bold = false
        var italic = false
        var strike = false
        fun emit() {
            if (plain.isNotEmpty()) {
                out += MdSpan(plain.toString(), bold = bold, italic = italic, strike = strike)
                plain.clear()
            }
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val rest = text.substring(i)
            when {
                c == '\\' && i + 1 < text.length -> { plain.append(text[i + 1]); i += 2; continue }
                c == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i) {
                        emit()
                        out += MdSpan(text.substring(i + 1, end), code = true)
                        i = end + 1
                        continue
                    }
                }
                rest.startsWith("**") || rest.startsWith("__") -> {
                    val mark = rest.take(2)
                    if (bold || text.indexOf(mark, i + 2) > i + 2) {
                        emit(); bold = !bold; i += 2; continue
                    }
                }
                rest.startsWith("~~") -> {
                    if (strike || text.indexOf("~~", i + 2) > i + 2) {
                        emit(); strike = !strike; i += 2; continue
                    }
                }
                c == '*' || (c == '_' && (i == 0 || !text[i - 1].isLetterOrDigit())) || (c == '_' && italic) -> {
                    if (italic || text.indexOf(c, i + 1) > i + 1) {
                        emit(); italic = !italic; i++; continue
                    }
                }
                c == '[' -> {
                    val close = text.indexOf("](", i)
                    val end = if (close > i) text.indexOf(')', close + 2) else -1
                    if (close > i && end > close) {
                        emit()
                        out += MdSpan(text.substring(i + 1, close), bold = bold, italic = italic, strike = strike, url = text.substring(close + 2, end).trim())
                        i = end + 1
                        continue
                    }
                }
                rest.startsWith("https://") || rest.startsWith("http://") -> {
                    val end = rest.indexOfFirst { it.isWhitespace() || it == ')' || it == '>' }.let { if (it < 0) rest.length else it }
                    val url = rest.take(end).trimEnd('.', ',', ';', ':', '!', '?')
                    emit()
                    out += MdSpan(url, bold = bold, italic = italic, strike = strike, url = url)
                    i += url.length
                    continue
                }
            }
            plain.append(c)
            i++
        }
        emit()
        return out
    }
}

private val LinkColor = Color(0xFF216BF2)

/** The runs as styled text; links open in the browser (LinkAnnotation.Url). */
fun mdAnnotated(text: String, codeBackground: Color): AnnotatedString = buildAnnotatedString {
    for (span in DocMarkdown.inline(text)) {
        val style = SpanStyle(
            fontWeight = if (span.bold) FontWeight.Bold else null,
            fontStyle = if (span.italic) FontStyle.Italic else null,
            fontFamily = if (span.code) FontFamily.Monospace else null,
            background = if (span.code) codeBackground else Color.Unspecified,
            textDecoration = if (span.strike) TextDecoration.LineThrough else null,
        )
        if (span.url != null) {
            withLink(LinkAnnotation.Url(span.url, TextLinkStyles(SpanStyle(color = LinkColor, textDecoration = TextDecoration.Underline)))) {
                withStyle(style) { append(span.text) }
            }
        } else {
            withStyle(style) { append(span.text) }
        }
    }
}

/** A doc's Markdown part, drawn. */
@Composable
fun MarkdownDoc(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { DocMarkdown.parse(text) }
    val muted = MaterialTheme.colorScheme.surfaceVariant
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    val type = MaterialTheme.typography
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (block in blocks) {
            when (block) {
                is MdBlock.Heading -> Text(
                    mdAnnotated(block.text, muted),
                    style = when (block.level) {
                        1 -> type.headlineSmall
                        2 -> type.titleLarge
                        3 -> type.titleMedium
                        else -> type.titleSmall
                    },
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = if (block.level <= 2) 8.dp else 4.dp),
                )
                is MdBlock.Paragraph -> Text(mdAnnotated(block.text, muted), style = type.bodyLarge)
                is MdBlock.Item -> Row(Modifier.padding(start = (block.depth * 16).dp)) {
                    val marker = when {
                        block.checked == true -> "☑"
                        block.checked == false -> "☐"
                        block.number != null -> "${block.number}."
                        else -> "•"
                    }
                    Text(marker, style = type.bodyLarge, color = faint, modifier = Modifier.widthIn(min = 20.dp))
                    Text(
                        mdAnnotated(block.text, muted),
                        style = type.bodyLarge.merge(
                            TextStyle(textDecoration = if (block.checked == true) TextDecoration.LineThrough else null, color = if (block.checked == true) faint else Color.Unspecified),
                        ),
                    )
                }
                is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
                    Text(mdAnnotated(block.text, muted), style = type.bodyLarge, color = faint, modifier = Modifier.padding(start = 10.dp))
                }
                is MdBlock.Code -> Box(
                    Modifier.fillMaxWidth().background(muted, RoundedCornerShape(8.dp)).horizontalScroll(rememberScrollState()).padding(10.dp),
                ) {
                    Text(block.text, style = type.bodyMedium, fontFamily = FontFamily.Monospace)
                }
                is MdBlock.Table -> Column(
                    Modifier.horizontalScroll(rememberScrollState())
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp)),
                ) {
                    (listOf(block.header) + block.rows).forEachIndexed { r, row ->
                        Row {
                            for (cell in row) {
                                Text(
                                    mdAnnotated(cell, muted),
                                    style = type.bodyMedium,
                                    fontWeight = if (r == 0) FontWeight.SemiBold else null,
                                    modifier = Modifier.width(140.dp).padding(8.dp),
                                )
                            }
                        }
                        if (r < block.rows.size) HorizontalDivider()
                    }
                }
                MdBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
        }
    }
}
