package cx.deco.android.features.voice

import java.text.Normalizer

/**
 * voice.readout, the words: what the voice says for an agent's Markdown. Code becomes "(código, veja no app)", a
 * link becomes its domain, a table "tabela com N linhas"; marks, headings and list bullets go. Until the server
 * sends an agent-written `speech`, the summary is the first ~300 characters cut at a sentence. Pure.
 */
object VoiceText {
    /** The summary's length (the server's `speech` limit, decocms/chat#901). */
    const val SUMMARY_MAX = 300

    /** The words the readout needs in the app's language ([VoicePhrases] builds them from the strings). */
    data class Words(
        val code: String,
        /** "tabela com %d linhas". */
        val table: (Int) -> String,
        /** "Opções: %s." */
        val options: (String) -> String,
        val or: String,
        /** An agent that finished without a post. */
        val done: String,
        /** "Claude está esperando você no terminal: %s". */
        val blocked: (String) -> String,
    )

    private val FENCE = Regex("(?m)^\\s*(```|~~~)[^\\n]*\\n[\\s\\S]*?(^\\s*\\1\\s*$|\\z)")
    private val IMAGE = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val LINK = Regex("\\[([^\\]]+)]\\(([^)\\s]+)[^)]*\\)")
    private val AUTOLINK = Regex("<(https?://[^>\\s]+)>")
    private val URL = Regex("\\bhttps?://[^\\s)\\]>]+")
    private val INLINE_CODE = Regex("`([^`\\n]+)`")
    private val HEADING = Regex("^#{1,6}\\s+")
    private val QUOTE = Regex("^>\\s?")
    private val BULLET = Regex("^([-*+]|\\d+[.)])\\s+(\\[[ xX]]\\s+)?")
    private val RULE = Regex("^([-*_]\\s*){3,}$")
    private val EMPHASIS = Regex("(\\*\\*|__|~~|(?<![\\w*])\\*(?=\\S)|(?<=\\S)\\*(?![\\w*]))")
    private val TABLE_SEPARATOR = Regex("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?$")
    private val SPACE = Regex("[ \\t]+")
    private val SENTENCE_END = Regex("(?<=[.!?…])\\s+")

    /** Inline code this short is said as is ("`make test`"); longer is code. */
    private const val SAYABLE_CODE = 30

    /** The whole message as speech: one paragraph of sentences. */
    fun readout(markdown: String, words: Words): String {
        val text = markdown.replace("\r\n", "\n").replace(FENCE, "\n${CODE_MARK}\n")
        val lines = text.lines()
        val out = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val raw = lines[i].trim()
            if (raw.startsWith("|")) {
                var rows = 0
                while (i < lines.size && lines[i].trim().startsWith("|")) {
                    if (!TABLE_SEPARATOR.matches(lines[i].trim())) rows++
                    i++
                }
                // The header is not a row.
                out += words.table((rows - 1).coerceAtLeast(1))
                continue
            }
            i++
            if (raw.isEmpty() || RULE.matches(raw)) continue
            if (raw == CODE_MARK) {
                out += words.code
                continue
            }
            val line = inline(raw.replace(HEADING, "").replace(QUOTE, "").replace(BULLET, ""), words).trim()
            if (line.isNotEmpty()) out += line
        }
        return out.joinToString(" ") { sentence(it) }.replace(SPACE, " ").trim()
    }

    /** The first [max] characters, cut at the end of a sentence (else a word, with "…"). */
    fun summary(speech: String, max: Int = SUMMARY_MAX): String {
        val text = speech.trim()
        if (text.length <= max) return text
        val sentences = text.split(SENTENCE_END)
        val kept = StringBuilder()
        for (s in sentences) {
            val next = if (kept.isEmpty()) s else "$kept $s"
            if (next.length > max) break
            kept.clear().append(next)
        }
        if (kept.isNotEmpty()) return kept.toString()
        val cut = text.take(max).substringBeforeLast(' ').trimEnd(',', ';', ':', ' ')
        return "$cut…"
    }

    /**
     * What the voice says for an agent's finished post: [speech] (the server's, when it sends one) or the summary
     * of [markdown], then the [options] of a choices message. The full text is the whole readout with the options.
     */
    fun reply(markdown: String, speech: String?, options: List<String>, words: Words): VoiceReply {
        val full = readout(markdown, words)
        val choices = if (options.isEmpty()) "" else words.options(list(options, words.or))
        val short = speech?.trim()?.takeIf { it.isNotEmpty() }?.let { summary(readout(it, words)) } ?: summary(full)
        fun with(text: String) = listOf(text, choices).filter { it.isNotBlank() }.joinToString(" ").ifBlank { words.done }
        return VoiceReply(summary = with(short), full = with(full))
    }

    fun blocked(note: String?, words: Words): VoiceReply {
        val text = words.blocked(note?.trim().orEmpty()).trim().trimEnd(':').trim()
        return VoiceReply(text, text)
    }

    /**
     * car.notifications' "Ouvir": a conversation notification's messages since your last one, each said after its
     * author's name when the author changes ("Claude de Dex: … Ana: …").
     */
    fun listen(conversation: cx.deco.android.features.notifications.Conversation, words: Words): String {
        val messages = conversation.messages.takeLastWhile { !it.self }
        var last: String? = null
        return messages.joinToString(" ") { m ->
            val said = readout(m.text, words)
            val named = if (m.author != last) "${m.name}: $said" else said
            last = m.author
            named
        }.trim()
    }

    /** "a, b ou c". */
    fun list(items: List<String>, or: String): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " $or " + items.last()
    }

    /** "github.com" for https://www.github.com/x/y. */
    fun domain(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':').removePrefix("www.")

    private fun inline(line: String, words: Words): String = line
        .replace(IMAGE) { it.groupValues[1] }
        .replace(LINK) { m ->
            val label = m.groupValues[1]
            if (URL.matches(label) || label == m.groupValues[2]) domain(m.groupValues[2]) else label
        }
        .replace(AUTOLINK) { domain(it.groupValues[1]) }
        .replace(URL) { domain(it.value) }
        .replace(INLINE_CODE) { m -> m.groupValues[1].takeIf { it.length <= SAYABLE_CODE } ?: words.code }
        .replace(EMPHASIS, "")

    /** A line as a sentence, so the summary can cut between lines. */
    private fun sentence(line: String): String =
        if (line.last() in ".!?…:;)") line else "$line."

    private const val CODE_MARK = "\u0000code\u0000"

    // The follow-up's yes / no ("Quer ouvir tudo?"): a short answer only; anything longer is a new message.

    private const val SHORT_ANSWER = 4
    private val YES = setOf("sim", "quero", "pode", "claro", "le", "leia", "ler", "tudo", "ouvir", "isso", "yes", "yeah", "yep", "sure", "read", "please", "all", "ok", "okay", "manda", "mande", "envia", "send", "go")
    private val CANCEL = setOf("cancela", "cancelar", "cancele", "para", "pare", "espera", "nao", "cancel", "stop", "wait", "no")
    private val NO = setOf("nao", "no", "nope", "chega", "deixa", "dispensa", "obrigado", "obrigada", "valeu", "thanks")

    fun isYes(text: String): Boolean {
        val words = answerWords(text) ?: return false
        return words.none { it in NO } && words.any { it in YES }
    }

    fun isNo(text: String): Boolean = answerWords(text)?.any { it in NO } == true

    /** "cancela", "não manda", "para": a short answer that stops a send being counted down. */
    fun isCancel(text: String): Boolean = answerWords(text)?.any { it in CANCEL } == true

    // voice.readout's language: an agent may answer in English in a Portuguese session (and the other way round).

    private val PT_WORDS = setOf(
        "que", "nao", "para", "com", "uma", "um", "os", "da", "dos", "das", "na", "nos", "em", "e",
        "voce", "isso", "esta", "esse", "essa", "mais", "mas", "como", "tem", "ja", "foi", "ser", "pra", "sim", "tudo",
        "agora", "aqui", "tambem", "pelo", "pela", "ao", "sao", "seu", "sua", "fiz", "feito", "pronto", "ou", "se",
    )
    private val EN_WORDS = setOf(
        "the", "and", "is", "are", "to", "of", "you", "it", "that", "this", "for", "with", "was", "be", "have", "has",
        "i", "we", "they", "not", "on", "in", "at", "your", "done", "will", "can", "all", "from", "there", "what",
        "which", "would", "should", "now", "here", "also", "an", "or", "if", "it's", "i'm", "don't",
    )
    private val PT_MARKS = Regex("[ãõçáéíóúâêôà]")

    /**
     * The language [text] is in, for the voice that reads it: English only when it plainly is (its common words
     * outnumber Portuguese's two to one, and no Portuguese accent marks), else Portuguese; too few words to tell =
     * [fallback]. Code, names and links count for neither.
     */
    fun language(text: String, fallback: VoiceLanguage = VoiceLanguage.PtBr): VoiceLanguage {
        val lower = text.lowercase()
        val marks = PT_MARKS.findAll(lower).count()
        val plain = Normalizer.normalize(lower, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val words = plain.split(Regex("[^a-z']+")).filter { it.isNotEmpty() }
        val pt = words.count { it in PT_WORDS } + marks
        val en = words.count { it in EN_WORDS }
        return when {
            pt + en < MIN_LANGUAGE_WORDS -> fallback
            en >= 2 * pt && en >= MIN_LANGUAGE_WORDS -> VoiceLanguage.En
            pt >= 2 * en -> VoiceLanguage.PtBr
            else -> fallback
        }
    }

    private const val MIN_LANGUAGE_WORDS = 2

    /** The greeting's part of the day: 5–11 morning, 12–17 afternoon, else evening. */
    enum class Daypart { Morning, Afternoon, Evening }

    fun daypart(hour: Int): Daypart = when (hour) {
        in 5..11 -> Daypart.Morning
        in 12..17 -> Daypart.Afternoon
        else -> Daypart.Evening
    }

    private fun answerWords(text: String): List<String>? {
        val plain = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val words = plain.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        return words.takeIf { it.isNotEmpty() && it.size <= SHORT_ANSWER }
    }
}
