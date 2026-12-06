package cx.deco.android.features.voice

import cx.deco.android.core.chat.ApiException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

/** [VoiceCloudMouth] with a fake server, player and phone voice: order, prefetch, fallback and barge-in. */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceCloudMouthTest {
    private class FakePhone : Mouth {
        val said = mutableListOf<String>()
        var hushes = 0
        var released = false
        private var pending: Pair<() -> Unit, () -> Unit>? = null
        override fun say(text: String, started: () -> Unit, done: () -> Unit) {
            said += text
            pending = started to done
        }
        fun finish() {
            pending?.let { (started, done) -> started(); done() }
            pending = null
        }
        override fun hush() {
            hushes++
            pending = null
        }
        override fun chime(earcon: Earcon) = Unit
        override fun release() {
            released = true
        }
    }

    /** Each fetch waits until the test answers it. */
    private class FakeServer : VoiceCloudFetch {
        val asked = mutableListOf<Pair<String, String>>()
        val answers = mutableListOf<CompletableDeferred<ByteArray>>()
        override suspend fun audio(room: String, text: String, lang: String): ByteArray {
            asked += text to lang
            val answer = CompletableDeferred<ByteArray>()
            answers += answer
            return answer.await()
        }
    }

    /** Plays until the test ends the chunk. */
    private class FakePlayer : VoiceCloudPlayer {
        val played = mutableListOf<String>()
        var current: CompletableDeferred<Boolean>? = null
        var stops = 0
        override suspend fun play(audio: ByteArray, rate: Float, started: () -> Unit): Boolean {
            played += audio.decodeToString()
            started()
            val end = CompletableDeferred<Boolean>()
            current = end
            return end.await()
        }
        fun end(ok: Boolean = true) {
            current?.complete(ok)
            current = null
        }
        override fun stop() {
            stops++
            current?.cancel()
            current = null
        }
        override fun release() = Unit
    }

    private class Line {
        var starts = 0
        var dones = 0
    }

    private val phone = FakePhone()
    private val server = FakeServer()
    private val player = FakePlayer()
    private var now = 0L
    private val gate = VoiceCloudGate { now }
    private var enabled = true
    private var online = true

    private fun TestScope.mouth() = VoiceCloudMouth(
        phone, server, player, language = { VoiceLanguage.PtBr }, enabled = { enabled }, online = { online },
        room = { "r1" }, gate = gate, scope = backgroundScope,
    )

    private fun VoiceCloudMouth.line(text: String) = Line().also { l -> say(text, started = { l.starts++ }) { l.dones++ } }

    private val reply = "Feito. Abri o PR com a correção. Os testes passaram."

    @Test
    fun `plays the chunks in order, fetching the next while one plays, started once and done once`() = runTest {
        val mouth = mouth()
        val line = mouth.line(reply)
        runCurrent()
        assertEquals(listOf("Feito." to "pt-BR"), server.asked)
        server.answers[0].complete("a0".encodeToByteArray())
        runCurrent()
        assertEquals(listOf("a0"), player.played)
        // The second chunk is asked for while the first plays.
        assertEquals(2, server.asked.size)
        assertEquals(1, line.starts)
        server.answers[1].complete("a1".encodeToByteArray())
        runCurrent()
        assertEquals(listOf("a0"), player.played)
        player.end()
        runCurrent()
        assertEquals(listOf("a0", "a1"), player.played)
        assertEquals(0, line.dones)
        player.end()
        runCurrent()
        assertEquals(1, line.starts)
        assertEquals(1, line.dones)
        assertTrue(phone.said.isEmpty())
    }

    @Test
    fun `a reply plainly in English is asked in English`() = runTest {
        val mouth = mouth()
        mouth.line("Done. I opened the pull request and the tests are green.")
        runCurrent()
        assertEquals("en-US", server.asked[0].second)
    }

    @Test
    fun `a barge-in stops the sound at once, drops the callbacks and fetches nothing more`() = runTest {
        val mouth = mouth()
        val line = mouth.line(reply)
        runCurrent()
        server.answers[0].complete("a0".encodeToByteArray())
        runCurrent()
        val asked = server.asked.size
        mouth.hush()
        runCurrent()
        assertTrue(player.stops >= 1)
        assertEquals(null, player.current)
        // The prefetch is cancelled and nothing else plays or calls back.
        server.answers.forEach { it.complete("late".encodeToByteArray()) }
        runCurrent()
        assertEquals(listOf("a0"), player.played)
        assertEquals(asked, server.asked.size)
        assertEquals(0, line.dones)
        assertTrue(phone.said.isEmpty())
        assertTrue(phone.hushes >= 1)
    }

    @Test
    fun `a new line replaces the one being said without its done`() = runTest {
        val mouth = mouth()
        val first = mouth.line(reply)
        runCurrent()
        server.answers[0].complete("a0".encodeToByteArray())
        runCurrent()
        val second = mouth.line("Outra coisa.")
        runCurrent()
        server.answers.last().complete("b0".encodeToByteArray())
        runCurrent()
        player.end()
        runCurrent()
        assertEquals(listOf("a0", "b0"), player.played)
        assertEquals(0, first.dones)
        assertEquals(1, second.dones)
    }

    @Test
    fun `a server without the route reads the whole line on the phone, and the next lines go there directly`() = runTest {
        val mouth = mouth()
        val line = mouth.line(reply)
        runCurrent()
        server.answers[0].completeExceptionally(ApiException(404, "not found"))
        runCurrent()
        assertEquals(listOf(reply), phone.said)
        phone.finish()
        assertEquals(1, line.starts)
        assertEquals(1, line.dones)
        mouth.line("Mais uma.")
        runCurrent()
        assertEquals(1, server.asked.size)
        assertEquals(listOf(reply, "Mais uma."), phone.said)
        // After the pause the cloud is asked again.
        now = VoiceCloudGate.MISSING_PAUSE_MS
        mouth.line("De novo.")
        runCurrent()
        assertEquals(2, server.asked.size)
    }

    @Test
    fun `no first byte in time, the phone reads, and a chunk failing midway hands the phone only the rest`() = runTest {
        val mouth = mouth()
        val slow = mouth.line(reply)
        runCurrent()
        server.answers[0].completeExceptionally(SocketTimeoutException("timeout"))
        runCurrent()
        assertEquals(listOf(reply), phone.said)
        phone.finish()
        assertEquals(1, slow.dones)

        val midway = mouth.line(reply)
        runCurrent()
        server.answers.last().complete("a0".encodeToByteArray())
        runCurrent()
        server.answers.last().completeExceptionally(ApiException(502, "provider"))
        player.end()
        runCurrent()
        assertEquals("Abri o PR com a correção. Os testes passaram.", phone.said.last())
        phone.finish()
        // Started once (by the cloud chunk), done once (by the phone).
        assertEquals(1, midway.starts)
        assertEquals(1, midway.dones)
    }

    @Test
    fun `audio that does not play hands the phone that chunk and the rest`() = runTest {
        val mouth = mouth()
        val line = mouth.line(reply)
        runCurrent()
        server.answers[0].complete("bad".encodeToByteArray())
        runCurrent()
        player.end(ok = false)
        runCurrent()
        assertEquals(listOf(reply), phone.said)
        phone.finish()
        assertEquals(1, line.dones)
    }

    @Test
    fun `setting off or offline, the phone reads and the server is not asked`() = runTest {
        val mouth = mouth()
        enabled = false
        mouth.line("Oi.")
        online = false
        enabled = true
        mouth.line("Tudo bem?")
        runCurrent()
        assertTrue(server.asked.isEmpty())
        assertEquals(listOf("Oi.", "Tudo bem?"), phone.said)
    }

    @Test
    fun `release stops the sound and releases the phone voice`() = runTest {
        val mouth = mouth()
        mouth.line(reply)
        runCurrent()
        server.answers[0].complete("a0".encodeToByteArray())
        runCurrent()
        mouth.release()
        runCurrent()
        assertEquals(null, player.current)
        assertTrue(phone.released)
        server.answers.forEach { it.complete("late".encodeToByteArray()) }
        runCurrent()
        assertEquals(listOf("a0"), player.played)
    }
}
