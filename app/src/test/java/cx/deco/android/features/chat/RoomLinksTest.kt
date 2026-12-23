package cx.deco.android.features.chat

import cx.deco.android.core.chat.MAIN_THREAD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * In-room links (deco.chat thread 84ea1892): `#doc`, `#doc:<thread>`, `#e<thread>`, `#m<id>` in a message's Markdown
 * and in a card's LinkButton open what the web opens (rich-text/links.ts linkTarget, CardView.svelte, room-scope
 * controller.ts richNavigate / openLinkedDoc / navigateMessage).
 */
class RoomLinksTest {
    private val room = "b1e9be13fb69"
    private val hosts = setOf("chat.decocms.com")
    private val origin = "https://chat.decocms.com"

    private fun target(url: String) = RoomLinks.target(url, room, hosts)

    @Test fun aMarkdownLinkKeepsItsBareHashAndIsNoChatUrl() {
        // The bug: the span's href is "#doc:0485e782", which is no deco.chat URL, so the tap went to the browser.
        val span = InlineMarkdown.parse("o [doc da thread](#doc:0485e782) e [isto](#m6450)").filter { it.link != null }
        assertEquals(listOf("#doc:0485e782", "#m6450"), span.map { it.link })
        assertNull(ChatLink.parse("#doc:0485e782"))
        assertEquals(RoomTarget.Doc("0485e782"), target(span[0].link!!))
        assertEquals(RoomTarget.Message(6450), target(span[1].link!!))
    }

    @Test fun bareHashesAsTheWebReadsThem() {
        assertEquals(RoomTarget.Doc(null), target("#doc"))
        assertEquals(RoomTarget.Doc("0485e782"), target("#doc:0485e782"))
        assertEquals(RoomTarget.Thread("84ea1892"), target("#e84ea1892"))
        assertEquals(RoomTarget.Message(6462), target("#m6462"))
        assertEquals(RoomTarget.Thread("a-b_c"), target("#ea-b_c"))
    }

    @Test fun otherHashesAndUrlsAreNotRoomPlaces() {
        assertNull(target("#m"))
        assertNull(target("#m0"))
        assertNull(target("#mabc"))
        assertNull(target("#e"))
        assertNull(target("#docs"))
        assertNull(target("#doc:"))
        assertNull(target("#doc:a b"))
        assertNull(target("#fabc123"))
        assertNull(target("#app:c1/tool"))
        assertNull(target("#section-2"))
        assertNull(target("https://example.com/b/$room#doc"))
        assertNull(target("https://github.com/decocms/chat#m12"))
        assertNull(target("mailto:a@b.c"))
        // Another room's link leaves the room (ChatNavigator), not opened here.
        assertNull(target("$origin/b/otherroom1#doc:0485e782"))
        assertNull(target("$origin/b/$room"))
        assertNull(target("$origin/b/$room?t=abc"))
    }

    @Test fun cardLinkButtonsReachTheSamePlaces() {
        // CardSpec.link turns a card's bare hash into this room's URL before the tap.
        assertEquals(RoomTarget.Doc(null), target(CardSpec.link("#doc", origin, room)))
        assertEquals(RoomTarget.Doc("0485e782"), target(CardSpec.link("#doc:0485e782", origin, room)))
        assertEquals(RoomTarget.Message(6450), target(CardSpec.link("#m6450", origin, room)))
        // `#e` becomes `?t=`: ChatLink opens that thread, as before.
        assertEquals("$origin/b/$room?t=84ea1892", CardSpec.link("#e84ea1892", origin, room))
        assertNull(target(CardSpec.link("#app:c1/tool", origin, room)))
        assertNull(target(CardSpec.link("https://example.com", origin, room)))
    }

    @Test fun ourUrlsToThisRoomWithAHash() {
        assertEquals(RoomTarget.Doc("t1"), target("$origin/b/$room?t=t1#doc"))
        assertEquals(RoomTarget.Doc(null), target("$origin/b/$room?t=main#doc"))
        assertEquals(RoomTarget.Message(5, "t1"), target("$origin/b/$room?t=t1#m5"))
        assertEquals(RoomTarget.Thread("t2"), target("https://sub.chat.decocms.com/b/$room#et2"))
    }

    private val threads = setOf("t1", "t2")
    private fun route(target: RoomTarget, current: String = "t1", known: Set<String>? = threads, threadOf: (Long) -> String? = { null }) =
        RoomLinks.route(target, current, known, threadOf)

    @Test fun aBareDocLinkOpensTheRoomsDocOverTheThreadOnScreen() {
        assertEquals(RoomRoute.Open("t1", doc = true), route(RoomTarget.Doc(null)))
        assertEquals(RoomRoute.Open(MAIN_THREAD, doc = true), route(RoomTarget.Doc(null), current = MAIN_THREAD))
    }

    @Test fun aThreadDocLinkOpensThatThreadAndItsDoc() {
        assertEquals(RoomRoute.Open("t2", doc = false), route(RoomTarget.Doc("t2")))
        assertEquals(RoomRoute.Open("t1", doc = false), route(RoomTarget.Doc("t1")))
        assertEquals(RoomRoute.Open(MAIN_THREAD, doc = true), route(RoomTarget.Doc(MAIN_THREAD)))
        assertEquals(RoomRoute.Gone, route(RoomTarget.Doc("gone")))
        // Before the room's state loads, nothing is refused.
        assertEquals(RoomRoute.Open("gone", doc = false), route(RoomTarget.Doc("gone"), known = null))
    }

    @Test fun aThreadLinkOpensTheThread() {
        assertEquals(RoomRoute.Open("t2"), route(RoomTarget.Thread("t2")))
        assertEquals(RoomRoute.Open(MAIN_THREAD), route(RoomTarget.Thread(MAIN_THREAD)))
        assertEquals(RoomRoute.Open("call"), route(RoomTarget.Thread("call")))
        assertEquals(RoomRoute.Gone, route(RoomTarget.Thread("nope")))
    }

    @Test fun aMessageLinkOpensItsThreadAtTheMessage() {
        assertEquals(RoomRoute.Open("t2", message = 9), route(RoomTarget.Message(9), threadOf = { if (it == 9L) "t2" else null }))
        // Not loaded: the link's own thread, else the one on screen.
        assertEquals(RoomRoute.Open("t2", message = 9), route(RoomTarget.Message(9, "t2")))
        assertEquals(RoomRoute.Open("t1", message = 9), route(RoomTarget.Message(9)))
    }
}
