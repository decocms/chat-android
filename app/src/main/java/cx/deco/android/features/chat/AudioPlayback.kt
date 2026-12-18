package cx.deco.android.features.chat

import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * chat.attachments: an audio file plays right in its card, as the web's `<audio controls>` and iOS's play button.
 * A tap on ▶ (or on the card) downloads the file once and plays it; a tap while playing pauses, the next resumes;
 * at the end it stops and the next tap plays it again from the start. A tap while it loads does nothing; if the
 * download or the decoder fails, the next tap tries again.
 *
 * The rules are here, without Android, so they are JVM-tested; [open] makes the real player ([MediaPlayerAudio]).
 */
class AudioPlayback(private val scope: CoroutineScope, private val open: suspend () -> Player) {
    /** What plays the sound: MediaPlayer on the device, a fake in tests. */
    interface Player {
        fun start()
        fun pause()
        fun seekTo(ms: Int)
        fun release()
        /** Where it is and how long it is, in ms (0 while unknown). */
        val position: Int
        val duration: Int
        /** [block] runs (on the main thread) when it reaches the end. */
        fun onEnd(block: () -> Unit)
    }

    enum class Phase { Idle, Loading, Playing, Paused, Failed }

    var phase by mutableStateOf(Phase.Idle)
        private set

    /** Whether it reached the end: the next play starts over. */
    private var ended = false
    private var released = false
    private var available = true
    private var playWhenLoaded = false
    private var player: Player? = null

    val playing: Boolean get() = phase == Phase.Playing
    val position: Int get() = player?.position ?: 0
    val duration: Int get() = player?.duration ?: 0

    /** ▶ / ❚❚: the one action of the card. */
    fun toggle() {
        if (released || !available) return
        when (phase) {
            Phase.Loading -> Unit
            Phase.Playing -> {
                player?.pause()
                phase = Phase.Paused
            }
            Phase.Paused, Phase.Idle, Phase.Failed -> {
                val current = player
                if (current == null) load() else play(current)
            }
        }
    }

    /** Preserve the playhead and cancel pending autoplay when the fold covers the controls. */
    fun setAvailable(value: Boolean) {
        available = value
        if (value) return
        playWhenLoaded = false
        if (playing) {
            player?.pause()
            phase = Phase.Paused
        }
    }

    private fun play(current: Player) {
        if (ended) {
            current.seekTo(0)
            ended = false
        }
        current.start()
        phase = Phase.Playing
    }

    private fun load() {
        playWhenLoaded = true
        phase = Phase.Loading
        scope.launch {
            val opened = try {
                open()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            when {
                opened == null -> if (!released) phase = Phase.Failed
                // The card left the screen while it loaded.
                released -> opened.release()
                else -> {
                    player = opened
                    opened.onEnd {
                        ended = true
                        if (!released) phase = Phase.Paused
                    }
                    if (playWhenLoaded) play(opened) else phase = Phase.Paused
                }
            }
        }
    }

    /** The card left the screen: stop and let go of the player. */
    fun release() {
        released = true
        player?.release()
        player = null
        phase = Phase.Idle
    }

    companion object {
        /** "1:05": a time in the card, from ms. */
        fun clock(ms: Int): String {
            val seconds = (ms.coerceAtLeast(0) + 500) / 1000
            return "%d:%02d".format(seconds / 60, seconds % 60)
        }
    }
}

/** [AudioPlayback.Player] on Android's MediaPlayer, for a file already downloaded. */
class MediaPlayerAudio private constructor(private val media: MediaPlayer) : AudioPlayback.Player {
    override fun start() = media.start()
    override fun pause() = media.pause()
    override fun seekTo(ms: Int) = media.seekTo(ms)
    override fun release() = media.release()
    override val position: Int get() = runCatching { media.currentPosition }.getOrDefault(0)
    override val duration: Int get() = runCatching { media.duration }.getOrDefault(0).coerceAtLeast(0)
    override fun onEnd(block: () -> Unit) = media.setOnCompletionListener { block() }

    companion object {
        /**
         * Prepares [file] off the main thread (MediaPlayer, made here, calls back on the main looper). The player is
         * released here unless it is handed back: a card that leaves while `prepare()` runs cancels this, and
         * `withContext` then throws on its way back even though the player is ready.
         */
        suspend fun open(file: File): MediaPlayerAudio {
            val media = MediaPlayer()
            var handed = false
            try {
                withContext(Dispatchers.IO) {
                    media.setDataSource(file.absolutePath)
                    media.prepare()
                }
                handed = true
                return MediaPlayerAudio(media)
            } finally {
                if (!handed) media.release()
            }
        }
    }
}
