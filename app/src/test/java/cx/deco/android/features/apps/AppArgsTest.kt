package cx.deco.android.features.apps

import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Pin
import cx.deco.android.features.docs.AppSize
import cx.deco.android.features.docs.DocPart
import cx.deco.android.features.docs.DocParts
import cx.deco.android.features.pins.PinTarget
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** apps.default-args: decocms/chat shared/appArgs.ts and its markers and pins. */
class AppArgsTest {
    @Test fun parsesAQueryAsWebDoes() {
        assertEquals(mapOf("org" to "acme", "site" to "my shop"), AppArgs.parse("?org=acme&site=my%20shop"))
        assertEquals(mapOf("q" to "a b"), AppArgs.parse("q=a+b"))
        assertEquals(emptyMap<String, String>(), AppArgs.parse(""))
        assertNull(AppArgs.parse("org"))
        assertNull(AppArgs.parse("org=a&org=b"))
        assertNull(AppArgs.parse("1x=a"))
        assertNull(AppArgs.parse("a=%E0%A4%A"))
        assertEquals("org=acme&site=my%20shop", AppArgs.format(mapOf("org" to "acme", "site" to "my shop")))
    }

    @Test fun theInputKeepsOnlyDeclaredKeysByType() {
        val schema = ChatJson.decodeFromString<JsonElement>("""{"type":"object","properties":{"org":{"type":"string"},"n":{"type":"integer"},"on":{"type":"boolean"}}}""")
        assertEquals(
            """{"org":"acme","n":3,"on":true}""",
            AppArgs.input(mapOf("org" to "acme", "n" to "3", "on" to "true", "extra" to "x"), schema).toString(),
        )
        assertEquals("""{"extra":"x"}""", AppArgs.input(mapOf("extra" to "x"), null).toString())
    }

    @Test fun aDocMarkerAndAPinCarryTheirArgs() {
        val app = DocParts.parse("[[app:c1/dashboard?org=acme|g]]").single() as DocPart.App
        assertEquals(mapOf("org" to "acme"), app.args)
        assertEquals(AppSize.G, app.size)
        assertTrue(DocParts.parse("[[app:c1/dashboard?org|g]]").none { it is DocPart.App })
        val pin = PinTarget.resolve(Pin(id = "p", kind = "app", ref = "abcdef012345/dashboard?org=acme"), emptyList()) as PinTarget.App
        assertEquals(mapOf("org" to "acme"), pin.args)
        assertTrue(PinTarget.resolve(Pin(id = "p", kind = "app", ref = "abcdef012345/x?org"), emptyList()) is PinTarget.Unavailable)
        assertEquals("c1/dashboard?org=acme", AppSource.Connection("c1", "dashboard", "D", mapOf("org" to "acme")).key)
    }

    @Test fun anAppOpenLinkCarriesItsArgs() {
        assertEquals(AppArgs.Route("abcdef012345", "dashboard", mapOf("org" to "acme")), AppArgs.route("#app:abcdef012345/dashboard?org=acme"))
        assertEquals(AppArgs.Route("room", "board", emptyMap()), AppArgs.route("#app:room/board"))
        assertEquals(AppArgs.Route("abcdef012345", null, emptyMap()), AppArgs.route("#app:abcdef012345"))
        assertNull(AppArgs.route("#app:abcdef012345?org=acme"))
        assertNull(AppArgs.route("#app:nothex/dashboard"))
        assertNull(AppArgs.route("#app:abcdef012345/dashboard?org"))
        assertNull(AppArgs.route("#doc"))
        assertEquals(
            "https://chat.x/b/room01#app:abcdef012345/dashboard?org=acme",
            cx.deco.android.features.chat.CardSpec.link("#app:abcdef012345/dashboard?org=acme", "https://chat.x", "room01"),
        )
        val link = cx.deco.android.navigation.AppLink.parse("https://chat.x/b/room01#app:abcdef012345/dashboard?org=acme", "https://chat.x") as cx.deco.android.navigation.AppLink.Room
        assertEquals("apps", link.pane)
        assertEquals("app:abcdef012345/dashboard?org=acme", link.app)
    }
}
