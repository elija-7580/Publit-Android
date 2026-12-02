// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.core.Polyline
import io.github.elija7580.publit.data.EncodedPolyline
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.OnBoardPlan
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.RideCheck
import io.github.elija7580.publit.data.RunSwitch
import io.github.elija7580.publit.data.StopTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Same cases as iOS RunSwitchTests (Publit#306): caught an earlier or later run of the same line. */
class RunSwitchTest {
    private val t0 = Instant.ofEpochSecond(1_791_360_000)
    private fun time(m: Double) = t0.plusMillis((m * 60_000).toLong())
    private val metresPerDegree = 6_371_000.0 * Math.PI / 180
    private val speed = 0.01 * metresPerDegree / 120

    private fun place(n: Int, at: Double? = null) = Place(name = "S$n", stopId = "s$n", lat = 48 + n * 0.01, lon = 16.0,
        arrival = at?.let(::time), departure = at?.let(::time), scheduledArrival = at?.let(::time), scheduledDeparture = at?.let(::time))

    /** U1 from S0 at minute `start` to S5, two minutes between stops. */
    private fun u1(start: Double, trip: String): Leg {
        val shape = (0..50).map { LatLon(48 + it * 0.001, 16.0) }
        return Leg(mode = "SUBWAY", from = place(0, start), to = place(5, start + 10), duration = 600, startTime = time(start),
            endTime = time(start + 10), scheduledStartTime = time(start), scheduledEndTime = time(start + 10), realTime = true,
            tripId = trip, routeId = "U1", routeShortName = "U1", headsign = "Leopoldau",
            intermediateStops = (1..4).map { place(it, start + it * 2) }, legGeometry = EncodedPolyline(Polyline.encode(shape, 6), 6, 51))
    }

    private fun walk(from: Int, to: Int, start: Double, end: Double) = Leg(mode = "WALK", from = place(from), to = place(to),
        duration = ((end - start) * 60).toInt(), startTime = time(start), endTime = time(end), scheduledStartTime = time(start), scheduledEndTime = time(end))

    private fun route(id: String, legs: List<Leg>) = Itinerary(id = id, duration = (legs.last().endTime.epochSecond - legs.first().startTime.epochSecond).toInt(),
        startTime = legs.first().startTime, endTime = legs.last().endTime, transfers = maxOf(0, legs.count { it.isTransit } - 1), legs = legs)

    private fun planned() = route("plan-1", listOf(walk(-1, 0, 5.0, 10.0), u1(10.0, "U1-10"), walk(5, 6, 20.0, 25.0)))

    private fun fix(m: Double, along: Double) = RideCheck.Fix(time(m), LatLon(48 + along / metresPerDegree, 16.0), 20.0)

    private fun departure(m: Double, trip: String, headsign: String = "Leopoldau") = StopTime(
        place = Place(name = "S0", stopId = "s0", lat = 48.0, lon = 16.0, departure = time(m)), mode = "SUBWAY", realTime = true,
        headsign = headsign, routeId = "U1", tripId = trip, routeShortName = "U1")

    private fun board() = listOf(4, 7, 10, 13, 16).map { departure(it.toDouble(), "U1-$it") }

    @Test fun earlierUBahnSeenWhenBackAboveGround() {
        val it = planned()
        val track = listOf(fix(3.5, 0.0), fix(9.0, 5 * 60 * speed))
        assertEquals(listOf(1), RunSwitch.ridesToCheck(it, time(9.0)))
        val s = RunSwitch.sighting(track, it.legs[1], 1, time(9.2))
        assertNotNull(s)
        assertEquals(RunSwitch.Kind.EARLIER, s!!.kind)
        assertEquals(0.0, (s.leftBoarding.toEpochMilli() - time(4.0).toEpochMilli()) / 1000.0, 20.0)
        assertEquals("U1-4", RunSwitch.pick(board(), it.legs[1], s)?.tripId)
    }

    @Test fun laterRunSeenAlongTheLine() {
        val it = planned()
        val track = (0..10).map { k -> 13.5 + k / 3.0 }.map { m -> fix(m, (m - 13) * 60 * speed) }
        val s = RunSwitch.sighting(track, it.legs[1], 1, time(16.85))
        assertNotNull(s)
        assertEquals(RunSwitch.Kind.LATER, s!!.kind)
        assertEquals("U1-13", RunSwitch.pick(board(), it.legs[1], s)?.tripId)
        assertEquals(listOf(1), RunSwitch.ridesToCheck(it, time(40.0)))
        assertEquals(emptyList<Int>(), RunSwitch.ridesToCheck(it, time(55.0)))
    }

    @Test fun plannedRunAndWalkingAreNoSighting() {
        val it = planned()
        val onPlanned = (0..10).map { k -> 10.5 + k / 3.0 }.map { m -> fix(m, (m - 10) * 60 * speed) }
        assertNull(RunSwitch.sighting(onPlanned, it.legs[1], 1, time(13.85)))
        val walking = (0..16).map { k -> k * 0.5 }.map { m -> fix(m, m * 60 * 1.4) }
        assertNull(RunSwitch.sighting(walking, it.legs[1], 1, time(8.0)))
    }

    @Test fun lateRunOrOtherDirectionIsNotPicked() {
        val it = planned()
        val late = RunSwitch.Sighting(1, RunSwitch.Kind.LATER, time(11.75), time(15.0), LatLon(48.01, 16.0))
        assertNull(RunSwitch.pick(board(), it.legs[1], late))
        val back = RunSwitch.Sighting(1, RunSwitch.Kind.EARLIER, time(4.0), time(9.0), LatLon(48.03, 16.0))
        assertNull(RunSwitch.pick(listOf(departure(4.0, "U1-back", "Oberlaa")), it.legs[1], back))
    }

    @Test fun tripFollowsTheEarlierRun() {
        val it = planned()
        val (ride, from, to) = RunSwitch.ride(u1(4.0, "U1-4"), it.legs[1])!!
        assertEquals(0, from); assertEquals(5, to)
        val s = RunSwitch.Sighting(1, RunSwitch.Kind.EARLIER, time(4.0), time(9.0), LatLon(48 + 5 * 60 * speed / metresPerDegree, 16.0))
        assertTrue(RunSwitch.confirms(ride, s))
        assertFalse(RunSwitch.confirms(u1(13.0, "U1-13"), s))
        val new = RunSwitch.follow(it, 1, ride, "U1-4", from, to, null)!!
        assertEquals(listOf("SUBWAY", "WALK"), new.legs.map { l -> l.mode })
        assertEquals(time(14.0), new.legs[1].startTime)
        assertEquals(time(19.0), new.endTime)
        val ref = OnBoardPlan.decodeId(new.id)!!
        assertEquals("U1-4", ref.tripId); assertEquals("plan-1", ref.rest); assertEquals(2, ref.first)
    }

    @Test fun restKeepsThePlannedChangeUnlessClearlyFaster() {
        val base = planned()
        fun bus(start: Double, end: Double, trip: String) = Leg(mode = "BUS", from = place(5), to = place(9), duration = 600,
            startTime = time(start), endTime = time(end), scheduledStartTime = time(start), scheduledEndTime = time(end), tripId = trip)
        val it = route("plan-2", listOf(base.legs[0], base.legs[1], bus(22.0, 32.0, "B-22")))
        val ride = RunSwitch.ride(u1(4.0, "U1-4"), it.legs[1])!!.first
        val same = route("a", listOf(bus(22.0, 32.0, "B-22")))
        val slightlySooner = route("b", listOf(bus(16.0, 31.0, "B-16")))
        val tooEarly = route("c", listOf(bus(12.0, 20.0, "B-12")))
        assertEquals("a", RunSwitch.rest(listOf(same, slightlySooner, tooEarly), ride, it, 1)?.id)
        val muchSooner = route("d", listOf(bus(16.0, 26.0, "B-16b")))
        assertEquals("d", RunSwitch.rest(listOf(same, muchSooner), ride, it, 1)?.id)
        val new = RunSwitch.follow(it, 1, ride, "U1-4", 0, 5, muchSooner)!!
        assertEquals("B-16b", new.legs.last().tripId)
        assertEquals("d", OnBoardPlan.decodeId(new.id)!!.rest)
    }
}
