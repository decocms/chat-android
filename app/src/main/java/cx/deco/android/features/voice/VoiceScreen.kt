package cx.deco.android.features.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.VoiceLayout
import cx.deco.android.designsystem.AgentColors
import cx.deco.android.designsystem.AgentKind
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.designsystem.DecoTheme
import cx.deco.android.features.call.AudioKind
import cx.deco.android.features.chat.rememberPickers
import cx.deco.android.features.files.RoomUploads
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * voice.session: the voice mode's screen, after the Claude app's (Dex, msg 525): dark, the ✻ and a greeting in the
 * middle, a quiet status line and the words faintly under it; the mute button; +, the destination picker, the audio
 * route and ✕ (hang up) at the bottom; ⚙ at the top. No per-turn buttons: you talk, a pause sends it.
 * The session is [VoiceHub]'s: back or ⌄ minimizes it (it goes on as a call), ✕ ends it.
 */
@Composable
fun VoiceScreen(request: VoiceHub.Request, onMinimize: () -> Unit) {
    Dialog(onDismissRequest = onMinimize, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
        DecoTheme(dark = true) {
            // A dialog is its own window: its tags reach UiAutomator only with this on its root too.
            Surface(
                Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.testTag(A11y.Voice.SCREEN),
                color = MaterialTheme.colorScheme.background,
            ) {
                val context = LocalContext.current
                var allowed by remember {
                    mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                }
                var refused by remember { mutableStateOf(false) }
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    allowed = granted
                    refused = !granted
                }
                if (allowed) {
                    VoiceSession(request)
                } else {
                    VoicePermission(
                        refused = refused,
                        onAllow = { ask.launch(Manifest.permission.RECORD_AUDIO) },
                        onSettings = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                        onClose = { VoiceHub.of(context).hide() },
                    )
                }
            }
        }
    }
}

/** Draws the voice screen while [VoiceHub] shows it (DecoNavHost, over every screen). */
@Composable
fun VoiceHost() {
    val context = LocalContext.current
    val hub = remember { VoiceHub.of(context) }
    val shown by hub.shown.collectAsStateWithLifecycle()
    shown?.let { VoiceScreen(it, onMinimize = hub::hide) }
}

/** What the screen's buttons do (the demo activity draws [VoiceContent] with its own). */
class VoiceActions(
    val event: (VoiceEvent) -> Unit,
    val minimize: () -> Unit,
    val photos: () -> Unit,
    val files: () -> Unit,
    val detach: (Int) -> Unit,
    val loadPicks: () -> Unit,
    val output: (AudioKind) -> Unit,
    val settings: (VoiceSettings) -> Unit,
    /** Opens the phone's "install voice data" (no pt-BR voice). */
    val installVoice: () -> Unit = {},
)

@Composable
private fun VoiceSession(request: VoiceHub.Request) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = LocalAppContainer.current
    val hub = remember { VoiceHub.of(context) }
    val current by hub.model.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (hub.model.value == null) hub.start(request.dest, resources) }
    val model = current ?: return
    val state by model.state.collectAsStateWithLifecycle()
    val level by model.level.collectAsStateWithLifecycle()
    val saying by model.saying.collectAsStateWithLifecycle()
    val files by model.files.collectAsStateWithLifecycle()
    val settings by hub.settings.value.collectAsStateWithLifecycle()
    val audio by hub.audio.collectAsStateWithLifecycle()
    val missingVoice by hub.missingVoice.collectAsStateWithLifecycle()
    val route = audio?.state?.collectAsStateWithLifecycle()?.value
    val me = container.me.state.collectAsStateWithLifecycle().value.me
    var picks by remember { mutableStateOf<List<VoicePick>?>(null) }
    val scope = rememberCoroutineScope()
    val pickers = rememberPickers { uris, _ ->
        scope.launch {
            for (uri in uris) {
                runCatching { RoomUploads.read(context, uri) }.onSuccess { model.attach(VoiceFile(it.name, it.type, it.bytes)) }
            }
        }
    }
    VoiceContent(
        state = state,
        level = level,
        saying = saying,
        greeting = greeting(me?.name),
        files = files.map { it.name },
        output = route?.output,
        outputs = route?.outputs.orEmpty(),
        picks = picks,
        settings = settings,
        missingVoice = missingVoice,
        on = VoiceActions(
            event = model::send,
            minimize = hub::hide,
            photos = pickers.photos,
            files = pickers.files,
            detach = { i -> files.getOrNull(i)?.let(model::detach) },
            loadPicks = { scope.launch { picks = runCatching { hub.picks() }.getOrDefault(emptyList()) } },
            output = { kind -> audio?.chooseOutput(kind) },
            settings = hub::change,
            installVoice = {
                // voice.readout: the phone's TTS data (Google's engine: its "install voice data" screen).
                runCatching {
                    context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure {
                    runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            },
        ),
    )
}

/** "Boa noite, Dex": the part of the day and your first name. */
@Composable
fun greeting(name: String?): String {
    val part = when (VoiceText.daypart(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))) {
        VoiceText.Daypart.Morning -> stringResource(R.string.voice_morning)
        VoiceText.Daypart.Afternoon -> stringResource(R.string.voice_afternoon)
        VoiceText.Daypart.Evening -> stringResource(R.string.voice_evening)
    }
    val first = name?.trim()?.substringBefore(' ')?.takeIf { it.isNotBlank() } ?: return part
    return stringResource(R.string.voice_greeting, part, first)
}

/** The screen, drawn from its state (the demo activity draws it too). */
@Composable
fun VoiceContent(
    state: VoiceState,
    level: Float,
    saying: String,
    greeting: String,
    files: List<String>,
    output: AudioKind?,
    outputs: List<AudioKind>,
    picks: List<VoicePick>?,
    settings: VoiceSettings,
    on: VoiceActions,
    menu: String? = null,
    /** The phone has no voice of this language: a line offers to install one. */
    missingVoice: VoiceLanguage? = null,
) {
    val colors = MaterialTheme.colorScheme
    var settingsOpen by remember { mutableStateOf(menu == "settings") }
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to colors.background, 1f to VoiceColors.dusk)),
    ) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(Spacing.screen)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(R.drawable.ic_voice_minimize, stringResource(R.string.voice_minimize), A11y.Voice.MINIMIZE, onClick = on.minimize)
                Spacer(Modifier.weight(1f))
                RoundIcon(R.drawable.ic_voice_settings, stringResource(R.string.voice_settings), A11y.Voice.SETTINGS) { settingsOpen = true }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Spark(state, level) { on.event(VoiceEvent.Tap) }
                Spacer(Modifier.height(Spacing.lg))
                Text(
                    greeting,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag(A11y.Voice.GREETING),
                )
                Spacer(Modifier.height(Spacing.md))
                val status = VoiceStatus.of(state)
                Text(
                    statusText(status),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag(A11y.Voice.STATUS),
                )
                val words = when (val phase = state.phase) {
                    is VoicePhase.Listening -> phase.heard
                    is VoicePhase.Routing -> phase.text
                    is VoicePhase.Confirming -> phase.text
                    is VoicePhase.Sending -> phase.text
                    is VoicePhase.Speaking -> saying
                    VoicePhase.Closed -> ""
                }
                if (words.isNotBlank()) {
                    Text(
                        words,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onBackground,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = Spacing.md).widthIn(max = VoiceLayout.textMax).alpha(0.55f).testTag(A11y.Voice.TRANSCRIPT),
                    )
                }
                val phase = state.phase
                if (phase is VoicePhase.Confirming) {
                    Row(Modifier.padding(top = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        TextButton(onClick = { on.event(VoiceEvent.Cancel) }, modifier = Modifier.testTag(A11y.Voice.CANCEL)) {
                            Text(stringResource(R.string.voice_cancel))
                        }
                        TextButton(onClick = { on.event(VoiceEvent.Tap) }, modifier = Modifier.testTag(A11y.Voice.SEND_NOW)) {
                            Text(stringResource(R.string.voice_send_now))
                        }
                    }
                }
                missingVoice?.let { language ->
                    Column(
                        Modifier.padding(top = Spacing.md).widthIn(max = VoiceLayout.textMax).testTag(A11y.Voice.MISSING_VOICE),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(R.string.voice_missing_voice, languageName(language)),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        TextButton(onClick = on.installVoice, modifier = Modifier.testTag(A11y.Voice.INSTALL_VOICE)) {
                            Text(stringResource(R.string.voice_install_voice))
                        }
                    }
                }
                state.problem?.let { problem ->
                    Text(
                        stringResource(
                            when (problem) {
                                EarProblem.Blocked -> R.string.voice_problem_blocked
                                EarProblem.Unavailable -> R.string.voice_problem_unavailable
                                EarProblem.Failed -> R.string.voice_problem_failed
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = Spacing.md).widthIn(max = VoiceLayout.textMax).testTag(A11y.Voice.PROBLEM),
                    )
                }
            }
            if (files.isNotEmpty()) Files(files, on.detach)
            Box(Modifier.fillMaxWidth().padding(vertical = Spacing.xl), contentAlignment = Alignment.Center) {
                MuteButton(state.muted) { on.event(VoiceEvent.Mute) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Attach(on, open = menu == "attach")
                Picker(state, picks, on, open = menu == "pick", modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.weight(1f))
                Route(output, outputs, on, open = menu == "audio")
                RoundIcon(
                    R.drawable.ic_close, stringResource(R.string.voice_hang_up), A11y.Voice.HANG_UP,
                    background = Color.White, tint = VoiceColors.ink,
                ) { on.event(VoiceEvent.HangUp) }
            }
        }
    }
    if (settingsOpen) SettingsSheet(settings, on.settings) { settingsOpen = false }
}

/** The screen's own colours: Claude's ✻, the dusk at the bottom, the ✕'s ink. */
private object VoiceColors {
    val spark = AgentColors.tile(AgentKind.CLAUDE, dark = true)
    val dusk = Color(0xFF2E4257)
    val ink = Color(0xFF111111)
}

@Composable
private fun Spark(state: VoiceState, level: Float, onTap: () -> Unit) {
    val busy = state.phase is VoicePhase.Speaking || state.phase is VoicePhase.Sending || state.phase is VoicePhase.Routing ||
        (state.waiting && state.started)
    val loop = rememberInfiniteTransition(label = "spark")
    val turn by loop.animateFloat(0f, 360f, infiniteRepeatable(tween(SPIN_MS, easing = LinearEasing)), label = "turn")
    val pulse by loop.animateFloat(1f, 1.12f, infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse), label = "pulse")
    val heard by animateFloatAsState(1f + level * 0.5f, label = "level")
    val listening = state.phase is VoicePhase.Listening && !state.muted
    val scale = when {
        state.phase is VoicePhase.Speaking -> pulse
        listening -> heard
        else -> 1f
    }
    Text(
        "✻",
        color = VoiceColors.spark,
        fontWeight = FontWeight.Bold,
        fontSize = (VoiceLayout.spark.value).sp,
        modifier = Modifier
            .scale(scale)
            .rotate(if (busy) turn else 0f)
            .alpha(if (state.muted && !busy) 0.5f else 1f)
            .clip(CircleShape)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onTap)
            .testTag(A11y.Voice.SPARK),
    )
}

@Composable
private fun MuteButton(muted: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (muted) R.string.voice_unmute else R.string.voice_mute)
    Box(
        Modifier.size(VoiceLayout.main).clip(CircleShape)
            .background(if (muted) Color.White else MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(A11y.Voice.MUTE),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(if (muted) R.drawable.ic_call_mic_off else R.drawable.ic_call_mic), null,
            Modifier.size(IconSize.lg), tint = if (muted) VoiceColors.ink else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun RoundIcon(
    icon: Int,
    label: String,
    tag: String,
    background: Color = MaterialTheme.colorScheme.surfaceVariant,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(VoiceLayout.button).clip(CircleShape).background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, Modifier.size(IconSize.lg), tint = tint)
    }
}

@Composable
private fun Attach(on: VoiceActions, open: Boolean) {
    var shown by remember { mutableStateOf(open) }
    Box {
        RoundIcon(R.drawable.ic_add, stringResource(R.string.voice_attach), A11y.Voice.ATTACH) { shown = true }
        DropdownMenu(expanded = shown, onDismissRequest = { shown = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_attach_photos)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_chat_image), null) },
                onClick = { shown = false; on.photos() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_attach_files)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_chat_folder), null) },
                onClick = { shown = false; on.files() },
            )
        }
    }
}

/** voice.route: "Contextual / Auto", your agents in the room, its threads, your rooms. */
@Composable
private fun Picker(state: VoiceState, picks: List<VoicePick>?, on: VoiceActions, open: Boolean, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(open) }
    LaunchedEffect(shown) { if (shown) on.loadPicks() }
    val dest = state.dest
    val label = when {
        !state.picked -> stringResource(R.string.voice_pick_auto_short)
        dest?.agent != null -> "@${dest.agent}"
        else -> dest?.title?.substringAfterLast(" · ").orEmpty()
    }
    Box(modifier) {
        Row(
            Modifier.height(VoiceLayout.button).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(role = Role.Button) { shown = true }
                .padding(horizontal = Spacing.xl)
                .semantics { contentDescription = label }
                .testTag(A11y.Voice.PICK),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = VoiceLayout.pickMax))
            Spacer(Modifier.size(Spacing.sm))
            Icon(painterResource(R.drawable.ic_voice_unfold), null, Modifier.size(IconSize.md))
        }
        DropdownMenu(expanded = shown, onDismissRequest = { shown = false }) {
            DropdownMenuItem(
                text = {
                    Column {
                        Text(stringResource(R.string.voice_pick_auto))
                        Text(
                            state.context?.let { stringResource(R.string.voice_pick_auto_here, it.title) } ?: stringResource(R.string.voice_pick_auto_router),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                onClick = { shown = false; on.event(VoiceEvent.Pick(null)) },
                modifier = Modifier.testTag(A11y.Voice.PICK_AUTO),
            )
            if (picks == null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.voice_pick_loading)) }, onClick = {}, enabled = false)
            } else {
                var last: VoicePick.Kind? = null
                picks.forEachIndexed { i, pick ->
                    if (pick.kind != last) {
                        last = pick.kind
                        HorizontalDivider()
                        Text(
                            stringResource(
                                when (pick.kind) {
                                    VoicePick.Kind.Agent -> R.string.voice_pick_agents
                                    VoicePick.Kind.Thread -> R.string.voice_pick_threads
                                    VoicePick.Kind.Room -> R.string.voice_pick_rooms
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(if (pick.kind == VoicePick.Kind.Agent) "@${pick.label}" else pick.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                pick.detail?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        },
                        onClick = { shown = false; on.event(VoiceEvent.Pick(pick.dest)) },
                        modifier = Modifier.testTag(A11y.Voice.pick(i)),
                    )
                }
            }
        }
    }
}

/** The audio route (the call's CallAudio): earpiece, speaker, wired or Bluetooth headset. */
@Composable
private fun Route(output: AudioKind?, outputs: List<AudioKind>, on: VoiceActions, open: Boolean) {
    var shown by remember { mutableStateOf(open) }
    Box {
        RoundIcon(routeIcon(output), stringResource(R.string.voice_audio), A11y.Voice.AUDIO) { shown = true }
        DropdownMenu(expanded = shown, onDismissRequest = { shown = false }) {
            for (kind in outputs) {
                DropdownMenuItem(
                    text = { Text(audioName(kind), fontWeight = if (kind == output) FontWeight.SemiBold else null) },
                    leadingIcon = { Icon(painterResource(routeIcon(kind)), null) },
                    trailingIcon = if (kind == output) ({ Icon(painterResource(R.drawable.ic_check), null) }) else null,
                    onClick = { shown = false; on.output(kind) },
                    modifier = Modifier.testTag(A11y.Voice.audio(kind.name)),
                )
            }
        }
    }
}

private fun routeIcon(kind: AudioKind?): Int = when (kind) {
    AudioKind.Earpiece -> R.drawable.ic_voice_earpiece
    AudioKind.Bluetooth -> R.drawable.ic_voice_bluetooth
    AudioKind.Wired, AudioKind.Usb -> R.drawable.ic_voice_headset
    else -> R.drawable.ic_voice_speaker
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

@Composable
private fun Files(files: List<String>, onRemove: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag(A11y.Voice.FILES),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterHorizontally),
    ) {
        files.forEachIndexed { i, name ->
            val remove = stringResource(R.string.voice_attach_remove, name)
            Row(
                Modifier.height(ControlSize.chip).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(role = Role.Button) { onRemove(i) }
                    .semantics { contentDescription = remove }
                    .padding(horizontal = Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = VoiceLayout.pickMax))
                Spacer(Modifier.size(Spacing.xs))
                Icon(painterResource(R.drawable.ic_close), null, Modifier.size(IconSize.xs))
            }
        }
    }
}

/** ⚙: the voice's speed, whole answer or summary, the pause that ends what you say. */
@Composable
private fun SettingsSheet(settings: VoiceSettings, onChange: (VoiceSettings) -> Unit, onDismiss: () -> Unit) {
    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(bottom = Spacing.xxxl)) {
            Text(stringResource(R.string.voice_settings), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(Spacing.xl))
            Text(stringResource(R.string.voice_settings_rate), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                for (rate in VoiceSettings.RATES) {
                    FilterChip(
                        selected = settings.rate == rate,
                        onClick = { onChange(settings.copy(rate = rate)) },
                        label = { Text(stringResource(R.string.voice_settings_rate_value, number(rate.toDouble()))) },
                    )
                }
            }
            VoiceKindSetting(settings, onChange)
            Spacer(Modifier.height(Spacing.lg))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.voice_settings_read_all), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.voice_settings_read_all_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.readAll,
                    onCheckedChange = { onChange(settings.copy(readAll = it)) },
                    modifier = Modifier.testTag(A11y.Voice.READ_ALL),
                )
            }
            Spacer(Modifier.height(Spacing.lg))
            Text(stringResource(R.string.voice_settings_silence), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                VoiceSettings.SILENCES.forEachIndexed { i, ms ->
                    val name = stringResource(
                        when (i) {
                            0 -> R.string.voice_settings_silence_short
                            1 -> R.string.voice_settings_silence_normal
                            else -> R.string.voice_settings_silence_long
                        },
                    )
                    FilterChip(
                        selected = settings.silenceMs == ms,
                        onClick = { onChange(settings.copy(silenceMs = ms)) },
                        label = { Text(stringResource(R.string.voice_settings_silence_value, name, number(ms / 1000.0))) },
                        modifier = Modifier.testTag(A11y.Voice.silence(ms)),
                    )
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.voice_settings_barge_in), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.voice_settings_barge_in_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.bargeIn,
                    onCheckedChange = { onChange(settings.copy(bargeIn = it)) },
                    modifier = Modifier.testTag(A11y.Voice.BARGE_IN),
                )
            }
            Spacer(Modifier.height(Spacing.lg))
            Text(stringResource(R.string.voice_settings_language), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.voice_settings_language_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                for (language in VoiceLanguage.entries) {
                    FilterChip(
                        selected = settings.language == language,
                        onClick = { onChange(settings.copy(language = language)) },
                        label = { Text(languageName(language)) },
                        modifier = Modifier.testTag(A11y.Voice.language(language.tag)),
                    )
                }
            }
        }
    }
}

/** 0.8 → "0,8" in Portuguese, "0.8" in English; 1.0 → "1". */
@Composable
private fun number(value: Double): String {
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    return if (value == Math.floor(value)) value.toLong().toString() else java.text.DecimalFormat("0.#", java.text.DecimalFormatSymbols(locale)).format(value)
}

@Composable
private fun languageName(language: VoiceLanguage): String = stringResource(
    when (language) {
        VoiceLanguage.PtBr -> R.string.voice_language_pt
        VoiceLanguage.En -> R.string.voice_language_en
    },
)

@Composable
private fun statusText(status: VoiceStatus): String {
    val res = LocalResources.current
    return VoiceService.statusLine(res, status)
}

private const val SPIN_MS = 6_000
private const val PULSE_MS = 700

/** voice.session: RECORD_AUDIO with its reason, before the system asks. */
@Composable
internal fun VoicePermission(refused: Boolean, onAllow: () -> Unit, onSettings: () -> Unit, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(Spacing.screen),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(R.drawable.ic_chat_mic), null, Modifier.size(VoiceLayout.spark), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(Spacing.xl))
        Text(stringResource(R.string.voice_permission_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Spacing.md))
        Text(
            stringResource(R.string.voice_permission_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = VoiceLayout.textMax),
        )
        if (refused) {
            Text(
                stringResource(R.string.voice_problem_blocked),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = Spacing.md),
            )
        }
        Spacer(Modifier.height(Spacing.xxxl))
        Button(onClick = onAllow, modifier = Modifier.heightIn(min = ControlSize.button).testTag(A11y.Voice.ALLOW)) {
            Text(stringResource(R.string.voice_permission_allow))
        }
        if (refused) {
            TextButton(onClick = onSettings) { Text(stringResource(R.string.voice_permission_settings)) }
        }
        TextButton(onClick = onClose, modifier = Modifier.testTag(A11y.Voice.HANG_UP)) { Text(stringResource(R.string.voice_cancel)) }
    }
}

/** The waveform button that opens the voice mode (the composer, the Home's ask bar). */
@Composable
fun VoiceIcon(tint: androidx.compose.ui.graphics.Color, size: androidx.compose.ui.unit.Dp = IconSize.sm) {
    Icon(painterResource(R.drawable.ic_voice_wave), null, Modifier.size(size), tint = tint)
}
