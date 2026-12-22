package cx.deco.android.features.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.RoomArchived
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.OutlinedButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date

/**
 * A room archived for everyone (web RoomScene `archived`, shared/roomArchive.ts): read-only. "Restaurar" (any member)
 * sends `{archived: false, scope: "room"}`; the room's `meta` event then clears [RoomArchived] for everyone.
 */
class ArchivedRestore(private val roomId: String) {
    var restoring by mutableStateOf(false)
        private set
    /** The restore failed: "Não deu para restaurar a sala." beside the button (its reason only in the log). */
    var issue by mutableStateOf<Int?>(null)
        private set

    suspend fun restore(container: cx.deco.android.core.AppContainer) {
        if (restoring) return
        restoring = true
        issue = null
        try {
            container.api.setArchived(roomId, false, "room")
            runCatching { container.me.load() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Warnings.log("restore", e)
            issue = Warnings.text(e, R.string.archived_restore_failed)
        } finally {
            restoring = false
        }
    }
}

/** Who archived it, as the banner says it: "Você", else the first name, else the email's name (web `archivedBy`). */
internal fun archivedBy(archived: RoomArchived, me: String?, names: Map<String, String>, you: String): String =
    if (archived.by == me) you
    else names[archived.by]?.split(" ")?.firstOrNull()?.takeIf { it.isNotEmpty() } ?: archived.by.substringBefore("@")

/** "Sala arquivada": who and when, and Restaurar (web RoomScene `data-room-archived`). */
@Composable
internal fun ArchivedBanner(archived: RoomArchived, me: String?, names: Map<String, String>, restore: ArchivedRestore) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val who = archivedBy(archived, me, names, stringResource(R.string.home_you))
    val locale = LocalConfiguration.current.locales[0]
    val whenText = remember(archived.at, locale) {
        SimpleDateFormat(if (locale.language == "en") "MMM d" else "d 'de' MMM", locale).format(Date(archived.at.toLong()))
    }
    Row(
        Modifier.fillMaxWidth()
            .padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(Spacing.lg))
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(Spacing.lg))
            .padding(horizontal = Spacing.xl, vertical = Spacing.lg)
            .testTag("room.archived"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.room_archived), fontWeight = FontWeight.Medium)
            Text(
                stringResource(R.string.room_archived_line, who, whenText),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            restore.issue?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = DecoColors.destructive) }
        }
        Button(
            onClick = { scope.launch { restore.restore(container) } },
            enabled = !restore.restoring,
            modifier = Modifier.testTag("room.restore"),
        ) { Text(stringResource(R.string.archived_restore)) }
    }
}

/** In the composer's place: "Sala arquivada: só leitura." and "Restaurar para escrever" (web `data-archived-composer`). */
@Composable
internal fun ArchivedComposer(restore: ArchivedRestore) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    Row(
        Modifier.fillMaxWidth()
            .padding(start = RoomLayout.composerSide, end = RoomLayout.composerSide, top = RoomLayout.composerTop, bottom = RoomLayout.composerBottom)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(RoomLayout.fieldCorner))
            .padding(horizontal = Spacing.lg, vertical = Spacing.md)
            .testTag("room.archivedComposer"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Text(
            stringResource(R.string.room_archived_read_only),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { scope.launch { restore.restore(container) } }, enabled = !restore.restoring) {
            Text(stringResource(R.string.room_archived_restore_to_write))
        }
    }
}
