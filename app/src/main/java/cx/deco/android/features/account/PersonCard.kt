package cx.deco.android.features.account

import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.AvatarSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.CHAT_NAME
import cx.deco.android.core.chat.Profile
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.ChatMark
import cx.deco.android.core.ui.LocalChatOrigin
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.rememberReducedMotion

internal val HoloPurple = Color(0xFF8A7BFF)
internal val HoloFrom = Color(0xFF0E5A27)
internal val HoloMid = Color(0xFF151042)
internal val HoloTo = Color(0xFF052E12)

/**
 * The person card (profile.person-card): tapping a face in the chat opens
 * this sheet with their holographic card and "Ver perfil". [who] is an email
 * or a handle. For the chat (track C): call it from the avatar's tap, and send
 * "Ver perfil" to the `Profile(who)` route.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonCardSheet(who: String, onOpenProfile: (String) -> Unit, onDismiss: () -> Unit) {
    if (who == "ai") {
        OfficialChatCardSheet(onDismiss)
        return
    }
    val container = LocalAppContainer.current
    val model = viewModel(key = "card-$who") { ProfileModel(container.api, who) { who } }
    val state by model.state.collectAsStateWithLifecycle()
    DecoSheet(onDismiss = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp).testTag(A11y.Account.PROFILE), contentAlignment = Alignment.Center) {
            when (val s = state) {
                ProfileModel.State.Loading -> CircularProgressIndicator(Modifier.padding(48.dp))
                ProfileModel.State.Missing -> Text(stringResource(R.string.profile_missing_body), modifier = Modifier.padding(32.dp))
                ProfileModel.State.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                    Text(stringResource(R.string.profile_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = model::load) { Text(stringResource(R.string.retry)) }
                }
                is ProfileModel.State.Loaded -> HoloCard(s.profile, s.who, onOpenProfile = { close { onOpenProfile(s.profile.handle) } })
            }
        }
    }
}

/** The built-in chat identity has no person record or DM action. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OfficialChatCardSheet(onDismiss: () -> Unit) {
    DecoSheet(onDismiss = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        Box(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).testTag(A11y.Account.PROFILE),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                Modifier.widthIn(max = 320.dp).fillMaxWidth().testTag(A11y.Profile.CARD),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Column(
                    Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ChatMark(AvatarSize.hero)
                    Text(CHAT_NAME, style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.chat_official_profile), style = MaterialTheme.typography.bodyMedium)
                    HorizontalDivider()
                    Text(
                        stringResource(R.string.chat_official_profile_description),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/**
 * The holographic trading card (web `ProfileCard.svelte`): always dark, the
 * headline title, one badge per axis. The light and a slight tilt follow the
 * finger; with reduced motion it stays still.
 */
@Composable
fun HoloCard(profile: Profile, who: String, onOpenProfile: (() -> Unit)?, modifier: Modifier = Modifier) {
    val pt = isPortuguese()
    val totals = profile.totals ?: Profile.Stats()
    val ranked = Titles.titleFor(totals.tokens, totals.messages.toDouble(), totals.deploys.toDouble(), totals.limits.toDouble(), pt)
    val still = rememberReducedMotion()
    // The light's position, 0..1 on each side; null = no finger.
    var light by remember { mutableStateOf<Offset?>(null) }
    val active by animateFloatAsState(if (light != null) 1f else 0f, label = "holo")
    val at = light ?: Offset(0.5f, 0.3f)
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth()
            .aspectRatio(5f / 7f)
            .graphicsLayer {
                if (!still) {
                    rotationY = (at.x - 0.5f) * 14f * active
                    rotationX = (0.5f - at.y) * 14f * active
                    cameraDistance = 12f * density
                }
            }
            .clip(shape)
            .background(Brush.linearGradient(listOf(HoloFrom, HoloMid, HoloTo)))
            .border(1.5.dp, Brush.linearGradient(listOf(DecoColors.brandLime.copy(alpha = 0.7f), HoloPurple.copy(alpha = 0.6f), Color.Transparent)), shape)
            .pointerInput(still) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    light = Offset(down.position.x / size.width, down.position.y / size.height)
                    do {
                        val event = awaitPointerEvent()
                        val p = event.changes.firstOrNull() ?: break
                        light = Offset((p.position.x / size.width).coerceIn(0f, 1f), (p.position.y / size.height).coerceIn(0f, 1f))
                    } while (event.changes.any { it.pressed })
                    light = null
                }
            }
            .drawWithContent {
                drawContent()
                // The foil around the light, and its glare.
                val center = Offset(at.x * size.width, at.y * size.height)
                drawRect(
                    Brush.radialGradient(
                        listOf(DecoColors.brandLime.copy(alpha = 0.10f + 0.25f * active), HoloPurple.copy(alpha = 0.08f + 0.2f * active), Color.Transparent),
                        center = center,
                        radius = size.maxDimension * 0.6f,
                    ),
                    blendMode = BlendMode.Screen,
                )
                drawRect(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.18f * active), Color.Transparent), center = center, radius = size.minDimension * 0.45f),
                )
            }
            .padding(16.dp)
            .testTag(A11y.Profile.CARD),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val origin = LocalChatOrigin.current
        Avatar(
            email = who.takeIf { '@' in it && !it.startsWith("@") } ?: profile.handle,
            name = profile.name ?: profile.handle,
            size = AvatarSize.hero,
            // A public photo by handle (`/u/<handle>/avatar?v=`), on the chat's origin.
            url = profile.avatar?.let { path -> origin?.resolve(path)?.toString() },
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(profile.name ?: profile.handle, style = MaterialTheme.typography.labelSmall, color = HoloMuted, modifier = Modifier.padding(top = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            ranked.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 2,
            modifier = Modifier.testTag(A11y.Profile.TITLE),
        )
        Text("@${profile.handle}", style = MaterialTheme.typography.labelSmall, color = HoloMuted)
        Box(Modifier.weight(1f))
        ranked.ranks.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { Badge(it, Modifier.weight(1f)) }
            }
        }
        if (onOpenProfile != null) {
            TextButton(onClick = onOpenProfile, modifier = Modifier.testTag(A11y.Profile.OPEN)) {
                Text(stringResource(R.string.profile_open) + " →", color = DecoColors.brandLime, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private val HoloMuted = Color.White.copy(alpha = 0.65f)

@Composable
private fun Badge(rank: Titles.Rank, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(Radius.md))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(A11y.Profile.badge(rank.axis.name.lowercase())),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                "${rank.axis.mark} ${stringResource(axisLabel(rank.axis))}",
                style = MaterialTheme.typography.labelSmall,
                color = HoloMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(Titles.compact(rank.value), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
        Text(rank.tierName, style = MaterialTheme.typography.labelSmall, color = DecoColors.brandLime, maxLines = 1)
        LinearProgressIndicator(
            progress = { rank.progress.toFloat() },
            modifier = Modifier.fillMaxWidth().height(2.dp).padding(top = 1.dp),
            color = DecoColors.brandLime,
            trackColor = Color.White.copy(alpha = 0.12f),
        )
    }
}
