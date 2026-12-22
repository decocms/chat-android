package cx.deco.android.features.chat

import cx.deco.android.core.chat.AppLinkTarget
import cx.deco.android.core.chat.LinkResolution
import java.net.URI

/**
 * Message Markdown as blocks: paragraphs, bullets, numbered items, headings,
 * quotes, fenced code and tables. iOS: `MarkdownBlock` in
 * `App/DesignSystem/MarkdownText.swift`. Pure, so it is tested on the JVM.
 */
sealed interface MarkdownBlock {
    data class Paragraph(val text: String) : MarkdownBlock
    data class Bullet(val text: String, val marker: String) : MarkdownBlock
    data class Heading(val text: String, val level: Int) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Code(val text: String) : MarkdownBlock
    /** [ruled]: the second line is the `|---|` line, so this is a real GFM table (the doc's cards need it). */
    data class Table(val header: List<String>, val rows: List<List<String>>, val ruled: Boolean = false) : MarkdownBlock

    companion object {
        private val listMarker = Regex("""^([-*+]|\d+[.)])\s+""")
        private val tableRule = Regex("""^\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?$""")

        fun parse(text: String): List<MarkdownBlock> {
            val blocks = mutableListOf<MarkdownBlock>()
            val paragraph = mutableListOf<String>()
            var code: MutableList<String>? = null
            val table = mutableListOf<String>()
            fun flush() {
                if (paragraph.isNotEmpty()) blocks += Paragraph(paragraph.joinToString("\n"))
                paragraph.clear()
            }
            fun flushTable() {
                if (table.isEmpty()) return
                val ruled = table.size >= 2 && tableRule.matches(table[1])
                val rows = table.filterNot { tableRule.matches(it) }.map(::cells)
                table.clear()
                if (rows.isNotEmpty()) blocks += Table(rows.first(), rows.drop(1), ruled)
            }
            for (raw in text.split("\n")) {
                val line = raw.trim()
                if (line.startsWith("```")) {
                    flushTable()
                    val open = code
                    if (open != null) {
                        blocks += Code(open.joinToString("\n"))
                        code = null
                    } else {
                        flush()
                        code = mutableListOf()
                    }
                    continue
                }
                val inCode = code
                if (inCode != null) {
                    inCode += raw
                    continue
                }
                if (line.startsWith("|")) {
                    flush()
                    table += line
                    continue
                }
                flushTable()
                val marker = listMarker.find(line)
                when {
                    line.isEmpty() -> flush()
                    marker != null -> {
                        flush()
                        val m = marker.value.trim()
                        blocks += Bullet(line.substring(marker.range.last + 1), if (m in setOf("-", "*", "+")) "•" else m)
                    }
                    line.startsWith("#") -> {
                        flush()
                        val level = line.takeWhile { it == '#' }.length
                        blocks += Heading(line.drop(level).trim(), level)
                    }
                    line.startsWith(">") -> {
                        flush()
                        blocks += Quote(line.drop(1).trim())
                    }
                    else -> paragraph += raw
                }
            }
            code?.let { blocks += Code(it.joinToString("\n")) }
            flushTable()
            flush()
            return blocks
        }

        private fun cells(line: String): List<String> =
            line.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }

        /** chat.jumbo-emoji: a message of one to three emoji only. */
        fun isJumbo(text: String): Boolean = jumboCount(text) > 0

        /** How many emoji the text is (1–3), or 0 when it has anything else or more (web `jumboEmojiCount`). */
        fun jumboCount(text: String): Int {
            val points = text.filterNot { it.isWhitespace() }.codePoints().toArray()
            if (points.isEmpty() || points.any { !isEmojiPart(it) }) return 0
            var count = 0
            var i = 0
            while (i < points.size) {
                val p = points[i]
                val joined = i > 0 && points[i - 1] == ZWJ
                when {
                    isRegional(p) -> {
                        count++
                        if (i + 1 < points.size && isRegional(points[i + 1])) i++
                    }
                    isModifier(p) -> Unit
                    !joined -> count++
                }
                i++
            }
            return if (count in 1..3) count else 0
        }

        private const val ZWJ = 0x200D
        private fun isRegional(p: Int) = p in 0x1F1E6..0x1F1FF
        private fun isModifier(p: Int) = p == ZWJ || p == 0xFE0F || p == 0x20E3 || p in 0x1F3FB..0x1F3FF || p in 0xE0020..0xE007F
        private fun isEmojiPart(p: Int) = isModifier(p) || p in 0x1F000..0x1FAFF || p in 0x2600..0x27BF ||
            p in 0x2B00..0x2BFF || p in 0x2190..0x21FF || p in 0x2300..0x23FF || p == 0x00A9 || p == 0x00AE || p == 0x203C || p == 0x2049
    }
}

/**
 * What rich text needs to know about the room: who you are (to light up your
 * mentions) and the names behind file, thread and room ids. iOS: `RichContext`.
 */
data class RichContext(
    val me: Set<String> = emptySet(),
    val files: Map<String, String> = emptyMap(),
    val threads: Map<String, String> = emptyMap(),
    val rooms: Map<String, String> = emptyMap(),
    /** Where app links go, by [LinkResolution.key]: the open room's own answers, then the server's ([AppLinkNames]). */
    val links: Map<String, LinkResolution> = emptyMap(),
)

/** A known link drawn as a chip (rich-text.github-chips, app-links, file-links). */
sealed interface Chip {
    /** `owner/repo`, `owner/repo #12`, `owner/repo@abc1234`. */
    data class GitHub(val label: String) : Chip
    /** A room file; null name = not in the room's list ("arquivo"). */
    data class File(val name: String?) : Chip
    data object Message : Chip
    data class Thread(val name: String?) : Chip
    data object Dm : Chip
    data class Room(val name: String?) : Chip
    /** rich-text.app-links: a room, thread, message or DM link once it is known where it goes, by name. */
    data class Link(val to: LinkResolution) : Chip
}

/** A run of inline text with its marks. */
data class InlineSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
    val link: String? = null,
    val chip: Chip? = null,
    /** An @mention; [mine] = it names you. */
    val mention: Boolean = false,
    val mine: Boolean = false,
    /** @room, @sala or @todos: it calls everyone, purple like your own mention (decocms/chat#1404). */
    val room: Boolean = false,
)

/**
 * A deco.chat link: `https://chat.decocms.com/b/<room>?t=<thread>#m<msg>`,
 * `#e<thread>`, `#f<file>`, or `/api/books/<room>/files/<file>`. iOS: `RoomLink`.
 */
data class ChatLink(val roomId: String, val thread: String? = null, val message: Long? = null, val file: String? = null) {
    /** A link to a room, thread or message that gets a chip by name (rich-text.app-links): not a file. */
    val target: AppLinkTarget? get() = if (file != null) null else AppLinkTarget(roomId, thread, message)

    companion object {
        /** Every app link in a text (bare or in Markdown), to ask where each goes (iOS `MarkdownBlock.appLinks`). */
        fun targets(spans: List<InlineSpan>, hosts: Set<String>): List<AppLinkTarget> =
            spans.mapNotNull { span -> span.link?.let { parse(it, hosts)?.target } }.distinct()

        fun parse(url: String, hosts: Set<String> = setOf("chat.decocms.com")): ChatLink? {
            val uri = runCatching { URI(url) }.getOrNull() ?: return null
            val host = uri.host ?: return null
            if (hosts.none { host == it || host.endsWith(".$it") }) return null
            val parts = (uri.rawPath ?: "").split('/').filter { it.isNotEmpty() }
            val fragment = uri.rawFragment.orEmpty()
            if (parts.size >= 5 && parts[0] == "api" && parts[1] == "books" && parts[3] == "files") {
                return ChatLink(parts[2], file = parts[4])
            }
            if (parts.size < 2 || parts[0] != "b" || parts[1].isEmpty()) return null
            val query = uri.rawQuery.orEmpty().split('&').mapNotNull {
                val kv = it.split('=', limit = 2)
                if (kv.size == 2) kv[0] to kv[1] else null
            }.toMap()
            return ChatLink(
                roomId = parts[1],
                thread = query["t"] ?: fragment.takeIf { it.startsWith("e") }?.drop(1),
                message = fragment.takeIf { it.startsWith("m") }?.drop(1)?.toLongOrNull(),
                file = fragment.takeIf { it.startsWith("f") }?.drop(1),
            )
        }
    }
}

/** Inline Markdown → spans: bold, italics, code, strike, links, bare URLs, chips, @mentions. */
object InlineMarkdown {
    private val bareUrl = Regex("""https?://[^\s<>()\[\]]+[^\s<>()\[\].,;:!?'"]""")
    /** @room, @sala, @todos: everyone (decocms/chat shared/refs/resolve.ts ROOM_TAGS). */
    val ROOM_TAGS = setOf("room", "sala", "todos")
    private val mention = Regex("""(?<![\w@])@[A-Za-z0-9][A-Za-z0-9._-]*""")

    fun parse(text: String, context: RichContext = RichContext(), hosts: Set<String> = setOf("chat.decocms.com")): List<InlineSpan> {
        val marked = Parser(text).run()
        return marked.flatMap { autolink(it) }.map { chip(it, context, hosts) }.flatMap { mentions(it, context) }.merge()
    }

    /** iOS `chipLabel`: which links read as chips. */
    fun chip(url: String, context: RichContext, hosts: Set<String> = setOf("chat.decocms.com")): Chip? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val parts = (uri.rawPath ?: "").split('/').filter { it.isNotEmpty() }
        if (uri.host == "github.com" && parts.size >= 2) {
            val repo = "${parts[0]}/${parts[1]}"
            if (parts.size >= 4 && parts[2] in setOf("pull", "issues")) return Chip.GitHub("$repo #${parts[3]}")
            if (parts.size >= 4 && parts[2] == "commit") return Chip.GitHub("$repo@${parts[3].take(7)}")
            return if (parts.size == 2) Chip.GitHub(repo) else null
        }
        val link = ChatLink.parse(url, hosts) ?: return null
        // rich-text.app-links: where it goes, by name, once known (web AppLinkChip.svelte); the plain words meanwhile.
        link.target?.let { context.links[it.key] }?.let { return Chip.Link(it) }
        return when {
            link.file != null -> Chip.File(context.files[link.file])
            link.message != null -> Chip.Message
            link.thread != null -> Chip.Thread(context.threads[link.thread])
            link.roomId.startsWith("dm") -> Chip.Dm
            else -> Chip.Room(context.rooms[link.roomId])
        }
    }

    private fun autolink(span: InlineSpan): List<InlineSpan> {
        if (span.link != null || span.code) return listOf(span)
        val out = mutableListOf<InlineSpan>()
        var last = 0
        for (m in bareUrl.findAll(span.text)) {
            if (m.range.first > last) out += span.copy(text = span.text.substring(last, m.range.first))
            out += span.copy(text = m.value, link = m.value)
            last = m.range.last + 1
        }
        if (last < span.text.length) out += span.copy(text = span.text.substring(last))
        return out.ifEmpty { listOf(span) }
    }

    private fun chip(span: InlineSpan, context: RichContext, hosts: Set<String>): InlineSpan {
        val url = span.link ?: return span
        val chip = chip(url, context, hosts) ?: return span
        return span.copy(chip = chip)
    }

    private fun mentions(span: InlineSpan, context: RichContext): List<InlineSpan> {
        if (span.link != null || span.code) return listOf(span)
        val out = mutableListOf<InlineSpan>()
        var last = 0
        for (m in mention.findAll(span.text)) {
            if (m.range.first > last) out += span.copy(text = span.text.substring(last, m.range.first))
            val name = m.value.drop(1).trimEnd('.').lowercase()
            out += span.copy(text = m.value, mention = true, mine = name in context.me, room = name in ROOM_TAGS)
            last = m.range.last + 1
        }
        if (last < span.text.length) out += span.copy(text = span.text.substring(last))
        return out.ifEmpty { listOf(span) }
    }

    /** Adjacent spans with the same marks become one. */
    private fun List<InlineSpan>.merge(): List<InlineSpan> {
        val out = mutableListOf<InlineSpan>()
        for (span in this) {
            if (span.text.isEmpty()) continue
            val prev = out.lastOrNull()
            if (prev != null && prev.copy(text = "") == span.copy(text = "") && span.link == null && !span.mention) {
                out[out.size - 1] = prev.copy(text = prev.text + span.text)
            } else {
                out += span
            }
        }
        return out
    }

    /** A small recursive-descent pass for `code`, **bold**, *italic*, _italic_, ~~strike~~ and [text](url). */
    private class Parser(private val s: String) {
        private var i = 0

        fun run(): List<InlineSpan> = parse(InlineSpan(""), null)

        private fun parse(style: InlineSpan, close: String?): List<InlineSpan> {
            val out = mutableListOf<InlineSpan>()
            val buf = StringBuilder()
            fun flush() {
                if (buf.isNotEmpty()) out += style.copy(text = buf.toString())
                buf.clear()
            }
            while (i < s.length) {
                if (close != null && s.startsWith(close, i) && closes(close)) {
                    i += close.length
                    flush()
                    return out
                }
                val c = s[i]
                when {
                    c == '\\' && i + 1 < s.length && s[i + 1] in "\\`*_~[]()#>-+!|" -> {
                        buf.append(s[i + 1]); i += 2
                    }
                    c == '`' -> {
                        val end = s.indexOf('`', i + 1)
                        if (end > i) {
                            flush()
                            out += style.copy(text = s.substring(i + 1, end), code = true)
                            i = end + 1
                        } else { buf.append(c); i++ }
                    }
                    c == '[' -> {
                        val link = link()
                        if (link != null) {
                            flush()
                            out += link.first.map { it.copy(link = link.second) }
                        } else { buf.append(c); i++ }
                    }
                    (s.startsWith("**", i) || s.startsWith("__", i)) && opens(2) -> {
                        val mark = s.substring(i, i + 2)
                        val end = findClose(mark, i + 2)
                        if (end > 0) {
                            flush(); i += 2
                            out += parse(style.copy(bold = true), mark)
                        } else { buf.append(mark); i += 2 }
                    }
                    s.startsWith("~~", i) && opens(2) -> {
                        val end = findClose("~~", i + 2)
                        if (end > 0) {
                            flush(); i += 2
                            out += parse(style.copy(strike = true), "~~")
                        } else { buf.append("~~"); i += 2 }
                    }
                    (c == '*' || (c == '_' && (i == 0 || !s[i - 1].isLetterOrDigit()))) && opens(1) -> {
                        val mark = c.toString()
                        val end = findClose(mark, i + 1)
                        if (end > 0) {
                            flush(); i += 1
                            out += parse(style.copy(italic = true), mark)
                        } else { buf.append(c); i++ }
                    }
                    else -> { buf.append(c); i++ }
                }
            }
            flush()
            return out
        }

        /** A mark opens only when text follows it at once ("* item" is not italics). */
        private fun opens(len: Int) = i + len < s.length && !s[i + len].isWhitespace()

        /** A closing mark follows text, and `_` must not sit inside a word. */
        private fun closes(mark: String): Boolean {
            if (i == 0 || s[i - 1].isWhitespace()) return false
            if (mark == "_" || mark == "__") {
                val after = i + mark.length
                if (after < s.length && s[after].isLetterOrDigit()) return false
            }
            // "**" must not be read as two "*" closers.
            if (mark == "*" && s.startsWith("**", i)) return s.startsWith("***", i)
            return true
        }

        private fun findClose(mark: String, from: Int): Int {
            var j = from
            while (j < s.length) {
                if (s[j] == '`') {
                    val end = s.indexOf('`', j + 1)
                    if (end > 0) { j = end + 1; continue }
                }
                if (s.startsWith(mark, j) && j > from && !s[j - 1].isWhitespace()) {
                    if (mark == "*" && s.startsWith("**", j)) { j += 2; continue }
                    if ((mark == "_" || mark == "__") && j + mark.length < s.length && s[j + mark.length].isLetterOrDigit()) { j++; continue }
                    return j
                }
                j++
            }
            return -1
        }

        /** `[text](url)` at [i]: the label's spans and the url, or null. */
        private fun link(): Pair<List<InlineSpan>, String>? {
            val labelEnd = matching(i, '[', ']') ?: return null
            if (labelEnd + 1 >= s.length || s[labelEnd + 1] != '(') return null
            val urlEnd = matching(labelEnd + 1, '(', ')') ?: return null
            val url = s.substring(labelEnd + 2, urlEnd).trim().substringBefore(' ')
            if (url.isEmpty()) return null
            val label = Parser(s.substring(i + 1, labelEnd)).run()
            i = urlEnd + 1
            return label.ifEmpty { listOf(InlineSpan(url)) } to url
        }

        private fun matching(from: Int, open: Char, close: Char): Int? {
            var depth = 0
            for (j in from until s.length) {
                if (s[j] == open) depth++
                if (s[j] == close) {
                    depth--
                    if (depth == 0) return j
                }
                if (s[j] == '\n' && open == '(') return null
            }
            return null
        }
    }
}
