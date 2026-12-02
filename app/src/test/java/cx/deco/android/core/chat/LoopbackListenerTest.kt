package cx.deco.android.core.chat

import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.Socket

class LoopbackListenerTest {
    /** Cancelled and drained by the rule when the test ends. */
    @get:Rule val main = MainDispatcherRule()
    private val scope = main.scope(Dispatchers.IO)

    private fun get(port: Int, target: String): String = Socket("127.0.0.1", port).use { s ->
        s.getOutputStream().write("GET $target HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n".toByteArray())
        s.getInputStream().readBytes().decodeToString()
    }

    @Test fun parsesOnlyTheCallback() {
        assertEquals(mapOf("code" to "a b", "state" to "x"), LoopbackListener.callbackQuery("GET /callback?code=a%20b&state=x HTTP/1.1\r\n\r\n"))
        assertNull(LoopbackListener.callbackQuery("GET /favicon.ico HTTP/1.1\r\n\r\n"))
        assertNull(LoopbackListener.callbackQuery("POST /callback?code=a HTTP/1.1\r\n\r\n"))
        assertNull(LoopbackListener.callbackQuery(""))
    }

    @Test fun deliversTheCallbackAfterIgnoringOtherRequests() = runBlocking {
        val listener = LoopbackListener(returnUrl = "intent://signed-in#Intent;scheme=cx.deco.android;end")
        listener.start(scope)
        assertTrue(listener.redirectUri.matches(Regex("""http://127\.0\.0\.1:\d+/callback""")))

        assertTrue(get(listener.port, "/favicon.ico").startsWith("HTTP/1.1 404"))
        val page = get(listener.port, "/callback?code=c1&state=s1")
        assertTrue(page.startsWith("HTTP/1.1 200"))
        assertTrue(page.contains("Pode voltar ao app"))
        assertTrue(page.contains("intent://signed-in"))
        // Goes back to the app on its own too (Android may refuse the app's own startActivity).
        assertTrue(page.contains("location.replace(\"intent://signed-in"))

        assertEquals(mapOf("code" to "c1", "state" to "s1"), withTimeout(5_000) { listener.callback() })
        listener.close()
    }

    @Test fun cancelEndsTheWait() = runBlocking {
        val listener = LoopbackListener()
        listener.start(scope)
        listener.cancel()
        assertThrows<AuthException.Cancelled> { runBlocking { withTimeout(5_000) { listener.callback() } } }
        Unit
    }
}
