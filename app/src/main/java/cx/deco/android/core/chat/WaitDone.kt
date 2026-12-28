package cx.deco.android.core.chat

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * composer.wait-done (web `waits/doneAction.ts`): what "done" is for each wait of a thread that the bar over the
 * composer offers. Pure: it says what each action does; the caller runs it.
 *
 * - `m` a message for you: Responder (your reply resolves it) · ✓ Feito (resolves it, with Desfazer)
 * - `b` your agent stuck: Responder · ✓ Feito
 * - `t` an agent asks for your ok on a task of yours ("Pedido de ok", [ReviewAsk]): no card and no actions. A chip over
 *   the composer goes to the agent's message that asks for the ok ([reviewJumps], decocms/chat#1660); you answer the
 *   agent there, in the conversation.
 *
 * Every wait in /api/me is for the person who reads it, so "Feito" only ever shows to the person the wait is for. Your
 * Claude's questions (`a`) are the composer's own card ([ComposerAsks]); an open thread of yours (`e`) is in the
 * Inbox only (web Composer.svelte: `firstDone(waits, ["b", "m"])`).
 */
object WaitDone {
    /** The kinds the bar handles, in the order it shows them (web DONE_ORDER b › a › m › t › e, without a, t and e). */
    val KINDS = listOf('b', 'm')

    /** The kinds of a thread's waits the composer reads: the bar's, and `t` for the review chip. */
    private val THREAD_KINDS = KINDS + 't'

    /** web Composer.svelte UNDO_MS: how long ✓ Feito waits for Desfazer before it reaches the server. */
    const val UNDO_MS = 5_000L

    enum class Label { Reply, Done, Other }

    sealed interface Effect {
        /** The composer takes the turn: a reply to the message that waits (m, b); sending it resolves the wait. */
        data object Compose : Effect

        /** Resolves the wait (POST /api/waits/resolve); [undo]: after Desfazer's time (MeRepository.doneWait). */
        data class Resolve(val undo: Boolean) : Effect
    }

    data class Action(val label: Label, val effect: Effect, val primary: Boolean = false, val check: Boolean = false)

    fun kind(ref: String): Char? = ref.firstOrNull()?.takeIf { it in KINDS }

    /** web `doneActions`, then "Outra coisa…" last when none of them hands over to the composer (ComposerAsk waitActions). */
    fun actions(wait: Me.Wait): List<Action> {
        val list = when (kind(wait.ref)) {
            'm', 'b' -> listOf(
                Action(Label.Reply, Effect.Compose, primary = true),
                Action(Label.Done, Effect.Resolve(undo = true), check = true),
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

    /** The waits of (room, thread) the composer reads (web room-scope/controller.ts `waits`): the bar's and the t's. */
    fun of(me: Me?, room: String, thread: String): List<Me.Wait> =
        me?.waits.orEmpty().filter { it.bookId == room && (it.thread ?: MAIN_THREAD) == thread && it.ref.firstOrNull() in THREAD_KINDS }

    /** The message a Responder replies to: the one that waits (m, b). */
    fun messageId(wait: Me.Wait): Long? = if (wait.ref.firstOrNull() in setOf('m', 'b')) wait.ref.drop(1).toLongOrNull() else null

    /** A task of yours in review and the agent's message that asks for the ok (its `about.msg`). */
    data class ReviewJump(val wait: Me.Wait, val msg: Long)

    /**
     * web doneAction.ts `reviewJumps`: the thread's tasks of yours in review that have a message to go to, the oldest
     * ask first; each tap on the chip goes to the next one. A wait with no message (an older row, a review a person
     * chose with no agent post) is not in the chip: the Inbox still lists it.
     */
    fun reviewJumps(waits: List<Me.Wait>): List<ReviewJump> = waits
        .filter { it.ref.startsWith("t") }
        .mapNotNull { wait -> ReviewAsk.of(wait.about).msg?.takeIf { it > 0 }?.let { ReviewJump(wait, it) } }
        .sortedBy { it.msg }

    /** What the review chip says (web `reviewChip`): one ask, who asks and the task; two or more, how many wait. */
    sealed interface ReviewChip {
        /** "<agent> pede seu ok · <task>"; [agent] null = "Um agent". */
        data class One(val agent: String?, val task: String) : ReviewChip
        /** "N esperando você". */
        data class Many(val count: Int) : ReviewChip
    }

    fun reviewChip(jumps: List<ReviewJump>): ReviewChip? {
        val first = jumps.firstOrNull() ?: return null
        if (jumps.size > 1) return ReviewChip.Many(jumps.size)
        return ReviewChip.One(ReviewAsk.of(first.wait.about).agentName, first.wait.text?.replace(Regex("\\s+"), " ")?.trim().orEmpty())
    }

    /**
     * The chip's taps (web Composer.svelte `jump`): the message tap [at] goes to, and where the next tap goes (it wraps).
     * The caller resets [at] to 0 when the set of messages changes.
     */
    fun jump(jumps: List<ReviewJump>, at: Int): Pair<Long, Int>? {
        if (jumps.isEmpty()) return null
        return jumps[at.mod(jumps.size)].msg to (at + 1).mod(jumps.size)
    }

    /** The chip's muted hint: "Próximo" once a tap has gone and there are more, else "Ver". */
    fun jumpHintNext(jumps: List<ReviewJump>, at: Int): Boolean = jumps.size > 1 && at > 0
}

/**
 * What a task in review asks of its owner ("Pedido de ok", decocms/chat shared/reviewAsk.ts): who asks ([agent], the
 * @name without the @), one line of what it delivered ([summary]), the link to check it ([url]) and the agent's message
 * that asks for the ok ([msg]: where the composer's chip and the Inbox go). A `t` wait's `about`; every field may be
 * missing (an older row or server has none).
 */
data class ReviewAsk(val agent: String? = null, val summary: String? = null, val url: String? = null, val msg: Long? = null) {
    /** The agent as the chip names it: "claude" → "Claude". */
    val agentName: String? get() = agent?.replaceFirstChar { it.uppercaseChar() }

    companion object {
        private val WEB = Regex("^https?://", RegexOption.IGNORE_CASE)

        /** web `reviewAsk`: the ask in [about], or an empty one (none, too long, not JSON, not an object). */
        fun of(about: String?): ReviewAsk {
            val raw = about?.takeIf { it.isNotBlank() && it.length <= 16_384 } ?: return ReviewAsk()
            val value = runCatching { ChatJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return ReviewAsk()
            fun text(key: String) = (value[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
            val msg = (value["msg"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
            return ReviewAsk(
                agent = text("agent")?.removePrefix("@")?.takeIf { it.isNotEmpty() },
                summary = text("summary"),
                url = text("url")?.takeIf { WEB.containsMatchIn(it) },
                msg = msg,
            )
        }
    }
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
