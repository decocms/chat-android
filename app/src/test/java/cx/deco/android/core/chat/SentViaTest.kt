package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Enviada via" (decocms/chat feat/sent-via): the server's values, their labels, and the line after the time. */
class SentViaTest {
    @Test fun everyKnownValueHasItsLabel() {
        val labels = mapOf(
            "web" to "Decochat for Web",
            "pwa" to "Decochat Web App",
            "ios" to "Decochat for iOS",
            "android" to "Decochat for Android",
            "android-auto" to "Decochat for Android Auto",
            "mac" to "Decochat for Mac",
            "windows" to "Decochat for Windows",
            "linux" to "Decochat for Linux",
            "cli" to "Decochat CLI",
            "mcp" to "Decochat MCP",
            "studio" to "Decochat Studio",
        )
        labels.forEach { (value, label) -> assertEquals(value, label, SentVia.label(value)) }
    }

    @Test fun anUnknownOrMissingValueShowsNothing() {
        assertNull(SentVia.label(null))
        assertNull(SentVia.label("car"))
        assertNull(SentVia.label("Android"))
        assertNull(SentVia.line(null))
        assertNull(SentVia.line("car", model = "Opus 5.5"))
    }

    @Test fun theLineAfterTheTime() {
        assertEquals("via Decochat for Android", SentVia.line(SentVia.ANDROID))
        assertEquals("via Decochat for Android Auto", SentVia.line(SentVia.ANDROID_AUTO))
        assertEquals("via Decochat for Android", SentVia.line("android", model = " "))
    }

    /** decocms/chat shared/sentVia.ts `sentViaText`: a model part that names deco.chat is dropped, a host's prefix stays. */
    @Test fun anAgentsModelJoinsWithoutRepeatingTheApp() {
        assertEquals("via Decochat CLI · Opus 5.5", SentVia.line("cli", model = "Opus 5.5"))
        assertEquals("via Decochat CLI · Claude Opus 5.5", SentVia.line("cli", model = "deco-chat CLI · Claude Opus 5.5"))
        assertEquals(
            "via Decochat CLI · Antigravity · Gemini 3.8 Flash",
            SentVia.line("cli", model = "Antigravity · Gemini 3.8 Flash"),
        )
        assertEquals("via Decochat MCP · Opus 5.5", SentVia.line("mcp", model = "Decochat MCP · Opus 5.5"))
        assertEquals("via Decochat MCP · Opus 5.5", SentVia.line("mcp", model = "decochat mcp ·  · Opus 5.5 "))
        assertEquals("via Decochat Studio", SentVia.line("studio", model = "deco.chat"))
    }
}
