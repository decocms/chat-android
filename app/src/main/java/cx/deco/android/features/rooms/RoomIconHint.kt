package cx.deco.android.features.rooms

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.DecoButton
import cx.deco.android.designsystem.IconButton

/**
 * "Dê uma cara pra esta sala" (room-shell.icon-hint; web RoomIconHint.svelte, Pamela's mock 4): over the main
 * conversation of a room you made a moment ago that has no icon ([RoomIconIdeas.showsHint] decides; the caller draws
 * it only then). Three of its ideas, "Ver opções" ([onOpen]: "Ícone da sala") and ✕ ([onClose], which hides it for good
 * for you in this room, on this device: [IconHintStore]). Same box as the room's other cards over the chat.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoomIconHint(title: String, tint: String?, onOpen: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val ideas = RoomIconIdeas.ideas(title, tint, 0)
    // web: the tiles and words first (`basis-56`), "Ver opções" and ✕ after them, on the next line when narrow.
    FlowRow(
        modifier
            .padding(start = Spacing.screen, end = Spacing.screen, top = Spacing.lg, bottom = Spacing.md)
            .fillMaxWidth()
            .clip(Radius.controlShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, Radius.controlShape)
            .padding(start = Spacing.lg, end = Spacing.xs, top = Spacing.md, bottom = Spacing.md)
            .testTag(A11y.RoomIcon.HINT),
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).widthIn(min = WORDS_MIN),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            // web `-space-x-2` with a `ring-2 ring-card`: the three tiles overlap by 8, each ringed in the card's color.
            Box {
                ideas.forEachIndexed { at, idea ->
                    val ring = HINT_TILE + RING * 2
                    Box(
                        Modifier.offset(x = (HINT_TILE - OVERLAP) * at).size(ring).clip(RoundedCornerShape(ring / 4))
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center,
                    ) { IconIdeaTile(idea, HINT_TILE) }
                }
                Box(Modifier.size(width = (HINT_TILE - OVERLAP) * (ideas.size - 1) + HINT_TILE + RING * 2, height = HINT_TILE + RING * 2))
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.room_icon_hint_title), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.room_icon_hint_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            DecoButton.Base(
                onClick = onOpen,
                variant = DecoButton.Variant.Default,
                size = DecoButton.Size.Sm,
                modifier = Modifier.testTag(A11y.RoomIcon.HINT_OPEN),
            ) { Text(stringResource(R.string.room_icon_hint_open), maxLines = 1) }
            IconButton(onClick = onClose, modifier = Modifier.testTag(A11y.RoomIcon.HINT_CLOSE)) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    stringResource(R.string.room_icon_hint_close),
                    Modifier.size(IconSize.sm),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** web `basis-56`: the words keep at least this much before the buttons go to the next line. */
private val WORDS_MIN = 224.dp

/** The banner's tiles: the room avatar's `sm` (32), overlapping by 8, ringed by 2. */
private val HINT_TILE = AvatarSize.sm + 8.dp
private val OVERLAP = 8.dp
private val RING = 2.dp
