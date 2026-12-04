package cx.deco.android.features.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.messaging.model.CarMessage
import androidx.car.app.messaging.model.ConversationCallback
import androidx.car.app.messaging.model.ConversationItem
import androidx.car.app.model.Action
import androidx.car.app.model.CarText
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.core.app.Person
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import cx.deco.android.R
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.deco
import cx.deco.android.features.notifications.CarActions
import cx.deco.android.features.notifications.ConversationNotifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * car.app: the car's one screen, a list of [ConversationItem]s (templated messaging, Car API 7). Each is
 * a room's main thread or a thread with news ([CarConversations]); the host shows play, mark-as-read and a
 * voice reply on each, which go through car.notifications' path ([CarActions]: CarReplyWorker with
 * sent_via "android-auto", CarReadWorker). First on the list, "Novo prompt…": what you say goes where the ask router
 * sends it ([CarPromptWorker]).
 *
 * App lock (account.device-lock): Dex decided that the car may answer with the app locked, only to the
 * conversation it shows. So the per-conversation reply stays, and "Novo prompt…", whose room is not on
 * screen, is left out while the app is locked.
 *
 * Refreshes: on start, on every push and car reply ([CarRefresh]), on sign-in/out and lock changes, and
 * every [POLL_MS] while on screen (the phone may be locked, so /ws-me is not live); loads at most once per
 * [THROTTLE_MS], then [invalidate].
 */
class CarHomeScreen(carContext: CarContext) : Screen(carContext) {
    private val app = carContext.deco
    private val started = System.currentTimeMillis()
    private val pokes = Channel<Unit>(Channel.CONFLATED)

    private sealed interface State {
        data object Loading : State
        data object SignedOut : State
        data object Failed : State
        data class Ready(
            val threads: List<CarThread>,
            val prompt: Boolean,
            val structured: Boolean,
            /** You, the items' self ([CarAvatars.self]). */
            val self: CarAvatar? = null,
            /** Whose photo the app knows ([CarAvatars.photos]), for the senders' faces. */
            val photos: Map<String, Double> = emptyMap(),
        ) : State
    }

    @Volatile private var state: State = State.Loading

    /** The faces on the list (rooms, people, agents); photos load in [load], never in [onGetTemplate]. */
    private val faces = CarFaces(carContext, app.imageLoader, app.origin)

    /** A photo arrived in the last load: draw again even if nothing else changed. */
    @Volatile private var newFaces = false

    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { CarRefresh.pokes.collect { pokes.trySend(Unit) } }
                launch { app.auth.state.collect { pokes.trySend(Unit) } }
                launch { app.lock.locked.collect { pokes.trySend(Unit) } }
                launch {
                    while (true) {
                        delay(POLL_MS)
                        pokes.trySend(Unit)
                    }
                }
                for (poke in pokes) {
                    val next = load()
                    if (next != state || newFaces) {
                        newFaces = false
                        state = next
                        invalidate()
                    }
                    delay(THROTTLE_MS)
                }
            }
        }
    }

    private suspend fun load(): State {
        // A cold process: the session is still being read from the store (DecoApplication.onCreate).
        withTimeoutOrNull(10_000) { app.auth.state.first { it != AuthModel.State.Restoring } }
        return when (app.auth.state.value) {
            AuthModel.State.SignedIn -> try {
                loadSignedIn()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A failed refresh keeps what is on screen; only a first load shows the error.
                (state as? State.Ready) ?: State.Failed
            }
            AuthModel.State.Restoring -> State.Loading
            else -> State.SignedOut
        }
    }

    private suspend fun loadSignedIn(): State = coroutineScope {
        // A conversation read elsewhere (web, Mac) leaves the store before the list is built from it.
        app.me.load()?.let(app.alerts::forgetRead)
        val me = app.me.state.value.me ?: return@coroutineScope State.Failed
        val inbox = try { app.api.inbox() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        val stored = app.conversations.list()
        val labels = labels()
        val targets = CarConversations.targets(me, inbox, stored, labels)
        val names = CarConversations.names(me, inbox, stored)
        val pages = targets.map { t -> async { runCatching { app.api.messages(t.key.room, t.key.thread, CarConversations.PAGE) }.getOrNull() } }.awaitAll()
        val threads = targets.zip(pages).mapNotNull { (target, page) ->
            val lines = if (page != null) {
                CarConversations.lines(target, page.messages, me.email, names, labels)
            } else {
                stored.firstOrNull { it.key == target.key }?.let(CarConversations::lines).orEmpty()
            }
            CarConversations.thread(target, lines, labels)
        }
        val prompt = CarConversations.offersPrompt(app.prefs.lockEnabled, app.lock.locked.value, me.books.isNotEmpty())
        val self = CarAvatars.self(me)
        val photos = CarAvatars.photos(me)
        if (faces.load(threads.map { it.avatar } + threads.flatMap { t -> t.lines.map { CarAvatars.sender(it, photos) } } + self)) newFaces = true
        State.Ready(threads, prompt, structured = app.alerts.prefs.threadReads, self = self, photos = photos)
    }

    override fun onGetTemplate(): Template {
        val header = Header.Builder().setTitle(carContext.getString(R.string.car_app_title)).setStartHeaderAction(Action.APP_ICON).build()
        return when (val s = state) {
            State.Loading -> ListTemplate.Builder().setHeader(header).setLoading(true).build()
            State.SignedOut -> MessageTemplate.Builder(carContext.getString(R.string.car_sign_in)).setHeader(header).build()
            State.Failed -> MessageTemplate.Builder(carContext.getString(R.string.car_load_failed))
                .setHeader(header)
                .addAction(Action.Builder().setTitle(carContext.getString(R.string.car_retry)).setOnClickListener { pokes.trySend(Unit) }.build())
                .build()
            is State.Ready -> ready(header, s)
        }
    }

    private fun ready(header: Header, s: State.Ready): Template {
        if (s.threads.isEmpty() && !s.prompt) {
            return MessageTemplate.Builder(carContext.getString(R.string.car_empty)).setHeader(header).build()
        }
        val you = ConversationNotifications.self(carContext)
        val self = s.self?.let { you.toBuilder().setIcon(faces.icon(it, CarFaces.PERSON_PX)).build() } ?: you
        val list = ItemList.Builder()
        if (s.prompt) list.addItem(promptItem(self))
        s.threads.forEach { list.addItem(item(it, self, s.structured, s.photos)) }
        return ListTemplate.Builder().setHeader(header).setSingleList(list.build()).build()
    }

    private fun item(thread: CarThread, self: Person, structured: Boolean, photos: Map<String, Double>): ConversationItem {
        val messages = thread.lines.map { line ->
            val sender = if (line.self) {
                self
            } else {
                Person.Builder().setName(line.name).setKey(line.author).setBot(line.bot)
                    .setIcon(faces.icon(CarAvatars.sender(line, photos), CarFaces.PERSON_PX)).build()
            }
            CarMessage.Builder()
                .setSender(sender)
                .setBody(CarText.create(line.text))
                .setReceivedTimeEpochMillis(line.ts)
                .setRead(line.read)
                .build()
        }
        val callback = object : ConversationCallback {
            override fun onMarkAsRead() {
                CarActions.read(carContext, thread.key, structured, thread.upTo)
                markShownRead(thread.id)
            }

            override fun onTextReply(replyText: String) {
                val text = replyText.trim()
                if (text.isEmpty()) return
                // Only to this conversation (also with the app locked): its room and thread.
                CarActions.reply(carContext, thread.key, text, structured)
                CarToast.makeText(carContext, R.string.car_sending, CarToast.LENGTH_SHORT).show()
            }
        }
        return ConversationItem.Builder(thread.id, CarText.create(thread.title), self, messages, callback)
            .setGroupConversation(thread.group)
            // Without it the host draws every conversation with the self person's initial ("Y").
            .setIcon(faces.carIcon(thread.avatar))
            .build()
    }

    /** "Novo prompt…": one message from deco.chat saying what it does; the reply is the prompt. */
    private fun promptItem(self: Person): ConversationItem {
        val router = Person.Builder().setName(carContext.getString(R.string.car_app_title)).setKey(CarConversations.ROUTER_KEY).setBot(true)
            .setIcon(faces.icon(CarAvatars.AGENT, CarFaces.PERSON_PX)).build()
        val hint = CarMessage.Builder()
            .setSender(router)
            .setBody(CarText.create(carContext.getString(R.string.car_new_prompt_hint)))
            .setReceivedTimeEpochMillis(started)
            .setRead(true)
            .build()
        val callback = object : ConversationCallback {
            override fun onMarkAsRead() = Unit

            override fun onTextReply(replyText: String) {
                val text = replyText.trim()
                if (text.isEmpty()) return
                // The lock may have come on since the list was drawn: the prompt is not for a locked app.
                if (!CarConversations.offersPrompt(app.prefs.lockEnabled, app.lock.locked.value, rooms = true)) {
                    CarToast.makeText(carContext, R.string.car_locked, CarToast.LENGTH_LONG).show()
                    pokes.trySend(Unit)
                    return
                }
                CarPromptWorker.enqueue(carContext, text, app.alerts.prefs.accountEpoch)
                CarToast.makeText(carContext, R.string.car_routing, CarToast.LENGTH_LONG).show()
            }
        }
        return ConversationItem.Builder(CarConversations.NEW_PROMPT_ID, CarText.create(carContext.getString(R.string.car_new_prompt)), self, listOf(hint), callback)
            .setGroupConversation(false)
            .setIcon(faces.carIcon(CarAvatars.AGENT))
            .build()
    }

    /** Read at once on screen; the next load brings the server's view. */
    private fun markShownRead(id: String) {
        val s = state as? State.Ready ?: return
        state = s.copy(threads = s.threads.map { t -> if (t.id == id) t.copy(lines = t.lines.map { it.copy(read = true) }) else t })
        invalidate()
    }

    private fun labels() = CarLabels(
        you = carContext.getString(R.string.car_you),
        thread = carContext.getString(R.string.car_thread),
        file = carContext.getString(R.string.car_file),
        agent = carContext.getString(R.string.car_agent),
    )

    companion object {
        /** At most one load (and template) per this long, however many pushes arrive. */
        const val THROTTLE_MS = 2_000L

        /** A look while the list is on screen, for what came without a push. */
        const val POLL_MS = 60_000L
    }
}
