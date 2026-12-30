package cx.deco.android.features.docs

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.avatarColor
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.IconButton
import cx.deco.android.designsystem.decoDark
import cx.deco.android.features.room.PaneSlot
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * chat.doc-canvas: the doc's canvas, a tab next to Doc and Equipe. The board is the web's own editor
 * (decocms/chat web/features/canvas, bundled as assets/canvas-editor.js by tools/canvas-editor) in a web view, on the
 * same live doc as the text (`/yjs/<room>[~<thread>]`, the app's socket through [DocSocketBridge]); this pane draws its
 * tools and zoom as the web's CanvasPane.svelte does. The doc is the one Doc shows: the thread's, or the room's.
 */
object CanvasPane : RoomPane("canvas", R.string.pane_canvas, R.drawable.ic_room_canvas, PaneSlot.Bar) {
    /** As Doc: a DM, and a group conversation, has no doc (web phonePanes / sidePanelItems). */
    override fun available(state: RoomState, isDm: Boolean) = DocPane.available(state, isDm)

    /** An agent's open_doc opens the Doc, its open_canvas this pane (shared/events.ts `openDoc` `pane`). */
    fun paneOf(event: RoomEvent.OpenDoc): String = if (event.pane == "canvas") id else DocPane.id

    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val docs: DocsModel = viewModel(key = "docs/${room.roomId}") { DocsModel(room.session, room.api, room.roomId) }
        val state by room.session.state.collectAsStateWithLifecycle()
        val thread by room.session.thread.collectAsStateWithLifecycle()
        val ui by docs.ui.collectAsStateWithLifecycle()
        // An open_doc / open_canvas (or a `#doc` link) chose the room's doc or the thread's: Doc and Canvas share it.
        val asked by DocPane.docRequests.collectAsStateWithLifecycle()
        LaunchedEffect(asked) {
            val (roomId, roomDoc) = asked ?: return@LaunchedEffect
            if (roomId != room.roomId) return@LaunchedEffect
            DocPane.docRequests.compareAndSet(asked, null)
            docs.chooseRoomDoc(roomDoc)
        }
        val me = state.me.orEmpty()
        CanvasBoard(
            room = DocSocketBridge.room(room.roomId, DocRules.docKey(thread, ui.roomDoc)),
            by = me,
            name = state.displayName(me),
            color = avatarColor(me).toArgb(),
            modifier = modifier,
        )
    }
}

/** What the board says about itself (editor.ts `CanvasEditorState`). */
@Serializable
data class CanvasState(
    val tool: String = "select",
    val zoom: Double = 1.0,
    val selected: Int = 0,
    val count: Int = 0,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

/** The board's page and the calls into it: pure, so a JVM test reads them. */
object CanvasPage {
    /** The tools, in the web's order (CanvasPane.svelte), with their icon and name; a divider before "rect". */
    enum class Tool(val id: String, @param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
        Hand("hand", R.drawable.ic_canvas_hand, R.string.canvas_tool_hand),
        Select("select", R.drawable.ic_canvas_select, R.string.canvas_tool_select),
        Rect("rect", R.drawable.ic_canvas_rect, R.string.canvas_tool_rect),
        Ellipse("ellipse", R.drawable.ic_chat_circle, R.string.canvas_tool_ellipse),
        Arrow("arrow", R.drawable.ic_canvas_arrow, R.string.canvas_tool_arrow),
        Text("text", R.drawable.ic_canvas_text, R.string.canvas_tool_text),
    }

    fun state(json: String): CanvasState? = runCatching { ChatJson.decodeFromString<CanvasState>(json) }.getOrNull()

    /** A call on the mounted board (`window.canvas`); nothing before it mounts. Only the app's own names and numbers. */
    fun call(method: String, arg: String = ""): String = "window.canvas&&canvas.$method($arg)"
    fun setTool(tool: Tool) = call("setTool", "\"${tool.id}\"")
    fun zoomBy(factor: Double) = call("zoomBy", factor.toString())

    /** The page's colors: the web's `--vb-*` (light or dark), the board reads them (editor.ts `v()`). */
    fun theme(dark: Boolean): Map<String, Color> = if (dark) {
        with(DecoColors.Dark) {
            mapOf(
                "background" to background, "card" to card, "border" to border, "foreground" to foreground,
                "muted-foreground" to mutedForeground, "link" to DecoColors.linkDark, "special" to special,
                "success" to success, "warning" to warning, "destructive" to destructive,
            )
        }
    } else {
        with(DecoColors.Light) {
            mapOf(
                "background" to background, "card" to card, "border" to border, "foreground" to foreground,
                "muted-foreground" to mutedForeground, "link" to DecoColors.link, "special" to special,
                "success" to success, "warning" to warning, "destructive" to destructive,
            )
        }
    }

    private fun hex(color: Color) = String.format("#%06x", color.toArgb() and 0xffffff)

    /** The mount options: the doc's live room and who you are, for the others' cursors and each element's `by`. */
    fun mount(origin: String, room: String, by: String, name: String, color: Int, label: String): String = buildJsonObject {
        put("url", origin.trimEnd('/').replaceFirst(Regex("^http"), "ws") + "/yjs")
        put("room", room)
        put("by", by)
        put("name", name)
        put("color", String.format("#%06x", color and 0xffffff))
        put("label", label)
    }.toString()

    /**
     * The page: the theme, the few utility classes the board's own nodes carry (it was written for the web's Tailwind),
     * the bundle, the app's socket ([host], assets/canvas-host.js) and the mount call.
     */
    fun page(bundle: String, host: String, mount: String, dark: Boolean): String {
        val vars = theme(dark).entries.joinToString(";") { (k, v) -> "--vb-$k:${hex(v)}" }
        val css = ":root{$vars;color-scheme:${if (dark) "dark" else "light"}}" +
            "html,body{height:100%;margin:0;background:var(--vb-background);color:var(--vb-foreground);" +
            "font-family:system-ui,sans-serif;overflow:hidden}#canvas{position:fixed;inset:0}" +
            ".block{display:block}.h-full{height:100%}.w-full{width:100%}.touch-none{touch-action:none}" +
            ".select-none{user-select:none;-webkit-user-select:none}.outline-none{outline:none}" +
            ".resize-none{resize:none}.border-0{border:0}.bg-transparent{background:transparent}.p-0{padding:0}" +
            ".px-3{padding-left:12px;padding-right:12px}.pt-5{padding-top:20px}.text-center{text-align:center}" +
            ".text-sm{font-size:14px;line-height:20px}.font-medium{font-weight:500}.text-foreground{color:var(--vb-foreground)}" +
            "textarea{font-family:inherit;box-sizing:border-box}"
        return "<!doctype html><html><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no\">" +
            "<style>$css</style></head><body><div id=\"canvas\"></div>" +
            "<script>$bundle</script><script>$host</script><script>decoCanvasHost.mount($mount)</script></body></html>"
    }
}

/** The board in a web view, and over it the tools (at the foot on a phone, on top when wide), zoom and the status. */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun CanvasBoard(room: String, by: String, name: String, color: Int, modifier: Modifier) {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val dark = decoDark()
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.pane_canvas)
    var view by remember(room, dark) { mutableStateOf(CanvasState()) }
    var status by remember(room, dark) { mutableStateOf("connecting") }
    var denied by remember(room, dark) { mutableStateOf(false) }
    val main = remember { Handler(Looper.getMainLooper()) }
    val web = remember(room, dark) {
        val webView = WebView(context)
        val bridge = DocSocketBridge(scope, { path, listener -> container.realtime.raw(path, listener) }) { js ->
            main.post { webView.evaluateJavascript(js, null) }
        }
        webView.settings.javaScriptEnabled = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.setBackgroundColor(AndroidColor.TRANSPARENT)
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        }
        webView.addJavascriptInterface(
            object {
                @JavascriptInterface fun open(id: Int, url: String) = bridge.open(id, url)
                @JavascriptInterface fun send(id: Int, data: String) = bridge.send(id, data)
                @JavascriptInterface fun close(id: Int) = bridge.close(id)
            },
            "decoWs",
        )
        webView.addJavascriptInterface(
            object {
                @JavascriptInterface fun state(json: String) { CanvasPage.state(json)?.let { main.post { view = it } } }
                @JavascriptInterface fun status(value: String) { main.post { status = value } }
                @JavascriptInterface fun denied() { main.post { denied = true } }
            },
            "decoCanvasApp",
        )
        webView.tag = bridge
        val assets = context.assets
        val bundle = assets.open("canvas-editor.js").bufferedReader().use { it.readText() }
        val host = assets.open("canvas-host.js").bufferedReader().use { it.readText() }
        val mount = CanvasPage.mount(container.api.origin.toString(), room, by, name, color, label)
        webView.loadDataWithBaseURL(null, CanvasPage.page(bundle, host, mount, dark), "text/html", "utf-8", null)
        webView
    }
    DisposableEffect(web) {
        onDispose {
            web.evaluateJavascript("window.decoCanvas&&decoCanvas.destroy()", null)
            (web.tag as? DocSocketBridge)?.closeAll()
            web.destroy()
        }
    }
    val run = { js: String -> web.evaluateJavascript(js, null) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val phone = maxWidth < 600.dp
        AndroidView(factory = { web }, modifier = Modifier.fillMaxSize().testTag(A11y.Canvas.BOARD))
        Chrome(Modifier.align(if (phone) Alignment.BottomCenter else Alignment.TopCenter).padding(Spacing.lg)) {
            CanvasPage.Tool.entries.forEach { tool ->
                if (tool == CanvasPage.Tool.Rect) Divider()
                val on = view.tool == tool.id
                IconButton(
                    onClick = { run(CanvasPage.setTool(tool)) },
                    modifier = Modifier.size(if (phone) 44.dp else 36.dp)
                        .semantics { selected = on }
                        .testTag(A11y.Canvas.tool(tool.id)),
                ) {
                    // web: the tool on is a filled button (`variant="default"`), the rest ghost.
                    Box(
                        Modifier.size(if (phone) 36.dp else 30.dp)
                            .then(if (on) Modifier.background(MaterialTheme.colorScheme.primary, Radius.controlShape) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(tool.icon),
                            contentDescription = stringResource(tool.label),
                            tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(IconSize.xs),
                        )
                    }
                }
            }
        }
        Chrome(Modifier.align(if (phone) Alignment.TopStart else Alignment.BottomStart).padding(Spacing.lg)) {
            ChromeButton(R.drawable.ic_canvas_minus, R.string.canvas_zoom_out, A11y.Canvas.ZOOM_OUT) { run(CanvasPage.zoomBy(1 / 1.2)) }
            Text(
                "${Math.round(view.zoom * 100)}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(min = 40.dp).testTag(A11y.Canvas.ZOOM),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            ChromeButton(R.drawable.ic_add, R.string.canvas_zoom_in, A11y.Canvas.ZOOM_IN) { run(CanvasPage.zoomBy(1.2)) }
            ChromeButton(R.drawable.ic_files_expand, R.string.canvas_fit, A11y.Canvas.FIT) { run(CanvasPage.call("fit")) }
            Divider()
            ChromeButton(R.drawable.ic_room_undo, R.string.canvas_undo, A11y.Canvas.UNDO, enabled = view.canUndo) { run(CanvasPage.call("undo")) }
            ChromeButton(R.drawable.ic_canvas_redo, R.string.canvas_redo, A11y.Canvas.REDO, enabled = view.canRedo) { run(CanvasPage.call("redo")) }
            if (view.selected > 0) {
                ChromeButton(R.drawable.ic_chat_delete, R.string.canvas_delete, A11y.Canvas.DELETE) { run(CanvasPage.call("deleteSelection")) }
            }
        }
        val hint = when {
            denied -> R.string.canvas_denied
            status != "connected" -> R.string.canvas_connecting
            view.count == 0 -> R.string.canvas_empty
            else -> null
        }
        if (hint != null) {
            Surface(
                shape = Radius.cardShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.align(if (phone) Alignment.TopEnd else Alignment.BottomEnd)
                    .padding(Spacing.lg)
                    .widthIn(max = maxWidth / 2)
                    .then(if (phone) Modifier.padding(top = 52.dp) else Modifier)
                    .testTag(A11y.Canvas.HINT),
            ) {
                Text(
                    stringResource(hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = Spacing.sm),
                )
            }
        }
    }
}

/** A floating bar over the board (web `rounded-xl border bg-card p-1 shadow-md`). */
@Composable
private fun Chrome(modifier: Modifier, content: @Composable () -> Unit) {
    Surface(
        shape = Radius.cardShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 4.dp,
        modifier = modifier,
    ) {
        Row(Modifier.padding(Spacing.xs), verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

@Composable
private fun Divider() {
    Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

@Composable
private fun ChromeButton(@DrawableRes icon: Int, @StringRes label: Int, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp).testTag(tag)) {
        Icon(painterResource(icon), contentDescription = stringResource(label), modifier = Modifier.size(IconSize.xs))
    }
}
