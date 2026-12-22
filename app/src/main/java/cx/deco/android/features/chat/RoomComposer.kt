package cx.deco.android.features.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Box
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.RosterAgent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.IconSize
import cx.deco.android.features.files.RoomUploads
import kotlinx.coroutines.launch

/**
 * The room's composer with everything it does (web composer/ComposerForm): [Composer] with the @ and # list
 * ([MentionSuggestions], the room's members and its bots' roster), files and photos ([AttachButton], uploaded to the room
 * through [ChatModel.attach]), a poll ([poll]), app quotes, emoji and dictation. The room's chat ([ChatPane]) draws it
 * with its own [above] (asks, waits, drafts), and so does "Nova thread" ([cx.deco.android.features.home
 * .NewThreadLauncherSheet], decocms/chat#1572) on the picked room's own [ChatModel].
 */
@Composable
fun RoomComposer(
    model: ChatModel,
    ui: ChatUi,
    state: RoomState,
    thread: String,
    roomId: String,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    /** "Nova votação" in the + menu (null: none, as in a thread not made yet). */
    poll: Boolean = true,
    above: @Composable () -> Unit = {},
) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var showEmoji by remember { mutableStateOf(false) }
    var showPoll by remember { mutableStateOf(false) }
    val pickers = rememberPickers { uris, photos ->
        scope.launch {
            uris.forEachIndexed { i, uri ->
                // composer.attachments: the room's types and sizes (features/files RoomUploads), so a .md isn't sent as octet-stream.
                try {
                    val picked = RoomUploads.read(context, uri)
                    model.attach(picked.bytes, picked.name, picked.type)
                } catch (e: RoomUploads.Rejected.Size) {
                    model.notify(ChatNotice.TooBig(e.name))
                } catch (e: RoomUploads.Rejected.Type) {
                    model.notify(ChatNotice.Said(resources.getString(R.string.files_type_refused, e.name)))
                } catch (e: java.io.IOException) {
                    // The file could not be read here: "Não deu para anexar o arquivo.", the reason in the log.
                    Warnings.log("read ${if (photos) "photo" else "file"} ${i + 1}", e)
                    model.notify(ChatNotice.failed(e, R.string.fail_attach))
                }
            }
        }
    }
    // composer.dictation: live into the draft of the thread it started in; a thread switch ends it.
    val dictation = rememberDictationController(
        draft = { model.ui.value.draft(thread) },
        write = { model.setDraft(it, thread) },
        stopped = { model.notify(if (it == DictationStop.Blocked) ChatNotice.MicBlocked else ChatNotice.DictationStopped) },
        unavailable = { model.notify(ChatNotice.NoDictation) },
    )
    LaunchedEffect(thread) { dictation.stop() }
    BackHandler(enabled = dictation.listening) { dictation.stop() }
    // chat.channel-bots: the room's roster (its bots by their @handle) for the @ list, from the room's one agents read.
    val roster by produceState(emptyList<RosterAgent>(), roomId) {
        value = runCatching { container.api.roomRoster(roomId) }.getOrDefault(emptyList())
    }
    val origin = container.api.origin.toString().trimEnd('/')
    val emojiLabel = stringResource(R.string.chat_emoji)
    val dictateLabel = stringResource(R.string.chat_dictate)
    // composer.dictation: Esc stops it, as on the web.
    Box(
        modifier.onPreviewKeyEvent { e ->
            if (dictation.listening && e.key == Key.Escape && e.type == KeyEventType.KeyDown) {
                dictation.stop()
                true
            } else {
                false
            }
        },
    ) {
        Composer(
            model, ui, state, thread, focus,
            listening = dictation.listening,
            placeholder = placeholder,
            slots = ComposerSlots(
                above = {
                    above()
                    if (dictation.listening) Listening(onDiscard = dictation::discard)
                    MentionSuggestions(model, state, ui.draft(thread), origin, roomId, roster)
                    // composer.mark-done is gone, as on the web (ComposerAsk.svelte has no done mode, decocms/chat#954):
                    // a thread is closed from its menu / status ("Marcar como feita").
                    AttachmentCards(ui) { model.detach(it) }
                    QuoteChips(ui.quotes[thread].orEmpty()) { model.removeQuote(it) }
                },
                leading = { AttachButton(onPhotos = pickers.photos, onFiles = pickers.files, onPoll = if (poll) ({ showPoll = true }) else null) },
                trailing = {
                    RoundControl(
                        onClick = { showEmoji = true },
                        label = emojiLabel,
                        modifier = Modifier.testTag(A11y.Chat.EMOJI),
                    ) { Icon(painterResource(R.drawable.ic_chat_emoji), null, Modifier.size(IconSize.sm), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                },
                dictate = {
                    val stopLabel = stringResource(R.string.chat_dictate_stop)
                    RoundControl(
                        onClick = dictation::toggle,
                        label = if (dictation.listening) stopLabel else dictateLabel,
                        modifier = Modifier.testTag(A11y.Chat.DICTATE),
                        background = if (dictation.listening) MaterialTheme.colorScheme.error else Color.Transparent,
                    ) {
                        if (dictation.listening) {
                            Icon(painterResource(R.drawable.ic_chat_stop), null, Modifier.size(IconSize.sm), tint = Color.White)
                        } else {
                            Icon(painterResource(R.drawable.ic_chat_mic), null, Modifier.size(IconSize.sm), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
            ),
        )
    }
    if (showEmoji) EmojiPicker(onPick = { model.append(it) }, onDismiss = { showEmoji = false })
    if (showPoll) PollCreateSheet(onPost = { q, options, multi -> model.createPoll(q, options, multi) }, onDismiss = { showPoll = false })
}
