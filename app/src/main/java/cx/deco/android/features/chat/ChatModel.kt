package cx.deco.android.features.chat

import androidx.annotation.StringRes
import cx.deco.android.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.ComposerAsks
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Optimistic
import cx.deco.android.core.chat.MessageVersion
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.SentVia
import cx.deco.android.core.chat.SocketException
import cx.deco.android.core.chat.params
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.CancellationException
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.stripMarkdownForPreview
import java.util.UUID

/** What the chat needs from a room: its state and its commands. A [RoomSession] in the app, a fake in tests. */
interface ChatRoom {
    val roomId: String
    val state: StateFlow<RoomState>
    val thread: StateFlow<String>
    val loadingOlder: StateFlow<Boolean>
    val events: Flow<RoomEvent>
    fun open(thread: String)
    fun loadOlder()
    suspend fun send(text: String, thread: String, replyTo: Long?, clientId: String, files: List<String>)
    suspend fun command(method: String, params: JsonObject)
    /** Uploads a file to the room; its id rides on the next message. */
    suspend fun upload(bytes: ByteArray, name: String, type: String): Attachment
}

class SessionRoom(private val session: RoomSession, private val api: cx.deco.android.core.chat.ChatApi) : ChatRoom {
    override val roomId get() = session.roomId
    override val state get() = session.state
    override val thread get() = session.thread
    override val loadingOlder get() = session.loadingOlder
    override val events get() = session.events
    override fun open(thread: String) = session.open(thread)
    override fun loadOlder() = session.loadOlder()
    override suspend fun send(text: String, thread: String, replyTo: Long?, clientId: String, files: List<String>) =
        session.send(text, thread, replyTo, clientId, files)
    override suspend fun command(method: String, params: JsonObject) = session.command(method, params)
    override suspend fun upload(bytes: ByteArray, name: String, type: String) = api.upload(session.roomId, bytes, name, type)
}

/** Something the chat says for a moment (a toast) or under the composer; the UI picks the words. */
sealed interface ChatNotice {
    companion object {
        /**
         * [action] failed with no place on screen to say so (web snackbar/model.ts failureText): "too many", a known
         * refusal of the room's own sentence ([Refusals], no "Tentar de novo": trying again is refused again), else
         * "Não deu para <ação>." ([action]) with [retry] ([Warnings.text]).
         */
        fun failed(error: Throwable?, @StringRes action: Int, retry: (() -> Unit)? = null): Warn =
            Warnings.kind(error).let { kind -> Warn(kind, Warnings.text(error, action), retry?.takeIf { kind.canRetry }) }
    }

    data object TooLong : ChatNotice
    data object Copied : ChatNotice
    /** composer.limits (web model.ts composerError): "attachments-limit", "file-size:", "file-empty:",
     *  "attachments-pending", "reply-missing". */
    data object TooManyFiles : ChatNotice
    data class TooBig(val name: String) : ChatNotice
    data class FileEmpty(val name: String) : ChatNotice
    data object AttachmentsPending : ChatNotice
    data object ReplyMissing : ChatNotice
    data class Forwarded(val room: String) : ChatNotice
    data class CantOpen(val name: String) : ChatNotice
    data object NoDictation : ChatNotice
    /** composer.dictation: the microphone is blocked, or dictation stopped by itself; the draft stays. */
    data object MicBlocked : ChatNotice
    data object DictationStopped : ChatNotice
    /** Words already in the person's language (a file type the room does not take). */
    data class Said(val text: String) : ChatNotice
    /**
     * A failure: the room's snackbar, in the translator's words ([Warnings.text]); never the raw reason. [retry] =
     * "Tentar de novo", when the warning has one.
     */
    data class Warn(val warning: Warning, @param:StringRes val text: Int = warning.text, val retry: (() -> Unit)? = null) : ChatNotice
    /** A message delete or edit, or a thread delete, the room refused (chat#1446). */
    data class Refused(val why: MessageRefusal) : ChatNotice
}

/**
 * Why the room refused a message delete or edit, or a thread delete (chat#1446): a person deletes only their own
 * messages and their own agents' (stored with their email as author), and edits only their own. `/api/rpc` answers
 * FORBIDDEN (-32001) / NOT_FOUND (-32002); the room socket answers REFUSED with the reason, so both are read.
 */
enum class MessageRefusal {
    DeleteNotYours, EditNotYours, ThreadNotYours, Gone;

    companion object {
        private val NOT_YOURS = listOf("you can delete only", "only its author", "other people wrote in this thread")
        private val GONE = setOf("no such message in this room", "this message was deleted")

        fun of(method: String, code: Int?, reason: String): MessageRefusal? {
            val forbidden = code == -32001 || NOT_YOURS.any { reason.startsWith(it) }
            val missing = code == -32002 || reason in GONE
            return when {
                method == "msg.delete" && forbidden -> DeleteNotYours
                method == "msg.edit" && forbidden -> EditNotYours
                method == "epic.del" && forbidden -> ThreadNotYours
                (method == "msg.delete" || method == "msg.edit") && missing -> Gone
                else -> null
            }
        }
    }
}

/**
 * A failure said beside where it came from (ds-aviso "linha inline", warnings pass 2 rule 2): [text] ("Não enviada",
 * "Não deu para <ação>." or a known refusal's sentence) and, when trying again can help, [retry] ("Tentar de novo").
 */
data class InlineFailure(@param:StringRes val text: Int, val retry: (() -> Unit)? = null) {
    companion object {
        /** [error] of [action]: the translator's words ([Warnings.text]); no button for a known refusal or "too many". */
        fun of(error: Throwable?, @StringRes action: Int, retry: () -> Unit): InlineFailure =
            InlineFailure(Warnings.text(error, action), retry.takeIf { Warnings.kind(error) == Warning.Failed })
    }
}

/** The composer and everything the person is in the middle of, for one open room. iOS: the UI half of `RoomModel`. */
data class ChatUi(
    /** One draft per thread (composer.drafts), so switching threads keeps it. */
    val drafts: Map<String, String> = emptyMap(),
    /** composer.app-reference: excerpts an app put above the field, per thread (chips; sent before the text). */
    val quotes: Map<String, List<AppQuote>> = emptyMap(),
    val replyingTo: Long? = null,
    /** Your message being edited in the composer (chat.edit). */
    val editing: Long? = null,
    /** Files uploaded for the next message (composer.attachments). */
    val attachments: List<Attachment> = emptyList(),
    val uploading: Int = 0,
    /** An edit on its way (chat.edit); a new message never waits (chat.optimistic-send). */
    val sending: Boolean = false,
    /** forward.select */
    val selecting: Boolean = false,
    val selected: Set<Long> = emptySet(),
    /** A thread just made from a message, undoable for 5 s (chat.create-thread). */
    val madeThread: String? = null,
    /**
     * chat.optimistic-send (web composer/outbox.ts): your sends the room has not echoed yet, shown at once at the end
     * of their thread, dimmed. A failed one stays as "Não enviada" with Tentar de novo (the same client id: the room
     * never stores it twice) and Apagar. Only on this device.
     */
    val outbox: List<Outbox.Item> = emptyList(),
    /** Unused: what keeps the composer from sending (composer.limits) is said on the room's snackbar ([notice]). */
    val sendError: ChatNotice? = null,
    /** Said on the room's snackbar ([Warnings], one at a time). */
    val notice: ChatNotice? = null,
    /**
     * A card's button or a permission's answer on its way (ds-aviso, "linha inline"): "Enviando…" under its buttons,
     * which wait. By the message answered.
     */
    val answerSending: Set<Long> = emptySet(),
    /** "Pedir de novo" on its way, by the request it answers: its button waits (web MessageFooter `asking`). */
    val resuming: Set<Long> = emptySet(),
    /** One that did not go: "Não enviada · Tentar de novo" under its buttons, until it goes or is answered another way. */
    val answerFailed: Map<Long, InlineFailure> = emptyMap(),
    /** composer.agent-ask: an answer, a close or a rule of the card that did not go, under the card's options. */
    val askFailed: InlineFailure? = null,
    /** A message's earlier versions, once asked for (chat.history). */
    val history: Pair<Long, List<MessageVersion>>? = null,
    /** chat.typing-indicator: who types in this room now, by email (web root-room/typers.ts). */
    val typers: Map<String, Typing.Typer> = emptyMap(),
    /**
     * chat.attention-rows: the messages you just reacted to, before the room's `reactions` event says so: their purple
     * mention or orange wait goes at once (web optimisticReactions in answeredByReader). Taking the reaction back
     * drops it again.
     */
    val reactedNow: Set<Long> = emptySet(),
    /**
     * chat.optimistic-send for reactions (web optimisticReactions.ts): your taps on their way, drawn over the room's
     * copy (PendingReactions.apply) until its echo; a refusal rolls the chip back.
     */
    val pendingReactions: Map<PendingReactions.Key, PendingReactions.Pending> = emptyMap(),
    /** Chips whose toggle the room refused: they shake for [PendingReactions.SHAKE_MS] (web REACTION_SHAKE_MS). */
    val shaking: Set<PendingReactions.Key> = emptySet(),
    /**
     * composer.agent-ask (web Composer.svelte `sent`): your Claude's questions whose answer or close the room took; they
     * leave the composer at once, before the room's update confirms it.
     */
    val askSent: Set<Long> = emptySet(),
    /** composer.agent-ask "Outra coisa…" (web Composer.svelte `answering`): the question the composer's draft answers. */
    val answering: Long? = null,
    /** composer.agent-ask: an answer or a close on its way (the card's options and × wait). */
    val askBusy: Boolean = false,
    /**
     * composer.agent-ask with several questions (web ComposerAsk.svelte `answers`, `currentId`): the answers kept for
     * "Enviar tudo" by question id, and the tab on screen (a question's id, [ComposerAsks.REVIEW], null = the first).
     * Here, not in the card, so they stay while "Outra coisa…" hands the turn to the composer.
     */
    val askAnswers: Map<Long, String> = emptyMap(),
    val askAt: Long? = null,
) {
    /** The composer has the turn to answer [answering] (its reply is still that question). */
    val typingAnswer: Boolean get() = answering != null && replyingTo == answering

    /** The message as it goes: the app quotes of [thread], then its draft. */
    fun composed(thread: String) = ComposerInbox.composed(quotes[thread].orEmpty(), draft(thread))

    /** The thread a send of yours is on its way to: its rows stop asking for you (unansweredRows). */
    val sendingThread: String? get() = outbox.lastOrNull { !it.failed }?.thread

    fun draft(thread: String) = drafts[thread].orEmpty()
}

class ChatModel(
    val room: ChatRoom,
    scope: CoroutineScope? = null,
    /** inbox.send-to-top: a send moves its conversation to the top of the home's lists at once (MeRepository.sent). */
    private val onSent: (room: String, thread: String) -> Unit = { _, _ -> },
) : ViewModel() {
    private val scope: CoroutineScope = scope ?: viewModelScope
    private val _ui = MutableStateFlow(ChatUi(drafts = Drafts.of(room.roomId), outbox = OutboxStore.of(room.roomId)))
    val ui: StateFlow<ChatUi> = _ui.asStateFlow()

    val state get() = room.state
    val thread get() = room.thread

    init {
        // composer.app-reference: what an app of this room drops in the composer.
        this.scope.launch {
            ComposerInbox.drafts.collect { d -> if (d.roomId == room.roomId) compose(d.draft, d.thread) }
        }
        this.scope.launch {
            room.events.collect { event ->
                when (event) {
                    is RoomEvent.NewMessage -> {
                        settle(event.message)
                        typersAfter(event)
                    }
                    is RoomEvent.Typer -> typersAfter(event)
                    is RoomEvent.History -> _ui.update { it.copy(history = event.id to event.versions) }
                    else -> Unit
                }
            }
        }
        // chat.optimistic-send on disk (OutboxStore): each change of the outbox is kept, so a restart brings it back.
        this.scope.launch {
            _ui.map { it.outbox }.distinctUntilChanged().drop(1).collect { OutboxStore.save(room.roomId, it) }
        }
        // The room's copy of a reaction you tapped arrived: its pending tap goes (the copy draws the same).
        this.scope.launch {
            room.state.collect { state ->
                // An unsent message from before a restart that the room has after all: its copy takes its place.
                if (_ui.value.outbox.any { it.failed }) {
                    val echoed = state.byId.values.mapNotNullTo(HashSet()) { m -> m.clientId?.takeIf { m.author == state.me } }
                    _ui.update { it.copy(outbox = Outbox.unechoed(it.outbox, echoed)) }
                }
                if (_ui.value.pendingReactions.isNotEmpty()) {
                    _ui.update { it.copy(pendingReactions = PendingReactions.unconfirmed(it.pendingReactions, state::message, state.me)) }
                }
            }
        }
    }

    private fun currentThread() = room.thread.value

    // Typing (chat.typing-indicator)

    private var typersExpiry: kotlinx.coroutines.Job? = null

    private fun typersAfter(event: RoomEvent) {
        val now = System.currentTimeMillis()
        _ui.update { it.copy(typers = Typing.after(it.typers, event, now)) }
        // A lost typingEnd leaves nobody typing for more than TTL_MS: the line goes once the time is up.
        typersExpiry?.cancel()
        if (_ui.value.typers.isNotEmpty()) typersExpiry = scope.launch {
            delay(Typing.TTL_MS + 100)
            _ui.update { it.copy(typers = Typing.prune(it.typers, System.currentTimeMillis())) }
        }
    }

    /** The people typing in [thread] now, never you, by name: the line over the composer. */
    fun typingLine(thread: String = currentThread()): Typing.Line? {
        val state = room.state.value
        return Typing.line(Typing.typingIn(_ui.value.typers, thread, state.me, System.currentTimeMillis()).map(state::displayName))
    }

    /**
     * Where a typing.end goes once the chat's own scope is gone: onCleared runs after viewModelScope is cancelled, so a
     * launch there never runs and the others would show you typing for TTL_MS more (web sends it on leave too).
     */
    private val lastWords = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val typing = Typing.Sender(
        send = { method, thread ->
            (if (this.scope.isActive) this.scope else lastWords).launch {
                // Never stored, never shown when it fails: the others forget a start after TTL_MS anyway.
                try {
                    room.command(method, params { put("thread", thread) })
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
            }
        },
        now = System::currentTimeMillis,
        schedule = { ms, fn -> this.scope.launch { delay(ms); fn() } },
        cancel = { (it as kotlinx.coroutines.Job).cancel() },
    )

    /** The composer lost the focus: typing.end (web: on blur). */
    fun typingStopped() = typing.stop()

    override fun onCleared() {
        typing.stop()
        // The typing.end above is the last thing this chat sends: let it go, then nothing is left running.
        lastWords.launch { delay(Typing.TTL_MS); lastWords.cancel() }
        super.onCleared()
    }

    // Composer

    fun setDraft(text: String, thread: String = currentThread()) {
        _ui.update { it.copy(drafts = it.drafts + (thread to text), sendError = null) }
        Drafts.save(room.roomId, _ui.value.drafts)
        typing.edit(thread, text)
    }

    /** composer.app-reference: an app's text joins the draft (after a blank line) and its quotes become chips. Nothing is sent. */
    fun compose(draft: AppDraft, thread: String = currentThread()) {
        _ui.update { ui ->
            val quotes = draft.quotes.fold(ui.quotes[thread].orEmpty()) { acc, q ->
                if (acc.size >= ComposerInbox.MAX_QUOTES || acc.any { it.text == q.text }) acc else acc + q
            }
            val before = ui.draft(thread).trimEnd()
            val text = when {
                draft.text.isBlank() -> ui.draft(thread)
                before.isEmpty() -> draft.text
                else -> "$before\n\n${draft.text}"
            }
            ui.copy(quotes = ui.quotes + (thread to quotes), drafts = ui.drafts + (thread to text), sendError = null)
        }
        Drafts.save(room.roomId, _ui.value.drafts)
    }

    /** "Remover trecho". */
    fun removeQuote(index: Int, thread: String = currentThread()) =
        _ui.update { ui -> ui.copy(quotes = ui.quotes + (thread to ui.quotes[thread].orEmpty().filterIndexed { i, _ -> i != index })) }

    /** composer.drafts: "Descartar rascunho" on a draft whose thread is gone. */
    fun discardDraft(thread: String) {
        _ui.update { it.copy(drafts = it.drafts - thread) }
        Drafts.save(room.roomId, _ui.value.drafts)
    }

    fun reply(to: Long?) = _ui.update { it.copy(replyingTo = to, editing = if (to != null) null else it.editing) }

    fun dismissNotice() = _ui.update { it.copy(notice = null) }

    fun closeHistory() = _ui.update { it.copy(history = null) }

    val canSend: Boolean
        get() = _ui.value.let { ui ->
            // Uploads still going: the press says to wait (composer.limits "attachments-pending"), as on the web.
            !ui.sending &&
                (ui.composed(currentThread()).isNotBlank() || ((ui.attachments.isNotEmpty() || ui.uploading > 0) && ui.editing == null))
        }

    /** The name a long text goes up as ([send]'s `longFileName`, localized by the screen). */
    private var longFileName = ComposerLimits.LONG_MESSAGE_FILE

    /**
     * Sends the draft (chat.optimistic-send, web composer/outbox.ts): the message shows at once at the end of its
     * thread, dimmed, and the composer empties; the room's copy (the same client id) takes its place.
     *
     * composer.limits (web drafts.ts `submit`): it waits for uploads, refuses a reply to a message that is gone, and a
     * text over 4000 (counted flat) goes whole as a [longFileName] file with no text, instead of being refused. The
     * conversion happens on the way ([post]): a failed one is a message "Não enviada" like any other send.
     */
    fun send(longFileName: String = ComposerLimits.LONG_MESSAGE_FILE) {
        if (_ui.value.editing != null) return saveEdit()
        val thread = currentThread()
        typing.stop()
        val before = _ui.value
        val replyTo = before.replyingTo
        val reply = replyTo?.let { room.state.value.message(it) }
        // composer.agent-ask (web asks.ts askReplyText): a typed answer to your Claude's permission or plan is a deny.
        val text = ComposerAsks.askReplyText(room.state.value.me, reply, before.composed(thread))
        if (text.isEmpty() && before.attachments.isEmpty() && before.uploading == 0) return
        ComposerLimits.sendIssue(
            uploading = before.uploading,
            replyTo = replyTo,
            replyVisible = reply != null && !reply.deleted,
            files = before.attachments.size,
            text = text,
        )?.let { issue ->
            // A limit: the room's snackbar, 4 s (rule 4: never red text under the composer).
            _ui.update { it.copy(notice = issue) }
            return
        }
        this.longFileName = longFileName
        enqueue(thread, text, before.attachments)
    }

    private fun enqueue(thread: String, text: String, files: List<Attachment>) {
        val item = Outbox.Item(
            clientId = UUID.randomUUID().toString(),
            thread = thread,
            text = text,
            replyTo = _ui.value.replyingTo,
            files = files,
            ts = System.currentTimeMillis().toDouble(),
        )
        _ui.update {
            it.copy(
                outbox = Outbox.add(it.outbox, item),
                drafts = it.drafts - thread,
                quotes = it.quotes - thread,
                replyingTo = null,
                answering = null,
                attachments = emptyList(),
                sendError = null,
            )
        }
        Drafts.save(room.roomId, _ui.value.drafts)
        onSent(room.roomId, thread)
        post(item)
    }

    /**
     * "Tentar de novo" on a message that did not go: the same client id, so the room keeps one if the first landed. As a
     * send, it moves its thread to the top again (inbox.send-to-top: web retry re-sends through the outbox, `sending`).
     */
    fun retry(clientId: String) {
        val item = _ui.value.outbox.firstOrNull { it.clientId == clientId && it.failed } ?: return
        val again = item.copy(failed = false)
        _ui.update { it.copy(outbox = Outbox.replace(it.outbox, again)) }
        onSent(room.roomId, item.thread)
        post(again)
    }

    /** "Apagar" on a message that did not go: it leaves this device's outbox (nobody else ever saw it). */
    fun discard(clientId: String) = _ui.update { it.copy(outbox = it.outbox.filterNot { o -> o.clientId == clientId }) }

    private fun post(item: Outbox.Item) {
        scope.launch {
            var sending = item
            try {
                // A text over the limit goes up as a file first, then the message is that file (web drafts.ts `submit`).
                if (ComposerLimits.goesAsFile(sending.text)) {
                    val file = room.upload(sending.text.encodeToByteArray(), longFileName, ComposerLimits.LONG_MESSAGE_TYPE)
                    sending = sending.copy(text = "", files = sending.files + file)
                    _ui.update { it.copy(outbox = Outbox.replace(it.outbox, sending)) }
                }
                room.send(sending.text, sending.thread, sending.replyTo, sending.clientId, sending.files.map { it.id })
                // Confirmed: the room's copy is in, or on its way as a `msg` event (settle drops the row then).
                if (room.state.value.messages(sending.thread).any { it.clientId == sending.clientId }) drop(sending.clientId)
                else {
                    delay(CONFIRMED_GRACE_MS)
                    drop(sending.clientId)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // Offline, no answer, or the room refused it: the message stays in the conversation as "Não enviada"
                // with Tentar de novo (the same client id) and Apagar; the composer stays free. The reason: the log.
                Warnings.log("send", e)
                _ui.update { it.copy(outbox = Outbox.replace(it.outbox, sending.copy(failed = true))) }
            }
        }
    }

    private fun drop(clientId: String) = _ui.update { it.copy(outbox = it.outbox.filterNot { o -> o.clientId == clientId }) }

    /** The room's copy of a send of yours arrived: its outbox row goes (the copy takes its place). */
    private fun settle(message: Message) {
        val id = message.clientId ?: return
        if (_ui.value.outbox.any { it.clientId == id }) drop(id)
    }

    /**
     * Any room command; the change itself comes back as events. Returns true when accepted. A refusal of yours to
     * make shows why ([MessageRefusal]); anything else is the room's snackbar ([Warnings.actionOf] the method), with [retry] as
     * its "Tentar de novo" (null: no button).
     */
    suspend fun command(method: String, params: JsonObject, retry: (() -> Unit)? = { launchCommand(method, params) }): Boolean = try {
        room.command(method, params)
        true
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Warnings.log(method, e)
        val refused = (e as? SocketException.Refused)?.let { MessageRefusal.of(method, it.code, it.reason) }
        _ui.update { it.copy(notice = if (refused != null) ChatNotice.Refused(refused) else ChatNotice.failed(e, Warnings.actionOf(method), retry)) }
        false
    }

    fun launchCommand(method: String, params: JsonObject) {
        scope.launch { command(method, params) }
    }

    private var reactionSeq = 0L
    private val reactionLines = HashMap<PendingReactions.Key, PendingReactions.Line>()

    /**
     * Toggles your reaction (web optimisticReactions.toggle, system.unconfirmed): the chip's count and your highlight
     * change at once. One toggle is in flight per chip; taps meanwhile change what it is drawn as, and when it is answered
     * ok one more goes only if you changed your mind (the last click wins). Refused: the chip rolls back at once, shakes
     * for 600 ms and the toast says why. Ok or lost (no answer): it stays drawn until the room's `reactions` event
     * says the same, or [PendingReactions.CONFIRM_MS] as a backstop.
     */
    fun react(id: Long, emoji: String) {
        val state = room.state.value
        val me = state.me
        val message = state.message(id)
        if (me == null || message == null || id <= 0) return launchCommand("react", params { put("id", id); put("emoji", emoji) })
        val key = PendingReactions.Key(id, emoji)
        val want = PendingReactions.want(message, emoji, me, _ui.value.pendingReactions)
        val line = PendingReactions.tap(reactionLines, key, want)
        if (line == null) {
            // Coalesced: the toggle in flight is drawn as your last click.
            _ui.update { ui ->
                val p = ui.pendingReactions[key] ?: return@update ui
                ui.copy(
                    pendingReactions = ui.pendingReactions + (key to p.copy(want = want)),
                    reactedNow = if (want) ui.reactedNow + id else ui.reactedNow - id,
                )
            }
            return
        }
        toggle(key, line, id in _ui.value.reactedNow)
    }

    private fun toggle(key: PendingReactions.Key, line: PendingReactions.Line, wasReacted: Boolean) {
        val seq = ++reactionSeq
        line.inflight = seq
        val want = line.want
        _ui.update {
            it.copy(
                reactedNow = if (want) it.reactedNow + key.id else it.reactedNow - key.id,
                pendingReactions = it.pendingReactions + (key to PendingReactions.Pending(want, seq)),
            )
        }
        scope.launch {
            val error = try {
                room.command("react", params { put("id", key.id); put("emoji", key.emoji) })
                null
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                e
            }
            val outcome = Optimistic.classify(error)
            val again = PendingReactions.answered(reactionLines, key, line, outcome)
            val state = room.state.value
            _ui.update { ui ->
                val p = ui.pendingReactions[key]
                val confirmed = p != null && PendingReactions.confirmed(key, p, state::message, state.me)
                val settled = PendingReactions.settle(ui.pendingReactions, key, seq, outcome, confirmed)
                if (outcome != Optimistic.Outcome.Refused) return@update ui.copy(pendingReactions = settled)
                error?.let { Warnings.log("react", it) }
                ui.copy(
                    pendingReactions = settled,
                    reactedNow = if (wasReacted) ui.reactedNow + key.id else ui.reactedNow - key.id,
                    shaking = ui.shaking + key,
                    notice = ChatNotice.failed(error, R.string.fail_react) { react(key.id, key.emoji) },
                )
            }
            if (again) return@launch toggle(key, line, wasReacted)
            if (outcome == Optimistic.Outcome.Refused) {
                delay(PendingReactions.SHAKE_MS)
                _ui.update { it.copy(shaking = it.shaking - key) }
            } else {
                delay(PendingReactions.CONFIRM_MS)
                _ui.update { it.copy(pendingReactions = PendingReactions.expire(it.pendingReactions, key, seq)) }
            }
        }
    }

    fun open(thread: String) {
        if (thread == currentThread()) return
        typing.stop()
        _ui.update { it.copy(replyingTo = null, editing = null) }
        room.open(thread)
    }

    fun loadOlder() = room.loadOlder()

    // Message actions (chat.edit, chat.delete, chat.history, chat.create-thread)

    fun isMine(message: Message) = message.author == room.state.value.me && !message.isAgent

    /**
     * Delete: yours, and your own agents' messages (stored with your email as author), never another person's, owner
     * or not; not the message a thread started from (web Message.svelte `canDelete`, chat#1446).
     */
    fun canDelete(message: Message): Boolean {
        val state = room.state.value
        return state.me != null && message.author == state.me && !message.deleted && state.epics.none { it.fromMsg == message.id }
    }

    fun startEditing(message: Message) {
        val thread = currentThread()
        _ui.update { it.copy(editing = message.id, replyingTo = null, drafts = it.drafts + (thread to message.text)) }
    }

    fun cancelEditing() {
        val thread = currentThread()
        _ui.update { it.copy(editing = null, drafts = it.drafts - thread) }
        Drafts.save(room.roomId, _ui.value.drafts)
    }

    /** Saves the edit; the room answers with `msgEdit` and the line shows (editada). */
    fun saveEdit() {
        val id = _ui.value.editing ?: return
        val thread = currentThread()
        val text = _ui.value.draft(thread).trim()
        if (text.isEmpty()) return
        if (ComposerLimits.flatLength(text) > MAX_CHARS) {
            _ui.update { it.copy(notice = ChatNotice.TooLong) }
            return
        }
        scope.launch {
            _ui.update { it.copy(sending = true) }
            val ok = command("msg.edit", params { put("id", id); put("text", text) }, retry = { saveEdit() })
            _ui.update { if (ok) it.copy(editing = null, drafts = it.drafts - thread, sending = false) else it.copy(sending = false) }
            Drafts.save(room.roomId, _ui.value.drafts)
        }
    }

    fun delete(message: Message) = launchCommand("msg.delete", params { put("id", message.id) })

    fun askHistory(message: Message) = launchCommand("msg.history", params { put("id", message.id) })

    /** Makes a thread from the message and opens it at once; Desfazer for 5 s. */
    fun createThread(from: Message, fallbackTitle: String, id: String = "%08x".format(kotlin.random.Random.nextLong(0, 0xFFFFFFFFL))) {
        val title = stripMarkdownForPreview(from.text).take(60).ifEmpty { fallbackTitle }
        scope.launch {
            val ok = command("epic", params {
                put("title", title)
                put("from", from.id)
                put("id", id)
            }, retry = { createThread(from, fallbackTitle, id) })
            if (!ok) return@launch
            _ui.update { it.copy(madeThread = id) }
            open(id)
            delay(UNDO_MS)
            _ui.update { if (it.madeThread == id) it.copy(madeThread = null) else it }
        }
    }

    fun undoThread(main: String = MAIN_THREAD) {
        val id = _ui.value.madeThread ?: return
        _ui.update { it.copy(madeThread = null) }
        open(main)
        launchCommand("epic.del", params { put("id", id) })
    }

    // Interactive (chat-interactive.*)

    /** Only the agent's own human answers its question, and only once. */
    fun canAnswer(message: Message): Boolean {
        val options = Choices.of(message)
        return message.isAgent && message.author == room.state.value.me && answer(message) == null && options?.closed == null &&
            message.id !in _ui.value.answerSending
    }

    /** The person's reply to an ask: the first non-agent message by the agent's human replying to it. */
    fun answer(to: Message): Message? =
        room.state.value.byId.values.filter { it.replyTo == to.id && it.author == to.author && !it.isAgent }.minByOrNull { it.id }

    /** Picking an option fills the reply; the person still sends it. Multiple choice toggles options joined by " · ". */
    fun pick(option: String, on: Message) {
        val thread = currentThread()
        val draft = _ui.value.draft(thread)
        val text = if (Choices.of(on)?.multi == true && _ui.value.replyingTo == on.id && draft.isNotEmpty()) {
            val picked = draft.split(" · ").toMutableList()
            if (option in picked) picked.remove(option) else picked += option
            picked.joinToString(" · ")
        } else {
            option
        }
        _ui.update { it.copy(replyingTo = on.id, editing = null, drafts = it.drafts + (thread to text)) }
    }

    /** "Outro…": an answer of their own. */
    fun answerOther(on: Message) {
        val thread = currentThread()
        _ui.update { it.copy(replyingTo = on.id, editing = null, drafts = it.drafts - thread) }
    }

    /**
     * A permission answer or a card button: sent at once, as a reply. "Enviando…" under its buttons while it goes; one
     * that did not go says "Não enviada · Tentar de novo" there (ds-aviso, linha inline), whose Tentar de novo sends it
     * again with the same client id (the room keeps one).
     */
    fun answerNow(text: String, to: Message, clientId: String = UUID.randomUUID().toString()) {
        if (to.id in _ui.value.answerSending) return
        _ui.update { it.copy(answerSending = it.answerSending + to.id, answerFailed = it.answerFailed - to.id) }
        scope.launch {
            try {
                room.command("msg", params {
                    put("thread", to.thread)
                    put("text", text)
                    put("files", kotlinx.serialization.json.JsonArray(emptyList()))
                    put("reply_to", to.id)
                    put("client_id", clientId)
                    put("sent_via", SentVia.ANDROID)
                })
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Warnings.log("answer", e)
                val failed = InlineFailure.of(e, R.string.chat_not_sent) { answerNow(text, to, clientId) }
                _ui.update { it.copy(answerFailed = it.answerFailed + (to.id to failed)) }
            } finally {
                _ui.update { it.copy(answerSending = it.answerSending - to.id) }
            }
        }
    }

    /** One client id per "Pedir de novo" until the room takes it: a retry after an unclear failure is the same send. */
    private val resumeClientIds = HashMap<Long, String>()

    /**
     * "Pedir de novo" (web Message.svelte `askAgain`, deco.chat thread 3a2c316c): a reply to your [request] that mentions
     * the agent that stopped on it ([text] = "@<its full form> retoma isto?"). A reply to your own agent wakes it
     * (decocms/chat#969); the room's copy is a try, so the footer reads "está fazendo isso" ([Footers.resumed]). One at a
     * time per request; a failure is the room's snackbar with Tentar de novo (the same client id).
     */
    fun askAgain(request: Message, text: String) {
        if (request.id in _ui.value.resuming) return
        _ui.update { it.copy(resuming = it.resuming + request.id) }
        val clientId = resumeClientIds.getOrPut(request.id) { UUID.randomUUID().toString() }
        scope.launch {
            try {
                val sent = command("msg", params {
                    put("thread", request.thread)
                    put("text", text)
                    put("files", kotlinx.serialization.json.JsonArray(emptyList()))
                    put("reply_to", request.id)
                    put("client_id", clientId)
                    put("sent_via", SentVia.ANDROID)
                }, retry = { askAgain(request, text) })
                if (sent) resumeClientIds.remove(request.id)
            } finally {
                _ui.update { it.copy(resuming = it.resuming - request.id) }
            }
        }
    }

    // composer.agent-ask (web features/composer/ComposerAsk.svelte, Composer.svelte)

    /** One client id per question until the room takes its answer: a retry after an unclear failure is the same send. */
    private val askClientIds = HashMap<Long, String>()

    /** An answer picked in the card: sent at once as a reply to the question, in its thread (no confirmation, #718). */
    fun answerAsk(ask: Message, text: String) = answerAsks(listOf(ask to text))

    /**
     * "Enviar tudo" of several questions (web ComposerAsk.svelte `send`): each answer as a reply to its question, in
     * the order given (the thread's), one after the other; the first failure stops the rest, which stay in the card,
     * and the card says "Não enviada · Tentar de novo" under its options (its Tentar de novo sends the ones left).
     */
    fun answerAsks(list: List<Pair<Message, String>>) {
        val answers = list.filter { it.second.isNotBlank() }
        if (_ui.value.askBusy || answers.isEmpty()) return
        askRun(R.string.chat_not_sent, retry = { done -> answerAsks(answers.filter { it.first.id !in done }) }) {
            val done = mutableListOf<Long>()
            for ((ask, text) in answers) {
                try {
                    room.command("msg", params {
                        put("thread", ask.thread)
                        put("text", text)
                        put("files", kotlinx.serialization.json.JsonArray(emptyList()))
                        put("reply_to", ask.id)
                        put("client_id", askClientIds.getOrPut(ask.id) { UUID.randomUUID().toString() })
                        put("sent_via", SentVia.ANDROID)
                    })
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return@askRun done to e
                }
                done += ask.id
            }
            done to null
        }
    }

    /**
     * "Aprovar sempre para <host>" (web ComposerAsk.svelte `always`): the room keeps the rule (yours, for your agents in
     * this room, `approveRule.add`), then [approved] answers the question as Aprovar. A failure: "Não deu para criar a
     * regra." under the card's options, with Tentar de novo.
     */
    fun approveAlways(rule: ComposerAsks.Rule, approved: () -> Unit) {
        if (_ui.value.askBusy) return
        _ui.update { it.copy(askBusy = true, askFailed = null) }
        scope.launch {
            val error = try {
                room.command("approveRule.add", params {
                    put("tool", rule.tool)
                    if (rule.host != null) put("host", rule.host) else put("host", kotlinx.serialization.json.JsonNull)
                })
                null
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                e
            }
            error?.let { Warnings.log("approveRule.add", it) }
            _ui.update {
                it.copy(
                    askBusy = false,
                    askFailed = error?.let { e -> InlineFailure.of(e, R.string.fail_rule_add) { approveAlways(rule, approved) } },
                )
            }
            if (error == null) approved()
        }
    }

    /**
     * × (or Esc): closes the questions on screen without an answer (`ask.dismiss`): the room marks them closed
     * "dismissed", so they do not come back on reload or on another device; the thread says "Fechado sem resposta".
     */
    fun dismissAsks(ids: List<Long>) {
        if (_ui.value.askBusy || ids.isEmpty()) return
        askRun(R.string.fail_close_asks, retry = { done -> dismissAsks(ids - done.toSet()) }) {
            var error: Throwable? = null
            val done = ids.filter { id ->
                try {
                    room.command("ask.dismiss", params { put("id", id) })
                    true
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (error == null) error = e
                    false
                }
            }
            done to error
        }
    }

    /**
     * Runs an answer or a close of the card's questions; [run] says which ones went and the first failure. A failure is
     * said under the card's options ([failed]: "Não enviada", or the close's action), whose Tentar de novo is [retry]
     * of what went.
     */
    private fun askRun(@StringRes failed: Int, retry: (done: List<Long>) -> Unit, run: suspend () -> Pair<List<Long>, Throwable?>) {
        _ui.update { it.copy(askBusy = true, askFailed = null) }
        scope.launch {
            val (done, error) = try {
                run()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                emptyList<Long>() to e
            }
            done.forEach { askClientIds.remove(it) }
            error?.let { Warnings.log("ask", it) }
            _ui.update {
                it.copy(
                    askBusy = false,
                    askSent = it.askSent + done,
                    askAnswers = it.askAnswers - done.toSet(),
                    askAt = if (done.isEmpty()) it.askAt else null,
                    askFailed = error?.let { e -> InlineFailure.of(e, failed) { retry(done) } },
                )
            }
        }
    }

    /** The slider's tab: a question ([id]) or Revisar ([ComposerAsks.REVIEW]). */
    fun askGo(id: Long) = _ui.update { it.copy(askAt = id) }

    /** An answer in the slider: kept for "Enviar tudo"; the next question without one, else Revisar (web `advance`). */
    fun askKeep(open: List<Long>, id: Long, text: String) {
        if (_ui.value.askBusy || text.isBlank()) return
        _ui.update {
            val answers = it.askAnswers + (id to text)
            it.copy(askAnswers = answers, askAt = ComposerAsks.advance(open, answers.keys, id))
        }
    }

    /** "Outra coisa…": the composer takes the turn, its draft (kept) a reply to the question. */
    fun typeAskAnswer(ask: Message) = _ui.update { it.copy(replyingTo = ask.id, editing = null, answering = ask.id) }

    /** "voltar pro pedido" (or back): the card again; the draft's text stays. */
    fun backToAsk() = _ui.update { it.copy(replyingTo = if (it.typingAnswer) null else it.replyingTo, answering = null) }

    fun vote(poll: String, option: Int) = launchCommand("vote", params { put("id", poll); put("opt", option) })

    fun closePoll(poll: String) = launchCommand("poll.close", params { put("id", poll) })

    /** composer.poll-create */
    fun createPoll(question: String, options: List<String>, multi: Boolean) = launchCommand("poll.create", params {
        put("thread", currentThread())
        put("question", question.trim())
        put("options", kotlinx.serialization.json.JsonArray(options.map { kotlinx.serialization.json.JsonPrimitive(it.trim()) }.filter { it.content.isNotEmpty() }))
        put("multi", multi)
    })

    /**
     * A broadcast's "Marcar como feito" / "Ciente" (core/chat/Broadcast.kt): the thread done, as its recipient. False
     * when the room refused it (the notice says why).
     */
    suspend fun markBroadcastDone(thread: String = currentThread()): Boolean =
        command("epic.status", params { put("id", thread); put("status", "done"); put("via", "broadcast") })

    // Attachments (composer.attachments)

    /** Uploads one file now; it rides on the next message. At most 10, 10 MB each (audio 50 MB), not empty (composer.limits). */
    fun attach(bytes: ByteArray, name: String, type: String) {
        ComposerLimits.attachIssue(_ui.value.attachments.size, _ui.value.uploading)?.let { return notify(it) }
        ComposerLimits.fileNotice(name, bytes.size.toLong(), type)?.let { return notify(it) }
        _ui.update { it.copy(uploading = it.uploading + 1) }
        scope.launch {
            try {
                val file = room.upload(bytes, name, type)
                _ui.update { it.copy(attachments = it.attachments + file, uploading = it.uploading - 1) }
            } catch (e: Exception) {
                if (e !is CancellationException) Warnings.log("upload", e)
                _ui.update {
                    it.copy(
                        uploading = it.uploading - 1,
                        notice = if (e is CancellationException) it.notice else ChatNotice.failed(e, R.string.fail_attach) { attach(bytes, name, type) },
                    )
                }
                if (e is CancellationException) throw e
            }
        }
    }

    fun detach(id: String) = _ui.update { it.copy(attachments = it.attachments.filterNot { a -> a.id == id }) }

    /** Adds to the draft at its end (emoji, dictation). */
    fun append(text: String, thread: String = currentThread()) {
        val draft = _ui.value.draft(thread)
        setDraft(if (draft.isEmpty() || draft.endsWith(' ') || text.length <= 2) draft + text else "$draft $text", thread)
    }

    // Selection (forward.select, forward.copy)

    fun startSelecting(first: Long) = _ui.update { it.copy(selecting = true, selected = setOf(first)) }

    fun toggleSelected(id: Long) = _ui.update { it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id) }

    fun stopSelecting() = _ui.update { it.copy(selecting = false, selected = emptySet()) }

    fun notify(notice: ChatNotice) = _ui.update { it.copy(notice = notice) }

    /** The picked messages, oldest first. */
    fun selection(): List<Message> = room.state.value.messages(currentThread()).filter { it.id in _ui.value.selected }

    companion object {
        const val MAX_CHARS = 4000
        /** How long a confirmed send waits for its `msg` echo before its row goes anyway. */
        const val CONFIRMED_GRACE_MS = 5_000L
        const val UNDO_MS = 5_000L
    }
}
