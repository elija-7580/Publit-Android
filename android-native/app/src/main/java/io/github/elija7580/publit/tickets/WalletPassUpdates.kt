// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.tickets

import io.github.elija7580.publit.data.HttpDeadline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant

/**
 * Keeps tickets imported from `.pkpass` files current (Publit#325, #334; WalletPassUpdates and WalletPassRefresher on
 * iOS), e.g. a Deutschlandticket whose code changes every month. One request per pass, straight to the address in the
 * pass itself: `GET {webServiceURL}/v1/passes/{passTypeIdentifier}/{serialNumber}` with `Authorization: ApplePass
 * {token}` and `If-Modified-Since`. No Publit server, nothing else is sent. The new pass replaces the stored one only
 * when it reads correctly; 304 and every error keep it.
 */
object WalletPassUpdates {
    /** At most one automatic check per pass in this time. */
    val INTERVAL: Duration = Duration.ofHours(6)
    /** Pull to refresh asks again sooner, but not more than once a minute per pass. */
    val MANUAL_INTERVAL: Duration = Duration.ofMinutes(1)
    /** A pass that ended this long ago and was not renewed is not asked about any more. */
    val GIVE_UP_AFTER_EXPIRY: Duration = Duration.ofDays(45)
    private const val MAX_BYTES = PassStore.MAX_DOCUMENT_BYTES
    private const val TIMEOUT_MS = 20_000

    /** The update address from the fields of a `pass.json`; null when any part is missing or it is not https. */
    fun webService(url: String?, passTypeIdentifier: String?, serialNumber: String?, authenticationToken: String?): TicketPass.WebService? {
        val u = url?.trim() ?: return null
        if (passTypeIdentifier.isNullOrBlank() || serialNumber.isNullOrBlank() || authenticationToken.isNullOrEmpty()) return null
        // Apple asks for 16 characters or more; a token with a line break cannot go into a header.
        if (authenticationToken.length !in 16..4096 || authenticationToken.any { it == '\n' || it == '\r' }) return null
        if (!isHttps(u)) return null
        return TicketPass.WebService(u, passTypeIdentifier, serialNumber, authenticationToken)
    }

    private fun isHttps(url: String): Boolean = runCatching {
        val uri = URI(url)
        uri.scheme?.lowercase() == "https" && !uri.host.isNullOrEmpty()
    }.getOrDefault(false)

    /** One request: the address and its headers. */
    data class Request(val url: String, val headers: Map<String, String>)

    /** Path segments are escaped one by one, so a "/" in a serial number stays inside it. Null for anything but https. */
    fun request(ws: TicketPass.WebService): Request? {
        if (!isHttps(ws.url)) return null
        fun segment(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        val url = ws.url.trimEnd('/') + "/v1/passes/" + segment(ws.passTypeIdentifier) + "/" + segment(ws.serialNumber)
        if (!isHttps(url)) return null
        val headers = linkedMapOf("Authorization" to "ApplePass ${ws.authenticationToken}")
        ws.lastModified?.takeIf { it.isNotBlank() }?.let { headers["If-Modified-Since"] = it }
        return Request(url, headers)
    }

    /**
     * Whether to ask the server about this pass now. Not for passes moved to the archive by hand, nor for passes that
     * ended long ago; automatic checks every [INTERVAL], pull to refresh every [MANUAL_INTERVAL].
     */
    fun isDue(p: TicketPass, now: Instant = Instant.now(), manual: Boolean = false): Boolean {
        val ws = p.webService ?: return false
        if (p.archivedAt != null) return false
        p.validUntil?.let { end -> if (Duration.between(end, now) > GIVE_UP_AFTER_EXPIRY) return false }
        val last = ws.lastChecked ?: return true
        val gap = Duration.between(last, now)
        // The clock was set back: ask again rather than waiting for the old time.
        if (gap.isNegative) return true
        return gap >= if (manual) MANUAL_INTERVAL else INTERVAL
    }

    sealed class Answer {
        /** 200: a new `.pkpass`. */
        class NewPass(val body: ByteArray, val lastModified: String?) : Answer()
        /** 304: nothing changed. */
        object Unchanged : Answer()
        /** Anything else (401, 404, 5xx, a redirect, an empty or oversized body): keep the pass. */
        object Failed : Answer()
    }

    fun answer(status: Int, body: ByteArray, lastModified: String?): Answer = when (status) {
        200 -> if (body.isEmpty() || body.size > MAX_BYTES) Answer.Failed else Answer.NewPass(body, lastModified?.takeIf { it.isNotBlank() })
        304 -> Answer.Unchanged
        else -> Answer.Failed
    }

    /**
     * The stored pass with what the newer pass says: code, validity, route, passenger, class and number. What the user
     * chose in Publit stays: title, operator, type, symbol, colour, logo, notes, trip, archive.
     */
    fun merged(old: TicketPass, newer: TicketPass, lastModified: String?, now: Instant = Instant.now()): TicketPass {
        val ws = (newer.webService ?: old.webService)?.copy(
            lastModified = lastModified ?: old.webService?.lastModified, lastChecked = now, lastUpdated = now)
        val p = old.copy(
            barcode = newer.barcode ?: old.barcode,
            validFrom = newer.validFrom, validUntil = newer.validUntil,
            origin = newer.origin ?: old.origin, destination = newer.destination ?: old.destination,
            passenger = newer.passenger ?: old.passenger, travelClass = newer.travelClass ?: old.travelClass,
            reference = newer.reference ?: old.reference,
            webService = ws, updatedAt = now,
        )
        // Renewed: an expired ticket the user had taken back out of the archive is ordinary again.
        return if (p.validity(now) is TicketPass.Validity.Expired) p else p.copy(keptOut = null)
    }

    private val running = Mutex()

    /** Checks every pass that is due: on app start, when the tickets open, on pull to refresh. Returns how many changed. */
    suspend fun refresh(store: PassStore, manual: Boolean = false): Int {
        if (!running.tryLock()) return 0
        try {
            val now = Instant.now()
            var changed = 0
            for (p in store.passes.value.filter { isDue(it, now, manual) }) {
                if (refresh(store, p)) changed++
            }
            return changed
        } finally {
            running.unlock()
        }
    }

    private suspend fun refresh(store: PassStore, p: TicketPass): Boolean {
        val ws = p.webService ?: return false
        val request = request(ws) ?: return false
        // Offline or failed to connect: nothing reached the server, so the next opening tries again.
        val answer = withContext(Dispatchers.IO) { runCatching { fetch(request) }.getOrNull() } ?: return false
        val checkedAt = Instant.now()
        val newer = (answer as? Answer.NewPass)?.let { a ->
            withContext(Dispatchers.Default) { runCatching { WalletPassImport.read(a.body).pass }.getOrNull() }
        }
        // Only the same pass replaces it; anything unreadable keeps the ticket as it is.
        val usable = newer != null && (newer.barcode != null || newer.validUntil != null) &&
            (newer.webService == null || newer.webService.serialNumber == ws.serialNumber)
        withContext(Dispatchers.Main) {
            if (usable && answer is Answer.NewPass) store.applyWalletUpdate(p.id, newer!!, answer.lastModified, checkedAt)
            else store.pass(p.id)?.webService?.let { store.setWebService(p.id, it.copy(lastChecked = checkedAt)) }
        }
        return usable
    }

    /** Without cookies or cache; redirects are not followed, so the token never goes to another address. */
    private fun fetch(r: Request): Answer {
        val conn = URL(r.url).openConnection() as HttpURLConnection
        return try {
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            r.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            HttpDeadline.within(conn, HttpDeadline.LIVE_MS * 3) {
                val status = conn.responseCode
                if (status != 200) return@within answer(status, ByteArray(0), null)
                val out = ByteArrayOutputStream()
                conn.inputStream.use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_BYTES) return@within Answer.Failed
                    }
                }
                answer(status, out.toByteArray(), conn.getHeaderField("Last-Modified"))
            }
        } finally {
            conn.disconnect()
        }
    }
}
