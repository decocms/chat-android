package cx.deco.android.features.apps

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import cx.deco.android.designsystem.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.ErrorState
import cx.deco.android.core.ui.LoadingState

/**
 * One app on screen (apps.run, apps.fullscreen, apps.consent): ← back to the
 * list, its name, Recarregar and Expandir; the consent question when it asks.
 * The same web view moves into the full-screen dialog, so the app keeps its
 * state. [reload] makes a new web view (the app starts over).
 */
@Composable
fun AppFrame(
    host: AppHost,
    reload: Int,
    onReload: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    share: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val html by host.html.collectAsStateWithLifecycle()
    val error by host.error.collectAsStateWithLifecycle()
    val fullscreen by host.fullscreen.collectAsStateWithLifecycle()
    val consent by host.consent.collectAsStateWithLifecycle()
    val web = remember(host, reload) { AppWebView.create(context, host) }
    DisposableEffect(web) { onDispose { web.destroy() } }
    LaunchedEffect(host, reload) { host.load() }
    LaunchedEffect(web, html) { html?.let { AppWebView.load(web, it) } }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag(A11y.Apps.CLOSE)) {
                Icon(painterResource(R.drawable.ic_files_chevron_left), contentDescription = stringResource(R.string.apps_back))
            }
            Text(host.source.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (!fullscreen) share()
            IconButton(onClick = onReload, modifier = Modifier.testTag(A11y.Apps.RELOAD)) {
                Icon(painterResource(R.drawable.ic_files_reload), contentDescription = stringResource(R.string.files_reload))
            }
            IconButton(onClick = { host.setFullscreen(true) }, modifier = Modifier.testTag(A11y.Apps.EXPAND)) {
                Icon(painterResource(R.drawable.ic_files_expand), contentDescription = stringResource(R.string.files_expand))
            }
        }
        HorizontalDivider()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                // Its words (AppLabels: "Não deu para abrir o app.", or sign in first), never the raw reason.
                error != null -> ErrorState(error.orEmpty(), onRetry = onReload)
                html == null -> LoadingState()
                !fullscreen -> WebHost(web, Modifier.fillMaxSize())
            }
        }
    }

    if (fullscreen && error == null && html != null) {
        Dialog(onDismissRequest = { host.setFullscreen(false) }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(host.source.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 12.dp))
                        share()
                        TextButton(onClick = { host.setFullscreen(false) }, modifier = Modifier.testTag(A11y.Apps.CLOSE_FULL)) {
                            Text(stringResource(R.string.apps_exit_fullscreen))
                        }
                    }
                    HorizontalDivider()
                    WebHost(web, Modifier.weight(1f).fillMaxWidth())
                }
            }
            consent?.let { ConsentDialog(it) }
        }
    } else {
        consent?.let { ConsentDialog(it) }
    }
}

/** "Este app quer <ação>, como você:" with the detail; nothing happens until Permitir. */
@Composable
private fun ConsentDialog(consent: AppHost.Consent) {
    AlertDialog(
        onDismissRequest = { consent.answer(false) },
        title = { Text(stringResource(R.string.apps_consent, consent.what)) },
        text = { Text(consent.detail.take(1000)) },
        confirmButton = {
            TextButton(onClick = { consent.answer(true) }, modifier = Modifier.testTag(A11y.Apps.ALLOW)) { Text(stringResource(R.string.apps_allow)) }
        },
        dismissButton = {
            TextButton(onClick = { consent.answer(false) }, modifier = Modifier.testTag(A11y.Apps.DENY)) { Text(stringResource(R.string.files_cancel)) }
        },
    )
}

/** Shows a web view made elsewhere, taking it from wherever it was (inline ↔ full screen). */
@Composable
internal fun WebHost(web: WebView, modifier: Modifier, interactive: Boolean = true) {
    AndroidView(
        factory = { (web.parent as? ViewGroup)?.removeView(web); web },
        update = { setInlineWebInteraction(it, interactive) },
        modifier = modifier.testTag(A11y.Apps.WEB),
        onRelease = { (it.parent as? ViewGroup)?.removeView(it) },
    )
}

/** AndroidView has a native focus and accessibility tree as well as its Compose bounds. */
@SuppressLint("ClickableViewAccessibility") // The touch listener only consumes input to a disabled WebView.
internal fun setInlineWebInteraction(web: WebView, interactive: Boolean) {
    val hidden = web.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    if (hidden == !interactive) return
    web.importantForAccessibility = if (interactive) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    web.isFocusable = interactive
    web.isFocusableInTouchMode = interactive
    web.setOnTouchListener(if (interactive) null else View.OnTouchListener { _, _ -> true })
    if (interactive) {
        web.onResume()
    } else {
        web.clearFocus()
        web.evaluateJavascript("document.querySelectorAll('audio,video').forEach(media => media.pause())", null)
        web.onPause()
    }
}

/** The app's web view and its bridge to [AppHost]. iOS: `AppWebView` (WKWebView + script message handler). */
object AppWebView {
    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    fun create(context: Context, host: AppHost): WebView {
        val main = Handler(Looper.getMainLooper())
        val web = WebView(context)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        // apps.room-media (web AppFrame.svelte `allow="autoplay; fullscreen"`, chat#1296, #1299): an app plays its room's
        // audio (deco_chat_file) and media from https://www.decocms.com with autoplay in its frame.
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        web.webViewClient = object : WebViewClient() {
            // The app is its HTML: navigating the frame away is not allowed; a link asks through ui/open-link.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.isForMainFrame
        }
        web.addJavascriptInterface(Bridge(host, main), "decoHost")
        host.deliver = { json -> main.post { web.evaluateJavascript(AppHost.deliverScript(json), null) } }
        return web
    }

    fun load(web: WebView, html: String, measure: Boolean = false) {
        web.loadDataWithBaseURL(null, AppHost.withShim(html, measure), "text/html", "utf-8", null)
    }

    private class Bridge(private val host: AppHost, private val main: Handler) {
        @JavascriptInterface
        fun post(json: String) {
            main.post { host.receive(json) }
        }
    }
}
