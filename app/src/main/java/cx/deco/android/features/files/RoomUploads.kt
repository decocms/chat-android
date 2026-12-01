package cx.deco.android.features.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.ChatApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Sending a file to a room (files.upload, composer.attachments): what the
 * Arquivos pane uses, and what the composer (features/chat) can call with the
 * Uri its picker returned. The server takes the same types and sizes from
 * both (decocms/chat `shared/composition.ts`); it broadcasts `fileAdd`, so
 * the file shows in the room's list without adding it here.
 *
 * ```kotlin
 * val picked = RoomUploads.read(context, uri)          // or Rejected
 * val file = RoomUploads.upload(api, roomId, picked)   // its id rides on the next `msg`
 * ```
 */
object RoomUploads {
    /** shared/composition.ts AUDIO_TYPES. */
    val AUDIO_TYPES = listOf(
        "audio/mp4", "audio/x-m4a", "audio/m4a", "audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav", "audio/wave",
        "audio/aac", "audio/x-aac", "audio/ogg", "audio/webm", "audio/flac", "audio/x-flac",
    )

    /** shared/composition.ts FILE_TYPES: what a room stores. */
    val FILE_TYPES = listOf(
        "image/png", "image/jpeg", "image/webp", "image/gif", "application/pdf",
        "text/html", "text/markdown", "text/plain", "text/csv",
    ) + AUDIO_TYPES

    const val MAX_FILE_BYTES = 10L * 1024 * 1024
    const val MAX_AUDIO_BYTES = 50L * 1024 * 1024

    fun maxBytes(type: String): Long = if (type.startsWith("audio/")) MAX_AUDIO_BYTES else MAX_FILE_BYTES

    private val BY_EXTENSION = mapOf(
        "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "webp" to "image/webp", "gif" to "image/gif",
        "pdf" to "application/pdf", "html" to "text/html", "htm" to "text/html", "md" to "text/markdown",
        "markdown" to "text/markdown", "txt" to "text/plain", "csv" to "text/csv", "m4a" to "audio/mp4",
        "mp3" to "audio/mpeg", "wav" to "audio/wav", "aac" to "audio/aac", "ogg" to "audio/ogg", "oga" to "audio/ogg",
        "opus" to "audio/ogg", "webm" to "audio/webm", "flac" to "audio/flac",
    )

    /**
     * The type the room will accept for a file, or null when it takes none.
     * The picker's type wins when the room takes it; otherwise the extension
     * decides (Android often says `application/octet-stream` for `.md`).
     */
    fun typeFor(name: String, given: String?): String? {
        val mime = given?.substringBefore(';')?.trim()?.lowercase()
        if (mime != null && mime in FILE_TYPES) return mime
        val ext = name.substringAfterLast('.', "").lowercase()
        return BY_EXTENSION[ext]
    }

    /** A file read from a Uri, ready to send. */
    class Picked(val name: String, val type: String, val bytes: ByteArray)

    /** Why a file can't go: [Type] (not a kind the room keeps) or [Size] (over [limit] bytes). */
    sealed class Rejected(val name: String) : Exception(name) {
        class Type(name: String) : Rejected(name)
        class Size(name: String, val limit: Long) : Rejected(name)
    }

    /** Reads [uri] (name, type, bytes), checking type and size first. Throws [Rejected] or IOException. */
    suspend fun read(context: Context, uri: Uri): Picked = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "arquivo"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { i -> c.getString(i)?.let { name = it } }
                c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { i -> size = c.getLong(i) }
            }
        }
        val type = typeFor(name, resolver.getType(uri)) ?: throw Rejected.Type(name)
        val limit = maxBytes(type)
        if (size > limit) throw Rejected.Size(name, limit)
        val bytes = resolver.openInputStream(uri)?.use { input -> readAtMost(input, limit) ?: throw Rejected.Size(name, limit) }
            ?: throw IOException("não deu pra ler $name")
        Picked(name, type, bytes)
    }

    private fun readAtMost(input: java.io.InputStream, limit: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * Sends [picked] to the room. An [ApiException] is the room's refusal (its
     * message says why); another IOException means the answer never came and
     * the file may have landed: look at the list before sending it again.
     */
    suspend fun upload(api: ChatApi, roomId: String, picked: Picked): Attachment =
        api.upload(roomId, picked.bytes, picked.name, picked.type)
}
