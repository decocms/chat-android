package cx.deco.android.debug

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.lifecycleScope
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.deco
import cx.deco.android.features.home.HomeModel
import cx.deco.android.features.home.HomeOrder
import cx.deco.android.features.home.HomePrefs
import cx.deco.android.features.home.HomeScreen
import cx.deco.android.features.home.PrefsOnboardingStore
import cx.deco.android.features.home.Rail
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/**
 * navigation.folders with made-up rooms and a server that keeps what it is told (`--es folders on`): the home in
 * "Minha ordem" with Clientes (open), Interno and Lançamentos. `POST /api/rail` and `/api/rail/folders/:id` change
 * this fake's /api/me as decocms/chat's do, so renaming, moving, a new folder, Excluir and Desfazer can be driven
 * by their test tags (adb, UiAutomator). Nothing leaves the device.
 */
@Composable
fun FolderGallery(activity: ComponentActivity) {
    val now = remember { System.currentTimeMillis() }
    val api = remember { ChatApi("https://example.invalid/".toHttpUrl(), FolderServer(now).http()) }
    val home = remember {
        val rt = ChatRealtime(api.origin, OkHttpClient(), token = { "tok" })
        val me = MeRepository(api, rt, activity.lifecycleScope)
        val prefs = object : HomePrefs {
            override var order = HomeOrder.Mine
            override var openFolders = setOf("fclientes001")
        }
        HomeModel(me, api, { _, _, _ -> }, PrefsOnboardingStore(activity), prefs = prefs)
    }
    CompositionLocalProvider(LocalAppContainer provides activity.deco) {
        HomeScreen(
            model = home,
            onOpenSettings = {}, onOpenArchived = {}, onOpenCompany = {}, onSignOut = {},
            onOpenRoom = { _, _ -> },
        )
    }
}

private class FolderServer(now: Long) {
    private val at = now.toDouble()
    private val min = 60_000.0

    @Volatile private var me = Me(
        email = "dex@deco.cx",
        name = "Dex",
        books = listOf(
            Book("r1", "Geral", updatedAt = at - 5 * min, lastHumanId = 4, readId = 4, lastByName = "Bia", lastText = "bom dia, time", tint = "purple", position = 0.0),
            Book("r2", "Atendimento", updatedAt = at - 20 * min, lastHumanId = 9, readId = 7, lastByName = "Caio", lastText = "Cliente novo na fila", tint = "blue", position = 2.0, railFolder = "fclientes001"),
            Book("r3", "Propostas", updatedAt = at - 90 * min, lastHumanId = 3, readId = 3, lastByName = "Ana", lastText = "Proposta enviada", tint = "green", position = 3.0, railFolder = "fclientes001"),
            Book("r4", "Contratos", updatedAt = at - 26 * 60 * min, lastHumanId = 2, readId = 2, lastByName = "Rui", lastText = "Assinado ✅", tint = "orange", position = 4.0, railFolder = "fclientes001"),
            Book("r5", "Produto", updatedAt = at - 1 * min, lastHumanId = 6, readId = 6, lastByName = "Ana", lastText = "Seu agent pergunta sobre o Q1", tint = "yellow", position = 6.0, railFolder = "finterno0001"),
            Book("r6", "Design", updatedAt = at - 24 * 60 * min, lastHumanId = 5, readId = 5, lastByName = "Cecilia", lastText = "ícones novos no Figma", tint = "pink", position = 7.0, railFolder = "finterno0001"),
            Book("r7", "Lançamento Q1", updatedAt = at - 50 * 60 * min, lastHumanId = 5, readId = 5, lastByName = "Gui", lastText = "Data fechada", tint = "orange", position = 9.0, railFolder = "flanca000001"),
            Book("r8", "Campanha", updatedAt = at - 52 * 60 * min, lastHumanId = 5, readId = 5, lastByName = "Gui", lastText = "Peças aprovadas", tint = "yellow", position = 10.0, railFolder = "flanca000001"),
            Book("r9", "Marketing", updatedAt = at - 48 * 60 * min, lastHumanId = 5, readId = 5, lastByName = "Viktor", lastText = "post de sexta aprovado", tint = "green", position = 11.0),
            Book("r10", "Financeiro", updatedAt = at - 72 * 60 * min, lastHumanId = 5, readId = 5, lastByName = "Jonas", lastText = "fechamento de dezembro", tint = "orange", position = 12.0),
        ),
        folders = listOf(
            Me.Folder("fclientes001", "Clientes", "blue", 1.0),
            Me.Folder("finterno0001", "Interno", "green", 5.0),
            Me.Folder("flanca000001", "Lançamentos", "orange", 8.0),
        ),
    )

    fun http(): OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val path = request.url.encodedPath
        val sent = request.body?.let { body -> Buffer().also { body.writeTo(it) }.readUtf8() }
        val answer = synchronized(this) {
            when {
                path == "/api/me" -> ChatJson.encodeToString(Me.serializer(), me)
                path == "/api/rail" && sent != null -> {
                    val items = ChatJson.parseToJsonElement(sent).jsonObject["items"]!!.jsonArray.map { item ->
                        val o = item.jsonObject
                        o["folder"]?.let { f -> Rail.Item(f.jsonPrimitive.content, o["rooms"]!!.jsonArray.map { it.jsonPrimitive.content }) }
                            ?: Rail.Item(null, listOf(o["room"]!!.jsonPrimitive.content))
                    }
                    me = Rail.applied(me, items.filter { it.rooms.isNotEmpty() })
                    "{}"
                }
                path.startsWith("/api/rail/folders/") && sent != null -> {
                    val id = path.substringAfterLast('/')
                    val o = ChatJson.parseToJsonElement(sent).jsonObject
                    val name = o["name"]?.jsonPrimitive?.takeIf { it.isString }?.content
                    val tint = o["tint"]?.jsonPrimitive?.takeIf { it.isString }?.content
                    me = me.copy(folders = me.folders.map { if (it.id == id) it.copy(name = Rail.folderName(name), tint = tint) else it })
                    "{}"
                }
                else -> "{}"
            }
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(answer.toResponseBody()).build()
    }.build()
}
