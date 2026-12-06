// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.tickets.PassStore
import io.github.elija7580.publit.tickets.PassStyle
import io.github.elija7580.publit.tickets.TicketPass
import io.github.elija7580.publit.tickets.WalletPassImport
import io.github.elija7580.publit.tickets.WalletPassUpdates
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.Duration
import java.time.Instant

/**
 * Wallet passes that update themselves (Publit#325, #334; iOS `WalletPassUpdatesTests`): the address from pass.json,
 * the request, the throttle and what a newer pass changes.
 */
class WalletPassUpdatesTest {
    private val token = "t".repeat(20) // test value, not a secret

    private fun passJson(url: String = "https://passes.example.org/api/", until: String = "2026-12-31T23:59:59+01:00", code: String = "DEZ") =
        """{"formatVersion":1,"passTypeIdentifier":"pass.org.example.dticket","serialNumber":"DT-1","teamIdentifier":"X",
            "webServiceURL":"$url","authenticationToken":"$token",
            "organizationName":"Example Verkehr","description":"Deutschlandticket",
            "relevantDate":"2026-12-01T00:00:00+01:00","expirationDate":"$until",
            "barcodes":[{"format":"PKBarcodeFormatAztec","message":"$code","messageEncoding":"utf-8"}],
            "generic":{"primaryFields":[{"key":"passenger","label":"Name","value":"Alex Example"}]}}""".toByteArray()

    private fun ws(url: String = "https://passes.example.org/api", serial: String = "DT-1", lastModified: String? = null, lastChecked: Instant? = null) =
        TicketPass.WebService(url, "pass.org.example.dticket", serial, token, lastModified, lastChecked)

    @Test fun importKeepsTheUpdateAddress() {
        val w = WalletPassImport.readJson(passJson()).pass.webService
        assertNotNull(w)
        assertEquals("https://passes.example.org/api/", w!!.url)
        assertEquals("pass.org.example.dticket", w.passTypeIdentifier)
        assertEquals("DT-1", w.serialNumber)
        assertEquals(token, w.authenticationToken)
        assertNull(WalletPassImport.readJson(passJson(url = "http://passes.example.org")).pass.webService)
        assertNull(WalletPassUpdates.webService("https://x.example", "p", "s", null))
        assertNull(WalletPassUpdates.webService("https://x.example", "p", "s", "short"))
        assertNull(WalletPassUpdates.webService("https://", "p", "s", token))
    }

    @Test fun savedPassesWithAndWithoutTheFieldDecode() {
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
        val old = json.decodeFromString(TicketPass.serializer(), """{"id":"a","title":"Old"}""")
        assertNull(old.webService)
        val p = TicketPass(title = "D", webService = ws(lastModified = "L", lastChecked = Instant.ofEpochSecond(1_800_000_000)))
        assertEquals(p.webService, json.decodeFromString(TicketPass.serializer(), json.encodeToString(TicketPass.serializer(), p)).webService)
    }

    @Test fun requestFollowsThePassKitWebService() {
        val first = WalletPassUpdates.request(ws("https://passes.example.org/api/"))!!
        assertEquals("https://passes.example.org/api/v1/passes/pass.org.example.dticket/DT-1", first.url)
        assertEquals("ApplePass $token", first.headers["Authorization"])
        assertNull(first.headers["If-Modified-Since"])
        val again = WalletPassUpdates.request(ws(lastModified = "Mon, 01 Dec 2026 08:00:00 GMT"))!!
        assertEquals("https://passes.example.org/api/v1/passes/pass.org.example.dticket/DT-1", again.url)
        assertEquals("Mon, 01 Dec 2026 08:00:00 GMT", again.headers["If-Modified-Since"])
        assertEquals("https://passes.example.org/api/v1/passes/pass.org.example.dticket/A%2FB%20C", WalletPassUpdates.request(ws(serial = "A/B C"))!!.url)
        assertNull(WalletPassUpdates.request(ws("http://passes.example.org/api")))
        assertNull(WalletPassUpdates.request(ws("ftp://passes.example.org")))
    }

    @Test fun throttle() {
        val now = Instant.ofEpochSecond(1_800_000_000)
        var p = TicketPass(title = "D-Ticket", validUntil = now.plus(Duration.ofDays(1)))
        assertFalse("no update address", WalletPassUpdates.isDue(p, now))
        p = p.copy(webService = ws())
        assertTrue("never checked", WalletPassUpdates.isDue(p, now))
        p = p.copy(webService = ws(lastChecked = now.minus(Duration.ofHours(5))))
        assertFalse(WalletPassUpdates.isDue(p, now))
        assertTrue("pull to refresh", WalletPassUpdates.isDue(p, now, manual = true))
        p = p.copy(webService = ws(lastChecked = now.minus(Duration.ofHours(6))))
        assertTrue(WalletPassUpdates.isDue(p, now))
        p = p.copy(webService = ws(lastChecked = now.minusSeconds(30)))
        assertFalse("at most once a minute by hand", WalletPassUpdates.isDue(p, now, manual = true))
        p = p.copy(webService = ws(lastChecked = now.plus(Duration.ofHours(1))))
        assertTrue("clock set back", WalletPassUpdates.isDue(p, now))
        p = p.copy(webService = ws(), archivedAt = now)
        assertFalse("archived by hand", WalletPassUpdates.isDue(p, now))
        p = p.copy(archivedAt = null, validUntil = now.minus(Duration.ofDays(10)))
        assertTrue("just expired: the renewal may be waiting", WalletPassUpdates.isDue(p, now))
        p = p.copy(validUntil = now.minus(Duration.ofDays(60)))
        assertFalse("ended long ago", WalletPassUpdates.isDue(p, now))
    }

    @Test fun answers() {
        assertTrue(WalletPassUpdates.answer(304, ByteArray(0), null) is WalletPassUpdates.Answer.Unchanged)
        val ok = WalletPassUpdates.answer(200, byteArrayOf(1), "L")
        assertTrue(ok is WalletPassUpdates.Answer.NewPass && ok.lastModified == "L")
        assertTrue(WalletPassUpdates.answer(200, ByteArray(0), null) is WalletPassUpdates.Answer.Failed)
        assertTrue(WalletPassUpdates.answer(401, byteArrayOf(1), null) is WalletPassUpdates.Answer.Failed)
        assertTrue(WalletPassUpdates.answer(302, byteArrayOf(1), null) is WalletPassUpdates.Answer.Failed)
    }

    @Test fun newerPassReplacesCodeAndValidityButKeepsTheUsersChoices() {
        val now = Instant.ofEpochSecond(1_800_000_000)
        val old = WalletPassImport.readJson(passJson()).pass.copy(title = "My D-Ticket", notes = "Mine", style = PassStyle("123456"), tripId = "trip")
        val newer = WalletPassImport.readJson(passJson(until = "2027-01-31T23:59:59+01:00", code = "JAN")).pass
        val m = WalletPassUpdates.merged(old, newer, "Thu, 01 Jan 2027 00:00:00 GMT", now)
        assertEquals(old.id, m.id)
        assertEquals("JAN", m.barcode?.message)
        assertEquals(newer.validUntil, m.validUntil)
        assertEquals("My D-Ticket", m.title)
        assertEquals("Mine", m.notes)
        assertEquals(old.style, m.style)
        assertEquals("trip", m.tripId)
        assertEquals("Thu, 01 Jan 2027 00:00:00 GMT", m.webService?.lastModified)
        assertEquals(now, m.webService?.lastChecked)
        assertEquals(now, m.webService?.lastUpdated)
    }

    @Test fun storeRecordsChecksWithoutEditingAndAppliesUpdates() {
        val dir = Files.createTempDirectory("passes").toFile()
        try {
            val store = PassStore(dir)
            val created = Instant.ofEpochSecond(1_700_000_000)
            val p = store.add(TicketPass(title = "D", createdAt = created, updatedAt = created, webService = ws()))
            val checked = ws(lastChecked = Instant.ofEpochSecond(1_800_000_000))
            store.setWebService(p.id, checked)
            assertEquals(checked, store.pass(p.id)?.webService)
            assertEquals("a check is not an edit", created, store.pass(p.id)?.updatedAt)
            val newer = WalletPassImport.readJson(passJson(code = "JAN")).pass
            store.applyWalletUpdate(p.id, newer, "L")
            assertEquals("JAN", store.pass(p.id)?.barcode?.message)
            assertEquals("L", PassStore(dir).pass(p.id)?.webService?.lastModified)
        } finally {
            dir.deleteRecursively()
        }
    }
}
