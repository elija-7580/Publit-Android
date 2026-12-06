// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Crowding
import io.github.elija7580.publit.data.Crowding.Level
import io.github.elija7580.publit.data.CrowdingStore
import io.github.elija7580.publit.data.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Same cases as iOS CrowdingTests. */
class CrowdingTest {
    private val text = """
        D|2026-12-03|2026-12-02
        S|ddr|51.80720|4.66810
        S|gv|52.08080|4.32490
        S|ledn|52.16610|4.48170
        S|ut|52.08942|5.11012
        S|ehv|51.44330|5.48140
        S|hm|51.48470|5.66240
        T|3529|ddr|gv,3,VIRM,8|ledn,4|ut,3|ehv,2|hm,2,VIRM,4
        T|3024|ut|asd,5,?,0
    """.trimIndent()

    private fun leg(agency: String = "NS", number: String? = "3529", tripId: String? = "20261203_08:13_nl-OpenOV_1",
                    mode: String = "REGIONAL_RAIL", from: Pair<Double, Double>, to: Pair<Double, Double>) =
        Leg(mode = mode, from = Place(name = "A", lat = from.first, lon = from.second),
            to = Place(name = "B", lat = to.first, lon = to.second), duration = 600,
            startTime = Instant.parse("2026-12-03T08:09:00Z"), endTime = Instant.parse("2026-12-03T08:35:00Z"),
            scheduledStartTime = Instant.parse("2026-12-03T08:09:00Z"), agencyName = agency, tripId = tripId, tripShortName = number)

    @Test fun parsesStationsAndTrains() {
        val day = Crowding.Day(text)
        assertEquals("2026-12-03", day.date)
        assertEquals(6, day.stations.size)
        assertEquals(listOf("ddr", "gv", "ledn", "ut", "ehv", "hm"), day.trains[3529]?.stations)
        assertEquals(Crowding.Section("ut", Level.FEW, "VIRM", 8), day.trains[3529]?.sections?.get(2))
        assertNull(day.trains[3024]?.sections?.get(0)?.vehicle)
    }

    @Test fun rideTakesBusiestSectionAndBoardingLength() {
        val day = Crowding.Day(text)
        assertEquals(Crowding.Info(Level.STANDING, "VIRM", 8, false), day.info(3529, LatLon(52.0812, 4.3245), LatLon(52.0901, 5.1102)))
        assertEquals(Crowding.Info(Level.MANY, "VIRM", 8, true), day.info(3529, LatLon(52.0901, 5.1102), LatLon(51.4847, 5.6624)))
        assertNull(day.info(3529, LatLon(52.37, 4.90), LatLon(52.09, 5.11)))
        assertNull(day.info(3529, LatLon(52.0901, 5.1102), LatLon(52.0812, 4.3245)))
        assertNull(day.info(9999, LatLon(52.0812, 4.3245), LatLon(52.0901, 5.1102)))
    }

    @Test fun onlyNsTrainsWithPlainNumbers() {
        val a = 52.08 to 4.32; val b = 52.09 to 5.11
        assertEquals(3529, Crowding.trainNumber(leg(from = a, to = b)))
        assertNull(Crowding.trainNumber(leg(agency = "Arriva", from = a, to = b)))
        assertNull(Crowding.trainNumber(leg(number = "IC 3529", from = a, to = b)))
        assertNull(Crowding.trainNumber(leg(number = null, from = a, to = b)))
    }

    @Test fun operatingDayFromTripIdOrAmsterdamDate() {
        val a = 52.08 to 4.32; val b = 52.09 to 5.11
        assertEquals("2026-12-02", Crowding.operatingDay(leg(tripId = "20261202_24:13_nl-OpenOV_1", from = a, to = b)))
        assertEquals("2026-12-03", Crowding.operatingDay(leg(tripId = null, from = a, to = b)))
    }

    @Test fun storeKeepsDayAndAnswersForLeg() {
        CrowdingStore.dir = kotlin.io.path.createTempDirectory().toFile()
        assertFalse(CrowdingStore.install("D|2026-12-03|x\n"))
        assertTrue(CrowdingStore.install(text))
        assertEquals(Level.STANDING, CrowdingStore.info(leg(from = 52.0812 to 4.3245, to = 52.0901 to 5.1102))?.level)
    }

    private val swiss = """
        D|2026-12-06|2026-12-06
        S|8503000|47.37818|8.54021
        S|8503016|47.45000|8.56236
        S|8507000|46.94883|7.43913
        S|8507100|46.75468|7.62948
        T|824|8503016|8503000,2|8507000,3|8507100,3
    """.trimIndent()

    @Test fun swissTrainsByFeedAndMode() {
        val zh = 47.3782 to 8.5402; val be = 46.9488 to 7.4391
        val id = "20261206_14:47_ch-opentransportdataswiss26_.ojp-91-8-E.1.TA.1742.j26"
        val ic = leg(agency = "Schweizerische Bundesbahnen SBB", number = "824", tripId = id, mode = "LONG_DISTANCE", from = zh, to = be)
        assertEquals("ch", Crowding.dayProvider(ic)?.path)
        assertEquals(824, Crowding.trainNumber(ic))
        assertEquals("2026-12-06", Crowding.operatingDay(ic, "Europe/Zurich"))
        assertNull(Crowding.dayProvider(leg(agency = "PostAuto", number = "824", tripId = id, mode = "BUS", from = zh, to = be)))
        assertNull(Crowding.dayProvider(leg(agency = "DB", number = "824", tripId = "20261206_14:47_de-DELFI_1", from = zh, to = be)))

        CrowdingStore.dir = kotlin.io.path.createTempDirectory().toFile()
        assertTrue(CrowdingStore.install(swiss, "ch"))
        assertEquals(Crowding.Info(Level.FEW, null, 0, false, Crowding.Source.SWITZERLAND), CrowdingStore.info(ic))
    }

    @Test fun enturJourneyAndLiveLevels() {
        val oslo = 59.9104 to 10.7550; val ski = 59.7190 to 10.8360
        val l = leg(agency = "Vy", number = null, tripId = "20261206_15:00_no-Entur_VYG:ServiceJourney:1141-HVK_443020-R", from = oslo, to = ski)
        assertEquals("VYG:ServiceJourney:1141-HVK_443020-R" to "2026-12-06", Crowding.Entur.journey(l))
        assertNull(Crowding.dayProvider(l))
        assertTrue(CrowdingStore.covers(l))
        assertNull(Crowding.Entur.journey(leg(tripId = "20261206_15:00_nl-OpenOV_1", from = oslo, to = ski)))

        val json = """
            {"data":{"serviceJourney":{"estimatedCalls":[
             {"quay":{"latitude":59.922325,"longitude":10.678694},"occupancyStatus":"standingRoomOnly"},
             {"quay":{"latitude":59.9104,"longitude":10.754999},"occupancyStatus":"manySeatsAvailable"},
             {"quay":{"latitude":59.8000,"longitude":10.8000},"occupancyStatus":"fewSeatsAvailable"},
             {"quay":{"latitude":59.7190,"longitude":10.8360},"occupancyStatus":"noData"}]}}}
        """.trimIndent()
        val calls = Crowding.Entur.calls(json)!!
        assertEquals(4, calls.size)
        assertNull(calls[3].level)
        assertEquals(Crowding.Info(Level.FEW, null, 0, false, Crowding.Source.ENTUR),
            Crowding.Entur.info(calls, LatLon(oslo.first, oslo.second), LatLon(ski.first, ski.second)))
        assertNull(Crowding.Entur.calls("{\"errors\":[]}"))
        assertTrue(Crowding.Entur.requestBody("A:ServiceJourney:1", "2026-12-06").contains("\"date\":\"2026-12-06\""))
    }

    @Test fun enturOnlyAroundTheRide() {
        val l = leg(from = 59.91 to 10.75, to = 59.72 to 10.84) // 08:09–08:35 UTC
        assertFalse(Crowding.Entur.isLiveWindow(l, Instant.parse("2026-12-03T07:00:00Z")))
        assertTrue(Crowding.Entur.isLiveWindow(l, Instant.parse("2026-12-03T07:45:00Z")))
        assertTrue(Crowding.Entur.isLiveWindow(l, Instant.parse("2026-12-03T08:30:00Z")))
        assertFalse(Crowding.Entur.isLiveWindow(l, Instant.parse("2026-12-03T09:00:00Z")))
    }
}
