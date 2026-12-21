package cx.deco.android.core.chat

import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The account's saved copy (decocms/chat#1538, web scripts/account-cache.test.ts): whose, which version, how old. */
class AccountCopyTest {
    private val me = ChatJson.parseToJsonElement("""{"email":"Ana@X.test","name":"Ana","books":[]}""")
    private fun thread(n: Int) = InboxThread(bookId = "aaaaaaaaaaaa", thread = "t$n", ts = n.toDouble())
    private val copy = AccountCopy.of(me, "Ana@X.test", listOf(thread(1)), now = 1_000)

    @Test fun sameAccountAndVersionIsUsed() {
        assertEquals(AccountCopy.VERSION, copy.v)
        assertEquals("ana@x.test", copy.account)
        assertEquals(AccountCopy.Verdict.Use, AccountCopy.verdict(copy, "ana@x.test", 2_000))
        // Before /api/me the session is the account (a sign-out clears the copy).
        assertEquals(AccountCopy.Verdict.Use, AccountCopy.verdict(copy, null, 2_000))
    }

    @Test fun anotherAccountVersionAgeOrBrokenIsDropped() {
        assertEquals(AccountCopy.Verdict.Drop, AccountCopy.verdict(copy, "bruno@x.test", 2_000))
        assertEquals(AccountCopy.Verdict.Drop, AccountCopy.verdict(copy.copy(v = AccountCopy.VERSION + 1), null, 2_000))
        assertEquals(AccountCopy.Verdict.Drop, AccountCopy.verdict(copy, null, 1_000 + AccountCopy.MAX_AGE_MS + 1))
        assertEquals(AccountCopy.Verdict.Drop, AccountCopy.verdict(copy.copy(me = null), null, 2_000))
        assertEquals(AccountCopy.Verdict.Drop, AccountCopy.verdict(AccountCopy(), null, 2_000))
        assertEquals(AccountCopy.Verdict.None, AccountCopy.verdict(null, null, 2_000))
    }

    @Test fun inboxNotReadStaysUnknownAndOnlyTheFirstThreadsAreKept() {
        assertNull(AccountCopy.of(me, "a@x.test", null, 1).inbox)
        val many = (0 until AccountCopy.THREADS + 5).map(::thread)
        val kept = AccountCopy.of(me, "a@x.test", many, 1).inbox!!
        assertEquals(AccountCopy.THREADS, kept.size)
        assertEquals("t0", kept.first().thread)
    }

    @Test fun roundTripsAsSaved() {
        val bytes = ChatJson.encodeToString(AccountCopy.serializer(), copy)
        val read = ChatJson.decodeFromString(AccountCopy.serializer(), bytes)
        assertEquals(copy, read)
        assertEquals("Ana@X.test", ChatJson.decodeFromJsonElement<Me>(read.me!!).email)
        assertEquals(listOf("t1"), read.inbox!!.map { it.thread })
    }
}
