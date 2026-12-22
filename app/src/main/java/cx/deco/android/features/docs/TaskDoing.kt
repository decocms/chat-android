package cx.deco.android.features.docs

import cx.deco.android.core.chat.Epic

/**
 * "Fazendo agora" (Pamela, deco.chat thread 99c40a62): the task an agent is on, for the task list's row and the chat's
 * working card. The server keeps when and by whom a task went to doing (shared/room.ts TaskSchema `doing`).
 * Web: decocms/chat `web/features/tasks/doing.ts`.
 */
object TaskDoing {
    /** The task the working card names, with its 1-based place in the list ([k] of [n]). */
    data class Now(val task: Epic.Task, val k: Int, val n: Int)

    /**
     * The task in doing (not done) the card names. Two in doing: the one that went to doing last (no time, from before
     * the server kept it, counts as the oldest; a tie goes to the later one in the list). None: null.
     */
    fun current(tasks: List<Epic.Task>): Now? {
        var best = -1
        tasks.forEachIndexed { i, task ->
            if (!task.isDoing) return@forEachIndexed
            if (best < 0 || (task.doing?.at ?: 0.0) >= (tasks[best].doing?.at ?: 0.0)) best = i
        }
        return if (best < 0) null else Now(tasks[best], best + 1, tasks.size)
    }

    /** How long it has been in doing, by unit: "agora", "há N min", "há N h", "há N dias". */
    sealed interface Since {
        data object Now : Since
        data class Minutes(val n: Int) : Since
        data class Hours(val n: Int) : Since
        data class Days(val n: Int) : Since
    }

    /** Since [Epic.Doing.at]; a task with no `doing` (older servers): null, the who line without a time. */
    fun since(task: Epic.Task, now: Long): Since? {
        val at = task.doing?.at ?: return null
        val minutes = ((now - at).coerceAtLeast(0.0) / 60_000).toLong()
        return when {
            minutes < 1 -> Since.Now
            minutes < 60 -> Since.Minutes(minutes.toInt())
            minutes < 1_440 -> Since.Hours((minutes / 60).toInt())
            else -> Since.Days((minutes / 1_440).toInt())
        }
    }
}
