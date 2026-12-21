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
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas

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

    /** web boring.ts `marble`: a room's or an org's picture when it has no icon (80 × 80 canvas). */
    data class Part(val color: String, val x: Long, val y: Long, val scale: Double, val rotate: Long)
    data class Marble(val background: String, val first: Part, val second: Part)

    fun marble(name: String, colors: List<String> = PALETTE): Marble {
        val n = hash(name)
        fun part(i: Int) = Part(
            color = pick(n + i, colors),
            x = unit(n * (i + 1), 8, 1),
            y = unit(n * (i + 1), 8, 2),
            scale = 1.2 + unit(n * (i + 1), 4) / 10.0,
            rotate = unit(n * (i + 1), 360, 1),
        )
        val (a, b, c) = Triple(part(0), part(1), part(2))
        // As on the web, both shapes take the third part's scale.
        return Marble(a.color, b.copy(scale = c.scale), c)
    }

    const val MARBLE_FIRST = "M32.414 59.35L50.376 70.5H72.5v-71H33.728L26.5 13.381l19.057 27.08L32.414 59.35z"
    const val MARBLE_SECOND = "M22.216 24L0 46.75l14.108 38.129L78 86l-3.081-59.276-22.378 4.005 12.972 20.186-23.35 27.395L22.215 24z"
    /** feGaussianBlur stdDeviation 7, in canvas units. */
    const val MARBLE_BLUR = 7f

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

/** The marble [Beam.marble] gives for [seed] (web Avatar.svelte `marbled`), filling its box like `xMidYMid slice`. */
@Composable
fun MarbleFace(seed: String, modifier: Modifier = Modifier) {
    val m = remember(seed) { Beam.marble(seed) }
    val first = remember { androidx.compose.ui.graphics.vector.PathParser().parsePathString(Beam.MARBLE_FIRST).toPath() }
    val second = remember { androidx.compose.ui.graphics.vector.PathParser().parsePathString(Beam.MARBLE_SECOND).toPath() }
    Canvas(modifier) {
        val k = maxOf(size.width, size.height) / 80f
        translate((size.width - 80f * k) / 2f, (size.height - 80f * k) / 2f) {
            scale(k, k, pivot = Offset.Zero) {
                drawRect(Beam.color(m.background), size = Size(80f, 80f))
                fun shape(path: Path, part: Beam.Part, overlay: Boolean) = withTransform({
                    translate(part.x.toFloat(), part.y.toFloat())
                    rotate(part.rotate.toFloat(), pivot = Offset(40f, 40f))
                    scale(part.scale.toFloat(), part.scale.toFloat(), pivot = Offset.Zero)
                }) {
                    drawIntoCanvas { canvas ->
                        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = Beam.color(part.color).toArgb()
                            // feGaussianBlur stdDeviation 7 ≈ a blur radius of twice that.
                            maskFilter = android.graphics.BlurMaskFilter(Beam.MARBLE_BLUR * 2f, android.graphics.BlurMaskFilter.Blur.NORMAL)
                            if (overlay) xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.OVERLAY)
                        }
                        canvas.nativeCanvas.drawPath(path.asAndroidPath(), paint)
                    }
                }
                shape(first, m.first, overlay = false)
                shape(second, m.second, overlay = true)
            }
        }
    }
}
