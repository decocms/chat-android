package cx.deco.android.core.chat

/**
 * "Enviada via" (decocms/chat `feat/sent-via`, like "Twitter for iPhone"): every `msg` this app sends says
 * where it was written ([ANDROID], [ANDROID_AUTO] for a voice reply from the car). The server keeps it on
 * the message ([Message.sentVia]) only when the author turned on "Mostrar de onde envio minhas mensagens"
 * (`/api/me` `show_message_via`); the row shows it after the time: "14:21 · via Decochat for Android".
 */
object SentVia {
    const val ANDROID = "android"
    const val ANDROID_AUTO = "android-auto"

    /** The server's values and their labels (product names: not translated). Anything else shows nothing. */
    private val LABELS = mapOf(
        "web" to "Decochat for Web",
        "pwa" to "Decochat Web App",
        "ios" to "Decochat for iOS",
        "android" to "Decochat for Android",
        "android-auto" to "Decochat for Android Auto",
        "mac" to "Decochat for Mac",
        "windows" to "Decochat for Windows",
        "linux" to "Decochat for Linux",
        "cli" to "Decochat CLI",
        "mcp" to "Decochat MCP",
        "studio" to "Decochat Studio",
    )

    fun label(value: String?): String? = value?.let { LABELS[it] }

    /** A part of an agent's model that already names deco.chat ("deco-chat CLI", "Decochat MCP", "deco.chat"). */
    private val NAMES_DECO_CHAT = Regex("deco[\\s.-]?chat", RegexOption.IGNORE_CASE)

    /**
     * What follows the time: "via Decochat for Android". [model] = an agent's model when the row shows it
     * nowhere else: "via Decochat CLI · Claude Opus 5.5". The server's rule (decocms/chat `shared/sentVia.ts`
     * `sentViaText`): the model's " · " parts that already name deco.chat are left out, so the app is not said
     * twice; a host app's prefix ("Antigravity · Gemini 3.8 Flash") stays.
     */
    fun line(value: String?, model: String? = null): String? {
        val label = label(value) ?: return null
        val rest = model.orEmpty().split(" · ").map { it.trim() }.filter { it.isNotEmpty() && !NAMES_DECO_CHAT.containsMatchIn(it) }
        return "via " + (listOf(label) + rest).joinToString(" · ")
    }
}
