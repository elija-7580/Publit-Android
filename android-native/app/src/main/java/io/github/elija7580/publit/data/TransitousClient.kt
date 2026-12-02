package io.github.elija7580.publit.data

import io.github.elija7580.publit.BuildConfigInfo
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class ApiException(message: String) : IOException(message)

/**
 * Transitous (MOTIS) API, as TransitousClient in the iOS app. Usage policy: open source,
 * non-commercial, identifying User-Agent, visible attribution.
 */
class TransitousClient(
    private val base: String = "https://api.transitous.org",
    private val cacheDir: File? = null,
    /** Overall limit for one whole request, however slowly its answer arrives (Publit#218). */
    private val deadlineMs: Long = HttpDeadline.ROUTER_MS,
) {
    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    private class Entry(val url: String, val body: String, val at: Long)
    private val memory = ConcurrentHashMap<String, Entry>()

    /** Departures around a point; `modes` from ModeFilter.apiValue, null for all. */
    suspend fun departures(near: LatLon, radius: Int, count: Int, modes: String? = null): StopTimesResponse {
        val q = mutableListOf("center" to near.apiValue, "withAlerts" to "true", "radius" to radius.toString(), "n" to count.toString())
        modes?.let { q += "mode" to it }
        val body = get("/api/v6/stoptimes", q, maxAgeSeconds = 20)
        return off {
            val res = json.decodeFromString(StopTimesResponse.serializer(), body)
            if (res.stopTimes.isNotEmpty()) saveLastNearby(body, near, modes)
            res.copy(stopTimes = io.github.elija7580.publit.live.LiveOverlay.applyStopTimes(res.stopTimes))
        }
    }

    /** Departures at a stop; `radius` also includes the other platforms of the station. */
    suspend fun departures(stopId: String, count: Int, radius: Int? = null, modes: String? = null,
                           time: java.time.Instant? = null, window: Int? = null, maxAge: Long = 15): StopTimesResponse {
        val q = mutableListOf("stopId" to stopId, "n" to count.toString(), "withAlerts" to "true")
        time?.let { q += "time" to it.toString() }
        window?.let { q += "window" to it.toString() }
        radius?.let { q += "radius" to it.toString() }
        modes?.let { q += "mode" to it }
        val body = get("/api/v6/stoptimes", q, maxAgeSeconds = maxAge)
        return off {
            val res = json.decodeFromString(StopTimesResponse.serializer(), body)
            res.copy(stopTimes = io.github.elija7580.publit.live.LiveOverlay.applyStopTimes(res.stopTimes))
        }
    }

    /** Places and stops for a search text, nearby ones first. `type` asks for one kind only ("STOP"). */
    suspend fun geocode(text: String, near: LatLon?, language: String, type: String? = null): List<GeocodeMatch> {
        val q = mutableListOf("text" to text, "numResults" to "15", "language" to language)
        type?.let { q += "type" to it }
        near?.let { q += "place" to LatLon.format(it.lat, 2) + "," + LatLon.format(it.lon, 2); q += "placeBias" to "5" }
        val body = get("/api/v1/geocode", q, 3600)
        return off { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(GeocodeMatch.serializer()), body) }
    }

    /** What lies at a point (ChooseOnMapView on iOS): nearest addresses and places first. */
    suspend fun reverseGeocode(at: LatLon, language: String): List<GeocodeMatch> {
        val body = get("/api/v1/reverse-geocode",
            listOf("place" to LatLon.format(at.lat, 5) + "," + LatLon.format(at.lon, 5), "language" to language), 86_400)
        return off { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(GeocodeMatch.serializer()), body) }
    }

    /** Routes; `maxWalk` (s) to the first and from the last stop. `time` null = now. */
    suspend fun plan(from: LatLon, to: LatLon, time: java.time.Instant?, arriveBy: Boolean, maxWalk: Int = 1800,
                     pageCursor: String? = null, options: RouteOptions = RouteOptions(), fromStop: String? = null,
                     via: PlanVia? = null, area: AreaPlan.StreetLegs? = null): PlanResponse {
        var q = mutableListOf(
            // A stop ID starts at the stop itself (planning from a vehicle: the router can board it there again).
            "fromPlace" to (fromStop ?: from.apiValue), "toPlace" to to.apiValue, "arriveBy" to arriveBy.toString(),
            "useRoutedTransfers" to "true", "maxPreTransitTime" to maxWalk.toString(), "withFares" to "true",
            "maxPostTransitTime" to maxWalk.toString(), "maxDirectTime" to "3600", "directModes" to "WALK",
        )
        if (options.preTransitModes != listOf("WALK")) q += "preTransitModes" to options.preTransitModes.joinToString(",")
        if (options.postTransitModes != listOf("WALK")) q += "postTransitModes" to options.postTransitModes.joinToString(",")
        options.transitModesValue?.let { q += "transitModes" to it }
        options.maxTransfers?.let { q += "maxTransfers" to it.toString() }
        if (options.wheelchair) q += "pedestrianProfile" to "WHEELCHAIR"
        // Own bike on board: only rides that carry bikes.
        if (options.bikeAlong) q += "requireBikeTransport" to "true"
        time?.let { q += "time" to it.toString() }
        pageCursor?.let { q += "pageCursor" to it }
        // Via a station (wish #35): only routes through it, staying there at least that long (0 = riding through).
        via?.let { q += "via" to it.stopId; q += "viaMinimumStay" to it.stayMinutes.coerceAtLeast(0).toString() }
        // "Arrive by" without slower direct rides: with them the server adds routes from the destination to the start
        // (Publit#188); `facing` below stays as a safety net.
        q += SmartRouting.queryItems(arriveBy)
        // "Anywhere nearby" (Publit#223): the area ends' street legs in place of the usual walk.
        area?.let { q = AreaPlan.query(q, it).toMutableList() }
        val body = get("/api/v6/plan", q, if (time == null) 20 else 60, if (options.isSlowSearch || area != null) 45_000 else 20_000)
        val res = off { json.decodeFromString(PlanResponse.serializer(), body).facing(from, to) }
        // Own tickets: rides they do not cover (an IC filed as plain RAIL, a train abroad) come out here;
        // so do long-distance trains by name with "Without long-distance trains".
        val covered = if (!options.filtersRides) res.itineraries else res.itineraries.filter(options::allows)
        // The line of each ride without the server's detours over other tracks (LegShape, Publit#114).
        val tidy = off { covered.map { LegShape.tidy(it) } }
        return res.copy(itineraries = io.github.elija7580.publit.live.LiveOverlay.apply(tidy))
    }

    /** Cycling or driving the whole way, for the comparison under the routes (reused for 15 min). */
    suspend fun streetRoutes(from: LatLon, to: LatLon, time: java.time.Instant?, arriveBy: Boolean, mode: String): List<Itinerary> {
        val q = mutableListOf("fromPlace" to from.apiValue, "toPlace" to to.apiValue, "arriveBy" to arriveBy.toString(),
            "transitModes" to "", "directModes" to mode, "maxDirectTime" to "21600")
        time?.let { q += "time" to it.toString() }
        // "Use my cycling speed": the bike comparison at your own pace.
        if (mode == "BIKE") SmartRouting.ownCyclingSpeed()?.let { q += "cyclingSpeed" to it.toString() }
        val body = get("/api/v6/plan", q, 900)
        return off { json.decodeFromString(PlanResponse.serializer(), body).direct }
    }

    /** Stops in a box, for the station map. */
    suspend fun mapStops(min: LatLon, max: LatLon, zoom: Int): List<MapStop> {
        val body = get("/api/v6/map/stops", listOf("min" to min.apiValue, "max" to max.apiValue, "zoom" to zoom.toString()), 3600)
        return off { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(MapStop.serializer()), body) }
    }

    /** Vehicle segments in a box and time window, for the live map. */
    suspend fun mapTrips(min: LatLon, max: LatLon, zoom: Int, start: java.time.Instant, end: java.time.Instant): List<TripSegment> {
        val body = get("/api/v6/map/trips", listOf(
            "min" to min.apiValue, "max" to max.apiValue, "zoom" to zoom.toString(), "startTime" to start.toString(), "endTime" to end.toString(),
            "precision" to if (zoom >= 14) "5" else "4"), 15)
        // Zoomed out over several countries the answer is about 1 MB: never parsed on the main thread.
        return off { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(TripSegment.serializer()), body) }
    }

    /** Bike and scooter sharing stations and free vehicles in a box. */
    suspend fun rentals(min: LatLon, max: LatLon): RentalsResponse {
        val body = get("/api/v1/rentals", listOf(
            "min" to min.apiValue, "max" to max.apiValue, "withProviders" to "false", "withStations" to "true", "withVehicles" to "true", "withZones" to "false"), 60)
        return off { json.decodeFromString(RentalsResponse.serializer(), body) }
    }

    /** New live times for a planned route (refresh-itinerary). */
    suspend fun refresh(itineraryId: String): Itinerary {
        // A route planned from a vehicle (OnBoardPlan): the ride from the vehicle's trip, the rest from its planned route.
        OnBoardPlan.decodeId(itineraryId)?.let { ref ->
            val rest = ref.rest?.let { refreshPlanned(it) }
            return OnBoardPlan.refreshed(ref, trip(ref.tripId), rest) ?: throw IllegalStateException("ride no longer found")
        }
        return refreshPlanned(itineraryId)
    }

    private suspend fun refreshPlanned(itineraryId: String): Itinerary {
        val body = get("/api/v6/refresh-itinerary", listOf("itineraryId" to itineraryId, "withFares" to "false"), 0)
        val tidy = off { LegShape.tidy(json.decodeFromString(Itinerary.serializer(), body)) }
        return io.github.elija7580.publit.live.LiveOverlay.apply(tidy, budget = 3000)
    }

    /** One vehicle's whole trip, with live stop times. */
    suspend fun trip(id: String): Itinerary {
        val body = get("/api/v6/trip", listOf("tripId" to id), 15)
        return off { LegShape.tidy(json.decodeFromString(Itinerary.serializer(), body)) }
    }

    /**
     * Parsing and shaping answers off the main thread. `get` only moved the download to IO: the
     * JSON (a route list, a live map of several countries, about 1 MB) was then parsed on the caller's
     * thread, which for screens is the main thread, and the app froze for a moment on every refresh.
     */
    private suspend fun <T> off(block: suspend () -> T): T = withContext(Dispatchers.Default) { block() }

    @Serializable
    private data class LastNearby(val lat: Double, val lon: Double, val modes: String? = null, val at: Long, val body: String)

    /** The last Nearby board (shown at once while GPS and network start). */
    suspend fun lastNearby(maxAgeSeconds: Long, modes: String?): Pair<StopTimesResponse, LatLon>? = withContext(Dispatchers.IO) {
        val f = cacheDir?.let { File(it, "last-nearby.json") }?.takeIf { it.exists() } ?: return@withContext null
        runCatching {
            val last = json.decodeFromString(LastNearby.serializer(), f.readText())
            if (last.modes != modes || System.currentTimeMillis() - last.at > maxAgeSeconds * 1000) return@runCatching null
            json.decodeFromString(StopTimesResponse.serializer(), last.body) to LatLon(last.lat, last.lon)
        }.getOrNull()
    }

    private fun saveLastNearby(body: String, center: LatLon, modes: String?) {
        val dir = cacheDir ?: return
        runCatching {
            val tmp = File(dir, "last-nearby.json.tmp")
            tmp.writeText(json.encodeToString(LastNearby.serializer(), LastNearby(center.lat, center.lon, modes, System.currentTimeMillis(), body)))
            tmp.renameTo(File(dir, "last-nearby.json"))
        }
    }

    /** Set while screens show a disk copy because the network failed (OfflineNote). */
    val offlineFrom = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)
    private val diskDir: File? = cacheDir?.let { File(it, "responses").apply { mkdirs() } }
    private val diskWritten = ConcurrentHashMap<String, Long>()

    /** Stable short file name for a key (FNV-1a, 64 bit), as ResponseCache on iOS. */
    private fun fileName(key: String): String {
        var h = -0x340d631b7bdddcdbL
        for (b in key.toByteArray()) { h = h xor (b.toLong() and 0xff); h *= 0x100000001b3L }
        return java.lang.Long.toHexString(h)
    }

    /** Disk copies older than a week go, and the oldest above 60 MB (called at launch). */
    fun pruneDisk() {
        val files = diskDir?.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        val weekAgo = System.currentTimeMillis() - 7 * 24 * 3600_000L
        for (f in files) { total += f.length(); if (total > 60L * 1024 * 1024 || f.lastModified() < weekAgo) f.delete() }
    }

    private suspend fun get(path: String, query: List<Pair<String, String>>, maxAgeSeconds: Long, readTimeoutMs: Int = 20_000): String = withContext(Dispatchers.IO) {
        val qs = query.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        val url = "$base$path?$qs"
        memory[url]?.let { if (System.currentTimeMillis() - it.at < maxAgeSeconds * 1000) return@withContext it.body }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = readTimeoutMs
            setRequestProperty("User-Agent", BuildConfigInfo.userAgent)
            setRequestProperty("Accept", "application/json")
        }
        val disk = diskDir?.takeIf { maxAgeSeconds > 0 }?.let { File(it, fileName(url)) }
        try {
            val (status, body) = HttpDeadline.within(conn, deadlineMs) {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                code to (stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "")
            }
            if (status !in 200..299) {
                val message = runCatching { json.decodeFromString(ServerError.serializer(), body).error }.getOrNull()
                throw ApiException(message ?: L10n.f("Server error (HTTP %lld).", status))
            }
            if (memory.size > 40) memory.clear()
            val now = System.currentTimeMillis()
            memory[url] = Entry(url, body, now)
            offlineFrom.value = null
            // Offline copy, at most every 2 min per request (live boards change every few seconds).
            if (disk != null && now - (diskWritten[url] ?: 0) > 120_000) {
                diskWritten[url] = now
                runCatching { val tmp = File(disk.path + ".tmp"); tmp.writeText(body); tmp.renameTo(disk) }
            }
            body
        } catch (e: IOException) {
            if (e is ApiException) throw e
            // No connection: the last copy on disk, however old, with a note on screen.
            val copy = disk?.takeIf { it.exists() } ?: throw e
            offlineFrom.value = copy.lastModified()
            copy.readText()
        } finally {
            conn.disconnect()
        }
    }

    @Serializable private data class ServerError(val error: String)
}
