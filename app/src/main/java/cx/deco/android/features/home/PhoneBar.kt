package cx.deco.android.features.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import cx.deco.android.designsystem.DecoColors

/**
 * The phone's one bar at the foot (web PhoneBar.svelte, decocms/chat #1452: "o mesmo componente overall para essas
 * barras e ícones"): the home's and your Inbox's tabs ([PhoneTabsBar]) and a thread's bar (RoomScreen's ThreadBar) are
 * this bar with [PhoneBarItem]s in it. Same height, padding and look.
 */
@Composable
fun PhoneBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    NavigationBar(modifier, containerColor = MaterialTheme.colorScheme.background, content = content)
}

/**
 * One item of [PhoneBar] (web PhoneBarItem.svelte): its 24 icon over its label. [open]: the icon filled (the caller
 * draws it from [open]), the label in the foreground colour and the rail's 24×3 bar under it; else an outline, muted.
 * [count] is the sidebar's red number. [menu] is drawn in the item, so a dropdown (Apps, Mais) anchors to it.
 */
@Composable
fun RowScope.PhoneBarItem(
    label: String,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int = 0,
    enabled: Boolean = true,
    menu: @Composable () -> Unit = {},
    icon: @Composable () -> Unit,
) {
    val colors = NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onSurface,
        selectedTextColor = MaterialTheme.colorScheme.onSurface,
        indicatorColor = Color.Transparent,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val bar = MaterialTheme.colorScheme.onSurface
    NavigationBarItem(
        selected = open,
        onClick = onClick,
        enabled = enabled,
        icon = {
            BadgedBox(badge = {
                if (count > 0) Badge(containerColor = DecoColors.destructive, contentColor = Color.White) {
                    Text(if (count > 99) "99+" else count.toString())
                }
            }) {
                Box {
                    icon()
                    menu()
                }
            }
        },
        label = { Text(label) },
        colors = colors,
        modifier = modifier.then(if (open) Modifier.drawBehind { openBar(bar) } else Modifier),
    )
}

/** The open item's mark (web RailPill along the foot): a 24×3 rounded bar, 2 above the item's bottom edge. */
private fun DrawScope.openBar(color: Color) {
    val w = PhoneBarLayout.barWidth.toPx()
    val h = PhoneBarLayout.barHeight.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset((size.width - w) / 2, size.height - PhoneBarLayout.barInset.toPx() - h),
        size = Size(w, h),
        cornerRadius = CornerRadius(h / 2),
    )
}

internal object PhoneBarLayout {
    val icon = 24.dp
    val barWidth = 24.dp
    val barHeight = 3.dp
    val barInset = 2.dp
}
