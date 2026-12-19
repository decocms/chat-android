package cx.deco.android.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** navigation.search-paste-link: the cases of web search.ts `linkTarget` (a pasted link → the room it opens). */
class AppLinkQueryTest {
    private val origin = "https://chat.decocms.com"

    @Test fun aFullLinkOpensItsRoomThreadAndMessage() {
        assertEquals(
            AppLink.Room("a6879c369533", thread = "t1", message = 42),
            AppLink.fromQuery("  https://chat.decocms.com/b/a6879c369533?t=t1#m42 ", origin),
        )
    }

    @Test fun withoutTheSchemeItIsStillALink() {
        assertEquals(AppLink.Room("a6879c369533"), AppLink.fromQuery("chat.decocms.com/b/a6879c369533", origin))
        assertEquals(AppLink.Room("a6879c369533", thread = "x9"), AppLink.fromQuery("chat.decocms.com/b/a6879c369533#ex9", origin))
    }

    @Test fun anUppercaseSchemeCounts() {
        assertEquals(AppLink.Room("a6879c369533"), AppLink.fromQuery("HTTPS://chat.decocms.com/b/a6879c369533", origin))
    }

    @Test fun textWithSpacesIsASearch() {
        assertNull(AppLink.fromQuery("chat.decocms.com/b/a6879c369533 hello", origin))
        assertNull(AppLink.fromQuery("roadmap", origin))
        assertNull(AppLink.fromQuery("   ", origin))
    }

    @Test fun anotherHostIsNotOurs() {
        assertNull(AppLink.fromQuery("https://example.com/b/a6879c369533", origin))
        assertNull(AppLink.fromQuery("example.com/b/a6879c369533", origin))
    }

    @Test fun aPageThatIsNotARoomIsNotALinkResult() {
        assertNull(AppLink.fromQuery("chat.decocms.com/settings", origin))
        assertNull(AppLink.fromQuery("https://chat.decocms.com/", origin))
        assertNull(AppLink.fromQuery("ftp://chat.decocms.com/b/a6879c369533", origin))
    }

    @Test fun aLocalOriginTriesItsOwnSchemeFirst() {
        assertEquals(AppLink.Room("a6879c369533"), AppLink.fromQuery("localhost:8787/b/a6879c369533", "http://localhost:8787"))
    }
}
