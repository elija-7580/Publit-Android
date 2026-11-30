// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.LiveMap
import io.github.elija7580.publit.data.ModeFilter
import io.github.elija7580.publit.data.TripSegment
import io.github.elija7580.publit.ui.RailTiles
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Zoomed out to a country or Europe: long-distance trains stay, buses go, the rail network shows. */
class WideMapTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    private fun segment(id: String, mode: String, distance: Double, from: Pair<Double, Double>, to: Pair<Double, Double>, polyline: String = "") = """
        {"trips":[{"tripId":"$id","routeShortName":"$id"}],"mode":"$mode","distance":$distance,
         "from":{"name":"A","lat":${from.first},"lon":${from.second}},"to":{"name":"B","lat":${to.first},"lon":${to.second}},
         "departure":"2026-11-29T20:00:00Z","arrival":"2026-11-29T20:30:00Z","scheduledDeparture":"2026-11-29T20:00:00Z",
         "polyline":"${polyline.replace("\\", "\\\\")}"}"""

    private fun decode(vararg s: String): List<TripSegment> =
        json.decodeFromString(ListSerializer(TripSegment.serializer()), "[" + s.joinToString(",") + "]")

    @Test fun longTripsAreDrawnAndBusesLeftOutZoomedOut() {
        // Vienna to St. Pölten on a 927 km trip, and a city bus.
        val segs = decode(
            segment("RJX 160", "HIGHSPEED_RAIL", 927_000.0, 48.185 to 16.376, 48.208 to 15.624, "sbl\\_z~HkM~tM"),
            segment("13A", "BUS", 5_000.0, 48.19 to 16.35, 48.20 to 16.36, "wel\\wi~HgEgE"),
        )
        val detail = LiveMap.build(segs, ModeFilter(), 4, 50.0)
        assertEquals(setOf("RJX 160", "13A"), detail.tracks.map { it.id }.toSet())
        val wide = LiveMap.build(segs, ModeFilter(), 4, 500.0, overview = true)
        assertEquals(listOf("RJX 160"), wide.tracks.map { it.id })
    }

    @Test fun straightHopAcrossTheCountryIsLeftOut() {
        val segs = decode(segment("NJ 40", "NIGHT_RAIL", 900_000.0, 48.185 to 16.376, 52.52 to 13.37, "sbl\\_z~HktsAvuy@"))
        assertTrue(LiveMap.build(segs, ModeFilter(), 4, 500.0, overview = true).tracks.isEmpty())
    }

    @Test fun railNetworkOnlyZoomedOut() {
        assertTrue(RailTiles.shows(12.0))
        assertTrue(RailTiles.shows(0.5))
        assertFalse(RailTiles.shows(0.05))
        assertFalse(RailTiles.shows(Double.NaN))
        assertTrue(RailTiles.URL.startsWith("https://tiles.openrailwaymap.org/standard/"))
        assertEquals(10f, RailTiles.MAX_ZOOM)
    }
}
