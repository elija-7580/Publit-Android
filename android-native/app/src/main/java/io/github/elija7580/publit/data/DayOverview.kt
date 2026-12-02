// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import java.time.Instant
import java.time.ZoneId

/**
 * Every connection of one day at a glance (iOS DayOverview, like the DB Navigator's day view): the routes
 * from the start of the day (or now) to its end, page by page, and how many leave in each hour.
 */
object DayOverview {
    /** At most this many pages (about 5 routes each). */
    const val MAX_PAGES = 12

    /** From midnight, or from now when the day is today, to the next midnight. */
    fun window(day: Instant, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Pair<Instant, Instant> {
        val date = day.atZone(zone).toLocalDate()
        val midnight = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        val start = if (now.isAfter(midnight)) (if (now.isBefore(end)) now else end) else midnight
        return start to end
    }

    /** Routes leaving in [start, end), each ride once, in departure order; `fetch(cursor)` gives the pages. */
    suspend fun collect(start: Instant, end: Instant, maxPages: Int = MAX_PAGES, fetch: suspend (String?) -> PlanResponse): List<Itinerary> {
        val all = ArrayList<Itinerary>()
        val seen = HashSet<String>()
        var cursor: String? = null
        repeat(maxPages) {
            val res = fetch(cursor)
            res.itineraries.filter { !it.isDetour && !it.isDirect && seen.add(it.routeKey) }.forEach { all += it }
            val next = res.nextPageCursor
            val last = res.itineraries.maxOfOrNull { it.startTime }
            if (next == null || next == cursor || last == null || !last.isBefore(end)) return finish(all, start, end)
            cursor = next
        }
        return finish(all, start, end)
    }

    private fun finish(all: List<Itinerary>, start: Instant, end: Instant) =
        all.filter { !it.startTime.isBefore(start.minusSeconds(60)) && it.startTime.isBefore(end) }
            .sortedWith(compareBy({ it.startTime }, { it.endTime }))

    /** Departures per hour of the day (24 counts). */
    fun perHour(list: List<Itinerary>, zone: ZoneId = ZoneId.systemDefault()): List<Int> {
        val counts = IntArray(24)
        list.forEach { counts[it.startTime.atZone(zone).hour]++ }
        return counts.toList()
    }

    /** The routes by the hour they leave in. */
    fun byHour(list: List<Itinerary>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<Int, List<Itinerary>>> =
        list.groupBy { it.startTime.atZone(zone).hour }.toSortedMap().map { it.key to it.value }
}
