package cx.deco.android.features.chat

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import kotlinx.coroutines.launch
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
fun FileChip(file: Message.File, actions: RowActions) {
    val room = LocalRichEnv.current.roomId
    when {
        file.type.startsWith("image/") -> AsyncImage(
            model = fileUrl(room, file.id),
            contentDescription = file.name,
            modifier = Modifier.widthIn(max = 260.dp).height(200.dp).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { actions.onFile(file) }.testTag(A11y.Chat.file(file.id)),
            contentScale = ContentScale.Crop,
        )
        file.type.startsWith("audio/") -> AudioChip(file, room)
        else -> FileCard(file) { actions.onFile(file) }
    }
}

@Composable
private fun FileCard(file: Message.File, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.widthIn(max = 300.dp).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(10.dp).testTag(A11y.Chat.file(file.id)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(painterResource(R.drawable.ic_chat_file), null, Modifier.size(22.dp))
        Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        trailing?.invoke() ?: Icon(painterResource(R.drawable.ic_chat_chevron), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** An audio file plays right there (chat.attachments). */
@Composable
private fun AudioChip(file: Message.File, room: String) {
    val context = LocalContext.current
    val api = LocalAppContainer.current.api
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    DisposableEffect(file.id) { onDispose { player?.release(); player = null } }
    val label = stringResource(if (playing) R.string.chat_audio_pause else R.string.chat_audio_play)
    FileCard(file, trailing = {
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            IconButton(onClick = {}, modifier = Modifier.size(28.dp).semantics { contentDescription = label }) {
                Icon(painterResource(if (playing) R.drawable.ic_chat_pause else R.drawable.ic_chat_play), null)
            }
        }
    }) {
        val current = player
        when {
            current != null && playing -> { current.pause(); playing = false }
            current != null -> { current.start(); playing = true }
            else -> scope.launch {
                loading = true
                runCatching {
                    val local = FileDownload.local(context, api, room, file.id, file.name)
                    MediaPlayer().apply {
                        setDataSource(local.absolutePath)
                        setOnCompletionListener { playing = false }
                        prepare()
                        start()
                    }
                }.onSuccess { player = it; playing = true }
                loading = false
            }
        }
    }
}

/** A room file's URL on the origin (Coil carries the Bearer). */
@Composable
fun fileUrl(room: String, file: String): String? = LocalChatOrigin.current?.let { ChatImages.file(it, room, file) }

/** An image full screen (chat.attachments); a tap closes it. */
@Composable
fun ImageViewer(room: String, file: Message.File, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
            AsyncImage(model = fileUrl(room, file.id), contentDescription = file.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}
