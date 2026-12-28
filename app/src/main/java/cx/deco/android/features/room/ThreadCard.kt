package cx.deco.android.features.room

import cx.deco.android.designsystem.Elevation
import cx.deco.android.designsystem.decoShadow
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.IconSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MenuDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import cx.deco.android.core.ui.Spacing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import coil3.compose.AsyncImage
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.core.chat.Broadcast
import cx.deco.android.core.chat.Epic
import cx.deco.android.features.chat.broadcastDoneLabel
import cx.deco.android.features.chat.broadcastThreadLine
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoTag
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import cx.deco.android.core.chat.ThreadFile
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.ChatImages
import cx.deco.android.core.ui.LocalChatOrigin
import cx.deco.android.core.ui.ONLINE
import cx.deco.android.core.ui.RelativeTime

/** What a thread card says (room-sidebar.thread-cards): pure, for the timeline and tests. */
data class ThreadCardInfo(
    val epic: Epic,
    val replies: Int,
    val lastTs: Double?,
    val files: List<ThreadFile> = emptyList(),
    /** Your email: a broadcast's card says whether the button is yours. */
    val me: String? = null,
    /** room-sidebar.thread-card-news: "N novas" at the end of the title line; 0 = no pill ([ThreadCardNews]). */
    val news: Int = 0,
) {
    companion object {
        /** The thread made from [messageId], if any. */
        fun of(state: RoomState, messageId: Long): ThreadCardInfo? {
            val epic = state.epics.firstOrNull { it.fromMsg == messageId && !it.archived } ?: return null
            val loaded = state.messages(epic.id)
            return ThreadCardInfo(epic, state.counts[epic.id] ?: loaded.size, loaded.lastOrNull()?.ts, treeFiles(state, epic.id), state.me)
        }

        /**
         * The files of a thread and its sub-threads, one per name (the newest upload), with how
         * many versions of it were seen: the loaded messages, newest first, then the threads'
         * own `files` (web room-sidebar/model.ts treeFiles).
         */
        fun treeFiles(state: RoomState, epicId: String): List<ThreadFile> {
            val ids = mutableListOf(epicId)
            val children = state.epics.filter { it.parent != null }.groupBy({ it.parent!! }, { it.id })
            var i = 0
            while (i < ids.size && ids.size < 60) {
                children[ids[i]]?.forEach { if (it !in ids) ids += it }
                i++
            }
            class Seen(val file: ThreadFile, val ids: MutableSet<String>, var count: Int = 0)
            val names = LinkedHashMap<String, Seen>()
            val messages = state.byId.values.filter { it.thread in ids }.sortedByDescending { it.id }
            for (message in messages) {
                for (file in message.files) {
                    val seen = names[file.name]
                    if (seen != null) seen.ids += file.id else names[file.name] = Seen(ThreadFile(file.id, file.name, file.type), mutableSetOf(file.id))
                }
            }
            for (id in ids) {
                for (file in state.epics.firstOrNull { it.id == id }?.files.orEmpty()) {
                    val seen = names[file.name]
                    if (seen != null) seen.count = maxOf(seen.count, file.n, seen.ids.size)
                    else names[file.name] = Seen(file, mutableSetOf(file.id), file.n)
                }
            }
            return names.values.map { it.file.copy(n = maxOf(it.count, it.ids.size)) }
        }
    }
}

/**
 * The card's menu (web ThreadCards → ThreadMenu), on a long press: "Copiar link da thread", then "Não tenho interesse"
 * and "Deletar thread" (after a divider, in red) when web shows them; null items are not there. No status or Webhooks
 * item: web's card passes neither.
 */
class ThreadCardMenu(
    val onCopyLink: () -> Unit,
    val onDismiss: (() -> Unit)?,
    val onKill: (() -> Unit)?,
    /** "Renomear thread" (ThreadActions.canRename); null = not offered. */
    val onRename: (() -> Unit)? = null,
    /** The one read item ([ThreadMenuExtras]): [unread] read when the menu opens; null = none. */
    val onRead: ((read: Boolean) -> Unit)? = null,
    val unread: () -> Boolean = { false },
)

/**
 * The card under a message that became a thread: its title, "d/n tarefas",
 * replies and when the last one was, "✓ concluído" when done. A tap opens it.
 * For `features/chat`'s timeline: `ThreadCardInfo.of(state, message.id)?.let
 * { ThreadCard(it, onOpen = { session.open(it.epic.id) }) }`. iOS: MessageRow's thread card.
 */
@Composable
fun ThreadCard(
    info: ThreadCardInfo,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    onFile: ((ThreadFile) -> Unit)? = null,
    face: (@Composable () -> Unit)? = null,
    /** A broadcast's "Marcar como feito" / "Ciente" for its recipient (web #1449); false: the room refused it. */
    onBroadcastDone: (suspend () -> Boolean)? = null,
    menu: ThreadCardMenu? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Card(info, onOpen, face, onBroadcastDone, menu)
        // The thread's files as thumbnails (images) or chips; a tap opens the file.
        if (info.files.isNotEmpty()) ThreadFiles(info.files, onFile)
    }
}

private const val SHOWN_FILES = 6

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThreadFiles(files: List<ThreadFile>, onFile: ((ThreadFile) -> Unit)?) {
    val origin = LocalChatOrigin.current
    val room = LocalRoomSession.current?.roomId
    FlowRow(
        Modifier.widthIn(max = 420.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        files.take(SHOWN_FILES).forEach { file ->
            val image = file.type.startsWith("image/")
            Row(
                Modifier
                    .height(32.dp)
                    .clip(Radius.surfaceShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .then(if (onFile != null) Modifier.clickable { onFile(file) } else Modifier)
                    .padding(start = if (image) 2.dp else 10.dp, end = 10.dp)
                    .testTag(A11y.Room.threadCardFile(file.id)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (image && origin != null && room != null) {
                    AsyncImage(
                        ChatImages.file(origin, room, file.id),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(28.dp).clip(CircleShape),
                    )
                } else {
                    Icon(painterResource(if (image) R.drawable.ic_files_image else R.drawable.ic_files_doc), contentDescription = null, modifier = Modifier.size(IconSize.sm))
                }
                Text(file.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                if (file.n > 1) Text("v${file.n}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (files.size > SHOWN_FILES) {
            Text("+${files.size - SHOWN_FILES}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * room-shell.phone-layout: the whole width, corner 14, 12 inside, on the card's colour with a light shadow; the
 * owner's face (32), the title 14 (500) over "✓ concluído · 2/5 tarefas · 3 respostas · há 5 min" (12, gray), → 16.
 * A pending broadcast's card in its recipient's DM also carries "Marcar como feito" (or "Ciente") under its lines
 * (web ThreadCards, #1449): drawn done at once, back with the room's notice if the room refuses. The sender has none.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun Card(info: ThreadCardInfo, onOpen: () -> Unit, face: (@Composable () -> Unit)?, onBroadcastDone: (suspend () -> Boolean)?, menu: ThreadCardMenu?) {
    val epic = info.epic
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // Pressed here: done until the room's copy says so (or refuses, which brings the button back).
    var drawnDone by remember(epic.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val roomSays = Broadcast.card(epic, info.me)
    // The room's copy confirmed it: the drawing goes, so a thread opened again later shows its button again.
    LaunchedEffect(roomSays?.done) { if (roomSays?.done == true) drawnDone = false }
    val broadcast = roomSays?.let { if (drawnDone && !it.done) it.copy(done = true) else it }
    var menuOpen by remember(epic.id) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            // ds.elevation: web `shadow-edge` (its ring is the card's edge).
            .decoShadow(Elevation.Level.Edge, Radius.cardShape)
            .clip(Radius.cardShape)
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(onClick = onOpen, onLongClick = menu?.let { { menuOpen = true } })
                    .padding(Spacing.lg)
                    .testTag(A11y.Room.threadCard(epic.id)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                if (face != null) {
                    face()
                } else {
                    Icon(painterResource(R.drawable.ic_room_threads), contentDescription = null, modifier = Modifier.size(IconSize.sm), tint = muted)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.Top) {
                        Text(epic.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        // room-sidebar.thread-card-news: the DS badge (web `Badge` lime sm, `text-brand-lime-text`), only on
                        // a thread you follow with lines after your read point; it goes once you read the thread.
                        if (info.news > 0) {
                            DecoTag(
                                pluralStringResource(R.plurals.thread_card_news, info.news, info.news),
                                variant = DecoTag.Variant.Lime,
                                size = DecoTag.Size.Sm,
                                textColor = DecoColors.brandLimeText,
                                modifier = Modifier.padding(top = 1.dp).testTag(A11y.Room.threadCardNews(epic.id)),
                            )
                        }
                    }
                    // A broadcast's thread (in a DM, this card is the way into it): "Comunicado · prazo … · pendente" on a line
                    // of its own; its "concluído" and task count are that line's (web ThreadCards).
                    if (broadcast != null) {
                        Text(
                            broadcastThreadLine(broadcast),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal),
                            color = muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val done = stringResource(R.string.thread_card_done)
                    val parts = buildList {
                        if (epic.tasks.isNotEmpty() && broadcast == null) add(stringResource(R.string.room_tasks_count, epic.tasksDone, epic.tasks.size))
                        add(pluralStringResource(R.plurals.thread_card_replies, info.replies, info.replies))
                        info.lastTs?.let { add(RelativeTime.relative(it)) }
                    }
                    Text(
                        buildAnnotatedString {
                            if (epic.isDone && broadcast == null) {
                                withStyle(SpanStyle(color = ONLINE)) { append(done) }
                                append(" · ")
                            }
                            append(parts.joinToString(" · "))
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal),
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(painterResource(R.drawable.ic_arrow_forward), contentDescription = null, modifier = Modifier.size(IconSize.sm), tint = muted)
            }
            if (menu != null) {
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, modifier = Modifier.testTag(A11y.Room.threadCardMenu(epic.id))) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.thread_copy_link)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_room_link), contentDescription = null) },
                        onClick = { menuOpen = false; menu.onCopyLink() },
                    )
                    ThreadMenuExtras(
                        epic.id, menu.unread(), close = { menuOpen = false }, onRename = menu.onRename, onRead = menu.onRead,
                        renameTag = A11y.Room.threadCardRename(epic.id), readTag = A11y.Room.threadCardRead(epic.id),
                    )
                    menu.onDismiss?.let { dismiss ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.threads_inbox_dismiss)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_room_bell_off), contentDescription = null) },
                            onClick = { menuOpen = false; dismiss() },
                            modifier = Modifier.testTag(A11y.Room.threadCardDismiss(epic.id)),
                        )
                    }
                    menu.onKill?.let { kill ->
                        HorizontalDivider()
                        val danger = MaterialTheme.colorScheme.error
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.thread_kill)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_chat_delete), contentDescription = null) },
                            onClick = { menuOpen = false; kill() },
                            colors = MenuDefaults.itemColors(textColor = danger, leadingIconColor = danger),
                            modifier = Modifier.testTag(A11y.Room.threadCardKill(epic.id)),
                        )
                    }
                }
            }
        }
        // Beside the card's tap target, not in it, under the lines (after the face's 32 and the gap).
        if (broadcast != null && broadcast.mine && !broadcast.done && onBroadcastDone != null) {
            Button(
                onClick = {
                    drawnDone = true
                    scope.launch { if (!onBroadcastDone()) drawnDone = false }
                },
                modifier = Modifier
                    .padding(start = Spacing.lg + 32.dp + Spacing.lg, bottom = Spacing.lg)
                    .testTag(A11y.Chat.broadcastCardDone(epic.id)),
            ) { Text(broadcastDoneLabel(broadcast.mode)) }
        }
    }
}
