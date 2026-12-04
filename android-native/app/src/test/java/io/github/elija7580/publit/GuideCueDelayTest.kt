// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.GetOffWatch
import io.github.elija7580.publit.data.GuideCue
import io.github.elija7580.publit.data.GuideStep
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.TripGuide
import io.github.elija7580.publit.data.TripProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Publit#300 (iOS `testDelayAndGetOffNowAreSaid`, `testAlertTitleStartsWithWhatToDoAndTheStop`). */
class GuideCueDelayTest {
    private val t0 = Instant.ofEpochSecond(1_791_360_000)
    private fun time(m: Int) = t0.plusSeconds(m * 60L)
    private fun place(n: Int) = Place(name = "S$n", stopId = "s$n", lat = 48 + n * 0.01, lon = 16.0)
    private fun trip(late: Int): Itinerary {
        val ride = Leg(mode = "SUBWAY", from = place(1), to = place(2), duration = 600, startTime = time(10 + late), endTime = time(20 + late),
            scheduledStartTime = time(10), tripId = "U6-1", routeShortName = "U6")
        return Itinerary(id = "A", duration = 1200, startTime = ride.startTime, endTime = ride.endTime, legs = listOf(ride))
    }

    @Test fun aLateRideIsSaidAgainForEachNewDelay() {
        val wait = GuideStep(GuideStep.Kind.WAIT, 0)
        val five = TripGuide.cue(wait, trip(5), time(8), null)!!
        assertEquals(GuideCue.Kind.DELAY, five.kind)
        assertTrue(five.text, five.text.startsWith("U6 is 5 min late."))
        val seven = TripGuide.cue(wait, trip(7), time(8), null)!!
        assertNotEquals(five.key, seven.key)
        assertEquals(GuideCue.Kind.STAGE, TripGuide.cue(wait, trip(1), time(8), null)!!.kind)
    }

    @Test fun getOffNowAtTheStop() {
        val ride = GuideStep(GuideStep.Kind.RIDE, 0)
        val cue = TripGuide.cue(ride, trip(0), time(20), TripProgress.AtStop(1))!!
        assertEquals(GuideCue.Kind.GET_OFF, cue.kind)
        assertEquals("Get off here: S2", cue.text)
        assertEquals("Get off at S2", GetOffWatch.title("S2"))
    }
}
