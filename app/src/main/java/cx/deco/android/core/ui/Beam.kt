package cx.deco.android.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform

/**
 * ds.avatar: a person without a picture shows a face drawn from their email (web `lib/components/boring.ts` `beam`,
 * Boring Avatars, MIT, ported as is): the same email always gives the same face, in deco's brand palette, on a
 * 36 × 36 canvas. Web `Avatar.svelte` `face` snippet; the seed is `avatarKey(email)` (trimmed, lower case).
 */
object Beam {
    val PALETTE = listOf("#d0ec1a", "#07401a", "#a595ff", "#ffc116", "#69daec", "#151042")

    data class Face(
        val background: String,
        val wrapper: String,
        val x: Double,
        val y: Double,
        val rotate: Int,
        val scale: Double,
        val wrapperRadius: Int,
        val face: String,
        val faceX: Double,
        val faceY: Double,
        val faceRotate: Int,
        val smile: Boolean,
        val mouth: Int,
        val leftEye: Int,
        val rightEye: Int,
    )

    fun key(email: String) = email.trim().lowercase()

    /** JS `hashCode`: 32-bit, then its absolute value (as a JS number, so -2^31 stays positive). */
    fun hash(name: String): Long {
        var h = 0
        for (c in name) h = (h shl 5) - h + c.code
        return kotlin.math.abs(h.toLong())
    }

    private fun digit(n: Long, place: Int): Long = (n / pow10(place)) % 10
    private fun pow10(p: Int): Long { var r = 1L; repeat(p) { r *= 10 }; return r }
    private fun even(n: Long, place: Int) = digit(n, place) % 2 == 0L
    private fun unit(n: Long, range: Int, place: Int? = null): Long {
        val value = n % range
        return if (place != null && place != 0 && digit(n, place) % 2 == 0L) -value else value
    }
    private fun pick(n: Long, colors: List<String>) = colors[(n % colors.size).toInt()]

    /** JS `contrast`: black on a light colour, white on a dark one (YIQ). */
    fun contrast(hex: String): String {
        val c = hex.removePrefix("#")
        val yiq = (299 * c.substring(0, 2).toInt(16) + 587 * c.substring(2, 4).toInt(16) + 114 * c.substring(4, 6).toInt(16)) / 1000.0
        return if (yiq >= 128) "#000000" else "#FFFFFF"
    }

    fun of(name: String, colors: List<String> = PALETTE): Face {
        val n = hash(name)
        val wrapper = pick(n, colors)
        val preX = unit(n, 10, 1)
        val x = if (preX < 5) preX + 4 else preX
        val preY = unit(n, 10, 2)
        val y = if (preY < 5) preY + 4 else preY
        val eyes = unit(n, 5).toInt()
        val faceX = if (x > 6) x / 2.0 else unit(n, 8, 1).toDouble()
        val faceY = if (y > 6) y / 2.0 else unit(n, 7, 2).toDouble()
        return Face(
            background = pick(n + 13, colors),
            wrapper = wrapper,
            x = x.toDouble(),
            y = y.toDouble(),
            rotate = unit(n, 360).toInt(),
            scale = 1 + unit(n, 3) / 10.0,
            wrapperRadius = if (even(n, 1)) 36 else 6,
            face = contrast(wrapper),
            faceX = faceX,
            faceY = faceY,
            faceRotate = unit(n, 10, 3).toInt(),
            smile = even(n, 2),
            mouth = 19 + unit(n, 3).toInt(),
            leftEye = 14 - eyes,
            rightEye = 20 + eyes,
        )
    }

    fun color(hex: String): Color = Color(("FF" + hex.removePrefix("#")).toLong(16))
}

/** The face [Beam.of] gives for [seed], filling its box (clip it to the avatar's shape). */
@Composable
fun BeamFace(seed: String, modifier: Modifier = Modifier) {
    val f = remember(seed) { Beam.of(Beam.key(seed)) }
    Canvas(modifier) {
        scale(size.minDimension / 36f, size.minDimension / 36f, pivot = Offset.Zero) {
            drawRect(Beam.color(f.background), size = Size(36f, 36f))
            withTransform({
                translate(f.x.toFloat(), f.y.toFloat())
                rotate(f.rotate.toFloat(), pivot = Offset(18f, 18f))
                scale(f.scale.toFloat(), f.scale.toFloat(), pivot = Offset.Zero)
            }) {
                drawRoundRect(Beam.color(f.wrapper), size = Size(36f, 36f), cornerRadius = CornerRadius(f.wrapperRadius.toFloat()))
            }
            withTransform({
                translate(f.faceX.toFloat(), f.faceY.toFloat())
                rotate(f.faceRotate.toFloat(), pivot = Offset(18f, 18f))
            }) {
                val ink = Beam.color(f.face)
                val y = f.mouth.toFloat()
                if (f.smile) {
                    // M15 y c2 1 4 1 6 0
                    val path = Path().apply { moveTo(15f, y); relativeCubicTo(2f, 1f, 4f, 1f, 6f, 0f) }
                    drawPath(path, ink, style = Stroke(1f, cap = StrokeCap.Round))
                } else {
                    // M13,y a1,0.75 0 0,0 10,0: the half ellipse under the line, filled.
                    val path = Path().apply { moveTo(13f, y); arcTo(Rect(13f, y - 3.75f, 23f, y + 3.75f), 180f, -180f, false); close() }
                    drawPath(path, ink)
                }
                drawRoundRect(ink, topLeft = Offset(f.leftEye.toFloat(), 14f), size = Size(1.5f, 2f), cornerRadius = CornerRadius(1f))
                drawRoundRect(ink, topLeft = Offset(f.rightEye.toFloat(), 14f), size = Size(1.5f, 2f), cornerRadius = CornerRadius(1f))
            }
        }
    }
}
