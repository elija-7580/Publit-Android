// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * An overall time limit for a blocking request (iOS: `timeoutIntervalForResource`, build 112, Publit#218).
 * `readTimeout` only ends a connection that stays silent: an answer that trickles in (hotel Wi-Fi, a
 * train's hotspot) restarts it with every byte, and the spinner stays for as long as bytes keep coming.
 */
object RequestDeadline {
    /** The router: iOS allows the same 90 s. */
    const val ROUTER_MS = 90_000L
    /** An operator's live source: iOS allows the same 20 s. */
    const val LIVE_MS = 20_000L

    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "request-deadline").apply { isDaemon = true } }

    /**
     * Runs [block]. If it is still running after [limitMs], [abort] is called once from another thread
     * (closing the connection ends the blocked read), and the request ends with a [SocketTimeoutException],
     * whatever the block then returns or throws: a cut-off answer is not an answer.
     */
    fun <T> within(limitMs: Long, abort: () -> Unit, block: () -> T): T {
        val expired = AtomicBoolean(false)
        val task = timer.schedule(Runnable { expired.set(true); runCatching { abort() } }, limitMs, TimeUnit.MILLISECONDS)
        val result = try {
            block()
        } catch (e: Exception) {
            if (expired.get()) throw timedOut(limitMs, e) else throw e
        } finally {
            task.cancel(false)
        }
        if (expired.get()) throw timedOut(limitMs, null)
        return result
    }

    private fun timedOut(limitMs: Long, cause: Exception?): SocketTimeoutException {
        val e = SocketTimeoutException("No complete answer within ${limitMs / 1000} s")
        if (cause != null) e.initCause(cause)
        return e
    }
}
