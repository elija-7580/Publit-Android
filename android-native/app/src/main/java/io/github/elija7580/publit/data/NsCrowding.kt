// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import android.content.Context
import io.github.elija7580.publit.core.LatLon
import java.io.File
import java.time.ZoneId
import java.util.zip.GZIPInputStream

/**
 * Expected crowding and train length of NS trains (the Netherlands), port of iOS `NSCrowding`.
 * NS' forecast from the open NDOV data (CC0), one file per day on publit.eu (`ns/data/<day>.txt.gz`,
 * tools/ns_bezetting.py in publit-site):
 *   D|<operating day>|<source day>
 *   S|<station code>|<lat>|<lon>
 *   T|<train number>|<first station>|<to>,<occupancy>[,<vehicle type>,<coaches>]|...
 */
object NsCrowding {
    /** NS' scale: 2 many seats free, 3 few seats, 4 standing room only, 5 full. */
    enum class Level(val code: Int) { MANY(2), FEW(3), STANDING(4), FULL(5);
        companion object { fun of(code: Int?): Level? = entries.firstOrNull { it.code == code } }
    }

    data class Section(val to: String, val level: Level?, val vehicle: String?, val coaches: Int)
    data class Train(val first: String, val sections: List<Section>) {
        val stations: List<String> get() = listOf(first) + sections.map { it.to }
    }
    /** The busiest part of the ride, vehicle and coaches at boarding (0 = unknown). */
    data class Info(val level: Level, val vehicle: String?, val coaches: Int, val lengthChanges: Boolean)

    class Day(text: String) {
        val date: String
        val stations: Map<String, LatLon>
        val trains: Map<Int, Train>

        init {
            var d = ""
            val st = HashMap<String, LatLon>()
            val tr = HashMap<Int, Train>()
            for (line in text.lineSequence()) {
                val f = line.split('|')
                when (f.firstOrNull()) {
                    "D" -> if (f.size > 1) d = f[1]
                    "S" -> if (f.size >= 4) {
                        val lat = f[2].toDoubleOrNull(); val lon = f[3].toDoubleOrNull()
                        if (lat != null && lon != null) st[f[1]] = LatLon(lat, lon)
                    }
                    "T" -> {
                        val number = f.getOrNull(1)?.toIntOrNull()
                        if (f.size >= 4 && number != null) {
                            var vehicle: String? = null; var coaches = 0
                            val sections = ArrayList<Section>()
                            for (part in f.drop(3)) {
                                val p = part.split(',')
                                if (p.size < 2) continue
                                if (p.size >= 4) { vehicle = p[2].takeIf { it != "?" }; coaches = p[3].toIntOrNull() ?: 0 }
                                sections.add(Section(p[0], Level.of(p[1].toIntOrNull()), vehicle, coaches))
                            }
                            if (sections.isNotEmpty()) tr[number] = Train(f[2], sections)
                        }
                    }
                }
            }
            date = d; stations = st; trains = tr
        }

        val isEmpty: Boolean get() = trains.isEmpty()

        /** From the train's station nearest to boarding to the one nearest to getting off (each within [radius]). */
        fun info(train: Int, from: LatLon, to: LatLon, radius: Double = 1500.0): Info? {
            val t = trains[train] ?: return null
            val codes = t.stations
            fun nearest(p: LatLon, after: Int): Int? {
                var best: Int? = null; var bestD = Double.MAX_VALUE
                for (i in codes.indices) {
                    if (i <= after) continue
                    val s = stations[codes[i]] ?: continue
                    val d = s.distanceTo(p)
                    if (d <= radius && d < bestD) { best = i; bestD = d }
                }
                return best
            }
            val i = nearest(from, -1) ?: return null
            val j = nearest(to, i) ?: return null
            val part = t.sections.subList(i, j)
            val level = part.mapNotNull { it.level }.maxByOrNull { it.code } ?: return null
            return Info(level, part[0].vehicle, part[0].coaches, part.map { it.coaches }.toSet().size > 1)
        }
    }

    /** Only NS trains with a plain train number ("3024"). */
    fun trainNumber(leg: Leg): Int? {
        if (!leg.isTransit || leg.agencyName?.trim()?.uppercase() != "NS") return null
        val n = leg.tripShortName?.trim().orEmpty()
        if (n.isEmpty() || !n.all { it.isDigit() }) return null
        return n.toIntOrNull()
    }

    /** The trip ID starts with the operating day ("20261203_08:13_…"), else the scheduled departure in Amsterdam. */
    fun operatingDay(leg: Leg): String {
        val id = leg.tripId
        if (id != null && id.length > 9 && id[8] == '_' && id.take(8).all { it.isDigit() })
            return "${id.substring(0, 4)}-${id.substring(4, 6)}-${id.substring(6, 8)}"
        val start = leg.scheduledStartTime ?: leg.startTime
        return start.atZone(ZoneId.of("Europe/Amsterdam")).toLocalDate().toString()
    }
}

/** The day files, each downloaded at most every six hours and only for NS rides; old file kept on failure. */
object NsCrowdingStore {
    private const val REMOTE = "https://publit.eu/ns/data/%s.txt.gz"
    private val days = HashMap<String, NsCrowding.Day>()
    private val checked = HashMap<String, Long>()
    @Volatile var dir: File? = null

    fun init(ctx: Context) { dir = File(ctx.cacheDir, "ns-crowding").apply { mkdirs() } }

    @Synchronized fun day(date: String): NsCrowding.Day? {
        days[date]?.let { return it }
        val text = runCatching { File(dir ?: return null, "$date.txt").readText() }.getOrNull() ?: return null
        return NsCrowding.Day(text).takeIf { !it.isEmpty }?.also { days[date] = it }
    }

    @Synchronized fun install(text: String): Boolean {
        val d = NsCrowding.Day(text)
        if (d.date.isEmpty() || d.isEmpty) return false
        days[d.date] = d
        dir?.let { runCatching { File(it, "${d.date}.txt").writeText(text) } }
        return true
    }

    /** What is known now (no download). */
    fun info(leg: Leg): NsCrowding.Info? {
        val n = NsCrowding.trainNumber(leg) ?: return null
        return day(NsCrowding.operatingDay(leg))?.info(n, leg.from.coordinate, leg.to.coordinate)
    }

    /** Downloads the ride's day if due, then answers. Call off the main thread. */
    fun load(leg: Leg, nowMs: Long = System.currentTimeMillis()): NsCrowding.Info? {
        NsCrowding.trainNumber(leg) ?: return null
        val date = NsCrowding.operatingDay(leg)
        val due = synchronized(this) {
            (checked[date]?.let { nowMs - it > 6 * 3_600_000L } ?: true).also { if (it) checked[date] = nowMs }
        }
        if (due) runCatching {
            val conn = java.net.URL(REMOTE.format(date)).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 15_000; conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", "Publit")
            try {
                if (conn.responseCode == 200) {
                    val raw = conn.inputStream.readBytes()
                    val bytes = runCatching { GZIPInputStream(raw.inputStream()).use { it.readBytes() } }.getOrNull() ?: raw
                    val text = bytes.toString(Charsets.UTF_8)
                    if (text.startsWith("D|")) install(text)
                }
            } finally { conn.disconnect() }
        }
        return info(leg)
    }
}
