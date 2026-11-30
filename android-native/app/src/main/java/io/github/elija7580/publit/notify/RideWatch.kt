// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.notify

import android.app.NotificationManager
import android.content.Context
import android.location.Location
import io.github.elija7580.publit.PublitApplication
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.RideCheck
import io.github.elija7580.publit.data.RideWatchState
import io.github.elija7580.publit.data.SavedTrip
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

/**
 * On board a started trip: "Wrong vehicle?" (Publit#235) and "Missed your stop?" (Publit#236), port of iOS
 * `RideWatch` (Publit#273). Gets the location fixes the get-off alert already gets (`GetOffService`), keeps
 * the last minutes of them in memory (never stored, never sent), lets `RideCheck` decide, shows the result on
 * the live trip screen and sends one notification per ride and kind. It runs only while the location follows
 * the trip for the get-off alert, and can be turned off in Settings → Started trips.
 */
object RideWatch {
    const val ENABLED_KEY = "rideCheck"
    private const val PREFS = "publit.reminders"
    private const val CONFIRMED = "rideCheckConfirmed"
    private const val ALERTED = "rideCheckAlerted"

    fun isEnabled(ctx: Context): Boolean = ctx.getSharedPreferences("publit", Context.MODE_PRIVATE).getBoolean(ENABLED_KEY, true)

    private val state = RideWatchState()
    private val shown = MutableStateFlow<Map<String, RideWatchState.Notice>>(emptyMap())

    /** By trip ID: only mismatches and riding past the stop. */
    val notices: StateFlow<Map<String, RideWatchState.Notice>> = shown

    /** The vehicle's whole trip when it was loaded for this ride (for "Plan from this vehicle"). */
    fun vehicle(rideKey: String): Leg? = state.vehicle(rideKey)

    fun handle(ctx: Context, fix: Location, trip: SavedTrip, now: Instant = Instant.now()) {
        if (!isEnabled(ctx) || !fix.hasAccuracy() || now.toEpochMilli() - fix.time >= 30_000) return
        val seen = RideCheck.Fix(Instant.ofEpochMilli(fix.time), LatLon(fix.latitude, fix.longitude), fix.accuracy.toDouble())
        when (val step = state.observe(seen, trip.itinerary, now) { isConfirmed(ctx, it) }) {
            RideWatchState.Step.Clear -> clear(trip.id)
            RideWatchState.Step.Keep -> {}
            is RideWatchState.Step.Load -> load(ctx, step)
            is RideWatchState.Step.Tell -> {
                val notice = step.notice
                if (shown.value[trip.id] != notice) shown.value = shown.value + (trip.id to notice)
                if (!listed(ctx, ALERTED, notice.alertId)) {
                    list(ctx, ALERTED, notice.alertId)
                    post(ctx, notice, trip)
                }
            }
        }
    }

    /** "I'm on this vehicle": no more warnings that it is the wrong one for this ride. */
    fun confirm(ctx: Context, tripId: String) {
        val notice = shown.value[tripId] ?: return
        list(ctx, CONFIRMED, notice.rideKey)
        clear(tripId)
    }

    /** The notice is closed by hand (it comes back only for another ride). */
    fun dismiss(tripId: String) {
        shown.value[tripId]?.let { state.dismiss(it) }
        clear(tripId)
    }

    /** The trip was stopped or ended. */
    fun forget(tripId: String) {
        clear(tripId)
        state.forget()
    }

    private fun clear(tripId: String) {
        if (shown.value.containsKey(tripId)) shown.value = shown.value - tripId
    }

    /** Which stops come after yours: the vehicle's whole trip, loaded once for this ride, off the main thread. */
    private fun load(ctx: Context, step: RideWatchState.Step.Load) {
        val app = ctx.applicationContext as? PublitApplication
        if (app == null) { state.loaded(step.rideKey, null); return }
        Thread {
            // Offline or not found: the check goes on without the stops after the exit.
            val vehicle = runCatching { kotlinx.coroutines.runBlocking { app.client.trip(step.tripId) } }.getOrNull()
                ?.legs?.firstOrNull { it.isTransit }
            state.loaded(step.rideKey, vehicle)
        }.start()
    }

    private fun isConfirmed(ctx: Context, rideKey: String) = listed(ctx, CONFIRMED, rideKey)

    private fun entries(ctx: Context, name: String): List<String> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(name, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    private fun listed(ctx: Context, name: String, entry: String) = entries(ctx, name).contains(entry)

    private fun list(ctx: Context, name: String, entry: String) {
        val all = (entries(ctx, name) + entry).takeLast(50)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(name, all.joinToString("\n")).apply()
    }

    /**
     * Only when notifications are allowed already; this never asks. Tapping it opens the trip, where the notice
     * offers "I'm on this vehicle", other routes from here and "Plan from this vehicle".
     */
    private fun post(ctx: Context, notice: RideWatchState.Notice, trip: SavedTrip) {
        if (!TripNotifications.allowed(ctx)) return
        val hint = if (notice.verdict.isMismatch) L10n.t("Tap to confirm your vehicle or find another way.") else L10n.t("Tap for routes from here.")
        val n = TripNotifications.builder(ctx, "reminders", notice.title, notice.message + " " + hint, trip.id).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify("ridecheck|${notice.alertId}".hashCode(), n) }
    }
}
