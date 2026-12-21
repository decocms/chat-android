package cx.deco.android.features.pins

import cx.deco.android.features.apps.AppArgs

import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Pin
import java.net.URI

/**
 * What a pin opens, resolved against the room (pins.list). Pure, mirrors the
 * web's `web/features/pins/model.ts` resolvePin.
 */
sealed interface PinTarget {
    val label: String

    /** Opens outside the app (the browser). [github] gets its own icon. */
    data class Link(val href: String, override val label: String, val detail: String, val github: Boolean) : PinTarget

    /** An https site shown in a frame in the room (pins.live-frame). */
    data class Live(val href: String, override val label: String, val host: String, val author: String) : PinTarget

    /** A room file: the viewer. [file] is null until the room's list arrives. */
    data class File(val id: String, val file: Attachment?, override val label: String) : PinTarget

    /** An app: [connection] "room" for a room app (`apps/<tool>.html`), else the connection id. */
    data class App(val connection: String, val tool: String, override val label: String, val args: Map<String, String> = emptyMap()) : PinTarget

    data class Unavailable(override val label: String) : PinTarget

    companion object {
        private val appRef = Regex("^(?:([a-f0-9]{12}|room)/)?([\\w.-]{1,100})$")

        /** An http(s) link, as the web normalizes it (no credentials, no other schemes). */
        fun normalize(ref: String): String? {
            val trimmed = ref.trim()
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrEmpty() || uri.userInfo != null) return null
            return trimmed
        }

        fun resolve(pin: Pin, files: List<Attachment>): PinTarget = when (pin.kind) {
            "link" -> normalize(pin.ref)?.let { href ->
                val uri = URI(href)
                val host = uri.host.removePrefix("www.")
                Link(href, pin.title ?: host, host + (uri.path ?: "").trimEnd('/'), host == "github.com" || host.endsWith(".github.com"))
            } ?: Unavailable(pin.title ?: pin.ref)
            "live" -> normalize(pin.ref)?.let { href ->
                val uri = URI(href)
                val host = (uri.host + if (uri.port > 0) ":${uri.port}" else "").removePrefix("www.")
                Live(href, pin.title ?: host, host, pin.author.orEmpty())
            } ?: Unavailable(pin.title ?: pin.ref)
            "file" -> files.firstOrNull { it.id == pin.ref }.let { File(pin.ref, it, pin.title ?: it?.name ?: pin.ref) }
            // apps.default-args: `<connection>/<tool>?org=acme` (web splitAppRef); an illegal query is unavailable.
            "app" -> AppArgs.split(pin.ref).let { (target, args) ->
                appRef.find(target)?.takeIf { args != null }?.let { m ->
                    val connection = m.groupValues[1].ifEmpty { "room" }
                    App(connection, m.groupValues[2], pin.title ?: m.groupValues[2], args.orEmpty())
                }
            } ?: Unavailable(pin.title ?: pin.ref)
            else -> Unavailable(pin.title ?: pin.ref)
        }
    }
}
