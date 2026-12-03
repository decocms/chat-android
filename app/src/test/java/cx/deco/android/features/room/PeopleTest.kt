package cx.deco.android.features.room

import cx.deco.android.core.chat.RoomOrg
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors web/features/people/model.ts. */
class PeopleTest {
    private val state = RoomState(
        me = "dex@x",
        members = listOf("dex@x", "ana@x", "bob@x", "old@x"),
        online = listOf("ana@x"),
        pending = listOf("old@x", "new@x"),
        invited = listOf("new@x", "no@x"),
        declined = listOf("no@x"),
    )

    @Test fun groupsOnlineOfflineAndInvited() {
        val g = People.groups(state)
        assertEquals(listOf("dex@x", "ana@x"), g.online)
        assertEquals(listOf("bob@x"), g.offline)
        assertEquals(listOf("old@x", "new@x", "no@x"), g.invited)
        assertTrue(People.declined(state, "no@x"))
        assertFalse(People.declined(state, "new@x"))
    }

    @Test fun aMemberListedTwiceIsOneRowAndCountsOnce() {
        val g = People.groups(state.copy(members = state.members + listOf("bob@x", "old@x"), invited = state.invited + "new@x"))
        assertEquals(listOf("bob@x"), g.offline)
        assertEquals(listOf("old@x", "new@x", "no@x"), g.invited)
    }

    @Test fun anyoneButTheOwnerAndYouCanBeRemoved() {
        assertTrue(People.canRemove(state, "bob@x", owner = "ana@x"))
        assertFalse(People.canRemove(state, "ana@x", owner = "ana@x"))
        assertFalse(People.canRemove(state, "dex@x", owner = "ana@x"))
        assertTrue(People.canRemove(state, "new@x", owner = null))
        assertFalse(People.canRemove(state, "no@x", owner = null))
    }

    @Test fun invitesRefuseBadEmailsAndMembers() {
        assertEquals(People.Refusal.Invalid, People.refuse(state, "ana"))
        assertEquals(People.Refusal.AlreadyIn, People.refuse(state.copy(members = state.members + "ana@x.io"), "ana@x.io"))
        assertNull(People.refuse(state, "zoe@x.io"))
        // A member still pending can be invited again (resend).
        assertNull(People.refuse(state.copy(members = state.members + "p@x.io", pending = listOf("p@x.io")), "p@x.io"))
        assertEquals("ana@x.io", People.normalize("  Ana@X.io "))
    }

    @Test fun theCompanySwitchNeedsACompanyDomain() {
        assertNull(People.orgDomain(RoomOrg(domain = null)))
        assertEquals("deco.cx", People.orgDomain(RoomOrg(domain = "deco.cx")))
        assertTrue(RoomOrg("deco.cx", "deco.cx").open)
    }

    @Test fun theInviteMessagePointsTheirClaudeAtTheRoom() {
        val text = People.inviteMessage("head", "1", "2", "https://chat.decocms.com/", "https://chat.decocms.com/b/r1")
        assertTrue(text.endsWith("Read https://chat.decocms.com/llms.txt and set up deco.chat for this project. Room: https://chat.decocms.com/b/r1"))
    }
}
