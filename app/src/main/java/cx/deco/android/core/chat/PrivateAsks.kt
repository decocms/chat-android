package cx.deco.android.core.chat

/**
 * Which messages of a room a person must not see (decocms/chat `docs/replica.md`,
 * Invariant 4): another person's Claude asking its own human (a ⏸ permission ask
 * or a ❓ question), and a reply to one. The server keeps them to their owner
 * (`messages.private_to`, src/privateAsk.ts) and already leaves them out of what
 * it sends, but a copy saved before that (navigation.room-cache) can still have
 * one, so the app leaves them out too. The same rule as the web's chat and the
 * CLI hub: decocms/chat `shared/replica/privacy.ts` (`privateForOther`).
 */
object PrivateAsks {
    /** How the plugin's hooks open a question (permission.sh, question.sh). */
    private val OPENER = Regex("^(⏸ Seu Claude|❓ Seu Claude)")

    /** Someone else's: [Message.privateTo] names another person, or it is another person's Claude asking its human. */
    fun askForOther(me: String?, message: Message?): Boolean {
        if (message == null) return false
        val owner = message.privateTo
        if (owner != null && !owner.equals(me, ignoreCase = true)) return true
        return message.kind == "agent" && !message.author.equals(me, ignoreCase = true) && OPENER.containsMatchIn(message.text)
    }

    /** [message] is, or replies to ([parent] finds it), another person's private ask. */
    fun forOther(me: String?, message: Message, parent: (Long) -> Message?): Boolean =
        askForOther(me, message) || message.replyTo?.let { askForOther(me, parent(it)) } == true

    /**
     * [incoming] without what [me] must not see. A reply's question is looked up
     * among [incoming] and the messages already kept ([have]), before either is left out.
     */
    fun visible(me: String?, incoming: Collection<Message>, have: Map<Long, Message> = emptyMap()): List<Message> {
        val batch = incoming.associateBy { it.id }
        return incoming.filterNot { m -> forOther(me, m) { id -> batch[id] ?: have[id] } }
    }
}
