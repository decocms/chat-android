package cx.deco.android.navigation

import java.net.URI
import java.net.URLDecoder

/**
 * A deco.chat link opened from outside the app (navigation.deep-links): an
 * Android App Link (`https://chat.decocms.com/b/<room>…`, verified by the
 * server's /.well-known/assetlinks.json) or the same link through "Abrir com".
 * The same forms as the web's router (`web/features/app-navigation/router.ts`):
 * `/b/<room>`, `?t=<thread>`, `#m<msg>`, `#e<thread>`, `#doc` / `#doc:<thread>`,
 * `#f<file>`, `#app:…`; `/?inbox`, `/archived`, `/settings`. A mention's link (mentions-as-links): `/u/<uid or handle>`
 * is that person's profile, `/a/<agent id>` its person's.
 */
sealed interface AppLink {
    data class Room(
        val roomId: String,
        val thread: String? = null,
        val message: Long? = null,
        /** A pane to open: "doc", "files", "apps". */
        val pane: String? = null,
        val file: String? = null,
        /** apps.default-args: the app a `#app:<connection>/<tool>?a=b` link opens, as written after `#`. */
        val app: String? = null,
    ) : AppLink

    data class Home(val inbox: Boolean = false) : AppLink
    data object Archived : AppLink
    data object Settings : AppLink
    /** `/u/<who>`: a person's profile, by their opaque uid (26 hex, a mention link) or their handle. */
    data class Person(val who: String) : AppLink
    /** `/a/<id>`: an agent; the app opens its person's profile. */
    data class Agent(val id: String) : AppLink

    companion object {
        private val ROOM = Regex("^/b/([a-z0-9]{6,40})/?$")
        private val PERSON = Regex("^/u/([a-z0-9._-]{1,40})/?$")
        private val AGENT = Regex("^/a/([A-Za-z0-9_-]{1,64})/?$")

        /** [url] on [origin]'s host (or a subdomain), else null: not ours, or a page the app has no screen for. */
        fun parse(url: String, origin: String): AppLink? {
            val uri = runCatching { URI(url) }.getOrNull() ?: return null
            val host = uri.host?.lowercase() ?: return null
            val ours = runCatching { URI(origin).host?.lowercase() }.getOrNull() ?: return null
            if (host != ours && !host.endsWith(".$ours")) return null
            if (uri.scheme?.lowercase() !in setOf("https", "http")) return null
            val path = uri.rawPath.orEmpty().ifEmpty { "/" }
            val query = query(uri.rawQuery)
            val hash = uri.rawFragment.orEmpty()
            return when {
                path == "/" -> Home(inbox = "inbox" in query)
                path.trimEnd('/') == "/archived" -> Archived
                path.trimEnd('/') == "/settings" -> Settings
                PERSON.matches(path) -> Person(PERSON.find(path)!!.groupValues[1])
                AGENT.matches(path) -> Agent(AGENT.find(path)!!.groupValues[1])
                else -> {
                    val roomId = ROOM.find(path)?.groupValues?.get(1) ?: return null
                    val doc = Regex("^doc(?::([\\w-]+))?$").find(hash)
                    val epic = Regex("^e([\\w-]+)$").find(hash)?.groupValues?.get(1)
                    Room(
                        roomId = roomId,
                        thread = query["t"]?.takeIf { it.isNotBlank() && it != "main" } ?: epic ?: doc?.groupValues?.get(1)?.takeIf { it.isNotEmpty() },
                        message = Regex("^m(\\d+)$").find(hash)?.groupValues?.get(1)?.toLongOrNull(),
                        pane = when {
                            doc != null -> "doc"
                            hash.startsWith("f") && FILE.matches(hash) -> "files"
                            hash.startsWith("app:") -> "apps"
                            else -> null
                        },
                        file = FILE.find(hash)?.groupValues?.get(1),
                        app = hash.takeIf { it.startsWith("app:") },
                    )
                }
            }
        }

        /**
         * navigation.search-paste-link: a link to a room of this app pasted in the search (on [origin]'s host, with or
         * without the scheme), as the room it opens; null for other text (that is a search), text with spaces, a
         * foreign host or a page that is not a room. Web `linkTarget` (web/features/app-navigation/search.ts).
         */
        fun fromQuery(query: String, origin: String): Room? {
            val text = query.trim()
            if (text.isEmpty() || text.any { it.isWhitespace() }) return null
            val scheme = origin.substringBefore("//", "https:")
            val hrefs = if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(text)) listOf(text)
            else listOf("$scheme//$text", "https://$text").distinct()
            return hrefs.firstNotNullOfOrNull { parse(it, origin) as? Room }
        }

        private val FILE = Regex("^f([a-z0-9]+)$")

        private fun query(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
            val kv = it.split('=', limit = 2)
            decode(kv[0]) to decode(kv.getOrElse(1) { "" })
        }

        private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
    }
}
