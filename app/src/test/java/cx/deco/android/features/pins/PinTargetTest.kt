package cx.deco.android.features.pins

import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Pin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinTargetTest {
    private val files = listOf(Attachment("f1", "briefing.pdf", "application/pdf"))

    @Test fun linksShowTheirHostAndGithubGetsItsIcon() {
        val link = PinTarget.resolve(Pin("p1", "link", "https://www.github.com/decocms/chat/"), files) as PinTarget.Link
        assertEquals("github.com", link.label)
        assertEquals("github.com/decocms/chat", link.detail)
        assertTrue(link.github)
        assertEquals("deco.chat", PinTarget.resolve(Pin("p2", "link", "https://chat.decocms.com", "deco.chat"), files).label)
    }

    @Test fun onlyHttpLinksOpen() {
        assertTrue(PinTarget.resolve(Pin("p1", "link", "javascript:alert(1)"), files) is PinTarget.Unavailable)
        assertTrue(PinTarget.resolve(Pin("p1", "live", "https://user:pw@x.dev"), files) is PinTarget.Unavailable)
        assertNull(PinTarget.normalize("ftp://x.com"))
    }

    @Test fun liveSitesCarryHostAndWhoPinned() {
        val live = PinTarget.resolve(Pin("p1", "live", "https://gui.tunnel.dev:8443/app", author = "gui@deco.cx"), files) as PinTarget.Live
        assertEquals("gui.tunnel.dev:8443", live.host)
        assertEquals("gui@deco.cx", live.author)
    }

    @Test fun filesAndAppsResolveAgainstTheRoom() {
        val file = PinTarget.resolve(Pin("p1", "file", "f1"), files) as PinTarget.File
        assertEquals("briefing.pdf", file.label)
        assertNull((PinTarget.resolve(Pin("p2", "file", "gone"), files) as PinTarget.File).file)
        assertEquals(PinTarget.App("room", "placar", "placar"), PinTarget.resolve(Pin("p3", "app", "placar"), files))
        assertEquals(PinTarget.App("abc123abc123", "board", "Quadro"), PinTarget.resolve(Pin("p4", "app", "abc123abc123/board", "Quadro"), files))
        assertTrue(PinTarget.resolve(Pin("p5", "app", "../x/y"), files) is PinTarget.Unavailable)
    }
}
