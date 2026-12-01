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
