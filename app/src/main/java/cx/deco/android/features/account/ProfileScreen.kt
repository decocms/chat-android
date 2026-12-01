package cx.deco.android.features.account

import cx.deco.android.core.ui.Radius
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Profile
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoTopBar
import java.text.DateFormat
import java.util.Date

/**
 * A person's whole profile (profile.page): the holographic card with the
 * headline title, one card per axis with the way to its next tier, the last
 * 30 days of tokens and the plan's limits. Web `ProfileView.svelte`; iOS
 * `ProfileView.swift` (card only). [who] is an email or a handle; null = you.
 */
@Composable
fun ProfileScreen(model: ProfileModel, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    Scaffold(
        modifier = Modifier.testTag(A11y.Profile.ROOT),
        topBar = { DecoTopBar(stringResource(R.string.profile_title), onBack = onBack) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = state) {
                ProfileModel.State.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                ProfileModel.State.Missing -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp).testTag(A11y.Profile.MISSING),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.profile_missing), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.profile_missing_body), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is ProfileModel.State.Failed -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp).testTag(A11y.Profile.ERROR),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.profile_failed), color = DecoColors.destructive, fontWeight = FontWeight.SemiBold)
                    Text(s.message, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    TextButton(onClick = model::load) { Text(stringResource(R.string.retry)) }
                }
                is ProfileModel.State.Loaded -> ProfileBody(s.profile, s.who)
            }
        }
    }
}

@Composable
private fun ProfileBody(profile: Profile, who: String) {
    val pt = isPortuguese()
    val totals = profile.totals ?: Profile.Stats()
    val ranked = Titles.titleFor(totals.tokens, totals.messages.toDouble(), totals.deploys.toDouble(), totals.limits.toDouble(), pt)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HoloCard(profile, who, onOpenProfile = null, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text(
            "@${profile.handle} · " + stringResource(R.string.profile_since, mediumDate(profile.since)),
            modifier = Modifier.align(Alignment.CenterHorizontally),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ranked.ranks.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { AxisCard(it, pt, Modifier.weight(1f)) }
            }
        }
        LastDays(profile)
        Limits(profile)
        Text(
            stringResource(R.string.profile_how),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier, shape = Radius.cardShape, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
private fun AxisCard(rank: Titles.Rank, pt: Boolean, modifier: Modifier) {
    Panel(modifier.testTag(A11y.Profile.axis(rank.axis.name.lowercase()))) {
        Text("${rank.axis.mark} ${stringResource(axisLabel(rank.axis))}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(Titles.compact(rank.value), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(rank.tierName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        LinearProgressIndicator(progress = { rank.progress.toFloat() }, modifier = Modifier.fillMaxWidth().height(3.dp))
        val next = rank.next
        Text(
            if (next == null) stringResource(R.string.profile_top)
            else stringResource(R.string.profile_next, Titles.compact(maxOf(0.0, next - rank.value)), Titles.rank(rank.axis, next, pt).tierName),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun axisLabel(axis: Titles.Axis): Int = when (axis) {
    Titles.Axis.Tokens -> R.string.profile_tokens
    Titles.Axis.Messages -> R.string.profile_messages
    Titles.Axis.Deploys -> R.string.profile_deploys
    Titles.Axis.Limits -> R.string.profile_limits
}

/** Tokens per day, the last 30 days, as bars. */
@Composable
private fun LastDays(profile: Profile) {
    if (profile.days.isEmpty()) return
    val max = maxOf(profile.days.maxOf { it.tokens }, 1.0)
    Panel(Modifier.fillMaxWidth().testTag(A11y.Profile.DAYS)) {
        Text(stringResource(R.string.profile_last30), style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
            profile.days.forEach { day ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(maxOf(0.03f, (day.tokens / max).toFloat()))
                        .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                        .background(if (day.tokens > 0) HoloPurple else MaterialTheme.colorScheme.outline),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(profile.days.first().day.drop(5), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(Titles.compact(profile.days.sumOf { it.tokens }), style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.weight(1f))
            Text(profile.days.last().day.drop(5), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The plan's limits now and when they hit 100%. */
@Composable
private fun Limits(profile: Profile) {
    Panel(Modifier.fillMaxWidth().testTag(A11y.Profile.LIMITS)) {
        Text(stringResource(R.string.profile_limits_now), style = MaterialTheme.typography.titleSmall)
        val rows = listOf("five_hour", "seven_day").mapNotNull { k -> profile.limits?.get(k)?.let { k to it } }
        if (rows.isEmpty()) {
            Text(stringResource(R.string.profile_no_limits), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        rows.forEach { (kind, limit) ->
            Row(Modifier.fillMaxWidth()) {
                Text(stringResource(limitLabel(kind)), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text("${limit.p.toInt()}%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }
            LinearProgressIndicator(
                progress = { (limit.p / 100).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(5.dp),
                color = if (limit.p >= 80) Warning else MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(R.string.profile_resets, dateTime(limit.r * 1000)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(stringResource(R.string.profile_hits), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
        if (profile.hits.isEmpty()) {
            Text(stringResource(R.string.profile_no_hits), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        profile.hits.forEach { hit ->
            Text(
                "⚡ ${stringResource(limitLabel(hit.kind))} · ${mediumDate(hit.at)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun limitLabel(kind: String): Int = if (kind == "five_hour") R.string.profile_five_hour else R.string.profile_seven_day

private val Warning = Color(0xFFC56E00)

@Composable
internal fun isPortuguese(): Boolean = LocalConfiguration.current.locales[0].language != "en"

@Composable
private fun mediumDate(epochMs: Double): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM, LocalConfiguration.current.locales[0]).format(Date(epochMs.toLong()))

@Composable
private fun dateTime(epochMs: Double): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, LocalConfiguration.current.locales[0]).format(Date(epochMs.toLong()))
