// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.NsCrowding
import io.github.elija7580.publit.data.NsCrowding.Level
import io.github.elija7580.publit.data.NsCrowdingStore
import io.github.elija7580.publit.data.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Same cases as iOS NSCrowdingTests. */
class NsCrowdingTest {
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
                    from: Pair<Double, Double>, to: Pair<Double, Double>) =
        Leg(mode = "REGIONAL_RAIL", from = Place(name = "A", lat = from.first, lon = from.second),
            to = Place(name = "B", lat = to.first, lon = to.second), duration = 600,
            startTime = Instant.parse("2026-12-03T08:09:00Z"), endTime = Instant.parse("2026-12-03T08:35:00Z"),
            scheduledStartTime = Instant.parse("2026-12-03T08:09:00Z"), agencyName = agency, tripId = tripId, tripShortName = number)

    @Test fun parsesStationsAndTrains() {
        val day = NsCrowding.Day(text)
        assertEquals("2026-12-03", day.date)
        assertEquals(6, day.stations.size)
        assertEquals(listOf("ddr", "gv", "ledn", "ut", "ehv", "hm"), day.trains[3529]?.stations)
        assertEquals(NsCrowding.Section("ut", Level.FEW, "VIRM", 8), day.trains[3529]?.sections?.get(2))
        assertNull(day.trains[3024]?.sections?.get(0)?.vehicle)
    }

    @Test fun rideTakesBusiestSectionAndBoardingLength() {
        val day = NsCrowding.Day(text)
        assertEquals(NsCrowding.Info(Level.STANDING, "VIRM", 8, false), day.info(3529, LatLon(52.0812, 4.3245), LatLon(52.0901, 5.1102)))
        assertEquals(NsCrowding.Info(Level.MANY, "VIRM", 8, true), day.info(3529, LatLon(52.0901, 5.1102), LatLon(51.4847, 5.6624)))
        assertNull(day.info(3529, LatLon(52.37, 4.90), LatLon(52.09, 5.11)))
        assertNull(day.info(3529, LatLon(52.0901, 5.1102), LatLon(52.0812, 4.3245)))
        assertNull(day.info(9999, LatLon(52.0812, 4.3245), LatLon(52.0901, 5.1102)))
    }

    @Test fun onlyNsTrainsWithPlainNumbers() {
        val a = 52.08 to 4.32; val b = 52.09 to 5.11
        assertEquals(3529, NsCrowding.trainNumber(leg(from = a, to = b)))
        assertNull(NsCrowding.trainNumber(leg(agency = "Arriva", from = a, to = b)))
        assertNull(NsCrowding.trainNumber(leg(number = "IC 3529", from = a, to = b)))
        assertNull(NsCrowding.trainNumber(leg(number = null, from = a, to = b)))
    }

    @Test fun operatingDayFromTripIdOrAmsterdamDate() {
        val a = 52.08 to 4.32; val b = 52.09 to 5.11
        assertEquals("2026-12-02", NsCrowding.operatingDay(leg(tripId = "20261202_24:13_nl-OpenOV_1", from = a, to = b)))
        assertEquals("2026-12-03", NsCrowding.operatingDay(leg(tripId = null, from = a, to = b)))
    }

    @Test fun storeKeepsDayAndAnswersForLeg() {
        NsCrowdingStore.dir = kotlin.io.path.createTempDirectory().toFile()
        assertFalse(NsCrowdingStore.install("D|2026-12-03|x\n"))
        assertTrue(NsCrowdingStore.install(text))
        assertEquals(Level.STANDING, NsCrowdingStore.info(leg(from = 52.0812 to 4.3245, to = 52.0901 to 5.1102))?.level)
    }
}
