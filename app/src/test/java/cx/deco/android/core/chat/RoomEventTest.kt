package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomEventTest {
    @Test fun stateDecodesTheSnapshotAndSqliteFlags() {
        val event = RoomEvent.parse(
            """{"jsonrpc":"2.0","method":"state","params":{"me":"dex@deco.cx","book":{"title":"Android"},
            "messages":[{"id":7,"thread":"main","author":"dex@deco.cx","ts":1700000000000,"text":"oi","edited":1700000000001,"deleted":null,"reply_to":null,"agent_name":"claude-2","kind":"agent","reactions":{"👍":["a@b.c"]},"files":null}],
            "epics":[{"id":"e1","title":"T","tasks":[{"id":"t1","title":"x","done":1}],"done":0,"from_msg":7}],
            "unread":["e1"],"full":["main"],"names":{"dex@deco.cx":"Dex"},"docs":{"e1":"# doc"}}}""",
        ) as RoomEvent.State
        val s = event.snapshot
        assertEquals("Android", s.book?.title)
        val m = s.messages.single()
        assertTrue(m.edited)
        assertFalse(m.deleted)
        assertTrue(m.isAgent)
        assertEquals(listOf("a@b.c"), m.reactions["👍"])
        assertTrue(s.epics!!.single().tasks.single().done)
        assertEquals(7L, s.epics!!.single().fromMsg)
        assertEquals("# doc", s.docs!!["e1"])
    }

    @Test fun repliesCarryTheRefusal() {
        assertEquals(RoomEvent.Reply("c-1", null), RoomEvent.parse("""{"jsonrpc":"2.0","id":"c-1","result":null}"""))
        assertEquals(
            RoomEvent.Reply("c-2", "não pode"),
            RoomEvent.parse("""{"jsonrpc":"2.0","id":"c-2","error":{"code":-32000,"message":"não pode"}}"""),
        )
    }

    @Test fun editsDeletesAndPersonEvents() {
        assertEquals(RoomEvent.Edited(3, "", true), RoomEvent.parse("""{"method":"msgEdit","params":{"id":3,"text":"","deleted":171}}"""))
        assertEquals(RoomEvent.Edited(3, "novo", false), RoomEvent.parse("""{"method":"msgEdit","params":{"id":3,"text":"novo","edited":171}}"""))
        assertEquals(RoomEvent.MeChanged, RoomEvent.parse("""{"method":"me","params":{"book":"x"}}"""))
        assertEquals(RoomEvent.Alert("b1"), RoomEvent.parse("""{"method":"alert","params":{"book":"b1"}}"""))
        assertEquals(
            RoomEvent.Presence(mapOf("a@x" to true, "b@x" to false), all = true),
            RoomEvent.parse("""{"method":"presence","params":{"people":[{"email":"a@x","online":true},{"email":"b@x","online":false}],"all":true}}"""),
        )
        val older = RoomEvent.parse("""{"method":"older","params":{"thread":"main","messages":[{"id":1}],"more":false}}""") as RoomEvent.Older
        assertEquals(1, older.messages.size)
        assertFalse(older.more)
    }

    @Test fun ignoresWhatItDoesNotKnow() {
        assertNull(RoomEvent.parse("""{"method":"openSide","params":{}}"""))
        assertNull(RoomEvent.parse("not json"))
        assertNull(RoomEvent.parse("""{"method":"msgEdit","params":{}}"""))
    }

    @Test fun bookUnreadAndPreviewFollowTheWeb() {
        val book = ChatJson.decodeFromString<Book>(
            """{"id":"b","title":null,"dm":1,"last_human_id":10,"last_agent_id":12,"read_id":8,"last_text":"## **Oi** pessoal","last_by":"x@y","last_by_name":"Ana Maria","last_agent":0,"updated_at":null}""",
        )
        assertTrue(book.isDM)
        assertEquals("", book.title)
        // web unreadCount: the newest person's message less the last you read (agent lines after it do not count).
        assertEquals(Book.Unread.Human(2), book.unread)
        assertEquals("Oi pessoal", book.preview(me = "dex@deco.cx", you = "você"))
        assertEquals("Ana: Oi pessoal", book.copy(dm = false).preview(me = "dex@deco.cx", you = "você"))
        assertEquals(Book.Unread.Agent, book.copy(readId = 10).unread)
        assertEquals(Book.Unread.None, book.withRead().unread)
    }

    @Test fun suggestionsComeInTheSnapshotAndAsTheirOwnEvent() {
        val state = RoomEvent.parse(
            """{"jsonrpc":"2.0","method":"state","params":{"suggestions":[{"title":"Login","tasks":["a","b"],"why":null}]}}""",
        ) as RoomEvent.State
        var s = RoomState().apply(state, MAIN_THREAD)
        assertEquals(listOf(Suggestion("Login", listOf("a", "b"))), s.suggestions)
        val next = RoomEvent.parse("""{"jsonrpc":"2.0","method":"suggestions","params":{"suggestions":[]}}""")
        assertEquals(RoomEvent.Suggestions(emptyList()), next)
        s = s.apply(next!!, MAIN_THREAD)
        assertTrue(s.suggestions.isEmpty())
        // A reconnect's snapshot without the field keeps what we had.
        s = s.copy(suggestions = listOf(Suggestion("X"))).apply(RoomEvent.State(RoomSnapshot()), MAIN_THREAD)
        assertEquals("X", s.suggestions.single().title)
    }

    @Test fun membersCarryDeclinedInvites() {
        val e = RoomEvent.parse(
            """{"jsonrpc":"2.0","method":"members","params":{"members":["a@x"],"invited":["b@x","c@x"],"pending":["b@x"],"declined":["c@x"]}}""",
        ) as RoomEvent.Members
        assertEquals(listOf("c@x"), e.declined)
        val s = RoomState().apply(e, MAIN_THREAD)
        assertEquals(listOf("c@x"), s.declined)
        assertEquals(listOf("b@x"), s.pending)
    }

    @Test fun historyCarriesTheVersions() {
        val event = RoomEvent.parse("""{"method":"history","params":{"id":9,"versions":[{"kind":"edit","text":"antes","by":"dex@x","ts":5}]}}""")
        assertEquals(RoomEvent.History(9, listOf(MessageVersion("edit", "antes", "dex@x", 5.0))), event)
    }

    @Test fun anEpicCarriesItsDeployStage() {
        val event = RoomEvent.parse("""{"method":"epics","params":{"epics":[{"id":"e1","prod":{"stage":"verified","note":"ok","at":3}}]}}""") as RoomEvent.Epics
        assertEquals(Epic.Production("verified", "ok", 3.0), event.epics.single().prod)
    }

    @Test fun epicsPatchAndDocVersions() {
        val patch = RoomEvent.parse(
            """{"method":"epicsPatch","params":{"changed":[{"id":"e2","title":"B","tasks":[{"id":"t1","title":"x","done":true,"owner":"a@b.c","due":"sexta"}]}],"order":["e2","e1"],"eh":"h"}}""",
        ) as RoomEvent.EpicsPatch
        assertEquals(listOf("e2", "e1"), patch.order)
        assertEquals("sexta", patch.changed.single().tasks.single().due)
        // No order: not a patch this app can apply.
        assertNull(RoomEvent.parse("""{"method":"epicsPatch","params":{"changed":[]}}"""))

        val versions = RoomEvent.parse(
            """{"method":"docVersions","params":{"epic":"","versions":[{"id":4,"by":["a@b.c","tasks"],"msg_id":9,"ts":1700000000000,"size":120}],"pending":false}}""",
        ) as RoomEvent.DocVersions
        assertEquals("", versions.epic)
        assertEquals(listOf("a@b.c", "tasks"), versions.versions.single().by)
        assertEquals(9L, versions.versions.single().msgId)

        val old = RoomEvent.parse(
            """{"method":"docVersion","params":{"id":4,"epic":"e1","text":"# antes","by":["a@b.c"],"msg_id":9,"ts":1700000000000}}""",
        ) as RoomEvent.DocVersionOpened
        assertEquals(DocVersionText(4, "e1", "# antes", listOf("a@b.c"), 1.7e12), old.version)
    }

    @Test fun decisionsCarryKindMessageAndVia() {
        val event = RoomEvent.parse(
            """{"method":"decisions","params":{"decisions":[{"id":1,"text":"Lançar","who":"Ana","kind":"approval","ts":1,"msg":42,"email":"ana@x","via":"claude"}]}}""",
        ) as RoomEvent.Decisions
        val d = event.decisions.single()
        assertEquals("approval", d.kind)
        assertEquals(42L, d.msg)
        assertEquals("claude", d.via)
    }

    /** feat/sent-via: where the author wrote it, beside (not instead of) an agent's model in `via`. */
    @Test fun aMessageCarriesWhereItWasSentFrom() {
        val sent = (RoomEvent.parse(
            """{"method":"msg","params":{"m":{"id":8,"thread":"main","author":"dex@x","ts":1,"text":"oi","kind":"agent","via":"Claude Opus 5.5","sent_via":"cli"}}}""",
        ) as RoomEvent.NewMessage).message
        assertEquals("cli", sent.sentVia)
        assertEquals("Claude Opus 5.5", sent.via)
        assertEquals("via Decochat CLI · Claude Opus 5.5", SentVia.line(sent.sentVia, sent.via))
        val older = (RoomEvent.parse("""{"method":"msg","params":{"m":{"id":9,"thread":"main","author":"dex@x","ts":1,"text":"oi"}}}""") as RoomEvent.NewMessage).message
        assertNull("a message saved without a source", SentVia.line(older.sentVia))
        val withoutSource = (RoomEvent.parse("""{"method":"msg","params":{"m":{"id":10,"author":"dex@x","text":"oi","sent_via":null}}}""") as RoomEvent.NewMessage).message
        assertNull(SentVia.line(withoutSource.sentVia))
    }
}
