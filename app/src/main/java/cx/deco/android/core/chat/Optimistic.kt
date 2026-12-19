package cx.deco.android.core.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * system.unconfirmed, the one optimistic rule (web features/optimistic/index.ts): every change drawn before the room
 * answers (a reaction chip, a pin) reads its answer the same way, once:
 *
 * - [Outcome.Ok]: done; [Outcome.Refused]: surely not done (it rolls back at once and says why); [Outcome.Lost]: maybe
 *   done (no answer, a drop), so what is drawn stays until the room's copy confirms it, with [CONFIRM_MS] only as a
 *   backstop, then it is "unconfirmed" (the person reviews it before trying again).
 */
object Optimistic {
    enum class Outcome { Ok, Refused, Lost }

    /** shared/sendMetrics.ts CONFIRM_MS: how long an answered (or lost) change stays drawn without the room's copy. */
    const val CONFIRM_MS = 10_000L

    /** web LOST: errors that say the answer was lost, not that the change was refused (it may have run). */
    private val LOST = setOf("timeout", "disconnected", "server error", "unconfirmed", "network", "failed")

    /** web REFUSED_STATUS: HTTP statuses that surely changed nothing. */
    private val REFUSED_STATUS = setOf(400, 401, 403, 429)

    /**
     * web `classify`, for what a command threw (null: it was answered ok). Offline (not sent at all) and a room's
     * refusal are refused; no answer in time, a socket that dropped before the answer, a network error or a server
     * error are lost.
     */
    fun classify(error: Throwable?): Outcome = when (error) {
        null -> Outcome.Ok
        is SocketException.Offline -> Outcome.Refused
        is SocketException.Unconfirmed -> Outcome.Lost
        is SocketException.Refused -> if (error.lost || error.reason in LOST) Outcome.Lost else Outcome.Refused
        is ApiException -> if (error.status in REFUSED_STATUS) Outcome.Refused else Outcome.Lost
        else -> Outcome.Lost
    }

    /**
     * web `createAction`: one action at a time with a phase on screen. [Phase.Pending] while it goes (and, answered,
     * until [confirm] says the room's copy shows it); refused → [Phase.Error] (the caller rolls back); lost, or no
     * confirmation in [CONFIRM_MS] → [Phase.Unconfirmed]: it may have run, so with [review] it stays busy until the
     * person reviews it ("Conferi o estado atual" → [reset]). Pure (no Android): JVM-tested.
     */
    class Action(private val review: Boolean = true, private val wait: suspend (Long) -> Unit = { delay(it) }) {
        enum class Phase { Idle, Pending, Error, Unconfirmed }
        data class View(val phase: Phase = Phase.Idle, val error: String = "")

        private val _view = MutableStateFlow(View())
        val view: StateFlow<View> = _view.asStateFlow()
        @Volatile private var current: Any? = null

        val busy: Boolean get() = current != null

        /** Sends; [confirmed] says whether the room's copy already shows it. Suspends up to [CONFIRM_MS] after an answer. */
        suspend fun run(confirmed: () -> Boolean = { false }, send: suspend () -> Unit): Outcome {
            val me = Any()
            current = me
            _view.value = View(Phase.Pending)
            val error = try {
                send()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }
            val outcome = classify(error)
            if (current !== me) return outcome
            val message = error?.message ?: "failed"
            when {
                outcome == Outcome.Refused -> reset(Phase.Error, message)
                outcome == Outcome.Lost -> unconfirmed(message)
                confirmed() -> reset()
                else -> {
                    wait(CONFIRM_MS)
                    if (current === me) unconfirmed("unconfirmed")
                }
            }
            return outcome
        }

        /** The room's copy shows it: done. */
        fun confirm() {
            if (current != null) reset()
        }

        /** Forget it (reviewed, settled, disposed). */
        fun reset(phase: Phase = Phase.Idle, error: String = "") {
            current = null
            _view.value = View(phase, error)
        }

        private fun unconfirmed(error: String) {
            if (review) _view.value = View(Phase.Unconfirmed, error) else reset(Phase.Unconfirmed, error)
        }
    }
}
