package cx.deco.android.features.home

import cx.deco.android.core.ui.EmptyState
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.AvatarSize
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.ArchivedRoom
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.CompanyRooms
import cx.deco.android.core.ui.ONLINE
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoTopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Runs [block]; a failure becomes its message. */
private suspend fun <T> catching(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/** Salas arquivadas (home.archived): Abrir or Restaurar. iOS: `ArchivedView`. */
@Composable
fun ArchivedScreen(api: ChatApi, onBack: () -> Unit, onOpenRoom: (String) -> Unit) {
    var rooms by remember { mutableStateOf<List<ArchivedRoom>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(api) {
        catching { api.archived() }.onSuccess { rooms = it }.onFailure { error = it.message ?: it.toString() }
    }
    Scaffold(topBar = { DecoTopBar(stringResource(R.string.home_archived), onBack = onBack) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize().testTag(A11y.Home.ARCHIVED_LIST)) {
                if (rooms?.isEmpty() == true) {
                    item { EmptyState(stringResource(R.string.archived_empty), Modifier.fillParentMaxSize()) }
                }
                items(rooms.orEmpty(), key = { it.id }) { room ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(room.title)
                            room.archivedAt?.let { at ->
                                Text(
                                    stringResource(R.string.archived_at, DateUtils.getRelativeTimeSpanString(at.toLong()).toString()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        OutlinedButton(onClick = { onOpenRoom(room.id) }, contentPadding = SMALL) { Text(stringResource(R.string.archived_open)) }
                        Spacer(Modifier.width(6.dp))
                        Button(
                            onClick = {
                                scope.launch {
                                    catching { api.setArchived(room.id, false) }
                                        .onSuccess { rooms = rooms?.filter { it.id != room.id } }
                                        .onFailure { error = it.message ?: it.toString() }
                                }
                            },
                            contentPadding = SMALL,
                            modifier = Modifier.testTag(A11y.Home.restore(room.id)),
                        ) { Text(stringResource(R.string.archived_restore)) }
                    }
                }
                error?.let { item { Text(it, color = DecoColors.destructive, modifier = Modifier.padding(16.dp)) } }
            }
            if (rooms == null && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

/** Salas da empresa (home.company-rooms): rooms open to your domain you didn't join. iOS: `CompanyRoomsView`. */
@Composable
fun CompanyRoomsScreen(api: ChatApi, onBack: () -> Unit, onOpenRoom: (String) -> Unit) {
    var result by remember { mutableStateOf<CompanyRooms?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(api) {
        catching { api.companyRooms() }.onSuccess { result = it }.onFailure { error = it.message ?: it.toString() }
    }
    val title = result?.domain?.let { "@$it" } ?: stringResource(R.string.home_company)
    Scaffold(topBar = { DecoTopBar(title, onBack = onBack) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize().testTag(A11y.Home.COMPANY_LIST)) {
                result?.takeIf { it.rooms.isEmpty() }?.let { r ->
                    item {
                        Muted(r.domain?.let { stringResource(R.string.company_empty_domain, it) } ?: stringResource(R.string.company_empty_none))
                    }
                }
                items(result?.rooms.orEmpty(), key = { it.id }) { room ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        RoomIcon(room.id, room.title, room.icon, null, size = AvatarSize.row)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(room.title)
                                if (room.new == true) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(R.string.company_new),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.clip(RoundedCornerShape(Radius.sm)).background(MaterialTheme.colorScheme.primary)
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            Text(
                                pluralStringResource(R.plurals.company_people, room.people, room.people),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    // A company room lets you in at once; otherwise this asks for access.
                                    catching { api.join(room.id) }.onSuccess { onOpenRoom(room.id) }.onFailure { error = it.message ?: it.toString() }
                                }
                            },
                            contentPadding = SMALL,
                            modifier = Modifier.testTag(A11y.Home.join(room.id)),
                        ) { Text(stringResource(R.string.company_join)) }
                    }
                }
                error?.let { item { Text(it, color = DecoColors.destructive, modifier = Modifier.padding(16.dp)) } }
            }
            if (result == null && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
}

/**
 * First run with no rooms (onboarding.steps, onboarding.agent-wait): your
 * name, your Claude, your first room — "Passo n de 3", each skippable.
 * iOS: `OnboardingView` in `App/Features/Home/HomeScreens.swift`.
 */
@Composable
fun OnboardingView(model: HomeModel, modifier: Modifier = Modifier, opened: (String) -> Unit) {
    val state by model.me.collectAsStateWithLifecycle()
    val agentConnected by model.agentConnected.collectAsStateWithLifecycle()
    val known = state.me?.name.orEmpty()
    var step by rememberSaveable { mutableIntStateOf(if (known.isNotBlank()) 2 else 1) }
    var name by rememberSaveable { mutableStateOf(known) }
    var room by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(step) { if (step == 2) model.waitForAgent() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (step == 2) scope.launch { model.resumeAgentWait() }
    }

    fun next() {
        if (step < 3) step++ else model.finishOnboarding()
    }

    fun advance() = scope.launch {
        busy = true
        when (step) {
            1 -> if (name.isBlank() || model.setName(name)) next()
            2 -> next()
            else -> if (room.isBlank()) {
                next()
            } else {
                model.startRoom(room)?.let { id ->
                    model.finishOnboarding()
                    opened(id)
                }
            }
        }
        busy = false
    }

    Column(modifier.fillMaxSize().imePadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text(
            stringResource(R.string.onboarding_step, step),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(A11y.Onboarding.STEP),
        )
        when (step) {
            1 -> {
                Title(stringResource(R.string.onboarding_name_title))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text(stringResource(R.string.onboarding_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag(A11y.Onboarding.NAME),
                )
            }
            2 -> {
                Title(stringResource(R.string.onboarding_claude_title))
                Text(stringResource(R.string.onboarding_claude_body), color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer {
                    Text(
                        stringResource(R.string.onboarding_command),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md))
                            .background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp),
                    )
                }
                if (agentConnected == true) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag(A11y.Onboarding.AGENT_CONNECTED)) {
                        Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = ONLINE)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.onboarding_agent_connected), color = ONLINE)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.onboarding_agent_waiting), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            else -> {
                Title(stringResource(R.string.onboarding_room_title))
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    placeholder = { Text(stringResource(R.string.home_new_room_question)) },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth().testTag(A11y.Onboarding.ROOM),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (step > 1) {
                TextButton(onClick = { step-- }, modifier = Modifier.testTag(A11y.Onboarding.BACK)) { Text(stringResource(R.string.onboarding_back)) }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = ::next, modifier = Modifier.testTag(A11y.Onboarding.SKIP)) { Text(stringResource(R.string.onboarding_skip)) }
            Button(onClick = { advance() }, enabled = !busy, modifier = Modifier.testTag(A11y.Onboarding.NEXT)) {
                Text(stringResource(if (step == 3) R.string.onboarding_create_room else R.string.onboarding_continue))
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
}
