package cx.deco.android.features.room

import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Message

/**
 * inbox.workspace: what an Inbox item is about, when it is about a thing — a
 * file or room app the ask carries or names, else one carried or named around
 * it, else the thread's doc when the ask talks about it. The room opens it
 * beside the thread (over it on a phone, with ← back to the conversation).
 * Web: `web/features/application/itemArtifact.ts`.
 */
object Workspace {
    sealed interface Artifact {
        data class File(val file: Attachment) : Artifact
        data object Doc : Artifact
    }

    const val AROUND_BEFORE = 6
    const val AROUND_AFTER = 2
    private val APP_REF = Regex("""\[\[app:room/([\w.-]+)]]|\bapps/([\w.-]+)\.html\b""")
    private val DOC_REF = Regex("""\b(doc|documento|document)\b""", RegexOption.IGNORE_CASE)

    /** The files a message carries, then the room apps its text names (the newest file of each name). */
    fun artifacts(message: Message, known: List<Attachment>): List<Attachment> {
        val byName = known.groupBy { it.name }.mapValues { (_, list) -> list.maxBy { it.ts } }
        val out = message.files.map { f -> known.firstOrNull { it.id == f.id } ?: Attachment(f.id, f.name, f.type) }.toMutableList()
        for (match in APP_REF.findAll(message.text)) {
            val name = match.groupValues[1].ifEmpty { match.groupValues[2] }
            val file = byName["apps/$name.html"] ?: continue
            if (out.none { it.id == file.id }) out += file
        }
        return out
    }

    /** [messages]: the thread's, oldest first; [focus]: the asked message. */
    fun primary(messages: List<Message>, known: List<Attachment>, focus: Long?, doc: String?): Artifact? {
        val live = messages.filter { !it.deleted }
        val index = focus?.let { f -> live.indexOfFirst { it.id == f } } ?: -1
        val asked = live.getOrNull(index)
        asked?.let { artifacts(it, known).firstOrNull() }?.let { return Artifact.File(it) }
        val around = if (index >= 0) live.subList(maxOf(0, index - AROUND_BEFORE), minOf(live.size, index + 1 + AROUND_AFTER)) else live.takeLast(AROUND_BEFORE)
        around.asReversed().firstNotNullOfOrNull { artifacts(it, known).firstOrNull() }?.let { return Artifact.File(it) }
        if (!doc.isNullOrBlank() && asked != null && DOC_REF.containsMatchIn(asked.text)) return Artifact.Doc
        return null
    }

    /** The message an Inbox item asks about (`m`/`a`/`b`/`r<id>`); a task in review (`t…`) has none. */
    fun messageOf(ref: String): Long? = ref.takeIf { it.firstOrNull() in setOf('m', 'a', 'b', 'r') }?.drop(1)?.toLongOrNull()
}
