package cx.deco.android.features.apps

import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.isChatChannelId
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Connection
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.SentVia
import cx.deco.android.core.chat.params
import cx.deco.android.features.chat.AppDraft
import cx.deco.android.features.chat.AppQuote
import cx.deco.android.features.chat.ComposerInbox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.UUID

/** Where an app comes from: a room app (`apps/<name>.html`) or a connection's tool with a screen. */
sealed interface AppSource {
    val key: String
    val title: String

    data class Room(val name: String, val fileId: String) : AppSource {
        override val key get() = "room/$name"
        override val title get() = name
    }

    /** [args]: default input of its opening tool call (apps.default-args, `?org=acme` in a marker or pin). */
    data class Connection(val id: String, val tool: String, override val title: String, val args: Map<String, String> = emptyMap()) : AppSource {
        override val key get() = "$id/$tool" + AppArgs.format(args).let { if (it.isEmpty()) "" else "?$it" }
    }
}

/** What an app may reach in the room it runs in (the pane gives the real one; tests a fake). */
interface AppEnv {
    val roomId: String
    val state: RoomState
    val thread: String
    /** "dark" or "light". */
    val theme: String
    /** "pt-BR" or "en-US". */
    val locale: String
    suspend fun roomAudio(fileId: String): Pair<String, ByteArray>
    suspend fun roomFile(fileId: String): String
    suspend fun appUI(connection: String, tool: String): ChatApi.AppUi
    suspend fun callTool(connection: String, name: String, arguments: JsonElement): JsonElement
    suspend fun setContext(connection: String, tool: String, text: String)
    suspend fun connections(): List<Connection>
    suspend fun command(method: String, params: JsonObject)
    fun openLink(url: String)

    /** composer.app-reference: the host can put an app's text in the composer instead of posting it. */
    val canCompose: Boolean get() = false

    /** Puts [draft] in the composer of the thread; false when there is no composer to take it. */
    fun compose(draft: AppDraft): Boolean = false
}

/** What the consent question says, localized by the caller. */
data class AppLabels(
    val post: String = "postar",
    val openLink: String = "abrir um link",
    val addTask: String = "criar uma tarefa",
    val moveTask: String = "mover uma tarefa",
    val mainRoom: String = "sala principal",
    val useTool: (tool: String, connection: String) -> String = { t, c -> "usar $t em $c" },
    val signInFirst: String = "Entre na conexão para usar este app.",
    /** The app did not open (the raw reason goes to the log, never on screen). */
    val failed: String = "Não deu para abrir o app.",
)

/**
 * apps.run + apps.consent: hosts an MCP App and answers its JSON-RPC (MCP
 * Apps: ui/initialize, tools/list, tools/call, ui/message, ui/open-link,
 * ui/update-model-context, ui/request-display-mode, size-changed). What the
 * app wants to do as you (post, create or move a task, use a connection,
 * open a link) asks Permitir / Cancelar first. A room app can use the room
 * tools of the web's `web/features/apps/tools.ts`.
 *
 * iOS: `AppHost` in `App/Features/Room/AppHost.swift`; web:
 * `web/features/apps/bridge.ts`. The page talks to it through [AppWebView]'s
 * shim: its `window.parent.postMessage` reaches [receive], and [deliver]
 * answers as a `message` event from the page's own window.
 */
class AppHost(
    val source: AppSource,
    private val env: AppEnv,
    private val scope: CoroutineScope,
    private val labels: AppLabels = AppLabels(),
) {
    private val receiveOnly = isChatChannelId(env.roomId)
    private val roomTools = if (receiveOnly) listOf("deco_chat_read") else ROOM_TOOLS

    /** A question for the person; [answer] once. */
    class Consent(val what: String, val detail: String, internal val reply: CompletableDeferred<Boolean>) {
        fun answer(allowed: Boolean) { reply.complete(allowed) }
    }

    private val _html = MutableStateFlow<String?>(null)
    val html: StateFlow<String?> = _html.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _height = MutableStateFlow(360)
    /** What the app asked for (size-changed), between 40 and 900 dp. */
    val height: StateFlow<Int> = _height.asStateFlow()
    private val _fullscreen = MutableStateFlow(false)
    val fullscreen: StateFlow<Boolean> = _fullscreen.asStateFlow()
    private val _consent = MutableStateFlow<Consent?>(null)
    val consent: StateFlow<Consent?> = _consent.asStateFlow()

    /** Set by the web view: sends one JSON-RPC message to the page. */
    @Volatile var deliver: (String) -> Unit = {}

    /** The first tool result, sent once the app says it's initialized. */
    private var first: Deferred<JsonElement> = CompletableDeferred(JsonObject(emptyMap()))

    /** The arguments of the first call (its default args), sent as ui/notifications/tool-input. */
    private var firstInput: JsonObject = JsonObject(emptyMap())

    private var openingTool: JsonObject? = null

    /** Container width in dp, for hostContext. */
    var width: Int = 360

    fun setFullscreen(on: Boolean) { _fullscreen.value = on }

    /** Fetches the app's HTML and starts its first tool call. */
    suspend fun load() {
        _error.value = null
        try {
            when (source) {
                is AppSource.Room -> {
                    _html.value = env.roomFile(source.fileId)
                    first = CompletableDeferred(textResult(roomRead()))
                }
                is AppSource.Connection -> {
                    val (html, tool) = env.appUI(source.id, source.tool)
                    val descriptor = tool as? JsonObject
                    val schema = (descriptor?.get("inputSchema") as? JsonObject)
                        ?.takeIf { it["type"] == JsonPrimitive("object") }
                    val name = (descriptor?.get("name") as? JsonPrimitive)
                        ?.takeIf { it.isString }?.content
                    openingTool = if (!name.isNullOrEmpty() && schema != null) descriptor else buildJsonObject {
                        put("name", source.tool)
                        put("title", source.title.ifEmpty { source.tool })
                        put("inputSchema", schema ?: buildJsonObject { put("type", "object") })
                    }
                    val input = AppArgs.input(source.args, schema)
                    firstInput = input
                    first = scope.async { runCatching { env.callTool(source.id, source.tool, input) }.getOrElse { toolError(it.message) } }
                    _html.value = html
                }
            }
        } catch (e: ApiException) {
            cx.deco.android.features.chat.Warnings.log("app", e)
            _error.value = if (e.status == 401) labels.signInFirst else labels.failed
        } catch (e: Exception) {
            cx.deco.android.features.chat.Warnings.log("app", e)
            _error.value = labels.failed
        }
    }

    // JSON-RPC from the page

    fun receive(json: String) {
        val message = runCatching { ChatJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return
        val method = message["method"]?.jsonPrimitive?.contentOrNull ?: return
        val params = message["params"] as? JsonObject ?: JsonObject(emptyMap())
        val id = message["id"]?.takeIf { it !is JsonNull }
        scope.launch {
            if (id == null) {
                notification(method, params)
                return@launch
            }
            val answer = try {
                buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("result", handle(method, params)) }
            } catch (e: Exception) {
                buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("id", id)
                    putJsonObject("error") { put("code", -32000); put("message", e.message ?: "erro") }
                }
            }
            deliver(answer.toString())
        }
    }

    private fun send(method: String, params: JsonElement) =
        deliver(buildJsonObject { put("jsonrpc", "2.0"); put("method", method); put("params", params) }.toString())

    private suspend fun notification(method: String, params: JsonObject) {
        when (method) {
            "ui/notifications/initialized" -> {
                send("ui/notifications/tool-input", buildJsonObject { put("arguments", firstInput) })
                send("ui/notifications/tool-result", first.await())
            }
            "ui/notifications/size-changed" -> {
                val h = params["height"]?.jsonPrimitive?.doubleOrNull ?: return
                if (h > 40) _height.value = h.coerceAtMost(900.0).toInt()
            }
        }
    }

    private suspend fun handle(method: String, params: JsonObject): JsonElement = when (method) {
        "ui/initialize" -> buildJsonObject {
            put("protocolVersion", params["protocolVersion"]?.jsonPrimitive?.contentOrNull ?: "2025-06-18")
            putJsonObject("hostInfo") { put("name", "deco.chat Android"); put("version", "1") }
            putJsonObject("hostCapabilities") {
                putJsonObject("openLinks") {}
                putJsonObject("serverTools") {}
                putJsonObject("logging") {}
                putJsonObject("message") { putJsonObject("text") {} }
                putJsonObject("updateModelContext") { putJsonObject("text") {}; putJsonObject("structuredContent") {} }
            }
            putJsonObject("hostContext") {
                put("theme", env.theme)
                put("displayMode", if (_fullscreen.value) "fullscreen" else "inline")
                putJsonArray("availableDisplayModes") { add(JsonPrimitive("inline")); add(JsonPrimitive("fullscreen")) }
                putJsonObject("containerDimensions") { put("height", _height.value); put("width", width) }
                put("locale", env.locale)
                put("timeZone", java.util.TimeZone.getDefault().id)
                put("platform", "mobile")
                val me = env.state.me.orEmpty()
                putJsonObject("user") { put("email", me); put("name", env.state.displayName(me)) }
                putJsonObject("room") { put("id", env.roomId); put("title", env.state.title) }
                openingTool?.let { tool -> putJsonObject("toolInfo") { put("tool", tool) } }
                if (env.canCompose) {
                    put(APP_COMPOSE, true)
                    put(OLD_APP_COMPOSE, true)
                }
            }
        }
        "ping" -> JsonObject(emptyMap())
        "tools/list" -> buildJsonObject {
            putJsonArray("tools") {
                if (source is AppSource.Room) roomTools.forEach { name ->
                    addJsonObject {
                        put("name", name)
                        putJsonObject("inputSchema") {
                            put("type", "object")
                            if (name == "deco_chat_file") {
                                putJsonObject("properties") {
                                    putJsonObject("file_id") { put("type", "string"); put("pattern", "^[a-f0-9]{16}$") }
                                }
                                put("required", JsonArray(listOf(JsonPrimitive("file_id"))))
                            }
                        }
                        if (name == "deco_chat_file") putJsonObject("annotations") { put("readOnlyHint", true) }
                    }
                }
            }
        }
        "tools/call" -> {
            val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val arguments = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
            when (source) {
                is AppSource.Connection -> env.callTool(source.id, name, arguments)
                is AppSource.Room -> {
                    if (receiveOnly && name !in roomTools) throw ApiException(403, "this conversation is receive-only")
                    roomTool(name, arguments)
                }
            }
        }
        "ui/message" -> {
            if (receiveOnly) throw ApiException(403, "this conversation is receive-only")
            // composer.app-reference: blocks marked compose go to the composer, no question asked (nothing is posted).
            val content = (params["content"] as? JsonArray).orEmpty()
            val draft = if (env.canCompose) appDraft(content) else null
            if (draft != null) {
                if (draft.text.isBlank() && draft.quotes.isEmpty()) throw ApiException(400, "rascunho vazio")
                if (!env.compose(draft)) throw ApiException(409, "sem compositor aberto")
            } else {
                val text = content.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }.joinToString("\n").trim()
                if (text.isNotEmpty()) {
                    if (!ask(labels.post, text)) throw cancelled()
                    post(text.take(4000), env.thread)
                }
            }
            JsonObject(emptyMap())
        }
        "ui/open-link" -> {
            val url = params["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (!safeLink(url)) throw ApiException(400, "só links http(s)")
            if (!ask(labels.openLink, url)) throw cancelled()
            env.openLink(url)
            JsonObject(emptyMap())
        }
        "ui/update-model-context" -> {
            if (source is AppSource.Connection) {
                val text = (params["content"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }.joinToString("\n")
                    .ifEmpty { params["structuredContent"]?.toString().orEmpty() }
                if (text.isNotEmpty()) env.setContext(source.id, source.tool, text.take(4000))
            }
            JsonObject(emptyMap())
        }
        "ui/request-display-mode" -> {
            val mode = params["mode"]?.jsonPrimitive?.contentOrNull ?: "inline"
            _fullscreen.value = mode == "fullscreen"
            buildJsonObject { put("mode", if (mode == "fullscreen") "fullscreen" else "inline") }
        }
        else -> throw ApiException(404, "método $method não suportado")
    }

    /** Asks the person; true when they allow it. */
    private suspend fun ask(what: String, detail: String): Boolean {
        val consent = Consent(what, detail, CompletableDeferred())
        _consent.value = consent
        return try {
            consent.reply.await()
        } finally {
            if (_consent.value === consent) _consent.value = null
        }
    }

    private fun cancelled() = ApiException(403, "cancelado")

    private suspend fun post(text: String, thread: String) {
        env.command("msg", params { put("thread", thread); put("text", text); put("client_id", UUID.randomUUID().toString()); put("sent_via", SentVia.ANDROID) })
    }

    // Room tools (what a room app can do, as the web's tools.ts)

    private val audio = Mutex()

    private suspend fun roomTool(name: String, args: JsonObject): JsonElement {
        fun str(key: String) = args[key]?.jsonPrimitive?.contentOrNull
        return when (name) {
            "deco_chat_file" -> audio.withLock {
                val id = (args["file_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (id == null || !id.matches(Regex("[a-f0-9]{16}"))) return@withLock toolError("invalid file_id")
                try {
                    val (type, bytes) = env.roomAudio(id)
                    val info = buildJsonObject { put("file_id", id); put("type", type); put("size", bytes.size) }
                    val encoded = java.util.Base64.getEncoder().encodeToString(bytes)
                    JsonObject(textResult(info) + ("_decoAudioBase64" to JsonPrimitive(encoded)))
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    toolError("audio unavailable")
                }
            }
            "deco_chat_read" -> textResult(roomRead(str("thread"), args["limit"]?.jsonPrimitive?.intOrNull ?: 50))
            "deco_chat_post" -> {
                val text = str("text").orEmpty()
                if (!ask(labels.post, text)) throw cancelled()
                post(text.take(4000), str("thread") ?: env.thread)
                textResult(buildJsonObject { put("ok", true) })
            }
            "deco_chat_add_task" -> {
                val title = str("title").orEmpty()
                val epic = str("epic_id")
                val where = epic?.let { id -> env.state.epic(id)?.title } ?: labels.mainRoom
                if (!ask(labels.addTask, "$where: $title")) throw cancelled()
                env.command("task.add", params { put("epic", epic.orEmpty()); put("title", title) })
                textResult(buildJsonObject { put("ok", true) })
            }
            "deco_chat_task_status" -> {
                val id = str("task_id").orEmpty()
                val status = str("status").orEmpty()
                val title = env.state.epics.flatMap { it.tasks }.firstOrNull { it.id == id }?.title ?: id
                if (!ask(labels.moveTask, "$title → $status")) throw cancelled()
                env.command("task.status", params { put("id", id); put("status", status) })
                textResult(buildJsonObject { put("ok", true) })
            }
            "deco_chat_connections" -> textResult(buildJsonArray {
                runCatching { env.connections() }.getOrDefault(emptyList()).forEach { c ->
                    addJsonObject {
                        put("id", c.id); put("title", c.title); put("scope", c.scope)
                        putJsonArray("tools") { c.tools.forEach { add(JsonPrimitive(it.name)) } }
                    }
                }
            })
            "deco_chat_call_connection" -> {
                val cid = str("connection_id").orEmpty()
                val tool = str("tool").orEmpty()
                val arguments = args["arguments"] as? JsonObject ?: JsonObject(emptyMap())
                if (!ask(labels.useTool(tool, cid), arguments.toString())) throw cancelled()
                env.callTool(cid, tool, arguments)
            }
            else -> throw ApiException(404, "tool $name desconhecida")
        }
    }

    /** What `deco_chat_read` and a room app's first result say about the room. */
    internal fun roomRead(thread: String? = null, limit: Int = 50): JsonObject {
        val state = env.state
        val messages = state.messages(thread ?: env.thread).takeLast(limit.coerceIn(1, 100))
        return buildJsonObject {
            putJsonObject("room") { put("id", env.roomId); put("title", state.title) }
            put("me", state.me.orEmpty())
            putJsonArray("members") { state.members.forEach { add(JsonPrimitive(it)) } }
            put("doc", state.docs[""].orEmpty())
            putJsonArray("epics") {
                state.epics.forEach { e ->
                    addJsonObject {
                        put("id", e.id); put("title", e.title)
                        putJsonArray("tasks") {
                            e.tasks.forEach { t ->
                                addJsonObject {
                                    put("id", t.id); put("title", t.title)
                                    put("status", t.status ?: if (t.done) "done" else "todo"); put("owner", t.owner.orEmpty())
                                }
                            }
                        }
                    }
                }
            }
            putJsonArray("messages") {
                messages.forEach { m ->
                    addJsonObject {
                        put("id", m.id); put("from", state.displayName(m.author)); put("agent", m.isAgent); put("text", m.text); put("at", m.ts)
                    }
                }
            }
        }
    }

    companion object {
        /** The `_meta` key of a `ui/message` block that asks for a draft (web apps/model.ts), and the old name. */
        const val APP_COMPOSE = "deco-chat/compose"
        const val OLD_APP_COMPOSE = "vibebook/compose"
        /** The `_meta` key that makes a draft block a reference chip: `{ label }`. */
        const val APP_REFERENCE = "deco-chat/reference"
        const val OLD_APP_REFERENCE = "vibebook/reference"

        /**
         * The draft when every text block asks for one, else null (the message is a post). A block with a
         * reference label is a quote (chip); the others are the field's text. At most 4000 characters, 8 quotes.
         */
        fun appDraft(content: List<JsonElement>): AppDraft? {
            val blocks = content.mapNotNull { it as? JsonObject }.filter { it["type"]?.jsonPrimitive?.contentOrNull == "text" }
            fun meta(block: JsonObject) = block["_meta"] as? JsonObject
            fun flag(block: JsonObject, key: String) = meta(block)?.get(key)?.let { (it as? JsonPrimitive)?.contentOrNull == "true" } == true
            if (blocks.isEmpty() || !blocks.all { flag(it, APP_COMPOSE) || flag(it, OLD_APP_COMPOSE) }) return null
            var room = 4000
            val quotes = mutableListOf<AppQuote>()
            val lines = mutableListOf<String>()
            for (block in blocks) {
                val ref = (meta(block)?.get(APP_REFERENCE) ?: meta(block)?.get(OLD_APP_REFERENCE)) as? JsonObject
                val label = ref?.get("label")?.let { (it as? JsonPrimitive)?.contentOrNull }
                    ?.replace(Regex("\\s+"), " ")?.trim()?.take(120)?.takeIf { it.isNotEmpty() }
                val text = block["text"]?.jsonPrimitive?.contentOrNull.orEmpty().take(room.coerceAtLeast(0))
                room -= text.length
                if (label != null) {
                    if (text.isNotBlank() && quotes.size < ComposerInbox.MAX_QUOTES) quotes += AppQuote(label, text.trim())
                } else {
                    lines += text
                }
            }
            val text = lines.joinToString("\n").trimStart()
            return AppDraft(if (text.isBlank()) "" else text, quotes)
        }

        val ROOM_TOOLS = listOf(
            "deco_chat_read", "deco_chat_file", "deco_chat_post", "deco_chat_add_task", "deco_chat_task_status",
            "deco_chat_connections", "deco_chat_call_connection",
        )

        fun textResult(value: JsonElement): JsonObject = buildJsonObject {
            putJsonArray("content") { addJsonObject { put("type", "text"); put("text", value.toString()) } }
            put("structuredContent", value)
        }

        fun toolError(message: String?): JsonObject = buildJsonObject {
            putJsonArray("content") { addJsonObject { put("type", "text"); put("text", message ?: "erro") } }
            put("isError", true)
        }

        fun safeLink(url: String): Boolean = runCatching { java.net.URI(url) }.getOrNull()?.let {
            (it.scheme == "http" || it.scheme == "https") && !it.host.isNullOrEmpty() && it.userInfo == null
        } ?: false

        /**
         * The bridge shim: the page's `window.parent.postMessage` (a top-level page's
         * parent is itself) goes to the host; the host's answers arrive through
         * `__decoDeliver` as `message` events from the page's own window, so
         * `event.source === window.parent` holds as in an iframe.
         */
        const val SHIM = "(function(){if(window.__decoDeliver)return;" +
            "var native=window.postMessage.bind(window);" +
            "window.postMessage=function(m){try{decoHost.post(JSON.stringify(m));}catch(e){}};" +
            """function unpack(m){
  const r=m&&m.result;
  if(r&&typeof r._decoAudioBase64==='string'&&r.structuredContent){
    const s=r._decoAudioBase64, parts=[];
    delete r._decoAudioBase64;
    for(let i=0;i<s.length;i+=131072){
      const raw=atob(s.slice(i,i+131072)), bytes=new Uint8Array(raw.length);
      for(let j=0;j<raw.length;j++)bytes[j]=raw.charCodeAt(j);
      parts.push(bytes);
    }
    r.structuredContent.blob=new Blob(parts,{type:r.structuredContent.type});
  }
  return m;
}""" +
            "window.__decoDeliver=function(json){native(unpack(JSON.parse(json)),'*');};})();"

        /**
         * For an app drawn inline (an embed, an app in the doc): reports the page's height as
         * `size-changed`, so a plain HTML page that doesn't speak MCP Apps still gets its height.
         */
        const val MEASURE = "(function(){function s(){try{var b=document.body;if(!b)return;" +
            "var h=Math.ceil(Math.max(b.scrollHeight,b.offsetHeight));" +
            "decoHost.post(JSON.stringify({jsonrpc:'2.0',method:'ui/notifications/size-changed',params:{height:h}}));}catch(e){}}" +
            "addEventListener('load',s);addEventListener('DOMContentLoaded',function(){s();" +
            "if(window.ResizeObserver&&document.body)new ResizeObserver(s).observe(document.body);});})();"

        /** The page with the shim as its first script (right after the doctype, before the app's own). */
        fun withShim(html: String, measure: Boolean = false): String {
            val doctype = Regex("^\\s*<!doctype[^>]*>", RegexOption.IGNORE_CASE).find(html)?.value.orEmpty()
            val scripts = if (measure) "$SHIM$MEASURE" else SHIM
            return "$doctype<script>$scripts</script>\n${html.substring(doctype.length)}"
        }

        /** A JS call that delivers [json] (as a string literal: no injection). */
        fun deliverScript(json: String): String = "window.__decoDeliver(${JsonPrimitive(json)})"
    }
}
