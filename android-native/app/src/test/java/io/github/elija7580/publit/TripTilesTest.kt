// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit

import io.github.elija7580.publit.data.GuideStep
import io.github.elija7580.publit.data.GuideStep.Kind.ARRIVE
import io.github.elija7580.publit.data.GuideStep.Kind.RIDE
import io.github.elija7580.publit.data.GuideStep.Kind.WAIT
import io.github.elija7580.publit.data.GuideStep.Kind.WALK
import io.github.elija7580.publit.data.TripTile
import org.junit.Assert.assertEquals
import org.junit.Test

/** iOS TripTilesTests (Publit#353). */
class TripTilesTest {
    @Test fun rideChangeRide() {
        val steps = listOf(GuideStep(WALK, 0), GuideStep(WAIT, 1), GuideStep(RIDE, 1), GuideStep(WALK, 2), GuideStep(WAIT, 3),
            GuideStep(RIDE, 3), GuideStep(WALK, 4), GuideStep(ARRIVE, 4))
        val tiles = TripTile.tiles(steps)
        assertEquals(listOf(TripTile.Kind.START, TripTile.Kind.RIDE, TripTile.Kind.CHANGE, TripTile.Kind.RIDE, TripTile.Kind.ARRIVE), tiles.map { it.kind })
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3, 4), listOf(5), listOf(6, 7)), tiles.map { it.steps })
        assertEquals(listOf(1, 1, 3, 3, 4), tiles.map { it.legIndex })
        assertEquals(2, TripTile.indexOf(4, tiles))
        assertEquals(4, tiles[2].step(4))
        assertEquals(3, tiles[2].step(1))
    }

    @Test fun changeWithoutWalk() {
        val tiles = TripTile.tiles(listOf(GuideStep(WAIT, 0), GuideStep(RIDE, 0), GuideStep(WAIT, 1), GuideStep(RIDE, 1), GuideStep(ARRIVE, 1)))
        assertEquals(listOf(listOf(0), listOf(1), listOf(2), listOf(3), listOf(4)), tiles.map { it.steps })
        assertEquals(TripTile.Kind.CHANGE, tiles[2].kind)
    }

    @Test fun walkOnly() {
        val tiles = TripTile.tiles(listOf(GuideStep(WALK, 0), GuideStep(ARRIVE, 0)))
        assertEquals(listOf(TripTile.Kind.ARRIVE), tiles.map { it.kind })
    }
}
