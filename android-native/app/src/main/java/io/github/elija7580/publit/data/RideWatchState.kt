// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import java.time.Instant

/**
 * What the ride watch keeps while a started trip rides a vehicle (the part of iOS `RideWatch` that needs no
 * phone): the last minutes of location fixes of the ride, how long a verdict has held, the vehicle's whole
 * trip once it was loaded, and the notices closed by hand. In memory only: never stored, never sent.
 * `notify/RideWatch` feeds it the fixes and shows what it says.
 */
class RideWatchState {
    /** What the live trip screen and the notification show. `nextStop`: the vehicle's next stop after the exit, when known. */
    data class Notice(val rideKey: String, val legIndex: Int, val verdict: RideCheck.Verdict, val lineName: String,
                      val exitName: String, val nextStop: String?) {
        val title: String get() = RideCheck.title(verdict)
        val message: String get() = RideCheck.message(verdict, lineName, exitName, nextStop)
        /** One alert per ride and kind. */
        val alertId: String get() = "$rideKey|${verdict.kind}"
    }

    /** What to do after a fix. */
    sealed class Step {
        /** No ride under way, or back on the ride: nothing to show any more. */
        data object Clear : Step()
        /** Nothing new: unsure, not held long enough yet, closed by hand, or waiting for the vehicle's trip. */
        data object Keep : Step()
        /** Rode past the stop: load the vehicle's whole trip (once per ride) to know which stops come after it. */
        data class Load(val rideKey: String, val tripId: String) : Step()
        /** A mismatch or riding past the stop has held long enough: show it. */
        data class Tell(val notice: Notice) : Step()
    }

    private var track = emptyList<RideCheck.Fix>()
    private var trackKey = ""
    private var streak: RideCheck.Streak? = null
    private val vehicles = HashMap<String, Leg>()
    private val asked = HashSet<String>()
    private val loading = HashSet<String>()
    private val dismissed = HashSet<String>()

    /** `confirmed`: whether "I'm on this vehicle" was chosen for the ride with this key. */
    @Synchronized
    fun observe(fix: RideCheck.Fix, itinerary: Itinerary, now: Instant, confirmed: (String) -> Boolean): Step {
        val index = RideCheck.activeRide(itinerary, now) ?: return Step.Clear
        val leg = itinerary.legs[index]
        val key = RideCheck.key(leg)
        if (trackKey != key) {
            trackKey = key
            track = emptyList()
            streak = null
        }
        track = (track + fix).filter { now.toEpochMilli() - it.at.toEpochMilli() <= KEPT_SECONDS * 1000 }.takeLast(KEPT_FIXES)

        val after = vehicles[key]?.let { RideCheck.stopsAfter(leg, it) }.orEmpty()
        var verdict = RideCheck.verdict(track, RideCheck.Ride(leg, after), now)
        if (verdict.isMismatch && confirmed(key)) verdict = RideCheck.Verdict.OnRide
        val held = RideCheck.hold(streak, verdict, now)
        streak = held.streak
        // Back on the ride: nothing to show any more. Unsure: what is shown stays.
        if (!verdict.needsNotice) return if (verdict == RideCheck.Verdict.OnRide) Step.Clear else Step.Keep
        val tripId = leg.tripId
        if (verdict is RideCheck.Verdict.PastExit && vehicles[key] == null && tripId != null) {
            if (asked.add(key)) {
                loading += key
                return Step.Load(key, tripId)
            }
            if (key in loading) return Step.Keep
        }
        if (!held.settled || "$key|${verdict.kind}" in dismissed) return Step.Keep
        val next = (verdict as? RideCheck.Verdict.PastExit)?.let { after.getOrNull(it.stops)?.name }
        return Step.Tell(Notice(key, index, verdict, leg.lineName, leg.to.name, next))
    }

    /** The answer to `Step.Load`; null when the trip could not be loaded (the check goes on without it). */
    @Synchronized
    fun loaded(rideKey: String, vehicle: Leg?) {
        loading -= rideKey
        if (vehicle != null) vehicles[rideKey] = vehicle
    }

    /** The vehicle's whole trip when it was loaded for this ride. */
    @Synchronized
    fun vehicle(rideKey: String): Leg? = vehicles[rideKey]

    /** Closed by hand: not shown again for that ride and kind. */
    @Synchronized
    fun dismiss(notice: Notice) {
        dismissed += notice.alertId
    }

    /** The trip ended or was stopped. */
    @Synchronized
    fun forget() {
        track = emptyList()
        trackKey = ""
        streak = null
    }

    companion object {
        /** Fixes kept: the last ten minutes, at most this many. */
        const val KEPT_SECONDS = 600L
        const val KEPT_FIXES = 120
    }
}
