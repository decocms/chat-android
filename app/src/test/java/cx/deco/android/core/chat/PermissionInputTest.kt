package cx.deco.android.core.chat

import cx.deco.android.core.chat.PermissionInput.Field
import cx.deco.android.core.chat.PermissionInput.Input
import org.junit.Assert.assertEquals
import org.junit.Test

/** composer.agent-ask: web features/chat-interactive/permissionInput.ts (permissionInput, permissionParts), AskInput `cut`. */
class PermissionInputTest {
    @Test fun emptyInputsDrawNothing() {
        for (raw in listOf("", "  ", "{}", "{ }", "[]", "null", "undefined", "\"\"", "''")) {
            assertEquals(raw, Input.None, PermissionInput.parse(raw))
        }
        assertEquals(Input.None, PermissionInput.parse("""{"a":"","b":null,"c":[],"d":{}}"""))
    }

    @Test fun bashIsACommandEvenWhenItLooksLikeFields() {
        assertEquals(Input.Code("a: 1 · b: 2"), PermissionInput.parse("a: 1 · b: 2", "Bash"))
        assertEquals(Input.Code("""{"x":1}"""), PermissionInput.parse("""{"x":1}""", "Bash"))
    }

    @Test fun anObjectIsFieldsAndOneFieldIsCode() {
        assertEquals(
            Input.Fields(listOf(Field("url", "https://a.com"), Field("tags", "a, b"), Field("opts", """{"x":1}"""))),
            PermissionInput.parse("""{"url":"https://a.com","tags":["a","b"],"opts":{"x":1},"empty":""}"""),
        )
        assertEquals(Input.Code("/tmp/a.txt"), PermissionInput.parse("""{"file_path":"/tmp/a.txt"}""", "Read"))
        assertEquals(Input.Code("plain"), PermissionInput.parse("\"plain\""))
        assertEquals(Input.Code("1, 2"), PermissionInput.parse("[1,2]"))
    }

    @Test fun cutJsonShowsAsItIs() {
        val cut = """{"content":"a very long tex"""
        assertEquals(Input.Code(cut), PermissionInput.parse(cut))
    }

    @Test fun aPartThatIsNotAPairMakesItCode() {
        val raw = "file_path: /a.kt · old_string: x · y"
        assertEquals(Input.Code(raw), PermissionInput.parse(raw))
    }

    @Test fun shortFieldsSplitOnTheDot() {
        assertEquals(
            Input.Fields(listOf(Field("file_path", "/a.kt"), Field("limit", "20"))),
            PermissionInput.parse("file_path: /a.kt · limit: 20"),
        )
        assertEquals(Input.Code("/a.kt"), PermissionInput.parse("limit:   · file_path: /a.kt"))
        assertEquals(Input.Code("just a path"), PermissionInput.parse("just a path"))
    }

    @Test fun partsSplitTheLastCodeLine() {
        assertEquals(
            PermissionInput.Parts("Publica o tema", Input.Code("shopify theme push")),
            PermissionInput.parts("Publica o tema\n\n`shopify theme push`", "Bash"),
        )
        assertEquals(PermissionInput.Parts("", Input.Code("ls -la")), PermissionInput.parts("`ls -la`\n", "Bash"))
        assertEquals(PermissionInput.Parts("", Input.None), PermissionInput.parts("`{}`", "mcp__x"))
        assertEquals(PermissionInput.Parts("Roda `ls` aqui", Input.None), PermissionInput.parts("Roda `ls` aqui"))
    }

    @Test fun aLongValueIsCutWithAnEllipsis() {
        val long = "a".repeat(200)
        assertEquals(PermissionInput.FIELD_LIMIT, PermissionInput.cut(long).length)
        assertEquals("a".repeat(119) + "…", PermissionInput.cut(long))
        assertEquals("short", PermissionInput.cut("short"))
    }
}
