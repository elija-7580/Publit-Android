// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.elija7580.publit.core.L10n
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The signed-in Publit account on this phone (iOS `AccountStore`). The session token is kept encrypted with a key
 * in the Android Keystore, so a backup restored on another phone is simply signed out. The phone's ticket key lives
 * in the Keystore too and never leaves it. Without an account nothing here does anything.
 */
object AccountStore {
    data class State(
        val signedIn: Boolean = false,
        val user: AccountUser? = null,
        val security: AccountSecurity? = null,
        val tickets: List<AccountTicketEntry> = emptyList(),
        val providers: List<AccountProvider> = emptyList(),
        val syncOn: Boolean = false,
        val lastSync: Instant? = null,
        val syncProblem: String? = null,
        val loadingTickets: Boolean = false,
    ) {
        fun current(now: Instant = Instant.now()) = tickets.filter { it.ticket.isCurrent(now) }
        fun past(now: Instant = Instant.now()) = tickets.filter { !it.ticket.isCurrent(now) }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    val client = AccountClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val json = PublitAccount.json
    private lateinit var prefs: SharedPreferences
    private lateinit var ticketFile: File
    private var token: String? = null
    private var favorites: FavoritesStore? = null
    private var trips: TripStore? = null
    private var pendingSync: Job? = null

    private const val TOKEN_KEY = "session"
    private const val USER_KEY = "user"
    private const val SYNC_KEY = "sync"
    private const val SENT_KEY = "syncSent"
    private const val LAST_SYNC_KEY = "lastSync"

    /** At launch: the stores whose saved items are synced when the person switched it on. */
    fun init(context: Context, favorites: FavoritesStore, trips: TripStore) {
        prefs = context.getSharedPreferences("publit-account", Context.MODE_PRIVATE)
        ticketFile = File(context.filesDir, "account-tickets.json")
        this.favorites = favorites
        this.trips = trips
        token = prefs.getString(TOKEN_KEY, null)?.let { SessionCipher.open(it) }
        if (token == null) prefs.edit().remove(TOKEN_KEY).apply()
        _state.value = State(
            signedIn = token != null,
            user = if (token != null) prefs.getString(USER_KEY, null)?.let { runCatching { json.decodeFromString(AccountUser.serializer(), it) }.getOrNull() } else null,
            tickets = if (token != null) loadTickets() else emptyList(),
            syncOn = token != null && prefs.getBoolean(SYNC_KEY, false),
            lastSync = prefs.getLong(LAST_SYNC_KEY, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        )
        if (token != null) scope.launch {
            refresh()
            if (_state.value.syncOn) syncNow()
        }
    }

    val isSignedIn get() = token != null

    // Signing in

    suspend fun loadOptions() {
        runCatching { background { client.get("/v1/auth/options", AccountOptions.serializer()) } }.getOrNull()?.let { o -> _state.update { it.copy(providers = o.providers) } }
    }

    @Serializable private data class Login(val kind: String = "passenger", val email: String, val password: String)
    @Serializable private data class Register(val kind: String = "passenger", val email: String, val password: String, val name: String? = null, val locale: String)
    @Serializable private data class Mfa(val ticket: String, val code: String)
    @Serializable private data class Forgot(val kind: String = "passenger", val email: String, val locale: String)
    @Serializable private data class OidcStart(val kind: String = "passenger", val bind: String, val app: Boolean = true)
    @Serializable private data class OidcStarted(val url: String)
    @Serializable private data class Exchange(val code: String, val secret: String)
    @Serializable private data class DeleteBody(val password: String? = null)
    @Serializable private data class MoveBody(val deviceKey: String)
    @Serializable private data class PayBody(val secret: String)

    /** E-mail and password. Returns the two-factor ticket when a code is needed. */
    suspend fun signIn(email: String, password: String): String? =
        enter(background { client.post("/v1/auth/login", Login(email = email.trim(), password = password), Login.serializer(), AccountSignIn.serializer()) })

    suspend fun register(email: String, password: String, name: String): String? =
        enter(background { client.post("/v1/auth/register", Register(email = email.trim(), password = password, name = name.trim().ifEmpty { null }, locale = language), Register.serializer(), AccountSignIn.serializer()) })

    suspend fun finishTwoFactor(ticket: String, code: String) {
        enter(background { client.post("/v1/auth/mfa", Mfa(ticket, code.filterNot { it.isWhitespace() }), Mfa.serializer(), AccountSignIn.serializer()) })
    }

    suspend fun forgotPassword(email: String) {
        background { client.post("/v1/auth/forgot", Forgot(email = email.trim(), locale = language), Forgot.serializer(), JsonObject.serializer()) }
    }

    /**
     * Google or Apple: the provider's page opens in the browser and comes back on `publit://auth/oidc`.
     * Only this app knows the secret behind `bind`, so a code that leaks elsewhere is of no use.
     */
    suspend fun signIn(context: Context, provider: String): String? {
        val secret = randomSecret()
        val bind = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray()).joinToString("") { "%02x".format(it) }
        val started = background { client.post("/v1/auth/oidc/$provider/start", OidcStart(bind = bind), OidcStart.serializer(), OidcStarted.serializer()) }
        val back = openInBrowser(context, started.url) ?: throw AccountException("cancelled")
        back.getQueryParameter("error")?.let { throw AccountException(it) }
        val code = back.getQueryParameter("code") ?: throw AccountException("cancelled")
        return enter(background { client.post("/v1/auth/oidc/exchange", Exchange(code, secret), Exchange.serializer(), AccountSignIn.serializer()) })
    }

    private suspend fun enter(answer: AccountSignIn): String? {
        if (answer.mfa == true && answer.ticket != null) return answer.ticket
        val newToken = answer.token ?: throw AccountException("http")
        token = newToken
        prefs.edit().putString(TOKEN_KEY, SessionCipher.seal(newToken)).apply()
        setUser(answer.user)
        _state.update { it.copy(signedIn = true) }
        refresh()
        if (_state.value.syncOn) syncNow()
        return null
    }

    suspend fun signOut() {
        token?.let { t -> runCatching { background { client.post("/v1/auth/logout", "{}", JsonObject.serializer(), t) } } }
        forget()
    }

    /** Deletes the account and everything in it on the server (tickets stay valid on the phone they are on). */
    suspend fun deleteAccount(password: String?) {
        background { client.post("/v1/auth/delete", DeleteBody(password?.ifEmpty { null }), DeleteBody.serializer(), JsonObject.serializer(), token) }
        forget()
    }

    private fun forget() {
        token = null
        pendingSync?.cancel()
        prefs.edit().remove(TOKEN_KEY).remove(USER_KEY).putBoolean(SYNC_KEY, false).remove(SENT_KEY).remove(LAST_SYNC_KEY).apply()
        ticketFile.delete()
        _state.update { State(providers = it.providers) }
    }

    private fun setUser(user: AccountUser?) {
        _state.update { it.copy(user = user) }
        if (user != null) prefs.edit().putString(USER_KEY, json.encodeToString(AccountUser.serializer(), user)).apply()
        else prefs.edit().remove(USER_KEY).apply()
    }

    /** Who is signed in and their tickets, again from the server. A session that ended signs out. */
    suspend fun refresh() {
        val t = token ?: return
        try {
            val me = background { client.get("/v1/auth/me", AccountMe.serializer(), t) }
            setUser(me.user)
            _state.update { it.copy(security = me.security) }
            refreshTickets()
        } catch (e: AccountException) {
            if (e.status == 401) forget()
        }
    }

    suspend fun refreshTickets() {
        val t = token ?: return
        _state.update { it.copy(loadingTickets = true) }
        val list = runCatching { background { client.get("/v1/account/tickets", AccountTicketList.serializer(), t) } }.getOrNull()
        _state.update { s ->
            if (list == null) s.copy(loadingTickets = false)
            else s.copy(loadingTickets = false, tickets = list.tickets.sortedByDescending { it.ticket.validFrom })
        }
        if (list != null) saveTickets(_state.value.tickets)
    }

    private val ticketsSer = ListSerializer(AccountTicketEntry.serializer())
    private fun loadTickets() = runCatching { json.decodeFromString(ticketsSer, ticketFile.readText()) }.getOrDefault(emptyList())
    private fun saveTickets(list: List<AccountTicketEntry>) {
        scope.launch(Dispatchers.IO) { runCatching { ticketFile.writeText(json.encodeToString(ticketsSer, list)) } }
    }

    // The phone's ticket key and the live code

    /** The key this phone shows tickets with (Android Keystore). */
    val deviceKey: String? get() = DeviceTicketKey.publicKey()

    fun isOnThisPhone(ticket: AccountTicket): Boolean {
        if (ticket.live != true) return false
        val mine = deviceKey ?: return false
        return ticket.deviceKey == mine
    }

    /** What the checking device reads now: the live code from this phone, else the ticket's own code. */
    fun code(ticket: AccountTicket, at: Instant = Instant.now()): String? {
        if (ticket.live == true) {
            if (!isOnThisPhone(ticket)) return null
            val signature = DeviceTicketKey.sign(LiveTicketCode.signedPart(ticket.token, at)) ?: return null
            return LiveTicketCode.present(ticket.token, at, signature)
        }
        return ticket.code ?: ticket.token
    }

    /** Brings a ticket that lives on another phone (or in the browser) to this one; the old copy stops counting. */
    suspend fun moveHere(ticket: AccountTicket) {
        val key = withContext(Dispatchers.IO) { deviceKey } ?: throw AccountException("http")
        background { client.post("/v1/account/tickets/${ticket.id}/move", MoveBody(key), MoveBody.serializer(), JsonObject.serializer(), token) }
        refreshTickets()
    }

    // Buying from the route planner

    /** The tickets Publit sells for this route (nothing when the service has none or cannot be reached). */
    suspend fun offers(itinerary: Itinerary): Pair<List<TicketOffer>, TicketPrice?> {
        val answer = runCatching {
            background { client.post("/v1/coverage", TicketCoverage.request(itinerary), TicketCoverage.Request.serializer(), CoverageAnswer.serializer()) }
        }.getOrNull() ?: return emptyList<TicketOffer>() to null
        return TicketCoverage.offers(answer)
    }

    suspend fun product(id: String): TicketProduct = background { client.get("/v1/products/${Uri.encode(id)}", ProductAnswer.serializer()) }.product

    /** Orders, pays on Stripe's page in the browser, and fetches the ticket into the account. */
    suspend fun buy(context: Context, request: OrderRequest): AccountTicket {
        val answer = background { client.post("/v1/orders", request, OrderRequest.serializer(), OrderAnswer.serializer(), token) }
        if (answer.payment.kind == "stripe") {
            // Only ever Stripe's own payment page, whatever the answer says.
            val url = answer.payment.url?.let(Uri::parse)
            if (url == null || url.scheme != "https" || url.host != "checkout.stripe.com") throw AccountException("no_payment")
            val back = openInBrowser(context, url.toString()) ?: throw AccountException("payment_cancelled")
            if (back.getQueryParameter("cancelled") == "1") throw AccountException("payment_cancelled")
        }
        // The confirmation can take a few seconds after the payment page closes.
        repeat(12) { attempt ->
            try {
                val paid = background { client.post("/v1/orders/${answer.order.id}/pay", PayBody(answer.order.secret), PayBody.serializer(), PaidAnswer.serializer()) }
                refreshTickets()
                return paid.ticket
            } catch (e: AccountException) {
                if (e.code != "payment_pending" || attempt == 11) throw e
                delay(2500)
            }
        }
        throw AccountException("payment_pending")
    }

    // The browser round trip: MainActivity hands back publit://auth/… and publit://account/… links.

    private var waiting: CompletableDeferred<Uri?>? = null
    val browserOpen = MutableStateFlow(false)

    private suspend fun openInBrowser(context: Context, url: String): Uri? {
        waiting?.complete(null)
        val deferred = CompletableDeferred<Uri?>()
        waiting = deferred
        browserOpen.value = true
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return deferred.await()
        } catch (e: android.content.ActivityNotFoundException) {
            throw AccountException("http")
        } finally {
            browserOpen.value = false
            if (waiting === deferred) waiting = null
        }
    }

    /** From MainActivity: true when the link was the way back from the browser. */
    fun handleReturn(uri: Uri): Boolean {
        if (uri.scheme != "publit" || uri.host !in setOf("auth", "account")) return false
        waiting?.complete(uri)
        if (uri.host == "account") scope.launch { refreshTickets() }
        return true
    }

    /** The person came back without finishing in the browser. */
    fun cancelBrowser() { waiting?.complete(null) }

    // Saved places and routes in the account (opt-in)

    suspend fun setSync(on: Boolean) {
        prefs.edit().putBoolean(SYNC_KEY, on).apply()
        _state.update { it.copy(syncOn = on, syncProblem = null) }
        if (on) syncNow() else {
            prefs.edit().remove(SENT_KEY).remove(LAST_SYNC_KEY).apply()
            _state.update { it.copy(lastSync = null) }
            token?.let { t -> runCatching { background { client.post("/v1/account/sync/off", "{}", SyncAnswer.serializer(), t) } } }
        }
    }

    /** A change to the saved items: sent a few seconds later, once. */
    fun syncSoon() {
        if (!_state.value.syncOn || token == null) return
        pendingSync?.cancel()
        pendingSync = scope.launch {
            delay(4000)
            syncNow()
        }
    }

    private val sentSer = MapSerializer(String.serializer(), String.serializer())

    private var syncing = false

    /** Both ways: first what other phones (or the website) changed, then what changed on this phone. */
    suspend fun syncNow() {
        val t = token ?: return
        val favorites = favorites ?: return
        val trips = trips ?: return
        if (!_state.value.syncOn || syncing) return
        syncing = true
        try {
            var previous = prefs.getString(SENT_KEY, null)?.let { runCatching { json.decodeFromString(sentSer, it) }.getOrNull() } ?: emptyMap()
            val remote = background { client.get("/v1/account/sync", SyncAnswer.serializer(), t) }.sync
            if (!remote.enabled && previous.isNotEmpty()) {
                // Switched off (and deleted) on publit.eu: off here too, the phone keeps its items.
                prefs.edit().putBoolean(SYNC_KEY, false).remove(SENT_KEY).remove(LAST_SYNC_KEY).apply()
                _state.update { it.copy(syncOn = false, lastSync = null, syncProblem = null) }
                return
            }
            val fav = favorites.state.value
            val down = AccountSyncMapper.download(remote, fav.items, fav.connections, trips.trips, previous)
            if (down.changed) {
                favorites.applySync(down.places, down.connections)
                trips.applySync(down.trips)
            }
            previous = down.sent
            val now = favorites.state.value
            val (upload, sent) = AccountSyncMapper.upload(now.items, now.connections, trips.trips, Build.MODEL ?: "Android", previous)
            if (!remote.enabled || upload.places.isNotEmpty() || upload.routes.isNotEmpty() || upload.removed.isNotEmpty()) {
                background { client.post("/v1/account/sync", upload, SyncUpload.serializer(), SyncAnswer.serializer(), t) }
            }
            val at = Instant.now()
            prefs.edit().putString(SENT_KEY, json.encodeToString(sentSer, sent)).putLong(LAST_SYNC_KEY, at.toEpochMilli()).apply()
            _state.update { it.copy(lastSync = at, syncProblem = null) }
        } catch (e: AccountException) {
            _state.update { it.copy(syncProblem = e.message) }
        } finally {
            syncing = false
        }
    }

    /** Back in the app: what other phones saved meanwhile, at most once a minute. */
    fun syncIfDue() {
        val s = _state.value
        if (!s.syncOn || token == null) return
        if (s.lastSync != null && s.lastSync.isAfter(Instant.now().minusSeconds(60))) return
        scope.launch { syncNow() }
    }

    // Helpers

    val language: String get() = if (L10n.locale.language == "de") "de" else "en"

    private fun randomSecret(): String = LiveTicketCode.b64u(ByteArray(32).also { SecureRandom().nextBytes(it) })

    private suspend fun <T> background(block: () -> T): T = withContext(Dispatchers.IO) { block() }
}

/** The phone's own P-256 key for live ticket codes, in the Android Keystore (hardware-backed where the phone has it). */
object DeviceTicketKey {
    private const val ALIAS = "publit-device-ticket-key"

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @Synchronized private fun ensure(): KeyStore? = runCatching {
        val ks = keyStore()
        if (!ks.containsAlias(ALIAS)) {
            val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            gen.initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build())
            gen.generateKeyPair()
        }
        ks
    }.getOrNull()

    fun publicKey(): String? = runCatching {
        val key = ensure()?.getCertificate(ALIAS)?.publicKey as? ECPublicKey ?: return null
        LiveTicketCode.deviceKey(key.w.affineX, key.w.affineY)
    }.getOrNull()

    /** Raw r‖s, as the ticket service expects. */
    fun sign(text: String): ByteArray? = runCatching {
        val key = ensure()?.getKey(ALIAS, null) as? PrivateKey ?: return null
        val der = Signature.getInstance("SHA256withECDSA").run { initSign(key); update(text.toByteArray()); sign() }
        LiveTicketCode.rawFromDer(der)
    }.getOrNull()
}

/** Seals the session token with an AES key that stays in this phone's Keystore. */
private object SessionCipher {
    private const val ALIAS = "publit-account-session"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }

    fun seal(text: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = cipher.iv + cipher.doFinal(text.toByteArray())
        Base64.getEncoder().encodeToString(out)
    }.getOrNull()

    fun open(sealed: String): String? = runCatching {
        val bytes = Base64.getDecoder().decode(sealed)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12)) }
        String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }.getOrNull()
}
