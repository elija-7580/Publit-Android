package io.github.elija7580.publit.ui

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
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.elija7580.publit.data.SavedLine
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.Alert
import io.github.elija7580.publit.data.Alerts
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.StopGrouping
import io.github.elija7580.publit.data.StopTime
import io.github.elija7580.publit.data.TransitousClient
import io.github.elija7580.publit.data.TripProgress
import io.github.elija7580.publit.data.endingAt
import androidx.compose.material.icons.filled.GpsFixed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.Instant

/** A departure opened as a trip (TripTarget on iOS). */
data class TripTarget(val stopTime: StopTime, val stationName: String, val stationId: String, val coordinate: io.github.elija7580.publit.core.LatLon)

/**
 * One vehicle's whole trip, as TripView on iOS: every stop with live times and the estimated position.
 * "Save line" stores the line at the station it was opened from.
 */
@Composable
fun TripScreen(client: TransitousClient, favorites: io.github.elija7580.publit.data.FavoritesStore, target: TripTarget, onBack: () -> Unit,
               onTrack: (() -> Unit)? = null, onDepartures: ((Place) -> Unit)? = null,
               onPlanFromVehicle: ((io.github.elija7580.publit.data.Leg) -> Unit)? = null, onRoute: (from: Place?, to: Place?) -> Unit) {
    val ink = LocalInk.current
    val stopTime = target.stopTime
    var trip by remember { mutableStateOf<Itinerary?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var stops by remember { mutableStateOf(emptyList<Place>()) }
    var focus by remember { mutableStateOf(emptySet<Int>()) }
    var alerts by remember { mutableStateOf(emptyList<Alert>()) }
    val now by produceState(Instant.now()) { while (true) { value = Instant.now(); delay(15_000) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // "Remind me to get off here" (wish #43): the stop it is set for and what was said about it.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    var getOffStop by remember { mutableStateOf<String?>(null) }
    var getOffNote by remember { mutableStateOf<String?>(null) }
    val askNotifications = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}
    fun remindToGetOff(ride: io.github.elija7580.publit.data.Leg, stop: Place) {
        val N = io.github.elija7580.publit.notify.TripNotifications
        val current = getOffStop
        if (current != null) stops.firstOrNull { it.name == current }?.let { N.cancelGetOff(ctx, ride.endingAt(it)) }
        getOffStop = null
        if (current == stop.name) {
            getOffNote = L10n.t("Reminder removed")
        } else if (!N.allowed(ctx)) {
            if (android.os.Build.VERSION.SDK_INT >= 33) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            getOffNote = L10n.t("Notifications are off. Turn them on in Settings to get reminders.")
        } else {
            val at = N.scheduleGetOff(ctx, ride.endingAt(stop))
            if (at == null) getOffNote = L10n.t("This stop is less than two minutes away.")
            else { getOffStop = stop.name; getOffNote = L10n.f("We'll remind you at %@ to get off at %@.", Fmt.time(at, stop.tz ?: ride.to.tz), stop.name) }
        }
        // TalkBack users hear the result right away (the wish came from someone riding with a screen reader).
        getOffNote?.let { view.announceForAccessibility(it) }
    }

    LaunchedEffect(stopTime.tripId) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                try {
                    // The departure it was opened from (extra live sources included) and the live times of every stop,
                    // not only the trip's ends (wish #58).
                    val fresh = client.trip(stopTime.tripId).let { t ->
                        t.copy(legs = t.legs.map { l -> if (l.isTransit) io.github.elija7580.publit.data.TripLive.merge(l, stopTime) else l })
                    }
                    val station = StopGrouping.normalizedName(target.stationName)
                    val leg = fresh.legs.firstOrNull { it.isTransit }
                    val all = leg?.allStops.orEmpty()
                    focus = all.indices.filter { StopGrouping.normalizedName(all[it].name) == station }.toSet()
                    alerts = Alerts.relevant(stopTime.serviceAlerts + leg?.serviceAlerts.orEmpty())
                    stops = all
                    trip = fresh
                    error = null
                    // A get-off reminder set here moves with the live arrival while the trip is open.
                    val set = getOffStop
                    if (set != null && leg != null) all.firstOrNull { it.name == set }?.let {
                        io.github.elija7580.publit.notify.TripNotifications.scheduleGetOff(ctx, leg.endingAt(it))
                    }
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    error = e.message ?: e.javaClass.simpleName
                }
                delay(30_000)
            }
        }
    }

    val leg = trip?.legs?.firstOrNull { it.isTransit }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 16.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = L10n.t("Back")) }
            Text(stopTime.lineName, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            val saved by favorites.state.collectAsStateWithLifecycle()
            // Saved in this ride's direction (iOS Publit#21); a line saved before for both directions counts too.
            val line = remember(stopTime.id) { SavedLine.of(stopTime, target.stationId, target.stationName, target.coordinate).towards(stopTime) }
            val existing = saved.lines.firstOrNull { it.id == line.id || it.id == line.anyDirection.id }
            val isSaved = existing != null
            IconButton(onClick = { if (existing != null) favorites.removeLine(existing.id) else favorites.toggle(line) }) {
                Icon(if (isSaved) Icons.Filled.Star else Icons.Filled.StarBorder, L10n.t(if (isSaved) "Saved line" else "Save line"))
            }
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            // The trip as the map at the top, like Nearby, a stop and a route (iOS TripView + MapHero).
            if (leg != null) item("map") {
                val stroke = lineStroke(leg, ink.dark)
                val textColor = hexColor(leg.lineColors.text)
                val shape = remember(stops.map { it.coordinate }, leg.legGeometry?.points) { leg.legGeometry?.mapPoints.orEmpty() }
                val stopPoints = stops.map { it.coordinate }
                val vehicle = TripProgress.position(TripProgress.at(now, stops), stops, shape)
                val disruption = remember(stops, shape, leg.cancelled) {
                    io.github.elija7580.publit.data.DisruptionMap.of(stops, shape, leg.cancelled == true, leg.startTime, leg.endTime)
                }
                val content = DisruptionMarks.add(MapContent(listOf(MapContent.Line(shape, stroke, 5f)),
                    stopPoints.map { MapContent.Dot(it, Color.White, stroke, 8f, 2f) }), disruption, ink).let { c ->
                        c.copy(dots = c.dots + listOfNotNull(vehicle?.let { MapContent.Dot(it, stroke, textColor, 22f, 3f) }))
                    }
                MapHero(L10n.t("Estimated vehicle position"), stopTime.lineName) { m, _ ->
                    PublitMap(content, MapCamera.Fit(shape.ifEmpty { stopPoints }), m, L10n.t("Estimated vehicle position"))
                }
            }
            item("offline") { OfflineNote(client) }
            item("head") {
                InkCard {
                    DepartureRow(stopTime, now)
                    (if (trip == null) stopTime.serviceAlerts else alerts).forEach {
                        HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(horizontal = 16.dp))
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(it.headerText, color = ink.delay, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            if (it.descriptionText.isNotBlank()) Text(it.descriptionText, color = ink.muted, fontSize = 13.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (leg != null) {
                val progress = TripProgress.at(now, stops)
                item("status") {
                    InkCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (leg.realTime) Icons.Filled.Sensors else Icons.Filled.CalendarMonth, null,
                                    Modifier.size(16.dp), tint = if (leg.realTime) ink.live else ink.muted)
                                Spacer(Modifier.size(6.dp))
                                Text(statusText(progress, stops), fontSize = 15.sp, color = if (leg.realTime) ink.live else ink.muted)
                            }
                            Text(L10n.t(if (leg.realTime) "Position estimated from live stop times."
                                else "No live data for this trip. Position estimated from the timetable."), fontSize = 12.sp, color = ink.muted)
                        }
                        if (onTrack != null) {
                            HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(horizontal = 16.dp))
                            Row(Modifier.fillMaxWidth().clickable(onClick = onTrack).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.GpsFixed, null, Modifier.size(20.dp))
                                Spacer(Modifier.size(10.dp))
                                Text(L10n.t("Track vehicle"), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            }
                        }
                        // On board: plan from this vehicle, the ride so far counts (idea: BudapestGO, BKK; iOS Publit#192).
                        if (onPlanFromVehicle != null && progress != TripProgress.Finished) {
                            HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(horizontal = 16.dp))
                            Row(Modifier.fillMaxWidth().clickable { onPlanFromVehicle(leg) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Filled.CallSplit, null, Modifier.size(20.dp))
                                Spacer(Modifier.size(10.dp))
                                Text(L10n.t("Plan from this vehicle"), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            }
                        }
                    }
                }
                getOffNote?.let { n ->
                    item("getOffNote") {
                        InkCard {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (getOffStop != null) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsOff, null, Modifier.size(18.dp))
                                Spacer(Modifier.size(10.dp))
                                Text(n, fontSize = 14.sp)
                            }
                        }
                    }
                }
                item("stopsTitle") {
                    Text(L10n.t("Stops"), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 28.dp))
                }
                item("stops") {
                    InkCard {
                        val stroke = lineStroke(leg, ink.dark)
                        stops.forEachIndexed { i, stop ->
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                StopTimeRow(stop, i, stops.size, i in focus, progress, leg.realTime, stroke) { menu = true }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    if (i !in focus) DropdownMenuItem(text = { Text(L10n.f("From %@ to here", target.stationName)) },
                                        onClick = { menu = false; onRoute(stopTime.place.copy(name = target.stationName), stop) })
                                    DropdownMenuItem(text = { Text(L10n.t("Route here")) }, onClick = { menu = false; onRoute(null, stop) })
                                    DropdownMenuItem(text = { Text(L10n.t("Route from here")) }, onClick = { menu = false; onRoute(stop, null) })
                                    // Wish #43: on the bus without a planned trip, an alert before your stop.
                                    val board = focus.minOrNull() ?: 0
                                    if (i > board && !isPast(i, progress) && stop.cancelled != true)
                                        DropdownMenuItem(text = { Text(if (getOffStop == stop.name) L10n.t("Reminder set") else L10n.t("Remind me to get off here")) },
                                            onClick = { menu = false; remindToGetOff(leg, stop) })
                                    // The stop's own departure board; back returns to this trip (iOS Publit#130).
                                    if (onDepartures != null && stop.boardId != null)
                                        DropdownMenuItem(text = { Text(L10n.t("Departures")) }, onClick = { menu = false; onDepartures(stop) })
                                }
                            }
                        }
                    }
                }
            } else item("state") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    if (error != null) Text(error!!, color = ink.muted) else LogoLoader()
                }
            }
        }
    }
}


private fun isPast(i: Int, p: TripProgress): Boolean = when (p) {
    TripProgress.Finished -> true
    TripProgress.NotStarted -> false
    is TripProgress.AtStop -> i < p.index
    is TripProgress.Between -> i <= p.index
}

private fun statusText(p: TripProgress, stops: List<Place>): String = when (p) {
    TripProgress.NotStarted -> L10n.t("Not departed yet")
    TripProgress.Finished -> L10n.f("Arrived at %@", stops.lastOrNull()?.name ?: "")
    is TripProgress.AtStop -> L10n.f("At %@", stops.getOrNull(p.index)?.name ?: "")
    is TripProgress.Between -> {
        val a = stops.getOrNull(p.index); val b = stops.getOrNull(p.index + 1)
        if (a == null || b == null) L10n.t("Not departed yet") else L10n.f("Between %@ and %@", a.name, b.name)
    }
}

/**
 * One stop of the vehicle's trip on the live trip's rail (DiagramRow, ÖBB Scotty look; iOS TripView, Dec 2026):
 * time on the left, the line in its colour through every row, the travelled part faded, the station you come from
 * as a big ring, the stop the vehicle is at or heading to with the yellow dot, the platform on the right.
 */
@Composable
private fun StopTimeRow(stop: Place, index: Int, count: Int, isFocus: Boolean, progress: TripProgress, realTime: Boolean,
                        color: Color, onClick: () -> Unit) {
    val ink = LocalInk.current
    val time = stop.departure ?: stop.arrival
    val scheduled = stop.scheduledDeparture ?: stop.scheduledArrival
    val delay = if (realTime && time != null && scheduled != null) Math.round((time.epochSecond - scheduled.epochSecond) / 60.0).toInt() else 0
    val mark = vehicleMark(index, progress)
    fun reached(i: Int) = vehicleMark(i, progress).let { it == VehicleMark.PAST || it == VehicleMark.HERE }
    val dot = mark == VehicleMark.HERE || mark == VehicleMark.NEXT
    DiagramRow(time?.let { Fmt.time(it, stop.tz) }, delay,
        top = if (index == 0) Rail.NONE else if (reached(index)) Rail.DONE else Rail.LINE,
        bottom = if (index == count - 1) Rail.NONE else if (reached(index + 1)) Rail.DONE else Rail.LINE,
        node = if (dot) RailNode.YOU else if (isFocus) RailNode.STATION else RailNode.STOP,
        color = color, done = mark == VehicleMark.PAST, small = !isFocus, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stop.name, fontSize = if (isFocus) 15.sp else 13.sp, fontWeight = if (isFocus || dot) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textDecoration = if (stop.cancelled == true) TextDecoration.LineThrough else null,
                modifier = Modifier.weight(1f))
            stop.track?.takeIf { it.isNotEmpty() }?.let { Text(L10n.f("Pl. %@", it), fontSize = 12.sp, color = ink.muted, maxLines = 1) }
        }
    }
}

private enum class VehicleMark { PAST, HERE, NEXT, AHEAD }

/** Where the vehicle is, as on the live trip's stops; before it leaves and after it arrives no stop has the dot. */
private fun vehicleMark(i: Int, p: TripProgress): VehicleMark = when (p) {
    TripProgress.NotStarted -> VehicleMark.AHEAD
    TripProgress.Finished -> VehicleMark.PAST
    is TripProgress.AtStop -> if (i < p.index) VehicleMark.PAST else if (i == p.index) VehicleMark.HERE else VehicleMark.AHEAD
    is TripProgress.Between -> if (i <= p.index) VehicleMark.PAST else if (i == p.index + 1) VehicleMark.NEXT else VehicleMark.AHEAD
}
