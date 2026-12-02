// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.LineColors
import io.github.elija7580.publit.data.ModeGroup
import io.github.elija7580.publit.data.ModeStyle
import io.github.elija7580.publit.data.NearbyPrefs
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.RouteShift
import io.github.elija7580.publit.data.RouteStyled
import io.github.elija7580.publit.data.StopGroup
import io.github.elija7580.publit.data.StopTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Same cases as iOS WishBoardTests (build 132): the same connection at another time (#45), train colours by
 * kind (#40), hidden stops (#38) and kinds of transport shown less (#39). Stops on a line, 0.01° apart.
 */
class WishBoardTest {
    private val t0 = Instant.ofEpochSecond(1_791_360_000)
    private fun time(m: Int) = t0.plusSeconds(m * 60L)
    private fun place(n: Int) = Place(name = "S$n", stopId = "s$n", lat = 48 + n * 0.01, lon = 16.0)
    private fun leg(mode: String, from: Int, to: Int, start: Int, end: Int, line: String? = null) =
        Leg(mode = mode, from = place(from), to = place(to), duration = (end - start) * 60, startTime = time(start), endTime = time(end),
            scheduledStartTime = time(start), scheduledEndTime = time(end), realTime = false,
            tripId = if (mode == "WALK") null else "${line ?: mode}-$start", routeShortName = if (mode == "WALK") null else line ?: mode)
    private fun route(id: String, legs: List<Leg>) =
        Itinerary(id = id, duration = (legs.last().endTime.epochSecond - legs.first().startTime.epochSecond).toInt(),
            startTime = legs.first().startTime, endTime = legs.last().endTime, transfers = maxOf(0, legs.count { it.isTransit } - 1), legs = legs)

    /** Walk to S1, bus 7 to S2, tram 2 to S3, walk to S4. */
    private val built = route("A", listOf(leg("WALK", 0, 1, 0, 5), leg("BUS", 1, 2, 6, 16, "7"),
        leg("TRAM", 2, 3, 20, 30, "2"), leg("WALK", 3, 4, 30, 34)))

    /** Bus 7 leaves S1 every 10 minutes (…, -4, 6, 16, 26 …), tram 2 leaves S2 every 15 (5, 20, 35 …).
     *  Each answer also holds a faster other line, which must never be taken. */
    private val timetable = RouteShift.Search { from, _, at, arriveBy ->
        fun make(a: Int, b: Int, start: Int, mode: String, line: String): Itinerary {
            val legs = mutableListOf<Leg>()
            if (a == 0) legs += leg("WALK", 0, 1, start - 6, start - 1)
            legs += leg(mode, if (a == 0) 1 else a, if (b == 4) 3 else b, start, start + 10, line)
            if (b == 4) legs += leg("WALK", 3, 4, start + 10, start + 14)
            return route("$line@$start", legs)
        }
        val minute = ((at.epochSecond - t0.epochSecond) / 60).toInt()
        val bus = from.name == "S0"
        val starts = if (bus) (-44..96 step 10).toList() else (-40..95 step 15).toList()
        val a = if (bus) 0 else 2
        val b = if (bus) 2 else 4
        val usable = if (arriveBy) starts.filter { it + 10 + (if (b == 4) 4 else 0) <= minute }.takeLast(3)
            else starts.filter { it - (if (a == 0) 6 else 0) >= minute }.take(3)
        val list = usable.map { make(a, b, it, if (bus) "BUS" else "TRAM", if (bus) "7" else "2") }.toMutableList()
        usable.firstOrNull()?.let { list.add(0, make(a, b, it + 1, "BUS", "X")) }
        list
    }

    @Test fun sameConnectionOneDepartureLaterKeepsTheLines() = runBlocking {
        val moved = RouteShift.shift(built, RouteShift.Direction.LATER, timetable)!!
        val rides = moved.transitLegs
        assertEquals(listOf("7", "2"), rides.map { it.lineName })
        assertEquals(time(16), rides[0].startTime)
        // The bus arrives at 26: the tram at 35 is the first one it still reaches.
        assertEquals(time(35), rides[1].startTime)
        assertEquals(time(49), moved.endTime)
        assertTrue(moved.id.startsWith("built|"))
    }

    @Test fun sameConnectionOneDepartureEarlier() = runBlocking {
        val moved = RouteShift.shift(built, RouteShift.Direction.EARLIER, timetable)!!
        val rides = moved.transitLegs
        assertEquals(listOf("7", "2"), rides.map { it.lineName })
        assertEquals(time(-4), rides[0].startTime)
        assertEquals(time(20), rides[1].startTime)
    }

    @Test fun onlyRidesAndWalksCanMove() {
        assertTrue(RouteShift.canShift(built))
        assertFalse(RouteShift.canShift(route("B", listOf(leg("BIKE", 0, 1, 0, 5), leg("BUS", 1, 2, 6, 16, "7")))))
        assertFalse(RouteShift.canShift(route("C", listOf(leg("WALK", 0, 1, 0, 5)))))
    }

    @Test fun noSuchLineGivesNothing() = runBlocking {
        assertNull(RouteShift.shift(built, RouteShift.Direction.LATER) { _, _, _, _ -> emptyList() })
    }

    // Train colours (#40)

    private data class Train(override val mode: String = "REGIONAL_RAIL", override val routeColor: String? = null,
                             override val routeTextColor: String? = null, override val routeShortName: String? = null,
                             override val displayName: String? = null) : RouteStyled

    @Test fun dutchSprinterAndIntercityGetDifferentColours() {
        val sprinter = Train(routeShortName = "Sprinter", displayName = "Sprinter")
        val intercity = Train(routeShortName = "Intercity", displayName = "Intercity")
        assertEquals(ModeStyle.RailTier.REGIONAL, ModeStyle.railTier(sprinter))
        assertEquals(ModeStyle.RailTier.INTERCITY, ModeStyle.railTier(intercity))
        assertNotEquals(sprinter.lineColors.background, intercity.lineColors.background)
        assertEquals(ModeStyle.RailTier.HIGH_SPEED, ModeStyle.railTier(Train(mode = "LONG_DISTANCE", routeShortName = "ICE 615")))
        assertEquals(ModeStyle.RailTier.INTERCITY, ModeStyle.railTier(Train(routeShortName = "IC 3037")))
        assertEquals(ModeStyle.RailTier.NIGHT, ModeStyle.railTier(Train(mode = "NIGHT_RAIL", routeShortName = "NJ 40466")))
        assertNull(ModeStyle.railTier(Train(mode = "SUBURBAN", routeShortName = "S3")))
        assertNull(ModeStyle.railTier(Train(mode = "BUS", routeShortName = "IC")))
    }

    @Test fun noTrainIsTheOrangeOfADelay() {
        for (train in listOf(Train(routeShortName = "Sprinter"), Train(routeShortName = "Intercity"), Train(routeShortName = "RE 5"),
            Train(mode = "LONG_DISTANCE", routeShortName = "123"))) {
            val hex = train.lineColors.background
            assertNotEquals("D0571B", hex.uppercase())
            assertTrue(LineColors.contrast(LineColors.RGB.parse(hex)!!, LineColors.RGB(1.0, 1.0, 1.0)) >= 4.5)
        }
    }

    @Test fun anOperatorColourStillWins() {
        assertEquals("FFC917", Train(routeColor = "FFC917", routeShortName = "Intercity").lineColors.background.uppercase())
    }

    // Nearby: hidden stops (#38) and kinds shown less (#39)

    private fun group(id: String, name: String, lat: Double, modes: List<String>): StopGroup {
        val times = modes.mapIndexed { i, mode ->
            StopTime(place = Place(name = name, stopId = id, lat = lat, lon = 16.0, departure = time(i + 1)), mode = mode,
                headsign = "X", routeShortName = "$i", tripId = "t$i")
        }
        return StopGroup(id, name, LatLon(lat, 16.0), listOf(id), times, null)
    }

    @Test fun hiddenStopsLeaveNearbyAndComeBack() {
        val a = group("a", "Hauptplatz", 48.0, listOf("BUS"))
        val b = group("b", "Bahnhof", 48.01, listOf("REGIONAL_RAIL"))
        var raw = NearbyPrefs.adding(a, null)
        raw = NearbyPrefs.adding(a, raw) // twice is once
        assertEquals(1, NearbyPrefs.hidden(raw).size)
        assertEquals(listOf("b"), NearbyPrefs.visible(listOf(a, b), NearbyPrefs.hidden(raw)).map { it.id })
        // The same stop in another load: other group ID, same stop ID.
        val again = StopGroup("parent", "Hauptplatz", a.coordinate, listOf("a"), a.departures, null)
        assertTrue(NearbyPrefs.visible(listOf(again), NearbyPrefs.hidden(raw)).isEmpty())
        raw = NearbyPrefs.removing("a", raw)
        assertEquals(2, NearbyPrefs.visible(listOf(a, b), NearbyPrefs.hidden(raw)).size)
        // Stored like iOS: a JSON list under the same key.
        assertTrue(NearbyPrefs.encode(NearbyPrefs.hidden(NearbyPrefs.adding(a, null))).contains("\"stopIds\":[\"a\"]"))
    }

    @Test fun busStopsFoldBelowButMixedStopsStay() {
        val bus = group("a", "Hauptplatz", 48.0, listOf("BUS", "BUS"))
        val rail = group("b", "Stadtbahn", 48.01, listOf("TRAM"))
        val mixed = group("c", "Bahnhof", 48.02, listOf("BUS", "REGIONAL_RAIL"))
        val less = NearbyPrefs.less(NearbyPrefs.encodeLess(setOf(ModeGroup.BUS)))
        assertEquals("bus", NearbyPrefs.encodeLess(less))
        val (main, folded) = NearbyPrefs.split(listOf(bus, rail, mixed), less)
        assertEquals(listOf("b", "c"), main.map { it.id })
        assertEquals(listOf("a"), folded.map { it.id })
        // Only buses around: nothing folded, the board is not empty.
        assertEquals(listOf("a"), NearbyPrefs.split(listOf(bus), less).first.map { it.id })
        assertEquals(0, NearbyPrefs.split(listOf(bus, rail), emptySet()).second.size)
    }
}
