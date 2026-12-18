package cx.deco.android.features.docs

import cx.deco.android.core.chat.Reminder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** reminders.edit: "Ligado" is locked while the reminder has an error (web RemindersPanel.svelte `disabled`). */
class ReminderToggleTest {
    @Test fun aReminderWithAnErrorCannotBeSwitched() {
        assertTrue(DocRules.canToggle(Reminder("r1", text = "todo dia às 9h", enabled = true)))
        assertTrue(DocRules.canToggle(Reminder("r2", text = "todo dia às 9h", enabled = false)))
        assertFalse(DocRules.canToggle(Reminder("r3", text = "dia 32", enabled = true, error = "Não entendi quando")))
    }
}
