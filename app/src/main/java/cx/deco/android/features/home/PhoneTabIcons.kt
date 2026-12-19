package cx.deco.android.features.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The phone bar's Untitled UI icons (decocms/chat web/lib/studio/icons.ts, drawn as the web's Icon.svelte draws
 * them: 24×24, a 2-wide round stroke): `layers-two-01` for Threads and `grid-01` for Salas (decocms/chat #1441); in a
 * thread's bar (decocms/chat #1452) `file-02` for Doc, `dots-grid` for Apps, `message-dots-square` for Chat,
 * `search-md` for Busca and `dots-horizontal` for Mais. Each comes as an outline, for an item that is not open, and
 * filled (the same paths, with a fill), for the open one.
 */
object PhoneTabIcons {
    private val LAYERS_TWO_01 = listOf(
        "m2 14.5 9.642 4.821c.131.066.197.099.266.111.06.012.123.012.184 0 .069-.012.135-.045.266-.11L22 14.5",
        "M2 9.5l9.642-4.821c.131-.066.197-.098.266-.111a.5.5 0 0 1 .184 0c.069.013.135.045.266.111L22 9.5l-9.642 " +
            "4.821a1.028 1.028 0 0 1-.266.111.501.501 0 0 1-.184 0c-.069-.012-.135-.045-.266-.11L2 9.5Z",
    )
    private val GRID_01 = listOf(
        "M8.4 3H4.6c-.56 0-.84 0-1.054.109a1 1 0 0 0-.437.437C3 3.76 3 4.04 3 4.6v3.8c0 .56 0 .84.109 1.054a1 1 0 0 0 " +
            ".437.437C3.76 10 4.04 10 4.6 10h3.8c.56 0 .84 0 1.054-.109a1 1 0 0 0 .437-.437C10 9.24 10 8.96 10 " +
            "8.4V4.6c0-.56 0-.84-.109-1.054a1 1 0 0 0-.437-.437C9.24 3 8.96 3 8.4 3Zm11 0h-3.8c-.56 0-.84 0-1.054.109a1 " +
            "1 0 0 0-.437.437C14 3.76 14 4.04 14 4.6v3.8c0 .56 0 .84.109 1.054a1 1 0 0 0 .437.437C14.76 10 15.04 10 15.6 " +
            "10h3.8c.56 0 .84 0 1.054-.109a1 1 0 0 0 .437-.437C21 9.24 21 8.96 21 8.4V4.6c0-.56 0-.84-.109-1.054a1 1 0 0 " +
            "0-.437-.437C20.24 3 19.96 3 19.4 3Zm0 11h-3.8c-.56 0-.84 0-1.054.109a1 1 0 0 0-.437.437C14 14.76 14 15.04 " +
            "14 15.6v3.8c0 .56 0 .84.109 1.054a1 1 0 0 0 .437.437C14.76 21 15.04 21 15.6 21h3.8c.56 0 .84 0 " +
            "1.054-.109a1 1 0 0 0 .437-.437C21 20.24 21 19.96 21 19.4v-3.8c0-.56 0-.84-.109-1.054a1 1 0 0 " +
            "0-.437-.437C20.24 14 19.96 14 19.4 14Zm-11 0H4.6c-.56 0-.84 0-1.054.109a1 1 0 0 0-.437.437C3 14.76 3 15.04 " +
            "3 15.6v3.8c0 .56 0 .84.109 1.054a1 1 0 0 0 .437.437C3.76 21 4.04 21 4.6 21h3.8c.56 0 .84 0 " +
            "1.054-.109a1 1 0 0 0 .437-.437C10 20.24 10 19.96 10 19.4v-3.8c0-.56 0-.84-.109-1.054a1 1 0 0 " +
            "0-.437-.437C9.24 14 8.96 14 8.4 14Z",
    )

    private val FILE_02 = listOf(
        "M14 11H8m2 4H8m8-8H8m12-.2v10.4c0 1.68 0 2.52-.327 3.162a3 3 0 0 1-1.311 1.311C17.72 22 16.88 22 15.2 22H8.8" +
            "c-1.68 0-2.52 0-3.162-.327a3 3 0 0 1-1.311-1.311C4 19.72 4 18.88 4 17.2V6.8c0-1.68 0-2.52.327-3.162a3 3 0 0 1 " +
            "1.311-1.311C6.28 2 7.12 2 8.8 2h6.4c1.68 0 2.52 0 3.162.327a3 3 0 0 1 1.311 1.311C20 4.28 20 5.12 20 6.8Z",
    )
    private val DOTS_GRID = listOf(
        "M12 6a1 1 0 1 0 0-2 1 1 0 0 0 0 2Zm0 7a1 1 0 1 0 0-2 1 1 0 0 0 0 2Zm0 7a1 1 0 1 0 0-2 1 1 0 0 0 0 2Zm7-14a1 1 0 " +
            "1 0 0-2 1 1 0 0 0 0 2Zm0 7a1 1 0 1 0 0-2 1 1 0 0 0 0 2Zm0 7a1 1 0 1 0 0-2 1 1 0 0 0 0 2ZM5 6a1 1 0 1 0 0-2 1 1 " +
            "0 0 0 0 2Zm0 7a1 1 0 1 0 0-2 1 1 0 0 0 0 2Zm0 7a1 1 0 1 0 0-2 1 1 0 0 0 0 2Z",
    )
    private val MESSAGE_DOTS_SQUARE = listOf(
        "M7.5 10.5h.01m4.49 0h.01m4.49 0h.01M7 18v2.335c0 .533 0 .8.11.937a.5.5 0 0 0 .39.188c.176 0 .384-.167.8-.5" +
            "l2.385-1.908c.487-.39.731-.585 1.002-.724.241-.122.497-.212.762-.267.299-.061.61-.061 1.235-.061H16.2c1.68 0 " +
            "2.52 0 3.162-.327a3 3 0 0 0 1.311-1.311C21 15.72 21 14.88 21 13.2V7.8c0-1.68 0-2.52-.327-3.162a3 3 0 0 0-1.311" +
            "-1.311C18.72 3 17.88 3 16.2 3H7.8c-1.68 0-2.52 0-3.162.327a3 3 0 0 0-1.311 1.311C3 5.28 3 6.12 3 7.8V14c0 .93 " +
            "0 1.395.102 1.777a3 3 0 0 0 2.122 2.12C5.605 18 6.07 18 7 18Zm1-7.5a.5.5 0 1 1-1 0 .5.5 0 0 1 1 0Zm4.5 0a.5.5 " +
            "0 1 1-1 0 .5.5 0 0 1 1 0Zm4.5 0a.5.5 0 1 1-1 0 .5.5 0 0 1 1 0Z",
    )
    /** DMs (phone home bar): Untitled UI `message-circle-01`, one closed path, so it fills when open. */
    private val MESSAGE_CIRCLE_01 = listOf(
        "M21 11.5a8.5 8.5 0 0 1-11.555 7.934c-.174-.066-.26-.1-.33-.116a.901.901 0 0 0-.186-.024 2.314 2.314 0 0 0-.303" +
            ".021l-5.12.53c-.49.05-.733.075-.877-.013a.5.5 0 0 1-.234-.35c-.026-.166.09-.382.324-.814l1.636-3.027c.134-.25" +
            ".202-.374.232-.494a.899.899 0 0 0 .028-.326c-.01-.123-.064-.283-.172-.604A8.5 8.5 0 1 1 21 11.5Z",
    )
    private val SEARCH_MD = listOf("m21 21-4.35-4.35M19 11a8 8 0 1 1-16 0 8 8 0 0 1 16 0Z")
    private val DOTS_HORIZONTAL = listOf(
        "M12 13a1 1 0 1 0 0-2 1 1 0 0 0 0 2Zm7 0a1 1 0 1 0 0-2 1 1 0 0 0 0 2ZM5 13a1 1 0 1 0 0-2 1 1 0 0 0 0 2Z",
    )

    val layers: ImageVector by lazy { icon("layers-two-01", LAYERS_TWO_01, filled = false) }
    val layersFilled: ImageVector by lazy { icon("layers-two-01-filled", LAYERS_TWO_01, filled = true) }
    val grid: ImageVector by lazy { icon("grid-01", GRID_01, filled = false) }
    val gridFilled: ImageVector by lazy { icon("grid-01-filled", GRID_01, filled = true) }

    val dms: ImageVector by lazy { icon("message-circle-01", MESSAGE_CIRCLE_01, filled = false) }
    val dmsFilled: ImageVector by lazy { icon("message-circle-01-filled", MESSAGE_CIRCLE_01, filled = true) }

    val doc: ImageVector by lazy { icon("file-02", FILE_02, filled = false) }
    val docFilled: ImageVector by lazy { icon("file-02-filled", FILE_02, filled = true) }
    val apps: ImageVector by lazy { icon("dots-grid", DOTS_GRID, filled = false) }
    val appsFilled: ImageVector by lazy { icon("dots-grid-filled", DOTS_GRID, filled = true) }
    val chat: ImageVector by lazy { icon("message-dots-square", MESSAGE_DOTS_SQUARE, filled = false) }
    val chatFilled: ImageVector by lazy { icon("message-dots-square-filled", MESSAGE_DOTS_SQUARE, filled = true) }
    val search: ImageVector by lazy { icon("search-md", SEARCH_MD, filled = false) }
    val searchFilled: ImageVector by lazy { icon("search-md-filled", SEARCH_MD, filled = true) }
    val more: ImageVector by lazy { icon("dots-horizontal", DOTS_HORIZONTAL, filled = false) }

    /** Black: the Icon that draws it tints it with the tab's colour. */
    private fun icon(name: String, paths: List<String>, filled: Boolean): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { d ->
                addPath(
                    pathData = addPathNodes(d),
                    fill = if (filled) SolidColor(Color.Black) else null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
}
