package cx.deco.android.core.chat

/**
 * Everything one room's socket has said, folded into one immutable value.
 * iOS: the stored state of `RoomModel` and its `apply(_:)`; how the web applies
 * each event: decocms/chat `web/app/roomStore.ts`.
 */
data class RoomState(
    val title: String = "",
    /** Archived for everyone (web RoomScene `archived`): read-only, with the banner and "Restaurar". Null = not. */
    val archived: RoomArchived? = null,
    val me: String? = null,
    val names: Map<String, String> = emptyMap(),
    val avatars: Map<String, Double> = emptyMap(),
    val handles: Map<String, String> = emptyMap(),
    val members: List<String> = emptyList(),
    val online: List<String> = emptyList(),
    val epics: List<Epic> = emptyList(),
    /** The main room's own tasks (snapshot and epics events `roomTasks`; absent keeps the last). */
    val roomTasks: List<Epic.Task> = emptyList(),
    /** Threads with a line you haven't seen. */
    val unreadThreads: Set<String> = emptySet(),
    /** Threads you said "Não tenho interesse" to (snapshot `dismissedThreads`, web Room.dismissedThreads). */
    val dismissedThreads: Set<String> = emptySet(),
    val pending: List<String> = emptyList(),
    val invited: List<String> = emptyList(),
    /** Invited and said no ("recusou"). */
    val declined: List<String> = emptyList(),
    val requests: List<AccessRequest> = emptyList(),
    val files: List<Attachment> = emptyList(),
    val pins: List<Pin> = emptyList(),
    val decisions: List<Decision> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    /** Your "Aprovar sempre" rules in this room (chat-interactive.permission-rules). */
    val approveRules: List<ApproveRule> = emptyList(),
    /** @vibe's thread suggestions, in the server's order (answered by index). */
    val suggestions: List<Suggestion> = emptyList(),
    val counts: Map<String, Int> = emptyMap(),
    val polls: Map<String, Poll> = emptyMap(),
    val acks: List<Ack> = emptyList(),
    val receipts: List<Receipt> = emptyList(),
    /** Per person and thread, what they saw ([Seen]); null = the server sends none (older): [receipts]' person rows. */
    val seen: List<Seen>? = null,
    /** Agent placeholders still thinking: message id → note (null = "pensando…"). */
    val typing: Map<Long, String?> = emptyMap(),
    /** Docs by thread ("" = the room's own doc), as last fetched. */
    val docs: Map<String, String> = emptyMap(),
    /** A doc's saved versions by thread ("" = the room's), newest first, as last asked (documents.versions). */
    val docVersions: Map<String, List<DocVersion>> = emptyMap(),
    /** The old version last opened (doc.version). */
    val docVersion: DocVersionText? = null,
    /** Removed from the room (true) or never in it (false); null = fine. */
    val lost: Boolean? = null,
    val loaded: Boolean = false,
    /** Threads with nothing older to fetch (sent whole, or paged to the start). */
    val complete: Set<String> = emptySet(),
    val byId: Map<Long, Message> = emptyMap(),
    /** Bumped on `conns`, so the Apps pane reads the room's connections again. */
    val connectionsVersion: Int = 0,
    /** The last state's time, threads hash and change-log position, sent back to resume ([resumeQuery]). */
    val at: Double? = null,
    val eh: String? = null,
    val rev: Long? = null,
    /**
     * Drawn from the device's copy (navigation.room-cache), not yet confirmed by
     * the room: a full (not resumed) state replaces its messages instead of adding to them.
     */
    val cached: Boolean = false,
    /** Who is in the room's call (features/call); null = calls are off on this server. */
    val call: List<CallPeer>? = null,
    /** The call's own thread while a call is on (a DM's call: main). */
    val callThread: String? = null,
    /** A DM's call ringing someone now. */
    val ring: CallRing? = null,
    val consent: CallConsent? = null,
    val callRecorded: Boolean = false,
    val transcriptOff: Boolean = false,
) {
    /** The people in the room's call (not the recorder), each once. */
    val callPeople: List<String> get() = call.orEmpty().map { it.email }.filterNot(::isCallRecorder).distinct()

    /**
     * The upgrade's resume parameters (chat `Book.resumeOf`, docs/replica.md "Open"):
     * the newest message this copy has, when its state was built, its threads'
     * hash and its change-log position. Empty when there is nothing to resume
     * from (no `rev`: the room resumes only from its log): the room sends
     * everything and that replaces a copy from the device.
     */
    fun resumeQuery(): Map<String, String> {
        val since = byId.keys.maxOrNull() ?: return emptyMap()
        val at = at?.toLong() ?: return emptyMap()
        val rev = rev ?: return emptyMap()
        if (since <= 0 || at <= 0 || rev < 0) return emptyMap()
        return buildMap {
            put("since", since.toString())
            put("at", at.toString())
            eh?.let { put("eh", it) }
            put("rev", rev.toString())
        }
    }

    /** A thread's messages, oldest first. */
    fun messages(thread: String): List<Message> = byId.values.filter { it.thread == thread }.sortedBy { it.id }

    fun message(id: Long): Message? = byId[id]

    fun epic(thread: String): Epic? = epics.firstOrNull { it.id == thread }

    fun hasOlder(thread: String): Boolean = thread !in complete

    fun displayName(email: String): String =
        if (email == "ai") CHAT_NAME else names[email] ?: email.substringBefore('@')

    /** "claude-2 de Gui" for an agent ([of] is the localized "%1$s de %2$s"), the person's name otherwise. */
    fun name(message: Message, of: (agent: String, person: String) -> String): String {
        if (message.author == "ai") return CHAT_NAME
        if (message.isBot) return message.agentName?.takeIf { it.isNotBlank() } ?: "Bot"
        val person = displayName(message.author)
        return if (message.isAgent) of(message.agentName ?: message.via ?: "agent", person) else person
    }

    /** The latest ack per agent on a message, oldest first (chat.acks). */
    fun acks(message: Long): List<Ack> =
        acks.filter { it.msgId == message }
            .groupBy { "${it.email}/${it.name ?: it.who}" }
            .map { (_, rows) -> rows.maxBy { it.ts } }
            .sortedBy { it.ts }

    /**
     * The receipts under [thread]'s messages (web model.ts `footerReceipts`, decocms/chat#1627): every agent's, and each
     * person's [seen] in this thread, so a person reads as "leu" only what they looked at here. A person's row for the
     * room (`p:<email>`) moves when they look at any thread; it is used only when the server sends no [seen].
     */
    fun receiptsIn(thread: String): List<Receipt> {
        val seen = seen ?: return receipts
        return receipts.filter { it.person != true } +
            seen.filter { it.thread == thread }.map { Receipt(it.email, read = it.read, delivered = it.read, person = true) }
    }

    /** People (not you, not the author) who read up to this message (chat.receipts), in its thread. */
    fun readers(message: Message): List<String> =
        receiptsIn(message.thread).filter { it.person == true && it.read >= message.id && it.email != message.author && it.email != me }
            .map { displayName(it.email) }

    /** Threads as the sidebar shows them: parents, each followed by its sub-threads, with their depth. */
    fun nested(list: List<Epic>): List<Pair<Epic, Int>> {
        val ids = list.map { it.id }.toSet()
        fun children(of: String?, depth: Int): List<Pair<Epic, Int>> =
            list.filter { (it.parent?.takeIf { p -> p in ids }) == of }
                .flatMap { listOf(it to depth) + children(it.id, depth + 1) }
        return children(null, 0)
    }

    fun apply(event: RoomEvent, openThread: String): RoomState = when (event) {
        is RoomEvent.State -> event.snapshot.let { s ->
            // A copy from the device that the room could not resume from: the room's messages replace it.
            val replace = cached && s.resume != true
            val who = s.me ?: me
            // docs/replica.md Invariant 4: never another person's private ask, nor a reply to one.
            val incoming = PrivateAsks.visible(who, s.messages, if (replace) emptyMap() else byId)
            copy(
                title = s.book?.title?.takeIf { it.isNotEmpty() } ?: title,
                archived = if (s.book != null) s.book.archived else archived,
                me = s.me ?: me,
                names = s.names ?: names,
                avatars = s.avatars ?: avatars,
                handles = s.handles ?: handles,
                members = s.members ?: members,
                online = s.online ?: online,
                epics = if (s.epicsSame == true) epics else s.epics ?: epics,
                roomTasks = s.roomTasks ?: roomTasks,
                unreadThreads = s.unread.orEmpty().toSet() - openThread,
                dismissedThreads = s.dismissedThreads?.toSet() ?: dismissedThreads,
                // Paged to the start stays so; a reconnect only adds threads sent whole.
                complete = (if (replace) emptySet() else complete) + s.full.orEmpty(),
                pending = s.pending ?: pending,
                invited = s.invited ?: invited,
                declined = s.declined ?: declined,
                requests = s.requests ?: requests,
                files = s.files ?: files,
                pins = s.pins ?: pins,
                decisions = s.decisions ?: decisions,
                reminders = s.reminders ?: reminders,
                approveRules = s.approveRules ?: approveRules,
                suggestions = s.suggestions ?: suggestions,
                counts = s.counts ?: counts,
                polls = s.polls ?: polls,
                // A resume's acks are only the window's: they merge by message, like the messages.
                acks = when {
                    s.acks == null -> acks
                    s.resume == true -> {
                        val ids = s.acks.map { it.msgId }.toSet()
                        acks.filter { it.msgId !in ids } + s.acks
                    }
                    else -> s.acks
                },
                receipts = s.receipts ?: receipts,
                seen = s.seen ?: seen,
                docs = docs + s.docs.orEmpty() + listOfNotNull(s.doc?.let { "" to it }),
                // A reconnect's snapshot is the newest page: keep older pages already loaded.
                byId = (if (replace) emptyMap() else byId) + incoming.associateBy { it.id },
                loaded = true,
                lost = null,
                at = s.at ?: at,
                eh = s.eh ?: eh,
                rev = s.rev ?: rev,
                cached = false,
                call = s.call ?: call,
                callThread = if (s.call != null) s.callThread else callThread,
                ring = if (s.call != null) s.ring else ring,
                consent = if (s.call != null) s.consent else consent,
                callRecorded = s.callRecorded ?: callRecorded,
                transcriptOff = s.transcriptOff ?: transcriptOff,
            )
        }
        is RoomEvent.NewMessage -> if (PrivateAsks.forOther(me, event.message, byId::get)) this else {
            val m = event.message
            // A dismissed thread's new line is not news for you (web replica/reduce.ts `msg`).
            val unread = if (m.thread != openThread && m.author != me && !m.quiet && m.thread !in dismissedThreads) unreadThreads + m.thread else unreadThreads
            copy(byId = byId + (m.id to m), unreadThreads = unread, typing = if (m.text.isNotEmpty()) typing - m.id else typing)
        }
        is RoomEvent.Edited -> change(event.id) {
            it.copy(text = if (event.deleted) "" else event.text, deleted = event.deleted, edited = !event.deleted)
        }
        is RoomEvent.Reactions -> change(event.id) { it.copy(reactions = event.reactions) }
        is RoomEvent.Moved -> change(event.id) { it.copy(thread = event.thread) }
        is RoomEvent.Epics -> copy(epics = event.epics, roomTasks = event.roomTasks ?: roomTasks)
        is RoomEvent.EpicsPatch -> {
            // web roomStore mergeEpics: the changed ones replace theirs, the list follows the order.
            val have = epics.associateBy { it.id } + event.changed.associateBy { it.id }
            copy(epics = event.order.mapNotNull { have[it] }, roomTasks = event.roomTasks ?: roomTasks)
        }
        is RoomEvent.DocVersions -> copy(docVersions = docVersions + (event.epic to event.versions.sortedByDescending { it.ts }))
        is RoomEvent.DocVersionOpened -> copy(docVersion = event.version)
        is RoomEvent.Online -> copy(online = event.online)
        is RoomEvent.Members -> {
            // room-shell.access-lost: the member list no longer has you.
            val removed = me != null && loaded && event.members.isNotEmpty() && me !in event.members
            copy(
                members = event.members,
                names = names + event.names,
                avatars = avatars + event.avatars,
                pending = event.pending,
                invited = event.invited,
                declined = event.declined,
                requests = event.requests,
                lost = if (removed) true else lost,
            )
        }
        is RoomEvent.Doc -> copy(docs = docs + ((event.epic ?: "") to event.text))
        is RoomEvent.Files -> copy(files = event.files)
        is RoomEvent.FileAdd -> copy(files = listOf(event.file) + files.filter { it.id != event.file.id })
        is RoomEvent.Pins -> copy(pins = event.pins)
        is RoomEvent.Decisions -> copy(decisions = event.decisions)
        is RoomEvent.Reminders -> copy(reminders = event.reminders)
        is RoomEvent.ApproveRules -> copy(approveRules = event.rules)
        is RoomEvent.Suggestions -> copy(suggestions = event.suggestions)
        is RoomEvent.Meta -> copy(
            title = event.title?.takeIf { it.isNotEmpty() } ?: title,
            archived = if (event.archivedChanged) event.archived else archived,
        )
        RoomEvent.Connections -> copy(connectionsVersion = connectionsVersion + 1)
        is RoomEvent.AccessLost -> copy(lost = event.removed, loaded = true)
        is RoomEvent.PollChanged -> copy(polls = polls + (event.poll.id to event.poll))
        is RoomEvent.Acks -> if (event.merge) {
            val keys = event.acks.map { Triple(it.msgId, it.email, it.name) }.toSet()
            copy(acks = acks.filter { Triple(it.msgId, it.email, it.name) !in keys } + event.acks)
        } else {
            copy(acks = event.acks)
        }
        is RoomEvent.Receipts -> copy(receipts = event.receipts, seen = event.seen ?: seen)
        is RoomEvent.Typing -> copy(typing = typing + (event.id to (event.note ?: event.mode)))
        is RoomEvent.Delta -> change(event.id) { it.copy(text = event.text) }.copy(typing = typing - event.id)
        is RoomEvent.Closed -> change(event.id) { it.copy(choices = event.choices) }
        is RoomEvent.Card -> change(event.id) { it.copy(card = event.card) }
        is RoomEvent.Older -> copy(
            byId = byId + PrivateAsks.visible(me, event.messages, byId).associateBy { it.id },
            complete = if (event.more) complete else complete + event.thread,
        )
        is RoomEvent.Call -> copy(
            call = event.call,
            callThread = event.thread,
            ring = event.ring,
            consent = event.consent,
            transcriptOff = event.transcriptOff ?: transcriptOff,
        )
        // web replica/reduce.ts `threadFollow`: the list is replaced; a dismissed thread is not unread; a thread a
        // mention brought back is.
        is RoomEvent.ThreadFollow -> copy(
            dismissedThreads = event.dismissed.toSet(),
            unreadThreads = (unreadThreads - event.dismissed.toSet()) +
                listOfNotNull(event.unread?.takeIf { it != openThread }),
        )
        is RoomEvent.Ring, is RoomEvent.DocStale, RoomEvent.MeChanged, is RoomEvent.History, is RoomEvent.Reply, is RoomEvent.Presence, is RoomEvent.Alert, is RoomEvent.AgentsChanged, is RoomEvent.FollowingProjected, is RoomEvent.Typer -> this
    }

    /** The server says you saw [thread] up to its newest line here ([seen]). */
    fun sawAll(thread: String): Boolean {
        val newest = byId.values.filter { it.thread == thread }.maxOfOrNull { it.id } ?: return false
        return seen?.any { it.thread == thread && it.read >= newest && it.email.equals(me, ignoreCase = true) } == true
    }

    private inline fun change(id: Long, transform: (Message) -> Message): RoomState {
        val current = byId[id] ?: return this
        return copy(byId = byId + (id to transform(current)))
    }
}
