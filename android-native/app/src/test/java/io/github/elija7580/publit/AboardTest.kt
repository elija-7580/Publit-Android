// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Aboard
import io.github.elija7580.publit.data.PolylineRuler
import io.github.elija7580.publit.data.VehicleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** "I'm already on board": the vehicles around you, nearest first (AboardTests.swift on iOS). */
class AboardTest {
    private val t0 = Instant.ofEpochSecond(1_800_000_000)
    private val here = LatLon(48.1500, 11.5800)

    /** A vehicle driving north through [lon], passing here's latitude halfway at t0. */
    private fun track(id: String, lon: Double) = VehicleTrack(id, id, "TRAM", "000000", true, listOf(
        VehicleTrack.Piece(t0.minusSeconds(60), t0.plusSeconds(60), PolylineRuler(listOf(LatLon(48.1450, lon), LatLon(48.1550, lon))), "Stop $id", 0)))

    @Test fun nearestFirstAndFarOnesLeftOut() {
        val list = Aboard.candidates(listOf(track("far", 11.6000), track("near", 11.5820), track("mine", 11.5800)), here, t0)
        assertEquals(listOf("mine", "near"), list.map { it.id })
        assertTrue(list[0].meters < 20)
        assertEquals(150.0, list[1].meters, 20.0)
        assertEquals("Stop mine", list[0].vehicle.nextStop)
    }

    @Test fun goneVehiclesAreNotOffered() {
        assertTrue(Aboard.candidates(listOf(track("mine", 11.5800)), here, t0.plusSeconds(600)).isEmpty())
    }

    @Test fun atMostEight() {
        val tracks = (0 until 12).map { track("v$it", 11.5800 + it * 0.0001) }
        assertEquals(Aboard.MAX_SHOWN, Aboard.candidates(tracks, here, t0).size)
    }

    @Test fun boxIsWiderInLongitude() {
        val (_, hi) = Aboard.box(here, 600.0)
        assertEquals(600 / 111_000.0, hi.lat - here.lat, 1e-9)
        assertTrue(hi.lon - here.lon > hi.lat - here.lat)
    }
}
