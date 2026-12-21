package cx.deco.android.features.files

import cx.deco.android.core.ui.Radius
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.dp

/**
 * A Markdown file, rendered (files.viewer): headings, paragraphs, lists,
 * quotes, code blocks, rules; **bold**, *italic*, `code` and links inline.
 * Small on purpose: files are notes and docs, not the chat's rich text.
 */
object MarkdownDoc {
    sealed interface Block {
        data class Heading(val level: Int, val text: String) : Block
        data class Paragraph(val text: String) : Block
        data class Item(val marker: String, val text: String, val depth: Int) : Block
        data class Quote(val text: String) : Block
        data class Code(val text: String) : Block
        data object Rule : Block
    }

    private val heading = Regex("^(#{1,6})\\s+(.*)$")
    private val bullet = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")
    private val rule = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")

    fun parse(text: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val lines = text.replace("\r\n", "\n").split('\n')
        val paragraph = mutableListOf<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) blocks += Block.Paragraph(paragraph.joinToString(" ") { it.trim() })
            paragraph.clear()
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.trimStart().startsWith("```") -> {
                    flush()
                    val code = mutableListOf<String>()
                    i++
                    while (i < lines.size && !lines[i].trimStart().startsWith("```")) code += lines[i++]
                    blocks += Block.Code(code.joinToString("\n"))
                }
                line.isBlank() -> flush()
                heading.matches(line) -> {
                    flush()
                    val m = heading.find(line)!!
                    blocks += Block.Heading(m.groupValues[1].length, m.groupValues[2].trim().trimEnd('#').trim())
                }
                rule.matches(line) -> { flush(); blocks += Block.Rule }
                bullet.matches(line) -> {
                    flush()
                    val m = bullet.find(line)!!
                    val marker = m.groupValues[2].let { if (it.first().isDigit()) it else "•" }
                    blocks += Block.Item(marker, m.groupValues[3], m.groupValues[1].replace("\t", "  ").length / 2)
                }
                line.trimStart().startsWith(">") -> {
                    flush()
                    val quote = mutableListOf<String>()
                    while (i < lines.size && lines[i].trimStart().startsWith(">")) quote += lines[i++].trimStart().removePrefix(">").trim()
                    blocks += Block.Quote(quote.joinToString(" "))
                    continue
                }
                else -> paragraph += line
            }
            i++
        }
        flush()
        return blocks
    }

    private val inlineToken = Regex("(\\*\\*|__)(.+?)\\1|(?<![\\w*])[*_](?![\\s*_])(.+?)(?<![\\s])[*_](?!\\w)|`([^`]+)`|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)|(https?://[^\\s)]+)")

    /** Inline marks → styled text; links are tappable (opened by the system). */
    fun inline(text: String, code: Color, link: Color): AnnotatedString = buildAnnotatedString {
        var last = 0
        for (m in inlineToken.findAll(text)) {
            append(text.substring(last, m.range.first))
            val g = m.groupValues
            when {
                g[2].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(inline(g[2], code, link)) }
                g[3].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(inline(g[3], code, link)) }
                g[4].isNotEmpty() -> withStyle(SpanStyle(fontFamily = cx.deco.android.designsystem.DecoFonts.mono, background = code)) { append(g[4]) }
                g[5].isNotEmpty() -> withLink(LinkAnnotation.Url(g[6], TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)))) { append(g[5]) }
                else -> withLink(LinkAnnotation.Url(g[7], TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)))) { append(g[7]) }
            }
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
}

@Composable
fun MarkdownView(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { MarkdownDoc.parse(text) }
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val link = MaterialTheme.colorScheme.primary
    fun styled(s: String) = MarkdownDoc.inline(s, codeBg, link)
    SelectionContainer(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (block in blocks) when (block) {
                is MarkdownDoc.Block.Heading -> Text(
                    styled(block.text),
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.headlineSmall
                        2 -> MaterialTheme.typography.titleLarge
                        3 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    },
                    fontWeight = FontWeight.Bold,
                )
                is MarkdownDoc.Block.Paragraph -> Text(styled(block.text), style = MaterialTheme.typography.bodyMedium)
                is MarkdownDoc.Block.Item -> Row(Modifier.padding(start = (12 * block.depth).dp)) {
                    Text(block.marker, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(22.dp))
                    Text(styled(block.text), style = MaterialTheme.typography.bodyMedium)
                }
                is MarkdownDoc.Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
                    Text(
                        styled(block.text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
                is MarkdownDoc.Block.Code -> Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(codeBg).horizontalScroll(rememberScrollState()).padding(10.dp),
                ) {
                    Text(block.text, fontFamily = cx.deco.android.designsystem.DecoFonts.mono, style = MaterialTheme.typography.bodySmall)
                }
                MarkdownDoc.Block.Rule -> HorizontalDivider()
            }
        }
    }
}
