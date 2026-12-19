package cx.deco.android.core.chat

import cx.deco.android.core.chat.Optimistic.Outcome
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
