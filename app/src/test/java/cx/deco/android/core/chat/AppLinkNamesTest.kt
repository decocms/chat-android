package cx.deco.android.core.chat

import cx.deco.android.features.chat.Chip
import cx.deco.android.features.chat.ChatLink
import cx.deco.android.features.chat.InlineMarkdown
import cx.deco.android.features.chat.RichContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** rich-text.app-links: web rich-text/AppLinkChip.svelte `label` and linkResolver.ts (iOS AppLinkNames.swift). */
class AppLinkNamesTest {
    private val pt = LinkResolution.Texts(callChat = "Chat da call", you = "Você", inWord = "em", privateRoom = "Sala privada")

    @Test fun messageSaysWhoAndWhere() {
        val m = LinkResolution.Message("r1", 7, "t1", "ana@x.com", "Ana Souza", threadTitle = "Lançamento", roomTitle = "Produto")
        assertEquals("↪ Ana Souza em Lançamento", m.label(pt))
        assertEquals("↪ Ana Souza em Produto", m.copy(threadTitle = null).label(pt))
        assertEquals("↪ Ana Souza em Chat da call", m.copy(thread = "call", threadTitle = null).label(pt))
        assertEquals("↪ Ana Souza em Você", m.copy(threadTitle = null, roomTitle = "").label(pt))
        assertEquals("↪ chat em Produto", m.copy(author = "ai", name = "Vibe", threadTitle = null).label(pt))
    }

    @Test fun threadRoomDmAndPrivate() {
        assertEquals("# Lançamento · Ana", LinkResolution.Thread("r1", "t1", "Lançamento", "Ana Souza").label(pt))
        assertEquals("# Lançamento", LinkResolution.Thread("r1", "t1", "Lançamento", null).label(pt))
        assertEquals("# Chat da call", LinkResolution.Thread("r1", "call", "", null).label(pt))
        assertEquals("# Produto", LinkResolution.Room("r1", "Produto").label(pt))
        assertEquals("@ Ana Souza", LinkResolution.Dm("dm1", "ana@x.com", "Ana Souza").label(pt))
        assertEquals("@ Você", LinkResolution.Dm("dm1", "me@x.com", "").label(pt))
        assertEquals("🔒 Sala privada", LinkResolution.Private.label(pt))
    }

    @Test fun marksStandInFrontOfTheWords() {
        val m = LinkResolution.Message("r1", 7, "t1", "ana@x.com", "Ana Souza", threadTitle = "Lançamento", roomTitle = "Produto", avatar = 3.0)
        assertEquals(ChipMark.Person("ana@x.com", "Ana Souza", 3.0), m.mark)
        assertEquals("Ana Souza em Lançamento", m.words(pt))
        val ai = m.copy(author = "ai", name = "Vibe", avatar = null)
        assertEquals(ChipMark.Chat, ai.mark)
        assertEquals("chat em Lançamento", ai.words(pt))
        val room = LinkResolution.Room("r1", "Produto", icon = 5.0)
        assertEquals(ChipMark.Room("r1", "Produto", 5.0), room.mark)
        assertEquals("Produto", room.words(pt))
        val dm = LinkResolution.Dm("dm1", "ana@x.com", "Ana Souza")
        assertEquals(ChipMark.Person("ana@x.com", "Ana Souza", null), dm.mark)
        assertEquals("Ana Souza", dm.words(pt))
        assertEquals("Você", LinkResolution.Dm("dm1", "me@x.com", "").words(pt))
        // A thread keeps its glyph; "Sala privada" has no mark.
        val thread = LinkResolution.Thread("r1", "t1", "Lançamento", "Ana Souza")
        assertNull(thread.mark)
        assertEquals("# Lançamento · Ana", thread.words(pt))
        assertNull(LinkResolution.Private.mark)
        assertEquals("🔒 Sala privada", LinkResolution.Private.words(pt))
    }

    @Test fun decodesPhotoAndIconVersions() {
        assertEquals(LinkResolution.Room("r1", "Produto", 12.0), LinkResolution.decode("""{"kind":"room","room":"r1","title":"Produto","icon":12}"""))
        assertEquals(LinkResolution.Dm("dm1", "ana@x.com", "Ana", 4.0), LinkResolution.decode("""{"kind":"dm","room":"dm1","email":"ana@x.com","name":"Ana","avatar":4}"""))
        assertEquals(
            LinkResolution.Message("r1", 7, "main", "ana@x.com", "Ana", null, "Produto", avatar = 9.0),
            LinkResolution.decode("""{"kind":"message","room":"r1","id":7,"thread":"main","author":"ana@x.com","name":"Ana","avatar":9,"threadTitle":null,"roomTitle":"Produto"}"""),
        )
    }

    @Test fun decodesTheServersAnswer() {
        assertEquals(LinkResolution.Private, LinkResolution.decode("""{"kind":"private"}"""))
        assertEquals(LinkResolution.Room("r1", "Produto"), LinkResolution.decode("""{"kind":"room","room":"r1","title":"Produto","icon":null}"""))
        assertEquals(
            LinkResolution.Thread("r1", "t1", "Lançamento", "Ana"),
            LinkResolution.decode("""{"kind":"thread","room":"r1","thread":"t1","title":"Lançamento","owner":"ana@x.com","ownerName":"Ana"}"""),
        )
        assertEquals(
            LinkResolution.Message("r1", 7, "main", "ana@x.com", "Ana", null, "Produto"),
            LinkResolution.decode("""{"kind":"message","room":"r1","id":7,"thread":"main","author":"ana@x.com","name":"Ana","avatar":null,"threadTitle":null,"roomTitle":"Produto"}"""),
        )
        assertNull(LinkResolution.decode("""{"kind":"room"}"""))
        assertNull(LinkResolution.decode("not json"))
    }

    @Test fun theOpenRoomNamesItsThreadsAndCall() {
        val epics = listOf(Epic(id = "t1", title = "Lançamento", owner = "ana@x.com"), Epic(id = "t2", title = "Sem dono"))
        val local = LinkResolution.local("r1", isDm = false, epics) { if (it == "ana@x.com") "Ana Souza" else it }
        assertEquals(LinkResolution.Thread("r1", "t1", "Lançamento", "Ana Souza"), local["r1|t1|"])
        assertEquals(LinkResolution.Thread("r1", "t2", "Sem dono", null), local["r1|t2|"])
        assertEquals(LinkResolution.Thread("r1", "call", "", null), local["r1|call|"])
        // The room itself and its messages ask the server.
        assertNull(local["r1||"])
        assertEquals(LinkResolution.Private, LinkResolution.local("dm1", isDm = true, emptyList()) { it }["dm1|call|"])
    }

    @Test fun aKnownLinkIsANamedChip() {
        val hosts = setOf("chat.decocms.com")
        val url = "https://chat.decocms.com/b/r2?t=t9#m12"
        assertEquals(AppLinkTarget("r2", "t9", 12), ChatLink.parse(url, hosts)?.target)
        assertEquals("r2|t9|12", AppLinkTarget("r2", "t9", 12).key)
        assertEquals(Chip.Message, InlineMarkdown.chip(url, RichContext(), hosts))
        val context = RichContext(links = mapOf("r2|t9|12" to LinkResolution.Private))
        assertEquals(Chip.Link(LinkResolution.Private), InlineMarkdown.chip(url, context, hosts))
        // A file link is never asked about.
        assertNull(ChatLink.parse("https://chat.decocms.com/b/r2#ffile1", hosts)?.target)
    }

    @Test fun asksOncePerPlaceAndForgetsFailures() {
        val names = AppLinkNames(CoroutineScope(Dispatchers.Unconfined))
        val link = AppLinkTarget("r2", null, null)
        var calls = 0
        var gate = CompletableDeferred<LinkResolution?>()
        // Before the API is known, links wait.
        names.request(link)
        assertEquals(0, calls)
        names.use(Any()) { calls++; gate.await() }
        assertEquals(1, calls)
        names.request(link) // in flight: not asked again
        assertEquals(1, calls)
        gate.complete(null) // a failed answer is not kept
        assertTrue(names.answers.value.isEmpty())
        gate = CompletableDeferred(LinkResolution.Room("r2", "Outra"))
        names.request(link)
        assertEquals(2, calls)
        assertEquals(LinkResolution.Room("r2", "Outra"), names.answers.value[link.key])
        names.request(link) // known: not asked again
        names.request(AppLinkTarget("r1", "t1"), known = mapOf("r1|t1|" to LinkResolution.Thread("r1", "t1", "x", null)))
        assertEquals(2, calls)
    }
}
