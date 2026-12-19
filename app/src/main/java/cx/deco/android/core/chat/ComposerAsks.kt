package cx.deco.android.core.chat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * composer.agent-ask, the pure part (decocms/chat `web/features/composer/asks.ts` ownAsk, askExpired, composerAsks,
 * heldByComposer, askView, answerText, askReplyText; `web/features/chat-interactive/eligibility.ts` choicesOf,
 * replyIndex, answerOf, canAnswer): a question of your own Claude (the plugin's hooks: ⏸ permission or plan,
 * ❓ question) that waits on you in this thread takes the composer's place, and the thread body leaves it out while it
 * waits. Both the question and its answer stay private to you (src/privateAsk.ts; [PrivateAsks] hides the others').
 */
object ComposerAsks {
    /** The openers of claude-plugin/hooks/permission.sh and question.sh (the client twin of src/privateAsk.ts). */
    private val OPENER = Regex("^(⏸ Seu Claude (pede permissão|quer seguir)|❓ Seu Claude pergunta)")

    /** shared/room.ts ASK_LIFE_MS: too old to answer in the room (whatever asked it stopped waiting). */
    const val ASK_LIFE_MS = 15 * 60_000.0

    /**
     * web Choices: the options, how it was closed (true, "terminal", "auto": approved by a rule, "dismissed": ×) and, on
     * a permission, its [target] (the hook's tool and URL hosts) that "Aprovar sempre" makes its rule from.
     */
    data class Choices(
        val options: List<String>,
        val multi: Boolean,
        val closed: Boolean,
        val auto: Boolean = false,
        val dismissed: Boolean = false,
        val target: Target? = null,
    )

    /** shared/approveRules.ts PermissionTarget: the tool's name and the hostnames of every URL in its input. */
    data class Target(val tool: String, val hosts: List<String>)

    /** shared/approveRules.ts ApproveRuleKey: an exact tool (or `mcp__<server>__*`) and, optionally, one host. */
    data class Rule(val tool: String, val host: String? = null)

    /** web choicesOf: 2–8 non-blank options of at most 120 characters, else none. */
    fun choicesOf(raw: String?): Choices? {
        if (raw == null || raw.length > 16384) return null
        val o = runCatching { ChatJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val list = o["options"] as? JsonArray ?: return null
        val options = list.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return null }
        if (options.size !in 2..8 || options.any { it.isBlank() || it.length > 120 }) return null
        val closed = when (val c = o["closed"]) {
            null, JsonNull -> false
            is JsonPrimitive -> if (c.isString) c.content.isNotEmpty() else c.booleanOrNull ?: (c.content != "0")
            else -> true
        }
        val tag = (o["closed"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        return Choices(
            options, (o["multi"] as? JsonPrimitive)?.booleanOrNull == true, closed, tag == "auto", tag == "dismissed",
            permissionTarget(o["target"]),
        )
    }

    // "Aprovar sempre" (shared/approveRules.ts, web features/composer/asks.ts askRule/alwaysLabel)

    private const val TOOL_MAX = 200
    private const val HOSTS_MAX = 20
    private const val HOST_MAX = 253
    private val TOOL = Regex("""^[A-Za-z0-9_.:-]+\*?$""")
    private val MCP_PREFIX = Regex("""^mcp__[A-Za-z0-9][\w.-]*?__""")
    private val LABEL = Regex("""^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$""")

    /** No rule names these: Bash (a command can do anything), a plan and a question. */
    private val NEVER = setOf("Bash", "ExitPlanMode", "AskUserQuestion")

    private fun hostname(value: String) = value.trim().lowercase().removeSuffix(".")
    private fun validHost(host: String) = host.length <= HOST_MAX && host.split('.').all { LABEL.matches(it) }

    /** approveRules.ts permissionTarget: the `target` of the choices, or null when missing or not that shape. */
    fun permissionTarget(raw: kotlinx.serialization.json.JsonElement?): Target? {
        val o = raw as? JsonObject ?: return null
        val tool = (o["tool"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (tool.isBlank() || tool.length > TOOL_MAX) return null
        val hosts = when (val h = o["hosts"]) {
            null -> emptyList()
            is JsonArray -> h.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return null }
            else -> return null
        }
        if (hosts.size > HOSTS_MAX || hosts.any { it.isBlank() || it.length > HOST_MAX }) return null
        return Target(tool.trim(), hosts.map(::hostname).distinct())
    }

    /** approveRules.ts ruleProblem: whether the room would refuse this rule. */
    fun ruleValid(rule: Rule): Boolean {
        val tool = rule.tool
        if (tool.isEmpty() || tool.length > TOOL_MAX || !TOOL.matches(tool)) return false
        if (tool.endsWith("*") && !MCP_PREFIX.containsMatchIn(tool.dropLast(1))) return false
        if (tool in NEVER) return false
        val host = rule.host ?: return true
        val bare = host.removePrefix("*.")
        if (bare.isEmpty() || !validHost(bare)) return false
        return !(host.startsWith("*.") && '.' !in bare)
    }

    /** approveRules.ts proposedRule: its tool, and its host when every URL has the same one; null when none may. */
    fun proposedRule(target: Target): Rule? {
        val hosts = target.hosts.map(::hostname).distinct()
        if (hosts.size > 1) return null
        val rule = Rule(target.tool.trim(), hosts.firstOrNull()?.ifEmpty { null })
        return rule.takeIf(::ruleValid)
    }

    /** web askRule: the rule "Aprovar sempre" makes for a permission of your Claude; null for a plan, a question, Bash… */
    fun askRule(m: Message): Rule? {
        if (askView(m).kind != Kind.Permission) return null
        return choicesOf(m.choices)?.target?.let(::proposedRule)
    }

    /** web alwaysLabel's {target}: the host, or the tool's name when the rule has none. */
    fun alwaysTarget(rule: Rule) = rule.host ?: rule.tool

    /** A row of the card: an option ([at] in the options), "Aprovar sempre para …" right after Aprovar, "Outra coisa…". */
    sealed interface Row {
        data class Option(val at: Int) : Row
        data object Always : Row
        data object Type : Row
    }

    /** web ComposerAsk.svelte `rows`: "Aprovar sempre" only on a single-choice permission with Aprovar and a rule. */
    fun rows(choices: Choices, rule: Rule?): List<Row> {
        val list = choices.options.indices.map<Int, Row> { Row.Option(it) }.toMutableList()
        val approve = choices.options.indexOf("Aprovar")
        if (rule != null && !choices.multi && approve >= 0) list.add(approve + 1, Row.Always)
        return list + Row.Type
    }

    // Several questions: the slider (web ComposerAsk.svelte step, advance, sendAll)

    /** web step: ←/→ through the questions then Revisar ([REVIEW]), round. */
    fun step(open: List<Long>, at: Long, by: Int): Long {
        val tabs = open + REVIEW
        val i = tabs.indexOf(at).coerceAtLeast(0)
        return tabs[((i + by) % tabs.size + tabs.size) % tabs.size]
    }

    /** web advance: after an answer, the next question (after [from], round) without one, else Revisar. */
    fun advance(open: List<Long>, answered: Set<Long>, from: Long): Long {
        val after = open.indexOf(from)
        val rest = open.drop(after + 1) + open.take(after.coerceAtLeast(0))
        return rest.firstOrNull { it !in answered } ?: REVIEW
    }

    /** web sendAll: only the answered questions, in the thread's order. */
    fun <M> toSend(open: List<M>, id: (M) -> Long, answers: Map<Long, String>): List<Pair<M, String>> =
        open.mapNotNull { m -> answers[id(m)]?.let { m to it } }

    /** The Revisar tab in [step] and [advance] (no message has this id). */
    const val REVIEW = -1L

    /** web ownAsk: a question of your Claude, open or not. */
    fun ownAsk(me: String?, m: Message?): Boolean =
        m != null && me != null && m.kind == "agent" && m.author == me && OPENER.containsMatchIn(m.text) && choicesOf(m.choices) != null

    /** web askExpired. */
    fun askExpired(m: Message, now: Double) = now - m.ts > ASK_LIFE_MS

    /** web replyIndex: the replies (not an agent's) to each message, oldest first. */
    fun replies(list: Collection<Message>): Map<Long, List<Message>> =
        list.filter { it.replyTo != null && it.kind != "agent" }.groupBy { it.replyTo!! }.mapValues { (_, v) -> v.sortedBy { it.id } }

    /** web answerOf: the first reply of the message's own author. */
    fun answerOf(m: Message, replies: Map<Long, List<Message>>): Message? = replies[m.id]?.firstOrNull { it.author == m.author }

    /** web canAnswer: you are a member, it is your Claude's, and you have not answered it. */
    fun canAnswer(me: String?, members: Collection<String>, m: Message, replies: Map<Long, List<Message>>): Boolean =
        me != null && me in members && m.kind == "agent" && m.author == me && answerOf(m, replies) == null

    /** web heldByComposer: the thread body does not draw this message, the composer holds it. */
    fun heldByComposer(me: String?, members: Collection<String>, m: Message, replies: Map<Long, List<Message>>, now: Double): Boolean =
        !m.deleted && ownAsk(me, m) && canAnswer(me, members, m, replies) && choicesOf(m.choices)?.closed == false && !askExpired(m, now)

    /** web composerAsks: the questions of your Claude that wait on you in [thread], the oldest first. */
    fun composerAsks(me: String?, members: Collection<String>, messages: Collection<Message>, thread: String, now: Double): List<Message> {
        if (me == null || me !in members) return emptyList()
        val replies = replies(messages)
        return messages.filter { it.thread == thread && heldByComposer(me, members, it, replies, now) }.sortedBy { it.id }
    }

    /**
     * web threadBody (the held half; the answers are Timeline's): the thread body without the questions the composer
     * holds. It does not depend on whether the composer shows: in a receive-only channel ("Esta conversa é só para
     * receber.") or in the Inbox with no agent on ("Ligue seu agent para conversar aqui") web draws its notice in the
     * composer's place, no ComposerAsk, and the waiting question still leaves the body (RoomScene.svelte,
     * SmartComposer.svelte, chat-viewport/controller.ts); its compact line shows once answered, closed or expired.
     */
    fun threadBody(me: String?, members: Collection<String>, all: Collection<Message>, list: List<Message>, now: Double): List<Message> {
        val replies = replies(all)
        return list.filterNot { heldByComposer(me, members, it, replies, now) }
    }

    enum class Kind { Permission, Plan, Question }

    /** web askView: its kind, an optional short header (a permission's tool, a question's header) and the body (Markdown). */
    data class View(val kind: Kind, val header: String, val body: String)

    fun askView(m: Message): View {
        val text = m.text.replace(Regex("""\n*Só vale a resposta da sua conta logada aqui\.?\s*$"""), "")
        if (text.startsWith("⏸ Seu Claude quer seguir")) return View(Kind.Plan, "", text.replace(Regex("""^[^\n]*\n*"""), "").trim())
        val first = text.substringBefore('\n')
        if (text.startsWith("⏸")) {
            // "⏸ Seu Claude pede permissão: **Bash** · Publica o tema\n`shopify theme push`"
            val rest = text.substring(first.length).trim()
            val head = first.replace(Regex("""^⏸ Seu Claude pede permissão:?\s*"""), "")
            val tool = Regex("""^\*\*([^*]+)\*\*""").find(head)?.groupValues?.get(1).orEmpty()
            val about = head.replace(Regex("""^\*\*[^*]+\*\*\s*(·\s*)?"""), "").trim()
            return View(Kind.Permission, tool, listOf(about, rest).filter { it.isNotEmpty() }.joinToString("\n\n"))
        }
        // The runner's question from a terminal menu has it on the first line: "❓ Seu Claude pergunta no terminal: <q>".
        val inline = Regex("""^❓ Seu Claude pergunta no terminal:\s*(.+)$""").find(first)?.groupValues?.get(1)?.trim()
        return View(
            Kind.Question,
            Regex("""·\s*\*\*([^*]+)\*\*""").find(first)?.groupValues?.get(1).orEmpty(),
            listOfNotNull(inline, text.substring(first.length).trim()).filter { it.isNotEmpty() }.joinToString("\n\n"),
        )
    }

    /** web answerText: one option, a multi-select's picked options (" · ", in their order), or what was typed. */
    fun answerText(choices: Choices, picked: Collection<Int>, other: String): String {
        val typed = other.trim()
        val labels = picked.sorted().mapNotNull { choices.options.getOrNull(it) }
        if (choices.multi) return (labels + listOfNotNull(typed.ifEmpty { null })).joinToString(" · ")
        return labels.firstOrNull() ?: typed
    }

    /**
     * web askReplyText: a typed reply to your Claude's permission or plan is a deny unless it is one of its options
     * (`permission_wait` reads a text that starts like "ok" or "sim" as an approval), so it goes with "Negar: " first.
     */
    fun askReplyText(me: String?, parent: Message?, text: String): String {
        if (parent == null || !ownAsk(me, parent) || askView(parent).kind == Kind.Question) return text
        val typed = text.trim()
        if (typed.isEmpty() || typed in choicesOf(parent.choices)!!.options) return text
        return if (Regex("""^\s*negar\b""", RegexOption.IGNORE_CASE).containsMatchIn(typed)) text else "Negar: $typed"
    }
}
