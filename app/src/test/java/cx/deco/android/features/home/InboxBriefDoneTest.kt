package cx.deco.android.features.home

import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.InboxBrief
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** inbox.done-one-by-one (decocms/chat #1379): the web's triageRows, doneList and the triage's verbs. */
class InboxBriefDoneTest {
    private val need = InboxBrief.Need("b1/e1", "b1", "Produto", "e1", "Plano", verb = "decide")
    private val done1 = InboxBrief.Done("b2/e2", "b2", "Loja", "e2", "Review", proof = "delivered")
    private val done2 = InboxBrief.Done("b3/e3", "b3", "Loja", "e3", "Layout", proof = "said", quote = "pronto")
    private val stuck = InboxBrief.Stuck("b4/e4", "b4", "Loja", "e4", "Frete")
    private val brief = InboxBrief(v = 1, needs = listOf(need), done = listOf(done1, done2), stuck = listOf(stuck))

    @Test
    fun theTriageGoesThroughWhatLooksDoneBetweenNeedsAndStuck() {
        assertEquals(listOf(need.key, done1.key, done2.key, stuck.key), Brief.triageRows(brief, emptyList()).map { it.key })
        assertEquals(listOf(need.key, done2.key, stuck.key), Brief.triageRows(brief, listOf(done1.key)).map { it.key })
    }

    @Test
    fun theRowJustHandledShowsItsReceiptInItsPlaceAndTheOthersLeave() {
        val list = Brief.doneList(brief, listOf(done1.key, done2.key), done2.key to Brief.Did.Kept)
        assertEquals(listOf(Brief.DoneItem(done2, Brief.Did.Kept)), list)
        assertEquals(listOf(Brief.DoneItem(done1, null), Brief.DoneItem(done2, null)), Brief.doneList(brief, emptyList(), null))
    }

    @Test
    fun aRowThatLooksDoneTakesConcludeKeepOpenAndNext() {
        for (act in listOf(InboxBriefModel.Act.Conclude, InboxBriefModel.Act.Keep, InboxBriefModel.Act.Open, InboxBriefModel.Act.Next)) {
            assertTrue(act.name, InboxBriefModel.allows(done1, act))
        }
        assertFalse(InboxBriefModel.allows(done1, InboxBriefModel.Act.Snooze))
        assertFalse(InboxBriefModel.allows(done1, InboxBriefModel.Act.Reply))
        assertFalse(InboxBriefModel.allows(need, InboxBriefModel.Act.Keep))
        assertFalse(InboxBriefModel.allows(stuck, InboxBriefModel.Act.Keep))
        assertTrue(InboxBriefModel.allows(need, InboxBriefModel.Act.Snooze))
    }

    @Test
    fun whyItLooksDone() {
        assertEquals(Brief.Proof.Delivered, Brief.proof(done1))
        assertEquals(Brief.Proof.Said, Brief.proof(done2))
        assertEquals(Brief.Proof.Tasks, Brief.proof(done1.copy(proof = "tasks")))
    }
}
