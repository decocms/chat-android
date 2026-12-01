package cx.deco.android.features.account

import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Login
import cx.deco.android.core.chat.Me
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** The account's pure rules, kept apart from the UI so the JVM tests reach them. */
object AccountRules {
    private val HANDLE = Regex("^[a-z0-9][a-z0-9._-]{1,23}$")

    /** "@Gui " → "gui"; null when it isn't 2 to 24 lowercase letters, digits, dot, _ or - (profile.handle). */
    fun normalizeHandle(raw: String): String? {
        val value = raw.trim().lowercase().trimStart('@').trim()
        return value.takeIf { HANDLE.matches(it) }
    }

    /** The server's limit for a name (account.name-photo). */
    const val NAME_MAX = 60

    /** A sign-in method's row in "Como você entra" (account.signin-methods). */
    data class LoginRow(val method: String, val used: Login?)

    /**
     * deco account always; email code, Google, GitHub and invite link once used
     * (the web's AccountPanel). An unused email code "always works".
     */
    fun loginRows(logins: List<Login>): List<LoginRow> {
        val byMethod = logins.associateBy { it.method }
        return listOf("studio", "email", "google", "github", "invite")
            .filter { it == "studio" || it in byMethod }
            .map { LoginRow(it, byMethod[it]) }
    }

    private val ASK = Regex("^a\\d+$")

    /**
     * Your agents waiting on you (user-center.agent-ask): the `a<msg>` waits of
     * every room, oldest first (web `user-center/asks.ts`).
     */
    fun agentAsks(me: Me?): List<Me.Wait> = me?.waits.orEmpty().filter { ASK.matches(it.ref) }.sortedBy { it.ts }

    /** The question's options (its message's choices JSON, in the wait's `about`), else none. */
    fun askOptions(ask: Me.Wait): List<String> {
        val raw = ask.about?.takeIf { it.length <= 16_384 } ?: return emptyList()
        val options = runCatching { ChatJson.parseToJsonElement(raw).jsonObject["options"]?.jsonArray }.getOrNull() ?: return emptyList()
        val list = options.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        return if (list.size in 2..8 && list.size == options.size && list.all { it.isNotBlank() && it.length <= 120 }) list else emptyList()
    }

    /** The option that approves a permission ("Aprovar", from permission.sh), else null: then the row only opens it. */
    fun askApprove(ask: Me.Wait): String? = askOptions(ask).firstOrNull { APPROVE.matches(it.trim()) }

    private val APPROVE = Regex("^(aprovar|approve)$", RegexOption.IGNORE_CASE)

    /** The question without the opener and the markdown: what the row shows. */
    fun askLine(ask: Me.Wait): String = (ask.text ?: "")
        .replace(Regex("^(⏸|❓)\\s*Seu Claude\\s*"), "")
        .replace(Regex("\\s*Só vale a resposta da sua conta logada aqui\\.?\\s*$"), "")
        .replace(Regex("[*`]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(160)

    /** The message an ask is about (`a<msg>`). */
    fun askMessage(ask: Me.Wait): Long? = ask.ref.drop(1).toLongOrNull()

    /**
     * user-center.count, as the web's `userCenterCount`: each invite, each
     * message request, and one for your agents waiting on you.
     */
    fun noticeCount(me: Me?): Int =
        if (me == null) 0 else me.invites.size + me.requests.size + (if (agentAsks(me).isNotEmpty()) 1 else 0)

    /** The centred square of a w×h image: (left, top, side). */
    fun centerSquare(width: Int, height: Int): Triple<Int, Int, Int> {
        val side = minOf(width, height)
        return Triple((width - side) / 2, (height - side) / 2, side)
    }

    /** JPEG qualities to try, best first, until one fits the server's 1 MB. */
    val JPEG_QUALITIES = listOf(85, 70, 55, 40, 30)
    const val AVATAR_SIDE = 512
    const val AVATAR_MAX_BYTES = 1_000_000
}
