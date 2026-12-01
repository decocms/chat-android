package cx.deco.android.features.agents

import cx.deco.android.core.chat.SandboxCard
import cx.deco.android.core.chat.SandboxList
import java.util.Base64
import java.util.Locale
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Agents na nuvem (sandboxes.*), the parts without UI: pure, unit-tested.
 * iOS: `SandboxesPane` / `TerminalView`; web: web/features/sandboxes/copy.ts
 * and terminalProtocol.ts.
 */
object Sandboxes {
    /** "Até 3 sandboxes por pessoa nesta sala." */
    const val MAX = 3

    /** Look again while a machine prepares (as the web). */
    const val POLL_MS = 5_000L

    enum class StateLabel { Running, Paused, Stopped, Starting, Pausing, Deleted, Creating, Error, Unknown, Other }

    fun stateLabel(state: String?): StateLabel = when (state) {
        "running" -> StateLabel.Running
        "paused", "suspended" -> StateLabel.Paused
        "stopped" -> StateLabel.Stopped
        "starting" -> StateLabel.Starting
        "pausing" -> StateLabel.Pausing
        "deleted" -> StateLabel.Deleted
        "creating" -> StateLabel.Creating
        "error" -> StateLabel.Error
        null, "" -> StateLabel.Unknown
        else -> StateLabel.Other
    }

    /** "US$0,13/h · US$1,20" (rate now · so far), or null = "Estimativa indisponível" (sandboxes.cost). */
    fun cost(card: SandboxCard, locale: Locale = Locale.getDefault()): String? {
        if (card.costUnknown || card.rate == null) return null
        return String.format(locale, "US$%.2f/h · US$%.2f", card.rate, card.cost ?: 0.0)
    }

    fun canCreate(list: SandboxList?): Boolean = list != null && list.connected && list.sandboxes.size < MAX

    fun polling(list: SandboxList?): Boolean = list?.sandboxes?.any { it.preparing && !it.isStudio } == true

    // sandboxes.terminal

    /** The keys a phone keyboard lacks (web TERMINAL_KEYS). */
    val KEYS = linkedMapOf(
        "Esc" to "\u001b",
        "Tab" to "\t",
        "Ctrl-C" to "\u0003",
        "↑" to "\u001b[A",
        "↓" to "\u001b[B",
        "←" to "\u001b[D",
        "→" to "\u001b[C",
        "/" to "/",
    )

    /** What the terminal's typing field holds between keys (a space: something for ⌫ to delete). */
    const val TYPING_SENTINEL = " "

    /**
     * What to send to the pty when the typing field went from [before] to [after]: what was added
     * (a new line is Enter), or one DEL per character removed; an IME that rewrote the end sends
     * DELs back to where both agree, then the new text.
     */
    fun keystrokes(before: String, after: String): String {
        val common = before.commonPrefixWith(after).length
        val erase = "\u007f".repeat(before.length - common)
        return erase + after.substring(common).replace("\r\n", "\r").replace('\n', '\r')
    }

    /** A hardware key the field doesn't turn into text: arrows, Enter, Esc, Tab (Android key codes). */
    fun hardwareKey(code: Int): String? = when (code) {
        19 -> "\u001b[A" // DPAD_UP
        20 -> "\u001b[B" // DPAD_DOWN
        21 -> "\u001b[D" // DPAD_LEFT
        22 -> "\u001b[C" // DPAD_RIGHT
        66, 160 -> "\r" // ENTER, NUMPAD_ENTER
        111 -> "\u001b" // ESCAPE
        61 -> "\t" // TAB
        else -> null
    }

    /**
     * The pty socket the server handed out, only if it is freestyle's own
     * (`wss://api.freestyle.sh/v5/vms/<vm>/pty`, slug claude, an exec): the
     * credential goes nowhere else (web terminalEndpoint).
     */
    fun terminalEndpoint(raw: String, vmId: String): HttpUrl? {
        // OkHttp parses ws(s) as http(s); keep the scheme check on the raw text.
        if (!raw.startsWith("wss://")) return null
        val url = ("https://" + raw.removePrefix("wss://")).toHttpUrlOrNull() ?: return null
        val ok = url.host == "api.freestyle.sh" && url.port == 443 && !raw.substringAfter("wss://").substringBefore('/').contains(':') &&
            vmId.isNotEmpty() && url.pathSegments == listOf("v5", "vms", vmId, "pty") &&
            url.username.isEmpty() && url.password.isEmpty() && url.fragment == null &&
            url.queryParameter("slug") == "claude" && !url.queryParameter("exec").isNullOrEmpty()
        return url.takeIf { ok }
    }

    /** `freestyle-pty` + the credential as a subprotocol (base64url, no padding), as the web does. */
    fun terminalProtocols(token: String): List<String> {
        val bytes = token.toByteArray(Charsets.UTF_8)
        require(bytes.isNotEmpty() && bytes.size <= 65_536) { "Invalid terminal credential" }
        return listOf("freestyle-pty", "freestyle-identity." + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))
    }

    enum class Control { Connected, Exited, Error }

    /** A text frame from the pty: sessionInfo / exited / error, or null. */
    fun control(text: String): Control? {
        val type = runCatching {
            (cx.deco.android.core.chat.ChatJson.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject)
                ?.get("type")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
        }.getOrNull()
        return when (type) {
            "sessionInfo" -> Control.Connected
            "exited" -> Control.Exited
            "error" -> Control.Error
            else -> null
        }
    }

    fun resize(cols: Int, rows: Int): String = """{"type":"resize","cols":$cols,"rows":$rows}"""

    private val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]|\u001B\\][^\u0007\u001B]*(\u0007|\u001B\\\\)|\u001B[()][0-9A-B]|\u001B[=>78cDEHM]")

    /** Drops ANSI escapes (colours, cursor moves) for the plain terminal (iOS `strippingANSI`). */
    fun stripAnsi(text: String): String = ANSI.replace(text, "")

    /** Most of a terminal's scrollback this text view keeps. */
    const val SCROLLBACK = 64_000

    /**
     * Appends pty output to the plain text: escapes dropped, CR LF as a line,
     * a lone CR and BEL ignored, backspace erases the last character.
     */
    fun append(screen: String, chunk: String): String {
        val out = StringBuilder(screen)
        val clean = stripAnsi(chunk).replace("\r\n", "\n")
        for (c in clean) {
            when (c) {
                '\b', '\u007f' -> if (out.isNotEmpty() && out.last() != '\n') out.setLength(out.length - 1)
                '\r', '\u0007' -> Unit
                else -> out.append(c)
            }
        }
        return if (out.length > SCROLLBACK) out.substring(out.length - SCROLLBACK) else out.toString()
    }
}
