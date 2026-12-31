package cx.deco.android.core.ui

import coil3.network.HttpException
import coil3.network.NetworkResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** A room icon's load (deco.chat thread 13af137f): the marble only without the icon, no retry of a 403 or 404. */
class IconLoadTest {
    @Test
    fun `the marble shows only while the icon is not on screen`() {
        assertFalse(IconLoad.SHOWN.marble)
        assertTrue(IconLoad.LOADING.marble)
        assertTrue(IconLoad.FAILED.marble)
        assertTrue(IconLoad.REFUSED.marble)
    }

    @Test
    fun `403 and 404 are final, anything else loads again on reconnect`() {
        assertEquals(IconLoad.REFUSED, IconLoad.failed(HttpException(NetworkResponse(code = 403))))
        assertEquals(IconLoad.REFUSED, IconLoad.failed(HttpException(NetworkResponse(code = 404))))
        assertEquals(IconLoad.FAILED, IconLoad.failed(HttpException(NetworkResponse(code = 503))))
        assertEquals(IconLoad.FAILED, IconLoad.failed(IOException("offline")))
    }
}
