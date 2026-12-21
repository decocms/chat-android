package cx.deco.android.features.apps

import cx.deco.android.core.ui.Radius
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import cx.deco.android.designsystem.decoDark
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.features.chat.FoldControl
import cx.deco.android.features.chat.LocalFoldViewport
import cx.deco.android.features.room.LocalRoomActions

/**
 * An [AppHost] for an app drawn inside the room (a chat embed, an app in the
 * doc), over the room's session; null outside a room. Its text for the
 * composer goes to the chat's composer (composer.app-reference).
 */
@Composable
fun rememberRoomAppHost(source: AppSource): AppHost? {
    val session = LocalRoomSession.current ?: return null
    val api = LocalAppContainer.current.api
    val context = LocalContext.current
    val actions = LocalRoomActions.current
    val dark = decoDark()
    val scope = rememberCoroutineScope()
    val drafted = stringResource(R.string.chat_app_drafted)
    return remember(source, session) {
        AppHost(source, RoomAppEnv(session, api, context, dark, drafted = { actions?.notify(drafted) }), scope, RoomAppEnv.labels(context))
    }
}

/**
 * An app inline (chat.embeds, documents.embedded-apps) with the MCP Apps
 * bridge: its height follows the page up to [maxHeight] (or is [fixedHeight]),
 * and what it wants to do as you is asked right below it (chat.embed-permission),
 * one question at a time. [full] shows the same web view full screen.
 */
@Composable
fun InlineApp(
    host: AppHost,
    maxHeight: Dp,
    full: Boolean,
    onCloseFull: () -> Unit,
    modifier: Modifier = Modifier,
    fixedHeight: Dp? = null,
    inlineInteractive: Boolean = true,
) {
    val context = LocalContext.current
    val html by host.html.collectAsStateWithLifecycle()
    val error by host.error.collectAsStateWithLifecycle()
    val asked by host.height.collectAsStateWithLifecycle()
    val wantsFull by host.fullscreen.collectAsStateWithLifecycle()
    val consent by host.consent.collectAsStateWithLifecycle()
    val web = remember(host) { AppWebView.create(context, host) }
    DisposableEffect(web) { onDispose { web.destroy() } }
    LaunchedEffect(host) { host.load() }
    LaunchedEffect(web, html) { html?.let { AppWebView.load(web, it, measure = fixedHeight == null) } }
    var webVisible by remember(host) { mutableStateOf(false) }
    val canOpenFromWeb = inlineInteractive && webVisible
    LaunchedEffect(wantsFull, canOpenFromWeb) {
        if (wantsFull && !canOpenFromWeb) host.setFullscreen(false)
    }
    val shownFull = (full || canOpenFromWeb && wantsFull) && html != null && error == null
    val height = fixedHeight ?: asked.dp.coerceAtMost(maxHeight)
    val shape = Radius.controlShape

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FoldControl { control, visible ->
            SideEffect { webVisible = visible }
            Box(
                control.fillMaxWidth().height(height).clip(shape).border(1.dp, MaterialTheme.colorScheme.outline, shape),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    error != null -> Text(
                        error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                    html == null -> CircularProgressIndicator()
                    !shownFull -> WebHost(web, Modifier.fillMaxSize(), inlineInteractive && visible)
                }
            }
        }
        if (!shownFull) consent?.let { InlineConsent(it, enabled = inlineInteractive) }
    }

    if (shownFull) {
        val close = { host.setFullscreen(false); onCloseFull() }
        Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            host.source.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 12.dp),
                        )
                        TextButton(onClick = close, modifier = Modifier.testTag(A11y.Apps.CLOSE_FULL)) { Text(stringResource(R.string.apps_exit_fullscreen)) }
                    }
                    HorizontalDivider()
                    WebHost(web, Modifier.weight(1f).fillMaxWidth())
                    CompositionLocalProvider(LocalFoldViewport provides null) {
                        consent?.let { InlineConsent(it, Modifier.padding(12.dp)) }
                    }
                }
            }
        }
    }
}

/** chat.embed-permission: "Este app quer <ação>, como você:", the detail, Permitir / Cancelar. Nothing happens before a choice. */
@Composable
fun InlineConsent(consent: AppHost.Consent, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(Radius.controlShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp)
            .testTag(A11y.Apps.CONSENT),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.apps_consent, consent.what), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(consent.detail.take(1000), style = MaterialTheme.typography.bodySmall, maxLines = 8, overflow = TextOverflow.Ellipsis)
        FoldControl { control, visible ->
            Row(control.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                OutlinedButton(onClick = { consent.answer(false) }, enabled = enabled && visible, modifier = Modifier.testTag(A11y.Apps.DENY)) { Text(stringResource(R.string.files_cancel)) }
                Button(onClick = { consent.answer(true) }, enabled = enabled && visible, modifier = Modifier.testTag(A11y.Apps.ALLOW)) { Text(stringResource(R.string.apps_allow)) }
            }
        }
    }
}
