package cx.deco.android.features.voice

import cx.deco.android.core.chat.ApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

/** voice.readout's cloud voice: how a reply is cut, and when the phone reads instead. */
class VoiceCloudTest {
    @Test
    fun `the first chunk is the first sentence alone, the rest are packed up to the limit`() {
        val text = "Feito. Abri o PR com a correção do login. Os testes passaram. O deploy fica para amanhã."
        val chunks = VoiceCloudChunks.split(text, first = 160, rest = 60)
        assertEquals("Feito.", chunks[0])
        assertEquals(listOf("Abri o PR com a correção do login. Os testes passaram.", "O deploy fica para amanhã."), chunks.drop(1))
        assertEquals(text, chunks.joinToString(" "))
    }

    @Test
    fun `a long first sentence is cut at a comma, then at a space, never over the limit`() {
        val sentence = "Olhei os três serviços que você pediu, o de pagamentos, o de estoque e o de entregas, e todos respondem em menos de duzentos milissegundos depois da mudança de ontem à noite."
        val chunks = VoiceCloudChunks.split(sentence)
        assertTrue(chunks[0].length <= VoiceCloudChunks.FIRST)
        assertTrue(chunks[0].endsWith(","))
        assertTrue(chunks.all { it.length <= VoiceCloudChunks.REST })
        assertEquals(sentence, chunks.joinToString(" "))
        val words = (1..900).joinToString(" ") { "palavra$it" }
        val many = VoiceCloudChunks.split(words)
        assertTrue(many[0].length <= VoiceCloudChunks.FIRST)
        assertTrue(many.drop(1).all { it.length in 1..VoiceCloudChunks.REST })
        assertEquals(words, many.joinToString(" "))
        // One word longer than the limit is cut hard, still within the server's limit.
        val blob = "x".repeat(5_000)
        assertTrue(VoiceCloudChunks.split(blob).all { it.length <= VoiceCloudChunks.REST })
        assertEquals(blob, VoiceCloudChunks.split(blob).joinToString(""))
    }

    @Test
    fun `lines and spaces are tidied and empty text has no chunk`() {
        assertEquals(listOf("Oi", "tudo bem?"), VoiceCloudChunks.split("Oi\n\n  tudo   bem?  "))
        assertEquals(emptyList<String>(), VoiceCloudChunks.split(" \n "))
    }

    @Test
    fun `failures are read from the HTTP status and the timeouts`() {
        assertEquals(VoiceCloudFailure.Missing, VoiceCloudFailure.of(ApiException(404, "not found")))
        assertEquals(VoiceCloudFailure.Missing, VoiceCloudFailure.of(ApiException(501, "x")))
        assertEquals(VoiceCloudFailure.Unavailable, VoiceCloudFailure.of(ApiException(503, "tts unavailable")))
        assertEquals(VoiceCloudFailure.Refused, VoiceCloudFailure.of(ApiException(403, "forbidden")))
        assertEquals(VoiceCloudFailure.Limited, VoiceCloudFailure.of(ApiException(429, "rate limited")))
        assertEquals(VoiceCloudFailure.Broken, VoiceCloudFailure.of(ApiException(502, "provider")))
        assertEquals(VoiceCloudFailure.Slow, VoiceCloudFailure.of(SocketTimeoutException("timeout")))
        assertEquals(VoiceCloudFailure.Broken, VoiceCloudFailure.of(IOException("reset")))
    }

    @Test
    fun `the phone reads when the setting is off, offline or with no room`() {
        val gate = VoiceCloudGate { 0L }
        assertTrue(gate.useCloud(enabled = true, online = true, room = "r1"))
        assertFalse(gate.useCloud(enabled = false, online = true, room = "r1"))
        assertFalse(gate.useCloud(enabled = true, online = false, room = "r1"))
        assertFalse(gate.useCloud(enabled = true, online = true, room = null))
    }

    @Test
    fun `a server without the route is asked again only after its pause, a provider off after its own`() {
        var now = 0L
        val gate = VoiceCloudGate { now }
        gate.failed(VoiceCloudFailure.Missing)
        assertFalse(gate.useCloud(true, true, "r1"))
        now = VoiceCloudGate.MISSING_PAUSE_MS - 1
        assertFalse(gate.useCloud(true, true, "r1"))
        now = VoiceCloudGate.MISSING_PAUSE_MS
        assertTrue(gate.useCloud(true, true, "r1"))
        gate.failed(VoiceCloudFailure.Unavailable)
        now += VoiceCloudGate.UNAVAILABLE_PAUSE_MS - 1
        assertFalse(gate.useCloud(true, true, "r1"))
        now += 1
        assertTrue(gate.useCloud(true, true, "r1"))
        gate.failed(VoiceCloudFailure.Limited)
        assertFalse(gate.useCloud(true, true, "r1"))
        now += VoiceCloudGate.LIMITED_PAUSE_MS
        assertTrue(gate.useCloud(true, true, "r1"))
    }

    @Test
    fun `one slow chunk falls back for that line only, two in a row pause the cloud, a success resets`() {
        var now = 0L
        val gate = VoiceCloudGate { now }
        gate.failed(VoiceCloudFailure.Slow)
        assertTrue(gate.useCloud(true, true, "r1"))
        gate.succeeded()
        gate.failed(VoiceCloudFailure.Broken)
        assertTrue(gate.useCloud(true, true, "r1"))
        gate.failed(VoiceCloudFailure.Slow)
        assertFalse(gate.useCloud(true, true, "r1"))
        now = VoiceCloudGate.FLAKY_PAUSE_MS
        assertTrue(gate.useCloud(true, true, "r1"))
        // The count starts over after a pause.
        gate.failed(VoiceCloudFailure.Slow)
        assertTrue(gate.useCloud(true, true, "r1"))
    }
}
