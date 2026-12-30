package cx.deco.android.core.ui

import androidx.compose.ui.unit.dp
import cx.deco.android.core.chat.MAIN_THREAD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A thread row's 50/50 icon (navigation.sidebar-box): its halves, whose face it shows and which rows have it. */
class ThreadIconTest {
    /** web ThreadRow.svelte: `max-md:size-[26px]` in `max-md:size-10`; the same share of this app's rows. */
    @Test fun theHalvesAreTheWebsShareOfTheRow() {
        assertEquals(26.dp, ThreadIcon.half(40.dp))
        assertEquals(31.dp, ThreadIcon.half(AvatarSize.row))
        assertEquals(16.dp, ThreadIcon.half(AvatarSize.sm))
        assertEquals(8f, ThreadIcon.corner(40.dp).value, 0.01f)
    }

    @Test fun theOwnerOpenedItElseTheFirstMessagesAuthor() {
        assertEquals("ana@example.test", ThreadIcon.opener("ana@example.test", "bia@example.test"))
        assertEquals("bia@example.test", ThreadIcon.opener(null, "bia@example.test"))
        assertEquals("bia@example.test", ThreadIcon.opener("", "bia@example.test"))
        assertNull(ThreadIcon.opener("", null))
    }

    @Test fun onlyADmAndARoomsMainAreWhole() {
        assertTrue(ThreadIcon.isSplit("a5671a52", dm = false))
        assertFalse(ThreadIcon.isSplit(MAIN_THREAD, dm = false))
        assertFalse(ThreadIcon.isSplit("a5671a52", dm = true))
    }
}
