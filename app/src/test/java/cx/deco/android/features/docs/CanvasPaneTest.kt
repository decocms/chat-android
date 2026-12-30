package cx.deco.android.features.docs

import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.room.RoomPanes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** chat.doc-canvas: the Canvas tab next to Doc and Equipe, the board's page, and an agent's open_canvas. */
class CanvasPaneTest {
    @Test fun openCanvasIsAnOpenDocForTheCanvasTab() {
        val canvas = RoomEvent.parse("""{"jsonrpc":"2.0","method":"openDoc","params":{"epic":"e1","pane":"canvas"}}""")
        assertEquals(RoomEvent.OpenDoc("e1", "canvas"), canvas)
        assertEquals(CanvasPane.id, CanvasPane.paneOf(canvas as RoomEvent.OpenDoc))
        // open_doc (no pane) is the Doc tab; the room's doc is epic "".
        val doc = RoomEvent.parse("""{"jsonrpc":"2.0","method":"openDoc","params":{"epic":""}}""") as RoomEvent.OpenDoc
        assertEquals("", doc.epic)
        assertEquals(DocPane.id, CanvasPane.paneOf(doc))
        assertNull(RoomEvent.parse("""{"jsonrpc":"2.0","method":"openDoc","params":{}}"""))
        // It changes nothing in the room's copy.
        assertEquals(RoomState(), RoomState().apply(canvas, MAIN_THREAD))
    }

    @Test fun aTabRightAfterDocAndNotInADm() {
        val bar = RoomPanes.available(RoomState(), isDm = false).map { it.id }
        assertEquals(bar.indexOf(DocPane.id) + 1, bar.indexOf(CanvasPane.id))
        assertTrue(bar.indexOf(CanvasPane.id) < bar.indexOf("people"))
        assertFalse(CanvasPane.id in RoomPanes.available(RoomState(), isDm = true).map { it.id })
    }

    @Test fun mountsOnTheDocsLiveRoomAsYou() {
        val mount = Json.parseToJsonElement(
            CanvasPage.mount("https://chat.decocms.com/", DocSocketBridge.room("r1", "e1"), "ana@deco.cx", "Ana", 0xff216bf2.toInt(), "Canvas"),
        ).jsonObject
        assertEquals("wss://chat.decocms.com/yjs", mount["url"]!!.jsonPrimitive.content)
        assertEquals("r1~e1", mount["room"]!!.jsonPrimitive.content)
        assertEquals("ana@deco.cx", mount["by"]!!.jsonPrimitive.content)
        assertEquals("#216bf2", mount["color"]!!.jsonPrimitive.content)
        // The room's doc (thread key "") is the room itself.
        assertEquals("r1", DocSocketBridge.room("r1", DocRules.docKey(MAIN_THREAD, roomDoc = false)))
    }

    @Test fun thePageFollowsTheTheme() {
        val light = CanvasPage.page("/*bundle*/", "/*host*/", "{}", dark = false)
        val dark = CanvasPage.page("/*bundle*/", "/*host*/", "{}", dark = true)
        assertTrue("--vb-foreground:#0a0a09" in light)
        assertTrue("--vb-card:#fffffd" in light)
        assertTrue("--vb-foreground:#f2f2f2" in dark)
        assertTrue("--vb-card:#181818" in dark)
        assertTrue("color-scheme:dark" in dark)
        assertTrue(dark.indexOf("/*bundle*/") < dark.indexOf("/*host*/"))
        assertTrue(dark.indexOf("/*host*/") < dark.indexOf("decoCanvasHost.mount({})"))
    }

    @Test fun drivesTheBoardOnlyWithItsOwnNames() {
        assertEquals("window.canvas&&canvas.setTool(\"rect\")", CanvasPage.setTool(CanvasPage.Tool.Rect))
        assertEquals("window.canvas&&canvas.fit()", CanvasPage.call("fit"))
        assertEquals(listOf("hand", "select", "rect", "ellipse", "arrow", "text"), CanvasPage.Tool.entries.map { it.id })
    }

    @Test fun readsTheBoardsState() {
        val state = CanvasPage.state("""{"tool":"arrow","zoom":1.44,"selected":2,"count":5,"canUndo":true,"canRedo":false}""")
        assertEquals(CanvasState("arrow", 1.44, 2, 5, canUndo = true, canRedo = false), state)
        assertNull(CanvasPage.state("not json"))
    }
}
