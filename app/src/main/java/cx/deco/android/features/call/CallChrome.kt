package cx.deco.android.features.call

import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.AvatarSize
import android.Manifest
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.Avatar

private val Green = Color(0xFF16A34A)
private val Red = Color(0xFFDF2225)

/**
 * The call around every screen (call.persist, call.ring): above them, the "Na call" strip while I am
 * in a call whose stage is not on screen (a tap goes back to it; the microphone and Sair da call on
 * it); over them, the card of a DM's call ringing me (Atender/Recusar). [onOpenRoom] opens a room
 * (the hub's [CallHub.stageRequest] tells it to show the stage).
 */
@Composable
fun CallChrome(onOpenRoom: (String) -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    if (!enabled) return content()
    val context = LocalContext.current
    val hub = remember { CallHub.of(context) }
    val live by hub.live.collectAsStateWithLifecycle()
    val shown by hub.stageShown.collectAsStateWithLifecycle()
    val ring by hub.ring.collectAsStateWithLifecycle()
    val call = live
    val open by hub.openRequest.collectAsStateWithLifecycle()
    LaunchedEffect(open) {
        val room = open ?: return@LaunchedEffect
        hub.openRequest.value = null
        onOpenRoom(room)
    }
    val strip = call != null && shown != call.room
    Column(Modifier.fillMaxSize()) {
        if (call != null && strip) {
            Strip(call, onOpen = {
                hub.stageRequest.value = call.room
                onOpenRoom(call.room)
            }, onHangUp = hub::leave)
        }
        Box(Modifier.weight(1f).fillMaxWidth().then(if (strip) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
            content()
            ring?.let { r ->
                if (call?.room != r.book) {
                    RingCard(r, hub, onAnswered = {
                        hub.stageRequest.value = r.book
                        onOpenRoom(r.book)
                    }, modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp))
                }
            }
        }
    }
}

@Composable
private fun Strip(call: LiveCall, onOpen: () -> Unit, onHangUp: () -> Unit) {
    val view by call.session.view.collectAsStateWithLifecycle()
    Row(
        Modifier
            .fillMaxWidth()
            .background(Green)
            .statusBarsPadding()
            .clickable(onClickLabel = stringResource(R.string.call_open_stage), onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp)
            .testTag(A11y.Call.STRIP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_call_phone), contentDescription = null, tint = Color.White, modifier = Modifier.size(IconSize.md))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.call_in_call), color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
            if (call.title.isNotEmpty()) Text(call.title, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = call.session::toggleMute, modifier = Modifier.testTag(A11y.Call.STRIP_MIC)) {
            Icon(
                painterResource(if (view.muted) R.drawable.ic_call_mic_off else R.drawable.ic_call_mic),
                contentDescription = stringResource(if (view.muted) R.string.call_unmute else R.string.call_mute),
                tint = Color.White,
            )
        }
        IconButton(onClick = onHangUp, modifier = Modifier.testTag(A11y.Call.STRIP_HANG_UP)) {
            Icon(painterResource(R.drawable.ic_call_end), contentDescription = stringResource(R.string.call_hang_up), tint = Color.White)
        }
    }
}

/** A DM's call ringing me: who, "Ligando…", Recusar and Atender, with the ringtone while it rings. */
@Composable
private fun RingCard(ring: IncomingRing, hub: CallHub, onAnswered: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val answer = {
        hub.join(ring.book, ring.name, isDm = true, thread = "main")
        onAnswered()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) answer() else onAnswered()
    }
    // The ring's sound: the phone's ringtone, looping until answered, declined or out of time.
    DisposableEffect(ring.book, ring.until) {
        val tone = runCatching {
            RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
                play()
            }
        }.getOrNull()
        onDispose { runCatching { tone?.stop() } }
    }
    Card(
        modifier.fillMaxWidth().testTag(A11y.Call.RING),
        shape = Radius.surfaceShape,
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(ring.from, ring.name, size = AvatarSize.row, photoVersion = ring.avatar)
            Column(Modifier.weight(1f)) {
                Text(ring.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.call_ringing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledIconButton(
                onClick = { hub.decline(ring.book) },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Red, contentColor = Color.White),
                modifier = Modifier.testTag(A11y.Call.RING_DECLINE),
            ) { Icon(painterResource(R.drawable.ic_call_end), contentDescription = stringResource(R.string.call_decline)) }
            FilledIconButton(
                onClick = { if (context.granted(Manifest.permission.RECORD_AUDIO)) answer() else permission.launch(Manifest.permission.RECORD_AUDIO) },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Green, contentColor = Color.White),
                modifier = Modifier.testTag(A11y.Call.RING_ANSWER),
            ) { Icon(painterResource(R.drawable.ic_call_phone), contentDescription = stringResource(R.string.call_answer)) }
        }
    }
}
