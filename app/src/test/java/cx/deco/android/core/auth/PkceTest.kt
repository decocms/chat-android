package cx.deco.android.core.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceTest {
    /** RFC 7636, appendix B. */
    @Test
    fun challengeMatchesTheRfcVector() {
        val pkce = Pkce("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", pkce.challenge)
    }

    @Test
    fun generatedVerifierIsUrlSafeAndFresh() {
        val a = Pkce.generate()
        val b = Pkce.generate()
        assertNotEquals(a.verifier, b.verifier)
        assertTrue(a.verifier.length in 43..128)
        assertTrue(a.verifier.all { it.isLetterOrDigit() || it == '-' || it == '_' })
    }
}
