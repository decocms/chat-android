package cx.deco.android.core.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unread has no dot (web waits/badge.ts: a number, a bold title, or nothing). Compose is not drawn in these JVM tests,
 * so this reads the sources: [DecoDot] is drawn only for an agent's presence, never beside a conversation.
 */
class UnreadMarkTest {
    @Test fun noScreenDrawsAnUnreadDot() {
        val sources = File("src/main/java").walk().filter { it.extension == "kt" }.toList()
        assertTrue("no sources under ${File("src/main/java").absolutePath}", sources.size > 100)
        val drawn = sources.filter { file -> file.readLines().any { "DecoDot(" in it && !it.startsWith("fun ") } }.map { it.name }
        assertEquals(listOf("PeoplePane.kt"), drawn)
    }
}
