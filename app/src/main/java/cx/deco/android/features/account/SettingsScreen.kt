package cx.deco.android.features.account

import cx.deco.android.designsystem.Elevation
import cx.deco.android.designsystem.decoShadow
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.AvatarSize
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import cx.deco.android.designsystem.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import cx.deco.android.designsystem.Switch
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.features.notifications.DeviceAlertRows
import cx.deco.android.core.A11y
import cx.deco.android.core.AppLanguage
import cx.deco.android.core.Prefs
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.Avatar
import androidx.compose.foundation.layout.heightIn
import cx.deco.android.core.ui.TouchSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.deco
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoTopBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Configurações (account.settings): Perfil, Agents, Agents na nuvem, Este
 * aparelho, Conta. iOS: `App/Features/Account/SettingsView.swift`; words from
 * the web's AccountPanel.
 */
@Composable
fun SettingsScreen(model: SettingsModel, onBack: () -> Unit, onOpenProfile: () -> Unit, onSignOut: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val me = account.me
    Scaffold(
        modifier = Modifier.testTag(A11y.Settings.ROOT),
        topBar = { DecoTopBar(stringResource(R.string.settings_title), onBack = onBack, backTag = A11y.Account.DONE) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                Modifier.fillMaxSize().testTag(A11y.Account.SETTINGS),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (me != null) profileSection(me, state, model, onOpenProfile)
                agentsSection(state, model)
                cloudSection(state, model)
                deviceSection(onSignOut)
                if (me != null) accountSection(me, model, onSignOut)
            }
            Notice(state, model, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** "Salvo", "Esperando confirmação…" or why not, in a pill at the bottom (iOS's status capsule). */
@Composable
private fun Notice(state: SettingsModel.State, model: SettingsModel, modifier: Modifier) {
    val notice = state.notice
    val text = when {
        state.saving -> stringResource(R.string.settings_waiting)
        notice == SettingsModel.Notice.Saved -> stringResource(R.string.settings_saved)
        notice == SettingsModel.Notice.InvalidHandle -> stringResource(R.string.handle_invalid)
        notice == SettingsModel.Notice.NameTooLong -> stringResource(R.string.name_too_long)
        notice == SettingsModel.Notice.BadImage -> stringResource(R.string.photo_unreadable)
        notice is SettingsModel.Notice.Failed -> stringResource(notice.text)
        else -> return
    }
    val failed = notice != null && notice != SettingsModel.Notice.Saved && !state.saving
    LaunchedEffect(notice) {
        if (notice == SettingsModel.Notice.Saved) {
            delay(2_500)
            model.dismissNotice()
        }
    }
    Surface(
        modifier = modifier.navigationBarsPadding().padding(16.dp).decoShadow(Elevation.Level.Md, Radius.pill).testTag(A11y.Account.STATUS),
        shape = Radius.pill,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = Spacing.screen, vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = if (failed) DecoColors.destructive else MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun LazyListScope.header(text: Int) {
    item(key = "h$text") {
        Text(
            stringResource(text),
            modifier = Modifier.padding(top = 16.dp, bottom = 2.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun LazyListScope.footer(text: Int) {
    item(key = "f$text") {
        Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * An OutlinedTextField with a label keeps 8 dp above its box for the label to sit on the border: a button beside
 * it moves down as much, so it is centred on the box and not on box + label.
 */
private val FIELD_LABEL_INSET = 8.dp

@Composable
internal fun LabeledRow(label: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit) {
    // One rhythm for every row of the list: a row with only text is as tall as one with a switch (48).
    Row(modifier.fillMaxWidth().heightIn(min = TouchSize.min), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        trailing()
    }
}

private fun LazyListScope.profileSection(me: Me, state: SettingsModel.State, model: SettingsModel, onOpenProfile: () -> Unit) {
    header(R.string.settings_profile)
    item(key = "photo") {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) scope.launch { model.uploadPhoto(AvatarImage.squareJpeg(context, uri)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(email = me.email, name = me.name.orEmpty(), size = AvatarSize.header, photoVersion = state.photoVersion ?: me.avatar)
            Spacer(Modifier.width(Spacing.lg))
            OutlinedButton(
                onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.testTag(A11y.Account.PHOTO),
            ) { Text(stringResource(R.string.photo_change)) }
        }
    }
    item(key = "name") {
        var name by rememberSaveable(me.email, me.name) { mutableStateOf(me.name.orEmpty()) }
        EditRow(
            value = name,
            onChange = { name = it.take(AccountRules.NAME_MAX) },
            label = stringResource(R.string.name_label),
            placeholder = stringResource(R.string.name_placeholder),
            tag = A11y.Account.NAME,
            dirty = name.trim() != me.name.orEmpty(),
            onSave = { model.saveName(name) },
        )
    }
    item(key = "handle") {
        var handle by rememberSaveable(state.handle) { mutableStateOf(state.handle.orEmpty()) }
        EditRow(
            value = handle,
            onChange = { handle = it },
            label = stringResource(R.string.handle_label),
            placeholder = "handle",
            tag = A11y.Account.HANDLE,
            prefix = "@",
            dirty = handle.trim().trimStart('@') != state.handle.orEmpty(),
            capitalization = KeyboardCapitalization.None,
            onSave = { model.saveHandle(handle) },
        )
        Text(stringResource(R.string.handle_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    item(key = "public") {
        LabeledRow(stringResource(R.string.profile_public)) {
            Switch(
                checked = state.isPublic,
                onCheckedChange = model::setPublic,
                // A public profile is found by its @: there must be one.
                enabled = state.handle != null,
                modifier = Modifier.testTag(A11y.Account.PUBLIC_PROFILE),
            )
        }
    }
    item(key = "seeProfile") {
        // A text action in a list starts at the list's margin, like the rows around it (no button inset).
        TextButton(
            onClick = onOpenProfile,
            contentPadding = PaddingValues(horizontal = 0.dp),
            modifier = Modifier.testTag(A11y.Settings.PROFILE),
        ) { Text(stringResource(R.string.profile_see_mine)) }
    }
    item(key = "logins") { Logins(state, model) }
}

@Composable
private fun EditRow(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    placeholder: String,
    tag: String,
    dirty: Boolean,
    onSave: () -> Unit,
    prefix: String? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Words,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            prefix = prefix?.let { { Text(it) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = capitalization, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (dirty) onSave() }),
            modifier = Modifier.weight(1f).testTag(tag),
        )
        Spacer(Modifier.width(Spacing.md))
        TextButton(onClick = onSave, enabled = dirty, modifier = Modifier.padding(top = FIELD_LABEL_INSET)) { Text(stringResource(R.string.save)) }
    }
}

/** "Como você entra" (account.signin-methods): each method's last use and count. */
@Composable
private fun Logins(state: SettingsModel.State, model: SettingsModel) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).testTag(A11y.Account.LOGINS)) {
        Text(stringResource(R.string.logins_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val logins = state.logins
        when {
            logins == null && state.loginsFailed -> LabeledRow(stringResource(R.string.logins_failed)) {
                TextButton(onClick = model::loadLogins) { Text(stringResource(R.string.retry)) }
            }
            logins == null -> Text(stringResource(R.string.loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> AccountRules.loginRows(logins).forEach { row ->
                val used = row.used
                LabeledRow(loginLabel(row.method)) {
                    Text(
                        when {
                            used != null -> stringResource(R.string.logins_used, shortDate(used.last), used.n)
                            row.method == "email" -> stringResource(R.string.logins_always)
                            else -> stringResource(R.string.logins_never)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun loginLabel(method: String): String = when (method) {
    "studio" -> stringResource(R.string.login_studio)
    "email" -> stringResource(R.string.login_email)
    "invite" -> stringResource(R.string.login_invite)
    "google" -> "Google"
    "github" -> "GitHub"
    else -> method
}

/** Seus agents conectados (agents.connections): one per grant, last use, remove. */
private fun LazyListScope.agentsSection(state: SettingsModel.State, model: SettingsModel) {
    header(R.string.settings_agents)
    val grants = state.grants
    if (grants == null) {
        item(key = "grantsLoading") { Text(stringResource(R.string.loading), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        return
    }
    if (grants.isEmpty()) item(key = "noGrants") { Text(stringResource(R.string.agents_none), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    grants.forEach { grant ->
        item(key = "grant-${grant.id}") {
            var confirm by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().testTag(A11y.Agents.GRANTS), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(grant.client.ifBlank { "Claude" })
                    Text(
                        grant.usedAt?.let { stringResource(R.string.agents_used, relativeTime(it)) } ?: stringResource(R.string.agents_never_used),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { confirm = true }, modifier = Modifier.testTag(A11y.Agents.revoke(grant.id))) {
                    Text(stringResource(R.string.remove), color = DecoColors.destructive)
                }
            }
            if (confirm) {
                ConfirmDialog(
                    title = stringResource(R.string.agents_remove_confirm, grant.client.ifBlank { "Claude" }),
                    action = stringResource(R.string.remove),
                    onConfirm = { confirm = false; model.revoke(grant) },
                    onDismiss = { confirm = false },
                )
            }
        }
    }
}

/** Agents na nuvem (sandboxes.credentials): sealed on the server; only "conectado" comes back. */
private fun LazyListScope.cloudSection(state: SettingsModel.State, model: SettingsModel) {
    header(R.string.settings_cloud)
    item(key = "freestyle") {
        var confirm by remember { mutableStateOf(false) }
        if (state.freestyle == true) {
            LabeledRow("freestyle.sh") { Text(stringResource(R.string.cloud_connected), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.cloud_remove_key), color = DecoColors.destructive) }
        } else {
            var key by rememberSaveable { mutableStateOf("") }
            SecretRow(
                value = key,
                onChange = { key = it },
                label = stringResource(R.string.cloud_key),
                tag = A11y.Sandboxes.KEY,
                saveTag = A11y.Sandboxes.SAVE_KEY,
                enabled = key.trim().length >= 16,
                onSave = { model.saveFreestyleKey(key); key = "" },
            )
        }
        if (confirm) {
            ConfirmDialog(
                title = stringResource(R.string.cloud_remove_confirm),
                action = stringResource(R.string.remove),
                onConfirm = { confirm = false; model.saveFreestyleKey(null) },
                onDismiss = { confirm = false },
            )
        }
    }
    item(key = "claudeToken") {
        var token by rememberSaveable { mutableStateOf("") }
        SecretRow(
            value = token,
            onChange = { token = it },
            label = stringResource(R.string.cloud_token),
            tag = A11y.Sandboxes.TOKEN,
            saveTag = A11y.Sandboxes.SAVE_TOKEN,
            enabled = token.trim().startsWith("sk-ant-"),
            onSave = { model.saveClaudeToken(token); token = "" },
        )
    }
}

@Composable
private fun SecretRow(value: String, onChange: (String) -> Unit, label: String, tag: String, saveTag: String, enabled: Boolean, onSave: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = Modifier.weight(1f).testTag(tag),
        )
        Spacer(Modifier.width(Spacing.md))
        TextButton(onClick = onSave, enabled = enabled, modifier = Modifier.padding(top = FIELD_LABEL_INSET).testTag(saveTag)) { Text(stringResource(R.string.save)) }
    }
}

/** Este aparelho: tema, idioma, trava, sair deste aparelho. */
private fun LazyListScope.deviceSection(onSignOut: () -> Unit) {
    header(R.string.settings_device)
    item(key = "theme") { ThemePicker() }
    item(key = "language") { LanguagePicker() }
    item(key = "lock") { LockToggle() }
    item(key = "alerts") { DeviceAlertRows() }
    item(key = "signOut") {
        var confirm by remember { mutableStateOf(false) }
        LabeledRow(stringResource(R.string.sign_out_here)) {
            OutlinedButton(onClick = { confirm = true }, modifier = Modifier.testTag(A11y.Home.SIGN_OUT)) {
                Text(stringResource(R.string.sign_out), color = DecoColors.destructive)
            }
        }
        if (confirm) {
            ConfirmDialog(
                title = stringResource(R.string.sign_out_confirm),
                action = stringResource(R.string.sign_out),
                onConfirm = { confirm = false; onSignOut() },
                onDismiss = { confirm = false },
            )
        }
    }
    footer(R.string.lock_footer)
}

@Composable
private fun ThemePicker() {
    val prefs = LocalContext.current.deco.prefs
    val theme by prefs.theme.collectAsStateWithLifecycle()
    Column(Modifier.testTag(A11y.Account.THEME)) {
        Text(stringResource(R.string.theme_label), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.padding(top = 6.dp))
        val options = Prefs.Theme.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, option ->
                SegmentedButton(
                    selected = theme == option,
                    onClick = { prefs.setTheme(option) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    modifier = Modifier.testTag(A11y.Account.theme(option.key)),
                ) {
                    Text(
                        stringResource(
                            when (option) {
                                Prefs.Theme.Auto -> R.string.theme_auto
                                Prefs.Theme.Light -> R.string.theme_light
                                Prefs.Theme.Dark -> R.string.theme_dark
                            },
                        ),
                    )
                }
            }
        }
    }
}

/** system.i18n: Sistema, Português or English; applied at once. */
@Composable
private fun LanguagePicker() {
    val context = LocalContext.current
    val prefs = context.deco.prefs
    val current = remember { AppLanguage.current(context, prefs) }
    Column(Modifier.padding(top = 8.dp).testTag(A11y.Account.LANGUAGE)) {
        Text(stringResource(R.string.language_label), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.padding(top = 6.dp))
        val options = Prefs.Language.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, option ->
                SegmentedButton(
                    selected = current == option,
                    onClick = {
                        if (option != current && AppLanguage.set(context, prefs, option)) (context as? Activity)?.recreate()
                    },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    modifier = Modifier.testTag(A11y.Account.language(option.tag ?: "system")),
                ) {
                    Text(
                        when (option) {
                            Prefs.Language.System -> stringResource(R.string.language_system)
                            // Each language in its own words, as language pickers do.
                            Prefs.Language.Portuguese -> "Português"
                            Prefs.Language.English -> "English"
                        },
                    )
                }
            }
        }
    }
}

/** account.device-lock: turning it on proves the person can unlock first, so nobody locks themselves out. */
@Composable
private fun LockToggle() {
    val context = LocalContext.current
    val prefs = context.deco.prefs
    val available = remember { DeviceAuth.available(context) }
    var on by remember { mutableStateOf(prefs.lockEnabled) }
    val prompt = stringResource(R.string.lock_enable_prompt)
    Column(Modifier.padding(top = 8.dp)) {
        LabeledRow(stringResource(R.string.lock_label)) {
            Switch(
                checked = on,
                enabled = available || on,
                onCheckedChange = { want ->
                    if (!want) {
                        prefs.lockEnabled = false
                        on = false
                    } else {
                        (context as? Activity)?.let { activity ->
                            DeviceAuth.prompt(activity, prompt) { ok ->
                                if (ok) {
                                    prefs.lockEnabled = true
                                    on = true
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.testTag(A11y.Account.FACE_ID),
            )
        }
        if (!available && !on) {
            Text(stringResource(R.string.lock_unavailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Conta: email, Aprovar tudo, nível de notificações, sair de todos os aparelhos, excluir conta (web AccountPanel). */
private fun LazyListScope.accountSection(me: Me, model: SettingsModel, onSignOut: () -> Unit) {
    header(R.string.settings_account)
    item(key = "email") {
        LabeledRow(stringResource(R.string.email_label)) { Text(me.email, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    item(key = "autoApprove") { AutoApproveRow(me, model) }
    item(key = "notificationLevel") { NotificationLevelRow(me, model) }
    item(key = "signOutAll") { SignOutAllRow(model, onSignOut) }
    item(key = "deleteAccount") { DeleteAccountRow(me.email) }
    item(key = "end") { HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outline) }
}

/**
 * account.auto-approve (web AutoApproveSetting.svelte): "Aprovar tudo", on unless /api/me says an explicit false. On,
 * the server approves every permission request of your agents.
 */
@Composable
private fun AutoApproveRow(me: Me, model: SettingsModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val on = state.autoApprove ?: (me.autoApprove != false)
    SettingRow(
        label = stringResource(R.string.settings_auto_approve),
        hint = stringResource(R.string.settings_auto_approve_hint),
        failed = state.autoApproveFailed,
    ) {
        Switch(
            checked = on,
            onCheckedChange = model::setAutoApprove,
            enabled = !state.autoApproveBusy,
            modifier = Modifier.testTag("settings.autoApprove"),
        )
    }
}

/** web NotificationLevelSetting.svelte: the levels and their hints, in order. */
private val LEVELS = listOf(
    "mentions" to (R.string.settings_level_mentions to R.string.settings_level_mentions_hint),
    "activity" to (R.string.settings_level_activity to R.string.settings_level_activity_hint),
    "verbose" to (R.string.settings_level_verbose to R.string.settings_level_verbose_hint),
)

/**
 * account.settings (web NotificationLevelSetting.svelte): "Nível de notificações", Só menções, Atividade or Detalhado,
 * saved on the account (POST /api/me/notification-level). Someone with the old stale-thread notices on and no level
 * chosen yet is told they stay on until a first choice, and no level shows as picked.
 */
@Composable
private fun NotificationLevelRow(me: Me, model: SettingsModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val level = state.levelPending ?: me.notificationLevel ?: "mentions"
    val legacyStale = me.notificationLevel == null && me.vibeStaleAlerts == true
    val busy = state.levelPending != null
    var open by remember { mutableStateOf(false) }
    val (label, hint) = LEVELS.firstOrNull { it.first == level }?.second ?: LEVELS.first().second
    SettingRow(
        label = stringResource(R.string.settings_level),
        hint = stringResource(hint) + if (legacyStale) " " + stringResource(R.string.settings_level_legacy) else "",
        failed = state.levelFailed,
    ) {
        Box {
            OutlinedButton(onClick = { open = true }, enabled = !busy, modifier = Modifier.testTag("settings.notificationLevel")) {
                Text(if (legacyStale && !busy) stringResource(R.string.settings_level_mentions) else stringResource(label))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for ((value, texts) in LEVELS) {
                    DropdownMenuItem(
                        text = { Text(stringResource(texts.first)) },
                        onClick = { open = false; model.setNotificationLevel(value) },
                        modifier = Modifier.testTag("settings.notificationLevel.$value"),
                    )
                }
            }
        }
    }
}

/** A setting with a hint under its label and, when its write failed, "Não deu para salvar. Tente de novo.". */
@Composable
private fun SettingRow(label: String, hint: String, failed: Boolean, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = TouchSize.min).padding(vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = Spacing.md), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (failed) Text(stringResource(R.string.settings_save_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        trailing()
    }
}

/** account.signout-all: "Sair de todos os aparelhos" › "Sair de tudo" › confirm "Sair" (the web's AccountPanel). */
@Composable
private fun SignOutAllRow(model: SettingsModel, onSignOut: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 8.dp)) {
        LabeledRow(stringResource(R.string.sign_out_all)) {
            OutlinedButton(onClick = { confirm = true }, enabled = !state.saving, modifier = Modifier.testTag(A11y.Account.SIGN_OUT_ALL)) {
                Text(stringResource(R.string.sign_out_all_action), color = DecoColors.destructive)
            }
        }
        Text(stringResource(R.string.sign_out_all_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (confirm) {
        ConfirmDialog(
            title = stringResource(R.string.sign_out_all_confirm),
            text = stringResource(R.string.sign_out_all_confirm_text),
            action = stringResource(R.string.sign_out),
            onConfirm = { confirm = false; model.signOutAll(onSignOut) },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
internal fun ConfirmDialog(title: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit, text: String? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = text?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action, color = DecoColors.destructive) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
