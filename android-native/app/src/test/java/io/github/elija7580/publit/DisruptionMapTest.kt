// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Alert
import io.github.elija7580.publit.data.AlertPeriod
import io.github.elija7580.publit.data.DisruptionMap
import io.github.elija7580.publit.data.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DisruptionMapTest {
    private val t0 = Instant.ofEpochSecond(1_800_000_000)

    private fun stop(n: Int, cancelled: Boolean = false, alerts: List<Alert>? = null): Place {
        val at = t0.plusSeconds(n * 120L)
        return Place(name = "S$n", stopId = "s$n", lat = 48 + n * 0.01, lon = 16.0, arrival = at, departure = at,
                     cancelled = if (cancelled) true else null, alerts = alerts)
    }

    private val path = (0..60).map { LatLon(48 + it * 0.001, 16.0) }

    @Test fun nothingWhenAllRuns() {
        assertTrue(DisruptionMap.of((0..6).map { stop(it) }, path, false, now = t0).isEmpty)
    }

    @Test fun skippedStopsCloseTheStretchAroundThem() {
        val d = DisruptionMap.of((0..6).map { stop(it, cancelled = it == 2 || it == 3) }, path, false, now = t0)
        assertEquals(1, d.closures.size)
        assertFalse(d.closures[0].wholeRide)
        assertEquals(48.01, d.closures[0].path.first().lat, 0.0005)
        assertEquals(48.04, d.closures[0].path.last().lat, 0.0005)
        assertEquals(listOf("S2", "S3"), d.warnings.map { it.stop })
    }

    @Test fun twoSeparateGaps() {
        assertEquals(2, DisruptionMap.of((0..6).map { stop(it, cancelled = it == 1 || it == 5) }, path, false, now = t0).closures.size)
    }

    @Test fun cancelledRideIsOneWholeClosure() {
        val d = DisruptionMap.of((0..3).map { stop(it) }, path, true, now = t0)
        assertEquals(1, d.closures.size)
        assertTrue(d.closures[0].wholeRide)
        assertTrue(d.warnings.isEmpty())
    }

    @Test fun alertGivesSignWithMostSeriousFirst() {
        val info = Alert(headerText = "Lift out of order")
        val closed = Alert(headerText = "Track works", effect = "NO_SERVICE")
        val d = DisruptionMap.of((0..3).map { stop(it, alerts = if (it == 2) listOf(info, closed) else null) }, path, false, now = t0)
        assertEquals(1, d.warnings.size)
        assertEquals("Track works", d.warnings[0].title)
        assertTrue(d.warnings[0].severe)
    }

    @Test fun expiredAlertIsNotDrawn() {
        val old = Alert(headerText = "Old", impactPeriod = listOf(AlertPeriod(t0.minusSeconds(7200), t0.minusSeconds(3600))))
        val d = DisruptionMap.of((0..3).map { stop(it, alerts = if (it == 1) listOf(old) else null) }, path, false, now = t0)
        assertTrue(d.warnings.isEmpty())
    }
}
