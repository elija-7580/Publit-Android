// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.SharedRoute
import io.github.elija7580.publit.data.ShareLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** A route link without a usable ID (publit.eu planner) finds its connection by departure, as on iOS. */
class SharedRouteMatchTest {
    private val t0 = Instant.ofEpochSecond(1_791_360_000)
    private fun place(n: Int) = Place(name = "S$n", stopId = "s$n", lat = 48 + n * 0.01, lon = 16.0)
    private fun train(startMin: Int, delayMin: Int = 0): Itinerary {
        val s = t0.plusSeconds(startMin * 60L)
        val ride = Leg(mode = "RAIL", from = place(1), to = place(2), duration = 1800, startTime = s.plusSeconds(delayMin * 60L),
            endTime = s.plusSeconds((30 + delayMin) * 60L), scheduledStartTime = s, scheduledEndTime = s.plusSeconds(1800))
        return Itinerary(id = "R$startMin", duration = 1800, startTime = ride.startTime, endTime = ride.endTime, legs = listOf(ride))
    }
    private fun link(at: Instant) = SharedRoute(null, "Wien Hbf", LatLon(48.18, 16.37), "München Hbf", LatLon(48.14, 11.56), at)

    @Test fun findsTheConnectionByItsDeparture() {
        val list = listOf(train(-10), train(0, delayMin = 4), train(15))
        assertEquals("R0", link(t0).match(list)?.id)
        // The website used to send the live start: still the same connection.
        assertEquals("R0", link(t0.plusSeconds(240)).match(list)?.id)
        assertNull("ten minutes off is another connection", link(t0.plusSeconds(600)).match(listOf(train(0, delayMin = 4), train(-10))))
    }

    @Test fun webPlannerIdPackingIsRead() {
        // Bytes whose base64 has `+`, `/` and padding, like real MOTIS IDs.
        val raw = byteArrayOf(-5, -17, -1, 10, 0, 62)
        val packed = "b" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        assertEquals(java.util.Base64.getEncoder().encodeToString(raw), ShareLinks.unpack(packed))
    }
}
