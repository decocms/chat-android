package cx.deco.android.features.chat

import cx.deco.android.R
import cx.deco.android.core.chat.SocketException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The room's known refusals (web snackbar/refusals.ts): their own sentence, never the server's text. */
class RefusalsTest {
    @Test fun aKnownPrefixIsItsSentence() {
        assertEquals(R.string.refusal_archived, Refusals.of("This room is archived"))
        assertEquals(R.string.refusal_pins, Refusals.of("20 pins max in a room"))
        assertEquals(R.string.chat_refused_gone, Refusals.of("no such message in this room"))
    }

    @Test fun theLongerPrefixComesFirst() {
        assertEquals(R.string.refusal_empty_remove, Refusals.of("empty message: to remove it, delete it"))
        assertEquals(R.string.refusal_empty, Refusals.of("empty message"))
    }

    @Test fun anUnknownReasonHasNoSentence() {
        assertNull(Refusals.of("internal error"))
        assertNull(Refusals.of(null as String?))
    }

    @Test fun onlyARoomRefusalIsMatched() {
        assertEquals(R.string.refusal_dm_name, Refusals.of(SocketException.Refused("a DM keeps its name")))
        assertNull(Refusals.of(SocketException.Refused("this room is archived", lost = true)))
        assertNull(Refusals.of(IllegalStateException("this room is archived")))
    }

    @Test fun textIsRateThenRefusalThenTheAction() {
        assertEquals(R.string.warning_rate_limited, Warnings.text(SocketException.Refused("rate limited"), R.string.fail_vote))
        assertEquals(R.string.refusal_url, Warnings.text(SocketException.Refused("not a valid url"), R.string.fail_pin))
        assertEquals(R.string.fail_vote, Warnings.text(SocketException.Refused("boom"), R.string.fail_vote))
        assertEquals(R.string.fail_vote, Warnings.text(null, R.string.fail_vote))
    }

    @Test fun aRefusedActionHasItsSentenceAndNoRetry() {
        val notice = ChatNotice.failed(SocketException.Refused("too many different reactions"), R.string.fail_react) {}
        assertEquals(R.string.refusal_reactions, notice.text)
        assertNull(notice.retry)
        val other = ChatNotice.failed(SocketException.Refused("boom"), R.string.fail_react) {}
        assertEquals(R.string.fail_react, other.text)
        assertEquals(true, other.retry != null)
    }
}
