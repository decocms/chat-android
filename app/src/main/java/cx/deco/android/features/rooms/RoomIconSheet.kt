package cx.deco.android.features.rooms

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.DecoButton
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.designsystem.TextButton
import cx.deco.android.features.home.HomeModel
import cx.deco.android.features.home.SheetBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** What "Ícone da sala" asks of whoever opened it. */
interface RoomIconActions {
    /** Saves the picked PNG: null when it is saved (the sheet closes), else what to say under the buttons. */
    suspend fun save(png: ByteArray): Int?

    /** "Tirar ícone", at once (as before the dialog): null when done. */
    suspend fun remove(): Int? = null

    /** "Pedir opções": the request to your agent in the room's main thread. */
    suspend fun ask(): HomeModel.IconAsk = HomeModel.IconAsk.Failed

    /** "Ligar agent": true when one of your agents is on in the room now. */
    suspend fun agentOn(): Boolean = false
}

/** Your agent in the room, for the dialog's first row: [On] asks it, [Off] offers to switch it on. */
enum class IconAgent { On, Off }

/**
 * "Ícone da sala" (navigation.room-icon-picker; web RoomIconDialog.svelte, Pamela's mock 4, decocms/chat#1759), as the
 * app's sheet (Cancelar · title · Salvar, as "Editar sala"). From top to bottom: the icon now (or the one picked) with
 * the room's name, a tap on it picks an image; "Criar com o seu agent" ([agent]; the room only: a message to your own
 * agent, which draws three options on your machine and posts them here); three ideas the app draws itself
 * ([RoomIconIdeas.ideas]) and "Gerar outras"; "Enviar imagem" and "Tirar ícone". A pick is a preview: "Salvar" saves it.
 * In "Nova sala" ([roomId] null) there is no agent row and no "Tirar ícone", and "Usar este ícone" only hands the
 * picked PNG back ([RoomIconActions.save]): it goes up after the room is made. [picked] is that image, when one was
 * already picked. [onNotice]: "Pedido enviado ao seu agent", said where the sheet was opened from.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoomIconSheet(
    title: String,
    tint: String?,
    roomId: String?,
    icon: Double?,
    agent: IconAgent?,
    actions: RoomIconActions,
    onDismiss: () -> Unit,
    picked: ByteArray? = null,
    onNotice: (Int) -> Unit = {},
    /** Debug gallery only: the sheet as it is after a pick of this idea, or after "Gerar outras" [startRound] times. */
    startPick: Int? = null,
    startRound: Int = 0,
) {
    val draft = roomId == null
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val en = LocalConfiguration.current.locales[0].language == "en"
    var round by remember { mutableIntStateOf(startRound) }
    var pick by remember { mutableStateOf<Pick?>(null) }
    var working by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var agentMissing by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<Int?>(null) }
    val busy = working || saving || removing
    val ideas = RoomIconIdeas.ideas(title, tint, round)
    val drafted = remember(picked) { picked?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }

    fun choose(key: String, make: suspend () -> ByteArray?) {
        working = true
        issue = null
        scope.launch {
            val png = runCatching { withContext(Dispatchers.Default) { make() } }.getOrNull()
            val bitmap = png?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            if (png != null && bitmap != null) pick = Pick(key, png, bitmap) else issue = R.string.room_icon_bad_image
            working = false
        }
    }
    fun chooseIdea(at: Int, idea: RoomIconIdeas.Idea) = choose("$round:$at") { IdeaPng.png(context, idea) }
    LaunchedEffect(startPick) { if (startPick != null) chooseIdea(startPick, ideas[startPick]) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) choose(FILE) { IconImages.squarePng(context, uri) }
    }
    val pickFile = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(
            Modifier.fillMaxWidth().padding(bottom = Spacing.xxxl).testTag(A11y.RoomIcon.SHEET),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl),
        ) {
            SheetBar(stringResource(R.string.room_icon_title), { close() }) {
                TextButton(
                    onClick = {
                        val chosen = pick ?: return@TextButton
                        saving = true
                        issue = null
                        scope.launch {
                            val failed = actions.save(chosen.png)
                            saving = false
                            if (failed == null) close() else issue = failed
                        }
                    },
                    enabled = pick != null && !busy,
                    modifier = Modifier.testTag(A11y.RoomIcon.SAVE),
                ) {
                    if (saving) Spinner()
                    Text(stringResource(if (draft) R.string.room_icon_use else R.string.home_save), fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            // The icon now, or the one picked, with the room's name: a tap picks an image (web ImagePicker).
            Row(
                Modifier.padding(horizontal = Spacing.screen),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                val shown = pick?.bitmap ?: drafted
                val preview = Modifier.size(AvatarSize.header).clip(RoundedCornerShape(AvatarSize.header / 4))
                    .clickable(enabled = !busy, role = Role.Button, onClickLabel = stringResource(R.string.room_icon_upload), onClick = pickFile)
                    .testTag(A11y.RoomIcon.PREVIEW)
                if (shown != null) {
                    Image(shown.asImageBitmap(), null, preview, contentScale = ContentScale.Crop)
                } else {
                    Box(preview) { RoomIcon(roomId.orEmpty(), title, icon, tint, size = AvatarSize.header) }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        title.trim().ifEmpty { stringResource(R.string.home_new_room) },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(
                            when {
                                pick != null -> R.string.room_icon_preview
                                icon != null || drafted != null -> R.string.room_icon_everyone
                                else -> R.string.room_icon_none
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!draft && agent != null) {
                AgentRow(
                    agent = agent,
                    missing = agentMissing,
                    busy = asking,
                    enabled = !busy && !asking,
                    onAsk = {
                        asking = true
                        issue = null
                        scope.launch {
                            val result = actions.ask()
                            asking = false
                            when (result) {
                                HomeModel.IconAsk.Sent -> close { onNotice(R.string.room_icon_agent_sent) }
                                HomeModel.IconAsk.Off -> issue = R.string.room_icon_agent_not_on
                                HomeModel.IconAsk.Failed -> issue = R.string.room_icon_agent_failed
                            }
                        }
                    },
                    onSwitch = {
                        asking = true
                        issue = null
                        scope.launch {
                            agentMissing = !actions.agentOn()
                            asking = false
                        }
                    },
                )
            }
            Column(Modifier.padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text(stringResource(R.string.room_icon_ideas), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().testTag(A11y.RoomIcon.IDEAS), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    ideas.forEachIndexed { at, idea ->
                        val key = "$round:$at"
                        IdeaCell(
                            label = stringResource(if (idea.kind == RoomIconIdeas.Kind.Emoji) R.string.room_icon_emoji else R.string.room_icon_initials),
                            selected = pick?.key == key,
                            enabled = !busy,
                            onClick = { chooseIdea(at, idea) },
                            modifier = Modifier.weight(1f).testTag(A11y.RoomIcon.idea(at)),
                        ) { IconIdeaTile(idea, AvatarSize.row) }
                    }
                    IdeaCell(
                        label = stringResource(R.string.room_icon_more),
                        selected = false,
                        enabled = !busy,
                        more = true,
                        onClick = {
                            round += 1
                            if (pick != null && pick?.key != FILE) pick = null
                        },
                        modifier = Modifier.weight(1f).testTag(A11y.RoomIcon.MORE),
                    ) {
                        Box(Modifier.size(AvatarSize.row), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_files_reload), null, Modifier.size(IconSize.md))
                        }
                    }
                }
            }
            FlowRow(
                Modifier.padding(horizontal = Spacing.screen),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                DecoButton.Base(
                    onClick = pickFile,
                    variant = DecoButton.Variant.Outline,
                    size = DecoButton.Size.Sm,
                    enabled = !busy,
                    modifier = Modifier.testTag(A11y.RoomIcon.UPLOAD),
                ) {
                    Icon(painterResource(R.drawable.ic_chat_image), null, Modifier.size(IconSize.sm))
                    Text(stringResource(R.string.room_icon_upload))
                }
                if (!draft && icon != null) {
                    val red = DecoColors.destructiveText
                    DecoButton.Base(
                        onClick = {
                            removing = true
                            issue = null
                            scope.launch {
                                val failed = actions.remove()
                                removing = false
                                if (failed != null) issue = failed else pick = null
                            }
                        },
                        variant = DecoButton.Variant.Ghost,
                        size = DecoButton.Size.Sm,
                        enabled = !busy,
                        modifier = Modifier.testTag(A11y.RoomIcon.REMOVE),
                    ) {
                        if (removing) Spinner(red) else Icon(painterResource(R.drawable.ic_chat_delete), null, Modifier.size(IconSize.sm), tint = red)
                        Text(stringResource(R.string.room_icon_remove), color = red)
                    }
                }
            }
            issue?.let {
                Text(
                    stringResource(it),
                    color = DecoColors.destructiveText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Spacing.screen).testTag(A11y.RoomIcon.ISSUE),
                )
            }
        }
    }
}

/** The file pick's key: "Gerar outras" keeps it (a new round drops only an idea's pick). */
private const val FILE = "file"

private class Pick(val key: String, val png: ByteArray, val bitmap: Bitmap)

/**
 * The agent's row, like the app's other offers: a glyph, "Criar com o seu agent" with one line, and a small button on
 * the right ("Pedir opções", or "Ligar agent" outlined when your agent is off here). It comes first: the main way.
 */
@Composable
private fun AgentRow(agent: IconAgent, missing: Boolean, busy: Boolean, enabled: Boolean, onAsk: () -> Unit, onSwitch: () -> Unit) {
    Row(
        Modifier.padding(horizontal = Spacing.screen).fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, Radius.controlShape)
            .padding(horizontal = Spacing.lg, vertical = Spacing.lg)
            .testTag(A11y.RoomIcon.AGENT),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Box(
            Modifier.size(ControlGlyph).clip(RoundedCornerShape(Radius.md)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(R.drawable.ic_room_sparkles), null, Modifier.size(IconSize.sm)) }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.room_icon_agent), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                stringResource(
                    when {
                        agent == IconAgent.On -> R.string.room_icon_agent_on
                        missing -> R.string.room_icon_agent_missing
                        else -> R.string.room_icon_agent_off
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val on = agent == IconAgent.On
        DecoButton.Base(
            onClick = if (on) onAsk else onSwitch,
            variant = if (on) DecoButton.Variant.Default else DecoButton.Variant.Outline,
            size = DecoButton.Size.Sm,
            enabled = enabled,
            modifier = Modifier.testTag(if (on) A11y.RoomIcon.AGENT_ASK else A11y.RoomIcon.AGENT_ON),
        ) {
            if (busy) Spinner()
            Text(stringResource(if (on) R.string.room_icon_agent_ask else R.string.room_icon_agent_switch), maxLines = 1)
        }
    }
}

/** The glyph's square beside "Criar com o seu agent" (web `size-8`). */
private val ControlGlyph = 32.dp

/** One idea (or "Gerar outras"): the tile over its name, on the muted fill; the picked one outlined (web `aria-pressed`). */
@Composable
private fun IdeaCell(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    more: Boolean = false,
    tile: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(Radius.md)
    val fill = when {
        more -> MaterialTheme.colorScheme.surface
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val edge = when {
        selected -> BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface)
        more -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        else -> BorderStroke(1.dp, Color.Transparent)
    }
    Column(
        modifier.clip(shape).background(fill).border(edge, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = Spacing.xs, vertical = Spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        tile()
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

@Composable
private fun Spinner(color: Color = LocalContentColor.current) =
    CircularProgressIndicator(Modifier.size(IconSize.xs), color = color, strokeWidth = 1.5.dp)

/** A picked image as a room icon: centred, square, a PNG under the server's 256 KB. */
object IconImages {
    /** A centred square PNG of at most [maxBytes] (room icons: the server takes 256 KB). Null = unreadable. */
    suspend fun squarePng(context: Context, uri: Uri, side: Int = 256, maxBytes: Int = 250_000): ByteArray? = withContext(Dispatchers.IO) {
        val source = runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return@withContext null
        val length = minOf(source.width, source.height)
        val square = Bitmap.createBitmap(source, (source.width - length) / 2, (source.height - length) / 2, length, length)
        var edge = side
        while (edge >= 64) {
            val scaled = square.scale(edge, edge)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
            if (out.size() <= maxBytes) return@withContext out.toByteArray()
            edge = (edge / 1.4).toInt()
        }
        null
    }
}
