package cx.deco.android.features.call

import android.content.Intent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import cx.deco.android.R
import cx.deco.android.designsystem.rememberReducedMotion

private val Chip = Color(0xFF1E1E1E)
private val Foreground = Color(0xFFF2F2F2)
private val MutedForeground = Color(0xFFA0A0A0)
private val Button = Color(0xFF2C2C2C)

/**
 * The hold music in the call's stage while I am alone (web HoldMusicCard.svelte): deco.records' spinning disc with the
 * song's cover as its label, the song (a tap opens it on deco.records), level bars, and next / off. Before the first
 * song: "Só você na call". Off: "Música de espera desligada" with "Ligar a música". [compact]: the phone's short
 * stage, one line, no artist.
 */
@Composable
fun HoldMusicCard(music: HoldMusic, compact: Boolean) {
    val view by music.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val song = view.song
    if (view.off) {
        Row(
            Modifier.clip(CircleShape).background(Chip).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp).testTag("call.holdMusic.off"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(R.drawable.ic_call_music), null, Modifier.size(14.dp), tint = MutedForeground)
            Text(stringResource(R.string.call_hold_music_off), style = MaterialTheme.typography.labelMedium, color = MutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = music::toggle, modifier = Modifier.height(28.dp).testTag("call.holdMusic.on")) {
                Text(stringResource(R.string.call_hold_music_turn_on), color = Foreground, style = MaterialTheme.typography.labelMedium)
            }
        }
        return
    }
    if (song == null && !view.waiting) return
    val blocked = song != null && !view.playing && !view.waiting
    val still = rememberReducedMotion()
    val spin = rememberInfiniteTransition(label = "disc")
    val turn by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(4_000, easing = LinearEasing)), label = "turn")
    Row(
        Modifier.widthIn(max = 420.dp).clip(CircleShape).background(Chip).padding(6.dp)
            .testTag("call.holdMusic." + if (view.playing) "playing" else if (blocked) "blocked" else "waiting"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val disc = if (compact) 40.dp else 48.dp
        Box(
            Modifier.size(disc).rotate(if (view.playing && !still) turn else 0f).clip(CircleShape).background(Color(0xFF0A0A0A)),
            contentAlignment = Alignment.Center,
        ) {
            if (song != null && !view.waiting) {
                AsyncImage(HoldMusic.songCover(song), null, Modifier.size(disc * 0.46f).clip(CircleShape), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.size(disc * 0.46f).clip(CircleShape).background(Button), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_call_music), null, Modifier.size(10.dp), tint = MutedForeground)
                }
            }
            Box(Modifier.size(4.dp).clip(CircleShape).background(Chip))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (song != null && !view.waiting) {
                Text(
                    song.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = Foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClickLabel = stringResource(R.string.call_hold_music_listen)) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, HoldMusic.songLink(song).toUri())) }
                    }.testTag("call.holdMusic.title"),
                )
                if (!compact) Text("deco.records · ${song.artist}", style = MaterialTheme.typography.labelMedium, color = MutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(stringResource(R.string.call_hold_music_alone), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = Foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!compact) Text(stringResource(R.string.call_hold_music_soon), style = MaterialTheme.typography.labelMedium, color = MutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (view.playing) Bars(still)
        when {
            blocked -> IconButton(onClick = music::play, modifier = Modifier.size(32.dp).testTag("call.holdMusic.play")) {
                Icon(painterResource(R.drawable.ic_chat_play), stringResource(R.string.call_hold_music_play), Modifier.size(16.dp), tint = MutedForeground)
            }
            view.playing -> IconButton(onClick = music::skip, modifier = Modifier.size(32.dp).testTag("call.holdMusic.skip")) {
                Icon(painterResource(R.drawable.ic_call_skip), stringResource(R.string.call_hold_music_next), Modifier.size(16.dp), tint = MutedForeground)
            }
        }
        IconButton(onClick = music::toggle, modifier = Modifier.size(32.dp).testTag("call.holdMusic.offButton")) {
            Icon(painterResource(R.drawable.ic_call_volume_off), stringResource(R.string.call_hold_music_turn_off), Modifier.size(16.dp), tint = MutedForeground)
        }
    }
}

/** Four level bars that bounce while the song plays (web `vb-eq`); still with reduced motion. */
@Composable
private fun Bars(still: Boolean) {
    val bounce = rememberInfiniteTransition(label = "eq")
    Row(Modifier.height(16.dp).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        listOf(100, 500, 300, 700).forEach { delay ->
            val scale by bounce.animateFloat(
                0.3f, 1f,
                infiniteRepeatable(tween(450, delayMillis = 0, easing = LinearEasing), RepeatMode.Reverse, initialStartOffset = androidx.compose.animation.core.StartOffset(delay)),
                label = "bar",
            )
            Box(
                Modifier.width(3.dp).fillMaxHeight().graphicsLayer {
                    scaleY = if (still) 0.5f else scale
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                }.clip(RoundedCornerShape(2.dp)).background(Foreground),
            )
        }
    }
}
