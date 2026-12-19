package cx.deco.android.debug

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.deco
import cx.deco.android.features.home.HomeModel
import cx.deco.android.features.home.InboxAgentsModel
import cx.deco.android.features.home.InboxAgentsTab
import cx.deco.android.features.home.InboxAgentsView
import cx.deco.android.features.home.PhoneTab
import cx.deco.android.features.home.PhoneTabStore
import cx.deco.android.features.home.PrefsOnboardingStore
import cx.deco.android.navigation.RailShell
import cx.deco.android.navigation.ShellModel
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * The new Inbox with made-up data, no server (`--es inbox threads|rooms|agents|usage`): the home on Threads or Salas
 * with the bar at its foot, and "Seus agents" on Agents or Uso e ritmo. Every request is answered here.
 */
@Composable
fun InboxGallery(activity: ComponentActivity, mode: String) {
    val now = remember { System.currentTimeMillis() }
    val api = remember { ChatApi("https://example.invalid/".toHttpUrl(), sampleHttp(now, dms = mode != "dms-empty")) }
    when (mode) {
        "agents", "usage" -> {
            val model = remember { InboxAgentsModel(api, INBOX) }
            LaunchedEffect(model) { model.load() }
            // The room's pane sits in a Surface that sets the text colour; so does this.
            androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Text(
                    stringResource(R.string.inbox_agents_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(16.dp),
                )
                InboxAgentsView(model, start = if (mode == "usage") InboxAgentsTab.Usage else InboxAgentsTab.Agents)
            }
            }
        }
        else -> {
            val shell = remember { ShellModel() }
            val home = remember {
                val rt = ChatRealtime(api.origin, OkHttpClient(), token = { "tok" })
                val me = MeRepository(api, rt, activity.lifecycleScope)
                PhoneTabStore.save(
                    activity,
                    when (mode) {
                        "rooms" -> PhoneTab.Rooms
                        "dms", "dms-empty" -> PhoneTab.Dms
                        else -> PhoneTab.Threads
                    },
                )
                HomeModel(me, api, { _, _, _ -> }, PrefsOnboardingStore(activity))
            }
            CompositionLocalProvider(LocalAppContainer provides activity.deco) {
                RailShell(
                    shellModel = shell,
                    homeModel = home,
                    // No room screen here: the room's id, so a tap on Inbox shows which room opened, over the bar.
                    room = { route, _, _ -> Text(route.roomId, Modifier.safeDrawingPadding().padding(16.dp)) },
                    onOpenRoom = { route, from -> shell.open(route, from) },
                    onCompany = {},
                    onSearch = {},
                    onNewRoom = {},
                    onNewMessage = {},
                    onEdit = {},
                    onOpenSettings = {},
                    onOpenArchived = {},
                    onSignOut = {},
                    userCenter = {},
                )
            }
        }
    }
}

private const val INBOX = "si0123456789abcdef0123"

/** The DMs and a group of the sample /api/me (`--es inbox dms-empty` leaves them out): one unread, the rest read. */
private fun dmsJson(now: Long) = """,
        {"id":"dm1","title":"x","dm":true,"peer_name":"Ana Souza","updated_at":${now - 600_000},"last_human_id":5,"read_id":2,"last_text":"Bora?"},
        {"id":"dm2","title":"x","dm":true,"peer_name":"Gui Tavano","updated_at":${now - 7_200_000},"last_human_id":1,"read_id":1,"last_text":"Valeu"},
        {"id":"g1","title":"Ana, Gui","group":true,"members":"dex@deco.cx,ana@deco.cx,gui@deco.cx","updated_at":${now - 3_000_000},"last_human_id":4,"read_id":4,"last_text":"Fechado, sexta então","last_by_name":"Gui"}"""

private fun sampleHttp(now: Long, dms: Boolean = true): OkHttpClient {
    val s = now / 1000.0
    val day = 86_400.0
    val waits = """[
        {"book_id":"r1","room":"Lançamento","ref":"m9","thread":"ep1","topic":"Onboarding","author":"ana@deco.cx","author_name":"Ana","text":"Pode revisar o fluxo de convite?","ts":${now - 120_000}},
        {"book_id":"r2","room":"Ação Comercial","ref":"a3","thread":"ep2","topic":"Proposta","author":"dex@deco.cx","author_name":"claude","text":"Posso mandar a proposta para o cliente?","ts":${now - 900_000}},
        {"book_id":"$INBOX","room":"Inbox","ref":"a7","thread":"ep9","text":"Revisão do dia pronta","ts":${now - 60_000}}]"""
    val me = """{"email":"dex@deco.cx","name":"Dex","dm":"self","books":[
        {"id":"r1","title":"Lançamento","updated_at":${now - 60_000},"last_human_id":9,"read_id":4,"last_text":"Subi a versão nova","last_by_name":"Ana"},
        {"id":"r2","title":"Ação Comercial","updated_at":${now - 3_600_000},"last_human_id":3,"read_id":3,"last_text":"Fechado","last_by_name":"Gui"}${if (dms) dmsJson(now) else ""}],
        "waits":$waits,"counts":{"r1":{"ep1":1},"r2":{"ep2":1}},"notification_level":"activity"}"""
    // The Threads tab's page (/api/inbox/threads): a done thread (left out), one by your agent, one you only follow.
    // ep2 has no row here: its ask (a3) makes it a row of its own.
    val threads = """{"threads":[
        {"book_id":"r1","room":"Lançamento","thread":"ep1","title":"Onboarding","why":["mentioned"],"creator":"ana@deco.cx","creator_agent":null,
         "last":{"id":9,"author":"ana@deco.cx","author_name":"Ana","kind":null,"name":null,"via":null,"text":"Pode revisar o fluxo de convite?"},
         "ts":${now - 120_000},"done":false,"status":"doing","tasks":{"done":0,"total":0}},
        {"book_id":"r1","room":"Lançamento","thread":"ep4","title":"Release notes","why":["agent"],"creator":"dex@deco.cx","creator_agent":{"via":"claude"},
         "last":{"id":7,"author":"dex@deco.cx","author_name":"Dex","kind":"agent","name":"claude","via":"claude","text":"Rascunho pronto em docs/release.md"},
         "ts":${now - 2_400_000},"done":false,"status":"todo","tasks":{"done":0,"total":0}},
        {"book_id":"r2","room":"Ação Comercial","thread":"ep5","title":"Contrato antigo","why":["wrote"],"creator":"gui@deco.cx","creator_agent":null,
         "last":{"id":2,"author":"gui@deco.cx","author_name":"Gui","kind":null,"name":null,"via":null,"text":"Feito"},
         "ts":${now - 600_000},"done":true,"status":"done","tasks":{"done":0,"total":0}},
        {"book_id":"r2","room":"Ação Comercial","thread":"ep6","title":"Planilha de preços","why":["wrote"],"creator":"dex@deco.cx","creator_agent":null,
         "last":{"id":1,"author":"dex@deco.cx","author_name":"Dex","kind":null,"name":null,"via":null,"text":"Atualizei a aba 2"},
         "ts":${now - 86_400_000},"done":false,"status":"todo","tasks":{"done":0,"total":0}}],"next":null}"""
    val agents = """{"claude_on":true,"agents":[],"mine":[
        {"id":"a_claude","name":"claude","kind":"claude","machine":"m1","machine_name":"MacBook do Dex","online":true,"on":true,"listening":true,
         "usage":{"five_hour":{"pct":12,"resets_at":${s + 3 * 3600}},"seven_day":{"pct":30,"resets_at":${s + 3.5 * day}}}},
        {"id":"a_codex","name":"codex","kind":"codex","machine":"m1","machine_name":"MacBook do Dex","online":true,"on":false,"listening":false,
         "usage":{"seven_day":{"pct":62,"resets_at":${s + 3.5 * day}}}}],
        "machines":[{"id":"m1","name":"MacBook do Dex","kind":"herdr-app","online":true,"on":true,"kinds":{"claude":"2.1.4","codex":"0.9.1"}},
        {"id":"m2","name":"Mac mini","kind":"herdr","online":true,"on":false,"kinds":{"claude":"2.1.4"}}]}"""
    return OkHttpClient.Builder().addInterceptor { chain ->
        val path = chain.request().url.encodedPath
        val body = when {
            path == "/api/me" -> me
            path == "/api/inbox" -> """{"waits":$waits}"""
            path == "/api/inbox/threads" -> threads
            path == "/api/smart-inbox" -> """{"id":"$INBOX"}"""
            path.endsWith("/agents") && path.startsWith("/api/books/") -> agents
            else -> "{}"
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
    }.build()
}
