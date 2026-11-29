// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit

import io.github.elija7580.publit.watchlink.WatchProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The Bluetooth link between phone and watch (Publit#242): framing, chunks, revisions. */
class WatchProtocolTest {
    private fun tripJson(stages: Int): String = buildString {
        append("{\"id\":\"t1\",\"headline\":\"U1 → Leopoldau\",\"stages\":[")
        repeat(stages) { i -> if (i > 0) append(','); append("{\"text\":\"Stage $i Karlsplatz Ä ö ü ✓\",\"done\":false}") }
        append("]}")
    }

    @Test fun frameRoundTripsUnicodeJson() {
        val json = tripJson(12)
        assertEquals(json, WatchProtocol.unframe(WatchProtocol.frame(json)))
    }

    @Test fun frameIsCompressed() {
        val json = tripJson(200)
        assertTrue(WatchProtocol.frame(json).size < json.toByteArray().size / 4)
    }

    @Test fun unframeRejectsGarbageAndForeignFormats() {
        assertNull(WatchProtocol.unframe(ByteArray(0)))
        assertNull(WatchProtocol.unframe(byteArrayOf(1, 2, 3, 4)))
        assertNull(WatchProtocol.unframe(Random(7).nextBytes(300)))
        val frame = WatchProtocol.frame("{}")
        assertNull(WatchProtocol.unframe(byteArrayOf(99) + frame.copyOfRange(1, frame.size)))
    }

    @Test fun unframeRefusesPayloadsThatInflateBeyondTheLimit() {
        // A zip bomb from a stranger: a few kilobytes that inflate to megabytes.
        val huge = "{\"x\":\"" + "a".repeat(WatchProtocol.MAX_JSON_BYTES + 10) + "\"}"
        assertNull(WatchProtocol.unframe(WatchProtocol.frame(huge)))
    }

    @Test fun revisionIsStableForTheSameTripAndNeverZero() {
        val a = WatchProtocol.frame(tripJson(3))
        assertEquals(WatchProtocol.revision(a), WatchProtocol.revision(a.copyOf()))
        assertNotEquals(0, WatchProtocol.revision(a))
        assertNotEquals(WatchProtocol.revision(a), WatchProtocol.revision(WatchProtocol.frame(tripJson(4))))
        assertEquals(WatchProtocol.NO_TRIP, WatchProtocol.revision(null))
        assertEquals(WatchProtocol.NO_TRIP, WatchProtocol.revision(ByteArray(0)))
    }

    @Test fun revisionBytesRoundTrip() {
        for (r in listOf(0, 1, -1, Int.MAX_VALUE, Int.MIN_VALUE, 0x12345678)) {
            assertEquals(r, WatchProtocol.parseRevision(WatchProtocol.revisionBytes(r)))
        }
        assertNull(WatchProtocol.parseRevision(byteArrayOf(1, 2)))
        assertNull(WatchProtocol.parseRevision(null))
    }

    @Test fun chunksFitOneAttributeAndReassemble() {
        val frame = WatchProtocol.frame(tripJson(400)) + Random(1).nextBytes(3000)
        val rev = WatchProtocol.revision(frame)
        val count = WatchProtocol.chunkCount(frame)
        assertTrue(count > 1)
        val chunks = (0 until count).map { i -> WatchProtocol.chunk(frame, rev, i)!! }
        chunks.forEach { assertTrue(it.size <= WatchProtocol.MAX_ATTRIBUTE) }
        val parsed = chunks.map { WatchProtocol.parseChunk(it)!! }
        assertArrayEquals(frame, WatchProtocol.assemble(parsed.shuffled(Random(3))))
    }

    @Test fun noTripIsOneEmptyChunk() {
        val c = WatchProtocol.parseChunk(WatchProtocol.chunk(null, WatchProtocol.NO_TRIP, 0)!!)!!
        assertEquals(WatchProtocol.NO_TRIP, c.revision)
        assertEquals(0, c.count)
        assertArrayEquals(ByteArray(0), WatchProtocol.assemble(listOf(c)))
    }

    @Test fun chunkOutOfRangeIsNull() {
        val frame = WatchProtocol.frame("{}")
        assertNull(WatchProtocol.chunk(frame, 5, 1))
        assertNull(WatchProtocol.chunk(frame, 5, -1))
    }

    @Test fun assembleRefusesMixedRevisionsOrGaps() {
        val a = WatchProtocol.frame(tripJson(300)) + Random(2).nextBytes(2000)
        val b = WatchProtocol.frame(tripJson(301)) + Random(4).nextBytes(2000)
        val ra = WatchProtocol.revision(a); val rb = WatchProtocol.revision(b)
        val ca = (0 until WatchProtocol.chunkCount(a)).map { WatchProtocol.parseChunk(WatchProtocol.chunk(a, ra, it)!!)!! }
        val cb = (0 until WatchProtocol.chunkCount(b)).map { WatchProtocol.parseChunk(WatchProtocol.chunk(b, rb, it)!!)!! }
        assertNull(WatchProtocol.assemble(listOf(ca[0]) + cb.drop(1)))
        assertNull(WatchProtocol.assemble(ca.dropLast(1)))
        assertNull(WatchProtocol.assemble(emptyList()))
    }

    @Test fun parseChunkRejectsShortOrInconsistentHeaders() {
        assertNull(WatchProtocol.parseChunk(ByteArray(3)))
        assertNull(WatchProtocol.parseChunk(null))
        val good = WatchProtocol.chunk(WatchProtocol.frame("{}"), 9, 0)!!
        val badIndex = good.copyOf().also { it[5] = 0; it[6] = 7 } // index 7 of 1
        assertNull(WatchProtocol.parseChunk(badIndex))
        val badFormat = good.copyOf().also { it[0] = 42 }
        assertNull(WatchProtocol.parseChunk(badFormat))
    }

    @Test fun indexBytesRoundTrip() {
        for (i in listOf(0, 1, 255, 256, 1000)) assertEquals(i, WatchProtocol.parseIndex(WatchProtocol.indexBytes(i)))
        assertNull(WatchProtocol.parseIndex(byteArrayOf(1)))
        assertNull(WatchProtocol.parseIndex(null))
    }
}
