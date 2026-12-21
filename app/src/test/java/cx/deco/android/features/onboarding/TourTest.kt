package cx.deco.android.features.onboarding

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** onboarding.tour: decocms/chat web/features/onboarding/model.ts (tourNext, tourBack, placeCard) and tour.ts. */
class TourTest {
    @After fun clear() { Tour.areas.clear(); Tour.stop() }

    @Test fun eightStopsInWebsOrder() {
        assertEquals(listOf("inbox", "rooms", "topics", "composer", "doc", "new", "search", "guide"), Tour.STOPS.map { it.id })
    }

    @Test fun aStopNotOnScreenIsPassed() {
        val on = listOf(true, true, false, false, false, true, true, true)
        assertEquals(5, Tour.next(1, on))
        assertNull(Tour.next(7, on))
        assertEquals(1, Tour.back(5, on))
        assertEquals(0, Tour.back(0, on))
    }

    @Test fun theCardSitsBesideTheAreaOnScreen() {
        val screen = Size(1000f, 800f)
        val card = Size(300f, 150f)
        // A narrow area on the left: the card on its right, at its top.
        assertEquals(Offset(92f, 100f), Tour.placeCard(Rect(10f, 100f, 80f, 160f), card, screen))
        // On the right: the card on its left.
        assertEquals(Offset(588f, 100f), Tour.placeCard(Rect(900f, 100f, 980f, 160f), card, screen))
        // A wide area: above it when there is room, else under it.
        assertEquals(Offset(12f, 438f), Tour.placeCard(Rect(10f, 600f, 900f, 700f), card, screen))
        assertEquals(Offset(12f, 72f), Tour.placeCard(Rect(10f, 10f, 900f, 60f), card, screen))
        // Kept inside the screen.
        assertEquals(Offset(678f, 638f), Tour.placeCard(Rect(990f, 790f, 995f, 795f), card, screen))
    }

    @Test fun anAreaIsTheUnionOfItsTargets() {
        Tour.areas[Any()] = "rooms" to Rect(0f, 100f, 40f, 140f)
        Tour.areas[Any()] = "rooms" to Rect(0f, 150f, 40f, 190f)
        Tour.areas[Any()] = "inbox" to Rect(0f, 0f, 0f, 0f)
        assertEquals(Rect(0f, 100f, 40f, 190f), Tour.area(1))
        assertNull(Tour.area(0))
        assertEquals(listOf(false, true, false, false, false, false, false, false), Tour.onScreen())
    }

    @Test fun startGoStop() {
        Tour.go(3)
        assertNull(Tour.stop.value)
        Tour.start()
        assertEquals(0, Tour.stop.value)
        Tour.go(3)
        assertEquals(3, Tour.stop.value)
        Tour.stop()
        assertNull(Tour.stop.value)
    }
}
