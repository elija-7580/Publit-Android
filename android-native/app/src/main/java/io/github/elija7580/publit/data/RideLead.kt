// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import java.time.Instant

/**
 * How far your vehicle ran ahead of (or behind) the stop times at the last fix on the line
 * (iOS RideEstimate.lead, 02.12.2026). An earlier U-Bahn, or one early without live times: once the
 * fixes stop (a tunnel), the timetable alone would put it too far back. Carried on from there instead.
 * Kept in memory only.
 */
object RideLead {
    /** Used this long after the fix; later another run may be under way. */
    const val LEAD_FOR_SECONDS = 20 * 60L
    /** Up to this lead (more is another run: RunSwitch); less than MIN is on time. */
    const val MAX_LEAD = 6 * 60.0
    const val MIN_LEAD = 30.0

    data class Anchor(val at: Instant, val lead: Double)

    private val anchors = HashMap<String, Anchor>()

    fun key(leg: Leg) = "${leg.tripId ?: leg.lineName}|${leg.from.name}|${(leg.scheduledStartTime ?: leg.startTime).epochSecond}"

    /** Seconds ahead of the stop times, seen at `progress` at `time`. Waiting at the first stop is not being ahead. */
    fun lead(progress: TripProgress, time: Instant, stops: List<Place>): Double {
        fun dep(i: Int) = stops.getOrNull(i)?.let { it.departure ?: it.arrival }
        fun arr(i: Int) = stops.getOrNull(i)?.let { it.arrival ?: it.departure }
        fun secs(a: Instant, b: Instant) = (a.toEpochMilli() - b.toEpochMilli()) / 1000.0
        return when (progress) {
            is TripProgress.AtStop -> {
                val a = arr(progress.index) ?: return 0.0
                val d = dep(progress.index) ?: return 0.0
                when {
                    time > d -> secs(d, time)
                    progress.index > 0 && time < a -> secs(a, time)
                    else -> 0.0
                }
            }
            is TripProgress.Between -> {
                val d = dep(progress.index) ?: return 0.0
                val a = arr(progress.index + 1) ?: return 0.0
                secs(d, time) + progress.fraction * secs(a, d)
            }
            else -> 0.0
        }
    }

    /** The lead to go on from at `now`: none when small, old or too large to be the same run. */
    fun usable(anchor: Anchor?, now: Instant): Double {
        if (anchor == null || now.epochSecond - anchor.at.epochSecond > LEAD_FOR_SECONDS) return 0.0
        return if (kotlin.math.abs(anchor.lead) in MIN_LEAD..MAX_LEAD) anchor.lead else 0.0
    }

    /** Your place on a ride: from your fix, else the times carried on with the lead of the last fix. */
    fun position(leg: Leg, now: Instant, location: io.github.elija7580.publit.core.LatLon?): TripGuide.RidePosition {
        val ride = TripGuide.ridePosition(leg, now, location)
        val k = key(leg)
        if (ride.fromGps) {
            note(k, Anchor(now, lead(ride.progress, now, leg.allStops)))
            return ride
        }
        val lead = usable(synchronized(anchors) { anchors[k] }, now)
        if (lead == 0.0) return ride
        return TripGuide.RidePosition(TripProgress.at(now.plusMillis((lead * 1000).toLong()), leg.allStops), false, fromLastFix = true)
    }

    fun note(key: String, anchor: Anchor) = synchronized(anchors) {
        anchors[key] = anchor
        if (anchors.size > 20) anchors.keys.take(anchors.size - 20).forEach { anchors.remove(it) }
    }

    fun forget() = synchronized(anchors) { anchors.clear() }
}
