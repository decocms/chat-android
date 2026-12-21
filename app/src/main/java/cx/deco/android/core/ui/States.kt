package cx.deco.android.core.ui

import androidx.compose.ui.draw.clip
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cx.deco.android.R

/** A spinner filling its space (iOS `ProgressView().frame(maxHeight: .infinity)`). */
@Composable
fun LoadingState(modifier: Modifier = Modifier, tag: String? = null) {
    Box(modifier.fillMaxSize().tagged(tag), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/**
 * ds.empty-state (web `lib/studio/EmptyState.svelte`, `empty-state.ts`): nothing to show. An optional icon in a 40
 * tile (`rounded-xl`, muted), the title text-sm medium in the foreground, the description text-sm muted under it
 * (`gap-1`, `max-w-xs`), `gap-4` between tile and text. A lone line ("Tudo lido.") is the title.
 */
@Composable
fun EmptyState(
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    tag: String? = null,
    icon: (@Composable () -> Unit)? = null,
    error: Boolean = false,
) {
    Column(
        modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 64.dp).tagged(tag),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            val tone = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (error) MaterialTheme.colorScheme.error.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) { CompositionLocalProvider(LocalContentColor provides tone) { icon() } }
        }
        Column(Modifier.widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val heading = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium)
            val body = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal)
            Text(title ?: message, style = heading, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
            if (title != null) Text(message, style = body, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/** Couldn't load (iOS `ContentUnavailableView` + "Tentar de novo"): what failed, why, and a retry. */
@Composable
fun ErrorState(title: String, message: String?, onRetry: (() -> Unit)?, modifier: Modifier = Modifier, tag: String? = null) {
    Column(
        modifier.fillMaxSize().padding(24.dp).tagged(tag),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (!message.isNullOrBlank()) {
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (onRetry != null) OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}

private fun Modifier.tagged(tag: String?) = if (tag != null) testTag(tag) else this
