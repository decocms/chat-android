package cx.deco.android.features.agents

import cx.deco.android.core.chat.SandboxCard
import cx.deco.android.core.chat.SandboxList
import java.util.Base64
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxesTest {
    private fun card(id: String = "s1", state: String? = "running", ready: Boolean = true, rate: Double? = 0.13, cost: Double? = 1.2, unknown: Boolean = false, provider: String? = null) =
        SandboxCard(id = id, vmId = "vm1", state = state, ready = ready, rate = rate, cost = cost, costUnknown = unknown, provider = provider)

    @Test fun costPerHourAndSoFarOrUnavailable() {
        assertEquals("US$0,13/h · US$1,20", Sandboxes.cost(card(), Locale.forLanguageTag("pt-BR")))
        assertEquals("US$0.13/h · US$1.20", Sandboxes.cost(card(), Locale.US))
        assertNull(Sandboxes.cost(card(unknown = true), Locale.US))
        assertNull(Sandboxes.cost(card(rate = null), Locale.US))
        assertEquals("US$0.13/h · US$0.00", Sandboxes.cost(card(cost = null), Locale.US))
    }

    @Test fun statesAndPreparing() {
        assertEquals(Sandboxes.StateLabel.Running, Sandboxes.stateLabel("running"))
        assertEquals(Sandboxes.StateLabel.Paused, Sandboxes.stateLabel("suspended"))
        assertEquals(Sandboxes.StateLabel.Unknown, Sandboxes.stateLabel(null))
        assertEquals(Sandboxes.StateLabel.Other, Sandboxes.stateLabel("rebooting"))
        assertFalse(card().preparing)
        assertTrue(card(ready = false).preparing)
        assertTrue(card(state = "starting").preparing)
        assertFalse(card(state = "paused").preparing)
    }

    @Test fun createUpToThreeWithTheKeyAndPollWhilePreparing() {
        assertFalse(Sandboxes.canCreate(null))
        assertFalse(Sandboxes.canCreate(SandboxList(connected = false)))
        assertTrue(Sandboxes.canCreate(SandboxList(connected = true, sandboxes = listOf(card("a"), card("b")))))
        assertFalse(Sandboxes.canCreate(SandboxList(connected = true, sandboxes = listOf(card("a"), card("b"), card("c")))))
        assertTrue(Sandboxes.polling(SandboxList(sandboxes = listOf(card(ready = false)))))
        assertFalse(Sandboxes.polling(SandboxList(sandboxes = listOf(card()))))
        // A Studio agent has no machine to wait for.
        assertFalse(Sandboxes.polling(SandboxList(sandboxes = listOf(card(ready = false, provider = "studio")))))
    }

    @Test fun theCredentialGoesOnlyToFreestylesPty() {
        val good = "wss://api.freestyle.sh/v5/vms/vm1/pty?slug=claude&exec=claude"
        assertNotNull(Sandboxes.terminalEndpoint(good, "vm1"))
        assertNull(Sandboxes.terminalEndpoint(good, "vm2"))
        assertNull(Sandboxes.terminalEndpoint(good.replace("wss://", "ws://"), "vm1"))
        assertNull(Sandboxes.terminalEndpoint(good.replace("api.freestyle.sh", "evil.example"), "vm1"))
        assertNull(Sandboxes.terminalEndpoint(good.replace("api.freestyle.sh", "api.freestyle.sh:8443"), "vm1"))
        assertNull(Sandboxes.terminalEndpoint(good.replace("wss://", "wss://u:p@"), "vm1"))
        assertNull(Sandboxes.terminalEndpoint(good.replace("slug=claude", "slug=x"), "vm1"))
        assertNull(Sandboxes.terminalEndpoint("wss://api.freestyle.sh/v5/vms/vm1/pty?slug=claude", "vm1"))
        assertNull(Sandboxes.terminalEndpoint("$good#x", "vm1"))
        assertNull(Sandboxes.terminalEndpoint("not a url", "vm1"))
    }

    @Test fun protocolsCarryTheTokenAsBase64Url() {
        val token = "a?b>c~"
        val (pty, identity) = Sandboxes.terminalProtocols(token)
        assertEquals("freestyle-pty", pty)
        val encoded = identity.removePrefix("freestyle-identity.")
        assertFalse(encoded.contains('=') || encoded.contains('+') || encoded.contains('/'))
        assertEquals(token, String(Base64.getUrlDecoder().decode(encoded)))
        assertTrue(runCatching { Sandboxes.terminalProtocols("") }.isFailure)
    }

    @Test fun controlFrames() {
        assertEquals(Sandboxes.Control.Connected, Sandboxes.control("""{"type":"sessionInfo"}"""))
        assertEquals(Sandboxes.Control.Exited, Sandboxes.control("""{"type":"exited","code":0}"""))
        assertEquals(Sandboxes.Control.Error, Sandboxes.control("""{"type":"error"}"""))
        assertNull(Sandboxes.control("hello"))
        assertEquals("""{"type":"resize","cols":80,"rows":24}""", Sandboxes.resize(80, 24))
    }

    @Test fun plainTextTerminal() {
        assertEquals("ok green", Sandboxes.stripAnsi("\u001b[32mok\u001b[0m \u001b]0;title\u0007green"))
        assertEquals("$ ls\nfile\n$ ", Sandboxes.append("$ ", "ls\r\nfile\r\n\u001b[1m$ \u001b[0m"))
        assertEquals("$ ab", Sandboxes.append("$ abc", "\b"))
        assertEquals("x\n", Sandboxes.append("x\n", "\b"))
        val long = Sandboxes.append("", "y".repeat(Sandboxes.SCROLLBACK + 10))
        assertEquals(Sandboxes.SCROLLBACK, long.length)
        assertEquals("\u001b[A", Sandboxes.KEYS["↑"])
    }

    @Test
    fun `typing sends what changed around the placeholder`() {
        val s = Sandboxes.TYPING_SENTINEL
        assertEquals("l", Sandboxes.keystrokes(s, "$s" + "l"))
        assertEquals("ls", Sandboxes.keystrokes(s, "$s" + "ls"))
        assertEquals("\u007f", Sandboxes.keystrokes(s, ""))
        assertEquals("\r", Sandboxes.keystrokes(s, "$s\n"))
        // An IME that rewrites the word: back to where both agree, then the new text.
        assertEquals("\u007f\u007fis", Sandboxes.keystrokes("$s" + "ls", "$s" + "is"))
        assertEquals("\u001b[A", Sandboxes.hardwareKey(19))
        assertEquals("\r", Sandboxes.hardwareKey(66))
        assertEquals(null, Sandboxes.hardwareKey(29))
    }
}
