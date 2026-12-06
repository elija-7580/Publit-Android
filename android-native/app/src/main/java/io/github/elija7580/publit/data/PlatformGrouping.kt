// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import android.content.SharedPreferences
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon

/** One platform (or street stop) of a station and what leaves from it (iOS `PlatformGroup`, StationGuide.swift). */
data class PlatformGroup(
    val id: String,
    /** "A", "3", "3a"; null where the feed has no platform names. */
    val label: String?,
    val name: String,
    val coordinate: LatLon,
    /** Soonest first. */
    val departures: List<StopTime>,
    /** One departure per line, in line order (train first, "2" before "10"). */
    val lines: List<StopTime>,
) {
    val title: String get() = label?.let { L10n.f("Platform %@", it) } ?: name
    /** The key on the chip and the map: the platform name, else its first line. */
    val pinText: String get() = label ?: lines.firstOrNull()?.lineName ?: name.take(3)
}

/** A station's departures by platform, and one platform at a time (wish #57, Publit#348; port of iOS `PlatformGrouping`). */
object PlatformGrouping {
    /** Platforms with the same name but different stop IDs (one per track side) are one platform; stops without a platform name are one per stop. */
    fun groups(stopTimes: List<StopTime>): List<PlatformGroup> {
        val buckets = LinkedHashMap<String, MutableList<StopTime>>()
        for (st in stopTimes) buckets.getOrPut(key(st)) { mutableListOf() }.add(st)
        val groups = buckets.map { (k, raw) ->
            val list = raw.sortedBy { it.departureTime }
            val first = list.first()
            val center = LatLon(list.map { it.place.lat }.average(), list.map { it.place.lon }.average())
            PlatformGroup(k, TransitLabels.clean(first.place.track), first.place.name, center, list, lines(list))
        }
        return groups.sortedWith { a, b ->
            val la = a.label; val lb = b.label
            when {
                la != null && lb != null && LineGrouping.naturalCompare(la, lb) != 0 -> LineGrouping.naturalCompare(la, lb)
                la != null && lb == null -> -1
                la == null && lb != null -> 1
                else -> LineGrouping.naturalCompare(a.name, b.name).takeIf { it != 0 } ?: a.id.compareTo(b.id)
            }
        }
    }

    fun key(st: StopTime): String {
        TransitLabels.clean(st.place.track)?.let { return "${StopGrouping.normalizedName(st.place.name)}|track|$it" }
        return st.place.stopId ?: "${st.place.name}@${LatLon.format(st.place.lat, 5)},${LatLon.format(st.place.lon, 5)}"
    }

    /** The departures of one platform; all of them when no platform is chosen or the chosen one has nothing leaving now. */
    fun departures(stopTimes: List<StopTime>, platform: String?): List<StopTime> {
        if (platform == null || stopTimes.none { key(it) == platform }) return stopTimes
        return stopTimes.filter { key(it) == platform }
    }

    fun lines(list: List<StopTime>): List<StopTime> {
        val order = ModeGroup.entries
        return list.distinctBy { SavedLine.key(it) }.sortedWith { a, b ->
            val ga = order.indexOf(ModeGroup.of(a.mode)); val gb = order.indexOf(ModeGroup.of(b.mode))
            if (ga != gb) ga.compareTo(gb) else LineGrouping.naturalCompare(a.lineName, b.lineName)
        }
    }
}

/** The platform last chosen at each station ("only bay B"), kept per stop so the board opens on it again (iOS `PlatformChoice`). */
class PlatformChoice(private val prefs: SharedPreferences) {
    fun get(stopId: String): String? = decode(prefs.getString(KEY, null)).toMap()[stopId]

    fun set(platform: String?, stopId: String) {
        prefs.edit().putString(KEY, encode(update(decode(prefs.getString(KEY, null)), stopId, platform))).apply()
    }

    companion object {
        const val KEY = "stationPlatformChoice"
        /** Enough for every station someone uses; the oldest choices go first. */
        const val LIMIT = 200

        /** Oldest first; the newest choice of a stop goes to the end. */
        fun update(entries: List<Pair<String, String>>, stopId: String, platform: String?): List<Pair<String, String>> {
            val kept = entries.filter { it.first != stopId } + listOfNotNull(platform?.let { stopId to it })
            return kept.takeLast(LIMIT)
        }

        /** One "stop<TAB>platform" per line (IDs carry no tabs or line breaks). */
        fun encode(entries: List<Pair<String, String>>): String =
            entries.filter { (a, b) -> '\t' !in a && '\n' !in a && '\t' !in b && '\n' !in b }.joinToString("\n") { "${it.first}\t${it.second}" }

        fun decode(raw: String?): List<Pair<String, String>> =
            raw.orEmpty().split('\n').mapNotNull { line -> line.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }
    }
}
