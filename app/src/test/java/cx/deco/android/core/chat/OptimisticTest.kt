package cx.deco.android.core.chat

import cx.deco.android.core.chat.Optimistic.Outcome
import cx.deco.android.core.chat.Optimistic.Action.Phase as P
import org.junit.Assert.assertEquals
import org.junit.Test

/** system.unconfirmed: web features/optimistic/index.ts `classify`. */
class OptimisticTest {
    @Test fun answeredIsOk() = assertEquals(Outcome.Ok, Optimistic.classify(null))

    @Test fun notSentOrRefusedIsRefused() {
        assertEquals(Outcome.Refused, Optimistic.classify(SocketException.Offline()))
        assertEquals(Outcome.Refused, Optimistic.classify(SocketException.Refused("no such message in this room", -32002)))
        for (status in listOf(400, 401, 403, 429)) assertEquals(Outcome.Refused, Optimistic.classify(ApiException(status, "x")))
    }

    @Test fun maybeRanIsLost() {
        assertEquals(Outcome.Lost, Optimistic.classify(SocketException.Unconfirmed()))
        assertEquals(Outcome.Lost, Optimistic.classify(SocketException.Refused("socket closed", lost = true)))
        assertEquals(Outcome.Lost, Optimistic.classify(SocketException.Refused("timeout")))
        assertEquals(Outcome.Lost, Optimistic.classify(SocketException.Refused("disconnected")))
        assertEquals(Outcome.Lost, Optimistic.classify(ApiException(500, "server error")))
        assertEquals(Outcome.Lost, Optimistic.classify(java.io.IOException("network")))
    }
}

/** system.unconfirmed: web features/optimistic/index.ts `createAction` (review = true). */
class OptimisticActionTest {

    @Test fun refusedIsErrorAndFree() = kotlinx.coroutines.runBlocking {
        val a = Optimistic.Action(wait = {})
        assertEquals(Outcome.Refused, a.run { throw SocketException.Refused("nope") })
        assertEquals(P.Error, a.view.value.phase)
        assertEquals("nope", a.view.value.error)
        assertEquals(false, a.busy)
    }

    @Test fun lostStaysBusyUntilReviewed() = kotlinx.coroutines.runBlocking {
        val a = Optimistic.Action(wait = {})
        assertEquals(Outcome.Lost, a.run { throw SocketException.Unconfirmed() })
        assertEquals(P.Unconfirmed, a.view.value.phase)
        assertEquals(true, a.busy)
        a.reset() // "Conferi o estado atual"
        assertEquals(P.Idle, a.view.value.phase)
        assertEquals(false, a.busy)
    }

    @Test fun answeredAndConfirmedIsIdle() = kotlinx.coroutines.runBlocking {
        val a = Optimistic.Action(wait = { error("no wait when already confirmed") })
        assertEquals(Outcome.Ok, a.run(confirmed = { true }) {})
        assertEquals(P.Idle, a.view.value.phase)
    }

    @Test fun answeredButNeverConfirmedIsUnconfirmed() = kotlinx.coroutines.runBlocking {
        val a = Optimistic.Action(wait = {})
        a.run {}
        assertEquals(P.Unconfirmed, a.view.value.phase)
        assertEquals(true, a.busy)
    }

    @Test fun confirmedDuringTheWaitIsIdle() = kotlinx.coroutines.runBlocking {
        lateinit var a: Optimistic.Action
        a = Optimistic.Action(wait = { a.confirm() })
        a.run {}
        assertEquals(P.Idle, a.view.value.phase)
        assertEquals(false, a.busy)
    }

    @Test fun withoutReviewUnconfirmedIsOver() = kotlinx.coroutines.runBlocking {
        val a = Optimistic.Action(review = false, wait = {})
        a.run { throw SocketException.Unconfirmed() }
        assertEquals(P.Unconfirmed, a.view.value.phase)
        assertEquals(false, a.busy)
    }
}
