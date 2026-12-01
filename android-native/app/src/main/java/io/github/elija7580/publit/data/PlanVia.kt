// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon

/**
 * A station the routes must pass through (wish #35 "Via", iOS PlanVia), and how long to stay there at least.
 * 0 minutes: riding through it counts (a train that stops there and goes on). Sent as `via` and `viaMinimumStay`.
 */
data class PlanVia(val name: String, val stopId: String, val stayMinutes: Int = 0) {
    companion object {
        val stayChoices = listOf(0, 5, 10, 15, 30, 60, 120, 180)

        /** "Ride through", "Stay at least 15 min", "Stay at least 2 h". */
        fun stayTitle(minutes: Int): String =
            if (minutes == 0) L10n.t("Ride through") else L10n.f("Stay at least %@", Fmt.duration(minutes * 60))

        /** The closest stop within 1.2 km of a place that is not a stop itself; null when there is none. */
        fun nearest(stops: List<MapStop>, to: LatLon): MapStop? =
            stops.map { it to it.coordinate.distanceTo(to) }.filter { it.second <= 1200.0 }.minByOrNull { it.second }?.first
    }
}
