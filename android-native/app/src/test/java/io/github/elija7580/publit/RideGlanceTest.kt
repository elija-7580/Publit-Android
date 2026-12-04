// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit

import io.github.elija7580.publit.data.RideGlance
import io.github.elija7580.publit.data.RideGlance.Mark
import io.github.elija7580.publit.data.RideGlance.Node
import io.github.elija7580.publit.data.TripProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ride at a glance (same cases as iOS RideGlanceTests). */
class RideGlanceTest {
    @Test fun beforeBoarding() {
        assertEquals(listOf(Node.Stop(0, Mark.HERE), Node.Stop(1, Mark.AHEAD), Node.Stop(2, Mark.AHEAD), Node.Stop(3, Mark.AHEAD),
            Node.Gap(5), Node.Stop(9, Mark.GET_OFF)), RideGlance.nodes(10, TripProgress.NotStarted))
    }

    @Test fun betweenStops() {
        assertEquals(listOf(Node.Stop(3, Mark.PAST), Node.Stop(4, Mark.NEXT), Node.Stop(5, Mark.AHEAD), Node.Stop(6, Mark.AHEAD),
            Node.Gap(2), Node.Stop(9, Mark.GET_OFF)), RideGlance.nodes(10, TripProgress.Between(3, 0.5)))
    }

    @Test fun nextStopIsTheEnd() {
        assertEquals(listOf(Node.Gap(6), Node.Stop(6, Mark.PAST), Node.Stop(7, Mark.GET_OFF)), RideGlance.nodes(8, TripProgress.Between(6, 0.2)))
    }

    @Test fun neverMoreThanFiveStops() {
        for (count in 2..30) for (i in 0 until count) {
            val stops = RideGlance.nodes(count, TripProgress.AtStop(i)).filterIsInstance<Node.Stop>()
            assertTrue(stops.size <= 5)
            assertEquals(count - 1, stops.last().index)
        }
    }
}
