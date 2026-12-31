package cx.deco.android.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cx.deco.android.R

/**
 * ds.aviso (decocms/chat-ux `areas/ds/aviso.md`): the snackbar and the status chip, drawn the same on web, desktop,
 * iOS and Android. Not Material's `Snackbar` (4 dp corners, its own colours) nor a system `Toast`: the DS's tokens.
 */
object Aviso {
    /** Snackbar: `h-10`, `pl-3.5 pr-1.5 py-1.5`, `gap-2.5`, `rounded-xl` (14 in the chat), up to 420 wide. */
    val HEIGHT = 40.dp
    val RADIUS = 14.dp
    val MAX_WIDTH = 420.dp
    val GAP = 10.dp
    val ICON = 16.dp
    /** The ✕: `IconButton` `icon-sm`, 28 with a 16 icon. */
    val CLOSE = 28.dp
    /** How far above the composer: the snackbar 16 (`bottom-4`), the chip 8. */
    val SNACKBAR_LIFT = 16.dp
    val CHIP_LIFT = 8.dp
    /** The chip's icon (`size-3`). */
    val CHIP_ICON = 12.dp
    /** "Reconectando…": the DS's `pulse-brightness`, 1 → 1.15 over 1.8 s, on the icon only. */
    const val PULSE_MS = 1_800
    const val PULSE_PEAK = 1.15f
    /** The chip in and out (the DS's menu/popover entrance): 150 ms. */
    const val CHIP_MS = 150

    /** `text-sm` + `font-medium`: 14/20, 500, −0.005em. */
    val textStyle = TextStyle(fontFamily = DecoFonts.sans, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.005).em)
    /** The chip: `text-xs` + `font-medium`, 12/16, 500, −0.005em. */
    val chipStyle = TextStyle(fontFamily = DecoFonts.sans, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.005).em)
}

/**
 * The snackbar (ds-aviso): a dark strip (`foreground`, its text and icon `background`) for a failure with no place on
 * screen. `info-circle`, one sentence (two lines at most on a phone), one optional button ("Tentar de novo",
 * "Desfazer": `Button` `secondary` `sm`), and the ✕.
 */
@Composable
fun DecoSnackbar(
    text: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
    /** Its icon: `info-circle`, or what was done ("Concluída · Desfazer": `check`). */
    icon: Int = R.drawable.ic_info_circle,
) {
    val dark = decoDark()
    val fill = if (dark) DecoColors.Dark.foreground else DecoColors.Light.foreground
    val ink = if (dark) DecoColors.Dark.background else DecoColors.Light.background
    val shape = RoundedCornerShape(Aviso.RADIUS)
    Row(
        modifier
            .widthIn(max = Aviso.MAX_WIDTH)
            .decoShadow(Elevation.Level.Lg, shape)
            .clip(shape)
            .background(fill)
            .defaultMinSize(minHeight = Aviso.HEIGHT)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Aviso.GAP),
    ) {
        Icon(painterResource(icon), null, Modifier.size(Aviso.ICON), tint = ink)
        Text(
            text,
            Modifier.weight(1f, fill = false),
            style = Aviso.textStyle,
            color = ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (action != null) {
            DecoButton.Base(
                onClick = onAction,
                variant = DecoButton.Variant.Secondary,
                size = DecoButton.Size.Sm,
                modifier = Modifier.testTag(cx.deco.android.core.A11y.Room.AVISO_ACTION),
            ) { Text(action, style = Aviso.textStyle, maxLines = 1) }
        }
        Box(
            Modifier
                .size(Aviso.CLOSE)
                .clip(CircleShape)
                .clickable(onClickLabel = stringResource(R.string.chat_close), role = Role.Button, onClick = onClose)
                .testTag(cx.deco.android.core.A11y.Room.AVISO_CLOSE),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.chat_close), Modifier.size(Aviso.ICON), tint = ink)
        }
    }
}

/** What the chip shows: its words, `cloud-off` or `check`, and whether the icon pulses ("Reconectando…"). */
data class StatusChipLook(val text: String, val offline: Boolean, val pulse: Boolean = false)

/**
 * The status chip (ds-aviso): the [DecoTag] `muted` `default` pill (`card`, `shadow-edge`, 22 tall), for a state that
 * resolves itself (the connection). Icon 12 in `muted-foreground`, a state label without a period, and optionally
 * " · Tentar de novo" (`foreground`). No ✕. The button's touch area is the chip's row, 44 tall, without growing the pill.
 */
@Composable
fun StatusChip(look: StatusChipLook, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null, reducedMotion: Boolean = false) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val strong = MaterialTheme.colorScheme.onSurface
    val tint = if (look.pulse && !reducedMotion) {
        val glow by rememberInfiniteTransition(label = "chip-pulse").animateFloat(
            initialValue = 1f,
            targetValue = Aviso.PULSE_PEAK,
            animationSpec = infiniteRepeatable(tween(Aviso.PULSE_MS / 2, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "chip-brightness",
        )
        brighter(muted, glow)
    } else {
        muted
    }
    val touch = if (onRetry != null) {
        Modifier
            .defaultMinSize(minHeight = 44.dp)
            .clickable(onClickLabel = stringResource(R.string.chat_try_again), role = Role.Button, onClick = onRetry)
    } else {
        Modifier
    }
    Box(modifier.then(touch).semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .decoShadow(Elevation.Level.Edge, CircleShape)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface)
                .height(DecoTag.Size.Default.height)
                .padding(PaddingValues(horizontal = DecoTag.Size.Default.padding)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DecoTag.Size.Default.gap),
        ) {
            Icon(
                painterResource(if (look.offline) R.drawable.ic_cloud_off else R.drawable.ic_check),
                null,
                Modifier.size(Aviso.CHIP_ICON),
                tint = tint,
            )
            Text(look.text, style = Aviso.chipStyle, color = muted, maxLines = 1)
            if (onRetry != null) {
                Text(" · ", style = Aviso.chipStyle, color = muted, maxLines = 1)
                Text(stringResource(R.string.chat_try_again), style = Aviso.chipStyle, color = strong, maxLines = 1)
            }
        }
    }
}

/** CSS `brightness(f)`: each channel times [f], clipped at 1. */
private fun brighter(color: Color, f: Float) = Color(
    red = (color.red * f).coerceAtMost(1f),
    green = (color.green * f).coerceAtMost(1f),
    blue = (color.blue * f).coerceAtMost(1f),
    alpha = color.alpha,
)
