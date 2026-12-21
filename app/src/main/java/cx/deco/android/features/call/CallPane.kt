package cx.deco.android.features.call

import cx.deco.android.core.ui.Spacing
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.chat.ChatPane
import cx.deco.android.features.room.PaneSlot
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope
import cx.deco.android.features.room.RoomShell

/**
 * The room's call (call.start-join, call.chat): the phone in the room's top bar. Opening it is the
 * click that joins ("Iniciar chamada", or "Entrar na call" with the number of people in it); the
 * stage shows once in. On a phone the stage sits above the call's own chat ("Tela cheia" hides the
 * chat); wider, the stage sits beside the room's chat, which goes to the call's thread. Closing the
 * pane keeps the call ([CallHub]); the "Na call" strip brings it back.
 */
object CallPane : RoomPane("call", R.string.call_pane, R.drawable.ic_call_phone, PaneSlot.Bar) {
    /** Calls are set up on this server: the room's state says who is in its call. */
    override fun available(state: RoomState, isDm: Boolean) = state.call != null

    /** "Iniciar chamada" ("Ligar para {nome}" in a DM), or "Entrar na call: {nomes}" while one is on. */
    @Composable
    override fun barLabel(state: RoomState, isDm: Boolean): String {
        val people = state.callPeople
        val me = state.me
        return when {
            people.isNotEmpty() -> stringResource(R.string.call_join_people, people.joinToString(", ") { state.displayName(it) })
            isDm -> stringResource(R.string.call_ring_dm, state.members.firstOrNull { it != me }?.let(state::displayName) ?: state.title)
            else -> stringResource(R.string.call_start)
        }
    }

    /** Green while a call is on. */
    override fun barTint(state: RoomState) = if (state.callPeople.isNotEmpty()) androidx.compose.ui.graphics.Color(0xFF16A34A) else null

    /** The number of people in the call, by the phone. */
    override fun badge(state: RoomState, thread: String): String? = state.callPeople.size.takeIf { it > 0 }?.toString()

    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val context = LocalContext.current
        val container = LocalAppContainer.current
        val hub = remember { CallHub.of(context) }
        val state by room.session.state.collectAsStateWithLifecycle()
        val thread by room.session.thread.collectAsStateWithLifecycle()
        val live by hub.live.collectAsStateWithLifecycle()
        val failed by hub.failed.collectAsStateWithLifecycle()
        val here = live?.takeIf { it.room == room.roomId }
        val compact = RoomShell.layout(LocalConfiguration.current.screenWidthDp, paneOpen = true).compact
        // The click that opened the pane joins, once: a turn of the phone does not join again.
        var asked by rememberSaveable(room.roomId) { mutableStateOf(false) }
        var denied by remember { mutableStateOf(false) }
        var pending by remember { mutableStateOf(false) }
        // ⋮'s "Call sem gravar" opened (or asked again in) this pane: this pane's call goes without the recorder.
        var record by rememberSaveable(room.roomId) { mutableStateOf(true) }
        val plainAsk by hub.plainAsk.collectAsStateWithLifecycle()
        val title = state.title

        fun join() {
            hub.join(room.roomId, title, room.isDm, thread, record = record)
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            pending = false
            if (result[Manifest.permission.RECORD_AUDIO] == true) join() else denied = true
        }
        fun ask() {
            denied = false
            hub.dismissFailed()
            if (context.granted(Manifest.permission.RECORD_AUDIO)) {
                join()
            } else {
                val wanted = buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
                }
                pending = true
                permission.launch(wanted.toTypedArray())
            }
        }
        LaunchedEffect(Unit) {
            if (hub.takePlain(room.roomId)) record = false
            if (!asked && here == null) {
                asked = true
                ask()
            }
        }
        // "Call sem gravar" while this pane is already open with no call (after a failure): join without the recorder.
        LaunchedEffect(plainAsk) {
            if (plainAsk == room.roomId && here == null && hub.takePlain(room.roomId)) {
                record = false
                ask()
            }
        }
        DisposableEffect(room.roomId) {
            hub.stageShown.value = room.roomId
            onDispose { if (hub.stageShown.value == room.roomId) hub.stageShown.value = null }
        }
        LaunchedEffect(title) { hub.retitle(room.roomId, title) }
        // Hung up (from here, the strip or the notification): the stage closes, the chat shows.
        var wasIn by remember { mutableStateOf(false) }
        LaunchedEffect(here != null, failed) {
            if (here != null) wasIn = true
            else if (wasIn && failed == null) room.close()
        }
        // Wider: the room's chat beside the stage is the call's thread.
        val callThread = state.callThread
        LaunchedEffect(callThread, compact, here != null) {
            if (!compact && here != null && callThread != null && callThread != thread) room.openThread(callThread)
        }

        Box(modifier) {
            val session = here?.session
            when {
                session != null -> {
                    var fullscreen by rememberSaveable { mutableStateOf(false) }
                    val stageRoom = StageRoom(room.roomId, room.isDm, state)
                    val postMeet: suspend (String) -> Unit = { text -> container.api.post(room.roomId, text, callThread ?: MAIN_THREAD) }
                    if (compact) {
                        Column(Modifier.fillMaxSize()) {
                            CallStage(
                                hub, session, stageRoom,
                                modifier = if (fullscreen) Modifier.weight(1f) else Modifier.weight(0.55f),
                                fullscreen = fullscreen,
                                onFullscreen = { fullscreen = it },
                                onPostMeet = postMeet,
                            )
                            if (!fullscreen) {
                                HorizontalDivider()
                                ChatPane(roomId = room.roomId, threadId = callThread ?: thread, modifier = Modifier.weight(0.45f).fillMaxWidth())
                            }
                        }
                    } else {
                        CallStage(hub, session, stageRoom, Modifier.fillMaxSize(), onPostMeet = postMeet)
                    }
                }
                else -> Waiting(
                    state = state,
                    joining = pending,
                    error = when {
                        denied -> CallError.Mic
                        failed?.first == room.roomId -> failed?.second
                        else -> null
                    },
                    busyElsewhere = live != null,
                    onJoin = ::ask,
                    onSettings = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                        }
                    },
                )
            }
        }
    }
}

/** Before the stage: joining, or why it did not (no microphone, a failure), with "Tentar de novo". */
@Composable
private fun Waiting(
    state: RoomState,
    joining: Boolean,
    error: CallError?,
    busyElsewhere: Boolean,
    onJoin: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(Spacing.xxxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val people = state.callPeople.map(state::displayName)
        when {
            error != null -> {
                Text(
                    stringResource(
                        when (error) {
                            CallError.Mic -> R.string.call_error_mic
                            CallError.Failed -> R.string.call_error_failed
                            CallError.Dropped -> R.string.call_error_dropped
                        },
                    ),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag(A11y.Call.ERROR),
                )
                Button(onClick = onJoin, modifier = Modifier.testTag(A11y.Call.RETRY)) { Text(stringResource(R.string.call_retry)) }
                if (error == CallError.Mic) OutlinedButton(onClick = onSettings) { Text(stringResource(R.string.call_open_settings)) }
            }
            joining -> {
                CircularProgressIndicator(Modifier.testTag(A11y.Call.JOINING))
                Text(stringResource(R.string.call_joining), style = MaterialTheme.typography.bodyMedium)
            }
            else -> {
                if (busyElsewhere) Text(stringResource(R.string.call_busy_elsewhere), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                Button(onClick = onJoin, modifier = Modifier.testTag(A11y.Call.RETRY)) {
                    Text(if (people.isEmpty()) stringResource(R.string.call_start) else stringResource(R.string.call_join_people, people.joinToString(", ")))
                }
            }
        }
    }
}

/**
 * The room screen's side of [CallHub.stageRequest]: a click elsewhere (the "Na call" strip, Atender,
 * the notification) asked for this room's stage, so the room opens its call pane ([open] gets "call").
 */
@Composable
fun StageRequests(roomId: String, open: (String) -> Unit) {
    val context = LocalContext.current
    val hub = remember { CallHub.of(context) }
    val request by hub.stageRequest.collectAsStateWithLifecycle()
    LaunchedEffect(request, roomId) {
        if (request == roomId) {
            hub.stageRequest.value = null
            open(CallPane.id)
        }
    }
}
