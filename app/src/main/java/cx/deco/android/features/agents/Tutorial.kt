package cx.deco.android.features.agents

import kotlin.math.ceil

/**
 * The short film of "Adicionar agent" ([AgentTutorial]; web features/agents/tutorial.ts): a terminal opens Claude Code,
 * the prompt is typed and it connects. Pure: the picture at a moment.
 */
internal object Tutorial {
    /** What you type to open Claude Code. */
    const val OPEN_COMMAND = "claude"
    private const val CHAR_MS = 120L
    private const val PASTE_MS = 28L
    private const val START = 700L
    private const val COMMAND = 450L
    private const val OPENED = 900L
    private const val PROMPT = 600L
    private const val CONNECTING = 1400L
    private const val ALLOW = 1600L
    private const val DONE = 3200L

    /**
     * [command]: the shell's line as typed so far. [opened]: Claude Code replaced the shell. [typed]: the prompt so far.
     * [sent]: Enter was pressed. [lines]: how many of the three answers show (connecting, Allow, connected).
     */
    data class Frame(val command: String, val opened: Boolean, val typed: String, val sent: Boolean, val lines: Int)

    /** The whole film for this prompt; it starts again after it. */
    fun length(prompt: String): Long =
        START + OPEN_COMMAND.length * CHAR_MS + COMMAND + OPENED + prompt.length * PASTE_MS + PROMPT + CONNECTING + ALLOW + DONE

    fun frame(ms: Long, prompt: String): Frame {
        var left = ms - START
        val command = OPEN_COMMAND.take(typed(left, CHAR_MS))
        left -= OPEN_COMMAND.length * CHAR_MS + COMMAND
        val opened = left >= 0
        left -= OPENED
        val typed = prompt.take(typed(left, PASTE_MS))
        left -= prompt.length * PASTE_MS + PROMPT
        val sent = left >= 0
        val lines = when {
            !sent -> 0
            left < CONNECTING -> 1
            left < CONNECTING + ALLOW -> 2
            else -> 3
        }
        return Frame(command, opened, typed, sent, lines)
    }

    private fun typed(left: Long, each: Long): Int = ceil(left.toDouble() / each).toInt().coerceAtLeast(0)
}
