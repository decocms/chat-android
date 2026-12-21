package cx.deco.android.features.chat

import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Message
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/** An agent's question with options (chat-interactive.choices): `{"options":[…],"multi":bool,"closed":true|"terminal"}`. */
data class Choices(val options: List<String>, val multi: Boolean, val closed: Closed?) {
    enum class Closed { Yes, Terminal }

    companion object {
        fun parse(json: String): Choices? {
            val o = runCatching { ChatJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
            val options = (o["options"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: return null
            val closed = when (val c = o["closed"]) {
                null, JsonNull -> null
                is JsonPrimitive -> if (c.isString && c.content == "terminal") Closed.Terminal else if (c.booleanOrNull == false) null else Closed.Yes
                else -> Closed.Yes
            }
            return Choices(options, (o["multi"] as? JsonPrimitive)?.booleanOrNull == true, closed)
        }

        /** Only an agent's message asks. */
        fun of(message: Message): Choices? = if (message.isAgent) message.choices?.let(::parse) else null

        /** chat-interactive.permission: "⏸ …" with Aprovar / Negar. */
        fun isPermissionAsk(message: Message): Boolean =
            message.text.startsWith("⏸") && of(message)?.options == listOf("Aprovar", "Negar")
    }
}

/** The card JSON (shared/card.ts): elements by id, a root, optional state. iOS: `CardSpec`. */
data class CardSpec(val root: String, val elements: Map<String, Element>, val state: JsonObject) {
    data class Element(val type: String, val props: JsonObject, val children: List<String>)

    /** `{"$state": "/ptr"}` and `${/ptr}` templates, against the card's state merged with the bound file's. */
    fun resolve(raw: JsonElement?, extra: JsonObject = JsonObject(emptyMap())): JsonElement? {
        val merged = JsonObject(state + extra)
        fun pointer(path: String): JsonElement? = path.split('/').filter { it.isNotEmpty() }.fold(merged as JsonElement?) { node, key ->
            when (node) {
                is JsonObject -> node[key]
                is JsonArray -> key.toIntOrNull()?.let { node.getOrNull(it) }
                else -> null
            }
        }
        if (raw is JsonObject) {
            val path = (raw["\$state"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (path != null) return pointer(path)
        }
        if (raw is JsonPrimitive && raw.isString && "\${" in raw.content) {
            var out = raw.content
            while (true) {
                val start = out.indexOf("\${")
                if (start < 0) break
                val end = out.indexOf('}', start + 2)
                if (end < 0) break
                val value = pointer(out.substring(start + 2, end))?.let(::plain).orEmpty()
                out = out.substring(0, start) + value + out.substring(end + 1)
            }
            return JsonPrimitive(out)
        }
        return raw
    }

    fun text(raw: JsonElement?, extra: JsonObject = JsonObject(emptyMap())): String = resolve(raw, extra)?.let(::plain).orEmpty()

    /** A chart's points: `data:[{label,value}]`, a sparkline's `values`, or `labels` + `series[{name,values}]`. */
    fun points(element: Element, extra: JsonObject = JsonObject(emptyMap())): List<Point> {
        val props = element.props
        (resolve(props["data"], extra) as? JsonArray)?.let { data ->
            return data.mapNotNull { row ->
                val o = row as? JsonObject ?: return@mapNotNull null
                Point(o["label"]?.let(::plain).orEmpty(), (o["value"] as? JsonPrimitive)?.doubleOrNull ?: 0.0, "")
            }
        }
        if (element.type == "Sparkline") {
            val values = (resolve(props["values"], extra) as? JsonArray).orEmpty()
            return values.mapIndexedNotNull { i, v -> (v as? JsonPrimitive)?.doubleOrNull?.let { Point("$i", it, "") } }
        }
        val labels = (resolve(props["labels"], extra) as? JsonArray).orEmpty().map(::plain)
        val series = (resolve(props["series"], extra) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        return series.flatMap { s ->
            val name = (s["name"] ?: s["label"])?.let(::plain).orEmpty()
            val values = (s["values"] as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull }
            labels.zip(values).mapNotNull { (label, value) -> value?.let { Point(label, it, name) } }
        }
    }

    data class Point(val label: String, val value: Double, val series: String)

    companion object {
        fun parse(json: String): CardSpec? {
            val o = runCatching { ChatJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
            val root = (o["root"] as? JsonPrimitive)?.content ?: return null
            val raw = o["elements"] as? JsonObject ?: return null
            val elements = raw.mapNotNull { (id, e) ->
                val element = e as? JsonObject ?: return@mapNotNull null
                id to Element(
                    type = (element["type"] as? JsonPrimitive)?.content.orEmpty(),
                    props = element["props"] as? JsonObject ?: JsonObject(emptyMap()),
                    children = (element["children"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
                )
            }.toMap()
            return CardSpec(root, elements, o["state"] as? JsonObject ?: JsonObject(emptyMap()))
        }

        fun plain(e: JsonElement): String = when (e) {
            is JsonPrimitive -> if (e.isString) e.content else e.doubleOrNull?.let { d -> if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else e.content } ?: e.content
            JsonNull -> ""
            else -> e.toString()
        }

        /** A card link: `#m<id>` / `#e<id>` / `#doc` / `#app:…` (app_open, apps.default-args) in this room, else the URL as given. */
        fun link(raw: String, origin: String, room: String): String = when {
            raw.startsWith("#e") -> "$origin/b/$room?t=${raw.drop(2)}"
            raw.startsWith("#m") || raw.startsWith("#doc") || raw.startsWith("#app:") -> "$origin/b/$room$raw"
            else -> raw
        }

        /** card-file-state: the room file a card is bound to, by name (`$file`), newest first. */
        fun boundFile(name: String, files: List<cx.deco.android.core.chat.Attachment>): cx.deco.android.core.chat.Attachment? {
            val base = name.substringAfterLast('/')
            val candidates = setOf(base, base.replace('/', '_'), "data_$base", name.replace('/', '_'))
            return files.filter { it.name in candidates }.maxByOrNull { it.ts }
        }
    }
}

private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
