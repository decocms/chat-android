package cx.deco.android.core.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import cx.deco.android.designsystem.decoDark
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import cx.deco.android.core.Connectivity
import cx.deco.android.R
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.isOfficialChatId
import cx.deco.android.designsystem.AgentColors
import cx.deco.android.designsystem.AgentKind
import cx.deco.android.designsystem.DecoColors

/**
 * A person's face (iOS `Avatar`): their photo when there is one, else their
 * initial on a colour picked from the email (same person, same colour). An
 * agent is ✻ in lime on green. [online] draws the DM list's presence dot.
 * The photo: [url] if given, else `/api/avatar/<email>?v=<photoVersion>`.
 */
@Composable
fun Avatar(
    email: String,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    photoVersion: Double? = null,
    url: String? = null,
    isAgent: Boolean = false,
    online: Boolean? = null,
) {
    val photo = if (isAgent) null else url ?: photoVersion?.let { v -> originOrNull()?.let { ChatImages.avatar(it, email, v) } }
    Box(modifier.size(size)) {
        Box(
            Modifier.size(size).clip(CircleShape)
                .background(if (isAgent) DecoColors.brandGreen else avatarColor(email)),
            contentAlignment = Alignment.Center,
        ) {
            if (isAgent) {
                Text("✻", color = DecoColors.brandLime, fontWeight = FontWeight.Bold, style = glyph((size.value * 0.5f).sp))
            } else {
                // ds.avatar: web Avatar.svelte's `face` fallback, the face the email draws (boring.ts beam).
                BeamFace(email, Modifier.size(size))
            }
            if (photo != null) {
                AsyncImage(model = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
            }
        }
        if (online != null) {
            val dot = maxOf(8.dp, size / 4)
            Box(
                Modifier.align(Alignment.BottomEnd).size(dot).clip(CircleShape)
                    .background(if (online) ONLINE else MaterialTheme.colorScheme.outline)
                    .border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
            )
        }
    }
}

/**
 * dms.group (web Avatar.svelte `kind: "group"`): a group conversation's face, its first two other people on a
 * diagonal of a [size] tile, the second ringed by the background.
 */
@Composable
fun GroupAvatar(people: List<Pair<String, Double?>>, label: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val face = size * 0.68f
    Box(modifier.size(size).semantics { contentDescription = label }) {
        people.getOrNull(0)?.let { (email, version) ->
            Avatar(email, email, Modifier.align(Alignment.TopStart), size = face, photoVersion = version)
        }
        people.getOrNull(1)?.let { (email, version) ->
            Box(
                Modifier.align(Alignment.BottomEnd).size(face + 4.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center,
            ) { Avatar(email, email, size = face, photoVersion = version) }
        }
    }
}

@Composable
fun ChatMark(size: Dp, modifier: Modifier = Modifier) {
    Image(
        painterResource(if (decoDark()) R.drawable.rail_cube_dark else R.drawable.rail_cube_light),
        contentDescription = null,
        modifier = modifier.size(size),
    )
}

/**
 * A room's own icon when it has one (as the web's rail), else the marble its
 * title draws (web RoomAvatar.svelte / Avatar.svelte `marbled`).
 */
@Composable
fun RoomIcon(room: Book, modifier: Modifier = Modifier, size: Dp = 40.dp) =
    RoomIcon(roomId = room.id, title = room.title, icon = room.icon, tint = room.tint, modifier = modifier, size = size)

/** [corner]: the square's corner; a quarter of [size] unless a place asks for its own (the room's top bar: 11). */
@Composable
fun RoomIcon(roomId: String, title: String, icon: Double?, tint: String?, modifier: Modifier = Modifier, size: Dp = 40.dp, corner: Dp = size / 4) {
    if (isOfficialChatId(roomId)) {
        ChatMark(size, modifier)
        return
    }
    // ds.avatar: web avatar.ts `room` → its icon, else the marble its title draws (boring.ts marble). The tint is
    // the backdrop around the rail's tile (web tintBackdrop), not the avatar.
    // The marble only while there is no icon on screen (none, loading, failed): drawn under a transparent icon it
    // showed through. A failure that may pass loads again on /ws-me's next reconnect; a 403 or 404 does not.
    val origin = originOrNull()
    val url = if (icon != null && origin != null) ChatImages.roomIcon(origin, roomId, icon) else null
    var load by remember(url) { mutableStateOf(IconLoad.LOADING) }
    var attempt by remember(url) { mutableIntStateOf(0) }
    val reconnects by Connectivity.reconnects.collectAsState()
    LaunchedEffect(url, reconnects) { if (load == IconLoad.FAILED) attempt++ }
    Box(modifier.size(size).clip(RoundedCornerShape(corner)), contentAlignment = Alignment.Center) {
        if (url == null || load.marble) MarbleFace(title.ifBlank { "deco.chat" }, Modifier.size(size))
        if (url != null && load != IconLoad.REFUSED) {
            val context = LocalPlatformContext.current
            // No crossfade: the marble goes as the icon arrives, so a fade would show neither for a moment.
            val request = remember(url, attempt) { ImageRequest.Builder(context).data(url).crossfade(false).build() }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
                onLoading = { load = IconLoad.LOADING },
                onSuccess = { load = IconLoad.SHOWN },
                onError = { load = IconLoad.failed(it.result.throwable) },
            )
        }
    }
}

/**
 * An agent's face over its message (web Message.svelte, room-shell.phone-layout): a 40 square with corner 14 in the
 * colour of its model, ✻ on it, and the face of the person it speaks for ([email]) on the corner, 6 outside.
 * [via]: the agent's model ("claude-code", "codex"…), for the colour. A smaller [size] (a stacked message's 28) keeps
 * the same shape scaled down: corner, ✻, the person's face and how far it sits out. [picture]: the agent's own picture
 * (agents.picture), in place of ✻ on the tile.
 */
@Composable
fun AgentFace(
    email: String,
    name: String,
    via: String?,
    modifier: Modifier = Modifier,
    photoVersion: Double? = null,
    size: Dp = AvatarSize.message,
    picture: String? = null,
) {
    val kind = AgentKind.of(via)
    val dark = MaterialTheme.colorScheme.background.let { 0.2126f * it.red + 0.7152f * it.green + 0.0722f * it.blue } < 0.5f
    val scale = size / AvatarSize.message
    val out = RoomLayout.agentPersonOut * scale
    Box(modifier.size(size)) {
        Box(
            Modifier.size(size).clip(RoundedCornerShape(RoomLayout.agentCorner * scale)).background(AgentColors.tile(kind, dark)),
            contentAlignment = Alignment.Center,
        ) {
            Text("✻", color = AgentColors.onTile(kind, dark), fontWeight = FontWeight.Bold, style = glyph((20 * scale).sp))
            if (picture != null) AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        }
        Avatar(
            email, name,
            Modifier.align(Alignment.BottomEnd).offset(out, out)
                .border(BadgeSize.ring * scale.coerceAtLeast(0.75f), MaterialTheme.colorScheme.background, CircleShape),
            size = RoomLayout.agentPerson * scale,
            photoVersion = photoVersion,
        )
    }
}

/** The web's six room tints (shared/schemas.ts TINTS). */
enum class Tint(val color: Color) {
    BLUE(Color(0xFF2B8AD9)), GREEN(Color(0xFF2FA36B)), YELLOW(Color(0xFFD9B52B)),
    ORANGE(Color(0xFFE07B3A)), PINK(Color(0xFFDB5C93)), PURPLE(Color(0xFF9A5CD0));

    val id: String get() = name.lowercase()

    /** The text on this color, for AA contrast (web tints.ts `tintInk`, decocms/chat#1769): white on purple, dark on the rest. */
    val ink: Color get() = if (this == PURPLE) DecoColors.roomTintForeground else DecoColors.roomTintInk

    companion object {
        fun color(raw: String?): Color? = entries.firstOrNull { it.id == raw }?.color
    }
}

/** iOS `Avatar.color(for:)`: djb2 over the code points, into the 7-colour palette. */
fun avatarColor(key: String): Color {
    var hash = 5381u
    key.codePoints().forEach { hash = hash * 33u + it.toUInt() }
    return DecoColors.avatarPalette[(hash % DecoColors.avatarPalette.size.toUInt()).toInt()]
}

/** The dot for "online" (dms.list). */
val ONLINE: androidx.compose.ui.graphics.Color
    @androidx.compose.runtime.Composable @androidx.compose.runtime.ReadOnlyComposable get() = DecoColors.success

/**
 * One letter or glyph centred in a small shape: the line is exactly the font size, trimmed, so a 16 dp face
 * keeps its initial in the middle instead of pushed down by the body text's line height.
 */
fun glyph(size: TextUnit): TextStyle = TextStyle(
    fontSize = size,
    lineHeight = size,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

private fun initial(name: String): String = name.trim().firstOrNull()?.uppercase() ?: "?"

/** Previews and tests have no origin: draw the fallback only. */
@Composable
private fun originOrNull() = if (LocalInspectionMode.current) null else LocalChatOrigin.current
