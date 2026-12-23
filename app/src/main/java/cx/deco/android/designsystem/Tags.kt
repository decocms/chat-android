package cx.deco.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ds.badge (decocms/chat `web/lib/studio/badge.ts`, `Badge.svelte`, `features/hooks/BotTag.svelte`): a status, a
 * count or a tag. Every badge is the same white pill with an edge (the card with `shadow-edge`); a tone does not
 * paint the pill, it colours a 6 px dot before the text, or the leading icon when there is one. The unread count is
 * core/ui `DecoBadge` (web `Count.svelte`, the red count).
 */
object DecoTag {
    enum class Variant { Default, Muted, Success, Warning, Destructive, Agent, Lime, Info }
    enum class Size(val height: Dp, val padding: Dp, val gap: Dp, val text: TextUnit) {
        /** `h-4.5 gap-1 px-1.5 text-[0.6875rem]`. */
        Sm(18.dp, 6.dp, 4.dp, 11.sp),
        /** `h-5.5 px-2` text-xs. */
        Default(22.dp, 8.dp, 6.dp, 12.sp),
        /** `h-6 px-2.5 text-sm`. */
        Lg(24.dp, 10.dp, 6.dp, 14.sp),
    }

    val DOT = 6.dp

    /** `--badge-tone` of each variant; null = no dot (default, muted). */
    fun tone(variant: Variant, dark: Boolean): Color? = when (variant) {
        Variant.Default, Variant.Muted -> null
        Variant.Success -> if (dark) DecoColors.Dark.success else DecoColors.Light.success
        Variant.Warning -> if (dark) DecoColors.Dark.warning else DecoColors.Light.warning
        Variant.Destructive -> if (dark) DecoColors.Dark.destructive else DecoColors.Light.destructive
        // --color-brand-purple-text: #6a58d6, dark #a595ff.
        Variant.Agent -> if (dark) Color(0xFFA595FF) else Color(0xFF6A58D6)
        // --color-brand-soft, dark --color-brand.
        Variant.Lime -> if (dark) DecoColors.brandLime else Color(0xFF8CAA25)
        Variant.Info -> if (dark) DecoColors.Dark.notice else DecoColors.Light.notice
    }

    /** BotTag: `bg-brand-purple-text`, `px-1.5 py-px`, 10 sp on a 12 line, semibold, `text-background`, "BOT". */
    val BOT_TEXT = 10.sp
}

@Composable
fun DecoTag(
    text: String,
    modifier: Modifier = Modifier,
    variant: DecoTag.Variant = DecoTag.Variant.Default,
    size: DecoTag.Size = DecoTag.Size.Default,
    icon: (@Composable () -> Unit)? = null,
    /** The text's colour instead of the variant's ink (web `class="text-…"` on a Badge, e.g. `text-brand-lime-text`). */
    textColor: Color? = null,
) {
    val tone = DecoTag.tone(variant, decoDark())
    val ink = textColor ?: if (variant == DecoTag.Variant.Muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .decoShadow(Elevation.Level.Edge, CircleShape)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .height(size.height)
            .padding(horizontal = size.padding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(size.gap),
    ) {
        when {
            icon != null -> CompositionLocalProvider(LocalContentColor provides (tone ?: ink)) { icon() }
            tone != null -> Box(Modifier.size(DecoTag.DOT).clip(CircleShape).background(tone))
        }
        Text(
            text,
            style = TextStyle(fontFamily = DecoFonts.sans, fontSize = size.text, lineHeight = size.text, fontWeight = FontWeight.Medium),
            color = ink,
            maxLines = 1,
        )
    }
}

/** The "BOT" tag next to a webhook's or channel bot's name (web BotTag.svelte); a screen reader reads [label]. */
@Composable
fun BotTag(label: String, modifier: Modifier = Modifier) {
    val purple = DecoTag.tone(DecoTag.Variant.Agent, decoDark())!!
    Box(
        modifier
            .clearAndSetSemantics { contentDescription = label }
            .clip(CircleShape)
            .background(purple)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            "BOT",
            style = TextStyle(fontFamily = DecoFonts.sans, fontSize = DecoTag.BOT_TEXT, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.background,
        )
    }
}
