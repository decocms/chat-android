package cx.deco.android.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * composer.agent-ask, what a permission of your Claude will do (decocms/chat
 * `web/features/chat-interactive/permissionInput.ts`, drawn by `web/features/composer/AskInput.svelte`), from the code
 * line that claude-plugin/hooks/permission.sh puts under the tool's name: Bash's command, a file path, the short fields
 * as "key: value · key: value", else the input as JSON (cut at 220 characters). A tool with no arguments sends `{}`.
 * So an empty input shows nothing and an object shows as fields, not as raw JSON.
 */
object PermissionInput {
    data class Field(val key: String, val value: String)

    sealed interface Input {
        data object None : Input
        data class Code(val text: String) : Input
        data class Fields(val fields: List<Field>) : Input
    }

    /** A permission's body split in two: what Claude says it does (Markdown) and its input. */
    data class Parts(val about: String, val input: Input)

    /** A field value longer than this shows cut, with the full text on a tap (web FIELD_LIMIT). */
    const val FIELD_LIMIT = 120

    private val EMPTY = Regex("""^(\{\s*\}|\[\s*\]|null|undefined|""|'')?$""")
    private val PAIR = Regex("""^([\w.-]{1,60}): ([\s\S]*)$""")
    // The body's last line, in backticks (web `/(?:^|\n)[ \t]*`([^`\n]*)`\s*$/`; \z: the end of the text, as JS `$`).
    private val LAST_CODE = Regex("""(?:^|\n)[ \t]*`([^`\n]*)`\s*\z""")

    /** web AskInput `cut`: a long value cut to [FIELD_LIMIT] with "…". */
    fun cut(value: String): String = if (value.length > FIELD_LIMIT) value.take(FIELD_LIMIT - 1) + "…" else value

    private fun flat(value: JsonElement): String = when (value) {
        is JsonPrimitive -> value.content
        is JsonArray -> if (value.none { it is JsonObject || it is JsonArray }) value.joinToString(", ") { flat(it) } else value.toString()
        is JsonObject -> value.toString()
    }

    private fun blank(value: JsonElement): Boolean = when (value) {
        is JsonNull -> true
        is JsonPrimitive -> value.isString && value.content.isBlank()
        is JsonArray -> value.isEmpty()
        is JsonObject -> value.isEmpty()
    }

    private fun fromFields(fields: List<Field>): Input {
        val kept = fields.filter { it.value.isNotBlank() }
        return when {
            kept.isEmpty() -> Input.None
            kept.size == 1 -> Input.Code(kept[0].value)
            else -> Input.Fields(kept)
        }
    }

    private fun fromJson(value: JsonElement): Input {
        if (blank(value)) return Input.None
        if (value !is JsonObject) return Input.Code(flat(value))
        return fromFields(value.entries.filter { !blank(it.value) }.map { Field(it.key, flat(it.value)) })
    }

    /** web permissionInput: the input of a permission, from its code line (without the backticks). Bash is a command. */
    fun parse(raw: String, tool: String = ""): Input {
        val text = raw.trim()
        if (EMPTY.matches(text)) return Input.None
        if (tool == "Bash") return Input.Code(text)
        if (text.first() in "{[\"") {
            // Cut JSON (the hook keeps 220 characters): show it as it is.
            return runCatching { fromJson(Json.parseToJsonElement(text)) }.getOrElse { Input.Code(text) }
        }
        val pairs = text.split(" · ").map { PAIR.find(it) }
        if (pairs.all { it != null }) return fromFields(pairs.map { Field(it!!.groupValues[1], it.groupValues[2]) })
        return Input.Code(text)
    }

    /** web permissionParts: the body's last line in backticks is the input; the rest is what Claude says it does. */
    fun parts(body: String, tool: String = ""): Parts {
        val match = LAST_CODE.find(body) ?: return Parts(body, Input.None)
        return Parts(body.substring(0, match.range.first).trim(), parse(match.groupValues[1], tool))
    }
}
