// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.LostTime
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.SavedTrip
import io.github.elija7580.publit.data.TripStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneOffset

/** "Lost time" (Publit#321, iOS LostTimeTests): delays at the destination of the user's own trips, summed on the device. */
class LostTimeTest {
    private val t0: Instant = Instant.parse("2026-12-06T00:00:00Z")
    private fun at(min: Double): Instant = t0.plusSeconds((min * 60).toLong())
    private val a = Place(name = "A", lat = 48.2, lon = 16.37)
    private val b = Place(name = "B", lat = 48.3, lon = 16.5)
    private val c = Place(name = "C", lat = 48.31, lon = 16.5)

    /** A ride from [start] to [end] (minutes), [late] minutes late at both ends, then a 5 min walk. */
    private fun route(line: String = "U6", start: Double, end: Double, late: Double, realTime: Boolean = true): Itinerary {
        val ride = Leg(mode = "SUBWAY", from = a, to = b, startTime = at(start + late), endTime = at(end + late),
            scheduledStartTime = at(start), scheduledEndTime = at(end), realTime = realTime, routeShortName = line, tripId = "$line-1")
        val walk = Leg(mode = "WALK", from = b, to = c, duration = 300, startTime = at(end + late), endTime = at(end + late + 5),
            scheduledStartTime = at(end + late), scheduledEndTime = at(end + late + 5))
        return Itinerary(id = "r-$line-$start", duration = 0, startTime = ride.startTime, endTime = walk.endTime, legs = listOf(ride, walk))
    }

    private fun trip(id: String, it: Itinerary, planned: Instant? = null) =
        SavedTrip(id, it, "A", "C", at(-100.0), plannedArrival = planned)

    private fun entry(id: String, atMin: Double, late: Double, line: String? = "U6") =
        LostTime.Entry(id, "A → B", at(atMin), at(atMin + late), line?.let { LostTime.Ride(mode = "SUBWAY", routeShortName = it) })

    @Test fun underAMinuteIsOnTimeAndEarlyTakesNothingOff() {
        assertEquals(0L, LostTime.lost(at(0.0), at(0.9)))
        assertEquals(60L, LostTime.lost(at(0.0), at(1.0)))
        assertEquals(0L, LostTime.lost(at(0.0), at(-4.0)))
    }

    @Test fun entryComparesTheLastRidesLiveArrivalWithTheTimetable() {
        val it = route(start = 0.0, end = 20.0, late = 7.0)
        assertEquals(at(25.0), LostTime.scheduledArrival(it))
        val e = LostTime.entry(trip("t", it), now = at(60.0))!!
        assertEquals(at(25.0), e.plannedArrival)
        assertEquals(at(32.0), e.actualArrival)
        assertEquals(7 * 60L, e.lostSeconds)
        assertEquals("U6", e.ride?.lineName)
    }

    @Test fun noEntryBeforeArrivalOrWithoutLiveTimes() {
        assertNull(LostTime.entry(trip("t", route(start = 0.0, end = 20.0, late = 7.0)), now = at(10.0)))
        assertNull(LostTime.entry(trip("t", route(start = 0.0, end = 20.0, late = 0.0, realTime = false)), now = at(60.0)))
    }

    /** A missed change: the new connection arrives later than the one planned when saving. */
    @Test fun plannedArrivalFromSavingCountsAMissedChange() {
        val e = LostTime.entry(trip("t", route("S7", start = 30.0, end = 50.0, late = 2.0), planned = at(25.0)), now = at(90.0))!!
        assertEquals((57 - 25) * 60L, e.lostSeconds)
    }

    @Test fun summarySplitsMonthYearAllTimeAndFindsTheWorst() {
        val entries = listOf(
            entry("a", 60.0, 12.0),                       // today
            entry("b", 120.0, 0.5),                       // on time
            entry("c", 180.0, -3.0),                      // early
            entry("d", -60.0 * 24 * 20, 25.0, "13A"),     // 16 Nov: this year, not this month
            entry("e", -60.0 * 24 * 400, 4.0),            // last year
        )
        val s = LostTime.summary(entries, now = at(600.0), zone = ZoneOffset.UTC)
        assertEquals(12 * 60L, s.month)
        assertEquals((12 + 25) * 60L, s.year)
        assertEquals((12 + 25 + 4) * 60L, s.total)
        assertEquals(5, s.trips)
        assertEquals(3, s.delayedTrips)
        assertEquals("d", s.worst?.id)
        assertEquals(listOf("13A", "U6"), s.lines.map { it.line })
        assertEquals(16 * 60L, s.lines.last().lostSeconds)
        assertEquals(2, s.lines.last().delayedTrips)
    }

    @Test fun emptySummary() {
        val s = LostTime.summary(emptyList(), now = at(0.0), zone = ZoneOffset.UTC)
        assertTrue(s.isEmpty)
        assertNull(s.worst)
        assertEquals(0L, s.total)
    }

    @Test fun mergeAddsOnceAndUpdatesALaterRefresh() {
        val first = LostTime.merged(emptyList(), listOf(trip("t", route(start = 0.0, end = 20.0, late = 3.0))), now = at(60.0))!!
        assertEquals(1, first.size)
        assertNull(LostTime.merged(first, listOf(trip("t", route(start = 0.0, end = 20.0, late = 3.0))), now = at(60.0)))
        val later = LostTime.merged(first, listOf(trip("t", route(start = 0.0, end = 20.0, late = 9.0))), now = at(60.0))!!
        assertEquals(listOf(9 * 60L), later.map { it.lostSeconds })
    }

    @Test fun entriesStayWhenThePastTripIsDeletedAndResetClearsThem() {
        val dir = Files.createTempDirectory("lost").toFile()
        val now = Instant.now()
        val start = (now.epochSecond - t0.epochSecond) / 60.0 - 90
        val store = TripStore(dir)
        val saved = store.save(route(start = start, end = start + 20, late = 6.0), "A", "C")
        store.recordLostTime()
        assertEquals(1, store.lostTime.size)
        store.remove(saved.id)
        assertEquals("deleting the trip keeps its lost time", 1, store.lostTime.size)
        assertEquals("kept on disk", 1, TripStore(dir).lostTime.size)
        store.resetLostTime()
        assertTrue(store.lostTime.isEmpty())
    }

    @Test fun savingKeepsTheTimetableArrival() {
        val store = TripStore(Files.createTempDirectory("lost").toFile())
        assertEquals(at(25.0), store.save(route(start = 0.0, end = 20.0, late = 4.0), "A", "C").plannedArrival)
    }
}
