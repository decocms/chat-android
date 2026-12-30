package cx.deco.android.features.rooms

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import cx.deco.android.core.ui.glyph

/**
 * One idea of "Ícone da sala" as a room tile (web IconIdeaTile.svelte): the room icon's shape at that size (a square
 * with a quarter corner, as [cx.deco.android.core.ui.RoomIcon]), its room color, and its emoji or initials in the ink
 * that reads on that color ([cx.deco.android.core.ui.Tint.ink]). [IdeaPng] draws the same tile as the PNG that is saved.
 */
@Composable
fun IconIdeaTile(idea: RoomIconIdeas.Idea, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size / 4)).background(idea.tint.color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            idea.text,
            color = idea.tint.ink,
            // A tile's text keeps its size with a larger system font: the tile does not grow.
            style = glyph(with(LocalDensity.current) { textSize(idea, size).toSp() }),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** web: an emoji at `text-2xl` on the 48 tile (`text-base` on 32), the initials at the avatar's own size (~40 %). */
private fun textSize(idea: RoomIconIdeas.Idea, size: Dp): Dp =
    size * if (idea.kind == RoomIconIdeas.Kind.Emoji) 0.5f else if (idea.text.length > 1) 0.36f else 0.44f
