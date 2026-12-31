package cx.deco.android.core.chat

/**
 * The icon version a room's header and threads list draw (deco.chat thread 13af137f): your list's ([Me.books], kept
 * fresh by /api/me), else, for a room outside it (a company room opened by "Ver", one you just joined), the company
 * rooms list's ([CompanyRooms.Room.icon], [ChatApi.companyIcons]). Null = the marble.
 */
object RoomIcons {
    fun version(roomId: String, book: Book?, company: Map<String, Double>): Double? =
        if (book != null) book.icon else company[roomId]

    /** [known] with what a fresh `/api/org/rooms` says: its rooms' icons replace theirs (null = none now). */
    fun merged(known: Map<String, Double>, fresh: List<CompanyRooms.Room>): Map<String, Double> =
        known - fresh.map { it.id }.toSet() + fresh.mapNotNull { room -> room.icon?.let { room.id to it } }
}
