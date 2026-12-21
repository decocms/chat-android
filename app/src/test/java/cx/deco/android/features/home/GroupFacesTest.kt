package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Test

/** dms.group: a group's face is its first two other people (web ConversationRow `group.others`, Avatar `kind: "group"`). */
class GroupFacesTest {
    private val me = Me(email = "eu@x", people = listOf(Me.Person("ana@x", "Ana", avatar = 3.0)))

    @Test fun theFirstTwoOthersWithTheirPictureWhenKnown() {
        val group = Book(id = "eeeeeeeeeeee", group = true, members = "eu@x, ana@x,bia@x,caio@x")
        assertEquals(listOf("ana@x" to 3.0, "bia@x" to null), groupFaces(group, me))
    }

    @Test fun youAreNeverOneOfTheFaces() {
        assertEquals(listOf("ana@x" to 3.0), groupFaces(Book(id = "eeeeeeeeeeee", group = true, members = "EU@x,ana@x"), me))
    }
}
