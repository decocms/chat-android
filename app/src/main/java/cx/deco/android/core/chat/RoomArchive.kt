package cx.deco.android.core.chat

import kotlinx.serialization.Serializable

/**
 * "Arquivar sala" for everyone (web shared/roomArchive.ts): a room is archived for all its members (scope "room");
 * a DM, a group, a smart Inbox and a chat channel keep the personal archive (scope "me", sent as no scope).
 */
object RoomArchive {
    private val personalId = Regex("(dm|si|ch)[0-9a-f]{20}")

    /** Web `archiveScopeOf`: "room" (for everyone) or "me" (only for you). */
    fun scopeOf(id: String, dm: Boolean = false, group: Boolean = false): String =
        if (dm || group || personalId.matches(id)) "me" else "room"

    fun scopeOf(book: Book): String = scopeOf(book.id, book.dm, book.group)
}

/** Who archived the room for everyone, and when (the room's meta `archived`, shared/room.ts). */
@Serializable
data class RoomArchived(val at: Double = 0.0, val by: String = "")
