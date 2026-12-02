package cx.deco.android.core.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * A one-shot HTTP listener on 127.0.0.1 that catches the OAuth redirect.
 * iOS: `App/Core/Chat/LoopbackListener.swift`.
 *
 * deco.chat refuses custom-scheme redirects, so the app does what the desktop
 * and the CLI do: the browser is redirected to this port, and the first
 * `GET /callback` delivers the query. Anything else (a favicon) gets a 404 and
 * does not end the sign-in. The page it answers says "pode voltar ao app" and
 * links back to the app ([returnUrl]) in case Android keeps the app from
 * coming forward on its own.
 */
class LoopbackListener(private val returnUrl: String? = null) : Closeable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val result = CompletableDeferred<Map<String, String>>()
    private var job: Job? = null

    val port: Int get() = server.localPort

    /** The redirect URI to register and to send in `/authorize` and the code exchange. */
    val redirectUri: String get() = "http://127.0.0.1:$port/callback"

    fun start(scope: CoroutineScope) {
        job = scope.launch(Dispatchers.IO) {
            while (!result.isCompleted) {
                val socket = try {
                    server.accept()
                } catch (e: IOException) {
                    result.completeExceptionally(e)
                    break
                }
                socket.use { handle(it) }?.let { result.complete(it) }
            }
            runCatching { server.close() }
        }
    }

    /** Waits for the callback's query parameters. */
    suspend fun callback(): Map<String, String> = result.await()

    /** Ends the wait with an error (the person closed the browser) and stops listening. */
    fun cancel(error: Throwable = AuthException.Cancelled()) {
        result.completeExceptionally(error)
        close()
    }

    override fun close() {
        runCatching { server.close() }
        job?.cancel()
    }

    private fun handle(socket: Socket): Map<String, String>? {
        socket.soTimeout = 5_000
        val head = try {
            readHead(socket)
        } catch (_: IOException) {
            return null
        }
        val query = callbackQuery(head)
        val body = when {
            query == null -> "Not found"
            query.containsKey("error") -> page("O login não foi concluído. Pode voltar ao app.")
            else -> page("Pronto. Pode voltar ao app.")
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        val status = if (query == null) "404 Not Found" else "200 OK"
        val response = "HTTP/1.1 $status\r\ncontent-type: text/html; charset=utf-8\r\ncontent-length: ${bytes.size}\r\n" +
            "cache-control: no-store\r\nconnection: close\r\n\r\n"
        runCatching {
            socket.getOutputStream().apply {
                write(response.toByteArray(Charsets.US_ASCII))
                write(bytes)
                flush()
            }
        }
        return query
    }

    private fun page(text: String): String {
        // Tries to go back on its own too: the app also brings itself forward, but Android
        // refuses that when the browser runs in another task. The link stays as the fallback.
        val autoReturn = returnUrl?.let { "<script>setTimeout(function(){location.replace(\"$it\")},300)</script>" } ?: ""
        val link = returnUrl?.let { "<p><a href=\"$it\" style=\"display:inline-block;margin-top:24px;padding:14px 28px;border-radius:12px;background:#07401A;color:#D0EC1A;text-decoration:none;font-weight:600\">Voltar ao app</a></p>" } ?: ""
        return "<!doctype html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>deco.chat</title></head><body style=\"font:17px system-ui,sans-serif;text-align:center;padding:48px 16px;background:#FEFDFB;color:#0A0A09\">" +
            "<p>$text</p>$link$autoReturn</body></html>"
    }

    companion object {
        private const val MAX_HEAD = 16 * 1024

        private fun readHead(socket: Socket): String {
            val input = socket.getInputStream()
            val buffer = StringBuilder()
            while (buffer.length < MAX_HEAD) {
                val b = input.read()
                if (b < 0) break
                buffer.append(b.toChar())
                if (buffer.endsWith("\r\n\r\n") || buffer.endsWith("\n\n")) break
            }
            return buffer.toString()
        }

        /**
         * `GET /callback?code=…&state=… HTTP/1.1` → its query; anything else → null
         * (a favicon request must not end the sign-in).
         */
        fun callbackQuery(request: String): Map<String, String>? {
            val parts = request.lineSequence().firstOrNull()?.trim()?.split(' ') ?: return null
            if (parts.size < 2 || parts[0] != "GET") return null
            val url = "http://127.0.0.1${parts[1]}".toHttpUrlOrNull() ?: return null
            if (url.encodedPath != "/callback") return null
            return url.queryParameterNames.associateWith { url.queryParameter(it).orEmpty() }
        }
    }
}
