package cx.deco.android.core.auth

import cx.deco.android.core.auth.SessionGate.Refresh
import cx.deco.android.core.chat.AuthException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** session.expiry (decocms/chat#1495, web features/application/signedOut.ts `checkSession`). */
class SessionGateTest {
    private class Fake(var refreshed: Refresh = Refresh.Done("t2"), var me: Int? = 200) {
        var token: String? = "t1"
        var clock = 0L
        var refreshes = 0
        var ends = 0
        val gate = SessionGate(
            current = { token },
            refresh = {
                refreshes++
                delay(10)
                refreshed.also { if (it is Refresh.Done) token = it.token }
            },
            confirm = { me },
            end = { ends++; token = null },
            nowMs = { clock },
        )
    }

    @Test fun perResource401WithMe200RefreshesOnceAndDoesNotSignOut() = runBlocking {
        val f = Fake(me = 200)
        assertEquals("t2", f.gate.unauthorized("t1"))
        assertEquals(1, f.refreshes)
        assertEquals(0, f.ends)
        // The retried call 401s again (room access, say): checked a moment ago, nothing more, still signed in.
        assertNull(f.gate.unauthorized("t2"))
        assertEquals(1, f.refreshes)
        assertEquals(0, f.ends)
        assertEquals("t2", f.token)
    }

    @Test fun concurrent401sShareOneRefresh() = runBlocking {
        val f = Fake()
        val tokens = (1..5).map { async { f.gate.unauthorized("t1") } }.awaitAll()
        assertEquals(List(5) { "t2" }, tokens)
        assertEquals(1, f.refreshes)
    }

    @Test fun refusedRefreshSignsOut() = runBlocking {
        val f = Fake(refreshed = Refresh.Refused)
        assertNull(f.gate.unauthorized("t1"))
        assertEquals(1, f.ends)
    }

    @Test fun me401AfterRefreshSignsOut() = runBlocking {
        val f = Fake(me = 401)
        assertNull(f.gate.unauthorized("t1"))
        assertEquals(1, f.ends)
    }

    @Test fun networkOr5xxNeverSignsOut() = runBlocking {
        val f = Fake(refreshed = Refresh.Unreachable)
        assertNull(f.gate.unauthorized("t1"))
        f.clock += SessionGate.GAP_MS
        f.refreshed = Refresh.Done("t2"); f.me = null
        assertEquals("t2", f.gate.unauthorized("t1"))
        f.clock += SessionGate.GAP_MS
        f.me = 503
        assertEquals("t2", f.gate.unauthorized("t2"))
        assertEquals(0, f.ends)
    }

    @Test fun checksAgainAfterTheGap() = runBlocking {
        val f = Fake()
        f.gate.unauthorized("t1")
        assertNull(f.gate.unauthorized("t2"))
        f.clock += SessionGate.GAP_MS
        f.refreshed = Refresh.Done("t3")
        assertEquals("t3", f.gate.unauthorized("t2"))
        assertEquals(2, f.refreshes)
    }

    @Test fun socket4401WithUnknownTokenStillChecks() = runBlocking {
        val f = Fake(me = 401)
        assertNull(f.gate.unauthorized(null))
        assertEquals(1, f.ends)
    }

    @Test fun signedOutDoesNothing() = runBlocking {
        val f = Fake().apply { token = null }
        assertNull(f.gate.unauthorized("t1"))
        assertEquals(0, f.refreshes)
    }

    /** A busy token endpoint (408/429) is not a refused grant: only a real refusal ends the session. */
    @Test fun busyTokenEndpointIsNotARefusal() {
        assertTrue(AuthException.Http("refresh", 400, "invalid_grant", "").isPermanent)
        assertTrue(AuthException.Http("refresh", 401, null, "").isPermanent)
        assertFalse(AuthException.Http("refresh", 429, null, "").isPermanent)
        assertFalse(AuthException.Http("refresh", 408, null, "").isPermanent)
        assertFalse(AuthException.Http("refresh", 503, null, "").isPermanent)
    }
}
