package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** account.auto-approve and account.settings: /api/me's `auto_approve`, `vibe_stale_alerts` and `notification_level`. */
class MeAccountSettingsTest {
    @Test fun readsTheAccountSettings() {
        val me = ChatJson.decodeFromString<Me>(
            """{"email":"a@b.co","auto_approve":false,"vibe_stale_alerts":true,"notification_level":"activity"}""",
        )
        assertEquals(false, me.autoApprove)
        assertEquals(true, me.vibeStaleAlerts)
        assertEquals("activity", me.notificationLevel)
    }

    @Test fun anOlderServerLeavesThemOutAndAutoApproveReadsOn() {
        val me = ChatJson.decodeFromString<Me>("""{"email":"a@b.co"}""")
        assertNull(me.autoApprove)
        // web AccountPanel: `auto_approve !== false` is on.
        assertEquals(true, me.autoApprove != false)
        assertNull(me.notificationLevel)
    }
}
