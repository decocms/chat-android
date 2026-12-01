package cx.deco.android.features.docs

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebView
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Attachment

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
    val dark = isSystemInDarkTheme()
    val html = remember(source, dark) { DocHtml.mermaid(source, dark) }
    DocWebView(
        html,
        modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(10.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)).testTag(A11y.Doc.MERMAID),
    )
}

/**
 * documents.embedded-apps: an app marker in the doc. A room app draws its
 * page with the Tamanho picker (P/M/G); an app of another connection shows
 * its name and opens the Apps pane, where the MCP bridge lives.
 */
@Composable
fun DocAppBlock(
    part: DocPart.App,
    files: List<Attachment>,
    load: suspend (Attachment) -> String,
    onOpenApps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var size by rememberSaveable(part.connection, part.tool) { mutableStateOf(part.size) }
    val file = if (part.isRoomApp) DocHtml.roomAppFile(files, part.tool) else null
    var html by remember(file?.id) { mutableStateOf<String?>(null) }
    var failed by remember(file?.id) { mutableStateOf(false) }
    LaunchedEffect(file?.id) {
        if (file != null && html == null) {
            html = try {
                load(file)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                failed = true
                null
            }
        }
    }
    Column(modifier.fillMaxWidth().testTag(A11y.Doc.app(part.tool)), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(part.tool, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (part.isRoomApp) {
                SingleChoiceSegmentedButtonRow(Modifier.testTag(A11y.Doc.APP_SIZE)) {
                    AppSize.entries.forEachIndexed { i, s ->
                        SegmentedButton(
                            selected = size == s,
                            onClick = { size = s },
                            shape = SegmentedButtonDefaults.itemShape(i, AppSize.entries.size),
                            label = { Text(s.key.uppercase()) },
                            icon = {},
                            modifier = Modifier.testTag(A11y.Doc.appSize(s.key)),
                        )
                    }
                }
            }
        }
        val frame = Modifier.fillMaxWidth().height(size.heightDp.dp).clip(RoundedCornerShape(10.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
        val page = html
        when {
            page != null -> DocWebView(page, frame)
            part.isRoomApp && file != null && !failed -> Box(frame, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)).padding(12.dp)) {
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
