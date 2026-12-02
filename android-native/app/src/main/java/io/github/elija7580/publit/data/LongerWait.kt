// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.L10n
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.Instant

/**
 * Earlier departures the router leaves out because they only wait longer at a change for the same connection
 * (LongerWait.swift on iOS, build 132). The router lists a route only when no other one leaves later and arrives
 * as early, so with a tram every 10 min to a train every 20 min every other tram is missing. Someone leaving the
 * house still wants to know that one goes (beta feedback 2 Dec 2026). For a route with a change, the ways to that
 * change arriving no later than the route does are planned (one search per change) and joined to the rest.
 */
object LongerWait {
    /** How far before the route an earlier way may leave. */
    const val LOOKBACK_SECONDS = 30 * 60L
    /** Searches per list, side by side. */
    const val MAX_SEARCHES = 4
    /** Earlier departures per connection, the latest ones. */
    const val PER_CONNECTION = 2
    /** A longer wait than this at the change is no way to go. */
    const val MAX_WAIT_SECONDS = 20 * 60L

    data class Mark(val minutes: Int, val stopName: String) {
        val text: String get() = L10n.f("Longer wait: %lld min at %@", minutes, stopName)
    }

    /** A route with a change: the ride after the first change, and when the route itself gets to its platform. */
    data class Anchor(val route: Itinerary, val outgoingIndex: Int) {
        val outgoing: Leg get() = route.legs[outgoingIndex]
        val readyAt: Instant get() = route.legs[outgoingIndex - 1].endTime
        val key: String get() = "${outgoing.tripId ?: outgoing.lineName}|${outgoing.from.stopId ?: outgoing.from.name}|${(outgoing.scheduledStartTime ?: outgoing.startTime).epochSecond}"
    }

    /** The routes worth a search: with at least one change, leaving after [earliest], one per connection. */
    fun anchors(list: List<Itinerary>, earliest: Instant): List<Anchor> {
        val seen = HashSet<String>()
        return list.mapNotNull { it ->
            if (it.isDirect || it.isCancelled || !it.startTime.isAfter(earliest)) return@mapNotNull null
            val rides = it.legs.indices.filter { i -> it.legs[i].isTransit }
            if (rides.size < 2 || rides[1] <= 0) return@mapNotNull null
            Anchor(it, rides[1]).takeIf { a -> seen.add(a.key) }
        }
    }

    /** The same line from the same stop: by route id (or name without one) and stop id (or name). */
    fun sameLine(a: Leg, b: Leg): Boolean {
        val line = if (a.routeId != null && b.routeId != null) a.routeId == b.routeId else a.lineName == b.lineName
        val stop = if (a.from.stopId != null && b.from.stopId != null) a.from.stopId == b.from.stopId else a.from.name == b.from.name
        return line && stop
    }

    /**
     * Out of the ways found to the connection: the routes that take one and go on as the anchor's route does. Only an
     * earlier run of the route's own first line from the same stop, leaving earlier than the route (not before
     * [earliest], at most [LOOKBACK_SECONDS] earlier), waiting at most [MAX_WAIT_SECONDS], and that no listed route
     * beats (leaves no earlier, arrives sooner). The latest [PER_CONNECTION], in time order.
     */
    fun routes(ways: List<Itinerary>, anchor: Anchor, listed: List<Itinerary>, earliest: Instant): List<Itinerary> {
        val route = anchor.route
        val first = route.transitLegs.firstOrNull() ?: return emptyList()
        val known = listed.map { it.routeKey }.toHashSet()
        val starts = HashSet<Instant>()
        return ways.mapNotNull { way ->
            val rides = way.transitLegs
            if (way.isDirect || way.endTime.isAfter(anchor.readyAt) || rides.size != 1) return@mapNotNull null
            val ride = rides[0]
            if (first.tripId != null && ride.tripId == first.tripId) return@mapNotNull null
            if (!sameLine(ride, first)) return@mapNotNull null
            if (anchor.outgoing.startTime.epochSecond - way.endTime.epochSecond > MAX_WAIT_SECONDS) return@mapNotNull null
            val joined = RouteBuilder.lead(way, route, anchor.outgoingIndex) ?: return@mapNotNull null
            val s = joined.startTime
            if (!s.isBefore(route.startTime) || s.isBefore(earliest) || s.isBefore(route.startTime.minusSeconds(LOOKBACK_SECONDS))) return@mapNotNull null
            if (listed.any { l -> l.routeKey != route.routeKey && !l.isDirect && !l.isCancelled && !l.startTime.isBefore(s) && l.endTime.isBefore(joined.endTime) }) return@mapNotNull null
            if (!known.add(joined.routeKey) || !starts.add(s)) return@mapNotNull null
            joined
        }.sortedBy { it.startTime }.takeLast(PER_CONNECTION)
    }

    /** The wait at the change the route was joined at: from arriving there to the connection. */
    fun mark(joined: Itinerary, outgoing: Leg): Mark? {
        val sched = outgoing.scheduledStartTime ?: outgoing.startTime
        val i = joined.legs.indexOfFirst { it.isTransit && it.tripId == outgoing.tripId && (it.scheduledStartTime ?: it.startTime) == sched }
        if (i <= 0) return null
        val wait = joined.legs[i].startTime.epochSecond - joined.legs[i - 1].endTime.epochSecond
        if (wait < 60) return null
        return Mark(Math.round(wait / 60.0).toInt(), outgoing.from.name)
    }

    /** Searches the ways for up to [MAX_SEARCHES] changes side by side; [plan] plans from the start to a stop, arriving by a time. */
    suspend fun search(list: List<Itinerary>, earliest: Instant, plan: suspend (Leg, Instant) -> List<Itinerary>): List<Pair<Itinerary, Mark>> {
        val targets = anchors(list, earliest).take(MAX_SEARCHES)
        if (targets.isEmpty()) return emptyList()
        val found = coroutineScope {
            targets.map { a -> async {
                val ways = runCatching { plan(a.outgoing, a.readyAt) }.getOrDefault(emptyList())
                routes(ways, a, list, earliest).mapNotNull { r -> mark(r, a.outgoing)?.let { m -> r to m } }
            } }.awaitAll().flatten()
        }
        val seen = HashSet<String>()
        return found.filter { seen.add(it.first.routeKey) }.sortedBy { it.first.startTime }
    }
}
