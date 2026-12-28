package cx.deco.android.core.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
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

/**
 * Window widths where the layout changes (Material's window size classes). The room's own widths (a pane beside the
 * chat, the threads sidebar) are features/room `RoomShell`; the rail's tablet width is navigation `ShellNav.WIDE_DP`.
 */
object WindowWidth {
    /**
     * Below this a phone (Material "compact"): a room fills the screen (navigation.rail: the rail stays on the Inbox)
     * and a message stacks (room-shell.phone-layout: its face on the name line, its text under it at the inset).
     */
    const val COMPACT_DP = 600
}

/** Faces and room icons, by where they sit. */
object AvatarSize {
    /** The seen faces under a message. */
    val xs = 16.dp
    /** Inline with text: a mention, a thread row, a chip. */
    val sm = 24.dp
    /** The room's face in its top bar (web RoomHeader on a phone, room-shell.phone-layout). */
    val bar = 36.dp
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

/**
 * room-shell.phone-layout: the room on a phone, measure by measure from the web (`max-md:`; decocms/chat
 * `chat/Message.svelte`, `room-shell/shape.ts`, `composer/shape.ts`, `room-shell/RoomHeader.svelte`), as written in
 * chat-ux `areas/room-shell/phone-layout.md`. The message, the composer and the room's top bar read these.
 */
object RoomLayout {
    /** A message's side margin: the list's 16 + the message's own 12. */
    val messageInset = 28.dp
    /** A message's face to its text: the text starts at 28 + 40 + 16 = 84 from the edge (`MESSAGE_ROW gap-4`). */
    val faceGap = 16.dp
    /**
     * A stacked message ([stacked]: a phone; thread c3eb34b6): the face is 28 and sits on the name line, 8 before the
     * name; the text goes under it at the inset (28), the whole width. The agent's tile, the quote's line, the skeleton
     * and a call's line follow the same face column.
     */
    val stackedFace = 28.dp
    val stackedFaceGap = Spacing.md

    /** Whether a message stacks in a window [widthDp] wide: below [WindowWidth.COMPACT_DP] (a phone). Wider keeps 84. */
    fun stacked(widthDp: Int): Boolean = widthDp < WindowWidth.COMPACT_DP

    /** The face column at this width: the face's size and its gap to the name. */
    fun face(stacked: Boolean) = if (stacked) stackedFace else AvatarSize.message
    fun faceGap(stacked: Boolean) = if (stacked) stackedFaceGap else faceGap
    /** Above a new group (face and name): `mt-5 pt-1`. Also the gap the seen faces hang in. */
    val groupTop = 24.dp
    /**
     * Above the same person's next message in a run: none (web Message.svelte `pt-0`, Gimenes): its first line comes
     * one line after the last line of the message before it, like a new line of the same message.
     */
    val followTop = 0.dp
    /** Between a message's media (image, choices, a thread card) and the row of chips and faces under it (`mt-2`). */
    val underMedia = 8.dp
    /**
     * Under a body that ends in a block (an agent's choices, a card, a poll) when no row of chips or faces follows
     * (web `pb-2`): the next message of the same author has no gap of its own ([followTop]).
     */
    val underBlock = Spacing.md
    /** Between a message's parts: head, text, files, reactions (`space-y-1`). */
    val parts = 4.dp
    /** The author's name to the time. */
    val nameTime = 8.dp
    /** Under the last message, before the composer. */
    val listEnd = 24.dp
    /** An agent's tile corner (40 square) and the face of the person it speaks for, on its corner. */
    val agentCorner = 14.dp
    val agentPerson = 20.dp
    val agentPersonOut = 6.dp
    /** A reaction chip's height; the seen faces' row is as tall. */
    val chip = 24.dp
    /** A reply's quote line, above the head. */
    val quoteLine = 22.dp
    /** The file card's corner, its widest, and an image's sizes. */
    val fileCorner = 18.dp
    val fileMax = 448.dp
    val imageMin = 220.dp
    val imageMax = 320.dp
    val imageMaxHeight = 260.dp

    /** The strip under the chat that holds the composer (`COMPOSER_FRAME px-3 pt-1 pb-3`). */
    val composerSide = 12.dp
    val composerTop = 4.dp
    val composerBottom = 12.dp
    /** The composer's field (`rounded-3xl`) and its row of controls (`COMPOSER_ROW min-h-14 px-1.5 py-3`). */
    val fieldCorner = 24.dp
    val fieldRow = 56.dp
    val fieldRowSide = 6.dp
    val fieldRowVertical = 12.dp
    /** How tall the text grows before it scrolls (`max-h-40`). */
    val fieldMax = 160.dp
    /** A round control inside the field: +, emoji, mic, send. */
    val fieldControl = 32.dp

    /** The room's top bar: a round button (back, Doc, Pessoas, busca, ⋮) and the room icon's corner. */
    val barControl = ControlSize.iconButton
    val barIconCorner = 11.dp
}

/** Touch targets (Material: 48 dp minimum; web phone rows 44–48 px). */
object TouchSize {
    val min = 48.dp
}

/**
 * Heights of controls, so things that sit side by side are the same size (web `lib/studio/button.ts`, `input.ts`
 * and the phone's home bar). A control smaller than [TouchSize.min] still takes a 48 dp touch area.
 */
object ControlSize {
    /** A round icon button in a bar or a header (web `size-10`: Home's +, the room's top bar). */
    val iconButton = 40.dp
    /** A filter chip (web `h-8`: Home's Todas / Não lidas). */
    val chip = 32.dp
    /** A text button, filled or outlined (web `lg`, `h-10`, a pill). */
    val button = 40.dp
    /** A one-line field (web phone search `h-11`). */
    val field = 44.dp
    /** A row of a menu (the thread's ⋮ on a phone: at least 44 tall, deco.chat msg 3266). */
    val menuItem = 44.dp
}

/**
 * Counts and dots (core/ui `DecoBadge`, `DecoDot`). One digit is a circle of the height; more is a pill with full
 * radius. web: `ChatRowEnd` (unread, "@": `h-5 min-w-5 px-1.5`), `Count` (what waits on you: `h-[1.125rem] px-1`),
 * `railBadges.ts` (`RAIL_COUNT`: `h-4 min-w-4 px-1`).
 */
object BadgeSize {
    /** The unread count and the "@" at the end of a chat row. */
    val md = 20.dp
    /** What waits on you: the red count on a room's face, a folder, a thread. */
    val sm = 18.dp
    /** On a small face: the count on your own photo in a header. */
    val xs = 16.dp
    /** A status dot on a small tile (web `size-2.5`). Never "unread": that is a number or a bold title. */
    val dot = 10.dp
    /** Online or not, beside a small mark such as ✻: core/ui Avatar's smallest dot (it grows to size / 4 on faces above 32). */
    val presence = 8.dp
    /** The ring that lifts a badge off the face it sits on (web `ring-2`). */
    val ring = 2.dp
}

/**
 * navigation.rail on the phone (web AppNavigation / RailPill, Discord's servers column): the column, its tiles and
 * the mark on its left edge.
 */
object RailLayout {
    /** The column beside the room (Discord's 72). */
    val width = 72.dp
    /** A room, a DM or the cube: a 48 touch target that is also the icon. */
    val tile = 48.dp
    /** Between two tiles. */
    val gap = 8.dp
    /** The colour run's backdrop around its tiles. */
    val runPadding = 6.dp
    /** An open folder's block and the starred rooms' (web `rounded-[1.0625rem]`, mock "rail-ajuste" A, decocms/chat#1575). */
    val openFolderRadius = 17.dp
    /** The edge mark: 4 wide; the open room's bar, a dot for news. */
    val pillWidth = 4.dp
    val pillSelected = 36.dp
    val pillDot = 8.dp
    /** navigation.rail-active: the "+N" chip (web RailQuiet `h-7 w-9 rounded-[0.6875rem]`), 10 above it (`mt-2.5`). */
    val quietWidth = 36.dp
    val quietHeight = 28.dp
    val quietRadius = 11.dp
    /** The strip by a full-screen thread's left edge that pulls the rail over it. */
    val edge = 24.dp
    /** How far the finger travels before the rail comes. */
    val edgePull = 48.dp
}

/** [RoomLayout.stacked] for this window (the screen's width, not the pane's: a tablet keeps the classic row). */
@Composable
@ReadOnlyComposable
fun stackedMessages(): Boolean = RoomLayout.stacked(LocalConfiguration.current.screenWidthDp)
