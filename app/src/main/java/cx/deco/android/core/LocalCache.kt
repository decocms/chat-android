package cx.deco.android.core

import java.io.File

/**
 * The last good copy of what a screen shows, so it draws at once on the next
 * open (home.instant-draw, navigation.room-cache). iOS: `App/Core/LocalCache.swift`.
 * It is the person's data: [clear] on sign-out.
 */
interface LocalCache {
    fun read(name: String): ByteArray?
    fun write(name: String, bytes: ByteArray)
    fun clear()

    /** The names saved (to forget some, as the room cache does). */
    fun names(): List<String> = emptyList()

    fun delete(name: String) = write(name, ByteArray(0))
}

/** Files under the app's cache dir (the system may evict them; that only costs a spinner). */
class FileCache(private val dir: File) : LocalCache {
    override fun read(name: String): ByteArray? = runCatching { File(dir, name).takeIf { it.isFile }?.readBytes() }.getOrNull()

    override fun write(name: String, bytes: ByteArray) {
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, "$name.tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(File(dir, name))
        }
    }

    override fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    override fun names(): List<String> = dir.list()?.filterNot { it.endsWith(".tmp") }.orEmpty()

    override fun delete(name: String) {
        runCatching { File(dir, name).delete() }
    }
}
