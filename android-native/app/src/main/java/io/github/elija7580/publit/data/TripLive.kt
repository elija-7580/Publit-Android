// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import java.time.Instant

/**
 * Live times in a vehicle's whole trip (its stop list and the map), the same as on the departure board and in
 * routes (wish #58, port of iOS `TripLive`).
 *
 * - MOTIS marks a trip `realTime` only by its first departure and last arrival: a trip starting without live data
 *   (VRR S1 Düsseldorf → Dortmund) read "no live data" though most stops were live. Each stop's timestamp reason counts.
 * - Extra live sources (`LiveOverlay`, e.g. VRR's EFA) correct only the board and routes. The departure the trip was
 *   opened from, and what the overlay found for the trip lately ([LiveTripMemory]), carry over into its stops and the map.
 */
object TripLive {
    /** MOTIS timestamp reasons that are a real-time time (not NO_RT_DATA or INCONSISTENT_RT). */
    val liveReasons = setOf("OBSERVED", "PROPAGATED", "PREDICTED", "REALTIME")

    fun isLive(p: Place): Boolean =
        listOf(p.arrivalTimestampReason, p.departureTimestampReason).any { it != null && it in liveReasons }

    /** The trip has live data somewhere, not only at its two ends. */
    fun hasLive(leg: Leg): Boolean = leg.realTime || leg.liveSource != null || leg.allStops.any(::isLive)

    /** What is known about the trip at one of its stops from elsewhere (board, route, overlay). */
    data class Known(
        val stopId: String? = null,
        val stopName: String,
        /** Timetable departure at that stop. */
        val scheduled: Instant,
        /** Live departure; null when only the platform or a cancellation is known. */
        val expected: Instant? = null,
        val track: String? = null,
        val cancelled: Boolean = false,
        /** Extra source that found it ("VRR"); null for Transitous' own live time. */
        val source: String? = null,
    ) {
        val delaySeconds: Long? get() = expected?.let { it.epochSecond - scheduled.epochSecond }
    }

    /** A departure from a board as [Known]; null when it carries nothing live. */
    fun known(st: StopTime): Known? {
        val scheduled = st.scheduledDepartureTime ?: return null
        val track = TransitLabels.clean(st.place.track)
        val movedTrack = track != null && track != TransitLabels.clean(st.place.scheduledTrack)
        if (!st.realTime && st.liveSource == null && !st.isCancelled && !movedTrack) return null
        return Known(st.place.stopId, st.place.name, scheduled, if (st.realTime) st.departureTime else null, track,
            st.place.cancelled == true || st.cancelled == true, st.liveSource?.let(TransitLabels::clean))
    }

    /** A ride of a route as [Known] at its boarding stop. */
    fun known(leg: Leg): Known? {
        val scheduled = leg.from.scheduledDeparture ?: leg.scheduledStartTime ?: return null
        return Known(leg.from.stopId, leg.from.name, scheduled, if (leg.realTime) leg.startTime else null,
            TransitLabels.clean(leg.from.track), leg.cancelled == true, leg.liveSource?.let(TransitLabels::clean))
    }

    /** Index of the trip's stop [k] is about: same stop (or name) at the same timetable time (loops pass twice). */
    fun index(k: Known, stops: List<Place>, toleranceSeconds: Long = 120): Int? {
        val name = TransitLabels.identity(k.stopName)
        fun same(p: Place) = (k.stopId != null && (k.stopId == p.stopId || k.stopId == p.parentId)) ||
            (name.isNotEmpty() && TransitLabels.identity(p.name) == name)
        val candidates = stops.indices.filter { same(stops[it]) }
        val timed = candidates.mapNotNull { i ->
            val s = stops[i].scheduledDeparture ?: stops[i].scheduledArrival ?: return@mapNotNull null
            val gap = kotlin.math.abs(s.epochSecond - k.scheduled.epochSecond)
            if (gap <= toleranceSeconds) i to gap else null
        }
        timed.minByOrNull { it.second }?.let { return it.first }
        val only = candidates.singleOrNull() ?: return null
        return only.takeIf { stops[it].scheduledDeparture == null && stops[it].scheduledArrival == null }
    }

    /**
     * The trip with what is known about it from elsewhere. Live times the trip already has win; a known delay moves
     * the stops from there on that have none (later ones only later, never earlier). `realTime` then says whether
     * any stop is live.
     */
    fun merge(leg: Leg, known: List<Known>): Leg {
        val stops = leg.allStops.toMutableList()
        if (stops.size < 2) return leg
        var source = leg.liveSource
        var appliedLive = false
        for (k in known) {
            val i = index(k, stops) ?: continue
            val stopLive = isLive(stops[i])
            if (k.track != null && (!stopLive || TransitLabels.clean(stops[i].track) == null || k.source != null)) {
                stops[i] = stops[i].copy(track = k.track)
            }
            if (k.cancelled) stops[i] = stops[i].copy(cancelled = true)
            val delay = k.delaySeconds
            if (stopLive || delay == null || !(source == null || source == k.source)) continue
            for (j in i until stops.size) {
                val p = stops[j]
                if (isLive(p)) continue
                stops[j] = if (j == i) p.copy(
                    departure = (p.scheduledDeparture ?: p.departure)?.plusSeconds(delay),
                    // Arrival only later, never before it came in.
                    arrival = (p.scheduledArrival ?: p.arrival)?.plusSeconds(maxOf(0, delay)))
                else p.copy(
                    arrival = (p.scheduledArrival ?: p.arrival)?.plusSeconds(maxOf(0, delay)),
                    departure = (p.scheduledDeparture ?: p.departure)?.plusSeconds(maxOf(0, delay)))
            }
            appliedLive = true
            if (k.source != null) source = k.source
        }
        val from = stops.first()
        val to = stops.last()
        val start = if (from.departure != null && from.departure != leg.from.departure) from.departure else leg.startTime
        val endRaw = if (to.arrival != null && to.arrival != leg.to.arrival) to.arrival else leg.endTime
        val end = if (endRaw < start) start else endRaw
        val out = leg.copy(from = from, to = to,
            intermediateStops = if (leg.intermediateStops == null && stops.size == 2) null else stops.subList(1, stops.size - 1).toList(),
            startTime = start, endTime = end, duration = (end.epochSecond - start.epochSecond).toInt(), liveSource = source)
        return out.copy(realTime = appliedLive || hasLive(out))
    }

    /** The trip with the departure it was opened from and what the overlay found for it lately. */
    fun merge(leg: Leg, opened: StopTime?, memory: LiveTripMemory = LiveTripMemory.shared, now: Instant = Instant.now()): Leg {
        val list = ArrayList<Known>()
        opened?.let(::known)?.let { list += it }
        leg.tripId?.let { id ->
            list += memory.known(id, now).filter { m -> list.none { it.scheduled == m.scheduled && it.stopName == m.stopName } }
        }
        return merge(leg, list)
    }
}

/**
 * What extra live sources found for trips lately, by trip ID: the departure board and routes fill it, the trip
 * screen and the map read it. Nothing is asked for it; it only remembers (iOS `LiveTripMemory`).
 */
class LiveTripMemory(private val limit: Int = 600, val maxAgeSeconds: Long = 20 * 60) {
    private class Entry(val at: Instant, val known: TripLive.Known)
    private val store = HashMap<String, MutableList<Entry>>()

    private fun fresh(e: Entry, now: Instant) = now.epochSecond - e.at.epochSecond < maxAgeSeconds

    @Synchronized
    fun note(k: TripLive.Known, tripId: String, now: Instant = Instant.now()) {
        val list = store[tripId].orEmpty().filter { fresh(it, now) }
            .filterNot { it.known.scheduled == k.scheduled && TransitLabels.identity(it.known.stopName) == TransitLabels.identity(k.stopName) }
        store[tripId] = (list + Entry(now, k)).takeLast(4).toMutableList()
        if (store.size > limit) {
            store.entries.removeAll { e -> e.value.none { fresh(it, now) } }
            if (store.size > limit) store.clear()
        }
    }

    /** Notes the departures an extra source corrected. */
    fun noteStopTimes(list: List<StopTime>, now: Instant = Instant.now()) {
        for (st in list) if (TransitLabels.clean(st.liveSource) != null) TripLive.known(st)?.let { note(it, st.tripId, now) }
    }

    /** Notes the rides of routes an extra source corrected (at their boarding stop). */
    fun noteItineraries(list: List<Itinerary>, now: Instant = Instant.now()) {
        for (it in list) for (leg in it.legs) {
            if (!leg.isTransit || TransitLabels.clean(leg.liveSource) == null) continue
            val id = leg.tripId ?: continue
            TripLive.known(leg)?.let { k -> note(k, id, now) }
        }
    }

    /** Newest first. */
    @Synchronized
    fun known(tripId: String, now: Instant = Instant.now()): List<TripLive.Known> =
        store[tripId].orEmpty().filter { fresh(it, now) }.reversed().map { it.known }

    /** Newest fix with a time per trip, for the map. */
    @Synchronized
    fun delays(now: Instant = Instant.now()): Map<String, TripLive.Known> =
        store.mapNotNull { (id, list) -> list.lastOrNull { fresh(it, now) && it.known.expected != null }?.let { id to it.known } }.toMap()

    @Synchronized
    fun clear() = store.clear()

    companion object {
        val shared = LiveTripMemory()
    }
}
