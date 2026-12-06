// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

/**
 * The live trip as tiles, one per thing you do (iOS TripTile, Publit#353): get to the first vehicle, each ride,
 * each change, arrive. A change (get off, walk across, wait) is one tile; a ride is the ride itself.
 */
data class TripTile(val kind: Kind, val steps: List<Int>, val legIndex: Int) {
    enum class Kind { START, RIDE, CHANGE, ARRIVE }

    /** The step a tile opens on: the one you are on when it is in the tile, else its first. */
    fun step(live: Int): Int = if (live in steps) live else steps.first()

    companion object {
        /** Rides stand alone; what lies between them (walks, waits) is one tile: start, change or arrival. */
        fun tiles(steps: List<GuideStep>): List<TripTile> {
            val out = mutableListOf<TripTile>()
            val group = mutableListOf<Int>()
            var hadRide = false
            fun flush() {
                val last = group.lastOrNull() ?: return
                val kind = when {
                    steps[last].kind == GuideStep.Kind.ARRIVE -> Kind.ARRIVE
                    hadRide -> Kind.CHANGE
                    else -> Kind.START
                }
                out += TripTile(kind, group.toList(), steps[last].legIndex)
                group.clear()
            }
            steps.forEachIndexed { i, s ->
                if (s.kind == GuideStep.Kind.RIDE) {
                    flush()
                    out += TripTile(Kind.RIDE, listOf(i), s.legIndex)
                    hadRide = true
                } else group += i
            }
            flush()
            return out
        }

        /** The tile that holds a step. */
        fun indexOf(step: Int, tiles: List<TripTile>): Int? = tiles.indexOfFirst { step in it.steps }.takeIf { it >= 0 }
    }
}
