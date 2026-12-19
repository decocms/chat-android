package cx.deco.android.core

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether any of the app's screens is visible. The sockets live only while it
 * is true: connect in the foreground, drop in the background (no push yet, so
 * a background socket would only burn battery; /api/me is refetched on return).
 *
 * [mode] adds whether a screen is in front ([Mode.Seen], resumed): an open room reads only then (decocms/chat#1502,
 * web application/seen.ts; Gimenes, deco.chat df22340d msg 3748). Started but paused (another window has the focus in
 * split screen, an overlay over the app) is [Mode.Hidden]: the room's socket closes and [cx.deco.android.core.chat.HiddenHere]
 * keeps you online without reading.
 */
object AppForeground {
    /** Seen: resumed (the room reads). Hidden: started, not resumed. Away: no screen visible. */
    enum class Mode {
        Seen, Hidden, Away;

        companion object {
            fun of(started: Boolean, resumed: Boolean): Mode = when {
                started && resumed -> Seen
                started -> Hidden
                else -> Away
            }
        }
    }

    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    private var resumed = false
    private val _mode = MutableStateFlow(Mode.Away)
    val mode: StateFlow<Mode> = _mode.asStateFlow()

    /** Call once from Application.onCreate. */
    fun install() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { _visible.value = true; update() }
            override fun onResume(owner: LifecycleOwner) { resumed = true; update() }
            override fun onPause(owner: LifecycleOwner) { resumed = false; update() }
            override fun onStop(owner: LifecycleOwner) { _visible.value = false; update() }
        })
    }

    private fun update() { _mode.value = Mode.of(_visible.value, resumed) }
}
