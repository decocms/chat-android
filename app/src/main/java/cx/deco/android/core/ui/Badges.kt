package cx.deco.android.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A count or a mark in a coloured shape: the unread count, what waits on you, "@". One character is a perfect
 * circle of [size]; more is a pill with full radius, as wide as its text. The text's line is exactly its font size,
 * trimmed ([Badges.textStyle]), so the digit sits in the middle: a plain `Text` keeps the body's 24 sp line and
 * makes a 1-digit badge taller than wide (the oval Dex saw).
 *
 * [ring]: a ring of [BadgeSize.ring] outside the badge, in the colour of what is behind it (a badge on a face).
 * [description]: what a screen reader says instead of the bare text.
 */
@Composable
fun DecoBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    contentColor: Color = Color.White,
    size: Dp = BadgeSize.md,
    fontSize: TextUnit = Badges.fontSize(size),
    fontWeight: FontWeight = Badges.fontWeight(size),
    ring: Color? = null,
    description: String? = null,
) {
    // With a description (TalkBack: "3 não lidas"), the badge is one node that says it, not "3" then the description.
    val spoken = if (description != null) modifier.clearAndSetSemantics { contentDescription = description } else modifier
    val ringed = if (ring != null) spoken.clip(CircleShape).background(ring).padding(BadgeSize.ring) else spoken
    Box(
        ringed
            .heightIn(min = size)
            .widthIn(min = size)
            .clip(CircleShape)
            .background(color)
            // One character: no side padding, so even a wide glyph ("@") stays a circle of [size] (web `px-0`).
            .padding(horizontal = if (Badges.isCircle(text)) 0.dp else Badges.padding(size)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = contentColor,
            style = Badges.textStyle(fontSize, fontWeight),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** A count badge: "1"…"99", then "99+". */
@Composable
fun DecoBadge(
    count: Number,
    color: Color,
    modifier: Modifier = Modifier,
    contentColor: Color = Color.White,
    size: Dp = BadgeSize.md,
    ring: Color? = null,
    description: String? = null,
) = DecoBadge(Badges.count(count.toLong()), color, modifier, contentColor, size, ring = ring, description = description)

/** A presence dot (online, listening). Never "unread": that is a number or a bold title (web waits/badge.ts). */
@Composable
fun DecoDot(color: Color, modifier: Modifier = Modifier, size: Dp = BadgeSize.dot, description: String? = null) {
    val spoken = if (description != null) modifier.semantics { contentDescription = description } else modifier
    Box(spoken.size(size).clip(CircleShape).background(color))
}

/** The pure rules behind [DecoBadge] (JVM-tested). */
object Badges {
    /** What a count shows: up to 99, then "99+" (web ChatRowEnd). Negative counts are 0. */
    fun count(n: Long): String = if (n > 99) "99+" else n.coerceAtLeast(0).toString()

    /** One character draws a circle; anything longer, a pill. */
    fun isCircle(text: String): Boolean = text.codePointCount(0, text.length) <= 1

    /** Side padding: the web's `px-1.5` at 20, `px-1` below. */
    fun padding(size: Dp): Dp = if (size >= BadgeSize.md) 6.dp else 4.dp

    /** web: 13 px in the 20 badge, 11 px in the 18 count (text-2xs on the rail's 16). */
    fun fontSize(size: Dp): TextUnit = when {
        size >= BadgeSize.md -> 13.sp
        size >= BadgeSize.sm -> 11.sp
        else -> 10.sp
    }

    fun fontWeight(size: Dp): FontWeight = if (size >= BadgeSize.md) FontWeight.SemiBold else FontWeight.Bold

    /** The line is the font size, centred and trimmed: no extra font padding above or below the digit. */
    fun textStyle(fontSize: TextUnit, fontWeight: FontWeight = FontWeight.SemiBold): TextStyle =
        glyph(fontSize).copy(fontWeight = fontWeight, letterSpacing = 0.sp, platformStyle = PlatformTextStyle(includeFontPadding = false))
}
