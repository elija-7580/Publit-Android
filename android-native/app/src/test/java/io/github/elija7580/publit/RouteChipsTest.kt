// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit

import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.RouteChips
import io.github.elija7580.publit.data.RouteChips.Piece
import io.github.elija7580.publit.data.RouteTimeStrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The route list's rides as chips and the thin time strip (iOS RouteStrip, build 115; Publit#245). */
class RouteChipsTest {
    private val t0: Instant = Instant.parse("2026-11-29T09:00:00Z")
    private val p = Place(name = "P", lat = 48.0, lon = 16.0)
    private fun leg(mode: String, startMin: Int, endMin: Int) = Leg(mode = mode, from = p, to = p, duration = (endMin - startMin) * 60,
        startTime = t0.plusSeconds(startMin * 60L), endTime = t0.plusSeconds(endMin * 60L))
    private fun route(vararg legs: Leg) = Itinerary(id = "r", duration = (legs.last().endTime.epochSecond - legs.first().startTime.epochSecond).toInt(),
        startTime = legs.first().startTime, endTime = legs.last().endTime, legs = legs.toList())

    // Vienna → Bolzano: a short bus, a long train, a walk, a coach.
    private val trip = route(leg("WALK", 0, 4), leg("BUS", 4, 10), leg("WALK", 10, 12), leg("REGIONAL_RAIL", 15, 200),
        leg("WALK", 200, 208), leg("COACH", 215, 400))

    @Test fun firstEveryRideWithItsNameAndTheLongerWalks() {
        val first = RouteChips.variants(trip).first()
        assertEquals(listOf(Piece.Ride(1, false), Piece.Ride(3, false), Piece.Walk(8), Piece.Ride(5, false)), first.pieces)
        assertEquals(0, first.more)
    }

    @Test fun thenWithoutWalksThenShortRidesAsSymbols() {
        val v = RouteChips.variants(trip)
        assertEquals(listOf(Piece.Ride(1, false), Piece.Ride(3, false), Piece.Ride(5, false)), v[1].pieces)
        assertEquals(listOf(Piece.Ride(1, true), Piece.Ride(3, false), Piece.Ride(5, false)), v[2].pieces)
    }

    @Test fun lastTheRestIsCounted() {
        val v = RouteChips.variants(trip)
        assertEquals(RouteChips.Row(listOf(Piece.Ride(1, true), Piece.Ride(3, false)), more = 1), v[3])
        assertEquals(RouteChips.Row(listOf(Piece.Ride(1, true)), more = 2), v.last())
        // Never a variant without any ride, never the same one twice.
        assertTrue(v.all { r -> r.pieces.any { it is Piece.Ride } })
        assertEquals(v.size, v.distinct().size)
    }

    @Test fun walkingOnlyHasNoChips() {
        assertTrue(RouteChips.variants(route(leg("WALK", 0, 30))).isEmpty())
    }

    @Test fun oneRideIsOneChip() {
        val v = RouteChips.variants(route(leg("SUBWAY", 0, 6)))
        assertEquals(listOf(Piece.Ride(0, false)), v.first().pieces)
        assertEquals(listOf(Piece.Ride(0, true)), v.last().pieces)
    }

    @Test fun timeStripUsesTheRoutesOwnSpan() {
        val r = route(leg("WALK", 0, 10), leg("BUS", 20, 21), leg("RAIL", 30, 100))
        val b = RouteTimeStrip.blocks(r)
        assertEquals(0f, b[0].start, 1e-4f); assertEquals(0.1f, b[0].end, 1e-4f)
        // A 1 min bus keeps a visible minimum width.
        assertEquals(0.2f, b[1].start, 1e-4f); assertEquals(0.2f + RouteTimeStrip.MIN_RIDE_FRACTION, b[1].end, 1e-4f)
        assertEquals(1f, b[2].end, 1e-4f)
        assertTrue(b.all { it.start in 0f..1f && it.end in it.start..1f })
    }
}
