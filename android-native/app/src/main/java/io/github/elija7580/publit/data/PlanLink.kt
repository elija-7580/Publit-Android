// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.LatLon
import java.net.URLDecoder

/**
 * Routes typed into a link, leaving now (for Shortcuts/automation apps, DeepLink.plan on iOS):
 * `publit://plan?to=…[&from=…]`, also `destination`/`origin` as in Google Maps links, and
 * `publit://place?name=…` without coordinates. Each end is a name to search (near the current
 * location) or `lat,lon`; without `from`, or with a start where the phone is, from here.
 */
data class PlanLink(val from: End?, val to: End) {
    data class End(val text: String, val at: LatLon?)

    companion object {
        /** The query of the link (still percent-encoded); null without a destination. */
        fun parse(query: String?, host: String = "plan"): PlanLink? {
            val items = (query ?: "").split('&').mapNotNull { pair ->
                val kv = pair.split('=', limit = 2)
                if (kv.size != 2) null else kv[0].lowercase() to runCatching { URLDecoder.decode(kv[1], "UTF-8") }.getOrNull()
            }
            fun value(vararg names: String) = names.firstNotNullOfOrNull { n -> items.firstOrNull { it.first == n && !it.second.isNullOrBlank() }?.second }
            val to = end(if (host == "place") value("name") else value("to", "destination", "daddr")) ?: return null
            return PlanLink(if (host == "place") null else end(value("from", "origin", "saddr")), to)
        }

        fun end(value: String?): End? {
            val raw = value?.trim()?.takeIf { it.isNotEmpty() && it.length <= 200 } ?: return null
            val parts = raw.replace(" ", "").split(',')
            val at = if (parts.size == 2) {
                val lat = parts[0].toDoubleOrNull(); val lon = parts[1].toDoubleOrNull()
                if (lat != null && lon != null && lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) LatLon(lat, lon) else null
            } else null
            return End(raw, at)
        }

        /** A start less than about 150 m from the phone counts as "Current location" (Shortcuts' Current Location). */
        fun isHere(at: LatLon, here: LatLon?): Boolean = here != null && at.distanceTo(here) < 150
    }
}
