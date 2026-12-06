package cx.deco.android.features.voice

import android.content.Context
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Log
import cx.deco.android.BuildConfig
import cx.deco.android.DecoApplication
import cx.deco.android.R
import cx.deco.android.core.Connectivity
import cx.deco.android.deco
import cx.deco.android.features.call.AudioKind
import cx.deco.android.features.call.CallAudio
import cx.deco.android.features.call.CallPrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import android.content.res.Configuration

/**
 * The app's one voice session (voice.session, voice.background), treated as a call: opening the voice mode starts
 * it, minimizing keeps it going ([VoiceService]: a foreground service with a call-style notification, Desligar and
 * Silenciar), and ✕ hangs it up. It holds the audio focus and the communication mode (the echo canceller, a
 * Bluetooth headset's microphone) and the audio route ([CallAudio], the call's: earpiece, speaker, wired, Bluetooth).
 */
class VoiceHub private constructor(private val app: DecoApplication) {
    private val _model = MutableStateFlow<VoiceModel?>(null)
    val model: StateFlow<VoiceModel?> = _model.asStateFlow()

    /** The voice screen is on (over the app); null = minimized. */
    private val _shown = MutableStateFlow<Request?>(null)
    val shown: StateFlow<Request?> = _shown.asStateFlow()

    /** What the screen was opened for: [dest] = the thread it was opened in (null = the router picks). */
    data class Request(val dest: VoiceDest?)

    val settings = VoiceSettingsStore(app)

    private val _audio = MutableStateFlow<CallAudio?>(null)
    /** The session's audio route (null = no session). */
    val audio: StateFlow<CallAudio?> = _audio.asStateFlow()

    private var backend: AppVoiceBackend? = null
    private val manager = app.getSystemService(AudioManager::class.java)
    private var headsetJob: Job? = null
    private var focus: AudioFocusRequest? = null

    /** Opens the voice screen. With a session going it shows it; opened in another thread, that thread is picked. */
    fun show(dest: VoiceDest?) {
        val current = _model.value
        if (current != null && dest != null) {
            val now = current.state.value.dest
            if (now == null || now.room != dest.room || now.thread != dest.thread) current.send(VoiceEvent.Pick(dest))
        }
        _shown.value = Request(dest)
    }

    /** Minimize: the screen goes, the session goes on. */
    fun hide() {
        _shown.value = null
    }

    private val _missingVoice = MutableStateFlow<VoiceLanguage?>(null)
    /** The phone has no voice of the session's language (pt-BR): the screen offers to install one. */
    val missingVoice: StateFlow<VoiceLanguage?> = _missingVoice.asStateFlow()
    private var missingJob: Job? = null

    /**
     * The session, built once: from the voice screen, in the foreground, with RECORD_AUDIO granted. It hears and
     * speaks the language of the settings (pt-BR unless chosen), not the phone's: the lines it says are in that
     * language too ([localized]).
     */
    fun start(dest: VoiceDest?, resources: Resources): VoiceModel {
        _model.value?.let { return it }
        val language = { settings.value.value.language }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val backend = AppVoiceBackend(app, scope, Connectivity.online, resources.getString(R.string.home_you)).also { backend = it }
        var session: VoiceModel? = null
        // Whisper's prompt: the thread's title and a few names (VoiceCheck.hint), never the list of every room.
        val ear = AndroidEar(app, app.api, language, prompt = {
            session?.hint() ?: VoiceCheck.hint(dest?.title)
        }, silenceMs = { settings.value.value.silenceMs })
        val phone = AndroidMouth(app, language, rate = { settings.value.value.rate }, online = { Connectivity.online.value })
        missingJob = app.appScope.launch { phone.missing.collect { _missingVoice.value = it } }
        val mouth = VoiceCloudMouth(
            phone, VoiceCloudMouth.fetch(app.api), AndroidCloudPlayer(), language,
            rate = { settings.value.value.rate }, enabled = { settings.value.value.cloud }, online = { Connectivity.online.value },
            room = { _model.value?.state?.value?.dest?.room ?: dest?.room ?: backend.anyRoom() },
        )
        val model = VoiceModel(
            scope, backend, ear, mouth, voicePhrases(localized(app, language())), dest,
            me = { app.me.state.value.me?.email }, readAll = settings.value.value.readAll, bargeIn = settings.value.value.bargeIn,
            dropped = { reason, text ->
                // What you said stays out of release logs: only why it was dropped.
                Log.d(TAG, if (BuildConfig.DEBUG) "dropped turn ($reason): $text" else "dropped turn ($reason)")
            },
        )
        session = model
        model.onDispose = backend::stop
        _model.value = model
        callAudio()
        watchHeadset(model)
        model.send(VoiceEvent.Open)
        VoiceService.start(app)
        app.appScope.launch {
            model.closed.first { it }
            end(model)
        }
        return model
    }

    /** The destination picker's rows. */
    suspend fun picks(): List<VoicePick> {
        val model = _model.value ?: return emptyList()
        return backend?.picks(model.state.value.context).orEmpty()
    }

    fun mute() {
        _model.value?.send(VoiceEvent.Mute)
    }

    /** The headset's button: cut the voice, else mute. */
    fun button() {
        _model.value?.send(VoiceEvent.Button)
    }

    fun hangUp() {
        _model.value?.send(VoiceEvent.HangUp)
    }

    /** Settings changed on the voice screen: saved, and the running session follows. */
    fun change(next: VoiceSettings) {
        val before = settings.value.value
        settings.update { next }
        val model = _model.value ?: return
        if (next.readAll != before.readAll) model.send(VoiceEvent.ReadAll(next.readAll))
        if (next.bargeIn != before.bargeIn) model.send(VoiceEvent.BargeInSetting(next.bargeIn))
    }

    fun readAll(on: Boolean) {
        settings.update { it.copy(readAll = on) }
        _model.value?.send(VoiceEvent.ReadAll(on))
    }

    private fun end(model: VoiceModel) {
        if (_model.value !== model) return
        _model.value = null
        backend = null
        unwatchHeadset()
        missingJob?.cancel()
        missingJob = null
        _missingVoice.value = null
        model.dispose()
        _audio.value?.stop()
        _audio.value = null
        focus?.let { manager?.abandonAudioFocusRequest(it) }
        focus = null
        VoiceService.stop(app)
        _shown.value = null
    }

    /** The communication mode, the route and the audio focus, for the session. */
    private fun callAudio() {
        val audio = CallAudio(app, CallPrefsStore(app))
        audio.start()
        _audio.value = audio
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setOnAudioFocusChangeListener { }
            .build()
        manager?.requestAudioFocus(request)
        focus = request
    }

    /** voice.barge-in: while the sound goes to a headset, the microphone listens while the voice reads. */
    private fun watchHeadset(model: VoiceModel) {
        val audio = _audio.value ?: return
        headsetJob = app.appScope.launch {
            audio.state.collect { model.send(VoiceEvent.Headset(VoiceRoute.headset(it.output))) }
        }
    }

    private fun unwatchHeadset() {
        headsetJob?.cancel()
        headsetJob = null
    }

    companion object {
        private const val TAG = "VoiceHub"
        @Volatile private var shared: VoiceHub? = null

        /**
         * It is your turn in the voice mode (your voice heard, the transcript or the send on its way: [VoiceFlow.userTurn]):
         * incoming notifications make no sound now.
         */
        val talking: Boolean get() = shared?.model?.value?.state?.value?.let(VoiceFlow::userTurn) == true

        /** The app's strings in [language] (the voice's lines follow the session's language, not the phone's). */
        fun localized(context: Context, language: VoiceLanguage): Resources {
            val config = Configuration(context.resources.configuration).apply { setLocale(language.locale) }
            return context.createConfigurationContext(config).resources
        }

        fun of(context: Context): VoiceHub = shared ?: synchronized(this) {
            shared ?: VoiceHub(context.deco).also { shared = it }
        }

        /** Only when built already (the service and the tile must not build it). */
        val current: VoiceHub? get() = shared
    }
}

/** The session's audio route, the pure part. */
object VoiceRoute {
    /** The voice goes to the ear only: the microphone may stay open while it speaks (barge-in). */
    fun headset(output: AudioKind): Boolean = output == AudioKind.Wired || output == AudioKind.Bluetooth || output == AudioKind.Usb
}
