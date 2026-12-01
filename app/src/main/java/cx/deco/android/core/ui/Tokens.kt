package cx.deco.android.core.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * The app's one size scale, from the web (decocms/chat `web/styles/tailwind.css`, its 4 px spacing grid, radii and
 * `features/room-shell/shape.ts`) and checked against chat-ios. Use these instead of a bare `N.dp`, so the same
 * kind of thing has the same size on every screen. A size that is not here is a new token, not a literal.
 * Text sizes are the theme's typography (designsystem `DecoTypography`), which follows the same web scale.
 */
object Spacing {
    /** `0.5`: hairline gaps inside a chip. */
    val xxs = 2.dp
    /** `1`: an icon and its label, stacked lines. */
    val xs = 4.dp
    /** `1.5`. */
    val sm = 6.dp
    /** `2`: items in a row, a chip's padding. */
    val md = 8.dp
    /** `3`: a card's padding, rows of a section. */
    val lg = 12.dp
    /** `4`: the screen's side margin, a message's face to its text. */
    val xl = 16.dp
    /** `5`. */
    val xxl = 20.dp
    /** `6`: between sections. */
    val xxxl = 24.dp
    /** `8`: an empty state's air. */
    val huge = 32.dp

    /** The side margin of every screen and list (web `px-4`). */
    val screen = xl
}

/** Corners (web `--radius-*`). */
object Radius {
    /** `rounded-xs`: a progress bar, a tag. */
    val xs = 4.dp
    /** `rounded-sm`: a small chip, a pressed face stack. */
    val sm = 6.dp
    /** `rounded-md`: inline code, a thumbnail. */
    val md = 8.dp
    /** `rounded-control` / `rounded-lg`: buttons, fields, menus, bubbles. */
    val control = 10.dp
    /** `rounded-xl`: a card in a message, an attachment. */
    val card = 14.dp
    /** `rounded-surface`: a sheet, a panel, a big card. */
    val surface = 16.dp

    val controlShape = RoundedCornerShape(control)
    val cardShape = RoundedCornerShape(card)
    val surfaceShape = RoundedCornerShape(surface)
    val pill = CircleShape
}

/** Icons (web `size-3`…`size-6`; Material's own default is [lg]). */
object IconSize {
    /** Inside a chip or a footer line. */
    val xs = 12.dp
    /** Beside small text (`size-4`, the web's default in buttons). */
    val sm = 16.dp
    /** In a toolbar or a list row (`size-5`). */
    val md = 20.dp
    /** A top bar's or an IconButton's own icon. */
    val lg = 24.dp
}

/** Faces and room icons, by where they sit. */
object AvatarSize {
    /** The seen faces under a message. */
    val xs = 16.dp
    /** Inline with text: a mention, a thread row, a chip. */
    val sm = 24.dp
    /** The room's face in its top bar. */
    val bar = 28.dp
    /** A person or room in a picker or a pane's list (Pessoas, Encaminhar, Nova mensagem). */
    val list = 36.dp
    /** A message's author (web `MESSAGE_AVATAR`, 40 px). */
    val message = 40.dp
    /** A conversation in the Home list. */
    val row = 48.dp
    /** The head of a sheet or of Configurações. */
    val header = 56.dp
    /** The person card. */
    val hero = 72.dp
}

/** Touch targets (Material: 48 dp minimum; web phone rows 44–48 px). */
object TouchSize {
    val min = 48.dp
}
