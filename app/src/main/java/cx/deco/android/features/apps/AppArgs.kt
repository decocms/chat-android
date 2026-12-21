package cx.deco.android.features.apps

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * apps.default-args (decocms/chat shared/appArgs.ts): default arguments of an MCP app, a URL query after the tool in a
 * doc marker, a pin or app_open (`[[app:<connection>/<tool>?org=acme&site=shop]]`). They become the input of the app's
 * opening tool call.
 */
object AppArgs {
    private val KEY = Regex("^[A-Za-z_][\\w.-]{0,63}$")
    const val MAX = 1000
    private const val MAX_KEYS = 20
    private const val MAX_VALUE = 500
    private val ILLEGAL = Regex("[\\s\\u0000-\\u001f\\u007f|\\]#]")
    private val CONTROL = Regex("[\\u0000-\\u001f\\u007f]")

    /** Parses `a=1&b=x%20y` (with or without a leading `?`). null = not legal args; empty = none. */
    fun parse(query: String): Map<String, String>? {
        val text = query.removePrefix("?")
        if (text.isEmpty()) return emptyMap()
        if (text.length > MAX || ILLEGAL.containsMatchIn(text)) return null
        val parts = text.split("&")
        if (parts.size > MAX_KEYS) return null
        val args = LinkedHashMap<String, String>()
        for (part in parts) {
            val at = part.indexOf('=')
            if (at <= 0) return null
            val name = decode(part.substring(0, at)) ?: return null
            // decodeURIComponent keeps '+'; the value turns '+' into a space first (web: replace(/\+/g, " ")).
            val value = decode(part.substring(at + 1).replace("+", "%20")) ?: return null
            if (!KEY.matches(name) || name == "__proto__" || value.length > MAX_VALUE || CONTROL.containsMatchIn(value) || name in args) return null
            args[name] = value
        }
        return args
    }

    /** The canonical query (without `?`), "" when there are none. */
    fun format(args: Map<String, String>): String =
        args.entries.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }

    /** Splits `<target>?<query>`; args null = illegal query. */
    fun split(ref: String): Pair<String, Map<String, String>?> {
        val at = ref.indexOf('?')
        if (at < 0) return ref to emptyMap()
        return ref.substring(0, at) to parse(ref.substring(at + 1))
    }

    /** An app route (web apps/model.ts AppRouteTarget): a connection's catalog ([tool] null) or one app with its args. */
    data class Route(val connection: String, val tool: String?, val args: Map<String, String>)

    private val CONNECTION = Regex("^(?:room|[a-f0-9]{12})$")
    private val TOOL = Regex("^[\\w.-]{1,100}$")

    /** web appRouteTarget: `#app:<connection>[/<tool>][?a=b]` (a card's LinkButton, app_open); null when not legal. */
    fun route(hash: String): Route? {
        if (!hash.startsWith("#app:")) return null
        val (path, args) = split(hash.removePrefix("#app:"))
        args ?: return null
        val match = Regex("^([^/]+)(?:/([^/]+))?$").matchEntire(path) ?: return null
        val tool = match.groupValues[2].ifEmpty { null }
        if (tool == null && args.isNotEmpty()) return null
        if (!CONNECTION.matches(match.groupValues[1]) || (tool != null && !TOOL.matches(tool))) return null
        return Route(match.groupValues[1], tool, args)
    }

    /** Keeps only the keys the tool's inputSchema declares (all, when it declares no properties); numbers and booleans by type. */
    fun input(args: Map<String, String>, inputSchema: JsonElement?): JsonObject {
        val properties = ((inputSchema as? JsonObject)?.get("properties") as? JsonObject)
        val input = LinkedHashMap<String, JsonElement>()
        for ((name, value) in args) {
            if (properties != null && name !in properties) continue
            val type = ((properties?.get(name) as? JsonObject)?.get("type") as? JsonPrimitive)?.contentOrNull
            input[name] = when {
                (type == "number" || type == "integer") && value.isNotBlank() && value.trim().toDoubleOrNull()?.isFinite() == true ->
                    JsonPrimitive(value.trim().toDouble().let { if (it % 1.0 == 0.0 && kotlin.math.abs(it) < 1e15) it.toLong() as Number else it })
                type == "boolean" && (value == "true" || value == "false") -> JsonPrimitive(value == "true")
                else -> JsonPrimitive(value)
            }
        }
        return JsonObject(input)
    }

    private fun decode(text: String): String? = runCatching {
        // decodeURIComponent: a bare '%' that is not an escape is an error; URLDecoder would also turn '+' into ' '.
        URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")
    }.getOrNull()

    private fun encode(text: String): String =
        URLEncoder.encode(text, "UTF-8").replace("+", "%20").replace("%21", "!").replace("%27", "'")
            .replace("%28", "(").replace("%29", ")").replace("%7E", "~")
}
