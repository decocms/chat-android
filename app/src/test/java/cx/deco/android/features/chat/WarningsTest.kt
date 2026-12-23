package cx.deco.android.features.chat

import cx.deco.android.R
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.SocketException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The warnings catalogue (decocms/chat-ux guia-texto-de-erro, ds-aviso): a failure's reason → "Não deu para <ação>.",
 * never the raw text; the snackbar's times and buttons; one at a time, the connection's standing until the room is back.
 */
class WarningsTest {
    // the triage's exit (inbox.triage-focus): "Triagem: … · Desfazer" for 8 s, as the web's snackbar

    @Test fun theTriagesExitIsAnUndoSnackbarOfEightSeconds() {
        val host = WarningHost()
        var undone = false
        host.undo("Triagem: 1 concluída") { undone = true }
        val shown = host.shown.value!!
        assertEquals(Warning.Undo, shown.warning)
        assertEquals(8_000L, shown.warning.ms)
        assertEquals("Triagem: 1 concluída", shown.words)
        assertEquals(R.string.brief_undo, shown.action)
        shown.retry!!.invoke()
        assertTrue(undone)
        host.undo("Triagem: 1 respondida", null)
        assertNull("a reply alone has nothing to undo", host.shown.value!!.retry)
    }

    // reason → copy

    @Test fun tooManyCallsIsTheRateWarning() {
        assertEquals(Warning.RateLimited, Warnings.kind(ApiException(429, "Too Many Requests")))
        assertEquals(Warning.RateLimited, Warnings.kind(SocketException.Refused("rate limited")))
        assertEquals(Warning.RateLimited, Warnings.kind(SocketException.Refused("rate limited: too many searches in the last minute. Wait a bit.")))
        assertEquals(Warning.RateLimited, Warnings.kind(Exception("HTTP 429")))
        assertEquals(Warning.RateLimited, Warnings.kind(SocketException.Refused("muitas chamadas: espere uns segundos")))
        assertEquals(R.string.warning_rate_limited, Warnings.text(ApiException(429, "x"), R.string.fail_send))
    }

    @Test fun anythingElseNamesTheActionNeverTheRawText() {
        assertEquals(Warning.Failed, Warnings.kind(SocketException.Refused("internal error")))
        assertEquals(Warning.Failed, Warnings.kind(SocketException.Offline()))
        assertEquals(Warning.Failed, Warnings.kind(ApiException(500, "internal error")))
        assertEquals(Warning.Failed, Warnings.kind(null))
        // "429" only as a number of its own, not inside another one; and not "too many" of another kind.
        assertEquals(Warning.Failed, Warnings.kind(Exception("message 14290 is gone")))
        assertEquals(Warning.Refused, Warnings.kind(SocketException.Refused("too many different reactions on this message")))
        assertEquals(R.string.fail_vote, Warnings.text(null, R.string.fail_vote))
        assertEquals(R.string.fail_vote, Warnings.text(ApiException(500, "internal error"), R.string.fail_vote))
        assertEquals(R.string.fail_vote, Warnings.actionOf("vote"))
        assertEquals(R.string.fail_send, Warnings.actionOf("something.new"))
    }

    @Test fun eachWarningHasItsTimeAndButton() {
        assertEquals(4_000L, Warning.RateLimited.ms)
        assertFalse(Warning.RateLimited.canRetry)
        assertEquals(8_000L, Warning.Failed.ms)
        assertTrue(Warning.Failed.canRetry)
        assertEquals(2_000L, Warnings.CONNECTION_AFTER_MS)
        assertEquals(15_000L, Warnings.OFFLINE_AFTER_MS)
        assertEquals(2_000L, Warnings.CONNECTED_MS)
    }

    // the snackbar: one at a time

    @Test fun theNewestTakesThePlaceAndOnlyARetryableOneHasTheButton() {
        val host = WarningHost()
        host.show(Warning.Failed, R.string.fail_vote, retry = {})
        assertNotNull(host.shown.value!!.retry)
        host.show(Warning.RateLimited, retry = {})
        assertEquals(Warning.RateLimited, host.shown.value!!.warning)
        assertNull(host.shown.value!!.retry)
        host.ended(host.shown.value!!)
        assertNull(host.shown.value)
    }

    @Test fun theConnectionIsAChipThatASnackbarDoesNotReplace() {
        val host = WarningHost()
        // Up from the start: nothing to say.
        host.connectionBack()
        assertNull(host.chip.value)

        var reconnects = 0
        host.connectionLost(offline = false) { reconnects++ }
        assertEquals(ConnectionChip.Reconnecting, host.chip.value)
        assertNull(host.shown.value)

        // A snackbar comes and goes; the chip keeps its state (the screen hides it meanwhile).
        host.show(Warning.Failed, R.string.fail_vote, retry = {})
        host.ended(host.shown.value!!)
        assertEquals(ConnectionChip.Reconnecting, host.chip.value)

        host.connectionOffline()
        assertEquals(ConnectionChip.Offline, host.chip.value)
        host.reconnect!!()
        assertEquals(1, reconnects)

        host.connectionBack()
        assertEquals(ConnectionChip.Connected, host.chip.value)
        assertNull(host.reconnect)
        host.connectedEnded()
        assertNull(host.chip.value)
    }

    @Test fun backAfterOnlyReconnectingSaysNothingAndAnOfflineDeviceSaysSoAtOnce() {
        val host = WarningHost()
        host.connectionLost(offline = false) {}
        host.connectionBack()
        assertNull(host.chip.value)

        host.connectionLost(offline = true) {}
        assertEquals(ConnectionChip.Offline, host.chip.value)
    }

    @Test fun aRoomYouLostSaysNothingAboutTheConnection() {
        val host = WarningHost()
        host.connectionLost(offline = false) {}
        host.connectionGone()
        assertNull(host.chip.value)
        host.connectionOffline()
        assertNull(host.chip.value)
        host.connectionBack()
        assertNull(host.chip.value)
    }

    // the chat: no raw text, sends stay on their row

    private class FailingRoom(val error: Exception) : ChatRoom {
        // A room of its own per test: OutboxStoreTest installs a store for the whole JVM, so a shared id would carry
        // one test's unsent rows into the next.
        override val roomId = "warnings-test-${java.util.UUID.randomUUID()}"
        override val state = MutableStateFlow(RoomState(me = "me@deco.cx"))
        override val thread = MutableStateFlow(MAIN_THREAD)
        override val loadingOlder = MutableStateFlow(false)
        override val events = MutableSharedFlow<RoomEvent>()
        override fun open(thread: String) {}
        override fun loadOlder() {}
        override suspend fun send(text: String, thread: String, replyTo: Long?, clientId: String, files: List<String>) {
            throw error
        }
        override suspend fun command(method: String, params: JsonObject) {
            throw error
        }
        override suspend fun upload(bytes: ByteArray, name: String, type: String): Attachment {
            throw error
        }
    }

    private fun model(error: Exception) = ChatModel(FailingRoom(error), CoroutineScope(Dispatchers.Unconfined))

    @Test fun aCardAnswerThatDidNotGoIsNotSentUnderItsButtonsWithTryAgain() {
        val model = model(SocketException.Refused("internal error"))
        model.answerNow("Sim", Message(id = 7, author = "me@deco.cx", text = "Posso?"))
        val failed = model.ui.value.answerFailed[7]!!
        assertEquals(R.string.chat_not_sent, failed.text)
        assertNotNull(failed.retry)
        assertNull(model.ui.value.notice)
        assertFalse(7L in model.ui.value.answerSending)
    }

    @Test fun aRateLimitedAnswerSaysWait() {
        val model = model(SocketException.Refused("rate limited"))
        model.answerNow("Sim", Message(id = 7, author = "me@deco.cx", text = "Posso?"))
        assertEquals(R.string.warning_rate_limited, model.ui.value.answerFailed[7]!!.text)
    }

    @Test fun aFailedCommandNamesItsAction() {
        val model = model(SocketException.Offline())
        model.vote("p1", 0)
        val notice = model.ui.value.notice as ChatNotice.Warn
        assertEquals(Warning.Failed, notice.warning)
        assertEquals(R.string.fail_vote, notice.text)
    }

    @Test fun aRefusedSendStaysOnItsRowAndTheComposerIsFree() {
        val model = model(SocketException.Refused("internal error"))
        model.setDraft("oi")
        model.send()
        val ui = model.ui.value
        assertEquals(1, ui.outbox.size)
        assertTrue(ui.outbox.single().failed)
        assertEquals("oi", ui.outbox.single().text)
        assertEquals("", ui.draft(MAIN_THREAD))
        assertNull(ui.sendError)
        assertNull(ui.notice)
    }

    @Test fun anOfflineLongSendIsARowNotARedLine() {
        val model = model(SocketException.Offline())
        val long = "a".repeat(ChatModel.MAX_CHARS + 1)
        model.setDraft(long)
        model.send()
        val ui = model.ui.value
        assertTrue(ui.outbox.single().failed)
        assertEquals("", ui.draft(MAIN_THREAD))
        assertNull(ui.sendError)
    }
}
