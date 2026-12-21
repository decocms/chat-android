package cx.deco.android.designsystem

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import cx.deco.android.R

/**
 * ds.fonts: the web's faces (decocms/chat `tailwind.css` `--font-sans` "Inter var", `--font-mono` "CommitMono", the
 * files of `public/fonts/studio/`, SIL OFL 1.1), as variable TTFs in res/font.
 *
 * The web's weight scale is its own (`@theme` `--font-weight-*`): normal 400, medium 500, **semibold 500**, bold 600.
 * So a `FontWeight.SemiBold` here draws at 500 and `Bold` at 600, as `font-semibold` and `font-bold` do on the web.
 */
@OptIn(ExperimentalTextApi::class)
object DecoFonts {
    /** `--font-weight-*` of the web, by Compose weight: what each draws at. */
    val WEIGHTS: Map<FontWeight, Int> = mapOf(
        FontWeight.Normal to 400,
        FontWeight.Medium to 500,
        FontWeight.SemiBold to 500,
        FontWeight.Bold to 600,
    )

    private fun inter(weight: FontWeight) = Font(
        R.font.inter_variable,
        weight = weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(WEIGHTS.getValue(weight))),
    )

    private fun commit(weight: FontWeight) = Font(
        R.font.commit_mono,
        weight = weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(WEIGHTS.getValue(weight))),
    )

    /** `font-sans`: every text of the app. */
    val sans: FontFamily = FontFamily(WEIGHTS.keys.map(::inter))

    /** `font-mono`: code, a file's source, ids. */
    val mono: FontFamily = FontFamily(WEIGHTS.keys.map(::commit))
}
