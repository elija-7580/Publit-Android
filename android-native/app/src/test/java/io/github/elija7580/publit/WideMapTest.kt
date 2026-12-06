// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.LiveMap
import io.github.elija7580.publit.data.ModeFilter
import io.github.elija7580.publit.data.ModeStyle
import io.github.elija7580.publit.data.TripSegment
import io.github.elija7580.publit.ui.RailTiles
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

    /** Zoomed out over a city (Dec 2026): every line in its own colour, every vehicle moves (before trams/buses grey and still). */
    @Test fun cityViewDrawsEveryLineButMovesOnlyTrains() {
        val segs = decode(
            segment("RJX 160", "HIGHSPEED_RAIL", 927_000.0, 48.185 to 16.376, 48.208 to 15.624, "sbl\\_z~HkM~tM"),
            segment("13A", "BUS", 5_000.0, 48.19 to 16.35, 48.20 to 16.36, "wel\\wi~HgEgE"),
            segment("S1", "SUBURBAN", 5_000.0, 48.19 to 16.35, 48.20 to 16.36, "wel\\wi~HgEgE"),
        )
        val city = LiveMap.build(segs, ModeFilter(), 4, 50.0, tier = LiveMap.Tier.CITY, buses = true)
        assertEquals(setOf("RJX 160", "13A", "S1"), city.tracks.map { it.id }.toSet())
        assertNotEquals(LiveMap.CITY_GREY_HEX, city.shapes.first { it.mode == "BUS" }.colorHex)
        assertEquals("as on its badge", ModeStyle.defaultHex("SUBURBAN"), city.shapes.first { it.mode == "SUBURBAN" }.colorHex)
        assertFalse(LiveMap.build(segs, ModeFilter(), 4, 50.0, tier = LiveMap.Tier.CITY, buses = false).shapes.any { it.mode == "BUS" })
        assertEquals("E3000F", LiveMap.colorHex("e3000f", "SUBWAY", LiveMap.Tier.CITY))
    }

    /** The big stations are named once each; the same station under two names is one, with the shorter name. */
    @Test fun cityViewNamesTheBigStations() {
        fun seg(a: String, al: Pair<Double, Double>, ai: Double, b: String, bl: Pair<Double, Double>, bi: Double, mode: String = "SUBURBAN") = """
            {"trips":[{"tripId":"$a$b"}],"mode":"$mode","from":{"name":"$a","stopId":"$a","lat":${al.first},"lon":${al.second},"importance":$ai},
             "to":{"name":"$b","stopId":"$b","lat":${bl.first},"lon":${bl.second},"importance":$bi},
             "departure":"2026-11-29T20:00:00Z","arrival":"2026-11-29T20:05:00Z","scheduledDeparture":"2026-11-29T20:00:00Z"}"""
        val segs = decode(
            seg("Wien Hauptbahnhof", 48.1850 to 16.3760, 0.067, "Wien Meidling", 48.1745 to 16.3338, 0.055),
            seg("Wien Hbf", 48.1852 to 16.3772, 0.067, "Wien Quartier Belvedere", 48.1915 to 16.3800, 0.01),
            seg("Tram A", 48.20 to 16.30, 0.5, "Tram B", 48.21 to 16.31, 0.5, mode = "TRAM"),
        )
        val hubs = LiveMap.hubs(segs, ModeFilter(), 20_000.0)
        assertEquals(listOf("Wien Hbf", "Wien Meidling", "Wien Quartier Belvedere"), hubs.map { it.name })
        assertTrue(hubs[0].labeled && hubs[1].labeled)
        assertFalse(hubs[2].labeled)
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
