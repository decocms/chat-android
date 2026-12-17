package cx.deco.android.features.chat

import java.text.Normalizer

/**
 * How well a typed @partial names a row of the @ list (lower is better), or null if it does not. A mirror of the
 * web's `mentionRank` (decocms/chat `web/features/composer/model.ts`) and of chat-ios `MentionRank`, the one rule of
 * the @ list on every client: 0 the exact @handle; 1 the start of the @handle; 2 the start of a word of the name;
 * 3 the start of the email before the @, or of a word of it or of the @handle (`claude` in `jdoe-claude`); 4 anywhere
 * in the @handle, the name or the email before the @, only from [SUBSTRING_MIN] typed characters. Case and accents
 * never count, and `.`, `_` and `-` in a handle are optional. The email's domain never counts, so a company's domain
 * does not match all of its people.
 */
object MentionRank {
    /** A substring match needs at least this many typed characters; one character matches only at a start. */
    const val SUBSTRING_MIN = 2

    private val marks = Regex("\\p{Mn}+")
    private val notTag = Regex("[^a-z0-9._-]")
    private val separators = Regex("[._-]")

    /** Lower case, accents off, spaces and punctuation kept: the words of a name stay apart (the web's `loose`). */
    fun loose(value: String): String = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD).replace(marks, "")

    /** Lower case, accents off, only [a-z0-9._-] (the web's `fold`). */
    fun fold(value: String): String = loose(value).replace(notTag, "")

    /** Without `.`, `_` and `-`: `@anaclaude` finds `@ana-claude`. */
    private fun compact(value: String) = value.replace(separators, "")

    private fun Char.isTagWord() = this in 'a'..'z' || this in '0'..'9'

    /** [query] at the start of a word of [text]: at its start or after a character that is not [a-z0-9]. */
    fun wordStart(text: String, query: String): Boolean {
        if (query.isEmpty()) return false
        val value = loose(text)
        var at = value.indexOf(query)
        while (at >= 0) {
            if (at == 0 || !value[at - 1].isTagWord()) return true
            at = value.indexOf(query, at + 1)
        }
        return false
    }

    fun rank(typed: String, handle: String, names: List<String>, email: String): Int? {
        val query = fold(typed)
        if (query.isEmpty()) return 0
        val tag = fold(handle)
        val tight = compact(query).ifEmpty { query }
        val words = names.filter { it.isNotEmpty() }
        val local = email.substringBefore('@').lowercase()
        if (tag == query || compact(tag) == tight) return 0
        if (tag.startsWith(query) || compact(tag).startsWith(tight)) return 1
        if (words.any { wordStart(it, query) }) return 2
        if (wordStart(tag, query) || wordStart(local, query)) return 3
        if (query.length >= SUBSTRING_MIN &&
            (compact(tag).contains(tight) || fold(local).contains(query) || words.any { fold(it).contains(query) })
        ) return 4
        return null
    }

    /** The emails of [members] that [typed] names, best first; a tie keeps the members' order. */
    fun people(typed: String, members: List<String>, handle: (String) -> String, name: (String) -> String): List<String> =
        members.mapIndexedNotNull { index, email ->
            rank(typed, handle(email), listOf(name(email)), email)?.let { Triple(it, index, email) }
        }.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }
}
