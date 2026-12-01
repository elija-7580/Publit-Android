// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.L10n

/**
 * One-tap filters above the routes in Plan (iOS PlanQuickFilter): each switches one route option on or off
 * without opening Route options. Off goes back to the default, not to an earlier custom value.
 */
enum class PlanQuickFilter {
    DIRECT, LESS_WALKING, STEP_FREE, REGIONAL_ONLY, NO_COACHES, BIKE_ALONG;

    val title: String get() = when (this) {
        DIRECT -> L10n.t("Direct only")
        LESS_WALKING -> L10n.t("Less walking")
        STEP_FREE -> L10n.t("Step-free")
        REGIONAL_ONLY -> L10n.t("Without long-distance trains")
        NO_COACHES -> L10n.t("Without long-distance buses")
        BIKE_ALONG -> L10n.t("Bike on board")
    }

    fun isOn(o: RouteOptions): Boolean = when (this) {
        DIRECT -> o.maxTransfers == 0
        LESS_WALKING -> o.maxWalkMinutes <= SHORT_WALK
        STEP_FREE -> o.wheelchair
        REGIONAL_ONLY -> o.regionalOnly
        NO_COACHES -> o.noCoaches
        BIKE_ALONG -> o.bikeAlong
    }

    fun toggled(o: RouteOptions): RouteOptions {
        val on = !isOn(o)
        return when (this) {
            DIRECT -> o.copy(maxTransfers = if (on) 0 else null)
            LESS_WALKING -> o.copy(maxWalkMinutes = if (on) SHORT_WALK else RouteOptions.DEFAULT_WALK)
            STEP_FREE -> o.copy(wheelchair = on)
            REGIONAL_ONLY -> o.copy(regionalOnly = on)
            NO_COACHES -> o.copy(noCoaches = on)
            BIKE_ALONG -> o.copy(bikeAlong = on)
        }
    }

    companion object {
        /** "Less walking": at most this many minutes to the first and from the last stop. */
        const val SHORT_WALK = 10
        /** Switched-on filters first, so what limits the routes is in sight without scrolling the row. */
        fun ordered(o: RouteOptions): List<PlanQuickFilter> = entries.filter { it.isOn(o) } + entries.filter { !it.isOn(o) }
    }
}
