// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import android.content.Context
import io.github.elija7580.publit.core.LatLon
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.zip.GZIPInputStream

/**
 * Expected or live crowding of a ride, port of iOS `Crowding` (wish #37, Publit#315). Every source ends
 * in the same [Info], shown by `CrowdingLine`:
 * - Day files on publit.eu (`<path>/data/<day>.txt.gz`), made each night by publit-site from open forecasts:
 *   NS (the Netherlands, NDOV, CC0, with vehicle type and coaches; tools/ns_bezetting.py, path `ns`) and
 *   Swiss railways (opentransportdata.swiss Occupancy Forecast, 2nd class, open use with source;
 *   tools/ch_belegung.py, path `ch`):
 *     D|<operating day>|<source day>
 *     S|<station code>|<lat>|<lon>
 *     T|<train number>|<first station>|<to>,<occupancy>[,<vehicle type>,<coaches>]|...
 * - Live in Norway: Entur's journey planner (open, NLOD, no key, `ET-Client-Name` header), only around the ride.
 */
object Crowding {
    /** Scale of the day files (NS' scale): 2 many seats free, 3 few seats, 4 standing room only, 5 full. */
    enum class Level(val code: Int) { MANY(2), FEW(3), STANDING(4), FULL(5);
        companion object { fun of(code: Int?): Level? = entries.firstOrNull { it.code == code } }
    }

    /** Who says it; also decides the small line under the level. */
    enum class Source { NS, SWITZERLAND, ENTUR }

    data class Section(val to: String, val level: Level?, val vehicle: String?, val coaches: Int)
    data class Train(val first: String, val sections: List<Section>) {
        val stations: List<String> get() = listOf(first) + sections.map { it.to }
    }
    /** The busiest part of the ride, vehicle and coaches at boarding (0 = unknown). */
    data class Info(val level: Level, val vehicle: String?, val coaches: Int, val lengthChanges: Boolean,
                    val source: Source = Source.NS)

    /** A source of day files on publit.eu and the rides it covers. */
    class DayProvider(val source: Source, val path: String, val timeZone: String, val covers: (Leg) -> Boolean)

    val dayProviders: List<DayProvider> = listOf(
        DayProvider(Source.NS, "ns", "Europe/Amsterdam") { it.agencyName?.trim()?.uppercase() == "NS" },
        DayProvider(Source.SWITZERLAND, "ch", "Europe/Zurich") { isSwissTrain(it) },
    )

    /** Swiss trains: Transitous' feed from opentransportdata.swiss, trains only. */
    fun isSwissTrain(leg: Leg): Boolean {
        if (leg.tripId?.contains("_ch-opentransportdataswiss") != true) return false
        return when (ModeGroup.of(leg.mode)) { ModeGroup.TRAIN, ModeGroup.SUBURBAN -> true; else -> false }
    }

    fun dayProvider(leg: Leg): DayProvider? {
        plainNumber(leg) ?: return null
        return dayProviders.firstOrNull { it.covers(leg) }
    }

    /** A covered train's number ("3024"). */
    fun trainNumber(leg: Leg): Int? = if (dayProvider(leg) == null) null else plainNumber(leg)

    private fun plainNumber(leg: Leg): Int? {
        if (!leg.isTransit) return null
        val n = leg.tripShortName?.trim().orEmpty()
        if (n.isEmpty() || !n.all { it.isDigit() }) return null
        return n.toIntOrNull()
    }

    /** The trip ID starts with the operating day ("20261203_08:13_…"), else the scheduled departure in [timeZone]. */
    fun operatingDay(leg: Leg, timeZone: String = "Europe/Amsterdam"): String {
        tripIdDay(leg.tripId)?.let { return it }
        val start = leg.scheduledStartTime ?: leg.startTime
        return start.atZone(ZoneId.of(timeZone)).toLocalDate().toString()
    }

    fun tripIdDay(id: String?): String? {
        if (id == null || id.length <= 9 || id[8] != '_' || !id.take(8).all { it.isDigit() }) return null
        return "${id.substring(0, 4)}-${id.substring(4, 6)}-${id.substring(6, 8)}"
    }

    /** Indices of the points nearest to boarding and getting off (each within [radius], getting off after boarding). */
    fun span(points: List<LatLon?>, from: LatLon, to: LatLon, radius: Double = 1500.0): Pair<Int, Int>? {
        fun nearest(p: LatLon, after: Int): Int? {
            var best: Int? = null; var bestD = Double.MAX_VALUE
            for (i in points.indices) {
                if (i <= after) continue
                val s = points[i] ?: continue
                val d = s.distanceTo(p)
                if (d <= radius && d < bestD) { best = i; bestD = d }
            }
            return best
        }
        val i = nearest(from, -1) ?: return null
        val j = nearest(to, i) ?: return null
        return i to j
    }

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
        fun info(train: Int, from: LatLon, to: LatLon, radius: Double = 1500.0, source: Source = Source.NS): Info? {
            val t = trains[train] ?: return null
            val (i, j) = span(t.stations.map { stations[it] }, from, to, radius) ?: return null
            val part = t.sections.subList(i, j)
            val level = part.mapNotNull { it.level }.maxByOrNull { it.code } ?: return null
            return Info(level, part[0].vehicle, part[0].coaches, part.map { it.coaches }.toSet().size > 1, source)
        }
    }

    /** Live occupancy in Norway from Entur's journey planner (GraphQL, open data under NLOD). */
    object Entur {
        const val ENDPOINT = "https://api.entur.io/journey-planner/v3/graphql"
        /** Entur asks every client to name itself ("<company>-<application>"); no key. */
        const val CLIENT_NAME = "publit-app"

        /** ServiceJourney ID and operating day of a ride in Transitous' Entur feed ("…_no-Entur_RUT:ServiceJourney:…"). */
        fun journey(leg: Leg): Pair<String, String>? {
            if (!leg.isTransit) return null
            val tripId = leg.tripId ?: return null
            val day = tripIdDay(tripId) ?: return null
            val at = tripId.indexOf("_no-Entur_").takeIf { it >= 0 } ?: return null
            val id = tripId.substring(at + "_no-Entur_".length)
            return if (id.contains(":ServiceJourney:")) id to day else null
        }

        /** Entur only knows what vehicles report now: from 30 min before the ride until it ends. */
        fun isLiveWindow(leg: Leg, now: Instant): Boolean =
            !now.isBefore(leg.startTime.minusSeconds(30 * 60)) && !now.isAfter(leg.endTime.plusSeconds(5 * 60))

        fun requestBody(id: String, day: String): String = buildJsonObject {
            put("query", "query(\$id: String!, \$date: Date) { serviceJourney(id: \$id) { estimatedCalls(date: \$date) " +
                "{ quay { latitude longitude } occupancyStatus } } }")
            put("variables", buildJsonObject { put("id", id); put("date", day) })
        }.toString()

        data class Call(val position: LatLon?, val level: Level?)

        fun level(status: String?): Level? = when (status) {
            "empty", "manySeatsAvailable" -> Level.MANY
            "fewSeatsAvailable" -> Level.FEW
            "standingRoomOnly" -> Level.STANDING
            "crushedStandingRoomOnly", "full", "notAcceptingPassengers" -> Level.FULL
            else -> null
        }

        fun calls(json: String): List<Call>? = runCatching {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: return null
            val sj = (root["data"] as? JsonObject)?.get("serviceJourney") as? JsonObject ?: return null
            val list = sj["estimatedCalls"] as? JsonArray ?: return null
            list.map { c ->
                val o = c as? JsonObject
                val q = o?.get("quay") as? JsonObject
                val lat = (q?.get("latitude") as? JsonPrimitive)?.doubleOrNull
                val lon = (q?.get("longitude") as? JsonPrimitive)?.doubleOrNull
                val status = (o?.get("occupancyStatus") as? JsonPrimitive)?.takeIf { it.isString }?.content
                Call(if (lat != null && lon != null) LatLon(lat, lon) else null, level(status))
            }
        }.getOrNull()

        /** The busiest reported departure between boarding and getting off. */
        fun info(calls: List<Call>, from: LatLon, to: LatLon): Info? {
            val (i, j) = span(calls.map { it.position }, from, to) ?: return null
            val level = calls.subList(i, j).mapNotNull { it.level }.maxByOrNull { it.code } ?: return null
            return Info(level, null, 0, false, Source.ENTUR)
        }
    }
}

/**
 * The day files, each downloaded at most every six hours and only for covered rides (old file kept on
 * failure), and the last live answers (asked again after two minutes at the earliest).
 */
object CrowdingStore {
    private const val REMOTE = "https://publit.eu/%s/data/%s.txt.gz"
    private val days = HashMap<String, Crowding.Day>()
    private val checked = HashMap<String, Long>()
    private val live = HashMap<String, Pair<Long, Crowding.Info?>>()
    @Volatile var dir: File? = null

    fun init(ctx: Context) { dir = File(ctx.cacheDir, "crowding").apply { mkdirs() } }

    @Synchronized fun day(path: String, date: String): Crowding.Day? {
        days["$path/$date"]?.let { return it }
        val text = runCatching { File(File(dir ?: return null, path), "$date.txt").readText() }.getOrNull() ?: return null
        return Crowding.Day(text).takeIf { !it.isEmpty }?.also { days["$path/$date"] = it }
    }

    @Synchronized fun install(text: String, path: String = "ns"): Boolean {
        val d = Crowding.Day(text)
        if (d.date.isEmpty() || d.isEmpty) return false
        days["$path/${d.date}"] = d
        dir?.let { runCatching { File(it, path).apply { mkdirs() }.let { f -> File(f, "${d.date}.txt").writeText(text) } } }
        return true
    }

    /** Whether any source can say something about this ride (no download). */
    fun covers(leg: Leg): Boolean = Crowding.dayProvider(leg) != null || Crowding.Entur.journey(leg) != null

    private fun liveKey(leg: Leg, j: Pair<String, String>) =
        "${j.second}|${j.first}|${leg.from.lat},${leg.from.lon}|${leg.to.lat},${leg.to.lon}"

    /** What is known now (no download). */
    fun info(leg: Leg): Crowding.Info? {
        Crowding.dayProvider(leg)?.let { p ->
            val n = Crowding.trainNumber(leg) ?: return null
            return day(p.path, Crowding.operatingDay(leg, p.timeZone))
                ?.info(n, leg.from.coordinate, leg.to.coordinate, source = p.source)
        }
        val j = Crowding.Entur.journey(leg) ?: return null
        return synchronized(this) { live[liveKey(leg, j)]?.second }
    }

    /** Downloads what is due for the ride, then answers. Call off the main thread. */
    fun load(leg: Leg, nowMs: Long = System.currentTimeMillis()): Crowding.Info? {
        Crowding.dayProvider(leg)?.let { p ->
            val date = Crowding.operatingDay(leg, p.timeZone)
            val key = "${p.path}/$date"
            val due = synchronized(this) {
                (checked[key]?.let { nowMs - it > 6 * 3_600_000L } ?: true).also { if (it) checked[key] = nowMs }
            }
            if (due) runCatching {
                val conn = java.net.URL(REMOTE.format(p.path, date)).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 15_000; conn.readTimeout = 20_000
                conn.setRequestProperty("User-Agent", "Publit")
                try {
                    if (conn.responseCode == 200) {
                        val raw = conn.inputStream.readBytes()
                        val bytes = runCatching { GZIPInputStream(raw.inputStream()).use { it.readBytes() } }.getOrNull() ?: raw
                        val text = bytes.toString(Charsets.UTF_8)
                        if (text.startsWith("D|")) install(text, p.path)
                    }
                } finally { conn.disconnect() }
            }
            return info(leg)
        }
        val j = Crowding.Entur.journey(leg) ?: return null
        if (!Crowding.Entur.isLiveWindow(leg, Instant.ofEpochMilli(nowMs))) return info(leg)
        val key = liveKey(leg, j)
        val fresh = synchronized(this) { live[key]?.let { nowMs - it.first < 120_000L } ?: false }
        if (fresh) return info(leg)
        runCatching {
            val conn = java.net.URL(Crowding.Entur.ENDPOINT).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 10_000; conn.readTimeout = 15_000
            conn.requestMethod = "POST"; conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("ET-Client-Name", Crowding.Entur.CLIENT_NAME)
            try {
                conn.outputStream.use { it.write(Crowding.Entur.requestBody(j.first, j.second).toByteArray()) }
                if (conn.responseCode == 200) {
                    val calls = Crowding.Entur.calls(conn.inputStream.readBytes().toString(Charsets.UTF_8))
                    if (calls != null) {
                        val answer = Crowding.Entur.info(calls, leg.from.coordinate, leg.to.coordinate)
                        synchronized(this) { live[key] = nowMs to answer }
                    }
                }
            } finally { conn.disconnect() }
        }
        return info(leg)
    }
}
