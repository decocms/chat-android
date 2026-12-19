package cx.deco.android.navigation

import android.content.Context
import cx.deco.android.core.Prefs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * navigation.search-recent (web navigation/recent.ts `place` / `places` / `forgetPlaces`): the last places you had on
 * screen (a thread of a room or DM, main included), with the room's and the thread's titles as they were then, newest
 * first, per account on this device. The search ("Conversas") lists the first ones while nothing is typed (web
 * app-navigation/search.ts RECENT_PLACES). They keep titles, so they go on sign-out.
 */
class RecentPlaces(private val store: Prefs.Store) {
    /** Web `RecentPlace`: [room] is the room's title, [title] the thread's ("" for main). */
    @Serializable
    data class Place(val roomId: String, val thread: String, val room: String = "", val title: String = "")

    fun places(owner: String): List<Place> {
        if (owner.isEmpty()) return emptyList()
        return store.string(key(owner))
            ?.let { runCatching { json.decodeFromString<List<Place>>(it) }.getOrNull() }
            .orEmpty().take(KEPT)
    }

    /** [place] is on screen (web `enter` → `place`): it goes to the top of [owner]'s list, once. */
    fun enter(owner: String, place: Place) {
        if (owner.isEmpty()) return
        val prior = places(owner)
        val next = record(prior, place)
        if (next != prior) store.putString(key(owner), json.encodeToString(next))
    }

    /** Sign-out (web `forgetPlaces`): the places go, because they keep titles. */
    fun forget(owner: String) {
        if (owner.isNotEmpty()) store.putString(key(owner), null)
    }

    companion object {
        /** Web PLACES_KEPT. */
        const val KEPT = 10
        /** Web RECENT_PLACES: how many the search lists before anything is typed. */
        const val SHOWN = 3
        private const val CALL_THREAD = "call"
        private const val FILE = "recent-places"
        private val json = Json { ignoreUnknownKeys = true }
        private fun key(owner: String) = "places.$owner"

        fun of(context: Context) = RecentPlaces(Prefs.Shared(prefs(context)))

        /** Sign-out: every account's places on this device go (only one is signed in at a time). */
        fun forgetAll(context: Context) = prefs(context).edit().clear().apply()

        private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

        /**
         * Web `place`: [next] on top, deduped by room + thread, at most [KEPT]. The call's old chat and a thread still
         * being made are never places.
         */
        fun record(places: List<Place>, next: Place): List<Place> {
            if (next.thread == CALL_THREAD || next.thread.startsWith("pre:")) return places
            if (places.firstOrNull() == next) return places
            return (listOf(next) + places.filter { it.roomId != next.roomId || it.thread != next.thread }).take(KEPT)
        }

        /**
         * What the search lists (web services.ts `recentPlaces` + search.ts): the first [SHOWN] places, without the one
         * on screen now. [currentRoom] is the room on screen (null: none); its thread on screen is the newest place in
         * it, since every thread on screen is recorded.
         */
        fun recent(places: List<Place>, currentRoom: String?): List<Place> {
            val shown = currentRoom?.let { room -> places.firstOrNull { it.roomId == room } }
            return places.filter { shown == null || it.roomId != shown.roomId || it.thread != shown.thread }.take(SHOWN)
        }

        /**
         * The shell's top search (ShellHome): Recentes show while the field is focused and nothing is typed (web
         * SearchPalette: `recentRow` only while `query.trim()` is empty).
         */
        fun shown(focused: Boolean, query: String, recent: List<Place>): Boolean =
            focused && query.isBlank() && recent.isNotEmpty()

        /** The search key with nothing typed opens the first recent place (web SearchPalette: Enter opens the first row). */
        fun onSearchKey(query: String, recent: List<Place>): Place? = if (query.isBlank()) recent.firstOrNull() else null
    }
}
