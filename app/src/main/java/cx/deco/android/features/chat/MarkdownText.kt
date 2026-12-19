package cx.deco.android.features.chat

import cx.deco.android.core.ui.Radius
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.RoomColors
import cx.deco.android.designsystem.decoDark
import androidx.compose.runtime.ReadOnlyComposable
import cx.deco.android.designsystem.DecoColors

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
    is Chip.Link -> chip.to.label(linkTexts())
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
fun inline(text: String, visibleLinks: Set<Int>? = null): AnnotatedString {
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
    return remember(spans, labels, muted, mutedText, link, mine, env.onLink, visibleLinks) {
        buildAnnotatedString {
            for (span in spans) {
                val style = SpanStyle(
                    fontWeight = if (span.bold || span.mention || span.chip != null) FontWeight.SemiBold else null,
                    fontStyle = if (span.italic) FontStyle.Italic else null,
                    fontFamily = if (span.code) FontFamily.Monospace else null,
                    background = if (span.code || span.chip != null) muted else Color.Unspecified,
                    textDecoration = if (span.strike) TextDecoration.LineThrough else null,
                    color = if (span.mine || span.room) mine else Color.Unspecified,
                    fontSize = if (span.code) 0.92.em() else androidx.compose.ui.unit.TextUnit.Unspecified,
                )
                // "Sala privada" is no link (web AppLinkChip.svelte: a span, muted, with a lock).
                val private = (span.chip as? Chip.Link)?.to == LinkResolution.Private
                val url = span.link.takeUnless { private }
                val shown = span.chip?.let { " ${labels[it]} " } ?: span.text
                if (private) {
                    withStyle(style.merge(SpanStyle(color = mutedText))) { append(shown) }
                } else if (url != null) {
                    val linkStyle = if (span.chip != null) style else style.merge(SpanStyle(color = link))
                    if (visibleLinks == null || length in visibleLinks) {
                        withLink(LinkAnnotation.Clickable(url, TextLinkStyles(linkStyle)) { env.onLink(url) }) { append(shown) }
                    } else {
                        withStyle(linkStyle) { append(shown) }
                    }
                } else {
                    withStyle(style) { append(shown) }
                }
            }
        }
    }
}

/** Keep the visible links in a partially clipped line block available to touch, keyboard and TalkBack. */
@Composable
internal fun FoldInlineText(text: String, modifier: Modifier = Modifier, style: TextStyle) {
    val viewport = LocalFoldViewport.current
    val annotated = inline(text)
    val links = remember(annotated) { annotated.getLinkAnnotations(0, annotated.length) }
    if (viewport == null || links.isEmpty()) {
        Text(annotated, modifier, style = style)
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
        inline(text, visibleLinks.value),
        modifier.then(bounds.modifier),
        style = style,
        onTextLayout = { currentLayout.value = it },
    )
}

private fun Double.em() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Em)

/** Message Markdown drawn as blocks. iOS: `MarkdownText`. */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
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
                is MarkdownBlock.Code -> Box(
                    Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(Radius.md))
                        .horizontalScroll(rememberScrollState()),
                ) {
                    // Code at bodySmall (13/18), monospace.
                    Text(block.text, Modifier.padding(Spacing.md + Spacing.xxs), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = color))
                }
                is MarkdownBlock.Table -> MarkdownTable(block, body)
            }
        }
    }
}

@Composable
private fun MarkdownTable(table: MarkdownBlock.Table, body: TextStyle) {
    val all = listOf(table.header) + table.rows
    val columns = all.maxOf { it.size }
    // Each column as wide as its longest cell, within reason; rows wrap together.
    val widths = (0 until columns).map { c -> (all.maxOf { it.getOrElse(c) { "" }.length } * 8 + 8).coerceIn(48, 240).dp }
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
