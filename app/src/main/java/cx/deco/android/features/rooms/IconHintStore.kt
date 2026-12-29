package cx.deco.android.features.rooms

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The ✕ of "Dê uma cara pra esta sala" (room-shell.icon-hint), kept on this device per person and room, as the web's
 * localStorage `vb.roomIconHint` (iconIdeas.ts `hideIconHint`): a JSON list of "<email> <room>", the newest [KEEP].
 * [read] and [write] are the stored text (SharedPreferences in the app, a variable in tests).
 */
class IconHintStore(private val read: () -> String?, private val write: (String) -> Unit) {
    private fun list(): List<String> = runCatching {
        (Json.parseToJsonElement(read() ?: "[]") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }
    }.getOrNull().orEmpty()

    /** The ✕ hid the banner for this person in this room, on this device. */
    fun hidden(email: String, room: String): Boolean = id(email, room) in list()

    /** Hides the banner for good for this person in this room, on this device (the newest [KEEP]). */
    fun hide(email: String, room: String) {
        val id = id(email, room)
        val next = (list().filter { it != id } + id).takeLast(KEEP)
        write(JsonArray(next.map(::JsonPrimitive)).toString())
    }

    companion object {
        const val KEY = "vb.roomIconHint"
        const val KEEP = 200
        private fun id(email: String, room: String) = "$email $room"

        fun of(context: Context): IconHintStore {
            val prefs = context.applicationContext.getSharedPreferences("room-icon-hint", Context.MODE_PRIVATE)
            return IconHintStore({ prefs.getString(KEY, null) }, { prefs.edit().putString(KEY, it).apply() })
        }
    }
}
