// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.GuideStep
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.ModeStyle
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.TripGuide
import io.github.elija7580.publit.data.TripStatus
import io.github.elija7580.publit.ui.TourStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Publit#308: a stretch by bike or by car said "Walk to …" under its bicycle or car symbol. The sentence now
 * follows the mode. Cases from iOS `StreetMoveTests.swift` (Publit#317); Android's legs carry no hired vehicle.
 * Publit#301: the tour leaves the Tickets step out while the Tickets tab is off (iOS `TourStepsTests.swift`, Publit#318).
 */
class StreetMoveTest {
    private val t0: Instant = Instant.ofEpochSecond(1_791_360_000L)   // Wednesday 7 Oct 2026, 10:00 in Vienna
    private val tz = "Europe/Vienna"
    private fun time(minutes: Int): Instant = t0.plusSeconds(minutes * 60L)
    private fun place(name: String) = Place(name = name, lat = 48.1, lon = 11.5, tz = tz)

    private fun leg(mode: String, from: String, to: String, start: Int, end: Int): Leg =
        Leg(mode = mode, from = place(from), to = place(to), duration = (end - start) * 60,
            startTime = time(start), endTime = time(end), scheduledStartTime = time(start), scheduledEndTime = time(end),
            tripId = "$mode-$from-$start")

    private fun route(vararg legs: Leg): Itinerary =
        Itinerary(id = "r", duration = (legs.last().endTime.epochSecond - legs.first().startTime.epochSecond).toInt(),
            startTime = legs.first().startTime, endTime = legs.last().endTime,
            transfers = maxOf(0, legs.count { it.isTransit } - 1), legs = legs.toList())

    @Test fun theSentenceFollowsTheMode() {
        assertEquals(L10n.f("Walk to %@", "Akkrum"), ModeStyle.goTo("Akkrum", "WALK"))
        assertEquals(L10n.f("Cycle to %@", "Akkrum"), ModeStyle.goTo("Akkrum", "BIKE"))
        assertEquals(L10n.f("Drive to %@", "Akkrum"), ModeStyle.goTo("Akkrum", "CAR"))
        assertEquals(L10n.f("Drive to %@", "Akkrum"), ModeStyle.goTo("Akkrum", "CAR_PARKING"))
        assertEquals(L10n.f("Ride to %@", "Dock"), ModeStyle.goTo("Dock", "RENTAL"))
        for (mode in listOf("BIKE", "CAR", "CAR_PARKING", "RENTAL")) assertFalse(mode, ModeStyle.goTo("Akkrum", mode).contains("Walk"))
    }

    @Test fun aStretchWithItsDuration() {
        assertEquals(L10n.f("Walk %@", "5 min"), ModeStyle.streetText("WALK", "5 min"))
        assertEquals("${L10n.t("Bike")} 12 min", ModeStyle.streetText("BIKE", "12 min"))
        assertEquals("${L10n.t("Car")} 4 min", ModeStyle.streetText("CAR", "4 min"))
    }

    /** The headline of the live notification while cycling or driving to the station. */
    @Test fun theTripStatusNamesTheBikeAndTheCar() {
        val bike = route(leg("BIKE", "Home", "Akkrum", 0, 12), leg("REGIONAL_RAIL", "Akkrum", "Leeuwarden", 14, 34))
        assertEquals(L10n.f("Cycle to %@", "Akkrum"), TripStatus.at(time(3), bike).headline)

        // Park & Ride: the drive, then the steps to the platform.
        val car = route(leg("CAR", "Home", "P+R", 0, 10), leg("WALK", "P+R", "Akkrum", 10, 13),
            leg("REGIONAL_RAIL", "Akkrum", "Leeuwarden", 15, 35))
        assertEquals(L10n.f("Drive to %@", "Akkrum"), TripStatus.at(time(3), car).headline)
        assertEquals(L10n.f("Walk to %@", "Akkrum"), TripStatus.at(time(11), car).headline)

        // The last stretch by car, after the train.
        val home = route(leg("REGIONAL_RAIL", "Leeuwarden", "Akkrum", 0, 20), leg("CAR", "Akkrum", "Home", 22, 30))
        assertEquals(L10n.f("Drive to %@", "Home"), TripStatus.at(time(25), home).headline)

        // A walk still says so.
        val walk = route(leg("WALK", "Home", "Akkrum", 0, 6), leg("REGIONAL_RAIL", "Akkrum", "Leeuwarden", 8, 28))
        assertEquals(L10n.f("Walk to %@", "Akkrum"), TripStatus.at(time(3), walk).headline)
    }

    /** A route without a ride, before leaving: the vehicle and the time, not "Walk 40 min" for a bike ride. */
    @Test fun aRouteWithoutARideNamesItsVehicle() {
        val bike = route(leg("BIKE", "Home", "Office", 10, 50))
        assertEquals("${L10n.t("Bike")} ${Fmt.duration(40 * 60)}", TripStatus.at(time(0), bike).detail)
        val walk = route(leg("WALK", "Home", "Office", 10, 30))
        assertEquals(L10n.f("Walk %@", Fmt.duration(20 * 60)), TripStatus.at(time(0), walk).detail)
    }

    /** The cue that the live trip shows and reads out for the stage. */
    @Test fun theCueOfTheStageNamesTheBike() {
        val trip = route(leg("BIKE", "Home", "Akkrum", 0, 12), leg("REGIONAL_RAIL", "Akkrum", "Leeuwarden", 14, 34))
        val step = TripGuide.steps(trip).first()
        assertEquals(GuideStep.Kind.WALK, step.kind)
        assertEquals(L10n.f("Cycle to %@", "Akkrum"), TripGuide.cue(step, trip, time(3), null)!!.text)
    }

    @Test fun theTourSkipsTicketsWhileTheTabIsOff() {
        val without = TourStep.steps(showsTickets = false)
        assertFalse(without.any { it.tab == "tickets" })
        assertEquals(TourStep.all.size - 1, without.size)
        assertEquals(TourStep.all.map { it.id }.filter { it != "tickets" }, without.map { it.id })
        assertEquals("done", without.last().id)
        assertEquals(TourStep.all, TourStep.steps(showsTickets = true))
        assertTrue(TourStep.all.any { it.tab == "tickets" })
    }
}
