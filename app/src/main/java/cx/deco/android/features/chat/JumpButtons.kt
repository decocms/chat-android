package cx.deco.android.features.chat

import cx.deco.android.designsystem.Elevation
import cx.deco.android.designsystem.decoShadow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.BadgeSize
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.DecoBadge
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.DecoColors

/**
 * chat.unread-divider: "N mensagens não lidas" over the first unread message of a thread when it opened (web
 * `web/features/chat/UnreadDivider.svelte`, decocms/chat#1498). It stays while the thread is open.
 */
@Composable
fun UnreadDivider(count: Int) {
    val text = if (count == 1) stringResource(R.string.chat_unread_one) else stringResource(R.string.chat_unread_many, count)
    // web: before/after lines in brand-soft (brand in the dark), the label in a card pill.
    val line = if (isSystemInDarkTheme()) DecoColors.brandLime else DecoColors.brandLime.copy(alpha = 0.6f)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.lg)
            .semantics(mergeDescendants = true) {}
            .testTag(A11y.Room.UNREAD_DIVIDER),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(line))
        Surface(Modifier.decoShadow(Elevation.Level.Sm, CircleShape), shape = CircleShape, color = MaterialTheme.colorScheme.surface) {
            Text(
                text,
                Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Box(Modifier.weight(1f).height(1.dp).background(line))
    }
}

/**
 * chat.new-messages-pill: the round buttons over the composer, as in WhatsApp (web
 * `web/features/chat/JumpToLatest.svelte`, decocms/chat#1498): ↓ while you are away from the newest message, with the
 * count of what came below since you left it; @ over it while a mention of you is unread, to the next one.
 */
@Composable
fun JumpButtons(
    latest: Boolean,
    count: Int,
    mentions: Int,
    onLatest: () -> Unit,
    onMention: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!latest && mentions == 0) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md), horizontalAlignment = Alignment.CenterHorizontally) {
        if (mentions > 0) {
            val label = if (mentions == 1) stringResource(R.string.chat_mention_one) else stringResource(R.string.chat_mention_many, mentions)
            RoundJump(label, A11y.Room.MENTION_NEXT, onMention, badge = null) {
                Text("@", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        if (latest) {
            val label = when (count) {
                0 -> stringResource(R.string.chat_latest)
                1 -> stringResource(R.string.chat_latest_one)
                else -> stringResource(R.string.chat_latest_many, count)
            }
            RoundJump(label, A11y.Room.LATEST, onLatest, badge = count.takeIf { it > 0 }) {
                Icon(painterResource(R.drawable.ic_arrow_downward), null, Modifier.size(IconSize.sm))
            }
        }
    }
}

@Composable
private fun RoundJump(label: String, tag: String, onClick: () -> Unit, badge: Int?, content: @Composable () -> Unit) {
    Box {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            // ds.elevation: web JumpToLatest `shadow-md`.
            modifier = Modifier.decoShadow(Elevation.Level.Md, CircleShape).size(ControlSize.iconButton).testTag(tag).semantics {
                contentDescription = label
                role = Role.Button
            },
        ) {
            Box(Modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) { content() }
        }
        if (badge != null) {
            DecoBadge(
                badge,
                DecoColors.brandLime,
                Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp),
                contentColor = DecoColors.brandGreen,
                size = BadgeSize.sm,
                ring = MaterialTheme.colorScheme.background,
                mono = true,
            )
        }
    }
}
