package cx.deco.android.features.voice

import java.util.Locale

/**
 * voice.readout's voice: which of the phone's text-to-speech voices reads a language. Pure (the Android `Voice`s
 * are mapped to [Candidate]), so the choice is unit-tested.
 */
object VoiceVoices {
    /** The engine asked for first (Google's has the good pt-BR voices); Android falls back to the default one. */
    const val GOOGLE_TTS = "com.google.android.tts"

    /** One installed voice, as Android describes it. */
    data class Candidate(
        val name: String,
        /** ISO 639 language: "pt" or "por". */
        val language: String,
        /** ISO 3166 country: "BR" or "BRA"; "" when none. */
        val country: String,
        /** `Voice.QUALITY_*`: 100 very low … 500 very high. */
        val quality: Int,
        /** `Voice.LATENCY_*`: 100 very low … 500 very high. */
        val latency: Int,
        val network: Boolean,
        /** Its data is on the phone (no `notInstalled` feature). */
        val installed: Boolean,
    )

    /**
     * The best voice for [language]: installed, needing the network only while [online]; the language's own country
     * first (pt-BR, not pt-PT), then the highest quality, the lowest latency, and an offline voice over a network one.
     * null = none: the phone has no voice for it (Configurações › Texto para fala › instalar).
     */
    fun best(voices: List<Candidate>, language: VoiceLanguage, online: Boolean): Candidate? {
        return voices
            .filter { sameLanguage(it, language) && it.installed && (online || !it.network) }
            .sortedWith(
                compareByDescending<Candidate> { sameCountry(it, language) }
                    .thenByDescending { it.quality }
                    .thenBy { it.latency }
                    .thenBy { it.network }
                    .thenBy { it.name },
            )
            .firstOrNull()
    }

    /** Has the phone a voice of [language]'s own country (pt-BR)? false = offer to install it. */
    fun hasOwn(voices: List<Candidate>, language: VoiceLanguage): Boolean {
        return voices.any { it.installed && sameLanguage(it, language) && sameCountry(it, language) }
    }

    // Engines say "pt"/"BR" or "por"/"BRA": both are compared as ISO 639-2 / 3166 alpha-3.
    private fun sameLanguage(voice: Candidate, language: VoiceLanguage) = iso3(voice.language) == iso3(language.locale.language)

    private fun sameCountry(voice: Candidate, language: VoiceLanguage) = country3(voice.country) == country3(language.locale.country)

    private fun iso3(language: String): String = runCatching { Locale.forLanguageTag(language).isO3Language }.getOrNull()?.ifBlank { null } ?: language.lowercase()

    private fun country3(country: String): String =
        runCatching { Locale.forLanguageTag("und-$country").isO3Country }.getOrNull()?.ifBlank { null } ?: country.uppercase()
}
