// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.LiveMap
import io.github.elija7580.publit.data.LiveTripMemory
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.SegmentStop
import io.github.elija7580.publit.data.StopTime
import io.github.elija7580.publit.data.TripLive
import io.github.elija7580.publit.data.TripSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Wish #58: live times and platforms of the departure board in the trip screen and on the map (iOS TripLiveTests). */
class TripLiveTest {
    private val t0 = Instant.parse("2026-10-07T08:00:00Z")
    private fun at(m: Long): Instant = t0.plusSeconds(m * 60)

    private fun stop(name: String, id: String, m: Long, live: Long? = null, reason: String = "NO_RT_DATA",
                     track: String? = null, scheduledTrack: String? = null) = Place(
        name = name, stopId = id, lat = 51.45, lon = 7.01, tz = "Europe/Berlin",
        arrival = at(live ?: m), departure = at(live ?: m), scheduledArrival = at(m), scheduledDeparture = at(m),
        track = track, scheduledTrack = scheduledTrack, arrivalTimestampReason = reason, departureTimestampReason = reason)

    private fun leg(stops: List<Place>, realTime: Boolean = false) = Leg(
        mode = "SUBURBAN", from = stops.first(), to = stops.last(), intermediateStops = stops.drop(1).dropLast(1),
        startTime = stops.first().departure!!, endTime = stops.last().arrival!!,
        scheduledStartTime = stops.first().scheduledDeparture, scheduledEndTime = stops.last().scheduledArrival,
        realTime = realTime, routeShortName = "S1", tripId = "trip-1")

    private fun departure(name: String, id: String, m: Long, live: Long?, track: String? = null, scheduledTrack: String? = null,
                          source: String? = null) = StopTime(
        place = stop(name, id, m, live, if (live == null) "NO_RT_DATA" else "PREDICTED", track, scheduledTrack),
        mode = "SUBURBAN", realTime = live != null, headsign = "Dortmund Hbf", tripId = "trip-1", routeShortName = "S1", liveSource = source)

    /** The S1 Düsseldorf → Dortmund on 6 Dec 2026: no live data at the first stop, so MOTIS said the whole trip had none. */
    @Test fun tripIsLiveWhenAnyStopIs() {
        val l = leg(listOf(stop("Düsseldorf Hbf", "d", 0), stop("Duisburg Hbf", "du", 10, 5, "PREDICTED"),
            stop("Essen Hbf", "e", 20, 12, "PROPAGATED", "4", "11"), stop("Dortmund Hbf", "do", 30, 21, "INCONSISTENT_RT")))
        assertFalse(l.realTime)
        assertTrue(TripLive.hasLive(l))
        val out = TripLive.merge(l, emptyList())
        assertTrue(out.realTime)
        assertEquals("4", out.allStops[2].track)
        assertFalse(TripLive.isLive(out.allStops[3]))
    }

    @Test fun timetableOnlyTripStaysScheduled() {
        assertFalse(TripLive.merge(leg(listOf(stop("A", "a", 0), stop("B", "b", 10), stop("C", "c", 20))), emptyList()).realTime)
    }

    @Test fun knownDepartureMovesTheRestOfTheTrip() {
        val l = leg(listOf(stop("A", "a", 0), stop("Essen Hbf", "e", 10, track = "11", scheduledTrack = "11"), stop("C", "c", 20), stop("D", "d", 30)))
        val out = TripLive.merge(l, departure("Essen Hbf", "e", 10, 14, "4", "11", "VRR"), LiveTripMemory())
        assertTrue(out.realTime)
        assertEquals("VRR", out.liveSource)
        assertEquals(at(0), out.allStops[0].departure)
        assertEquals(at(14), out.allStops[1].departure)
        assertEquals("4", out.allStops[1].track)
        assertEquals(at(24), out.allStops[2].arrival)
        assertEquals(at(34), out.to.arrival)
        assertEquals(at(34), out.endTime)
        assertEquals(at(0), out.startTime)
    }

    @Test fun ownLiveTimesWin() {
        val l = leg(listOf(stop("A", "a", 0), stop("B", "b", 10), stop("C", "c", 20, 21, "PREDICTED"), stop("D", "d", 30)))
        val out = TripLive.merge(l, departure("B", "b", 10, 15, source = "VRR"), LiveTripMemory())
        assertEquals(at(15), out.allStops[1].departure)
        assertEquals(at(21), out.allStops[2].arrival)
        assertEquals(at(35), out.allStops[3].arrival)
    }

    @Test fun earlyDepartureDoesNotPullLaterStopsForward() {
        val l = leg(listOf(stop("A", "a", 0), stop("B", "b", 10), stop("C", "c", 20)))
        val out = TripLive.merge(l, departure("B", "b", 10, 9), LiveTripMemory())
        assertEquals(at(9), out.allStops[1].departure)
        assertEquals(at(10), out.allStops[1].arrival)
        assertEquals(at(20), out.to.arrival)
    }

    @Test fun loopStopMatchedByTime() {
        val stops = listOf(stop("Ring", "r", 0), stop("B", "b", 10), stop("Ring", "r", 20))
        assertEquals(2, TripLive.index(TripLive.Known("r", "Ring", at(20), at(23)), stops))
        assertNull(TripLive.index(TripLive.Known("r", "Ring", at(45)), stops))
    }

    @Test fun platformOnlyFromBoard() {
        val l = leg(listOf(stop("A", "a", 0, track = "1", scheduledTrack = "1"), stop("B", "b", 10)))
        val out = TripLive.merge(l, departure("A", "a", 0, null, "2", "1"), LiveTripMemory())
        assertEquals("2", out.from.track)
        assertEquals(at(0), out.from.departure)
        assertFalse(out.realTime)
    }

    @Test fun memoryCarriesBoardFixToTrip() {
        val memory = LiveTripMemory()
        memory.noteStopTimes(listOf(departure("B", "b", 10, 13, source = "VRR"), departure("B", "b", 10, null)), at(5))
        assertEquals(1, memory.known("trip-1", at(6)).size)
        assertEquals(180L, memory.delays(at(6))["trip-1"]?.delaySeconds)
        assertTrue(memory.known("trip-1", at(60)).isEmpty())
        val l = leg(listOf(stop("A", "a", 0), stop("B", "b", 10), stop("C", "c", 20)))
        assertEquals(at(23), TripLive.merge(l, null, memory, at(6)).to.arrival)
        assertEquals(at(20), TripLive.merge(l, null, memory, at(60)).to.arrival)
    }

    @Test fun mapShiftFromKnownDelay() {
        val k = TripLive.Known("b", "B", at(10), at(14))
        fun seg(m: Long) = TripSegment(mode = "SUBURBAN", from = SegmentStop("X", lat = 51.45, lon = 7.01), to = SegmentStop("Y", lat = 51.46, lon = 7.02),
            departure = at(m), arrival = at(m + 2), scheduledDeparture = at(m))
        assertEquals(240L, LiveMap.knownShift(seg(10), k))
        assertEquals(240L, LiveMap.knownShift(seg(20), k))
        assertEquals(0L, LiveMap.knownShift(seg(5), k))
        assertEquals(0L, LiveMap.knownShift(seg(20), null))
        assertEquals(0L, LiveMap.knownShift(seg(20), TripLive.Known(stopName = "B", scheduled = at(10), expected = at(8))))
    }
}
