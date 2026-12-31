package cx.deco.android.features.account

import cx.deco.android.core.chat.AppRelease
import cx.deco.android.core.chat.ChatJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

/** home.update-notes on a phone: what "O que há de novo" lists (web releaseNotes.ts `itemsAfter` with nothing seen). */
class WhatsNewTest {
    private val json = """
        {"version":"1.11.227","tag":"v1.11.227","assets":{},"notes":[
          {"version":"1.11.9","pt":["Antiga"],"en":["Old"],"phone":[true]},
          {"version":"1.11.10","pt":["Salas leves","Menos CPU","Salas leves"],"en":["Light rooms"],
           "pt_desc":["Milhares de threads sem travar.",""],"en_desc":["Thousands of threads, smooth."],"phone":[true,true,true]}
        ]}
    """.trimIndent()
    private val release = ChatJson.decodeFromString<AppRelease>(json)

    @Test fun theNewestVersionByNumberWithItsSentences() {
        val c = WhatsNew.content(release, english = false)!!
        // 1.11.10 is newer than 1.11.9 (by number, not by text), whatever the order the server sent.
        assertEquals("1.11.10", c.version)
        // A repeated line once; a missing or "" sentence is a line with none.
        assertEquals(
            listOf(WhatsNew.Item("Salas leves", "Milhares de threads sem travar."), WhatsNew.Item("Menos CPU", "")),
            c.items,
        )
    }

    @Test fun englishWhenThePhoneIsAndTheNotesHaveIt() {
        assertEquals(listOf(WhatsNew.Item("Light rooms", "Thousands of threads, smooth.")), WhatsNew.content(release, english = true)!!.items)
        val ptOnly = release.copy(notes = listOf(AppRelease.Note("2.0.0", pt = listOf("Só em português"), phone = listOf(true))))
        assertEquals("Só em português", WhatsNew.content(ptOnly, english = true)!!.items.single().title)
    }

    @Test fun nothingWithoutNotes() {
        assertNull(WhatsNew.content(null, english = false))
        assertNull(WhatsNew.content(ChatJson.decodeFromString<AppRelease>("""{"version":"1.0.0","tag":"t","assets":{}}"""), english = false))
        assertNull(WhatsNew.content(release.copy(notes = listOf(AppRelease.Note("2.0.0", pt = listOf(" "), phone = listOf(true)))), english = false))
    }

    @Test fun aFailedReadIsNotNoNotes() = runBlocking {
        assertEquals(WhatsNew.Load.Failed, WhatsNew.read(english = false) { throw IOException("offline") })
        assertEquals(WhatsNew.Load.Ready(null), WhatsNew.read(english = false) { AppRelease("1.0.0") })
        // A closed sheet cancels its read: that is not a failure to show.
        assertThrows(CancellationException::class.java) { runBlocking { WhatsNew.read(english = false) { throw CancellationException() } } }
        Unit
    }

    /** The notes are the desktop's: a phone lists only the lines marked for it, each with its own sentence. */
    @Test fun onlyTheLinesForPhones() {
        val r = ChatJson.decodeFromString<AppRelease>(
            """{"version":"1.11.240","notes":[{"version":"1.11.240","pt":["Links abrem no computador","Salas leves","Tecla Z"],
              "en":["Links open on the computer","Light rooms","Z key"],"pt_desc":["No Mac.","Sem travar.","No teclado."],
              "phone":[false,true]}]}""",
        )
        assertEquals(listOf(WhatsNew.Item("Salas leves", "Sem travar.")), WhatsNew.content(r, english = false)!!.items)
        assertEquals(listOf("Light rooms"), WhatsNew.content(r, english = true)!!.items.map { it.title })
    }

    /** A version with nothing for phones gives way to the newest one that has something; with none, there is no news. */
    @Test fun aVersionWithNothingForPhonesIsSkipped() {
        val desktop = AppRelease.Note("1.11.240", pt = listOf("Touch Bar"))
        val off = AppRelease.Note("1.11.239", pt = listOf("Atalhos"), phone = listOf(false))
        val phone = AppRelease.Note("1.11.238", pt = listOf("Desfazer"), phone = listOf(true))
        assertEquals(
            WhatsNew.Content("1.11.238", listOf(WhatsNew.Item("Desfazer", ""))),
            WhatsNew.content(AppRelease("1.11.240", listOf(desktop, off, phone)), english = false),
        )
        assertNull(WhatsNew.content(AppRelease("1.11.240", listOf(desktop, off)), english = false))
    }

    @Test fun atMostTwelve() {
        val many = release.copy(notes = listOf(AppRelease.Note("2.0.0", pt = (1..20).map { "Item $it" }, phone = List(20) { true })))
        assertEquals(WhatsNew.MAX, WhatsNew.content(many, english = false)!!.items.size)
    }
}
