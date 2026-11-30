// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * When a Plan search is for (PlanModel.timeMode and .date on iOS): Depart at, Arrive by or the
 * Last connection of a day, each with its own date and time (Publit#245).
 */
enum class TimeMode { DEPART, ARRIVE, LAST }

object PlanTime {
    /** The search time made of a picked day and clock time in [zone]. */
    fun at(day: LocalDate, time: LocalTime, zone: ZoneId = ZoneId.systemDefault()): Instant =
        day.atTime(time.withSecond(0).withNano(0)).atZone(zone).toInstant()

    /**
     * The day "Last" stands for. Stored as noon of that day, so [LastConnection.deadline] gives the end of
     * its service day (4 a.m. the next morning); null (tonight) keeps the current service day.
     */
    fun lastDay(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Instant =
        day.atTime(12, 0).atZone(zone).toInstant()

    /** Arrive-by time asked for "Last" on [day] (null: tonight). */
    fun lastDeadline(day: Instant?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Instant =
        LastConnection.deadline(day ?: now, zone)

    /**
     * The time kept when the mode changes: Depart and Arrive keep a picked time; coming from "Last" (a day
     * only) the clock time is now's, on that day, and today means "now" again.
     */
    fun timeFor(mode: TimeMode, current: Instant?, wasLast: Boolean, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Instant? {
        val nowLocal = now.atZone(zone)
        return when (mode) {
            TimeMode.LAST -> current?.let { lastDay(it.atZone(zone).toLocalDate(), zone) }?.takeIf { day ->
                day.atZone(zone).toLocalDate() != nowLocal.toLocalDate() }
            TimeMode.DEPART, TimeMode.ARRIVE -> {
                val c = current ?: return if (mode == TimeMode.ARRIVE) roundedUp(now.plusSeconds(3600), zone) else null
                if (!wasLast) c
                else c.atZone(zone).toLocalDate().takeIf { it != nowLocal.toLocalDate() }?.let { at(it, nowLocal.toLocalTime(), zone) }
                    ?: if (mode == TimeMode.ARRIVE) roundedUp(now.plusSeconds(3600), zone) else null
            }
        }
    }

    /** A picked clock time earlier than now (more than 10 minutes) on today means tomorrow. */
    fun pickedTime(day: LocalDate, time: LocalTime, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Instant {
        val t = at(day, time, zone)
        val today = now.atZone(zone).toLocalDate()
        return if (day == today && t.isBefore(now.minusSeconds(600))) at(day.plusDays(1), time, zone) else t
    }

    /** The next quarter hour, for a fresh "Arrive by". */
    fun roundedUp(t: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant {
        val z = t.atZone(zone).withSecond(0).withNano(0)
        val extra = (15 - z.minute % 15) % 15
        return z.plusMinutes(extra.toLong()).toInstant()
    }
}
