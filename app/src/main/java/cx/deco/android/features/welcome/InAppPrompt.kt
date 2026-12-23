package cx.deco.android.features.welcome

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer

/**
 * The connect prompt from inside the app ("Adicionar agent", the Agents pane's setup card, a room's welcome): web
 * `inAppPrompt` (decocms/chat#1657, thread 84a670d1). The AI picked in the welcome on this device, else Claude; the
 * app's language; your email; [roomId] = the room it was opened from (the agent listens there).
 */
@Composable
fun rememberInAppPrompt(origin: String, roomId: String?): String {
    val context = LocalContext.current
    val lang = stringResource(R.string.agents_stage_lang)
    val me by LocalAppContainer.current.me.state.collectAsStateWithLifecycle()
    val email = me.me?.email.orEmpty()
    val base = origin.trimEnd('/')
    return remember(lang, base, email, roomId) {
        WelcomePrompt.inApp(WelcomePrompt.pickedAgent(PrefsWelcomeStore(context), email), lang, base, email, roomId)
    }
}
