package io.github.elija7580.publit.data

import io.github.elija7580.publit.BuildConfigInfo
import io.github.elija7580.publit.core.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** A numbered or lettered way out of a station ("A", "B2", "12") from OpenStreetMap (StationEntrance on iOS). */
data class StationEntrance(val id: Long, val ref: String, val coordinate: LatLon)

/**
 * The signed exit number for walks that come up from an underground station: "Take exit B2" (StationExits on iOS).
 * OpenStreetMap has it as `ref` on `railway=subway_entrance`; asked from Overpass once per station, kept on disk
 * for 30 days ([cacheFile]).
 */
object StationExits {
    const val RADIUS = 250.0
    const val NEAR_EXIT = 40.0
    const val NEAR_PATH = 20.0
    /** No door on the way: the signed one at most this much out of the way towards where the walk heads. */
    const val MAX_DETOUR = 150.0
    /** Where the walk heads, for that: this far along it (or its end). */
    const val HEADING_AHEAD = 300.0
    private val endpoints = listOf("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter",
        "https://overpass.private.coffee/api/interpreter")

    private val areas = ConcurrentHashMap<String, List<StationEntrance>>()
    /** When each area was looked up, for [CACHE_LIFETIME]. */
    private val fetchedAt = ConcurrentHashMap<String, Long>()
    /** Where found entrances are kept between launches (set by the app); null: this session only (tests). */
    @Volatile var cacheFile: java.io.File? = null
        set(value) { field = value; cacheLoaded = false }
    @Volatile private var cacheLoaded = false
    /** Entrances rarely change: an area found is trusted 30 days, one with none found 3 days (iOS StationExits). */
    const val CACHE_LIFETIME = 30L * 24 * 3600 * 1000
    const val EMPTY_LIFETIME = 3L * 24 * 3600 * 1000
    const val CACHE_LIMIT = 400
    private val walks = ConcurrentHashMap<String, String>()
    private val failed = ConcurrentHashMap<String, Long>()

    /** The walk after a ride that ends underground, unless it only changes to another underground platform. */
    fun leavesUnderground(legs: List<Leg>, i: Int): Boolean {
        if (i <= 0 || i >= legs.size || legs[i].isTransit) return false
        val walk = legs[i]; val before = legs[i - 1]
        if (!before.isTransit) return false
        val levels = walk.steps.orEmpty().flatMap { listOf(it.fromLevel, it.toLevel) }.filterNotNull()
        val startsBelow = (levels.firstOrNull() ?: 0.0) < 0
        if (!startsBelow && before.mode != "SUBWAY") return false
        if (levels.isNotEmpty() && startsBelow) return levels.any { it >= 0 }
        val next = legs.getOrNull(i + 1)
        if (next != null && next.mode == "SUBWAY" && (walk.distance ?: Double.MAX_VALUE) < 250) return false
        return true
    }

    private fun key(p: LatLon) = String.format(Locale.ROOT, "%.5f,%.5f", p.lat, p.lon)
    fun walkKey(leg: Leg) = key(leg.from.coordinate) + ">" + key(leg.to.coordinate)
    fun areaKey(p: LatLon) = String.format(Locale.ROOT, "%.3f,%.3f", p.lat, p.lon)

    fun entrances(leg: Leg): List<StationEntrance>? { loadCache(); return walks[walkKey(leg)]?.let { areas[it] } }

    fun store(entrances: List<StationEntrance>, leg: Leg, at: Long = System.currentTimeMillis()) {
        val area = areaKey(leg.from.coordinate)
        walks[walkKey(leg)] = area; areas[area] = entrances; fetchedAt[area] = at
    }

    fun clear() { areas.clear(); walks.clear(); failed.clear(); fetchedAt.clear(); cacheLoaded = false }

    @Synchronized
    private fun loadCache() {
        if (cacheLoaded) return
        cacheLoaded = true
        val text = runCatching { cacheFile?.takeIf { it.exists() }?.readText() }.getOrNull() ?: return
        runCatching {
            val root = JSONObject(text)
            for (area in root.keys()) {
                if (areas.containsKey(area)) continue
                val entry = root.getJSONObject(area)
                val list = entry.getJSONArray("e")
                areas[area] = (0 until list.length()).map { i ->
                    val e = list.getJSONObject(i)
                    StationEntrance(e.getLong("id"), e.getString("ref"), LatLon(e.getDouble("lat"), e.getDouble("lon")))
                }
                fetchedAt[area] = entry.getLong("at")
            }
        }
    }

    /** Writes what is known to disk (the newest [CACHE_LIMIT] stations). */
    @Synchronized
    fun saveCache() {
        val file = cacheFile ?: return
        val root = JSONObject()
        val keep = areas.keys.sortedByDescending { fetchedAt[it] ?: 0L }.take(CACHE_LIMIT)
        for (area in keep) {
            val list = org.json.JSONArray()
            for (e in areas[area].orEmpty()) list.put(JSONObject().put("id", e.id).put("ref", e.ref)
                .put("lat", e.coordinate.lat).put("lon", e.coordinate.lon))
            root.put(area, JSONObject().put("at", fetchedAt[area] ?: System.currentTimeMillis()).put("e", list))
        }
        runCatching {
            val tmp = java.io.File(file.parentFile, file.name + ".tmp")
            tmp.writeText(root.toString()); tmp.renameTo(file)
        }
    }

    /** Looks up the stations the itinerary leaves on foot; true when it has exit numbers. */
    suspend fun load(it: Itinerary): Boolean = withContext(Dispatchers.IO) {
        loadCache()
        var found = false
        var changed = false
        val now = System.currentTimeMillis()
        for (i in it.legs.indices) {
            if (!leavesUnderground(it.legs, i)) continue
            val leg = it.legs[i]
            val area = areaKey(leg.from.coordinate)
            walks[walkKey(leg)] = area
            val kept = areas[area]
            if (kept != null) {
                found = found || kept.isNotEmpty()
                val age = now - (fetchedAt[area] ?: now)
                if (age < (if (kept.isEmpty()) EMPTY_LIFETIME else CACHE_LIFETIME)) continue
            }
            val f = failed[area]
            if (f != null && now - f < 300_000) continue
            // Failed: what is kept from before stays in use.
            val result = requestWithRetry(leg.from.coordinate)
            if (result == null) failed[area] = now
            else { areas[area] = result; fetchedAt[area] = now; changed = true; found = found || result.isNotEmpty() }
        }
        if (changed) saveCache()
        found
    }

    fun query(p: LatLon): String {
        val at = String.format(Locale.ROOT, "%d,%.6f,%.6f", RADIUS.toInt(), p.lat, p.lon)
        return "[out:json][timeout:10];" +
            "(node(around:$at)[\"railway\"~\"^(subway_entrance|train_station_entrance)$\"][\"ref\"];" +
            "node(around:$at)[\"public_transport\"=\"entrance\"][\"ref\"];);out;"
    }

    private fun request(p: LatLon, servers: List<String> = endpoints): List<StationEntrance>? {
        val body = "data=" + URLEncoder.encode(query(p), "UTF-8")
        for (e in servers) {
            val text = runCatching {
                val conn = (URL(e).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = 15_000
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded"); setRequestProperty("User-Agent", BuildConfigInfo.userAgent)
                }
                try { conn.outputStream.use { it.write(body.toByteArray()) }; if (conn.responseCode != 200) null else conn.inputStream.bufferedReader().use { it.readText() } }
                finally { conn.disconnect() }
            }.getOrNull() ?: continue
            return runCatching { parse(text) }.getOrNull() ?: continue
        }
        return null
    }

    /** Each server once, then the main one again after a short wait: it is often only busy for a moment
     *  (429, 504), and the other public servers are down for days at times (04.12.2026 both answered "200"
     *  with an error page), so one busy answer used to mean no exit numbers at all. */
    private suspend fun requestWithRetry(p: LatLon): List<StationEntrance>? {
        request(p)?.let { return it }
        kotlinx.coroutines.delay(2_000)
        return request(p, endpoints.take(1))
    }

    fun parse(text: String): List<StationEntrance> {
        val els = JSONObject(text).getJSONArray("elements")
        return (0 until els.length()).mapNotNull { i ->
            val el = els.optJSONObject(i) ?: return@mapNotNull null
            if (!el.has("lat") || !el.has("lon")) return@mapNotNull null
            val tags = el.optJSONObject("tags")
            val ref = (tags?.optString("ref")?.let(::clean) ?: tags?.optString("local_ref")?.let(::clean)) ?: return@mapNotNull null
            StationEntrance(el.optLong("id"), ref, LatLon(el.getDouble("lat"), el.getDouble("lon")))
        }
    }

    /** Exit numbers are short ("A", "B2", "12"); longer refs are internal codes, not signs. */
    fun clean(ref: String): String? = ref.trim().takeIf { it.isNotEmpty() && it.length <= 6 && ';' !in it }

    /** The entrance the route passes through, else the nearest to where it reaches the street, else the first next to the path. */
    fun pick(entrances: List<StationEntrance>, path: List<LatLon>, exitPoint: LatLon?, exitAlong: Double?, nodes: Set<Long>): StationEntrance? {
        if (entrances.isEmpty()) return null
        fun along(e: StationEntrance) = PathGeometry.locate(e.coordinate, path)
        entrances.filter { it.id in nodes }.minByOrNull { along(it)?.along ?: 0.0 }?.let { return it }
        if (exitPoint != null) {
            val near = entrances.minByOrNull { it.coordinate.distanceTo(exitPoint) }
            if (near != null && near.coordinate.distanceTo(exitPoint) <= NEAR_EXIT) return near
        }
        val limit = exitAlong?.let { it + NEAR_EXIT } ?: Double.MAX_VALUE
        entrances.mapNotNull { e -> along(e)?.takeIf { it.offset <= NEAR_PATH && it.along <= limit }?.let { e to it.along } }
            .minByOrNull { it.second }?.first?.let { return it }
        // No door on the way (rough walk path): the door least out of the way towards where the walk heads.
        val start = path.firstOrNull() ?: return null
        val ahead = PathGeometry.point(minOf(PathGeometry.length(path), HEADING_AHEAD), path) ?: return null
        val straight = start.distanceTo(ahead)
        if (straight <= NEAR_EXIT) return null
        fun detour(e: StationEntrance) = start.distanceTo(e.coordinate) + e.coordinate.distanceTo(ahead) - straight
        return entrances.filter { detour(it) <= MAX_DETOUR }.minByOrNull { detour(it) }
    }
}
