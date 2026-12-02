package cx.deco.android.navigation

import cx.deco.android.navigation.RoomNav.Move
import org.junit.Assert.assertEquals
import org.junit.Test

/** navigation.deep-links: opening a room (a link, a notification) never stacks the same room twice. */
class RoomNavTest {
    private val room = "a6879c369533"

    @Test fun theSameRoomOnTopIsReusedNotStacked() {
        // Dex's bug: the same link / notification twice while the room was open pushed it again.
        assertEquals(Move.Reuse, RoomNav.decide(Room(room), room, fromOutside = true))
        assertEquals(Move.Reuse, RoomNav.decide(Room(room), room, fromOutside = false))
        // Another thread or message of the same room still reuses it (the screen follows the route).
        assertEquals(Move.Reuse, RoomNav.decide(Room(room, threadId = "e1", messageId = 42), room, fromOutside = true))
    }

    @Test fun fromOutsideAnotherRoomOpensOverHome() {
        assertEquals(Move.PushOverHome, RoomNav.decide(Home, room, fromOutside = true))
        assertEquals(Move.PushOverHome, RoomNav.decide(Room("other"), room, fromOutside = true))
        assertEquals(Move.PushOverHome, RoomNav.decide(Settings, room, fromOutside = true))
        assertEquals(Move.PushOverHome, RoomNav.decide(null, room, fromOutside = true))
    }

    @Test fun fromInsideAnotherRoomIsPushedOverTheScreen() {
        assertEquals(Move.Push, RoomNav.decide(Home, room, fromOutside = false))
        assertEquals(Move.Push, RoomNav.decide(Room("other"), room, fromOutside = false))
        assertEquals(Move.Push, RoomNav.decide(Profile("ana@x"), room, fromOutside = false))
    }

    @Test fun theSameLinkOpenedManyTimesKeepsOneCopyAboveHome() {
        // The nav host, as a list: apply each move as DecoNavHost's NavController.openRoom does.
        fun open(stack: List<Any>, target: Room, fromOutside: Boolean): List<Any> =
            when (RoomNav.decide(stack.last(), target.roomId, fromOutside)) {
                Move.Reuse -> stack.dropLast(1) + target
                Move.PushOverHome -> stack.take(stack.indexOf(Home) + 1) + target
                Move.Push -> stack + target
            }
        var stack: List<Any> = listOf(Home, Settings)
        repeat(4) { stack = open(stack, Room(room, messageId = it.toLong()), fromOutside = true) }
        assertEquals(listOf(Home, Room(room, messageId = 3)), stack)
        // A link in that room's chat to the same room moves it, it does not stack a copy.
        stack = open(stack, Room(room, threadId = "e1"), fromOutside = false)
        assertEquals(listOf(Home, Room(room, threadId = "e1")), stack)
    }
}
