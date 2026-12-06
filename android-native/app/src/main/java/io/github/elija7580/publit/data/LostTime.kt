// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * "Lost time" (Publit#321, port of iOS `LostTime`): how much time the user's own trips lost to delays, kept on
 * the device only. For every saved trip that is over, the arrival at the destination as planned is compared with
 * the last real-time arrival the app knew. Under a minute late is on time; arriving early never takes time off.
 * Entries stay when the trip itself is deleted. Nothing of this leaves the phone.
 */
object LostTime {
    const val FILE_NAME = "lost-time.json"
    /** Under a minute late is on time. */
    const val ON_TIME_LIMIT = 60L
    /** Old entries beyond this are dropped (oldest first). */
    const val MAX_ENTRIES = 4000

    /** What is kept of the last ride: just enough to name and colour its line like everywhere else. */
    @Serializable
    data class Ride(
        override val mode: String,
        override val routeColor: String? = null,
        override val routeTextColor: String? = null,
        override val routeShortName: String? = null,
        override val displayName: String? = null,
        override val routeId: String? = null,
        val agency: String? = null,
        val trip: String? = null,
    ) : RouteStyled {
        override val brandAgency: String? get() = agency
        override val brandTripId: String? get() = trip

        companion object {
            fun of(leg: Leg) = Ride(leg.mode, leg.routeColor, leg.routeTextColor, leg.routeShortName, leg.displayName,
                leg.routeId, leg.agencyName, leg.tripId)
        }
    }

    /** One finished trip. */
    @Serializable
    data class Entry(
        /** The saved trip's ID. */
        val id: String,
        val title: String,
        /** Arrival at the destination as planned when the trip was saved. */
        val plannedArrival: ApiInstant,
        /** Last known real-time arrival. */
        val actualArrival: ApiInstant,
        /** The last ride (the one that arrived late), for "per line". */
        val ride: Ride? = null,
    ) {
        /** Seconds lost: 0 when under a minute late or early. */
        val lostSeconds: Long get() = lost(plannedArrival, actualArrival)
    }

    fun lost(planned: Instant, actual: Instant): Long {
        val late = actual.epochSecond - planned.epochSecond
        return if (late < ON_TIME_LIMIT) 0 else late
    }

    /** Delay of the last ride at its arrival (0 without real-time data). */
    fun arrivalDelay(it: Itinerary): Long {
        val last = it.transitLegs.lastOrNull() ?: return 0
        if (!last.realTime) return 0
        return last.endTime.epochSecond - last.scheduledEnd.epochSecond
    }

    /** Arrival at the destination by the timetable: the route's end without the last ride's delay. */
    fun scheduledArrival(it: Itinerary): Instant = it.endTime.minusSeconds(arrivalDelay(it))

    /**
     * The entry for a trip that is over, or null: not arrived yet, a walk only, no real-time data (nothing
     * measured), or the last ride cancelled without a new connection.
     */
    fun entry(trip: SavedTrip, now: Instant = Instant.now()): Entry? {
        val it = trip.itinerary
        val last = it.transitLegs.lastOrNull() ?: return null
        if (it.endTime >= now || it.transitLegs.none { l -> l.realTime } || last.cancelled == true) return null
        return Entry(trip.id, trip.title, trip.plannedArrival ?: scheduledArrival(it), it.endTime, Ride.of(last))
    }

    /** Adds or refreshes the entries of trips that are over. Null when nothing changed. */
    fun merged(entries: List<Entry>, trips: List<SavedTrip>, now: Instant = Instant.now()): List<Entry>? {
        val result = entries.toMutableList()
        val index = HashMap<String, Int>()
        result.forEachIndexed { i, e -> index.putIfAbsent(e.id, i) }
        var changed = false
        for (trip in trips) {
            val e = entry(trip, now) ?: continue
            val i = index[e.id]
            if (i != null) {
                if (result[i] != e) { result[i] = e; changed = true }
            } else {
                index[e.id] = result.size
                result.add(e)
                changed = true
            }
        }
        if (!changed) return null
        result.sortBy { it.plannedArrival }
        return if (result.size > MAX_ENTRIES) result.takeLast(MAX_ENTRIES) else result
    }

    /** Lost time of one line; [ride] is one of its rides, for the badge. */
    data class LineTotal(val line: String, val ride: Ride, val lostSeconds: Long, val delayedTrips: Int)

    /** The numbers on the card. */
    data class Summary(
        val month: Long = 0,
        val year: Long = 0,
        val total: Long = 0,
        /** Trips with a measured arrival. */
        val trips: Int = 0,
        val delayedTrips: Int = 0,
        val worst: Entry? = null,
        /** Lines with lost time, most first. */
        val lines: List<LineTotal> = emptyList(),
    ) {
        val isEmpty: Boolean get() = trips == 0
    }

    fun summary(entries: List<Entry>, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Summary {
        val today = now.atZone(zone)
        var month = 0L; var year = 0L; var total = 0L; var delayed = 0
        var worst: Entry? = null
        val perLine = LinkedHashMap<String, LineTotal>()
        for (e in entries) {
            val lost = e.lostSeconds
            if (lost <= 0) continue
            delayed++
            total += lost
            val day = e.plannedArrival.atZone(zone)
            if (day.year == today.year) {
                year += lost
                if (day.monthValue == today.monthValue) month += lost
            }
            if (worst == null || lost > worst.lostSeconds) worst = e
            e.ride?.let { r ->
                val key = "${r.mode}|${r.lineName}"
                val t = perLine[key] ?: LineTotal(r.lineName, r, 0, 0)
                perLine[key] = t.copy(lostSeconds = t.lostSeconds + lost, delayedTrips = t.delayedTrips + 1)
            }
        }
        val lines = perLine.values.sortedWith(compareByDescending<LineTotal> { it.lostSeconds }.thenBy { it.line })
        return Summary(month, year, total, entries.size, delayed, worst, lines)
    }

    /** "0 min", "47 min", "3 h 5 min". */
    fun format(seconds: Long): String =
        if ((seconds / 60.0).roundToInt() == 0) L10n.f("%lld min", 0) else Fmt.duration(seconds.toInt())
}
