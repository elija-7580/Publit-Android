// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.DayOverview
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.PlanResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** "Whole day" (iOS PlanUpgradeTests): every connection of a day, page by page, each ride once. */
class DayOverviewTest {
    private val vienna = ZoneId.of("Europe/Vienna")
    private val t0: Instant = Instant.parse("2026-12-02T06:00:00Z")
    private fun place(name: String) = Place(name = name, lat = 48.2, lon = 16.37)
    private fun ride(hours: Double): Itinerary {
        val start = t0.plusSeconds((hours * 3600).toLong())
        val leg = Leg(mode = "BUS", from = place("A"), to = place("B"), duration = 1800, startTime = start, endTime = start.plusSeconds(1800),
            scheduledStartTime = start, routeShortName = "13A", tripId = "t$hours")
        return Itinerary(id = "r$hours", duration = 1800, startTime = start, endTime = start.plusSeconds(1800), transfers = 0, legs = listOf(leg))
    }
    private fun page(hours: List<Double>, next: String?) = PlanResponse(itineraries = hours.map { ride(it) }, nextPageCursor = next)

    @Test fun windowStartsNowTodayAndAtMidnightLater() {
        val now = LocalDateTime.of(2026, 12, 2, 9, 30).atZone(vienna).toInstant()
        val (start, end) = DayOverview.window(now, now, vienna)
        assertEquals(now, start)
        assertEquals(LocalDateTime.of(2026, 12, 3, 0, 0).atZone(vienna).toInstant(), end)
        val (tomorrow, _) = DayOverview.window(now.plusSeconds(86_400), now, vienna)
        assertEquals(LocalDateTime.of(2026, 12, 3, 0, 0).atZone(vienna).toInstant(), tomorrow)
    }

    @Test fun collectsPagesUntilTheEndOfTheDayOnceEach() = runBlocking {
        val calls = ArrayList<String?>()
        val list = DayOverview.collect(t0, t0.plusSeconds(4 * 3600)) { cursor ->
            calls += cursor
            when (cursor) {
                null -> page(listOf(0.0, 1.0), "p2")
                "p2" -> page(listOf(1.0, 2.5), "p3")
                else -> page(listOf(3.5, 5.0), "p4")
            }
        }
        assertEquals(listOf(null, "p2", "p3"), calls)
        assertEquals(listOf(0.0, 1.0, 2.5, 3.5), list.map { (it.startTime.epochSecond - t0.epochSecond) / 3600.0 })
        assertEquals(4, DayOverview.perHour(list, vienna).sum())
    }
}
