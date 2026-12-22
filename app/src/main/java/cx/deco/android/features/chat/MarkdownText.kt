package cx.deco.android.features.chat

import cx.deco.android.core.ui.Radius
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.chat.AppLinkNames
import cx.deco.android.core.chat.LinkResolution
import cx.deco.android.core.chat.ChipMark
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.ChatMark
import cx.deco.android.core.ui.RoomIcon
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.RoomColors
import cx.deco.android.designsystem.decoDark
import androidx.compose.runtime.ReadOnlyComposable
import cx.deco.android.designsystem.DecoColors
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import cx.deco.android.core.A11y
import cx.deco.android.designsystem.Card as DecoCard

/** The room's names for chips and mentions, and where a tapped link goes. */
data class RichEnv(val roomId: String = "", val context: RichContext = RichContext(), val hosts: Set<String> = setOf("chat.decocms.com"), val onLink: (String) -> Unit = {})

val LocalRichEnv = compositionLocalOf { RichEnv() }

/**
 * A link and your own mention in a message, from the web: `--vb-link` (#216BF2; on dark #739EFF, which reads on the
 * dark page: the light blue is ~3.5:1 there) and `--vb-brand-purple-text` (#6A58D6; on dark #A595FF).
 */
object RichColors {
    fun link(dark: Boolean): Color = if (dark) DecoColors.linkDark else DecoColors.link
    fun mine(dark: Boolean): Color = RoomColors.brandPurpleText(dark)

    /** [link] in the app's light or dark. */
    val link: Color @Composable @ReadOnlyComposable get() = link(decoDark())
    /** [mine] in the app's light or dark. */
    val mine: Color @Composable @ReadOnlyComposable get() = mine(decoDark())
}

/** Localized chip labels (iOS `chipLabel`). */
@Composable
fun chipLabel(chip: Chip): String = when (chip) {
    is Chip.GitHub -> "⌥ ${chip.label}"
    is Chip.File -> "📎 " + (chip.name ?: stringResource(R.string.chat_chip_file))
    Chip.Message -> "↪ " + stringResource(R.string.chat_chip_message)
    is Chip.Thread -> "# " + (chip.name ?: stringResource(R.string.chat_chip_thread))
    Chip.Dm -> "@ " + stringResource(R.string.chat_chip_dm)
    is Chip.Room -> "# " + (chip.name ?: stringResource(R.string.chat_chip_room))
    // With a mark (ChipMarks) the glyph is left out: the photo or the room's mark stands in front, as on the web.
    is Chip.Link -> if (chip.to.mark != null) chip.to.words(linkTexts()) else chip.to.label(linkTexts())
}

/** A link to this app, drawn in the brand purple (web AppLinkChip.svelte); "Sala privada" stays muted. */
private fun Chip.isAppLink(): Boolean = when (this) {
    is Chip.Link -> to != LinkResolution.Private
    Chip.Message, Chip.Dm, is Chip.Thread, is Chip.Room -> true
    is Chip.GitHub, is Chip.File -> false
}

/** Rich inline text and the chip marks in it ([marks]: the inline content ids, see [chipMarkContent]). */
data class RichInline(val text: AnnotatedString, val marks: Map<String, ChipMark> = emptyMap())

/**
 * The chips' marks as inline content (web AppLinkChip.svelte `Avatar`, size 2xs): the author's photo (or the chat's
 * mark), the room's mark, the DM's person, on the chip's purple so the chip runs on. iOS `ChipMarks`.
 */
@Composable
private fun chipMarkContent(marks: Map<String, ChipMark>): Map<String, InlineTextContent> {
    if (marks.isEmpty()) return emptyMap()
    val chip = ChipColors.background
    return remember(marks, chip) {
        marks.mapValues { (_, mark) ->
            InlineTextContent(Placeholder(1.05.em(), 1.2.em(), PlaceholderVerticalAlign.TextCenter)) {
                BoxWithConstraints(Modifier.fillMaxSize().background(chip), contentAlignment = Alignment.CenterEnd) {
                    val size = minOf(maxWidth, maxHeight * 0.8f)
                    ChipMarkView(mark, size)
                }
            }
        }
    }
}

@Composable
private fun ChipMarkView(mark: ChipMark, size: Dp) {
    when (mark) {
        ChipMark.Chat -> ChatMark(size)
        is ChipMark.Person -> Avatar(email = mark.email, name = mark.name, size = size, photoVersion = mark.photo)
        is ChipMark.Room -> RoomIcon(roomId = mark.id, title = mark.title, icon = mark.icon, tint = null, size = size, corner = size * 0.3f)
    }
}

/** An app link's chip: web `bg-brand-purple/15 text-brand-purple-text` (--vb-brand-purple is #a595ff in both themes). */
object ChipColors {
    val background: Color = RoomColors.brandPurple.copy(alpha = 0.15f)
    val text: Color @Composable @ReadOnlyComposable get() = RoomColors.brandPurpleText(decoDark())
}

/** The words of a named app-link chip (web AppLinkChip.svelte). */
@Composable
fun linkTexts(): LinkResolution.Texts = LinkResolution.Texts(
    callChat = stringResource(R.string.chat_chip_call),
    you = stringResource(R.string.chat_chip_you),
    inWord = stringResource(R.string.chat_chip_in),
    privateRoom = stringResource(R.string.chat_chip_private),
)

/** Inline Markdown as an AnnotatedString; links are tappable through [RichEnv.onLink]. */
@Composable
fun inline(text: String, visibleLinks: Set<Int>? = null): RichInline {
    val env = LocalRichEnv.current
    // rich-text.app-links: the room's own answers first, then the server's (AppLinkNames, observed, so a chip gets its
    // name when the answer comes).
    val answers by AppLinkNames.shared.answers.collectAsStateWithLifecycle()
    val context = remember(env.context, answers) {
        if (answers.isEmpty()) env.context else env.context.copy(links = answers + env.context.links)
    }
    val spans = remember(text, context, env.hosts) { InlineMarkdown.parse(text, context, env.hosts) }
    // Ask once for each link the room's state can't name (web linkResolver.ts `request`).
    LaunchedEffect(text, env.hosts) {
        for (target in ChatLink.targets(spans, env.hosts)) {
            AppLinkNames.shared.request(target, env.context.links)
        }
    }
    val labels = spans.mapNotNull { it.chip }.distinct().associateWith { chipLabel(it) }
    val muted = MaterialTheme.colorScheme.surfaceVariant
    val mutedText = MaterialTheme.colorScheme.onSurfaceVariant
    val link = RichColors.link
    val mine = RichColors.mine
    val purple = ChipColors.text
    return remember(spans, labels, muted, mutedText, link, mine, purple, env.onLink, visibleLinks) {
        val marks = mutableMapOf<String, ChipMark>()
        val built = buildAnnotatedString {
            for (span in spans) {
                val appLink = span.chip?.isAppLink() == true
                val mark = (span.chip as? Chip.Link)?.to?.mark
                val style = SpanStyle(
                    fontWeight = if (span.bold || span.mention || span.chip != null) FontWeight.SemiBold else null,
                    fontStyle = if (span.italic) FontStyle.Italic else null,
                    fontFamily = if (span.code) cx.deco.android.designsystem.DecoFonts.mono else null,
                    background = when {
                        appLink -> ChipColors.background
                        span.code || span.chip != null -> muted
                        else -> Color.Unspecified
                    },
                    textDecoration = if (span.strike) TextDecoration.LineThrough else null,
                    color = if (appLink) purple else if (span.mine || span.room) mine else Color.Unspecified,
                    fontSize = if (span.code) 0.92.em() else androidx.compose.ui.unit.TextUnit.Unspecified,
                )
                // "Sala privada" is no link (web AppLinkChip.svelte: a span, muted, with a lock).
                val private = (span.chip as? Chip.Link)?.to == LinkResolution.Private
                val url = span.link.takeUnless { private }
                val shown = span.chip?.let { " ${labels[it]} " } ?: span.text
                // rich-text.app-links: the chip's mark goes in front of its words (" [mark] words ").
                fun AnnotatedString.Builder.chip() {
                    if (mark != null) {
                        val id = "chipmark:${marks.size}"
                        marks[id] = mark
                        append(" ")
                        appendInlineContent(id, "\uFFFD")
                    }
                    append(shown)
                }
                if (private) {
                    withStyle(style.merge(SpanStyle(color = mutedText))) { append(shown) }
                } else if (url != null) {
                    val linkStyle = if (span.chip != null) style else style.merge(SpanStyle(color = link))
                    if (visibleLinks == null || length in visibleLinks) {
                        withLink(LinkAnnotation.Clickable(url, TextLinkStyles(linkStyle)) { env.onLink(url) }) { chip() }
                    } else {
                        withStyle(linkStyle) { chip() }
                    }
                } else {
                    withStyle(style) { chip() }
                }
            }
        }
        RichInline(built, marks)
    }
}

/** Keep the visible links in a partially clipped line block available to touch, keyboard and TalkBack. */
@Composable
internal fun FoldInlineText(text: String, modifier: Modifier = Modifier, style: TextStyle) {
    val viewport = LocalFoldViewport.current
    val rich = inline(text)
    val annotated = rich.text
    val marks = chipMarkContent(rich.marks)
    val links = remember(annotated) { annotated.getLinkAnnotations(0, annotated.length) }
    if (viewport == null || links.isEmpty()) {
        Text(annotated, modifier, style = style, inlineContent = marks)
        return
    }
    val bounds = remember { FoldBounds() }
    val currentLayout = remember(annotated) { mutableStateOf<TextLayoutResult?>(null) }
    val visibleLinks = remember(viewport, bounds, links, currentLayout) {
        derivedStateOf<Set<Int>> {
            val result = currentLayout.value
            if (result == null || bounds.height == 0) {
                emptySet()
            } else {
                val visibleHeight = viewport.visibleHeight(bounds)
                links.filter { link ->
                    val line = result.getLineForOffset(link.end - 1)
                    result.getLineBottom(line) <= visibleHeight
                }.mapTo(mutableSetOf()) { it.start }
            }
        }
    }
    Text(
        inline(text, visibleLinks.value).text,
        modifier.then(bounds.modifier),
        style = style,
        inlineContent = marks,
        onTextLayout = { currentLayout.value = it },
    )
}

private fun Double.em() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Em)

/**
 * Message Markdown drawn as blocks. iOS: `MarkdownText`. [doc]: the doc in read mode (features/docs `DocMarkdownText`),
 * where a table can read as cards ([DocTable]); a message, a question and a file keep the table as it is.
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface, doc: Boolean = false) {
    val jumbo = MarkdownBlock.jumboCount(text)
    if (jumbo > 0) {
        // room-shell.phone-layout: one emoji 31, two or three 24 (web text-3xl / text-2xl on a phone).
        Text(text.trim(), modifier.testTag("jumbo"), style = if (jumbo == 1) MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Normal) else MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Normal))
        return
    }
    val blocks = remember(text) { MarkdownBlock.parse(text) }
    val body = MaterialTheme.typography.bodyLarge.copy(color = color)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (block in blocks) {
            when (block) {
                is MarkdownBlock.Paragraph -> FoldInlineText(block.text, style = body)
                is MarkdownBlock.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(block.marker, style = body.copy(color = muted))
                    FoldInlineText(block.text, style = body)
                }
                // # in the type scale: titleLarge (20), ## titleMedium (17, the message's size), deeper the body, all bold.
                is MarkdownBlock.Heading -> FoldInlineText(
                    block.text,
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> body
                    }.copy(color = color, fontWeight = FontWeight.Bold),
                )
                is MarkdownBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
                    FoldInlineText(block.text, Modifier.padding(start = 10.dp), style = body.copy(color = muted))
                }
                is MarkdownBlock.Code -> CodeBlock(block.text, color)
                is MarkdownBlock.Table -> if (doc) DocTable(block, body) else MarkdownTable(block, body)
            }
        }
    }
}

/**
 * rich-text.code-copy (web rich-text/CodeBlock.svelte): a code block that scrolls sideways, with "Copiar código" at its
 * top right, always shown on a touch screen; after a copy it is a check ("Copiado") for 2 s.
 */
@Composable
private fun CodeBlock(code: String, color: Color) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var copied by androidx.compose.runtime.saveable.rememberSaveable(code) { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(COPIED_MS)
            copied = false
        }
    }
    Box(Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(Radius.md)).testTag("chat.code")) {
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            // Code at bodySmall (13/18), monospace; room on the right for the button.
            Text(
                code,
                Modifier.padding(start = Spacing.md + Spacing.xxs, top = Spacing.md + Spacing.xxs, bottom = Spacing.md + Spacing.xxs, end = 40.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = cx.deco.android.designsystem.DecoFonts.mono, color = color),
            )
        }
        androidx.compose.material3.IconButton(
            onClick = { copy(context, code); copied = true },
            modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.xs).size(28.dp)
                .background(MaterialTheme.colorScheme.background, androidx.compose.foundation.shape.CircleShape)
                .testTag(if (copied) "chat.code.copied" else "chat.code.copy"),
        ) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(if (copied) R.drawable.ic_chat_check else R.drawable.ic_chat_copy),
                stringResource(if (copied) R.string.chat_code_copied else R.string.chat_code_copy),
                Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** web CodeBlock.svelte: the check stays 2 s. */
private const val COPIED_MS = 2_000L

/** Each column as wide as its longest cell, within reason; rows wrap together. */
private fun tableWidths(all: List<List<String>>, columns: Int): List<Dp> =
    (0 until columns).map { c -> (all.maxOf { it.getOrElse(c) { "" }.length } * 8 + 8).coerceIn(48, 240).dp }

@Composable
private fun MarkdownTable(table: MarkdownBlock.Table, body: TextStyle) {
    val all = listOf(table.header) + table.rows
    val columns = all.maxOf { it.size }
    val widths = tableWidths(all, columns)
    Box(
        Modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(Radius.md))
            .horizontalScroll(rememberScrollState()),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            all.forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (c in 0 until columns) {
                        FoldInlineText(
                            row.getOrElse(c) { "" },
                            Modifier.width(widths[c]),
                            // A table at text-sm (labelLarge, 14/20), the header row semibold.
                            style = MaterialTheme.typography.labelLarge.copy(color = body.color, fontWeight = if (r == 0) FontWeight.SemiBold else FontWeight.Normal),
                        )
                    }
                }
                if (r == 0) HorizontalDivider()
            }
        }
    }
}

/** documents.table-cards: below this width the doc's pane reads a wide table as cards. */
private val DOC_TABLE_CARDS_BELOW = 600.dp

/**
 * documents.table-cards (deco.chat unified f1559c1d): in the doc, on a pane under 600 dp, a GFM table (the `|---|`
 * line) with 3+ columns and 1+ body row reads as cards: a card per row, its 1st cell the title, the other columns
 * label and value. "Tabela" goes back to the grid, which scrolls sideways with the 1st column fixed. Any other table
 * is drawn as in a message. Only the drawing changes: the doc's Markdown (and "Copiar doc") stays as it is.
 */
@Composable
private fun DocTable(table: MarkdownBlock.Table, body: TextStyle) {
    val columns = (listOf(table.header) + table.rows).maxOf { it.size }
    if (!table.ruled || columns < 3 || table.rows.isEmpty()) {
        MarkdownTable(table, body)
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= DOC_TABLE_CARDS_BELOW) {
            MarkdownTable(table, body)
        } else {
            // Per table, kept while the doc stays open (and across a rotation).
            var cards by rememberSaveable(table) { mutableStateOf(true) }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TableViewToggle(cards) { cards = it }
                }
                if (cards) TableCards(table, columns, body) else StickyTable(table, columns, body)
            }
        }
    }
}

/**
 * ds.toggle-group, segmented `sm`: a `muted` track (padding 2), the chosen item on a pill (`background`; on dark
 * `accent`), 14 medium. Its own tap: the doc's "tap opens the editor" never sees it.
 */
@Composable
private fun TableViewToggle(cards: Boolean, onChange: (Boolean) -> Unit) {
    val dark = decoDark()
    val pill = if (dark) DecoColors.Dark.accent else DecoColors.Light.background
    val label = stringResource(R.string.doc_table_view)
    DisableSelection {
        Row(
            Modifier.testTag(A11y.Doc.TABLE_TOGGLE)
                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                .padding(Spacing.xxs)
                .semantics { contentDescription = label }
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xxs),
        ) {
            for ((value, text) in listOf(true to R.string.doc_table_cards, false to R.string.doc_table_grid)) {
                val on = cards == value
                Box(
                    Modifier.height(28.dp)
                        .clip(CircleShape)
                        .background(if (on) pill else Color.Transparent, CircleShape)
                        .selectable(selected = on, role = Role.Tab) { onChange(value) }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(text),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * A card per body row (ds.card, `rounded-xl` 14 as a card in a message): the 1st cell as the title (15 medium; empty:
 * "Linha N"), then each other column as label (12, muted) and value (14). The labels repeat on every card, so they are out of the selection: a copied card
 * reads as its cells. A plain Column, as the rest of the doc (it scrolls in the pane's own scroll): 100 rows are 100
 * light cards, no nested lazy list.
 */
@Composable
private fun TableCards(table: MarkdownBlock.Table, columns: Int, body: TextStyle) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val title = MaterialTheme.typography.titleSmall.copy(color = body.color, fontWeight = FontWeight.Medium)
    val label = MaterialTheme.typography.labelMedium.copy(color = muted, fontWeight = FontWeight.Normal, lineHeight = 20.sp)
    val value = MaterialTheme.typography.labelLarge.copy(color = body.color, fontWeight = FontWeight.Normal)
    Column(Modifier.fillMaxWidth().testTag(A11y.Doc.TABLE_CARDS), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        table.rows.forEachIndexed { r, row ->
            DecoCard(Modifier.fillMaxWidth(), shape = Radius.cardShape) {
                Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    val head = row.getOrElse(0) { "" }
                    if (head.isBlank()) {
                        Text(stringResource(R.string.doc_table_untitled, r + 1), style = title.copy(color = muted))
                    } else {
                        FoldInlineText(head, style = title)
                    }
                    for (c in 1 until columns) {
                        val cell = row.getOrElse(c) { "" }
                        // An empty cell adds no line: the card shows what the row has.
                        if (cell.isBlank()) continue
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                            val name = table.header.getOrElse(c) { "" }
                            DisableSelection {
                                if (name.isBlank()) {
                                    Text(stringResource(R.string.doc_table_column, c + 1), Modifier.width(84.dp), style = label)
                                } else {
                                    FoldInlineText(name, Modifier.width(84.dp), style = label)
                                }
                            }
                            FoldInlineText(cell, Modifier.weight(1f), style = value)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The grid with the 1st column fixed: each row is the 1st cell, then the other cells in a sideways scroll that every
 * row shares (one [rememberScrollState]), so the columns move together; a fade at the right edge while more is there.
 */
@Composable
private fun StickyTable(table: MarkdownBlock.Table, columns: Int, body: TextStyle) {
    val all = listOf(table.header) + table.rows
    val widths = tableWidths(all, columns)
    val first = widths[0].coerceAtMost(140.dp)
    val scroll = rememberScrollState()
    val fill = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f).compositeOver(MaterialTheme.colorScheme.background)
    val line = MaterialTheme.colorScheme.outline
    // The 1st column's edge: a 1 px line drawn on each row, so it is as tall as the row.
    val edge = 10.dp + first + 10.dp
    Column(
        Modifier.fillMaxWidth().testTag(A11y.Doc.TABLE_GRID)
            .background(fill, RoundedCornerShape(Radius.md))
            .padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        all.forEachIndexed { r, row ->
            val style = MaterialTheme.typography.labelLarge.copy(color = body.color, fontWeight = if (r == 0) FontWeight.SemiBold else FontWeight.Normal)
            Row(Modifier.fillMaxWidth().drawBehind { drawLine(line, Offset(edge.toPx(), 0f), Offset(edge.toPx(), size.height), 1.dp.toPx()) }) {
                FoldInlineText(row.getOrElse(0) { "" }, Modifier.padding(horizontal = 10.dp).width(first), style = style)
                Box(Modifier.weight(1f)) {
                    Row(Modifier.horizontalScroll(scroll).padding(start = 10.dp, end = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        for (c in 1 until columns) {
                            FoldInlineText(row.getOrElse(c) { "" }, Modifier.width(widths[c]), style = style)
                        }
                    }
                    if (scroll.canScrollForward) {
                        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                            Box(Modifier.fillMaxHeight().width(24.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, fill))))
                        }
                    }
                }
            }
            if (r == 0) HorizontalDivider()
        }
    }
}
