package cx.deco.android.features.room

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.AgentUsage
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.designsystem.AgentKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A person's agents in Pessoas (Pamela's design "B", decocms/chat#1374): one chip per person with the lead agent's
 * mark and "+N", and the card "Agents de <Nome> · N" a tap opens. Pure, so it is unit-tested. The web's
 * web/features/room-sidebar/teamMarks.ts (marks, byActivity), profile/agentLive.ts (working, usage, account) and
 * agents/model.ts + planPace.ts (usageMeters, planPace). iOS: `Team` in `App/Features/Room/Team.swift`.
 */
object Team {
    /** A "doing" ack older than this is not current work (the web's DOING_MS, iOS RoomModel.fresh). */
    const val DOING_MS = 20 * 60_000L

    /** Green listening, amber working, gray off or offline. */
    enum class State { Working, Listening, Off }

    /** One agent beside a person, and what its card says. */
    data class Mark(
        val key: String,
        /** Its @name here; null when its process did not say one. */
        val name: String?,
        /** What picks its tile: its kind, or the model it reported. */
        val via: String,
        val state: State,
        /** Its switch here (only your own can be off). */
        val on: Boolean,
        /** The model its process reports, readable ("Claude Opus 5.5"); null = no process here. */
        val model: String?,
        /** Its machine's name: only your own agents say it. */
        val machine: String?,
        /** How full its context is, 0 to 100; null = not reported. */
        val context: Int?,
        /** When its process was last seen (epoch ms). */
        val seenAt: Double?,
        /** Its plan usage: only your own agents report it. */
        val usage: AgentUsage?,
    ) {
        val kind: AgentKind get() = AgentKind.of(via)
        val provider: String get() = providerName(via)
    }

    /**
     * [email]'s agents here, the most active first: yours are the room's list of your agents (callable, else `mine`),
     * another person's are the processes the room sees. Working = your agent's own session at work, or a fresh "doing" ack.
     */
    fun marks(room: AgentsRoom, acks: List<Ack>, email: String, me: String?, now: Long = System.currentTimeMillis()): List<Mark> {
        fun working(name: String?) = name != null && acks
            .filter { it.email == email && it.name == name }
            .maxByOrNull { it.ts }
            ?.let { it.status == "doing" && now - it.ts < DOING_MS } == true

        fun state(on: Boolean, working: Boolean, listening: Boolean) = when {
            on && working -> State.Working
            listening -> State.Listening
            else -> State.Off
        }

        val marks = if (me != null && email == me && (room.callable.any { it.email == me } || room.mine != null)) {
            val callable = room.callable.filter { it.email == me }
            if (callable.isNotEmpty()) {
                callable.map { row ->
                    val process = room.agents.firstOrNull { row.process != null && it.agentId == row.process }
                        ?: room.agents.firstOrNull { it.email == me && it.name == row.name }
                    val mine = room.mine?.firstOrNull { it.id == row.id || it.name == row.name }
                    val machineId = row.machine ?: mine?.machine ?: process?.machine
                    Mark(
                        key = "${row.source}:${row.id}",
                        name = row.name,
                        via = row.kind ?: mine?.kind ?: process?.who ?: "claude",
                        state = state(row.on, mine?.working == true || working(row.name), row.listening),
                        on = row.on,
                        model = process?.who?.let(::prettyModel),
                        machine = mine?.machineName ?: room.machines.firstOrNull { it.id == machineId }?.name,
                        context = (row.context ?: process?.context)?.percent,
                        seenAt = process?.seenAt,
                        usage = mine?.usage,
                    )
                }
            } else {
                room.mine.orEmpty().map { row ->
                    val process = room.agents.firstOrNull { row.process != null && it.agentId == row.process }
                        ?: room.agents.firstOrNull { it.agent == row.id }
                    Mark(
                        key = "agent:${row.id}",
                        name = row.name,
                        via = row.kind,
                        state = state(row.on, row.working || working(row.name), row.listening),
                        on = row.on,
                        model = process?.who?.let(::prettyModel),
                        machine = row.machineName ?: room.machines.firstOrNull { it.id == row.machine }?.name,
                        context = process?.context?.percent,
                        seenAt = process?.seenAt,
                        usage = row.usage,
                    )
                }
            }
        } else {
            processes(room.agents, email).mapIndexed { i, agent ->
                Mark(
                    key = "$i:${agent.agentId ?: agent.who}",
                    name = agent.name,
                    via = agent.who,
                    state = state(true, working(agent.name), agent.listening),
                    on = true,
                    model = agent.who.takeIf { it.isNotBlank() }?.let(::prettyModel),
                    machine = null,
                    context = agent.context?.percent,
                    seenAt = agent.seenAt,
                    usage = null,
                )
            }
        }
        return byActivity(marks)
    }

    /** A person's processes as the web's agentRows: the listening first, one per model and folder, at least 3. */
    private fun processes(agents: List<RoomAgent>, email: String): List<RoomAgent> {
        val seen = mutableSetOf<String>()
        val rows = agents.filter { it.email == email }.sortedByDescending { it.listening }.filter { agent ->
            val id = prettyModel(agent.who) + agent.repo
            seen.add(id) || agent.listening
        }
        return rows.take(max(3, rows.count { it.listening }))
    }

    private val RANK = mapOf(State.Working to 0, State.Listening to 1, State.Off to 2)

    /** The most active first (working, then listening, then off), else in the room's order. The first is the lead. */
    fun byActivity(marks: List<Mark>): List<Mark> =
        marks.withIndex().sortedWith(compareBy({ RANK.getValue(it.value.state) }, { it.index })).map { it.value }

    private val MODEL = Regex("^claude-(opus|sonnet|haiku|fable)-(\\d+)-(\\d+)(?:-\\d{8})?$", RegexOption.IGNORE_CASE)

    /** "claude-opus-5-5" → "Claude Opus 5.5" (the web's prettyModel); anything else as it is. */
    fun prettyModel(value: String): String = MODEL.matchEntire(value)?.destructured?.let { (family, a, b) ->
        "Claude ${family.lowercase().replaceFirstChar { it.uppercase() }} $a.$b"
    } ?: value

    /** The client's name in the card ("Claude Code · testmac"). */
    fun providerName(via: String): String = when {
        via.contains("opencode", ignoreCase = true) -> "OpenCode"
        else -> when (AgentKind.of(via)) {
            AgentKind.CLAUDE -> "Claude Code"
            AgentKind.CODEX -> "Codex"
            AgentKind.GEMINI -> "Gemini"
            AgentKind.CURSOR -> "Cursor"
            AgentKind.COPILOT -> "Copilot"
        }
    }

    // Plan usage (your own agents only)

    /** The account a usage belongs to, as the card says it: the plan from the account, else Codex's plan, capitalized. */
    data class Account(val email: String, val plan: String?)

    fun account(usage: AgentUsage?): Account? {
        val a = usage?.account?.takeIf { it.email.isNotBlank() } ?: return null
        return Account(a.email, (a.plan ?: usage.plan)?.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() })
    }

    /** The account line under the lead's name: email · plan · model (without "Claude "). */
    fun planLine(mark: Mark): String = listOfNotNull(
        account(mark.usage)?.email,
        account(mark.usage)?.plan,
        mark.model?.replace(Regex("^Claude\\s+", RegexOption.IGNORE_CASE), ""),
    ).joinToString(" · ")

    enum class Window(val lengthMs: Long, val firstMs: Long, val stepMs: Long) {
        FiveHour(5 * HOUR, HOUR, HOUR / 6),
        Week(7 * 24 * HOUR, 24 * HOUR, HOUR),
    }

    /** [pace] = % of the window passed when read; [end] = % used at the reset at this pace. */
    sealed interface Pace {
        val pace: Double
        val end: Double

        /** About [left] % over at the reset. */
        data class Left(override val pace: Double, override val end: Double, val left: Int) : Pace
        data class On(override val pace: Double, override val end: Double) : Pace

        /** Out of plan at about [outMs] (epoch ms). */
        data class Out(override val pace: Double, override val end: Double, val outMs: Long) : Pace
    }

    /** One bar: [pct] used, [resetsMs] when it resets (null = unknown), its pace tick and projection. */
    data class Meter(val window: Window, val pct: Int, val resetsMs: Long?, val pace: Pace?)

    /** The meters of a usage; [ageMs] = how old the reading is; [stale] = older than an hour (dimmed, no projection). */
    data class Meters(val meters: List<Meter>, val ageMs: Long, val stale: Boolean)

    const val HOUR = 3_600_000L

    /** Usage older than this reads as stale. */
    const val STALE_MS = HOUR

    /** 5h and Semana, each only when known and not reset yet; null when none is left. */
    fun meters(usage: AgentUsage?, now: Long = System.currentTimeMillis()): Meters? {
        usage ?: return null
        val at = usage.at.toLong()
        // A session that stands still sends its last percents again with a new `at`: no projection from such a reading.
        val old = listOfNotNull(usage.fiveHour, usage.sevenDay).any { it.resetsAt > 0 && it.resetsAt * 1000 <= at }
        val meters = listOf(Window.FiveHour to usage.fiveHour, Window.Week to usage.sevenDay).mapNotNull { (window, w) ->
            if (w == null || (w.resetsAt > 0 && w.resetsAt * 1000 < now)) return@mapNotNull null
            val pct = w.pct.coerceIn(0.0, 100.0)
            Meter(
                window,
                pct.roundToInt(),
                (w.resetsAt * 1000).toLong().takeIf { w.resetsAt > 0 },
                if (old) null else pace(window, pct, w.resetsAt, at, now),
            )
        }
        if (meters.isEmpty()) return null
        val age = max(0, now - at)
        return Meters(meters, age, age > STALE_MS)
    }

    /**
     * The pace and projection of one window read at [at] (epoch ms), as the web's planPace. Null: the window just
     * started, the reading is old, the reset is unknown or passed, or the plan is used up.
     */
    fun pace(window: Window, pct: Double, resetsAt: Double, at: Long, now: Long): Pace? {
        val reset = (resetsAt * 1000).toLong()
        val passed = at - (reset - window.lengthMs)
        if (resetsAt <= 0 || reset <= now || passed < window.firstMs || passed >= window.lengthMs) return null
        if (abs(now - at) > STALE_MS || pct >= 100) return null
        val pace = passed.toDouble() / window.lengthMs * 100
        val end = pct / pace * 100
        // Five points of margin: more than the rounded percent can move `end`.
        if (end > 105) {
            val out = reset - window.lengthMs + passed * 100 / pct
            if (out <= now) return null
            val near = Math.round(out / window.stepMs) * window.stepMs
            return Pace.Out(pace, end, if (near > now) near else near + window.stepMs)
        }
        if (end >= 95) return Pace.On(pace, end)
        // Before half of the window, half a point of usage moves this by more than 1: steps of 5.
        val by = if (pace < 50) 5 else 1
        return Pace.Left(pace, end, ((100 - end) / by).roundToInt() * by)
    }

    private fun pt(locale: Locale) = locale.language == "pt"

    /** When a window resets: "17:45" for 5h, "ter 03:45" for the week. */
    fun resets(meter: Meter, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String? {
        val at = Instant.ofEpochMilli(meter.resetsMs ?: return null).atZone(zone)
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(at)
        if (meter.window == Window.FiveHour) return time
        return "${at.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).replace(".", "")} $time"
    }

    /** When the plan runs out, as the sentence says it: "quinta às 15h", "Thursday at 3 PM"; in the 5 hours, only the time. */
    fun outWhen(window: Window, outMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val at = Instant.ofEpochMilli(outMs).atZone(zone)
        val (h, m) = at.hour to at.minute
        val time = if (pt(locale)) {
            "${if (h < 2) "à" else "às"} ${h}h${if (m != 0) "%02d".format(m) else ""}"
        } else {
            "at " + DateTimeFormatter.ofPattern(if (m != 0) "h:mm a" else "h a", Locale.US).format(at)
        }
        if (window == Window.FiveHour) return time
        val day = at.dayOfWeek.getDisplayName(TextStyle.FULL, if (pt(locale)) Locale.forLanguageTag("pt-BR") else Locale.US)
        return "${day.replace("-feira", "")} $time"
    }
}
