package cx.deco.android.features.chat

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * composer.dictation, the pure half: what the draft reads while you speak. The
 * draft as it was ([base]), then what was heard: finished phrases ([done]) and
 * the one being spoken ([partial]). Nothing is sent; "Descartar ditado" puts
 * [base] back.
 */
data class DictationText(val base: String, val done: List<String> = emptyList(), val partial: String = "") {
    val heard: String get() = (done + partial).filter { it.isNotBlank() }.joinToString(" ") { it.trim() }

    val text: String get() = join(base, heard)

    fun partial(text: String) = copy(partial = text)

    /** A phrase is over: it stays, and the next one starts empty. */
    fun finish(text: String) = copy(done = done + text.ifBlank { partial }, partial = "")

    companion object {
        fun join(base: String, heard: String): String = when {
            heard.isBlank() -> base
            base.isEmpty() || base.endsWith(' ') || base.endsWith('\n') -> base + heard
            else -> "$base $heard"
        }
    }
}

/** Why dictation stopped by itself: the microphone is blocked, or the recognizer gave up. */
enum class DictationStop { Blocked, Failed }

/**
 * The microphone button's live dictation: the phone's recognizer writes into the
 * draft as you speak ("Ouvindo…"), phrase after phrase, until "Parar de ditar"
 * (or Esc / ←). Without an on-device recognizer it falls back to the system's
 * speech screen, which returns one phrase.
 */
@Stable
class DictationController internal constructor(
    private val context: Context,
    private val draft: () -> String,
    /** Where the draft goes, taken when dictation starts: it stays with that thread. */
    private val writer: () -> (String) -> Unit,
    private val stopped: (DictationStop) -> Unit,
) {
    var listening by mutableStateOf(false)
        private set
    private var text: DictationText? = null
    private var write: (String) -> Unit = {}
    private var recognizer: SpeechRecognizer? = null
    internal var requestPermission: () -> Unit = {}
    internal var fallback: () -> Unit = {}

    fun toggle() = if (listening) stop() else start()

    fun start() {
        if (listening) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return fallback()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return requestPermission()
        }
        text = DictationText(draft())
        write = writer()
        listening = true
        listen()
    }

    /** "Parar de ditar": what was heard stays in the draft. */
    fun stop() {
        if (!listening) return
        listening = false
        recognizer?.stopListening()
        text?.let { t -> if (t.partial.isNotBlank()) write(t.finish("").text) }
        release()
    }

    /** "Descartar ditado": the draft goes back to what it was. */
    fun discard() {
        val base = text?.base
        listening = false
        recognizer?.cancel()
        release()
        if (base != null) write(base)
    }

    internal fun permissionResult(granted: Boolean) = if (granted) start() else stopped(DictationStop.Blocked)

    private fun listen() {
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
            it.setRecognitionListener(Listener())
            recognizer = it
        }
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true),
        )
    }

    private fun release() {
        recognizer?.destroy()
        recognizer = null
        text = null
    }

    internal fun dispose() {
        recognizer?.cancel()
        release()
        listening = false
    }

    private inner class Listener : RecognitionListener {
        override fun onPartialResults(partialResults: Bundle?) {
            val heard = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
            val t = text?.partial(heard) ?: return
            text = t
            write(t.text)
        }

        override fun onResults(results: Bundle?) {
            val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            val t = text?.finish(heard) ?: return
            text = t
            write(t.text)
            // A phrase ended; keep listening until "Parar de ditar".
            if (listening) listen() else release()
        }

        override fun onError(error: Int) {
            if (!listening) return
            when (error) {
                // Silence: listen again; the person stops when they are done.
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> listen()
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { stop(); stopped(DictationStop.Blocked) }
                else -> { stop(); stopped(DictationStop.Failed) }
            }
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}

/**
 * The composer's dictation. [draft] reads the draft now, [write] replaces it
 * (the same thread for the whole dictation), [stopped] tells why it stopped by
 * itself, [unavailable] = no recognizer at all.
 */
@Composable
fun rememberDictationController(
    draft: () -> String,
    write: (String) -> Unit,
    stopped: (DictationStop) -> Unit,
    unavailable: () -> Unit,
): DictationController {
    val context = LocalContext.current
    val currentDraft by rememberUpdatedState(draft)
    val currentWrite by rememberUpdatedState(write)
    val currentStopped by rememberUpdatedState(stopped)
    val controller = remember { DictationController(context, { currentDraft() }, { currentWrite }, { currentStopped(it) }) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { controller.permissionResult(it) }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { heard ->
            currentWrite(DictationText.join(currentDraft(), heard))
        }
    }
    controller.requestPermission = { permission.launch(Manifest.permission.RECORD_AUDIO) }
    controller.fallback = {
        try {
            system.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag()),
            )
        } catch (_: ActivityNotFoundException) {
            unavailable()
        }
    }
    DisposableEffect(controller) { onDispose { controller.dispose() } }
    return controller
}
