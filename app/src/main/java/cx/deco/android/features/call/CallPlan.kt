package cx.deco.android.features.call

import cx.deco.android.core.chat.CallPeer
import cx.deco.android.core.chat.isCallRecorder

/** The pure rules of a call (decocms/chat web/features/call/session.ts, layout.ts, meet.ts). JVM-tested. */
object CallPlan {
    const val MIC = "mic"
    const val CAM = "cam"
    const val SCREEN = "screen"

    data class Wanted(val session: String, val name: String) {
        val key: String get() = "$session/$name"
    }

    data class Plan(val pull: List<Wanted>, val drop: List<String>)

    /**
     * Which tracks to start receiving and which to stop, from who is in the call and what this
     * device receives now ([pulled] keys "session/name"). [screenFrom]: the one session whose
     * screen is received (null: none); [cams]: cameras too (not while the app is in the background).
     */
    fun planTracks(peers: List<CallPeer>, mySession: String, pulled: Set<String>, screenFrom: String?, cams: Boolean): Plan {
        val wanted = LinkedHashMap<String, Wanted>()
        for (peer in peers) {
            if (peer.session == mySession || isCallRecorder(peer.email)) continue
            for (name in peer.tracks) {
                if (name == SCREEN && peer.session != screenFrom) continue
                if (name == CAM && !cams) continue
                val track = Wanted(peer.session, name)
                wanted[track.key] = track
            }
        }
        return Plan(
            pull = wanted.filterKeys { it !in pulled }.values.toList(),
            drop = pulled.filter { it !in wanted },
        )
    }

    /** One screen is received at a time: the one chosen ([watching], an email), else the first. */
    fun screenFrom(peers: List<CallPeer>, mySession: String, watching: String, none: Boolean): String? {
        if (none) return null
        val sharers = peers.filter { it.session != mySession && SCREEN in it.tracks && !isCallRecorder(it.email) }
        return (sharers.firstOrNull { it.email == watching } ?: sharers.firstOrNull())?.session
    }

    /** Opus stops sending in silence (DTX) when the other side's description asks for it. */
    fun withDtx(sdp: String): String =
        Regex("""(?m)^a=fmtp:(\d+) (.*useinbandfec=1.*?)(\r?)$""").replace(sdp) { m ->
            val params = m.groupValues[2]
            if ("usedtx" in params) m.value else "a=fmtp:${m.groupValues[1]} $params;usedtx=1${m.groupValues[3]}"
        }

    /** How many other people are in the call (my other devices and the recorder don't count). */
    fun others(peers: List<CallPeer>, me: String): Int =
        peers.map { it.email }.filter { it != me && !isCallRecorder(it) }.distinct().size

    /** The people on the stage, in the room's order, me first; each once, never the recorder. */
    fun people(peers: List<CallPeer>, me: String): List<CallPeer> {
        val seen = LinkedHashMap<String, CallPeer>()
        peers.filterNot { isCallRecorder(it.email) }.forEach { seen[it.email] = it }
        val list = seen.values.toList()
        return list.filter { it.email == me } + list.filter { it.email != me }
    }

    /** The recorder is in the call (the stage says "Gravando"). */
    fun recording(peers: List<CallPeer>): Boolean = peers.any { isCallRecorder(it.email) }

    // ---- the stage's grid (layout.ts) ----

    private const val MAX_COLUMNS = 4
    private const val MAX_ROWS = 4
    private const val RATIO = 16f / 9f

    data class Grid(val columns: Int, val rows: Int)

    /** The columns that give each of [count] 16:9 tiles the most room in a [width] × [height] stage. */
    fun grid(count: Int, width: Float, height: Float, gap: Float = 8f): Grid {
        val people = maxOf(1, count)
        var columns = 1
        var best = -1f
        val first = minOf((people + MAX_ROWS - 1) / MAX_ROWS, minOf(people, MAX_COLUMNS))
        for (c in first..minOf(people, MAX_COLUMNS)) {
            val rows = (people + c - 1) / c
            val w = maxOf(0f, (width - gap * (c - 1)) / c)
            val h = maxOf(0f, (height - gap * (rows - 1)) / rows)
            val size = minOf(w, h * RATIO)
            // A near tie goes to more columns: side by side reads better than stacked.
            if (size >= best * 0.93f) {
                best = size
                columns = c
            }
        }
        return Grid(columns, (people + columns - 1) / columns)
    }

    /** Each person's color index (0..5) in this call: their own, or the next free one (layout.ts callColors). */
    fun colors(emails: List<String>, count: Int = 6): Map<String, Int> {
        val taken = mutableSetOf<Int>()
        val out = LinkedHashMap<String, Int>()
        for (email in emails) {
            var index = colorIndex(email, count)
            var step = 0
            while (step < count && index in taken) {
                index = (index + 1) % count
                step++
            }
            taken += index
            if (taken.size >= count) taken.clear()
            out[email] = index
        }
        return out
    }

    /** FNV-1a then a final mix, as the web's: emails share their domain. */
    fun colorIndex(email: String, count: Int = 6): Int {
        var hash = 2166136261u
        for (ch in email) hash = (hash xor ch.code.toUInt()) * 16777619u
        hash = (hash xor (hash shr 16)) * 0x45d9f3bu
        return ((hash xor (hash shr 16)) % count.toUInt()).toInt()
    }

    // ---- speaking (session.ts measure) ----

    /** A level (0 to 1) that counts as a voice, and how long the mark stays after it. */
    const val SPEAK_LEVEL = 0.02
    const val SPEAK_HOLD_MS = 700L

    /** A level (0 to 1) as the meter shows it, 0 to 100: dB from -50 (silence) to 0, so a voice fills about half. */
    fun meter(rms: Double): Int =
        ((20 * kotlin.math.log10(if (rms > 0) rms else 1e-6) + 50) * 2).coerceIn(0.0, 100.0).toInt()

    /** Who is speaking now, from when each person was last heard over [SPEAK_LEVEL]. */
    fun speaking(heard: Map<String, Long>, now: Long): Set<String> =
        heard.filterValues { now - it < SPEAK_HOLD_MS }.keys

    // ---- Google Meet (meet.ts) ----

    /** A Google Meet link, or "" when the text is not one. */
    fun meetLink(text: String): String =
        Regex("""^https://meet\.google\.com/[a-z0-9-]{3,40}(\?[\w=&%.-]*)?$""", RegexOption.IGNORE_CASE)
            .find(text.trim())?.value.orEmpty()

    /** The room message that takes a screen share to Google Meet: it mentions everyone else in the call. */
    fun meetMessage(peers: List<CallPeer>, me: String, handles: Map<String, String>, link: String, lead: String): String {
        val mentions = peers.map { it.email }.distinct()
            .filter { it != me && !isCallRecorder(it) }
            .map { "@" + (handles[it] ?: it.substringBefore('@')).removePrefix("@") }
        return (listOf(lead.replace("{link}", link)) + mentions).joinToString(" ")
    }
}
