// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Thrown when a whole request took longer than its overall limit. An IOException, so callers treat it as a lost connection. */
class DeadlineExceededException(limitMs: Long) : SocketTimeoutException("No complete answer within ${limitMs / 1000} s")

/**
 * Overall limits for whole requests (iOS build 112 stability review, Publit#218).
 *
 * `connectTimeout` and `readTimeout` only limit how long a connection may take to open or stay silent: an answer that
 * trickles in a few bytes at a time restarts the silence limit with every byte and never ends. [within] closes the
 * connection when the overall limit is reached, however slowly the bytes arrive; the blocked read then fails.
 */
object HttpDeadline {
    /** Router (Transitous / MOTIS) requests. */
    const val ROUTER_MS = 90_000L

    /** The operators' own live sources. */
    const val LIVE_MS = 20_000L

    private val watchdog = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "http-deadline").apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true }

    /**
     * Runs [block] (which opens and reads [conn]) and closes [conn] if it is still running after [limitMs].
     * Whatever [block] throws after that point becomes a [DeadlineExceededException]; so does a result it returns
     * after that point (an answer without a length could otherwise end early and look complete).
     */
    fun <T> within(conn: HttpURLConnection, limitMs: Long, block: () -> T): T {
        val expired = AtomicBoolean(false)
        val timer = watchdog.schedule({
            expired.set(true)
            runCatching { conn.disconnect() }
        }, limitMs, TimeUnit.MILLISECONDS)
        try {
            val result = block()
            if (expired.get()) throw DeadlineExceededException(limitMs)
            return result
        } catch (e: DeadlineExceededException) {
            throw e
        } catch (e: Exception) {
            if (expired.get() && e !is ApiException) throw DeadlineExceededException(limitMs).apply { initCause(e) }
            throw e
        } finally {
            timer.cancel(false)
        }
    }
}
