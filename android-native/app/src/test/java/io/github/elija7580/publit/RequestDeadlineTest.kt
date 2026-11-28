// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.RequestDeadline
import io.github.elija7580.publit.live.LiveHTTP
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * An overall time limit for requests (iOS build 112, `timeoutIntervalForResource`; Publit#218): an answer
 * that trickles in ends at the limit instead of keeping the spinner for as long as bytes arrive.
 */
class RequestDeadlineTest {
    @Test(timeout = 20_000) fun anAnswerInTimeIsReturnedAndNothingIsAborted() {
        val aborted = AtomicBoolean(false)
        assertEquals("ok", RequestDeadline.within(5_000, abort = { aborted.set(true) }) { "ok" })
        Thread.sleep(50)
        assertFalse(aborted.get())
    }

    @Test(timeout = 20_000) fun aFailureInTimeStaysWhatItWas() {
        val e = runCatching { RequestDeadline.within<String>(5_000, abort = {}) { throw IOException("HTTP 500") } }.exceptionOrNull()
        assertEquals("HTTP 500", e?.message)
        assertFalse(e is SocketTimeoutException)
    }

    @Test(timeout = 20_000) fun aRequestOverTheLimitIsAbortedAndEndsAsATimeout() {
        // A read that only ends when the connection is closed.
        val closed = CountDownLatch(1)
        val e = runCatching {
            RequestDeadline.within<String>(200, abort = { closed.countDown() }) {
                closed.await(10, TimeUnit.SECONDS)
                throw IOException("Socket closed")
            }
        }.exceptionOrNull()
        assertTrue("ended as $e", e is SocketTimeoutException)
        assertEquals(0L, closed.count)
    }

    @Test(timeout = 20_000) fun aCutOffAnswerIsNotAnAnswer() {
        val closed = CountDownLatch(1)
        val e = runCatching {
            RequestDeadline.within(200, abort = { closed.countDown() }) { closed.await(10, TimeUnit.SECONDS); "{\"half\":" }
        }.exceptionOrNull()
        assertTrue("ended as $e", e is SocketTimeoutException)
    }

    @Test(timeout = 30_000) fun anAnswerThatTricklesInEndsAtTheLimit() {
        // A server that sends one byte every 100 ms for 30 s: never silent for the 6 s of the read timeout, never finished.
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            runCatching {
                server.accept().use { s ->
                    val out = s.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush()
                    repeat(300) { out.write('1'.code); out.flush(); Thread.sleep(100) }
                }
            }
        }
        try {
            val started = System.nanoTime()
            val e = runCatching { runBlocking { LiveHTTP.text("http://127.0.0.1:${server.localPort}/", limitMs = 700) } }.exceptionOrNull()
            val took = (System.nanoTime() - started) / 1_000_000
            assertTrue("ended as $e", e is IOException)
            assertTrue("took $took ms", took < 6_000)
        } finally {
            server.close()
        }
    }
}
