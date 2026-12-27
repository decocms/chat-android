package cx.deco.android.features.docs

import cx.deco.android.features.apps.AppArgs

/**
 * A doc's blocks as the pane draws them: Markdown, with ```mermaid diagrams,
 * ```card cards, `[[app:<connection>/<tool>|p|m|g]]` apps and the thread's
 * "## Tarefas" checklist drawn as what they are. iOS: `DocContent.parts`;
 * web: `web/features/documents/appMarkers.ts`, `src/taskblock.ts`.
 */
sealed interface DocPart {
    data class Markdown(val text: String) : DocPart
    data class Mermaid(val source: String) : DocPart
    data class Card(val json: String) : DocPart
    /** [occurrence] = which app marker of the doc it is (0 = the first), to rewrite its size. */
    data class App(val connection: String, val tool: String, val size: AppSize, val occurrence: Int = 0, val args: Map<String, String> = emptyMap()) : DocPart {
        /** A room app is the room's file `apps/<tool>.html`. */
        val isRoomApp: Boolean get() = connection == "room"
    }

    /** The checklist under "## Tarefas": drawn as the thread's live task list (tasks.list). */
    data object Tasks : DocPart
}

/** documents.embedded-apps: Pequeno, Médio, Grande (iOS 220/320/480 pt). */
enum class AppSize(val key: String, val heightDp: Int) {
    P("p", 220),
    M("m", 320),
    G("g", 480),
    ;

    companion object {
        fun of(key: String?): AppSize = entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: M
    }
}

object DocParts {
    // apps.default-args: optional default args, [[app:<connection>/<tool>?org=acme&site=shop|m]] (web appMarkers.ts).
    private val APP = Regex("""^\[\[app:([\w-]+)/([\w.-]+)(?:\?([^\s|\]]{1,1000}))?(?:\|([pmgPMG]))?]]$""")
    private val TASKS_HEAD = Regex("""^##[ \t]+Tarefas[ \t]*$""", RegexOption.IGNORE_CASE)
    private val ANY_HEAD = Regex("""^#{1,6}\s""")
    private val TASK_ITEM = Regex("""^\s*[-*]\s+\[( |x|X)]\s?(.*)$""")

    /**
     * Splits [text] into parts. With [liveTasks] (a thread with its tasks at
     * hand) the "## Tarefas" checklist becomes one [DocPart.Tasks]; other lines
     * of that section stay Markdown. Fences of other languages are left whole
     * for the Markdown, so a marker inside a code block stays code.
     */
    /**
     * documents.embedded-apps: the doc with [app]'s marker set to [size] ("Tamanho" is saved in the
     * doc, for everyone; web resizeDocumentApp). Null when that marker is not where it was.
     */
    fun resize(text: String, app: DocPart.App, size: AppSize): String? {
        val lines = text.split("\n").toMutableList()
        var fence = false
        var seen = 0
        for ((i, line) in lines.withIndex()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) { fence = !fence; continue }
            if (fence) continue
            val m = APP.find(trimmed) ?: continue
            if (seen++ != app.occurrence) continue
            if (m.groupValues[1] != app.connection || m.groupValues[2] != app.tool) return null
            lines[i] = line.replace(trimmed, "[[app:${app.connection}/${app.tool}|${size.key}]]")
            return lines.joinToString("\n")
        }
        return null
    }

    /** The app marker that [line] is (already trimmed), or null; docs and messages read it the same. */
    fun app(line: String): DocPart.App? {
        val m = APP.matchEntire(line) ?: return null
        val args = AppArgs.parse(m.groupValues[3]) ?: return null
        return DocPart.App(m.groupValues[1], m.groupValues[2], AppSize.of(m.groupValues[4]), args = args)
    }

    /**
     * chat.message-apps: a message's text as Markdown and the app markers on lines of their own (outside code fences),
     * numbered by [DocPart.App.occurrence]. Cards, diagrams and tasks stay the message's own Markdown.
     */
    fun message(text: String): List<DocPart> {
        if ("[[app:" !in text) return listOf(DocPart.Markdown(text))
        val parts = mutableListOf<DocPart>()
        val buffer = mutableListOf<String>()
        var fence = false
        var apps = 0
        fun flush() {
            val joined = buffer.joinToString("\n")
            if (joined.isNotBlank()) parts += DocPart.Markdown(joined.trim('\n'))
            buffer.clear()
        }
        for (line in text.split("\n")) {
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) fence = !fence
            val app = if (fence) null else app(trimmed)
            if (app == null) { buffer += line; continue }
            flush()
            parts += app.copy(occurrence = apps++)
        }
        flush()
        return parts
    }

    fun parse(text: String, liveTasks: Boolean = false): List<DocPart> {
        val parts = mutableListOf<DocPart>()
        val buffer = mutableListOf<String>()
        var special: Pair<String, MutableList<String>>? = null
        var codeFence = false
        var inTasks = false
        fun flush() {
            if (buffer.isNotEmpty()) {
                val joined = buffer.joinToString("\n")
                if (joined.isNotBlank()) parts += DocPart.Markdown(joined)
                buffer.clear()
            }
        }
        for (line in text.split("\n")) {
            val trimmed = line.trim()
            val open = special
            if (open != null) {
                if (trimmed == "```") {
                    parts += if (open.first == "mermaid") DocPart.Mermaid(open.second.joinToString("\n")) else DocPart.Card(open.second.joinToString("\n"))
                    special = null
                } else {
                    open.second += line
                }
                continue
            }
            if (codeFence) {
                buffer += line
                if (trimmed.startsWith("```")) codeFence = false
                continue
            }
            if (inTasks && ANY_HEAD.containsMatchIn(line)) inTasks = false
            when {
                trimmed == "```mermaid" || trimmed == "```card" -> {
                    flush()
                    special = trimmed.removePrefix("```") to mutableListOf()
                }
                trimmed.startsWith("```") -> {
                    codeFence = true
                    buffer += line
                }
                app(trimmed) != null -> {
                    flush()
                    parts += app(trimmed)!!.copy(occurrence = parts.count { it is DocPart.App })
                }
                liveTasks && TASKS_HEAD.matches(line) -> {
                    buffer += line
                    flush()
                    parts += DocPart.Tasks
                    inTasks = true
                }
                inTasks && TASK_ITEM.matches(line) -> Unit
                else -> buffer += line
            }
        }
        // An unclosed fence is just text.
        special?.let { (kind, lines) -> buffer += "```$kind"; buffer += lines }
        flush()
        return parts
    }

    /** Whether the doc has its own "## Tarefas" section (where the live list goes). */
    fun hasTasksSection(text: String): Boolean = text.split("\n").any { TASKS_HEAD.matches(it) }

    /**
     * The chat's Markdown has no checkboxes: a checklist item becomes a line of
     * its own, "☐ title" or "☑ ~~title~~" (the room's doc, or "## Depois").
     */
    fun checklists(text: String): String = text.split("\n").joinToString("\n") { line ->
        val m = TASK_ITEM.find(line) ?: return@joinToString line
        val title = m.groupValues[2].trim()
        if (m.groupValues[1] == " ") "☐ $title" else "☑ ~~$title~~"
    }
}
