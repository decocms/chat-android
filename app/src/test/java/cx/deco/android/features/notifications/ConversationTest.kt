package cx.deco.android.features.notifications

import cx.deco.android.core.LocalCache
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.AuthException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** car.notifications: the payloads, the conversation's key, what the car reads, the store. */
class ConversationTest {
    private val newPayload = mapOf(
        "title" to "Ana · Produto", "body" to "pode **olhar** o `deploy`?", "url" to "/b/r1?t=e1#m9", "tag" to "vb-r1",
        "book" to "r1", "thread" to "e1", "msg" to "9",
        "room_title" to "Produto", "thread_title" to "Deploy", "author" to "ana@deco.cx", "author_name" to "Ana",
        "author_kind" to "agent", "ts" to "1764800000000", "kind" to "mention", "speech" to "Pode olhar o deploy?", "dm" to "0",
    )

    @Test fun parsesTheNewPayload() {
        val push = PushMessage.parse(newPayload)!!
        assertTrue(push.structured)
        assertEquals(PushMessage.Kind.Mention, push.kind)
        assertEquals("Produto", push.roomTitle)
        assertEquals("Deploy", push.threadTitle)
        assertEquals("ana@deco.cx", push.author)
        assertEquals("Ana", push.authorName)
        assertTrue(push.agent)
        assertEquals(1764800000000, push.ts)
        assertFalse(push.dm)
        assertEquals("Pode olhar o deploy?", push.text)
        assertEquals(ConversationKey("r1", "e1"), push.key)
        assertTrue(push.conversation)
    }

    @Test fun newKindsDecideTheCar() {
        fun kind(k: String) = PushMessage.parse(newPayload + ("kind" to k))!!
        assertTrue(kind("message").conversation)
        assertTrue(kind("ask").conversation)
        assertFalse(kind("agent_wait").conversation)
        assertFalse(kind("call").conversation)
        assertFalse(kind("test").conversation)
        assertFalse(kind("digest").conversation)
        assertEquals(PushMessage.Kind.Other, kind("digest").kind)
        assertTrue(PushMessage.parse(newPayload + ("dm" to "1"))!!.dm)
        assertFalse(PushMessage.parse(newPayload + ("author_kind" to "human"))!!.agent)
    }

    /** Today's server (decocms/chat src/fcm.ts before the car PR): who and where come from the title. */
    @Test fun parsesTheOldPayload() {
        val push = PushMessage.parse(mapOf("title" to "Ana · Produto", "body" to "pode **olhar**?", "url" to "/b/r1#m9", "tag" to "vb-r1", "book" to "r1", "thread" to "main", "msg" to "9"))!!
        assertFalse(push.structured)
        assertEquals(PushMessage.Kind.Message, push.kind)
        assertEquals("Ana", push.authorName)
        assertEquals("Produto", push.roomTitle)
        assertFalse(push.dm)
        assertFalse(push.agent)
        assertNull(push.ts)
        assertEquals("pode olhar?", push.text)
        assertTrue(push.conversation)
        assertEquals(ConversationKey("r1", "main"), push.key)
    }

    @Test fun oldTitlesTellTheKind() {
        fun legacy(title: String, body: String = "oi", tag: String = "vb-r1") = PushMessage.Legacy.of(title, body, tag)
        assertEquals(PushMessage.Legacy(PushMessage.Kind.Message, "Ana", null, agent = false, dm = true), legacy("Ana"))
        assertEquals(PushMessage.Legacy(PushMessage.Kind.Ask, "Ana", "Produto", agent = false, dm = false), legacy("Ana espera sua resposta · Produto"))
        assertEquals(PushMessage.Kind.Ask, legacy("Ana is waiting for your answer · Produto").kind)
        // Your agent's question (often buttons): plain like the new server's agent_wait, no voice reply (MF-5).
        assertEquals(PushMessage.Legacy(PushMessage.Kind.AgentWait, "Seu agent pergunta", "Produto", agent = true, dm = false), legacy("❓ Seu agent pergunta · Produto"))
        assertFalse(PushMessage.parse(mapOf("title" to "❓ Seu agent pergunta · Produto", "body" to "A ou B?", "book" to "r1"))!!.conversation)
        assertEquals(PushMessage.Kind.AgentWait, legacy("⏸ Seu agent pede permissão · Produto").kind)
        assertEquals(PushMessage.Kind.Call, legacy("Ana iniciou uma call · Produto", body = "📞").kind)
        assertEquals(PushMessage.Kind.Call, legacy("Ana está ligando para você", body = "📞").kind)
        assertEquals(PushMessage.Kind.Test, legacy("Notificações ligadas", tag = "test").kind)
        // A room title with the separator in it stays whole.
        assertEquals("A · B", legacy("Ana · A · B").room)
        // Old payload: a call or an agent's wait is no conversation.
        assertFalse(PushMessage.parse(mapOf("title" to "Ana iniciou uma call · Produto", "body" to "📞", "book" to "r1"))!!.conversation)
        assertFalse(PushMessage.parse(mapOf("title" to "Notificações ligadas", "url" to "/", "tag" to "test"))!!.conversation)
    }

    @Test fun speechFallsBackToThePlainBody() {
        assertEquals("curto", Speech.of("curto", "**longo**"))
        assertEquals("longo", Speech.of(null, "**longo**"))
        assertEquals("longo", Speech.of("  ", "**longo**"))
        assertEquals("Título veja o site e … fim", Speech.plain("# Título\nveja [o site](https://x.y)\n\ne ```kotlin\nval x = 1\n``` fim"))
        assertEquals("um dois", Speech.plain("- um\n- dois"))
        assertEquals("snake_case fica", Speech.plain("`snake_case` fica"))
    }

    @Test fun theKeyIsRoomAndThread() {
        val key = ConversationKey("r1", "e1")
        assertEquals("r1:e1", key.id)
        assertEquals("conv:r1:e1", key.tag)
        assertEquals(key, ConversationKey.parse(key.id))
        assertEquals(ConversationKey("r1", "e:1"), ConversationKey.parse("r1:e:1"))
        assertNull(ConversationKey.parse("r1"))
        assertNull(ConversationKey.parse(":e1"))
        assertTrue(ConversationKey("r1").isMain)
        assertNotEquals(ConversationKey("r1", "main"), ConversationKey("r1", "e1"))
    }

    /** The same conversation always gets the same requestCode (String.hashCode is specified); its actions differ. */
    @Test fun requestCodesAreStable() {
        val key = ConversationKey("r1", "e1")
        assertEquals("r1:e1/reply".hashCode(), key.requestCode("reply"))
        assertEquals(ConversationKey("r1", "e1").requestCode("reply"), key.requestCode("reply"))
        assertNotEquals(key.requestCode("reply"), key.requestCode("read"))
        assertNotEquals(key.requestCode("reply"), ConversationKey("r1", "main").requestCode("reply"))
        assertNotEquals(key.requestCode("reply"), ConversationKey("r2", "e1").requestCode("reply"))
    }

    @Test fun titleIsRoomAndThread() {
        val room = Conversation("r1", "e1", roomTitle = "Produto", threadTitle = "Deploy")
        assertEquals("Produto · Deploy", room.title)
        assertTrue(room.group)
        assertEquals("Produto", room.copy(thread = "main").title)
        val ana = ConversationMessage(author = "a", name = "Ana", text = "oi", ts = 1)
        val dm = Conversation("d1", "main", dm = true, messages = listOf(ana))
        assertNull(dm.title)
        assertFalse(dm.group)
        assertEquals("Ana · Deploy", dm.copy(thread = "e1", threadTitle = "Deploy").title)
        assertTrue(dm.copy(thread = "e1").group)
    }

    @Test fun storeKeepsTheUnreadMessagesOfEachThread() {
        var t = 0L
        val store = ConversationStore(now = { ++t })
        val c = store.add(PushMessage.parse(newPayload)!!)!!.conversation
        assertEquals(1, c.messages.size)
        assertEquals("Ana", c.messages.single().name)
        assertTrue(c.messages.single().bot)
        assertEquals(9L, c.lastId)
        // FCM delivered it again: once.
        assertEquals(1, store.add(PushMessage.parse(newPayload)!!)!!.conversation.messages.size)
        // Another thread is another conversation.
        store.add(PushMessage.parse(newPayload + ("thread" to "main") + ("msg" to "10"))!!)
        assertEquals(2, store.list().size)
        // At most MAX_MESSAGES, the oldest go.
        for (i in 11..30) store.add(PushMessage.parse(newPayload + ("msg" to "$i") + ("ts" to "${1764800000000 + i}"))!!)
        val kept = store.get(ConversationKey("r1", "e1"))!!
        assertEquals(ConversationStore.MAX_MESSAGES, kept.messages.size)
        assertEquals(30L, kept.lastId)
        assertEquals(21L, kept.messages.first().id)
    }

    @Test fun yourReplyJoinsOnce() {
        val store = ConversationStore()
        val key = ConversationKey("r1", "e1")
        store.add(PushMessage.parse(newPayload)!!)
        store.addSelf(key, "já vou", "c1")
        val c = store.addSelf(key, "já vou", "c1")!!
        assertEquals(c, store.get(key))
        assertEquals(2, c.messages.size)
        assertTrue(c.messages.last().self)
        assertEquals(9L, c.lastId)
    }

    @Test fun storeOutlivesTheProcessAndForgets() {
        val disk = MemoryCache()
        ConversationStore(disk).add(PushMessage.parse(newPayload)!!)
        // A new process reads it back.
        val again = ConversationStore(disk)
        val key = ConversationKey("r1", "e1")
        assertEquals("Ana", again.get(key)!!.messages.single().name)
        // Read: gone, and it says what it was.
        assertEquals(9L, again.remove(key)!!.lastId)
        assertNull(ConversationStore(disk).get(key))
        // Sign-out: all gone.
        again.add(PushMessage.parse(newPayload)!!)
        again.clear()
        assertTrue(ConversationStore(disk).list().isEmpty())
    }

    @Test fun storeKeepsTheNewestConversations() {
        var t = 0L
        val store = ConversationStore(now = { ++t })
        for (i in 1..ConversationStore.MAX_CONVERSATIONS + 5) store.add(PushMessage.parse(newPayload + ("thread" to "e$i"))!!)
        assertEquals(ConversationStore.MAX_CONVERSATIONS, store.list().size)
        assertNull(store.get(ConversationKey("r1", "e1")))
        assertTrue(store.get(ConversationKey("r1", "e${ConversationStore.MAX_CONVERSATIONS + 5}")) != null)
    }

    /**
     * From the push that built the notification: a structured server reads one thread, main included;
     * an older one reads the room only for main, and a thread stays local.
     */
    @Test fun markReadFallsBack() {
        val main = ConversationKey("r1")
        val thread = ConversationKey("r1", "e1")
        assertEquals(ReadPolicy.Thread, ReadPolicy.of(thread, structured = true))
        assertEquals(ReadPolicy.Thread, ReadPolicy.of(main, structured = true))
        assertEquals(ReadPolicy.Room, ReadPolicy.of(main, structured = false))
        assertEquals(ReadPolicy.Local, ReadPolicy.of(thread, structured = false))
    }

    @Test fun silentAndRedeliveredPushesDontAlert() {
        assertTrue(PushMessage.parse(newPayload + ("silent" to "1"))!!.silent)
        assertFalse(PushMessage.parse(newPayload)!!.silent)
        assertFalse(PushMessage.parse(newPayload + ("silent" to "0"))!!.silent)
        assertTrue(PushPolicy.alerts(fresh = true, silent = false))
        assertFalse(PushPolicy.alerts(fresh = true, silent = true))
        assertFalse(PushPolicy.alerts(fresh = false, silent = false))
        val store = ConversationStore()
        val push = PushMessage.parse(newPayload)!!
        assertTrue(store.add(push)!!.fresh)
        // FCM delivered the same message again: an update, not a new alert.
        assertFalse(store.add(push)!!.fresh)
    }

    /** `then` runs under the store's lock: a slow repost after your reply can't land after a newer message's post. */
    @Test fun postsFollowTheStoresOrder() {
        val store = ConversationStore()
        val key = ConversationKey("r1", "e1")
        store.add(PushMessage.parse(newPayload)!!)
        val posted = java.util.Collections.synchronizedList(mutableListOf<Conversation?>())
        val slowStarted = java.util.concurrent.CountDownLatch(1)
        val reply = Thread {
            store.addSelf(key, "já vou", "c1") {
                slowStarted.countDown()
                Thread.sleep(200)
                posted += it
            }
        }
        reply.start()
        slowStarted.await()
        store.add(PushMessage.parse(newPayload + ("msg" to "10") + ("ts" to "1764800009999"))!!) { posted += it.conversation }
        reply.join()
        val last = posted.last()!!
        assertEquals(10L, last.lastId)
        assertTrue(last.messages.any { it.self })
    }

    /** Read meanwhile: your reply's repost finds nothing and must not bring the notification back. */
    @Test fun aReplyAfterTheReadDoesNotComeBack() {
        val store = ConversationStore()
        val key = ConversationKey("r1", "e1")
        store.add(PushMessage.parse(newPayload)!!)
        var cancelled = false
        store.remove(key) { cancelled = it != null }
        assertTrue(cancelled)
        var seen: Conversation? = Conversation("x")
        assertNull(store.addSelf(key, "já vou", "c1") { seen = it })
        assertNull(seen)
        assertNull(store.get(key))
    }

    @Test fun openingTheRoomClearsAllItsThreads() {
        val store = ConversationStore()
        store.add(PushMessage.parse(newPayload)!!)
        store.add(PushMessage.parse(newPayload + ("thread" to "main"))!!)
        store.add(PushMessage.parse(newPayload + ("book" to "r2") + ("url" to "/b/r2"))!!)
        var gone = emptyList<Conversation>()
        store.removeRoom("r1") { gone = it }
        assertEquals(setOf("r1:e1", "r1:main"), gone.map { it.key.id }.toSet())
        assertEquals(listOf("r2:e1"), store.list().map { it.key.id })
    }

    /** decocms/chat #956: a push per conversation (`vb-<room>-<thread>`) only when it turns unread; before, one per message under `vb-<room>`. */
    @Test fun aConversationsOwnTagSaysTheMessageMadeItUnread() {
        assertTrue(PushMessage.parse(newPayload + ("tag" to "vb-r1-e1"))!!.firstUnread)
        assertFalse(PushMessage.parse(newPayload)!!.firstUnread) // vb-r1: an older server
        assertFalse(PushMessage.parse(newPayload + ("tag" to "vb-r1-e2"))!!.firstUnread) // another thread's tag
        // Main: the url has no ?t= and the server says thread "main".
        val main = mapOf("title" to "Ana · Produto", "body" to "oi", "url" to "/b/r1#m9", "tag" to "vb-r1-main", "book" to "r1", "thread" to "main", "msg" to "9")
        assertTrue(PushMessage.parse(main)!!.firstUnread)
        assertTrue(PushMessage.parse(main - "thread")!!.firstUnread)
        assertFalse(PushMessage.parse(mapOf("title" to "Notificações ligadas", "url" to "/", "tag" to "test"))!!.firstUnread)
        assertEquals("vb-r1-e1", PushMessage.conversationTag("r1", "e1"))
    }

    /**
     * Dex on the DHU (thread 1575f8c0): read on the Mac, then a new message, and the car read the old ones
     * again. The new message's push made the thread unread, so the conversation starts over from it.
     */
    @Test fun aPushThatMadeTheThreadUnreadStartsItOver() {
        // Your reply was written before the new message.
        val store = ConversationStore(now = { 1764800050000L })
        val key = ConversationKey("r1", "e1")
        val tagged = newPayload + ("tag" to "vb-r1-e1")
        store.add(PushMessage.parse(tagged)!!)
        store.addSelf(key, "já vou", "c1")
        // Read on the Mac meanwhile (nothing on this phone); later a new message turns the thread unread again.
        val again = store.add(PushMessage.parse(tagged + ("msg" to "20") + ("ts" to "1764800100000") + ("speech" to "Deploy feito"))!!)!!
        assertTrue(again.fresh)
        assertEquals(listOf(20L), again.conversation.messages.map { it.id })
        assertEquals("Deploy feito", again.conversation.messages.single().text)
        assertEquals(20L, store.get(key)!!.lastId)
        // FCM delivers it again: nothing changes.
        assertEquals(listOf(20L), store.add(PushMessage.parse(tagged + ("msg" to "20") + ("ts" to "1764800100000"))!!)!!.conversation.messages.map { it.id })
        // A late push of an older message keeps what came after it.
        assertEquals(listOf(15L, 20L), store.add(PushMessage.parse(tagged + ("msg" to "15") + ("ts" to "1764800050000"))!!)!!.conversation.messages.map { it.id })
        // Other conversations are not touched.
        store.add(PushMessage.parse(newPayload + ("thread" to "e2") + ("tag" to "vb-r1-e2"))!!)
        assertEquals(listOf(15L, 20L), store.get(key)!!.messages.map { it.id })
    }

    /**
     * A new @mention or reply while the thread is still unread (decocms/chat pushes it with `again: "1"`): it sounds,
     * and it joins the messages already in the notification instead of starting it over.
     */
    @Test fun aPushWhileStillUnreadAddsToTheConversation() {
        val store = ConversationStore(now = { 1764800300000L })
        val key = ConversationKey("r1", "e1")
        val tagged = newPayload + ("tag" to "vb-r1-e1")
        store.add(PushMessage.parse(tagged)!!)
        val again = PushMessage.parse(tagged + ("msg" to "20") + ("ts" to "1764800100000") + ("again" to "1"))!!
        assertFalse(again.firstUnread)
        val added = store.add(again)!!
        assertTrue(added.fresh)
        assertTrue(PushPolicy.alerts(added.fresh, again.silent))
        assertEquals(listOf(9L, 20L), added.conversation.messages.map { it.id })
        assertEquals(listOf(9L, 20L), store.get(key)!!.messages.map { it.id })
        // Without `again` the same push starts the conversation over (the thread had been read).
        assertTrue(PushMessage.parse(tagged + ("again" to "0"))!!.firstUnread)
    }

    /**
     * Starting over keeps what came after the new message: your reply written after it (its push was late).
     * An older server's per-message pushes (the room's tag) only add, as before.
     */
    @Test fun startingOverKeepsWhatCameAfter() {
        val store = ConversationStore(now = { 1764800300000L })
        val key = ConversationKey("r1", "e1")
        store.add(PushMessage.parse(newPayload + ("tag" to "vb-r1-e1") + ("msg" to "20") + ("ts" to "1764800000000"))!!)
        store.addSelf(key, "ok", "c1")
        val c = store.add(PushMessage.parse(newPayload + ("tag" to "vb-r1-e1") + ("msg" to "21") + ("ts" to "1764800200000"))!!)!!.conversation
        assertEquals(listOf(21L, null), c.messages.map { it.id })
        val older = store.add(PushMessage.parse(newPayload + ("msg" to "22") + ("ts" to "1764800400000"))!!)!!.conversation
        assertEquals(listOf(21L, null, 22L), older.messages.map { it.id })
    }

    /** Swiped away: the store forgets it, so the next push is not posted with the old messages. */
    @Test fun aSwipedNotificationIsForgotten() {
        val store = ConversationStore()
        val key = ConversationKey("r1", "e1")
        store.add(PushMessage.parse(newPayload)!!)
        var gone: Conversation? = null
        assertEquals(9L, store.dismiss(key, upTo = 9) { gone = it }!!.lastId)
        assertEquals(9L, gone!!.lastId)
        assertNull(store.get(key))
        // The next message of an older server's per-message pushes is alone.
        assertEquals(listOf(10L), store.add(PushMessage.parse(newPayload + ("msg" to "10"))!!)!!.conversation.messages.map { it.id })
        // A message newer than the swiped notification was not seen: it stays.
        store.add(PushMessage.parse(newPayload + ("msg" to "11"))!!)
        assertNull(store.dismiss(key, upTo = 10))
        assertEquals(listOf(10L, 11L), store.get(key)!!.messages.map { it.id })
        assertNull(store.dismiss(ConversationKey("r9"), upTo = 1))
    }

    /** /api/me counts = the conversations unread for you on the server; one the device holds that is not there was read elsewhere. */
    @Test fun aConversationReadElsewhereIsForgotten() {
        var t = 1_000_000L
        val store = ConversationStore(now = { t })
        store.add(PushMessage.parse(newPayload)!!) // r1:e1
        store.add(PushMessage.parse(newPayload + ("thread" to "main") + ("msg" to "10"))!!) // r1:main
        store.add(PushMessage.parse(newPayload + ("book" to "r2") + ("url" to "/b/r2"))!!) // r2:e1
        t += ConversationStore.READ_GRACE_MS + 1
        var gone = emptyList<Conversation>()
        store.forgetRead(mapOf("r1" to mapOf("main" to 1), "r2" to mapOf("e1" to 0)), asked = t) { gone = it }
        assertEquals(setOf("r1:e1", "r2:e1"), gone.map { it.key.id }.toSet())
        assertEquals(listOf("r1:main"), store.list().map { it.key.id })
        // A push that came just before the answer was asked stays: the server may not have counted it yet.
        store.add(PushMessage.parse(newPayload + ("msg" to "30"))!!)
        assertTrue(store.forgetRead(emptyMap(), asked = t + 1_000).map { it.key.id } == listOf("r1:main"))
        assertEquals(listOf("r1:e1"), store.list().map { it.key.id })
    }

    /** A reply queued before a sign-out stays quiet after it. */
    @Test fun replyBelongsToTheAccountThatQueuedIt() {
        assertTrue(ReplyRetry.sameAccount(queued = 3, now = 3, signedIn = true))
        assertFalse(ReplyRetry.sameAccount(queued = 3, now = 4, signedIn = true))
        assertFalse(ReplyRetry.sameAccount(queued = 3, now = 3, signedIn = false))
    }

    @Test fun replyRetriesAreBoundedAndSpanMinutes() {
        // 30 s, 1, 2, 4 min between the attempts: several minutes, not ~70 s.
        val waits = (0 until ReplyRetry.MAX_ATTEMPTS - 1).sumOf { ReplyRetry.BACKOFF_SECONDS shl it }
        assertTrue(waits >= 180)
        assertTrue(ReplyRetry.again(IOException("offline"), 0))
        assertTrue(ReplyRetry.again(ApiException(503, "down"), ReplyRetry.MAX_ATTEMPTS - 2))
        assertFalse(ReplyRetry.again(IOException("offline"), ReplyRetry.MAX_ATTEMPTS - 1))
        assertFalse(ReplyRetry.again(ApiException(403, "no"), 0))
        assertTrue(ReplyRetry.again(ApiException(429, "slow"), 0))
        assertFalse(ReplyRetry.again(AuthException.SignedOut(), 0))
        assertFalse(ReplyRetry.again(IllegalStateException(), 0))
    }

    private class MemoryCache : LocalCache {
        val files = mutableMapOf<String, ByteArray>()
        override fun read(name: String) = files[name]
        override fun write(name: String, bytes: ByteArray) { files[name] = bytes }
        override fun clear() = files.clear()
        override fun delete(name: String) { files.remove(name) }
    }
}
