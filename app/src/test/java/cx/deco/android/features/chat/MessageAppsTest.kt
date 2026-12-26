package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message
import cx.deco.android.features.docs.AppSize
import cx.deco.android.features.docs.DocPart
import cx.deco.android.features.docs.DocParts
import org.junit.Assert.assertEquals
import org.junit.Test

/** chat.message-apps: the doc's marker on a line of its own in a message, and the 3 live ones. */
class MessageAppsTest {
    @Test fun aMarkerLineIsTheAppAndTheRestStaysText() {
        val parts = DocParts.message("Olha o painel:\n  [[app:c1/dashboard?org=acme|g]]\ne a sala:\n[[app:room/placar]]")
        assertEquals(
            listOf(
                DocPart.Markdown("Olha o painel:"),
                DocPart.App("c1", "dashboard", AppSize.G, 0, mapOf("org" to "acme")),
                DocPart.Markdown("e a sala:"),
                DocPart.App("room", "placar", AppSize.M, 1),
            ),
            parts,
        )
    }

    @Test fun aMarkerInsideTextOrCodeOrMalformedIsText() {
        for (text in listOf(
            "veja [[app:c1/dashboard|p]] aqui",
            "```\n[[app:c1/dashboard|p]]\n```",
            "[[app:c1/dashboard?org|p]]",
            "[[app:c1/dashboard|x]]",
            "sem marcador",
        )) assertEquals(text, listOf(DocPart.Markdown(text)), DocParts.message(text))
    }

    @Test fun onlyTheThreeMostRecentAppsLoadLive() {
        val messages = listOf(
            Message(1, text = "[[app:room/a]]"),
            Message(2, text = "[[app:room/b|p]]\n[[app:room/c|g]]"),
            Message(3, text = "oi"),
            Message(4, text = "[[app:room/d]]", deleted = true),
            Message(5, text = "[[app:c1/e]]"),
        )
        assertEquals(setOf("5/0", "2/1", "2/0"), MessageApps.live(messages))
        assertEquals(setOf("5/0", "2/1", "2/0"), MessageApps.live(messages.reversed()))
        assertEquals(emptySet<String>(), MessageApps.live(listOf(Message(1, text = "nada"))))
    }

    @Test fun aMessageWithAnAppNeverFolds() {
        assertEquals(false, MessageApps.folds("Painel:\n[[app:c1/dashboard|g]]"))
        assertEquals(true, MessageApps.folds("veja [[app:c1/dashboard|g]] aqui"))
        assertEquals(true, MessageApps.folds("```\n[[app:c1/dashboard|g]]\n```"))
        assertEquals(true, MessageApps.folds("texto longo"))
    }
}
