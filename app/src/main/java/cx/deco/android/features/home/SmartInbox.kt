package cx.deco.android.features.home

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.InboxAgents
import cx.deco.android.core.chat.RoomMachine
import cx.deco.android.designsystem.DecoColors
import kotlin.math.roundToInt

/**
 * The phone's bar at the foot (web PhoneTabs.svelte, decocms/chat #1238 "Inbox novo"): [Inbox] opens your own Inbox
 * room (`POST /api/smart-inbox`), [Threads] is the threads for you in every room (the old "Esperando você"), [Rooms]
 * ("Salas") every room, group and DM. iOS: `HomeModel.Tab` + `PhoneTabs` in `SmartInbox.swift`.
 */
enum class PhoneTab(val key: String, @param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    Inbox("inbox", R.string.inbox_tab_inbox, R.drawable.ic_nav_home),
    Threads("threads", R.string.inbox_tab_threads, R.drawable.ic_room_threads),
    Rooms("rooms", R.string.inbox_tab_rooms, R.drawable.ic_room_people);

    companion object {
        /** The home shows Threads or Salas (Inbox is a room, never the home's tab); Threads first, as the web. */
        fun home(key: String?): PhoneTab = entries.firstOrNull { it.key == key && it != Inbox } ?: Threads
    }
}

/** The last tab picked (Threads or Salas), kept on this device as the web keeps it per browser. */
object PhoneTabStore {
    private const val KEY = "home.tab"

    fun load(context: Context): PhoneTab =
        PhoneTab.home(context.applicationContext.getSharedPreferences("home", Context.MODE_PRIVATE).getString(KEY, null))

    fun save(context: Context, tab: PhoneTab) {
        if (tab == PhoneTab.Inbox) return
        context.applicationContext.getSharedPreferences("home", Context.MODE_PRIVATE).edit { putString(KEY, tab.key) }
    }
}

/** The bar itself: [current] is marked; [threads] (what waits on you in threads) is a red number on Threads. */
@Composable
fun PhoneTabsBar(current: PhoneTab, threads: Int, onPick: (PhoneTab) -> Unit, modifier: Modifier = Modifier) {
    NavigationBar(modifier.testTag(A11y.Tabs.BAR), containerColor = MaterialTheme.colorScheme.background) {
        PhoneTab.entries.forEach { tab ->
            val count = if (tab == PhoneTab.Threads) threads else 0
            NavigationBarItem(
                selected = current == tab,
                onClick = { if (current != tab || tab == PhoneTab.Inbox) onPick(tab) },
                icon = {
                    BadgedBox(badge = {
                        if (count > 0) Badge(containerColor = DecoColors.destructive, contentColor = Color.White) {
                            Text(if (count > 99) "99+" else count.toString())
                        }
                    }) { Icon(painterResource(tab.icon), contentDescription = null) }
                },
                label = { Text(stringResource(tab.label)) },
                modifier = Modifier.testTag(A11y.Tabs.tab(tab.key)),
            )
        }
    }
}

/**
 * "Ligar como @nome" (web smart-inbox/agents.ts ligarOptions): an agent installed on a computer of yours that is
 * online and is not in this room yet, by the name its kind takes here (claude, claude-2, …).
 */
data class Ligar(val machine: RoomMachine, val kind: String, val name: String) {
    val id: String get() = "${machine.id}:$kind"
}

/** "Uso e ritmo": one line per account (machine and kind); two agents of one client on one computer share it. */
data class UsageLine(val id: String, val name: String, val kind: String, val pace: UsagePace?)

/** What "Seus agents" shows, as pure functions of `/api/books/<inbox>/agents` (JVM-tested). */
object SmartInbox {
    private val LIGAR_KINDS = listOf("claude", "codex")

    fun ligar(data: InboxAgents): List<Ligar> {
        val taken = data.mine.mapTo(HashSet()) { it.name }
        val out = mutableListOf<Ligar>()
        for (machine in data.machines) {
            if (machine.isSandbox || !machine.online) continue
            // An older CLI says nothing of its kinds: Claude only.
            val kinds = machine.kinds ?: mapOf("claude" to "")
            for (kind in LIGAR_KINDS) {
                if (kind !in kinds) continue
                if (data.mine.any { it.kind == kind && it.machine == machine.id }) continue
                val name = freeName(kind, taken)
                taken += name
                out += Ligar(machine, kind, name)
            }
        }
        return out
    }

    fun freeName(kind: String, taken: Set<String>): String {
        if (kind !in taken) return kind
        return (2..99).map { "$kind-$it" }.firstOrNull { it !in taken } ?: kind
    }

    fun usageLines(data: InboxAgents, nowMs: Long = System.currentTimeMillis()): List<UsageLine> {
        val seen = HashSet<String>()
        return data.mine.mapNotNull { agent ->
            val key = "${agent.machine.orEmpty()}:${agent.kind}"
            if (!seen.add(key)) return@mapNotNull null
            UsageLine(key, agent.name, agent.kind, UsagePace.of(agent.usage, nowMs))
        }
    }
}

/**
 * The pace of a plan's week (decocms/chat shared/usagePace.ts): how much of the week is used, what the same pace each
 * day would have used by now ("esperado hoje"), and what is left at the week's end if the pace stays.
 */
data class UsagePace(
    /** % of the week used. */
    val week: Double,
    /** % of the week passed; null: the reset is unknown. */
    val expected: Int?,
    /** % left at the week's end at this pace (0 when it runs out first); null: too early, or the reset is unknown. */
    val left: Int?,
    /** When it runs out at this pace (epoch ms), when that comes before the reset. */
    val outAtMs: Long?,
    /** The week's reset (epoch ms); null = unknown. */
    val resetsAtMs: Long?,
    /** % of the 5-hour window used, when the plan has one and it has not reset. */
    val fiveHour: Double?,
) {
    /** "no ritmo atual, sobra X%" (ok), "acaba" (tight, the only red line), or nothing to say yet (early). */
    enum class Tone { Ok, Tight, Early }

    val tone: Tone get() = when {
        left == null -> Tone.Early
        outAtMs != null -> Tone.Tight
        else -> Tone.Ok
    }

    companion object {
        const val WEEK_MS = 7 * 24 * 3_600_000L

        /** Before this part of the week has passed, a projection says too little (1% in the first hour reads as 168%). */
        private const val EARLY = 0.03

        /** null: no reading of the week, or its week already reset ("sem dado"). */
        fun of(usage: InboxAgents.Usage?, nowMs: Long): UsagePace? {
            val w = usage?.sevenDay ?: return null
            val resetsAt = if (w.resetsAt > 0) (w.resetsAt * 1000).toLong() else null
            if (resetsAt != null && resetsAt < nowMs) return null
            val five = usage.fiveHour?.takeUnless { it.resetsAt > 0 && it.resetsAt * 1000 < nowMs }?.pct
            if (resetsAt == null) return UsagePace(w.pct, null, null, null, null, five)
            val passed = (1 - (resetsAt - nowMs).toDouble() / WEEK_MS).coerceIn(0.0, 1.0)
            val expected = (passed * 100).roundToInt()
            if (passed < EARLY) return UsagePace(w.pct, expected, null, null, resetsAt, five)
            val projected = w.pct / passed
            val left = maxOf(0, (100 - projected).roundToInt())
            // At this pace (pct per ms since the week began), 100% comes at:
            val start = resetsAt - WEEK_MS
            val outAt = if (projected > 100 && w.pct > 0) (start + 100 / w.pct * (nowMs - start)).roundToLong() else null
            return UsagePace(w.pct, expected, left, outAt, resetsAt, five)
        }

        private fun Double.roundToLong(): Long = kotlin.math.round(this).toLong()
    }
}
