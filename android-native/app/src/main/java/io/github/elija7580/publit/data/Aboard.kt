// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.LatLon
import java.time.Instant
import kotlin.math.cos
import kotlin.math.max

/**
 * "I'm already on board" (Nearby; Aboard.swift on iOS, Publit#326): the trams, buses and trains around you right
 * now, nearest first, so you can pick the one you sit in and plan on from it without first finding its stop and
 * departure. Positions are the same estimates as on the live map (`/map/trips`).
 */
object Aboard {
    /** Vehicles farther away than this are not the one you sit in (GPS and estimated positions both drift). */
    const val RADIUS = 400.0
    const val MAX_SHOWN = 8
    /** Zoom asked from `/map/trips`: close in, with buses and fine shapes. */
    const val ZOOM = 16

    data class Candidate(val vehicle: LiveVehicle, val meters: Double) { val id: String get() = vehicle.id }

    /** A box of [meters] around [here], for the map request. */
    fun box(here: LatLon, meters: Double): Pair<LatLon, LatLon> {
        val dLat = meters / 111_000
        val dLon = meters / (111_000 * max(0.1, cos(Math.toRadians(here.lat))))
        return LatLon(here.lat - dLat, here.lon - dLon) to LatLon(here.lat + dLat, here.lon + dLon)
    }

    /** The vehicles within [radius] of [here] at [t], nearest first, at most [MAX_SHOWN]. */
    fun candidates(tracks: List<VehicleTrack>, here: LatLon, t: Instant, radius: Double = RADIUS): List<Candidate> =
        tracks.mapNotNull { track ->
            val v = track.vehicle(t) ?: return@mapNotNull null
            val d = here.distanceTo(v.coordinate)
            if (d <= radius) Candidate(v, d) else null
        }.sortedWith(compareBy<Candidate>({ it.meters }, { it.id })).take(MAX_SHOWN)

    /** Asks the server for the vehicles around [here] now. */
    suspend fun load(client: TransitousClient, here: LatLon, now: Instant = Instant.now()): List<Candidate> {
        val (lo, hi) = box(here, RADIUS * 1.5)
        val segments = client.mapTrips(lo, hi, ZOOM, now.minusSeconds(LiveMap.LOOK_BACK_SECONDS), now.plusSeconds(300))
        val snapshot = LiveMap.build(segments, ModeFilter(), precision = 5, tolerance = 2.0)
        return candidates(snapshot.tracks, here, now)
    }
}
