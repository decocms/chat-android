package cx.deco.android.features.rooms

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import cx.deco.android.R
import java.io.ByteArrayOutputStream

/**
 * An idea of "Ícone da sala" ([RoomIconIdeas.Idea]) as the PNG that is saved: 256 px, its emoji or initials on its room
 * color, as the tile draws it (web `images.ts` ideaPng): the same upload as a picked image (POST /api/books/:id/icon).
 */
object IdeaPng {
    const val SIZE = 256

    /** web ideaPng: the emoji at 56 % of the side; the initials at weight 600, 42 % (two letters) or 52 % (one). */
    fun textSize(idea: RoomIconIdeas.Idea): Float = SIZE * when {
        idea.kind == RoomIconIdeas.Kind.Emoji -> 0.56f
        idea.text.length > 1 -> 0.42f
        else -> 0.52f
    }

    /** The text's middle sits at 54 % of the height (web `fillText(…, size * 0.54)` with `textBaseline = "middle"`). */
    const val MIDDLE = 0.54f

    fun png(context: Context, idea: RoomIconIdeas.Idea): ByteArray {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(idea.tint.color.toArgb())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = idea.tint.ink.toArgb()
            textAlign = Paint.Align.CENTER
            textSize = textSize(idea)
            typeface = if (idea.kind == RoomIconIdeas.Kind.Emoji) {
                Typeface.DEFAULT
            } else {
                ResourcesCompat.getFont(context, R.font.inter_variable) ?: Typeface.DEFAULT
            }
            if (idea.kind == RoomIconIdeas.Kind.Initials) fontVariationSettings = "'wght' 600"
        }
        val metrics = paint.fontMetrics
        val baseline = SIZE * MIDDLE - (metrics.ascent + metrics.descent) / 2
        canvas.drawText(idea.text, SIZE / 2f, baseline, paint)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }
}
