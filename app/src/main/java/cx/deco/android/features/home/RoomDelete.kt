package cx.deco.android.features.home

import androidx.annotation.StringRes
import cx.deco.android.R
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.Book

/**
 * navigation.room-delete: "Apagar sala" (web app-navigation/RoomMenu + AppNavigationDialogs, decocms/chat#1147).
 * The room's owner deletes it for everyone with `DELETE /api/books/:id`; a DM or a group is only archived (the
 * server answers 400). Pure, so the menu's rule and the refusals are unit-tested.
 */
object RoomDelete {
    /** The menu offers it only to the room's owner, never in a DM or a group (web RoomMenu). */
    fun offered(book: Book, you: String?): Boolean {
        val owner = book.owner?.takeIf { it.isNotBlank() } ?: return false
        return !book.isDM && !book.isChatChannel && !book.group && you != null && owner.equals(you, ignoreCase = true)
    }

    /** Why the server did not delete it, as a short line (the server's words, src/rooms.ts deleteRoom). */
    enum class Issue(@StringRes val text: Int) {
        NotOwner(R.string.home_delete_not_owner),
        Conversation(R.string.home_delete_conversation),
        Gone(R.string.home_delete_gone),
        /** A bare 404 or 405: a server without the route yet (before decocms/chat#1147 is deployed). */
        Unavailable(R.string.home_delete_unavailable),
        Failed(R.string.home_delete_failed),
    }

    fun issue(error: Throwable): Issue {
        val refused = error as? ApiException ?: return Issue.Failed
        return when (refused.status) {
            403 -> Issue.NotOwner
            400 -> Issue.Conversation
            404 -> if (refused.error != null) Issue.Gone else Issue.Unavailable
            405 -> Issue.Unavailable
            else -> Issue.Failed
        }
    }

    /** The confirm's state: [busy] while the server answers; [issue] = why it said no (the dialog stays open). */
    data class Pending(val roomId: String, val busy: Boolean, val issue: Issue? = null)
}
