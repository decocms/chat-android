package cx.deco.android.features.voice

import java.text.Normalizer

/**
 * voice.transcript: what a finished utterance may post as you. Whisper's text wins over the phone's recognizer, but
 * Whisper makes words up on a near-silent recording (the echo canceller's residue after the voice spoke, a barge-in
 * set off by the voice's own echo): it repeats its prompt ("Dex, Dex, Guilherme · Dié · Dex, Guilherme ·") or invents
 * a name salad ("Adela Rênis es, deco Service Show & Bangladesh…"). So before anything is sent:
 *
 * 1. Whisper's prompt ([hint]) is the thread's title in plain words and a few names, never the list of every room.
 * 2. Whisper's text is refused when it is mostly the prompt's words, has the title's "·", is only names, or is a name
 *    salad the phone's recognizer did not hear; then the recognizer's words go, if they are real words.
 * 3. Whisper's text needs your voice: with nothing from the recognizer it needs [MIN_VOICED_MS] of speech louder
 *    than the voice's echo; after a barge-in, [MIN_AFTER_BARGE_IN_MS] of it after the pre-roll.
 * 4. What was just read aloud ([echo]) is never sent back as yours.
 *
 * A refused turn is dropped quietly (the microphone opens again). Pure, so every rule is unit-tested.
 *
 * TODO(decocms/chat): `/stt` could return Whisper's `no_speech_prob` / `avg_logprob`; with them rule 3 could use
 * Whisper's own confidence instead of the loudness alone (a server change, not done here).
 */
object VoiceCheck {
    /** What the ear heard: [device] = the phone's recognizer's words, [whisper] = the server's transcript (null = none). */
    data class Utterance(
        val device: String,
        val whisper: String? = null,
        /** Milliseconds of your voice (speech frames louder than the voice's echo); null = not measured. */
        val voicedMs: Int? = null,
        /** The turn started as a barge-in on the speaker (its first 0.9 s were the guard's recording). */
        val bargeIn: Boolean = false,
    )

    enum class Drop { NoSpeechAfterBargeIn, NoSpeech, Hallucination, Echo }

    /** [text] to send (blank = nothing); [dropped] = why something heard was refused. */
    data class Verdict(val text: String, val dropped: Drop? = null)

    const val MIN_VOICED_MS = 400
    const val MIN_AFTER_BARGE_IN_MS = 300
    const val MAX_NAMES = 5
    private const val MAX_HINT = 200
    private const val HINT_SHARE = 0.7
    private const val SALAD_SHARE = 0.4
    private const val SALAD_NAMES = 3
    private const val AGREEMENT = 0.3
    private const val ECHO_SHARE = 0.6

    /** Whisper's initial prompt: the title's parts ("Sala · Thread" → "Sala, Thread"), then up to [MAX_NAMES] names, once each. */
    fun hint(title: String?, names: List<String> = emptyList()): String =
        (title.orEmpty().split(SEPARATORS) + names.take(MAX_NAMES))
            .map { it.replace(SEPARATOR_MARKS, " ").trim().trim('@', ',', ';', ':', '.').trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(", ")
            .take(MAX_HINT)

    /**
     * Whether Whisper is worth asking: a barge-in with no voice after the pre-roll, or nothing from the recognizer and
     * too little voice, would be refused anyway ([decide]).
     */
    fun worthWhisper(device: String, voicedMs: Int, bargeIn: Boolean): Boolean = when {
        bargeIn && voicedMs < MIN_AFTER_BARGE_IN_MS -> false
        device.isBlank() && voicedMs < MIN_VOICED_MS -> false
        else -> true
    }

    /** What goes out for [u]: [hint] = Whisper's prompt, [said] = what the voice read aloud lately. */
    fun decide(u: Utterance, hint: String, said: List<String>): Verdict {
        val device = u.device.trim()
        val whisper = u.whisper?.trim().orEmpty()
        if (device.isEmpty() && whisper.isEmpty()) return Verdict("")
        if (u.bargeIn && u.voicedMs != null && u.voicedMs < MIN_AFTER_BARGE_IN_MS) return Verdict("", Drop.NoSpeechAfterBargeIn)
        var dropped: Drop? = null
        val candidates = mutableListOf<String>()
        if (whisper.isNotEmpty()) {
            when {
                hallucinated(whisper, hint) -> dropped = Drop.Hallucination
                device.isEmpty() && u.voicedMs != null && u.voicedMs < MIN_VOICED_MS -> dropped = Drop.NoSpeech
                salad(whisper, hint) && !agrees(whisper, device) -> dropped = Drop.Hallucination
                else -> candidates += whisper
            }
        }
        if (device.isNotEmpty() && device != whisper && realWords(device, hint)) candidates += device
        for (c in candidates) {
            if (!echo(c, said)) return Verdict(c)
            dropped = Drop.Echo
        }
        return Verdict("", dropped ?: Drop.Hallucination)
    }

    /** Whisper repeating its prompt, or naming names: the title's "·", mostly the prompt's words, only names. */
    fun hallucinated(text: String, hint: String): Boolean {
        if (text.contains('·') || text.contains('•')) return true
        val tokens = words(text)
        if (tokens.isEmpty()) return true
        val prompt = words(hint).toSet()
        if (prompt.isNotEmpty() && tokens.count { it in prompt }.toDouble() / tokens.size >= HINT_SHARE) return true
        return onlyNames(text, hint)
    }

    /** Words that are not only names or punctuation ("sim" yes; "Dex, Guilherme" no). */
    fun realWords(text: String, hint: String): Boolean = words(text).isNotEmpty() && !onlyNames(text, hint)

    /**
     * Every word is a name: capitalized (or the prompt's) past a sentence's start, and a sentence's first word only
     * when it is the prompt's or comes again as a name ("Sim, Dex" has a real word; "Dex, Dex, Guilherme" none).
     */
    fun onlyNames(text: String, hint: String): Boolean {
        val tokens = cased(text)
        if (tokens.isEmpty()) return false
        val prompt = words(hint).toSet()
        val plain = tokens.map { plain(it.word) }
        tokens.forEachIndexed { i, t ->
            val p = plain[i]
            val name = when {
                t.word.first().isDigit() -> false
                !t.word.first().isUpperCase() -> false
                !t.initial -> true
                else -> p in prompt || plain.withIndex().any { (j, other) -> j != i && other == p }
            }
            if (!name) return false
        }
        return true
    }

    /** Many names among few words (past a sentence's start: capitalized, or the prompt's). */
    fun salad(text: String, hint: String): Boolean {
        val tokens = cased(text)
        if (tokens.isEmpty()) return false
        val prompt = words(hint).toSet()
        val names = tokens.count { t -> !t.initial && (t.word.first().isUpperCase() || plain(t.word) in prompt) }
        return names >= SALAD_NAMES && names.toDouble() / tokens.size >= SALAD_SHARE
    }

    /** The recognizer heard much of what Whisper wrote. */
    private fun agrees(whisper: String, device: String): Boolean {
        val w = words(whisper)
        val d = words(device).toSet()
        if (w.isEmpty() || d.isEmpty()) return false
        return w.count { it in d }.toDouble() / w.size >= AGREEMENT
    }

    /**
     * [text] is the voice's own words coming back ([said]: what it read aloud lately): its word pairs mostly in one of
     * them, or (one or two words) said there in that order; a short answer ("sim", "não", "cancela") never is.
     */
    fun echo(text: String, said: List<String>): Boolean {
        val tokens = words(text)
        if (tokens.isEmpty()) return false
        val short = tokens.size <= 2
        if (short && (VoiceText.isYes(text) || VoiceText.isNo(text) || VoiceText.isCancel(text))) return false
        return said.any { s ->
            val read = words(s)
            when {
                read.isEmpty() -> false
                contiguous(tokens, read) -> true
                short -> false
                else -> {
                    val pairs = read.zipWithNext().toSet()
                    val mine = tokens.zipWithNext()
                    mine.count { it in pairs }.toDouble() / mine.size >= ECHO_SHARE
                }
            }
        }
    }

    private fun contiguous(needle: List<String>, hay: List<String>): Boolean {
        if (needle.size > hay.size) return false
        for (i in 0..hay.size - needle.size) if (hay.subList(i, i + needle.size) == needle) return true
        return false
    }

    /** Lowercase, accents off, letters and digits only. */
    fun words(text: String): List<String> = plain(text).split(NON_WORD).filter { it.isNotEmpty() }

    private fun plain(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")

    private data class Cased(val word: String, val initial: Boolean)

    /** The words as written, each marked when it starts a sentence. */
    private fun cased(text: String): List<Cased> {
        val out = mutableListOf<Cased>()
        var initial = true
        for (m in CASED_WORD.findAll(text)) {
            out += Cased(m.value.trimEnd('\'', '’', '-'), initial)
            initial = false
            val after = text.substring(m.range.last + 1).takeWhile { !it.isLetterOrDigit() }
            if (after.any { it in ".!?…" }) initial = true
        }
        return out
    }

    private val SEPARATORS = Regex("\\s*[·•|/—–,;]\\s*|\\s+-\\s+")
    private val SEPARATOR_MARKS = Regex("[·•|]")
    private val NON_WORD = Regex("[^a-z0-9]+")
    private val MARKS = Regex("\\p{M}+")
    private val CASED_WORD = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'’-]*")
}
