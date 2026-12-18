package cx.deco.android.core.chat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate

/**
 * Broadcasts ("Comunicados", decocms/chat shared/broadcast.ts and web/features/broadcasts/model.ts), the recipient's
 * side. A person sends one message to many; each recipient gets a thread in their DM with the sender, with one task
 * they own and no thread owner. The thread carries `broadcast {mode, due, sender}` ([Epic.broadcast]), and the
 * recipient has a `c<task>` wait (text `mode|due`, author the sender) until the task or the thread is done. Reading
 * it does not clear it: "Marcar como feito" / "Ciente" (`epic.status` done, `via: "broadcast"`) or a ✓ on the wait does.
 * iOS: `App/Core/Chat/Broadcast.swift`. Pure: the UI picks the words.
 */
@Serializable
data class Broadcast(
    /** "done" (Feito) or "ack" (Ciente); anything else reads as "done" ([kind]). */
    val mode: String = "done",
    /** The due day, YYYY-MM-DD. */
    val due: String? = null,
    /** The sender's email. */
    val sender: String = "",
) {
    enum class Mode { Done, Ack }

    val kind: Mode get() = mode(mode)

    /** A `c<task>` wait read back (shared/broadcast.ts broadcastWait). */
    data class Wait(val mode: Mode, val due: String?)

    /** A broadcast's thread as its card sees it (web broadcastCardState). */
    data class Card(
        val mode: Mode,
        val due: String?,
        /** The sender's email. */
        val sender: String,
        /** The owner of the thread's one task. */
        val recipient: String?,
        /** You are its recipient: the button is yours. */
        val mine: Boolean,
        val done: Boolean,
    ) {
        /** Where it stands, for its small line (web BroadcastCard). */
        val state: State
            get() = when {
                done && mode == Mode.Ack -> State.Acked
                done -> State.Done
                mine && mode == Mode.Ack -> State.ConfirmRead
                mine -> State.MarkWhenDone
                else -> State.Pending
            }
    }

    /** "ciente", "feito", "confirme que leu", "marque quando terminar", "pendente". */
    enum class State { Acked, Done, ConfirmRead, MarkWhenDone, Pending }

    /** As the wire carries it ([Epic.broadcastJson]). */
    fun toJson(): JsonElement = ChatJson.encodeToJsonElement(serializer(), this)

    companion object {
        fun mode(raw: String?): Mode = if (raw == "ack") Mode.Ack else Mode.Done

        /** A thread's `broadcast` read leniently: a value of the wrong shape, or with no sender, is none. */
        fun of(element: JsonElement?): Broadcast? {
            val obj = element as? JsonObject ?: return null
            return runCatching { ChatJson.decodeFromJsonElement(serializer(), obj) }.getOrNull()?.takeIf { it.sender.isNotBlank() }
        }

        /** A `c` wait's mode and due day; null for any other wait. */
        fun wait(wait: Me.Wait): Wait? {
            if (!wait.ref.startsWith("c")) return null
            val parts = wait.text.orEmpty().split('|', limit = 2)
            return Wait(mode(parts.first()), day(parts.getOrNull(1)))
        }

        /** A YYYY-MM-DD day, or null. */
        fun day(text: String?): String? {
            if (text == null || !DAY.matches(text)) return null
            // 2026-02-30 is no day
            return text.takeIf { runCatching { LocalDate.parse(it) }.isSuccess }
        }

        /**
         * A due day as the web shows it (toLocaleDateString weekday short, 2-digit day and month): "sex., 19/12" in
         * Portuguese, "Fri, 12/19" in English. Anything that is not a day comes back as it is.
         */
        fun dueLabel(due: String, english: Boolean): String {
            val date = day(due)?.let { LocalDate.parse(it) } ?: return due
            val i = date.dayOfWeek.value % 7 // Sunday 0
            val dd = date.dayOfMonth.toString().padStart(2, '0')
            val mm = date.monthValue.toString().padStart(2, '0')
            return if (english) "${EN[i]}, $mm/$dd" else "${PT[i]}, $dd/$mm"
        }

        /** The thread's card; null when it is not a broadcast's. [me]: your email. */
        fun card(epic: Epic, me: String?): Card? {
            val b = epic.broadcast ?: return null
            val task = epic.tasks.firstOrNull()
            val recipient = task?.owner?.takeIf { it.isNotEmpty() }
            val done = epic.isDone || epic.done || task?.done == true || task?.status == "done"
            val mine = recipient != null && !me.isNullOrEmpty() && recipient.equals(me, ignoreCase = true)
            return Card(b.kind, day(b.due), b.sender, recipient, mine, done)
        }

        /** Who the done line names (web broadcastDoneLine): the recipient of a done broadcast; null otherwise. */
        fun doneBy(epic: Epic): String? = card(epic, null)?.takeIf { it.done }?.recipient

        private val DAY = Regex("""^\d{4}-\d{2}-\d{2}$""")
        private val PT = listOf("dom.", "seg.", "ter.", "qua.", "qui.", "sex.", "sáb.")
        private val EN = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    }
}
