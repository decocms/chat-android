package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** chat-interactive.permission-rules: your rules come in the room's state and whole in the `approveRules` event. */
class ApproveRulesEventTest {
    @Test fun theEventReplacesTheList() {
        val event = RoomEvent.parse(
            """{"jsonrpc":"2.0","method":"approveRules","params":{"rules":[{"tool":"WebFetch","host":"docs.example.com","hits":3,"last_at":1766400000000},{"tool":"mcp__gh__*","hits":0,"last_at":null}]}}""",
        )
        val rules = (event as RoomEvent.ApproveRules).rules
        assertEquals(2, rules.size)
        assertEquals(ApproveRule("WebFetch", "docs.example.com", 3, 1766400000000.0), rules[0])
        assertEquals(null, rules[1].host)
        val state = RoomState().apply(event, MAIN_THREAD)
        assertEquals(rules, state.approveRules)
        assertTrue(state.apply(RoomEvent.ApproveRules(emptyList()), MAIN_THREAD).approveRules.isEmpty())
    }

    @Test fun theStateCarriesThem() {
        val event = RoomEvent.parse("""{"jsonrpc":"2.0","method":"state","params":{"messages":[],"approveRules":[{"tool":"Read"}]}}""")
        val state = RoomState().apply(event as RoomEvent.State, MAIN_THREAD)
        assertEquals(listOf(ApproveRule("Read")), state.approveRules)
    }
}
