package cx.deco.android.features.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.Spacing

/** The voice settings' "Voz: natural (nuvem) / do aparelho" ([VoiceSettings.cloud]), under the speed. */
@Composable
internal fun VoiceKindSetting(settings: VoiceSettings, onChange: (VoiceSettings) -> Unit) {
    Column {
        Spacer(Modifier.height(Spacing.lg))
        Text(stringResource(R.string.voice_settings_kind), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(R.string.voice_settings_kind_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            FilterChip(
                selected = settings.cloud,
                onClick = { onChange(settings.copy(cloud = true)) },
                label = { Text(stringResource(R.string.voice_settings_kind_cloud)) },
                modifier = Modifier.testTag(A11y.Voice.kind("cloud")),
            )
            FilterChip(
                selected = !settings.cloud,
                onClick = { onChange(settings.copy(cloud = false)) },
                label = { Text(stringResource(R.string.voice_settings_kind_device)) },
                modifier = Modifier.testTag(A11y.Voice.kind("device")),
            )
        }
    }
}
