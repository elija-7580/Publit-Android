// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.LatLon
import java.util.Locale

/**
 * Where the place search is anchored and what counts as another town (`SearchBias` on iOS, #112 and #227,
 * Publit#255). Pure, unit-tested (`PlaceSearchBiasTest`).
 */
object SearchBias {
    /** Farther than this (metres) from where the search is anchored, a hit is in another town
     *  ("Torstr" in Berlin listed the stops in Ulm, Lübeck and Merzig first). */
    const val FAR_DISTANCE = 40_000.0

    /** The hit lies far from `near` (never when there is no anchor). */
    fun isFar(m: GeocodeMatch, near: LatLon?): Boolean {
        if (near == null || !near.isValid) return false
        return near.distanceTo(LatLon(m.lat, m.lon)) > FAR_DISTANCE
    }

    /** Where the search is anchored: the position, else Home, Work or another saved place, so a search
     *  without location access (setting Home in onboarding) still prefers your town. */
    fun anchor(location: LatLon?, saved: List<LatLon>): LatLon? =
        location?.takeIf { it.isValid } ?: saved.firstOrNull { it.isValid }

    private val street = Regex("(stra(ß|ss)e)(?=\$|[^\\p{L}])", RegexOption.IGNORE_CASE)

    /** The query with "straße"/"strasse" written "str." as many timetables name their stops
     *  ("Friedrichstraße" → "Friedrichstr."); null when there is nothing to shorten. */
    fun abbreviated(text: String): String? {
        val short = street.replace(text, "str.")
        return if (short == text) null else short
    }

    /** One place in two answers. The router's `id` alone does not do: addresses come with an empty one
     *  and the same one can stand for two addresses, so kind, name and the spot (to about 1 m) count too. */
    private fun key(m: GeocodeMatch): String =
        m.type + "|" + m.id + "|" + m.name + "|" + String.format(Locale.ROOT, "%.5f,%.5f", m.lat, m.lon)

    /** The stops found under the short spelling after the first answer, without repeating a place. */
    fun adding(extra: List<GeocodeMatch>, to: List<GeocodeMatch>): List<GeocodeMatch> {
        val seen = to.mapTo(HashSet()) { key(it) }
        return to + extra.filter { seen.add(key(it)) }
    }

    /** Everything near the anchor in the router's order, then the other towns in the router's order.
     *  Unchanged without an anchor. */
    fun nearFirst(list: List<GeocodeMatch>, near: LatLon?): List<GeocodeMatch> {
        if (near == null || !near.isValid) return list
        val (far, close) = list.partition { isFar(it, near) }
        return close + far
    }
}
