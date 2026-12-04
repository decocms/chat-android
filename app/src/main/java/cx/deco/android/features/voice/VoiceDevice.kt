package cx.deco.android.features.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.features.chat.DictationText
import cx.deco.android.features.notifications.ChimeTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Locale

/**
 * The phone's ear for the voice mode: speech on the device, refined on the server (the web's dictation,
 * web/features/composer/dictation.ts). It records the microphone itself (16 kHz PCM) and, on Android 13+, feeds
 * the same audio to the phone's SpeechRecognizer (`EXTRA_AUDIO_SOURCE`) for the live words; when the turn ends
 * (the recognizer's end of speech, or [Endpointer]'s ~1.2 s of quiet) the recording goes to Whisper
 * (`POST /api/books/:id/stt`) and its text wins. No recognizer, or one that fails: Whisper alone. Below Android 13
 * the recognizer has the microphone (as the composer's dictation, features/chat/Dictation.kt) and its text is the
 * final one; if it fails, the next turns record for Whisper. Nothing is stored.
 *
 * Hands-free: one utterance per [listen]; [VoiceModel] opens the next one. With nothing said the recognizer's
 * "no match" or "speech timeout" only starts it over on the same recording (no sound, no gap). The microphone is the
 * communication source, so in the session's communication mode the phone's echo canceller takes the voice out.
 *
 * Not Google Assistant (blocked by some Workspace admins): only the recognition service and the app's own audio.
 */
class AndroidEar(
    private val context: Context,
    private val api: ChatApi,
    /** Whisper's language: "pt" or "en". */
    private val lang: String,
    private val locale: Locale,
    /** Words to expect (room and thread names): Whisper's initial prompt. */
    private val prompt: () -> String,
    /** How long a pause ends what you say (Settings). */
    private val silenceMs: () -> Int = { VoiceSettings.SILENCE_MS },
) : Ear {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var turn: Turn? = null
    /** The recognizer failed once: this session records for Whisper only. */
    private var recognizerBroken = false

    override fun listen(room: String?, events: (Ear.Event) -> Unit) {
        turn?.cancel()
        turn = null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            events(Ear.Event.Failed(EarProblem.Blocked))
            return
        }
        turn = Turn(room, events).also { it.start() }
    }

    override fun cancel() {
        turn?.cancel()
        turn = null
    }

    override fun release() {
        cancel()
        scope.cancel()
    }

    private fun recognizerIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)

    private inner class Turn(private val room: String?, private val events: (Ear.Event) -> Unit) {
        private var text = DictationText("")
        private var recognizer: SpeechRecognizer? = null
        private var record: AudioRecord? = null
        private var pump: Thread? = null
        @Volatile private var pipe: OutputStream? = null
        private val pcm = ByteArrayOutputStream()
        private val endpointer = Endpointer(silenceMs = silenceMs(), waitMs = WAIT_MS)
        @Volatile private var recording = false
        private var ownMic = false
        private var finishing = false
        private var over = false

        fun start() {
            val useRecognizer = !recognizerBroken && SpeechRecognizer.isRecognitionAvailable(context)
            if (useRecognizer && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                startRecognizer(null)
                return
            }
            if (!startMic()) {
                deliverFailure(EarProblem.Unavailable)
                return
            }
            if (useRecognizer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) piped()
        }

        /** The recognizer reads our recording through a pipe (Android 13+). */
        private fun piped() {
            runCatching {
                val (read, write) = ParcelFileDescriptor.createPipe()
                pipe = ParcelFileDescriptor.AutoCloseOutputStream(write)
                startRecognizer(read)
                read.close()
            }.onFailure { recognizerBroken = true }
        }

        /** Nothing said yet and the recognizer gave up: a new one on the same recording. */
        private fun restartRecognizer() {
            runCatching { pipe?.close() }
            pipe = null
            releaseRecognizer(cancel = true)
            piped()
        }

        @SuppressLint("MissingPermission") // listen() checked RECORD_AUDIO.
        private fun startMic(): Boolean {
            val min = AudioRecord.getMinBufferSize(VoiceAudio.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return false
            val r = try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, VoiceAudio.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, FRAME_BYTES * 8))
            } catch (_: Exception) {
                return false
            }
            if (r.state != AudioRecord.STATE_INITIALIZED) {
                r.release()
                return false
            }
            try {
                r.startRecording()
            } catch (_: Exception) {
                r.release()
                return false
            }
            record = r
            ownMic = true
            recording = true
            pump = Thread({ pumpLoop(r) }, "voice-mic").apply { start() }
            return true
        }

        private fun pumpLoop(r: AudioRecord) {
            val frame = ByteArray(FRAME_BYTES)
            var sinceLevel = 0
            while (recording) {
                val n = r.read(frame, 0, frame.size)
                if (n <= 0) continue
                if (pcm.size() + n <= VoiceAudio.MAX_BYTES) pcm.write(frame, 0, n)
                pipe?.let { out ->
                    try {
                        out.write(frame, 0, n)
                    } catch (_: IOException) {
                        pipe = null
                    }
                }
                val rms = VoiceAudio.rms(frame, n)
                sinceLevel += FRAME_MS
                if (sinceLevel >= LEVEL_EVERY_MS) {
                    sinceLevel = 0
                    val level = VoiceAudio.level(rms)
                    main.post { if (!over) events(Ear.Event.Level(level)) }
                }
                if (endpointer.feed(rms, FRAME_MS)) {
                    main.post { finish() }
                    break
                }
            }
        }

        private fun startRecognizer(source: ParcelFileDescriptor?) {
            val r = SpeechRecognizer.createSpeechRecognizer(context)
            r.setRecognitionListener(Listener())
            val intent = recognizerIntent()
            if (source != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VoiceAudio.RATE)
            }
            recognizer = r
            r.startListening(intent)
        }

        /** The turn is over: stop the microphone, then Whisper (or the recognizer's words). */
        fun finish() {
            if (finishing || over) return
            finishing = true
            stopMic()
            if (!ownMic) {
                // The recognizer has the microphone: its final words come in onResults.
                recognizer?.stopListening()
                main.postDelayed({ deliver(text.heard) }, RECOGNIZER_GRACE_MS)
                return
            }
            val audio = pcm.toByteArray()
            val worth = audio.size >= VoiceAudio.MIN_BYTES && (endpointer.heardSpeech || text.heard.isNotBlank())
            if (room == null || !worth) {
                deliver(text.heard)
                return
            }
            scope.launch {
                val refined = try {
                    withTimeoutOrNull(WHISPER_TIMEOUT_MS) { api.stt(room, VoiceAudio.wav(audio), "audio/wav", lang, prompt()) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                deliver(refined?.takeIf { it.isNotBlank() } ?: text.heard)
            }
        }

        fun cancel() {
            over = true
            stopMic()
            releaseRecognizer(cancel = true)
        }

        private fun stopMic() {
            recording = false
            runCatching { pipe?.close() }
            pipe = null
            record?.let { r ->
                runCatching { r.stop() }
                pump?.join(PUMP_JOIN_MS)
                r.release()
            }
            record = null
            pump = null
        }

        private fun deliver(heard: String) {
            if (over) return
            over = true
            releaseRecognizer(cancel = false)
            events(Ear.Event.Heard(heard))
        }

        private fun deliverFailure(problem: EarProblem) {
            if (over) return
            over = true
            stopMic()
            releaseRecognizer(cancel = true)
            events(Ear.Event.Failed(problem))
        }

        private fun releaseRecognizer(cancel: Boolean) {
            recognizer?.let {
                runCatching { if (cancel) it.cancel() }
                runCatching { it.destroy() }
            }
            recognizer = null
        }

        private inner class Listener : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) {
                val heard = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                if (over) return
                text = text.partial(heard)
                events(Ear.Event.Partial(text.heard))
            }

            override fun onResults(results: Bundle?) {
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (over) return
                text = text.finish(heard)
                if (text.heard.isNotBlank()) events(Ear.Event.Partial(text.heard))
                if (!ownMic) deliver(text.heard) else finish()
            }

            override fun onError(error: Int) {
                if (over) return
                when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> deliverFailure(EarProblem.Blocked)
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> when {
                        // Quiet so far: listen on (the endpointer ends the turn when you speak and stop).
                        ownMic && !endpointer.heardSpeech && !finishing -> restartRecognizer()
                        // Nothing understood: with our own recording Whisper still gets a try.
                        ownMic -> finish()
                        else -> deliver(text.heard)
                    }
                    else -> {
                        recognizerBroken = true
                        releaseRecognizer(cancel = true)
                        when {
                            // Recording anyway: Whisper alone finishes this turn.
                            ownMic -> Unit
                            finishing -> deliver(text.heard)
                            // The recognizer had the microphone: record for Whisper now.
                            !startMic() -> deliverFailure(EarProblem.Failed)
                        }
                    }
                }
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (!ownMic && !over) events(Ear.Event.Level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)))
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }
    }

    private companion object {
        /** Quiet this long and the turn starts over (the model opens the next one at once). */
        const val WAIT_MS = 30_000
        const val FRAME_MS = 20
        const val FRAME_BYTES = VoiceAudio.RATE * 2 * FRAME_MS / 1000
        const val LEVEL_EVERY_MS = 60
        const val WHISPER_TIMEOUT_MS = 15_000L
        const val RECOGNIZER_GRACE_MS = 2_000L
        const val PUMP_JOIN_MS = 300L
    }
}

/**
 * The phone's voice for the voice mode: TextToSpeech in the app's language at the chosen speed, and three short
 * earcons (sent, started, done). Both play as voice communication, so they go where the session's audio route
 * (earpiece, speaker, wired or Bluetooth headset) sends the call's sound.
 */
class AndroidMouth(
    context: Context,
    private val locale: Locale,
    private val rate: () -> Float = { 1f },
    private val usage: Int = AudioAttributes.USAGE_VOICE_COMMUNICATION,
) : Mouth, TextToSpeech.OnInitListener {
    private val main = Handler(Looper.getMainLooper())
    private val tts = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var failed = false
    private var pending: Pair<String, () -> Unit>? = null
    private val callbacks = mutableMapOf<String, () -> Unit>()
    private var next = 0

    override fun onInit(status: Int) {
        main.post {
            if (status != TextToSpeech.SUCCESS) {
                failed = true
                pending?.second?.invoke()
                pending = null
                return@post
            }
            runCatching {
                tts.language = locale
                tts.setAudioAttributes(
                    AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) = finished(utteranceId)
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = finished(utteranceId)
                    override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId)
                    // Cut by hush() or the next line: its done is dropped (the flow has moved on).
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        main.post { callbacks.remove(utteranceId) }
                    }
                })
            }
            ready = true
            pending?.let { (text, done) -> speak(text, done) }
            pending = null
        }
    }

    private fun finished(id: String?) {
        main.post { callbacks.remove(id)?.invoke() }
    }

    override fun say(text: String, done: () -> Unit) {
        when {
            failed -> main.post(done)
            !ready -> pending = text to done
            else -> speak(text, done)
        }
    }

    private fun speak(text: String, done: () -> Unit) {
        val id = "voice-${next++}"
        callbacks[id] = done
        runCatching { tts.setSpeechRate(rate()) }
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            callbacks.remove(id)
            main.post(done)
        }
    }

    override fun hush() {
        pending = null
        callbacks.clear()
        if (ready) runCatching { tts.stop() }
    }

    override fun chime(earcon: Earcon) {
        runCatching {
            play(
                when (earcon) {
                    Earcon.Sent -> SENT
                    Earcon.Started -> STARTED
                    Earcon.Done -> DONE
                },
            )
        }
    }

    private fun play(pcm: ShortArray) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(if (usage == AudioAttributes.USAGE_VOICE_COMMUNICATION) usage else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(ChimeTone.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        track.setNotificationMarkerPosition(pcm.size)
        track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(t: AudioTrack) = t.release()
            override fun onPeriodicNotification(t: AudioTrack) = Unit
        })
        track.play()
    }

    override fun release() {
        hush()
        runCatching { tts.shutdown() }
    }

    private companion object {
        /** Sent: one short low note (E5). */
        val SENT by lazy { ChimeTone.pcm(notes = listOf(659.3 to 0.0)) }

        /** "Claude começou": two notes going up, a fifth (E5 → B5). */
        val STARTED by lazy { ChimeTone.pcm(notes = listOf(659.3 to 0.0, 987.8 to 0.1)) }

        /** The answer is in: the app's chime (A5 → E6). */
        val DONE by lazy { ChimeTone.pcm() }
    }
}
