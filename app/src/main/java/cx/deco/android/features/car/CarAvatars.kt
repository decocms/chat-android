package cx.deco.android.features.car

import androidx.compose.ui.graphics.toArgb
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.Tint
import cx.deco.android.core.ui.avatarColor
import cx.deco.android.designsystem.DecoColors

/**
 * A face in the car (a conversation's icon, a message sender's): the photo when there is one ([photo]: a
 * room's icon, a person's picture), else [letter] in [ink] on [color] (ARGB), as the phone draws them
 * (core/ui Faces: RoomIcon, Avatar, an agent's ✻). Pure: [CarFaces] turns it into the car's bitmap.
 * Without one, Android Auto puts the "You" person's initial on every conversation.
 */
data class CarAvatar(
    val letter: String,
    val color: Int,
    val ink: Int = WHITE,
    val photo: CarPhoto? = null,
) {
    companion object {
        const val WHITE: Int = 0xFFFFFFFF.toInt()
    }
}

/** A picture on the deco.chat origin (core/ui ChatImages), loaded once off the main thread and cached. */
sealed interface CarPhoto {
    /** `/api/books/<id>/icon?v=<version>`. */
    data class Room(val id: String, val version: Double) : CarPhoto

    /** `/api/avatar/<email>?v=<version>`. */
    data class Person(val email: String, val version: Double) : CarPhoto
}

object CarAvatars {
    /** An agent (and "Novo prompt…"'s deco.chat): ✻ in lime on green, as its face on the phone. */
    val AGENT = CarAvatar(letter = "✻", color = DecoColors.brandGreen.toArgb(), ink = DecoColors.brandLime.toArgb())

    /**
     * A room's face on the list: a DM is its other person (their photo, else their initial in their colour),
     * your self-DM is you, a room is its icon, else its initial in its tint (or the colour of its id).
     * [title] = the name the list shows.
     */
    fun room(book: Book, me: Me, title: String): CarAvatar = when {
        book.isDM && book.id == me.dm -> self(me)
        book.isDM -> {
            val peer = book.peer(me.email)
            CarAvatar(
                letter = initial(title),
                color = avatarColor(peer ?: book.id).toArgb(),
                photo = if (peer != null && book.peerAvatar != null) CarPhoto.Person(peer, book.peerAvatar) else null,
            )
        }
        else -> CarAvatar(
            letter = initial(title, fallback = "#"),
            color = (Tint.color(book.tint) ?: avatarColor(book.id)).toArgb(),
            photo = book.icon?.let { CarPhoto.Room(book.id, it) },
        )
    }

    /** A conversation the list could not match to a room of yours (it still needs a face): its title's initial. */
    fun fallback(roomId: String, title: String): CarAvatar =
        CarAvatar(letter = initial(title, fallback = "#"), color = avatarColor(roomId).toArgb())

    /** You (the ConversationItem's self): your photo, else your initial. */
    fun self(me: Me): CarAvatar = CarAvatar(
        letter = initial(me.name?.takeIf { it.isNotBlank() } ?: me.email),
        color = avatarColor(me.email).toArgb(),
        photo = me.avatar?.let { CarPhoto.Person(me.email, it) },
    )

    /**
     * A message's sender ([CarLine]): an agent is ✻; a person their photo when [photos] knows its version,
     * else their initial in the colour of their email (the phone's Avatar).
     */
    fun sender(line: CarLine, photos: Map<String, Double>): CarAvatar {
        if (line.bot) return AGENT
        val email = line.author.takeUnless { it.startsWith("name:") }
        return CarAvatar(
            letter = initial(line.name.ifBlank { email.orEmpty() }),
            color = avatarColor(email ?: line.name).toArgb(),
            photo = email?.let { e -> photos[e]?.let { CarPhoto.Person(e, it) } },
        )
    }

    /** Whose picture the app knows (its version): the people you share rooms with, DM peers, you. */
    fun photos(me: Me): Map<String, Double> {
        val out = HashMap<String, Double>()
        me.people.forEach { p -> p.avatar?.let { out[p.email] = it } }
        me.books.filter { it.isDM }.forEach { b -> val peer = b.peer(me.email); if (peer != null && b.peerAvatar != null) out[peer] = b.peerAvatar }
        me.avatar?.let { out[me.email] = it }
        return out
    }

    /** The first letter or digit, upper case (a whole emoji or accented letter, never half of one); else [fallback]. */
    fun initial(text: String, fallback: String = "?"): String {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) return String(Character.toChars(cp)).uppercase()
            i += Character.charCount(cp)
        }
        return fallback
    }
}
