package cx.deco.android.features.home

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI

class RailCubeTest {
    @Test fun atRestTheCubeStandsInTheWebsPose() {
        assertArrayEquals(RailCube.REST, RailCube.rotation(0f), 1e-6f)
    }

    @Test fun turningIsAboutTheVerticalAxisBeforeTheRestPose() {
        // cube.ts: mul(rotY(angle), CUBE.rest). A quarter turn: row 0 = rest row 2, row 1 stays, row 2 = -rest row 0.
        val quarter = RailCube.rotation((PI / 2).toFloat())
        val rest = RailCube.REST
        for (c in 0..2) {
            assertEquals(rest[6 + c], quarter[c], 1e-6f)
            assertEquals(rest[3 + c], quarter[3 + c], 1e-6f)
            assertEquals(-rest[c], quarter[6 + c], 1e-6f)
        }
    }

    @Test fun oneTurnTakesSixSecondsAsOnTheWeb() {
        var angle = 0f
        var frames = 0
        while (true) {
            angle = RailCube.step(angle, 0.016f, spinning = false) ?: break
            frames++
        }
        assertEquals(6.0, (frames + 1) * 0.016, 0.02)
    }

    @Test fun aStalledFrameMovesNoMoreThanFiftyMilliseconds() {
        assertEquals(RailCube.SPEED * 0.05f, RailCube.step(0f, 2f, spinning = true)!!, 1e-6f)
    }

    @Test fun whileWorkingItKeepsTurning() {
        val next = RailCube.step(RailCube.TURN - 0.01f, 0.05f, spinning = true)
        assertNotNull(next)
        assertEquals(RailCube.SPEED * 0.05f - 0.01f, next!!, 1e-5f)
    }

    @Test fun whenWorkStopsItFinishesTheTurnItIsInAndRests() {
        // Mid-turn it goes on...
        assertEquals(1f + RailCube.SPEED * 0.016f, RailCube.step(1f, 0.016f, spinning = false)!!, 1e-6f)
        // ...and at the end of the turn it rests in its pose.
        assertNull(RailCube.step(RailCube.TURN - 0.01f, 0.05f, spinning = false))
    }

    @Test fun theTurningIsTheSignalWhereItCanTurnElseTheBadge() {
        assertEquals(RailCube.Indicator.None, RailCube.indicator(working = false, canTurn = true))
        assertEquals(RailCube.Indicator.None, RailCube.indicator(working = false, canTurn = false))
        assertEquals(RailCube.Indicator.Turning, RailCube.indicator(working = true, canTurn = true))
        assertEquals(RailCube.Indicator.Badge, RailCube.indicator(working = true, canTurn = false))
    }
}
