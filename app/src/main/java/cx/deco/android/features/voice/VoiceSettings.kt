package cx.deco.android.features.voice

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The voice mode's settings (the ⚙ on its screen), kept on this device: how fast the voice speaks, whether it reads
 * the whole answer or a summary and "Quer ouvir tudo?", and how long a pause ends what you say.
 */
data class VoiceSettings(
    val rate: Float = 1f,
    val readAll: Boolean = false,
    val silenceMs: Int = SILENCE_MS,
) {
    companion object {
        const val SILENCE_MS = 1_200
        val RATES = listOf(0.8f, 1f, 1.2f, 1.5f)
        val SILENCES = listOf(800, 1_200, 2_000, 3_000)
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
    )

    fun update(change: (VoiceSettings) -> VoiceSettings) {
        val next = change(_value.value)
        prefs.edit {
            putFloat("rate", next.rate)
            putBoolean("readAll", next.readAll)
            putInt("silenceMs", next.silenceMs)
        }
        _value.value = next
    }
}
