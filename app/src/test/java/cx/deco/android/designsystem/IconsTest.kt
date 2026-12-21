package cx.deco.android.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ds.icons: the app's icons are the web's Untitled UI set (decocms/chat web/lib/studio/icons.ts), drawn as its
 * Icon.svelte (a 2 px stroke, round caps and joins, no fill), and every path is one Android's parser reads: absolute
 * commands with their numbers apart, an arc with its 7 numbers.
 */
class IconsTest {
    private val drawables = File("src/main/res/drawable").listFiles { f -> f.name.startsWith("ic_") && f.name.endsWith(".xml") }.orEmpty()
    private val web = drawables.filter { it.readText().contains("ds.icons: Untitled UI") }

    @Test fun mostIconsAreTheWebs() {
        assertTrue("web icons: ${web.size}", web.size >= 90)
    }

    @Test fun drawnAsTheWebDrawsThem() {
        for (file in web) {
            val xml = file.readText()
            val paths = Regex("""android:pathData="([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toList()
            assertTrue(file.name, paths.isNotEmpty())
            assertEquals(file.name, paths.size, Regex("""android:strokeWidth="2"""").findAll(xml).count())
            assertEquals(file.name, paths.size, Regex("""android:strokeLineCap="round"""").findAll(xml).count())
            assertEquals(file.name, paths.size, Regex("""android:fillColor="#00000000"""").findAll(xml).count())
            paths.forEach { checkPath(file.name, it) }
        }
    }

    private fun checkPath(name: String, d: String) {
        val tokens = d.trim().split(Regex("\\s+"))
        val arity = mapOf("M" to 2, "L" to 2, "H" to 1, "V" to 1, "C" to 6, "S" to 4, "Q" to 4, "T" to 2, "A" to 7, "Z" to 0)
        var i = 0
        while (i < tokens.size) {
            val command = tokens[i]
            val n = arity[command] ?: throw AssertionError("$name: unexpected token $command in $d")
            for (k in 1..n) assertTrue("$name: $command needs $n numbers in $d", tokens.getOrNull(i + k)?.toDoubleOrNull() != null)
            i += n + 1
        }
    }
}
