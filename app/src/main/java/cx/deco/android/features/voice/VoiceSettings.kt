package cx.deco.android.features.voice

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * The language the voice mode hears and speaks: the recognizer's and Whisper's, the voice's own lines and, unless a
 * reply is plainly in the other one ([VoiceText.language]), the readout's. Portuguese (Brazil) by default, whatever
 * the phone's language: a phone in English used to hear and read Portuguese as English.
 */
enum class VoiceLanguage(val tag: String, val whisper: String) {
    PtBr("pt-BR", "pt"),
    En("en-US", "en");

    val locale: Locale get() = Locale.forLanguageTag(tag)

    companion object {
        fun of(tag: String?): VoiceLanguage = entries.firstOrNull { it.tag == tag } ?: PtBr
    }
}

/**
 * The voice mode's settings (the ⚙ on its screen), kept on this device: how fast the voice speaks, whether it reads
 * the whole answer or a summary and "Quer ouvir tudo?", how long a pause ends what you say, the language,
 * whether talking over the voice cuts it on the phone's speaker (barge-in), and which voice reads ([cloud]).
 */
data class VoiceSettings(
    val rate: Float = 1f,
    val readAll: Boolean = false,
    val silenceMs: Int = SILENCE_MS,
    val language: VoiceLanguage = VoiceLanguage.PtBr,
    val bargeIn: Boolean = true,
    /** "Voz: natural (nuvem)": the server's ElevenLabs voice ([VoiceCloudMouth]); false = the phone's. */
    val cloud: Boolean = true,
) {
    companion object {
        /** "Normal": the quiet after you speak that sends it. */
        const val SILENCE_MS = 900
        val RATES = listOf(0.8f, 1f, 1.2f, 1.5f)

        /** Curto, normal, longo. (1.2 s, the old default, is gone: a saved 1.2 s reads as normal now.) */
        val SILENCES = listOf(700, SILENCE_MS, 1_500)
    }
}

/** SharedPreferences "voice". */
class VoiceSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("voice", Context.MODE_PRIVATE)
    private val _value = MutableStateFlow(read())
    val value: StateFlow<VoiceSettings> = _value.asStateFlow()

    private fun read() = VoiceSettings(
        rate = prefs.getFloat("rate", 1f).takeIf { it in VoiceSettings.RATES } ?: 1f,
        readAll = prefs.getBoolean("readAll", false),
        silenceMs = prefs.getInt("silenceMs", VoiceSettings.SILENCE_MS).takeIf { it in VoiceSettings.SILENCES } ?: VoiceSettings.SILENCE_MS,
        language = VoiceLanguage.of(prefs.getString("language", null)),
        bargeIn = prefs.getBoolean("bargeIn", true),
        cloud = prefs.getBoolean("cloudVoice", true),
    )

    fun update(change: (VoiceSettings) -> VoiceSettings) {
        val next = change(_value.value)
        prefs.edit {
            putFloat("rate", next.rate)
            putBoolean("readAll", next.readAll)
            putInt("silenceMs", next.silenceMs)
            putString("language", next.language.tag)
            putBoolean("bargeIn", next.bargeIn)
            putBoolean("cloudVoice", next.cloud)
        }
        _value.value = next
    }
}
