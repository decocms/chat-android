package cx.deco.android.features.account

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * A picked photo as the server wants it (account.name-photo): a centred
 * square, 512 px wide, JPEG under 1 MB. iOS: `UIImage.squareJPEG`. PNG, JPEG,
 * WebP or HEIC in; the EXIF rotation is applied (Android 9+).
 */
object AvatarImage {
    suspend fun squareJpeg(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.Default) {
        runCatching {
            val bitmap = decode(context, uri) ?: return@runCatching null
            val (left, top, side) = AccountRules.centerSquare(bitmap.width, bitmap.height)
            val square = Bitmap.createBitmap(bitmap, left, top, side, side)
            val scaled = square.scale(AccountRules.AVATAR_SIDE, AccountRules.AVATAR_SIDE)
            AccountRules.JPEG_QUALITIES.firstNotNullOfOrNull { quality ->
                ByteArrayOutputStream().use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                    out.toByteArray().takeIf { it.size <= AccountRules.AVATAR_MAX_BYTES }
                }
            }
        }.getOrNull()
    }

    /** Decoded small enough to crop (about twice the target), never the camera's full 50 MP. */
    private fun decode(context: Context, uri: Uri): Bitmap? {
        val target = AccountRules.AVATAR_SIDE * 2
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val short = minOf(info.size.width, info.size.height)
                if (short > target) {
                    val ratio = target.toDouble() / short
                    decoder.setTargetSize((info.size.width * ratio).toInt().coerceAtLeast(1), (info.size.height * ratio).toInt().coerceAtLeast(1))
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}
