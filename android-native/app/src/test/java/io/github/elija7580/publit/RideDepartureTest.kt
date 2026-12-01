// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.RideDeparture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Wish #34 (publit.eu/wuensche): the route list shows when the first ride itself leaves, not only
 * when to start walking. Cases from iOS `RideDepartureTests.swift` (Publit#279).
 */
class RideDepartureTest {
    private val t0: Instant = Instant.ofEpochSecond(1_791_360_000L)   // Wednesday 7 Oct 2026, 10:00 in Vienna
    private val tz = "Europe/Vienna"
    private fun time(minutes: Int): Instant = t0.plusSeconds(minutes * 60L)
    private fun place(name: String, track: String? = null) = Place(name = name, lat = 48.1, lon = 11.5, tz = tz, track = track)

    private fun leg(mode: String, from: String, to: String, start: Int, end: Int, delay: Int = 0,
                    realTime: Boolean = false, track: String? = null, cancelled: Boolean = false): Leg =
        Leg(mode = mode, from = place(from, if (mode == "WALK") null else track), to = place(to), duration = (end - start) * 60,
            startTime = time(start + delay), endTime = time(end + delay), scheduledStartTime = time(start), scheduledEndTime = time(end),
            realTime = realTime, cancelled = cancelled, tripId = "$mode-$from-$start")

    private fun route(vararg legs: Leg): Itinerary =
        Itinerary(id = "r", duration = (legs.last().endTime.epochSecond - legs.first().startTime.epochSecond).toInt(),
            startTime = legs.first().startTime, endTime = legs.last().endTime,
            transfers = maxOf(0, legs.count { it.isTransit } - 1), legs = legs.toList())

    /** Walk 6 min to Marienplatz, then the S-Bahn from platform 2. */
    private fun walkThenRide(walk: Int = 6, delay: Int = 0, realTime: Boolean = false, cancelled: Boolean = false): Itinerary =
        route(leg("WALK", "Home", "Marienplatz", 0, walk),
            leg("SUBURBAN", "Marienplatz", "Pasing", walk + 2, walk + 20, delay = delay, realTime = realTime, track = "2", cancelled = cancelled))

    @Test fun showsTheRideDepartureAfterAWalk() {
        val departure = RideDeparture.make(walkThenRide())!!
        assertEquals(Fmt.time(time(8), tz), departure.time)
        assertEquals(departure.time, departure.scheduledTime)
        assertFalse(departure.isLive)
        assertNull(departure.delayMark)
        assertEquals(L10n.f("Departs at %@", Fmt.time(time(8), tz)), departure.spoken)
    }

    @Test fun nothingWithoutAWalkWorthSaying() {
        // A minute across the platform: the route's start is the departure.
        assertNull(RideDeparture.make(walkThenRide(walk = 1)))
        // Starting with the ride (on board, or at the stop).
        assertNull(RideDeparture.make(route(leg("BUS", "A", "B", 0, 10))))
        // Walk only.
        assertNull(RideDeparture.make(route(leg("WALK", "A", "B", 0, 20))))
        // Exactly two minutes counts.
        assertNotNull(RideDeparture.make(walkThenRide(walk = 2)))
    }

    @Test fun twoWalksBeforeTheRideAddUp() {
        // One minute to the corner and one more to the stop: together a walk worth saying.
        val r = route(leg("WALK", "Home", "Corner", 0, 1), leg("WALK", "Corner", "Marienplatz", 1, 2), leg("SUBURBAN", "Marienplatz", "Pasing", 4, 22))
        assertEquals(120, RideDeparture.walkSeconds(r))
        assertEquals(Fmt.time(time(4), tz), RideDeparture.make(r)?.time)
        // A walk after the first ride does not count.
        val later = route(leg("BUS", "A", "B", 0, 10), leg("WALK", "B", "C", 10, 20), leg("BUS", "C", "D", 22, 30))
        assertEquals(0, RideDeparture.walkSeconds(later))
        assertNull(RideDeparture.make(later))
    }

    @Test fun liveDelayShowsTheExpectedTimeAndAMark() {
        val departure = RideDeparture.make(walkThenRide(delay = 3, realTime = true))!!
        assertEquals(Fmt.time(time(11), tz), departure.time)
        assertEquals(Fmt.time(time(8), tz), departure.scheduledTime)
        assertTrue(departure.isLive)
        assertEquals(3, departure.delayMinutes)
        assertEquals("+3", departure.delayMark)
        assertEquals(listOf(L10n.f("Departs at %@", Fmt.time(time(11), tz)), L10n.f("live, %lld minutes late", 3)).joinToString(", "), departure.spoken)
    }

    @Test fun onTimeLiveAndEarlyAreNotLate() {
        val onTime = RideDeparture.make(walkThenRide(realTime = true))!!
        assertTrue(onTime.isLive)
        assertNull(onTime.delayMark)
        assertTrue(onTime.spoken.endsWith(L10n.t("live, on time")))
        val early = RideDeparture.make(walkThenRide(delay = -1, realTime = true))!!
        assertEquals(0, early.delayMinutes)
        assertNull(early.delayMark)
    }

    @Test fun offlineDoesNotClaimLive() {
        val departure = RideDeparture.make(walkThenRide(delay = 3, realTime = true), live = false)!!
        assertFalse(departure.isLive)
        assertEquals(0, departure.delayMinutes)
        assertEquals(L10n.f("Departs at %@", departure.time), departure.spoken)
    }

    @Test fun cancelledRide() {
        val departure = RideDeparture.make(walkThenRide(delay = 3, realTime = true, cancelled = true))!!
        assertTrue(departure.isCancelled)
        assertNull(departure.delayMark)
        assertEquals(listOf(L10n.f("Departs at %@", departure.time), L10n.t("cancelled")).joinToString(", "), departure.spoken)
    }

    @Test fun theTimeIsInTheBoardingStopsZone() {
        // The clock at the stop (Vienna), not the phone's own zone or another one.
        val departure = RideDeparture.make(walkThenRide())!!
        assertEquals(Fmt.time(time(8), "Europe/Vienna"), departure.time)
        assertFalse(departure.time == Fmt.time(time(8), "Europe/London"))
    }
}
