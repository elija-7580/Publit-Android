// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The rides of a route in the list as chips (RouteLineChips on iOS, build 115): one chip per ride with its
 * full line name, in order. When they don't fit on one line, the walks go, then short rides shrink to their
 * mode symbol, then the last rides are counted ("+2"), so no name is ever cut in the middle.
 */
object RouteChips {
    /** A ride shorter than this shows only its mode symbol when space runs out. */
    const val SHORT_RIDE_SECONDS = 15 * 60
    /** From this walk on, a walk between rides is shown as a small walker. */
    const val WALK_WORTH_SHOWING_SECONDS = 5 * 60

    sealed interface Piece {
        /** A ride: [legIndex] into the itinerary's legs; [symbolOnly] shows the mode symbol instead of the name. */
        data class Ride(val legIndex: Int, val symbolOnly: Boolean) : Piece
        data class Walk(val minutes: Int) : Piece
    }

    /** One way to draw the row: its pieces and how many rides are left out ("+N"). */
    data class Row(val pieces: List<Piece>, val more: Int = 0)

    /** The rows to try, widest first; the first that fits is drawn, the last always fits best. */
    fun variants(it: Itinerary): List<Row> {
        val legs = it.legs
        val rides = legs.indices.filter { i -> legs[i].isTransit }
        if (rides.isEmpty()) return emptyList()
        fun pieces(walks: Boolean, shrink: Boolean): List<Piece> = legs.indices.mapNotNull { i ->
            val leg = legs[i]
            when {
                leg.isTransit -> Piece.Ride(i, shrink && leg.duration < SHORT_RIDE_SECONDS)
                walks && leg.duration >= WALK_WORTH_SHOWING_SECONDS -> Piece.Walk(max(1, (leg.duration / 60.0).roundToInt()))
                else -> null
            }
        }
        val rows = mutableListOf(Row(pieces(walks = true, shrink = false)), Row(pieces(walks = false, shrink = false)),
            Row(pieces(walks = false, shrink = true)))
        for (shown in rides.size - 1 downTo 1) {
            rows += Row(rides.take(shown).map { i -> Piece.Ride(i, legs[i].duration < SHORT_RIDE_SECONDS) }, more = rides.size - shown)
        }
        return rows.distinct()
    }
}

/**
 * The thin strip under the chips (RouteTimeStrip on iOS): how the route's own time is split. Each route uses
 * its own start and end, so a long night trip and a short hop both fill the width.
 */
object RouteTimeStrip {
    data class Block(val legIndex: Int, val start: Float, val end: Float, val ride: Boolean)

    /** A ride never gets thinner than this share of the width, so a 2 min bus still shows. */
    const val MIN_RIDE_FRACTION = 0.015f

    fun blocks(it: Itinerary): List<Block> {
        val start = it.startTime.epochSecond
        val span = max(it.endTime.epochSecond - start, 60).toFloat()
        return it.legs.mapIndexed { i, leg ->
            val x = ((leg.startTime.epochSecond - start) / span).coerceIn(0f, 1f)
            val e = ((leg.endTime.epochSecond - start) / span).coerceIn(x, 1f)
            val w = if (leg.isTransit) max(e - x, MIN_RIDE_FRACTION) else e - x
            Block(i, x, (x + w).coerceAtMost(1f), leg.isTransit)
        }
    }
}
