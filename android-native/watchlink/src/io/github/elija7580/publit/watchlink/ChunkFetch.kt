// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.watchlink

/**
 * The watch reading one trip from the phone, chunk by chunk (see [WatchProtocol]). Immutable: every chunk read
 * gives the next state. A chunk of another revision or at an unexpected place starts again from chunk 0; after
 * [MAX_RESTARTS] the read is [failed] and waits for the next change from the phone.
 */
data class ChunkFetch(
    private val chunks: List<WatchProtocol.Chunk> = emptyList(),
    val restarts: Int = 0,
) {
    /** The chunk to ask for next. */
    val next: Int get() = chunks.size

    val failed: Boolean get() = restarts >= MAX_RESTARTS

    /** The whole frame once every chunk is in (empty for "no trip"), else null. */
    val frame: ByteArray? get() {
        val first = chunks.firstOrNull() ?: return null
        return if (chunks.size == maxOf(first.count, 1)) WatchProtocol.assemble(chunks) else null
    }

    val revision: Int? get() = chunks.firstOrNull()?.revision

    fun accept(chunk: WatchProtocol.Chunk): ChunkFetch {
        val first = chunks.firstOrNull()
        val fits = chunk.index == next && (first == null || (chunk.revision == first.revision && chunk.count == first.count))
        if (!fits) return ChunkFetch(restarts = restarts + 1)
        val grown = copy(chunks = chunks + chunk)
        // All chunks in but they do not make the frame they promise: read again.
        return if (grown.chunks.size == maxOf(chunk.count, 1) && grown.frame == null) ChunkFetch(restarts = restarts + 1) else grown
    }

    companion object {
        const val MAX_RESTARTS = 5
    }
}

/** When the watch keeps listening to the phone, and when what it shows is old (Publit#242). */
object LinkRules {
    /** After the arrival the trip stays this long, as on the phone (LiveTripStore keeps it ten minutes). */
    const val AFTER_ARRIVAL_MS = 10 * 60_000L
    /** Without a trip, how long the watch waits for a phone that went away. */
    const val NO_TRIP_WAIT_MS = 2 * 60_000L
    /** A link lost for longer than this marks the times on the watch as possibly old. */
    const val STALE_AFTER_MS = 3 * 60_000L

    fun keepListening(now: Long, tripEnd: Long?, lostSince: Long?): Boolean = when {
        tripEnd != null -> now <= tripEnd + AFTER_ARRIVAL_MS
        lostSince == null -> true
        else -> now - lostSince < NO_TRIP_WAIT_MS
    }

    /** Out of reach this long, the watch asks Transitous itself for the rides' times ([TripFollow]). */
    const val FOLLOW_AFTER_MS = 60_000L
    /** And again at most this often while the phone stays away. */
    const val FOLLOW_EVERY_MS = 60_000L

    /**
     * Old times: the phone out of reach for longer than [STALE_AFTER_MS] and the watch's own refresh from
     * Transitous ([refreshedAt]) not newer than that either. [asOf] says since when the times are as shown.
     */
    fun isStale(now: Long, lostSince: Long?, refreshedAt: Long? = null): Boolean =
        lostSince != null && now - asOf(lostSince, refreshedAt) > STALE_AFTER_MS

    fun asOf(lostSince: Long, refreshedAt: Long?): Long = maxOf(lostSince, refreshedAt ?: 0L)

    /** Whether the watch should ask Transitous for the trip's times now (phone away a while, last try a while ago). */
    fun shouldFollow(now: Long, lostSince: Long?, lastTry: Long?): Boolean =
        lostSince != null && now - lostSince >= FOLLOW_AFTER_MS && (lastTry == null || now - lastTry >= FOLLOW_EVERY_MS)
}
