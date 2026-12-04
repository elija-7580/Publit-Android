package io.github.elija7580.publit.ui

import android.content.Intent
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.NoAccounts
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Star
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.elija7580.publit.BuildConfigInfo
import io.github.elija7580.publit.R
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.FavoritesStore
import io.github.elija7580.publit.data.PlaceRole
import io.github.elija7580.publit.data.SavedPlace

const val START_TAB_KEY = "startTab"
/** Wish #44: whether the tab bar shows Tickets (on by default). */
const val TAB_TICKETS_KEY = "tabBarTickets"
const val ONBOARDING_DONE_KEY = "onboardingDone"
private const val REPOSITORY = "https://github.com/elija-7580/Publit-Android"

@Composable
fun PublitAppIcon(size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.225f)).background(Color(0xFF111111)), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(size * 1.5f))
    }
}

/** Settings (SettingsView on iOS), the parts that exist on Android so far. */
@Composable
fun SettingsScreen(prefs: SharedPreferences, onWishes: () -> Unit = {}, onSupport: () -> Unit = {}, onStory: () -> Unit = {}, onAccount: () -> Unit = {}, onTickets: () -> Unit = {}, onBack: () -> Unit) {
    val ink = LocalInk.current
    val context = LocalContext.current
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    var startTab by remember { mutableStateOf(prefs.getString(START_TAB_KEY, "nearby") ?: "nearby") }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    if (page != null) androidx.activity.compose.BackHandler { page = null }
    var whatsNew by remember { mutableStateOf(false) }
    var reportProblem by remember { mutableStateOf(false) }
    val reportFooter = io.github.elija7580.publit.data.ProblemReport.footer(BuildConfigInfo.version,
        "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}", android.os.Build.VERSION.RELEASE ?: "?")
    val issueUrl = io.github.elija7580.publit.data.ProblemReport.issueUrl(reportFooter)
    if (reportProblem) androidx.compose.material3.AlertDialog(onDismissRequest = { reportProblem = false },
        title = { Text(L10n.t("Report a problem")) },
        text = { Text(L10n.t("Tell us what went wrong. Version and device are filled in for you.")) },
        confirmButton = {
            TextButton({
                reportProblem = false
                val mail = Intent(Intent.ACTION_SENDTO, Uri.parse(io.github.elija7580.publit.data.ProblemReport.mailUri(BuildConfigInfo.version, reportFooter)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // No mail app: GitHub instead, so the tap still leads somewhere.
                if (runCatching { context.startActivity(mail) }.isFailure) open(issueUrl)
            }) { Text(L10n.t("By email")) }
        },
        dismissButton = { TextButton({ reportProblem = false; open(issueUrl) }) { Text(L10n.t("On GitHub (account needed)")) } })
    if (whatsNew) WhatsNewFromSettings(onWishes, onSupport) { whatsNew = false }
    /** The story of the newest version (ReleaseStory), or the plain note when there is none. */
    val openWhatsNew: () -> Unit = { if (io.github.elija7580.publit.data.ReleaseStory.all.isNotEmpty()) onStory() else { whatsNew = true } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (page != null) page = null else onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back")) }
            Text(page?.title ?: L10n.t("Settings"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        }
        // Layout A (iOS #170): a start page with search, the community card and the categories; each category is a
        // short page of its own with the groups it always had. The search finds every single setting.
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (page == null) {
                item {
                    androidx.compose.material3.OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        placeholder = { Text(L10n.t("Search settings")) }, singleLine = true, shape = RoundedCornerShape(14.dp),
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedContainerColor = ink.fill, unfocusedContainerColor = ink.fill,
                            focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent))
                }
                if (query.isBlank()) {
                item {
                    Text(L10n.t("Community"), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 28.dp, top = 8.dp, bottom = 6.dp))
                    CommunityCard(onWishes, onSupport, Modifier.padding(horizontal = 12.dp))
                }
                // As on iOS: what's new and the guided tour sit with the community card.
                item {
                    Group(null) {
                        CommunityRow(Icons.Filled.AutoAwesome, L10n.t("What's new in Publit"), openWhatsNew)
                        Line()
                        // The guided tour of the first start, again: Settings closes and the tour begins.
                        CommunityRow(Icons.Filled.Explore, L10n.t("Take the tour")) { onBack(); TourGuide.start() }
                        Line()
                        // Found at once, not only under Diagnostics: by email (no account) or on GitHub.
                        CommunityRow(Icons.Filled.BugReport, L10n.t("Report a problem")) { reportProblem = true }
                    }
                }
                // The Publit account (optional): tickets bought in Publit and, if wanted, saved places and routes on publit.eu.
                item { AccountSettingsRow(onAccount) }
                    item {
                        Group(null) {
                            SettingsCategory.entries.forEachIndexed { i, c ->
                                if (i > 0) Line()
                                CategoryRow(c) { page = c }
                            }
                        }
                    }
                } else {
                    val hits = SettingsCategory.search(query)
                    item {
                        Group(null) {
                            if (hits.isEmpty()) Text(L10n.t("No settings match your search."), color = ink.muted, modifier = Modifier.padding(16.dp))
                            hits.forEachIndexed { i, (title, c) ->
                                if (i > 0) Line()
                                Column(Modifier.fillMaxWidth().clickable { page = c }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    Text(title, fontSize = 15.sp)
                                    Text(c.title, color = ink.muted, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }
            if (page == SettingsCategory.GENERAL) {
                item {
                    Group(L10n.t("General")) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(L10n.t("Start screen"), fontSize = 16.sp)
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                listOf("nearby" to L10n.t("Nearby"), "plan" to L10n.t("Plan")).forEachIndexed { i, (k, t) ->
                                    SegmentedButton(startTab == k, { startTab = k; prefs.edit().putString(START_TAB_KEY, k).apply() },
                                        SegmentedButtonDefaults.itemShape(i, 2)) { Text(t) }
                                }
                            }
                        }
                    }
                }
                // Wish #44: people without tickets in Publit leave the Tickets tab out.
                item {
                    var ticketsTab by remember { mutableStateOf(prefs.getBoolean(TAB_TICKETS_KEY, true)) }
                    Group(L10n.t("Tab bar"), listOf(L10n.t("Without the tab, your tickets are in Settings → Tickets."))) {
                        SwitchRow(L10n.t("Tickets tab"), ticketsTab) { ticketsTab = it; prefs.edit().putBoolean(TAB_TICKETS_KEY, it).apply() }
                        if (!ticketsTab) {
                            Line()
                            LinkRow(L10n.t("Tickets")) { onTickets() }
                        }
                    }
                }
            }
            if (page == SettingsCategory.TRAVEL) {
                item { Box(Modifier.padding(horizontal = 12.dp)) { SmartRoutingSettings() } }
                // Calendar events with a clear place as destinations (CalendarSettingsSection on iOS).
                item { Box(Modifier.padding(horizontal = 12.dp)) { CalendarSettingsSection() } }
                // When the get-off reminder of a started trip comes (iOS #69); by location unless "By the clock only".
                item {
                    var getOff by remember { mutableStateOf(io.github.elija7580.publit.data.GetOffAlert.current(prefs)) }
                    var rideCheck by remember { mutableStateOf(prefs.getBoolean(io.github.elija7580.publit.notify.RideWatch.ENABLED_KEY, true)) }
                    val askLocation = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
                        io.github.elija7580.publit.notify.GetOffService.sync(context)
                    }
                    Box(Modifier.padding(horizontal = 12.dp)) {
                        OptionGroup(L10n.t("Started trips"), L10n.t("Get-off alert: a notification with sound before your stop, so you know when to get off.") + "\n\n" + L10n.t("Uses your location during the ride, also with the screen locked, so the alert comes on time even when the vehicle is early or late. Without a reliable location it comes about two minutes before the arrival. The location stays on your iPhone.").replace("iPhone", "Android") + "\n\n" +
                            L10n.t("From the same location, Publit warns when you seem to be on another vehicle, going the wrong way or riding past your stop, and offers other routes. It stays quiet when the location is unreliable.")) {
                            Text(L10n.t("Get-off alert"), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
                            io.github.elija7580.publit.data.GetOffAlert.entries.forEach { a ->
                                Row(Modifier.fillMaxWidth().clickable {
                                    getOff = a; prefs.edit().putString(io.github.elija7580.publit.data.GetOffAlert.KEY, a.raw).apply()
                                    if (a.usesLocation && !io.github.elija7580.publit.notify.GetOffService.hasLocation(context)) askLocation.launch(android.Manifest.permission.ACCESS_FINE_LOCATION)
                                    else io.github.elija7580.publit.notify.GetOffService.sync(context)
                                }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.RadioButton(selected = getOff == a, onClick = null,
                                        colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = ink.ink), modifier = Modifier.padding(8.dp))
                                    Text(L10n.t(a.title))
                                }
                            }
                            // Wrong vehicle or past the stop (RideWatch, Publit#273): from the same location, so off with "By the clock only".
                            Line()
                            SwitchRow(L10n.t("Wrong vehicle and missed stop"), rideCheck, enabled = getOff.usesLocation) {
                                rideCheck = it; prefs.edit().putBoolean(io.github.elija7580.publit.notify.RideWatch.ENABLED_KEY, it).apply()
                            }
                        }
                    }
                }
                // The trip under way on a Wear OS watch over Bluetooth (Publit#242).
                item { Box(Modifier.padding(horizontal = 12.dp)) { WatchLinkSettings() } }
                item {
                    var timelines by remember { mutableStateOf(prefs.getBoolean("showTimelines", true)) }
                    var guide by remember { mutableStateOf(false) }
                    Group(L10n.t("Travel preferences")) {
                        SwitchRow(L10n.t("Show connection timelines"), timelines) { timelines = it; prefs.edit().putBoolean("showTimelines", it).apply() }
                        Line()
                        LinkRow(L10n.t("How to read connections")) { guide = true }
                    }
                    if (guide) ConnectionGuide { guide = false }
                }
            }
            if (page == SettingsCategory.MAP) {
                item {
                    var dirApp by remember { mutableStateOf(io.github.elija7580.publit.DirectionsApp.current(context)) }
                    var nearbyMap by remember { mutableStateOf(prefs.getBoolean(NEARBY_MAP_KEY, true)) }
                    Group(L10n.t("Nearby"), footer = listOf(L10n.t("The map fills the screen and the departures sit in a panel you pull up, with “Where to now?” always on top. Off: just the list."))) {
                        SwitchRow(L10n.t("Map"), nearbyMap) { nearbyMap = it; prefs.edit().putBoolean(NEARBY_MAP_KEY, it).apply() }
                    }
                    // Wish #41: the nearby widget by station, both directions of a street stop together.
                    var byStation by remember { mutableStateOf(prefs.getBoolean(io.github.elija7580.publit.widget.NearbyWidget.BY_STATION_KEY, false)) }
                    val widgetScope = androidx.compose.runtime.rememberCoroutineScope()
                    Spacer(Modifier.height(12.dp))
                    Group(L10n.t("Departures nearby")) {
                        SwitchRow(L10n.t("Both directions together"), byStation) {
                            byStation = it; prefs.edit().putBoolean(io.github.elija7580.publit.widget.NearbyWidget.BY_STATION_KEY, it).apply()
                            widgetScope.launch { runCatching { io.github.elija7580.publit.widget.NearbyWidget.refreshAll(context) } }
                        }
                    }
                    // Wishes #38/#39: kinds shown less and stops hidden for good, on this device only.
                    var less by remember { mutableStateOf(prefs.getString(io.github.elija7580.publit.data.NearbyPrefs.LESS_KEY, null)) }
                    var hiddenRaw by remember { mutableStateOf(prefs.getString(io.github.elija7580.publit.data.NearbyPrefs.HIDDEN_KEY, null)) }
                    Spacer(Modifier.height(12.dp))
                    Group(L10n.t("Show less in Nearby"), footer = listOf(L10n.t("Stops served only by these move below the others, folded into one row. Routes still use them."))) {
                        val kinds = io.github.elija7580.publit.data.ModeGroup.entries.filter { it != io.github.elija7580.publit.data.ModeGroup.OTHER }
                        kinds.forEachIndexed { i, kind ->
                            if (i > 0) Line()
                            val set = io.github.elija7580.publit.data.NearbyPrefs.less(less)
                            SwitchRow(kind.title, kind in set) { on ->
                                val next = io.github.elija7580.publit.data.NearbyPrefs.encodeLess(if (on) set + kind else set - kind)
                                less = next; prefs.edit().putString(io.github.elija7580.publit.data.NearbyPrefs.LESS_KEY, next).apply()
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    val hidden = io.github.elija7580.publit.data.NearbyPrefs.hidden(hiddenRaw)
                    Group(L10n.t("Hidden stops"), footer = if (hidden.isEmpty()) emptyList() else listOf(L10n.t("Hidden from Nearby only. Search, the map and routes still use them."))) {
                        if (hidden.isEmpty()) Text(L10n.t("No hidden stops. Hide one from its menu in Nearby (touch and hold the stop)."), fontSize = 13.sp, color = LocalInk.current.muted, modifier = Modifier.padding(16.dp))
                        hidden.forEachIndexed { i, stop ->
                            if (i > 0) Line()
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(stop.name, fontSize = 15.sp, modifier = Modifier.weight(1f))
                                androidx.compose.material3.TextButton(onClick = {
                                    val next = io.github.elija7580.publit.data.NearbyPrefs.removing(stop.id, hiddenRaw)
                                    hiddenRaw = next; prefs.edit().putString(io.github.elija7580.publit.data.NearbyPrefs.HIDDEN_KEY, next).apply()
                                }) { Text(L10n.t("Show again")) }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Group(L10n.t("Map")) {
                        Text(L10n.t("Open directions in"), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
                            io.github.elija7580.publit.DirectionsApp.choices.forEachIndexed { i, (k, t) ->
                                SegmentedButton(dirApp == k, { dirApp = k; prefs.edit().putString("directionsApp", k).apply() }, SegmentedButtonDefaults.itemShape(i, 3)) { Text(t, maxLines = 1, fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
            if (page == SettingsCategory.NOTIFICATIONS) {
                item {
                    var alerts by remember { mutableStateOf(io.github.elija7580.publit.notify.LineAlerts.enabled(context)) }
                    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
                        alerts = ok; io.github.elija7580.publit.notify.LineAlerts.setEnabled(context, ok)
                    }
                    Box(Modifier.padding(horizontal = 12.dp)) {
                        OptionGroup(L10n.t("Notifications"), L10n.t("Publit checks your saved lines when you open it and from time to time in the background (iOS decides when), and tells you about alerts and cancelled departures.").replace(" (iOS decides when)", "")) {
                            SwitchRow(L10n.t("Disruptions on saved lines"), alerts) { on ->
                                if (on && android.os.Build.VERSION.SDK_INT >= 33 && !io.github.elija7580.publit.notify.TripNotifications.allowed(context)) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                else { alerts = on; io.github.elija7580.publit.notify.LineAlerts.setEnabled(context, on) }
                            }
                        }
                    }
                }
            }
            if (page == SettingsCategory.NOTIFICATIONS && android.os.Build.VERSION.SDK_INT >= 31) {
                item {
                    // Android 14+ does not grant exact alarms by itself: without them reminders can be minutes late.
                    val alarms = context.getSystemService(android.app.AlarmManager::class.java)
                    if (alarms != null && !alarms.canScheduleExactAlarms()) {
                        Box(Modifier.padding(horizontal = 12.dp)) {
                            OptionGroup(null, L10n.t("Android may move leave and get-off reminders by a few minutes to save battery. Allow “Alarms & reminders” for Publit and they arrive on the minute.")) {
                                LinkRow(L10n.t("Reminders on the minute")) {
                                    runCatching {
                                        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                            android.net.Uri.parse("package:" + context.packageName)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (page == SettingsCategory.DATA) {
                item {
                    Group(L10n.t("Data"), footer = listOf(
                        L10n.t("Times marked live come from the operator's real-time feed; all others are timetable times."),
                        L10n.t("All information without guarantee. Times, platforms and prices come from the operators' open data and can change at short notice."))) {
                        LinkRow(L10n.t("Routing and timetables: Transitous and its data sources")) { open("https://transitous.org/sources/") }
                        Line()
                        LinkRow(L10n.t("Map data © OpenStreetMap contributors")) { open("https://www.openstreetmap.org/copyright") }
                        Line()
                        var extra by remember { mutableStateOf(prefs.getBoolean("extraLiveSources", true)) }
                        SwitchRow(L10n.t("Live data from more operators"), extra) {
                            extra = it; prefs.edit().putBoolean("extraLiveSources", it).apply(); io.github.elija7580.publit.live.LiveOverlay.enabled = it
                        }
                        Line()
                        var sources by remember { mutableStateOf(false) }
                        LinkRow(L10n.t("Live data sources")) { sources = !sources }
                        if (sources) Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Transitous" to ("Europe and beyond" to "Routes, timetables and live times where operators publish them"),
                                "Wiener Linien" to ("Vienna" to "Live departures, disruptions, lifts out of service"),
                                "ÖBB" to ("Austria" to "Trains, and buses and trams where reported: delays, cancellations, construction work"),
                                "search.ch" to ("Switzerland" to "Delays, cancellations and track changes of trains, trams, buses and boats"),
                                "VRR" to ("North Rhine-Westphalia" to "Live times of buses, trams and trains where Transitous has none"),
                                "VBB" to ("Berlin and Brandenburg" to "Live times of buses, trams and trains where Transitous has none"),
                                "RMV" to ("Hesse" to "Live times of buses, trams and trains where Transitous has none"),
                                "VBN" to ("Lower Saxony and Bremen" to "Live times of buses, trams and trains where Transitous has none"),
                                "NAH.SH" to ("Schleswig-Holstein" to "Live times of buses, trams and trains where Transitous has none"),
                                "VRN" to ("Rhineland-Palatinate" to "Live times of buses, trams and trains where Transitous has none"),
                                "ACTV" to ("Venice" to "Live times of waterbuses and buses"),
                                "SL" to ("Stockholm" to "Live departures and disruptions"),
                                "Carris Metropolitana" to ("Lisbon area" to "Live times of buses around Lisbon"),
                                "TfL" to ("London" to "Line status and disruptions (Powered by TfL Open Data)"),
                            ).forEach { (n, d) ->
                                Column { Text(n + " · " + L10n.t(d.first), fontWeight = FontWeight.SemiBold, fontSize = 14.sp); Text(L10n.t(d.second), color = ink.muted, fontSize = 13.sp) }
                            }
                            Text(L10n.t("The extra operators only get the stop, line and time of a ride, never your location or account."), color = ink.muted, fontSize = 13.sp)
                        }
                    }
                }
                item {
                    Group(L10n.t("Data")) {
                        LinkRow(L10n.t("Export my data")) { io.github.elija7580.publit.DataExport.share(context) }
                    }
                }
            }
            if (page == SettingsCategory.DIAGNOSTICS) {
                item {
                    var crashes by remember { mutableStateOf(if (io.github.elija7580.publit.CrashLog(context).peek() != null) 1 else 0) }
                    Group(L10n.t("Diagnostics"), footer = listOf(L10n.t("Diagnostics stay on this device until you share them. They contain no places, stops or tickets."))) {
                        Text(L10n.f("Crashes: %lld", crashes), modifier = Modifier.padding(16.dp))
                        Line()
                        LinkRow(L10n.t("Share diagnostics")) { io.github.elija7580.publit.DataExport.shareDiagnostics(context) }
                        Line()
                        LinkRow(L10n.t("Report a problem")) { open(issueUrl) }
                        Line()
                        LinkRow(L10n.t("Delete diagnostics")) { io.github.elija7580.publit.CrashLog(context).clear(); crashes = 0 }
                    }
                }
            }
            if (page == SettingsCategory.ABOUT) {
                item {
                    Group(null) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            PublitAppIcon(56.dp)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Publit", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                                Text(L10n.t("Public transport, without the noise."), color = ink.muted, fontSize = 14.sp)
                            }
                        }
                    }
                }
                // Publit is a community project: what comes next is voted on, so this comes first.
                item {
                    Group(L10n.t("About"), footer = listOf(
                        L10n.t("Publit is open source (MIT). No account, no ads, no tracking. Saved places and trips stay on this device."),
                        "Publit ${BuildConfigInfo.version}")) {
                        LinkRow(L10n.t("Source code and feedback")) { open(REPOSITORY) }
                        Line()
                        LinkRow(L10n.t("Privacy policy")) { open("https://elija-7580.github.io/publit-site/privacy/") }
                    }
                }
            }
        }
    }
}

/** A row under the community card: a yellow symbol in a soft tile, the name, and a chevron (SettingsView on iOS). */
@Composable
private fun CommunityRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, onClick: () -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(ink.fill), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(16.dp), tint = Signature)
        }
        Spacer(Modifier.width(12.dp))
        Text(title, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.ChevronRight, null, tint = ink.muted)
    }
}

/** One category on the start page: a symbol in a soft tile, the name, and a chevron (opens a page). */
@Composable
private fun CategoryRow(c: SettingsCategory, onClick: () -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(ink.fill), contentAlignment = Alignment.Center) {
            Icon(c.icon, null, Modifier.size(16.dp), tint = ink.ink)
        }
        Spacer(Modifier.width(12.dp))
        Text(c.title, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.ChevronRight, null, tint = ink.muted)
    }
}

/** The pages of Settings (SettingsCategory on iOS) and the settings on each, by their words on screen, for the search. */
enum class SettingsCategory(private val key: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, private val settings: List<String>) {
    GENERAL("General", Icons.Filled.Settings, listOf("Start screen", "Tickets tab")),
    TRAVEL("Travel preferences", Icons.AutoMirrored.Filled.DirectionsWalk, listOf("Smart routing", "Calendar", "Suggest appointments as destinations", "Started trips", "Get-off alert", "Wrong vehicle and missed stop", "Wear OS watch", "Show trips on my watch", "Show connection timelines", "How to read connections")),
    MAP("Map", Icons.Filled.Map, listOf("Nearby", "Both directions together", "Show less in Nearby", "Hidden stops", "Open directions in")),
    NOTIFICATIONS("Notifications", Icons.Filled.Notifications, listOf("Disruptions on saved lines")),
    DATA("Data", Icons.Filled.Storage, listOf("Live data from more operators", "Live data sources", "Export my data")),
    DIAGNOSTICS("Diagnostics", Icons.Filled.BugReport, listOf("Share diagnostics", "Report a problem", "Delete diagnostics")),
    ABOUT("About", Icons.Filled.Info, listOf("Source code and feedback", "Privacy policy"));

    val title: String get() = L10n.t(key)

    companion object {
        /** Settings whose name (or page name) contains every word typed, ignoring case and accents. */
        fun search(query: String): List<Pair<String, SettingsCategory>> {
            fun norm(x: String) = java.text.Normalizer.normalize(x, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()
            val words = query.split(Regex("\\s+")).filter { it.isNotBlank() }.map(::norm)
            if (words.isEmpty()) return emptyList()
            val seen = HashSet<String>()
            return entries.flatMap { c -> c.settings.map { k -> L10n.t(k) to c } }
                .filter { (t, c) -> words.all { w -> norm(t).contains(w) || norm(c.title).contains(w) } && seen.add(t) }
        }
    }
}

@Composable private fun Line() = HorizontalDivider(color = LocalInk.current.hairline, modifier = Modifier.padding(horizontal = 16.dp))

@Composable
private fun LinkRow(title: String, onClick: () -> Unit) =
    Text(title, color = LocalInk.current.ink, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp))

@Composable
private fun Group(title: String?, footer: List<String> = emptyList(), content: @Composable () -> Unit) {
    val ink = LocalInk.current
    Column {
        title?.let { Text(it, color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 28.dp, top = 8.dp, bottom = 6.dp)) }
        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) { Column { content() } }
        footer.forEach { Text(it, color = ink.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 6.dp)) }
    }
}

/** First start (OnboardingView on iOS): what Publit is, then the offer of the guided tour (`TourGuide`).
 *  Dark with yellow story bars, like "What's new". Skip asks for the location at once; the tour asks on Nearby. */
@Composable
fun OnboardingScreen(onSkip: () -> Unit, onTour: () -> Unit) {
    CompositionLocalProvider(LocalInk provides DarkInk) {
    val ink = LocalInk.current
    var step by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().background(ink.ground).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(2) { i -> Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(50)).background(if (i <= step) Signature else Color.White.copy(alpha = 0.18f))) }
        }
        Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(RoundedCornerShape(50)).background(Signature))
            Spacer(Modifier.width(8.dp))
            Text(L10n.t("Welcome to Publit"), color = ink.ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onSkip) { Text(L10n.t("Skip"), fontWeight = FontWeight.SemiBold, color = ink.ink) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (step == 0) {
                PublitAppIcon(72.dp)
                Text(L10n.t("Public transport, without the noise."), color = ink.ink, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 44.sp)
                Text(L10n.t("Departures near you, routes wherever you go and a guide until you get off. No ads, no account, no tracking."), color = ink.muted, fontSize = 19.sp, lineHeight = 25.sp)
                listOf(Icons.Filled.Block to "No ads", Icons.Filled.NoAccounts to "No account", Icons.Filled.VisibilityOff to "No tracking").forEach { (icon, title) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, Modifier.size(32.dp).clip(RoundedCornerShape(50)).background(ink.fill).padding(7.dp), tint = Signature)
                        Spacer(Modifier.width(12.dp))
                        Text(L10n.t(title), color = ink.ink, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    }
                }
            } else {
                Text(L10n.t("Tour"), color = Color(0xFF121212), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Signature).padding(horizontal = 11.dp, vertical = 5.dp))
                Text(L10n.t("A quick tour"), color = ink.ink, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 44.sp)
                Text(L10n.t("One minute, right in the app: Publit points at the important places and you try them out. Skip it any time."), color = ink.muted, fontSize = 19.sp, lineHeight = 25.sp)
                Surface(shape = RoundedCornerShape(22.dp), color = ink.surface) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        listOf(Icons.Filled.NearMe to "Nearby", Icons.Filled.Map to "Map", Icons.Filled.Route to "Plan",
                            Icons.Filled.Sensors to "On the way", Icons.Filled.ConfirmationNumber to "Tickets", Icons.Filled.Star to "Saved").forEachIndexed { i, (icon, title) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(icon, null, Modifier.size(32.dp).clip(RoundedCornerShape(50)).background(if (i == 0) Signature else ink.fill).padding(7.dp),
                                    tint = if (i == 0) Color(0xFF121212) else ink.ink)
                                Spacer(Modifier.width(12.dp))
                                Text(L10n.t(title), color = ink.ink, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val yellow = ButtonDefaults.buttonColors(containerColor = Signature, contentColor = Color(0xFF121212))
            if (step == 0) {
                Button(onClick = { step = 1 }, Modifier.weight(1f).height(50.dp).testTag("onboardingNext"), shape = RoundedCornerShape(14.dp), colors = yellow) {
                    Text(L10n.t("Continue"), fontWeight = FontWeight.SemiBold)
                }
            } else {
                Button(onClick = onSkip, Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ink.fill, contentColor = ink.ink)) { Text(L10n.t("Skip"), fontWeight = FontWeight.SemiBold) }
                Button(onClick = onTour, Modifier.weight(1f).height(50.dp).testTag("onboardingTour"), shape = RoundedCornerShape(14.dp), colors = yellow) {
                    Text(L10n.t("Show me around"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    }
}

