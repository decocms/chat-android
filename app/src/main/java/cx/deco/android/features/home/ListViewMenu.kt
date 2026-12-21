package cx.deco.android.features.home

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Spacing
import cx.deco.android.deco
import cx.deco.android.designsystem.DecoButton
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import cx.deco.android.designsystem.IconButton
import cx.deco.android.designsystem.InputChip
import cx.deco.android.designsystem.TextButton

/** A list's ⇅ choice and how to change it ([ListViewStore], per person and list). */
class ListViewState(val list: String, val view: ListView, val set: (ListView) -> Unit)

/** [list]'s ⇅ choice for the signed-in person ([user]: their email); the default while nobody is signed in. */
@Composable
fun rememberListView(list: String, user: String?): ListViewState {
    val store = LocalContext.current.deco.listViews
    val revision by store.changes.collectAsStateWithLifecycle()
    val view = remember(list, user, revision) { if (user.isNullOrEmpty()) ListView.DEFAULT else store.get(user, list) }
    return remember(list, user, view) {
        ListViewState(list, view) { if (!user.isNullOrEmpty()) store.set(user, list, it) }
    }
}

private data class Option<T>(val value: T, val key: String, @StringRes val label: Int, @StringRes val hint: Int?)

private val SHOW = listOf(
    Option(ListShow.All, ListShow.All.key, R.string.listview_show_all, null),
    Option(ListShow.You, ListShow.You.key, R.string.listview_show_you, R.string.listview_show_you_hint),
    Option(ListShow.Them, ListShow.Them.key, R.string.listview_show_them, R.string.listview_show_them_hint),
)
private val SORT = listOf(
    Option(ListSort.Recent, ListSort.Recent.key, R.string.listview_sort_recent, R.string.listview_sort_recent_hint),
    Option(ListSort.Notif, ListSort.Notif.key, R.string.listview_sort_notif, R.string.listview_sort_notif_hint),
    Option(ListSort.Open, ListSort.Open.key, R.string.listview_sort_open, R.string.listview_sort_open_hint),
)

@StringRes private fun showLabel(show: ListShow) = SHOW.first { it.value == show }.label
@StringRes private fun sortLabel(sort: ListSort) = SORT.first { it.value == sort }.label

/**
 * ⇅ "Ordenar e mostrar": an icon button in the list's header icons, before the search (the search is always last),
 * the same round header button as its siblings. Off the default it is "pressed": a foreground circle with the icon in
 * the background colour (no accent, no dot). A tap opens the Material 3 menu anchored on it: Mostrar, a divider,
 * Ordenar (✓ on the chosen item; a tap re-sorts at once and the menu stays), a divider, and the foot (who it is for,
 * Restaurar). No Abertas primeiro in the DMs (they have no done).
 */
@Composable
fun ListViewButton(state: ListViewState, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val view = state.view
    val on = !view.isDefault
    val label = stringResource(if (on) R.string.listview_title_changed else R.string.listview_title)
    Box(modifier) {
        IconButton(
            onClick = { open = true },
            modifier = Modifier.testTag(A11y.ListView.BUTTON).semantics { contentDescription = label },
        ) {
            val fg = MaterialTheme.colorScheme.onSurface
            Box(
                Modifier.size(DecoButton.ICON).then(if (on) Modifier.background(fg, CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_nav_swap),
                    contentDescription = null,
                    tint = if (on) MaterialTheme.colorScheme.background else fg,
                    modifier = Modifier.size(IconSize.md),
                )
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.widthIn(min = 260.dp, max = 320.dp).testTag(A11y.ListView.MENU),
        ) {
            Section(R.string.listview_show)
            SHOW.forEach { o ->
                Item(o, chosen = view.show == o.value, isDefault = o.value == ListView.DEFAULT.show, tag = A11y.ListView.show(o.key)) {
                    state.set(view.copy(show = o.value))
                }
            }
            HorizontalDivider(Modifier.padding(vertical = Spacing.xs), color = MaterialTheme.colorScheme.outline)
            Section(R.string.listview_sort)
            SORT.filter { it.value != ListSort.Open || state.list != ListViews.DMS }.forEach { o ->
                Item(o, chosen = view.sort == o.value, isDefault = o.value == ListView.DEFAULT.sort, tag = A11y.ListView.sort(o.key)) {
                    state.set(view.copy(sort = o.value))
                }
            }
            HorizontalDivider(Modifier.padding(vertical = Spacing.xs), color = MaterialTheme.colorScheme.outline)
            Row(
                Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(
                        when {
                            state.list == ListViews.DMS -> R.string.listview_scope_dms
                            state.list == ListViews.INBOX -> R.string.listview_scope_inbox
                            else -> R.string.listview_scope_room
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { state.set(ListView.DEFAULT) },
                    enabled = on,
                    modifier = Modifier.testTag(A11y.ListView.RESET),
                ) { Text(stringResource(R.string.listview_reset)) }
            }
        }
    }
}

@Composable
private fun Section(@StringRes title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
    )
}

@Composable
private fun <T> Item(option: Option<T>, chosen: Boolean, isDefault: Boolean, tag: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Column {
                Text(stringResource(option.label))
                option.hint?.let {
                    Text(stringResource(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        onClick = onClick,
        // ✓ in the foreground colour (not the accent); an empty place of the same size keeps the labels aligned.
        leadingIcon = {
            if (chosen) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(IconSize.sm),
                )
            } else {
                Spacer(Modifier.size(IconSize.sm))
            }
        },
        trailingIcon = if (isDefault) {
            {
                Text(
                    stringResource(R.string.listview_default),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else null,
        modifier = Modifier.testTag(tag).semantics(mergeDescendants = true) { selected = chosen },
    )
}

/**
 * The line under the tabs when the choice is not the default: a small grey chip per changed group ("Abertas primeiro
 * ×", "Esperando você ×"); a tap puts that group back to its default. Nothing when the choice is the default.
 */
@Composable
fun ListViewActiveLine(state: ListViewState, modifier: Modifier = Modifier) {
    val view = state.view.on(state.list)
    if (view.isDefault) return
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.xs)
            .testTag(A11y.ListView.ACTIVE),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (view.show != ListView.DEFAULT.show) {
            ActiveChip(stringResource(showLabel(view.show)), A11y.ListView.clear("show")) { state.set(view.copy(show = ListView.DEFAULT.show)) }
        }
        if (view.sort != ListView.DEFAULT.sort) {
            ActiveChip(stringResource(sortLabel(view.sort)), A11y.ListView.clear("sort")) { state.set(view.copy(sort = ListView.DEFAULT.sort)) }
        }
    }
}

@Composable
private fun ActiveChip(label: String, tag: String, onClear: () -> Unit) {
    val clear = stringResource(R.string.listview_clear, label)
    InputChip(
        selected = false,
        onClick = onClear,
        label = { Text(label) },
        trailingIcon = { Icon(painterResource(R.drawable.ic_close), contentDescription = null, modifier = Modifier.size(IconSize.xs)) },
        modifier = Modifier.testTag(tag).semantics { contentDescription = clear },
    )
}

/** Nothing under the filter: a short line and "Mostrar todas" (the filter back to Todas, the order kept). */
@Composable
fun ListViewEmpty(state: ListViewState, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.xxl).testTag(A11y.ListView.EMPTY),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            stringResource(if (state.view.show == ListShow.Them) R.string.listview_empty_them else R.string.listview_empty_you),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        TextButton(
            onClick = { state.set(state.view.copy(show = ListShow.All)) },
            modifier = Modifier.testTag(A11y.ListView.SHOW_ALL),
        ) { Text(stringResource(R.string.listview_show_everything)) }
    }
}
