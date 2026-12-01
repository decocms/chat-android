package cx.deco.android.features.chat

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** A cited excerpt above the composer (composer.app-reference): a chip with [label]; its [text] goes before what you type. */
data class AppQuote(val label: String, val text: String)

/** What an app put in the composer: [text] for the field and [quotes] as chips. Nothing is sent. */
data class AppDraft(val text: String, val quotes: List<AppQuote> = emptyList())

/**
 * composer.app-reference: where an app (Apps pane, an embed, an app in the
 * doc) drops a draft for the room's composer. The room's [ChatModel] takes the
 * ones for its room and thread; nothing else listens, so nothing is posted.
 */
object ComposerInbox {
    data class Delivery(val roomId: String, val thread: String, val draft: AppDraft)

    private val _drafts = MutableSharedFlow<Delivery>(extraBufferCapacity = 8)
    val drafts: SharedFlow<Delivery> = _drafts.asSharedFlow()

    /** False when the composer could not take it (no chat open for that room). */
    fun send(roomId: String, thread: String, draft: AppDraft): Boolean =
        _drafts.subscriptionCount.value > 0 && _drafts.tryEmit(Delivery(roomId, thread, draft))

    /** The message's text: each quote, then what was typed, with a blank line between them (web composedText). */
    fun composed(quotes: List<AppQuote>, text: String): String =
        (quotes.map { it.text.trim() } + text.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")

    const val MAX_QUOTES = 8
}
