package cx.deco.android.features.call

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.TouchSize
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.IconSize
import android.Manifest
import android.app.Activity
import android.content.Context
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.Card
import androidx.compose.material3.CardDefaults
import cx.deco.android.designsystem.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.OutlinedTextField
import cx.deco.android.designsystem.RadioButton
import cx.deco.android.designsystem.Slider
import cx.deco.android.designsystem.Switch
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.CallPeer
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.Avatar
import cx.deco.android.designsystem.DecoSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The stage's colors: video apps are dark whatever the theme. */
private object StageColors {
    val background = Color(0xFF111111)
    val surface = Color(0xFF1E1E1E)
    val text = Color(0xFFF2F2F2)
    val muted = Color(0xFFA0A0A0)
    val speaking = Color(0xFF22C55E)
    val danger = Color(0xFFDF2225)
    val control = Color(0xFF2C2C2C)
    /** One calm solid color per person (web --vb-call-1…6). */
    val people = listOf(
        Color(0xFF2F4B7C), Color(0xFF5B4B8A), Color(0xFF2E6B4F),
        Color(0xFF7A5230), Color(0xFF7A3B4E), Color(0xFF2D6670),
    )
}

/** What the stage needs from the room besides the call: names, faces, recording. */
data class StageRoom(
    val roomId: String,
    val isDm: Boolean,
    val state: RoomState,
)

/**
 * The call's stage (call.stage, mic-camera, speaking, per-person, devices, noise, screen-share,
 * meet-fallback, recording): one tile per person (their camera, else their photo on their own
 * color), a tap puts one person in the spotlight, a shared screen takes the stage. The controls
 * at its foot: microphone, camera, screen, Mais opções, Sair da call. Port of decocms/chat
 * web/features/call/CallStage.svelte.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallStage(
    hub: CallHub,
    session: CallSession,
    room: StageRoom,
    modifier: Modifier = Modifier,
    fullscreen: Boolean = false,
    onFullscreen: ((Boolean) -> Unit)? = null,
    onPostMeet: (suspend (String) -> Unit)? = null,
) {
    val view by session.view.collectAsStateWithLifecycle()
    val me = room.state.me.orEmpty()
    val people = remember(view.peers, me) { CallPlan.people(view.peers, me) }
    val colors = remember(people) { CallPlan.colors(people.map { it.email }) }
    var focus by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var showMore by remember { mutableStateOf(false) }
    var showCamera by remember { mutableStateOf(false) }
    var cameraDenied by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val you = stringResource(R.string.call_you)

    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraDenied = !granted
        if (granted && session.previewCamera()) showCamera = true
    }
    val projection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) hub.share(result.data!!)
    }

    val tile = { peer: CallPeer ->
        TileModel(
            peer = peer,
            name = if (peer.email == me) you else room.state.displayName(peer.email),
            video = if (peer.email == me) view.ownCam else view.cams[peer.email],
            muted = if (peer.email == me) view.muted else peer.muted == true,
            sharing = CallPlan.SCREEN in peer.tracks,
            speaking = peer.email in view.speaking,
            silenced = peer.email in view.silenced,
            color = StageColors.people[colors[peer.email] ?: 0],
            avatar = room.state.avatars[peer.email],
            mine = peer.email == me,
            mirror = if (peer.email == me) hub.prefs.mirror && view.front else null,
        )
    }
    // The screen on the stage: the one chosen, else the first; mine only when I chose to look at it.
    val screen: Pair<String, CallVideo>? = when {
        view.watching == me && view.ownScreen != null -> me to view.ownScreen!!
        else -> view.screens.entries.firstOrNull { it.key == view.watching }?.toPair() ?: view.screens.entries.firstOrNull()?.toPair()
    }

    Column(modifier.background(StageColors.background).testTag(A11y.Call.STAGE)) {
        TopRow(view, room, people.size, screen != null, fullscreen, onFullscreen)
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Spacing.md)) {
            val focused = people.firstOrNull { it.email == focus }
            when {
                screen != null -> {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxWidth().clip(Radius.cardShape).background(Color.Black)) {
                            VideoView(screen.second, Modifier.fillMaxSize(), fit = true, mirror = false)
                            Label(stringResource(R.string.call_screen_of, if (screen.first == me) you else room.state.displayName(screen.first)), Modifier.align(Alignment.BottomStart).padding(Spacing.md))
                        }
                        Strip(people.map(tile), onTap = { m ->
                            // A tap on someone who shares shows their screen; on anyone else, nothing changes.
                            if (m.sharing) session.watch(m.peer.email)
                        }, onLong = { menuFor = it.peer.email.takeIf { e -> e != me } })
                    }
                }
                focused != null -> Column(Modifier.fillMaxSize()) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val w = minOf(maxWidth, maxHeight * 16f / 9f)
                        Tile(tile(focused), Modifier.width(w).aspectRatio(16f / 9f), onTap = { focus = null }, onLong = { menuFor = focused.email.takeIf { it != me } })
                    }
                    Strip(people.filter { it.email != focus }.map(tile), onTap = { focus = it.peer.email }, onLong = { menuFor = it.peer.email.takeIf { e -> e != me } })
                }
                else -> Grid(people.map(tile), onTap = { focus = it.peer.email }, onLong = { menuFor = it.peer.email.takeIf { e -> e != me } })
            }
        }
        // call.hold-music: alone in the call, deco.records plays for me until someone comes (web HoldMusicCard).
        if (view.phase == CallView.Phase.In && view.others == 0) {
            Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.md).padding(top = Spacing.sm), contentAlignment = Alignment.Center) {
                HoldMusicCard(hub.music, compact = !fullscreen)
            }
        }
        Notices(view, session, room, me, onPostMeet)
        Controls(
            view = view,
            onMic = session::toggleMute,
            onCamera = {
                when {
                    view.camera -> session.stopCamera()
                    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED ->
                        if (session.previewCamera()) showCamera = true
                    else -> cameraPermission.launch(Manifest.permission.CAMERA)
                }
            },
            onFlip = session::switchCamera,
            onShare = {
                if (view.sharing) session.stopShare() else {
                    val manager = context.getSystemService(MediaProjectionManager::class.java)
                    runCatching { projection.launch(manager.createScreenCaptureIntent()) }
                }
            },
            onMore = { showMore = true },
            onHangUp = hub::leave,
        )
    }

    if (cameraDenied) {
        LaunchedEffect(Unit) {
            delay(4_000)
            cameraDenied = false
        }
    }
    if (showCamera && view.preview != null) {
        CameraDialog(
            hub = hub,
            session = session,
            view = view,
            onConfirm = { showCamera = false; session.publishCamera() },
            onCancel = { showCamera = false; session.cancelCamera() },
        )
    }
    menuFor?.let { email ->
        DecoSheet(onDismiss = { menuFor = null }) {
            PersonMenu(email, room.state.displayName(email), session, view)
        }
    }
    if (showMore) {
        DecoSheet(onDismiss = { showMore = false }) {
            MoreOptions(hub, session, view, room)
        }
    }
}

private data class TileModel(
    val peer: CallPeer,
    val name: String,
    val video: CallVideo?,
    val muted: Boolean,
    val sharing: Boolean,
    val speaking: Boolean,
    val silenced: Boolean,
    val color: Color,
    val avatar: Double?,
    val mine: Boolean,
    /** My own camera: drawn as in a mirror when I chose so (the others always get it as it is). */
    val mirror: Boolean? = null,
)

@Composable
private fun TopRow(view: CallView, room: StageRoom, count: Int, screen: Boolean, fullscreen: Boolean, onFullscreen: ((Boolean) -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (count <= 1) stringResource(R.string.call_alone) else pluralStringResource(R.plurals.call_people, count, count),
            color = StageColors.muted,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.testTag(A11y.Call.PEOPLE),
        )
        if (CallPlan.recording(view.peers)) {
            Spacer(Modifier.width(Spacing.md))
            Row(
                Modifier.clip(Radius.pill).background(StageColors.danger.copy(alpha = 0.2f)).padding(horizontal = Spacing.md, vertical = Spacing.xxs).testTag(A11y.Call.RECORDING),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_call_record), contentDescription = null, tint = StageColors.danger, modifier = Modifier.size(IconSize.xs))
                Spacer(Modifier.width(Spacing.xs))
                Text(stringResource(R.string.call_recording), color = StageColors.text, style = MaterialTheme.typography.labelSmall)
            }
        }
        Spacer(Modifier.weight(1f))
        if (onFullscreen != null && (screen || fullscreen)) {
            IconButton(onClick = { onFullscreen(!fullscreen) }, modifier = Modifier.size(ControlSize.iconButton).testTag(A11y.Call.FULLSCREEN)) {
                Icon(
                    painterResource(if (fullscreen) R.drawable.ic_call_fullscreen_exit else R.drawable.ic_call_fullscreen),
                    contentDescription = stringResource(if (fullscreen) R.string.call_fullscreen_exit else R.string.call_fullscreen),
                    tint = StageColors.text,
                    modifier = Modifier.size(IconSize.md),
                )
            }
        }
    }
}

/** The grid: every tile 16:9, as many columns as give each the most room (layout.ts callGrid). */
@Composable
private fun Grid(tiles: List<TileModel>, onTap: (TileModel) -> Unit, onLong: (TileModel) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        val gap = with(density) { Spacing.md.toPx() }
        val grid = CallPlan.grid(tiles.size, w, h, gap)
        val tileW = minOf((w - gap * (grid.columns - 1)) / grid.columns, (h - gap * (grid.rows - 1)) / grid.rows * 16f / 9f)
        val width: Dp = with(density) { tileW.coerceAtLeast(1f).toDp() }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md), horizontalAlignment = Alignment.CenterHorizontally) {
            tiles.chunked(grid.columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    row.forEach { t -> Tile(t, Modifier.width(width).aspectRatio(16f / 9f), onTap = { onTap(t) }, onLong = { onLong(t) }) }
                }
            }
        }
    }
}

/** The people under a screen or a spotlight. */
@Composable
private fun Strip(tiles: List<TileModel>, onTap: (TileModel) -> Unit, onLong: (TileModel) -> Unit) {
    if (tiles.isEmpty()) return
    LazyRow(Modifier.fillMaxWidth().padding(top = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        uniqueItems(tiles, key = { it.peer.email }) { t ->
            Tile(t, Modifier.width(128.dp).aspectRatio(16f / 9f), small = true, onTap = { onTap(t) }, onLong = { onLong(t) })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(t: TileModel, modifier: Modifier, small: Boolean = false, onTap: () -> Unit, onLong: () -> Unit) {
    // web CallStage: a tile is `rounded-xl` (Radius.card); a small one in the strip, Radius.md.
    val shape = RoundedCornerShape(if (small) Radius.md else Radius.card)
    Box(
        modifier
            .clip(shape)
            .background(t.color)
            .then(if (t.speaking) Modifier.border(3.dp, StageColors.speaking, shape) else Modifier)
            .combinedClickable(onClick = onTap, onLongClick = onLong)
            .testTag(A11y.Call.tile(t.peer.email)),
    ) {
        if (t.video != null) {
            VideoView(t.video, Modifier.fillMaxSize(), mirror = t.mirror ?: false, overlay = small)
        } else {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Avatar(t.peer.email, t.name, size = minOf(maxHeight * 0.5f, 96.dp), photoVersion = t.avatar)
            }
        }
        Row(Modifier.align(Alignment.BottomStart).padding(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.clip(RoundedCornerShape(Radius.sm)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (t.muted) Icon(painterResource(R.drawable.ic_call_mic_off), contentDescription = stringResource(R.string.call_unmute), tint = StageColors.danger, modifier = Modifier.size(IconSize.sm))
                if (t.sharing) Icon(painterResource(R.drawable.ic_call_screen), contentDescription = stringResource(R.string.call_share), tint = StageColors.text, modifier = Modifier.size(IconSize.sm))
                if (t.silenced) Icon(painterResource(R.drawable.ic_call_volume_off), contentDescription = stringResource(R.string.call_silence_for_me), tint = StageColors.text, modifier = Modifier.size(IconSize.sm))
                Text(t.name, color = StageColors.text, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Label(text: String, modifier: Modifier) {
    Text(
        text,
        color = StageColors.text,
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier.clip(RoundedCornerShape(Radius.sm)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
    )
}

@Composable
private fun Controls(
    view: CallView,
    onMic: () -> Unit,
    onCamera: () -> Unit,
    onFlip: () -> Unit,
    onShare: () -> Unit,
    onMore: () -> Unit,
    onHangUp: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val inCall = view.phase == CallView.Phase.In
        Round(
            if (view.muted) R.drawable.ic_call_mic_off else R.drawable.ic_call_mic,
            stringResource(if (view.muted) R.string.call_unmute else R.string.call_mute),
            A11y.Call.MIC,
            background = if (view.muted) StageColors.danger else StageColors.control,
            onClick = onMic,
        )
        Round(
            if (view.camera) R.drawable.ic_call_cam else R.drawable.ic_call_cam_off,
            stringResource(if (view.camera) R.string.call_camera_off else R.string.call_camera_on),
            A11y.Call.CAMERA,
            enabled = inCall,
            onClick = onCamera,
        )
        if (view.camera) Round(R.drawable.ic_call_flip, stringResource(R.string.call_flip), A11y.Call.FLIP, onClick = onFlip)
        Round(
            if (view.sharing) R.drawable.ic_call_screen_off else R.drawable.ic_call_screen,
            stringResource(if (view.sharing) R.string.call_share_stop else R.string.call_share),
            A11y.Call.SHARE,
            enabled = inCall,
            background = if (view.sharing) StageColors.speaking.copy(alpha = 0.5f) else StageColors.control,
            onClick = onShare,
        )
        Round(R.drawable.ic_call_more, stringResource(R.string.call_more), A11y.Call.MORE, onClick = onMore)
        Round(R.drawable.ic_call_end, stringResource(R.string.call_hang_up), A11y.Call.HANG_UP, background = StageColors.danger, onClick = onHangUp)
    }
}

@Composable
private fun Round(icon: Int, label: String, tag: String, background: Color = StageColors.control, enabled: Boolean = true, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(TouchSize.min).testTag(tag),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = background,
            contentColor = StageColors.text,
            disabledContainerColor = background.copy(alpha = 0.4f),
            disabledContentColor = StageColors.muted,
        ),
    ) {
        Icon(painterResource(icon), contentDescription = label)
    }
}

/** What the stage says besides the people: a share that stopped, the month's limit (Meet), the recording. */
@Composable
private fun Notices(view: CallView, session: CallSession, room: StageRoom, me: String, onPostMeet: (suspend (String) -> Unit)?) {
    val notice = view.notice
    if (notice != null) {
        Note(
            stringResource(if (notice == CallNotice.Alone) R.string.call_notice_alone else R.string.call_notice_idle),
            Modifier.testTag(A11y.Call.NOTICE),
            onDismiss = session::dismissNotice,
        )
    }
    if (view.limit) MeetCard(view, session, room, me, onPostMeet)
    Recording(view, session, room, me)
    if (view.error == CallError.Failed && view.phase == CallView.Phase.In) {
        Note(stringResource(R.string.call_error_failed), Modifier.testTag(A11y.Call.ERROR), onDismiss = null)
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier, onDismiss: (() -> Unit)?) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.xs).clip(Radius.controlShape).background(StageColors.surface).padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = StageColors.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        if (onDismiss != null) TextButton(onClick = onDismiss) { Text(stringResource(R.string.call_dismiss)) }
    }
}

/** call.meet-fallback: the screen refused by the month's budget; a Google Meet link goes to the room instead. */
@Composable
private fun MeetCard(view: CallView, session: CallSession, room: StageRoom, me: String, onPostMeet: (suspend (String) -> Unit)?) {
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    val lead = stringResource(R.string.call_meet_message)
    Card(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.xs).testTag(A11y.Call.LIMIT),
        colors = CardDefaults.cardColors(containerColor = StageColors.surface, contentColor = StageColors.text),
    ) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Text(stringResource(R.string.call_limit_title), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.call_limit_body), style = MaterialTheme.typography.bodySmall, color = StageColors.muted)
            OutlinedButton(onClick = { runCatching { uri.openUri("https://meet.new") } }, modifier = Modifier.testTag(A11y.Call.MEET_OPEN)) {
                Text(stringResource(R.string.call_meet_open))
            }
            OutlinedTextField(
                value = link,
                onValueChange = { link = it; invalid = false },
                label = { Text(stringResource(R.string.call_meet_paste)) },
                singleLine = true,
                isError = invalid,
                supportingText = if (invalid) ({ Text(stringResource(R.string.call_meet_invalid)) }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().testTag(A11y.Call.MEET_LINK),
            )
            Row {
                Button(
                    onClick = {
                        val valid = CallPlan.meetLink(link)
                        if (valid.isEmpty()) {
                            invalid = true
                            return@Button
                        }
                        val text = CallPlan.meetMessage(view.peers, me, room.state.handles, valid, lead)
                        scope.launch {
                            if (runCatching { onPostMeet?.invoke(text) }.isSuccess) session.dismissLimit()
                        }
                    },
                    enabled = onPostMeet != null,
                    modifier = Modifier.testTag(A11y.Call.MEET_SEND),
                ) { Text(stringResource(R.string.call_meet_send)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = session::dismissLimit) { Text(stringResource(R.string.call_dismiss)) }
            }
        }
    }
}

/** call.recording: a DM asks both people before Grain records; a recorded room warns when the recorder did not come. */
@Composable
private fun Recording(view: CallView, session: CallSession, room: StageRoom, me: String) {
    val state = room.state
    if (!state.callRecorded || view.phase != CallView.Phase.In) return
    val recording = CallPlan.recording(view.peers)
    if (room.isDm) {
        val consent = state.consent
        when {
            recording -> Unit
            consent != null && consent.no.isNotEmpty() -> Note(stringResource(R.string.call_consent_refused), onDismiss = null)
            consent != null && me in consent.yes -> Note(stringResource(R.string.call_consent_waiting), onDismiss = null)
            else -> Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.xs).clip(Radius.controlShape).background(StageColors.surface).padding(horizontal = Spacing.lg, vertical = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.call_consent_ask), color = StageColors.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { session.consent(false) }, modifier = Modifier.testTag(A11y.Call.CONSENT_NO)) { Text(stringResource(R.string.call_consent_no)) }
                TextButton(onClick = { session.consent(true) }, modifier = Modifier.testTag(A11y.Call.CONSENT_YES)) { Text(stringResource(R.string.call_consent_yes)) }
            }
        }
        return
    }
    // Two people and no recorder for 45 s: say so, so that nobody counts on the recording.
    var late by remember { mutableStateOf(false) }
    val waiting = view.others >= 1 && !recording
    LaunchedEffect(waiting) {
        late = false
        if (waiting) {
            delay(45_000)
            late = true
        }
    }
    if (late && waiting) Note(stringResource(R.string.call_not_recorded), onDismiss = null)
}

@Composable
private fun PersonMenu(email: String, name: String, session: CallSession, view: CallView) {
    var volume by remember(email) { mutableFloatStateOf(session.volume(email).toFloat()) }
    val silenced = email in view.silenced
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.xxl, vertical = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(name, style = MaterialTheme.typography.titleMedium)
        Text("${stringResource(R.string.call_volume_for_me)}: ${(volume * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = volume,
            onValueChange = { volume = it; session.setVolume(email, it.toDouble()) },
            valueRange = 0f..CallSession.MAX_VOLUME.toFloat(),
            modifier = Modifier.testTag(A11y.Call.VOLUME),
        )
        OutlinedButton(onClick = { session.toggleSilence(email) }, modifier = Modifier.testTag(A11y.Call.SILENCE)) {
            Icon(painterResource(R.drawable.ic_call_volume_off), contentDescription = null, modifier = Modifier.size(IconSize.md))
            Spacer(Modifier.width(Spacing.md))
            Text(stringResource(if (silenced) R.string.call_hear_again else R.string.call_silence_for_me))
        }
        Spacer(Modifier.height(Spacing.xl))
    }
}

/** Mais opções: the output and the microphone (call.devices), the noise suppression (call.noise), the transcript. */
@Composable
private fun MoreOptions(hub: CallHub, session: CallSession, view: CallView, room: StageRoom) {
    val audio by hub.audio.state.collectAsStateWithLifecycle()
    var noise by remember { mutableStateOf(session.noise) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xxl, vertical = Spacing.md)) {
        Section(stringResource(R.string.call_devices_output))
        audio.outputs.forEach { kind ->
            Choice(audioName(kind), selected = kind == audio.output, tag = A11y.Call.output(kind.name)) { hub.audio.chooseOutput(kind) }
        }
        Section(stringResource(R.string.call_devices_mic))
        audio.inputs.forEach { kind ->
            Choice(audioName(kind), selected = kind == audio.input, tag = A11y.Call.input(kind.name)) { hub.audio.chooseInput(kind) }
        }
        Text(stringResource(R.string.call_mic_level), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = Spacing.md))
        LinearProgressIndicator(progress = { view.level / 100f }, modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.sm).testTag(A11y.Call.MIC_LEVEL))
        HorizontalDivider(Modifier.padding(vertical = Spacing.md))
        Section(stringResource(R.string.call_audio_treatment))
        // call.mic-test: a sound test, my voice as the others get it (web CallStage "Ouvir meu microfone").
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = Spacing.sm)) {
            Text(stringResource(R.string.call_hear_me), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = view.hearingMe, onCheckedChange = { session.toggleHearMe() }, modifier = Modifier.testTag(A11y.Call.HEAR_ME))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.call_noise), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.call_noise_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = noise, onCheckedChange = { noise = session.toggleNoise() }, modifier = Modifier.testTag(A11y.Call.NOISE))
        }
        if (room.state.callRecorded && !room.isDm) {
            var transcript by remember { mutableStateOf(!room.state.transcriptOff) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Spacing.md)) {
                Text(stringResource(R.string.call_transcript), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = transcript, onCheckedChange = { transcript = it; session.transcript(it) })
            }
        }
        Spacer(Modifier.height(Spacing.xxxl))
    }
}

@Composable
private fun Section(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = Spacing.md, bottom = Spacing.xs))
}

@Composable
private fun Choice(text: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = Spacing.xxs).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(Spacing.md))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun audioName(kind: AudioKind): String = stringResource(
    when (kind) {
        AudioKind.System -> R.string.call_audio_System
        AudioKind.Speaker -> R.string.call_audio_Speaker
        AudioKind.Earpiece -> R.string.call_audio_Earpiece
        AudioKind.Wired -> R.string.call_audio_Wired
        AudioKind.Bluetooth -> R.string.call_audio_Bluetooth
        AudioKind.Usb -> R.string.call_audio_Usb
        AudioKind.Builtin -> R.string.call_audio_Builtin
    },
)

/** call.camera-preview: my picture before it goes, the camera, and mirroring for me only. */
@Composable
private fun CameraDialog(hub: CallHub, session: CallSession, view: CallView, onConfirm: () -> Unit, onCancel: () -> Unit) {
    var mirror by remember { mutableStateOf(hub.prefs.mirror) }
    Dialog(onDismissRequest = onCancel) {
        Card(Modifier.fillMaxWidth().testTag(A11y.Call.CAMERA_DIALOG)) {
            Column(Modifier.padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text(stringResource(R.string.call_camera_title), style = MaterialTheme.typography.titleMedium)
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(Radius.controlShape).background(Color.Black)) {
                    view.preview?.let { VideoView(it, Modifier.fillMaxSize(), mirror = mirror && view.front) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    listOf(true to R.string.call_camera_front, false to R.string.call_camera_back).forEach { (front, label) ->
                        val chosen = view.front == front
                        if (chosen) Button(onClick = {}) { Text(stringResource(label)) }
                        else OutlinedButton(onClick = session::switchCamera) { Text(stringResource(label)) }
                    }
                }
                var blur by remember { mutableStateOf(session.blur) }
                Text(stringResource(R.string.call_blur), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    listOf(Blur.None to R.string.call_blur_none, Blur.Light to R.string.call_blur_light, Blur.Strong to R.string.call_blur_strong).forEach { (level, label) ->
                        val pick = { blur = level; session.setBlur(level) }
                        if (blur == level) Button(onClick = pick, modifier = Modifier.testTag(A11y.Call.blur(level.name))) { Text(stringResource(label)) }
                        else OutlinedButton(onClick = pick, modifier = Modifier.testTag(A11y.Call.blur(level.name))) { Text(stringResource(label)) }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clickable { mirror = !mirror; hub.prefs.mirror = mirror }.testTag(A11y.Call.CAMERA_MIRROR),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = mirror, onCheckedChange = null)
                    Spacer(Modifier.width(Spacing.md))
                    Text(stringResource(R.string.call_camera_mirror), style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.call_cancel)) }
                    Button(onClick = onConfirm, modifier = Modifier.testTag(A11y.Call.CAMERA_CONFIRM)) { Text(stringResource(R.string.call_camera_on)) }
                }
            }
        }
    }
}

/** Is this permission granted? */
internal fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
