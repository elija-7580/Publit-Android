// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.watchlink

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The trip under way from the phone to the Wear OS watch over Bluetooth LE, without Google services (Publit#242).
 * Shared by the phone app (GATT server) and the watch app (GATT client); plain Kotlin so both build it and it is
 * unit-tested on the JVM.
 *
 * The phone advertises [SERVICE] only while a trip is under way. The service has three characteristics, all
 * readable or writable only over an encrypted link (bonded devices; the watch is bonded with its phone):
 * - [REVISION] (read, notify): 4 bytes, the revision of the current trip, [NO_TRIP] when there is none.
 * - [CURSOR] (write): 2 bytes, the chunk the client wants to read next.
 * - [STATE] (read): that chunk of the current trip frame (header + at most [CHUNK_DATA] bytes).
 *
 * A GATT attribute holds at most 512 bytes ([MAX_ATTRIBUTE]), so the gzip frame of the trip JSON (a few
 * kilobytes with the map shapes) goes in chunks. Every chunk names its revision and count: a client that sees
 * another revision mid-way starts again.
 */
object WatchProtocol {
    val SERVICE: UUID = UUID.fromString("7a0b3c1e-52d4-4f0e-9c35-1e8a2d6b4f20")
    val REVISION: UUID = UUID.fromString("7a0b3c1e-52d4-4f0e-9c35-1e8a2d6b4f21")
    val CURSOR: UUID = UUID.fromString("7a0b3c1e-52d4-4f0e-9c35-1e8a2d6b4f22")
    val STATE: UUID = UUID.fromString("7a0b3c1e-52d4-4f0e-9c35-1e8a2d6b4f23")
    /** Client Characteristic Configuration descriptor (Bluetooth SIG), to turn notifications on. */
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val FORMAT: Byte = 1
    const val NO_TRIP = 0
    const val MAX_ATTRIBUTE = 512
    private const val HEADER = 9
    const val CHUNK_DATA = MAX_ATTRIBUTE - HEADER
    /** At most about 100 kB on the air; a real trip is 1–5 kB. */
    const val MAX_CHUNKS = 200
    /** The JSON a frame may inflate to; anything larger is refused (no zip bombs from strangers). */
    const val MAX_JSON_BYTES = 256 * 1024

    data class Chunk(val revision: Int, val index: Int, val count: Int, val data: ByteArray) {
        override fun equals(other: Any?) = other is Chunk && revision == other.revision && index == other.index &&
            count == other.count && data.contentEquals(other.data)
        override fun hashCode() = 31 * (31 * revision + index) + data.contentHashCode()
    }

    /** The trip JSON as it travels: format byte + gzip of the UTF-8 text. */
    fun frame(json: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(json.toByteArray(Charsets.UTF_8)) }
        return byteArrayOf(FORMAT) + out.toByteArray()
    }

    /** The JSON of a frame, or null for another format, broken data or more than [MAX_JSON_BYTES]. */
    fun unframe(frame: ByteArray?): String? {
        if (frame == null || frame.size < 2 || frame[0] != FORMAT) return null
        return runCatching {
            GZIPInputStream(ByteArrayInputStream(frame, 1, frame.size - 1)).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_JSON_BYTES) return null
                }
                out.toString(Charsets.UTF_8.name())
            }
        }.getOrNull()
    }

    /** Same frame, same revision (CRC32), so an unchanged trip wakes nobody; never [NO_TRIP] for a frame. */
    fun revision(frame: ByteArray?): Int {
        if (frame == null || frame.isEmpty()) return NO_TRIP
        val crc = CRC32().apply { update(frame) }.value.toInt()
        return if (crc == NO_TRIP) 1 else crc
    }

    fun revisionBytes(revision: Int): ByteArray = byteArrayOf(
        (revision ushr 24).toByte(), (revision ushr 16).toByte(), (revision ushr 8).toByte(), revision.toByte())

    fun parseRevision(bytes: ByteArray?): Int? {
        if (bytes == null || bytes.size != 4) return null
        return ((bytes[0].toInt() and 0xff) shl 24) or ((bytes[1].toInt() and 0xff) shl 16) or
            ((bytes[2].toInt() and 0xff) shl 8) or (bytes[3].toInt() and 0xff)
    }

    fun indexBytes(index: Int): ByteArray = byteArrayOf((index ushr 8).toByte(), index.toByte())

    fun parseIndex(bytes: ByteArray?): Int? {
        if (bytes == null || bytes.size != 2) return null
        return ((bytes[0].toInt() and 0xff) shl 8) or (bytes[1].toInt() and 0xff)
    }

    /** Chunks of a frame; no frame (no trip) is a single chunk that says so (count 0). */
    fun chunkCount(frame: ByteArray?): Int = if (frame == null || frame.isEmpty()) 0 else (frame.size + CHUNK_DATA - 1) / CHUNK_DATA

    /** Chunk [index] of [frame] with its header, or null when there is no such chunk. */
    fun chunk(frame: ByteArray?, revision: Int, index: Int): ByteArray? {
        val count = chunkCount(frame)
        if (index < 0 || index >= maxOf(count, 1) || count > MAX_CHUNKS) return null
        val data = if (frame == null || count == 0) ByteArray(0)
            else frame.copyOfRange(index * CHUNK_DATA, minOf(frame.size, (index + 1) * CHUNK_DATA))
        return byteArrayOf(FORMAT) + revisionBytes(revision) + indexBytes(index) + indexBytes(count) + data
    }

    fun parseChunk(bytes: ByteArray?): Chunk? {
        if (bytes == null || bytes.size < HEADER || bytes.size > MAX_ATTRIBUTE || bytes[0] != FORMAT) return null
        val revision = parseRevision(bytes.copyOfRange(1, 5)) ?: return null
        val index = parseIndex(bytes.copyOfRange(5, 7)) ?: return null
        val count = parseIndex(bytes.copyOfRange(7, 9)) ?: return null
        val data = bytes.copyOfRange(HEADER, bytes.size)
        val valid = when {
            count > MAX_CHUNKS -> false
            count == 0 -> index == 0 && data.isEmpty() && revision == NO_TRIP
            else -> index < count && revision != NO_TRIP && data.isNotEmpty() && (index == count - 1 || data.size == CHUNK_DATA)
        }
        return if (valid) Chunk(revision, index, count, data) else null
    }

    /** The frame from all its chunks (any order), an empty array for "no trip", or null when they do not fit. */
    fun assemble(chunks: List<Chunk>): ByteArray? {
        val first = chunks.firstOrNull() ?: return null
        if (chunks.any { it.revision != first.revision || it.count != first.count }) return null
        if (first.count == 0) return ByteArray(0)
        val byIndex = chunks.associateBy { it.index }
        if (byIndex.size != first.count || (0 until first.count).any { it !in byIndex }) return null
        val frame = (0 until first.count).fold(ByteArray(0)) { acc, i -> acc + byIndex.getValue(i).data }
        return if (revision(frame) == first.revision) frame else null
    }
}
