// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n

/**
 * When the first ride of a route leaves, for the facts line under a route in the list (wish #34
 * on publit.eu/wuensche; port of iOS `RideDeparture.swift`, Publit#279): the card's times are door
 * to door, so with a walk first the bus or train itself leaves later ("U3 from Marienplatz 10:58").
 * Only worth saying from a walk of `MINIMUM_WALK_SECONDS` on; with less the route's start is the departure.
 */
data class RideDeparture(
    /** Expected departure (live when the feed has it), in the boarding stop's zone. */
    val time: String,
    /** Timetable departure, in the boarding stop's zone. */
    val scheduledTime: String,
    /** Minutes late by live data; 0 when on time, early or without live data. */
    val delayMinutes: Int,
    val isLive: Boolean,
    val isCancelled: Boolean,
) {
    /** The short delay mark after the time ("+3"), as in the live trip bar. */
    val delayMark: String? get() = if (delayMinutes > 0 && !isCancelled) "+$delayMinutes" else null

    /** "Departs at 11:01, live, 3 minutes late" for TalkBack. */
    val spoken: String
        get() {
            val parts = arrayListOf(L10n.f("Departs at %@", time))
            if (isCancelled) parts += L10n.t("cancelled")
            else if (isLive) parts += if (delayMinutes > 0) L10n.f("live, %lld minutes late", delayMinutes) else L10n.t("live, on time")
            return parts.joinToString(", ")
        }

    companion object {
        /** From this walk on the line shows the ride's own departure. */
        const val MINIMUM_WALK_SECONDS = 120

        /** Walking (or other non-transit) time before the first ride. */
        fun walkSeconds(it: Itinerary): Int = it.legs.takeWhile { l -> !l.isTransit }.sumOf { l -> l.duration }

        /**
         * The first ride's departure, or null for a walk-only route or when the walk is too short to matter.
         * `live` is false while offline: the last live time is then not shown as live.
         */
        fun make(it: Itinerary, live: Boolean = true): RideDeparture? {
            val leg = it.transitLegs.firstOrNull() ?: return null
            if (walkSeconds(it) < MINIMUM_WALK_SECONDS) return null
            val isLive = live && leg.realTime
            return RideDeparture(
                time = Fmt.time(leg.startTime, leg.from.tz),
                scheduledTime = Fmt.time(leg.scheduledStartTime ?: leg.startTime, leg.from.tz),
                delayMinutes = if (isLive) maxOf(0, leg.delayMinutes) else 0,
                isLive = isLive,
                isCancelled = leg.cancelled == true,
            )
        }
    }
}
