// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.RouteLineFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** "Only routes with this line" (wish #48, Publit#323; iOS RouteLineFilterTests). */
class RouteLineFilterTest {
    private val t0: Instant = Instant.parse("2026-12-06T09:00:00Z")
    private val p = Place(name = "P", lat = 48.0, lon = 16.0)
    private fun leg(mode: String, short: String? = null, display: String? = null) =
        Leg(mode = mode, from = p, to = p, startTime = t0, endTime = t0.plusSeconds(600), routeShortName = short, displayName = display)
    private fun route(vararg legs: Leg) = Itinerary(id = "r", duration = 600, startTime = t0, endTime = t0.plusSeconds(600), legs = legs.toList())

    private fun match(line: String, short: String? = null, display: String? = null, tripShort: String? = null,
                      mode: String = "BUS", routeId: String? = null) =
        RouteLineFilter.matches(RouteLineFilter.names(short, display, tripShort, mode, routeId), line)

    @Test fun normalisedIgnoresCaseSpacesAndDashes() {
        assertEquals("U3", RouteLineFilter.normalized("u3"))
        assertEquals("U3", RouteLineFilter.normalized(" U 3 "))
        assertEquals("U3", RouteLineFilter.normalized("U-3"))
        assertNull(RouteLineFilter.normalized("  "))
        assertNull(RouteLineFilter.normalized(null))
    }

    @Test fun genericWordBeforeANumberIsDropped() {
        assertEquals("4", RouteLineFilter.normalized("Bus 4"))
        assertEquals("11", RouteLineFilter.normalized("STR 11"))
        assertEquals("13A", RouteLineFilter.normalized("Linie 13A"))
        assertEquals("STRAND", RouteLineFilter.normalized("Strand"))
    }

    @Test fun sameLineMatchesWhateverTheFeedCallsIt() {
        assertTrue(match("4", short = "4"))
        assertTrue(match("4", display = "Bus 4"))
        assertTrue(match("u3", short = "U3", mode = "SUBWAY"))
        assertTrue(match("S45", short = "S 45", mode = "SUBURBAN"))
        assertTrue(match("3bis", short = "3B", mode = "SUBWAY"))
        assertTrue(match("REX 3", short = "REX 2248", mode = "REGIONAL_RAIL", routeId = "at-Railway-Current-Reference-Data-2026_2-RX3-W-j26-1"))
    }

    @Test fun otherLinesDoNotMatch() {
        assertFalse(match("4", short = "14"))
        assertFalse(match("3", short = "U3", mode = "SUBWAY"))
        assertFalse(match("S4", short = "S45", mode = "SUBURBAN"))
        assertFalse(match("U3"))
    }

    @Test fun routesAreFilteredByAnyRideOnTheWay() {
        val u4 = route(leg("WALK"), leg("REGIONAL_RAIL", "REX 2875"), leg("SUBWAY", "U4"))
        val u1 = route(leg("SUBWAY", "U1"))
        val walk = route(leg("WALK"))
        val all = listOf(u4, u1, walk)
        assertEquals(listOf(u4), RouteLineFilter.filter(all, "u4"))
        assertEquals(listOf(u1), RouteLineFilter.filter(all, "U 1"))
        assertTrue(RouteLineFilter.filter(all, "U6").isEmpty())
        assertEquals(all, RouteLineFilter.filter(all, null))
        assertEquals(all, RouteLineFilter.filter(all, " "))
        // A walk never rides a line, whatever it is called.
        assertFalse(RouteLineFilter.matches(leg("WALK", "U4"), "U4"))
    }

    @Test fun pagingIsBounded() {
        assertTrue(RouteLineFilter.needsMore(0, 0, true))
        assertFalse(RouteLineFilter.needsMore(0, RouteLineFilter.EXTRA_PAGES, true))
        assertFalse(RouteLineFilter.needsMore(RouteLineFilter.WANTED, 0, true))
        assertFalse(RouteLineFilter.needsMore(0, 0, false))
    }

    @Test fun cleanedText() {
        assertEquals("U3", RouteLineFilter.cleaned("  U3 "))
        assertNull(RouteLineFilter.cleaned("   "))
        assertEquals(RouteLineFilter.MAX_LENGTH, RouteLineFilter.cleaned("9".repeat(40))?.length)
    }
}
