package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.LatLon
import java.time.Instant

/** Where a vehicle is along its trip, estimated from the (real-time) stop times. */
sealed class TripProgress {
    object NotStarted : TripProgress()
    data class AtStop(val index: Int) : TripProgress()
    /** Between stop `index` and `index + 1`; `fraction` 0…1 by time. */
    data class Between(val index: Int, val fraction: Double) : TripProgress()
    object Finished : TripProgress()

    /** Stops passed, as a number (2.5 = halfway between the third and fourth stop). */
    fun stopValue(count: Int): Double = when (this) {
        NotStarted -> 0.0
        is AtStop -> index.toDouble()
        is Between -> index + fraction
        Finished -> maxOf(count - 1, 0).toDouble()
    }

    companion object {
        private fun dep(p: Place) = p.departure ?: p.arrival
        private fun arr(p: Place) = p.arrival ?: p.departure

        fun at(now: Instant, stops: List<Place>): TripProgress {
            val first = stops.firstOrNull() ?: return NotStarted
            val last = stops.last()
            dep(first)?.let { d -> if (now < d) return if (now >= (arr(first) ?: d)) AtStop(0) else NotStarted }
            arr(last)?.let { if (now >= it) return Finished }
            for (i in stops.indices) {
                val s = stops[i]
                val a = arr(s); val d = dep(s)
                if (a != null && d != null && now >= a && now < d) return AtStop(i)
                if (i + 1 >= stops.size || d == null) continue
                val an = arr(stops[i + 1]) ?: continue
                if (now < d || now >= an) continue
                val span = (an.toEpochMilli() - d.toEpochMilli()).toDouble()
                return Between(i, if (span > 0) (now.toEpochMilli() - d.toEpochMilli()) / span else 0.0)
            }
            return NotStarted
        }

        /**
         * Estimated position between stops: along the ride's shape when there is one, else in a straight line
         * (TripProgress.position(path:) on iOS, build 99). A long-distance bus with few stops (Vienna to Venice)
         * went straight across the country, far away from its road. The shape counts only when both stops lie
         * on it (within 2 km) and in their order.
         */
        fun position(p: TripProgress, stops: List<Place>, path: List<LatLon> = emptyList()): LatLon? = when (p) {
            is AtStop -> stops.getOrNull(p.index)?.coordinate
            is Between -> if (p.index < 0 || p.index + 1 >= stops.size) null else {
                val a = stops[p.index]; val b = stops[p.index + 1]
                onShape(a.coordinate, b.coordinate, p.fraction, path)
                    ?: LatLon(a.lat + (b.lat - a.lat) * p.fraction, a.lon + (b.lon - a.lon) * p.fraction)
            }
            else -> null
        }

        private fun onShape(a: LatLon, b: LatLon, fraction: Double, path: List<LatLon>): LatLon? {
            if (path.size < 2) return null
            val from = PathGeometry.locate(a, path) ?: return null
            val to = PathGeometry.locate(b, path) ?: return null
            if (from.offset >= 2_000 || to.offset >= 2_000 || to.along <= from.along) return null
            return PathGeometry.point(from.along + (to.along - from.along) * fraction, path)
        }

        /**
         * Where you are along the ride from your own position (TripProgress.located on iOS): your fix laid onto
         * the line, stops in their order. Null when the fix is more than `maxOffset` metres away from the line.
         */
        fun located(p: LatLon, stops: List<Place>, path: List<LatLon>, maxOffset: Double = 200.0): TripProgress? {
            if (stops.size < 2) return null
            val line = if (path.size >= 2) path else stops.map { it.coordinate }
            val me = PathGeometry.locate(p, line)?.takeIf { it.offset <= maxOffset } ?: return null
            val marks = ArrayList<Double>(stops.size)
            var last = 0.0
            for (s in stops) { last = maxOf(last, PathGeometry.locate(s.coordinate, line)?.along ?: last); marks += last }
            // At a stop when within a platform's length of it.
            val nearest = marks.indices.minByOrNull { kotlin.math.abs(marks[it] - me.along) } ?: 0
            if (kotlin.math.abs(marks[nearest] - me.along) < 60) return AtStop(nearest)
            if (me.along <= marks[0]) return AtStop(0)
            for (i in 0 until marks.size - 1) if (me.along < marks[i + 1]) {
                val span = marks[i + 1] - marks[i]
                return Between(i, if (span > 0) (me.along - marks[i]) / span else 0.0)
            }
            return AtStop(stops.size - 1)
        }

        /** Index of the next stop the vehicle has not left yet. */
        fun nextStopIndex(p: TripProgress, count: Int): Int? = when (p) {
            NotStarted -> 0
            is AtStop -> p.index
            is Between -> minOf(p.index + 1, count - 1)
            Finished -> null
        }
    }
}

/**
 * Where a vehicle's position on the map comes from, said next to it (VehiclePositionSource on iOS).
 * Publit has no GPS positions from vehicles: Transitous does not pass them on, so there is no "GPS" label.
 */
enum class VehiclePositionSource(val label: String) {
    /** Placed between stops by the live (real-time) stop times. */
    LIVE_TIMES("Position estimated from live stop times."),
    /** Placed by the timetable: the operator sends no live data for this trip. */
    TIMETABLE("No live data for this trip. Position estimated from the timetable."),
    /** Not under way (not left the first stop yet, or arrived): no position to show. */
    UNAVAILABLE("Vehicle position unavailable right now."),
    /** Your own location on the line while riding: you are on this vehicle. */
    YOUR_LOCATION("Position from your location."),
    /** Carried on from your last location on the line with the stop times (no fix now). */
    LAST_FIX("Estimated from your last location and the stop times.");

    companion object {
        /** Riding at least this fast (m/s): in the vehicle, not waiting on the platform. */
        const val RIDING_SPEED = 3.0

        /**
         * Your place on this run while you ride it (iOS VehiclePositionSource.riding, 02.12.2026): your fix lies on
         * its line, you move faster than walking, and the times are within three stops of it. Null at a stop.
         */
        fun riding(here: io.github.elija7580.publit.core.LatLon?, speed: Double?, stops: List<Place>, path: List<io.github.elija7580.publit.core.LatLon>, now: java.time.Instant): TripProgress? {
            if (here == null || speed == null || speed < RIDING_SPEED || stops.size < 2) return null
            val first = stops.first().let { it.departure ?: it.arrival } ?: return null
            val last = stops.last().let { it.arrival ?: it.departure } ?: return null
            if (now < first.minusSeconds(60) || now > last.plusSeconds(600)) return null
            val gps = TripProgress.located(here, stops, path) ?: return null
            val byTime = TripProgress.at(now, stops)
            return if (kotlin.math.abs(gps.stopValue(stops.size) - byTime.stopValue(stops.size)) <= 3) gps else null
        }

        /** Where the vehicle is: your place while riding it, else the times moved on by the lead at your last fix on it. */
        fun estimate(riding: TripProgress?, anchor: RideLead.Anchor?, stops: List<Place>, realTime: Boolean, now: java.time.Instant): Pair<TripProgress, VehiclePositionSource> {
            if (riding != null) return riding to YOUR_LOCATION
            val lead = RideLead.usable(anchor, now)
            val progress = TripProgress.at(now.plusMillis((lead * 1000).toLong()), stops)
            val source = of(progress, realTime)
            return progress to (if (lead != 0.0 && source != UNAVAILABLE) LAST_FIX else source)
        }

        fun of(progress: TripProgress, realTime: Boolean): VehiclePositionSource = when (progress) {
            TripProgress.NotStarted, TripProgress.Finished -> UNAVAILABLE
            else -> if (realTime) LIVE_TIMES else TIMETABLE
        }

        /** The stops the vehicle has not left yet ("Next stops" under "Track vehicle"). */
        fun upcoming(progress: TripProgress, stops: List<Place>): List<Place> {
            val first = TripProgress.nextStopIndex(progress, stops.size) ?: return emptyList()
            return if (first in stops.indices) stops.subList(first, stops.size) else emptyList()
        }
    }
}
