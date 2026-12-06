// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.PlatformChoice
import io.github.elija7580.publit.data.PlatformGrouping
import io.github.elija7580.publit.data.StopTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Wish #57 (Publit#348): one platform or bay of a station at a time. Data shaped like Wien Karlsplatz on Transitous. */
class PlatformGroupingTest {
    private fun st(trip: String, line: String, name: String, stopId: String, track: String?, minute: Long, mode: String = "BUS") =
        StopTime(Place(name, stopId, lat = 48.2 + minute / 1e4, lon = 16.37, departure = Instant.ofEpochSecond(1_800_000_000 + minute * 60),
            track = track), mode, tripId = trip, routeShortName = line)

    private val board = listOf(
        st("t1", "4A", "Wien Karlsplatz", "k:10", "2", 1),
        st("t2", "U1", "Wien Karlsplatz", "k:14", "1", 2, "SUBWAY"),
        st("t3", "59A", "Wien Oper/Karlsplatz", "o:2", "B", 3),
        st("t4", "4A", "Wien Karlsplatz", "k:9", "2", 4),
        st("t5", "2", "Wien Karlsplatz", "k:2", null, 5, "TRAM"),
        st("t6", "U1", "Wien Karlsplatz", "k:15", "1", 6, "SUBWAY"),
    )

    @Test fun platformsByNameAndTrack() {
        val groups = PlatformGrouping.groups(board)
        // Track "2" on two stop IDs is one platform; the stop without a track is its own.
        assertEquals(listOf("1", "2", "B", null), groups.map { it.label })
        assertEquals(board.size, groups.sumOf { it.departures.size })
        assertEquals("2", groups.last().pinText)
        assertEquals(listOf("4A"), groups[1].lines.map { it.lineName })
    }

    @Test fun boardNarrowsToOnePlatform() {
        val two = PlatformGrouping.groups(board).first { it.label == "2" }
        val only = PlatformGrouping.departures(board, two.id)
        assertEquals(listOf("t1", "t4"), only.map { it.tripId })
        // No choice, or a platform with nothing leaving now: the whole board.
        assertEquals(board, PlatformGrouping.departures(board, null))
        assertEquals(board, PlatformGrouping.departures(board, "gone|track|Z"))
        assertTrue(PlatformGrouping.departures(emptyList(), two.id).isEmpty())
    }

    @Test fun noTracksStillGroupsByStop() {
        val plain = board.map { it.copy(place = it.place.copy(track = null)) }
        assertTrue(PlatformGrouping.groups(plain).all { it.label == null })
    }

    @Test fun choiceIsKeptPerStopAndBounded() {
        var entries = PlatformChoice.update(emptyList(), "s1", "x|track|B")
        entries = PlatformChoice.update(entries, "s2", "x|track|2")
        val decoded = PlatformChoice.decode(PlatformChoice.encode(entries)).toMap()
        assertEquals("x|track|B", decoded["s1"])
        assertEquals("x|track|2", decoded["s2"])
        entries = PlatformChoice.update(entries, "s1", null)
        assertNull(entries.toMap()["s1"])
        for (i in 0..PlatformChoice.LIMIT) entries = PlatformChoice.update(entries, "n$i", "p")
        assertEquals(PlatformChoice.LIMIT, entries.size)
        assertNull(entries.toMap()["s2"])
        assertEquals("p", entries.toMap()["n${PlatformChoice.LIMIT}"])
        assertTrue(PlatformChoice.decode(null).isEmpty())
    }
}
