package cx.deco.android.features.chat

import androidx.annotation.StringRes
import androidx.compose.runtime.staticCompositionLocalOf
import cx.deco.android.R
import cx.deco.android.core.chat.ApiException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The warnings catalogue (decocms/chat-ux guia-texto-de-erro, "Catálogo"; ds-aviso): what the room's snackbar says,
 * and for how long. The same words on web, desktop, iOS and Android. A failure whose origin is still on screen is not
 * here: it shows beside it (a send's "Não enviada · Tentar de novo · Apagar", [Outbox]; a card's or a permission's
 * answer, [ChatUi.answerFailed]).
 *
 * [text] = its own words (0: the caller gives them, [WarningHost.show]); [ms] = how long it stays (null: until the
 * model takes it away); [canRetry] = it can have the "Tentar de novo" button.
 */
enum class Warning(@param:StringRes val text: Int, val ms: Long?, val canRetry: Boolean) {
    /** Too many calls in a row (429, "rate limited"). */
    RateLimited(R.string.warning_rate_limited, 4_000, false),
    /** An action that failed with no place on screen to say so: "Não deu para <ação>." ([Warnings.text]). */
    Failed(0, 8_000, true),
    /** A known refusal of the room ([Refusals]): its own sentence, no button (trying again is refused again). */
    Refused(0, 8_000, false),
    /** A limit or a notice (a file too big, dictation stopped): 4 s, no button. */
    Notice(0, 4_000, false),
    /** A routine confirmation ("Copiado"): 2.5 s, no button. */
    Done(0, 2_500, false),
    /** What was just done, with "Desfazer" (the triage's exit, inbox.triage-focus): 8 s, as the web's snackbar. */
    Undo(0, 8_000, true),
}

/**
 * The one error translator (warnings pass 2, rule 3): a failure → the words to show. Never the raw text of the server
 * or of the exception (`e.message`, "429", "internal error", "forbidden"): that goes to the log only ([log]). What
 * the person sees is, in order: "too many" ([Warning.RateLimited]), a known refusal's own sentence ([Refusals]), else
 * "Não deu para <ação>." with the action the call site knows.
 */
object Warnings {
    /** Offline for this long before the room says so (a blip never shows): the chip's "Reconectando…". */
    const val CONNECTION_AFTER_MS = 2_000L
    /** Still down this long: "Sem conexão · Tentar de novo" (at once from [CONNECTION_AFTER_MS] if the device is offline). */
    const val OFFLINE_AFTER_MS = 15_000L
    /** "Conectado" stays this long. */
    const val CONNECTED_MS = 2_000L

    private val RATE_WORDS = listOf("rate limited", "rate limit", "rate_limited", "too many requests", "muitas chamadas")
    private val HTTP_429 = Regex("""\b429\b""")

    /** The server said "too many" (HTTP 429, or the room's "rate limited" refusal). */
    fun rateLimited(error: Throwable?): Boolean {
        if (error == null) return false
        if (error is ApiException && error.status == 429) return true
        val text = error.message?.lowercase() ?: return false
        return RATE_WORDS.any { it in text } || HTTP_429.containsMatchIn(text)
    }

    /** The words for [error] of [action] ("Não deu para <ação>.", a string resource): see the class. */
    @StringRes
    fun text(error: Throwable?, @StringRes action: Int): Int =
        if (rateLimited(error)) Warning.RateLimited.text else Refusals.of(error) ?: action

    /** Which snackbar [error] is: too many, a known refusal (no button), or a failure that can be tried again. */
    fun kind(error: Throwable?): Warning = when {
        rateLimited(error) -> Warning.RateLimited
        Refusals.of(error) != null -> Warning.Refused
        else -> Warning.Failed
    }

    /** A room command's action, for its "Não deu para <ação>." (the command's name: web room/commands.ts). */
    @StringRes
    fun actionOf(method: String): Int = when (method) {
        "msg" -> R.string.fail_send_message
        "msg.edit" -> R.string.fail_edit_message
        "msg.delete" -> R.string.fail_delete_message
        "msg.history" -> R.string.fail_history
        "epic" -> R.string.fail_create_thread
        "epic.del", "epic.kill" -> R.string.fail_delete_thread
        "epic.status" -> R.string.fail_thread_status
        "epic.rename" -> R.string.fail_rename_thread
        "epic.restore" -> R.string.thread_restore_failed
        "react" -> R.string.fail_react
        "vote" -> R.string.fail_vote
        "poll.create" -> R.string.fail_poll_create
        "poll.close" -> R.string.fail_poll_close
        "pin.add" -> R.string.fail_pin
        "pin.del" -> R.string.fail_unpin
        "task.add" -> R.string.fail_task_add
        "task.status" -> R.string.fail_task_status
        "ask.dismiss" -> R.string.fail_close_asks
        "approveRule.add" -> R.string.fail_rule_add
        "approveRule.del" -> R.string.fail_rule_del
        "doc" -> R.string.fail_save_doc
        "suggestion" -> R.string.fail_suggestion
        else -> R.string.fail_send
    }

    /** The raw reason, for whoever reads the log; never for the person. */
    fun log(what: String, error: Throwable) {
        // android.util.Log is a stub in JVM tests: nothing to log there.
        runCatching { android.util.Log.w("deco.warning", "$what: ${error.javaClass.simpleName}: ${error.message}") }
    }
}

/**
 * The room's connection chip (ds-aviso, "Chip de status"): a state of the app that resolves itself, not a failure. It
 * is not the snackbar: a quiet pill 8 above the composer. Rótulos de estado, so no period.
 */
enum class ConnectionChip(@param:StringRes val text: Int) {
    /** Down for [Warnings.CONNECTION_AFTER_MS]: the icon pulses. */
    Reconnecting(R.string.chip_reconnecting),
    /** Down for [Warnings.OFFLINE_AFTER_MS], or the device is offline: with "Tentar de novo". */
    Offline(R.string.chip_offline),
    /** Back, only after [Offline] was shown: [Warnings.CONNECTED_MS]. */
    Connected(R.string.chip_connected),
}

/**
 * The room's avisos (ds-aviso): the snackbar of [Warning]s and the connection's [chip]. One at a time: the newest
 * snackbar takes the place of the one on screen, and any snackbar takes the chip's place (the chip comes back, in
 * the state it is in, once the snackbar goes). Pure state: the screen shows [shown] / [chip] and calls [ended] when a
 * snackbar goes.
 */
class WarningHost {
    data class Shown(
        val warning: Warning,
        val retry: (() -> Unit)?,
        val id: Long,
        /** Its words: the warning's, the action's ("Não deu para <ação>."), or a known refusal's own sentence. */
        @param:StringRes val text: Int = warning.text,
        /** Words already in the person's language (a file's name in them), in place of [text]. */
        val words: String? = null,
        /** The button's label when it is not "Tentar de novo" ("Desfazer"). */
        @param:StringRes val action: Int? = null,
    )

    private val _shown = MutableStateFlow<Shown?>(null)
    val shown: StateFlow<Shown?> = _shown.asStateFlow()

    private val _chip = MutableStateFlow<ConnectionChip?>(null)
    /** The connection's chip; the screen draws it while no snackbar is on screen. */
    val chip: StateFlow<ConnectionChip?> = _chip.asStateFlow()

    /** The room's reconnect while it is down and the chip says so: the "Tentar de novo" of [ConnectionChip.Offline]. */
    var reconnect: (() -> Unit)? = null
        private set
    private var seq = 0L

    /** [retry] = the "Tentar de novo" button, when the warning has one ([Warning.canRetry]). */
    fun show(warning: Warning, @StringRes text: Int = warning.text, retry: (() -> Unit)? = null, words: String? = null) {
        _shown.value = Shown(warning, retry?.takeIf { warning.canRetry }, ++seq, text = text, words = words)
    }

    /** [words] with "Desfazer" for [Warning.Undo]'s 8 s; no [undo]: the words alone. */
    fun undo(words: String, undo: (() -> Unit)?) {
        _shown.value = Shown(Warning.Undo, undo, ++seq, words = words, action = R.string.brief_undo)
    }

    /** A failure of [action] with no place on screen ([Warnings.text]: too many, a known refusal, or the action's). */
    fun failed(error: Throwable?, @StringRes action: Int, retry: (() -> Unit)? = null) =
        show(Warnings.kind(error), Warnings.text(error, action), retry)

    /** Down for [Warnings.CONNECTION_AFTER_MS]: "Reconectando…", or "Sem conexão" at once when [offline] (the device). */
    fun connectionLost(offline: Boolean, reconnect: () -> Unit) {
        this.reconnect = reconnect
        _chip.value = if (offline) ConnectionChip.Offline else ConnectionChip.Reconnecting
    }

    /** Still down after [Warnings.OFFLINE_AFTER_MS], or the device went offline: "Sem conexão · Tentar de novo". */
    fun connectionOffline() {
        if (reconnect != null) _chip.value = ConnectionChip.Offline
    }

    /** The room is up: "Conectado" only if "Sem conexão" was said; after just "Reconectando…" the chip goes. */
    fun connectionBack() {
        reconnect = null
        _chip.value = if (_chip.value == ConnectionChip.Offline) ConnectionChip.Connected else null
    }

    /** "Conectado" had its time. */
    fun connectedEnded() {
        if (_chip.value == ConnectionChip.Connected) _chip.value = null
    }

    /** The room will not come back by reconnecting (access lost: the room says so itself): no chip. */
    fun connectionGone() {
        reconnect = null
        _chip.value = null
    }

    /** [shown] went (its time is up, its button or its ✕ was pressed). */
    fun ended(shown: Shown) {
        if (_shown.value?.id == shown.id) _shown.value = null
    }
}

/** The room's [WarningHost] (RoomScreen provides it); null outside a room. */
val LocalWarnings = staticCompositionLocalOf<WarningHost?> { null }

/**
 * Where the room's composer starts (its top, in window pixels), set by ChatPane while it is on screen: the snackbar
 * sits 16 above it and the chip 8 (ds-aviso, "Lugar"), not above the ThreadBar. Null: no composer (a pane covers the
 * chat), then they sit above the bar.
 */
val LocalComposerTop = staticCompositionLocalOf<androidx.compose.runtime.MutableState<Float?>?> { null }
