// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.wear

import android.content.Context
import android.util.Log
import io.github.elija7580.publit.watchlink.TripFollow
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

/**
 * The phone is out of reach during a trip: the watch asks Transitous itself for the rides the phone named and keeps
 * the countdown live (Publit#242, logic in [TripFollow]). Uses the watch's own connection (Wi-Fi or LTE); without
 * one it fails quietly and the last state stays. Only the vehicle's public trip id goes out, as for departures.
 */
object TripFollower {
    private const val TAG = "TripFollower"

    /** One refresh; true when the times on the watch are now as Transitous has them. Blocking: call off the main thread. */
    fun refresh(ctx: Context): Boolean {
        val trip = LiveTripStore.trip(ctx).value ?: return false
        val wanted = TripFollow.wanted(trip.refs, trip.lineLeg)
        if (wanted.isEmpty()) return false
        val now = wanted.associateWith { ref -> runCatching { TripFollow.legTimes(ref, stopTimes(fetch(ref.trip))) }
            .onFailure { Log.w(TAG, "no times for a ride", it) }.getOrNull() }
        if (now.values.all { it == null }) return false
        val line = trip.refs.firstOrNull { it.leg == trip.lineLeg }
        val last = trip.refs.maxByOrNull { it.leg }
        // From the phone's last state, not from what the watch moved before: shifts never add up.
        val base = LiveTripStore.phoneState(ctx)?.takeIf { it.id == trip.id } ?: return false
        val times = TripFollow.apply(TripFollow.Times(base.next, base.legTime, base.end, base.delay), base.cue,
            line, line?.let { now[it] }, last, last?.let { now[it] })
        LiveTripStore.follow(ctx, base.id, times, System.currentTimeMillis())
        return true
    }

    private fun fetch(tripId: String): String {
        val connection = URL("https://api.transitous.org/api/v6/trip?tripId=" + URLEncoder.encode(tripId, "UTF-8")).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000; connection.readTimeout = 20_000
        connection.setRequestProperty("Accept-Encoding", "gzip")
        connection.setRequestProperty("User-Agent", "Publit/0.8.0 (WearOS; +https://github.com/elija-7580/Publit-Android)")
        try {
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            val body = if (connection.contentEncoding.equals("gzip", ignoreCase = true)) java.util.zip.GZIPInputStream(connection.inputStream) else connection.inputStream
            return body.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
    }

    /** Every stop of the ride in order (first stop, the ones between, last stop) with its live times. */
    internal fun stopTimes(json: String): List<TripFollow.StopTime> {
        val leg = JSONObject(json).getJSONArray("legs").let { legs ->
            (0 until legs.length()).map { legs.getJSONObject(it) }.firstOrNull { it.has("tripId") } ?: return emptyList()
        }
        val places = buildList {
            add(leg.getJSONObject("from"))
            leg.optJSONArray("intermediateStops")?.let { a -> for (i in 0 until a.length()) add(a.getJSONObject(i)) }
            add(leg.getJSONObject("to"))
        }
        fun time(p: JSONObject, key: String) = p.optString(key).takeIf { it.isNotBlank() && it != "null" }
            ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
        return places.mapNotNull { p ->
            val id = p.optString("stopId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            TripFollow.StopTime(id, time(p, "arrival"), time(p, "departure"))
        }
    }
}
