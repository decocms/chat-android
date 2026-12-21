package cx.deco.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * ds.elevation: the web's shadows (`tailwind.css` `--vb-shadow-*`, light in `:root`, dark in `[data-theme="dark"]`),
 * layer by layer, as CSS box-shadows (x, y, blur, spread, color). A ring layer (spread with no blur) is the edge.
 * Use [decoShadow] instead of Material's `shadowElevation`, whose ambient/spot shadows the web does not have.
 */
object Elevation {
    /** One CSS box-shadow layer. */
    data class Layer(val y: Int, val blur: Int, val spread: Int, val color: Color)

    enum class Level { Xs, Sm, Md, Lg, Edge, EdgeRaised, Soft, Lift, Glass }

    private val lightRing = Layer(0, 0, 1, Color(0x1C000000))
    private val lightDrop = Layer(1, 2, 0, Color(0x0D000000))

    val light: Map<Level, List<Layer>> = mapOf(
        // oklch(0% 0 0 / a) is black at alpha a.
        Level.Xs to listOf(Layer(1, 2, 0, Color.Black.copy(alpha = 0.03f))),
        Level.Sm to listOf(Layer(2, 4, 0, Color.Black.copy(alpha = 0.04f)), Layer(1, 2, 0, Color.Black.copy(alpha = 0.02f))),
        Level.Md to listOf(Layer(4, 12, 0, Color.Black.copy(alpha = 0.06f)), Layer(2, 4, 0, Color.Black.copy(alpha = 0.04f))),
        Level.Lg to listOf(Layer(8, 32, 0, Color.Black.copy(alpha = 0.08f)), Layer(4, 12, 0, Color.Black.copy(alpha = 0.06f))),
        Level.Edge to listOf(lightRing, lightDrop),
        Level.EdgeRaised to listOf(lightRing, Layer(1, 2, 0, Color(0x0D000000)), Layer(4, 12, 0, Color(0x0F000000))),
        Level.Soft to listOf(Layer(0, 0, 1, Color(0x08000000)), Layer(1, 2, 0, Color(0x08000000)), Layer(8, 24, 0, Color(0x0F000000))),
        Level.Lift to listOf(Layer(0, 0, 1, Color(0x0A000000)), Layer(1, 2, 0, Color(0x0D000000)), Layer(4, 12, 0, Color(0x0F000000))),
        Level.Glass to listOf(Layer(0, 0, 1, Color(0x0D000000)), Layer(2, 6, 0, Color(0x08000000)), Layer(24, 64, 0, Color(0x1A000000))),
    )

    /** Dark: the edge ring is the border token; drops are deeper. */
    private val darkRing = Layer(0, 0, 1, DecoColors.Dark.border)

    val dark: Map<Level, List<Layer>> = light + mapOf(
        Level.Edge to listOf(darkRing, Layer(2, 2, 0, Color(0x1A000000)), Layer(4, 4, 0, Color(0x1A000000)), Layer(8, 8, 0, Color(0x1A000000))),
        Level.EdgeRaised to listOf(darkRing, Layer(4, 8, 0, Color(0x26000000)), Layer(16, 32, -8, Color(0x40000000))),
        Level.Soft to listOf(darkRing, Layer(8, 24, 0, Color(0x40000000))),
        Level.Lift to listOf(darkRing, Layer(4, 12, 0, Color(0x33000000))),
        Level.Glass to listOf(Layer(0, 0, 1, Color(0x40000000)), Layer(24, 64, 0, Color(0x66000000))),
    )

    @Composable
    @ReadOnlyComposable
    fun layers(level: Level): List<Layer> = (if (LocalDecoDark.current) dark else light).getValue(level)
}

/** Draws the web's shadow [level] behind the content, in [shape]. */
@Composable
fun Modifier.decoShadow(level: Elevation.Level, shape: Shape = RectangleShape): Modifier =
    Elevation.layers(level).fold(this) { m, layer ->
        // CSS blur is twice the Gaussian sigma's radius; Compose's Shadow.radius is the blur radius.
        m.dropShadow(shape, Shadow(radius = layer.blur.dp, spread = layer.spread.dp, color = layer.color, offset = DpOffset(0.dp, layer.y.dp)))
    }
