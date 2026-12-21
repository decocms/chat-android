package cx.deco.android.core.ui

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

/** Nothing to show: a quiet line, with an optional title above it ("Tudo lido.", "Nada esperando você."). */
@Composable
fun EmptyState(message: String, modifier: Modifier = Modifier, title: String? = null, tag: String? = null) {
    Column(
        modifier.fillMaxSize().padding(24.dp).tagged(tag),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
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
