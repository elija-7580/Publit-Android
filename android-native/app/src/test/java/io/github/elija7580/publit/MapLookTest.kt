// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.CoverageArea
import io.github.elija7580.publit.data.CoverageLevel
import io.github.elija7580.publit.data.LineColors
import io.github.elija7580.publit.data.LineShape
import io.github.elija7580.publit.data.LiveMap
import io.github.elija7580.publit.data.LiveVehicle
import io.github.elija7580.publit.data.ModeFilter
import io.github.elija7580.publit.data.ModeStyle
import io.github.elija7580.publit.data.TripSegment
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The station map looks like Apple Maps' transit view (Dec 2026, same rules and tests as iOS LiveMapTests). */
class MapLookTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    private fun seg(a: String, al: Pair<Double, Double>, ai: Double, b: String, bl: Pair<Double, Double>, bi: Double, mode: String) = """
        {"trips":[{"tripId":"$a$b"}],"mode":"$mode","from":{"name":"$a","stopId":"$a","lat":${al.first},"lon":${al.second},"importance":$ai},
         "to":{"name":"$b","stopId":"$b","lat":${bl.first},"lon":${bl.second},"importance":$bi},
         "departure":"2026-11-29T20:00:00Z","arrival":"2026-11-29T20:05:00Z","scheduledDeparture":"2026-11-29T20:00:00Z"}"""

    /** Importance as MOTIS gives it for Vienna (Hbf 0.0101, Meidling 0.0083), measured 4.12.2026. */
    private val vienna: List<TripSegment> = json.decodeFromString(ListSerializer(TripSegment.serializer()), "[" + listOf(
        seg("Wien Hbf", 48.1852 to 16.3772, 0.0101, "Wien Meidling", 48.1745 to 16.3338, 0.0083, "SUBURBAN"),
        seg("Wien Westbahnhof", 48.1966 to 16.3378, 0.006, "Wien Floridsdorf", 48.2566 to 16.4004, 0.005, "REGIONAL_RAIL"),
        seg("Stephansplatz", 48.2083 to 16.3720, 0.004, "Karlsplatz", 48.2003 to 16.3696, 0.003, "SUBWAY"),
        seg("Tram A", 48.22 to 16.30, 0.5, "Tram B", 48.23 to 16.31, 0.5, "TRAM"),
    ).joinToString(",") + "]")

    @Test fun hubsMarkRailAndOnePrimaryName() {
        val hubs = LiveMap.hubs(vienna, ModeFilter(), 25_000.0)
        assertEquals("Wien Hbf", hubs.first().name)
        assertEquals(listOf("Wien Hbf"), hubs.filter { it.primary }.map { it.name })
        assertTrue(hubs.first { it.name == "Wien Meidling" }.rail)
        assertFalse(hubs.first { it.name == "Stephansplatz" }.rail)
        assertFalse(hubs.any { it.name.startsWith("Tram") })
        assertFalse(hubs.first { it.name == "Karlsplatz" }.labeled)
        assertTrue(hubs.count { it.labeled } <= LiveMap.MAX_HUB_LABELS)
    }

    @Test fun overviewHubsAreFewAndNamed() {
        val hubs = LiveMap.hubs(vienna, ModeFilter(), 60_000.0, LiveMap.Tier.OVERVIEW)
        assertTrue(hubs.all { it.labeled })
        assertTrue(hubs.size <= LiveMap.MAX_OVERVIEW_HUBS)
        assertTrue(hubs.first().primary)
        assertFalse(hubs.any { it.name == "Wien Westbahnhof" })
    }

    @Test fun lineWidthsAreThinLikeApple() {
        assertEquals(4f, LiveMap.lineWidth("SUBURBAN", LiveMap.Tier.DETAIL))
        assertEquals(3f, LiveMap.lineWidth("TRAM", LiveMap.Tier.DETAIL))
        assertEquals(2.5f, LiveMap.lineWidth("BUS", LiveMap.Tier.DETAIL))
        assertEquals(2.25f, LiveMap.lineWidth("SUBWAY", LiveMap.Tier.CITY))
        assertEquals(1.25f, LiveMap.lineWidth("TRAM", LiveMap.Tier.OVERVIEW))
        assertEquals(1f, LiveMap.lineWidth("BUS", LiveMap.Tier.CITY))
        assertEquals(0.8f, LiveMap.lineAlpha(LiveMap.CITY_GREY_HEX, LiveMap.Tier.CITY))
        assertEquals(0.8f, LiveMap.lineAlpha(LiveMap.CITY_GREY_HEX, LiveMap.Tier.CITY, "TRAM"))
        assertEquals(0.55f, LiveMap.lineAlpha(LiveMap.CITY_GREY_HEX, LiveMap.Tier.CITY, "BUS"))
        assertEquals(1f, LiveMap.lineAlpha(LiveMap.CITY_GREY_HEX, LiveMap.Tier.DETAIL, "BUS"))
        assertEquals(0.8f, LiveMap.lineAlpha("E3000F", LiveMap.Tier.CITY, "BUS"))
        assertEquals(1f, LiveMap.lineAlpha("E3000F", LiveMap.Tier.CITY, "TRAM"))
        assertTrue(LiveMap.moves("BUS", LiveMap.Tier.CITY))
        assertFalse(LiveMap.moves("BUS", LiveMap.Tier.OVERVIEW))
        assertEquals(1f, LiveMap.lineAlpha(LiveMap.CITY_GREY_HEX, LiveMap.Tier.DETAIL))
        assertEquals(8f, LiveMap.dotSize(LiveMap.Tier.CITY))
        assertEquals(6f, LiveMap.dotSize(LiveMap.Tier.OVERVIEW))
    }

    @Test fun darkMapColours() {
        assertEquals(LiveMap.RAIL_BLUE_DARK_HEX, LiveMap.strokeHex(LiveMap.RAIL_BLUE_HEX, true))
        assertEquals(LiveMap.CITY_GREY_DARK_HEX, LiveMap.strokeHex(LiveMap.CITY_GREY_HEX, true))
        assertEquals("E3000F", LiveMap.strokeHex("E3000F", true))
        for (mode in listOf("LONG_DISTANCE", "NIGHT_RAIL", "SUBWAY", "TRAM", "SUBURBAN", "REGIONAL_RAIL")) {
            val c = LineColors.RGB.parse(LiveMap.symbolHex(mode, true))
            assertNotNull(c)
            assertTrue(mode, LineColors.contrast(c!!, LineColors.darkSurface) >= LiveMap.MINIMUM_SYMBOL_CONTRAST)
            assertTrue(mode, LineColors.contrast(c, LineColors.RGB(1.0, 1.0, 1.0)) >= 2.5)
            assertEquals(ModeStyle.defaultHex(mode), LiveMap.symbolHex(mode, false))
        }
    }

    @Test fun zoomedOutAsksForMoreTime() {
        assertEquals(300L, LiveMap.windowSeconds(LiveMap.Tier.DETAIL, false))
        assertEquals(900L, LiveMap.windowSeconds(LiveMap.Tier.CITY, false))
        assertEquals(1800L, LiveMap.windowSeconds(LiveMap.Tier.OVERVIEW, false))
        assertEquals(1200L, LiveMap.windowSeconds(LiveMap.Tier.OVERVIEW, true))
    }

    @Test fun crowdedNamesBecomeDots() {
        fun v(id: String, mode: String, lat: Double) = LiveVehicle(id, id, mode, "E3000F", LatLon(lat, 11.57), null, "X", 0, true)
        val out = LiveMap.declutter(listOf(v("bus", "BUS", 48.13701), v("s8", "SUBURBAN", 48.13700), v("tram", "TRAM", 48.1380)), 1.0)
        assertEquals(listOf("bus", "s8", "tram"), out.map { it.id })
        assertTrue(out[0].compact)
        assertFalse(out[1].compact)
        assertFalse(out[2].compact)
        assertTrue(LiveMap.declutter(out.map { it.copy(compact = false) }, 0.01).none { it.compact })
    }

    @Test fun shapeCapKeepsTrains() {
        val pts = listOf(LatLon(48.0, 11.0), LatLon(48.01, 11.0))
        val buses = (0 until LiveMap.MAX_SHAPES).map { LineShape("b$it", "BUS", "8E949C", pts) }
        val kept = LiveMap.capped(buses + LineShape("s1", "SUBURBAN", "3F7BE0", pts))
        assertEquals(LiveMap.MAX_SHAPES, kept.size)
        assertEquals("s1", kept.last().id)
    }

    /** Dec 2026: buses over the whole city view; a bus hop without a shape 6 km long is no line there (iOS LiveMapTests). */
    @Test fun cityViewDrawsBusesButNoLongStraightHops() {
        fun withShape(seg: String, polyline: String) = seg.trimEnd().removeSuffix("}") + ""","polyline":"$polyline"}"""
        val near = withShape(seg("A", 48.20 to 16.30, 0.0, "B", 48.205 to 16.30, 0.0, "BUS"), "_aeeH_rnbBg^?")
        val far = withShape(seg("C", 48.20 to 16.40, 0.0, "D", 48.255 to 16.40, 0.0, "BUS"), "_aeeH_cbcBwvI?")
        val segs = json.decodeFromString(ListSerializer(TripSegment.serializer()), "[$near,$far]")
        val city = LiveMap.build(segs, ModeFilter(), 5, 1.0, tier = LiveMap.Tier.CITY, buses = true)
        assertEquals("the short bus hop stays, the long straight one goes", 1, city.shapes.size)
        val detail = LiveMap.build(segs, ModeFilter(), 5, 1.0, tier = LiveMap.Tier.DETAIL, buses = true)
        assertEquals("close in both stay", 2, detail.shapes.size)
    }

    /** A U shape: the middle of its bounds lies in the gap of the U, the gap's label goes into an arm. */
    @Test fun gapLabelLiesInside() {
        val u = listOf(LatLon(0.0, 0.0), LatLon(0.0, 3.0), LatLon(3.0, 3.0), LatLon(3.0, 2.0),
            LatLon(1.0, 2.0), LatLon(1.0, 1.0), LatLon(3.0, 1.0), LatLon(3.0, 0.0))
        val area = CoverageArea("u", CoverageLevel.NONE, emptyList(), "U", "U", "", null, listOf(u))
        val p = area.labelPoint
        assertNotNull(p)
        assertTrue(area.contains(p!!))
    }
}
