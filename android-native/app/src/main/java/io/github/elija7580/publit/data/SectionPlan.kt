// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.L10n
import java.time.Instant

/** How one section of a journey planned section by section is travelled (SectionMode on iOS, #144). */
enum class SectionMode(val streetMode: String?) {
    TRANSIT(null), WALK("WALK"), BIKE("BIKE"), CAR("CAR");

    val title: String get() = when (this) {
        TRANSIT -> L10n.t("Public transport")
        WALK -> L10n.t("On foot")
        BIKE -> L10n.t("By bike")
        CAR -> L10n.t("By car")
    }
}

/**
 * Plan in sections (SectionPlanModel on iOS): places in order, a way to travel between each two and a stay
 * at the places in between. Each section is searched from when the one in front arrives plus the stay;
 * together they are one route. Pure logic, the screen holds the state.
 */
object SectionPlan {
    const val DEFAULT_STAY = 5
    val STAYS = listOf(0, 5, 10, 15, 30, 60, 120)
    /** Start, destination and up to four places in between. */
    const val MAX_STOPS = 6

    /** What can be taken: leaves at `time` or later, not cancelled, rides only for public transport,
     *  the same rides once, earliest arrival first. */
    fun usable(found: List<Itinerary>, notBefore: Instant, mode: SectionMode): List<Itinerary> {
        val seen = HashSet<String>()
        return found
            .filter { it.legs.isNotEmpty() && !it.startTime.isBefore(notBefore.minusSeconds(30)) && !it.isCancelled }
            .filter { mode != SectionMode.TRANSIT || !it.isDirect }
            .filter { seen.add(it.routeKey) }
            .sortedWith(compareBy<Itinerary>({ it.endTime }, { it.startTime }))
    }

    /** When a section may start: `start` for the first, else the arrival in front plus the stay (minutes); with a set
     *  time to leave ([leaveAt], iOS Stop.leaveAt) that time instead, or the arrival when that is later. */
    fun earliest(index: Int, start: Instant, arrivalBefore: Instant?, stay: Int, leaveAt: Instant? = null): Instant? {
        if (index == 0) return start
        val arrival = arrivalBefore ?: return null
        if (leaveAt != null) return if (leaveAt.isAfter(arrival)) leaveAt else arrival
        return arrival.plusSeconds(stay * 60L)
    }

    /** The whole journey at a glance (iOS SectionPlanModel.Summary): first departure, last arrival, the rides,
     *  the changes between them (also where one section's ride meets the next one's) and the time at the stops. */
    data class Summary(val start: Instant, val end: Instant, val rides: Int, val changes: Int, val stayedSeconds: Long) {
        val durationSeconds: Long get() = end.epochSecond - start.epochSecond
    }

    fun summary(chosen: List<Itinerary>): Summary? {
        val first = chosen.firstOrNull() ?: return null
        val last = chosen.last()
        val rides = chosen.sumOf { r -> r.legs.count { it.isTransit } }
        val stayed = chosen.zipWithNext().sumOf { (a, b) -> maxOf(0L, b.startTime.epochSecond - a.endTime.epochSecond) }
        return Summary(first.startTime, last.endTime, rides, maxOf(0, rides - 1), stayed)
    }

    /** The sections one after the other as one route (RouteBuilder.chain on iOS); null when one does not fit. */
    fun chain(sections: List<Itinerary>): Itinerary? {
        val legs = mutableListOf<Leg>()
        for (s in sections) {
            if (!RouteBuilder.fits(s, legs)) return null
            legs += s.legs
        }
        return RouteBuilder.make(legs)
    }
}
