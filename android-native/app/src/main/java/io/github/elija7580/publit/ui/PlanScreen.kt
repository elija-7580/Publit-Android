package io.github.elija7580.publit.ui

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import kotlin.math.roundToInt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AssistChip
import kotlinx.coroutines.launch
import io.github.elija7580.publit.data.SmartRouting.Change.Level as ChangeLevel
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Tune
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PinDrop
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.automirrored.filled.Accessible
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ElectricScooter
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.Train
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private enum class Field { FROM, TO, VIA }

@Composable
fun PlanScreen(vm: PlanViewModel, onSettings: () -> Unit = {}, saved: List<io.github.elija7580.publit.data.SavedPlace> = emptyList(), onSetRole: ((io.github.elija7580.publit.data.PlaceRole, io.github.elija7580.publit.data.SavedPlace) -> Unit)? = null, favorites: io.github.elija7580.publit.data.FavoritesStore? = null, actions: @Composable (Itinerary, String, String) -> Unit = { _, _, _ -> }) {
    val state by vm.state.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf<Field?>(null) }
    var options by remember { mutableStateOf(false) }
    var change by remember { mutableStateOf<LegChange?>(null) }
    // All routes on one map (CompareRoutesMapView on iOS); closed when the routes go away (a new search).
    var comparing by remember { mutableStateOf(false) }
    // Every connection of the day (iOS DayOverviewView).
    var dayView by remember { mutableStateOf(false) }
    // Plan in sections (iOS SectionPlanView): places in order, a way to travel and a stay for each.
    var sections by remember { mutableStateOf(false) }
    // The stop in between being chosen: its position, or null for a new one ("Add stop").
    var viaIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(state.routes.isEmpty()) { if (state.routes.isEmpty()) { comparing = false; dayView = false } }
    val searchRequest by vm.searchRequest.collectAsStateWithLifecycle()
    var handled by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(searchRequest) }
    LaunchedEffect(searchRequest) { if (searchRequest != handled) { handled = searchRequest; searching = Field.TO } }
    val opened = state.opened
    val pinned = io.github.elija7580.publit.data.PlaceRole.entries.mapNotNull { r -> saved.firstOrNull { it.role == r } } + saved.filter { it.isShortcut }
    val calendarScope = androidx.compose.runtime.rememberCoroutineScope()
    /** A calendar event picked in the destination search: its route, arriving a little early. */
    fun routeToAppointment(a: io.github.elija7580.publit.data.CalendarAppointment) {
        searching = null
        calendarScope.launch { if (!vm.routeTo(a)) vm.showError(L10n.f("No place found for “%@”.", a.placeName)) }
    }
    when {
        options -> { BackHandler { options = false }; RouteOptionsScreen(state.options, onDone = { vm.setOptions(it); options = false }) }
        // "Via": search results only; a stop is used as it is, any other place via the nearest stop (wish #35).
        searching == Field.VIA -> PlaceSearch(vm, allowHere = false, onBack = { searching = null },
            onMatch = { m -> searching = null; vm.setVia(m, viaIndex) }) { }
        searching != null -> PlaceSearch(vm, allowHere = searching == Field.FROM, onBack = { searching = null }, saved = saved, onSetRole = onSetRole, chooseOnMap = true,
            // Upcoming calendar events as destinations (PlaceSearchView on iOS): only where a destination is picked.
            onAppointment = if (searching == Field.TO) ::routeToAppointment else null) { e ->
            if (searching == Field.FROM) vm.setFrom(e) else vm.setTo(e)
            searching = null
        }
        opened != null && change != null -> RouteChangeScreen(vm, opened, change!!, onBack = { change = null }) { built -> change = null; vm.open(built) }
        opened != null -> { BackHandler { vm.open(null) }; ItineraryDetail(opened, { vm.open(null) }, top = { ViaPassageRows(state.vias, opened) }, tickets = { ConnectionTickets(opened) }, bar = { actions(opened, state.from.title, state.to?.title ?: "") },
            onChange = { change = it }, findEarlier = { r -> vm.catchEarlier(r) }, onOpen = { vm.open(it) },
            onReturnTrip = if (opened.isDirect) null else ({ vm.planReturn(opened) }),
            shift = if (opened.id.startsWith("built|")) vm.shiftSearch else null, onShifted = { vm.open(it) }) }
        dayView && state.to != null -> DayOverviewScreen(vm, state.from.title + " → " + (state.to?.title ?: ""), onBack = { dayView = false }) { r -> vm.open(r) }
        comparing && state.routes.isNotEmpty() -> RoutesMapScreen(state.sorted,
            recommended = state.badges.entries.firstOrNull { io.github.elija7580.publit.data.SmartRouting.Badge.RECOMMENDED in it.value }?.key,
            title = state.to?.title ?: L10n.t("Routes"), onBack = { comparing = false }) { r -> comparing = false; vm.open(r) }
        // "Arrive by" carries over as "Be there by" at the destination.
        sections -> SectionPlanScreen(vm, state.from, state.to, saved, vias = state.vias, time = if (state.lastConnection) null else state.time,
            arriveBy = state.arriveBy && !state.lastConnection && state.time != null, onBack = { sections = false }) { r -> sections = false; vm.open(r) }
        else -> PlanForm(state, vm, onPick = { searching = it }, onPickVia = { i -> viaIndex = i; searching = Field.VIA }, onOptions = { options = true }, onSettings = onSettings, pinned = pinned, favorites = favorites, saved = saved,
            onMap = { comparing = true }, onDay = { dayView = true }, onSections = { sections = true })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlanForm(state: PlanState, vm: PlanViewModel, onPick: (Field) -> Unit, onPickVia: (Int?) -> Unit = {}, onOptions: () -> Unit, onSettings: () -> Unit, pinned: List<io.github.elija7580.publit.data.SavedPlace> = emptyList(),
                     favorites: io.github.elija7580.publit.data.FavoritesStore? = null, saved: List<io.github.elija7580.publit.data.SavedPlace> = emptyList(),
                     onMap: (() -> Unit)? = null, onDay: (() -> Unit)? = null, onSections: () -> Unit = {}) {
    val ink = LocalInk.current
    val timelines = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("publit", android.content.Context.MODE_PRIVATE).getBoolean("showTimelines", true)
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("Plan"), fontWeight = FontWeight.Bold, fontSize = 32.sp, modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 12.dp))
                // Both ends are places: the connection can be saved (iOS Publit#28).
                val from = state.from as? Endpoint.At
                val to = state.to as? Endpoint.At
                if (favorites != null && from != null && to != null) {
                    val saved by favorites.state.collectAsStateWithLifecycle()
                    val c = io.github.elija7580.publit.data.SavedConnection.of(from.name, from.point, to.name, to.point)
                    val on = saved.containsConnection(c)
                    IconButton(onClick = { favorites.toggle(c) }) {
                        Icon(if (on) Icons.Filled.Star else Icons.Filled.StarBorder, L10n.t(if (on) "Saved connection" else "Save connection"))
                    }
                }
                IconButton(onClick = onSettings, modifier = Modifier.padding(end = 8.dp)) { Icon(Icons.Filled.Settings, L10n.t("Settings")) }
            }
        }
        item {
            // From, the stops in between and To in one card on one stroke (iOS JourneyRail: ring, small rings, dot),
            // like "Add stop" in Apple Maps or Citymapper; under the places "Add stop" and "Plan in sections".
            Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp).tourTarget(TourTarget.PLAN_ENDPOINTS), shape = RoundedCornerShape(14.dp), color = ink.surface) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            JourneyRailRow(RailMark.START) { EndpointRow(L10n.t("From"), state.from.title) { onPick(Field.FROM) } }
                            JourneyRailRow(RailMark.LINE) { HorizontalDivider(color = ink.hairline) }
                            state.vias.forEachIndexed { i, via ->
                                JourneyRailRow(RailMark.VIA) { ViaStopRow(state, vm, i, via) { onPickVia(i) } }
                                JourneyRailRow(RailMark.LINE) { HorizontalDivider(color = ink.hairline) }
                            }
                            JourneyRailRow(RailMark.END) { EndpointRow(L10n.t("To"), state.to?.title ?: L10n.t("Where to?"), placeholder = state.to == null) { onPick(Field.TO) } }
                        }
                        IconButton(onClick = vm::swap) { Icon(Icons.Filled.SwapVert, contentDescription = L10n.t("Swap")) }
                    }
                    AddStopRow(state, vm, onAdd = { onPickVia(null) }, onSections = onSections)
                }
            }
        }
        item("when") { PlanWhen(state, vm) }
        // "Anywhere nearby" and the one-tap filters in one row of chips (iOS PlanOptionsRow, Dec 2026: the tiles and
        // the filter row above the routes were too much). Route options stay in the row above the routes.
        item("planOptions") { PlanOptionsRow(state, vm) }
        // One clear search key under From, To and the time, full width, as in the ÖBB app (UX feedback 2026-11-03).
        // Picking a place still searches right away; the key searches again with the current settings.
        if (state.to != null) item("search") {
            Button(onClick = vm::plan, enabled = !state.loading,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk)) {
                Icon(Icons.Filled.Search, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(L10n.t("Search routes"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
        }
        if (pinned.isNotEmpty()) item("pinned") {
            Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pinned.forEach { p ->
                    AssistChip(onClick = { vm.setTo(Endpoint.At(p.keyTitle, p.coordinate)) },
                        label = { Text(p.keyTitle, maxLines = 1) }, leadingIcon = { Icon(ShortcutSymbol.of(p), null, Modifier.size(18.dp)) })
                }
            }
        }
        // Saved connections one tap away before a search (iOS PlanStartSections).
        if (!state.searched && favorites != null) item("connections") {
            val fav by favorites.state.collectAsStateWithLifecycle()
            val list = fav.connections.take(4)
            if (list.isNotEmpty()) Column(Modifier.padding(horizontal = 12.dp)) {
                Text(L10n.t("Connections").uppercase(), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = ink.surface) {
                    Column {
                        list.forEachIndexed { i, c ->
                            if (i > 0) HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(horizontal = 16.dp))
                            Row(Modifier.fillMaxWidth().clickable { vm.route(Endpoint.At(c.fromName, c.from), Endpoint.At(c.toName, c.to)) }.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.fromName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("→ " + c.toName, color = ink.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = ink.muted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
        // Upcoming calendar events with a clear place (CalendarPlanSection on iOS).
        if (!state.searched) item("calendar") { CalendarPlanSection(vm, saved) }
        if (!state.searched) item("recents") { RecentSearches(vm) }
        if (state.searched && state.appointment != null) item("appointment") { AppointmentBanner(state) }
        item("coverage") {
            fun pt(e: Endpoint?) = when (e) { is Endpoint.At -> e.point; Endpoint.Here -> vm.lastFix; null -> null }
            val notices = io.github.elija7580.publit.data.CoverageGuide.notices(pt(state.from), pt(state.to))
            CoverageBanner(notices)
        }
        routeResults(state, vm, ink, timelines, onOptions, onMap, onDay = onDay, modeTiles = true)
    }
}

/** The stops in between asked for ("Add stop") in the route detail (iOS ViaPassageRow): a small ring like in the Plan
 *  card, "Via Linz Hbf", and the times there ("10:13 – 10:45", or the time riding through) with the stay asked for.
 *  Only the stops the route passes. */
@Composable
private fun ViaPassageRows(vias: List<io.github.elija7580.publit.data.PlanVia>, route: Itinerary) {
    val ink = LocalInk.current
    val passed = vias.mapNotNull { v -> v.window(route)?.let { v to it } }
    if (passed.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        passed.forEach { (via, window) ->
            val times = io.github.elija7580.publit.data.PlanVia.times(window)
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).border(2.dp, ink.ink, androidx.compose.foundation.shape.CircleShape))
                Column(Modifier.padding(start = 10.dp)) {
                    Text(L10n.f("Via %@", via.name), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(listOfNotNull(times, io.github.elija7580.publit.data.PlanVia.stayTitle(via.stayMinutes)).joinToString(" · "),
                        color = ink.muted, fontSize = 13.sp)
                }
            }
        }
    }
}

/** The marks on the Plan card's stroke (iOS JourneyRail.Mark). */
internal enum class RailMark { START, VIA, END, LINE }

/**
 * One row of the Plan card with its piece of the stroke on the left (iOS JourneyRail): the start's open ring, a small
 * ring for a stop in between, the destination's dot, or just the line (under a hairline). Drawn behind the row, so the
 * stroke is exactly as tall as the row and runs on from one place to the next.
 */
@Composable
internal fun JourneyRailRow(mark: RailMark, content: @Composable () -> Unit) {
    val ink = LocalInk.current
    Box(Modifier.fillMaxWidth().drawBehind {
        val x = 22.dp.toPx()
        val stroke = 2.5.dp.toPx()
        val gap = if (mark == RailMark.LINE) 0f else 9.dp.toPx()
        val mid = size.height / 2
        val line = ink.ink.copy(alpha = 0.25f)
        if (mark != RailMark.START) drawLine(line, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, mid - gap), stroke)
        if (mark != RailMark.END) drawLine(line, androidx.compose.ui.geometry.Offset(x, mid + gap), androidx.compose.ui.geometry.Offset(x, size.height), stroke)
        when (mark) {
            RailMark.START -> drawCircle(ink.ink, 4.25.dp.toPx(), androidx.compose.ui.geometry.Offset(x, mid),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
            RailMark.VIA -> drawCircle(ink.ink, 3.5.dp.toPx(), androidx.compose.ui.geometry.Offset(x, mid),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            RailMark.END -> drawCircle(ink.ink, 5.5.dp.toPx(), androidx.compose.ui.geometry.Offset(x, mid))
            RailMark.LINE -> {}
        }
    }.padding(start = 30.dp)) { content() }
}

/** A stop in between as a row on the stroke (iOS PlanView.viaStopRow): "Via", the station (tap: another one), a
 *  compact stay chip with a menu (also to move it up or down) and the key to remove it. */
@Composable
private fun ViaStopRow(state: PlanState, vm: PlanViewModel, index: Int, via: io.github.elija7580.publit.data.PlanVia, onPick: () -> Unit) {
    val ink = LocalInk.current
    var stayMenu by remember { mutableStateOf(false) }
    // Two lines (Dec 2026, as iOS): the name in full, the stay under it. On one line the stay chip and the remove key
    // squeezed the station to a few letters.
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(onClick = onPick).padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("Via"), color = ink.muted, fontSize = 14.sp, modifier = Modifier.width(42.dp))
                Text(via.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { vm.removeVia(index) }) { Icon(Icons.Filled.Close, L10n.t("Remove via"), tint = ink.muted, modifier = Modifier.size(18.dp)) }
        }
        Box(Modifier.padding(start = 42.dp, bottom = 8.dp)) {
            Surface(onClick = { stayMenu = true }, shape = RoundedCornerShape(50), color = ink.fill, contentColor = ink.ink,
                modifier = Modifier.semantics { contentDescription = io.github.elija7580.publit.data.PlanVia.stayTitle(via.stayMinutes) }) {
                Row(Modifier.padding(horizontal = 9.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.HourglassEmpty, null, Modifier.size(13.dp))
                    Text(" " + io.github.elija7580.publit.data.PlanVia.stayTitle(via.stayMinutes) + " ▾",
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            androidx.compose.material3.DropdownMenu(expanded = stayMenu, onDismissRequest = { stayMenu = false }) {
                io.github.elija7580.publit.data.PlanVia.stayChoices.forEach { m ->
                    androidx.compose.material3.DropdownMenuItem(text = { Text(io.github.elija7580.publit.data.PlanVia.stayTitle(m)) },
                        onClick = { stayMenu = false; vm.setViaStay(index, m) })
                }
                if (state.vias.size > 1) {
                    HorizontalDivider(color = ink.hairline)
                    if (index > 0) androidx.compose.material3.DropdownMenuItem(text = { Text(L10n.t("Move up")) },
                        onClick = { stayMenu = false; vm.moveVia(index, -1) })
                    if (index < state.vias.size - 1) androidx.compose.material3.DropdownMenuItem(text = { Text(L10n.t("Move down")) },
                        onClick = { stayMenu = false; vm.moveVia(index, 1) })
                }
            }
        }
    }
}

/** Under the card's places (iOS PlanView.addStopRow): "Add stop" while the server takes more, and "Plan in sections"
 *  ("Plan each part separately" once there are stops), which takes the places as they are. */
@Composable
private fun AddStopRow(state: PlanState, vm: PlanViewModel, onAdd: () -> Unit, onSections: () -> Unit) {
    val ink = LocalInk.current
    val resolving by vm.resolvingVia.collectAsStateWithLifecycle()
    val missing by vm.viaMissing.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(start = 30.dp, end = 12.dp, bottom = 10.dp, top = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.vias.size < io.github.elija7580.publit.data.PlanVia.MAX) {
                Surface(onClick = onAdd, enabled = !resolving, shape = RoundedCornerShape(50), color = ink.fill, contentColor = ink.ink,
                    modifier = Modifier.heightIn(min = 34.dp)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (resolving) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                        Text(" " + L10n.t("Add stop"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            // Both keys from the left (Dec 2026, as iOS): with two stops the other one stood alone on the right.
            TextButton(onClick = onSections) {
                Text(if (state.vias.isEmpty()) L10n.t("Plan in sections") else L10n.t("Plan each part separately"),
                    color = ink.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        missing?.let { Text(it, color = ink.muted, fontSize = 13.sp) }
    }
}

@Composable
private fun EndpointRow(label: String, value: String, placeholder: Boolean = false, onClick: () -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = ink.muted, fontSize = 14.sp, modifier = Modifier.width(56.dp))
        Text(value, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = if (placeholder) ink.muted else ink.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun RouteCard(it: Itinerary, badges: List<io.github.elija7580.publit.data.SmartRouting.Badge>, reason: String?, timeStrip: Boolean = true, leave: Boolean = false, day: String? = null,
                       dayTint: androidx.compose.ui.graphics.Color? = null,
                       wait: io.github.elija7580.publit.data.LongerWait.Mark? = null, via: String? = null, onClick: () -> Unit) {
    val ink = LocalInk.current
    val tz = it.legs.firstOrNull()?.from?.tz
    // Already gone (loaded with "Earlier connections"): said, and the card steps back (iOS, Publit#256).
    val departed = it.startTime.isBefore(java.time.Instant.now().minusSeconds(60))
    // An earlier departure that only waits longer (LongerWait) steps back a little.
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp).alpha(if (departed) 0.55f else if (wait != null) 0.8f else 1f).clickable(onClick = onClick), shape = RoundedCornerShape(14.dp), color = ink.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (departed) Text(L10n.t("Departed"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ink.muted)
            // From your location, leaving now (GoNowView on iOS): when to set off is the first thing.
            if (leave) {
                val mins = kotlin.math.ceil((it.startTime.epochSecond - java.time.Instant.now().epochSecond) / 60.0).toLong()
                Text(if (it.isDirect) L10n.t("Walk all the way") else if (mins <= 0) L10n.t("Leave now") else L10n.f("Leave in %lld min", mins),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (!it.isDirect && mins <= 2) ink.delay else ink.muted)
            }
            // One quiet line above the route in one style (iOS RouteTagLine): the day, then
            // "✦ Recommended – reason" in ink and the other labels in grey, instead of coloured chips.
            if (day != null || badges.isNotEmpty()) {
                val rec = io.github.elija7580.publit.data.SmartRouting.Badge.RECOMMENDED
                val last = io.github.elija7580.publit.data.SmartRouting.Badge.LAST_CONNECTION
                val parts = ArrayList<androidx.compose.ui.text.AnnotatedString>()
                day?.let { d -> parts += androidx.compose.ui.text.buildAnnotatedString {
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = dayTint ?: ink.delay)); append(d); pop() } }
                if (last in badges) parts += androidx.compose.ui.text.buildAnnotatedString {
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = ink.ink)); append("☾ " + last.title); pop() }
                if (rec in badges) parts += androidx.compose.ui.text.buildAnnotatedString {
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = ink.ink)); append("✦ " + rec.title); pop()
                    reason?.let { r -> pushStyle(androidx.compose.ui.text.SpanStyle(color = ink.muted, fontWeight = FontWeight.Medium)); append(" – $r"); pop() }
                }
                val others = badges.filter { b -> b != rec && b != last }.map { b -> b.title }
                if (others.isNotEmpty()) parts += androidx.compose.ui.text.buildAnnotatedString {
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = ink.muted)); append(others.joinToString(" · ")); pop() }
                Text(androidx.compose.ui.text.buildAnnotatedString {
                    parts.forEachIndexed { i, p -> if (i > 0) { pushStyle(androidx.compose.ui.text.SpanStyle(color = ink.muted)); append("  ·  "); pop() }; append(p) }
                }, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The day's colour before the times, so routes of different days stay apart while scrolling.
                dayTint?.let { c -> Box(Modifier.size(8.dp).background(c, androidx.compose.foundation.shape.CircleShape)); Spacer(Modifier.width(8.dp)) }
                Text(Fmt.time(it.startTime, tz) + " – " + Fmt.time(it.endTime, it.legs.lastOrNull()?.to?.tz),
                    fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f),
                    color = if (it.isCancelled) ink.danger else ink.ink)
                Text(Fmt.duration(it.duration), fontWeight = FontWeight.SemiBold)
            }
            // The rides as chips with their full names and a thin strip of how the time is split (iOS build 115).
            if (it.transitLegs.isNotEmpty()) RouteStrip(it, showsTime = timeStrip)
            val first = it.transitLegs.firstOrNull()
            // Where to board for the first change, as three cars (iOS: next to "1 change").
            val changePart = remember(it) { io.github.elija7580.publit.data.ExitAdvice.firstChange(it.legs) }
            // When the first ride itself leaves, after a walk worth saying (wish #34, iOS RideDeparture).
            val departure = remember(it) { io.github.elija7580.publit.data.RideDeparture.make(it) }
            val factColor = if (it.isCancelled) ink.danger else ink.muted
            Row(verticalAlignment = Alignment.CenterVertically) {
            changePart?.part?.let { part -> TrainPartGlyph(part); Spacer(Modifier.width(6.dp)) }
            // Up to the boarding stop: a long stop name is cut here, before the ride's time and the fare.
            Text(listOfNotNull(
                // Walking the whole way: "Walk · 1.2 km", not "Direct" (that is a ride without a change).
                if (it.isDirect) L10n.t("Walk") else if (it.transfers == 0) L10n.t("Direct") else if (it.transfers == 1) L10n.t("1 change") else L10n.f("%lld changes", it.transfers),
                if (it.isDirect) it.legs.mapNotNull { l -> l.distance }.sum().takeIf { d -> d > 0 }?.let { d -> Fmt.distance(d) } else null,
                first?.let { f -> L10n.f("%@ from %@", f.lineName, f.from.name) },
            ).joinToString(" · "), color = factColor, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).semantics { changePart?.boardText?.let { b -> stateDescription = b } })
            // Then, always whole: the ride's departure ("10:58", live in the live colour, "+3" when late,
            // struck through when cancelled), "Connection cancelled" and the fare.
            val tail = listOfNotNull(
                if (it.isCancelled) L10n.t("Connection cancelled") else null,
                io.github.elija7580.publit.data.Fares.estimate(it)?.formattedAmount,
            )
            if (departure != null || tail.isNotEmpty()) Text(androidx.compose.ui.text.buildAnnotatedString {
                departure?.let { d ->
                    append(" ")
                    pushStyle(androidx.compose.ui.text.SpanStyle(
                        color = if (d.isCancelled) ink.danger else if (d.isLive) ink.live else factColor, fontWeight = FontWeight.SemiBold,
                        textDecoration = if (d.isCancelled) androidx.compose.ui.text.style.TextDecoration.LineThrough else null))
                    append(d.time); pop()
                    d.delayMark?.let { m ->
                        append(" "); pushStyle(androidx.compose.ui.text.SpanStyle(color = ink.delay, fontWeight = FontWeight.SemiBold)); append(m); pop()
                    }
                }
                tail.forEach { t -> append(" · "); append(t) }
            }, color = factColor, fontSize = 13.sp, maxLines = 1, softWrap = false,
                modifier = Modifier.semantics { departure?.let { d -> contentDescription = (listOf(d.spoken) + tail).joinToString(", ") } })
            }
            // "Via Linz Hbf": the stops in between the route was asked to pass (iOS ItineraryRow.viaLine).
            // Each stop on the way with its time (Dec 2026: "Via Linz" alone did not show the stops).
            via?.let { v -> Text("◉ " + v, color = ink.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            // "Longer wait: 17 min at Marienplatz" (iOS RouteNoteLine with an hourglass).
            if (wait != null && !it.isCancelled) Row(Modifier.fillMaxWidth().background(ink.muted.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.HourglassEmpty, null, Modifier.size(14.dp), tint = ink.muted)
                Spacer(Modifier.width(6.dp))
                Text(wait.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LegBadge(leg: Leg) {
    val c = leg.lineColors
    Row(Modifier.background(hexColor(c.background), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(modeIcon(leg.mode), null, Modifier.size(14.dp), tint = hexColor(c.text))
        Spacer(Modifier.width(3.dp))
        Text(leg.lineName, color = hexColor(c.text), fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

@Composable
fun ItineraryDetail(it: Itinerary, onBack: () -> Unit, title: String? = null, top: @Composable () -> Unit = {},
                    tickets: @Composable () -> Unit = {}, bar: @Composable () -> Unit = {},
                    onChange: ((LegChange) -> Unit)? = null,
                    findEarlier: (suspend (Itinerary) -> io.github.elija7580.publit.data.CatchEarlier.Rescue?)? = null,
                    onOpen: ((Itinerary) -> Unit)? = null,
                    onReturnTrip: (() -> Unit)? = null,
                    shift: io.github.elija7580.publit.data.RouteShift.Search? = null,
                    onShifted: ((Itinerary) -> Unit)? = null,
                    lineDestination: String? = null) {
    val ink = LocalInk.current
    // A broken or unlikely change before the trip has started: an earlier way to the same connection (iOS build 109).
    var earlier by remember(it.routeKey) { mutableStateOf<io.github.elija7580.publit.data.CatchEarlier.Rescue?>(null) }
    val liveTimes = it.legs.joinToString("|") { l -> "${l.startTime.epochSecond}-${l.endTime.epochSecond}" }
    if (findEarlier != null && onOpen != null) LaunchedEffect(it.routeKey, liveTimes) { earlier = findEarlier(it) }
    // Overview at the top, then the steps, then tickets and fares; the actions are the bar pinned to the bottom
    // (iOS route screen, layout A), so they never sit between the overview and the steps.
    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.weight(1f).statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                if (title != null) Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) else
                Text(Fmt.time(it.startTime, it.legs.firstOrNull()?.from?.tz) + " – " + Fmt.time(it.endTime, it.legs.lastOrNull()?.to?.tz) + " · " + Fmt.duration(it.duration),
                    fontWeight = FontWeight.Bold, fontSize = 20.sp)
            }
        }
        // The route as the map at the top, like Nearby, a stop, a trip and a line (iOS route screen + MapHero).
        item("map") { MapHero(L10n.t("Route"), title ?: L10n.t("Route")) { m, _ -> RouteMap(it, m) } }
        item("coverage") { CoverageBanner(io.github.elija7580.publit.data.CoverageGuide.notices(it)) }
        item("top") { top() }
        val changes = io.github.elija7580.publit.data.SmartRouting.changes(it)
        if (io.github.elija7580.publit.data.SmartRouting.isEnabled && !it.isDirect) item("felt") {
            val felt = io.github.elija7580.publit.data.SmartRouting.feltMinutes(it).roundToInt()
            Text(L10n.f("Feels like %@", Fmt.duration(felt * 60)) + if (changes.isEmpty()) " · " + L10n.t("No change: nothing to miss") else "",
                color = ink.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 28.dp))
        }
        earlier?.let { r -> if (onOpen != null) item("earlier") { CatchEarlierCard(r) { onOpen(r.route) } } }
        if (changes.isNotEmpty()) item("changes") { ChangesCard(changes) }
        if (it.transitLegs.any { l -> l.endTime > java.time.Instant.now() }) item("getoff") { GetOffCard(it) }
        // A saved trip: its steps as the one line of the live trip (iOS TripLineDiagram, Publit#353), not the old timeline.
        if (lineDestination != null) item("line") {
            val steps = remember(it) { io.github.elija7580.publit.data.TripGuide.steps(it) }
            val now = java.time.Instant.now()
            val live = if (now < it.startTime) -1 else io.github.elija7580.publit.data.TripGuide.timeIndex(steps, it, now)
            val rideLeg = steps.getOrNull(live)?.takeIf { s -> s.kind == io.github.elija7580.publit.data.GuideStep.Kind.RIDE }?.legIndex
            val exits by androidx.compose.runtime.produceState(false, it.id) { value = io.github.elija7580.publit.data.StationExits.load(it) }
            Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
                TripLineDiagram(it, steps, live, null, lineDestination,
                    rideLeg?.let { j -> io.github.elija7580.publit.data.TripProgress.at(now, it.legs[j].allStops) }, exits) { }
            }
        } else items(it.legs.size) { i ->
            val leg = it.legs[i]
            TransferCard(it, i)
            Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
                if (leg.isTransit) TransitLeg(leg, onChange?.let { f -> { elsewhere: Boolean -> f(LegChange(i, elsewhere)) } },
                    onSkip = onChange?.let { f -> { f(LegChange(i, false, skip = true)) } }) else Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null, tint = ink.muted)
                    Spacer(Modifier.width(8.dp))
                    val dist = leg.distance?.let { d -> " · " + Fmt.distance(d) } ?: ""
                    Text(L10n.f("%@ walk", Fmt.duration(leg.duration)) + dist + " → " + leg.to.name, color = ink.muted, fontSize = 14.sp)
                }
            }
        }
        // The way back in one tap (Plan, iOS "Return trip"): start and destination swapped, from the arrival on.
        // Wish #45: a route built leg by leg (or saved) moves to another departure, its lines kept.
        if (shift != null && onShifted != null && io.github.elija7580.publit.data.RouteShift.canShift(it)) item("shift") {
            ShiftRouteCard(it, shift, onShifted)
        }
        if (onReturnTrip != null) item("return") {
            Column(Modifier.padding(horizontal = 12.dp)) {
                Surface(onClick = onReturnTrip, shape = RoundedCornerShape(14.dp), color = ink.fill, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(L10n.t("Return trip"), fontWeight = FontWeight.SemiBold)
                    }
                }
                Text(L10n.t("Routes back from the destination, leaving from the time you arrive."), color = ink.muted, fontSize = 12.sp,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
            }
        }
        item("tickets") { tickets() }
        val products = io.github.elija7580.publit.data.Fares.products(it)
        if (products.isNotEmpty()) item("fares") { FareCard(it, products) }
    }
    bar()
    }
}

@Composable
private fun FareCard(it: Itinerary, products: List<io.github.elija7580.publit.data.FareProduct>) {
    val ink = LocalInk.current
    Column(Modifier.padding(horizontal = 12.dp)) {
        Text(L10n.t("Fare information"), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = ink.surface) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                io.github.elija7580.publit.data.Fares.estimate(it)?.let { e ->
                    Row { Text(L10n.t("Fare estimate"), Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Text(e.formattedAmount, fontWeight = FontWeight.SemiBold) }
                }
                products.take(6).forEach { p ->
                    Column {
                        Row { Text(p.name, Modifier.weight(1f)); Text(p.formattedAmount) }
                        p.riderCategory?.let { c -> Text(c.riderCategoryName, color = ink.muted, fontSize = 12.sp) }
                        p.media?.fareMediaName?.let { m -> Text(m, color = ink.muted, fontSize = 12.sp) }
                    }
                }
            }
        }
        Text(L10n.t("Experimental operator fare data, not a binding quote. Product options are not necessarily the total trip price. Check eligibility and the operator's price before buying."),
            color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
    }
}

/** "Still catch REX 2814 · Leave 6 min earlier, at 7:35 · U1 at 7:39": opens that route (CatchEarlierRow on iOS). */
/** "Same connection, another time" (ShiftRouteSection on iOS): the same lines one departure earlier or later. */
@Composable
private fun ShiftRouteCard(route: Itinerary, search: io.github.elija7580.publit.data.RouteShift.Search, onShifted: (Itinerary) -> Unit) {
    val ink = LocalInk.current
    val view = androidx.compose.ui.platform.LocalView.current
    val scope = rememberCoroutineScope()
    var busy by remember(route.routeKey) { mutableStateOf<io.github.elija7580.publit.data.RouteShift.Direction?>(null) }
    var note by remember(route.routeKey) { mutableStateOf<String?>(null) }
    fun go(d: io.github.elija7580.publit.data.RouteShift.Direction) {
        busy = d; note = null
        scope.launch {
            val moved = try { io.github.elija7580.publit.data.RouteShift.shift(route, d, search) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { note = L10n.t("The connection could not be loaded. Check your connection and try again."); null }
            busy = null
            if (moved != null) onShifted(moved)
            else if (note == null) note = L10n.t(if (d == io.github.elija7580.publit.data.RouteShift.Direction.EARLIER) "No earlier departure with the same lines found." else "No later departure with the same lines found.")
            note?.let { view.announceForAccessibility(it) }
        }
    }
    Column(Modifier.padding(horizontal = 12.dp)) {
        Text(L10n.t("Same connection, another time"), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (d in io.github.elija7580.publit.data.RouteShift.Direction.entries) {
                val earlier = d == io.github.elija7580.publit.data.RouteShift.Direction.EARLIER
                Surface(onClick = { go(d) }, enabled = busy == null, shape = RoundedCornerShape(14.dp), color = ink.fill, modifier = Modifier.weight(1f)) {
                    Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        if (busy == d) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(if (earlier) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(L10n.t(if (earlier) "Earlier" else "Later"), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Text(note ?: L10n.t("The same lines and changes, one departure earlier or later."), color = ink.muted, fontSize = 12.sp,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
    }
}

@Composable
private fun CatchEarlierCard(r: io.github.elija7580.publit.data.CatchEarlier.Rescue, onOpen: () -> Unit) {
    val ink = LocalInk.current
    val leave = Fmt.time(r.route.startTime, r.route.legs.firstOrNull()?.from?.tz)
    val parts = mutableListOf(if (r.minutesEarlier > 0) L10n.f("Leave %@ earlier, at %@", Fmt.duration(r.minutesEarlier * 60), leave) else L10n.f("Leave at %@", leave))
    r.route.transitLegs.firstOrNull()?.let { l -> parts += L10n.f("%@ at %@", l.lineName, Fmt.time(l.startTime, l.from.tz)) }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clickable(onClick = onOpen), shape = RoundedCornerShape(14.dp), color = ink.surface) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.History, null, tint = ink.live)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(L10n.f("Still catch %@", r.connection.lineName), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(parts.joinToString(" · "), color = ink.muted, fontSize = 12.sp)
            }
            Text("›", color = ink.muted, fontSize = 20.sp)
        }
    }
}

/** Where a change's chance comes from, in small print. */
fun changeSource(s: io.github.elija7580.publit.data.SmartRouting.Change.Source): String = when (s) {
    is io.github.elija7580.publit.data.SmartRouting.Change.Source.History -> L10n.f("Based on %lld past trips", s.observations)
    io.github.elija7580.publit.data.SmartRouting.Change.Source.Estimate -> L10n.t("Estimate")
    io.github.elija7580.publit.data.SmartRouting.Change.Source.ThroughRun -> L10n.t("Same vehicle continues")
}

@Composable
private fun ChangesCard(changes: List<io.github.elija7580.publit.data.SmartRouting.Change>) {
    val ink = LocalInk.current
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            changes.forEachIndexed { i, c ->
                val color = when (c.level) { ChangeLevel.SAFE -> ink.live; ChangeLevel.LIKELY -> ink.delay; ChangeLevel.RISKY -> ink.danger }
                val verdict = L10n.t(when (c.level) { ChangeLevel.SAFE -> "Safe change"; ChangeLevel.LIKELY -> "Change should work"; ChangeLevel.RISKY -> "Risky change" })
                val spare = if (c.spareMinutes >= 1) L10n.f("%@ to spare", Fmt.duration((c.spareMinutes * 60).toInt())) else L10n.t("Very tight change")
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(L10n.f("Change at %@", c.stopName), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        c.percentLabel?.let { Text(it, color = color, fontWeight = FontWeight.Bold) }
                    }
                    val v = if (c.source == io.github.elija7580.publit.data.SmartRouting.Change.Source.ThroughRun) L10n.t("Stay on board") else verdict
                    Text("$v · $spare", color = ink.muted, fontSize = 12.sp)
                    Text(changeSource(c.source), color = ink.muted, fontSize = 11.sp)
                    val b = io.github.elija7580.publit.data.SmartRouting.backup(c.outgoing)
                    if (b != null) {
                        val then = if (i == changes.lastIndex) L10n.f("Arrive %@", Fmt.time(b.arrival, c.outgoing.to.tz)) else L10n.t("still makes the next change")
                        Text(L10n.f("If missed: %@ at %@", b.leg.lineName, Fmt.time(b.leg.startTime, b.leg.from.tz)) + " · " + then, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    } else if (c.level != ChangeLevel.SAFE) Text(L10n.t("No backup found if you miss it."), color = ink.muted, fontSize = 12.sp)
                }
            }
        }
    }
}

/** Route options (RouteOptionsView on iOS). Dec 2026, "more to see, less to read": modes, the way to the first stop and
 *  the extras are tiles, changes and walking are capsules; the long explanations went, smart routing has its own page. */
@Composable
fun RouteOptionsScreen(initial: io.github.elija7580.publit.data.RouteOptions, onDone: (io.github.elija7580.publit.data.RouteOptions) -> Unit) {
    val ink = LocalInk.current
    var o by remember { mutableStateOf(initial) }
    var pickingTickets by remember { mutableStateOf(false) }
    var smartRouting by remember { mutableStateOf(false) }
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as io.github.elija7580.publit.PublitApplication
    val passes by app.passes.passes.collectAsStateWithLifecycle()
    val savedTickets = remember(passes) { passes.mapNotNull { io.github.elija7580.publit.data.OwnTicket.recognise(it.title) }.toSet() }
    val reduceMotion = rememberReduceMotion()
    if (pickingTickets) {
        BackHandler { pickingTickets = false }
        OwnTicketsScreen(o.ownTickets, savedTickets, onBack = { pickingTickets = false }) { sel ->
            o = o.copy(tickets = io.github.elija7580.publit.data.OwnTicket.entries.filter { it in sel }.map { it.raw })
        }
        return
    }
    if (smartRouting) {
        // The same settings as Settings → Smart routing, one tap away instead of a page of text in the options.
        BackHandler { smartRouting = false }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { smartRouting = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back")) }
                Text(L10n.t("Smart routing"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.width(48.dp))
            }
            LazyColumn(contentPadding = PaddingValues(12.dp)) { item { SmartRoutingSettings() } }
        }
        return
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ o = io.github.elija7580.publit.data.RouteOptions(compareStreetModes = o.compareStreetModes, sort = o.sort) }, enabled = !o.isDefault) { Text(L10n.t("Reset")) }
            Text(L10n.t("Route options"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            TextButton({ onDone(o) }) { Text(L10n.t("Done"), fontWeight = FontWeight.SemiBold, color = ink.ink) }
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item {
                TileSection(L10n.t("Transport modes")) {
                    val f = o.filter
                    OptionTileGrid(4, io.github.elija7580.publit.data.ModeGroup.entries.map { g ->
                        // The last mode cannot be switched off: no mode means no routes.
                        OptionTileSpec(symbolIcon(g.symbol), g.title, f.allows(g), locked = f.isActive && f.included == setOf(g), tag = "routeMode-${g.raw}") {
                            val base = if (f.isActive) f.included else io.github.elija7580.publit.data.ModeGroup.entries.toSet()
                            val next = if (f.allows(g)) base - g else base + g
                            o = o.copy(modes = if (next.size == io.github.elija7580.publit.data.ModeGroup.entries.size) emptyList() else next.map { it.raw })
                        }
                    })
                    OptionTileGrid(2, listOf(
                        OptionTileSpec(Icons.Outlined.Train, L10n.t("Without long-distance trains"), o.regionalOnly, tag = "routeRegionalOnly") { o = o.copy(regionalOnly = !o.regionalOnly) },
                        OptionTileSpec(Icons.Outlined.DirectionsBus, L10n.t("Without long-distance buses"), o.noCoaches, tag = "routeNoCoaches") { o = o.copy(noCoaches = !o.noCoaches) },
                    ))
                }
            }
            item {
                TileSection(L10n.t("To the first stop")) {
                    OptionTileGrid(3, io.github.elija7580.publit.data.FirstMile.entries.map { m ->
                        val icon = when (m) { io.github.elija7580.publit.data.FirstMile.WALK -> Icons.AutoMirrored.Filled.DirectionsWalk; io.github.elija7580.publit.data.FirstMile.BIKE -> Icons.AutoMirrored.Filled.DirectionsBike; io.github.elija7580.publit.data.FirstMile.CAR -> Icons.Filled.DirectionsCar }
                        OptionTileSpec(icon, m.summary, o.firstMile == m, tag = "firstMile-${m.name.lowercase()}") { o = o.copy(firstMile = m) }
                    })
                    androidx.compose.animation.AnimatedVisibility(o.firstMile == io.github.elija7580.publit.data.FirstMile.CAR,
                        enter = if (reduceMotion) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
                        exit = if (reduceMotion) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically()) {
                        Row(Modifier.padding(start = 4.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.HourglassEmpty, null, Modifier.size(14.dp), tint = ink.muted)
                            Text(" " + L10n.t("Park & Ride searches take longer."), color = ink.muted, fontSize = 12.sp)
                        }
                    }
                }
            }
            item {
                TileSection(L10n.t("Changes")) {
                    OptionChoiceRow(io.github.elija7580.publit.data.RouteOptions.transferChoices, o.maxTransfers, { io.github.elija7580.publit.data.RouteOptions.transferTitle(it) }, { "routeTransfers-${it?.toString() ?: "any"}" }) { o = o.copy(maxTransfers = it) }
                }
            }
            item {
                TileSection(L10n.t("Walk to and from stops")) {
                    OptionChoiceRow(io.github.elija7580.publit.data.RouteOptions.walkChoices, o.maxWalkMinutes, { L10n.f("%lld min", it) }, { "routeWalk-$it" }) { o = o.copy(maxWalkMinutes = it) }
                }
            }
            item {
                OptionTileGrid(2, listOf(
                    OptionTileSpec(Icons.AutoMirrored.Filled.Accessible, L10n.t("Step-free"), o.wheelchair, tag = "routeStepFree") { o = o.copy(wheelchair = !o.wheelchair) },
                    OptionTileSpec(Icons.AutoMirrored.Filled.DirectionsBike, L10n.t("Bike on board"), o.bikeAlong, tag = "routeBikeAlong") { o = o.copy(bikeAlong = !o.bikeAlong) },
                    OptionTileSpec(Icons.Filled.ElectricScooter, L10n.t("Shared bikes and e-scooters"), o.sharing, tag = "routeSharing") { o = o.copy(sharing = !o.sharing) },
                    OptionTileSpec(Icons.Filled.DirectionsCar, L10n.t("Compare with walking, cycling and driving"), o.compareStreetModes, tag = "compareStreet") {
                        o = o.copy(compareStreetModes = !o.compareStreetModes)
                    },
                ))
            }
            item {
                val own = o.ownTickets
                val saved = io.github.elija7580.publit.data.OwnTicket.entries.firstOrNull { it in savedTickets }
                OptionGroup(null, if (own.isEmpty() && saved != null) L10n.f("Your %@ is saved in Tickets.", saved.title) else null) {
                    Row(Modifier.fillMaxWidth().clickable { pickingTickets = true }.padding(16.dp).testTag("routeOwnTickets"), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ConfirmationNumber, null, Modifier.size(20.dp), tint = ink.ink)
                        Text("  " + L10n.t("My tickets"), Modifier.weight(1f))
                        Text(if (own.isEmpty()) L10n.t("None") else io.github.elija7580.publit.data.OwnTicket.summary(own), color = ink.muted, maxLines = 1)
                        Text("  ›", color = ink.muted)
                    }
                    HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(start = 16.dp))
                    Row(Modifier.fillMaxWidth().clickable { smartRouting = true }.padding(16.dp).testTag("routeSmartRouting"), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.AutoAwesome, null, Modifier.size(20.dp), tint = ink.ink)
                        Text("  " + L10n.t("Smart routing"), Modifier.weight(1f))
                        Text("  ›", color = ink.muted)
                    }
                }
            }
        }
    }
}

/** A group of tiles or capsules with a small heading above (a Form section on iOS). */
@Composable
private fun TileSection(title: String, content: @Composable () -> Unit) {
    val ink = LocalInk.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 4.dp).semantics { heading() })
        content()
    }
}

/** Tickets that cover a whole country or region, by country (OwnTicketsView on iOS). */
@Composable
fun OwnTicketsScreen(initial: Set<io.github.elija7580.publit.data.OwnTicket>, saved: Set<io.github.elija7580.publit.data.OwnTicket>,
                     onBack: () -> Unit, onChange: (Set<io.github.elija7580.publit.data.OwnTicket>) -> Unit) {
    val ink = LocalInk.current
    var sel by remember { mutableStateOf(initial) }
    fun set(v: Set<io.github.elija7580.publit.data.OwnTicket>) { sel = v; onChange(v) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onBack) { Text(L10n.t("Done"), fontWeight = FontWeight.SemiBold, color = ink.ink) }
            Text(L10n.t("My tickets"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            TextButton({ set(emptySet()) }, enabled = sel.isNotEmpty()) { Text(L10n.t("None")) }
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            io.github.elija7580.publit.data.OwnTicket.Country.entries.forEach { c ->
                item {
                    OptionGroup(c.title, null) {
                        io.github.elija7580.publit.data.OwnTicket.inCountry(c).forEach { t ->
                            Row(Modifier.fillMaxWidth().clickable { set(if (t in sel) sel - t else sel + t) }.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(t.title)
                                    Text(if (t in saved) L10n.f("%@ · %@", t.detail, L10n.t("Saved in Tickets")) else t.detail, color = ink.muted, fontSize = 12.sp)
                                }
                                if (t in sel) Text("✓", fontWeight = FontWeight.Bold, color = ink.ink)
                            }
                        }
                    }
                }
            }
            item {
                Text(L10n.t("Publit checks the kind of train and where each ride starts and ends. Tourist and mountain railways, supplements and single exceptions are not included; ask the operator when in doubt."),
                    color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
fun OptionGroup(title: String?, footer: String?, content: @Composable () -> Unit) {
    val ink = LocalInk.current
    Column {
        title?.let { Text(it, color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)) }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = ink.surface) { Column { content() } }
        footer?.let { Text(it, color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp)) }
    }
}

@Composable
fun SwitchRow(title: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        androidx.compose.material3.Switch(on, onChange, enabled = enabled, colors = androidx.compose.material3.SwitchDefaults.colors(
            checkedTrackColor = LocalInk.current.ink, checkedThumbColor = LocalInk.current.onInk))
    }
}

/** Settings → Smart routing (SmartRoutingSettingsSection on iOS). Walking speed from the step counter is not on Android yet. */
/** "Use my walking speed" from Health Connect (the step counter), measured on the device. */
@Composable
private fun WalkingSpeedRows(p: android.content.SharedPreferences) {
    val S = io.github.elija7580.publit.data.SmartRouting
    val W = io.github.elija7580.publit.location.WalkingPace
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (!W.available(ctx)) return
    val ink = LocalInk.current
    var on by remember { mutableStateOf(p.getBoolean(S.OWN_SPEED, false)) }
    var speed by remember { mutableStateOf(p.getFloat(S.MEASURED_SPEED, 0f).toDouble()) }
    var measuring by remember { mutableStateOf(false) }
    var trigger by remember { mutableStateOf(0) }
    LaunchedEffect(on, trigger) {
        if (!on) return@LaunchedEffect
        measuring = true
        W.measure(ctx)?.let { speed = it }
        measuring = false
    }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()) { granted ->
        on = granted.isNotEmpty(); p.edit().putBoolean(S.OWN_SPEED, on).apply(); trigger++
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    SwitchRow(L10n.t("Use my walking speed"), on) { v ->
        if (!v) { on = false; p.edit().putBoolean(S.OWN_SPEED, false).apply() }
        else scope.launch { if (W.granted(ctx)) { on = true; p.edit().putBoolean(S.OWN_SPEED, true).apply(); trigger++ } else ask.launch(W.permissions) }
    }
    if (on) Text(when {
        measuring -> L10n.t("Your walking speed") + " …"
        speed > 0 -> L10n.t("Your walking speed") + ": " + String.format(L10n.locale, "%.1f km/h", speed * 3.6) + " · " + L10n.t("From the step counter")
        else -> L10n.t("Not enough walking measured yet.")
    }, color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

/** "Use my cycling speed" from the bike rides in Health Connect (CyclingPace), measured on the device. */
@Composable
private fun CyclingSpeedRows(p: android.content.SharedPreferences) {
    val S = io.github.elija7580.publit.data.SmartRouting
    val C = io.github.elija7580.publit.location.CyclingPace
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (!C.available(ctx)) return
    val ink = LocalInk.current
    var on by remember { mutableStateOf(p.getBoolean(S.OWN_CYCLING_SPEED, false)) }
    var speed by remember { mutableStateOf(p.getFloat(S.MEASURED_CYCLING_SPEED, 0f).toDouble()) }
    var measuring by remember { mutableStateOf(false) }
    var trigger by remember { mutableStateOf(0) }
    LaunchedEffect(on, trigger) {
        if (!on) return@LaunchedEffect
        measuring = true
        C.measure(ctx)?.let { speed = it }
        measuring = false
    }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()) { granted ->
        on = granted.containsAll(C.permissions); p.edit().putBoolean(S.OWN_CYCLING_SPEED, on).apply(); trigger++
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    SwitchRow(L10n.t("Use my cycling speed"), on) { v ->
        if (!v) { on = false; p.edit().putBoolean(S.OWN_CYCLING_SPEED, false).apply() }
        else scope.launch { if (C.granted(ctx)) { on = true; p.edit().putBoolean(S.OWN_CYCLING_SPEED, true).apply(); trigger++ } else ask.launch(C.permissions) }
    }
    Text(when {
        !on -> L10n.t("From your bike rides in Health Connect")
        measuring -> L10n.t("Your cycling speed") + " …"
        speed in S.cyclingSpeedRange -> L10n.t("Your cycling speed") + ": " + String.format(L10n.locale, "%.0f km/h", speed * 3.6) + " · " + L10n.t("From your bike rides in Health Connect")
        else -> L10n.t("No bike rides found in Health Connect yet.")
    }, color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

@Composable
fun SmartRoutingSettings() {
    val S = io.github.elija7580.publit.data.SmartRouting
    val p = S.prefs ?: return
    var enabled by remember { mutableStateOf(S.isEnabled) }
    var minutes by remember { mutableStateOf(S.weights.transferMinutes.toFloat()) }
    var extra by remember { mutableStateOf(p.getInt(S.EXTRA_TRANSFER, 0)) }
    var flat by remember { mutableStateOf(p.getBoolean(S.FLAT_WALKS, false)) }
    var learn by remember { mutableStateOf(S.learns) }
    OptionGroup(L10n.t("Smart routing"), L10n.t(if (enabled)
        "Routes stay in time order. The one that feels shortest is marked “Recommended”: waiting, walking and changes count more than riding. Each change shows how likely it works and what to take if you miss it. Your choices tune this on your iPhone only."
        else "Routes are listed by departure, as the planner returns them.").replace("iPhone", "Android")) {
        SwitchRow(L10n.t("Smart routing"), enabled) { enabled = it; p.edit().putBoolean(S.ENABLED, it).apply() }
        if (enabled) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row { Text(L10n.t("Faster"), fontSize = 13.sp); Spacer(Modifier.weight(1f)); Text(L10n.t("Fewer changes"), fontSize = 13.sp) }
                androidx.compose.material3.Slider(minutes, { minutes = it }, valueRange = 3f..30f,
                    onValueChangeFinished = { p.edit().putFloat(S.TRANSFER_MINUTES, minutes).apply() })
                Text(L10n.f("A change counts like %lld extra minutes.", minutes.toInt()), color = LocalInk.current.muted, fontSize = 12.sp)
            }
            Text(L10n.t("Extra time for changes"), modifier = Modifier.padding(start = 16.dp, top = 8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(12.dp)) {
                S.extraTransferChoices.forEachIndexed { i, m ->
                    SegmentedButton(extra == m, { extra = m; p.edit().putInt(S.EXTRA_TRANSFER, m).apply() }, SegmentedButtonDefaults.itemShape(i, S.extraTransferChoices.size)) {
                        Text(if (m == 0) L10n.t("None") else L10n.f("+%lld min", m), fontSize = 12.sp)
                    }
                }
            }
            WalkingSpeedRows(p)
            CyclingSpeedRows(p)
            SwitchRow(L10n.t("Avoid steep walks"), flat) { flat = it; p.edit().putBoolean(S.FLAT_WALKS, it).apply() }
            SwitchRow(L10n.t("Learn from my choices"), learn) { learn = it; p.edit().putBoolean(S.LEARN, it).apply() }
            var learnTrips by remember { mutableStateOf(p.getBoolean(S.LEARN_TRIPS, false)) }
            var learned by remember { mutableStateOf(io.github.elija7580.publit.data.TripLearning.observations().size) }
            SwitchRow(L10n.t("Learn from my trips"), learnTrips) { learnTrips = it; p.edit().putBoolean(S.LEARN_TRIPS, it).apply() }
            Text((if (learned > 0) L10n.f("Learned from %lld changes. Stays on this iPhone.", learned)
                else L10n.t("How long your changes take, from your started trips. Stays on this iPhone.")).replace("iPhone", "Android"),
                color = LocalInk.current.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
            var alerts by remember { mutableStateOf(p.getBoolean(io.github.elija7580.publit.data.ChangeWatch.ENABLED, true)) }
            SwitchRow(L10n.t("Change alerts"), alerts) { alerts = it; p.edit().putBoolean(io.github.elija7580.publit.data.ChangeWatch.ENABLED, it).apply() }
            TextButton({ S.resetLearning(); learned = 0; minutes = S.DEFAULT_TRANSFER_MINUTES.toFloat() }, Modifier.padding(horizontal = 4.dp)) { Text(L10n.t("Reset learned preferences")) }
        }
    }
}

/**
 * The change before the transit leg at [index] (TransferCard on iOS), kept short: line, direction and stops
 * are in the legs around it.  "⇄ Change at Krems Bahnhof [6 min to spare] / 5:43 · Platform E2 → 5:52 · Platform 2 / 700 → REX 2807 · 3 min walk"
 */
@Composable
private fun TransferCard(it: Itinerary, index: Int) {
    val leg = it.legs[index]
    if (!leg.isTransit) return
    val p = (index - 1 downTo 0).firstOrNull { j -> it.legs[j].isTransit } ?: return
    val arriving = it.legs[p]
    val walk = (p + 1 until index).sumOf { j -> it.legs[j].duration }
    val spare = (leg.startTime.epochSecond - arriving.endTime.epochSecond).toInt() - walk
    val ink = LocalInk.current
    fun end(t: Instant, tz: String?, track: String?) = Fmt.time(t, tz) + (track?.takeIf { s -> s.isNotBlank() }?.let { s -> " · " + L10n.f("Platform %@", s) } ?: "")
    val changesStation = arriving.to.stationId != leg.from.stationId && arriving.to.name != leg.from.name
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.SwapHoriz, null, Modifier.size(18.dp), tint = ink.ink)
            Spacer(Modifier.width(6.dp))
            Text(L10n.f("Change at %@", arriving.to.name), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 2)
            if (spare >= 0) {
                val tight = spare < 120
                val tint = if (tight) ink.delay else ink.muted
                Text(if (spare >= 60) L10n.f("%@ to spare", Fmt.duration(spare)) else L10n.t("Very tight change"),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1, softWrap = false,
                    modifier = Modifier.background(tint.copy(alpha = 0.15f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }
        if (changesStation) Text(L10n.t("Station change") + " · " + leg.from.name, color = ink.delay, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        // Where to board the arriving train so the next one is close (front, middle, back), with "Not right?".
        BoardingHint(it.legs, p)
        Text(end(arriving.endTime, arriving.to.tz, arriving.to.track) + "  →  " + end(leg.startTime, leg.from.tz, leg.from.track),
            fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(listOfNotNull(arriving.lineName + " → " + leg.lineName, if (walk > 0) L10n.f("%@ walk", Fmt.duration(maxOf(60, walk))) else null).joinToString(" · "),
            color = ink.muted, fontSize = 12.sp)
        if (arriving.cancelled == true || leg.cancelled == true) Text(L10n.t("Connection cancelled"), color = ink.danger, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        else if (spare < 0) Text(L10n.f("Change at %@ no longer works", arriving.to.name), color = ink.danger, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
private fun TransitLeg(leg: Leg, onChange: ((Boolean) -> Unit)? = null, onSkip: (() -> Unit)? = null) {
    val ink = LocalInk.current
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LegBadge(leg)
            Spacer(Modifier.width(8.dp))
            Text(leg.shownDirection?.let { L10n.t("Towards") + " " + it } ?: "", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2)
        }
        StopLine(leg.startTime, leg.from.tz, leg.from.name, leg.from.track, leg.delayMinutes, leg.realTime)
        val n = leg.intermediateStops?.size ?: 0
        Text(Fmt.duration(leg.duration) + if (n > 0) " · " + (if (n == 1) L10n.t("1 stop") else L10n.f("%lld stops", n)) else "",
            color = ink.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 56.dp))
        StopLine(leg.endTime, leg.to.tz, leg.to.name, leg.to.track, 0, leg.realTime)
        if (leg.cancelled == true) Text(L10n.t("Cancelled"), color = ink.danger, fontWeight = FontWeight.SemiBold)
        NsCrowdingLine(leg)
        leg.serviceAlerts.firstOrNull()?.let { Text(it.headerText, color = ink.delay, fontSize = 13.sp) }
        // Build your own connection (#142, #143): another way on from this ride, or change somewhere else.
        if (onChange != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({ onChange(false) }) { Text(L10n.t("Go on another way"), fontWeight = FontWeight.SemiBold, color = ink.ink, fontSize = 14.sp) }
            TextButton({ onChange(true) }) { Text(L10n.t("Change somewhere else"), fontWeight = FontWeight.SemiBold, color = ink.ink, fontSize = 14.sp) }
        }
        // Wish #47 (Publit#324): a ride you won't catch; the legs before it stay, the next way from its stop opens.
        if (onSkip != null) TextButton(onSkip) { Text(L10n.t("Take the next one"), fontWeight = FontWeight.SemiBold, color = ink.ink, fontSize = 14.sp) }
    }
}

@Composable
private fun StopLine(time: Instant, tz: String?, name: String, track: String?, delay: Int, live: Boolean) {
    val ink = LocalInk.current
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.width(56.dp)) {
            Text(Fmt.time(time, tz), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = if (delay > 0) ink.delay else ink.ink)
            if (delay > 0) Text(L10n.f("+%lld min", delay), color = ink.delay, fontSize = 11.sp)
        }
        Column {
            Text(name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            track?.takeIf { it.isNotBlank() }?.let { Text(L10n.f("Platform %@", it), color = ink.muted, fontSize = 12.sp) }
        }
    }
}

/** Search for a place or stop, as PlaceSearchView on iOS. */
@Composable
fun PlaceSearch(vm: PlanViewModel, allowHere: Boolean, onBack: () -> Unit, onMatch: ((io.github.elija7580.publit.data.GeocodeMatch) -> Unit)? = null,
                saved: List<io.github.elija7580.publit.data.SavedPlace> = emptyList(), onSetRole: ((io.github.elija7580.publit.data.PlaceRole, io.github.elija7580.publit.data.SavedPlace) -> Unit)? = null,
                chooseOnMap: Boolean = false, onAppointment: ((io.github.elija7580.publit.data.CalendarAppointment) -> Unit)? = null,
                onPick: (Endpoint) -> Unit) {
    val ink = LocalInk.current
    // Upcoming calendar events with a clear place, when suggestions are on (read in Plan and Nearby; nothing is read here).
    val appointments by io.github.elija7580.publit.location.CalendarSuggestions.appointments.collectAsStateWithLifecycle()
    val calendarOn by io.github.elija7580.publit.location.CalendarSuggestions.enabled.collectAsStateWithLifecycle()
    val resolving by vm.resolving.collectAsStateWithLifecycle()
    // "Choose on map" (From and To of the planner, as iOS #67): the pinned point is picked like a search result.
    var onMap by remember { mutableStateOf(false) }
    if (onMap) { ChooseOnMapScreen(vm::mapStart, vm::addressAt, onBack = { onMap = false }) { onPick(it) }; return }
    BackHandler(onBack = onBack)
    var text by remember { mutableStateOf("") }
    val matches by vm.matches.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { vm.query(""); focus.requestFocus() }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
            OutlinedTextField(text, { text = it; vm.query(it) }, singleLine = true, placeholder = { Text(L10n.t("Search")) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = ""; vm.query("") }) { Icon(Icons.Filled.Close, L10n.t("Remove")) } },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                // The keyboard's search key takes the first suggestion, like tapping it.
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                    matches.firstOrNull()?.let { m ->
                        if (onMatch != null) onMatch(m) else onPick(Endpoint.At(m.name, LatLon(m.lat, m.lon)))
                    }
                }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus))
        }
        // "Set Home": the next place picked is saved as Home and used right away.
        var setting by remember { mutableStateOf<io.github.elija7580.publit.data.PlaceRole?>(null) }
        LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
            if (text.isBlank() && onMatch == null) {
                // Home and Work first, then the current location, other saved places (PlaceSearchView on iOS).
                io.github.elija7580.publit.data.PlaceRole.entries.forEach { role ->
                    val p = saved.firstOrNull { it.role == role }
                    item("role-" + role.name) {
                        Row(Modifier.fillMaxWidth().clickable {
                            if (p != null) onPick(Endpoint.At(role.title, p.coordinate)) else if (onSetRole != null) { setting = role; focus.requestFocus() }
                        }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (role == io.github.elija7580.publit.data.PlaceRole.WORK) Icons.Filled.Work else Icons.Filled.Home, null,
                                Modifier.size(34.dp).background(ink.fill, androidx.compose.foundation.shape.CircleShape).padding(7.dp))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(if (p != null) role.title else L10n.f("Set %@", role.title), fontWeight = FontWeight.SemiBold)
                                Text(p?.name ?: if (setting == role) L10n.t("Search for the place below.") else L10n.t("Not set"), color = ink.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            if (allowHere) item {
                Row(Modifier.fillMaxWidth().clickable { onPick(Endpoint.Here) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.MyLocation, null)
                    Spacer(Modifier.width(12.dp))
                    Text(L10n.t("Current location"), fontWeight = FontWeight.SemiBold)
                }
            }
            if (chooseOnMap && onMatch == null) item("chooseOnMap") {
                Row(Modifier.fillMaxWidth().clickable { onMap = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PinDrop, null)
                    Spacer(Modifier.width(12.dp))
                    Text(L10n.t("Choose on map"), fontWeight = FontWeight.SemiBold)
                }
            }
            if (text.isBlank() && onMatch == null && onAppointment != null && calendarOn && appointments.isNotEmpty()) {
                item("calendarHead") { Text(L10n.t("From your calendar").uppercase(), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
                items(appointments, key = { "cal" + it.id }) { a -> AppointmentRow(a, resolving == a.id) { onAppointment(a) } }
            }
            val others = saved.filter { it.role == null }
            if (text.isBlank() && onMatch == null && others.isNotEmpty()) {
                item("savedHead") { Text(L10n.t("Saved").uppercase(), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
                items(others, key = { "s" + it.id }) { f ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(Endpoint.At(f.name, f.coordinate)) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (f.isStop) modeIcon("BUS") else Icons.Filled.Star, null, tint = ink.muted)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(f.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            f.subtitle?.takeIf { it.isNotEmpty() }?.let { Text(it, color = ink.muted, fontSize = 13.sp, maxLines = 1) }
                        }
                    }
                }
            }
            items(matches, key = { it.id + it.lat + it.lon }) { m ->
                Row(Modifier.fillMaxWidth().clickable {
                    val role = setting
                    if (role != null && onSetRole != null) { onSetRole(role, io.github.elija7580.publit.data.SavedPlace.of(m)); setting = null; onPick(Endpoint.At(role.title, LatLon(m.lat, m.lon))) }
                    else if (onMatch != null) onMatch(m) else onPick(Endpoint.At(m.name, LatLon(m.lat, m.lon))) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (m.isStop) modeIcon("BUS") else Icons.Filled.Place, null, tint = ink.muted)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(m.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (m.subtitle.isNotEmpty()) Text(m.subtitle, color = ink.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Searched before (RecentSearchesSection on iOS): one tap searches again with current departures. */
@Composable
fun RecentSearches(vm: PlanViewModel) {
    val ink = LocalInk.current
    val recents by vm.recents.collectAsStateWithLifecycle()
    if (recents.isEmpty()) return
    Column(Modifier.padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L10n.t("Recently searched").uppercase(), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 16.dp))
            TextButton(onClick = vm::clearRecents) { Text(L10n.t("Clear history"), fontSize = 13.sp) }
        }
        Surface(shape = RoundedCornerShape(14.dp), color = ink.surface) {
            Column {
                recents.take(8).forEachIndexed { i, r ->
                    if (i > 0) HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(start = 52.dp))
                    Row(Modifier.fillMaxWidth().clickable { vm.route(r.from, r.to) }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.History, null, tint = ink.muted)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.to.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(L10n.f("From %@", r.from.title), color = ink.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { vm.removeRecent(r) }) { Icon(Icons.Filled.Close, L10n.t("Remove"), tint = ink.muted) }
                    }
                }
            }
        }
    }
}

/** "Remind me to get off" per ride (GetOffButton on iOS). */
@Composable
private fun GetOffCard(it: Itinerary) {
    val ink = LocalInk.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val N = io.github.elija7580.publit.notify.TripNotifications
    var tick by remember { mutableStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { tick++ }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
        Column {
            it.transitLegs.filter { l -> l.endTime > java.time.Instant.now() }.forEachIndexed { i, leg ->
                if (i > 0) HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(horizontal = 16.dp))
                val set = remember(tick) { N.isGetOffSet(ctx, leg) }
                Row(Modifier.fillMaxWidth().clickable {
                    if (!N.allowed(ctx)) {
                        if (android.os.Build.VERSION.SDK_INT >= 33) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        note = L10n.t("Notifications are off. Turn them on in Settings to get reminders."); return@clickable
                    }
                    val at = N.scheduleGetOff(ctx, leg)
                    note = if (at == null) L10n.t("This stop is less than two minutes away.") else L10n.t("Reminder set") + " – " + L10n.f("We'll notify you at %@.", Fmt.time(at, leg.to.tz))
                    tick++
                }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    LineBadge(leg); Spacer(Modifier.width(10.dp))
                    Text(if (set) L10n.t("Reminder set") else L10n.t("Remind me to get off"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(leg.to.name, color = ink.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                }
            }
            note?.let { n -> Text(n, color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) }
        }
    }
}

/** All rows on one clock (TimelineBar on iOS): rides coloured, walks thin grey, waits dotted. */
@Composable
fun TimelineBar(it: Itinerary, start: java.time.Instant, end: java.time.Instant) {
    val ink = LocalInk.current
    val total = (end.epochSecond - start.epochSecond).coerceAtLeast(60).toFloat()
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        fun x(t: java.time.Instant) = size.width * ((t.epochSecond - start.epochSecond) / total)
        val mid = size.height / 2
        var last: java.time.Instant? = null
        it.legs.forEach { l ->
            last?.let { p -> if (l.startTime > p) drawLine(ink.muted, androidx.compose.ui.geometry.Offset(x(p), mid), androidx.compose.ui.geometry.Offset(x(l.startTime), mid), 2f,
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4f, 6f))) }
            if (l.isTransit) drawRoundRect(lineStroke(l, ink.dark), androidx.compose.ui.geometry.Offset(x(l.startTime), 0f),
                androidx.compose.ui.geometry.Size((x(l.endTime) - x(l.startTime)).coerceAtLeast(4f), size.height), androidx.compose.ui.geometry.CornerRadius(6f))
            else drawLine(ink.hairline, androidx.compose.ui.geometry.Offset(x(l.startTime), mid), androidx.compose.ui.geometry.Offset(x(l.endTime), mid), 6f)
            last = l.endTime
        }
    }
}

/** "How to read connections" (ConnectionGuideView on iOS). */
@Composable
fun ConnectionGuide(onDismiss: () -> Unit) {
    val ink = LocalInk.current
    androidx.compose.material3.AlertDialog(onDismissRequest = onDismiss, confirmButton = { TextButton(onClick = onDismiss) { Text(L10n.t("Done")) } },
        title = { Text(L10n.t("How to read connections")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // "All rows use the same clock" no longer holds: each route's strip is its own time (build 115).
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(22.dp, 10.dp).background(ink.ink, RoundedCornerShape(3.dp))); Text(L10n.t("Ride"))
                    Box(Modifier.size(22.dp, 3.dp).background(ink.hairline)); Text(L10n.t("Walk"))
                    Text("···", color = ink.muted); Text(L10n.t("Wait"))
                }
                Text(L10n.t("The coloured blocks are rides. Thin grey sections are walking; dotted gaps are waiting between legs."))
                Text(L10n.t("This is a comparison, not live progress. Check the departure times, line names and change warnings."), color = ink.muted, fontSize = 13.sp)
            }
        })
}

/** A route or the loader in the results list: fades in, slides to its place and fades out with a short spring
 *  (iOS PlanView .animation(.snappy), Dec 2026); still with the system's "Remove animations". */
@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.animateRoute(): Modifier =
    if (rememberReduceMotion()) Modifier
    else Modifier.animateItem(fadeInSpec = androidx.compose.animation.core.tween(220),
        placementSpec = androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
        fadeOutSpec = androidx.compose.animation.core.tween(150))

/** Options, sort, the routes, other ways, earlier/later: shared by Plan and Go Now. */
private fun androidx.compose.foundation.lazy.LazyListScope.routeResults(state: PlanState, vm: PlanViewModel, ink: Ink, timelines: Boolean, onOptions: () -> Unit,
                                                                        onMap: (() -> Unit)? = null, onDay: (() -> Unit)? = null,
                                                                        modeTiles: Boolean = false) {
        item("options") {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(onClick = onOptions, shape = RoundedCornerShape(50), color = ink.fill, modifier = Modifier.weight(1f)) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Tune, null, Modifier.size(18.dp), tint = if (state.options.isDefault) ink.muted else ink.ink)
                        Spacer(Modifier.width(8.dp))
                        Text(L10n.t("Route options"), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(state.options.summary ?: L10n.t("All modes"), color = if (state.options.isDefault) ink.muted else ink.ink, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                }
                var sortMenu by remember { mutableStateOf(false) }
                Box {
                    Surface(onClick = { sortMenu = true }, shape = RoundedCornerShape(50), color = ink.fill) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(state.options.sort.effective.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        io.github.elija7580.publit.data.RouteSort.offered.forEach { o ->
                            DropdownMenuItem({ Text(o.title) }, { sortMenu = false; vm.setOptions(state.options.copy(sort = o)) })
                        }
                    }
                }
                // All routes on one map (the map key in Plan's bar on iOS): only with routes to show.
                if (onMap != null && !state.loading && state.routes.isNotEmpty()) Surface(onClick = onMap, shape = RoundedCornerShape(50), color = ink.fill) {
                    Icon(Icons.Filled.Map, L10n.t("Map"), Modifier.padding(horizontal = 12.dp, vertical = 10.dp).size(18.dp))
                }
                // The whole day's connections (not for "Last": it asks another question).
                if (onDay != null && !state.loading && state.routes.isNotEmpty() && !state.lastConnection) Surface(onClick = onDay, shape = RoundedCornerShape(50), color = ink.fill) {
                    Icon(Icons.Filled.CalendarMonth, L10n.t("Whole day"), Modifier.padding(horizontal = 12.dp, vertical = 10.dp).size(18.dp))
                }
            }
        }
        when {
            // Dec 2026, "smoother, less jerky": the loader fades in and out, new routes fade and slide into place
            // instead of appearing in one frame (off with "Remove animations").
            state.loading -> item("loading") {
                Box(animateRoute().fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ink.ink) }
            }
            // Only routes with a line (Publit#323), and none rides it: one tap back to every route.
            state.lineNotFound && state.error != null -> item("lineNotFound") {
                EmptyState(state.error, Icons.Filled.Tune, L10n.t("Later connections were searched too. Try another time, or show all routes.")) {
                    SoftButton(L10n.t("Show all routes")) { vm.setLine(null) }
                }
            }
            state.error != null -> item { Text(state.error, color = ink.muted, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
        if (!state.loading && state.note != null && state.routes.isNotEmpty()) item("note") {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (state.noteIsWalk) Icons.AutoMirrored.Filled.DirectionsWalk else Icons.Filled.DirectionsCar, null, tint = ink.muted, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(state.note, color = ink.muted, fontSize = 13.sp)
            }
        }
        // Earlier and later as centred buttons with the time they continue from (MoreRoutesButton, iOS build 115).
        val firstOut = state.routes.minByOrNull { r -> r.startTime }
        val lastOut = state.routes.maxByOrNull { r -> r.startTime }
        if (firstOut != null && state.previousCursor != null) item("earlier") {
            MoreRoutesButton(earlier = true, title = L10n.t("Earlier connections"),
                detail = L10n.f("Before %@", Fmt.time(firstOut.startTime, firstOut.legs.firstOrNull()?.from?.tz)), onClick = vm::earlier)
        }
        val rec = state.badges.entries.firstOrNull { io.github.elija7580.publit.data.SmartRouting.Badge.RECOMMENDED in it.value }?.key
        // Time order: a heading where the day changes, so connections tomorrow are not mistaken for today's.
        // The heading is the date itself ("Sun, 29 Nov", never "Yesterday") in the weekday's colour, and every
        // card of a list that spans days has a dot in that colour (iOS dayMarks, Publit#256).
        // Other orders (fastest, …) show the day on the card instead.
        val inTimeOrder = state.options.sort.effective == io.github.elija7580.publit.data.RouteSort.DEPARTURE
        val list = state.sorted
        val localDays = list.map { r -> Fmt.localDay(r.startTime, r.legs.firstOrNull()?.from?.tz) }
        val today = java.time.LocalDate.now()
        val marked = localDays.toSet().size > 1 || localDays.any { d -> d != today }
        list.forEachIndexed { i, r ->
            val tz = r.legs.firstOrNull()?.from?.tz
            val label = if (marked) Fmt.dayLabel(r.startTime, tz) else null
            val tint = if (marked) dayTint(localDays[i].dayOfWeek) else null
            if (inTimeOrder && label != null && tint != null && (i == 0 || localDays[i] != localDays[i - 1])) item("day-" + r.routeKey) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(50), color = tint.copy(alpha = 0.18f)) {
                        Text(label, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    HorizontalDivider(color = tint.copy(alpha = 0.4f), modifier = Modifier.weight(1f))
                }
            }
            item(r.routeKey) {
                Box(animateRoute()) {
                RouteCard(r, state.badges[r.routeKey].orEmpty(),
                    if (r.routeKey == rec) io.github.elija7580.publit.data.SmartRouting.reason(r, state.routes) else null, timelines,
                    leave = state.from == Endpoint.Here && state.time == null && !state.lastConnection, day = if (inTimeOrder) null else label,
                    dayTint = tint, wait = state.waits[r.routeKey],
                    via = if (state.vias.isEmpty()) null else io.github.elija7580.publit.data.PlanVia.timedLine(state.vias, r)) { vm.open(r) }
                }
            }
            // Area search (Publit#223): the stop to be picked up at, shared in one tap (iOS AreaMeetingRow).
            state.meeting(r)?.let { m -> item("meet-" + r.routeKey) {
                val place = (if (m.side == io.github.elija7580.publit.data.AreaPlan.Side.START) state.from.title else state.to?.title) ?: ""
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(io.github.elija7580.publit.data.AreaPlan.line(m, place), color = ink.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        val text = io.github.elija7580.publit.data.AreaPlan.shareText(m, place)
                        ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), null))
                    }) { Icon(Icons.Filled.Share, L10n.t(if (m.side == io.github.elija7580.publit.data.AreaPlan.Side.START) "Share drop-off stop" else "Share pick-up stop")) }
                }
            } }
        }
        // Transit next to walking, cycling and driving the whole way, each with its time (iOS PlanModeTiles),
        // under the routes so the first route stays in view after a search.
        if (modeTiles && state.street.isNotEmpty()) item("modeTiles") {
            val best = state.routes.filter { r -> !r.isDirect && !r.isCancelled }.minOfOrNull { r -> r.duration }
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeTile(Icons.Filled.Tram, L10n.t("Transit"), best, selected = true, modifier = Modifier.weight(1f), onClick = null)
                state.street.forEach { c ->
                    ModeTile(when (c.mode) { "BIKE" -> Icons.AutoMirrored.Filled.DirectionsBike; "CAR" -> Icons.Filled.DirectionsCar; else -> Icons.AutoMirrored.Filled.DirectionsWalk },
                        L10n.t(when (c.mode) { "BIKE" -> "Bike"; "CAR" -> "Car"; else -> "Walk" }), c.duration, selected = false, modifier = Modifier.weight(1f)) { vm.open(c.itinerary) }
                }
            }
        }
        if (!modeTiles && state.street.isNotEmpty()) item("street") {
            Text(L10n.t("Other ways").uppercase(), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 28.dp, bottom = 6.dp))
            val best = state.routes.filter { r -> !r.isDirect && !r.isCancelled }.minOfOrNull { r -> r.duration }
            Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
                Column {
                    state.street.forEachIndexed { i, c ->
                        if (i > 0) HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(horizontal = 16.dp))
                        Row(Modifier.fillMaxWidth().clickable { vm.open(c.itinerary) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(when (c.mode) { "BIKE" -> Icons.AutoMirrored.Filled.DirectionsBike; "CAR" -> Icons.Filled.DirectionsCar; else -> Icons.AutoMirrored.Filled.DirectionsWalk }, null, tint = ink.muted)
                            Spacer(Modifier.width(10.dp))
                            Text(L10n.t(when (c.mode) { "BIKE" -> "Bike"; "CAR" -> "Car"; else -> "Walk" }), modifier = Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(Fmt.duration(c.duration) + (c.distance?.let { " · " + Fmt.distance(it) } ?: ""), color = ink.muted)
                                best?.let { b ->
                                    val diff = (c.duration - b) / 60
                                    Text(when { kotlin.math.abs(diff) <= 2 -> L10n.t("About as fast"); diff < 0 -> L10n.f("%@ faster", io.github.elija7580.publit.core.Fmt.duration(-diff * 60)); else -> L10n.f("%@ slower", io.github.elija7580.publit.core.Fmt.duration(diff * 60)) },
                                        fontSize = 12.sp, color = if (diff < -2) ink.live else ink.muted)
                                }
                            }
                        }
                    }
                }
            }
            if (state.street.any { it.mode == "CAR" }) Text(L10n.t("Driving times are without traffic and parking."), color = ink.muted, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp))
        }
        if (state.street.isEmpty()) state.walkOnly?.let { w -> item("walk") {
            Row(Modifier.fillMaxWidth().clickable { vm.open(w) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null, tint = ink.muted)
                Spacer(Modifier.width(8.dp))
                Text(L10n.f("%@ walk", Fmt.duration(w.duration)), color = ink.muted)
            }
        } }
        if (lastOut != null && state.nextCursor != null && !state.lastConnection) item("later") {
            MoreRoutesButton(earlier = false, title = L10n.t("Later connections"),
                detail = L10n.f("After %@", Fmt.time(lastOut.startTime, lastOut.legs.firstOrNull()?.from?.tz)), onClick = vm::later)
        }
    }

/**
 * Nearby → "Where to now?", Home, Work (GoNowView on iOS): the best ways from here, leaving now,
 * with the route options, a map of the routes, other ways and later connections.
 */
@Composable
fun GoNowScreen(vm: PlanViewModel, onBack: () -> Unit, saved: List<io.github.elija7580.publit.data.SavedPlace> = emptyList(),
                onSetRole: ((io.github.elija7580.publit.data.PlaceRole, io.github.elija7580.publit.data.SavedPlace) -> Unit)? = null,
                actions: @Composable (Itinerary, String, String) -> Unit = { _, _, _ -> }) {
    val ink = LocalInk.current
    val state by vm.state.collectAsStateWithLifecycle()
    var options by remember { mutableStateOf(false) }
    var change by remember { mutableStateOf<LegChange?>(null) }
    var searching by remember { mutableStateOf(state.to == null) }
    val timelines = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("publit", android.content.Context.MODE_PRIVATE).getBoolean("showTimelines", true)
    val opened = state.opened
    when {
        options -> { BackHandler { options = false }; RouteOptionsScreen(state.options, onDone = { vm.setOptions(it); options = false }) }
        searching -> PlaceSearch(vm, allowHere = false, onBack = { if (state.to == null) onBack() else searching = false }, saved = saved, onSetRole = onSetRole) { e ->
            vm.route(Endpoint.Here, e); searching = false
        }
        opened != null && change != null -> RouteChangeScreen(vm, opened, change!!, onBack = { change = null }) { built -> change = null; vm.open(built) }
        opened != null -> { BackHandler { vm.open(null) }; ItineraryDetail(opened, { vm.open(null) }, top = { ViaPassageRows(state.vias, opened) }, tickets = { ConnectionTickets(opened) }, bar = { actions(opened, L10n.t("Current location"), state.to?.title ?: "") },
            onChange = { change = it }, findEarlier = { r -> vm.catchEarlier(r) }, onOpen = { vm.open(it) },
            shift = if (opened.id.startsWith("built|")) vm.shiftSearch else null, onShifted = { vm.open(it) }) }
        else -> {
            BackHandler(onBack = onBack)
            LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                item("head") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back")) }
                        Text(state.to?.title ?: L10n.t("Route"), fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).clickable { searching = true })
                    }
                }
                (state.badges.entries.firstOrNull { io.github.elija7580.publit.data.SmartRouting.Badge.RECOMMENDED in it.value }?.key
                    ?.let { k -> state.routes.firstOrNull { it.routeKey == k } } ?: state.sorted.firstOrNull { !it.isDirect })?.let { first -> item("map") {
                    MapHero(L10n.t("Routes"), state.to?.title ?: L10n.t("Route")) { m, _ -> RouteMap(first, m) }
                } }
                item("coverage") {
                    val to = (state.to as? Endpoint.At)?.point
                    CoverageBanner(io.github.elija7580.publit.data.CoverageGuide.notices(vm.lastFix, to))
                }
                item("from") {
                    Text(L10n.t("From your location").uppercase(), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 28.dp))
                }
                routeResults(state, vm, ink, timelines, onOptions = { options = true })
            }
        }
    }
}

/** One colour per weekday, the same in every list (iOS DayTint): Monday blue … Sunday red. */
internal fun dayTint(day: java.time.DayOfWeek): androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color(when (day) {
    java.time.DayOfWeek.MONDAY -> 0xFF0A84FF
    java.time.DayOfWeek.TUESDAY -> 0xFF40C8E0
    java.time.DayOfWeek.WEDNESDAY -> 0xFF30D158
    java.time.DayOfWeek.THURSDAY -> 0xFFFF9F0A
    java.time.DayOfWeek.FRIDAY -> 0xFFBF5AF2
    java.time.DayOfWeek.SATURDAY -> 0xFFFF375F
    java.time.DayOfWeek.SUNDAY -> 0xFFFF453A
})

/** One chip of the Plan form's options row (iOS PlanOptionChip): a fill capsule, ink when set. */
@Composable
private fun OptionChip(title: String, active: Boolean, onClick: () -> Unit) {
    val ink = LocalInk.current
    Surface(onClick = onClick, shape = RoundedCornerShape(50), color = if (active) ink.ink else ink.fill,
        contentColor = if (active) ink.onInk else ink.ink, modifier = Modifier.heightIn(min = 36.dp)) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

/** One tile of the mode row: symbol and time; transit is the list itself (selected), the others open their route. */
@Composable
private fun ModeTile(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, seconds: Int?, selected: Boolean,
                     modifier: Modifier = Modifier, onClick: (() -> Unit)?) {
    val ink = LocalInk.current
    val time = seconds?.let { Fmt.duration(it) } ?: "–"
    Surface(onClick = { onClick?.invoke() }, enabled = onClick != null, shape = RoundedCornerShape(14.dp), color = if (selected) ink.ink else ink.fill,
        contentColor = if (selected) ink.onInk else ink.ink, modifier = modifier.heightIn(min = 40.dp).semantics { contentDescription = "$title, $time" }) {
        // Icon and time on one line: the tiles stay low so the first route is still in view.
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp))
            Text(" " + time, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/**
 * The Plan form's options in one row of chips (iOS PlanOptionsRow, Dec 2026): "Anywhere nearby" (a radius for start
 * and destination, Publit#223; set, it shows the radius in ink), then the one-tap filters (iOS PlanQuickFilters).
 * Before, two tiles under Via and a second filter row above the routes. "Plan in sections" moved into the card.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PlanOptionsRow(state: PlanState, vm: PlanViewModel) {
    val ink = LocalInk.current
    var choosing by remember { mutableStateOf(false) }
    var filterMenu by remember { mutableStateOf(false) }
    // "Only routes with this line" (Publit#323): the line is typed in a dialog.
    var askingLine by remember { mutableStateOf(false) }
    var lineDraft by remember { mutableStateOf("") }
    val summary = when {
        state.fromRadiusKm == null && state.toRadiusKm == null -> L10n.t("Exact place")
        state.fromRadiusKm == null -> L10n.f("Destination: %lld km", state.toRadiusKm!!)
        state.toRadiusKm == null -> L10n.f("Start: %lld km", state.fromRadiusKm!!)
        else -> L10n.f("Start: %lld km", state.fromRadiusKm!!) + " · " + L10n.f("Destination: %lld km", state.toRadiusKm!!)
    }
    // Wrapped onto lines (Dec 2026, as iOS): in one scrolling row most filters were off screen.
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OptionChip(if (state.isAreaSearch) summary else L10n.t("Anywhere nearby"), state.isAreaSearch) { choosing = true }
        // Dec 2026 (as iOS): one "Filters" menu with a tick per filter, the ones that are on as ink chips with an x.
        // All six as chips either ran off a scrolling row or, wrapped, pushed the routes below the fold.
        val all = io.github.elija7580.publit.data.PlanQuickFilter.entries
        val on = all.filter { it.isOn(state.options) }
        Box {
            val count = on.size + (if (state.line != null) 1 else 0)
            OptionChip(if (count == 0) L10n.t("Filters") else L10n.t("Filters") + " · " + count, false) { filterMenu = true }
            androidx.compose.material3.DropdownMenu(expanded = filterMenu, onDismissRequest = { filterMenu = false }) {
                all.forEach { f ->
                    val checked = f.isOn(state.options)
                    androidx.compose.material3.DropdownMenuItem(text = { Text(f.title) },
                        trailingIcon = { if (checked) Icon(Icons.Filled.Check, null, tint = ink.ink, modifier = Modifier.size(18.dp)) },
                        onClick = { vm.setOptions(f.toggled(state.options)) })
                }
                androidx.compose.material3.HorizontalDivider()
                // Wish #48: ride the line the rider knows works ("Bus 4"), not what the router prefers.
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(state.line?.let { L10n.f("Line %@", it) } ?: L10n.t("Only routes with this line")) },
                    onClick = { filterMenu = false; lineDraft = state.line ?: ""; askingLine = true })
            }
        }
        on.forEach { f -> OptionChip(f.title + "  ✕", true) { vm.setOptions(f.toggled(state.options)) } }
        state.line?.let { line -> OptionChip(L10n.f("Line %@", line) + "  ✕", true) { vm.setLine(null) } }
    }
    if (askingLine) androidx.compose.material3.AlertDialog(onDismissRequest = { askingLine = false },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { askingLine = false; vm.setLine(lineDraft) }) { Text(L10n.t("Show routes")) }
        },
        dismissButton = {
            Row {
                if (state.line != null) androidx.compose.material3.TextButton(onClick = { askingLine = false; vm.setLine(null) }) { Text(L10n.t("Show all routes")) }
                androidx.compose.material3.TextButton(onClick = { askingLine = false }) { Text(L10n.t("Cancel")) }
            }
        },
        title = { Text(L10n.t("Only routes with this line")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(L10n.t("Plan lists only routes that ride this line."), color = ink.muted, fontSize = 14.sp)
                androidx.compose.material3.OutlinedTextField(value = lineDraft, onValueChange = { lineDraft = it.take(io.github.elija7580.publit.data.RouteLineFilter.MAX_LENGTH) },
                    singleLine = true, placeholder = { Text(L10n.t("Line, e.g. 4 or U3")) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { askingLine = false; vm.setLine(lineDraft) }),
                    modifier = Modifier.fillMaxWidth())
            }
        })
    if (choosing) androidx.compose.material3.AlertDialog(onDismissRequest = { choosing = false },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { choosing = false }) { Text(L10n.t("Done")) } },
        title = { Text(L10n.t("Anywhere nearby")) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                listOf(true to L10n.t("Destination"), false to L10n.t("Start")).forEach { (destination, title) ->
                    Text(title.uppercase(), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                    val current = if (destination) state.toRadiusKm else state.fromRadiusKm
                    (listOf<Int?>(null) + io.github.elija7580.publit.data.AreaPlan.radiusChoices).forEach { km ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !destination || state.to != null) { vm.setRadius(destination, km) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(km?.let { L10n.f("Within %lld km", it) } ?: L10n.t("Exact place"), modifier = Modifier.weight(1f))
                            if (km == current) Icon(Icons.Filled.Check, null, tint = ink.ink, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        })
}

