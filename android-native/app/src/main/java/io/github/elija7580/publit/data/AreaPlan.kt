// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import java.time.Instant
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * "Anywhere within N km of a place" as start or destination (iOS AreaPlan, Publit#223): someone picks you up
 * by car near X, so any stop in that area will do. MOTIS routes the last (or first) street leg by car to the
 * exact place and picks the stop that gets there best; the car leg stands for the person picking you up and is
 * dropped, so the route ends (starts) at the stop. A second search on foot finds the stops right next to the
 * place that driving passes over. Stops beyond the radius (as the crow flies) are left out.
 */
object AreaPlan {
    val radiusChoices = listOf(1, 2, 5, 10)
    /** Driving speed the drive budget assumes (m/s, 60 km/h). */
    const val CAR_SPEED = 16.7
    /** Walking speed for the search on foot (m/s). */
    const val WALK_SPEED = 1.2
    /** The server's limit for the first and last street leg (2 h). */
    const val MAX_STREET_SECONDS = 7200
    /** At least this long a drive, so a 1 km area still reaches the stop round the corner. */
    const val MIN_CAR_SECONDS = 120
    const val MAX_RESULTS = 10

    data class Area(val center: LatLon, val radiusKm: Int) {
        val radiusMeters get() = radiusKm * 1000.0
        fun contains(p: LatLon) = center.distanceTo(p) <= radiusMeters
    }

    /** The street leg settings of one search for the area ends; the other end keeps the usual walk. */
    data class StreetLegs(val preModes: List<String>? = null, val preSeconds: Int? = null,
                          val postModes: List<String>? = null, val postSeconds: Int? = null)

    fun carSeconds(radiusKm: Int) = min(MAX_STREET_SECONDS, max(MIN_CAR_SECONDS, (radiusKm * 1000 / CAR_SPEED).roundToInt()))
    fun walkSeconds(radiusKm: Int) = min(MAX_STREET_SECONDS, (radiusKm * 1000 / WALK_SPEED).roundToInt())

    /** Driving (pick-up / drop-off) and walking, each for whichever ends are areas. */
    fun searches(from: Area?, to: Area?): List<StreetLegs> {
        if (from == null && to == null) return emptyList()
        fun legs(mode: String, seconds: (Int) -> Int) = StreetLegs(
            preModes = from?.let { listOf(mode) }, preSeconds = from?.let { seconds(it.radiusKm) },
            postModes = to?.let { listOf(mode) }, postSeconds = to?.let { seconds(it.radiusKm) })
        return listOf(legs("CAR", ::carSeconds), legs("WALK", ::walkSeconds))
    }

    /** A plan query with the area ends' street legs in place of the usual ones. */
    fun query(base: List<Pair<String, String>>, legs: StreetLegs): List<Pair<String, String>> {
        val replaced = LinkedHashMap<String, String>()
        legs.preModes?.let { replaced["preTransitModes"] = it.joinToString(",") }
        legs.preSeconds?.let { replaced["maxPreTransitTime"] = it.toString() }
        legs.postModes?.let { replaced["postTransitModes"] = it.joinToString(",") }
        legs.postSeconds?.let { replaced["maxPostTransitTime"] = it.toString() }
        return base.filter { it.first !in replaced } + replaced.toSortedMap().map { it.key to it.value }
    }

    /** The route from the first stop or to the last one; null when a stop lies outside its area or nothing is ridden. */
    fun trimmed(it: Itinerary, from: Area?, to: Area?): Itinerary? {
        val firstRide = it.legs.indexOfFirst { l -> l.isTransit }
        val lastRide = it.legs.indexOfLast { l -> l.isTransit }
        if (firstRide < 0) return null
        if (from != null && !from.contains(it.legs[firstRide].from.coordinate)) return null
        if (to != null && !to.contains(it.legs[lastRide].to.coordinate)) return null
        val legs = it.legs.subList(if (from == null) 0 else firstRide, if (to == null) it.legs.size else lastRide + 1)
        val start = legs.first().startTime
        val end = legs.last().endTime
        return it.copy(legs = legs, startTime = start, endTime = end, duration = max(0, (end.epochSecond - start.epochSecond).toInt()))
    }

    /** Rides of a route, for "each ride once" (walks to the stop do not count). */
    private fun rideKey(it: Itinerary) = it.transitLegs.joinToString("|") { l ->
        "${l.tripId ?: l.from.name}~${(l.scheduledStartTime ?: l.startTime).epochSecond}~${l.from.name}~${l.to.name}" }

    /** All searches' routes, trimmed to the stops in the areas, each ride once, best first (iOS AreaPlan.merge). */
    fun merge(lists: List<List<Itinerary>>, from: Area?, to: Area?, arriveBy: Boolean): List<Itinerary> {
        val seen = HashSet<String>()
        val routes = lists.flatten().mapNotNull { trimmed(it, from, to) }.filter { seen.add(rideKey(it)) }
        fun stops(it: Itinerary) = listOf(
            from?.let { _ -> stop(it, Side.START)?.let { p -> p.parentId ?: p.stopId ?: p.name } },
            to?.let { _ -> stop(it, Side.DESTINATION)?.let { p -> p.parentId ?: p.stopId ?: p.name } }).joinToString("|") { s -> s ?: "-" }
        val kept = routes.filter { a -> routes.none { b -> stops(b) == stops(a) && dominates(b, a) } }
        return ranked(kept, arriveBy, from, to).take(MAX_RESULTS)
    }

    /** [a] is at least as good as [b] in leaving, arriving and changes, and better in one. */
    fun dominates(a: Itinerary, b: Itinerary): Boolean {
        val notWorse = !a.startTime.isBefore(b.startTime) && !a.endTime.isAfter(b.endTime) && a.transfers <= b.transfers
        val better = a.startTime.isAfter(b.startTime) || a.endTime.isBefore(b.endTime) || a.transfers < b.transfers
        return notWorse && better
    }

    /** Best first: by departure the earliest arrival, "Arrive by" the latest departure; then the other time,
     *  fewer changes and the stop nearer to the place. */
    fun ranked(list: List<Itinerary>, arriveBy: Boolean, from: Area? = null, to: Area? = null): List<Itinerary> {
        fun near(it: Itinerary) = (from?.let { a -> stop(it, Side.START)?.coordinate?.distanceTo(a.center) ?: 0.0 } ?: 0.0) +
            (to?.let { a -> stop(it, Side.DESTINATION)?.coordinate?.distanceTo(a.center) ?: 0.0 } ?: 0.0)
        val main: Comparator<Itinerary> = if (arriveBy) compareByDescending { it.startTime } else compareBy { it.endTime }
        val other: Comparator<Itinerary> = if (arriveBy) compareBy { it.endTime } else compareByDescending { it.startTime }
        return list.sortedWith(main.then(other).thenBy { it.transfers }.thenBy { near(it) })
    }

    enum class Side { START, DESTINATION }

    fun stop(it: Itinerary, side: Side): Place? = when (side) {
        Side.START -> it.transitLegs.firstOrNull()?.from
        Side.DESTINATION -> it.transitLegs.lastOrNull()?.to
    }

    /** The stop of a route in an area, how far it is from the place and when you are there. */
    data class Meeting(val side: Side, val stopName: String, val coordinate: LatLon, val meters: Double, val time: Instant, val tz: String?)

    fun meeting(it: Itinerary, side: Side, area: Area): Meeting? {
        val place = stop(it, side) ?: return null
        val leg = (if (side == Side.START) it.transitLegs.firstOrNull() else it.transitLegs.lastOrNull()) ?: return null
        return Meeting(side, place.name, place.coordinate, place.coordinate.distanceTo(area.center),
            if (side == Side.START) leg.startTime else leg.endTime, place.tz)
    }

    /** "Get off at Aying · 3.1 km from Kirchheim" under a route. */
    fun line(m: Meeting, placeName: String): String = if (m.side == Side.START)
        L10n.f("Get on at %@ · %@ from %@", m.stopName, Fmt.distance(m.meters), placeName)
    else L10n.f("Get off at %@ · %@ from %@", m.stopName, Fmt.distance(m.meters), placeName)

    /** The text to send the person who picks you up (or drops you off), with a map link to the stop. */
    fun shareText(m: Meeting, placeName: String): String {
        val time = Fmt.time(m.time, m.tz)
        val text = if (m.side == Side.START) L10n.f("Drop me off at %@ by %@ (%@ from %@).", m.stopName, time, Fmt.distance(m.meters), placeName)
        else L10n.f("Pick me up at %@ at %@ (%@ from %@).", m.stopName, time, Fmt.distance(m.meters), placeName)
        return text + "\n" + "https://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=17/%.6f/%.6f"
            .format(java.util.Locale.ROOT, m.coordinate.lat, m.coordinate.lon, m.coordinate.lat, m.coordinate.lon)
    }
}
