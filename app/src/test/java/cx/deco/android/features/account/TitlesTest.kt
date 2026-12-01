package cx.deco.android.features.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The same numbers as decocms/chat `shared/titles.ts`. */
class TitlesTest {
    @Test fun ranksByThresholds() {
        val r = Titles.rank(Titles.Axis.Tokens, 1.5e7, pt = false)
        assertEquals(2, r.tier)
        assertEquals("Journeyman", r.tierName)
        assertEquals(5e7, r.next!!, 0.0)
        assertEquals((1.5e7 - 1e7) / (5e7 - 1e7), r.progress, 1e-9)
    }

    @Test fun topOfTheTrackHasNoNext() {
        val r = Titles.rank(Titles.Axis.Deploys, 10_000.0, pt = true)
        assertEquals("Lendário", r.tierName)
        assertNull(r.next)
        assertEquals(1.0, r.progress, 0.0)
    }

    @Test fun headlineFromTheStrongestAxisWithTiesToTheEarlier() {
        // tokens tier 1, deploys tier 1 → tokens wins the tie (earlier in AXES); messages tier 3 beats both.
        assertEquals("Expert Orator", Titles.titleFor(1e6, 500.0, 1.0, 0.0, pt = false).title)
        assertEquals("Forjador de tokens Aprendiz", Titles.titleFor(1e6, 0.0, 1.0, 0.0, pt = true).title)
        assertEquals("Neophyte Tokensmith", Titles.titleFor(0.0, 0.0, 0.0, 0.0, pt = false).title)
    }

    @Test fun compactNumbers() {
        assertEquals("999", Titles.compact(999.0))
        assertEquals("1.2M", Titles.compact(1_234_567.0))
        assertEquals("2k", Titles.compact(2_000.0))
        assertEquals("150B", Titles.compact(150e9))
    }
}
