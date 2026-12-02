package cx.deco.android.navigation

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

/**
 * navigation.rail: each room in the shell keeps its own ViewModels (RoomModel with its socket and
 * thread, the panes' models), so switching rooms on the rail and back finds the room as it was.
 * The [keep] rooms used last stay alive; an older one is cleared (its socket closes, RoomModel saves
 * it to the device's RoomCache) and opens again from that copy at once.
 */
class RoomStores(private val keep: Int = KEEP) {
    private class Owner : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    /** Access order: the room used last is last. */
    private val owners = LinkedHashMap<String, Owner>(8, 0.75f, true)

    /** [roomId]'s owner, made the most recent. */
    fun owner(roomId: String): ViewModelStoreOwner = owners.getOrPut(roomId) { Owner() }.also { owners[roomId] }

    val rooms: List<String> get() = owners.keys.toList()

    /** Clears the rooms beyond [keep] (oldest first), never one of [protect]. Returns the ones cleared. */
    fun trim(protect: Set<String> = emptySet()): List<String> {
        val over = owners.size - keep
        if (over <= 0) return emptyList()
        val gone = owners.keys.filter { it !in protect }.take(over)
        gone.forEach { owners.remove(it)?.viewModelStore?.clear() }
        return gone
    }

    /** Signing out, or the shell going away: every room closes. */
    fun clear() {
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
    }

    companion object {
        const val KEEP = 4
    }
}
