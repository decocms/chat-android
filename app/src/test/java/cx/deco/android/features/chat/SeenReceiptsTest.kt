package cx.deco.android.features.chat

import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * chat.receipts per thread (deco.chat thread 91d2d2bb, decocms/chat#1627): a person's face and ✓✓ under a thread's
 * message come from their `seen` in that thread, not from their one point for the room (`p:<email>`), which moves when
 * they look at any thread. An older server sends no `seen`: the person rows, as before. ✓✓ is a person, never an agent.
 */
class SeenReceiptsTest {
    private val me = "dex@deco.cx"
    private val ana = "ana@deco.cx"
    private val rui = "rui@deco.cx"

    /** Dex's message 11 in "t1"; Rui's 12 in "t2". [receipts] / [seen] as the socket sends them (null = no `seen`). */
    private fun room(receipts: String, seen: String?): RoomState {
        val frame = """
            {"jsonrpc":"2.0","method":"state","params":{"me":"$me","members":["$me","$ana","$rui"],
             "messages":[
               {"id":10,"thread":"t1","author":"$ana","text":"o login falhou","ts":1},
               {"id":11,"thread":"t1","author":"$me","text":"subi o fix","ts":2},
               {"id":12,"thread":"t2","author":"$rui","text":"deploy às 18h","ts":3}],
             "receipts":[$receipts]${seen?.let { ",\"seen\":[$it]" }.orEmpty()}}}
        """.trimIndent()
        return RoomState().apply(RoomEvent.parse(frame)!!, "t1")
    }

    private fun footer(state: RoomState) = Footers.of(state, "t1", 0)[11]

    private val agent = """{"email":"$ana","who":"Claude","name":"claude","read":12,"delivered":12}"""
    private fun person(email: String, read: Long) = """{"email":"$email","who":"","read":$read,"delivered":$read,"person":true}"""
    private fun seen(email: String, thread: String, read: Long) = """{"email":"$email","thread":"$thread","read":$read}"""

    @Test
    fun aPersonOnAnotherThreadHasNotReadThisOne() {
        // Rui only looked at t2: his p: passed message 11 (12 > 11), his seen is in t2.
        val state = room("$agent,${person(rui, 12)}", seen(rui, "t2", 12))
        val readers = footer(state)!!.readers
        assertTrue(readers.none { it.receipt.email == rui && it.receipt.person == true })
        assertFalse(footer(state)!!.personRead)
        assertEquals(emptyList<String>(), state.readers(state.byId.getValue(11)))
    }

    @Test
    fun aPersonWhoSawThisThreadReadIt() {
        val state = room("$agent,${person(ana, 11)}", seen(ana, "t1", 11))
        val footer = footer(state)!!
        assertTrue(footer.readers.any { it.receipt.email == ana && it.receipt.person == true && it.read })
        assertTrue(footer.personRead)
        assertEquals(listOf("ana"), state.readers(state.byId.getValue(11)))
    }

    @Test
    fun onlyAgentsReadIsOneCheck() {
        val footer = footer(room(agent, ""))!!
        // The agent is a face that read it, and the check stays ✓: no person saw it.
        assertEquals(1, footer.readCount)
        assertFalse(footer.personRead)
    }

    @Test
    fun anOlderServerWithoutSeenKeepsThePersonRows() {
        val state = room("$agent,${person(rui, 12)}", null)
        assertNull(state.seen)
        assertTrue(footer(state)!!.personRead)
        assertEquals(listOf("rui"), state.readers(state.byId.getValue(11)))
    }

    @Test
    fun theReceiptsEventCarriesSeenAndAnOlderOneKeepsIt() {
        val state = room(agent, "")
        val ev = RoomEvent.parse("""{"jsonrpc":"2.0","method":"receipts","params":{"receipts":[$agent,${person(ana, 11)}],"seen":[${seen(ana, "t1", 11)}]}}""")
        val after = state.apply(ev!!, "t1")
        assertNotNull(after.seen)
        assertTrue(footer(after)!!.personRead)
        // A receipts event with no `seen` (an older server's push) leaves the per-thread rows as they were.
        val older = after.apply(RoomEvent.parse("""{"jsonrpc":"2.0","method":"receipts","params":{"receipts":[$agent]}}""")!!, "t1")
        assertEquals(after.seen, older.seen)
    }
}
