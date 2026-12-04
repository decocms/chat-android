package cx.deco.android.features.car

import androidx.compose.ui.graphics.toArgb
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.Tint
import cx.deco.android.core.ui.avatarColor
import cx.deco.android.features.notifications.ConversationKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** car.app: every conversation and sender gets its own face, never the host's "You" fallback. */
class CarAvatarsTest {
    private val labels = CarLabels(you = "Você", thread = "Thread", file = "Arquivo", agent = "agente")
    private val dex = "dex@deco.cx"

    @Test fun aRoomIsItsIconElseItsInitialInItsTint() {
        val me = Me(email = dex)
        val plain = CarAvatars.room(Book(id = "r1", title = "produto"), me, "produto")
        assertEquals("P", plain.letter)
        assertEquals(avatarColor("r1").toArgb(), plain.color)
        assertNull(plain.photo)
        val tinted = CarAvatars.room(Book(id = "r1", title = "Produto", tint = "green"), me, "Produto")
        assertEquals(Tint.GREEN.color.toArgb(), tinted.color)
        val icon = CarAvatars.room(Book(id = "r1", title = "Produto", icon = 7.0), me, "Produto")
        assertEquals(CarPhoto.Room("r1", 7.0), icon.photo)
        // Two rooms, two faces (the bug: every row was the self person's "Y").
        assertNotEquals(plain, CarAvatars.room(Book(id = "r2", title = "Android"), me, "Android"))
    }

    @Test fun aDmIsTheOtherPersonAndYourSelfDmIsYou() {
        val me = Me(email = dex, name = "Dex", avatar = 3.0, dm = "d0")
        val dm = Book(id = "d1", dm = true, peerName = "Ana", peerAvatar = 5.0, members = "$dex,ana@deco.cx")
        val ana = CarAvatars.room(dm, me, "Ana")
        assertEquals("A", ana.letter)
        assertEquals(avatarColor("ana@deco.cx").toArgb(), ana.color)
        assertEquals(CarPhoto.Person("ana@deco.cx", 5.0), ana.photo)
        assertNull(CarAvatars.room(dm.copy(peerAvatar = null), me, "Ana").photo)
        val self = CarAvatars.room(Book(id = "d0", dm = true, members = dex), me, "Você")
        assertEquals(CarAvatars.self(me), self)
        assertEquals("D", self.letter)
        assertEquals(CarPhoto.Person(dex, 3.0), self.photo)
    }

    @Test fun sendersArePeopleOrTheAgentGlyph() {
        val photos = mapOf("ana@deco.cx" to 5.0)
        fun line(author: String, name: String, bot: Boolean = false) = CarLine(1, author, name, bot, false, "oi", 1, false)
        val ana = CarAvatars.sender(line("ana@deco.cx", "Ana"), photos)
        assertEquals("A", ana.letter)
        assertEquals(CarPhoto.Person("ana@deco.cx", 5.0), ana.photo)
        assertNull(CarAvatars.sender(line("bia@deco.cx", "Bia"), photos).photo)
        assertEquals(CarAvatars.AGENT, CarAvatars.sender(line("ana@deco.cx#claude", "claude", bot = true), photos))
        // An old push's author ("name:<name>") has no email to ask a photo for.
        assertNull(CarAvatars.sender(line("name:Caio", "Caio"), mapOf("name:Caio" to 1.0)).photo)
    }

    @Test fun photosAreWhatTheAppKnows() {
        val me = Me(
            email = dex, avatar = 3.0,
            people = listOf(Me.Person("ana@deco.cx", avatar = 5.0), Me.Person("bia@deco.cx")),
            books = listOf(Book(id = "d1", dm = true, peerAvatar = 8.0, members = "$dex,caio@deco.cx")),
        )
        assertEquals(mapOf(dex to 3.0, "ana@deco.cx" to 5.0, "caio@deco.cx" to 8.0), CarAvatars.photos(me))
    }

    @Test fun theInitialIsAWholeLetter() {
        assertEquals("É", CarAvatars.initial("épico"))
        assertEquals("A", CarAvatars.initial("  🚀 android"))
        assertEquals("7", CarAvatars.initial("7 dias"))
        assertEquals("#", CarAvatars.initial("🚀", fallback = "#"))
        assertEquals("?", CarAvatars.initial(""))
    }

    @Test fun theListCarriesEachRoomsFace() {
        val me = Me(email = dex, books = listOf(Book(id = "r1", title = "Produto", updatedAt = 2.0, icon = 4.0), Book(id = "r2", title = "Android", updatedAt = 1.0)))
        val targets = CarConversations.targets(me, null, emptyList(), labels)
        assertEquals(CarPhoto.Room("r1", 4.0), targets.first { it.key.room == "r1" }.avatar!!.photo)
        val lines = listOf(CarLine(1, "a", "A", false, false, "oi", 1, false))
        val thread = CarConversations.thread(targets.first { it.key.room == "r2" }, lines, labels)!!
        assertEquals("A", thread.avatar.letter)
        assertEquals(avatarColor("r2").toArgb(), thread.avatar.color)
        // Without a room behind it: still a face, from its title.
        assertEquals("P", CarConversations.thread(CarTarget(ConversationKey("r9"), "Produto"), lines, labels)!!.avatar.letter)
    }
}
