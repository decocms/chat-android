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
 */
object AppForeground {
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    /** Call once from Application.onCreate. */
    fun install() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { _visible.value = true }
            override fun onStop(owner: LifecycleOwner) { _visible.value = false }
        })
    }
}
