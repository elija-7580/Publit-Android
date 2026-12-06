// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import java.time.Instant

/**
 * Disruptions drawn on a map (Dec 2026, iOS `DisruptionMap`): feeds give alerts only as text per stop or ride and
 * mark stops or whole rides as cancelled, never a shape of the closure. So a map shows the stretch that does not run
 * (from the last stop served before cancelled stops to the first one after, or the whole ride) as red dashes, and a
 * warning sign at each stop with a current alert (or a cancelled stop).
 */
data class DisruptionMap(val closures: List<Closure> = emptyList(), val warnings: List<Warning> = emptyList()) {
    data class Closure(val path: List<LatLon>, val wholeRide: Boolean)
    /** [severe]: no service or a severe alert (red), else amber. [title] is empty for a cancelled stop without alert. */
    data class Warning(val at: LatLon, val stop: String, val kind: String, val title: String, val severe: Boolean)

    val isEmpty get() = closures.isEmpty() && warnings.isEmpty()

    companion object {
        /** Same wording as iOS `Alert.kind`. */
        fun kind(a: Alert): String {
            val text = (a.headerText + " " + a.descriptionText).lowercase()
            if (listOf("schienenersatz", "ersatzverkehr", "replacement bus", "rail replacement").any { it in text })
                return L10n.t("Replacement service information")
            return when (a.effect) {
                "NO_SERVICE" -> L10n.t("No service")
                "DETOUR", "STOP_MOVED" -> L10n.t("Diversion or stop change")
                "SIGNIFICANT_DELAYS" -> L10n.t("Major delays")
                "REDUCED_SERVICE", "MODIFIED_SERVICE" -> L10n.t("Service changes")
                else -> L10n.t("Service alert")
            }
        }

        fun of(stops: List<Place>, path: List<LatLon>, cancelled: Boolean, from: Instant? = null, to: Instant? = null,
               now: Instant = Instant.now()): DisruptionMap {
            if (stops.size < 2) return DisruptionMap()
            val line = if (path.size > 1) path else stops.map { it.coordinate }
            val skipped = stops.map { it.cancelled == true }
            val closures = ArrayList<Closure>()
            if (cancelled || skipped.all { it }) {
                closures += Closure(line, wholeRide = true)
            } else {
                var i = 0
                while (i < stops.size) {
                    if (!skipped[i]) { i++; continue }
                    var j = i
                    while (j + 1 < stops.size && skipped[j + 1]) j++
                    val a = stops[maxOf(i - 1, 0)].coordinate
                    val b = stops[minOf(j + 1, stops.size - 1)].coordinate
                    val cut = OnBoardPlan.cut(line, a, b)
                    closures += Closure(if (cut.size > 1) cut else listOf(a, b), wholeRide = false)
                    i = j + 1
                }
            }
            val warnings = ArrayList<Warning>()
            val seen = HashSet<String>()
            for (stop in stops) {
                if (!seen.add(stop.stationId)) continue
                val at = stop.departure ?: stop.arrival ?: from
                val first = Alerts.relevant(stop.alertsList, now, at ?: from, at ?: to).firstOrNull()
                if (first != null) {
                    warnings += Warning(stop.coordinate, stop.name, kind(first), first.headerText, Alerts.priority(first) == 0)
                } else if (stop.cancelled == true && !cancelled) {
                    warnings += Warning(stop.coordinate, stop.name, L10n.t("Cancelled"), "", true)
                }
            }
            return DisruptionMap(closures, warnings)
        }

        fun of(leg: Leg, now: Instant = Instant.now()): DisruptionMap =
            if (!leg.isTransit) DisruptionMap()
            else of(leg.allStops, leg.mapPath, leg.cancelled == true, leg.startTime, leg.endTime, now)

        /** Every ride of a route; a stop shared by two rides gets one sign. */
        fun of(it: Itinerary, now: Instant = Instant.now()): DisruptionMap {
            val closures = ArrayList<Closure>()
            val warnings = ArrayList<Warning>()
            val seen = HashSet<LatLon>()
            for (leg in it.legs) {
                if (!leg.isTransit) continue
                val d = of(leg, now)
                closures += d.closures
                warnings += d.warnings.filter { w -> seen.add(w.at) }
            }
            return DisruptionMap(closures, warnings)
        }
    }
}
