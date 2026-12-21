package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** navigation.favorites: web home/model.ts favoriteRooms and isFavorite. */
class FavoritesTest {
    @Test fun starredRoomsInTheOrderOfTheirStars() {
        val me = Me(
            email = "me@x.com",
            books = listOf(
                Book("b", favoriteAt = 300.0),
                Book("a", favoriteAt = 100.0),
                Book("c"),
                Book("d", favoriteAt = 0.0),
                Book("dm", dm = true, favoriteAt = 50.0),
            ),
        )
        assertEquals(listOf("a", "b"), Rail.favorites(me).map { it.id })
        assertEquals(emptyList<Book>(), Rail.favorites(null))
    }

    @Test fun favoriteAtDecodes() {
        assertTrue(ChatJson.decodeFromString<Book>("""{"id":"r1","favorite_at":1700000000000}""").isFavorite)
        assertFalse(ChatJson.decodeFromString<Book>("""{"id":"r1","favorite_at":null}""").isFavorite)
        assertFalse(ChatJson.decodeFromString<Book>("""{"id":"r1"}""").isFavorite)
    }
}
