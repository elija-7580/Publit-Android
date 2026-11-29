// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.GuideStep
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.LiveGlance
import io.github.elija7580.publit.data.LiveGlance.Freshness
import io.github.elija7580.publit.data.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The live trip at a glance: the platform on the stage card and how fresh the times are (iOS LiveGlanceTests, Publit#258). */
class LiveGlanceTest {
    private val t0 = Instant.ofEpochSecond(1_800_000_000)
    private fun at(min: Int): Instant = t0.plusSeconds(min * 60L)
    private fun place(name: String, track: String? = null, planned: String? = track) =
        Place(name = name, lat = 48.2, lon = 16.37, track = track, scheduledTrack = planned)

    private fun trip(): Itinerary {
        val legs = listOf(
            Leg(mode = "WALK", from = place("Start"), to = place("Hbf", "56"), startTime = at(0), endTime = at(5)),
            Leg(mode = "SUBWAY", from = place("Hbf", "56"), to = place("Odeonsplatz", "54"), startTime = at(6), endTime = at(12), realTime = true),
            Leg(mode = "WALK", from = place("Odeonsplatz", "54"), to = place("Odeonsplatz", "51"), startTime = at(12), endTime = at(14)),
            Leg(mode = "SUBWAY", from = place("Odeonsplatz", "52", "51"), to = place("Nordfriedhof", "1"), startTime = at(16), endTime = at(22)),
            Leg(mode = "WALK", from = place("Nordfriedhof"), to = place("End"), startTime = at(22), endTime = at(25)),
        )
        return Itinerary(duration = 25 * 60, startTime = at(0), endTime = at(25), legs = legs)
    }

    @Test fun platformForEachStage() {
        val it = trip()
        assertEquals("56", LiveGlance.platform(GuideStep(GuideStep.Kind.WALK, 0), it)?.text)
        assertEquals("56", LiveGlance.platform(GuideStep(GuideStep.Kind.WAIT, 1), it)?.text)
        assertEquals("54", LiveGlance.platform(GuideStep(GuideStep.Kind.RIDE, 1), it)?.text)
        // The change walk: the next ride's platform, moved from 51 to 52.
        val moved = LiveGlance.platform(GuideStep(GuideStep.Kind.WALK, 2), it)
        assertEquals("52", moved?.text)
        assertTrue(moved!!.changed)
        assertNull(LiveGlance.platform(GuideStep(GuideStep.Kind.WALK, 4), it))
        assertNull(LiveGlance.platform(GuideStep(GuideStep.Kind.ARRIVE, 4), it))
    }

    @Test fun freshness() {
        val now = t0
        val saved = now.minusSeconds(3600)
        fun f(age: Long?, failed: Long? = null, live: Boolean = true) =
            LiveGlance.freshness(age?.let { now.minusSeconds(it) }, saved, failed?.let { now.minusSeconds(it) }, live, now)
        assertEquals(Freshness.Live(0), f(10))
        assertEquals(Freshness.Live(2), f(130))
        assertEquals(Freshness.Timetable, f(10, live = false))
        assertEquals(Freshness.Stale(now.minusSeconds(200)), f(200))
        assertTrue(f(200).isProblem)
        assertEquals(Freshness.Stale(saved), f(null))
        assertEquals(Freshness.Live(0), f(40, failed = 5))
        assertEquals(Freshness.Offline(now.minusSeconds(90)), f(90, failed = 5))
        assertEquals(Freshness.Live(1), f(90, failed = 120))
        assertTrue(LiveGlance.hasLiveTimes(trip()))
    }
}
