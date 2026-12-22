package cx.deco.android.features.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposerAnchorsTest {
    @Test fun anOutgoingPaneCannotDisplaceOrClearTheIncomingPane() {
        val anchors = ComposerAnchors()
        val outgoing = Any()
        val incoming = Any()
        anchors.place(outgoing, 420f)
        anchors.place(incoming, 400f)

        anchors.place(outgoing, 410f)
        assertEquals(400f, anchors.top)
        anchors.remove(outgoing)
        assertEquals(400f, anchors.top)
    }

    @Test fun removingTheIncomingPaneRestoresTheOtherAnchorUntilItLeaves() {
        val anchors = ComposerAnchors()
        val outgoing = Any()
        val incoming = Any()
        anchors.place(outgoing, 420f)
        anchors.place(incoming, 400f)
        anchors.place(incoming, 390f)
        assertEquals(390f, anchors.top)

        anchors.remove(incoming)
        assertEquals(420f, anchors.top)
        anchors.remove(outgoing)
        assertNull(anchors.top)
    }
}
