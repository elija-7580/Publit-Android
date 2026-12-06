// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.watchlink

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The watch keeps the trip's times live by itself while the phone is out of reach (Publit#242). The phone sends,
 * with every state, a reference for each ride: the vehicle's trip id at Transitous, where it is boarded and left,
 * and the times the phone showed. Out of reach, the watch asks Transitous for those rides (the same open API the
 * phone uses; no Publit server) and moves the countdown, the vehicle's time and the arrival by as much as the
 * rides moved since the phone's last state. The phone's next state replaces all of it.
 */
object TripFollow {
    /** One ride of the trip as the phone sent it: leg index, Transitous trip id, stop ids, times shown (epoch ms). */
    data class LegRef(val leg: Int, val trip: String, val from: String, val to: String, val dep: Long, val arr: Long)

    /** A stop of a ride as Transitous gives it now (epoch ms; null where the feed has no time). */
    data class StopTime(val stopId: String, val arrival: Long?, val departure: Long?)

    /** The times on the watch that move with the rides. */
    data class Times(val next: Long, val legTime: Long?, val end: Long, val delay: Int)

    /** Changes under a minute are not shown (times are shown to the minute; the phone may round differently). */
    const val MIN_SHIFT_MS = 60_000L
    /** More than this is a wrong match (another day's run of the trip), not a delay. */
    const val MAX_SHIFT_MS = 3 * 60 * 60_000L

    /** The ride's departure where it is boarded and arrival where it is left, now; null when it serves not both, in order. */
    fun legTimes(ref: LegRef, stops: List<StopTime>): Pair<Long, Long>? {
        val i = stops.indexOfFirst { it.stopId == ref.from }
        if (i < 0) return null
        val j = (i + 1 until stops.size).firstOrNull { stops[it].stopId == ref.to } ?: return null
        val dep = stops[i].departure ?: stops[i].arrival ?: return null
        val arr = stops[j].arrival ?: stops[j].departure ?: return null
        return dep to arr
    }

    /** How far a time moved, 0 for less than a minute or an implausible jump. */
    fun shift(shown: Long, now: Long?): Long {
        if (now == null) return 0
        val d = now - shown
        return if (abs(d) < MIN_SHIFT_MS || abs(d) > MAX_SHIFT_MS) 0 else d
    }

    /**
     * The phone's last [base] times moved by the rides' times [lineNow] (the ride shown on the watch, [line]) and
     * [lastNow] (the trip's last ride, [last]). [cue] says which time counts down: "getoff" the ride's arrival,
     * "leave"/"departs" its departure, "arrive" the trip's arrival.
     */
    fun apply(base: Times, cue: String, line: LegRef?, lineNow: Pair<Long, Long>?, last: LegRef?, lastNow: Pair<Long, Long>?): Times {
        val riding = cue == "getoff"
        val lineShift = if (line == null) 0L else if (riding) shift(line.arr, lineNow?.second) else shift(line.dep, lineNow?.first)
        val endShift = if (last == null) 0L else shift(last.arr, lastNow?.second)
        val next = base.next + when (cue) {
            "getoff", "leave", "departs" -> lineShift
            "arrive" -> endShift
            else -> 0L
        }
        val moved = if (line != null) lineShift else endShift
        val delay = (base.delay + (moved / 60_000.0).roundToInt()).coerceAtLeast(0)
        return Times(next, base.legTime?.plus(lineShift), base.end + endShift, delay)
    }

    /** The rides to ask Transitous for: the one shown and the last one (once when they are the same). */
    fun wanted(refs: List<LegRef>, lineLeg: Int?): List<LegRef> =
        listOfNotNull(refs.firstOrNull { it.leg == lineLeg }, refs.maxByOrNull { it.leg }).distinct()
}
