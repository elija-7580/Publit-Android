// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit

import io.github.elija7580.publit.watchlink.ChunkFetch
import io.github.elija7580.publit.watchlink.LinkRules
import io.github.elija7580.publit.watchlink.WatchProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The watch side of the Bluetooth link (Publit#242): reading a trip chunk by chunk, and when to stop listening. */
class WatchFetchTest {
    private fun frameOf(seed: Int, size: Int) = WatchProtocol.frame("{\"id\":\"$seed\"}") + Random(seed).nextBytes(size)
    private fun chunk(frame: ByteArray?, i: Int) = WatchProtocol.parseChunk(WatchProtocol.chunk(frame, WatchProtocol.revision(frame), i))!!

    @Test fun readsEveryChunkInOrderThenHasTheFrame() {
        val frame = frameOf(1, 1800)
        var fetch = ChunkFetch()
        var reads = 0
        while (fetch.frame == null) {
            fetch = fetch.accept(chunk(frame, fetch.next)); reads++
            assertTrue(reads < 50)
        }
        assertEquals(WatchProtocol.chunkCount(frame), reads)
        assertArrayEquals(frame, fetch.frame)
        assertEquals(WatchProtocol.revision(frame), fetch.revision)
    }

    @Test fun noTripIsDoneAfterOneRead() {
        val fetch = ChunkFetch().accept(chunk(null, 0))
        assertArrayEquals(ByteArray(0), fetch.frame)
        assertEquals(WatchProtocol.NO_TRIP, fetch.revision)
    }

    @Test fun startsAgainWhenThePhoneChangesTheTripMidWay() {
        val old = frameOf(2, 1500)
        val new = frameOf(3, 1500)
        val half = ChunkFetch().accept(chunk(old, 0)).accept(chunk(old, 1))
        assertEquals(2, half.next)
        val restarted = half.accept(chunk(new, 2))
        assertEquals(0, restarted.next)
        assertEquals(1, restarted.restarts)
        assertNull(restarted.frame)
        var fetch = restarted
        while (fetch.frame == null) fetch = fetch.accept(chunk(new, fetch.next))
        assertArrayEquals(new, fetch.frame)
    }

    @Test fun anUnexpectedChunkStartsAgainAndGivesUpAfterSomeTries() {
        val frame = frameOf(4, 1500)
        var fetch = ChunkFetch().accept(chunk(frame, 0))
        repeat(ChunkFetch.MAX_RESTARTS) { fetch = fetch.accept(chunk(frame, 2)) }
        assertTrue(fetch.failed)
        assertFalse(ChunkFetch().failed)
    }

    @Test fun keepsListeningDuringTheTripAndShortlyAfter() {
        val end = 1_000_000L
        assertTrue(LinkRules.keepListening(now = end - 60_000, tripEnd = end, lostSince = null))
        assertTrue(LinkRules.keepListening(now = end + 5 * 60_000, tripEnd = end, lostSince = null))
        assertFalse(LinkRules.keepListening(now = end + 11 * 60_000, tripEnd = end, lostSince = null))
    }

    @Test fun withoutATripItStopsWhenThePhoneStaysAway() {
        assertTrue(LinkRules.keepListening(now = 10_000, tripEnd = null, lostSince = null))
        assertTrue(LinkRules.keepListening(now = 60_000, tripEnd = null, lostSince = 0))
        assertFalse(LinkRules.keepListening(now = 3 * 60_000, tripEnd = null, lostSince = 0))
    }

    @Test fun withATripAPhoneOutOfReachIsWaitedFor() {
        // Phone in a bag out of range, or Bluetooth off for a while: the watch keeps the last state and waits.
        val end = 10 * 60 * 60_000L
        assertTrue(LinkRules.keepListening(now = 30 * 60_000, tripEnd = end, lostSince = 0))
    }

    @Test fun stateIsStaleOnlyAfterTheLinkIsGoneForAFewMinutes() {
        // An unchanged trip sends nothing, so silence alone is no sign; only a lost link is.
        assertFalse(LinkRules.isStale(now = 100_000, lostSince = null))
        assertFalse(LinkRules.isStale(now = 100_000, lostSince = 100_000 - 60_000))
        assertTrue(LinkRules.isStale(now = 1_000_000, lostSince = 1_000_000 - 4 * 60_000))
    }
}
