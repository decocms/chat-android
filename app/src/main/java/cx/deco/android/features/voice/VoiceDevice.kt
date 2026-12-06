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
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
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
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.features.chat.DictationText
import cx.deco.android.features.notifications.ChimeTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * The phone's ear for the voice mode: speech on the device, refined on the server (the web's dictation,
 * web/features/composer/dictation.ts). It records the microphone itself (16 kHz PCM) and, on Android 13+, feeds
 * the same audio to the phone's SpeechRecognizer (`EXTRA_AUDIO_SOURCE`) for the live words; when the turn ends
 * (the recognizer's end of speech, [Endpointer]'s quiet after real speech, or live words that stopped changing) it
 * says so at once ([Ear.Event.Ending]: "Enviando…") and the recording goes to Whisper (`POST /api/books/:id/stt`),
 * whose text usually wins ([VoiceCheck] decides: it refuses Whisper's made-up words and the voice's own echo). With no
 * words from the recognizer and too little of your voice ([SpeechMeter]), Whisper is not even asked. No recognizer,
 * or one that fails: Whisper alone. Below Android 13 the recognizer has the
 * microphone (as the composer's dictation, features/chat/Dictation.kt) and its text is the final one; if it fails,
 * the next turns record for Whisper. Nothing is stored.
 *
 * Hands-free: one utterance per [listen]; [VoiceModel] opens the next one. With nothing said the recognizer's
 * "no match" or "speech timeout" only starts it over on the same recording (no sound, no gap). The microphone is the
 * communication source with the echo canceller and noise suppressor on (when the phone has them), so in the
 * session's communication mode the voice's own sound is mostly taken out.
 *
 * voice.barge-in: a guarding ear ([listen] with guard) records while the voice speaks, keeps the last
 * [PREROLL_MS] and runs [BargeIn] on each frame; when you talk over the voice it becomes an utterance on the same
 * recording, starting with those [PREROLL_MS] (your first words), and says [Ear.Event.BargeIn]. [promote] (the voice
 * finished) turns it into an utterance too, without the pre-roll (that was the voice).
 *
 * Not Google Assistant (blocked by some Workspace admins): only the recognition service and the app's own audio.
 */
class AndroidEar(
    private val context: Context,
    private val api: ChatApi,
    /** The language you speak ([VoiceLanguage], Settings): Whisper's and the recognizer's. */
    private val language: () -> VoiceLanguage,
    /** Words to expect (the thread's title, a few names: [VoiceCheck.hint]): Whisper's initial prompt. */
    private val prompt: () -> String,
    /** How long a pause ends what you say (Settings). */
    private val silenceMs: () -> Int = { VoiceSettings.SILENCE_MS },
) : Ear {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var turn: Turn? = null
    /** The recognizer failed once: this session records for Whisper only. */
    private var recognizerBroken = false

    override fun listen(room: String?, guard: Boolean, events: (Ear.Event) -> Unit) {
        turn?.cancel()
        turn = null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            events(Ear.Event.Failed(EarProblem.Blocked))
            return
        }
        turn = Turn(room, events, guard).also { it.start() }
    }

    override fun promote() {
        turn?.promote()
    }

    override fun voiceStarted() {
        turn?.voiceStarted()
    }

    override fun finish() {
        turn?.stop()
    }

    override fun cancel() {
        turn?.cancel()
        turn = null
    }

    override fun release() {
        cancel()
        scope.cancel()
    }

    private fun recognizerIntent(silence: Int): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language().locale.toLanguageTag())
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        // The recognizer's own end of speech, as short as ours (some recognizers ignore it: the stall check covers them).
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silence.toLong())
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silence.toLong())

    private fun canPipe(): Boolean =
        !recognizerBroken && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && SpeechRecognizer.isRecognitionAvailable(context)

    private inner class Turn(private val room: String?, private val events: (Ear.Event) -> Unit, guard: Boolean) {
        private val silence = silenceMs()
        private var text = DictationText("")
        private var recognizer: SpeechRecognizer? = null
        private var record: AudioRecord? = null
        private val effects = mutableListOf<AudioEffect>()
        private var pump: Thread? = null
        private val lock = Any()
        @Volatile private var pipe: OutputStream? = null
        private val pcm = ByteArrayOutputStream()
        @Volatile private var endpointer = Endpointer(silenceMs = silence, waitMs = WAIT_MS)
        @Volatile private var recording = false
        /** Only listening for a barge-in ([BargeIn]); the pump thread turns it off. */
        @Volatile private var guarding = guard
        @Volatile private var promoteAsked = false
        @Volatile private var voiceStarted = false
        private val bargeIn = BargeIn()
        /** Your voice in this turn (frames after a guard's pre-roll only; louder than the voice's echo at first). */
        @Volatile private var meter = SpeechMeter()
        /** The turn began by talking over the voice. */
        @Volatile private var bargedIn = false
        /** [Ear.Event.Speech] was said for this turn. */
        @Volatile private var speechSaid = false
        private val preroll = PcmRing(PREROLL_BYTES)
        private var ownMic = false
        private var finishing = false
        private var over = false
        /** Live words that stopped changing end the turn (a recognizer that endpoints late, a noisy street). */
        private val stall = Runnable { if (!finishing && !over && text.heard.isNotBlank()) finish() }

        fun start() {
            if (guarding) {
                // A guard always records itself: the recognizer joins only if you talk.
                if (!startMic()) deliverFailure(EarProblem.Unavailable)
                return
            }
            val useRecognizer = !recognizerBroken && SpeechRecognizer.isRecognitionAvailable(context)
            if (useRecognizer && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                startRecognizer(null)
                return
            }
            if (!startMic()) {
                deliverFailure(EarProblem.Unavailable)
                return
            }
            if (canPipe()) piped()
        }

        fun promote() {
            if (guarding) promoteAsked = true
        }

        fun voiceStarted() {
            if (guarding) voiceStarted = true
        }

        /** Muted: stop listening; what you said so far goes on to the transcript ([finish]), nothing said = blank. */
        fun stop() {
            if (over || finishing) return
            if (guarding) {
                stopMic()
                deliver("")
                return
            }
            finish()
        }

        /** The guard became an utterance (on the pump thread); here, on the main thread, the recognizer joins. */
        private fun promoted(fired: Boolean) {
            if (over) return
            if (fired) events(Ear.Event.BargeIn)
            if (canPipe()) piped(seed = fired)
        }

        /** The recognizer reads our recording through a pipe (Android 13+); [seed] = what was recorded so far first. */
        private fun piped(seed: Boolean = false) {
            runCatching {
                val (read, write) = ParcelFileDescriptor.createPipe()
                val out = ParcelFileDescriptor.AutoCloseOutputStream(write)
                startRecognizer(read)
                read.close()
                synchronized(lock) {
                    if (seed) out.write(pcm.toByteArray())
                    pipe = out
                }
            }.onFailure { recognizerBroken = true }
        }

        /** Nothing said yet and the recognizer gave up: a new one on the same recording. */
        private fun restartRecognizer() {
            synchronized(lock) {
                runCatching { pipe?.close() }
                pipe = null
            }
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
            cleanUp(r.audioSessionId)
            try {
                r.startRecording()
            } catch (_: Exception) {
                releaseEffects()
                r.release()
                return false
            }
            record = r
            ownMic = true
            recording = true
            pump = Thread({ pumpLoop(r) }, "voice-mic").apply { start() }
            return true
        }

        /** The echo canceller and the noise suppressor on the recording, where the phone has them. */
        private fun cleanUp(session: Int) {
            runCatching {
                if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(session)?.let { it.enabled = true; effects += it }
            }
            runCatching {
                if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(session)?.let { it.enabled = true; effects += it }
            }
        }

        private fun releaseEffects() {
            effects.forEach { runCatching { it.release() } }
            effects.clear()
        }

        private fun pumpLoop(r: AudioRecord) {
            val frame = ByteArray(FRAME_BYTES)
            var sinceLevel = 0
            while (recording) {
                val n = r.read(frame, 0, frame.size)
                if (n <= 0) continue
                val rms = VoiceAudio.rms(frame, n)
                if (guarding) {
                    preroll.write(frame, n)
                    if (voiceStarted) {
                        voiceStarted = false
                        bargeIn.playing()
                    }
                    val fired = bargeIn.feed(rms, FRAME_MS)
                    if (!fired && !promoteAsked) continue
                    // You talked over the voice (keep what you said so far), or it finished (start clean).
                    endpointer = Endpointer(silenceMs = silence, waitMs = WAIT_MS, speaking = fired)
                    // The voice's echo, as learned: right after it, only louder than that is your voice.
                    meter = SpeechMeter(echo = bargeIn.echo)
                    bargedIn = fired
                    if (fired) synchronized(lock) { pcm.write(preroll.toByteArray()) }
                    guarding = false
                    main.post { promoted(fired) }
                    continue
                }
                synchronized(lock) {
                    if (pcm.size() + n <= VoiceAudio.MAX_BYTES) pcm.write(frame, 0, n)
                    pipe?.let { out ->
                        try {
                            out.write(frame, 0, n)
                        } catch (_: IOException) {
                            pipe = null
                        }
                    }
                }
                sinceLevel += FRAME_MS
                if (sinceLevel >= LEVEL_EVERY_MS) {
                    sinceLevel = 0
                    val level = VoiceAudio.level(rms)
                    main.post { if (!over) events(Ear.Event.Level(level)) }
                }
                val ended = endpointer.feed(rms, FRAME_MS)
                meter.feed(rms, endpointer.lastSpeech, FRAME_MS)
                if (endpointer.heardSpeech && !speechSaid) {
                    speechSaid = true
                    main.post { if (!over) events(Ear.Event.Speech) }
                }
                if (ended) {
                    main.post { finish() }
                    break
                }
            }
        }

        private fun startRecognizer(source: ParcelFileDescriptor?) {
            val r = SpeechRecognizer.createSpeechRecognizer(context)
            r.setRecognitionListener(Listener())
            val intent = recognizerIntent(silence)
            if (source != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VoiceAudio.RATE)
            }
            recognizer = r
            r.startListening(intent)
        }

        /** The turn is over: stop the microphone, say so, then Whisper (or the recognizer's words). */
        fun finish() {
            if (finishing || over) return
            finishing = true
            main.removeCallbacks(stall)
            stopMic()
            if (!ownMic) {
                // The recognizer has the microphone: its final words come in onResults.
                if (text.heard.isNotBlank()) events(Ear.Event.Ending)
                recognizer?.stopListening()
                main.postDelayed({ deliver(text.heard) }, RECOGNIZER_GRACE_MS)
                return
            }
            val audio = synchronized(lock) { pcm.toByteArray() }
            val voiced = meter.voicedMs
            val worth = audio.size >= VoiceAudio.MIN_BYTES && (endpointer.heardSpeech || text.heard.isNotBlank()) &&
                VoiceCheck.worthWhisper(text.heard, voiced, bargedIn)
            if (room == null || !worth) {
                deliver(text.heard)
                return
            }
            events(Ear.Event.Ending)
            // With the recognizer's words in hand Whisper gets less time: a slow network does not hold the send.
            val timeout = if (text.heard.isNotBlank()) WHISPER_FALLBACK_TIMEOUT_MS else WHISPER_TIMEOUT_MS
            scope.launch {
                val refined = try {
                    withTimeoutOrNull(timeout) { api.stt(room, VoiceAudio.wav(audio), "audio/wav", language().whisper, prompt()) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                deliver(text.heard, whisper = refined)
            }
        }

        fun cancel() {
            over = true
            main.removeCallbacks(stall)
            stopMic()
            releaseRecognizer(cancel = true)
        }

        private fun stopMic() {
            recording = false
            synchronized(lock) {
                runCatching { pipe?.close() }
                pipe = null
            }
            record?.let { r ->
                runCatching { r.stop() }
                pump?.join(PUMP_JOIN_MS)
                r.release()
            }
            releaseEffects()
            record = null
            pump = null
        }

        /** [heard] = the recognizer's words, [whisper] = the server's; [VoiceCheck] (in the model) picks. */
        private fun deliver(heard: String, whisper: String? = null) {
            if (over) return
            over = true
            main.removeCallbacks(stall)
            releaseRecognizer(cancel = false)
            val measured = if (ownMic) meter.voicedMs else null
            events(Ear.Event.Heard(heard, whisper, measured, bargedIn))
        }

        private fun deliverFailure(problem: EarProblem) {
            if (over) return
            over = true
            main.removeCallbacks(stall)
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
                if (over || finishing) return
                val before = text.heard
                text = text.partial(heard)
                events(Ear.Event.Partial(text.heard))
                if (text.heard != before) {
                    main.removeCallbacks(stall)
                    main.postDelayed(stall, silence + if (ownMic) STALL_OWN_MIC_MS else STALL_MS)
                }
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
            override fun onBeginningOfSpeech() {
                // The recognizer has the microphone (below Android 13): its start of speech is your turn's.
                if (!ownMic && !over && !speechSaid) {
                    speechSaid = true
                    events(Ear.Event.Speech)
                }
            }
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
        const val WHISPER_FALLBACK_TIMEOUT_MS = 6_000L
        const val RECOGNIZER_GRACE_MS = 2_000L
        const val PUMP_JOIN_MS = 300L
        /** Beyond the pause setting, how long live words may stay the same before the turn ends. */
        const val STALL_MS = 300L
        const val STALL_OWN_MIC_MS = 900L
        /** What a guard keeps: the barge-in's [BargeIn.SUSTAIN_MS] and the start of the word before it. */
        const val PREROLL_MS = 900
        const val PREROLL_BYTES = VoiceAudio.RATE * 2 * PREROLL_MS / 1000
    }
}

/**
 * The phone's voice for the voice mode: TextToSpeech (Google's engine when the phone has it) at the chosen speed,
 * and three short earcons (sent, started, done). Both play as voice communication, so they go where the session's
 * audio route (earpiece, speaker, wired or Bluetooth headset) sends the call's sound.
 *
 * Each line is read by a voice of its own language ([VoiceText.language]: a reply plainly in English gets an English
 * voice, the rest [language]'s), the best one the phone has ([VoiceVoices.best]: pt-BR, installed, high quality, low
 * latency). Without a voice of [language]'s country [missing] says so: the voice screen offers to install it.
 */
class AndroidMouth(
    context: Context,
    /** The session's language (Settings): the voice of every line not plainly in the other one. */
    private val language: () -> VoiceLanguage,
    private val rate: () -> Float = { 1f },
    private val usage: Int = AudioAttributes.USAGE_VOICE_COMMUNICATION,
    private val online: () -> Boolean = { true },
) : Mouth, TextToSpeech.OnInitListener {
    private val main = Handler(Looper.getMainLooper())
    private val tts = TextToSpeech(context.applicationContext, this, VoiceVoices.GOOGLE_TTS)
    private var ready = false
    private var failed = false
    private var pending: Triple<String, () -> Unit, () -> Unit>? = null
    private val callbacks = mutableMapOf<String, () -> Unit>()
    private val starts = mutableMapOf<String, () -> Unit>()
    private var next = 0
    private var voices: List<Pair<VoiceVoices.Candidate, Voice>> = emptyList()
    private var current: Voice? = null

    private val _missing = MutableStateFlow<VoiceLanguage?>(null)
    /** The phone has no voice of the session's language and country (pt-BR): it reads with another accent. */
    val missing: StateFlow<VoiceLanguage?> = _missing.asStateFlow()

    override fun onInit(status: Int) {
        main.post {
            if (status != TextToSpeech.SUCCESS) {
                failed = true
                pending?.third?.invoke()
                pending = null
                return@post
            }
            runCatching {
                tts.setAudioAttributes(
                    AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        main.post { starts.remove(utteranceId)?.invoke() }
                    }
                    override fun onDone(utteranceId: String?) = finished(utteranceId)
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = finished(utteranceId)
                    override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId)
                    // Cut by hush() or the next line: its done is dropped (the flow has moved on).
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        main.post {
                            callbacks.remove(utteranceId)
                            starts.remove(utteranceId)
                        }
                    }
                })
            }
            loadVoices()
            ready = true
            pending?.let { (text, started, done) -> speak(text, started, done) }
            pending = null
        }
    }

    /** The phone's voices, and whether the session's language has one. */
    private fun loadVoices() {
        voices = runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet()).mapNotNull { v ->
            runCatching {
                VoiceVoices.Candidate(
                    name = v.name,
                    language = v.locale.language,
                    country = v.locale.country,
                    quality = v.quality,
                    latency = v.latency,
                    network = v.isNetworkConnectionRequired,
                    installed = TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in v.features.orEmpty(),
                ) to v
            }.getOrNull()
        }
        val lang = language()
        val supported = runCatching { tts.isLanguageAvailable(lang.locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        val own = VoiceVoices.hasOwn(voices.map { it.first }, lang) ||
            (voices.isEmpty() && (supported == TextToSpeech.LANG_COUNTRY_AVAILABLE || supported == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE))
        _missing.value = if (own) null else lang
    }

    /** Before a line: the voice of its language. */
    private fun voiceFor(text: String) {
        val lang = VoiceText.language(text, language())
        val best = VoiceVoices.best(voices.map { it.first }, lang, online())
        val voice = best?.let { b -> voices.firstOrNull { it.first == b }?.second }
        if (voice != null) {
            if (voice != current && runCatching { tts.setVoice(voice) }.getOrDefault(TextToSpeech.ERROR) == TextToSpeech.SUCCESS) current = voice
        } else {
            // No voice list (an older engine): the language, and the engine picks.
            current = null
            runCatching { tts.setLanguage(lang.locale) }
        }
    }

    private fun finished(id: String?) {
        main.post {
            starts.remove(id)
            callbacks.remove(id)?.invoke()
        }
    }

    override fun say(text: String, started: () -> Unit, done: () -> Unit) {
        when {
            failed -> main.post(done)
            !ready -> pending = Triple(text, started, done)
            else -> speak(text, started, done)
        }
    }

    private fun speak(text: String, started: () -> Unit, done: () -> Unit) {
        val id = "voice-${next++}"
        callbacks[id] = done
        starts[id] = started
        voiceFor(text)
        runCatching { tts.setSpeechRate(rate()) }
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            callbacks.remove(id)
            starts.remove(id)
            main.post(done)
        }
    }

    override fun hush() {
        pending = null
        callbacks.clear()
        starts.clear()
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
