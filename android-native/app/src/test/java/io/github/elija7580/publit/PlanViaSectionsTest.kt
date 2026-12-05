// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.PlanVia
import io.github.elija7580.publit.data.SectionPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Stops in between in the Plan card and the polished "Plan in sections" (ports of iOS Publit, Dec 2026). */
class PlanViaSectionsTest {
    private val t0: Instant = Instant.parse("2026-12-04T09:00:00Z")
    private fun place(name: String, id: String? = null) = Place(name = name, stopId = id, lat = 48.2, lon = 16.37)
    private fun leg(mode: String, from: Place, to: Place, start: Long, minutes: Long, trip: String? = null) =
        Leg(mode = mode, from = from, to = to, duration = (minutes * 60).toInt(), startTime = t0.plusSeconds(start * 60),
            endTime = t0.plusSeconds((start + minutes) * 60), scheduledStartTime = t0.plusSeconds(start * 60), routeShortName = trip, tripId = trip)
    private fun route(id: String, vararg legs: Leg) = Itinerary(id = id, duration = (legs.last().endTime.epochSecond - legs.first().startTime.epochSecond).toInt(),
        startTime = legs.first().startTime, endTime = legs.last().endTime, transfers = maxOf(0, legs.count { it.isTransit } - 1), legs = legs.toList())
    private fun via(id: String, stay: Int = 0) = PlanVia(id, id, stay)

    @Test fun stopsInBetweenGoToTheServerInOrderWithTheirStays() {
        assertEquals(emptyList<Pair<String, String>>(), PlanVia.query(emptyList()))
        assertEquals(listOf("via" to "a,b", "viaMinimumStay" to "10,0"), PlanVia.query(listOf(via("a", 10), via("b"))))
        // More than the server takes: the first two.
        assertEquals(listOf("via" to "a,b", "viaMinimumStay" to "0,0"), PlanVia.query(listOf(via("a"), via("b"), via("c", 5))))
    }

    @Test fun stopsInBetweenAddMoveAndReplace() {
        var list = PlanVia.added(emptyList(), via("a"))
        list = PlanVia.added(list, via("a"))
        assertEquals(listOf("a"), list.map { it.stopId })
        list = PlanVia.added(PlanVia.added(list, via("b", 15)), via("c"))
        assertEquals(listOf("a", "b"), list.map { it.stopId })
        list = PlanVia.moved(list, 0, 1)
        assertEquals(listOf("b", "a"), list.map { it.stopId })
        assertEquals(15, list[0].stayMinutes)
        assertEquals(list, PlanVia.moved(list, 1, 1))
        list = PlanVia.replaced(list, 0, via("c"))
        assertEquals(listOf("c", "a"), list.map { it.stopId })
        assertEquals(15, list[0].stayMinutes)
        assertEquals(list, PlanVia.replaced(list, 0, via("a")))
    }

    @Test fun aRouteSaysWhichStopsInBetweenItPasses() {
        val s0 = place("S0", "s0"); val s2 = place("S2", "s2"); val s4 = place("S4", "s4")
        val r = route("r", leg("RAIL", s0, s2, 0, 10, "R1"), leg("RAIL", s2, s4, 15, 10, "R2"))
        assertEquals("S2", PlanVia("S2", "s2").passage(r)?.name)
        assertEquals("S4", PlanVia("S4", "other:4").passage(r)?.name)
        assertNull(PlanVia("S9", "s9").passage(r))
        // Arriving at S2 with the first ride and leaving with the second: both times for the row.
        val w = PlanVia("S2", "s2").window(r)!!
        assertEquals(r.legs[0].endTime, w.arrival)
        assertEquals(r.legs[1].startTime, w.departure)
        assertNull(PlanVia("S9", "s9").window(r))
        val line = PlanVia.timedLine(listOf(PlanVia("S2", "s2"), PlanVia("S9", "s9")), r)!!
        assertTrue(line, line.startsWith("S2 ") && line.contains(" – "))
    }

    @Test fun aPlaceInBetweenCanBeLeftAtASetTime() {
        val arrival = t0.plusSeconds(13 * 60)
        assertEquals(t0.plusSeconds(50 * 60), SectionPlan.earliest(1, t0, arrival, 10, t0.plusSeconds(50 * 60)))
        assertEquals(arrival, SectionPlan.earliest(1, t0, arrival, 10, t0.plusSeconds(5 * 60)))
        assertEquals(t0.plusSeconds(23 * 60), SectionPlan.earliest(1, t0, arrival, 10, null))
    }

    @Test fun theJourneyAtAGlance() {
        val a = place("A"); val m = place("M"); val b = place("B")
        val first = route("1", leg("BUS", a, m, 0, 10, "13A"))
        val second = route("2", leg("RAIL", m, b, 40, 10, "S1"))
        val s = SectionPlan.summary(listOf(first, second))
        assertNotNull(s)
        assertEquals(50L * 60, s!!.durationSeconds)
        assertEquals(2, s.rides)
        assertEquals(1, s.changes)
        assertEquals(30L * 60, s.stayedSeconds)
        assertNull(SectionPlan.summary(emptyList()))
    }
}
