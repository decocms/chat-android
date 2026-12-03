package cx.deco.android.core.ui

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

/**
 * `items(list, key)` for lists that come from the server or are folded from its events. A LazyColumn or
 * LazyRow throws `IllegalArgumentException: Key "…" was already used` on a key it has seen, and that
 * crashes the app (0.1.212: a room whose day separators repeated a date). A repeated id here is the same
 * thing twice (a member listed twice, an epic in `order` twice), so the first one is drawn and the rest are
 * dropped. Use it for every keyed list; keys from different lists in one LazyColumn still need prefixes.
 */
inline fun <T> LazyListScope.uniqueItems(
    items: List<T>,
    noinline key: (T) -> Any,
    crossinline itemContent: @Composable LazyItemScope.(T) -> Unit,
) {
    val unique = items.distinctBy(key)
    items(unique.size, key = { key(unique[it]) }) { itemContent(unique[it]) }
}
