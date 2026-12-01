package cx.deco.android.designsystem

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * system.reduced-motion: Android's "Remove animations" (accessibility) sets the
 * animator scale to 0. Compose's own animations already follow that scale and
 * finish at once; this flag is for motion that is not an animation, like a
 * card tilting under the finger, which should then stay still.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) == 0f
    }
}
