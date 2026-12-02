// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.notify

import android.app.NotificationManager
import android.content.Context
import android.location.Location
import io.github.elija7580.publit.PublitApplication
import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.RideCheck
import io.github.elija7580.publit.data.RouteOptions
import io.github.elija7580.publit.data.RunSwitch
import io.github.elija7580.publit.data.SavedTrip
import io.github.elija7580.publit.data.TripStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

/**
 * On a started trip: you caught an earlier (or later) run of the same line than planned, and the live trip follows
 * it by itself (port of iOS `RunSwitchWatch`, Publit#306). From the same location fixes as the get-off alert and
 * "Wrong vehicle?" (kept in memory only). The departures at the boarding stop say which run it is; its trip is
 * loaded, the rest of the way is planned again from where it gets off, and the trip is switched: times, get-off
 * reminders, the live notification and the watch (both follow `showLive`). The live trip screen says so with
 * "Back to the planned connection"; one notification goes out. Off together with "Wrong vehicle and missed stop".
 */
object RunSwitchWatch {
    /** The last switch of a trip, for the card on the live trip screen. `previous`: the trip before, for undo. */
    data class Switched(val kind: RunSwitch.Kind, val lineName: String, val departure: Instant, val arrival: Instant,
                        val tz: String?, val previous: Itinerary, val runTripId: String, val legKey: String, val at: Instant) {
        val title: String get() = RunSwitch.title(kind, lineName)
        val message: String get() = RunSwitch.message(lineName, Fmt.time(departure, tz), Fmt.time(arrival, tz))
    }

    /** The card stays this long on the live trip screen. */
    const val SHOWN_SECONDS = 15 * 60L
    private const val KEPT_FIXES = 180

    private val shown = MutableStateFlow<Map<String, Switched>>(emptyMap())
    val switched: StateFlow<Map<String, Switched>> = shown

    private val lock = Any()
    private var track: List<RideCheck.Fix> = emptyList()
    private var trackTrip = ""
    @Volatile private var busy = false
    private val tried = HashMap<String, Instant>()
    /** Runs not to switch to by itself (the planned one left), and rides undone by hand (they stay as planned). */
    private val refused = HashSet<String>()
    private val kept = HashSet<String>()

    fun handle(ctx: Context, fix: Location, trip: SavedTrip, now: Instant = Instant.now()) {
        if (!RideWatch.isEnabled(ctx) || !fix.hasAccuracy() || now.toEpochMilli() - fix.time >= 30_000) return
        val app = ctx.applicationContext as? PublitApplication ?: return
        val job: Pair<RunSwitch.Sighting, Leg>
        synchronized(lock) {
            if (trackTrip != trip.id) { trackTrip = trip.id; track = emptyList() }
            val seen = RideCheck.Fix(Instant.ofEpochMilli(fix.time), LatLon(fix.latitude, fix.longitude), fix.accuracy.toDouble())
            track = (track + seen).filter { (now.toEpochMilli() - it.at.toEpochMilli()) / 1000.0 <= RunSwitch.WINDOW_SECONDS }.takeLast(KEPT_FIXES)
            if (busy) return
            var found: Pair<RunSwitch.Sighting, Leg>? = null
            for (index in RunSwitch.ridesToCheck(trip.itinerary, now)) {
                val leg = trip.itinerary.legs[index]
                val key = RideCheck.key(leg)
                if (key in kept) continue
                val s = RunSwitch.sighting(track, leg, index, now) ?: continue
                if (tried[key]?.let { now.epochSecond - it.epochSecond < 60 } == true) return
                tried[key] = now
                found = s to leg
                break
            }
            job = found ?: return
            busy = true
        }
        // Off the main thread: two or three requests.
        Thread {
            try {
                runCatching { kotlinx.coroutines.runBlocking { follow(ctx, app, job.first, job.second, trip) } }
            } finally { busy = false }
        }.start()
    }

    /** "Back to the planned connection": the trip as it was, and that ride is not switched again by itself. */
    fun undo(ctx: Context, store: TripStore, tripId: String) {
        val s = shown.value[tripId] ?: return
        val trip = store.trip(tripId) ?: return
        synchronized(lock) { kept += s.legKey }
        shown.value = shown.value - tripId
        apply(ctx, store, trip, s.previous)
    }

    fun dismiss(tripId: String) { shown.value = shown.value - tripId }

    fun forget(tripId: String) {
        shown.value = shown.value - tripId
        synchronized(lock) { if (trackTrip == tripId) { track = emptyList(); trackTrip = "" } }
    }

    /** The card to show, while it is recent. */
    fun notice(all: Map<String, Switched>, tripId: String, now: Instant = Instant.now()): Switched? =
        all[tripId]?.takeIf { now.epochSecond - it.at.epochSecond < SHOWN_SECONDS }

    private suspend fun follow(ctx: Context, app: PublitApplication, sighting: RunSwitch.Sighting, leg: Leg, trip: SavedTrip) {
        val client = app.client
        val stopId = leg.from.stopId ?: return
        val board = client.departures(stopId, 40, modes = leg.mode, time = sighting.leftBoarding.minusSeconds(600),
            window = 20 * 60, maxAge = 60)
        val deps = synchronized(lock) { board.stopTimes.filter { it.tripId !in refused } }
        val run = RunSwitch.pick(deps, leg, sighting) ?: return
        val loaded = io.github.elija7580.publit.live.LiveOverlay.apply(client.trip(run.tripId), budget = 3000)
        val tripLeg = loaded.legs.firstOrNull { it.isTransit } ?: return
        val (ride, from, to) = RunSwitch.ride(tripLeg, leg) ?: return
        if (!RunSwitch.confirms(ride, sighting)) return
        val route = trip.itinerary
        val index = sighting.legIndex
        var rest: Itinerary? = null
        val dest = route.legs.lastOrNull()?.to
        if (dest != null && route.legs.drop(index + 1).any { l -> l.isTransit }) {
            val o = RouteOptions.load(ctx.getSharedPreferences("publit", Context.MODE_PRIVATE))
            val found = runCatching {
                client.plan(ride.to.coordinate, dest.coordinate, ride.endTime, false, o.maxWalkMinutes * 60, options = o,
                    fromStop = ride.to.stopId).itineraries
            }.getOrNull().orEmpty()
            rest = RunSwitch.rest(io.github.elija7580.publit.live.LiveOverlay.apply(found, budget = 3000), ride, route, index)
        }
        val new = RunSwitch.follow(route, index, ride, run.tripId, from, to, rest) ?: return
        val store = app.trips
        // The trip may have moved on while the answers came in.
        val current = store.trip(trip.id) ?: return
        if (store.state.value.activeId != trip.id || current.itinerary.id != route.id) return
        synchronized(lock) { leg.tripId?.let { refused += it } }
        apply(ctx, store, current, new)
        val info = Switched(sighting.kind, leg.lineName, ride.startTime, new.endTime, new.legs.lastOrNull()?.to?.tz,
            current.itinerary, run.tripId, RideCheck.key(leg), Instant.now())
        shown.value = shown.value + (trip.id to info)
        post(ctx, info, current)
    }

    /** Switches the trip, keeping its name; get-off reminders, the live notification and the watch follow. */
    private fun apply(ctx: Context, store: TripStore, trip: SavedTrip, to: Itinerary) {
        TripNotifications.cancelGetOff(ctx, trip.itinerary)
        RideWatch.forget(trip.id)
        store.reroute(trip.id, to, trip.fromName)
        val updated = store.trip(trip.id) ?: return
        TripNotifications.scheduleGetOff(ctx, updated.itinerary, updated.id)
        TripNotifications.showLive(ctx, updated)
    }

    /** Only when notifications are allowed already; this never asks. */
    private fun post(ctx: Context, info: Switched, trip: SavedTrip) {
        if (!TripNotifications.allowed(ctx)) return
        val n = TripNotifications.builder(ctx, "reminders", info.title, info.message, trip.id).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify("runswitch|${trip.id}|${info.runTripId}".hashCode(), n) }
    }
}
