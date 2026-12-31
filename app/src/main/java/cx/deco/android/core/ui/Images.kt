package cx.deco.android.core.ui

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/**
 * The app's one image loader: Coil over the authenticated client, so avatars,
 * room icons and room files (which need the Bearer) load like any URL.
 * [ChatHttp][cx.deco.android.core.chat.ChatHttp] adds the token only for the
 * deco.chat origin.
 */
fun chatImageLoader(context: Context, http: OkHttpClient): ImageLoader =
    ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
        .crossfade(true)
        .build()

/** Image URLs on the deco.chat origin (iOS `RemoteImages`). */
object ChatImages {
    /** A person's photo; the version busts caches (null version = no photo). */
    fun avatar(origin: HttpUrl, email: String, version: Double): String =
        origin.newBuilder().addPathSegments("api/avatar").addPathSegment(email)
            .addQueryParameter("v", version.toLong().toString()).build().toString()

    /** Match shared/avatar.ts. A channel bot's id comes from its synthetic address. */
    fun bot(origin: HttpUrl, roomId: String, message: cx.deco.android.core.chat.Message): String? {
        if (!message.isBot || roomId.isBlank()) return null
        val webhook = message.agentKind == "webhook"
        val id = if (webhook) message.agentId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
            else Regex("""bot-([0-9a-f]{16})@channel\.invalid""").matchEntire(message.author)?.groupValues?.get(1)
        if (id == null) return null
        return origin.newBuilder().addPathSegments("api/books").addPathSegment(roomId)
            .addPathSegment(if (webhook) "hook-avatar" else "bot-avatar").addPathSegment(id).build().toString()
    }

    /** An agent's own picture (shared/avatar.ts agentAvatarUrl), by its `a_…` id and the roster's version. */
    fun agent(origin: HttpUrl, roomId: String, agentId: String, version: Double): String =
        origin.newBuilder().addPathSegments("api/books").addPathSegment(roomId).addPathSegment("agent-avatar")
            .addPathSegment(agentId).addQueryParameter("v", version.toLong().toString()).build().toString()

    /** A room's icon (`Book.iconPath`). */
    fun roomIcon(origin: HttpUrl, roomId: String, version: Double): String =
        origin.newBuilder().addPathSegments("api/books").addPathSegment(roomId).addPathSegment("icon")
            .addQueryParameter("v", version.toLong().toString()).build().toString()

    /** A file in a room (images in messages, the viewer). */
    fun file(origin: HttpUrl, roomId: String, fileId: String): String =
        origin.newBuilder().addPathSegments("api/books").addPathSegment(roomId).addPathSegment("files").addPathSegment(fileId)
            .build().toString()
}

/** The deco.chat origin images load from; provided next to [cx.deco.android.core.LocalAppContainer]. Null = draw fallbacks only. */
val LocalChatOrigin = staticCompositionLocalOf<HttpUrl?> { null }

/** How a room icon's load stands (deco.chat thread 13af137f): what [RoomIcon] draws and whether it loads again. */
enum class IconLoad {
    LOADING, SHOWN,
    /** Failed for a reason that may pass (offline, a 5xx): loads again on the next reconnect. */
    FAILED,
    /** The server said no (403) or the icon is gone (404): a retry would only repeat it, so the marble stays. */
    REFUSED;

    /** The marble its title draws shows unless the icon is on screen: a transparent icon must not show it through. */
    val marble: Boolean get() = this != SHOWN

    companion object {
        fun failed(error: Throwable): IconLoad =
            if ((error as? coil3.network.HttpException)?.response?.code in setOf(403, 404)) REFUSED else FAILED
    }
}
