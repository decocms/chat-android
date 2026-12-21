package cx.deco.android.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** ds.avatar: the same faces as web lib/components/boring.ts `beam` (expected values printed by node from the web source). */
class BeamTest {
    @Test fun sameFacesAsTheWeb() {
        assertEquals(
            Beam.Face("#69daec", "#ffc116", 5.0, 5.0, 231, 1.0, 6, "#000000", 7.0, 5.0, 1, false, 19, 13, 21),
            Beam.of("ana@x.com"),
        )
        assertEquals(
            Beam.Face("#151042", "#69daec", 0.0, 8.0, 64, 1.1, 36, "#000000", 0.0, 4.0, 4, false, 20, 10, 24),
            Beam.of("gimenes@deco.cx"),
        )
        assertEquals(
            Beam.Face("#a595ff", "#07401a", 7.0, 7.0, 157, 1.1, 6, "#FFFFFF", 3.5, 3.5, 7, false, 20, 12, 22),
            Beam.of("bob"),
        )
        assertEquals(
            Beam.Face("#07401a", "#d0ec1a", 4.0, 4.0, 0, 1.0, 36, "#000000", 0.0, 0.0, 0, true, 19, 14, 20),
            Beam.of(""),
        )
        assertEquals("ana@x.com", Beam.key("  Ana@X.com "))
    }

    /** web boring.ts `marble` for three titles (values printed by node from the web source). */
    @Test fun sameMarblesAsTheWeb() {
        fun p(c: String, x: Long, y: Long, r: Long) = Beam.Part(c, x, y, 1.5, r)
        assertEquals(Beam.Marble("#ffc116", p("#69daec", 2, -2, 114), p("#151042", 3, -3, 171)), Beam.marble("Produto"))
        assertEquals(Beam.Marble("#ffc116", p("#69daec", 2, -2, 354), p("#151042", 3, -3, 171)), Beam.marble("deco.chat"))
        assertEquals(Beam.Marble("#ffc116", p("#69daec", 2, 2, 18), p("#151042", -7, 7, -207)), Beam.marble("Time de vendas"))
    }
}
