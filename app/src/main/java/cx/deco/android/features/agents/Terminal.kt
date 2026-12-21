package cx.deco.android.features.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import cx.deco.android.designsystem.AssistChip
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.SandboxCard
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8

/**
 * sandboxes.terminal: the machine's shell over freestyle's pty socket, drawn by
 * a [TerminalScreen] (colors, cursor, full-screen programs), with the keys a
 * phone lacks. The web: terminalSession.ts + xterm.js. The socket goes straight
 * to freestyle with a one-time credential, never with the deco.chat Bearer.
 */
class TerminalSession(
    private val api: ChatApi,
    private val card: SandboxCard,
    private val scope: CoroutineScope,
    private val client: OkHttpClient = PTY_CLIENT,
    /** Which socket URLs the credential may go to (tests point it at a local server). */
    private val endpoint: (url: String, vmId: String) -> HttpUrl? = Sandboxes::terminalEndpoint,
) {
    enum class Phase { Connecting, Connected, Closed, Exited, Failed }

    /**
     * [lines] = scrollback then screen rows as styled runs; [cursorLine]/[cursorCol] = where the
     * cursor is drawn (null line = hidden); [screen] = the same as plain text.
     */
    data class State(
        val phase: Phase = Phase.Connecting,
        val lines: List<List<TerminalScreen.Run>> = emptyList(),
        val cursorLine: Int? = null,
        val cursorCol: Int = 0,
        val screen: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var socket: WebSocket? = null
    private var started = false
    private val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    private var pending = ByteArray(0)
    private val term = TerminalScreen()

    fun connect(cols: Int, rows: Int) {
        if (started) return
        started = true
        scope.launch {
            try {
                val ticket = api.sandboxTerminal(card.id)
                val url = endpoint(ticket.url, card.vmId) ?: return@launch fail()
                val request = Request.Builder()
                    .url(url)
                    .header("Sec-WebSocket-Protocol", Sandboxes.terminalProtocols(ticket.token).joinToString(", "))
                    .build()
                socket = client.newWebSocket(request, Listener(cols, rows))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                fail()
            }
        }
    }

    fun send(text: String) {
        if (_state.value.phase == Phase.Connected) socket?.send(text.encodeUtf8())
    }

    /** The view's size in cells changed: the screen reflows and the pty is told. */
    fun resize(cols: Int, rows: Int) {
        synchronized(term) { term.resize(cols, rows) }
        publish()
        if (_state.value.phase == Phase.Connected) socket?.send(Sandboxes.resize(cols, rows))
    }

    private fun publish() = synchronized(term) {
        val lines = term.lines()
        _state.update {
            it.copy(lines = lines, cursorLine = term.cursorLine, cursorCol = term.cursorCol, screen = lines.joinToString("\n") { l -> l.joinToString("") { r -> r.text } }.trimEnd('\n'))
        }
    }

    fun close() {
        socket?.close(1000, null)
        socket = null
    }

    private fun fail() = _state.update { it.copy(phase = Phase.Failed) }

    /** UTF-8 split across frames waits for its next bytes. */
    @Synchronized
    private fun decode(bytes: ByteArray): String {
        val input = ByteBuffer.wrap(pending + bytes)
        val out = CharBuffer.allocate(input.remaining() + 1)
        decoder.decode(input, out, false)
        pending = ByteArray(input.remaining()).also { input.get(it) }
        out.flip()
        return out.toString()
    }

    private inner class Listener(private val cols: Int, private val rows: Int) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(term) { term.resize(cols, rows) }
            _state.update { it.copy(phase = Phase.Connected) }
            webSocket.send(Sandboxes.resize(cols, rows))
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            val text = decode(bytes.toByteArray())
            synchronized(term) { term.feed(text) }
            publish()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            when (Sandboxes.control(text)) {
                Sandboxes.Control.Exited -> _state.update { it.copy(phase = Phase.Exited) }
                Sandboxes.Control.Error -> fail()
                else -> Unit
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            _state.update { if (it.phase == Phase.Connected || it.phase == Phase.Connecting) it.copy(phase = Phase.Closed) else it }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            _state.update { if (it.phase == Phase.Connected) it.copy(phase = Phase.Closed) else it.copy(phase = Phase.Failed) }
        }
    }

    companion object {
        /** A plain client: no Bearer, no cookies; the pty socket is freestyle's. */
        val PTY_CLIENT: OkHttpClient by lazy { OkHttpClient.Builder().pingInterval(30, TimeUnit.SECONDS).build() }
    }
}

/** The terminal's typing field: one placeholder character with the cursor after it (see [Sandboxes.keystrokes]). */
private fun typingField() = TextFieldValue(Sandboxes.TYPING_SENTINEL, TextRange(Sandboxes.TYPING_SENTINEL.length))

/** xterm.js's default foreground on black, like the web's terminal. */
private val TERMINAL_FG = Color(0xFFE5E5E5)

private fun termColor(color: Int): Color? = TerminalScreen.argb(color)?.let { Color(0xFF000000 or it.toLong()) }

/** One terminal line as styled text; the cursor, when on it, is a block in inverse colors. */
internal fun terminalLine(runs: List<TerminalScreen.Run>, cursorCol: Int?): AnnotatedString = buildAnnotatedString {
    fun span(text: String, style: TerminalScreen.Style, cursor: Boolean = false) {
        var fg = termColor(style.fg) ?: TERMINAL_FG
        var bg = termColor(style.bg)
        if (style.inverse != cursor) {
            val swap = bg ?: Color.Black
            bg = fg
            fg = swap
        }
        if (style.dim) fg = fg.copy(alpha = 0.6f)
        withStyle(
            SpanStyle(
                color = fg,
                background = bg ?: Color.Unspecified,
                fontWeight = if (style.bold) FontWeight.Bold else null,
                fontStyle = if (style.italic) FontStyle.Italic else null,
                textDecoration = if (style.underline) TextDecoration.Underline else null,
            ),
        ) { append(text) }
    }
    var col = 0
    for (run in runs) {
        val at = cursorCol?.minus(col)
        if (at != null && at in run.text.indices) {
            span(run.text.substring(0, at), run.style)
            span(run.text.substring(at, at + 1), run.style, cursor = true)
            span(run.text.substring(at + 1), run.style)
        } else {
            span(run.text, run.style)
        }
        col += run.text.length
    }
    if (cursorCol != null && cursorCol >= col) {
        append(" ".repeat(cursorCol - col))
        span(" ", TerminalScreen.PLAIN, cursor = true)
    }
}

@Composable
internal fun TerminalDialog(card: SandboxCard, api: ChatApi, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val session = remember(card.id) { TerminalSession(api, card, scope) }
    DisposableEffect(session) { onDispose { session.close() } }
    val state by session.state.collectAsStateWithLifecycle()
    var field by remember { mutableStateOf(typingField()) }
    val style = TextStyle(fontFamily = cx.deco.android.designsystem.DecoFonts.mono, fontSize = 12.sp, lineHeight = 15.sp, color = TERMINAL_FG)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val list = rememberLazyListState()
    LaunchedEffect(state.lines.size, state.cursorLine) {
        if (state.lines.isNotEmpty()) list.scrollToItem(state.lines.lastIndex)
    }

    Dialog(onDismissRequest = { session.close(); onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().testTag(A11y.Sandboxes.TERMINAL_VIEW)) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(card.name ?: stringResource(R.string.sandboxes_terminal), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(
                                when (state.phase) {
                                    TerminalSession.Phase.Connecting -> R.string.sandboxes_terminal_connecting
                                    TerminalSession.Phase.Connected -> R.string.sandboxes_terminal_connected
                                    TerminalSession.Phase.Closed -> R.string.sandboxes_terminal_closed
                                    TerminalSession.Phase.Exited -> R.string.sandboxes_terminal_exited
                                    TerminalSession.Phase.Failed -> R.string.sandboxes_terminal_failed
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(A11y.Sandboxes.TERMINAL_STATUS),
                        )
                    }
                    TextButton(onClick = { session.close(); onDismiss() }) { Text(stringResource(R.string.sandboxes_close)) }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                    val cell = remember(style) { measurer.measure("M", style).size }
                    val cols = with(density) { ((maxWidth.toPx() - 16.dp.toPx()) / cell.width.coerceAtLeast(1)).toInt() }.coerceIn(20, 300)
                    val rows = with(density) { ((maxHeight.toPx() - 16.dp.toPx()) / cell.height.coerceAtLeast(1)).toInt() }.coerceIn(5, 200)
                    LaunchedEffect(session) { session.connect(cols, rows) }
                    LaunchedEffect(cols, rows) { session.resize(cols, rows) }
                    val live = state.phase == TerminalSession.Phase.Connected
                    LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(8.dp).testTag(A11y.Sandboxes.TERMINAL_SCREEN)) {
                        itemsIndexed(state.lines) { index, line ->
                            Text(
                                terminalLine(line, if (live && index == state.cursorLine) state.cursorCol else null),
                                style = style,
                                softWrap = false,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Sandboxes.KEYS.forEach { (label, value) ->
                        AssistChip(
                            onClick = { session.send(value) },
                            label = { Text(label) },
                            modifier = Modifier.testTag(A11y.Sandboxes.key(label)),
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Typing goes straight to the machine, key by key, as in xterm: the field only
                    // holds a placeholder character, and what changes around it is sent.
                    OutlinedTextField(
                        value = field,
                        onValueChange = { v ->
                            val typed = Sandboxes.keystrokes(Sandboxes.TYPING_SENTINEL, v.text)
                            if (typed.isNotEmpty()) session.send(typed)
                            field = typingField()
                        },
                        label = { Text(stringResource(R.string.sandboxes_terminal_input)) },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = cx.deco.android.designsystem.DecoFonts.mono),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Send,
                        ),
                        keyboardActions = KeyboardActions(onSend = { session.send("\r") }),
                        modifier = Modifier.weight(1f).testTag(A11y.Sandboxes.INPUT).onPreviewKeyEvent { e ->
                            val keys = if (e.type == KeyEventType.KeyDown) Sandboxes.hardwareKey(e.key.nativeKeyCode) else null
                            if (keys != null) session.send(keys)
                            keys != null
                        },
                    )
                    TextButton(
                        onClick = { session.send("\r") },
                        enabled = state.phase == TerminalSession.Phase.Connected,
                        modifier = Modifier.testTag(A11y.Sandboxes.SEND),
                    ) { Text(stringResource(R.string.sandboxes_terminal_send)) }
                }
            }
        }
    }
}
