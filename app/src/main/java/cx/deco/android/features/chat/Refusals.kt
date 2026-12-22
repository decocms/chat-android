package cx.deco.android.features.chat

import androidx.annotation.StringRes
import cx.deco.android.R
import cx.deco.android.core.chat.SocketException

/**
 * The room's known refusals, each in the person's words (web features/snackbar/refusals.ts, chat-ux
 * guia-texto-de-erro "Recusas do servidor"; desktop src/snackbar.rs REFUSALS): one short sentence, pt and en. The
 * server's own text is never shown: it is matched here (a lower-case prefix: the server may add detail after it) and
 * goes to the log. A reason not in this list is the catalogue's line ([Warnings]).
 */
object Refusals {
    val LIST: List<Pair<String, Int>> = listOf(
        "this room is archived" to R.string.refusal_archived,
        "this conversation is receive-only" to R.string.refusal_receive_only,
        "not a member of this room" to R.string.refusal_no_access,
        "forbidden" to R.string.refusal_no_access,
        "unknown thread" to R.string.refusal_thread_gone,
        "unknown epic" to R.string.refusal_thread_gone,
        "thread_killed" to R.string.refusal_thread_gone,
        "empty message: to remove it" to R.string.refusal_empty_remove,
        "empty message" to R.string.refusal_empty,
        "blocked:" to R.string.refusal_secret,
        "you can delete only" to R.string.chat_refused_delete,
        "only its author can edit" to R.string.chat_refused_edit,
        "no such message" to R.string.chat_refused_gone,
        "this message was deleted" to R.string.chat_refused_gone,
        "unknown message" to R.string.chat_refused_gone,
        "a thread started from this message" to R.string.refusal_thread_first,
        "this message already has a thread" to R.string.refusal_has_thread,
        "other people wrote in this thread" to R.string.refusal_thread_others,
        "only the person who started this thread (or whose message or agent did) can kill" to R.string.refusal_kill,
        "only the person who started this thread (or whose message or agent did) can bring" to R.string.refusal_revive,
        "a dm keeps its name" to R.string.refusal_dm_name,
        "a dm has no epics" to R.string.refusal_dm_threads,
        "too many different reactions" to R.string.refusal_reactions,
        "20 pins max" to R.string.refusal_pins,
        "not a valid url" to R.string.refusal_url,
        "only http(s) links" to R.string.refusal_url,
        "not your open question" to R.string.refusal_question_closed,
        "only the room owner sees a message's history" to R.string.refusal_history,
        "suggestion changed" to R.string.refusal_suggestion,
    )

    /** The known refusal's sentence for a server's text, or null: never the server's text. */
    @StringRes
    fun of(reason: String?): Int? {
        val low = reason?.trim()?.lowercase() ?: return null
        return LIST.firstOrNull { (server, _) -> low.startsWith(server) }?.second
    }

    /** The same for a failure: only a refusal of the room ([SocketException.Refused]) has a reason to match. */
    @StringRes
    fun of(error: Throwable?): Int? = (error as? SocketException.Refused)?.takeIf { !it.lost }?.let { of(it.reason) }

    /** What a failed background action says (web snackbar/model.ts failureText): "too many", a known refusal's own
     *  sentence, else [Warnings.action]'s line. */
    @StringRes
    fun text(error: Throwable?): Int =
        if (Warnings.rateLimited(error)) Warning.RateLimited.text else of(error) ?: Warnings.action(error).text
}
