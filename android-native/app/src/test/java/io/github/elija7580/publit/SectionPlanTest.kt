// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.FareEstimate
import io.github.elija7580.publit.data.FirstMile
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.PlanVia
import io.github.elija7580.publit.data.RouteOptions
import io.github.elija7580.publit.data.SectionMode
import io.github.elija7580.publit.data.SectionOptions
import io.github.elija7580.publit.data.SectionPlan
import io.github.elija7580.publit.data.SectionPlanDrafts
import io.github.elija7580.publit.ui.Endpoint
import io.github.elija7580.publit.ui.SectionPlanModel
import io.github.elija7580.publit.ui.SectionPlanModel.Direction
import io.github.elija7580.publit.ui.SectionPlanModel.SectionState
import io.github.elija7580.publit.ui.SectionSearch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Same cases as iOS SectionPlanTests (#144, the full section planner of Dec 2026): stops on a line, 0.01° apart. */
class SectionPlanTest {
    private val t0 = Instant.ofEpochSecond(1_791_360_000)   // Wednesday 7 Oct 2026, 10:00 in Vienna
    private val vienna: ZoneId = ZoneId.of("Europe/Vienna")
    private fun time(m: Int): Instant = t0.plusSeconds(m * 60L)
    private fun place(n: Int) = Place(name = "S$n", stopId = "s$n", lat = 48 + n * 0.01, lon = 16.0)
    private fun leg(mode: String, from: Int, to: Int, start: Int, end: Int) =
        Leg(mode = mode, from = place(from), to = place(to), duration = (end - start) * 60, startTime = time(start), endTime = time(end),
            scheduledStartTime = time(start), scheduledEndTime = time(end),
            tripId = if (mode in setOf("WALK", "BIKE", "CAR")) null else "$mode-$from-$start")
    private fun route(id: String, legs: List<Leg>) =
        Itinerary(id = id, duration = (legs.last().endTime.epochSecond - legs.first().startTime.epochSecond).toInt(),
            startTime = legs.first().startTime, endTime = legs.last().endTime, legs = legs)
    private fun at(n: Int): Endpoint = Endpoint.At("S$n", LatLon(48 + n * 0.01, 16.0))
    private fun stop(p: LatLon) = ((p.lat - 48) / 0.01).roundToInt()
    private fun floor(n: Int, step: Int) = Math.floorDiv(n, step) * step

    /** By car (or on foot, by bike) 10 minutes per stop whenever asked; a train from every stop every 20 minutes (:00,
     *  :20, :40), 5 minutes per stop. "Arrive by" gives the three last trains in time. */
    private val timetable: SectionSearch = { q ->
        val a = stop(q.from); val b = stop(q.to)
        val asked = ((q.time.epochSecond - t0.epochSecond) / 60).toInt()
        val street = q.mode.streetMode
        if (street != null) {
            val d = 10 * abs(b - a)
            val start = if (q.arriveBy) asked - d else asked
            listOf(route("", listOf(leg(street, a, b, start, start + d))))
        } else {
            val ride = 5 * abs(b - a)
            val starts = if (q.arriveBy) {
                val last = floor(asked - ride, 20)
                listOf(last - 40, last - 20, last)
            } else {
                val first = -floor(-asked, 20)
                // One that left before the time asked for, as routers sometimes hand back.
                listOf(first - 20, first, first + 20)
            }
            starts.map { s -> route("T$a-$s", listOf(leg("RAIL", a, b, s, s + ride))) }
        }
    }

    private fun model(from: Int = 0, to: Int = 4, date: Instant = time(0), search: SectionSearch = timetable) =
        SectionPlanModel(at(from), at(to), date, search)

    @Test fun sectionsChainWithTheStayAtThePlaceBetween() = runBlocking {
        val m = model(date = time(3)); m.leavesNow = false
        m.addStop(); m.setPlace(at(1), 1); m.setMode(SectionMode.CAR, 0); m.setStay(10, 1)
        assertNull(m.route)
        m.plan(null, time(0))
        // By car 10:03 – 10:13, 10 minutes to park, then the 10:40 train (10:20 has gone at 10:23).
        assertEquals(listOf(SectionState.FOUND, SectionState.FOUND), m.sections.map { it.state })
        assertEquals(time(13), m.sections[0].route?.endTime)
        assertEquals(time(23), m.earliest(1))
        assertEquals(listOf(time(40), time(60)), m.sections[1].options.map { it.startTime })
        val r = m.route!!
        assertEquals(listOf("CAR", "RAIL"), r.legs.map { it.mode })
        assertEquals(time(3), r.startTime)
        assertEquals(time(55), r.endTime)
    }

    @Test fun anotherChoiceOrModeSearchesWhatFollowsAgain() = runBlocking {
        val m = model(); m.leavesNow = false
        m.addStop(); m.setPlace(at(2), 1); m.setStay(0, 1)
        m.plan(null, time(0))
        assertEquals(time(30), m.route?.endTime)
        m.choose(1, 0)
        assertEquals(listOf(SectionState.FOUND, SectionState.IDLE), m.sections.map { it.state })
        assertNull(m.route)
        m.plan(null, time(0))
        assertEquals(time(20), m.sections[0].route?.startTime)
        assertEquals(time(50), m.route?.endTime)
        m.removeStop(1)
        assertEquals(2, m.stops.size)
        assertEquals(1, m.sections.size)
        m.plan(null, time(0))
        assertEquals(1, m.route?.legs?.size)
        assertEquals(time(20), m.route?.endTime)
    }

    @Test fun aMissingPlaceOrAFailedSearchLeavesNoRoute() = runBlocking {
        val m = model(search = { throw java.io.IOException("timed out") })
        m.addStop()
        assertFalse(m.isComplete)
        m.plan(null, time(0))
        assertEquals(listOf(SectionState.IDLE, SectionState.IDLE), m.sections.map { it.state })
        m.setPlace(at(2), 1)
        assertTrue(m.isComplete)
        m.plan(null, time(0))
        assertEquals(listOf(SectionState.FAILED, SectionState.IDLE), m.sections.map { it.state })
        assertNull(m.route)
    }

    @Test fun placesMoveIntoAnotherOrder() = runBlocking {
        val m = model(date = time(3)); m.leavesNow = false
        m.addStop(); m.setPlace(at(1), 1); m.setStay(30, 1)
        m.addStop(); m.setPlace(at(2), 2)
        m.plan(null, time(0))
        assertNotNull(m.route)
        val revision = m.revision
        m.moveStops(setOf(2), 1)
        assertEquals(listOf("S0", "S2", "S1", "S4"), m.stops.map { it.place?.let { p -> (p as Endpoint.At).name } })
        assertEquals(30, m.stops[2].stay)
        assertTrue(m.revision > revision)
        assertEquals(List(3) { SectionState.IDLE }, m.sections.map { it.state })
        m.plan(null, time(0))
        assertNotNull(m.route)
        val still = m.revision
        m.moveStops(setOf(1), 2)
        assertEquals(still, m.revision)
        m.moveStops(setOf(3), 0)
        assertEquals(listOf("S4", "S0", "S2", "S1"), m.stops.map { (it.place as Endpoint.At).name })
        assertEquals(3, m.sections.size)
        // One position down and up again ("Move down" / "Move up").
        m.moveStop(0, 1)
        assertEquals(listOf("S0", "S4", "S2", "S1"), m.stops.map { (it.place as Endpoint.At).name })
        m.moveStop(1, -1)
        assertEquals(listOf("S4", "S0", "S2", "S1"), m.stops.map { (it.place as Endpoint.At).name })
    }

    @Test fun aroundATicketTheWayThereArrivesInTimeForItsRide() = runBlocking {
        val m = SectionPlanModel.aroundTicket(at(0), at(1), at(3), at(4), time(40), now = time(0), search = timetable)
        assertEquals(SectionPlanModel.Anchor(1, time(40)), m.anchor)
        assertEquals(4, m.stops.size)
        assertEquals(0, m.stops[1].stay)
        m.plan(null, time(0))
        val there = m.sections[0].route!!
        assertEquals(time(20), there.startTime)
        assertFalse(there.endTime.isAfter(time(40)))
        assertEquals(time(40), m.sections[1].route?.startTime)
        assertNotNull(m.route)
    }

    @Test fun splittingASectionAtAChangePoint() = runBlocking {
        val m = model(); m.leavesNow = false
        m.plan(null, time(0))
        val s = m.sections[0].route!!.legs.first().from
        m.split(0, s)
        assertEquals(3, m.stops.size)
        assertEquals(s.name, (m.stops[1].place as Endpoint.At).name)
        assertEquals(0, m.stops[1].stay)
        assertEquals(listOf(SectionState.IDLE, SectionState.IDLE), m.sections.map { it.state })
    }

    @Test fun changePointsAreTheStopsOnTheWay() {
        val r = route("x", listOf(leg("RAIL", 0, 2, 0, 10), leg("RAIL", 2, 4, 15, 25)))
        assertEquals(listOf("S2"), SectionPlan.changePoints(r).map { it.name })
        assertTrue(SectionPlan.changePoints(route("y", listOf(leg("WALK", 0, 1, 0, 5)))).isEmpty())
    }

    @Test fun aPlaceInBetweenCanBeLeftAtASetTime() = runBlocking {
        val m = model(date = time(3)); m.leavesNow = false
        m.addStop(); m.setPlace(at(1), 1); m.setMode(SectionMode.CAR, 0)
        m.setLeaveAt(time(50), 1)
        m.plan(null, time(0))
        assertEquals(time(50), m.earliest(1))
        assertEquals(time(60), m.sections[1].route?.startTime)
        m.setLeaveAt(time(5), 1)
        assertEquals(SectionState.IDLE, m.sections[1].state)
        m.plan(null, time(0))
        assertEquals(time(13), m.earliest(1))
        assertEquals(time(20), m.sections[1].route?.startTime)
        m.setLeaveAt(null, 1)
        m.plan(null, time(0))
        assertEquals(time(13 + SectionPlan.DEFAULT_STAY), m.earliest(1))
    }

    @Test fun theJourneyAtAGlance() = runBlocking {
        val m = model(); m.leavesNow = false
        m.addStop(); m.setPlace(at(2), 1); m.setStay(15, 1)
        assertNull(m.summary)
        m.plan(null, time(0))
        val s = m.summary!!
        assertEquals(time(0), s.start)
        assertEquals(time(50), s.end)
        assertEquals(50L * 60, s.durationSeconds)
        assertEquals(2, s.rides)
        assertEquals(1, s.changes)
        assertEquals(30L * 60, s.stayedSeconds)
    }

    @Test fun aSectionSaysWhatItWaitsFor() = runBlocking {
        val m = model(search = { emptyList() })
        m.addStop()
        assertEquals(SectionPlanModel.Waiting.PLACE, m.waiting(0))
        m.setPlace(at(2), 1)
        m.plan(null, time(0))
        assertEquals(SectionState.EMPTY, m.sections[0].state)
        assertEquals(SectionPlanModel.Waiting.SECTION_BEFORE, m.waiting(1))
        assertNull(m.waiting(0))
    }

    @Test fun thePlanFormsStopsInBetweenBecomeSections() {
        val m = SectionPlanModel.fromPlan(at(0), listOf(PlanVia("Linz Hbf", "x:linz", 30, 48.29, 14.29), PlanVia("Wels Hbf", "x:wels", 0, 48.17, 14.03)),
            at(4), date = time(0), now = time(-10), search = timetable)
        assertEquals(listOf("S0", "Linz Hbf", "Wels Hbf", "S4"), m.stops.map { (it.place as Endpoint.At).name })
        assertEquals(30, m.stops[1].stay)
        assertEquals(0, m.stops[2].stay)
        assertEquals(3, m.sections.size)
        assertFalse(m.leavesNow)
        // "Arrive by" becomes "Be there by" at the destination.
        val arrive = SectionPlanModel.fromPlan(at(0), emptyList(), at(4), date = time(0), arriveBy = time(60), now = time(0), search = timetable)
        assertEquals(time(60), arrive.stops[1].arriveBy)
        assertNull(arrive.stops[0].arriveBy)
    }

    // A full section planner (Dec 2026)

    @Test fun beThereByTakesTheLatestWayInTime() = runBlocking {
        val m = model(); m.leavesNow = false
        m.setArriveBy(time(60), 1)
        m.plan(null, time(-30))
        assertEquals(time(40), m.sections[0].route?.startTime)
        assertEquals(time(60), m.sections[0].route?.endTime)
        assertNull(m.lateness(1))
        assertEquals(3, m.sections[0].options.size)
        assertNull(m.fix(1, time(-30)))
    }

    @Test fun tooLateSaysByHowMuchAndLeavingEarlierFixesIt() = runBlocking {
        val m = model(); m.leavesNow = false
        m.setArriveBy(time(15), 1)
        m.plan(null, time(-30))
        assertEquals(time(20), m.sections[0].route?.endTime)
        assertEquals(5 * 60, m.lateness(1))
        assertEquals(listOf(1), m.lateStops)
        assertNotNull(m.route)
        val fix = m.fix(1, time(-30))
        assertEquals(SectionPlanModel.Fix.StartEarlier(time(-20)), fix)
        assertNull(m.fix(1, time(0)))
        m.apply(fix!!, time(-30))
        m.plan(null, time(-30))
        assertEquals(time(-20), m.sections[0].route?.startTime)
        assertNull(m.lateness(1))
    }

    @Test fun aSetDepartureThatMakesItLateIsMovedEarlier() = runBlocking {
        val m = model(); m.leavesNow = false
        m.addStop(); m.setPlace(at(1), 1); m.setMode(SectionMode.CAR, 0)
        m.setLeaveAt(time(50), 1)
        m.setArriveBy(time(60), 2)
        m.plan(null, time(-30))
        assertEquals(time(60), m.sections[1].route?.startTime)
        assertEquals(15 * 60, m.lateness(2))
        val fix = m.fix(2, time(-30))
        assertEquals(SectionPlanModel.Fix.LeaveEarlier(1, time(40)), fix)
        m.apply(fix!!)
        assertEquals(SectionState.FOUND, m.sections[0].state)
        m.plan(null, time(-30))
        assertEquals(time(40), m.sections[1].route?.startTime)
        assertNull(m.lateness(2))
    }

    @Test fun anOvernightStayGoesOnTheNextMorningOverTwoDays() = runBlocking {
        val m = model(); m.zone = vienna; m.leavesNow = false
        m.addStop(); m.setPlace(at(1), 1); m.setOvernight(true, 1)
        m.plan(null, time(0))
        val morning = time(23 * 60)
        assertEquals(morning, m.earliest(1))
        assertEquals(morning, m.sections[1].route?.startTime)
        val s = m.summary!!
        assertEquals(2, s.days)
        assertEquals((23L * 60 - 5) * 60, s.stayedSeconds)
        assertEquals(time(0), m.newDay(0))
        assertEquals(morning, m.newDay(1))
        val r = m.route!!
        assertEquals(2, r.legs.size)
        assertEquals(time(5), r.legs[0].endTime)
        assertEquals(morning, r.legs[1].startTime)
        m.setLeaveAt(time(25 * 60), 1)
        assertTrue(m.stops[1].overnight)
        m.plan(null, time(0))
        assertEquals(time(25 * 60), m.sections[1].route?.startTime)
        m.setOvernight(false, 1)
        assertNull(m.stops[1].leaveAt)
        m.plan(null, time(0))
        assertEquals(1, m.summary?.days)
        assertNull(m.newDay(0))
        assertNull(m.newDay(1))
    }

    @Test fun nextMorningAndDayCount() {
        val late = time(13 * 60 + 30)
        assertEquals(time(23 * 60), SectionPlan.nextMorning(late, vienna))
        assertEquals(1, SectionPlan.dayCount(time(0), late, vienna))
        assertEquals(2, SectionPlan.dayCount(time(0), time(14 * 60 + 1), vienna))
    }

    @Test fun sectionOptionsGoToTheSearchOfThatSectionOnly() = runBlocking {
        val asked = mutableListOf<SectionPlanModel.Query>()
        val m = model(search = { q -> asked += q; timetable(q) }); m.leavesNow = false
        m.addStop(); m.setPlace(at(2), 1)
        val options = SectionOptions(noLongDistanceTrains = true, stepFree = true, maxTransfers = 0)
        m.setOptions(options, 1)
        assertEquals(options, m.sections[1].searchOptions)
        m.plan(null, time(0))
        assertEquals(2, asked.size)
        assertTrue(asked[0].options.isDefault)
        assertEquals(options, asked[1].options)
        val applied = options.applied(RouteOptions())
        assertTrue(applied.regionalOnly)
        assertTrue(applied.wheelchair)
        assertEquals(0, applied.maxTransfers)
        assertFalse(applied.noCoaches)
        assertEquals("Without long-distance trains · Direct only · Step-free", options.summary)
        assertNull(SectionOptions().summary)
        assertTrue(SectionOptions().applied(RouteOptions(noCoaches = true)).noCoaches)
        // Stored without newer keys: defaults.
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        assertEquals(SectionOptions(bikeAlong = true), json.decodeFromString(SectionOptions.serializer(), "{\"bikeAlong\":true}"))
    }

    @Test fun aKeptConnectionStaysAndSaysWhenItIsMissed() = runBlocking {
        val m = model(); m.leavesNow = false
        m.addStop(); m.setPlace(at(2), 1); m.setStay(0, 1)
        m.plan(null, time(0))
        assertEquals(time(20), m.sections[1].route?.startTime)
        m.setPinned(true, 1)
        assertTrue(m.sections[1].pinned)
        assertFalse(m.isMissed(1))
        assertEquals(SectionPlanModel.Change(time(10), time(20), 180), m.change(1))
        m.setDate(time(15), time(0))
        assertEquals(SectionState.IDLE, m.sections[0].state)
        assertEquals(SectionState.FOUND, m.sections[1].state)
        m.plan(null, time(0))
        assertEquals(time(20), m.sections[0].route?.startTime)
        assertEquals(time(20), m.sections[1].route?.startTime)
        assertTrue(m.isMissed(1))
        assertEquals(listOf(1), m.missedSections)
        m.planAgain(1)
        assertFalse(m.sections[1].pinned)
        m.plan(null, time(0))
        assertEquals(time(40), m.sections[1].route?.startTime)
        assertFalse(m.isMissed(1))
        m.setPinned(true, 1)
        m.setMode(SectionMode.CAR, 1)
        assertFalse(m.sections[1].pinned)
        assertNull(m.sections[1].route)
        m.setPinned(true, 1)
        assertFalse(m.sections[1].pinned)
    }

    @Test fun aKeptFirstSectionIsMissedOnceTheStartIsLater() = runBlocking {
        val m = model(); m.leavesNow = false
        m.plan(null, time(0))
        m.setPinned(true, 0)
        m.setDate(time(10), time(0))
        assertTrue(m.isMissed(0))
    }

    @Test fun theTimeNeededToChange() {
        val a = route("a", listOf(leg("RAIL", 0, 2, 0, 10)))
        val b = route("b", listOf(leg("RAIL", 2, 4, 12, 22)))
        assertEquals(180, SectionPlan.minimumChange(a, b))
        val change = SectionPlanModel.Change(a.endTime, b.startTime, 180)
        assertEquals(120, change.buffer)
        assertTrue(change.isTight)
        val elsewhere = route("c", listOf(leg("RAIL", 3, 4, 30, 35)))
        assertTrue(SectionPlan.minimumChange(a, elsewhere) > 180 + 1000)
        assertEquals(0, SectionPlan.minimumChange(a, route("", listOf(leg("WALK", 2, 3, 10, 20)))))
    }

    @Test fun earlierAndLaterDeparturesAreAddedAndTheChoiceStays() = runBlocking {
        val m = model(); m.leavesNow = false
        m.plan(null, time(0))
        assertEquals(listOf(time(0), time(20)), m.sections[0].options.map { it.startTime })
        m.choose(1, 0)
        assertEquals(2, m.loadMore(Direction.LATER, 0, null, time(0)))
        assertEquals(listOf(time(0), time(20), time(40), time(60)), m.sections[0].options.map { it.startTime })
        assertEquals(time(20), m.sections[0].route?.startTime)
        assertNull(m.sections[0].loadingMore)
        assertEquals(3, m.loadMore(Direction.EARLIER, 0, null, time(0)))
        assertEquals(time(-60), m.sections[0].options.first().startTime)
        assertEquals(time(20), m.sections[0].route?.startTime)
        // Leaving now: nothing that has gone already.
        val now = model()
        now.plan(null, time(0))
        assertEquals(0, now.loadMore(Direction.EARLIER, 0, null, time(0)))
    }

    @Test fun earlierDeparturesOfALaterSectionWaitForTheOneBefore() = runBlocking {
        val m = model(); m.leavesNow = false
        m.addStop(); m.setPlace(at(2), 1); m.setStay(0, 1)
        m.plan(null, time(0))
        assertEquals(listOf(time(20), time(40)), m.sections[1].options.map { it.startTime })
        assertEquals(0, m.loadMore(Direction.EARLIER, 1, null, time(0)))
    }

    @Test fun aPlaceCanBeInsertedAnywhere() {
        val m = model()
        m.setMode(SectionMode.BIKE, 0)
        m.insertStop(1); m.setPlace(at(2), 1); m.insertStop(1)
        assertEquals(listOf("S0", null, "S2", "S4"), m.stops.map { (it.place as? Endpoint.At)?.name })
        assertEquals(List(3) { SectionMode.BIKE }, m.sections.map { it.mode })
        m.insertStop(0); m.insertStop(4)
        assertEquals(4, m.stops.size)
        val ticket = SectionPlanModel.aroundTicket(at(0), at(1), at(3), at(4), time(40), now = time(0), search = timetable)
        ticket.insertStop(1)
        assertEquals(2, ticket.anchor?.index)
        ticket.insertStop(3)
        assertNull(ticket.anchor)
    }

    @Test fun reversingKeepsTheStaysAndTheWaysToTravel() {
        val m = model()
        m.addStop(); m.setPlace(at(2), 1); m.setStay(30, 1)
        m.addStop(); m.setPlace(at(3), 2); m.setOvernight(true, 2)
        m.setMode(SectionMode.CAR, 0)
        m.setArriveBy(time(90), 3)
        m.setLeaveAt(time(50), 1)
        m.reverse()
        assertEquals(listOf("S4", "S3", "S2", "S0"), m.stops.map { (it.place as Endpoint.At).name })
        assertEquals(30, m.stops[2].stay)
        assertTrue(m.stops[1].overnight)
        assertNull(m.stops[2].leaveAt)
        assertTrue(m.stops.all { it.arriveBy == null })
        assertEquals(listOf(SectionMode.TRANSIT, SectionMode.TRANSIT, SectionMode.CAR), m.sections.map { it.mode })
    }

    @Test fun aDraftIsKeptAndOpenedAgain() {
        val m = model(date = time(60)); m.leavesNow = false
        assertFalse(m.isWorthKeeping)
        m.addStop()
        assertTrue(m.isWorthKeeping)
        m.setPlace(at(2), 1); m.setStay(15, 1); m.setOvernight(true, 1)
        m.setMode(SectionMode.BIKE, 0)
        m.setOptions(SectionOptions(noCoaches = true), 1)
        m.setArriveBy(time(30 * 60), 2)

        val dir = File(System.getProperty("java.io.tmpdir"), "sectionDrafts-" + java.util.UUID.randomUUID()).apply { mkdirs() }
        try {
            val store = SectionPlanDrafts(dir)
            store.save(m.draft(time(0)))
            store.save(m.draft(time(1)))
            assertEquals(1, store.drafts.value.size)
            val reloaded = SectionPlanDrafts(dir)
            val draft = reloaded.drafts.value.first()
            assertEquals("S0 → S2 → S4", draft.title)
            assertEquals(1, draft.nights)

            val opened = SectionPlanModel.restore(draft, time(0), timetable)
            assertEquals(m.draftId, opened.draftId)
            assertEquals(listOf("S0", "S2", "S4"), opened.stops.map { (it.place as Endpoint.At).name })
            assertEquals(15, opened.stops[1].stay)
            assertTrue(opened.stops[1].overnight)
            assertEquals(time(30 * 60), opened.stops[2].arriveBy)
            assertEquals(listOf(SectionMode.BIKE, SectionMode.TRANSIT), opened.sections.map { it.mode })
            assertEquals(SectionOptions(noCoaches = true), opened.sections[1].searchOptions)
            assertEquals(time(60), opened.date)
            assertFalse(opened.leavesNow)

            val late = SectionPlanModel.restore(draft, time(40 * 60), timetable)
            assertTrue(late.leavesNow)
            assertNull(late.stops[2].arriveBy)

            repeat(6) { reloaded.save(SectionPlanModel(at(0), at(1), time(0), timetable).draft(time(2))) }
            assertEquals(SectionPlanDrafts.LIMIT, reloaded.drafts.value.size)
            reloaded.remove(reloaded.drafts.value[0].id)
            assertEquals(SectionPlanDrafts.LIMIT - 1, reloaded.drafts.value.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun theFaresOfTheSectionsAddUp() {
        fun eur(n: Double) = FareEstimate(n, "EUR")
        assertEquals(eur(5.5), SectionPlan.sum(listOf(eur(2.5), eur(3.0))))
        assertNull(SectionPlan.sum(listOf(eur(2.5), null)))
        assertNull(SectionPlan.sum(listOf(eur(2.5), FareEstimate(3.0, "CHF"))))
        assertNull(SectionPlan.sum(emptyList()))
    }

    /** Every query asked, in order (iOS `Asked` / `recording`). */
    private fun recording(asked: MutableList<SectionPlanModel.Query>): SectionSearch = { q -> synchronized(asked) { asked += q }; timetable(q) }

    /** Dec 2026, "Plan in sections is slow": a section leaving at a set time is searched ahead, side by side with the
     *  one in front, and that answer is used (asked once); a guess that turns out wrong is searched again. */
    @Test fun aSectionLeavingAtASetTimeIsSearchedAheadOnce() = runBlocking {
        val asked = mutableListOf<SectionPlanModel.Query>()
        val m = model(date = time(3), search = recording(asked)); m.leavesNow = false
        m.addStop(); m.setPlace(at(1), 1); m.setMode(SectionMode.CAR, 0); m.setLeaveAt(time(50), 1)
        m.plan(null, time(0))
        assertEquals(time(60), m.sections[1].route?.startTime)
        assertEquals("each section asked once", 2, asked.size)
        assertEquals(1, asked.count { it.time == time(50) })
        // Arriving after the set time: the guess is not used, the section is searched from the arrival.
        m.setLeaveAt(time(5), 1)
        m.plan(null, time(0))
        assertEquals(time(20), m.sections[1].route?.startTime)
        assertTrue(asked.any { it.time == time(13) && it.mode == SectionMode.TRANSIT })
    }

    /** A section towards a "Be there by" place is searched ahead too (backwards from the deadline). */
    @Test fun beThereByAtAPlaceInBetweenIsSearchedAhead() = runBlocking {
        val asked = mutableListOf<SectionPlanModel.Query>()
        val m = model(date = time(0), search = recording(asked)); m.leavesNow = false
        m.addStop(); m.setPlace(at(2), 1); m.setArriveBy(time(120), 2)
        m.plan(null, time(-30))
        assertEquals("the latest train in time", time(110), m.sections[1].route?.endTime)
        assertEquals("the search towards the deadline is asked once", 1, asked.count { it.arriveBy })
    }

    /** The router is asked without Park & Ride or shared bikes for a section by public transport. */
    @Test fun sectionsWalkToTheirFirstStop() {
        val o = RouteOptions(firstMile = FirstMile.CAR, sharing = true, wheelchair = true)
        assertTrue(o.isSlowSearch)
        val base = SectionOptions.sectionBase(o)
        assertFalse(base.isSlowSearch)
        assertTrue("the user's other options stay", base.wheelchair)
    }

    @Test fun staysGoUpToThreeHours() {
        assertEquals(180, SectionPlan.STAYS.last())
    }
}
