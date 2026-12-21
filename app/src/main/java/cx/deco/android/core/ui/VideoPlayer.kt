package cx.deco.android.core.ui

import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import cx.deco.android.R

/**
 * A video as web's `<video>` draws it (files.inline-video, rich-text.tweet-cards): [controls] = the platform's own
 * controls (play, pause, seek), nothing loads until a tap (`preload="none"`), the [poster] until then. [loop] (a GIF on
 * X): it plays at once, muted, over and over, without controls.
 */
@Composable
fun VideoPlayer(
    uri: Uri,
    modifier: Modifier = Modifier,
    poster: String? = null,
    ratio: Float? = null,
    loop: Boolean = false,
    /** Plays at once (the viewer, or a tap that already asked for it). */
    autoStart: Boolean = false,
) {
    var started by remember(uri) { mutableStateOf(loop || autoStart) }
    val shape = RoundedCornerShape(12.dp)
    val box = modifier.fillMaxWidth().heightIn(max = 384.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
        .then(if (ratio != null && ratio > 0f) Modifier.aspectRatio(ratio) else Modifier.aspectRatio(16f / 9f))
    Box(box.testTag("video"), contentAlignment = Alignment.Center) {
        if (!started) {
            if (poster != null) AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            val label = stringResource(R.string.files_play)
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).clickable(onClickLabel = label) { started = true }
                    .testTag("video.play"),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_files_play), contentDescription = label, tint = Color.White) }
        } else {
            AndroidView(
                factory = { context ->
                    VideoView(context).apply {
                        if (!loop) setMediaController(MediaController(context).also { it.setAnchorView(this) })
                        setOnPreparedListener { player: MediaPlayer ->
                            player.isLooping = loop
                            if (loop) player.setVolume(0f, 0f)
                            start()
                        }
                        setVideoURI(uri)
                    }
                },
                onRelease = { it.stopPlayback() },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
