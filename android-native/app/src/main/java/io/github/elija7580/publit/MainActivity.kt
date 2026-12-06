package io.github.elija7580.publit

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.elija7580.publit.ui.NearbyViewModel
import io.github.elija7580.publit.ui.PublitApp
import io.github.elija7580.publit.ui.PlanViewModel

class MainActivity : ComponentActivity() {
    private val nearby: NearbyViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = application as PublitApplication
                return NearbyViewModel(app.client, app.location, app.crashLog, getSharedPreferences("publit", MODE_PRIVATE)) as T
            }
        }
    }

    /** Nearby → Where to now / Home / Work: its own search, as app.goNow on iOS. */
    private val goNow: PlanViewModel by lazy {
        ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = application as PublitApplication
                return PlanViewModel(app.client, app.location, app.crashLog, getSharedPreferences("publit", MODE_PRIVATE)) { app.favorites.state.value.anchors } as T
            }
        })["goNow", PlanViewModel::class.java]
    }

    private val plan: PlanViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = application as PublitApplication
                return PlanViewModel(app.client, app.location, app.crashLog, getSharedPreferences("publit", MODE_PRIVATE)) { app.favorites.state.value.anchors } as T
            }
        }
    }

    /** A notification tapped: the saved trip to open. */
    private val openTrip = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(io.github.elija7580.publit.notify.TripNotifications.EXTRA_TRIP)?.let { openTrip.value = it }
        stopLink(intent)?.let { openTrip.value = it }
        shared(intent)
    }

    /** A Wallet pass (.pkpass) opened from another app (iOS Publit#20): copied for the ticket editor as "pkpass:". */
    private fun walletPass(i: android.content.Intent?): Boolean {
        val uri = i?.takeIf { it.action == android.content.Intent.ACTION_VIEW }?.data ?: return false
        val isPass = i.type?.contains("pkpass") == true || uri.lastPathSegment?.lowercase()?.endsWith(".pkpass") == true
        if (!isPass || uri.scheme !in setOf("content", "file")) return false
        lifecycleScope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching false
                    if (bytes.size > io.github.elija7580.publit.tickets.PassStore.MAX_DOCUMENT_BYTES) return@runCatching false
                    java.io.File(cacheDir, "opened.pkpass").writeBytes(bytes); true
                }.getOrDefault(false)
            }
            openTrip.value = if (ok) "pkpass:" else "pkpass:failed"
        }
        return true
    }

    /** A place shared or opened from another app: a route there (as "place:" for the app's navigation). */
    private fun shared(i: android.content.Intent?) {
        if (walletPass(i)) return
        // The way back from sign-in with Google/Apple or from Stripe's payment page (Publit account).
        if (i?.data?.let(io.github.elija7580.publit.data.AccountStore::handleReturn) == true) return
        // publit:// links and https://publit.eu/open/#… links from iPhone or Android.
        val raw = i?.data ?: i?.getStringExtra(android.content.Intent.EXTRA_TEXT)?.let { t -> Regex("https://\\S+").find(t)?.value?.let(android.net.Uri::parse) }
        val app = raw?.let { u -> if (u.scheme == "publit") u else io.github.elija7580.publit.data.ShareLinks.appUrl(u)?.let(android.net.Uri::parse) }
        when (app?.host) {
            "route" -> { openTrip.value = "route:" + (app.encodedQuery ?: ""); return }
            "map" -> { openTrip.value = "map:"; return }
            "whatsnew" -> { openTrip.value = "whatsnew:"; return }
            "alternatives" -> {
                // A change at risk: other routes from the change stop (or from here) to the destination.
                val q = { n: String -> app.getQueryParameter(n).orEmpty() }
                openTrip.value = "alt:${q("fn")}|${q("flat")}|${q("flon")}|${q("tn")}|${q("tlat")}|${q("tlon")}"; return
            }
            "trip", "tickets" -> { app.lastPathSegment?.let { openTrip.value = it }; return }
            "stop" -> { app.lastPathSegment?.let { id -> openTrip.value = "stop:" + id + "|" + (app.getQueryParameter("name") ?: "") }; return }
            "place" -> {
                val lat = app.getQueryParameter("lat")?.toDoubleOrNull(); val lon = app.getQueryParameter("lon")?.toDoubleOrNull()
                if (lat != null && lon != null) { openTrip.value = "place:${app.getQueryParameter("name") ?: ""}|$lat|$lon"; return }
                // Only a name: searched near here, as a plan link.
                if (!app.getQueryParameter("name").isNullOrBlank()) { openTrip.value = "plan:to=" + android.net.Uri.encode(app.getQueryParameter("name")); return }
            }
            // Routes typed into a link (Shortcuts, automation apps): publit://plan?to=…[&from=…].
            "plan" -> { openTrip.value = "plan:" + (app.encodedQuery ?: ""); return }
        }
        i?.data?.takeIf { it.scheme == "publit" && it.host == "go" }?.lastPathSegment?.let {
            // Launchers and the assistant suggest shortcuts that are used.
            runCatching { androidx.core.content.pm.ShortcutManagerCompat.reportShortcutUsed(this, "go-$it") }
            openTrip.value = "go:$it"; return
        }
        val text = SharedPlace.text(i) ?: return
        lifecycleScope.launch {
            val f = SharedPlace.resolve(text)
            openTrip.value = if (f == null) "place:" else "place:${f.name}|${f.at.lat}|${f.at.lon}"
        }
    }

    /** A widget tapped: its stop, as a "stop:" link for the app's navigation. */
    private fun stopLink(i: android.content.Intent?): String? =
        i?.getStringExtra("stopId")?.takeIf { it.isNotEmpty() }?.let { "stop:" + it + "|" + (i.getStringExtra("stopName") ?: "") }

    /**
     * The nearby widget gets a fresh position whenever the app comes to the front (iOS Publit#19): in the
     * background Android gives it none, and it shows the stops around this one until then (Publit-Android#102).
     */
    override fun onStart() {
        super.onStart()
        val app = application as PublitApplication
        lifecycleScope.launch { runCatching { io.github.elija7580.publit.widget.NearbyWidget.refreshAll(app) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as PublitApplication
        val crash = if (savedInstanceState == null) app.crashLog.take() else null
        intent?.getStringExtra(io.github.elija7580.publit.notify.TripNotifications.EXTRA_TRIP)?.let { openTrip.value = it }
        stopLink(intent)?.let { openTrip.value = it }
        if (savedInstanceState == null) shared(intent)
        lifecycleScope.launch { runCatching { io.github.elija7580.publit.notify.LineAlerts.check(app); io.github.elija7580.publit.notify.LineAlerts.schedule(app) } }
        setContent { PublitApp(nearby, plan, app.client, app.favorites, getSharedPreferences("publit", MODE_PRIVATE), app.trips, app.passes, openTrip, crash, goNow) }
    }
}
