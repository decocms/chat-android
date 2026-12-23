package cx.deco.android.features.docs

import cx.deco.android.R
import cx.deco.android.features.chat.Warnings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.Decision
import cx.deco.android.core.chat.DocVersion
import cx.deco.android.core.chat.DocVersionText
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Reminder
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.params
import cx.deco.android.core.ui.RelativeTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.util.Locale

/** A room command: its method and parameters (their effect comes back as events). */
data class Command(val method: String, val params: JsonObject)

/**
 * What the doc, tasks, decisions and reminders panes send (decocms/chat
 * `src/book.ts` room commands). Pure, so the tests pin each shape.
 * iOS: `RoomModel` saveDoc/toggle/updateTask/deleteTask/….
 */
object DocCommands {
    /** "" (the room's doc) goes without `epic`. */
    private fun epicParams(epic: String) = params { if (epic.isNotEmpty()) put("epic", epic) }

    fun fetch(epic: String) = Command("doc.get", epicParams(epic))

    /** The whole text; the server doesn't echo it to the sender, so a fetch follows. */
    fun save(epic: String, text: String) = Command("doc", params { put("text", text); if (epic.isNotEmpty()) put("epic", epic) })

    fun versions(epic: String) = Command("doc.versions", epicParams(epic))

    fun version(id: Long) = Command("doc.version", params { put("id", id) })

    fun files() = Command("files.get", params())

    fun toggle(task: Epic.Task) = Command("task.toggle", params { put("id", task.id) })

    /**
     * tasks.edit: a rename when the title changed, an assign with only what
     * changed (an empty owner/due clears it, as the web's "sem dono").
     */
    fun editTask(task: Epic.Task, title: String, owner: String?, due: String): List<Command> {
        val out = mutableListOf<Command>()
        val newTitle = title.trim()
        if (newTitle.isNotEmpty() && newTitle != task.title) out += Command("task.rename", params { put("id", task.id); put("title", newTitle) })
        val ownerChanged = (owner ?: "") != (task.owner ?: "")
        val dueChanged = due.trim() != (task.due ?: "")
        if (ownerChanged || dueChanged) {
            out += Command("task.assign", params {
                put("id", task.id)
                if (ownerChanged) put("owner", owner ?: "")
                if (dueChanged) put("due", due.trim())
            })
        }
        return out
    }

    fun deleteTask(task: Epic.Task) = Command("task.del", params { put("id", task.id) })

    fun deleteDecision(decision: Decision) = Command("decision.del", params { put("id", decision.id) })

    fun enableReminder(reminder: Reminder, on: Boolean) = Command("reminder.enable", params { put("id", reminder.id); put("on", on) })

    fun deleteReminder(reminder: Reminder) = Command("reminder.delete", params { put("id", reminder.id) })
}

object DocRules {
    /** The doc on screen: the room's ("") on main or when asked for, else the thread's. */
    fun docKey(thread: String, roomDoc: Boolean): String = if (roomDoc || thread == MAIN_THREAD) "" else thread

    /** documents.copy: the doc as it is stored (Markdown), or nothing to copy while it loads or is empty. */
    fun copyable(doc: String?): String? = doc?.takeIf { it.isNotBlank() }

    /** documents.copy: the copy button shows its check this long (web and desktop: 1.5 s). */
    const val COPIED_MS = 1_500L

    /** A reminder's file name: no ".md", no slashes (web `reminderFileName`). */
    /** documents.edit: leaving the shared editor; what was typed while it was not connected and synced is kept. */
    fun finishLive(ui: DocsModel.Ui): DocsModel.Ui {
        val confirmed = ui.liveStatus == LiveStatus.Connected && ui.synced
        return ui.copy(editing = false, draft = "", unsaved = if (!confirmed && ui.typed) ui.draft else null)
    }

    /** reminders.edit: "Ligado" is locked while the reminder has an error (web RemindersPanel.svelte). */
    fun canToggle(reminder: Reminder): Boolean = reminder.error == null

    /**
     * documents.versions: a version's number as the web's picker says it ("v3"): its place in the list, the newest
     * the highest. [versions] newest first (RoomState keeps them so). Null when the list does not have it.
     */
    fun versionNumber(versions: List<DocVersion>, id: Long): Int? =
        versions.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { versions.size - it }

    /** Who wrote a version, as the web names them: the agent is Claude, the shared editor and the tasks by what they are. */
    fun versionBy(by: List<String>, name: (String) -> String, agent: String, live: String, tasks: String): String =
        by.joinToString(", ") {
            when (it) {
                "agent" -> agent
                "yjs" -> live
                "tasks" -> tasks
                else -> name(it)
            }
        }

    /**
     * "Ver na conversa": the doc's own thread (the room's doc is the main one) at the newest message up to the version's
     * [msgId], the chat at that moment (web `DocumentVersions.chat`). Null without a msgId.
     */
    fun openedVersion(version: DocVersionText?, id: Long, key: String): DocVersionText? =
        version?.takeIf { it.id == id && it.epic == key }

    fun versionInChat(messages: List<Message>, epic: String, msgId: Long?): Pair<String, Long>? {
        msgId ?: return null
        val thread = epic.ifEmpty { MAIN_THREAD }
        val at = messages.filter { it.thread == thread && it.id <= msgId }.maxByOrNull { it.id }
        return thread to (at?.id ?: msgId)
    }

    fun reminderName(name: String): String = name.trim().replace(Regex("""\.md$""", RegexOption.IGNORE_CASE), "").replace(Regex("""[\\/]"""), "-")

    /** decisions.list: newest first, grouped by day ("Hoje", "Ontem", the date). */
    fun byDay(
        decisions: List<Decision>,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): List<Pair<String, List<Decision>>> =
        decisions.distinctBy { it.id }.sortedByDescending { it.ts }
            .groupBy { RelativeTime.day(it.ts, now, zone, locale) }
            .toList()
}

/**
 * The doc pane's own state (documents.*): editing, versions, full screen,
 * room/thread doc. Shared by the pane's header ([DocPane.Actions]) and its
 * content, both reading `viewModel(key = "doc/<room>")`.
 */
class DocsModel(private val session: RoomSession, private val api: ChatApi, private val roomId: String) : ViewModel() {
    data class Ui(
        val editing: Boolean = false,
        val draft: String = "",
        val full: Boolean = false,
        val versions: Boolean = false,
        /** In a thread, show the room's doc instead (Doc da sala). */
        val roomDoc: Boolean = false,
        /** The old version shown above the doc (its id); null = only the current one. */
        val opened: Long? = null,
        /** The doc [opened] belongs to: another thread's doc on screen closes it (web: `docVersionOpen.epic === key`). */
        val openedKey: String? = null,
        val saving: Boolean = false,
        /** documents.edit: the shared (Yjs) editor; false = it was refused, the plain text editor instead. */
        val live: Boolean = true,
        val liveStatus: LiveStatus = LiveStatus.Connecting,
        val synced: Boolean = false,
        /** Typed here since the editor opened (an edit the room may not have confirmed). */
        val typed: Boolean = false,
        /** An edit that was not confirmed when "Pronto" was hit: Usar, Copiar or Descartar. */
        val unsaved: String? = null,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    fun key(thread: String): String = DocRules.docKey(thread, _ui.value.roomDoc)

    fun fetch(key: String, onError: (Int) -> Unit) = send(listOf(DocCommands.fetch(key), DocCommands.files()), onError)

    fun edit(current: String) = _ui.update {
        it.copy(editing = true, draft = current, live = true, liveStatus = LiveStatus.Connecting, synced = false, typed = false)
    }

    // documents.edit, live: the text comes from the shared editor; "Pronto" only leaves (the room keeps it).

    fun liveText(text: String, local: Boolean) = _ui.update { it.copy(draft = text, typed = it.typed || local) }

    fun liveStatus(status: LiveStatus) = _ui.update { it.copy(liveStatus = status, synced = it.synced && status == LiveStatus.Connected) }

    fun liveSynced(synced: Boolean) = _ui.update { it.copy(synced = synced) }

    /** The room refused the shared editor: keep editing the same text in the plain one ("Pronto" saves it whole). */
    fun liveDenied() = _ui.update { it.copy(live = false) }

    /** "Pronto" in the shared editor: back to reading; an edit typed while not connected and synced is kept to review. */
    fun finishLive() = _ui.update { DocRules.finishLive(it) }

    /** "Usar": saves the kept text as the doc. */
    fun useUnsaved(key: String, onError: (Int) -> Unit) {
        val text = _ui.value.unsaved ?: return
        _ui.update { it.copy(unsaved = null) }
        send(listOf(DocCommands.save(key, text), DocCommands.fetch(key)), onError)
    }

    fun discardUnsaved() = _ui.update { it.copy(unsaved = null) }

    fun setDraft(text: String) = _ui.update { it.copy(draft = text) }

    fun cancelEdit() = _ui.update { it.copy(editing = false, draft = "") }

    /** "Pronto": saves the whole text, reads it back, back to reading. */
    fun done(key: String, onError: (Int) -> Unit) {
        val text = _ui.value.draft
        _ui.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                run(DocCommands.save(key, text))
                run(DocCommands.fetch(key))
                _ui.update { it.copy(editing = false, draft = "", saving = false) }
            } catch (e: Exception) {
                _ui.update { it.copy(saving = false) }
                Warnings.log("doc", e)
                onError(Warnings.text(e, R.string.fail_save_doc))
            }
        }
    }

    fun setFull(full: Boolean) = _ui.update { it.copy(full = full) }

    fun toggleRoomDoc() = _ui.update { it.copy(roomDoc = !it.roomDoc, opened = null) }

    /** A `#doc` / `#doc:<thread>` link (RoomLinks): the room's doc ([room]) or the thread's, whatever was on screen. */
    fun chooseRoomDoc(room: Boolean) = _ui.update { if (it.roomDoc == room) it else it.copy(roomDoc = room, opened = null) }

    fun showVersions(key: String, onError: (Int) -> Unit) {
        _ui.update { it.copy(versions = true) }
        send(listOf(DocCommands.versions(key)), onError)
    }

    /** The list only, for the header's pill (the sheet stays closed). */
    fun fetchVersions(key: String, onError: (Int) -> Unit) = send(listOf(DocCommands.versions(key)), onError)

    fun hideVersions() = _ui.update { it.copy(versions = false) }

    fun open(version: Long, key: String, onError: (Int) -> Unit) {
        _ui.update { it.copy(opened = version, openedKey = key, versions = false) }
        send(listOf(DocCommands.version(version)), onError)
    }

    fun closeVersion() = _ui.update { it.copy(opened = null, openedKey = null) }

    /** The doc on screen is now [key]: a version opened from another doc closes, so "Restaurar" never writes it here. */
    fun showing(key: String) = _ui.update { if (it.openedKey == null || it.openedKey == key) it else it.copy(opened = null, openedKey = null) }

    /** "Restaurar": the old text becomes the doc again (a new version). */
    fun restore(key: String, text: String, onError: (Int) -> Unit) {
        _ui.update { it.copy(opened = null) }
        send(listOf(DocCommands.save(key, text), DocCommands.fetch(key)), onError)
    }

    /** reminders.edit: the form open (new, or editing one: its name stays). */
    data class ReminderDraft(
        val name: String = "",
        val text: String = "",
        /** Editing an existing reminder: the name is its file's, fixed. */
        val fixed: Boolean = false,
        /** Why it was not saved: "" = no name or no text; anything else = the save failed (its reason is in the log). */
        val error: String? = null,
        val saving: Boolean = false,
        /** documents.edit: the shared (Yjs) editor; false = it was refused, the plain text editor instead. */
        val live: Boolean = true,
        val liveStatus: LiveStatus = LiveStatus.Connecting,
        val synced: Boolean = false,
        /** Typed here since the editor opened (an edit the room may not have confirmed). */
        val typed: Boolean = false,
        /** An edit that was not confirmed when "Pronto" was hit: Usar, Copiar or Descartar. */
        val unsaved: String? = null,
    )

    private val _reminder = MutableStateFlow<ReminderDraft?>(null)
    val reminder: StateFlow<ReminderDraft?> = _reminder.asStateFlow()

    fun newReminder() {
        _reminder.value = ReminderDraft()
    }

    fun editReminder(reminder: Reminder) {
        _reminder.value = ReminderDraft(name = reminder.name ?: "", text = reminder.text, fixed = reminder.name != null)
    }

    fun setReminder(name: String = _reminder.value?.name.orEmpty(), text: String = _reminder.value?.text.orEmpty()) =
        _reminder.update { it?.copy(name = name, text = text) }

    fun closeReminder() {
        _reminder.value = null
    }

    /**
     * Saves `reminders/<name>.md`; the server reads when it runs from the text.
     * Refused, the form stays open with "Não deu para salvar o lembrete.".
     */
    fun saveReminder(onSaved: () -> Unit) {
        val draft = _reminder.value ?: return
        val name = DocRules.reminderName(draft.name)
        if (name.isEmpty() || draft.text.isBlank()) {
            _reminder.update { it?.copy(error = "") }
            return
        }
        _reminder.update { it?.copy(saving = true, error = null) }
        viewModelScope.launch {
            val error = try {
                api.uploadReminder(roomId, name, draft.text.trim())
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // "Não deu para salvar o lembrete." on screen; the server's reason only in the log.
                Warnings.log("reminder", e)
                "failed"
            }
            if (error == null) {
                _reminder.value = null
                onSaved()
            } else {
                _reminder.update { it?.copy(saving = false, error = error) }
            }
        }
    }

    /** A room app's page (documents.embedded-apps). */

    fun send(commands: List<Command>, onError: (Int) -> Unit) {
        if (commands.isEmpty()) return
        viewModelScope.launch {
            try {
                commands.forEach { run(it) }
            } catch (e: Exception) {
                Warnings.log("doc", e)
                onError(Warnings.text(e, R.string.fail_send))
            }
        }
    }

    private suspend fun run(command: Command) = session.command(command.method, command.params)
}
