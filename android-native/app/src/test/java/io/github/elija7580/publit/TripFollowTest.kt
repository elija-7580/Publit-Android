// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit

import io.github.elija7580.publit.watchlink.LinkRules
import io.github.elija7580.publit.watchlink.TripFollow
import io.github.elija7580.publit.watchlink.TripFollow.LegRef
import io.github.elija7580.publit.watchlink.TripFollow.StopTime
import io.github.elija7580.publit.watchlink.TripFollow.Times
import io.github.elija7580.publit.watchlink.WatchProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The watch keeps the trip's times live from Transitous while the phone is out of reach (Publit#242). */
class TripFollowTest {
    private val min = 60_000L
    private val t0 = 1_800_000_000_000L
    private val u6 = LegRef(leg = 1, trip = "u6-run", from = "A", to = "C", dep = t0 + 10 * min, arr = t0 + 20 * min)
    private val s45 = LegRef(leg = 3, trip = "s45-run", from = "D", to = "F", dep = t0 + 25 * min, arr = t0 + 40 * min)
    private val base = Times(next = t0 + 10 * min, legTime = t0 + 10 * min, end = t0 + 45 * min, delay = 0)

    private fun stops(dep: Long, arr: Long, from: String = "A", to: String = "C") = listOf(
        StopTime("X", null, dep - 4 * min), StopTime(from, dep - min, dep), StopTime("B", dep + 5 * min, dep + 5 * min),
        StopTime(to, arr, arr + min), StopTime("Y", arr + 3 * min, null))

    @Test fun findsBoardingAndAlightingTimes() {
        assertEquals(t0 + 13 * min to t0 + 24 * min, TripFollow.legTimes(u6, stops(t0 + 13 * min, t0 + 24 * min)))
    }

    @Test fun noTimesWhenTheRideDoesNotServeBothStopsInOrder() {
        assertNull(TripFollow.legTimes(u6, stops(t0, t0 + min, from = "Q")))
        assertNull(TripFollow.legTimes(u6, stops(t0, t0 + min, to = "Q")))
        // Leaving before boarding: another direction.
        assertNull(TripFollow.legTimes(u6, listOf(StopTime("C", t0, t0), StopTime("A", t0 + min, t0 + min))))
    }

    @Test fun fallsBackToTheOtherTimeOfAStop() {
        val s = listOf(StopTime("A", t0 + 11 * min, null), StopTime("C", null, t0 + 21 * min))
        assertEquals(t0 + 11 * min to t0 + 21 * min, TripFollow.legTimes(u6, s))
    }

    @Test fun shiftIgnoresSecondsAndImplausibleJumps() {
        assertEquals(0L, TripFollow.shift(t0, t0 + 30_000))
        assertEquals(3 * min, TripFollow.shift(t0, t0 + 3 * min))
        assertEquals(-2 * min, TripFollow.shift(t0, t0 - 2 * min))
        assertEquals(0L, TripFollow.shift(t0, t0 + 5 * 60 * min))
        assertEquals(0L, TripFollow.shift(t0, null))
    }

    @Test fun waitingForTheRideMovesCountdownVehicleAndArrival() {
        val got = TripFollow.apply(base, "departs", u6, t0 + 13 * min to t0 + 23 * min, s45, t0 + 27 * min to t0 + 42 * min)
        assertEquals(t0 + 13 * min, got.next)
        assertEquals(t0 + 13 * min, got.legTime)
        assertEquals(t0 + 47 * min, got.end)
        assertEquals(3, got.delay)
    }

    @Test fun ridingCountsDownToTheArrivalOfTheRide() {
        val riding = base.copy(next = u6.arr, legTime = u6.arr)
        val got = TripFollow.apply(riding, "getoff", u6, t0 + 10 * min to t0 + 24 * min, s45, null)
        assertEquals(t0 + 24 * min, got.next)
        assertEquals(t0 + 24 * min, got.legTime)
        // The last ride not known now: the arrival stays.
        assertEquals(base.end, got.end)
        assertEquals(4, got.delay)
    }

    @Test fun walkingToTheEndFollowsTheLastRide() {
        val walk = Times(next = t0 + 45 * min, legTime = null, end = t0 + 45 * min, delay = 2)
        val got = TripFollow.apply(walk, "arrive", null, null, s45, t0 + 25 * min to t0 + 38 * min)
        assertEquals(t0 + 43 * min, got.next)
        assertEquals(t0 + 43 * min, got.end)
        assertNull(got.legTime)
        assertEquals(0, got.delay)
    }

    @Test fun nothingKnownChangesNothing() {
        assertEquals(base, TripFollow.apply(base, "departs", u6, null, s45, null))
        assertEquals(base, TripFollow.apply(base, "", null, null, null, null))
    }

    @Test fun asksForTheShownRideAndTheLastOnceEach() {
        assertEquals(listOf(u6, s45), TripFollow.wanted(listOf(u6, s45), lineLeg = 1))
        assertEquals(listOf(s45), TripFollow.wanted(listOf(u6, s45), lineLeg = 3))
        assertEquals(listOf(s45), TripFollow.wanted(listOf(u6, s45), lineLeg = null))
        assertTrue(TripFollow.wanted(emptyList(), lineLeg = 1).isEmpty())
    }

    @Test fun followsOnlyWhenThePhoneIsAwayAWhileAndNotTooOften() {
        assertFalse(LinkRules.shouldFollow(t0, lostSince = null, lastTry = null))
        assertFalse(LinkRules.shouldFollow(t0 + 30_000, lostSince = t0, lastTry = null))
        assertTrue(LinkRules.shouldFollow(t0 + min, lostSince = t0, lastTry = null))
        assertFalse(LinkRules.shouldFollow(t0 + 90_000, lostSince = t0, lastTry = t0 + min))
        assertTrue(LinkRules.shouldFollow(t0 + 2 * min, lostSince = t0, lastTry = t0 + min))
    }

    @Test fun ownRefreshKeepsTheTimesFresh() {
        val lost = t0
        assertTrue(LinkRules.isStale(t0 + 4 * min, lost))
        assertFalse(LinkRules.isStale(t0 + 4 * min, lost, refreshedAt = t0 + 3 * min))
        assertTrue(LinkRules.isStale(t0 + 7 * min, lost, refreshedAt = t0 + 3 * min))
        assertEquals(t0 + 3 * min, LinkRules.asOf(lost, t0 + 3 * min))
        assertEquals(lost, LinkRules.asOf(lost, null))
    }

    @Test fun payloadWithRideReferencesTravelsWhole() {
        val id = "t".repeat(40)
        val json = """{"id":"$id","cue":"departs","lineLeg":1,"refs":[{"leg":1,"trip":"${"x".repeat(60)}","from":"A","to":"C","dep":${u6.dep},"arr":${u6.arr}}]}"""
        val frame = WatchProtocol.frame(json)
        val rev = WatchProtocol.revision(frame)
        val chunks = (0 until WatchProtocol.chunkCount(frame)).map { WatchProtocol.parseChunk(WatchProtocol.chunk(frame, rev, it))!! }
        assertEquals(json, WatchProtocol.unframe(WatchProtocol.assemble(chunks)))
    }
}
