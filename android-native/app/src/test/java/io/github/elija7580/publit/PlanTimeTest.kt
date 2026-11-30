// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit

import io.github.elija7580.publit.data.PlanTime
import io.github.elija7580.publit.data.TimeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Plan's date and time (Publit#245): Depart, Arrive and Last with a picked day. */
class PlanTimeTest {
    private val vienna = ZoneId.of("Europe/Vienna")
    private fun local(day: Int, h: Int, m: Int = 0): Instant = LocalDateTime.of(2026, 11, day, h, m).atZone(vienna).toInstant()
    private val now = local(29, 10, 56)

    @Test fun dayAndTimeMakeTheSearchTime() {
        assertEquals(local(30, 7, 15), PlanTime.at(LocalDate.of(2026, 11, 30), LocalTime.of(7, 15, 42), vienna))
    }

    @Test fun anEarlierTimeTodayMeansTomorrow() {
        assertEquals(local(30, 7, 0), PlanTime.pickedTime(LocalDate.of(2026, 11, 29), LocalTime.of(7, 0), now, vienna))
        // A few minutes ago still counts as today; another day is taken as picked.
        assertEquals(local(29, 10, 50), PlanTime.pickedTime(LocalDate.of(2026, 11, 29), LocalTime.of(10, 50), now, vienna))
        assertEquals(local(28, 7, 0), PlanTime.pickedTime(LocalDate.of(2026, 11, 28), LocalTime.of(7, 0), now, vienna))
    }

    @Test fun lastOnAPickedDayEndsAtFourTheNextMorning() {
        assertEquals(LocalDateTime.of(2026, 12, 6, 4, 0).atZone(vienna).toInstant(),
            PlanTime.lastDeadline(PlanTime.lastDay(LocalDate.of(2026, 12, 5), vienna), now, vienna))
        // Tonight: the end of the current service day.
        assertEquals(local(30, 4), PlanTime.lastDeadline(null, now, vienna))
    }

    @Test fun switchingModesKeepsThePickedDay() {
        val picked = local(30, 7, 15)
        assertEquals(picked, PlanTime.timeFor(TimeMode.ARRIVE, picked, wasLast = false, now = now, zone = vienna))
        assertEquals(picked, PlanTime.timeFor(TimeMode.DEPART, picked, wasLast = false, now = now, zone = vienna))
        assertEquals(PlanTime.lastDay(LocalDate.of(2026, 11, 30), vienna), PlanTime.timeFor(TimeMode.LAST, picked, wasLast = false, now = now, zone = vienna))
        // Back from Last on another day: that day at the current clock time.
        assertEquals(local(30, 10, 56), PlanTime.timeFor(TimeMode.DEPART, PlanTime.lastDay(LocalDate.of(2026, 11, 30), vienna), wasLast = true, now = now, zone = vienna))
    }

    @Test fun todayAndNowStayNow() {
        assertNull(PlanTime.timeFor(TimeMode.DEPART, null, wasLast = false, now = now, zone = vienna))
        assertNull(PlanTime.timeFor(TimeMode.LAST, local(29, 18), wasLast = false, now = now, zone = vienna))
        assertNull(PlanTime.timeFor(TimeMode.DEPART, PlanTime.lastDay(LocalDate.of(2026, 11, 29), vienna), wasLast = true, now = now, zone = vienna))
        // A fresh "Arrive by" starts an hour from now, on the quarter hour.
        assertEquals(local(29, 12, 0), PlanTime.timeFor(TimeMode.ARRIVE, null, wasLast = false, now = now, zone = vienna))
    }

    @Test fun roundsUpToTheQuarterHour() {
        assertEquals(local(29, 11, 0), PlanTime.roundedUp(local(29, 10, 56), vienna))
        assertEquals(local(29, 11, 0), PlanTime.roundedUp(local(29, 11, 0), vienna))
        assertEquals(local(29, 11, 15), PlanTime.roundedUp(local(29, 11, 1), vienna))
    }
}
