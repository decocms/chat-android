package cx.deco.android.core.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** room-shell.phone-layout: the stacked message on a phone (thread c3eb34b6), the classic row from 600 up. */
class RoomLayoutTest {
    @Test fun aPhoneStacksTheMessageAndATabletKeepsTheClassicRow() {
        assertTrue(RoomLayout.stacked(360))
        assertTrue(RoomLayout.stacked(411))
        assertTrue(RoomLayout.stacked(WindowWidth.COMPACT_DP - 1))
        assertFalse(RoomLayout.stacked(WindowWidth.COMPACT_DP))
        assertFalse(RoomLayout.stacked(840))
    }

    @Test fun stackedTheTextStartsAtTheInsetAndTheNameAfterASmallFace() {
        // Classic: the text at 28 + 40 + 16 = 84 from the edge.
        assertEquals(84.dp, RoomLayout.messageInset + RoomLayout.face(stacked = false) + RoomLayout.faceGap(stacked = false))
        // Stacked: the face is 28 on the name line, the name at 28 + 28 + 8 = 64, the text under it at the inset (28).
        assertEquals(28.dp, RoomLayout.face(stacked = true))
        assertEquals(64.dp, RoomLayout.messageInset + RoomLayout.face(stacked = true) + RoomLayout.faceGap(stacked = true))
        // On a 411 dp phone without the rail: 411 − 2 × 28 = 355 dp of text (was 227 beside the rail at 84).
        assertEquals(355.dp, 411.dp - RoomLayout.messageInset * 2)
    }
}
