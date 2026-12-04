package cx.deco.android.features.car

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Inbox
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RouteSuggestion
import cx.deco.android.features.notifications.Conversation
import cx.deco.android.features.notifications.ConversationKey
import cx.deco.android.features.notifications.ConversationMessage
import cx.deco.android.features.notifications.ConversationStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** car.app: rooms, threads and messages → the car's ConversationItems. */
class CarConversationsTest {
    private val labels = CarLabels(you = "Você", thread = "Thread", file = "Arquivo", agent = "agente")
    private val dex = "dex@deco.cx"

    private fun book(id: String, title: String, updated: Double, readId: Long = 0, dm: Boolean = false, peer: String? = null, members: String? = null) =
        Book(id = id, title = title, updatedAt = updated, readId = readId, dm = dm, peerName = peer, members = members)

    private fun me(vararg books: Book, waits: List<Me.Wait> = emptyList(), people: List<Me.Person> = emptyList()) =
        Me(email = dex, name = "Dex", books = books.toList(), waits = waits, people = people)

    private fun msg(id: Long, author: String, text: String, thread: String = MAIN_THREAD, kind: String? = null, agentName: String? = null, ts: Double = id * 1000.0) =
        Message(id = id, thread = thread, author = author, ts = ts, text = text, kind = kind, agentName = agentName)

    @Test fun targetsAreRoomsAndThreadsWithNewsNewestFirst() {
        val me = me(
            book("r1", "Produto", updated = 100.0),
            book("r2", "Android", updated = 300.0),
            book("r3", "", updated = 200.0, dm = true, peer = "Ana", members = "$dex,ana@deco.cx"),
            waits = listOf(Me.Wait(bookId = "r1", ref = "m7", thread = "e9", topic = "Deploy", ts = 400.0)),
        )
        val inbox = Inbox(mentions = listOf(Inbox.Mention(bookId = "r2", msgId = 5, thread = "e2", ts = 250.0)))
        val stored = listOf(
            Conversation(room = "r1", thread = "e9", threadTitle = "Deploy", messages = listOf(ConversationMessage(id = 8, author = "a", name = "A", text = "x", ts = 500))),
            // A room you left: not shown.
            Conversation(room = "gone", messages = listOf(ConversationMessage(id = 1, author = "a", name = "A", text = "x", ts = 900))),
        )
        val targets = CarConversations.targets(me, inbox, stored, labels)
        assertEquals(listOf("r1:e9", "r2:main", "r2:e2", "r3:main", "r1:main"), targets.map { it.key.id })
        val deploy = targets.first()
        assertEquals("Deploy", deploy.threadTitle)
        assertEquals(500.0, deploy.activity, 0.0)
        assertEquals(setOf(8L), deploy.unread)
        // A DM is named by the other person, as on the home.
        assertEquals("Ana", targets.first { it.key.room == "r3" }.roomTitle)
        assertTrue(targets.first { it.key.room == "r3" }.dm)
    }

    @Test fun targetsStopAtTheMax() {
        val books = (1..20).map { book("r$it", "Sala $it", updated = it.toDouble()) }.toTypedArray()
        val targets = CarConversations.targets(me(*books), null, emptyList(), labels)
        assertEquals(CarConversations.MAX_CONVERSATIONS, targets.size)
        assertEquals("r20", targets.first().key.room)
    }

    @Test fun itemIdIsTheRoomShortcutOnMainAndRoomThreadElsewhere() {
        // Stage 1's ConversationShortcuts uses the room id as the shortcut id: the main thread's item matches it.
        assertEquals("r1", CarConversations.itemId(ConversationKey("r1", MAIN_THREAD)))
        assertEquals("r1:e9", CarConversations.itemId(ConversationKey("r1", "e9")))
    }

    @Test fun linesAreTheNewestFiveSpeakableOnesWithSelfAndBots() {
        val target = CarTarget(ConversationKey("r1"), roomTitle = "Produto", readId = 6)
        val messages = listOf(
            msg(1, "ana@deco.cx", "velha"),
            msg(2, "ana@deco.cx", "outra velha"),
            msg(3, dex, "**oi** time"),
            msg(4, "ana@deco.cx", "apagada").copy(deleted = true),
            msg(5, "ana@deco.cx", "lembrete").copy(quiet = true),
            msg(6, dex, "feito", kind = "agent", agentName = "claude-2"),
            msg(7, "bob@deco.cx", "```kotlin\nval x = 1\n```\nolha o [link](https://x.y)"),
            msg(8, "ana@deco.cx", ""),
            msg(9, "ana@deco.cx", "outra thread", thread = "e1"),
            msg(10, "ai", "resumo"),
        )
        val names = mapOf("ana@deco.cx" to "Ana")
        val lines = CarConversations.lines(target, messages.shuffled(), dex, names, labels)
        assertEquals(listOf(2L, 3L, 6L, 7L, 10L), lines.map { it.id })
        val (ana, mine, agent, bob, vibe) = lines
        assertEquals("Ana", ana.name)
        assertFalse(ana.bot)
        assertTrue(ana.read)
        // You wrote it: self, and read.
        assertTrue(mine.self)
        assertEquals("oi time", mine.text)
        // Your own agent is not you: a bot, named by its @name, keyed apart from you.
        assertFalse(agent.self)
        assertTrue(agent.bot)
        assertEquals("claude-2", agent.name)
        assertEquals("$dex#claude-2", agent.author)
        assertTrue(agent.read)
        // No name known: the email's first part. Markdown made speakable, after the read mark: unread.
        assertEquals("bob", bob.name)
        assertEquals("… olha o link", bob.text)
        assertFalse(bob.read)
        assertTrue(vibe.bot)
        assertEquals("vibe", vibe.name)
    }

    @Test fun threadLinesAreUnreadFromTheFirstKnownUnreadMessage() {
        val target = CarTarget(ConversationKey("r1", "e1"), roomTitle = "Produto", unread = setOf(12L))
        val messages = (10L..13L).map { msg(it, "ana@deco.cx", "m$it", thread = "e1") }
        val lines = CarConversations.lines(target, messages, dex, emptyMap(), labels)
        assertEquals(listOf(true, true, false, false), lines.map { it.read })
    }

    @Test fun aFilesOnlyMessageSaysItsFilesAndLongTextIsCut() {
        val files = msg(1, "ana@deco.cx", "").copy(files = listOf(Message.File(id = "f", name = "plano.pdf")))
        assertEquals("Arquivo: plano.pdf", CarConversations.speakable(files, labels))
        val long = "palavra ".repeat(100)
        val cut = CarConversations.cut(long.trim())
        assertTrue(cut.length <= CarConversations.MAX_CHARS + 1)
        assertTrue(cut.endsWith("palavra…"))
    }

    @Test fun threadTitlesAndGroups() {
        val lines = listOf(CarLine(1, "a", "A", false, false, "oi", 1, false))
        val main = CarConversations.thread(CarTarget(ConversationKey("r1"), "Produto"), lines, labels)!!
        assertEquals("r1", main.id)
        assertEquals("Produto", main.title)
        assertTrue(main.group)
        assertEquals(1L, main.upTo)
        val thread = CarConversations.thread(CarTarget(ConversationKey("r1", "e1"), "Produto", threadTitle = "Deploy"), lines, labels)!!
        assertEquals("r1:e1", thread.id)
        assertEquals("Produto · Deploy", thread.title)
        val untitled = CarConversations.thread(CarTarget(ConversationKey("r1", "e2"), "Produto"), lines, labels)!!
        assertEquals("Produto · Thread", untitled.title)
        // A DM's main thread is one-to-one; its threads are groups (as car.notifications).
        assertFalse(CarConversations.thread(CarTarget(ConversationKey("d1"), "Ana", dm = true), lines, labels)!!.group)
        assertTrue(CarConversations.thread(CarTarget(ConversationKey("d1", "e1"), "Ana", dm = true), lines, labels)!!.group)
        // The host refuses an empty conversation: none is made.
        assertNull(CarConversations.thread(CarTarget(ConversationKey("r1"), "Produto"), emptyList(), labels))
    }

    @Test fun storedPushMessagesStandInWhenTheRoomCannotBeRead() {
        val c = Conversation(
            room = "r1",
            messages = listOf(
                ConversationMessage(id = 1, author = "ana@deco.cx", name = "Ana", text = "oi", ts = 1),
                ConversationMessage(author = ConversationStore.SELF, name = ConversationStore.SELF, text = "já vou", ts = 2, self = true, clientId = "c"),
            ),
        )
        val lines = CarConversations.lines(c)
        assertEquals(listOf(false, true), lines.map { it.self })
        assertEquals(listOf(false, true), lines.map { it.read })
    }

    @Test fun namesComeFromWhatTheAppKnows() {
        val me = me(
            book("r1", "Produto", 1.0).copy(lastBy = "bob@deco.cx", lastByName = "Bob"),
            book("d1", "", 1.0, dm = true, peer = "Ana", members = "$dex,ana@deco.cx"),
            people = listOf(Me.Person("cid@deco.cx", "Cid")),
        )
        val names = CarConversations.names(me, null, emptyList())
        assertEquals("Bob", names["bob@deco.cx"])
        assertEquals("Ana", names["ana@deco.cx"])
        assertEquals("Cid", names["cid@deco.cx"])
        assertEquals("zed", CarConversations.nameOf("zed@x.y", names))
    }

    @Test fun newPromptGoesWhereTheRouterSaysElseTheNewestRoom() {
        val me = me(book("old", "Velha", 1.0), book("new", "Nova", 9.0))
        val picked = PromptRoute.of(RouteSuggestion(pick = RouteSuggestion.Pick(bookId = "r7", epicId = "e3")), me)
        assertEquals(PromptRoute.Target(ConversationKey("r7", "e3"), routed = true), picked)
        assertEquals(PromptRoute.Target(ConversationKey("r7", MAIN_THREAD), routed = true), PromptRoute.of(RouteSuggestion(pick = RouteSuggestion.Pick(bookId = "r7")), me))
        // The router would open a new room, or did not answer: the newest room's main thread.
        assertEquals(PromptRoute.Target(ConversationKey("new", MAIN_THREAD), routed = false), PromptRoute.of(RouteSuggestion(newRoomTitle = "X"), me))
        assertEquals(PromptRoute.Target(ConversationKey("new", MAIN_THREAD), routed = false), PromptRoute.of(null, me))
        assertNull(PromptRoute.of(null, me()))
    }

    @Test fun newPromptIsNotOfferedWhileTheAppIsLocked() {
        assertTrue(CarConversations.offersPrompt(lockOn = false, locked = true, rooms = true))
        assertTrue(CarConversations.offersPrompt(lockOn = true, locked = false, rooms = true))
        assertFalse(CarConversations.offersPrompt(lockOn = true, locked = true, rooms = true))
        assertFalse(CarConversations.offersPrompt(lockOn = false, locked = false, rooms = false))
    }
}
