package cx.deco.android.features.docs

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.ui.avatarColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

/** What the live editor says about its connection (y-websocket's `status` and `sync`). */
enum class LiveStatus { Connecting, Connected, Disconnected }

/**
 * The editor page's sockets, opened by the app (documents.edit): the page asks for
 * one with [open], the app connects with the person's Bearer ([connect]) and passes
 * bytes both ways as base64. Only `/yjs/<room>` on our server: the page can't send
 * the Bearer anywhere else. [deliver] runs a line of JS in the page.
 */
class DocSocketBridge(
    private val scope: CoroutineScope,
    private val connect: suspend (path: String, listener: WebSocketListener) -> WebSocket,
    private val deliver: (String) -> Unit,
) {
    private val sockets = java.util.concurrent.ConcurrentHashMap<Int, WebSocket>()
    private fun decoder(text: String): ByteArray = java.util.Base64.getDecoder().decode(text)
    private fun encoder(bytes: ByteArray): String = java.util.Base64.getEncoder().encodeToString(bytes)

    /** `/yjs/<room>` or `/yjs/<room>~<epic>`, from the URL the page built; null for anything else. */
    fun pathOf(url: String): String? {
        val path = runCatching { java.net.URI(url) }.getOrNull()?.rawPath ?: return null
        return path.takeIf { YJS.matches(it) }
    }

    fun open(id: Int, url: String) {
        val path = pathOf(url) ?: return deliver("__decoWs.close($id,4403)")
        scope.launch {
            try {
                sockets[id] = connect(path, Listener(id))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                deliver("__decoWs.close($id,1006)")
            }
        }
    }

    fun send(id: Int, base64: String) {
        val bytes = runCatching { decoder(base64) }.getOrNull() ?: return
        sockets[id]?.send(bytes.toByteString())
    }

    fun close(id: Int) {
        sockets.remove(id)?.close(1000, null)
    }

    fun closeAll() {
        sockets.keys.toList().forEach(::close)
    }

    private inner class Listener(private val id: Int) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) = deliver("__decoWs.open($id)")

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) =
            deliver("__decoWs.message($id,${JsonPrimitive(encoder(bytes.toByteArray()))})")

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            sockets.remove(id)
            deliver("__decoWs.close($id,$code)")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            sockets.remove(id)
            // A refusal at the upgrade (403: not a member) is final for y-websocket (4403); the rest reconnects.
            deliver("__decoWs.close($id,${if (response?.code == 403 || response?.code == 401) 4403 else 1006})")
        }
    }

    companion object {
        private val YJS = Regex("^/yjs/[A-Za-z0-9]+(~[A-Za-z0-9_-]+)?$")

        /** The editor page: the bundle (assets/doc-editor.js, tools/doc-editor) and its mount call. */
        fun page(bundle: String, mount: String): String =
            "<!doctype html><html><head><meta charset=\"utf-8\">" +
                "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
                "<style>html,body{height:100%;margin:0;background:transparent}#editor{height:100%}</style></head>" +
                "<body><div id=\"editor\"></div><script>$bundle</script><script>decoEditor.mount($mount)</script></body></html>"

        /** The mount options: where the doc lives and who you are for the others' cursors. */
        fun mount(origin: String, room: String, name: String, color: Int, dark: Boolean, label: String): String = buildJsonObject {
            val ws = origin.trimEnd('/').replaceFirst(Regex("^http"), "ws")
            put("url", "$ws/yjs")
            put("room", room)
            put("name", name)
            put("color", String.format("#%06x", color and 0xffffff))
            put("dark", dark)
            put("label", label)
        }.toString()

        /** The y-websocket room of a doc: the room's own (key "") or a thread's. */
        fun room(roomId: String, key: String): String = if (key.isEmpty()) roomId else "$roomId~$key"
    }
}

/**
 * documents.edit: "Editar" opens the web's shared Markdown editor (CodeMirror +
 * Yjs) in a web view, live with everyone editing the same doc, their cursors
 * with their names. [onText] = the text as it is now (local = typed here),
 * [onStatus] / [onSynced] = the connection, [onDenied] = the room refused it.
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun LiveDocEditor(
    roomId: String,
    key: String,
    me: String,
    name: String,
    label: String,
    onText: (String, Boolean) -> Unit,
    onStatus: (LiveStatus) -> Unit,
    onSynced: (Boolean) -> Unit,
    onDenied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val dark = isSystemInDarkTheme()
    val scope = rememberCoroutineScope()
    val text by rememberUpdatedState(onText)
    val status by rememberUpdatedState(onStatus)
    val synced by rememberUpdatedState(onSynced)
    val denied by rememberUpdatedState(onDenied)
    val bundle = remember { context.assets.open("doc-editor.js").bufferedReader().use { it.readText() } }
    val main = remember { Handler(Looper.getMainLooper()) }
    val web = remember(roomId, key) {
        val view = WebView(context)
        val bridge = DocSocketBridge(scope, { path, listener -> container.realtime.raw(path, listener) }) { js ->
            main.post { view.evaluateJavascript(js, null) }
        }
        view.settings.javaScriptEnabled = true
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.setBackgroundColor(AndroidColor.TRANSPARENT)
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        }
        view.addJavascriptInterface(
            object {
                @JavascriptInterface fun open(id: Int, url: String) = bridge.open(id, url)
                @JavascriptInterface fun send(id: Int, data: String) = bridge.send(id, data)
                @JavascriptInterface fun close(id: Int) = bridge.close(id)
            },
            "decoWs",
        )
        view.addJavascriptInterface(
            object {
                @JavascriptInterface fun text(value: String, local: Boolean) { main.post { text(value, local) } }
                @JavascriptInterface fun status(value: String) {
                    main.post {
                        status(
                            when (value) {
                                "connected" -> LiveStatus.Connected
                                "disconnected" -> LiveStatus.Disconnected
                                else -> LiveStatus.Connecting
                            },
                        )
                    }
                }
                @JavascriptInterface fun sync(value: Boolean) { main.post { synced(value) } }
                @JavascriptInterface fun denied() { main.post { denied() } }
            },
            "decoDoc",
        )
        view.tag = bridge
        val mount = DocSocketBridge.mount(container.api.origin.toString(), DocSocketBridge.room(roomId, key), name, avatarColor(me).toArgb(), dark, label)
        view.loadDataWithBaseURL(null, DocSocketBridge.page(bundle, mount), "text/html", "utf-8", null)
        view
    }
    DisposableEffect(web) {
        onDispose {
            web.evaluateJavascript("window.decoEditor&&decoEditor.destroy()", null)
            (web.tag as? DocSocketBridge)?.closeAll()
            web.destroy()
        }
    }
    AndroidView(factory = { web }, modifier = modifier.testTag(A11y.Doc.LIVE_EDITOR))
}
