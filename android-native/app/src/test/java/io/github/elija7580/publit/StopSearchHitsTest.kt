// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.GeocodeMatch
import io.github.elija7580.publit.data.StopSearchHits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nearby's own stop search (Publit#337, iOS `testStopSearchOnNearbyListsStopsFirstAndFew`). */
class StopSearchHitsTest {
    private fun stop(i: Int) = GeocodeMatch(type = "STOP", name = "Stop $i", id = "s$i", lat = 48.2, lon = 16.37)

    @Test fun stopsFirstAndFew() {
        val place = GeocodeMatch(type = "PLACE", name = "Rathaus Café", id = "p", lat = 48.2, lon = 16.37)
        val stops = (1..8).map(::stop)
        val shown = StopSearchHits.shown(listOf(place) + stops)
        assertEquals(StopSearchHits.LIMIT, shown.size)
        assertTrue(shown.all { it.isStop })
        assertEquals(listOf("s1", "p"), StopSearchHits.shown(listOf(place, stops[0])).map { it.id })
    }
}
