// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.LineShape
import io.github.elija7580.publit.data.LiveMap
import io.github.elija7580.publit.data.ModeFilter
import io.github.elija7580.publit.data.ModeGroup
import io.github.elija7580.publit.data.ModeStyle
import io.github.elija7580.publit.data.ModeSymbol
import io.github.elija7580.publit.data.PolylineRuler
import io.github.elija7580.publit.data.VehicleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Mode → icon, colour, label and filter group for every mode MOTIS (Transitous) sends, and for the GTFS route
 * types behind them. The tables below copy MOTIS/nigiri (nigiri src/loader/gtfs/route.cc `to_clasz`, motis
 * src/timetable/clasz_to_mode.cc and modes_to_clasz_mask.cc), so a wrong mapping in the app shows up here.
 */
class ModeMappingTest {
    private data class Expect(val symbol: ModeSymbol, val group: ModeGroup?)

    /** Every value of the MOTIS Mode enum (openapi.yaml); group null = street mode, never filtered. */
    private val motisModes = mapOf(
        "WALK" to Expect(ModeSymbol.WALK, null),
        "BIKE" to Expect(ModeSymbol.BIKE, null),
        "RENTAL" to Expect(ModeSymbol.BIKE, null),
        "CAR" to Expect(ModeSymbol.CAR, null),
        "HGV" to Expect(ModeSymbol.CAR, null),
        "CAR_PARKING" to Expect(ModeSymbol.CAR, null),
        "CAR_DROPOFF" to Expect(ModeSymbol.CAR, null),
        "ODM" to Expect(ModeSymbol.CAR, ModeGroup.OTHER),
        "RIDE_SHARING" to Expect(ModeSymbol.CAR, ModeGroup.OTHER),
        "FLEX" to Expect(ModeSymbol.BUS, ModeGroup.BUS),
        "TRAM" to Expect(ModeSymbol.TRAM, ModeGroup.TRAM),
        "SUBWAY" to Expect(ModeSymbol.SUBWAY, ModeGroup.SUBWAY),
        "FERRY" to Expect(ModeSymbol.FERRY, ModeGroup.FERRY),
        "AIRPLANE" to Expect(ModeSymbol.AIRPLANE, ModeGroup.OTHER),
        "BUS" to Expect(ModeSymbol.BUS, ModeGroup.BUS),
        "COACH" to Expect(ModeSymbol.BUS, ModeGroup.BUS),
        "RAIL" to Expect(ModeSymbol.TRAIN, ModeGroup.TRAIN),
        "HIGHSPEED_RAIL" to Expect(ModeSymbol.TRAIN, ModeGroup.TRAIN),
        "LONG_DISTANCE" to Expect(ModeSymbol.TRAIN, ModeGroup.TRAIN),
        "NIGHT_RAIL" to Expect(ModeSymbol.TRAIN, ModeGroup.TRAIN),
        "REGIONAL_FAST_RAIL" to Expect(ModeSymbol.TRAIN, ModeGroup.TRAIN),
        "REGIONAL_RAIL" to Expect(ModeSymbol.TRAIN, ModeGroup.TRAIN),
        "SUBURBAN" to Expect(ModeSymbol.SUBURBAN, ModeGroup.SUBURBAN),
        "FUNICULAR" to Expect(ModeSymbol.CABLE_CAR, ModeGroup.OTHER),
        "AERIAL_LIFT" to Expect(ModeSymbol.CABLE_CAR, ModeGroup.OTHER),
        "OTHER" to Expect(ModeSymbol.OTHER, ModeGroup.OTHER),
        // Deprecated names: METRO is S-Bahn (kSuburban) from API < 5, AREAL_LIFT the old AERIAL_LIFT.
        "AREAL_LIFT" to Expect(ModeSymbol.CABLE_CAR, ModeGroup.OTHER),
        "METRO" to Expect(ModeSymbol.SUBURBAN, ModeGroup.SUBURBAN),
        "CABLE_CAR" to Expect(ModeSymbol.CABLE_CAR, ModeGroup.OTHER),
    )

    /** nigiri's vehicle classes and the mode MOTIS API v6 answers with for each (`to_mode`). */
    private val claszToMode = mapOf(
        "kAir" to "AIRPLANE", "kHighSpeed" to "HIGHSPEED_RAIL", "kLongDistance" to "LONG_DISTANCE", "kCoach" to "COACH",
        "kNight" to "NIGHT_RAIL", "kRideSharing" to "RIDE_SHARING", "kRegional" to "REGIONAL_RAIL", "kSuburban" to "SUBURBAN",
        "kSubway" to "SUBWAY", "kTram" to "TRAM", "kBus" to "BUS", "kShip" to "FERRY", "kODM" to "ODM",
        "kFunicular" to "FUNICULAR", "kAerialLift" to "AERIAL_LIFT", "kOther" to "OTHER",
    )

    /** The classes a requested mode lets through on the server (`to_clasz_mask`). */
    private fun requested(mode: String): Set<String> = when (mode) {
        "TRANSIT" -> claszToMode.keys
        "TRAM" -> setOf("kTram"); "SUBWAY" -> setOf("kSubway"); "FERRY" -> setOf("kShip"); "AIRPLANE" -> setOf("kAir")
        "BUS" -> setOf("kBus"); "COACH" -> setOf("kCoach")
        "RAIL" -> setOf("kHighSpeed", "kLongDistance", "kNight", "kRegional", "kSuburban", "kSubway")
        "HIGHSPEED_RAIL" -> setOf("kHighSpeed"); "LONG_DISTANCE" -> setOf("kLongDistance"); "NIGHT_RAIL" -> setOf("kNight")
        "RIDE_SHARING" -> setOf("kRideSharing"); "REGIONAL_FAST_RAIL", "REGIONAL_RAIL" -> setOf("kRegional")
        "SUBURBAN", "METRO" -> setOf("kSuburban"); "ODM" -> setOf("kODM")
        "CABLE_CAR", "FUNICULAR" -> setOf("kFunicular"); "AERIAL_LIFT", "AREAL_LIFT" -> setOf("kAerialLift")
        "OTHER" -> setOf("kOther")
        else -> emptySet()
    }

    /** GTFS route_type (basic and extended) → nigiri class, as in nigiri's `to_clasz`. */
    private fun claszOf(routeType: Int): String = when (routeType) {
        0 -> "kTram"; 1 -> "kSubway"; 2 -> "kRegional"; 3 -> "kBus"; 4 -> "kShip"; 5 -> "kFunicular"
        6 -> "kAerialLift"; 7 -> "kFunicular"; 11 -> "kBus"; 12 -> "kOther"
        100 -> "kRegional"; 101 -> "kHighSpeed"; 102 -> "kLongDistance"; 103 -> "kRegional"; 104 -> "kLongDistance"
        105 -> "kNight"; 106, 107, 108 -> "kRegional"; 109 -> "kSuburban"; 110, 111, 112, 113 -> "kRegional"
        114 -> "kLongDistance"; 115 -> "kRegional"; 116 -> "kFunicular"; 117 -> "kRegional"
        200, 201, 202 -> "kCoach"; 203, 204 -> "kBus"; 205, 206, 207 -> "kCoach"; 208 -> "kBus"; 209 -> "kCoach"
        400, 401, 402 -> "kSubway"; 403, 404 -> "kSuburban"; 405 -> "kOther"
        in 700..714 -> "kBus"; 715 -> "kODM"; 716, 800 -> "kBus"
        in 900..906 -> "kTram"; 1000 -> "kShip"; 1100 -> "kAir"; 1200 -> "kShip"
        1300, 1301, 1302 -> "kAerialLift"; 1303 -> "kOther"; 1304 -> "kAerialLift"; 1305 -> "kOther"; 1306, 1307 -> "kAerialLift"
        1400 -> "kFunicular"; in 1500..1507 -> "kODM"; 1551 -> "kRideSharing"; 1700, 1702 -> "kOther"
        in 1001..1099 -> "kShip"; in 1101..1199 -> "kAir"; in 1201..1299 -> "kShip"
        else -> "kOther"
    }

    private fun modeOf(routeType: Int) = claszToMode.getValue(claszOf(routeType))

    @Test
    fun `every MOTIS mode has its own icon, group and street flag`() {
        for ((mode, want) in motisModes) {
            assertEquals("symbol of $mode", want.symbol, ModeStyle.symbol(mode))
            assertEquals("transit flag of $mode", want.group != null, ModeStyle.isTransit(mode))
            want.group?.let { assertEquals("group of $mode", it, ModeGroup.of(mode)) }
        }
    }

    @Test
    fun `walking, cycling, flights and taxis no longer show a train or a mountain`() {
        assertEquals(ModeSymbol.WALK, ModeStyle.symbol("WALK"))
        assertEquals(ModeSymbol.BIKE, ModeStyle.symbol("BIKE"))
        assertEquals(ModeSymbol.AIRPLANE, ModeStyle.symbol("AIRPLANE"))
        assertEquals(ModeSymbol.CAR, ModeStyle.symbol("ODM"))
    }

    @Test
    fun `extended GTFS route types get the icon and group of their kind`() {
        val cases = mapOf(
            ModeSymbol.TRAIN to listOf(2, 100, 101, 102, 103, 104, 105, 106, 107, 108, 110, 111, 112, 113, 114, 115, 117),
            ModeSymbol.SUBURBAN to listOf(109, 403, 404),
            ModeSymbol.SUBWAY to listOf(1, 400, 401, 402),
            ModeSymbol.BUS to listOf(3, 11, 200, 201, 202, 203, 204, 205, 206, 207, 208, 209, 800) + (700..714) + 716,
            ModeSymbol.TRAM to listOf(0) + (900..906),
            ModeSymbol.FERRY to listOf(4, 1000, 1200),
            ModeSymbol.AIRPLANE to listOf(1100),
            ModeSymbol.CABLE_CAR to listOf(5, 6, 7, 116, 1300, 1301, 1302, 1304, 1306, 1307, 1400),
            ModeSymbol.CAR to listOf(715, 1551) + (1500..1507),
            ModeSymbol.OTHER to listOf(12, 405, 1303, 1305, 1700, 1702),
        )
        for ((symbol, types) in cases) for (t in types) {
            val mode = modeOf(t)
            assertEquals("route_type $t ($mode)", symbol, ModeStyle.symbol(mode))
            assertTrue("route_type $t is transit", ModeStyle.isTransit(mode))
        }
        assertEquals(ModeGroup.SUBURBAN, ModeGroup.of(modeOf(109)))
        assertEquals(ModeGroup.BUS, ModeGroup.of(modeOf(200)))
        assertEquals(ModeGroup.SUBWAY, ModeGroup.of(modeOf(401)))
        assertEquals(ModeGroup.TRAM, ModeGroup.of(modeOf(900)))
        assertEquals(ModeGroup.FERRY, ModeGroup.of(modeOf(1000)))
        assertEquals(ModeGroup.OTHER, ModeGroup.of(modeOf(1300)))
        assertEquals(ModeGroup.OTHER, ModeGroup.of(modeOf(1400)))
    }

    @Test
    fun `each group asks the server for exactly the vehicles it shows`() {
        for (g in ModeGroup.entries) {
            val asked = g.apiModes.flatMap(::requested).toSet()
            val shown = claszToMode.filterValues { ModeGroup.of(it) == g }.keys
            assertEquals("server classes for $g", shown, asked)
        }
    }

    @Test
    fun `train only no longer brings S-Bahn and metro, metro only no longer S-Bahn`() {
        val train = ModeFilter(setOf(ModeGroup.TRAIN)).apiValue!!.split(",")
        assertFalse("RAIL" in train)
        assertTrue(train.flatMap(::requested).none { it == "kSuburban" || it == "kSubway" })
        val metro = ModeFilter(setOf(ModeGroup.SUBWAY)).apiValue!!.split(",")
        assertEquals(listOf("SUBWAY"), metro)
    }

    @Test
    fun `a filter with one group lets only that group and street modes through`() {
        for (only in ModeGroup.entries) {
            val f = ModeFilter(setOf(only))
            for ((mode, want) in motisModes) assertEquals("$mode with only $only", want.group == null || want.group == only, f.allows(mode))
            for (t in listOf(0, 1, 2, 3, 4, 7, 101, 109, 200, 401, 404, 700, 715, 900, 1000, 1100, 1300, 1400, 1700)) {
                val mode = modeOf(t)
                assertEquals("route_type $t ($mode) with only $only", ModeGroup.of(mode) == only, f.allows(mode))
            }
        }
    }

    @Test
    fun `old METRO answers look like S-Bahn everywhere`() {
        assertEquals(ModeStyle.label("SUBURBAN"), ModeStyle.label("METRO"))
        assertEquals(ModeStyle.defaultHex("SUBURBAN"), ModeStyle.defaultHex("METRO"))
    }

    @Test
    fun `chips show the icon of their group`() {
        assertEquals(ModeSymbol.CABLE_CAR, ModeGroup.OTHER.symbol)
        for (g in ModeGroup.entries - ModeGroup.OTHER) assertEquals(g.toString(), ModeStyle.symbol(g.mode), g.symbol)
    }

    private fun track(id: String, mode: String): VehicleTrack {
        val start = Instant.parse("2026-11-29T10:00:00Z")
        val ruler = PolylineRuler(listOf(LatLon(48.20, 16.37), LatLon(48.21, 16.38)))
        return VehicleTrack(id, id, mode, "2973CC", true, listOf(VehicleTrack.Piece(start, start.plusSeconds(600), ruler, "Next", 0)))
    }

    @Test
    fun `map vehicles and lines follow the chips without waiting for the next load`() {
        val tracks = listOf(track("bus", "BUS"), track("s", "SUBURBAN"), track("ice", "HIGHSPEED_RAIL"), track("u", "SUBWAY"))
        val t = Instant.parse("2026-11-29T10:05:00Z")
        val min = LatLon(48.0, 16.0); val max = LatLon(48.5, 16.5)
        assertEquals(4, LiveMap.vehicles(tracks, t, min, max).size)
        assertEquals(listOf("ice"), LiveMap.vehicles(tracks, t, min, max, ModeFilter(setOf(ModeGroup.TRAIN))).map { it.id })
        assertEquals(setOf("s", "u"), LiveMap.vehicles(tracks, t, min, max, ModeFilter(setOf(ModeGroup.SUBURBAN, ModeGroup.SUBWAY))).map { it.id }.toSet())
        val shapes = listOf(LineShape("a", "BUS", "2973CC", emptyList()), LineShape("b", "TRAM", "CC2633", emptyList()))
        assertEquals(listOf("b"), LiveMap.shapes(shapes, ModeFilter(setOf(ModeGroup.TRAM))).map { it.id })
        assertEquals(2, LiveMap.shapes(shapes, ModeFilter()).size)
    }
}
