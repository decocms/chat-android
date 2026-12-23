package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.isSmartInboxId
import kotlin.random.Random

/**
 * Your rail (navigation.reorder, navigation.folders): rooms in your order and
 * your folders, the way the desktop's rail draws them, and the changes a drag
 * or the "Mover" menu makes. Pure; `POST /api/rail` saves the whole rail.
 * Web: `web/features/app-navigation/railFolders.ts`.
 */
object Rail {
    /** One item of the rail: a room alone, or a folder with its rooms. */
    sealed interface Entry {
        val id: String

        data class Room(val book: Book) : Entry {
            override val id get() = book.id
        }

        data class Folder(val folder: Me.Folder, val rooms: List<Book>) : Entry {
            override val id get() = folder.id
        }
    }

    /** The rail by ids: [Item.folder] null = a room alone (its one id in [Item.rooms]). */
    data class Item(val folder: String?, val rooms: List<String>) {
        val id: String get() = folder ?: rooms.single()
    }

    /**
     * Rooms (not DMs) and folders by position; a folder's rooms in their own
     * order, right inside it. A room whose folder is gone stands alone.
     */
    fun entries(me: Me?): List<Entry> {
        val known = me?.folders.orEmpty().associateBy { it.id }
        val rooms = me?.books.orEmpty().filter { !it.isDM }
            .sortedWith(compareBy<Book> { it.position ?: 1e9 }.thenBy { it.createdAt })
        val inside = LinkedHashMap<String, MutableList<Book>>()
        val placed = mutableListOf<Pair<Double, Entry>>()
        for (room in rooms) {
            val folder = room.railFolder?.let(known::get)
            if (folder == null) placed += (room.position ?: 1e9) to Entry.Room(room) else inside.getOrPut(folder.id) { mutableListOf() } += room
        }
        for (folder in me?.folders.orEmpty()) {
            val list = inside[folder.id] ?: continue
            placed += (folder.position ?: list.first().position ?: 1e9) to Entry.Folder(folder, list)
        }
        // Stable: rooms came in rail order already, ties keep it.
        return placed.withIndex().sortedWith(compareBy({ it.value.first }, { it.index })).map { it.value.second }
    }

    /** navigation.favorites (web home/model.ts favoriteRooms): your starred rooms (not DMs), in the order of their stars. */
    fun favorites(me: Me?): List<Book> =
        me?.books.orEmpty().filter { !it.isDM && it.isFavorite }.sortedBy { it.favoriteAt ?: 0.0 }

    fun shape(entries: List<Entry>): List<Item> = entries.map {
        when (it) {
            is Entry.Room -> Item(null, listOf(it.book.id))
            is Entry.Folder -> Item(it.folder.id, it.rooms.map(Book::id))
        }
    }

    fun folderOf(shape: List<Item>, room: String): String? = shape.firstOrNull { it.folder != null && room in it.rooms }?.folder

    /** A new folder's id, as the web makes it (`f` + 11 of [a-z0-9]; the server checks the form). */
    fun newFolderId(random: Random = Random.Default): String =
        "f" + (1..11).map { "abcdefghijklmnopqrstuvwxyz0123456789"[random.nextInt(36)] }.joinToString("")

    /** [room] taken out of wherever it is. A folder left with one room dissolves into it; with none, goes. */
    private fun without(shape: List<Item>, room: String): List<Item> = shape.flatMap { item ->
        when {
            item.folder == null -> if (item.rooms.single() == room) emptyList() else listOf(item)
            room !in item.rooms -> listOf(item)
            else -> {
                val rest = item.rooms - room
                when (rest.size) {
                    0 -> emptyList()
                    1 -> listOf(Item(null, rest))
                    else -> listOf(Item(item.folder, rest))
                }
            }
        }
    }

    private fun rootIndex(shape: List<Item>, id: String) = shape.indexOfFirst { it.id == id }

    /** "Mover ▸ <pasta>": the room joins that folder, last. */
    fun moveToFolder(shape: List<Item>, room: String, folder: String): List<Item> {
        if (folderOf(shape, room) == folder) return shape
        val rest = without(shape, room)
        return rest.map { if (it.folder == folder) Item(folder, it.rooms + room) else it }
    }

    /** "Mover ▸ Nova pasta": a folder with just this room, in its place (or right after the folder it left). */
    fun newFolder(shape: List<Item>, room: String, folderId: String): List<Item> {
        val from = folderOf(shape, room) ?: return shape.map { if (it.folder == null && it.rooms.single() == room) Item(folderId, listOf(room)) else it }
        val rest = without(shape, room)
        val at = after(shape, rest, from)
        return rest.take(at) + Item(folderId, listOf(room)) + rest.drop(at)
    }

    /** "Tirar da pasta": the room stands alone right after the folder. */
    fun takeOut(shape: List<Item>, room: String): List<Item> {
        val from = folderOf(shape, room) ?: return shape
        val rest = without(shape, room)
        val at = after(shape, rest, from).coerceIn(0, rest.size)
        return rest.take(at) + Item(null, listOf(room)) + rest.drop(at)
    }

    /** "Excluir pasta": its rooms stand alone where it was, in their order. Nothing else moves. */
    fun dissolve(shape: List<Item>, folder: String): List<Item> =
        shape.flatMap { if (it.folder == folder) it.rooms.map { r -> Item(null, listOf(r)) } else listOf(it) }

    /**
     * "Desfazer" of [dissolve]: [rooms] (in their order) go back into [folder], where the first of them stands.
     * A room no longer alone on the rail (moved meanwhile, or gone) stays where it is now.
     */
    fun regroup(shape: List<Item>, folder: String, rooms: List<String>): List<Item> {
        val alone = shape.filter { it.folder == null }.map { it.rooms.single() }.toSet()
        val back = rooms.filter { it in alone }
        if (back.isEmpty() || shape.any { it.folder == folder }) return shape
        val at = shape.indexOfFirst { it.folder == null && it.rooms.single() in back }
        val rest = shape.filterNot { it.folder == null && it.rooms.single() in back }
        val before = shape.take(at).count { !(it.folder == null && it.rooms.single() in back) }
        return rest.take(before) + Item(folder, back) + rest.drop(before)
    }

    /** The most a folder's name holds (decocms/chat src/railFolders.ts `folderName`). */
    const val NAME_MAX = 40

    /** A folder's name as the server keeps it: one line, no markup characters, at most [NAME_MAX]; blank = null. */
    fun folderName(raw: String?): String? =
        raw.orEmpty().replace(Regex("\\s+"), " ").replace(Regex("[<>\"\\p{Cntrl}]"), "").trim().take(NAME_MAX).trim().ifEmpty { null }

    /** A new folder's colour: the first of the palette none of your folders has, else round the palette again. */
    fun nextTint(folders: List<Me.Folder>): String {
        val palette = cx.deco.android.core.ui.Tint.entries
        val used = folders.mapNotNull { it.tint }.toSet()
        return (palette.firstOrNull { it.id !in used } ?: palette[folders.size % palette.size]).id
    }

    private fun after(shape: List<Item>, rest: List<Item>, folder: String): Int {
        val at = rootIndex(shape, folder)
        return if (rest.size < shape.size) at else at + 1
    }

    /** A root item (a room alone or a folder) to a new root index. */
    fun moveRoot(shape: List<Item>, id: String, to: Int): List<Item> {
        val from = rootIndex(shape, id)
        if (from < 0) return shape
        val next = shape.toMutableList()
        val item = next.removeAt(from)
        next.add(to.coerceIn(0, next.size), item)
        return next
    }

    /** A room inside its folder to a new index there. */
    fun moveInFolder(shape: List<Item>, room: String, to: Int): List<Item> = shape.map { item ->
        if (item.folder == null || room !in item.rooms) return@map item
        val rooms = (item.rooms - room).toMutableList()
        rooms.add(to.coerceIn(0, rooms.size), room)
        Item(item.folder, rooms)
    }

    /** The list [id] moves in: its folder's rooms, or the rail's root items. */
    fun siblings(shape: List<Item>, id: String): List<String> =
        folderOf(shape, id)?.let { f -> shape.first { it.folder == f }.rooms } ?: shape.map { it.id }

    /** "Mover ▸ Para cima / Para baixo": one step among its siblings. */
    fun step(shape: List<Item>, id: String, delta: Int): List<Item> {
        val list = siblings(shape, id)
        val at = list.indexOf(id)
        if (at < 0) return shape
        return if (folderOf(shape, id) != null) moveInFolder(shape, id, at + delta) else moveRoot(shape, id, at + delta)
    }

    fun canStep(shape: List<Item>, id: String, delta: Int): Boolean {
        val list = siblings(shape, id)
        val at = list.indexOf(id)
        return at >= 0 && at + delta in list.indices
    }

    /** A drag among its siblings: [id] to sibling index [to]. */
    fun place(shape: List<Item>, id: String, to: Int): List<Item> =
        if (folderOf(shape, id) != null) moveInFolder(shape, id, to) else moveRoot(shape, id, to)

    /**
     * The rail drawn at once, before the server's copy: positions in the new
     * order (a folder's rooms right after it), each room's folder, and folders
     */
    fun applied(me: Me, shape: List<Item>): Me {
        val position = mutableMapOf<String, Pair<Double, String?>>()
        val folders = mutableMapOf<String, Double>()
        var at = 0.0
        for (item in shape) {
            if (item.folder == null) {
                position[item.rooms.single()] = at++ to null
            } else {
                folders[item.folder] = at++
                item.rooms.forEach { position[it] = at++ to item.folder }
            }
        }
        val known = me.folders.associateBy { it.id }
        return me.copy(
            books = me.books.map { b -> position[b.id]?.let { (p, f) -> b.copy(position = p, railFolder = f) } ?: b },
            folders = folders.map { (id, p) -> (known[id] ?: Me.Folder(id)).copy(position = p) },
        )
    }

    /** What a closed folder shows: what waits on you in all its rooms, and news (a person wrote beats agents only). */
    data class Signals(val waits: Int, val unread: Book.Unread, val call: Boolean)

    fun signals(me: Me?, rooms: List<Book>): Signals {
        val ids = rooms.map { it.id }.toSet()
        val waits = ids.sumOf { me?.waitCount(it) ?: 0 }
        val human = rooms.mapNotNull { it.unread as? Book.Unread.Human }
        val unread = when {
            human.isNotEmpty() -> Book.Unread.Human(human.sumOf { it.count })
            rooms.any { it.unread == Book.Unread.Agent } -> Book.Unread.Agent
            else -> Book.Unread.None
        }
        return Signals(waits, unread, rooms.any { it.callNames.isNotEmpty() })
    }

    // navigation.rail-active (web railActivity.ts, decocms/chat#1592, Gui: the rail is the rooms where your agent is on).

    /** A room you opened in this window stays on the rail (web railActivity.ts `RECENT_OPEN_MS`). */
    const val RECENT_OPEN_MS: Long = 24L * 60 * 60 * 1000

    /**
     * Active (web `isActiveRoom`): your agent is on there, you starred it, something new waits there (bold, a red number
     * or news on its edge), it is open, or you opened it in the last 24 h (`opened_at` newer than [now] -
     * [RECENT_OPEN_MS]; the server writes it on each open of the room on any of your devices, and writing there opens
     * it first: Pamela, deco.chat msg m7666, thread ee29f46e: a room you came to by a link and left stays). An older
     * server sends no `agent_on`: only the other reasons count.
     */
    fun isActiveRoom(me: Me?, book: Book, selected: String?, now: Long = System.currentTimeMillis()): Boolean =
        book.agentOn || book.isFavorite || roomUnread(me, book) || book.id == selected ||
            (book.openedAt ?: 0.0) > (now - RECENT_OPEN_MS).toDouble()

    /** One folder's rooms as drawn (web `foldQuiet`): the active ones in their order (all when [expanded]) and the count of the others. */
    data class Fold(val shown: List<Book>, val quiet: Int)

    fun foldQuiet(rooms: List<Book>, active: (Book) -> Boolean, expanded: Boolean): Fold {
        val shown = rooms.filter(active)
        return Fold(if (expanded) rooms else shown, rooms.size - shown.size)
    }

    /**
     * The rail as drawn (web AppNavigation `drawn`): every folder and the active rooms outside folders; and those quiet
     * ones' ids in rail order (web `looseQuiet`): "Outras salas (N)" opens the search with only them.
     */
    fun drawn(entries: List<Entry>, active: (Book) -> Boolean): Pair<List<Entry>, List<String>> {
        val quiet = entries.filterIsInstance<Entry.Room>().filter { !active(it.book) }.map { it.id }
        return entries.filter { it !is Entry.Room || active(it.book) } to quiet
    }

    /** Your rooms among [only] whose name has the query, in [only]'s order, all of them (web search.ts `onlyRooms`). */
    fun onlyRooms(me: Me?, query: String, only: List<String>): List<Book> {
        val byId = me?.books.orEmpty().associateBy { it.id }
        val q = fold(query.trim())
        return only.mapNotNull { byId[it] }.filter { fold(it.title).contains(q) }
    }

    // navigation.rail: the phone's rail (web AppNavigation, RailRoom, RailPill, RailDm, RailCube).

    /** The mark on the rail's left edge beside a tile (web RailPill): the open room's bar, else a dot for news. */
    enum class Pill { Selected, Human, Agent, Idle }

    fun pill(book: Book, selected: Boolean): Pill = when {
        selected -> Pill.Selected
        book.unread is Book.Unread.Human -> Pill.Human
        book.unread == Book.Unread.Agent -> Pill.Agent
        else -> Pill.Idle
    }

    /** A DM with something new, under the cube: the room and its row's red number (0: none). */
    data class FreshDm(val book: Book, val count: Int)

    /**
     * The DM list's unread rows (web AppNavigation `freshDms`, decocms/chat#1517: [roomUnread]), "Você" too (its news are
     * your agents'); not the one open, not the smart Inbox. Newest first. Each one's number is its row's red number
     * ([Me.waitCount], 1 per unread DM), not a count of new messages.
     */
    fun freshDms(me: Me?, current: String?): List<FreshDm> = me?.books.orEmpty()
        .filter { it.isDM && it.id != current && !isSmartInboxId(it.id) && roomUnread(me, it) }
        .sortedByDescending { it.updatedAt }
        .map { FreshDm(it, me?.waitCount(it.id) ?: 0) }

    /** The cube turns (or wears ✻ where it cannot turn) while an agent works in any of your rooms (web: some `busy_until` ahead of now). */
    fun working(me: Me?, nowMs: Long): Boolean = me?.books.orEmpty().any { (it.busyUntil ?: 0.0) > nowMs }

    /** When [working] next changes on its own: the earliest `busy_until` still ahead; null = never. */
    fun nextBusyEnd(me: Me?, nowMs: Long): Long? =
        me?.books.orEmpty().mapNotNull { it.busyUntil?.toLong() }.filter { it > nowMs }.minOrNull()

    /** The cube is the current page with nothing open, or a DM (a DM belongs to your home, as on the web). */
    fun atHome(me: Me?, selected: String?): Boolean =
        selected == null || me?.books.orEmpty().any { it.id == selected && it.isDM }

    /**
     * One rail tile with its colour run (web `tiles`): neighbouring rooms of one tint stand on a
     * backdrop of it; a folder breaks the run. [joinsBefore]/[joinsAfter]: the run goes on.
     */
    data class Tile(val entry: Entry, val tint: String?, val joinsBefore: Boolean, val joinsAfter: Boolean)

    fun tiles(entries: List<Entry>): List<Tile> {
        fun tintOf(e: Entry?): String? = (e as? Entry.Room)?.book?.tint?.takeIf { t -> cx.deco.android.core.ui.Tint.entries.any { it.id == t } }
        return entries.mapIndexed { i, entry ->
            val tint = tintOf(entry)
            Tile(
                entry,
                tint,
                joinsBefore = tint != null && tintOf(entries.getOrNull(i - 1)) == tint,
                joinsAfter = tint != null && tintOf(entries.getOrNull(i + 1)) == tint,
            )
        }
    }
}
