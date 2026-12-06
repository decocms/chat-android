package cx.deco.android.features.voice

import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import cx.deco.android.core.chat.ChatApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** One chunk's audio from the server ([ChatApi.tts]). Throws on a failure ([VoiceCloudFailure.of] reads it). */
fun interface VoiceCloudFetch {
    suspend fun audio(room: String, text: String, lang: String): ByteArray
}

/** Plays one chunk. */
interface VoiceCloudPlayer {
    /** Plays [audio] at [rate]; [started] when its sound starts. true = it played to the end, false = it could not. */
    suspend fun play(audio: ByteArray, rate: Float, started: () -> Unit): Boolean

    /** Stops at once (a barge-in, the next line). */
    fun stop()
    fun release()
}

/**
 * voice.readout with the natural voice ("Voz: natural", [VoiceSettings.cloud]): the reply goes to the server's
 * ElevenLabs voice in chunks ([VoiceCloudChunks]: a short first one, so it starts fast), each fetched while the one
 * before plays. The phone's voice ([device]) reads when the setting is off, offline, with no room to ask in, while
 * [gate] pauses the cloud after a failure (no route yet: 404 until decocms/chat deploys it), or for whatever is left
 * of a reply when a chunk fails or has no first byte in [VoiceCloudGate.FIRST_BYTE_MS]. [hush] (a barge-in, the
 * flow moving on) stops the sound at once and drops the line's callbacks, as [AndroidMouth] does. The earcons and the
 * missing-voice notice stay the phone's.
 *
 * Same contract as [Mouth]: [say] replaces the line being said (its done is dropped); callbacks run on [scope]'s
 * thread (the main thread in the app).
 */
class VoiceCloudMouth(
    private val device: Mouth,
    private val fetch: VoiceCloudFetch,
    private val player: VoiceCloudPlayer,
    /** The session's language: a reply not plainly in the other one is sent as this ([VoiceText.language]). */
    private val language: () -> VoiceLanguage,
    private val rate: () -> Float = { 1f },
    /** "Voz: natural (nuvem)" in the voice settings. */
    private val enabled: () -> Boolean = { true },
    private val online: () -> Boolean = { true },
    /** The room the server checks you are in (the voice's destination, else one of yours). */
    private val room: () -> String?,
    private val gate: VoiceCloudGate = VoiceCloudGate.shared,
    /** Where the chunks are fetched and played; null = its own on the main thread, cancelled by [release]. */
    scope: CoroutineScope? = null,
) : Mouth {
    private val owned = scope == null
    private val scope: CoroutineScope = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    /** Bumped by each line and by [hush]: a callback of an older line is dropped. */
    private var ticket = 0

    override fun say(text: String, started: () -> Unit, done: () -> Unit) {
        stopCloud()
        val mine = ++ticket
        val room = room()
        val chunks = VoiceCloudChunks.split(text)
        if (chunks.isEmpty() || room == null || !gate.useCloud(enabled(), online(), room)) {
            device.say(text, started, done)
            return
        }
        // The phone's voice may be reading the line before (a fallback): this one replaces it.
        device.hush()
        val lang = VoiceText.language(text, language()).tag
        job = scope.launch {
            var sounded = false
            val start = {
                if (!sounded && mine == ticket) {
                    sounded = true
                    started()
                }
            }
            fun fetchAsync(i: Int): Deferred<Result<ByteArray>> = async {
                try {
                    Result.success(fetch.audio(room, chunks[i], lang))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
            var next = fetchAsync(0)
            for (i in chunks.indices) {
                val audio = next.await()
                val bytes = audio.getOrNull()
                if (bytes == null) {
                    gate.failed(VoiceCloudFailure.of(audio.exceptionOrNull() ?: IllegalStateException()))
                    fallBack(mine, chunks.drop(i), start, done)
                    return@launch
                }
                gate.succeeded()
                // The next chunk downloads while this one plays.
                if (i + 1 < chunks.size) next = fetchAsync(i + 1)
                if (!player.play(bytes, rate(), start)) {
                    next.cancel()
                    gate.failed(VoiceCloudFailure.Broken)
                    fallBack(mine, chunks.drop(i), start, done)
                    return@launch
                }
            }
            if (mine == ticket) {
                job = null
                done()
            }
        }
    }

    /** What the cloud could not say, read by the phone ([started] only if nothing sounded yet). */
    private fun fallBack(mine: Int, rest: List<String>, started: () -> Unit, done: () -> Unit) {
        if (mine != ticket) return
        job = null
        device.say(rest.joinToString(" "), started, done)
    }

    private fun stopCloud() {
        job?.cancel()
        job = null
        player.stop()
    }

    override fun hush() {
        ticket++
        stopCloud()
        device.hush()
    }

    override fun chime(earcon: Earcon) = device.chime(earcon)

    override fun release() {
        hush()
        player.release()
        device.release()
        if (owned) scope.cancel()
    }

    companion object {
        /** The app's: [ChatApi.tts] with the first-byte and chunk timeouts. */
        fun fetch(api: ChatApi) = VoiceCloudFetch { room, text, lang ->
            api.tts(room, text, lang, VoiceCloudGate.FIRST_BYTE_MS, VoiceCloudGate.CHUNK_MS)
        }
    }
}

/**
 * [VoiceCloudPlayer] on a MediaPlayer, from memory. It plays as [usage] (voice communication in the session), so it
 * goes where the session's route sends the call's sound (earpiece, speaker, wired or Bluetooth), like [AndroidMouth].
 * Main thread only.
 */
class AndroidCloudPlayer(private val usage: Int = AudioAttributes.USAGE_VOICE_COMMUNICATION) : VoiceCloudPlayer {
    private var current: MediaPlayer? = null

    override suspend fun play(audio: ByteArray, rate: Float, started: () -> Unit): Boolean = suspendCancellableCoroutine { cont ->
        stop()
        val mp = MediaPlayer()
        current = mp
        fun finish(ok: Boolean) {
            if (current === mp) current = null
            runCatching { mp.release() }
            if (cont.isActive) cont.resume(ok)
        }
        cont.invokeOnCancellation { if (current === mp) stop() }
        try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(Bytes(audio))
            mp.setOnPreparedListener { player ->
                if (current !== player) return@setOnPreparedListener
                // A speed set in the prepared state starts the playback; 1× just starts.
                val sped = rate != 1f && runCatching { player.playbackParams = player.playbackParams.setSpeed(rate) }.isSuccess
                if (!sped) player.start()
                started()
            }
            mp.setOnCompletionListener { finish(true) }
            mp.setOnErrorListener { _, _, _ ->
                finish(false)
                true
            }
            mp.prepareAsync()
        } catch (_: Exception) {
            finish(false)
        }
    }

    override fun stop() {
        val mp = current ?: return
        current = null
        runCatching { mp.stop() }
        runCatching { mp.release() }
    }

    override fun release() = stop()

    private class Bytes(private val data: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val n = minOf(size.toLong(), data.size - position).toInt()
            System.arraycopy(data, position.toInt(), buffer, offset, n)
            return n
        }

        override fun getSize(): Long = data.size.toLong()
        override fun close() = Unit
    }
}
