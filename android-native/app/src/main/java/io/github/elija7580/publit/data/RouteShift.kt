// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import java.time.Instant

/**
 * The same connection at another time (wish #45, RouteShift.swift on iOS): a route, often built leg by leg,
 * keeps its lines and its places to change, and only moves to an earlier or later departure. Each ride is
 * searched on its own, from where the one before it arrives, and only the same line counts.
 */
object RouteShift {
    enum class Direction { EARLIER, LATER }

    /** One search: from, to, time, arrive by. Returns the routes found (the app asks the server). */
    fun interface Search {
        suspend fun find(from: Place, to: Place, time: Instant, arriveBy: Boolean): List<Itinerary>
    }

    /** Moving works for routes of rides and walks: a bike, car or rental part has no "same ride". */
    fun canShift(route: Itinerary): Boolean =
        route.transitLegs.isNotEmpty() && route.legs.all { it.isTransit || it.mode == "WALK" }

    /** The same ride: same mode and line, boarded and left at the same stops. */
    fun sameRide(a: Leg, b: Leg): Boolean {
        if (a.mode != b.mode) return false
        val x = a.routeId
        val y = b.routeId
        val sameName = TransitLabels.identity(a.lineName) == TransitLabels.identity(b.lineName)
        val line = if (!x.isNullOrEmpty() && !y.isNullOrEmpty()) x == y || sameName else sameName
        return line && RouteBuilder.samePlace(a.from, b.from) && RouteBuilder.samePlace(a.to, b.to)
    }

    /** The found routes that ride only `ride`'s line between its stops, earliest departure first. */
    fun matches(found: List<Itinerary>, ride: Leg): List<Itinerary> =
        found.filter { way -> way.transitLegs.size == 1 && sameRide(way.transitLegs[0], ride) }
            .sortedWith(compareBy<Itinerary>({ it.transitLegs[0].startTime }, { it.endTime }))

    data class Section(val from: Place, val to: Place, val ride: Leg)

    /**
     * The pieces to search: one per ride, from where the ride before arrives (the start for the first)
     * to where this ride is left (the destination for the last).
     */
    fun sections(route: Itinerary): List<Section> {
        val rides = route.transitLegs
        val start = route.legs.firstOrNull()?.from ?: return emptyList()
        val end = route.legs.last().to
        return rides.mapIndexed { i, ride ->
            Section(if (i == 0) start else rides[i - 1].to, if (i == rides.size - 1) end else ride.to, ride)
        }
    }

    /** The route one departure earlier or later, or null when the same lines cannot be found then. */
    suspend fun shift(route: Itinerary, direction: Direction, search: Search): Itinerary? {
        if (!canShift(route)) return null
        val parts = sections(route)
        val first = parts.firstOrNull() ?: return null
        val found = mutableListOf<Itinerary>()
        // The first ride sets the new time: the next one after it, or the last one before it.
        when (direction) {
            Direction.LATER -> {
                var time = route.startTime.plusSeconds(60)
                for (attempt in 0 until 3) {
                    val list = matches(search.find(first.from, first.to, time, false), first.ride)
                    val next = list.firstOrNull { it.transitLegs[0].startTime.isAfter(first.ride.startTime) }
                    if (next != null) { found += next; break }
                    // The line was not among the routes found: look a little later.
                    val last = list.lastOrNull()?.startTime
                    time = if (last == null || !last.isAfter(time)) time.plusSeconds(20 * 60) else last.plusSeconds(60)
                }
            }
            Direction.EARLIER -> {
                val sectionEnd = if (parts.size == 1) route.endTime else first.ride.endTime
                var time = sectionEnd.minusSeconds(60)
                for (attempt in 0 until 3) {
                    val list = matches(search.find(first.from, first.to, time, true), first.ride)
                    val previous = list.lastOrNull { it.transitLegs[0].startTime.isBefore(first.ride.startTime) }
                    if (previous != null) { found += previous; break }
                    time = time.minusSeconds(20 * 60)
                }
            }
        }
        var arrival = found.firstOrNull()?.endTime ?: return null
        // Each further ride: the first one of the same line that can still be reached.
        for (part in parts.drop(1)) {
            val next = matches(search.find(part.from, part.to, arrival, false), part.ride)
                .firstOrNull { !it.startTime.isBefore(arrival) } ?: return null
            found += next
            arrival = next.endTime
        }
        return SectionPlan.chain(found)
    }

    /** The search the app uses: direct rides only, no bike or car comparison, from the stop itself. */
    fun search(client: TransitousClient, options: RouteOptions = RouteOptions()) = Search { from, to, time, arriveBy ->
        client.plan(from.coordinate, to.coordinate, time, arriveBy, options.maxWalkMinutes * 60,
            options = options.copy(maxTransfers = 0, compareStreetModes = false), fromStop = from.stopId).itineraries
    }
}
