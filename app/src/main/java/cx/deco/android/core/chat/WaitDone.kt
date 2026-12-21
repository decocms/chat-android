package cx.deco.android.core.chat

/**
 * composer.wait-done (web `waits/doneAction.ts`): what "done" is for each wait of a thread that the bar over the
 * composer offers. Pure: it says what each action does; the caller runs it.
 *
 * - `m` a message for you: Responder (your reply resolves it) · ✓ Feito (resolves it, with Desfazer)
 * - `b` your agent stuck: Responder · ✓ Feito
 * - `t` your task in review: ✓ Aprovar (task done) · Devolver (task back to doing)
 *
 * Every wait in /api/me is for the person who reads it, so "Feito" only ever shows to the person the wait is for. Your
 * Claude's questions (`a`) are the composer's own card ([ComposerAsks]); an open thread of yours (`e`) is in the
 * Inbox only (web Composer.svelte: `firstDone(waits, ["b", "m", "t"])`).
 */
object WaitDone {
    /** The kinds the bar handles, in the order it shows them (web DONE_ORDER b › a › m › t › e, without a and e). */
    val KINDS = listOf('b', 'm', 't')

    /** web Composer.svelte UNDO_MS: how long ✓ Feito waits for Desfazer before it reaches the server. */
    const val UNDO_MS = 5_000L

    enum class Label { Reply, Done, Approve, Return, Other }

    sealed interface Effect {
        /** The composer takes the turn: a reply to the message that waits (m, b); sending it resolves the wait. */
        data object Compose : Effect

        /** Resolves the wait (POST /api/waits/resolve); [undo]: after Desfazer's time (MeRepository.doneWait). */
        data class Resolve(val undo: Boolean) : Effect

        /** A room command that resolves it (task.status). */
        data class Command(val method: String, val params: Map<String, String>) : Effect
    }

    data class Action(val label: Label, val effect: Effect, val primary: Boolean = false, val check: Boolean = false)

    fun kind(ref: String): Char? = ref.firstOrNull()?.takeIf { it in KINDS }

    /** web `doneActions`, then "Outra coisa…" last when none of them hands over to the composer (ComposerAsk waitActions). */
    fun actions(wait: Me.Wait): List<Action> {
        val id = wait.ref.drop(1)
        val list = when (kind(wait.ref)) {
            'm', 'b' -> listOf(
                Action(Label.Reply, Effect.Compose, primary = true),
                Action(Label.Done, Effect.Resolve(undo = true), check = true),
            )
            't' -> listOf(
                Action(Label.Approve, Effect.Command("task.status", mapOf("id" to id, "status" to "done")), primary = true, check = true),
                Action(Label.Return, Effect.Command("task.status", mapOf("id" to id, "status" to "doing"))),
            )
            else -> emptyList()
        }
        return if (list.isEmpty() || list.any { it.effect == Effect.Compose }) list else list + Action(Label.Other, Effect.Compose)
    }

    /** web `firstDone`: the thread's wait the bar shows, the highest kind, then the oldest of it. */
    fun first(waits: List<Me.Wait>): Me.Wait? = waits
        .filter { kind(it.ref) != null }
        .sortedWith(compareBy<Me.Wait> { KINDS.indexOf(kind(it.ref)) }.thenBy { it.ts })
        .firstOrNull()

    /** The waits of (room, thread) the bar reads (web room-scope/controller.ts `waits`). */
    fun of(me: Me?, room: String, thread: String): List<Me.Wait> =
        me?.waits.orEmpty().filter { it.bookId == room && (it.thread ?: MAIN_THREAD) == thread && kind(it.ref) != null }

    /** The message a Responder replies to: the one that waits (m, b). */
    fun messageId(wait: Me.Wait): Long? = if (wait.ref.firstOrNull() in setOf('m', 'b')) wait.ref.drop(1).toLongOrNull() else null
}

/**
 * Waits resolved here, out of every list and number at once (web state/intents.ts `resolve`, the rooms session's
 * `hide`): while Desfazer can still take one back, and once sent, until /api/me no longer has it. Pure: JVM-tested.
 */
object HiddenWaits {
    /** [me] without the waits in [hidden] ([Me.Wait.id]). */
    fun apply(me: Me, hidden: Set<String>): Me =
        if (hidden.isEmpty() || me.waits.none { it.id in hidden }) me else me.copy(waits = me.waits.filterNot { it.id in hidden })

    /** The sent ones the server still lists; one it no longer has is confirmed (web intent `confirmed`) and goes. */
    fun pending(sent: Set<String>, server: List<Me.Wait>): Set<String> = sent.filterTo(HashSet()) { id -> server.any { it.id == id } }

    /** [me] with [wait] back (refused, or Desfazer), once. */
    fun restore(me: Me, wait: Me.Wait?): Me =
        if (wait == null || me.waits.any { it.id == wait.id }) me else me.copy(waits = me.waits + wait)
}
