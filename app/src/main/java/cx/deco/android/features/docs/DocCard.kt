package cx.deco.android.features.docs

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.ui.ChatImages
import cx.deco.android.core.ui.LocalChatOrigin
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// TODO(track C): features/chat (PR #7, chat-interactive) draws cards in messages (CardSpec +
// CardView, with state and buttons). Once it is in main, draw ```card parts with it and delete this.

/**
 * A ```card block of a doc (documents.cards), read-only: the card JSON of
 * shared/card.ts (elements by id from a root) drawn with its text, fields,
 * stats, tables and images. Buttons show but do nothing in a doc.
 */
data class DocCardSpec(val root: String, val elements: Map<String, Element>) {
    data class Element(val type: String, val props: JsonObject, val children: List<String>) {
        fun text(key: String): String? = (props[key] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content
    }

    companion object {
        fun parse(json: String): DocCardSpec? {
            val o = runCatching { ChatJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
            val root = (o["root"] as? JsonPrimitive)?.content ?: return null
            val elements = (o["elements"] as? JsonObject)?.mapNotNull { (id, raw) ->
                val e = raw as? JsonObject ?: return@mapNotNull null
                val type = (e["type"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                val children = (e["children"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
                id to Element(type, e["props"] as? JsonObject ?: JsonObject(emptyMap()), children)
            }?.toMap() ?: return null
            if (root !in elements) return null
            return DocCardSpec(root, elements)
        }

        /** A table's rows: lists of cells, or objects read by `columns[].field`. */
        fun tableRows(props: JsonObject): Pair<List<String>, List<List<String>>> {
            val columns = (props["columns"] as? JsonArray).orEmpty()
            val fields = columns.mapNotNull { ((it as? JsonObject)?.get("field") as? JsonPrimitive)?.content }
            val headers = if (fields.isNotEmpty()) {
                columns.map { ((it as? JsonObject)?.get("header") as? JsonPrimitive)?.content.orEmpty() }
            } else {
                ((props["headers"] as? JsonArray) ?: (props["columns"] as? JsonArray)).orEmpty().map { cell(it) }
            }
            val rows = (props["rows"] as? JsonArray).orEmpty().take(50).map { row ->
                when (row) {
                    is JsonArray -> row.map { cell(it) }
                    is JsonObject -> fields.map { cell(row[it]) }
                    else -> emptyList()
                }
            }
            return headers to rows
        }

        private fun cell(e: JsonElement?): String = when (e) {
            is JsonPrimitive -> if (e.content == "null" && !e.isString) "" else e.content
            is JsonObject -> (e["label"] as? JsonPrimitive)?.content ?: e.toString()
            null -> ""
            else -> e.toString()
        }
    }
}

@Composable
fun DocCard(json: String, roomId: String, modifier: Modifier = Modifier) {
    val spec = remember(json) { DocCardSpec.parse(json) }
    if (spec == null) {
        MarkdownDoc("```card\n$json\n```", modifier)
        return
    }
    Column(
        modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)).padding(14.dp).testTag(A11y.Doc.CARD),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CardElement(spec, spec.root, roomId, depth = 0)
    }
}

@Composable
private fun CardElement(spec: DocCardSpec, id: String, roomId: String, depth: Int) {
    val e = spec.elements[id] ?: return
    if (depth > 12) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val type = MaterialTheme.typography
    @Composable fun children() = e.children.forEach { CardElement(spec, it, roomId, depth + 1) }
    when (e.type) {
        "Card" -> {
            e.text("title")?.let { Text(it, style = type.titleMedium, fontWeight = FontWeight.SemiBold) }
            e.text("subtitle")?.let { Text(it, style = type.bodySmall, color = muted) }
            children()
        }
        "Section" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            e.text("title")?.let { Text(it, style = type.titleSmall, fontWeight = FontWeight.SemiBold) }
            children()
        }
        "Text" -> {
            val content = e.text("content") ?: e.text("text") ?: ""
            when (e.text("style")) {
                "bold" -> Text(content, style = type.bodyMedium, fontWeight = FontWeight.Bold)
                "muted" -> Text(content, style = type.bodyMedium, color = muted)
                "code" -> Text(content, style = type.bodyMedium, fontFamily = FontFamily.Monospace)
                else -> Text(mdAnnotated(content, MaterialTheme.colorScheme.surfaceVariant), style = type.bodyMedium)
            }
        }
        "Fields" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { children() }
        "Field", "Stat" -> Column(Modifier.widthInFields()) {
            Text(e.text("label").orEmpty(), style = type.labelMedium, color = muted)
            Text(e.text("value").orEmpty(), style = type.titleMedium, fontWeight = FontWeight.SemiBold)
            (e.text("deltaLabel") ?: e.text("delta"))?.let { Text(it, style = type.labelSmall, color = muted) }
        }
        "Table" -> {
            val (headers, rows) = remember(e) { DocCardSpec.tableRows(e.props) }
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                if (headers.any { it.isNotEmpty() }) {
                    Row { headers.forEach { Text(it, style = type.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(120.dp).padding(4.dp)) } }
                    HorizontalDivider()
                }
                rows.forEach { row -> Row { row.forEach { Text(it, style = type.bodySmall, modifier = Modifier.width(120.dp).padding(4.dp)) } } }
            }
        }
        "Divider" -> HorizontalDivider()
        "Image" -> {
            // Only this room's own files (shared/card.ts: an outside image would be a tracking pixel).
            val file = (e.text("url") ?: e.text("src"))?.let { Regex("""/api/books/$roomId/files/([a-z0-9]+)$""").find(it) }?.groupValues?.get(1)
            val origin = LocalChatOrigin.current
            if (file != null && origin != null) {
                AsyncImage(model = ChatImages.file(origin, roomId, file), contentDescription = e.text("alt"), modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp))
            }
        }
        "Actions" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { children() }
        "Button", "LinkButton" -> OutlinedButton(onClick = {}, enabled = false) { Text(e.text("label") ?: "Abrir") }
        "Chart", "LineChart", "AreaChart", "BarChart", "Sparkline" -> {
            e.text("title")?.let { Text(it, style = type.titleSmall, fontWeight = FontWeight.SemiBold) }
            Text("📊", color = muted)
        }
        else -> children()
    }
}

private fun Modifier.widthInFields(): Modifier = this.padding(end = 4.dp)
