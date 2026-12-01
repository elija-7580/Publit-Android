// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.SmartRouting
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/**
 * The same connection only once in the route list (iOS `SmartRouting.withoutTwins`, build 115;
 * cases from `SmartRoutingTests.testTwinsOnTheSameMainRideKeepTheOneWithFewerChanges`, Publit#280).
 */
class TwinRoutesTest {
    private val t0: Instant = Instant.parse("2026-11-29T18:00:00Z")
    private fun place(name: String) = Place(name = name, lat = 48.2, lon = 16.37)

    /** A leg from minute `start` to minute `end`; `shift` moves it by seconds. */
    private fun leg(mode: String, from: String, to: String, start: Int, end: Int, line: String? = null, shift: Long = 0): Leg =
        Leg(mode = mode, from = place(from), to = place(to), duration = (end - start) * 60,
            startTime = t0.plusSeconds(start * 60L + shift), endTime = t0.plusSeconds(end * 60L + shift),
            scheduledStartTime = t0.plusSeconds(start * 60L + shift), routeShortName = line, tripId = line?.let { "$it-$start" })

    private fun route(id: String, vararg legs: Leg): Itinerary =
        Itinerary(id = id, duration = (legs.last().endTime.epochSecond - legs.first().startTime.epochSecond).toInt(),
            startTime = legs.first().startTime, endTime = legs.last().endTime, transfers = maxOf(0, legs.count { it.isTransit } - 1), legs = legs.toList())

    // Vienna → Bolzano, 29 Nov 2026: one night train, the same times, listed twice with an extra change.
    private val fewer = route("fewer",
        leg("BUS", "Home", "A", 0, 20, "13A"), leg("REGIONAL_RAIL", "A", "B", 30, 600, "NJ 233"), leg("BUS", "B", "C", 610, 700, "110"))
    private val more = route("more",
        leg("BUS", "Home", "A", 0, 20, "13A"), leg("REGIONAL_RAIL", "A", "B", 30, 600, "NJ 233"),
        leg("BUS", "B", "X", 610, 650, "111"), leg("BUS", "X", "C", 655, 700, "112"))

    @Test fun twinsOnTheSameMainRideKeepTheOneWithFewerChanges() {
        assertEquals(listOf("fewer"), SmartRouting.withoutTwins(listOf(more, fewer)).map { it.id })
        assertEquals(listOf("fewer"), SmartRouting.withoutTwins(listOf(fewer, more)).map { it.id })
    }

    @Test fun anotherMainRideIsNotATwin() {
        // The same times, but the long train leaves a minute later: a different train.
        val other = route("other",
            leg("BUS", "Home", "A", 0, 20, "13A"), leg("REGIONAL_RAIL", "A", "B", 31, 600, "NJ 233"),
            leg("BUS", "B", "X", 610, 650, "111"), leg("BUS", "X", "C", 655, 700, "112"))
        assertEquals(2, SmartRouting.withoutTwins(listOf(fewer, other)).size)
        // The same departure on another line is no twin either.
        val otherLine = route("otherLine",
            leg("BUS", "Home", "A", 0, 20, "13A"), leg("REGIONAL_RAIL", "A", "B", 30, 600, "EN 40463"), leg("BUS", "B", "C", 610, 700, "110"))
        assertEquals(2, SmartRouting.withoutTwins(listOf(fewer, otherLine)).size)
    }

    @Test fun sameChangesKeepsTheOneWithLessWalkingThenTheFirst() {
        val longWalk = route("longWalk",
            leg("WALK", "Home", "A", 0, 20), leg("REGIONAL_RAIL", "A", "B", 30, 600, "NJ 233"), leg("BUS", "B", "C", 610, 700, "110"))
        val shortWalk = route("shortWalk",
            leg("WALK", "Home", "A", 10, 20), leg("REGIONAL_RAIL", "A", "B", 30, 600, "NJ 233"), leg("BUS", "B", "C", 610, 700, "110"))
        // 10 minutes apart at the start: not twins.
        assertEquals(2, SmartRouting.withoutTwins(listOf(longWalk, shortWalk)).size)
        val nearlyAsLong = route("nearlyAsLong",
            leg("WALK", "Home", "A", 0, 19), leg("REGIONAL_RAIL", "A", "B", 30, 600, "NJ 233"), leg("BUS", "B", "C", 610, 700, "110"))
        assertEquals(listOf("nearlyAsLong"), SmartRouting.withoutTwins(listOf(longWalk, nearlyAsLong)).map { it.id })
        // Equal in changes and walking: the first one stays.
        val copy = longWalk.copy(id = "copy")
        assertEquals(listOf("longWalk"), SmartRouting.withoutTwins(listOf(longWalk, copy)).map { it.id })
    }

    @Test fun timesMoreThanAMinuteApartAreNotTwins() {
        val later = route("later",
            leg("BUS", "Home", "A", 2, 20, "13A"), leg("REGIONAL_RAIL", "A", "B", 30, 600, "NJ 233"),
            leg("BUS", "B", "X", 610, 650, "111"), leg("BUS", "X", "C", 655, 700, "112"))
        assertEquals(2, SmartRouting.withoutTwins(listOf(fewer, later)).size)
    }

    @Test fun walkingOnlyACancelledTwinAndASingleRouteStay() {
        val walk = route("walk", leg("WALK", "Home", "C", 0, 700))
        assertEquals(listOf("walk", "fewer"), SmartRouting.withoutTwins(listOf(walk, fewer)).map { it.id })
        assertEquals(listOf("more"), SmartRouting.withoutTwins(listOf(more)).map { it.id })
        // A cancelled route never pushes its twin out.
        val cancelled = fewer.copy(id = "cancelled", legs = fewer.legs.map { if (it.mode == "REGIONAL_RAIL") it.copy(cancelled = true) else it })
        assertEquals(listOf("more"), SmartRouting.withoutTwins(listOf(more, cancelled)).filter { !it.isCancelled }.map { it.id })
    }

    @Test fun prunedDropsATwinThatLeavesHalfAMinuteLater() {
        // Leaving 30 s later, `more` is not beaten on everything by `fewer`; as a twin it still goes.
        val moreLater = route("moreLater",
            leg("BUS", "Home", "A", 0, 20, "13A", shift = 30), leg("REGIONAL_RAIL", "A", "B", 30, 600, "NJ 233"),
            leg("BUS", "B", "X", 610, 650, "111"), leg("BUS", "X", "C", 655, 700, "112"))
        assertEquals(listOf("fewer"), SmartRouting.pruned(listOf(fewer, moreLater)).map { it.id })
    }
}
