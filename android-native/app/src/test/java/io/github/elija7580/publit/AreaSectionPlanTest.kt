// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.AreaPlan
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.SectionMode
import io.github.elija7580.publit.data.SectionPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** "Anywhere nearby" and "Plan in sections" on Android (ports of iOS AreaPlan and SectionPlanModel). */
class AreaSectionPlanTest {
    private val t0: Instant = Instant.parse("2026-12-02T08:00:00Z")
    private fun place(name: String, lat: Double = 48.2, lon: Double = 16.37) = Place(name = name, lat = lat, lon = lon)
    private fun leg(mode: String, from: Place, to: Place, start: Long, minutes: Long, trip: String? = null) =
        Leg(mode = mode, from = from, to = to, duration = (minutes * 60).toInt(), startTime = t0.plusSeconds(start * 60),
            endTime = t0.plusSeconds((start + minutes) * 60), scheduledStartTime = t0.plusSeconds(start * 60), routeShortName = trip, tripId = trip)
    private fun route(id: String, vararg legs: Leg) = Itinerary(id = id, duration = (legs.last().endTime.epochSecond - legs.first().startTime.epochSecond).toInt(),
        startTime = legs.first().startTime, endTime = legs.last().endTime, transfers = maxOf(0, legs.count { it.isTransit } - 1), legs = legs.toList())

    @Test fun areaSearchesAskForStreetLegsOnTheAreaSide() {
        val area = AreaPlan.Area(LatLon(48.2, 16.37), 5)
        val list = AreaPlan.searches(null, area)
        assertTrue(list.isNotEmpty())
        assertTrue(list.all { it.preModes == null && it.postModes != null })
        assertTrue(AreaPlan.carSeconds(5) in AreaPlan.MIN_CAR_SECONDS..AreaPlan.MAX_STREET_SECONDS)
        val q = AreaPlan.query(listOf("fromPlace" to "a", "postTransitModes" to "WALK"), list.first())
        assertEquals(1, q.count { it.first == "postTransitModes" })
    }

    @Test fun areaTrimsTheStreetPartAndKeepsTheRides() {
        val a = place("A"); val s = place("S"); val b = place("B")
        val r = route("r", leg("CAR", a, s, 0, 10), leg("BUS", s, b, 15, 20, "13A"))
        val trimmed = AreaPlan.trimmed(r, AreaPlan.Area(LatLon(48.2, 16.37), 5), null)
        assertNotNull(trimmed)
        assertEquals(1, trimmed!!.legs.size)
        assertEquals("BUS", trimmed.legs.first().mode)
    }

    @Test fun laterStartSameArrivalDominates() {
        val a = place("A"); val b = place("B")
        val early = route("e", leg("BUS", a, b, 0, 30, "1"))
        val late = route("l", leg("BUS", a, b, 5, 25, "2"))
        assertTrue(AreaPlan.dominates(late, early))
        assertTrue(!AreaPlan.dominates(early, late))
    }

    @Test fun sectionsKeepRidesOnlyForTransitAndLeaveAfterTheStay() {
        val a = place("A"); val b = place("B")
        val walk = route("w", leg("WALK", a, b, 0, 40))
        val bus = route("b", leg("BUS", a, b, 10, 20, "13A"))
        val tooEarly = route("x", leg("BUS", a, b, -10, 20, "13A"))
        assertEquals(listOf("b"), SectionPlan.usable(listOf(walk, bus, tooEarly), t0, SectionMode.TRANSIT).map { it.id })
        assertEquals(listOf("b", "w"), SectionPlan.usable(listOf(walk, bus), t0, SectionMode.WALK).map { it.id })
        assertEquals(t0.plusSeconds(15 * 60), SectionPlan.earliest(1, t0, t0.plusSeconds(5 * 60), 10))
        assertNull(SectionPlan.earliest(1, t0, null, 10))
    }

    @Test fun sectionsChainIntoOneRouteWhenTheyMeet() {
        val a = place("A"); val m = place("M", 48.21, 16.38); val b = place("B", 48.25, 16.4)
        val first = route("1", leg("BUS", a, m, 0, 20, "13A"))
        val second = route("2", leg("TRAM", m, b, 30, 15, "D"))
        val whole = SectionPlan.chain(listOf(first, second))
        assertNotNull(whole)
        assertEquals(2, whole!!.legs.size)
        assertEquals(t0.plusSeconds(45 * 60), whole.endTime)
        // The second section leaves before the first arrives: no route.
        assertNull(SectionPlan.chain(listOf(first, route("3", leg("TRAM", m, b, 10, 15, "D")))))
    }
}
