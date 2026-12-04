package cx.deco.android.features.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.LruCache
import androidx.car.app.model.CarIcon
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import cx.deco.android.core.ui.ChatImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

/**
 * [CarAvatar] → the car's icon ([CarIcon] / [IconCompat] bitmaps, as the Car App Library takes them). Photos come
 * through the app's Coil loader (the Bearer, its memory and disk caches) in [load], off the main thread and
 * bounded in time; [icon] never touches the network, so the template is built on the main thread with what is
 * there (a photo not yet loaded is its letter, until the next load). Bitmaps are small and opaque (RGB_565) so
 * a list of conversations and their senders stays far below the binder's limit.
 */
class CarFaces(private val context: Context, private val loader: ImageLoader, private val origin: HttpUrl) {
    private val photos = ConcurrentHashMap<CarPhoto, Bitmap>()

    /** A photo that did not load, and when: asked again after [RETRY_MS]. */
    private val failed = ConcurrentHashMap<CarPhoto, Long>()
    private val icons = LruCache<Pair<CarAvatar, Int>, IconCompat>(MAX_ICONS)

    /** Loads the photos of [avatars] not loaded yet; true when one arrived (the template is worth drawing again). */
    suspend fun load(avatars: Collection<CarAvatar>): Boolean {
        val now = System.currentTimeMillis()
        val wanted = avatars.mapNotNull { it.photo }.distinct()
            .filter { !photos.containsKey(it) && (failed[it]?.let { at -> now - at > RETRY_MS } ?: true) }
        if (wanted.isEmpty()) return false
        val got = withTimeoutOrNull(LOAD_MS) {
            coroutineScope { wanted.map { p -> async { p to fetch(p) } }.awaitAll() }
        } ?: return false
        var any = false
        for ((photo, bitmap) in got) {
            if (bitmap != null) {
                photos[photo] = bitmap
                failed.remove(photo)
                any = true
            } else {
                failed[photo] = now
            }
        }
        return any
    }

    /** The icon of [avatar] at [px] pixels: its photo when loaded, else its letter tile. Cached. */
    fun icon(avatar: CarAvatar, px: Int): IconCompat {
        val photo = avatar.photo?.let { photos[it] }
        // The photo's arrival makes a new key: the letter tile drawn before it is not served again.
        val key = (if (photo == null) avatar.copy(photo = null) else avatar) to px
        icons.get(key)?.let { return it }
        return IconCompat.createWithBitmap(draw(avatar, photo, px)).also { icons.put(key, it) }
    }

    fun carIcon(avatar: CarAvatar, px: Int = CONVERSATION_PX): CarIcon = CarIcon.Builder(icon(avatar, px)).build()

    private suspend fun fetch(photo: CarPhoto): Bitmap? {
        val url = when (photo) {
            is CarPhoto.Room -> ChatImages.roomIcon(origin, photo.id, photo.version)
            is CarPhoto.Person -> ChatImages.avatar(origin, photo.email, photo.version)
        }
        return try {
            val request = ImageRequest.Builder(context).data(url).size(CONVERSATION_PX).allowHardware(false).build()
            (loader.execute(request) as? SuccessResult)?.image?.toBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** A square (the host rounds it): the photo cropped to fill it over the colour, else the letter centred. */
    private fun draw(avatar: CarAvatar, photo: Bitmap?, px: Int): Bitmap {
        val out = createBitmap(px, px, Bitmap.Config.RGB_565)
        val canvas = Canvas(out)
        canvas.drawColor(avatar.color)
        if (photo != null && photo.width > 0 && photo.height > 0) {
            val side = minOf(photo.width, photo.height)
            val left = (photo.width - side) / 2
            val top = (photo.height - side) / 2
            canvas.drawBitmap(photo, Rect(left, top, left + side, top + side), Rect(0, 0, px, px), Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = avatar.ink
                textAlign = Paint.Align.CENTER
                textSize = px * 0.45f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(avatar.letter, px / 2f, px / 2f - (paint.descent() + paint.ascent()) / 2f, paint)
        }
        return out
    }

    companion object {
        /** A conversation's icon on the list. */
        const val CONVERSATION_PX = 96

        /** A message sender's face. */
        const val PERSON_PX = 48

        private const val MAX_ICONS = 64
        private const val LOAD_MS = 3_000L
        private const val RETRY_MS = 5 * 60_000L
    }
}
