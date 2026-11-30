// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max

/**
 * On board a started trip: is the phone really riding the planned vehicle (Publit#235), and did it ride on
 * past the stop to get off at (Publit#236)? Decided from the last few minutes of location fixes, laid onto
 * the ride's line and compared with where the planned vehicle should be by its live stop times (the router
 * passes on no GPS positions of vehicles). Port of `RideCheck` on iOS, same rules and thresholds.
 *
 * It stays quiet whenever it cannot be sure: too few or too inaccurate fixes (a station, a tunnel), a gap
 * in them, standing or walking, or a position between "on the line" and "clearly away from it" (a line
 * running parallel a street away). Pure logic: the alert and the screen come on top of it.
 */
object RideCheck {
    /** `accuracy`: horizontal accuracy in metres (negative: no position). */
    data class Fix(val at: Instant, val point: LatLon, val accuracy: Double)

    sealed class Verdict {
        /** Not enough reliable data to say anything. */
        data object Unsure : Verdict()
        /** Riding along the line, as planned. */
        data object OnRide : Verdict()
        /** Moving like a vehicle, but clearly away from the line: another line. */
        data object OffRoute : Verdict()
        /** On the line, but going the other way. */
        data object WrongDirection : Verdict()
        /** On the line and going the right way, but far from where the planned run is (an earlier or later one). */
        data object OtherVehicle : Verdict()
        /** Rode on past the stop to get off at; `stops`: stops of the vehicle passed after it (0 when not known). */
        data class PastExit(val stops: Int) : Verdict()

        /** Probably not on the planned vehicle. */
        val isMismatch: Boolean get() = this == OffRoute || this == WrongDirection || this == OtherVehicle

        /** Something to tell: a mismatch or riding past the stop. */
        val needsNotice: Boolean get() = this is PastExit || isMismatch

        /** Short name for remembering which alerts went out. */
        val kind: String
            get() = when (this) {
                Unsure -> "unsure"
                OnRide -> "onRide"
                OffRoute, WrongDirection, OtherVehicle -> "mismatch"
                is PastExit -> "pastExit"
            }
    }

    /**
     * The ride being checked. `stops`: from the stop you board at to the one you get off at, with live times.
     * `path`: the ride's shape; empty: straight lines between the stops. `realTime`: live stop times, only
     * then is the planned vehicle's position good enough to compare with. `after`: the vehicle's stops after
     * the one you get off at, when its whole trip is known.
     */
    data class Ride(val stops: List<Place>, val path: List<LatLon>, val realTime: Boolean, val after: List<Place> = emptyList()) {
        constructor(leg: Leg, after: List<Place> = emptyList()) :
            this(leg.allStops, leg.legGeometry?.mapPoints.orEmpty(), leg.realTime, after)

        val line: List<LatLon> get() = if (path.size >= 2) path else stops.map { it.coordinate }
    }

    // Thresholds

    /** Fixes less accurate than this are left out (inside a station, in a tunnel, a cell-tower fix). */
    const val MAX_ACCURACY = 100.0
    /** The fixes a verdict looks at: the last four minutes. */
    const val WINDOW_SECONDS = 240.0
    /** The newest fix must be this fresh; older means a gap (tunnel, no signal): nothing is said. */
    const val MAX_AGE_SECONDS = 90.0
    /** At least this many fixes over at least this long. */
    const val MIN_FIXES = 4
    const val MIN_SPAN_SECONDS = 60.0
    /** Faster than a brisk walk (metres per second, straight line over the window): riding something. */
    const val RIDING_SPEED = 3.0
    /** Further from the line than this (or twice the accuracy) at every fix: off the route. */
    const val OFF_ROUTE_METRES = 300.0
    /** Closer than this (or 1.5 × the accuracy) at every fix: on the line. */
    const val ON_LINE_METRES = 150.0
    /** Back along the line by this much: the wrong way. */
    const val BACKWARDS_METRES = 300.0
    /** This far along the line from the planned vehicle at every fix: another vehicle. */
    const val OTHER_VEHICLE_METRES = 1_500.0
    /** Seen this close to the exit stop before riding past it. */
    const val NEAR_EXIT_METRES = 250.0
    /** This far beyond the exit stop: past it. */
    const val PAST_EXIT_METRES = 400.0
    /** Moving away from the exit stop at least this fast: still on the vehicle, not walking off. */
    const val LEAVE_SPEED = 4.0
    /** Riding past a stop follows the line: away from the stops after it by at most this. */
    const val AFTER_LINE_METRES = 300.0
    /** Without the stops after the exit: the way on must keep roughly the ride's direction. */
    const val MAX_TURN_DEGREES = 60.0
    /** A mismatch must hold this long before it is told (one odd stretch is no reason to alarm). */
    const val HOLD_SECONDS = 20.0

    private fun seconds(from: Instant, to: Instant): Double = (to.toEpochMilli() - from.toEpochMilli()) / 1000.0

    // Verdict

    /** The fixes to use: accurate ones, not from the future, oldest first. */
    fun usable(track: List<Fix>, now: Instant): List<Fix> =
        track.filter { it.accuracy >= 0 && it.accuracy <= MAX_ACCURACY && seconds(now, it.at) <= 1 }.sortedBy { it.at }

    fun verdict(track: List<Fix>, ride: Ride, now: Instant): Verdict {
        val good = usable(track, now)
        val line = ride.line
        val last = good.lastOrNull()
        if (ride.stops.size < 2 || line.size < 2 || last == null || seconds(last.at, now) > MAX_AGE_SECONDS) return Verdict.Unsure
        pastExit(good, ride)?.let { return Verdict.PastExit(it) }

        val recent = good.filter { seconds(it.at, last.at) <= WINDOW_SECONDS }
        if (recent.size < MIN_FIXES) return Verdict.Unsure
        val first = recent.first()
        val span = seconds(first.at, last.at)
        if (span < MIN_SPAN_SECONDS || first.point.distanceTo(last.point) / span < RIDING_SPEED) return Verdict.Unsure

        val located = recent.mapNotNull { fix -> PathGeometry.locate(fix.point, line)?.let { fix to it } }
        if (located.size != recent.size) return Verdict.Unsure
        if (located.all { (fix, on) -> on.offset > max(OFF_ROUTE_METRES, 2 * fix.accuracy) }) return Verdict.OffRoute
        if (!located.all { (fix, on) -> on.offset <= max(ON_LINE_METRES, 1.5 * fix.accuracy) }) return Verdict.Unsure

        val along = located.map { it.second.along }
        val moved = along.last() - along.first()
        if (moved <= -BACKWARDS_METRES && mostlyFalling(along)) return Verdict.WrongDirection
        if (moved <= 0) return Verdict.Unsure
        if (ride.realTime && located.all { (fix, on) -> farFromPlanned(fix, on.along, ride, line) }) return Verdict.OtherVehicle
        return Verdict.OnRide
    }

    /** At least two thirds of the steps go back along the line (GPS noise makes some go forward). */
    private fun mostlyFalling(along: List<Double>): Boolean {
        val steps = along.zipWithNext { a, b -> b - a }
        if (steps.isEmpty()) return false
        return steps.count { it < 0 }.toDouble() >= steps.size.toDouble() * 2 / 3
    }

    /** Where along the line the planned vehicle is at `at`, by its (live) stop times. */
    fun plannedAlong(at: Instant, ride: Ride, line: List<LatLon>): Double? =
        when (val progress = TripProgress.at(at, ride.stops)) {
            TripProgress.NotStarted -> PathGeometry.locate(ride.stops.first().coordinate, line)?.along
            TripProgress.Finished -> PathGeometry.locate(ride.stops.last().coordinate, line)?.along
            else -> TripProgress.position(progress, ride.stops, ride.path)?.let { PathGeometry.locate(it, line)?.along }
        }

    private fun farFromPlanned(fix: Fix, along: Double, ride: Ride, line: List<LatLon>): Boolean {
        val planned = plannedAlong(fix.at, ride, line) ?: return false
        return abs(along - planned) >= OTHER_VEHICLE_METRES
    }

    // Past the exit (Publit#236)

    /** Stops passed after the exit when the phone rode on past it; null when it did not. `good`: see `usable`. */
    fun pastExit(good: List<Fix>, ride: Ride): Int? {
        val exit = ride.stops.lastOrNull()?.coordinate ?: return null
        val reached = good.indexOfLast { it.point.distanceTo(exit) <= max(NEAR_EXIT_METRES, it.accuracy) }
        if (reached < 0 || reached + 2 >= good.size) return null
        val at = good[reached]
        val later = good.subList(reached + 1, good.size)
        val last = later.last()
        val away = last.point.distanceTo(exit)
        if (away < max(PAST_EXIT_METRES, 2 * last.accuracy)) return null
        // Still moving away like a vehicle (not walking off), and getting further all the time.
        val time = seconds(at.at, last.at)
        if (time <= 0 || (away - at.point.distanceTo(exit)) / time < LEAVE_SPEED) return null
        val distances = later.map { it.point.distanceTo(exit) }
        if (!distances.zipWithNext().all { (a, b) -> b >= a - 2 * MAX_ACCURACY }) return null

        if (ride.after.isNotEmpty()) {
            // Along the vehicle's way on: near the line through the stops after the exit.
            val onward = listOf(exit) + ride.after.map { it.coordinate }
            val me = PathGeometry.locate(last.point, onward) ?: return null
            if (me.offset > max(AFTER_LINE_METRES, 2 * last.accuracy)) return null
            var walked = 0.0
            var passed = 0
            for ((a, b) in onward.zipWithNext()) {
                walked += a.distanceTo(b)
                if (me.along >= walked - 60) passed += 1 else break
            }
            return passed
        }
        // Only the ride is known: the way on keeps its direction (not off round a corner, in a car).
        val line = ride.line
        val before = PathGeometry.point(max(0.0, PathGeometry.length(line) - 300), line)
        if (before == null || before.distanceTo(exit) <= 20) return 0
        val turn = PathGeometry.turn(PathGeometry.bearing(before, exit), PathGeometry.bearing(exit, last.point))
        return if (abs(turn) <= MAX_TURN_DEGREES) 0 else null
    }

    // Which ride, and how long a verdict held

    /**
     * The ride being travelled now (index into the route's legs): from shortly before its departure until
     * after its arrival, and not once the next ride is about to leave.
     */
    fun activeRide(itinerary: Itinerary, now: Instant): Int? {
        val rides = itinerary.legs.indices.filter { itinerary.legs[it].isTransit }
        for ((n, i) in rides.withIndex()) {
            val leg = itinerary.legs[i]
            if (now < leg.startTime.minusSeconds(180) || now > leg.endTime.plusSeconds(600)) continue
            if (n + 1 < rides.size && now >= itinerary.legs[rides[n + 1]].startTime.minusSeconds(60)) continue
            return i
        }
        return null
    }

    /** Identifies one ride of a trip, for remembering its alerts and a "this is my vehicle". */
    fun key(leg: Leg): String =
        "${leg.tripId ?: leg.lineName}|${(leg.scheduledStartTime ?: leg.startTime).epochSecond}|${leg.to.stationId}"

    /** A verdict and since when it holds. */
    data class Streak(val verdict: Verdict, val since: Instant)

    data class Held(val streak: Streak, val settled: Boolean)

    /** The streak after a new verdict, and whether it has held long enough to tell. */
    fun hold(streak: Streak?, verdict: Verdict, now: Instant): Held {
        val next = streak?.takeIf { it.verdict.kind == verdict.kind }?.let { Streak(verdict, it.since) } ?: Streak(verdict, now)
        return Held(next, seconds(next.since, now) >= HOLD_SECONDS)
    }

    /** The stops of the vehicle's whole trip after the stop the ride gets off at. */
    fun stopsAfter(ride: Leg, trip: Leg): List<Place> {
        val all = trip.allStops
        val board = max(0, all.indexOfFirst { RouteBuilder.samePlace(it, ride.from) })
        val exit = (board + 1 until all.size).firstOrNull { RouteBuilder.samePlace(all[it], ride.to) } ?: return emptyList()
        return all.drop(exit + 1).filter { it.cancelled != true }
    }

    // Texts

    fun title(verdict: Verdict): String =
        if (verdict is Verdict.PastExit) L10n.t("Missed your stop?") else L10n.t("Wrong vehicle?")

    fun message(verdict: Verdict, lineName: String, exit: String, next: String?): String = when (verdict) {
        Verdict.OffRoute -> L10n.f("You seem to be on another vehicle than %@: you are away from its route.", lineName)
        Verdict.WrongDirection -> L10n.f("You seem to be going the wrong way: %@ runs the other direction.", lineName)
        Verdict.OtherVehicle -> L10n.f("You seem to be on another %@ than the planned one.", lineName)
        is Verdict.PastExit ->
            if (next != null) L10n.f("You have passed %@. Next stop: %@.", exit, next)
            else L10n.f("You have passed %@, your stop.", exit)
        Verdict.Unsure, Verdict.OnRide -> ""
    }
}
