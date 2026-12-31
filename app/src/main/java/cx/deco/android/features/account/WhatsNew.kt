package cx.deco.android.features.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.AppRelease
import cx.deco.android.core.ui.FailureLine
import cx.deco.android.designsystem.DecoButton
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.designsystem.IconButton
import cx.deco.android.features.chat.Warnings
import kotlinx.coroutines.CancellationException

/**
 * home.update-notes on a phone (Pam, deco.chat thread 1497d9bb msg 10775): no update banner here, only the "O que há de
 * novo" window, opened by Novidades in the guide's menu. The web's `WhatsNewDialog.svelte` as the phone sheet it becomes
 * there (decocms/chat#1762): Dex's launch art is the title, "O que há de novo" and the version on its sky, then one line
 * and one sentence per item; the art and the button stay, only the list scrolls. iOS: `WhatsNewSheet.swift` (decocms/chat-ios#270).
 */
object WhatsNew {
    /** Items in the window, at most (web releaseNotes.ts MAX). */
    const val MAX = 12

    /** One thing that is new: its line and, when the notes have one, its sentence ("" = none). */
    data class Item(val title: String, val desc: String)

    /** What the window shows: the newest notes' version and their items. */
    data class Content(val version: String, val items: List<Item>)

    /**
     * The items for phones ([AppRelease.Note.phone]) of the newest version, by number, that has any; in English when the
     * phone is and the notes have it, pt otherwise; a repeated line once, at most [MAX]. null: no news for a phone.
     */
    fun content(release: AppRelease?, english: Boolean): Content? =
        release?.notes?.sortedWith { a, b -> compareVersions(b.version, a.version) }?.firstNotNullOfOrNull { content(it, english) }

    private fun content(newest: AppRelease.Note, english: Boolean): Content? {
        val en = english && newest.en.isNotEmpty()
        val lines = if (en) newest.en else newest.pt
        val descs = if (en) newest.enDesc else newest.ptDesc
        val items = mutableListOf<Item>()
        lines.forEachIndexed { i, title ->
            val t = title.trim()
            if (newest.phone.getOrNull(i) == true && t.isNotEmpty() && items.size < MAX && items.none { it.title == t }) items += Item(t, descs.getOrNull(i)?.trim().orEmpty())
        }
        return if (items.isEmpty()) null else Content(newest.version, items)
    }

    /** "1.11.10" after "1.11.9": by number, part by part. */
    fun compareVersions(a: String, b: String): Int {
        val x = a.split(".").map { it.toIntOrNull() ?: 0 }
        val y = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrNull(i) ?: 0).compareTo(y.getOrNull(i) ?: 0)
            if (c != 0) return c
        }
        return 0
    }

    sealed interface Load {
        data object Loading : Load
        data class Ready(val content: Content?) : Load
        /** The notes could not be read (offline, a refusal, a body that doesn't decode): not the same as no notes. */
        data object Failed : Load
    }

    /** One read of the notes, and what the window shows for it; the reason of a failure only goes to the log. */
    suspend fun read(english: Boolean, load: suspend () -> AppRelease): Load = try {
        Load.Ready(content(load(), english))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Warnings.log("whats new", e)
        Load.Failed
    }
}

/** "O que há de novo" as a bottom sheet: reads the newest release itself ([load]; the server's, by default). */
@Composable
fun WhatsNewSheet(
    onDismiss: () -> Unit,
    load: suspend () -> AppRelease = LocalAppContainer.current.api.let { api -> { api.appRelease() } },
) {
    val english = LocalConfiguration.current.locales[0].language == "en"
    var attempt by remember { mutableIntStateOf(0) }
    val state by produceState<WhatsNew.Load>(WhatsNew.Load.Loading, attempt) {
        value = WhatsNew.Load.Loading
        value = WhatsNew.read(english, load)
    }
    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true, dragHandle = null, modifier = Modifier.testTag(A11y.WhatsNew.SHEET)) {
        WhatsNewBody(state, onRetry = { attempt++ }, onClose = { close() })
    }
}

/** The header: Dex's drawing (144) under 44 of plain sky, the ✕'s place, so it never covers the rocket (Pam). */
private val HEADER = 188.dp

/** The art at its one size, 0.24 of its pixels (3000 × 784): a wider sheet shows more of the sky on its left. */
private val ART_WIDTH = 720.dp

/** From Dex's back to the art's right edge: the title wraps before it. */
private val DRAWING = 150.dp

/** The header's type grows up to where two lines and the version still fit in the sky; the list has no limit. */
private const val HEADER_FONT_SCALE = 1.6f

/** The sheet's inside: the art with the title, the list, and "Fechar". */
@Composable
fun WhatsNewBody(state: WhatsNew.Load, onRetry: () -> Unit, onClose: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // 85% of the screen at most (the approved mock): the art and the button stay, the list scrolls between them.
    val max = LocalConfiguration.current.screenHeightDp.dp * 0.85f
    Column(Modifier.fillMaxWidth().heightIn(max = max)) {
        Box(Modifier.fillMaxWidth().height(HEADER).clipToBounds()) {
            // The sky on the art's left holds the text; a narrower screen crops it from the left.
            Image(
                painterResource(R.drawable.whats_new_dex_launch), contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.align(Alignment.BottomEnd).wrapContentSize(Alignment.BottomEnd, unbounded = true).requiredWidth(ART_WIDTH),
            )
            // The sheet's handle over the art (Pam, 10454: no white band above it).
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 8.dp).width(32.dp).height(4.dp)
                    .background(DecoColors.brandGreen.copy(alpha = 0.35f), RoundedCornerShape(2.dp)),
            )
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(HEADER_FONT_SCALE))) {
                Column(
                    Modifier.align(Alignment.CenterStart).padding(start = 24.dp, end = DRAWING, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        stringResource(R.string.whats_new_title), color = DecoColors.brandGreen,
                        fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp,
                        modifier = Modifier.semantics { heading() },
                    )
                    val version = (state as? WhatsNew.Load.Ready)?.content?.version
                    if (!version.isNullOrEmpty()) {
                        Text(
                            stringResource(R.string.whats_new_version, version), color = DecoColors.brandGreen.copy(alpha = 0.8f),
                            fontSize = 14.sp, lineHeight = 20.sp,
                        )
                    }
                }
            }
            val cardColor = MaterialTheme.colorScheme.surface
            // ✕ on a card/70 circle the size of the button (web `bg-card/70`); its touch area stays 48.
            Box(Modifier.align(Alignment.TopEnd).padding(end = 4.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(DecoButton.ICON).background(cardColor.copy(alpha = 0.7f), CircleShape))
                IconButton(onClick = onClose, modifier = Modifier.testTag(A11y.WhatsNew.CLOSE)) {
                    Icon(
                        painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.whats_new_close),
                        tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Box(Modifier.weight(1f, fill = false).fillMaxWidth()) {
            when (state) {
                WhatsNew.Load.Loading -> Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                WhatsNew.Load.Failed -> FailureLine(
                    stringResource(R.string.whats_new_failed), onRetry = onRetry,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).testTag(A11y.WhatsNew.FAILED),
                )
                is WhatsNew.Load.Ready -> {
                    val content = state.content
                    if (content == null) {
                        Text(
                            stringResource(R.string.whats_new_empty), color = muted, fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp).testTag(A11y.WhatsNew.EMPTY),
                        )
                    } else {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 4.dp).testTag(A11y.WhatsNew.LIST)) {
                            content.items.forEachIndexed { i, item ->
                                if (i > 0) HorizontalDivider()
                                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    if (item.desc.isNotEmpty()) Text(item.desc, fontSize = 14.sp, color = muted)
                                }
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider()
        DecoButton.Base(
            onClick = onClose, variant = DecoButton.Variant.Secondary, size = DecoButton.Size.Lg,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 16.dp).testTag(A11y.WhatsNew.DONE),
        ) { Text(stringResource(R.string.whats_new_close)) }
    }
}
