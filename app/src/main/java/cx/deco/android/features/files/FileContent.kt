package cx.deco.android.features.files

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import coil3.compose.AsyncImage
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.ui.ChatImages
import cx.deco.android.core.ui.ErrorState
import cx.deco.android.core.ui.LoadingState
import cx.deco.android.core.ui.LocalChatOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One file drawn by its kind (files.viewer): an image (zoom), a PDF's pages,
 * HTML isolated in a web view, Markdown rendered, a CSV as a table, text,
 * audio with a player; anything else offers "Abrir em outro app".
 */
@Composable
fun FileContent(room: String, file: Attachment, modifier: Modifier = Modifier, onZoomed: (Boolean) -> Unit = {}) {
    when (FilesModel.view(file.type, file.name)) {
        FilesModel.View.Image -> ZoomableImage(room, file, modifier, onZoomed)
        FilesModel.View.Pdf -> LocalFile(room, file, modifier) { PdfPages(it, Modifier.fillMaxSize()) }
        FilesModel.View.Audio -> LocalFile(room, file, modifier) { AudioPlayer(it, file, Modifier.fillMaxSize()) }
        FilesModel.View.Video -> LocalFile(room, file, modifier) {
            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                cx.deco.android.core.ui.VideoPlayer(android.net.Uri.fromFile(it), autoStart = true)
            }
        }
        FilesModel.View.Html -> FileText(room, file, modifier) { HtmlView(it, Modifier.fillMaxSize()) }
        FilesModel.View.Markdown -> FileText(room, file, modifier) { text ->
            // files.source-toggle (web file-viewer/SourceToggle.svelte): Renderizado | Código; the choice holds for
            // the next Markdown file while the app runs (web sessionStorage).
            Column(Modifier.fillMaxSize()) {
                SourceToggle(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
                if (SourceMode.code) {
                    SelectionContainer(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Text(text, fontFamily = cx.deco.android.designsystem.DecoFonts.mono, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("files.source.code"))
                    }
                } else {
                    MarkdownView(text, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp))
                }
            }
        }
        FilesModel.View.Csv -> FileText(room, file, modifier) { CsvTable(it, Modifier.fillMaxSize()) }
        FilesModel.View.Text -> FileText(room, file, modifier) {
            SelectionContainer(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text(it, fontFamily = cx.deco.android.designsystem.DecoFonts.mono, style = MaterialTheme.typography.bodySmall)
            }
        }
        FilesModel.View.Download -> OtherFile(room, file, modifier)
    }
}

/** web file-viewer/sourceMode.ts: how a Markdown file shows, formatted or its source; the last choice, for the session. */
object SourceMode {
    var code by mutableStateOf(false)
}

/** "Renderizado | Código" over a Markdown file (web SourceToggle.svelte). */
@Composable
private fun SourceToggle(modifier: Modifier = Modifier) {
    val options = listOf(false to stringResource(R.string.files_source_rendered), true to stringResource(R.string.files_source_code))
    SingleChoiceSegmentedButtonRow(modifier.testTag("files.source")) {
        options.forEachIndexed { i, (code, label) ->
            SegmentedButton(
                selected = SourceMode.code == code,
                onClick = { SourceMode.code = code },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                icon = {},
                modifier = Modifier.testTag(if (code) "files.source.toCode" else "files.source.toRendered"),
            ) { Text(label, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

/** The file's bytes as text, loaded with the person's token. */
@Composable
private fun FileText(room: String, file: Attachment, modifier: Modifier, content: @Composable (String) -> Unit) {
    val api = LocalAppContainer.current.api
    var attempt by remember { mutableStateOf(0) }
    val text by produceState<Result<String>?>(null, file.id, attempt) {
        value = runCatching { api.file(room, file.id).decodeToString() }
    }
    Box(modifier) {
        val loaded = text
        when {
            loaded == null -> LoadingState()
            loaded.isFailure -> ErrorState(stringResource(R.string.files_load_failed), loaded.exceptionOrNull()?.message, onRetry = { attempt++ })
            else -> content(loaded.getOrThrow())
        }
    }
}

/** The file downloaded to the cache (PDF, audio, sharing). */
@Composable
private fun LocalFile(room: String, file: Attachment, modifier: Modifier, content: @Composable (File) -> Unit) {
    val api = LocalAppContainer.current.api
    val context = LocalContext.current
    var attempt by remember { mutableStateOf(0) }
    val local by produceState<Result<File>?>(null, file.id, attempt) {
        value = runCatching { FileCache.local(context, api, room, file.id, file.name) }
    }
    Box(modifier) {
        val loaded = local
        when {
            loaded == null -> LoadingState()
            loaded.isFailure -> ErrorState(stringResource(R.string.files_load_failed), loaded.exceptionOrNull()?.message, onRetry = { attempt++ })
            else -> content(loaded.getOrThrow())
        }
    }
}

/**
 * files.zoom: fitted to the screen; pinch up to 8×, double tap toggles 2×,
 * drag moves the zoomed image. At 1× a horizontal swipe is left to the pager
 * (the next image).
 */
@Composable
private fun ZoomableImage(room: String, file: Attachment, modifier: Modifier, onZoomed: (Boolean) -> Unit) {
    val origin = LocalChatOrigin.current
    var scale by remember(file.id) { mutableFloatStateOf(1f) }
    var offset by remember(file.id) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(scale > 1f) { onZoomed(scale > 1f) }
    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        fun clamp(o: Offset, s: Float) = Offset(
            o.x.coerceIn(-(w * (s - 1) / 2), w * (s - 1) / 2),
            o.y.coerceIn(-(h * (s - 1) / 2), h * (s - 1) / 2),
        )
        CircularProgressIndicator(Modifier.size(32.dp), color = Color.White)
        AsyncImage(
            model = origin?.let { ChatImages.file(it, room, file.id) },
            contentDescription = file.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
                .pointerInput(file.id) {
                    detectTapGestures(onDoubleTap = { tap ->
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2f
                            offset = clamp(Offset(w / 2 - tap.x, h / 2 - tap.y) * 2f, 2f)
                        }
                    })
                }
                .pointerInput(file.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val fingers = event.changes.count { it.pressed }
                            if (fingers > 1 || scale > 1f) {
                                val next = (scale * event.calculateZoom()).coerceIn(1f, 8f)
                                offset = if (next <= 1f) Offset.Zero else clamp(offset + event.calculatePan(), next)
                                scale = next
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

/** A PDF's pages, rendered as you scroll (PdfRenderer: one page open at a time). */
@Composable
private fun PdfPages(file: File, modifier: Modifier) {
    val renderer = remember(file) {
        runCatching { PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)) }
    }
    val lock = remember(file) { Mutex() }
    DisposableEffect(renderer) { onDispose { renderer.getOrNull()?.let { r -> runCatching { r.close() } } } }
    val pdf = renderer.getOrNull()
    if (pdf == null) {
        ErrorState(stringResource(R.string.files_load_failed), renderer.exceptionOrNull()?.message, onRetry = null)
        return
    }
    BoxWithConstraints(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        val width = with(LocalDensity.current) { maxWidth.toPx() }.toInt().coerceIn(200, 2000)
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
            items(pdf.pageCount) { index ->
                val page by produceState<Bitmap?>(null, index, width) {
                    value = withContext(Dispatchers.IO) {
                        lock.withLock {
                            runCatching {
                                pdf.openPage(index).use { p ->
                                    val height = (width.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
                                    createBitmap(width, height).also {
                                        it.eraseColor(AndroidColor.WHITE)
                                        p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    }
                                }
                            }.getOrNull()
                        }
                    }
                }
                val bitmap = page
                if (bitmap == null) {
                    Box(Modifier.fillMaxWidth().aspectRatio(0.707f).background(Color.White))
                } else {
                    Image(bitmap.asImageBitmap(), contentDescription = stringResource(R.string.files_pdf_page, index + 1, pdf.pageCount), modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/**
 * An HTML file, isolated (files.viewer): no base URL (an opaque origin, no
 * cookies of ours), no file access, no bridge; links open outside.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlView(html: String, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val url = request.url
                        if (request.isForMainFrame && (url.scheme == "http" || url.scheme == "https")) {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                            return true
                        }
                        return url.scheme != "about" && url.scheme != "data"
                    }
                }
                loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }
        },
        onRelease = { it.destroy() },
    )
}

@Composable
private fun CsvTable(text: String, modifier: Modifier) {
    val rows = remember(text) { FilesModel.csv(text) }
    val columns = rows.maxOfOrNull { it.size } ?: 0
    Box(modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp)) {
        Column {
            rows.forEachIndexed { r, row ->
                Row {
                    for (c in 0 until columns) {
                        Text(
                            row.getOrNull(c).orEmpty(),
                            style = if (r == 0) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            modifier = Modifier.widthIn(min = 64.dp, max = 220.dp)
                                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/** An audio file with play/pause and a position bar. */
@Composable
private fun AudioPlayer(file: File, info: Attachment, modifier: Modifier) {
    val player = remember(file) { runCatching { MediaPlayer().apply { setDataSource(file.absolutePath); prepare() } }.getOrNull() }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableFloatStateOf(0f) }
    DisposableEffect(player) {
        player?.setOnCompletionListener { playing = false }
        onDispose { player?.release() }
    }
    LaunchedEffect(playing) {
        while (playing && player != null) {
            position = player.currentPosition.toFloat() / player.duration.coerceAtLeast(1)
            delay(250)
        }
    }
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(painterResource(R.drawable.ic_files_audio), contentDescription = null, modifier = Modifier.size(56.dp))
        Text(FilesModel.baseName(info.name), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (player == null) {
            Text(stringResource(R.string.files_load_failed), color = MaterialTheme.colorScheme.error)
            return@Column
        }
        Slider(value = position, onValueChange = {
            position = it
            player.seekTo((it * player.duration).toInt())
        })
        FilledIconButton(onClick = {
            if (playing) player.pause() else player.start()
            playing = !playing
        }, modifier = Modifier.size(56.dp)) {
            Icon(
                painterResource(if (playing) R.drawable.ic_files_pause else R.drawable.ic_files_play),
                contentDescription = stringResource(if (playing) R.string.files_pause else R.string.files_play),
            )
        }
    }
}

/** A type the app doesn't draw: open it in another app. */
@Composable
private fun OtherFile(room: String, file: Attachment, modifier: Modifier) {
    val api = LocalAppContainer.current.api
    val context = LocalContext.current
    var opening by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(opening) {
        if (!opening) return@LaunchedEffect
        failed = runCatching { FileCache.view(context, FileCache.local(context, api, room, file.id, file.name), file.type) }.getOrDefault(false).not()
        opening = false
    }
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(painterResource(R.drawable.ic_files_doc), contentDescription = null, modifier = Modifier.size(56.dp))
        Text(FilesModel.baseName(file.name), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(FilesModel.size(file.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { opening = true }, enabled = !opening) { Text(stringResource(R.string.files_open_with)) }
        if (failed) Text(stringResource(R.string.files_no_app), color = MaterialTheme.colorScheme.error)
    }
}
