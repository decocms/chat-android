package cx.deco.android.features.files

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import cx.deco.android.core.chat.ChatApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Room files downloaded once to the cache, under `cache/files/<id>/<name>` (the
 * FileProvider in the manifest serves that folder), for the viewer, sharing
 * and "Abrir em outro app". iOS: `FileDownload`.
 */
object FileCache {
    suspend fun local(context: Context, api: ChatApi, room: String, id: String, name: String): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "files/$id").apply { mkdirs() }
        val file = File(dir, FilesModel.baseName(name).ifBlank { id }.replace('/', '_'))
        if (!file.exists() || file.length() == 0L) {
            val tmp = File(dir, ".part")
            tmp.writeBytes(api.file(room, id))
            tmp.renameTo(file)
        }
        file
    }

    private fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    /** "Abrir em outro app": the app that shows its type (a PDF reader, a player…). False when there is none. */
    fun view(context: Context, file: File, type: String): Boolean = start(
        context,
        Intent(Intent.ACTION_VIEW).setDataAndType(uri(context, file), type.ifBlank { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )

    /** "Compartilhar": the system share sheet (save to Files/Drive, send to an app). */
    fun share(context: Context, file: File, type: String, title: String): Boolean {
        val send = Intent(Intent.ACTION_SEND).setType(type.ifBlank { "*/*" })
            .putExtra(Intent.EXTRA_STREAM, uri(context, file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return start(context, Intent.createChooser(send, title))
    }

    /** "Baixar": copies the file to where the person chose (a CreateDocument Uri). */
    suspend fun save(context: Context, file: File, target: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(target)?.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(if (context is android.app.Activity) intent else intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
