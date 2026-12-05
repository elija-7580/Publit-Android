// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon

/**
 * A station the routes must pass through (wish #35 "Via", iOS PlanVia), and how long to stay there at least.
 * 0 minutes: riding through it counts (a train that stops there and goes on). Sent as `via` and `viaMinimumStay`.
 */
data class PlanVia(val name: String, val stopId: String, val stayMinutes: Int = 0, val lat: Double? = null, val lon: Double? = null) {
    /** Where the stop is, when known (for "Plan each part separately"). */
    val point: LatLon? get() = if (lat != null && lon != null) LatLon(lat, lon) else null

    /** Where a route passes this stop (iOS PlanVia.passage): a stop of one of its rides (getting on, off or riding
     *  through) or the end of a walk, matched by stop ID (or its station) and else by name; null when it does not. */
    fun passage(it: Itinerary): Place? {
        val wanted = StopGrouping.normalizedName(name)
        fun matches(p: Place): Boolean =
            p.stopId == stopId || p.parentId == stopId || (wanted.isNotEmpty() && StopGrouping.normalizedName(p.name) == wanted)
        for (leg in it.legs) {
            if (matches(leg.from)) return leg.from
            leg.intermediateStops.orEmpty().firstOrNull { p -> matches(p) }?.let { p -> return p }
            if (matches(leg.to)) return leg.to
        }
        return null
    }

    /** When a route is here (iOS PlanVia.window): arriving the first time and leaving with the last ride from it,
     *  so a stay shows as "11:15 – 11:47"; null when the route does not pass it. */
    data class Window(val place: Place, val arrival: java.time.Instant?, val departure: java.time.Instant?)

    fun window(it: Itinerary): Window? {
        val wanted = StopGrouping.normalizedName(name)
        fun matches(p: Place): Boolean =
            p.stopId == stopId || p.parentId == stopId || (wanted.isNotEmpty() && StopGrouping.normalizedName(p.name) == wanted)
        var first: Place? = null
        var arrival: java.time.Instant? = null
        var departure: java.time.Instant? = null
        for (leg in it.legs) {
            if (matches(leg.from)) {
                if (first == null) first = leg.from
                departure = leg.from.departure ?: leg.startTime
            }
            leg.intermediateStops.orEmpty().firstOrNull { p -> matches(p) }?.let { hit ->
                if (first == null) first = hit
                if (arrival == null) arrival = hit.arrival
                departure = hit.departure ?: hit.arrival
            }
            if (matches(leg.to)) {
                if (first == null) first = leg.to
                if (arrival == null) arrival = leg.to.arrival ?: leg.endTime
            }
        }
        return first?.let { Window(it, arrival, departure) }
    }

    companion object {
        /** "11:15", or "11:15 – 11:47" with a stay of a minute or more (iOS PlanVia.times). */
        fun times(w: Window): String? {
            val a = w.arrival
            val d = w.departure
            return when {
                a != null && d != null && d.epochSecond - a.epochSecond >= 60 -> Fmt.time(a, w.place.tz) + " – " + Fmt.time(d, w.place.tz)
                a != null -> Fmt.time(a, w.place.tz)
                d != null -> Fmt.time(d, w.place.tz)
                else -> null
            }
        }

        /** Each stop in between a route passes with its time, for the route row (iOS PlanVia.timedLine):
         *  "St. Pölten Hbf 10:02 · Linz Hbf 11:15 – 11:47"; null when it passes none. */
        fun timedLine(vias: List<PlanVia>, it: Itinerary): String? {
            val parts = vias.mapNotNull { v -> v.window(it)?.let { w -> listOfNotNull(v.name, times(w)).joinToString(" ") } }
            return if (parts.isEmpty()) null else parts.joinToString(" · ")
        }

        /** MOTIS `/plan` takes at most two via stops (iOS PlanStops.maxVias). */
        const val MAX = 2

        val stayChoices = listOf(0, 5, 10, 15, 30, 60, 120, 180)

        /** The query items for the stops in between, in order: comma-separated `via` and `viaMinimumStay` (MOTIS `explode: false`). */
        fun query(vias: List<PlanVia>): List<Pair<String, String>> {
            val list = vias.take(MAX)
            if (list.isEmpty()) return emptyList()
            return listOf("via" to list.joinToString(",") { it.stopId },
                "viaMinimumStay" to list.joinToString(",") { it.stayMinutes.coerceAtLeast(0).toString() })
        }

        /** "Via Linz Hbf" or "Via Linz Hbf, Wels Hbf" for a route row: the stops in between it passes, in order. */
        fun line(vias: List<PlanVia>, it: Itinerary): String? {
            val names = vias.filter { v -> v.passage(it) != null }.map { v -> v.name }
            return if (names.isEmpty()) null else L10n.f("Via %@", names.joinToString(", "))
        }

        /** A stop after the others: the same station once, at most [MAX]. */
        fun added(vias: List<PlanVia>, via: PlanVia): List<PlanVia> =
            if (vias.size >= MAX || vias.any { it.stopId == via.stopId }) vias else vias + via

        /** Another place at [index], keeping its stay (not a station that is already in the list). */
        fun replaced(vias: List<PlanVia>, index: Int, via: PlanVia): List<PlanVia> {
            if (index !in vias.indices) return added(vias, via)
            if (vias.withIndex().any { (i, v) -> i != index && v.stopId == via.stopId }) return vias
            return vias.toMutableList().also { it[index] = via.copy(stayMinutes = vias[index].stayMinutes) }
        }

        /** One place earlier (-1) or later (+1); nothing at either end. */
        fun moved(vias: List<PlanVia>, index: Int, step: Int): List<PlanVia> {
            val target = index + step
            if (index !in vias.indices || target !in vias.indices) return vias
            return vias.toMutableList().also { val t = it[index]; it[index] = it[target]; it[target] = t }
        }

        /** "Ride through", "Stay at least 15 min", "Stay at least 2 h". */
        fun stayTitle(minutes: Int): String =
            if (minutes == 0) L10n.t("Ride through") else L10n.f("Stay at least %@", Fmt.duration(minutes * 60))

        /** The closest stop within 1.2 km of a place that is not a stop itself; null when there is none. */
        fun nearest(stops: List<MapStop>, to: LatLon): MapStop? =
            stops.map { it to it.coordinate.distanceTo(to) }.filter { it.second <= 1200.0 }.minByOrNull { it.second }?.first
    }
}
