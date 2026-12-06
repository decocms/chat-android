package cx.deco.android.features.voice

import cx.deco.android.core.chat.ApiException
import java.io.InterruptedIOException

/**
 * voice.readout's cloud voice, the pure part: how a reply is cut for `POST /api/books/:id/tts` ([VoiceCloudChunks])
 * and when the phone's own voice reads instead ([VoiceCloudGate]). [VoiceCloudMouth] plays it.
 */
object VoiceCloudChunks {
    /** The first chunk: one short sentence, so its audio comes back and starts fast. */
    const val FIRST = 160

    /** The next ones: a few sentences each (fewer calls; each is fetched while the one before plays). */
    const val REST = 600

    /** The server's limit per call (decocms/chat `TTS_TEXT_MAX`). */
    const val MAX = 2_500

    /** Below this a cut at a comma or a space is too early: the cut goes at the limit's last space instead. */
    private const val MIN_CUT = 40
    private val SENTENCE = Regex("(?<=[.!?…;:])\\s+|\\n+")
    private val SPACE = Regex("\\s+")

    /** [text] as chunks in order: the first ≤ [first] characters, the rest ≤ [rest], each at a sentence end if it can. */
    fun split(text: String, first: Int = FIRST, rest: Int = REST): List<String> {
        val sentences = SENTENCE.split(text).map { it.replace(SPACE, " ").trim() }.filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        var current = StringBuilder()
        fun limit() = if (out.isEmpty()) first.coerceAtMost(MAX) else rest.coerceAtMost(MAX)
        fun flush() {
            if (current.isNotEmpty()) out += current.toString()
            current = StringBuilder()
        }
        for (sentence in sentences) {
            var left = sentence
            while (left.isNotEmpty()) {
                // The first chunk is one sentence (or its start) alone: it is what the person waits for.
                if (current.isNotEmpty() && (out.isEmpty() || current.length + 1 + left.length > limit())) flush()
                val room = limit() - current.length - (if (current.isEmpty()) 0 else 1)
                if (left.length <= room) {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(left)
                    left = ""
                } else {
                    val cut = cut(left, room)
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(left.substring(0, cut).trim())
                    left = left.substring(cut).trim()
                    flush()
                }
            }
        }
        flush()
        return out
    }

    /** Where to cut a sentence longer than [room]: after a comma, else at a space, else at [room]. */
    private fun cut(sentence: String, room: Int): Int {
        if (room <= 0) return sentence.length.coerceAtMost(1)
        val window = sentence.substring(0, room.coerceAtMost(sentence.length))
        val comma = window.lastIndexOf(", ")
        if (comma >= MIN_CUT) return comma + 1
        val space = window.lastIndexOf(' ')
        if (space >= MIN_CUT.coerceAtMost(room / 2)) return space
        return room
    }
}

/** Why a cloud chunk was not played. */
enum class VoiceCloudFailure {
    /** The server has no route yet (404/405/501): deco.chat not deployed with it. */
    Missing,

    /** The server has it but the provider is off (503 "tts unavailable", 402). */
    Unavailable,

    /** 401/403: the session or the room. */
    Refused,

    /** 429: too many calls this minute. */
    Limited,

    /** No first byte within [VoiceCloudGate.FIRST_BYTE_MS], or the whole chunk too slow. */
    Slow,

    /** The network, a 5xx, audio that does not play. */
    Broken;

    companion object {
        fun of(error: Throwable): VoiceCloudFailure = when {
            // OkHttp's read/call timeout ([cx.deco.android.core.chat.ChatApi.tts]); SocketTimeoutException is one.
            error is InterruptedIOException -> Slow
            error is ApiException -> when (error.status) {
                404, 405, 501 -> Missing
                402, 503 -> Unavailable
                401, 403 -> Refused
                429 -> Limited
                else -> Broken
            }
            else -> Broken
        }
    }
}

/**
 * When a line goes to the cloud voice and when to the phone's. The phone's when: the setting says so, offline, no
 * room to ask in, or a failure's pause is still on (a server without the route is asked again only after
 * [MISSING_PAUSE_MS], so a session never waits on it twice). Two slow or broken chunks in a row pause it too.
 */
class VoiceCloudGate(private val clock: () -> Long = System::currentTimeMillis) {
    private var pausedUntil = 0L
    private var misses = 0

    fun useCloud(enabled: Boolean, online: Boolean, room: String?): Boolean =
        enabled && online && !room.isNullOrBlank() && clock() >= pausedUntil

    fun succeeded() {
        misses = 0
    }

    fun failed(failure: VoiceCloudFailure) {
        val pause = when (failure) {
            VoiceCloudFailure.Missing -> MISSING_PAUSE_MS
            VoiceCloudFailure.Unavailable -> UNAVAILABLE_PAUSE_MS
            VoiceCloudFailure.Refused -> REFUSED_PAUSE_MS
            VoiceCloudFailure.Limited -> LIMITED_PAUSE_MS
            VoiceCloudFailure.Slow, VoiceCloudFailure.Broken -> if (++misses >= MISSES) FLAKY_PAUSE_MS else 0L
        }
        if (pause > 0) {
            misses = 0
            pausedUntil = maxOf(pausedUntil, clock() + pause)
        }
    }

    companion object {
        /** The first byte of a chunk later than this: the phone reads it (the person is waiting). */
        const val FIRST_BYTE_MS = 2_500L

        /** A whole chunk's download. */
        const val CHUNK_MS = 10_000L
        const val MISSING_PAUSE_MS = 30 * 60_000L
        const val UNAVAILABLE_PAUSE_MS = 15 * 60_000L
        const val REFUSED_PAUSE_MS = 5 * 60_000L
        const val LIMITED_PAUSE_MS = 30_000L
        const val FLAKY_PAUSE_MS = 2 * 60_000L
        const val MISSES = 2

        /** One for the app: what the voice session learned (no route yet) holds for "Ouvir" on a notification too. */
        val shared = VoiceCloudGate()
    }
}
