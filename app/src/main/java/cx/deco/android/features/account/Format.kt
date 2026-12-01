package cx.deco.android.features.account

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import cx.deco.android.core.ui.RelativeTime
import java.text.DateFormat
import java.util.Date

/** Dates on the account screens, in the interface's language. */
@Composable
internal fun shortDate(epochMs: Double): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM, LocalConfiguration.current.locales[0]).format(Date(epochMs.toLong()))

/** "há 5 min" / "5 min ago" (core/ui RelativeTime). */
@Composable
internal fun relativeTime(epochMs: Double): String = RelativeTime.relative(epochMs, locale = LocalConfiguration.current.locales[0])
