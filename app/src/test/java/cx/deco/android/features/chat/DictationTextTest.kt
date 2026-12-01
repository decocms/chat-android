package cx.deco.android.features.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class DictationTextTest {
    @Test fun whatIsHeardFollowsTheDraft() {
        var t = DictationText("Oi")
        assertEquals("Oi", t.text)
        t = t.partial("tudo")
        assertEquals("Oi tudo", t.text)
        t = t.finish("tudo bem")
        assertEquals("Oi tudo bem", t.text)
        t = t.partial("e aí")
        assertEquals("Oi tudo bem e aí", t.text)
        // A phrase that ends with no final words keeps the partial.
        assertEquals("Oi tudo bem e aí", t.finish("").text)
        assertEquals("Oi", t.base)
    }

    @Test fun joinsWithoutDoubleSpaces() {
        assertEquals("ditado", DictationText.join("", "ditado"))
        assertEquals("a ditado", DictationText.join("a ", "ditado"))
        assertEquals("a\nditado", DictationText.join("a\n", "ditado"))
        assertEquals("a", DictationText.join("a", "  "))
    }
}
