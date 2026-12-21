package cx.deco.android.features.linkpreview

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.TweetResult
import cx.deco.android.core.ui.VideoPlayer
import java.text.DateFormat
import java.util.Date

/**
 * The card of a post on X under a message that links to it (web link-preview/TweetCard.svelte): the author, the text
 * and the media; "Abrir no X". Nothing shows until the post arrives, and nothing when X has no visible post: the link in
 * the message stays.
 */
@Composable
fun TweetCard(id: String, modifier: Modifier = Modifier) {
    val api = LocalAppContainer.current.api
    val tweet by produceState<TweetResult?>(null, id) { value = api.tweets.get(id) }
    val post = tweet ?: return
    val uri = LocalUriHandler.current
    val photos = post.media.filter { it.kind == "photo" }
    val clip = post.media.firstOrNull { it.kind != "photo" }
    Column(
        modifier.padding(top = 8.dp).widthIn(max = 448.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer).padding(12.dp).testTag("tweet.$id"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (post.author.avatar.isNotEmpty()) {
                AsyncImage(model = post.author.avatar, contentDescription = null, modifier = Modifier.size(32.dp).clip(CircleShape))
            }
            Column(Modifier.weight(1f)) {
                Text(post.author.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val date = if (post.ts > 0) " · " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(post.ts.toLong())) else ""
                Text("@${post.author.handle}$date", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { runCatching { uri.openUri(post.url) } }, modifier = Modifier.testTag("tweet.$id.open")) {
                Icon(painterResource(R.drawable.ic_chat_link), contentDescription = stringResource(R.string.chat_tweet_open), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            }
        }
        if (post.text.isNotEmpty()) Text(post.text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal))
        if (clip != null) {
            VideoPlayer(
                Uri.parse(clip.url),
                poster = clip.poster,
                ratio = if (clip.width > 0 && clip.height > 0) (clip.width / clip.height).toFloat() else null,
                loop = clip.kind == "gif",
            )
        } else if (photos.isNotEmpty()) {
            val many = photos.size > 1
            photos.chunked(if (many) 2 else 1).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { photo ->
                        AsyncImage(
                            model = photo.url,
                            contentDescription = null,
                            contentScale = if (many) ContentScale.Crop else ContentScale.Fit,
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                .then(if (many) Modifier.aspectRatio(1f) else Modifier.heightIn(max = 384.dp)),
                        )
                    }
                    if (row.size == 1 && many) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
