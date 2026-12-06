// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.LiveMap
import io.github.elija7580.publit.data.ModeStyle
import io.github.elija7580.publit.data.RouteStyled
import io.github.elija7580.publit.data.TrainBrand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trains without colours in their feed get their operator's own (5.12.2026, same cases as iOS TrainBrandTests). */
class TrainBrandTest {
    private data class Ride(
        override val mode: String = "SUBURBAN",
        override val routeColor: String? = null,
        override val routeTextColor: String? = null,
        override val routeShortName: String? = null,
        override val displayName: String? = null,
        override val brandAgency: String? = "OEBB Personenverkehr AG Kundenservice",
        override val brandTripId: String? = "20261205_10:12_at-Railway-Current-Reference-Data-2026_220.TA.1-S3-W-j26-1.55.H",
    ) : RouteStyled

    @Test fun viennaSBahnIsBlueAndS45Green() {
        assertEquals(TrainBrand.AUSTRIAN_S_BAHN, Ride(routeShortName = "S3").lineColors.background)
        assertEquals(TrainBrand.VIENNA_S45, Ride(routeShortName = "S45").lineColors.background)
        assertEquals(TrainBrand.AUSTRIAN_S_BAHN, Ride(mode = "REGIONAL_RAIL", routeShortName = "S2").lineColors.background)
    }

    @Test fun railjetIsOebbRedAndNightjetBlue() {
        assertEquals(TrainBrand.OEBB_RED, Ride(mode = "HIGHSPEED_RAIL", routeShortName = "RJX 165").lineColors.background)
        assertEquals(TrainBrand.NIGHTJET, Ride(mode = "NIGHT_RAIL", routeShortName = "NJ 40466").lineColors.background)
        assertEquals("17707F", Ride(mode = "REGIONAL_RAIL", routeShortName = "REX 2514").lineColors.background)
    }

    @Test fun feedColourAlwaysWinsAndOthersUnchanged() {
        assertEquals("E3000F", Ride(routeColor = "e3000f", routeShortName = "S3").lineColors.background)
        val german = Ride(routeShortName = "S1", brandAgency = "DB Regio AG", brandTripId = "20261205_10:12_de-DELFI_123")
        assertEquals(TrainBrand.GERMAN_S_BAHN, german.lineColors.background)
        val swiss = Ride(routeShortName = "S12", brandAgency = "SBB", brandTripId = "20261205_10:12_ch-opentransportdata_1")
        assertEquals(ModeStyle.defaultHex("SUBURBAN"), swiss.lineColors.background)
        assertNull(TrainBrand.hex("BUS", "S3", null, null, "ÖBB-Postbus"))
    }

    @Test fun countryFromFeedIds() {
        assertEquals("at", TrainBrand.country("at-Railway-Current-Reference-Data-2026_3-R44-N", null))
        assertEquals("de", TrainBrand.country(null, "20261205_01:42_de-DELFI_x"))
        assertNull(TrainBrand.country("12345", null))
        assertTrue(TrainBrand.isOebb("ÖBB-Personenverkehr AG"))
        assertTrue(TrainBrand.isSLine("S45"))
        assertFalse(TrainBrand.isSLine("SZ"))
        assertFalse(TrainBrand.isSLine("SBAHN"))
    }

    @Test fun mapUsesTheSameColours() {
        val at = "20261205_10:12_at-Railway-Current-Reference-Data-2026_1"
        assertEquals(TrainBrand.VIENNA_S45, LiveMap.colorHex(null, "SUBURBAN", LiveMap.Tier.CITY, "S45", at))
        assertEquals(TrainBrand.AUSTRIAN_S_BAHN, LiveMap.colorHex(null, "SUBURBAN", LiveMap.Tier.DETAIL, "S7", at))
        assertEquals(TrainBrand.OEBB_RED, LiveMap.colorHex(null, "HIGHSPEED_RAIL", LiveMap.Tier.OVERVIEW, "RJ 252", at))
        assertEquals("17707F", LiveMap.colorHex(null, "REGIONAL_RAIL", LiveMap.Tier.CITY, "R 5", "x_it-trenord_1"))
        assertEquals("1D3F8F", LiveMap.colorHex(null, "REGIONAL_RAIL", LiveMap.Tier.DETAIL, "IC 3037", "x_nl-ns_1"))
        assertNotEquals("trams keep their colour over a city (Dec 2026)", LiveMap.CITY_GREY_HEX, LiveMap.colorHex(null, "TRAM", LiveMap.Tier.CITY, "S1", at))
    }
}
