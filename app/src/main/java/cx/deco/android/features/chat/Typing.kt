package cx.deco.android.features.chat

import cx.deco.android.core.chat.RoomEvent

/**
 * chat.typing-indicator, pure (JVM-testable). Who types in the open room (web root-room/typers.ts) and the composer's
 * typing.start / typing.end (web composer/typing.ts). iOS: the Typing part of `RoomModel.swift`.
 */
object Typing {
    /** A typingStart counts this long; the sender sends it again every [REFRESH_MS] while it types. */
    const val TTL_MS = 5_000L
    /** While you type, typing.start goes again at most this often. */
    const val REFRESH_MS = 3_000L
    /**
     * After a person's typingEnd or new message, a typingStart of theirs in that thread that comes this soon is
     * dropped (a start sent before the end can arrive after it); the sender waits this long after its typing.end.
     */
    const val QUIET_MS = 1_500L

    /** One person: the thread and until when they type; a person who stopped has [until] 0 and a [quiet] time. */
    data class Typer(val thread: String, val until: Long, val quiet: Long = 0)

    /**
     * The typers after one room event. A new message a person wrote (not their agent's) in the thread where they type
     * ends their typing, as their typingEnd does.
     */
    fun after(typers: Map<String, Typer>, event: RoomEvent, now: Long): Map<String, Typer> {
        val gone: Pair<String, String>
        when (event) {
            is RoomEvent.Typer -> if (event.start) {
                val typer = typers[event.by]
                // A late start of the thread that stopped (a start in another thread is a thread switch: it shows).
                if (typer != null && typer.quiet > now && typer.thread == event.thread) return typers
                return prune(typers, now) + (event.by to Typer(event.thread, now + TTL_MS))
            } else {
                val typer = typers[event.by]
                // Another device of that person stopped in another thread: this one still types.
                if (typer != null && typer.until > now && typer.thread != event.thread) return typers
                gone = event.by to event.thread
            }
            is RoomEvent.NewMessage -> {
                val m = event.message
                if (m.isAgent) return typers
                val typer = typers[m.author]
                if (typer == null || typer.until <= now || typer.thread != m.thread) return typers
                gone = m.author to m.thread
            }
            else -> return typers
        }
        return prune(typers, now) + (gone.first to Typer(gone.second, until = 0, quiet = now + QUIET_MS))
    }

    /** Without the ones whose time is up (the same map when none is). */
    fun prune(typers: Map<String, Typer>, now: Long): Map<String, Typer> {
        val kept = typers.filterValues { it.until > now || it.quiet > now }
        return if (kept.size == typers.size) typers else kept
    }

    /** The people who type in [thread] now, without you, in a stable order. */
    fun typingIn(typers: Map<String, Typer>, thread: String, me: String?, now: Long): List<String> =
        typers.filter { (email, t) -> email != me && t.thread == thread && t.until > now }.keys.sorted()

    /** "Ana está digitando…": one or two names, else a line without names. */
    sealed interface Line {
        data class One(val name: String) : Line
        data class Two(val a: String, val b: String) : Line
        data object Many : Line
    }

    fun line(names: List<String>): Line? = when (names.size) {
        0 -> null
        1 -> Line.One(names[0])
        2 -> Line.Two(names[0], names[1])
        else -> Line.Many
    }

    /**
     * The composer's typing.start / typing.end. [edit] on each change of the text of a thread, [stop] on a send, a
     * blur, a thread switch or when the composer leaves. An empty text is a stop. A start within [QUIET_MS] of a
     * typing.end in the same thread waits for that time to end, because the others drop it before then.
     */
    class Sender(
        private val send: (method: String, thread: String) -> Unit,
        private val now: () -> Long,
        private val schedule: (ms: Long, fn: () -> Unit) -> Any,
        private val cancel: (Any) -> Unit,
    ) {
        private var thread: String? = null
        private var last = 0L
        private var ended = 0L
        private var waiting: Any? = null

        fun edit(thread: String, text: String) {
            if (thread != this.thread) {
                stop()
                this.thread = thread
                ended = 0
            }
            if (text.isBlank()) return stop()
            val at = now()
            if (waiting != null || (last > 0 && at - last < REFRESH_MS)) return
            val wait = if (ended > 0) ended + QUIET_MS - at else 0
            if (wait > 0) waiting = schedule(wait) { start(thread) } else start(thread)
        }

        private fun start(thread: String) {
            waiting = null
            if (thread != this.thread) return
            last = now()
            send("typing.start", thread)
        }

        fun stop() {
            waiting?.let(cancel)
            waiting = null
            // Nothing went in the last TTL_MS: the others forgot it already.
            val live = last > 0 && now() - last < TTL_MS
            last = 0
            val thread = thread ?: return
            if (!live) return
            ended = now()
            send("typing.end", thread)
        }
    }
}
