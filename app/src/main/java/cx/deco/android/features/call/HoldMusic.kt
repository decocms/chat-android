package cx.deco.android.features.call

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.net.URLEncoder

/** A song of deco.records (`GET /api/records`, shared/schemas.ts RecordSong). */
@Serializable
data class RecordSong(val slug: String, val title: String = "", val artist: String = "", val duration: Double = 0.0, val hue: Double = 0.0)

/** What the hold music's card draws (web holdMusic.ts HoldMusicView). */
data class HoldMusicView(
    /** The song of the moment (kept while someone else is in, so it resumes). */
    val song: RecordSong? = null,
    val playing: Boolean = false,
    /** Alone in the call, the song is about to start. */
    val waiting: Boolean = false,
    /** Turned off on this device. */
    val off: Boolean = false,
)

/**
 * call.hold-music, a port of decocms/chat web/features/call/holdMusic.ts: alone in a call for a little while, I hear a
 * song of deco.records (decocms.com/records), like Slack's huddle music; it fades out the moment someone else comes
 * in, and comes back where it stopped if I am alone again. It plays on this device only, never into the call. It
 * belongs to the app's call ([CallHub]), so it goes on while I read another room. "Desligar a música" stays off on
 * this device. Main thread only; [timers], [player] and [storage] are given so the JVM tests drive it.
 */
class HoldMusic(
    private val scope: CoroutineScope,
    private val load: suspend () -> List<RecordSong>,
    private val player: () -> Player,
    private val timers: Timers,
    private val storage: Storage,
    private val random: () -> Double = Math::random,
) {
    /** The audio element (web AudioLike). */
    interface Player {
        var volume: Float
        val ended: Boolean
        var onEnded: () -> Unit
        fun load(url: String)
        /** Plays (a new source from its start, else from where it paused). false: it could not. */
        fun play(): Boolean
        fun pause()
        fun clear()
    }

    interface Timers {
        fun set(ms: Long, fn: () -> Unit): Any
        fun clear(id: Any)
    }

    interface Storage {
        var off: Boolean
    }

    private val _state = MutableStateFlow(HoldMusicView(off = storage.off))
    val state: StateFlow<HoldMusicView> = _state.asStateFlow()

    private var session: Any? = null
    private var alone = false
    private var wait: Any? = null
    private var fade: Any? = null
    private var el: Player? = null
    private var songs: List<RecordSong>? = null
    private var epoch = 0

    private fun patch(next: (HoldMusicView) -> HoldMusicView) = _state.update(next)
    private fun wanted() = alone && !_state.value.off

    private fun fadeTo(target: Float, ms: Long, done: (() -> Unit)? = null) {
        fade?.let(timers::clear)
        fade = null
        val audio = el ?: return
        val steps = maxOf(1, Math.round(ms.toDouble() / FADE_STEP_MS).toInt())
        val from = audio.volume
        val by = (target - from) / steps
        var step = 0
        lateinit var tick: () -> Unit
        tick = {
            step++
            audio.volume = (if (step >= steps) target else from + by * step).coerceIn(0f, 1f)
            if (step >= steps) {
                fade = null
                done?.invoke()
            } else {
                fade = timers.set(FADE_STEP_MS, tick)
            }
        }
        fade = timers.set(FADE_STEP_MS, tick)
    }

    private fun start(song: RecordSong?, resume: Boolean) {
        song ?: return
        val audio = el ?: player().also { made ->
            el = made
            made.onEnded = {
                val all = songs
                if (wanted() && all != null) start(nextSong(all, _state.value.song?.slug.orEmpty(), random), false)
                else patch { it.copy(playing = false) }
            }
        }
        if (!resume) audio.load(songAudio(song))
        audio.volume = 0f
        patch { it.copy(song = song, waiting = false) }
        if (!audio.play()) {
            // The device would not play it: the card offers play.
            patch { it.copy(playing = false) }
            return
        }
        if (!wanted()) return audio.pause()
        patch { it.copy(playing = true) }
        fadeTo(HOLD_VOLUME, FADE_IN_MS)
    }

    private fun begin() {
        wait = null
        if (!wanted()) return patch { it.copy(waiting = false) }
        val at = epoch
        scope.launch {
            if (songs == null) songs = runCatching { load() }.getOrDefault(emptyList()).ifEmpty { null }
            if (at != epoch || !wanted()) return@launch
            val all = songs ?: return@launch patch { it.copy(waiting = false) }
            val now = _state.value.song
            val audio = el
            // Someone came and went: the same song, from where it stopped.
            if (now != null && audio != null && !audio.ended) start(now, true)
            else start(nextSong(all, now?.slug.orEmpty(), random), false)
        }
    }

    private fun settle() {
        if (wanted()) {
            if (!_state.value.playing && wait == null) {
                wait = timers.set(HOLD_DELAY_MS) { begin() }
                patch { it.copy(waiting = true) }
            }
            return
        }
        epoch++
        wait?.let(timers::clear)
        wait = null
        patch { it.copy(waiting = false) }
        if (_state.value.playing) {
            patch { it.copy(playing = false) }
            val audio = el
            fadeTo(0f, FADE_OUT_MS) { audio?.pause() }
        }
    }

    /** Out of the call: silence, and the next call starts from a new song. */
    private fun stop() {
        epoch++
        alone = false
        wait?.let(timers::clear)
        fade?.let(timers::clear)
        wait = null
        fade = null
        el?.let {
            it.pause()
            it.clear()
        }
        patch { it.copy(song = null, playing = false, waiting = false) }
    }

    /** The app's call changed (web `live.subscribe`): another session (any identity of it), or none. */
    fun live(next: Any?) {
        if (next === session) return
        stop()
        session = next
    }

    /** The live call's view changed (web `call.state.subscribe`). */
    fun view(view: CallView) {
        alone = view.phase == CallView.Phase.In && view.others == 0
        settle()
    }

    /** "Desligar a música" / "Ligar a música": on this device, for the next calls too. */
    fun toggle() {
        val off = !_state.value.off
        storage.off = off
        patch { it.copy(off = off) }
        settle()
        // Turned on while alone: no second wait.
        val waiting = wait
        if (!off && alone && waiting != null) {
            timers.clear(waiting)
            begin()
        }
    }

    /** "Próxima música": another song now. */
    fun skip() {
        val all = songs ?: return
        if (!wanted()) return
        epoch++
        start(nextSong(all, _state.value.song?.slug.orEmpty(), random), false)
    }

    /** The sound did not start: a tap on the card plays it. */
    fun play() {
        val song = _state.value.song ?: return
        if (wanted() && !_state.value.playing) start(song, true)
    }

    companion object {
        /** Alone this long before the first song starts. */
        const val HOLD_DELAY_MS = 10_000L
        /** Quiet: the music is company, not a party. */
        const val HOLD_VOLUME = 0.3f
        const val FADE_IN_MS = 2_000L
        const val FADE_OUT_MS = 500L
        private const val FADE_STEP_MS = 50L
        const val RECORDS_ORIGIN = "https://www.decocms.com"

        fun songAudio(song: RecordSong) = "$RECORDS_ORIGIN/music/${song.slug}.mp3"
        fun songCover(song: RecordSong) = "$RECORDS_ORIGIN/music/${song.slug}.jpg"
        fun songLink(song: RecordSong) = "$RECORDS_ORIGIN/records?s=" + URLEncoder.encode(song.slug, "UTF-8").replace("+", "%20")

        /** The next song: at random, never the one that just played. */
        fun nextSong(songs: List<RecordSong>, last: String, random: () -> Double): RecordSong? {
            val pool = if (songs.size > 1) songs.filter { it.slug != last } else songs
            if (pool.isEmpty()) return null
            return pool[(Math.floor(random() * pool.size).toInt()) % pool.size]
        }
    }
}

/** The main thread's timers. */
class MainTimers : HoldMusic.Timers {
    private val handler = Handler(Looper.getMainLooper())
    override fun set(ms: Long, fn: () -> Unit): Any = Runnable { fn() }.also { handler.postDelayed(it, ms) }
    override fun clear(id: Any) = handler.removeCallbacks(id as Runnable)
}

/**
 * A song streamed with [MediaPlayer], on the call's audio route (voice communication), so it plays where the call
 * plays and never into it. A play() before it is prepared starts it once it is.
 */
class MediaHoldPlayer : HoldMusic.Player {
    private var media: MediaPlayer? = null
    private var prepared = false
    private var wantPlay = false
    override var ended = false
        private set
    override var onEnded: () -> Unit = {}
    override var volume: Float = 0f
        set(value) {
            field = value
            runCatching { media?.setVolume(value, value) }
        }

    override fun load(url: String) {
        clear()
        ended = false
        prepared = false
        media = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            setVolume(volume, volume)
            setOnPreparedListener {
                prepared = true
                if (wantPlay) runCatching { it.start() }
            }
            setOnCompletionListener {
                ended = true
                onEnded()
            }
            setOnErrorListener { _, _, _ ->
                ended = true
                true
            }
            runCatching {
                setDataSource(url)
                prepareAsync()
            }
        }
    }

    override fun play(): Boolean {
        val player = media ?: return false
        wantPlay = true
        if (prepared) return runCatching { player.start() }.isSuccess
        return true
    }

    override fun pause() {
        wantPlay = false
        if (prepared) runCatching { media?.pause() }
    }

    override fun clear() {
        wantPlay = false
        prepared = false
        media?.let { runCatching { it.release() } }
        media = null
    }
}
