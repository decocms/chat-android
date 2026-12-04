package cx.deco.android.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** navigation.deep-links: the web router's link forms, opened in the app. */
class AppLinkTest {
    private val origin = "https://chat.decocms.com"
    private fun parse(url: String) = AppLink.parse(url, origin)

    @Test fun aRoomItsThreadItsMessage() {
        assertEquals(AppLink.Room("a6879c369533"), parse("https://chat.decocms.com/b/a6879c369533"))
        assertEquals(AppLink.Room("a6879c369533", thread = "f0f74020"), parse("https://chat.decocms.com/b/a6879c369533?t=f0f74020"))
        assertEquals(AppLink.Room("a6879c369533", thread = "e1", message = 42), parse("https://chat.decocms.com/b/a6879c369533?t=e1#m42"))
        assertEquals(AppLink.Room("a6879c369533", thread = "e9"), parse("https://chat.decocms.com/b/a6879c369533#ee9"))
        assertEquals(AppLink.Room("a6879c369533"), parse("https://chat.decocms.com/b/a6879c369533/?t=main"))
    }

    @Test fun theDocAFileAnApp() {
        assertEquals(AppLink.Room("abcdef12", pane = "doc"), parse("https://chat.decocms.com/b/abcdef12#doc"))
        assertEquals(AppLink.Room("abcdef12", thread = "e1", pane = "doc"), parse("https://chat.decocms.com/b/abcdef12#doc:e1"))
        assertEquals(AppLink.Room("abcdef12", pane = "files", file = "x9z"), parse("https://chat.decocms.com/b/abcdef12#fx9z"))
        assertEquals(AppLink.Room("abcdef12", pane = "apps"), parse("https://chat.decocms.com/b/abcdef12#app:board"))
    }

    @Test fun theHomeTheInboxArchivedSettings() {
        assertEquals(AppLink.Home(), parse("https://chat.decocms.com/"))
        assertEquals(AppLink.Home(), parse("https://chat.decocms.com"))
        assertEquals(AppLink.Home(inbox = true), parse("https://chat.decocms.com/?inbox"))
        assertEquals(AppLink.Archived, parse("https://chat.decocms.com/archived"))
        assertEquals(AppLink.Settings, parse("https://chat.decocms.com/settings"))
    }

    @Test fun aMentionLinkOpensTheProfile() {
        assertEquals(AppLink.Person("0123456789abcdef0123456789"), parse("https://chat.decocms.com/u/0123456789abcdef0123456789"))
        assertEquals(AppLink.Person("gimenes"), parse("https://chat.decocms.com/u/gimenes/"))
        assertEquals(AppLink.Agent("a_01HX"), parse("https://chat.decocms.com/a/a_01HX"))
        assertNull(parse("https://chat.decocms.com/a/"))
        assertNull(parse("https://evil.com/u/gimenes"))
    }

    @Test fun notOursOrNoScreenForIt() {
        assertNull(parse("https://evil.com/b/a6879c369533"))
        assertNull(parse("https://chat.decocms.com.evil.com/b/a6879c369533"))
        assertNull(parse("https://chat.decocms.com/b/AB"))
        assertNull(parse("https://chat.decocms.com/docs/x"))
        assertNull(parse("javascript:alert(1)"))
        assertEquals(AppLink.Room("abcdef12"), AppLink.parse("http://10.0.2.2:8787/b/abcdef12", "http://10.0.2.2:8787"))
    }
}
