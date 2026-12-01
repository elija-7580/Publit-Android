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
@Serializable data class AccountProvider(val id: String, val name: String? = null)
@Serializable data class AccountOptions(val providers: List<AccountProvider> = emptyList(), val mail: Boolean? = null)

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
                                   val kind: String, val updatedAt: String? = null, val device: String? = null)
@Serializable data class SyncLeg(val mode: String, val line: String? = null, val color: String? = null, val operator: String? = null,
                                 val headsign: String? = null, val from: SyncPoint? = null, val to: SyncPoint? = null,
                                 val departure: String? = null, val arrival: String? = null)
@Serializable data class SyncRoute(val id: String, val name: String? = null, val from: SyncPoint, val to: SyncPoint,
                                   val departure: String? = null, val arrival: String? = null, val duration: Int? = null,
                                   val transfers: Int? = null, val legs: List<SyncLeg>? = null, val updatedAt: String? = null, val device: String? = null)
@Serializable data class SyncRemoval(val id: String, val at: String)
@Serializable data class SyncUpload(val places: List<SyncPlace>, val routes: List<SyncRoute>, val removed: List<SyncRemoval>)
@Serializable data class SyncState(val enabled: Boolean = false, val places: List<SyncPlace> = emptyList(), val routes: List<SyncRoute> = emptyList())
@Serializable data class SyncAnswer(val sync: SyncState)

/**
 * Saved places, connections and trips of this phone as the account keeps them (iOS `AccountSyncMapper`): stable ids
 * the service accepts, the time of the last real change per item, and what is gone since the last sync.
 */
object AccountSyncMapper {
    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    fun placeId(p: SavedPlace) = "place-" + sha1(p.id).take(20)
    fun connectionId(c: SavedConnection) = "conn-" + sha1(c.id).take(20)
    fun tripId(t: SavedTrip): String {
        val clean = t.id.filter { it.isLetterOrDigit() || it == '-' }
        return "trip-" + if (clean.isEmpty()) sha1(t.id).take(20) else clean.take(60)
    }

    fun place(p: SavedPlace, device: String) = SyncPlace(
        placeId(p), p.name, p.subtitle, p.lat, p.lon,
        when (p.role) { PlaceRole.HOME -> "home"; PlaceRole.WORK -> "work"; null -> if (p.isStop) "stop" else "place" }, device = device)

    fun connection(c: SavedConnection, device: String) = SyncRoute(
        connectionId(c), from = SyncPoint(c.fromName, lat = c.fromLat, lon = c.fromLon), to = SyncPoint(c.toName, lat = c.toLat, lon = c.toLon), device = device)

    fun trip(t: SavedTrip, device: String): SyncRoute {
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

    /** `previous`: id → "fingerprint@epochMillis" of the last sync. Returns the upload and the map to keep. */
    fun upload(places: List<SavedPlace>, connections: List<SavedConnection>, trips: List<SavedTrip>, device: String,
               previous: Map<String, String>, now: Instant = Instant.now()): Pair<SyncUpload, Map<String, String>> {
        val sent = LinkedHashMap<String, String>()
        fun stamp(id: String, print: String): Instant {
            val old = previous[id]
            if (old != null && old.startsWith("$print@")) old.substringAfter('@').toLongOrNull()?.let { return Instant.ofEpochMilli(it) }
            return now
        }
        val json = PublitAccount.json
        val outPlaces = places.map { place(it, device) }.map { p ->
            val print = sha1(json.encodeToString(SyncPlace.serializer(), p))
            val at = stamp(p.id, print)
            sent[p.id] = "$print@${at.toEpochMilli()}"
            p.copy(updatedAt = at.toString())
        }
        val outRoutes = (connections.map { connection(it, device) } + trips.map { trip(it, device) }).map { r ->
            val print = sha1(json.encodeToString(SyncRoute.serializer(), r))
            val at = stamp(r.id, print)
            sent[r.id] = "$print@${at.toEpochMilli()}"
            r.copy(updatedAt = at.toString())
        }
        val removed = previous.keys.filter { it !in sent }.sorted().map { SyncRemoval(it, now.toString()) }
        return SyncUpload(outPlaces.take(500), outRoutes.take(500), removed) to sent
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
        } finally {
            conn.disconnect()
        }
    }
}
