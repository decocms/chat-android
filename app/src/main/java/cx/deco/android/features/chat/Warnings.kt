package cx.deco.android.features.chat

import androidx.annotation.StringRes
import androidx.compose.runtime.staticCompositionLocalOf
import cx.deco.android.R
import cx.deco.android.core.chat.ApiException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The warnings catalogue (decocms/chat-ux guia-texto-de-erro, "Catálogo"): what a general failure says, on the room's
 * snackbar, and for how long. The same words on web, desktop, iOS and Android. A send that fails is not here: it stays
 * on its own row ("Não enviada · Tentar de novo · Apagar", [Outbox]).
 *
 * [ms] = how long it stays (null: until the model takes it away); [canRetry] = it has the "Tentar de novo" button.
 */
enum class Warning(@param:StringRes val text: Int, val ms: Long?, val canRetry: Boolean) {
    /** The room's socket is down (no network, or the server does not answer): until it is back. */
    Connection(R.string.warning_connection, null, true),
    /** It is back, after [Connection] was shown. */
    Connected(R.string.warning_connected, 2_000, false),
    /** A card's button or a permission's answer did not go. */
    AnswerNotSent(R.string.warning_answer_not_sent, 8_000, true),
    /** Too many calls in a row (429, "rate limited"). */
    RateLimited(R.string.warning_rate_limited, 4_000, false),
    /** Anything else that failed in the background. */
    Failed(R.string.warning_failed, 8_000, true),
}

/**
 * A failure's reason → the catalogue's words. Never the raw text of the server or of the exception (`e.message`,
 * "429", "internal error"): that goes to the log only ([log]).
 */
object Warnings {
    /** Offline for this long before the room says so (a blip never shows). */
    const val CONNECTION_AFTER_MS = 2_000L

    private val RATE_WORDS = listOf("rate limited", "rate limit", "rate_limited", "too many requests", "muitas chamadas")
    private val HTTP_429 = Regex("""\b429\b""")

    /** The server said "too many" (HTTP 429, or the room's "rate limited" refusal). */
    fun rateLimited(error: Throwable?): Boolean {
        if (error == null) return false
        if (error is ApiException && error.status == 429) return true
        val text = error.message?.lowercase() ?: return false
        return RATE_WORDS.any { it in text } || HTTP_429.containsMatchIn(text)
    }

    /** A background action (a command, an upload, a reaction) that failed. */
    fun action(error: Throwable?): Warning = if (rateLimited(error)) Warning.RateLimited else Warning.Failed

    /** A card's or a permission's answer that did not go. */
    fun answer(error: Throwable?): Warning = if (rateLimited(error)) Warning.RateLimited else Warning.AnswerNotSent

    /** The raw reason, for whoever reads the log; never for the person. */
    fun log(what: String, error: Throwable) {
        // android.util.Log is a stub in JVM tests: nothing to log there.
        runCatching { android.util.Log.w("deco.warning", "$what: ${error.javaClass.simpleName}: ${error.message}") }
    }
}

/**
 * The room's snackbar of [Warning]s (features/room/RoomScreen draws it): one at a time, the newest takes the place of
 * the one on screen. While the room is down, [Warning.Connection] stands and comes back after any other one; once it is
 * up again, "Conectado." for 2 s. Pure state: the screen shows [shown] and calls [ended] when it goes.
 */
class WarningHost {
    /** [again] = the connection's, back after another one went: it waits its turn instead of taking the place. */
    data class Shown(
        val warning: Warning,
        val retry: (() -> Unit)?,
        val id: Long,
        val again: Boolean = false,
        /** Its words: the warning's, or a known refusal's own sentence ([Refusals]). */
        @param:StringRes val text: Int = warning.text,
    )

    private val _shown = MutableStateFlow<Shown?>(null)
    val shown: StateFlow<Shown?> = _shown.asStateFlow()

    /** The room's reconnect while it is down and the connection warning was said; null while it is up. */
    private var down: (() -> Unit)? = null
    private var seq = 0L

    /** [retry] = the "Tentar de novo" button, when the warning has one ([Warning.canRetry]). */
    fun show(warning: Warning, @StringRes text: Int = warning.text, retry: (() -> Unit)? = null) {
        _shown.value = Shown(warning, retry?.takeIf { warning.canRetry }, ++seq, text = text)
    }

    /** The room has been down for [Warnings.CONNECTION_AFTER_MS]; [reconnect] is its "Tentar de novo". */
    fun connectionLost(reconnect: () -> Unit) {
        down = reconnect
        show(Warning.Connection, retry = reconnect)
    }

    /** The room is up: "Conectado." when it had said it was down, else nothing. */
    fun connectionBack() {
        if (down == null) return
        down = null
        show(Warning.Connected)
    }

    /** The room will not come back by reconnecting (access lost: the room says so itself): no connection warning. */
    fun connectionGone() {
        down = null
        if (_shown.value?.warning == Warning.Connection) _shown.value = null
    }

    /** [shown] went (its time is up, or its button was pressed): the connection's comes back while the room is down. */
    fun ended(shown: Shown) {
        if (_shown.value?.id != shown.id) return
        _shown.value = down?.let { Shown(Warning.Connection, it, ++seq, again = true) }
    }
}

/** The room's [WarningHost] (RoomScreen provides it); null outside a room. */
val LocalWarnings = staticCompositionLocalOf<WarningHost?> { null }
