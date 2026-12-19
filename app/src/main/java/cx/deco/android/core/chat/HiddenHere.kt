package cx.deco.android.core.chat

import cx.deco.android.core.AppForeground.Mode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * A hidden app reads nothing (decocms/chat#1502; Gimenes, deco.chat df22340d msg 3748). The server reads a room for
 * every open room socket (`/ws/:id`), so the socket lives only while the app is [Mode.Seen]. When the app goes from
 * seen to [Mode.Hidden] (paused: split screen without focus, an overlay), `room.here {visible: false}` over
 * `/api/rpc` goes first (you stay online, 75 s), then the socket closes, and the beat repeats it every [beatMs] while
 * hidden. Seen again: the socket opens (its open reads the room: the open) and the beat stops; the chat draws what
 * came while away under the line (ChatPane, [cx.deco.android.core.AppForeground.mode]).
 *
 * In the background ([Mode.Away]) there is no beat: as before, you leave the room (`here: false` when a hidden
 * `room.here` was sent), so the server's pushes come (`Book.pushTo` skips who is online).
 */
class HiddenHere(
    private val mode: Flow<Mode>,
    private val post: suspend (room: String, thread: String, here: Boolean, visible: Boolean) -> Unit,
    private val beatMs: Long = BEAT_MS,
) {
    /** What one change of mode does: the hidden `room.here` to send, the beat, and whether the socket may live. */
    data class Step(val socket: Boolean, val hide: Boolean = false, val beat: Boolean = false, val leave: Boolean = false)

    /**
     * [socket]'s own condition ([active]: started and online) gated by [mode] for room [room], on the thread
     * [thread] says: the flow the room socket runs while (RoomSocket.runWhile).
     */
    fun gate(room: String, thread: () -> String, active: Flow<Boolean>): Flow<Boolean> = channelFlow {
        var was = Mode.Away
        var beat: Job? = null
        var hidden = false
        suspend fun here(here: Boolean, visible: Boolean) = runCatching { post(room, thread(), here, visible) }
        combine(active, mode) { on, m -> on to m }.collect { (on, m) ->
            val step = step(was, m, on, hidden)
            was = m
            if (step.hide) {
                here(here = true, visible = false)
                hidden = true
            }
            if (step.beat && beat == null) {
                beat = launch {
                    while (true) {
                        delay(beatMs)
                        here(here = true, visible = false)
                    }
                }
            }
            if (!step.beat) {
                beat?.cancel()
                beat = null
            }
            send(step.socket)
            if (step.leave) here(here = false, visible = true)
            if (m != Mode.Hidden) hidden = false
        }
    }

    companion object {
        /** The web's room.here heartbeat; the server keeps an HTTP viewer 75 s. */
        const val BEAT_MS = 30_000L

        /** The pure part of [gate]: from [was] to [now], [active] = started and online, [hidden] = a hidden here was sent. */
        fun step(was: Mode, now: Mode, active: Boolean, hidden: Boolean): Step = when (now) {
            Mode.Seen -> Step(socket = active)
            // Only a room that was on screen hides; the app coming up (away, then started, then resumed) sends nothing.
            Mode.Hidden -> Step(socket = false, hide = was == Mode.Seen, beat = hidden || was == Mode.Seen)
            Mode.Away -> Step(socket = false, leave = hidden)
        }
    }
}
