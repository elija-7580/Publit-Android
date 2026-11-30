// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.SmartRouting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Use my cycling speed" (wish #30): the speed from bike rides, as iOS `CyclingSpeedTests`. */
class CyclingSpeedTest {
    @Test fun averagesDistanceOverTime() {
        val v = SmartRouting.cyclingSpeed(listOf(6_000.0 to 1_200.0, 4_000.0 to 1_000.0))!!
        assertEquals(10_000.0 / 2_200.0, v, 1e-9)
    }

    @Test fun needsEnoughRidingAndLeavesOutOddRides() {
        assertNull(SmartRouting.cyclingSpeed(emptyList()))
        assertNull(SmartRouting.cyclingSpeed(listOf(2_000.0 to 500.0)))
        // A car trip logged as a ride (90 km/h) and a test ride of 100 m do not count.
        assertNull(SmartRouting.cyclingSpeed(listOf(25_000.0 to 1_000.0, 100.0 to 120.0, 2_500.0 to 600.0)))
    }

    @Test fun notSentWithoutSettings() {
        assertNull(SmartRouting.ownCyclingSpeed(null))
    }
}
