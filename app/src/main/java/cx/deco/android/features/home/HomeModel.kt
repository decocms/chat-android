package cx.deco.android.features.home

import androidx.annotation.StringRes
import cx.deco.android.R
import cx.deco.android.core.chat.MAIN_THREAD
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.RoomArchive
import cx.deco.android.core.chat.CompanyRooms
import cx.deco.android.core.chat.Inbox
import cx.deco.android.core.chat.InboxThread
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.SearchResult
import cx.deco.android.core.chat.SocketException
import cx.deco.android.core.chat.params
import cx.deco.android.features.rooms.RoomIconIdeas
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put

/**
 * Home's data and actions. iOS: `App/Features/Home/HomeModel.swift`. The list
 * itself is [MeRepository]'s (`/api/me`, live over `/ws-me`, drawn at once from
 * the disk cache); this adds the chips, the search, the inbox and the writes.
 */
class HomeModel(
    private val repo: MeRepository,
    /** Also the "Novo comunicado" sheet's (BroadcastComposer.kt). */
    val api: ChatApi,
    private val commands: RoomCommands,
    private val onboarding: OnboardingStore,
    /** The list's order and open folders on this device (navigation.reorder / folders). */
    private val prefs: HomePrefs = MemoryHomePrefs(),
    /** A room deleted for everyone leaves this device: its disk copy and its drafts (navigation.room-delete). */
    private val forgetRoom: (String) -> Unit = {},
    /** Sends that must survive leaving the screen (a pending resolve). */
    outlive: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val searchDelayMs: Long = 250,
    undoWindowMs: Long = 5_000,
    /** The model's own work ([viewModelScope]); a test passes one it can cancel and join. */
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    val me: StateFlow<MeRepository.State> = repo.state
    /** inbox.send-to-top: your sends of the last 30 s (SentActivity), raising their threads in the Inbox. */
    val activity: StateFlow<Map<String, Double>> = repo.activity
    /** Threads read here (MeRepository.reads): plain at once in the Threads list (decocms/chat#1535). */
    val reads: StateFlow<Map<String, Long>> = repo.reads
    /** DM contacts with the app open (/ws-me presence). */
    val online: StateFlow<Set<String>> = repo.online

    private val _filter = MutableStateFlow(HomeFilter.All)
    val filter: StateFlow<HomeFilter> = _filter.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _search = MutableStateFlow<SearchResult?>(null)
    /** Threads and messages from the server's search (navigation.search). */
    val search: StateFlow<SearchResult?> = _search.asStateFlow()

    private val _inbox = MutableStateFlow<Inbox?>(null)
    val inbox: StateFlow<Inbox?> = _inbox.asStateFlow()

    /** The phone home's Threads tab (`/api/inbox/threads`): the pages read so far and the next page's cursor. */
    data class Threads(
        val threads: List<InboxThread> = emptyList(),
        val next: String? = null,
        /** The first page answered (an empty list is then "nothing for you", not loading). */
        val ready: Boolean = false,
        /** The first page failed with nothing to show. */
        val error: String? = null,
        /**
         * The server's waits the last page was read after ([MeRepository.State.waitsRevision]). Behind them, a page is
         * on its way: the list keeps the order it drew until it comes (web ThreadInbox `holding`, decocms/chat#1516).
         */
        val revision: Int = 0,
    )

    private val _threads = MutableStateFlow(Threads())
    val threads: StateFlow<Threads> = _threads.asStateFlow()
    private var threadsRead = 0
    private var readingMore = false

    private val _company = MutableStateFlow<List<CompanyRooms.Room>>(emptyList())
    /** Rooms open to your company that you did not join (`/api/org/rooms`): cards in the home's notices. */
    val company: StateFlow<List<CompanyRooms.Room>> = _company.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _agentConnected = MutableStateFlow<Boolean?>(null)
    /** Whether one of your Claudes is connected (onboarding's second step). */
    val agentConnected: StateFlow<Boolean?> = _agentConnected.asStateFlow()

    private val _onboardingDone = MutableStateFlow(onboarding.done)
    val onboardingDone: StateFlow<Boolean> = _onboardingDone.asStateFlow()

    private val _order = MutableStateFlow(prefs.order)
    /** Recentes (newest first) or Minha ordem (your rail, with folders). */
    val order: StateFlow<HomeOrder> = _order.asStateFlow()

    private val _openFolders = MutableStateFlow(prefs.openFolders)
    val openFolders: StateFlow<Set<String>> = _openFolders.asStateFlow()

    private val _errors = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    /** A failed action, said once (a snackbar), in the catalogue's words (a string resource; never the raw reason). */
    val errors: SharedFlow<Int> = _errors.asSharedFlow()

    private val resolver = UndoableResolve(viewModelScope, undoWindowMs, outlive) { item ->
        if (attempt(R.string.home_resolve_failed) { api.resolveWait(item.bookId, item.ref) } != null) {
            _inbox.update { it?.without(item) }
            repo.update { it.withoutWait(item) }
        }
    }

    /** The item just resolved, while "Desfazer" can bring it back. */
    val resolving: StateFlow<InboxItem?> = resolver.pending

    private var searchJob: Job? = null

    /** The list is the account's saved copy, not a page of the server's yet (decocms/chat#1538). */
    private var fromCopy = false

    init {
        // The cache draws at once; the server's copy follows.
        viewModelScope.launch { repo.load() }
        // The saved threads are the list's first page, in their order, until the server's first page comes (the list
        // holds that order, ThreadInboxList `holding`); another account's /api/me takes them away.
        viewModelScope.launch {
            repo.savedThreads.collect { saved ->
                if (saved != null && !_threads.value.ready) {
                    fromCopy = true
                    _threads.value = Threads(saved, ready = true, revision = repo.state.value.waitsRevision)
                } else if (saved == null && fromCopy) {
                    fromCopy = false
                    _threads.value = Threads()
                }
            }
        }
    }

    // Loading

    /** Pull to refresh, back from a room, back from the background. */
    fun refresh() {
        viewModelScope.launch {
            _refreshing.value = true
            try {
                repo.load()
                if (_filter.value == HomeFilter.Waiting) loadInbox()
            } finally {
                _refreshing.value = false
            }
        }
    }

    private var appeared = false

    /** The home is on screen again (back from a room): counts moved. Silent; the first time is [init]'s. */
    fun reappeared() {
        if (!appeared) {
            appeared = true
            return
        }
        viewModelScope.launch {
            repo.load()
            if (_filter.value == HomeFilter.Waiting) loadInbox()
        }
    }

    suspend fun loadInbox() {
        quiet { api.inbox() }?.let { _inbox.value = it }
    }

    /** The Threads tab's first page, as long as the list already is. A failure keeps the last good list. */
    suspend fun loadThreads() {
        val read = ++threadsRead
        val revision = repo.state.value.waitsRevision
        try {
            val page = api.inboxThreads(ThreadInbox.firstPageSize(_threads.value.threads.size))
            if (read != threadsRead) return
            _threads.value = Threads(ThreadInbox.joined(emptyList(), page.threads), page.next, ready = true, revision = revision)
            fromCopy = false
            repo.savedInbox(_threads.value.threads)
            followed(page.threads)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (read != threadsRead) return
            // A failed read ends the hold (web inbox.ts `phase` "error"); the last good list stays.
            _threads.value = if (_threads.value.threads.isEmpty()) {
                // The screen says "Não deu para carregar suas threads." (ThreadInboxList); the reason only in the log.
                cx.deco.android.features.chat.Warnings.log("threads", e)
                Threads(ready = true, error = e.javaClass.simpleName, revision = revision)
            } else {
                _threads.value.copy(revision = revision)
            }
        }
    }

    private val _dismissed = MutableStateFlow<Set<String>>(emptySet())
    /**
     * The Threads rows you said "Não tenho interesse" to on this device (web ApplicationInbox `dismissals`): they leave
     * the list at once, and stay out after the server says yes (its next /api/me marks them `thread_dismissed`), until
     * a mention brings the thread back ([followed]).
     */
    val dismissed: StateFlow<Set<String>> = _dismissed.asStateFlow()

    /** Each dismissed row's `follow_revision` when you dismissed it (null read as 0). */
    private val dismissedAt = HashMap<String, Long>()

    /**
     * A row you dismissed here that a read returns with a newer `follow_revision` was brought back by the server (a new
     * mention: src/book.ts restores the follow and bumps its revision; the inbox lists only followed threads): it shows
     * again (web ApplicationInbox `confirmFollowing`).
     */
    private fun followed(threads: List<InboxThread>) {
        if (dismissedAt.isEmpty()) return
        val back = threads.filter { item -> dismissedAt[item.key]?.let { (item.followRevision ?: 0L) > it } == true }
            .mapTo(HashSet()) { it.key }
        if (back.isEmpty()) return
        back.forEach(dismissedAt::remove)
        _dismissed.update { it - back }
    }

    /** Why a "Não tenho interesse" did not go through: [Changed] the thread has newer messages than you had seen. */
    enum class DismissFailure { Changed, Failed }

    private val _dismissFailures = MutableSharedFlow<DismissFailure>(extraBufferCapacity = 4)
    /** A refused "Não tenho interesse", said once (a snackbar); its row is back in the list. */
    val dismissFailures: SharedFlow<DismissFailure> = _dismissFailures.asSharedFlow()

    /**
     * "Não tenho interesse" on a Threads row (web ThreadMenu `ondismiss`, ApplicationInbox.dismiss): the room command
     * `thread.dismiss` with what you had seen ([ThreadInbox.Row.seenId]). The row goes at once; a refusal brings it back.
     */
    fun dismissThread(row: ThreadInbox.Row) {
        val key = row.key
        if (key in _dismissed.value) return
        dismissedAt[key] = row.item.followRevision ?: 0L
        _dismissed.update { it + key }
        viewModelScope.launch {
            val failure = try {
                commands.send(
                    row.item.bookId,
                    "thread.dismiss",
                    params {
                        put("id", row.item.thread)
                        put("client_id", java.util.UUID.randomUUID().toString().replace("-", ""))
                        put("seen_id", row.seenId)
                    },
                )
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocketException.Refused) {
                if (e.reason == "thread changed") DismissFailure.Changed else DismissFailure.Failed
            } catch (e: Exception) {
                DismissFailure.Failed
            }
            if (failure != null) {
                dismissedAt.remove(key)
                _dismissed.update { it - key }
                _dismissFailures.tryEmit(failure)
                if (failure == DismissFailure.Changed) loadThreads()
            }
        }
    }

    private val _done = MutableStateFlow<Set<String>>(emptySet())
    /** Threads marked done from a Threads row a moment ago: out of the list before the next read has them done. */
    val done: StateFlow<Set<String>> = _done.asStateFlow()

    init {
        // The one count (decocms/chat #1509): a done or dismissed thread is in no red number, not even its room's.
        // The Inbox's done threads and the ones done or dismissed here a moment ago go to every copy of /api/me.
        viewModelScope.launch {
            combine(_threads, _done, _dismissed) { threads, done, dismissed ->
                threads.threads.filter { it.done || it.status == "done" }.mapTo(HashSet()) { it.key } + done + dismissed
            }.collect(repo::setQuiet)
        }
    }

    private val _said = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    /** A Threads row's menu says it once (a snackbar): the string's id. */
    val said: SharedFlow<Int> = _said.asSharedFlow()

    /** Says [text] once on the home's snackbar (the row menu's "Link copiado"). */
    fun say(text: Int) {
        _said.tryEmit(text)
    }

    /**
     * "Marcar como feita" on a Threads row (web InboxNav `markDone`): done in its room, then out of the list
     * (`POST /api/books/:id/threads/:epic/done`); a refusal keeps the row and says so. True once it is done.
     */
    suspend fun markDone(row: ThreadInbox.Row): Boolean {
        val ok = try {
            api.threadDone(row.item.bookId, row.item.thread)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        if (!ok) {
            _said.tryEmit(cx.deco.android.R.string.thread_done_failed)
            return false
        }
        _done.update { it + row.key }
        _said.tryEmit(cx.deco.android.R.string.thread_marked_done)
        return true
    }

    /** The next page, when the list's foot comes into view (web ThreadInbox `onmore`). A failed page keeps the cursor. */
    suspend fun loadMoreThreads() {
        val cursor = _threads.value.next ?: return
        if (readingMore) return
        readingMore = true
        val read = threadsRead
        try {
            val page = quiet { api.inboxThreads(ThreadInbox.PAGE, cursor) } ?: return
            if (read != threadsRead) return
            _threads.update { it.copy(threads = ThreadInbox.joined(it.threads, page.threads), next = page.next) }
            repo.savedInbox(_threads.value.threads)
            followed(page.threads)
        } finally {
            readingMore = false
        }
    }

    /** The home's company cards (web HomePanel `$company`): quiet, an address with no company domain has none. */
    suspend fun loadCompany() {
        quiet { api.companyRooms() }?.let { _company.value = it.rooms }
    }

    /** "Entrar" on a company card: a company room lets you in at once; true = you are in (open it). */
    suspend fun joinCompany(roomId: String): Boolean {
        val member = attempt(R.string.home_join_failed) { api.join(roomId) }?.value ?: return false
        _company.update { rooms -> rooms.filter { it.id != roomId } }
        repo.load()
        return member
    }

    /** A room invite's card: "Entrar" (true: open the room) or ✕ Recusar, gone from the list at once. */
    suspend fun answerInvite(roomId: String, yes: Boolean): Boolean {
        if (!yes) {
            change(R.string.home_decline_invite_failed, { me -> me.copy(invites = me.invites.filter { it.bookId != roomId }) }) { api.answerInvite(roomId, false) }
            return false
        }
        val done = attempt(R.string.home_accept_invite_failed) { api.answerInvite(roomId, true) } != null
        repo.load()
        return done
    }

    fun setFilter(filter: HomeFilter) {
        _filter.value = filter
        if (filter == HomeFilter.Waiting) viewModelScope.launch { loadInbox() }
    }

    // Search (navigation.search)

    fun setQuery(text: String) {
        _query.value = text
        searchJob?.cancel()
        val q = text.trim()
        // "Outras salas (N)" searches those rooms' names only, never the server (web search.ts `!current.only`).
        if (q.length < 2 || _only.value != null) {
            _search.value = null
            return
        }
        searchJob = viewModelScope.launch {
            delay(searchDelayMs)
            quiet { api.search(q) }?.let { _search.value = it }
        }
    }

    // Inbox (inbox.resolve, inbox.reply-inline, inbox.task-review)

    fun resolve(item: InboxItem) = resolver.resolve(item)

    fun undoResolve() = resolver.undo()

    /** Answers in the item's own thread, and resolves it with the answer when asked. */
    suspend fun reply(item: InboxItem, text: String, alsoResolve: Boolean): Boolean {
        attempt(R.string.home_reply_failed) { api.post(item.bookId, text.trim(), item.thread) } ?: return false
        if (alsoResolve) resolve(item)
        return true
    }

    /** Aprovar ("done") / Reprovar ("todo") a task in review; then it leaves the inbox. */
    fun review(task: Inbox.Task, status: String) {
        viewModelScope.launch {
            val sent = attempt(R.string.home_review_failed) { commands.send(task.bookId, "task.status", params { put("id", task.taskId); put("status", status) }) }
            if (sent != null) resolve(InboxItem.Task(task))
        }
    }

    // Room menu (navigation.room-menu, inbox.mark-read, navigation.leave-archive)

    fun markRead(book: Book) = change(R.string.home_mark_read_failed, { it.replacing(book.id) { b -> b.withRead() } }) { api.markRead(book.id) }

    /**
     * "Marcar como não lida" on a room or DM whose conversations are read (web RoomMenu, controller `markUnread`): its
     * own conversation (main) is unread for you again until you open it.
     */
    fun markUnread(book: Book) = setThreadRead(book.id, MAIN_THREAD, read = false)

    /**
     * "Marcar como lida" / "Marcar como não lida" on one conversation, for you only (a Threads row's menu; web rooms
     * session `threadRead`): drawn at once in every list and number ([MeRepository.readNow] up to [upto], or
     * [MeRepository.unreadNow]), then `POST /api/books/:id/threads/:thread/read`; refused, the snackbar says so and the
     * next /api/me puts the server's state back.
     */
    fun setThreadRead(room: String, thread: String, read: Boolean, upto: Long = 0L) {
        if (read) repo.readNow(room, thread, upto) else repo.unreadNow(room, thread)
        viewModelScope.launch {
            attempt(if (read) R.string.home_mark_read_failed else R.string.fail_mark_unread) { api.setThreadRead(room, thread, read) }
            repo.load()
        }
    }

    /** navigation.favorites: "Favoritar sala" / "Tirar dos favoritos" (web controller `favorite`); drawn at once. */
    fun favorite(book: Book, on: Boolean) = change(if (on) R.string.home_favorite_failed else R.string.home_unfavorite_failed, {
        it.replacing(book.id) { b -> b.copy(favoriteAt = if (on) System.currentTimeMillis().toDouble() else null) }
    }) { api.setFavorite(book.id, on) }

    // navigation.rail-active (web railActivity.ts, decocms/chat#1592): quiet rooms fold on the rail.

    private val _quietOpen = MutableStateFlow<Set<String>>(emptySet())
    /** The folders whose "+N" is open: their quiet rooms in their places (web AppNavigation `quietOpen`, this run only). */
    val quietOpen: StateFlow<Set<String>> = _quietOpen.asStateFlow()

    fun toggleQuiet(folder: String) {
        _quietOpen.value = _quietOpen.value.let { if (folder in it) it - folder else it + folder }
    }

    private val _only = MutableStateFlow<List<String>?>(null)
    /** The search with only these rooms (the rail's "Outras salas (N)", web search.ts `only`); null = the whole search. */
    val only: StateFlow<List<String>?> = _only.asStateFlow()

    /** "Outras salas (N)": the search opens with only these rooms, in rail order, each with "Ligar agent". */
    fun searchOnly(ids: List<String>) {
        _only.value = ids
        setQuery("")
    }

    /** The search closed: the next one is the whole search again. */
    fun clearOnly() {
        _only.value = null
    }

    /** "Ligar agent" (web rooms `agentOn`): your agent on there, so the room joins the rail. */
    fun agentOn(book: Book) = change(R.string.home_agent_on_failed, { it.replacing(book.id) { b -> b.copy(agentOn = true) } }) { api.agentOn(book.id) }

    private val _pinsOpen = MutableStateFlow(prefs.pinsOpen)
    /** navigation.favorites: the star's folder on the rail is open (web localStorage `vb:pins-open:<email>`; open when never set). */
    val pinsOpen: StateFlow<Boolean> = _pinsOpen.asStateFlow()

    fun togglePins() {
        val open = !_pinsOpen.value
        prefs.pinsOpen = open
        _pinsOpen.value = open
    }

    /** navigation.favorites: your threads of one starred room, for its list on the rail (web PinnedRooms `rowsOf`). */
    suspend fun pinnedThreads(roomId: String): List<ThreadInbox.Row> {
        val page = api.inboxThreads(PINNED_LIMIT, room = roomId)
        return ThreadInbox.rows(page.threads, repo.state.value.me, done = done.value, dismissed = dismissed.value, reads = reads.value)
            .filter { it.item.bookId == roomId }
    }

    // Your rail (navigation.reorder, navigation.folders)

    fun setOrder(order: HomeOrder) {
        prefs.order = order
        _order.value = order
    }

    fun toggleFolder(id: String) {
        val open = _openFolders.value.let { if (id in it) it - id else it + id }
        prefs.openFolders = open
        _openFolders.value = open
    }

    /** "Fechar todas as pastas". */
    fun closeFolders() {
        prefs.openFolders = emptySet()
        _openFolders.value = emptySet()
    }

    /** The rail as it is now. */
    fun railShape(): List<Rail.Item> = Rail.shape(Rail.entries(repo.state.value.me))

    /** A new order or folders: drawn at once, saved whole (POST /api/rail), the server's copy after. */
    fun saveRail(shape: List<Rail.Item>) {
        if (shape == railShape()) return
        railChange(R.string.home_move_room_failed, { Rail.applied(it, shape) }) { api.saveRail(shape.wire()) }
    }

    /** A folder just made by "Nova pasta…": its name field is open, and "cancel" puts the rail back as [before]. */
    data class NewFolder(val id: String, val room: String, val roomName: String, val before: List<Rail.Item>)

    private val _naming = MutableStateFlow<NewFolder?>(null)
    /** The new folder whose name is being typed (its row shows the field, empty, the room's name as the hint). */
    val naming: StateFlow<NewFolder?> = _naming.asStateFlow()

    /**
     * "Mover para pasta › Nova pasta…": a folder with this room, open, in the next colour, named after the room
     * from the start (never an unnamed "Pasta", even if the app goes before the name is typed); its name field
     * opens ([naming]). Returns the folder's id.
     */
    fun newFolder(room: String): String {
        _naming.value?.let { finishNewFolder("") }
        val me = repo.state.value.me
        val before = railShape()
        val id = Rail.newFolderId()
        val roomName = Rail.folderName(me?.books?.firstOrNull { it.id == room }?.title) ?: Rail.folderName(room)!!
        val tint = Rail.nextTint(me?.folders.orEmpty())
        val shape = Rail.newFolder(before, room, id)
        if (id !in _openFolders.value) toggleFolder(id)
        railChange(R.string.home_new_folder_failed, { Rail.applied(it, shape).withFolder(Me.Folder(id, roomName, tint)) }) {
            api.saveRail(shape.wire())
            api.setRailFolder(id, roomName, tint)
        }
        _naming.value = NewFolder(id, room, roomName, before)
        return id
    }

    /** The new folder's name typed: blank keeps the room's name. */
    fun finishNewFolder(typed: String) {
        val made = _naming.value ?: return
        _naming.value = null
        val name = Rail.folderName(typed) ?: return
        if (name != made.roomName) renameFolder(made.id, name)
    }

    /** The new folder's name cancelled: the folder goes, its room back where it was. */
    fun cancelNewFolder() {
        val made = _naming.value ?: return
        _naming.value = null
        railChange(R.string.home_move_room_failed, { Rail.applied(it, made.before) }) { api.saveRail(made.before.wire()) }
    }

    /** "Marcar pasta como lida": every room in it with something to read ([roomUnread]). */
    fun markFolderRead(rooms: List<Book>) {
        val me = repo.state.value.me
        val unread = rooms.filter { roomUnread(me, it) }
        if (unread.isEmpty()) return
        val ids = unread.map { it.id }.toSet()
        change(R.string.home_mark_read_failed, { me -> me.copy(books = me.books.map { if (it.id in ids) it.withRead() else it }) }) { unread.forEach { api.markRead(it.id) } }
    }

    private fun folder(id: String): Me.Folder? = repo.state.value.me?.folders?.firstOrNull { it.id == id }

    /** "Renomear pasta": a blank name changes nothing (the field just closes). Its colour stays. */
    fun renameFolder(id: String, raw: String) {
        val name = Rail.folderName(raw) ?: return
        val folder = folder(id) ?: return
        if (name == folder.name) return
        saveFolder(id, name, folder.tint)
    }

    /** "Cor da pasta": its name stays. */
    fun setFolderTint(id: String, tint: String?) {
        val folder = folder(id) ?: return
        if (tint == folder.tint) return
        saveFolder(id, folder.name.orEmpty(), tint)
    }

    /** Its name (blank = none) and colour, both (POST /api/rail/folders/:id sets the two). */
    fun saveFolder(id: String, name: String, tint: String?) {
        val clean = Rail.folderName(name)
        railChange(R.string.home_save_folder_failed, { me -> me.copy(folders = me.folders.map { if (it.id == id) it.copy(name = clean, tint = tint) else it }) }) {
            api.setRailFolder(id, clean, tint)
        }
    }

    /** A folder deleted by "Excluir pasta", while its "Desfazer" shows: what it was, and its rooms in order. */
    data class DeletedFolder(val folder: Me.Folder, val rooms: List<String>)

    private val _folderDeleted = MutableSharedFlow<DeletedFolder>(extraBufferCapacity = 4)
    /** "<Nome> excluída · Desfazer": said once per delete (a snackbar). */
    val folderDeleted: SharedFlow<DeletedFolder> = _folderDeleted.asSharedFlow()

    /**
     * "Excluir pasta": its rooms go back on the rail where it was, in the same order, and the folder goes (the
     * server deletes a folder left out of `POST /api/rail`). No room is touched otherwise. No confirm: [undoDeleteFolder].
     */
    fun deleteFolder(id: String) {
        val folder = folder(id) ?: return
        val before = railShape()
        val rooms = before.firstOrNull { it.folder == id }?.rooms ?: return
        val shape = Rail.dissolve(before, id)
        railChange(R.string.home_delete_folder_failed, { Rail.applied(it, shape) }) { api.saveRail(shape.wire()) }
        if (id in _openFolders.value) toggleFolder(id)
        _folderDeleted.tryEmit(DeletedFolder(folder, rooms))
    }

    /** "Desfazer": the folder comes back with its id, name, colour and rooms, where its first room stands now. */
    fun undoDeleteFolder(deleted: DeletedFolder) {
        val id = deleted.folder.id
        val shape = Rail.regroup(railShape(), id, deleted.rooms)
        if (shape.none { it.folder == id }) return
        railChange(R.string.home_undo_failed, { Rail.applied(it, shape).withFolder(deleted.folder) }) {
            api.saveRail(shape.wire())
            api.setRailFolder(id, deleted.folder.name, deleted.folder.tint)
        }
    }

    private fun List<Rail.Item>.wire() = map { it.folder to it.rooms }

    private fun Me.withFolder(folder: Me.Folder) =
        copy(folders = folders.map { if (it.id == folder.id) folder.copy(position = it.position) else it })

    /**
     * Rail writes go one at a time, each with its own read of /api/me after it, in the order they were asked:
     * a new folder's create and its cancel, or a delete and its undo, never cross on the way to the server.
     */
    private val railWrites = Mutex()

    private fun railChange(@StringRes action: Int, local: (Me) -> Me, write: suspend () -> Unit) {
        repo.update(local)
        viewModelScope.launch {
            railWrites.withLock {
                attempt(action) { write() }
                quiet { repo.load() }
            }
        }
    }

    /** "Arquivar": a room for everyone (scope "room"), a DM or a group only for you (web rooms/session.ts archive). */
    fun archive(book: Book) = change(R.string.home_archive_failed, { it.removing(book.id) }) {
        api.setArchived(book.id, true, RoomArchive.scopeOf(book))
    }

    fun leave(book: Book) = change(R.string.home_leave_failed, { it.removing(book.id) }) { api.leave(book.id) }

    private val _deleting = MutableStateFlow<RoomDelete.Pending?>(null)
    /** "Apagar sala"'s confirm: waiting on the server, or why it said no. Null = nothing asked. */
    val deleting: StateFlow<RoomDelete.Pending?> = _deleting.asStateFlow()

    private val _deleted = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** A room the server deleted for everyone: the shell leaves it if it is open (web: home). */
    val deleted: SharedFlow<String> = _deleted.asSharedFlow()

    /**
     * navigation.room-delete: "Apagar sala" (web rooms/session.ts `remove`). Not optimistic, as the web: the confirm
     * waits for the server. Deleted: the room leaves the list, this device's copy of it and its drafts at once, the
     * shell hears it on [deleted], then /api/me is read again. Refused: the confirm says why ([RoomDelete.Issue]); a
     * 404 reads /api/me too, since the room may be gone already.
     */
    fun delete(book: Book) {
        if (_deleting.value?.busy == true) return
        _deleting.value = RoomDelete.Pending(book.id, busy = true)
        viewModelScope.launch {
            val issue = try {
                api.deleteRoom(book.id)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RoomDelete.issue(e)
            }
            if (issue != null) {
                _deleting.value = RoomDelete.Pending(book.id, busy = false, issue = issue)
                if (issue == RoomDelete.Issue.Gone) quiet { repo.load() }
                return@launch
            }
            repo.update { it.removing(book.id) }
            _deleting.value = null
            _deleted.tryEmit(book.id)
            withContext(Dispatchers.IO) { runCatching { forgetRoom(book.id) } }
            quiet { repo.load() }
        }
    }

    /** The confirm closed (Cancelar, back, or done): forgets a refusal; a delete on its way still lands. */
    fun dismissDelete() {
        if (_deleting.value?.busy != true) _deleting.value = null
    }

    /** Shown at once; the server's copy replaces it (or puts it back on failure). */
    private fun change(@StringRes action: Int, local: (Me) -> Me, write: suspend () -> Unit) {
        repo.update(local)
        viewModelScope.launch {
            attempt(action) { write() }
            repo.load()
        }
    }

    /** "Editar sala…": name over the room's socket, colour and icon over HTTP. */
    suspend fun saveRoom(book: Book, title: String, tint: String?, png: ByteArray?): Boolean {
        val done = attempt(R.string.home_save_room_failed) {
            val name = title.trim()
            if (name.isNotEmpty() && name != book.title) commands.send(book.id, "title", params { put("title", name) })
            if (tint != book.tint) api.setTint(book.id, tint)
            if (png != null) api.setIcon(book.id, png)
        } != null
        repo.load()
        return done
    }

    // "Ícone da sala" (navigation.room-icon-picker, home.new-room-icon; decocms/chat#1759)

    /** What "Criar com o seu agent" did (web services.ts `askAgentIcon`). */
    enum class IconAsk { Sent, Off, Failed }

    /**
     * Saves a room's icon ([png], a PNG of at most 256 KB) or takes it off (null): `POST /api/books/:id/icon`. Null when
     * done, else what to say under the dialog's buttons ("Não deu para trocar o ícone." or a known refusal).
     */
    suspend fun setRoomIcon(roomId: String, png: ByteArray?): Int? {
        val issue = try {
            if (png != null) api.setIcon(roomId, png) else api.removeIcon(roomId)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cx.deco.android.features.chat.Warnings.log("home", e)
            cx.deco.android.features.chat.Warnings.text(e, R.string.room_icon_save_failed)
        }
        repo.load()
        return issue
    }

    /**
     * "Criar com o seu agent": you post, in the room's main thread, the message that asks your own agent (switched on
     * here, a listening one first) for three icon options ([RoomIconIdeas.requestText]). [Off] when no agent of yours
     * is on in the room.
     */
    suspend fun askAgentIcon(roomId: String, title: String, en: Boolean): IconAsk {
        val me = repo.state.value.me?.email ?: return IconAsk.Failed
        val room = quiet { api.agentsRoom(roomId) } ?: return IconAsk.Failed
        val tag = RoomIconIdeas.requestAgentTag(room, me) ?: return IconAsk.Off
        val sent = quiet {
            commands.send(roomId, "msg", params {
                put("thread", MAIN_THREAD)
                put("text", RoomIconIdeas.requestText(en, tag, title))
                put("client_id", java.util.UUID.randomUUID().toString())
                put("sent_via", cx.deco.android.core.chat.SentVia.ANDROID)
            })
        }
        return if (sent != null) IconAsk.Sent else IconAsk.Failed
    }

    /** "Ligar agent" in "Ícone da sala": true when one of your agents is on here now (its row then offers "Pedir opções"). */
    suspend fun agentOnNow(book: Book): Boolean {
        val done = quiet { api.agentOn(book.id) } != null
        if (done) {
            api.agentReads.invalidate(book.id)
            repo.update { it.replacing(book.id) { b -> b.copy(agentOn = true) } }
        }
        repo.load()
        return done
    }

    /**
     * "Nova sala" with a picked icon: the room is made, then its icon goes up (the same upload as "Ícone da sala") and
     * its banner never shows ([hideHint]). A failed upload leaves the room without one and says so.
     */
    suspend fun startRoom(text: String, icon: ByteArray?, hideHint: (roomId: String) -> Unit): String? {
        val id = startRoom(text) ?: return null
        if (icon != null) {
            hideHint(id)
            viewModelScope.launch {
                if (quiet { api.setIcon(id, icon) } == null) _said.tryEmit(R.string.room_icon_created_without) else repo.load()
            }
        }
        return id
    }

    suspend fun openSmartInbox(): String? = attempt(R.string.home_open_inbox_failed) { api.smartInbox() }?.value

    // DMs (dms.requests, dms.new-message)

    /** "Aceitar": the DM opens; returns its id. */
    suspend fun accept(email: String): String? = attempt(R.string.home_accept_request_failed) { api.connect(email) }?.value?.also { repo.load() }

    fun decline(email: String) = change(R.string.home_decline_request_failed, { me -> me.copy(requests = me.requests.filter { it.email != email }) }) { api.dismissRequest(email) }

    /**
     * Write to someone: [Written.Open] with the DM's id, or [Written.Requested]
     * when it went as a request (someone outside your rooms). Null = failed.
     */
    suspend fun write(email: String, text: String?): Written? {
        val id = attempt(R.string.fail_send_message) { api.connect(email, text?.trim()?.takeIf { it.isNotEmpty() }) } ?: return null
        repo.load()
        return id.value?.let(Written::Open) ?: Written.Requested
    }

    /** dms.group: opens a private group with these people (web NewMessage `group`): its room, or null (said why). */
    suspend fun group(emails: List<String>): String? = attempt(R.string.home_group_failed) { api.openGroup(emails) }?.value?.also { repo.load() }

    sealed interface Written {
        data class Open(val roomId: String) : Written
        data object Requested : Written
    }

    // New room (home.new-room)

    suspend fun startRoom(text: String): String? = attempt(R.string.home_start_room_failed) { api.startRoom(text.trim()).id }?.value?.also { repo.load() }

    // Onboarding (onboarding.steps, onboarding.agent-wait)

    suspend fun setName(name: String): Boolean = attempt(R.string.home_set_name_failed) { api.setName(name.trim()) } != null

    /** Polls every [everyMs], at most [times] (as the web), until a Claude shows up. */
    suspend fun waitForAgent(everyMs: Long = 4_000, times: Int = 150) {
        repeat(times) {
            if (quiet { api.agentsConnected() } == true) {
                _agentConnected.value = true
                return
            }
            delay(everyMs)
        }
    }

    private val _openingGuide = MutableStateFlow(false)
    /** The guide's room is on its way (the 📖 waits instead of asking twice). */
    val openingGuide: StateFlow<Boolean> = _openingGuide.asStateFlow()

    /**
     * navigation.guide: the 📖 opens your "deco.chat docs" room, which the server
     * makes the first time and brings up to the guide (GET /guide, as the web's rail).
     */
    fun openGuide(onOpen: (roomId: String) -> Unit) {
        if (_openingGuide.value) return
        _openingGuide.value = true
        viewModelScope.launch {
            try {
                attempt(R.string.home_open_guide_failed) { api.guideRoom() }?.let { onOpen(it.value) }
            } finally {
                _openingGuide.value = false
            }
        }
    }

    fun finishOnboarding() {
        onboarding.done = true
        _onboardingDone.value = true
        viewModelScope.launch { repo.load() }
    }

    // Plumbing

    override fun onCleared() {
        // A resolve still in its undo window is sent, not lost.
        resolver.flush()
    }

    /** Runs [block]; a failure of [action] is said once on [errors] ("Não deu para <ação>.") and gives null. */
    private suspend fun <T> attempt(@StringRes action: Int, block: suspend () -> T): Box<T>? = try {
        Box(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // "Não deu para <ação>." or a known refusal's sentence (Warnings.text); the raw reason goes to the log.
        cx.deco.android.features.chat.Warnings.log("home", e)
        _errors.tryEmit(cx.deco.android.features.chat.Warnings.text(e, action))
        null
    }

    /** Runs [block]; a failure is silent (background reads). */
    private suspend fun <T> quiet(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** A result that may itself be null (a connect without an id). */
    private class Box<T>(val value: T)
}

/** navigation.favorites: how many of your threads a starred room's list reads. */
private const val PINNED_LIMIT = 50
