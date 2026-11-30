// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.RideCheck
import io.github.elija7580.publit.data.RideWatchState
import io.github.elija7580.publit.data.RideWatchState.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.cos

/** The ride watch from fix to fix (Publit#273): a tram S0 … S5 due north, two minutes between stops. */
class RideWatchStateTest {
    private val t0 = Instant.ofEpochSecond(1_791_360_000)
    private val metresPerDegree = 6_371_000.0 * Math.PI / 180
    private val speed = 0.01 * metresPerDegree / 120

    private fun time(seconds: Int): Instant = t0.plusSeconds(seconds.toLong())
    private fun place(n: Int): Place {
        val at = time(n * 120)
        return Place(name = "S$n", stopId = "s$n", lat = 48 + n * 0.01, lon = 16.0, arrival = at, departure = at)
    }
    private fun tram(from: Int, to: Int) = Leg(mode = "TRAM", from = place(from), to = place(to), duration = (to - from) * 120,
        startTime = time(from * 120), endTime = time(to * 120), scheduledStartTime = time(from * 120), scheduledEndTime = time(to * 120),
        realTime = true, routeShortName = "T1", tripId = "T", intermediateStops = (from + 1 until to).map(::place))

    private val ride = tram(0, 5)
    private val trip = Itinerary(duration = 600, startTime = time(0), endTime = time(600), legs = listOf(ride))
    private val whole = tram(0, 8)

    private fun fix(s: Int, north: Double, east: Double = 0.0): RideCheck.Fix {
        val lat = 48 + north / metresPerDegree
        return RideCheck.Fix(time(s), LatLon(lat, 16 + east / (metresPerDegree * cos(lat * Math.PI / 180))), 20.0)
    }

    /** Feeds a fix every 10 s and returns the steps. */
    private fun run(state: RideWatchState, from: Int, to: Int, confirmed: Boolean = false, onLoad: (Step.Load) -> Unit = {},
                    at: (Int) -> Pair<Double, Double>): List<Step> =
        (from..to step 10).map { s ->
            val (north, east) = at(s)
            state.observe(fix(s, north, east), trip, time(s)) { confirmed }.also { if (it is Step.Load) onLoad(it) }
        }

    @Test fun ridingThePlannedTramShowsNothing() {
        val steps = run(RideWatchState(), 120, 420) { it * speed to 0.0 }
        assertTrue(steps.none { it is Step.Tell || it is Step.Load })
        assertEquals(Step.Clear, steps.last())
    }

    @Test fun offTheRouteIsToldOnceItHasHeld() {
        // Left the line at S1 eastwards: 400 m off and further.
        val steps = run(RideWatchState(), 300, 520) { s -> 1_112.0 to 400.0 + (s - 300) * 8 }
        val first = steps.indexOfFirst { it is Step.Tell }
        // Four fixes over a minute make a verdict (at 360 s); it must then hold 20 s.
        assertEquals(8, first)
        val notice = (steps[first] as Step.Tell).notice
        assertEquals(RideCheck.Verdict.OffRoute, notice.verdict)
        assertEquals("T1", notice.lineName)
        assertEquals("S5", notice.exitName)
        assertEquals(0, notice.legIndex)
        assertEquals(RideCheck.key(ride) + "|mismatch", notice.alertId)
        assertNull(notice.nextStop)
    }

    @Test fun confirmedVehicleIsNotQuestionedAgain() {
        val steps = run(RideWatchState(), 300, 520, confirmed = true) { s -> 1_112.0 to 400.0 + (s - 300) * 8 }
        assertTrue(steps.none { it is Step.Tell })
    }

    @Test fun dismissedNoticeStaysAway() {
        val state = RideWatchState()
        val told = run(state, 300, 400) { s -> 1_112.0 to 400.0 + (s - 300) * 8 }.filterIsInstance<Step.Tell>()
        assertTrue(told.isNotEmpty())
        state.dismiss(told.first().notice)
        assertTrue(run(state, 410, 520) { s -> 1_112.0 to 400.0 + (s - 300) * 8 }.none { it is Step.Tell })
    }

    @Test fun pastTheStopLoadsTheVehicleOnceAndNamesTheNextStop() {
        val state = RideWatchState()
        val loads = ArrayList<Step.Load>()
        // Up to S5 (600 s) at the tram's pace, then on beyond it at 9 m/s.
        val steps = run(state, 480, 760, onLoad = { loads += it; state.loaded(it.rideKey, whole) }) { s ->
            (if (s <= 600) s * speed else 600 * speed + (s - 600) * 9.0) to 0.0
        }
        assertEquals(listOf(Step.Load(RideCheck.key(ride), "T")), loads)
        val told = steps.filterIsInstance<Step.Tell>()
        assertTrue(told.isNotEmpty())
        // The streak began with the fix that asked for the vehicle's trip; 20 s later it is told.
        assertEquals(steps.indexOfFirst { it is Step.Load } + 2, steps.indexOfFirst { it is Step.Tell })
        val last = told.last().notice
        assertEquals(RideCheck.Verdict.PastExit(1), last.verdict)
        assertEquals("S7", last.nextStop)
        assertEquals("You have passed S5. Next stop: S7.", last.message)
        assertEquals(whole, state.vehicle(RideCheck.key(ride)))
    }

    @Test fun pastTheStopWaitsWhileTheVehicleIsLoadingAndGoesOnWithoutIt() {
        val state = RideWatchState()
        val beyond: (Int) -> Pair<Double, Double> = { s -> (if (s <= 600) s * speed else 600 * speed + (s - 600) * 9.0) to 0.0 }
        val waiting = run(state, 480, 700, at = beyond)
        assertEquals(1, waiting.count { it is Step.Load })
        assertTrue("nothing is told while the trip is loading", waiting.none { it is Step.Tell })
        state.loaded(RideCheck.key(ride), null)
        val told = run(state, 710, 720, at = beyond).filterIsInstance<Step.Tell>()
        assertEquals(RideCheck.Verdict.PastExit(0), told.first().notice.verdict)
        assertNull(told.first().notice.nextStop)
        assertEquals("You have passed S5, your stop.", told.first().notice.message)
    }

    @Test fun noRideUnderWayClears() {
        assertEquals(Step.Clear, RideWatchState().observe(fix(2_000, 0.0), trip, time(2_000)) { false })
    }

    @Test fun onlyTheLastTenMinutesAreKept() {
        val state = RideWatchState()
        // Standing far off the line for a long time is never a verdict, and old fixes fall out.
        val steps = run(state, -170, 1_190) { 2_000.0 to 900.0 }
        assertTrue(steps.all { it == Step.Keep || it == Step.Clear })
    }
}
