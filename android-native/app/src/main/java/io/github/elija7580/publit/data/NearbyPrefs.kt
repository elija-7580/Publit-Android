// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.LatLon
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * What Nearby leaves out or folds away, kept on the device only (iOS `NearbyPrefs`):
 * stops hidden for good (wish #38) and kinds of transport shown less (wish #39).
 * Routes never use any of it: Plan and "Where to now?" still find every stop and bus.
 */
object NearbyPrefs {
    const val HIDDEN_KEY = "nearbyHiddenStops"
    const val LESS_KEY = "nearbyLessModes"

    /** A stop taken out of Nearby, with enough to list it in Settings and to find it again. */
    @Serializable
    data class HiddenStop(val id: String, val name: String, val lat: Double, val lon: Double, val stopIds: List<String> = emptyList()) {
        val coordinate: LatLon get() = LatLon(lat, lon)
        companion object {
            fun of(g: StopGroup) = HiddenStop(g.id, g.name, g.coordinate.lat, g.coordinate.lon, g.stopIds)
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(HiddenStop.serializer())

    fun hidden(raw: String?): List<HiddenStop> =
        if (raw.isNullOrBlank()) emptyList() else runCatching { json.decodeFromString(listSerializer, raw) }.getOrDefault(emptyList())

    fun encode(list: List<HiddenStop>): String = json.encodeToString(listSerializer, list)

    fun adding(g: StopGroup, raw: String?): String {
        val list = hidden(raw)
        return if (list.any { isSame(it, g) }) raw.orEmpty() else encode(list + HiddenStop.of(g))
    }

    fun removing(id: String, raw: String?): String = encode(hidden(raw).filter { it.id != id })

    fun less(raw: String?): Set<ModeGroup> =
        raw.orEmpty().split(",").mapNotNull { r -> ModeGroup.entries.firstOrNull { it.raw == r } }.toSet()

    fun encodeLess(less: Set<ModeGroup>): String = ModeGroup.entries.filter { it in less }.joinToString(",") { it.raw }

    /** The same stop: by ID (the group's or one of its stops), else by name within a few metres. */
    fun isSame(h: HiddenStop, g: StopGroup): Boolean {
        if (h.id == g.id) return true
        if ((h.stopIds + h.id).any { it in g.stopIds }) return true
        return StopGrouping.normalizedName(h.name) == StopGrouping.normalizedName(g.name) && h.coordinate.distanceTo(g.coordinate) <= 60
    }

    /** Nearby without the hidden stops. */
    fun visible(groups: List<StopGroup>, hidden: List<HiddenStop>): List<StopGroup> =
        if (hidden.isEmpty()) groups else groups.filter { g -> hidden.none { isSame(it, g) } }

    /** Whether every departure of the stop is of a kind shown less. */
    fun isLess(g: StopGroup, less: Set<ModeGroup>): Boolean =
        less.isNotEmpty() && g.departures.isNotEmpty() && g.departures.all { ModeGroup.of(it.mode) in less }

    /**
     * The stops in their order, those served only by kinds shown less taken out and kept apart.
     * When nothing else is left, nothing is folded away: an empty board helps nobody.
     */
    fun split(groups: List<StopGroup>, less: Set<ModeGroup>): Pair<List<StopGroup>, List<StopGroup>> {
        if (less.isEmpty()) return groups to emptyList()
        val main = groups.filter { !isLess(it, less) }
        if (main.isEmpty()) return groups to emptyList()
        return main to groups.filter { isLess(it, less) }
    }

    /** The kinds of transport leaving from a stop, in the usual order. */
    fun kinds(g: StopGroup): List<ModeGroup> {
        val present = g.departures.map { ModeGroup.of(it.mode) }.toSet()
        return ModeGroup.entries.filter { it in present }
    }
}
