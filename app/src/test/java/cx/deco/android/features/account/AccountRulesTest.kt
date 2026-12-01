package cx.deco.android.features.account

import cx.deco.android.core.chat.Login
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountRulesTest {
    @Test fun handles() {
        assertEquals("gui", AccountRules.normalizeHandle(" @Gui "))
        assertEquals("a.b_c-1", AccountRules.normalizeHandle("a.b_c-1"))
        assertNull(AccountRules.normalizeHandle("a"))
        assertNull(AccountRules.normalizeHandle("_ab"))
        assertNull(AccountRules.normalizeHandle("tem espaço"))
        assertNull(AccountRules.normalizeHandle("x".repeat(25)))
    }

    @Test fun loginRowsShowDecoAlwaysAndOthersOnceUsed() {
        val rows = AccountRules.loginRows(listOf(Login("github", 5.0, 2), Login("email", 1.0, 1)))
        assertEquals(listOf("studio", "email", "github"), rows.map { it.method })
        assertNull(rows[0].used)
        assertEquals(2, rows[2].used!!.n)
        assertEquals(listOf("studio"), AccountRules.loginRows(emptyList()).map { it.method })
    }

    private fun wait(ref: String, ts: Double = 0.0, about: String? = null, text: String = "") =
        Me.Wait(bookId = "b1", room = "Sala", ref = ref, thread = "main", text = text, ts = ts, about = about)

    @Test fun agentAsksAreAWaitsOldestFirst() {
        val me = Me(email = "dex@x", waits = listOf(wait("a9", ts = 9.0), wait("m3"), wait("a2", ts = 2.0), wait("t1"), wait("ax")))
        assertEquals(listOf("a2", "a9"), AccountRules.agentAsks(me).map { it.ref })
    }

    @Test fun approveOnlyWhenTheOptionsHaveIt() {
        val permission = wait("a5", about = """{"options":["Aprovar","Negar"]}""")
        assertEquals("Aprovar", AccountRules.askApprove(permission))
        assertEquals(5L, AccountRules.askMessage(permission))
        assertNull(AccountRules.askApprove(wait("a5", about = """{"options":["Sim","Não"]}""")))
        assertNull(AccountRules.askApprove(wait("a5", about = """{"options":["Approve"]}"""))) // fewer than 2 is no choice
        assertNull(AccountRules.askApprove(wait("a5", about = "not json")))
        assertNull(AccountRules.askApprove(wait("a5")))
    }

    @Test fun askLineDropsTheOpenerAndMarkdown() {
        val ask = wait("a1", text = "⏸ Seu Claude pede permissão para **rodar** `rm`. Só vale a resposta da sua conta logada aqui.")
        assertEquals("pede permissão para rodar rm.", AccountRules.askLine(ask))
    }

    @Test fun noticeCountIsInvitesRequestsAndOneForAsks() {
        val me = Me(
            email = "dex@x",
            invites = listOf(Me.Invite("b2"), Me.Invite("b3")),
            requests = listOf(Me.FriendRequest("ana@x")),
            waits = listOf(wait("a1"), wait("a2"), wait("m4")),
        )
        assertEquals(4, AccountRules.noticeCount(me))
        assertEquals(0, AccountRules.noticeCount(null))
        assertEquals(0, AccountRules.noticeCount(Me(email = "dex@x", waits = listOf(wait("m4")))))
    }

    @Test fun centerSquare() {
        assertEquals(Triple(100, 0, 300), AccountRules.centerSquare(500, 300))
        assertEquals(Triple(0, 50, 200), AccountRules.centerSquare(200, 300))
    }
}
