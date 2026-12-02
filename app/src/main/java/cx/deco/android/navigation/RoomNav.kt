package cx.deco.android.navigation

/**
 * navigation.deep-links: where opening a room lands on the back stack, so a link
 * or a notification never stacks the same room twice.
 * - The room is on top: that screen is reused (it follows the new route's
 *   thread, message and pane), nothing is pushed.
 * - From outside the app (a link, a notification's tap): the room opens over
 *   Home, whatever was above Home goes, so Back always reaches Home in one press.
 * - From inside (a link in the chat, the inbox): the room is pushed over the
 *   screen you are on, so Back returns to it.
 */
object RoomNav {
    enum class Move { Reuse, PushOverHome, Push }

    /** [top]: the route on top of the back stack (anything; a [Room] counts). */
    fun decide(top: Any?, roomId: String, fromOutside: Boolean): Move = when {
        top is Room && top.roomId == roomId -> Move.Reuse
        fromOutside -> Move.PushOverHome
        else -> Move.Push
    }
}
