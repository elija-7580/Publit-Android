// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.L10n
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.Locale

/**
 * The Publit account (iOS `PublitAccount.swift`): the same one as on tickets.publit.eu. Optional; the app works the
 * same without it. Wire format of Publit-core's /v1/auth and /v1/account, the client, the sync mapping and the live
 * ticket code. No Android classes here, so it is unit-tested on the JVM.
 */
object PublitAccount {
    const val BASE = "https://tickets.publit.eu"
    const val WEB_ACCOUNT = "$BASE/#/konto"
    const val CALLBACK_SCHEME = "publit"

    /**
     * Where the app signs in: only the website's sign-in, which then hands a one-time code back to `publit://auth/oidc`
     * (POST /v1/auth/app/handoff in Publit-core). `bind` is the SHA-256 (hex) of a secret only the app keeps.
     */
    fun webSignInUrl(bind: String, register: Boolean = false, language: String = "en"): String =
        "$BASE/?app=$bind&lang=${if (language == "de") "de" else "en"}#/${if (register) "registrieren" else "anmelden"}"

    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true; encodeDefaults = true }
}

/** Dates as the service writes them (ISO 8601 with milliseconds). */
object IsoInstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("IsoInstant", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
}
typealias IsoInstant = @Serializable(with = IsoInstantSerializer::class) Instant

@Serializable data class AccountUser(val id: String, val email: String? = null, val name: String? = null, val emailVerified: Boolean? = null) {
    val shownName: String get() = name?.takeIf { it.isNotBlank() } ?: email.orEmpty()
}
@Serializable data class AccountIdentity(val provider: String, val email: String? = null)
@Serializable data class AccountSecurity(val password: Boolean = false, val identities: List<AccountIdentity>? = null)
@Serializable data class AccountSignIn(val token: String? = null, val user: AccountUser? = null, val mfa: Boolean? = null, val ticket: String? = null)
@Serializable data class AccountMe(val user: AccountUser, val security: AccountSecurity? = null)

/** Text the service sends in German and English; other languages show the English one. */
@Serializable data class TwoLanguages(val de: String? = null, val en: String? = null) {
    val text: String get() = (if (L10n.locale.language == "de") de else en) ?: en ?: de ?: ""
}

@Serializable data class AccountTicket(
    val id: String,
    val token: String,
    val status: String,
    val productId: String,
    val name: TwoLanguages,
    val operator: String,
    val validFrom: IsoInstant,
    val validUntil: IsoInstant,
    val amount: Int? = null,
    val currency: String? = null,
    /** The code has to be shown live by the phone it is bound to (no screenshots). */
    val live: Boolean? = null,
    val code: String? = null,
    val format: String? = null,
    val symbology: String? = null,
    val description: TwoLanguages? = null,
) {
    val isRevoked get() = status == "revoked"
    fun isCurrent(now: Instant = Instant.now()) = !isRevoked && !validUntil.isBefore(now)
    /** The phone key named inside the signed ticket (`dk`), when it is bound to one. */
    val deviceKey: String? get() = LiveTicketCode.deviceKey(token)
}

@Serializable data class AccountTicketEntry(val orderId: String, val secret: String, val ticket: AccountTicket)
@Serializable data class AccountTicketList(val tickets: List<AccountTicketEntry> = emptyList())

// ---- buying ----

@Serializable data class TicketPrice(val amount: Int, val currency: String)
@Serializable data class OfferStop(val id: String? = null, val name: String? = null)
@Serializable data class OfferBetween(val from: OfferStop, val to: OfferStop)
@Serializable data class TicketOffer(val productId: String, val name: TwoLanguages, val operator: String, val price: TicketPrice, val od: OfferBetween? = null) {
    val key: String get() = productId + (od?.let { "${it.from.id ?: it.from.name}>${it.to.id ?: it.to.name}" } ?: "")
}
@Serializable data class CoverLeg(val index: Int, val offer: TicketOffer? = null)
@Serializable data class JourneyCoverage(val legs: List<CoverLeg> = emptyList(), val extra: TicketPrice? = null)
@Serializable data class CoveredJourney(val index: Int, val coverage: JourneyCoverage? = null)
@Serializable data class CoverageAnswer(val journeys: List<CoveredJourney> = emptyList())

@Serializable data class ProductTime(val type: String? = null)
@Serializable data class ProductGroup(val max: Int? = null)
@Serializable data class ProductValidity(val time: ProductTime? = null, val group: ProductGroup? = null)
@Serializable data class TicketProduct(
    val id: String, val name: TwoLanguages, val price: TicketPrice, val start: String? = null,
    val needs: List<String> = emptyList(), val validity: ProductValidity? = null, val description: TwoLanguages? = null,
) {
    val needsHolder get() = "holder" in needs
    val needsRoute get() = "od" in needs
    val isGroup get() = validity?.group != null
    val wholeDays get() = validity?.time?.type == "calendar"
}
@Serializable data class ProductAnswer(val product: TicketProduct)

@Serializable data class OrderHolder(val name: String, val birthYear: Int)
@OptIn(ExperimentalSerializationApi::class)
@Serializable data class OrderRequest(
    val productId: String, val travellers: Int, val start: String? = null, val od: OfferBetween? = null,
    val holder: OrderHolder? = null, val deviceKey: String? = null, val locale: String, @EncodeDefault val app: Boolean = true,
)
@Serializable data class OrderInfo(val id: String, val secret: String, val amount: Int, val currency: String)
@Serializable data class PaymentInfo(val kind: String, val url: String? = null)
@Serializable data class OrderAnswer(val order: OrderInfo, val payment: PaymentInfo)
@Serializable data class PaidAnswer(val ticket: AccountTicket)

// ---- sync of saved places and routes ----

@Serializable data class SyncPoint(val name: String? = null, val address: String? = null, val stopId: String? = null, val lat: Double? = null, val lon: Double? = null)
@Serializable data class SyncPlace(val id: String, val name: String, val address: String? = null, val lat: Double, val lon: Double,
                                   val stopId: String? = null, val kind: String, val updatedAt: String? = null, val device: String? = null)
@Serializable data class SyncLeg(val mode: String, val line: String? = null, val color: String? = null, val operator: String? = null,
                                 val headsign: String? = null, val from: SyncPoint? = null, val to: SyncPoint? = null,
                                 val departure: String? = null, val arrival: String? = null)
@Serializable data class SyncRoute(val id: String, val name: String? = null, val from: SyncPoint, val to: SyncPoint,
                                   val departure: String? = null, val arrival: String? = null, val duration: Int? = null,
                                   val transfers: Int? = null, val legs: List<SyncLeg>? = null, val updatedAt: String? = null, val device: String? = null)
@Serializable data class SyncRemoval(val id: String, val at: String)
@Serializable data class SyncUpload(val places: List<SyncPlace>, val routes: List<SyncRoute>, val removed: List<SyncRemoval>)
@Serializable data class SyncState(val enabled: Boolean = false, val places: List<SyncPlace> = emptyList(), val routes: List<SyncRoute> = emptyList(),
                                   val removed: List<SyncRemoval> = emptyList())
@Serializable data class SyncAnswer(val sync: SyncState)

/**
 * Saved places, connections and trips as the account keeps them, in both directions (iOS `AccountSyncMapper`).
 * Ids come from what an item is (a stop, or a place rounded to about 10 m, plus Home or Work), the same on iPhone and
 * Android. `sent` remembers per id "fingerprint@epochMillis": unchanged items are not sent again, and an edit from
 * another phone wins only when it is newer.
 */
object AccountSyncMapper {
    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    fun coordKey(lat: Double, lon: Double) = String.format(Locale.US, "%.4f,%.4f", lat, lon)
    private fun roleName(r: PlaceRole?) = when (r) { PlaceRole.HOME -> "home"; PlaceRole.WORK -> "work"; null -> "" }
    fun placeId(p: SavedPlace) = "place-" + sha1(roleName(p.role) + "|" + (p.stopId ?: coordKey(p.lat, p.lon))).take(20)
    fun connectionId(c: SavedConnection) = "conn-" + sha1(coordKey(c.fromLat, c.fromLon) + ">" + coordKey(c.toLat, c.toLon)).take(20)
    fun tripId(t: SavedTrip): String {
        val clean = t.id.filter { it.isLetterOrDigit() || it == '-' }
        return "trip-" + if (clean.isEmpty()) sha1(t.id).take(20) else clean.take(60)
    }

    fun place(p: SavedPlace, device: String?) = SyncPlace(
        placeId(p), p.name, p.subtitle, p.lat, p.lon, p.stopId,
        when (p.role) { PlaceRole.HOME -> "home"; PlaceRole.WORK -> "work"; null -> if (p.isStop) "stop" else "place" }, device = device)

    fun connection(c: SavedConnection, device: String?) = SyncRoute(
        connectionId(c), from = SyncPoint(c.fromName, lat = c.fromLat, lon = c.fromLon), to = SyncPoint(c.toName, lat = c.toLat, lon = c.toLon), device = device)

    fun trip(t: SavedTrip, device: String?): SyncRoute {
        val it = t.itinerary
        val first = it.legs.firstOrNull()?.from
        val last = it.legs.lastOrNull()?.to
        return SyncRoute(
            tripId(t),
            from = SyncPoint(t.fromName, stopId = first?.stopId, lat = first?.lat, lon = first?.lon),
            to = SyncPoint(t.toName, stopId = last?.stopId, lat = last?.lat, lon = last?.lon),
            departure = it.startTime.toString(), arrival = it.endTime.toString(), duration = it.duration, transfers = it.transfers,
            legs = it.legs.take(30).map { l ->
                SyncLeg(l.mode, if (l.isTransit) l.routeShortName ?: l.displayName else null, l.routeColor, l.agencyName, l.headsign,
                    SyncPoint(l.from.name, stopId = l.from.stopId, lat = l.from.lat, lon = l.from.lon),
                    SyncPoint(l.to.name, stopId = l.to.stopId, lat = l.to.lat, lon = l.to.lon),
                    l.startTime.toString(), l.endTime.toString())
            }, device = device)
    }

    // Fingerprints leave out the device and the time, so an item reads the same from every phone.
    // Times are compared as instants (iPhone and server write them with milliseconds, Android without).
    private fun norm(s: String?) = s?.let { runCatching { Instant.parse(it).toEpochMilli().toString() }.getOrDefault(it) }
    fun print(p: SyncPlace) = sha1(PublitAccount.json.encodeToString(SyncPlace.serializer(), p.copy(device = null, updatedAt = null)))
    fun print(r: SyncRoute) = sha1(PublitAccount.json.encodeToString(SyncRoute.serializer(), r.copy(
        device = null, updatedAt = null, departure = norm(r.departure), arrival = norm(r.arrival),
        legs = r.legs?.map { it.copy(departure = norm(it.departure), arrival = norm(it.arrival), color = it.color?.removePrefix("#")) })))
    fun stamp(entry: String?): Instant? = entry?.substringAfterLast('@')?.toLongOrNull()?.let(Instant::ofEpochMilli)
    private fun entry(print: String, at: Instant) = "$print@${at.toEpochMilli()}"
    private fun time(s: String?) = s?.let { runCatching { Instant.parse(it) }.getOrNull() }

    /** What this phone sends: only items that are new or changed since `previous`, and what is gone since then. */
    fun upload(places: List<SavedPlace>, connections: List<SavedConnection>, trips: List<SavedTrip>, device: String,
               previous: Map<String, String>, now: Instant = Instant.now()): Pair<SyncUpload, Map<String, String>> {
        val sent = LinkedHashMap<String, String>()
        fun at(id: String, fp: String): Instant {
            val old = previous[id]
            if (old != null && old.startsWith("$fp@")) stamp(old)?.let { return it }
            return now
        }
        val outPlaces = ArrayList<SyncPlace>()
        for (p in places) {
            val item = place(p, device)
            if (item.id in sent) continue // the same place saved twice is one entry
            val fp = print(item)
            val stampAt = at(item.id, fp)
            sent[item.id] = entry(fp, stampAt)
            if (previous[item.id] != sent[item.id]) outPlaces += item.copy(updatedAt = stampAt.toString())
        }
        val outRoutes = ArrayList<SyncRoute>()
        for (item in connections.map { connection(it, device) } + trips.map { trip(it, device) }) {
            if (item.id in sent) continue
            val fp = print(item)
            val stampAt = at(item.id, fp)
            sent[item.id] = entry(fp, stampAt)
            if (previous[item.id] != sent[item.id]) outRoutes += item.copy(updatedAt = stampAt.toString())
        }
        val removed = previous.keys.filter { it !in sent }.sorted().map { SyncRemoval(it, now.toString()) }
        return SyncUpload(outPlaces.take(500), outRoutes.take(500), removed) to sent
    }

    data class Download(val places: List<SavedPlace>, val connections: List<SavedConnection>, val trips: List<SavedTrip>,
                        val sent: Map<String, String>, val changed: Boolean)

    /**
     * What another phone (or the website) changed since the last sync, applied to this phone's lists: new items come in,
     * newer edits replace older ones, and what was deleted there goes here too. An item deleted on this phone since the
     * last sync is not brought back; that deletion goes with the next upload.
     */
    fun download(remote: SyncState, places: List<SavedPlace>, connections: List<SavedConnection>, trips: List<SavedTrip>,
                 previous: Map<String, String>): Download {
        val sent = LinkedHashMap(previous)
        var changed = false
        val gone = HashMap<String, Instant>()
        for (r in remote.removed) time(r.at)?.let { at -> gone[r.id] = maxOf(at, gone[r.id] ?: at) }
        fun deletedThere(id: String): Boolean {
            val at = gone[id] ?: return false
            val mine = stamp(previous[id]) ?: return false
            return !at.isBefore(mine)
        }
        fun newerThere(id: String, whenThere: Instant?): Boolean {
            val mine = stamp(previous[id]) ?: return false
            return whenThere != null && whenThere.isAfter(mine)
        }

        // Places
        val outPlaces = ArrayList<SavedPlace>()
        val remotePlaces = remote.places.associateBy { it.id }
        for (p in places) {
            val id = placeId(p)
            val r = remotePlaces[id]
            if (r != null) {
                val at = time(r.updatedAt)
                if (newerThere(id, at) && print(r) != print(place(p, null))) {
                    val q = p.copy(name = r.name, subtitle = r.address)
                    outPlaces += q
                    sent[id] = entry(print(place(q, null)), at!!)
                    changed = true
                    continue
                }
            } else if (deletedThere(id)) {
                sent.remove(id); changed = true; continue
            }
            outPlaces += p
        }
        val localPlaceIds = outPlaces.map(::placeId).toSet()
        for (r in remote.places) {
            if (r.id in localPlaceIds || previous.containsKey(r.id)) continue
            val role = when (r.kind) { "home" -> PlaceRole.HOME; "work" -> PlaceRole.WORK; else -> null }
            if (role != null) {
                val i = outPlaces.indexOfFirst { it.role == role }
                if (i >= 0) {
                    // Home or Work set on two phones: the later one counts.
                    val there = time(r.updatedAt) ?: continue
                    val mine = stamp(previous[placeId(outPlaces[i])]) ?: continue
                    if (!there.isAfter(mine)) continue
                    outPlaces[i] = outPlaces[i].copy(role = null)
                }
            }
            var q = SavedPlace(id = r.stopId ?: "sync:${r.id}", name = r.name, subtitle = r.address, lat = r.lat, lon = r.lon, stopId = r.stopId, role = role)
            if (outPlaces.any { it.id == q.id }) q = q.copy(id = "sync:${r.id}")
            if (placeId(q) != r.id) continue
            outPlaces += q
            sent[r.id] = entry(print(place(q, null)), time(r.updatedAt) ?: Instant.now())
            changed = true
        }

        // Connections and trips
        val remoteRoutes = remote.routes.associateBy { it.id }
        val outConnections = ArrayList<SavedConnection>()
        for (c in connections) {
            val id = connectionId(c)
            val r = remoteRoutes[id]
            if (r != null) {
                val at = time(r.updatedAt)
                val q = connectionFrom(r)
                if (newerThere(id, at) && q != null && print(r) != print(connection(c, null))) {
                    outConnections += q
                    sent[id] = entry(print(connection(q, null)), at!!)
                    changed = true
                    continue
                }
            } else if (deletedThere(id)) {
                sent.remove(id); changed = true; continue
            }
            outConnections += c
        }
        val outTrips = ArrayList<SavedTrip>()
        for (t in trips) {
            val id = tripId(t)
            if (remoteRoutes[id] == null && deletedThere(id)) { sent.remove(id); changed = true; continue }
            outTrips += t
        }
        val localRouteIds = (outConnections.map(::connectionId) + outTrips.map(::tripId)).toSet()
        for (r in remote.routes) {
            if (r.id in localRouteIds || previous.containsKey(r.id)) continue
            if (r.id.startsWith("conn-")) {
                val c = connectionFrom(r) ?: continue
                if (connectionId(c) != r.id) continue
                outConnections += c
                sent[r.id] = entry(print(connection(c, null)), time(r.updatedAt) ?: Instant.now())
                changed = true
            } else if (r.id.startsWith("trip-")) {
                val t = tripFrom(r) ?: continue
                if (tripId(t) != r.id) continue
                outTrips += t
                sent[r.id] = entry(print(trip(t, null)), time(r.updatedAt) ?: Instant.now())
                changed = true
            }
        }
        return Download(outPlaces, outConnections, outTrips, sent, changed)
    }

    fun connectionFrom(r: SyncRoute): SavedConnection? {
        val fLat = r.from.lat ?: return null; val fLon = r.from.lon ?: return null
        val tLat = r.to.lat ?: return null; val tLon = r.to.lon ?: return null
        return SavedConnection(r.from.name ?: coordKey(fLat, fLon), fLat, fLon, r.to.name ?: coordKey(tLat, tLon), tLat, tLon)
    }

    /** A trip saved on another phone, rebuilt from its rides and walks (no map line; the trip screen fetches live data). */
    fun tripFrom(r: SyncRoute): SavedTrip? {
        val legs = r.legs?.takeIf { it.isNotEmpty() } ?: return null
        val built = legs.map { l ->
            val dep = time(l.departure) ?: return null
            val arr = time(l.arrival) ?: return null
            val from = l.from ?: return null
            val to = l.to ?: return null
            Leg(mode = l.mode,
                from = Place(name = from.name.orEmpty(), stopId = from.stopId, lat = from.lat ?: return null, lon = from.lon ?: return null),
                to = Place(name = to.name.orEmpty(), stopId = to.stopId, lat = to.lat ?: return null, lon = to.lon ?: return null),
                duration = java.time.Duration.between(dep, arr).seconds.toInt().coerceAtLeast(0), startTime = dep, endTime = arr,
                scheduledStartTime = dep, scheduledEndTime = arr, headsign = l.headsign, routeColor = l.color?.removePrefix("#"),
                routeShortName = l.line, agencyName = l.operator)
        }
        val start = time(r.departure) ?: built.first().startTime
        val end = time(r.arrival) ?: built.last().endTime
        val itinerary = Itinerary(id = r.id, duration = r.duration ?: java.time.Duration.between(start, end).seconds.toInt(),
            startTime = start, endTime = end, transfers = r.transfers ?: (built.count { it.isTransit } - 1).coerceAtLeast(0), legs = built)
        return SavedTrip(id = r.id.removePrefix("trip-"), itinerary = itinerary, fromName = r.from.name.orEmpty(), toName = r.to.name.orEmpty(),
            savedAt = time(r.updatedAt) ?: Instant.now())
    }
}

/**
 * A Publit ticket is `PT1.<payload>.<signature>`. Bound to a phone, the phone shows it with a fresh proof:
 * `<ticket>~<seconds>.<signature by the phone's key>`, renewed every few seconds, so a screenshot stops working.
 */
object LiveTicketCode {
    private val url = Base64.getUrlEncoder().withoutPadding()
    fun b64u(bytes: ByteArray): String = url.encodeToString(bytes)
    fun unb64u(text: String): ByteArray? = runCatching { Base64.getUrlDecoder().decode(text) }.getOrNull()

    fun deviceKey(token: String): String? {
        val parts = token.substringBefore('~').split('.')
        if (parts.size != 3 || parts[0] != "PT1") return null
        val payload = unb64u(parts[1]) ?: return null
        return runCatching { (PublitAccount.json.parseToJsonElement(String(payload)) as JsonObject)["dk"]?.jsonPrimitive?.content }.getOrNull()
    }

    fun signedPart(token: String, at: Instant) = "$token~${at.epochSecond}"
    fun present(token: String, at: Instant, rawSignature: ByteArray) = "${signedPart(token, at)}.${b64u(rawSignature)}"

    /** The phone's public key as the ticket carries it: the raw point x‖y. */
    fun deviceKey(x: BigInteger, y: BigInteger): String = b64u(fixed(x) + fixed(y))

    /** Android's ECDSA signature (DER) as the raw r‖s that WebCrypto and the checking devices expect. */
    fun rawFromDer(der: ByteArray): ByteArray {
        var i = 2
        if (der[1].toInt() and 0x80 != 0) i += der[1].toInt() and 0x7f
        fun integer(): BigInteger {
            require(der[i].toInt() == 0x02)
            val length = der[i + 1].toInt() and 0xff
            val value = BigInteger(1, der.copyOfRange(i + 2, i + 2 + length))
            i += 2 + length
            return value
        }
        val r = integer()
        val s = integer()
        return fixed(r) + fixed(s)
    }

    private fun fixed(n: BigInteger): ByteArray {
        val b = n.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else it }
        return ByteArray(32 - b.size) + b
    }
}

/** Which rides of a route Publit has a ticket for (POST /v1/coverage). */
object TicketCoverage {
    @Serializable data class Stop(val name: String, val lat: Double, val lon: Double, val stopId: String? = null)
    @Serializable data class CLeg(val mode: String, val startTime: String, val endTime: String, val from: Stop, val to: Stop,
                                  val intermediateStops: List<Stop>? = null, val agencyName: String? = null, val routeShortName: String? = null)
    @Serializable data class Journey(val legs: List<CLeg>)
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable data class Request(val journeys: List<Journey>, @EncodeDefault val offers: Boolean = true)

    private fun stop(p: Place) = Stop(p.name, p.lat, p.lon, p.stopId)

    fun request(itinerary: Itinerary) = Request(listOf(Journey(itinerary.legs.take(16).map { l ->
        CLeg(l.mode, l.startTime.toString(), l.endTime.toString(), stop(l.from), stop(l.to), l.intermediateStops?.map(::stop), l.agencyName, l.routeShortName)
    })))

    /** One offer per ticket, and the total when every ride is covered. */
    fun offers(answer: CoverageAnswer): Pair<List<TicketOffer>, TicketPrice?> {
        val coverage = answer.journeys.firstOrNull()?.coverage ?: return emptyList<TicketOffer>() to null
        val seen = HashSet<String>()
        return coverage.legs.mapNotNull { it.offer }.filter { seen.add(it.key) } to coverage.extra
    }
}

class AccountException(val code: String, val status: Int = 0, val serverMessage: String? = null) : IOException(code) {
    override val message: String
        get() = when (code) {
            "wrong_login" -> L10n.t("The e-mail address or the password is not right.")
            "exists" -> L10n.t("There is already an account with this e-mail address. Please sign in.")
            "weak_password", "invalid" -> L10n.t("Please check your entry.") + (serverMessage?.let { " ($it)" } ?: "")
            "wrong_code" -> L10n.t("This code is not right.")
            "locked", "too_many_attempts" -> L10n.t("Too many attempts. Please wait a moment and try again.")
            "sign_in_first" -> L10n.t("Please sign in with your password first and connect this sign-in on the website.")
            "cancelled" -> L10n.t("Sign-in was cancelled.")
            "payment_cancelled" -> L10n.t("The payment was cancelled. You were not charged.")
            "payment_pending" -> L10n.t("The payment has not arrived yet.")
            "no_payment" -> L10n.t("Tickets cannot be bought right now. Please try again later.")
            "unauthorized" -> L10n.t("Please sign in again.")
            "offline" -> L10n.t("No connection to the Publit account. Please try again later.")
            else -> serverMessage ?: L10n.t("Something went wrong. Please try again later.")
        }
}

/** Blocking calls (run them on Dispatchers.IO). */
class AccountClient(private val base: String = PublitAccount.BASE) {
    val json = PublitAccount.json

    fun <T> get(path: String, out: KSerializer<T>, token: String? = null): T = send("GET", path, null, token, out)
    fun <B, T> post(path: String, body: B, bodySer: KSerializer<B>, out: KSerializer<T>, token: String? = null): T =
        send("POST", path, json.encodeToString(bodySer, body), token, out)
    fun <T> post(path: String, rawBody: String, out: KSerializer<T>, token: String? = null): T = send("POST", path, rawBody, token, out)

    private fun <T> send(method: String, path: String, body: String?, token: String?, out: KSerializer<T>): T {
        val conn = try { URL(base + path).openConnection() as HttpURLConnection } catch (e: Exception) { throw AccountException("offline") }
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept-Language", Locale.getDefault().language)
            token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) { conn.doOutput = true; conn.outputStream.use { it.write(body.toByteArray()) } }
            val status = conn.responseCode
            val text = (if (status in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val err = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull()
                throw AccountException(err?.get("error")?.jsonPrimitive?.content ?: "http", status, err?.get("message")?.jsonPrimitive?.content)
            }
            return json.decodeFromString(out, text)
        } catch (e: AccountException) {
            throw e
        } catch (e: IOException) {
            throw AccountException("offline")
        } catch (e: IllegalArgumentException) {
            // Not the expected JSON (captive portal, proxy page): SerializationException is an IllegalArgumentException,
            // and refresh() / syncNow() in AccountStore's scope only catch AccountException.
            throw AccountException("http")
        } finally {
            conn.disconnect()
        }
    }
}
