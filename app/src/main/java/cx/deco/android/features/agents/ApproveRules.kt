package cx.deco.android.features.agents

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import cx.deco.android.R
import cx.deco.android.core.chat.ApproveRule
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.params
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.IconButton
import cx.deco.android.features.account.relativeTime
import cx.deco.android.features.chat.Warnings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.put

/**
 * chat-interactive.permission-rules, the list (web agents/AgentQueue.svelte, after the queue): your "Aprovar sempre"
 * rules in this room (the room sends them to you alone, [cx.deco.android.core.chat.RoomState.approveRules]), each with
 * "aprovou N · <quando>" or "ainda não usada" and × Remover regra (`approveRule.del {tool, host}`; the room sends the
 * list back). Nothing when you have no rule here.
 */
object ApproveRules {
    const val SECTION = "agents.approveRules"
    fun row(rule: ApproveRule) = "agents.approveRule/${key(rule)}"
    fun key(rule: ApproveRule) = "${rule.tool} ${rule.host.orEmpty()}"

    /** web composer/asks.ts ruleText. */
    @Composable
    fun text(rule: ApproveRule): String = rule.host?.let { stringResource(R.string.agents_rule_on_host, rule.tool, it) }
        ?: stringResource(R.string.agents_rule_any, rule.tool)

    /** "aprovou N · há 2 min", or "ainda não usada". */
    @Composable
    fun usage(rule: ApproveRule): String {
        val hits = rule.hits ?: 0
        if (hits <= 0) return stringResource(R.string.agents_rule_unused)
        val base = stringResource(R.string.agents_rule_hits, hits)
        return rule.lastAt?.let { "$base · ${relativeTime(it)}" } ?: base
    }
}

/** The section, for the Agents pane's list. */
fun LazyListScope.approveRulesSection(rules: List<ApproveRule>, session: RoomSession) {
    if (rules.isEmpty()) return
    item(key = ApproveRules.SECTION) { ApproveRulesList(rules, session) }
}

@Composable
private fun ApproveRulesList(rules: List<ApproveRule>, session: RoomSession) {
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag(ApproveRules.SECTION)) {
        HorizontalDivider()
        Text(
            stringResource(R.string.agents_rules_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg),
        )
        Text(
            stringResource(R.string.agents_rules_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.xs),
        )
        rules.forEach { rule ->
            val key = ApproveRules.key(rule)
            Row(
                Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.sm).testTag(ApproveRules.row(rule)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        ApproveRules.text(rule),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        ApproveRules.usage(rule),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(Spacing.xs))
                IconButton(
                    onClick = {
                        if (removing.isNotEmpty()) return@IconButton
                        removing = key
                        failed = false
                        scope.launch {
                            failed = try {
                                session.command("approveRule.del", params {
                                    put("tool", rule.tool)
                                    rule.host?.let { put("host", it) } ?: put("host", JsonNull)
                                })
                                false
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                Warnings.log("approveRule.del", e)
                                true
                            }
                            removing = ""
                        }
                    },
                    enabled = removing.isEmpty(),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.agents_rule_remove),
                        modifier = Modifier.size(IconSize.sm),
                    )
                }
            }
        }
        if (failed) {
            Text(
                stringResource(R.string.agents_queue_failed),
                color = DecoColors.destructive,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.xs),
            )
        }
    }
}
