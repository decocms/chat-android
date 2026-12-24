package cx.deco.android.features.docs

import cx.deco.android.core.ui.Radius
import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebView
import androidx.compose.foundation.border
import cx.deco.android.designsystem.decoDark
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Connection
import cx.deco.android.features.apps.AppSource
import cx.deco.android.features.apps.InlineApp
import cx.deco.android.features.apps.rememberRoomAppHost

/** The HTML pages the doc draws in a web view (iOS `MermaidView`, `DocApp`). Pure, so the escaping is tested. */
object DocHtml {
    const val MERMAID_SCRIPT = "https://cdn.jsdelivr.net/npm/mermaid@11.4.1/dist/mermaid.min.js"

    fun escape(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** documents.mermaid: the diagram drawn by mermaid, in the system's light or dark. */
    fun mermaid(source: String, dark: Boolean): String = """
        <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>body{margin:0;padding:8px;font-family:sans-serif;background:transparent;color:${if (dark) "#eee" else "#111"}}</style>
        <script src="$MERMAID_SCRIPT"></script></head>
        <body><pre class="mermaid">${escape(source)}</pre>
        <script>mermaid.initialize({startOnLoad:true,theme:'${if (dark) "dark" else "default"}'})</script></body></html>
    """.trimIndent()

    /** The room app a doc marker names: the newest `apps/<tool>.html` (or `<tool>.html`) of the room's files. */
    fun roomAppFile(files: List<Attachment>, tool: String): Attachment? =
        files.filter { it.name == "apps/$tool.html" || it.name == "$tool.html" }.maxByOrNull { it.ts }
}

/** A web page of the doc's, with no access to the app or files (no bridge; the room app's bridge is the Apps pane's). */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DocWebView(html: String, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                setBackgroundColor(AndroidColor.TRANSPARENT)
            }
        },
        update = { view ->
            if (view.tag != html) {
                view.tag = html
                view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }
        },
        onRelease = { it.destroy() },
        modifier = modifier,
    )
}

@Composable
fun MermaidBlock(source: String, modifier: Modifier = Modifier) {
    val dark = decoDark()
    val html = remember(source, dark) { DocHtml.mermaid(source, dark) }
    DocWebView(
        html,
        modifier.fillMaxWidth().height(260.dp).clip(Radius.controlShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, Radius.controlShape).testTag(A11y.Doc.MERMAID),
    )
}

/**
 * documents.embedded-apps: an app marker in the doc, drawn with the MCP Apps
 * bridge (features/apps InlineApp): a room app (`room/<name>`) or a
 * connection's app with a screen. "Tamanho" (P/M/G) changes the height and is
 * saved in the doc for everyone ([onResize]); "Abrir no painel Apps" beside.
 * An app the room can't find (no file, no such connection) says so. A message's
 * app (chat.message-apps) passes no [onResize]: its size is the marker's.
 */
@Composable
fun DocAppBlock(
    part: DocPart.App,
    files: List<Attachment>,
    onResize: ((AppSize) -> Unit)?,
    onOpenApps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The doc's size until the saved one comes back (or the save is refused).
    var size by remember(part) { mutableStateOf(part.size) }
    val file = if (part.isRoomApp) DocHtml.roomAppFile(files, part.tool) else null
    val api = LocalAppContainer.current.api
    val roomId = LocalRoomSession.current?.roomId
    var connection by remember(part.connection, part.tool) { mutableStateOf<Connection?>(null) }
    // Outside a room (Inbox triage) there are no connections to look in.
    var looked by remember(part.connection, part.tool) { mutableStateOf(part.isRoomApp || roomId == null) }
    LaunchedEffect(part.connection, part.tool, roomId) {
        if (!part.isRoomApp && roomId != null) {
            connection = runCatching { api.connections(roomId) }.getOrNull()
                ?.firstOrNull { c -> (c.id == part.connection || c.title == part.connection) && c.apps.any { it.tool == part.tool } }
            looked = true
        }
    }
    val source: AppSource? = remember(file?.id, connection) {
        when {
            file != null -> AppSource.Room(part.tool, file.id)
            connection != null -> connection!!.let { c -> AppSource.Connection(c.id, part.tool, c.apps.first { it.tool == part.tool }.title ?: part.tool, part.args) }
            else -> null
        }
    }
    var full by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().testTag(A11y.Doc.app(part.tool)), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(source?.title ?: part.tool, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (source != null && onResize != null) {
                SingleChoiceSegmentedButtonRow(Modifier.testTag(A11y.Doc.APP_SIZE)) {
                    AppSize.entries.forEachIndexed { i, s ->
                        SegmentedButton(
                            selected = size == s,
                            onClick = { if (size != s) { size = s; onResize(s) } },
                            shape = SegmentedButtonDefaults.itemShape(i, AppSize.entries.size),
                            label = { Text(s.key.uppercase()) },
                            icon = {},
                            modifier = Modifier.testTag(A11y.Doc.appSize(s.key)),
                        )
                    }
                }
            }
            IconButton(onClick = onOpenApps, modifier = Modifier.testTag(A11y.Doc.APP_OPEN)) {
                Icon(painterResource(R.drawable.ic_room_apps), contentDescription = stringResource(R.string.doc_app_open_apps))
            }
        }
        val host = source?.let { rememberRoomAppHost(it) }
        when {
            host != null -> InlineApp(host, maxHeight = size.heightDp.dp, fixedHeight = size.heightDp.dp, full = full, onCloseFull = { full = false })
            !looked || (part.isRoomApp && file == null && files.isEmpty()) -> Box(
                Modifier.fillMaxWidth().height(size.heightDp.dp).clip(Radius.controlShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, Radius.controlShape),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            else -> Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, Radius.controlShape).padding(12.dp)) {
                Text(
                    stringResource(if (part.isRoomApp) R.string.doc_app_missing else R.string.doc_app_elsewhere, part.tool),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onOpenApps) { Text(stringResource(R.string.doc_app_open_apps)) }
            }
        }
    }
}
