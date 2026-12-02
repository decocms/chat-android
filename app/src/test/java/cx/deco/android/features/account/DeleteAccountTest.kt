package cx.deco.android.features.account

import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteAccountTest {
    /** The query of a mailto, decoded strictly as RFC 6068 percent-encoding (a literal `+` stays `+`). */
    private fun query(uri: String): Map<String, String> =
        uri.substringAfter('?').split('&').associate { part ->
            val (k, v) = part.split('=', limit = 2)
            k to URLDecoder.decode(v.replace("+", "%2B"), "UTF-8")
        }

    @Test fun mailtoGoesToTheContactAddressWithTheFixedSubject() {
        val uri = DeleteAccount.mailto("oi")
        assertTrue(uri.startsWith("mailto:contato@decocms.com?"))
        assertEquals("Excluir conta deco.chat", query(uri)["subject"])
    }

    @Test fun bodyCarriesTheSignedInEmailAndSurvivesEncoding() {
        val body = "Quero excluir minha conta do deco.chat.\n\nE-mail da conta: ana+teste@empresa.com.br & cia"
        val uri = DeleteAccount.mailto(body)
        assertEquals(body, query(uri)["body"])
        assertEquals(setOf("subject", "body"), query(uri).keys)
    }

    @Test fun spacesAreEncodedAsPercent20NotPlus() {
        val uri = DeleteAccount.mailto("a b")
        assertTrue(uri.contains("subject=Excluir%20conta%20deco.chat"))
        assertTrue(uri.endsWith("body=a%20b"))
        // A `+` from the email itself must be encoded, or mail apps read it as a space.
        assertFalse(DeleteAccount.mailto("a+b@x.com").substringAfter("body=").contains('+'))
    }

    @Test fun detailsPageIsTheSiteUrlPlayLists() {
        assertEquals("https://www.decocms.com/delete-account", DeleteAccount.PAGE)
    }
}
