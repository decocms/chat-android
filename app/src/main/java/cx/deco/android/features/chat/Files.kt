package cx.deco.android.features.chat

import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.mutableStateOf
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.IconSize
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.font.FontWeight
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.TouchSize
import cx.deco.android.designsystem.RoomColors
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.Message
import cx.deco.android.core.ui.ChatImages
import cx.deco.android.core.ui.LocalChatOrigin
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File


/** A room file downloaded once to the cache, named after it (the viewer, audio). iOS: `FileDownload`. */
object FileDownload {
    suspend fun local(context: Context, api: ChatApi, room: String, id: String, name: String): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "files/$id").apply { mkdirs() }
        val file = File(dir, name.ifBlank { id }.replace('/', '_'))
        if (!file.exists() || file.length() == 0L) file.writeBytes(api.file(room, id))
        file
    }

    /** Opens a downloaded file in the app that shows its type (PDF, video, text…). */
    fun view(context: Context, file: File, type: String): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type.ifBlank { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}

/** A file under a message (chat.attachments): images as a preview, audio with a player, the rest as a card. */
@Composable
fun FileChip(file: Message.File, actions: RowActions, interactive: Boolean = true) {
    val room = LocalRichEnv.current.roomId
    when {
        file.type.startsWith("image/") -> AsyncImage(
            model = fileUrl(room, file.id),
            contentDescription = file.name,
            // room-shell.phone-layout: 220–320 wide, up to 260 tall, corner 10, a hairline border.
            modifier = Modifier.widthIn(min = RoomLayout.imageMin, max = RoomLayout.imageMax).heightIn(max = RoomLayout.imageMaxHeight)
                .clip(Radius.controlShape)
                .border(1.dp, MaterialTheme.colorScheme.outline, Radius.controlShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(enabled = interactive) { actions.onFile(file) }.testTag(A11y.Chat.file(file.id)),
            contentScale = ContentScale.Crop,
        )
        file.type.startsWith("audio/") -> AudioChip(file, room, interactive)
        file.type.startsWith("video/") -> VideoChip(file, room, actions, interactive)
        else -> FileCard(file, enabled = interactive) { actions.onFile(file) }
    }
}

/**
 * files.inline-video (web Attachments.svelte `data-message-video`): a video plays right in the chat, up to 420 wide and
 * 320 tall, with the platform's controls; its name and size under it open it in the viewer. The bytes come with the
 * person's session (downloaded to the cache on the first tap, as an audio file).
 */
@Composable
private fun VideoChip(file: Message.File, room: String, actions: RowActions, interactive: Boolean) {
    val context = LocalContext.current
    val api = LocalAppContainer.current.api
    val scope = rememberCoroutineScope()
    var local by remember(file.id) { mutableStateOf<java.io.File?>(null) }
    var loading by remember(file.id) { mutableStateOf(false) }
    Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        val ready = local
        if (ready != null) {
            cx.deco.android.core.ui.VideoPlayer(android.net.Uri.fromFile(ready), Modifier.heightIn(max = 320.dp), autoStart = true)
        } else {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(Radius.controlShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, Radius.controlShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(enabled = interactive && !loading) {
                        loading = true
                        scope.launch {
                            local = runCatching { FileDownload.local(context, api, room, file.id, file.name) }.getOrNull()
                            loading = false
                        }
                    }
                    .testTag(A11y.Chat.file(file.id) + ".video"),
                contentAlignment = Alignment.Center,
            ) {
                if (loading) CircularProgressIndicator(Modifier.size(IconSize.md), strokeWidth = 2.dp)
                else Icon(painterResource(R.drawable.ic_chat_play), stringResource(R.string.chat_audio_play), Modifier.size(IconSize.lg))
            }
        }
        Text(
            file.name + (file.size?.let { cx.deco.android.features.files.FilesModel.size(it) }?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
            modifier = Modifier.clickable(enabled = interactive) { actions.onFile(file) }.testTag(A11y.Chat.file(file.id)),
        )
    }
}

/**
 * The web's AttachmentCard (room-shell.phone-layout): up to 448 wide, corner 18, a flat gray, 6 inside; the kind's
 * icon on a 40 tile (corner 10), the name (15) over its kind (14, gray).
 */
@Composable
private fun FileCard(
    file: Message.File,
    detail: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val dark = MaterialTheme.colorScheme.background.let { 0.2126f * it.red + 0.7152f * it.green + 0.0722f * it.blue } < 0.5f
    val shape = RoundedCornerShape(RoomLayout.fileCorner)
    Row(
        Modifier.widthIn(max = RoomLayout.fileMax).fillMaxWidth().clip(shape).background(RoomColors.card(dark))
            .clickable(enabled = enabled, onClick = onClick).padding(Spacing.sm).padding(end = Spacing.xs).testTag(A11y.Chat.file(file.id)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Row(
            Modifier.weight(1f).padding(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Box(
                Modifier.size(AvatarSize.message).background(RoomColors.input(dark), Radius.controlShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_chat_file), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f)) {
                Text(file.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    detail ?: kindOf(file),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        trailing?.invoke()
    }
}

/** The card's gray line: the file's extension ("PDF"), else its type. */
private fun kindOf(file: Message.File): String =
    file.name.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 5 }?.uppercase()
        ?: file.type.substringAfter('/').uppercase()

/**
 * An audio file plays right there (chat.attachments; web `<audio controls>`, iOS's ▶): ▶ or a tap on the card plays
 * it, ❚❚ pauses; while it plays the gray line shows where it is ("0:12 / 1:05"). [AudioPlayback] holds the rules.
 */
@Composable
private fun AudioChip(file: Message.File, room: String, interactive: Boolean) {
    val context = LocalContext.current
    val api = LocalAppContainer.current.api
    val scope = rememberCoroutineScope()
    val playback = remember(file.id) {
        AudioPlayback(scope) { MediaPlayerAudio.open(FileDownload.local(context, api, room, file.id, file.name)) }
    }
    DisposableEffect(playback) { onDispose { playback.release() } }
    LaunchedEffect(playback, interactive) { playback.setAvailable(interactive) }
    val phase = playback.phase
    var position by remember(file.id) { mutableIntStateOf(0) }
    LaunchedEffect(playback, phase) {
        // Where it is, four times a second while it plays (and once when it stops).
        do {
            position = playback.position
            if (phase == AudioPlayback.Phase.Playing) delay(250)
        } while (phase == AudioPlayback.Phase.Playing)
    }
    val playing = phase == AudioPlayback.Phase.Playing
    val label = stringResource(if (playing) R.string.chat_audio_pause else R.string.chat_audio_play)
    val duration = playback.duration
    val progress = if (phase == AudioPlayback.Phase.Playing || phase == AudioPlayback.Phase.Paused) {
        if (duration > 0) "${AudioPlayback.clock(position)} / ${AudioPlayback.clock(duration)}" else AudioPlayback.clock(position)
    } else {
        null
    }
    FileCard(file, detail = progress, enabled = interactive, trailing = {
        Box(Modifier.size(TouchSize.min), contentAlignment = Alignment.Center) {
            if (phase == AudioPlayback.Phase.Loading) {
                CircularProgressIndicator(Modifier.size(IconSize.md), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = playback::toggle, enabled = interactive, modifier = Modifier.semantics { contentDescription = label }.testTag(A11y.Chat.audio(file.id))) {
                    Icon(painterResource(if (playing) R.drawable.ic_chat_pause else R.drawable.ic_chat_play), null)
                }
            }
        }
    }, onClick = playback::toggle)
}

/** A room file's URL on the origin (Coil carries the Bearer). */
@Composable
fun fileUrl(room: String, file: String): String? = LocalChatOrigin.current?.let { ChatImages.file(it, room, file) }
