// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.RideCheck
import io.github.elija7580.publit.data.RideCheck.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.cos

/**
 * On the wrong vehicle (Publit#235) or past the stop (Publit#236): synthetic GPS tracks laid onto a ride.
 * Same cases as iOS `RideCheckTests`.
 */
class RideCheckTest {
    private val t0 = 1_791_360_000.0   // Wednesday 7 Oct 2026, 10:00 in Vienna
    /** Metres per degree of latitude (the haversine radius of `LatLon.distanceTo`). */
    private val metresPerDegree = 6_371_000.0 * Math.PI / 180
    /** The ride: S0 … S5 due north along 16° E, 0.01° (about 1.1 km) apart, two minutes between stops. */
    private val stopGap = 0.01
    private val minutesPerStop = 2

    private fun time(seconds: Double): Instant = Instant.ofEpochMilli(Math.round((t0 + seconds) * 1000))
    private fun time(seconds: Int): Instant = time(seconds.toDouble())

    private fun place(n: Int): Place {
        val at = time(n * minutesPerStop * 60)
        return Place(name = "S$n", stopId = "s$n", lat = 48 + n * stopGap, lon = 16.0,
            arrival = at, departure = at, scheduledArrival = at, scheduledDeparture = at)
    }

    private fun ride(realTime: Boolean = true, after: Boolean = false): RideCheck.Ride {
        val path = (0..50).map { LatLon(48 + it * 0.001, 16.0) }
        return RideCheck.Ride((0..5).map(::place), path, realTime, if (after) listOf(place(6), place(7)) else emptyList())
    }

    /** How fast the planned vehicle goes (metres per second). */
    private val vehicleSpeed: Double get() = stopGap * metresPerDegree / (minutesPerStop * 60)

    /** Deterministic noise in -1…1 (the same small linear congruential generator as the iOS tests). */
    private class Noise(var state: ULong) {
        fun next(): Double {
            state = state * 6_364_136_223_846_793_005uL + 1_442_695_040_888_963_407uL
            return (state shr 11).toDouble() / (1L shl 53).toDouble() * 2 - 1
        }
    }

    private fun fix(s: Double, north: Double, east: Double, accuracy: Double): RideCheck.Fix {
        val lat = 48 + north / metresPerDegree
        val lon = 16 + east / (metresPerDegree * cos(lat * Math.PI / 180))
        return RideCheck.Fix(time(s), LatLon(lat, lon), accuracy)
    }

    /**
     * A fix every `every` seconds from `from` to `to` (seconds after t0): `north` metres along the line
     * (and `east` beside it) as a function of the seconds since t0, jittered by up to ±`noise` metres.
     */
    private fun track(from: Double, to: Double, every: Double = 10.0, accuracy: Double = 20.0, noise: Double = 0.0,
                      seed: ULong = 7uL, east: (Double) -> Double = { 0.0 }, north: (Double) -> Double): List<RideCheck.Fix> {
        val random = Noise(seed)
        val fixes = ArrayList<RideCheck.Fix>()
        var s = from
        while (s <= to) {
            val n = north(s) + noise * random.next()
            val e = east(s) + noise * random.next()
            fixes += fix(s, n, e, accuracy)
            s += every
        }
        return fixes
    }

    /** Exactly where the planned vehicle is. */
    private val onVehicle: (Double) -> Double = { it * vehicleSpeed }

    // Wrong vehicle (Publit#235)

    @Test fun ridingThePlannedVehicleIsOnRide() {
        val fixes = track(180.0, 420.0, north = onVehicle)
        assertEquals(Verdict.OnRide, RideCheck.verdict(fixes, ride(), time(425)))
    }

    @Test fun gpsNoiseOfEightyMetresRaisesNoAlarm() {
        for (seed in 1..20) {
            val fixes = track(180.0, 420.0, accuracy = 65.0, noise = 80.0, seed = seed.toULong(), north = onVehicle)
            val verdict = RideCheck.verdict(fixes, ride(), time(425))
            assertFalse("seed $seed: $verdict", verdict.isMismatch)
            assertEquals("seed $seed", Verdict.OnRide, verdict)
        }
    }

    @Test fun goingBackAlongTheLineIsTheWrongDirection() {
        // Boarded at S3 in the other direction: 4.4 km into the line and going back towards S0.
        val fixes = track(360.0, 540.0) { 4_400 - (it - 360) * 9 }
        assertEquals(Verdict.WrongDirection, RideCheck.verdict(fixes, ride(), time(545)))
    }

    @Test fun wrongDirectionWithNoiseStillFound() {
        val fixes = track(360.0, 540.0, accuracy = 65.0, noise = 80.0) { 4_400 - (it - 360) * 9 }
        assertEquals(Verdict.WrongDirection, RideCheck.verdict(fixes, ride(), time(545)))
    }

    @Test fun movingAwayFromTheLineIsOffRoute() {
        // Left the line at S1 eastwards on another line: 400 m off and further.
        val fixes = track(300.0, 480.0, east = { 400 + (it - 300) * 8 }) { 1_112.0 }
        assertEquals(Verdict.OffRoute, RideCheck.verdict(fixes, ride(), time(485)))
    }

    @Test fun parallelLineCloseByIsNotAnAlarm() {
        // A tram one street over (120 m) running the same way: counted as the ride.
        val close = track(180.0, 420.0, east = { 120.0 }, north = onVehicle)
        assertEquals(Verdict.OnRide, RideCheck.verdict(close, ride(), time(425)))
        // Two streets over (200 m): neither clearly on nor clearly off the line, so nothing is said.
        val between = track(180.0, 420.0, accuracy = 30.0, east = { 200.0 }, north = onVehicle)
        assertEquals(Verdict.Unsure, RideCheck.verdict(between, ride(), time(425)))
    }

    @Test fun farAheadOfThePlannedRunIsAnotherVehicle() {
        // Same line, same way, but 1.6 km ahead of where the live times put the planned tram: an earlier one.
        val fixes = track(120.0, 300.0) { 1_600 + onVehicle(it) }
        assertEquals(Verdict.OtherVehicle, RideCheck.verdict(fixes, ride(), time(305)))
        // Without live times the planned position is only the timetable's: no such claim.
        assertEquals(Verdict.OnRide, RideCheck.verdict(fixes, ride(realTime = false), time(305)))
    }

    @Test fun onTheLineBeforeThePlannedDepartureIsAnotherVehicle() {
        // Riding the line from S0 four minutes before the planned tram leaves there.
        val fixes = track(-300.0, -60.0) { 1_600 + (it + 300) * 9 }
        assertEquals(Verdict.OtherVehicle, RideCheck.verdict(fixes, ride(), time(-55)))
    }

    // Unreliable data

    @Test fun standingStillWithNoiseIsUnsure() {
        val fixes = track(0.0, 240.0, accuracy = 80.0, noise = 80.0, east = { 350.0 }) { 2_224.0 }
        assertEquals(Verdict.Unsure, RideCheck.verdict(fixes, ride(), time(245)))
    }

    @Test fun walkingIsUnsure() {
        val fixes = track(0.0, 240.0, east = { 400 + it * 1.4 }) { 3_000.0 }
        assertEquals(Verdict.Unsure, RideCheck.verdict(fixes, ride(), time(245)))
    }

    @Test fun noRecentFixInATunnelIsUnsure() {
        // Clearly off the route, but the last fix is three minutes old.
        val fixes = track(300.0, 480.0, east = { 400 + (it - 300) * 8 }) { 1_112.0 }
        assertEquals(Verdict.Unsure, RideCheck.verdict(fixes, ride(), time(660)))
    }

    @Test fun inaccurateFixesAreLeftOut() {
        // A cell-tower position (500 m) far off the line says nothing.
        val fixes = track(300.0, 480.0, accuracy = 500.0, east = { 900 + (it - 300) * 8 }) { 1_112.0 }
        assertEquals(Verdict.Unsure, RideCheck.verdict(fixes, ride(), time(485)))
    }

    @Test fun tooFewFixesAfterAGapAreUnsure() {
        // Fixes before the tunnel are older than the window; only two came after it.
        val before = track(0.0, 60.0, north = onVehicle)
        val after = track(400.0, 410.0, east = { 500.0 }) { 400 + onVehicle(it) }
        assertEquals(Verdict.Unsure, RideCheck.verdict(before + after, ride(), time(412)))
    }

    @Test fun aJumpOutOfATunnelIsNoWrongDirection() {
        // Fixes resume after the tunnel further on: no going back, still the ride.
        val before = track(200.0, 240.0, north = onVehicle)
        val after = track(380.0, 420.0, north = onVehicle)
        assertEquals(Verdict.OnRide, RideCheck.verdict(before + after, ride(), time(422)))
    }

    // Past the stop (Publit#236)

    /** Up to the exit (S5, 5.56 km) at the vehicle's pace, then on beyond it: `beyond` gives (north, east). */
    private fun throughExit(until: Double, beyond: (Double) -> Pair<Double, Double>): List<RideCheck.Fix> {
        val exitAt = 600.0
        val up = track(480.0, exitAt, north = onVehicle)
        val on = ArrayList<RideCheck.Fix>()
        var s = exitAt + 10
        while (s <= until) {
            val (north, east) = beyond(s - exitAt)
            on += fix(s, onVehicle(exitAt) + north, east, 20.0)
            s += 10
        }
        return up + on
    }

    @Test fun ridingOnePastTheExitIsFound() {
        // On beyond S5, past S6 (1.1 km further) and on towards S7.
        val fixes = throughExit(760.0) { it * 9 to 0.0 }
        assertEquals(Verdict.PastExit(1), RideCheck.verdict(fixes, ride(after = true), time(762)))
    }

    @Test fun ridingPastTheExitWithoutTheRestOfTheTrip() {
        val fixes = throughExit(700.0) { it * 9 to 0.0 }
        assertEquals(Verdict.PastExit(0), RideCheck.verdict(fixes, ride(), time(702)))
    }

    @Test fun pastTheExitWithNoise() {
        val random = Noise(3uL)
        val fixes = throughExit(700.0) { s ->
            val north = s * 9 + 80 * random.next()
            north to 80 * random.next()
        }
        assertEquals(Verdict.PastExit(0), RideCheck.verdict(fixes, ride(after = true), time(702)))
    }

    @Test fun walkingOffAtTheExitIsNotPastIt() {
        val fixes = throughExit(900.0) { it * 1.4 to 0.0 }
        val verdict = RideCheck.verdict(fixes, ride(after = true), time(902))
        assertNotEquals(Verdict.PastExit(0), verdict)
        assertFalse(verdict.isMismatch)
    }

    @Test fun drivenAwayRoundACornerIsNotPastTheStop() {
        // Picked up by car at the exit, off to the east: not the vehicle's way on.
        val fixes = throughExit(700.0) { 0.0 to it * 10 }
        assertNull(RideCheck.pastExit(RideCheck.usable(fixes, time(702)), ride(after = true)))
        assertNull(RideCheck.pastExit(RideCheck.usable(fixes, time(702)), ride()))
    }

    @Test fun beforeTheExitIsNotPastIt() {
        val fixes = track(300.0, 540.0, north = onVehicle)
        assertNull(RideCheck.pastExit(RideCheck.usable(fixes, time(545)), ride(after = true)))
    }

    // Holding, texts

    @Test fun aMismatchMustHoldBeforeItIsTold() {
        var held = RideCheck.hold(null, Verdict.OffRoute, time(0))
        assertFalse(held.settled)
        held = RideCheck.hold(held.streak, Verdict.WrongDirection, time(10))
        assertFalse("still a mismatch, held 10 s", held.settled)
        held = RideCheck.hold(held.streak, Verdict.WrongDirection, time(25))
        assertTrue(held.settled)
        assertEquals(Verdict.WrongDirection, held.streak.verdict)
        held = RideCheck.hold(held.streak, Verdict.OnRide, time(30))
        assertFalse("back on the ride starts again", held.settled)
        assertEquals(time(30), held.streak.since)
    }

    @Test fun verdictKinds() {
        assertTrue(Verdict.OtherVehicle.isMismatch)
        assertFalse(Verdict.PastExit(1).isMismatch)
        assertFalse(Verdict.Unsure.isMismatch)
        assertTrue(Verdict.PastExit(0).needsNotice)
        assertTrue(Verdict.WrongDirection.needsNotice)
        assertFalse(Verdict.OnRide.needsNotice)
        assertEquals(Verdict.PastExit(0).kind, Verdict.PastExit(2).kind)
    }

    @Test fun messages() {
        assertEquals("You have passed S5. Next stop: S7.", RideCheck.message(Verdict.PastExit(1), "T1", "S5", "S7"))
        assertEquals("You have passed S5, your stop.", RideCheck.message(Verdict.PastExit(0), "T1", "S5", null))
        assertTrue(RideCheck.message(Verdict.WrongDirection, "T1", "S5", null).contains("T1"))
        assertEquals("", RideCheck.message(Verdict.OnRide, "T1", "S5", null))
        assertEquals("Missed your stop?", RideCheck.title(Verdict.PastExit(0)))
        assertEquals("Wrong vehicle?", RideCheck.title(Verdict.OffRoute))
    }

    // Which ride

    private fun stop(n: Int) = Place(name = "S$n", stopId = "s$n", lat = 48 + n * stopGap, lon = 16.0)

    private fun leg(mode: String, from: Int, to: Int, start: Int, end: Int, trip: String? = null, stops: List<Int> = emptyList()) =
        Leg(mode = mode, from = stop(from), to = stop(to), duration = (end - start) * 60,
            startTime = time(start * 60), endTime = time(end * 60),
            scheduledStartTime = time(start * 60), scheduledEndTime = time(end * 60),
            tripId = if (mode == "WALK") null else trip ?: "$mode-$from",
            intermediateStops = stops.map(::stop).takeIf { it.isNotEmpty() })

    @Test fun activeRideSwitchesWhenTheNextRideLeaves() {
        val legs = listOf(leg("WALK", 0, 1, 0, 5), leg("TRAM", 1, 3, 5, 15), leg("WALK", 3, 3, 15, 18), leg("BUS", 3, 6, 20, 35))
        val it = Itinerary(duration = 35 * 60, startTime = time(0), endTime = time(35 * 60), transfers = 1, legs = legs)
        assertNull("walking to the first stop", RideCheck.activeRide(it, time(0)))
        assertEquals("three minutes before the tram", 1, RideCheck.activeRide(it, time(3 * 60)))
        assertEquals("just after the tram arrived", 1, RideCheck.activeRide(it, time(17 * 60)))
        assertEquals("the bus is about to leave", 3, RideCheck.activeRide(it, time(19 * 60 + 30)))
        assertEquals(3, RideCheck.activeRide(it, time(44 * 60)))
        assertNull("trip over", RideCheck.activeRide(it, time(50 * 60)))
    }

    @Test fun stopsAfterTheExitComeFromTheWholeTrip() {
        val ridden = leg("TRAM", 1, 3, 5, 15, trip = "T", stops = listOf(2))
        val whole = leg("TRAM", 0, 6, 0, 30, trip = "T", stops = listOf(1, 2, 3, 4, 5))
        assertEquals(listOf("S4", "S5", "S6"), RideCheck.stopsAfter(ridden, whole).map { it.name })
        assertNotEquals(RideCheck.key(ridden), RideCheck.key(whole))
        assertEquals(3, RideCheck.Ride(ridden).stops.size)
    }
}
