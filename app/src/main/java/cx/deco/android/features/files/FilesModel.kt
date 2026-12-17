package cx.deco.android.features.files

import cx.deco.android.core.chat.Attachment

/**
 * What Arquivos shows, pure so it's testable (files.pane, files.versions).
 * Mirrors the web's `web/features/files/model.ts` (filesModel) and
 * `web/app/panels.ts` (fileKind); iOS: `FilesPane.kind/folderOf/grouped`.
 */
object FilesModel {
    /** The pin that puts [fileId] in Fixados, if any (web Files.svelte: `kind == "file" && ref == file.id`). */
    fun pinOf(pins: List<cx.deco.android.core.chat.Pin>, fileId: String): cx.deco.android.core.chat.Pin? =
        pins.firstOrNull { it.kind == "file" && it.ref == fileId }

    /** The tabs in their order; only those with files show (plus Tudo). */
    val kinds = listOf("all", "img", "md", "txt", "html", "pdf", "audio", "other")

    /** The tab a file falls under. */
    fun kind(file: Attachment): String = kind(file.type, file.name)

    fun kind(type: String, name: String): String {
        val mime = type.substringBefore(';').trim().lowercase()
        return when {
            mime.startsWith("image/") -> "img"
            mime.startsWith("audio/") -> "audio"
            html(mime, name) -> "html"
            mime == "application/pdf" -> "pdf"
            name.endsWith(".md", ignoreCase = true) || mime == "text/markdown" -> "md"
            mime == "text/plain" || mime == "text/csv" -> "txt"
            else -> "other"
        }
    }

    /** How the viewer draws a file (web file-viewer/model.ts viewerKind). */
    enum class View { Image, Audio, Video, Html, Pdf, Markdown, Csv, Text, Download }

    fun view(type: String, name: String): View {
        val mime = type.substringBefore(';').trim().lowercase()
        return when {
            mime.startsWith("image/") && mime != "image/svg+xml" -> View.Image
            mime.startsWith("audio/") -> View.Audio
            // files.inline-video (web shared/composition.ts VIDEO_TYPES): mp4, mov and webm play in the viewer.
            mime.startsWith("video/") -> View.Video
            html(mime, name) -> View.Html
            mime == "application/pdf" -> View.Pdf
            mime == "text/markdown" || (mime == "text/plain" && Regex("\\.(md|markdown)$", RegexOption.IGNORE_CASE).containsMatchIn(name)) -> View.Markdown
            mime == "text/csv" || (mime == "text/plain" && name.endsWith(".csv", ignoreCase = true)) -> View.Csv
            mime == "text/plain" -> View.Text
            else -> View.Download
        }
    }

    private fun html(mime: String, name: String): Boolean =
        mime == "text/html" || (mime == "application/octet-stream" &&
            (name.trim().endsWith(".html", ignoreCase = true) || name.trim().endsWith(".htm", ignoreCase = true)))

    /** HTML, Markdown and text read beside the chat (files.side-panel); the rest open full screen. */
    fun readsBeside(file: Attachment): Boolean = view(file.type, file.name) in setOf(View.Html, View.Markdown, View.Csv, View.Text)

    /** "design/icone.png" → "design"; null at the root. */
    fun folderOf(name: String): String? = name.lastIndexOf('/').takeIf { it > 0 }?.let { name.substring(0, it) }

    /** "design/icone.png" → "icone.png". */
    fun baseName(name: String): String = name.substringAfterLast('/')

    /** A row: the newest upload of a name, and every upload of it, newest first. */
    data class Row(val file: Attachment, val versions: List<Attachment>)

    data class Listing(
        /** Files per tab ("all" = every file); a tab shows when its count is > 0. */
        val counts: Map<String, Int>,
        /** The tab actually shown (falls back to "all" when the asked one is empty). */
        val kind: String,
        /** The folder shown ("" = the root). */
        val dir: String,
        /** Sub-folders here, with how many files each holds. */
        val folders: List<Pair<String, Int>>,
        val rows: List<Row>,
    )

    /**
     * The listing for a tab and a folder. In a folder, uploads with the same name
     * are versions of one file ("n versões"); at the root each upload stands
     * alone, as on the web.
     */
    fun listing(files: List<Attachment>, kind: String, directory: String): Listing {
        val sorted = files.withIndex().sortedWith(compareByDescending<IndexedValue<Attachment>> { it.value.ts }.thenBy { it.index }).map { it.value }
        val counts = mutableMapOf("all" to sorted.size)
        sorted.forEach { counts[kind(it)] = (counts[kind(it)] ?: 0) + 1 }
        val active = if ((counts[kind] ?: 0) > 0) kind else "all"
        val shown = sorted.filter { active == "all" || kind(it) == active }
        fun dirOf(file: Attachment) = folderOf(file.name).orEmpty()
        val dir = directory.takeIf { d -> d.isNotEmpty() && shown.any { dirOf(it) == d || dirOf(it).startsWith("$d/") } }.orEmpty()
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        val folders = linkedMapOf<String, Int>()
        val here = mutableListOf<Attachment>()
        for (file in shown) {
            val parent = dirOf(file)
            if (parent == dir) {
                here += file
            } else if (parent.startsWith(prefix)) {
                val sub = parent.removePrefix(prefix).substringBefore('/')
                folders[sub] = (folders[sub] ?: 0) + 1
            }
        }
        val rows = if (dir.isEmpty()) {
            here.map { Row(it, listOf(it)) }
        } else {
            here.groupBy { it.name }.values.map { Row(it.first(), it) }
        }
        return Listing(counts, active, dir, folders.toList().sortedBy { it.first }, rows)
    }

    /** Every upload with that name, newest first (the viewer's version picker). */
    fun versions(files: List<Attachment>, name: String): List<Attachment> =
        files.withIndex().filter { it.value.name == name }
            .sortedWith(compareByDescending<IndexedValue<Attachment>> { it.value.ts }.thenBy { it.index }).map { it.value }

    /** The room's images, newest first: a swipe in the viewer goes to the next one (files.zoom). */
    fun images(files: List<Attachment>): List<Attachment> =
        files.filter { view(it.type, it.name) == View.Image }.sortedByDescending { it.ts }

    /** "240 KB", "1,2 MB". */
    fun size(bytes: Double): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "${bytes.toLong()} B"
        bytes < 1024 * 1024 -> "${(bytes / 1024).toLong()} KB"
        else -> String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / (1024 * 1024))
    }

    /** Rows of a CSV (web csvData): quotes, "" escapes, `,` or `;`; bounded. */
    fun csv(text: String, maxRows: Int = 2000, maxColumns: Int = 50): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        val delimiter = if (text.take(200).contains(',')) ',' else ';'
        fun pushCell() {
            if (row.size < maxColumns) row += cell.toString().removeSuffix("\r")
            cell.clear()
        }
        var i = 0
        while (i < text.length && rows.size < maxRows) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (text.getOrNull(i + 1) == '"') { cell.append('"'); i++ } else quoted = false
                } else {
                    cell.append(c)
                }
            } else when (c) {
                '"' -> quoted = true
                delimiter -> pushCell()
                '\n' -> { pushCell(); rows += row; row = mutableListOf() }
                else -> cell.append(c)
            }
            i++
        }
        if (rows.size < maxRows && (cell.isNotEmpty() || row.isNotEmpty())) {
            pushCell()
            rows += row
        }
        return rows
    }
}
