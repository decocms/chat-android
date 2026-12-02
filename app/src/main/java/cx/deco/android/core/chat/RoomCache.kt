package cx.deco.android.core.chat

import cx.deco.android.core.LocalCache
import kotlinx.serialization.Serializable

/**
 * The rooms you opened, kept on this device (navigation.room-cache): a room
 * opened again draws at once from here, and its socket resumes from it
 * (`since`/`at`/`eh`/`rev`), so the server sends only what changed. It is a cache,
 * never the truth: the room's answer replaces it. Kept 7 days; signing out
 * clears [LocalCache] with everything in it. The spec every client follows:
 * decocms/chat `docs/replica.md` (one account per copy, never another person's
 * private ask: [PrivateAsks]). iOS: `LocalCache room-<id>.json`;
 * web: `web/features/room-cache/store.ts`.
 */
class RoomCache(private val files: LocalCache, private val now: () -> Long = System::currentTimeMillis) {
    /** What is saved: the room without what is only true now (typing, presence, an old version open). */
    @Serializable
    data class Saved(
        val id: String,
        val account: String? = null,
        val savedAt: Long = 0,
        val title: String = "",
        val me: String? = null,
        val names: Map<String, String> = emptyMap(),
        val avatars: Map<String, Double> = emptyMap(),
        val handles: Map<String, String> = emptyMap(),
        val members: List<String> = emptyList(),
        val epics: List<Epic> = emptyList(),
        val unread: List<String> = emptyList(),
        val counts: Map<String, Int> = emptyMap(),
        val complete: List<String> = emptyList(),
        val files: List<Attachment> = emptyList(),
        val pins: List<Pin> = emptyList(),
        val decisions: List<Decision> = emptyList(),
        val reminders: List<Reminder> = emptyList(),
        val polls: Map<String, Poll> = emptyMap(),
        val docs: Map<String, String> = emptyMap(),
        val at: Double? = null,
        val eh: String? = null,
        val rev: Long? = null,
        val messages: List<Message> = emptyList(),
    )

    /**
     * The saved room, ready to draw ([RoomState.cached]), or null: none, too old,
     * unreadable, or another account's ([account] null = not known yet: the
     * cache is cleared on sign-out, so what is here is this person's).
     */
    fun load(account: String?, roomId: String): RoomState? {
        val bytes = files.read(name(roomId)) ?: return null
        val saved = runCatching { ChatJson.decodeFromString<Saved>(bytes.decodeToString()) }.getOrNull()
        if (saved == null || saved.id != roomId) {
            drop(roomId)
            return null
        }
        // docs/replica.md "Account check": the row and the room it holds are both this person's.
        if (account != null && saved.account != null && !saved.account.equals(account, ignoreCase = true)) return null
        if (account != null && saved.me != null && !saved.me.equals(account, ignoreCase = true)) return null
        if (saved.savedAt < now() - MAX_AGE_MS) {
            drop(roomId)
            return null
        }
        return restore(saved)
    }

    /**
     * Saves the room as it is now: only a room that loaded and was built for
     * [account]. A room you were removed from, or never in, is dropped.
     */
    fun save(account: String?, roomId: String, state: RoomState) {
        if (state.lost != null) return drop(roomId)
        val saved = snapshot(account, roomId, state) ?: return
        files.write(name(roomId), ChatJson.encodeToString(Saved.serializer(), saved).encodeToByteArray())
    }

    fun drop(roomId: String) = files.delete(name(roomId))

    /** Forgets every saved room that is not one of [roomIds] (a room you left, archived, or lost). */
    fun keep(roomIds: Collection<String>) {
        val wanted = roomIds.toSet()
        files.names().filter { it.startsWith(PREFIX) && it.endsWith(SUFFIX) }
            .map { it.removePrefix(PREFIX).removeSuffix(SUFFIX) }
            .filter { it !in wanted }
            .forEach { files.delete(name(it)) }
    }

    fun snapshot(account: String?, roomId: String, state: RoomState): Saved? {
        if (!state.loaded || state.lost != null) return null
        if (account != null && state.me != null && !state.me.equals(account, ignoreCase = true)) return null
        val messages = PrivateAsks.visible(state.me, state.byId.values.sortedBy { it.id }).takeLast(MAX_MESSAGES)
        // A thread whose first message was cut here is no longer whole.
        val kept = messages.groupBy { it.thread }.mapValues { (_, list) -> list.first().id }
        val cut = state.byId.values.filter { it.id < (kept[it.thread] ?: Long.MAX_VALUE) }.map { it.thread }.toSet()
        return Saved(
            id = roomId,
            account = account ?: state.me,
            savedAt = now(),
            title = state.title,
            me = state.me,
            names = state.names,
            avatars = state.avatars,
            handles = state.handles,
            members = state.members,
            epics = state.epics,
            unread = state.unreadThreads.toList(),
            counts = state.counts,
            complete = (state.complete - cut).toList(),
            files = state.files,
            pins = state.pins,
            decisions = state.decisions,
            reminders = state.reminders,
            polls = state.polls,
            docs = state.docs,
            at = state.at,
            eh = state.eh,
            rev = state.rev,
            messages = messages,
        )
    }

    private fun restore(saved: Saved) = RoomState(
        title = saved.title,
        me = saved.me,
        names = saved.names,
        avatars = saved.avatars,
        handles = saved.handles,
        members = saved.members,
        epics = saved.epics,
        unreadThreads = saved.unread.toSet(),
        counts = saved.counts,
        complete = saved.complete.toSet(),
        files = saved.files,
        pins = saved.pins,
        decisions = saved.decisions,
        reminders = saved.reminders,
        polls = saved.polls,
        docs = saved.docs,
        at = saved.at,
        eh = saved.eh,
        rev = saved.rev,
        // A copy saved before the server kept private asks to their owner can still have one (Invariant 4).
        byId = PrivateAsks.visible(saved.me, saved.messages).associateBy { it.id },
        loaded = true,
        cached = true,
    )

    companion object {
        const val MAX_AGE_MS = 7 * 86_400_000L
        /** The newest messages a saved room keeps; older pages come with "older". */
        const val MAX_MESSAGES = 400
        private const val PREFIX = "room-"
        private const val SUFFIX = ".json"
        fun name(roomId: String) = "$PREFIX$roomId$SUFFIX"
    }
}
