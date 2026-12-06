// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.AccountSyncMapper
import io.github.elija7580.publit.data.AccountTicketList
import io.github.elija7580.publit.data.CoverageAnswer
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.LiveTicketCode
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.PlaceRole
import io.github.elija7580.publit.data.PublitAccount
import io.github.elija7580.publit.data.SavedConnection
import io.github.elija7580.publit.data.SavedPlace
import io.github.elija7580.publit.data.SavedTrip
import io.github.elija7580.publit.data.SyncState
import io.github.elija7580.publit.data.TicketCoverage
import io.github.elija7580.publit.data.TicketPrice
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.time.Instant

/** Same cases as iOS PublitAccountTests: wire format of the ticket service, the live code, the sync mapping. */
class PublitAccountTest {
    private val t0 = Instant.ofEpochSecond(1_796_112_000) // 2026-12-01 08:00 UTC
    private fun time(m: Int) = t0.plusSeconds(m * 60L)
    private fun place(name: String) = Place(name = name, stopId = "at:$name", lat = 48.2, lon = 16.37)
    private fun leg(mode: String, line: String?, start: Int, end: Int, from: String, to: String) =
        Leg(mode = mode, from = place(from), to = place(to), duration = (end - start) * 60, startTime = time(start), endTime = time(end),
            scheduledStartTime = time(start), scheduledEndTime = time(end), routeShortName = line, agencyName = line?.let { "Wiener Linien" },
            tripId = line?.let { "$it-$start" })
    private fun itinerary(): Itinerary {
        val legs = listOf(leg("WALK", null, 0, 3, "Wohnung", "Praterstern"), leg("SUBWAY", "U1", 5, 17, "Praterstern", "Karlsplatz"))
        return Itinerary(id = "it", duration = 17 * 60, startTime = legs[0].startTime, endTime = legs[1].endTime, legs = legs)
    }

    @Test
    fun signInOpensTheWebsiteWithTheAppsBind() {
        val bind = "ab".repeat(32)
        assertEquals("https://tickets.publit.eu/?app=$bind&lang=de#/anmelden", PublitAccount.webSignInUrl(bind, language = "de"))
        assertEquals("https://tickets.publit.eu/?app=$bind&lang=en#/registrieren", PublitAccount.webSignInUrl(bind, register = true, language = "fr"))
    }

    @Test fun ticketFromTheServiceDecodesAndNamesItsPhoneKey() {
        val payload = LiveTicketCode.b64u("""{"id":"T1","dk":"abc_-"}""".toByteArray())
        val json = """
        {"tickets":[{"orderId":"OABC","secret":"s3cret","ticket":{"id":"T1","token":"PT1.$payload.sig","status":"valid","productId":"P1","version":1,
        "name":{"de":"Tageskarte","en":"Day pass"},"operatorId":"op","operator":"Seebus","validFrom":"2026-12-01T08:00:00.000Z","validUntil":"2026-12-01T22:59:59.999Z",
        "amount":990,"currency":"EUR","live":true,"od":null,"format":"publit","code":"PT1.$payload.sig","codeEncoding":"text","symbology":"qr",
        "description":{"de":"Gilt heute","en":"Valid today"}}}]}
        """
        val ticket = PublitAccount.json.decodeFromString(AccountTicketList.serializer(), json).tickets.first().ticket
        assertEquals("abc_-", ticket.deviceKey)
        assertEquals(990, ticket.amount)
        assertTrue(ticket.isCurrent(t0))
        assertFalse(ticket.isCurrent(t0.plusSeconds(86400)))
    }

    @Test fun liveCodeHasTheServicesShape() {
        val at = Instant.ofEpochSecond(1_796_112_345)
        assertEquals("PT1.a.b~1796112345", LiveTicketCode.signedPart("PT1.a.b", at))
        assertEquals("PT1.a.b~1796112345.-_8", LiveTicketCode.present("PT1.a.b", at, byteArrayOf(0xfb.toByte(), 0xff.toByte())))
        assertArrayEquals(byteArrayOf(0xfb.toByte(), 0xff.toByte()), LiveTicketCode.unb64u("-_8"))
    }

    /** The Keystore signs in DER; the service checks raw r‖s (64 bytes) against the raw x‖y key. */
    @Test fun derSignatureBecomesRawAndStillVerifies() {
        val gen = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        repeat(20) {
            val pair = gen.generateKeyPair()
            val text = "PT1.a.b~1796112345"
            val der = Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(text.toByteArray()); sign() }
            val raw = LiveTicketCode.rawFromDer(der)
            assertEquals(64, raw.size)
            val ok = Signature.getInstance("SHA256withECDSAinP1363Format").run { initVerify(pair.public); update(text.toByteArray()); verify(raw) }
            assertTrue(ok)
            val pub = pair.public as ECPublicKey
            assertEquals(64, LiveTicketCode.unb64u(LiveTicketCode.deviceKey(pub.w.affineX, pub.w.affineY))!!.size)
        }
    }

    @Test fun coverageAsksForEveryRideAndKeepsOneOfferPerTicket() {
        val body = PublitAccount.json.encodeToString(TicketCoverage.Request.serializer(), TicketCoverage.request(itinerary()))
        assertTrue(body.contains(""""offers":true"""))
        assertTrue(body.contains(""""routeShortName":"U1""""))
        assertTrue(body, body.contains(""""startTime":"2026-12-01T08:05:00"""))
        val answer = """
        {"journeys":[{"index":0,"coverage":{"legs":[{"index":0},{"index":1,"offer":{"productId":"P1","name":{"de":"Einzelfahrt","en":"Single"},"operator":"Wiener Linien","price":{"amount":240,"currency":"EUR"}}},
        {"index":2,"offer":{"productId":"P1","name":{"de":"Einzelfahrt","en":"Single"},"operator":"Wiener Linien","price":{"amount":240,"currency":"EUR"}}}],"extra":{"amount":240,"currency":"EUR"}}}]}
        """
        val (offers, total) = TicketCoverage.offers(PublitAccount.json.decodeFromString(CoverageAnswer.serializer(), answer))
        assertEquals(listOf("P1"), offers.map { it.productId })
        assertEquals(TicketPrice(240, "EUR"), total)
    }

    @Test fun syncSendsPlacesAndRoutesWithStableIdsAndDeletesWhatIsGone() {
        val home = SavedPlace(id = "addr:1", name = "Zuhause", subtitle = "Praterstraße 1", lat = 48.2167, lon = 16.3923, role = PlaceRole.HOME)
        val stop = SavedPlace(id = "at:Karlsplatz", name = "Karlsplatz", lat = 48.2006, lon = 16.3699, stopId = "at:Karlsplatz")
        val trip = SavedTrip(id = "8F1C-22AB", itinerary = itinerary(), fromName = "Wohnung", toName = "Karlsplatz", savedAt = t0)
        val connection = SavedConnection(home.name, home.lat, home.lon, stop.name, stop.lat, stop.lon)
        val t1 = t0.plusSeconds(60)
        val (first, sent1) = AccountSyncMapper.upload(listOf(home, stop), listOf(connection), listOf(trip), "Pixel", emptyMap(), t1)
        assertEquals(listOf("home", "stop"), first.places.map { it.kind })
        assertEquals(2, first.routes.size)
        assertEquals("trip-8F1C-22AB", first.routes.last().id)
        assertEquals("U1", first.routes.last().legs?.last()?.line)
        assertNull("a walk has no line", first.routes.last().legs?.first()?.line)
        for (id in first.places.map { it.id } + first.routes.map { it.id }) assertTrue(id, Regex("^[A-Za-z0-9._:-]+$").matches(id))
        assertTrue(first.removed.isEmpty())

        // Later: nothing changed keeps its time; the removed stop is reported as deleted.
        val t2 = t0.plusSeconds(3600)
        val (second, sent2) = AccountSyncMapper.upload(listOf(home), emptyList(), listOf(trip), "Pixel", sent1, t2)
        assertTrue("an unchanged item is not sent again", second.places.isEmpty())
        assertEquals(t1, AccountSyncMapper.stamp(sent2[AccountSyncMapper.placeId(home)]))
        assertEquals(setOf(AccountSyncMapper.placeId(stop), first.routes[0].id), second.removed.map { it.id }.toSet())
        // Renamed: newer.
        val (third, _) = AccountSyncMapper.upload(listOf(home.copy(name = "Daheim")), emptyList(), listOf(trip), "Pixel", sent2, t2.plusSeconds(5))
        assertEquals(t2.plusSeconds(5), Instant.parse(third.places.first().updatedAt))
    }

    @Test fun syncBringsWhatAnotherPhoneSavedAndFollowsItsChanges() {
        val home = SavedPlace(id = "addr:1", name = "Zuhause", subtitle = "Praterstraße 1", lat = 48.2167, lon = 16.3923, role = PlaceRole.HOME)
        val stop = SavedPlace(id = "at:Karlsplatz", name = "Karlsplatz", lat = 48.2006, lon = 16.3699, stopId = "at:Karlsplatz")
        val trip = SavedTrip(id = "8F1C-22AB", itinerary = itinerary(), fromName = "Wohnung", toName = "Karlsplatz", savedAt = t0)
        val connection = SavedConnection(home.name, home.lat, home.lon, stop.name, stop.lat, stop.lon)
        val t1 = t0.plusSeconds(60)
        val (a, sentA) = AccountSyncMapper.upload(listOf(home, stop), listOf(connection), listOf(trip), "iPhone", emptyMap(), t1)
        var server = SyncState(true, a.places, a.routes)

        // Another phone with nothing saved yet gets everything, and has nothing to send back.
        val b = AccountSyncMapper.download(server, emptyList(), emptyList(), emptyList(), emptyMap())
        assertTrue(b.changed)
        assertEquals("Zuhause", b.places.first { it.role == PlaceRole.HOME }.name)
        assertEquals("Karlsplatz", b.places.first { it.stopId == "at:Karlsplatz" }.name)
        assertEquals(1, b.connections.size)
        assertEquals("8F1C-22AB", b.trips.first().id)
        assertEquals("U1", b.trips.first().itinerary.legs.last().routeShortName)
        val (back, sentB) = AccountSyncMapper.upload(b.places, b.connections, b.trips, "Pixel", b.sent, t1.plusSeconds(30))
        assertTrue(back.toString(), back.places.isEmpty() && back.routes.isEmpty() && back.removed.isEmpty())

        // The first phone renames Home and deletes the stop: the other phone follows.
        val t2 = t1.plusSeconds(600)
        val (a2, _) = AccountSyncMapper.upload(listOf(home.copy(name = "Daheim")), listOf(connection), listOf(trip), "iPhone", sentA, t2)
        server = SyncState(true, a2.places, a.routes, a2.removed)
        val b2 = AccountSyncMapper.download(server, b.places, b.connections, b.trips, sentB)
        assertEquals(listOf("Daheim"), b2.places.map { it.name })
        assertEquals(PlaceRole.HOME, b2.places.first().role)

        // Deleted on this phone since the last sync: not brought back.
        val b3 = AccountSyncMapper.download(server, b2.places, b2.connections, emptyList(), b2.sent)
        assertTrue(b3.trips.isEmpty())
    }
}
