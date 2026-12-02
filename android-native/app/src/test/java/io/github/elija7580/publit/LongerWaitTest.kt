// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.LongerWait
import io.github.elija7580.publit.data.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Same cases as iOS LongerWaitTests (build 132): every other tram to a train comes back, marked with its wait. */
class LongerWaitTest {
    private val t0 = Instant.ofEpochSecond(1_791_360_000)
    private fun time(m: Int) = t0.plusSeconds(m * 60L)
    private fun place(n: Int) = Place(name = "S$n", stopId = "s$n", lat = 48 + n * 0.01, lon = 16.0)
    private fun leg(mode: String, from: Int, to: Int, start: Int, end: Int) =
        Leg(mode = mode, from = place(from), to = place(to), duration = (end - start) * 60, startTime = time(start), endTime = time(end),
            scheduledStartTime = time(start), scheduledEndTime = time(end), tripId = if (mode == "WALK") null else "$mode-$from-$start")
    private fun route(id: String, legs: List<Leg>) =
        Itinerary(id = id, duration = (legs.last().endTime.epochSecond - legs.first().startTime.epochSecond).toInt(),
            startTime = legs.first().startTime, endTime = legs.last().endTime, legs = legs)
    /** Walk to S1, tram at [tram] to S2 (10 min), train from S2 at [train] to S3. */
    private fun trip(id: String, tram: Int, train: Int) = route(id, listOf(leg("WALK", 0, 1, tram - 3, tram), leg("TRAM", 1, 2, tram, tram + 10),
        leg("REGIONAL_RAIL", 2, 3, train, train + 20)))
    private fun way(id: String, tram: Int) = route(id, listOf(leg("WALK", 0, 1, tram - 3, tram), leg("TRAM", 1, 2, tram, tram + 10)))

    @Test fun anEarlierTramForTheSameTrainComesBackWithItsWait() {
        val a = trip("A", 8, 25); val b = trip("B", 28, 45)
        val anchor = LongerWait.anchors(listOf(a, b), time(0)).first { it.route.id == "B" }
        assertEquals(2, anchor.outgoingIndex)
        assertEquals(time(38), anchor.readyAt)
        val found = LongerWait.routes(listOf(way("W8", 8), way("W18", 18), way("W28", 28)), anchor, listOf(a, b), time(0))
        assertEquals(listOf(time(15)), found.map { it.startTime })
        val mark = LongerWait.mark(found[0], anchor.outgoing)!!
        assertEquals(17, mark.minutes)
        assertEquals("S2", mark.stopName)
    }

    @Test fun onlyTheLatestTwoNotBeforeTheSearchedTimeAndNotTooLongAWait() {
        val b = trip("B", 58, 75)
        val anchor = LongerWait.anchors(listOf(b), time(0)).first()
        val ways = listOf(40, 45, 50, 53).map { way("W$it", it) }
        assertEquals(listOf(time(47), time(50)), LongerWait.routes(ways, anchor, listOf(b), time(0)).map { it.startTime })
        assertEquals(listOf(time(50)), LongerWait.routes(ways, anchor, listOf(b), time(48)).map { it.startTime })
    }

    @Test fun aRouteWithoutAChangeHasNothingToAdd() {
        val direct = route("D", listOf(leg("WALK", 0, 1, 0, 3), leg("TRAM", 1, 2, 3, 13)))
        assertTrue(LongerWait.anchors(listOf(direct), time(-10)).isEmpty())
    }
}
