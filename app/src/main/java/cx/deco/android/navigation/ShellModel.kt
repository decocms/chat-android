package cx.deco.android.navigation

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * navigation.rail: the shell's state for the app's life (the activity's ViewModel, so a rotation
 * keeps it): the room in the main area, where Back goes, and each room's ViewModels ([stores]).
 * Links and notifications reach it from DecoNavHost; the rail and the rooms from [RailShell].
 */
class ShellModel(private val clock: () -> Long = System::currentTimeMillis) : ViewModel() {
    private val _shell = MutableStateFlow(Shell())
    val shell: StateFlow<Shell> = _shell.asStateFlow()

    private val _homeAsked = MutableStateFlow(0L)
    /** A new value: the main area with nothing open goes back to its first tab (the cube, a `/?inbox` link). */
    val homeAsked: StateFlow<Long> = _homeAsked.asStateFlow()

    private val _alone = MutableStateFlow<Pair<String, Long>?>(null)
    /**
     * The last room opened by itself (a link, a notification, the rail), with when: the home's lists do not stay
     * beside it on a wide screen, even if it was opened from them before ([RailShell] `besideHome`).
     */
    val alone: StateFlow<Pair<String, Long>?> = _alone.asStateFlow()

    val stores = RoomStores()

    private var last = 0L

    /** The time of an ask, never the same twice (two asks in one millisecond must still both count). */
    private fun tick(): Long = maxOf(clock(), last + 1).also { last = it }

    fun open(target: Room, from: ShellNav.From) {
        val at = tick()
        if (from != ShellNav.From.Inside) _alone.value = target.roomId to at
        _shell.value = ShellNav.open(_shell.value, target, from, at)
    }

    fun home() {
        _shell.value = ShellNav.home()
        _homeAsked.value = tick()
    }

    /** Back to the home without asking for its first tab (the bar's Threads or Salas, from your Inbox room). */
    fun close() {
        _shell.value = ShellNav.home()
    }

    /** A room deleted for everyone ([ShellNav.without]): if it was on screen, the Inbox on its first tab. */
    fun forget(roomId: String) {
        val open = _shell.value.room?.roomId == roomId
        _shell.value = ShellNav.without(_shell.value, roomId)
        if (open) _homeAsked.value = tick()
    }

    /** Back on a room's main conversation; false = nothing selected, the system handles it. */
    fun back(): Boolean {
        val next = ShellNav.back(_shell.value) ?: return false
        _shell.value = next
        return true
    }

    /** Signed out: nothing selected and every room closed. */
    fun reset() {
        _shell.value = Shell()
        stores.clear()
    }

    override fun onCleared() = stores.clear()
}
