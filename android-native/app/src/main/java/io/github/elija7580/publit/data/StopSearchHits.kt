// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

/**
 * The stop search right on Nearby (wish #52, Publit#337, iOS `StopSearchHits`): a short list under the
 * field, stops before places. A place shows the departures of the stop closest to it, within `PLACE_RADIUS`.
 */
object StopSearchHits {
    const val LIMIT = 6
    /** A place farther than this (metres) from every stop has no departures "there". */
    const val PLACE_RADIUS = 1200.0

    fun shown(hits: List<GeocodeMatch>): List<GeocodeMatch> =
        (hits.filter { it.isStop } + hits.filter { !it.isStop }).take(LIMIT)
}
