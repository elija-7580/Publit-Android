// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.RideLead
import io.github.elija7580.publit.data.TripProgress
import io.github.elija7580.publit.data.VehiclePositionSource
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The vehicle runs ahead of the times: after the last fix it carries on from there (iOS RideEstimate.lead). */
class RideLeadTest {
    private val t0 = Instant.parse("2026-12-02T16:00:00Z")
    // Six stops due east, about 1.1 km apart, two minutes each (stand 20 s).
    private val stops = (0..5).map { i ->
        Place(name = "S$i", lat = 48.0, lon = 16.0 + i * 0.015, arrival = t0.plusSeconds(120L * i), departure = t0.plusSeconds(120L * i + 20))
    }
    private val leg = Leg(mode = "SUBWAY", from = stops.first(), to = stops.last(), duration = 600, startTime = t0.plusSeconds(20),
        endTime = t0.plusSeconds(600), intermediateStops = stops.subList(1, 5), tripId = "u4-lead")

    @Test fun leadAtAStopReachedEarly() {
        assertEquals(160.0, RideLead.lead(TripProgress.AtStop(3), t0.plusSeconds(200), stops), 0.01)
        // Waiting at the first stop is not being ahead.
        assertEquals(0.0, RideLead.lead(TripProgress.AtStop(0), t0.minusSeconds(200), stops), 0.01)
        // Half way from S1 (dep 140) to S2 (arr 240) is due at 190; seen at 300: 110 s behind.
        assertEquals(-110.0, RideLead.lead(TripProgress.Between(1, 0.5), t0.plusSeconds(300), stops), 0.01)
    }

    @Test fun smallOldOrHugeLeadsAreLeftOut() {
        val now = t0.plusSeconds(130)
        assertEquals(0.0, RideLead.usable(RideLead.Anchor(t0, 20.0), now), 0.01)
        assertEquals(0.0, RideLead.usable(RideLead.Anchor(t0, 600.0), now), 0.01)
        assertEquals(120.0, RideLead.usable(RideLead.Anchor(t0, 120.0), now), 0.01)
        assertEquals(0.0, RideLead.usable(RideLead.Anchor(t0, 120.0), t0.plusSeconds(RideLead.LEAD_FOR_SECONDS + 1)), 0.01)
    }

    @Test fun withoutAFixTheTimesGoOnFromTheLastOne() {
        RideLead.forget()
        // At S2 (due at 240 s) already at 100 s: 140 s ahead.
        val seen = RideLead.position(leg, t0.plusSeconds(100), LatLon(48.0, 16.03))
        assertTrue(seen.fromGps)
        // Underground: no fix. The timetable alone says between S1 and S2; carried on, past S3.
        val now = t0.plusSeconds(200)
        val r = RideLead.position(leg, now, null)
        assertFalse(r.fromGps)
        assertTrue(r.fromLastFix)
        assertEquals(TripProgress.at(now.plusSeconds(140), stops), r.progress)
        assertTrue(r.progress.stopValue(stops.size) > TripProgress.at(now, stops).stopValue(stops.size))
        RideLead.forget()
    }

    @Test fun ridingPutsTheVehicleOnYou() {
        val now = t0.plusSeconds(100)
        val here = LatLon(48.0, 16.03)
        val p = VehiclePositionSource.riding(here, 12.0, stops, emptyList(), now)
        assertEquals(TripProgress.AtStop(2), p)
        assertEquals(VehiclePositionSource.YOUR_LOCATION, VehiclePositionSource.estimate(p, null, stops, false, now).second)
        // Standing on the platform is no ride.
        assertNull(VehiclePositionSource.riding(here, 0.0, stops, emptyList(), now))
        assertNull(VehiclePositionSource.riding(here, null, stops, emptyList(), now))
    }

    @Test fun afterTheFixTheVehicleGoesOnFromIt() {
        val now = t0.plusSeconds(200)
        val (p, source) = VehiclePositionSource.estimate(null, RideLead.Anchor(t0.plusSeconds(100), 140.0), stops, false, now)
        assertEquals(VehiclePositionSource.LAST_FIX, source)
        assertEquals(TripProgress.at(now.plusSeconds(140), stops), p)
        assertEquals(VehiclePositionSource.TIMETABLE, VehiclePositionSource.estimate(null, null, stops, false, now).second)
    }
}
