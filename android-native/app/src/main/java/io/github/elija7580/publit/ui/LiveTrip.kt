package io.github.elija7580.publit.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.*

/**
 * The live trip (LiveTripView on iOS): the map is the screen; the stages and their details sit in a
 * panel pulled up over it. The strip and the pager pick a stage; "Trip overview" shows the whole trip.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveTripScreen(client: TransitousClient, store: TripStore, trip: SavedTrip, error: String?, onBack: () -> Unit,
                   onDetails: (() -> Unit)? = null, tickets: (@Composable () -> Unit)? = null,
                   failedAt: Instant? = null, loading: Boolean = false, onRefresh: (() -> Unit)? = null,
                   onPlanFromVehicle: ((Leg, String) -> Unit)? = null) {
    val ink = LocalInk.current
    val ctx = LocalContext.current
    val app = ctx.applicationContext as io.github.elija7580.publit.PublitApplication
    val prefs = remember { ctx.getSharedPreferences("publit", android.content.Context.MODE_PRIVATE) }
    var voice by remember { mutableStateOf(prefs.getBoolean("guideVoice", false)) }
    var mapBase by remember { mutableStateOf(prefs.getString("mapBase", "muted") ?: "muted") }
    val now by produceState(Instant.now()) { while (true) { value = Instant.now(); delay(if (ctx.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true) 30_000 else 15_000) } }
    var fix by remember { mutableStateOf<io.github.elija7580.publit.location.Fix?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (app.location.access() != io.github.elija7580.publit.location.LocationAccess.NOT_ASKED) app.location.fixes.collect { fix = it }
        }
    }
    DisposableEffect(Unit) { onDispose { io.github.elija7580.publit.notify.GuideVoice.stop() } }

    val it = trip.itinerary
    // A recent, precise fix only: an old one would put you at the wrong stop.
    val here = fix?.takeIf { f -> (f.accuracy ?: 0f) < 200f }?.coordinate
    val steps = remember(it) { TripGuide.steps(it) }
    val live = TripGuide.current(steps, it, now, here)
    var picked by remember { mutableStateOf<Int?>(null) }
    var overview by remember { mutableStateOf(false) }
    LaunchedEffect(live) { picked?.let { p -> if (p <= live) picked = null } }
    // A stage picked by hand may no longer exist after a new route ("Switch") or a live refresh with fewer legs.
    val index = (picked ?: live).coerceIn(0, steps.lastIndex)
    val step = steps[index]
    val leg = it.legs[step.legIndex]
    // On board your own fix (laid onto the line) says where you are; else the clock does.
    val rideFix = if (step.kind == GuideStep.Kind.RIDE || step.kind == GuideStep.Kind.WAIT) RideLead.position(leg, now, here) else null
    val ride = rideFix?.progress
    val check = if (index == live) TripGuide.check(step, it, now, here, fix?.accuracy?.toDouble() ?: 50.0) else TripGuide.Check.FINE
    val risk = if (index == live && SmartRouting.isEnabled) SmartRouting.changeAtRisk(it, now) else null
    val cancelled = it.isCancelled && it.endTime > now
    // "Wrong vehicle?" / "Missed your stop?" from the ride watch (iOS RideCheckRow, Publit#273): replaces the general card.
    val rideNotices by io.github.elija7580.publit.notify.RideWatch.notices.collectAsState()
    val rideNotice = rideNotices[trip.id]
    // Caught an earlier or later run than planned: the trip follows it now (iOS RunSwitchRow, Publit#306).
    val runSwitches by io.github.elija7580.publit.notify.RunSwitchWatch.switched.collectAsState()
    val runSwitch = io.github.elija7580.publit.notify.RunSwitchWatch.notice(runSwitches, trip.id, now)
    val wrongMessage = when {
        check == TripGuide.Check.OFF_ROUTE -> L10n.t("You seem to be off the route.")
        check == TripGuide.Check.MISSED -> L10n.t("Missed it?")
        cancelled -> L10n.t("Connection cancelled")
        risk != null -> (if (risk.isEstimate) L10n.f("Your change at %@ may not work.", risk.stopName)
            else L10n.f("Your change at %@ may not work (%lld %%).", risk.stopName, risk.percent)) +
            (SmartRouting.backup(risk.outgoing)?.let { b -> " " + L10n.f("Backup: %@ at %@", b.leg.lineName, Fmt.time(b.leg.startTime, b.leg.from.tz)) } ?: "")
        else -> null
    }
    // Nothing wrong and walking to a ride: one quiet look from here whether another stop or an earlier
    // vehicle arrives clearly sooner (iOS FasterWay, Publit#110). Asked once per walk, not as you move;
    // what is shown is decided on every redraw, so a route that has left or no longer beats the trip drops out.
    val fasterKey = if (index == live && wrongMessage == null && here != null && TripAlternative.worthLooking(step, it, now)) "${trip.id}|${step.id}" else ""
    var fasterLook by remember { mutableStateOf("" to emptyList<Itinerary>()) }
    LaunchedEffect(fasterKey) {
        if (fasterKey.isEmpty() || fasterKey == fasterLook.first) return@LaunchedEffect
        val from = here ?: return@LaunchedEffect
        val dest = it.legs.lastOrNull()?.to ?: return@LaunchedEffect
        fasterLook = fasterKey to emptyList()
        val found = try {
            val o = RouteOptions.load(prefs)
            client.plan(from, dest.coordinate, null, false, o.maxWalkMinutes * 60, options = o).itineraries
        } catch (e: kotlinx.coroutines.CancellationException) {
            // The walk ended meanwhile: the next walk, or this one again, may ask anew.
            fasterLook = "" to emptyList()
            throw e
        } catch (e: Exception) {
            null
        }
        fasterLook = if (found == null) "" to emptyList() else fasterKey to found
    }
    val fasterWays = if (fasterKey.isNotEmpty() && fasterLook.first == fasterKey) TripAlternative.faster(fasterLook.second, it, now) else emptyList()
    // Each cue once: a short vibration, and the words: read out by TalkBack when it is on (Publit#300),
    // otherwise spoken when spoken directions are on.
    val announced = remember { HashSet<String>() }
    val cue = if (index == live) TripGuide.cue(step, it, now, ride) else null
    val cueView = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(cue?.key) {
        val c = cue ?: return@LaunchedEffect
        if (!announced.add(c.key)) return@LaunchedEffect
        if (announced.size > 1) runCatching {
            val v = ctx.getSystemService(android.os.Vibrator::class.java)
            v?.vibrate(android.os.VibrationEffect.createOneShot(if (c.kind == GuideCue.Kind.GET_OFF) 400 else 150, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        }
        val talkBack = ctx.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            ?.let { m -> m.isEnabled && m.isTouchExplorationEnabled } == true
        when (GuideCueSpeaker.choose(screenReaderRunning = talkBack, spokenDirections = voice)) {
            // What is on screen when the live trip opens, TalkBack reads by itself.
            GuideCueSpeaker.SCREEN_READER -> if (announced.size > 1) cueView.announceForAccessibility(c.text)
            GuideCueSpeaker.GUIDE_VOICE -> io.github.elija7580.publit.notify.GuideVoice.say(ctx, c.text)
            GuideCueSpeaker.NOBODY -> {}
        }
    }
    // At the destination the trip ends by itself.
    val finished = steps[live].kind == GuideStep.Kind.ARRIVE && TripGuide.isFinished(it, now, here)
    LaunchedEffect(finished) { if (finished) TripSession.stop(ctx, store, trip) }
    // The get-off alert by location runs while the app is in front to start it (Android may not start it later).
    LaunchedEffect(trip.id) { io.github.elija7580.publit.notify.GetOffService.sync(ctx) }

    // On board (your fix lies on the line) your own dot is the vehicle: a second, estimated marker
    // beside it (straight between stops, or from the timetable) only looks like another bus (iOS 7104c05).
    val vehicle = if (step.kind == GuideStep.Kind.RIDE && rideFix != null && !rideFix.fromGps) TripProgress.position(rideFix.progress, leg.allStops, leg.legGeometry?.mapPoints.orEmpty()) else null
    val shown: Int? = if (overview) null else index
    fun show(i: Int?) { if (i == null) overview = true else { overview = false; picked = if (i == live) null else i } }

    var turnMap by remember { mutableStateOf(prefs.getBoolean("guideTurnMap", false)) }
    // On a walk you are on: the next turn over the map, and "Follow my location" after moving the map (iOS #66).
    val liveWalk = index == live && !overview && step.kind == GuideStep.Kind.WALK
    val walkRoute = remember(leg, liveWalk) { if (liveWalk) WalkRoute(leg) else null }
    val walkPos = walkRoute?.livePosition(here, true)
    val nextTurn = walkPos?.let { p -> walkRoute.maneuvers.getOrNull(p.index + 1)?.let { m -> m to p.toNext } }
    var movedByHand by remember { mutableStateOf(false) }
    var recenter by remember { mutableStateOf(0) }
    LaunchedEffect(index, overview) { movedByHand = false }
    val heading by io.github.elija7580.publit.location.rememberHeading()
    // Layout A (iOS #170): the stage card and, under it, the next change, always in view; the stage strip is gone,
    // the timeline in the sheet shows every stage and change.
    // Exit numbers for the change rows ("Exit B2") arrive from OpenStreetMap a moment later.
    val changeExits by produceState(false, it.id) { value = StationExits.load(it) }
    // How current the times are, always in view over the tiles (a tap loads them again; iOS Publit#258).
    val freshness = if (it.transitLegs.isEmpty()) null
        else LiveGlance.freshness(trip.refreshedAt, trip.savedAt, failedAt, LiveGlance.hasLiveTimes(it), now)
    // Tiles (iOS Publit#353): start, each ride, each change, arrival; the ride and change cards under the stage card are gone.
    val tiles = remember(steps) { TripTile.tiles(steps) }
    val liveRide: TripProgress? = if (steps[live].kind != GuideStep.Kind.RIDE) null
        else if (steps[live] == step) ride else RideLead.position(it.legs[steps[live].legIndex], now, here)?.progress
    val sheet = rememberBottomSheetScaffoldState()
    val sheetScope = androidx.compose.runtime.rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    // The cards grow with the text size (200 %: twice as high), the sheet's resting height with them (Publit#245).
    val peek = io.github.elija7580.publit.data.LiveTripText.peekHeight(androidx.compose.ui.platform.LocalDensity.current.fontScale, false).dp +
        (if (freshness != null) 30.dp else 0.dp)
    BottomSheetScaffold(
        scaffoldState = sheet,
        sheetPeekHeight = peek,
        sheetContainerColor = ink.ground,
        sheetShadowElevation = 8.dp,
        sheetContent = {
            Column(Modifier.fillMaxHeight(0.88f)) {
                freshness?.let { f -> FreshnessLine(f, loading) { onRefresh?.invoke() }; Spacer(Modifier.height(8.dp)) }
                TilePager(steps, tiles, it, trip.toName, live, now, liveRide, shown) { i -> show(i) }
                Spacer(Modifier.height(10.dp))
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
                    if (runSwitch != null) item("runswitch") { RunSwitchCard(store, trip, runSwitch) }
                    if (rideNotice != null) item("ridecheck") {
                        RideCheckCard(client, store, trip, rideNotice, here, onPlanFromVehicle)
                    } else if (wrongMessage != null) item("wrong") {
                        AlternativesCard(client, store, trip, wrongMessage, risk?.incoming?.to?.coordinate ?: here)
                    } else if (fasterWays.isNotEmpty()) item("faster") {
                        AlternativesCard(client, store, trip, L10n.t("Faster"), here, offered = fasterWays)
                    }
                    if (!overview) item("stage") {
                        Section(null) {
                            when (step.kind) {
                                GuideStep.Kind.WALK -> WalkStage(it, step.legIndex, trip.toName, now, here, index == live) {
                                    // Wish #49 (Publit#322): the way on the map. On the walk you are on the map follows
                                    // you and turns with you (the menu's "Turn the map with you"); the sheet goes down.
                                    overview = false
                                    if (index == live) { turnMap = true; prefs.edit().putBoolean("guideTurnMap", true).apply(); movedByHand = false; recenter++ }
                                    sheetScope.launch { sheet.bottomSheetState.partialExpand() }
                                }
                                GuideStep.Kind.WAIT -> WaitStage(it, step.legIndex, now)
                                GuideStep.Kind.RIDE -> RideStage(it, step.legIndex, now, ride ?: TripProgress.NotStarted, rideFix?.fromLastFix == true)
                                GuideStep.Kind.ARRIVE -> ArriveStage(it, trip.toName, now, here) { TripSession.stop(ctx, store, trip) }
                            }
                            if (step.kind == GuideStep.Kind.WAIT || step.kind == GuideStep.Kind.RIDE) tickets?.invoke()
                        }
                    }
                    if (!overview && step.kind == GuideStep.Kind.RIDE) item("stops") {
                        // The change after this ride where it happens: under the stop you get off at, then the next
                        // line and its stops (iOS "Stops and change", Publit#340).
                        val nextRide = (step.legIndex + 1 until it.legs.size).firstOrNull { j -> it.legs[j].isTransit }
                        val change = key(changeExits) { nextRide?.let { j -> LiveChange.of(it, j) } }
                        Section(L10n.t(if (change != null) "Stops and change" else "Stops")) {
                            val stops = leg.allStops
                            val p = ride ?: TripProgress.NotStarted
                            stops.forEachIndexed { i, s -> GuideStopRow(s, stopState(i, p, stops.size), i == 0, i == stops.lastIndex, lineStroke(leg, ink.dark)) }
                            if (nextRide != null && change != null) {
                                val next = it.legs[nextRide]
                                val color = lineStroke(next, ink.dark)
                                DiagramRow(null, top = Rail.DOTS, bottom = Rail.DOTS, node = RailNode.NONE, color = color, done = false) {
                                    LiveChangeRow(change, false) {
                                        steps.indexOfFirst { s -> s.kind == GuideStep.Kind.WAIT && s.legIndex == nextRide }.takeIf { i -> i >= 0 }?.let { i -> show(i) }
                                    }
                                }
                                Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    LineBadge(next)
                                    next.shownDirection?.let { d -> Text(L10n.f("Towards %@", d), fontWeight = FontWeight.SemiBold, maxLines = 1) }
                                }
                                val nextStops = next.allStops
                                nextStops.forEachIndexed { i, s -> GuideStopRow(s, StopMark.AHEAD, i == 0, i == nextStops.lastIndex, color) }
                            }
                        }
                    }
                    // The whole trip as one line like ÖBB Scotty (iOS TripLineDiagram, Dec 2026); a tap shows that stage.
                    item("timeline") {
                        Section(L10n.t("Trip overview")) {
                            TripLineDiagram(it, steps, live, shown, trip.toName,
                                liveRide, changeExits) { i -> show(i) }
                        }
                    }
                    if (onDetails != null) item("details") {
                        Section(null) {
                            Row(Modifier.fillMaxWidth().clickable(onClick = onDetails).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Filled.List, null); Spacer(Modifier.width(10.dp)); Text(L10n.t("Route details"))
                            }
                        }
                        trip.refreshedAt?.let { r -> Text(L10n.f("Updated %@", Fmt.time(r)), color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp)) }
                        error?.let { e -> Text(e, color = ink.delay, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 28.dp)) }
                    }
                }
            }
        },
    ) { inner ->
        Box(Modifier.fillMaxSize()) {
            GuideMap(it, steps, live, shown, vehicle, if (index == live) here else null, mapBase,
                follow = if (turnMap && index == live && here != null && heading != null && step.kind == GuideStep.Kind.WALK) here to heading!! else null, modifier = Modifier.fillMaxSize(), bottomInset = peek,
                // Walking navigation: on the walk you are on and near its path the map goes with you;
                // every other stage starts on its own place (the change, the ride), not on you.
                walkWith = if (liveWalk && walkPos != null && !turnMap && !movedByHand) here else null,
                recenter = recenter, onUserMove = { movedByHand = true })
            Column(Modifier.statusBarsPadding().padding(top = 60.dp, start = 8.dp, end = 8.dp).fillMaxWidth()) {
                nextTurn?.let { (m, meters) -> TurnCard(maneuverIcon(m.kind), meters, m.instruction(walkTarget(it, step.legIndex, trip.toName))) }
                Column(Modifier.align(Alignment.End).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Spoken directions, the same switch as in the menu.
                    RoundKey(if (voice) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        L10n.t(if (voice) "Turn off spoken directions" else "Turn on spoken directions")) {
                        voice = !voice; prefs.edit().putBoolean("guideVoice", voice).apply()
                        if (!voice) io.github.elija7580.publit.notify.GuideVoice.stop() else cue?.let { c -> io.github.elija7580.publit.notify.GuideVoice.say(ctx, c.text) }
                    }
                    if (liveWalk && !turnMap && movedByHand && here != null)
                        RoundKey(Icons.Filled.NearMe, L10n.t("Follow my location")) { recenter++; movedByHand = false }
                }
            }
            // Looking at another stage or the whole trip: one tap back to where you are (as on iOS).
            if (picked != null || overview) Surface(onClick = { picked = null; overview = false }, shape = RoundedCornerShape(50), color = ink.ink, contentColor = ink.onInk,
                shadowElevation = 6.dp, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = inner.calculateBottomPadding() + 14.dp)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(L10n.t("Back to now"), fontWeight = FontWeight.SemiBold)
                }
            }
            Row(Modifier.statusBarsPadding().padding(8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RoundKey(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Minimize"), onBack)
                Spacer(Modifier.width(8.dp))
                // The destination takes all the room up to the keys on the right; it was cut at half the width
                // ("Flughafen M…") because an empty spacer shared the space with it (Publit#245).
                Box(Modifier.weight(1f)) {
                    Surface(shape = RoundedCornerShape(20.dp), color = ink.surface, shadowElevation = 3.dp) {
                        Text(trip.toName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
                RoundKey(if (overview || picked != null) Icons.Filled.MyLocation else Icons.Filled.Route,
                    L10n.t(if (overview || picked != null) "Back to now" else "Trip overview")) {
                    if (overview || picked != null) { picked = null; overview = false } else overview = true
                }
                Spacer(Modifier.width(8.dp))
                Box {
                    RoundKey(Icons.Filled.MoreHoriz, L10n.t("More")) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(L10n.t(if (voice) "Turn off spoken directions" else "Turn on spoken directions")) },
                            leadingIcon = { Icon(if (voice) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff, null) },
                            onClick = {
                                menu = false; voice = !voice; prefs.edit().putBoolean("guideVoice", voice).apply()
                                if (!voice) io.github.elija7580.publit.notify.GuideVoice.stop() else cue?.let { c -> io.github.elija7580.publit.notify.GuideVoice.say(ctx, c.text) }
                            })
                        DropdownMenuItem(text = { Text(L10n.t(if (turnMap) "Stop turning the map" else "Turn the map with you")) },
                            leadingIcon = { Icon(Icons.Filled.Explore, null) },
                            onClick = { menu = false; turnMap = !turnMap; prefs.edit().putBoolean("guideTurnMap", turnMap).apply() })
                        listOf("muted" to "Transit", "standard" to "Standard", "satellite" to "Satellite").forEach { (k, t) ->
                            DropdownMenuItem(text = { Text(L10n.t(t)) }, leadingIcon = { Icon(Icons.Filled.Map, null) },
                                trailingIcon = { if (mapBase == k) Icon(Icons.Filled.Check, null) },
                                onClick = { mapBase = k; prefs.edit().putString("mapBase", k).apply(); menu = false })
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text(L10n.t("End trip"), color = ink.danger) }, leadingIcon = { Icon(Icons.Filled.StopCircle, null, tint = ink.danger) },
                            onClick = { menu = false; TripSession.stop(ctx, store, trip) })
                    }
                }
            }
        }
    }
}

/** The next turn over the walking map: arrow, metres to go and the instruction (TurnCard on iOS). */
@Composable
private fun TurnCard(icon: androidx.compose.ui.graphics.vector.ImageVector, meters: Double?, text: String) {
    val ink = LocalInk.current
    Surface(shape = RoundedCornerShape(14.dp), color = ink.surface, shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(32.dp)); Spacer(Modifier.width(10.dp))
            Column {
                meters?.let { m -> Text(Fmt.distance(m), fontWeight = FontWeight.Bold, fontSize = 17.sp) }
                Text(text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun RoundKey(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val ink = LocalInk.current
    Surface(onClick = onClick, shape = CircleShape, color = ink.surface, shadowElevation = 3.dp, modifier = Modifier.size(44.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label) }
    }
}

@Composable
private fun Section(title: String?, content: @Composable ColumnScope.() -> Unit) {
    val ink = LocalInk.current
    Column(Modifier.padding(horizontal = 12.dp)) {
        title?.let { Text(it.uppercase(), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)) }
        Surface(shape = RoundedCornerShape(14.dp), color = ink.surface, modifier = Modifier.fillMaxWidth()) { Column(content = content) }
    }
}

/** What the stage is about, with a place (StageStrip.label on iOS). */
private fun stageLabel(step: GuideStep, it: Itinerary, destination: String): String {
    val leg = it.legs[step.legIndex]
    return when (step.kind) {
        GuideStep.Kind.WALK -> L10n.f("Walk to %@", walkTarget(it, step.legIndex, destination))
        GuideStep.Kind.WAIT -> leg.shownDirection?.let { d -> L10n.f("Take %@ towards %@", leg.lineName, d) } ?: L10n.f("Take %@", leg.lineName)
        GuideStep.Kind.RIDE -> L10n.f("Get off at %@", leg.to.name)
        GuideStep.Kind.ARRIVE -> L10n.f("Arrive at %@", destination)
    }
}

private fun walkTarget(it: Itinerary, legIndex: Int, destination: String): String =
    it.legs.drop(legIndex + 1).firstOrNull { l -> l.isTransit }?.from?.name
        ?: if (legIndex == it.legs.lastIndex) destination else it.legs[legIndex].to.name

private fun stageIcon(step: GuideStep) = when (step.kind) {
    GuideStep.Kind.WALK -> Icons.AutoMirrored.Filled.DirectionsWalk
    GuideStep.Kind.WAIT -> Icons.Filled.Schedule
    GuideStep.Kind.RIDE -> Icons.Filled.DirectionsTransit
    GuideStep.Kind.ARRIVE -> Icons.Filled.Flag
}

private fun span(step: GuideStep, leg: Leg) = if (step.kind == GuideStep.Kind.ARRIVE) Fmt.time(leg.endTime, leg.to.tz)
    else Fmt.time(leg.startTime, leg.from.tz) + " – " + Fmt.time(leg.endTime, leg.to.tz)

/** The yellow dot that marks "now". */
@Composable
private fun SignatureDot(size: Int) = Box(Modifier.size(size.dp).background(Color(0xFFFFC21A), CircleShape))

/**
 * The trip as tiles to swipe through (iOS TilePager, Publit#353): the whole trip first, then one tile per thing to do:
 * get to the first vehicle, each ride (the ride itself with its stops and minutes left), each change (get off, walk,
 * wait as one tile: platforms, minutes to spare, the next line), arrive. Nothing is said twice under it.
 */
@Composable
private fun TilePager(steps: List<GuideStep>, tiles: List<TripTile>, it: Itinerary, destination: String, live: Int, now: Instant,
                      rideProgress: TripProgress?, shown: Int?, onShow: (Int?) -> Unit) {
    val ink = LocalInk.current
    val shownTile = shown?.let { s -> TripTile.indexOf(s, tiles) }
    val pager = rememberPagerState(initialPage = (shownTile ?: -1) + 1) { tiles.size + 1 }
    val scope = rememberCoroutineScope()
    var auto by remember { mutableStateOf(false) }
    LaunchedEffect(shownTile) {
        val wanted = (shownTile ?: -1) + 1
        if (pager.currentPage != wanted) { auto = true; pager.animateScrollToPage(wanted); auto = false }
    }
    LaunchedEffect(pager.settledPage) {
        if (auto) return@LaunchedEffect
        val t = pager.settledPage - 1
        if (t < 0) { if (shown != null) onShow(null) }
        else if (t != shownTile) tiles.getOrNull(t)?.let { tile -> onShow(tile.step(live)) }
    }
    val cardHeight = io.github.elija7580.publit.data.LiveTripText.stageCardHeight(androidx.compose.ui.platform.LocalDensity.current.fontScale).dp
    HorizontalPager(pager, Modifier.fillMaxWidth().height(cardHeight), contentPadding = PaddingValues(horizontal = 16.dp), pageSpacing = 8.dp) { page ->
        val t = page - 1
        val tile = tiles.getOrNull(t)
        val selected = t == (shownTile ?: -1)
        val done = tile != null && tile.steps.all { s -> s < live }
        val border by androidx.compose.animation.animateColorAsState(if (selected) ink.ink.copy(alpha = 0.35f) else ink.hairline, label = "tileBorder")
        Row(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(ink.surface)
            .border(1.dp, border, RoundedCornerShape(22.dp))
            .clickable { scope.launch { pager.animateScrollToPage(page) } }
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .then(if (done) Modifier.alpha(0.55f) else Modifier),
            verticalAlignment = Alignment.CenterVertically) {
            if (tile == null) {
                Icon(Icons.Filled.Route, null, Modifier.size(30.dp)); Spacer(Modifier.width(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(L10n.t("Trip overview"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1)
                    val f = it.legs.first(); val l = it.legs.last()
                    Text(Fmt.time(f.startTime, f.from.tz) + " – " + Fmt.time(l.endTime, l.to.tz) + " · " + Fmt.duration(it.duration),
                        color = ink.muted, fontSize = 14.sp, maxLines = 1)
                    // The lines in order: the trip at a glance, as a picture rather than words.
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        it.transitLegs.take(5).forEachIndexed { n, l2 ->
                            if (n > 0) Text("›", color = ink.muted, fontSize = 13.sp)
                            LineBadge(l2)
                        }
                    }
                }
            } else {
                val isNow = live in tile.steps
                val leg = it.legs[tile.legIndex]
                if (tile.kind == TripTile.Kind.RIDE) {
                    val progress = if (isNow) rideProgress ?: TripProgress.NotStarted
                        else if (tile.steps.first() < live) TripProgress.Finished else TripProgress.NotStarted
                    val left = io.github.elija7580.publit.data.LiveTripText.minutesLeft(leg.endTime, now)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isNow) NowMark()
                        RideGlanceCard(leg, progress, embedded = true, minutesLeft = if (isNow && left < 120) left else null)
                    }
                } else {
                    val step = steps[tile.step(live)]
                    val change = if (tile.kind == TripTile.Kind.CHANGE) LiveChange.of(it, tile.legIndex) else null
                    val next = if (tile.kind == TripTile.Kind.ARRIVE) null else leg
                    val until = next?.startTime ?: leg.endTime
                    val title = when {
                        change != null -> L10n.f("Change at %@", change.stop)
                        tile.kind == TripTile.Kind.ARRIVE -> L10n.f("Arrive at %@", destination)
                        else -> stageLabel(step, it, destination)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isNow) NowMark()
                            if (next != null) {
                                LineBadge(next)
                                next.shownDirection?.let { d -> Text(d, color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            } else Icon(stageIcon(step), null, tint = ink.muted, modifier = Modifier.size(14.dp))
                        }
                        Text(title, fontWeight = if (isNow) FontWeight.Black else FontWeight.SemiBold, fontSize = if (isNow) 19.sp else 16.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 21.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            when {
                                change != null -> {
                                    Text(change.spare(), color = changeTint(change).let { c -> if (c == ink.ink) ink.muted else c }, fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    io.github.elija7580.publit.data.LiveTripText.platforms(change.fromTrack, change.toTrack)?.let { p ->
                                        Text(p, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                                next != null -> {
                                    Text(Fmt.time(next.startTime, next.from.tz), color = ink.muted, fontSize = 13.sp, maxLines = 1)
                                    LiveGlance.platform(GuideStep(GuideStep.Kind.WAIT, tile.legIndex), it)?.let { p ->
                                        Text(L10n.f("Platform %@", p.text), color = if (p.changed) ink.delay else ink.ink, fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                                else -> Text(Fmt.time(leg.endTime, leg.to.tz), color = ink.muted, fontSize = 13.sp, maxLines = 1)
                            }
                        }
                    }
                    if (isNow && step.kind != GuideStep.Kind.ARRIVE) {
                        val left = io.github.elija7580.publit.data.LiveTripText.minutesLeft(until, now)
                        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
                            androidx.compose.animation.AnimatedContent(left, label = "tileMinutes") { v ->
                                Text("$v", fontSize = 34.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                            }
                            Text(L10n.t("min"), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NowMark() = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    SignatureDot(7)
    Text(L10n.t("Now"), color = LocalInk.current.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
}

private fun departure(leg: Leg, now: Instant): String {
    val secs = leg.startTime.epochSecond - now.epochSecond
    return when {
        secs > 60 -> L10n.f("Departs in %lld min", ceil(secs / 60.0).toLong())
        secs > -60 -> L10n.t("Departs now")
        else -> L10n.f("Departed %@", Fmt.time(leg.startTime, leg.from.tz))
    }
}

/** The planned platform differs from the live one. */
private fun platformChange(p: Place): Pair<String, String>? {
    val now = TransitLabels.clean(p.track) ?: return null
    val was = TransitLabels.clean(p.scheduledTrack) ?: return null
    return if (now != was) now to was else null
}

@Composable
private fun PlatformLine(p: Place, big: Boolean) {
    val ink = LocalInk.current
    val change = platformChange(p)
    val track = change?.first ?: TransitLabels.clean(p.track) ?: return
    Text(L10n.f("Platform %@", track), fontWeight = FontWeight.Bold, fontSize = if (big) 20.sp else 14.sp,
        color = if (change != null) ink.delay else ink.ink,
        modifier = Modifier.background(if (change != null) ink.delay.copy(alpha = 0.15f) else ink.fill, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
    change?.let { c -> Text(L10n.f("Platform changed (was %@)", c.second), color = ink.delay, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
}

/** A compass row: which way to go, north up (HeadingRow without a compass on iOS). */
@Composable
private fun HeadingRow(bearing: Double, title: String) {
    val heading by io.github.elija7580.publit.location.rememberHeading()
    // With a compass the arrow points the real way; without, north is up.
    val rel = bearing - (heading ?: 0.0)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Navigation, null, Modifier.size(30.dp).rotate(rel.toFloat()))
        Spacer(Modifier.width(12.dp))
        Text(title, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun WalkStage(it: Itinerary, legIndex: Int, destination: String, now: Instant, here: LatLon?, isLive: Boolean, onShowOnMap: () -> Unit = {}) {
    val ink = LocalInk.current
    val ctx = LocalContext.current
    val leg = it.legs[legIndex]
    val target = walkTarget(it, legIndex, destination)
    val next = it.legs.drop(legIndex + 1).firstOrNull { l -> l.isTransit }
    // Exit numbers of underground stations ("Take exit B2") arrive from OpenStreetMap a moment later.
    val exitsLoaded by produceState(false, it.id) { value = StationExits.load(it) }
    val route = remember(leg, exitsLoaded) { WalkRoute(leg) }
    val pos = route.livePosition(here, isLive)
    val pace = if ((leg.distance ?: 0.0) > 0) leg.duration / leg.distance!! else 1 / 1.3
    // Away from the planned path: straight-line distance (no Apple Maps detour on Android).
    val away = isLive && here != null && pos == null
    val remaining = pos?.remaining ?: if (away) here!!.distanceTo(leg.to.coordinate) * 1.3 else leg.distance ?: route.length * route.scale
    val walkSeconds = (remaining * pace).toInt()
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null, Modifier.size(28.dp)); Spacer(Modifier.width(10.dp))
            Text(L10n.f("Walk to %@", target), fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        // A tap shows the way on the map (Publit#322, iOS `liveWalkOnMap`).
        Row(Modifier.clickable(onClickLabel = L10n.t("Show on map"), onClick = onShowOnMap).heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(Fmt.distance(remaining) + " · " + Fmt.duration(max(60, walkSeconds)), color = ink.muted, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Filled.Map, null, Modifier.size(16.dp), tint = ink.ink)
        }
        if (now < leg.startTime) Text(TripStatus.at(now, it).headline, color = ink.live, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        next?.let { n ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LineBadge(n); Text(departure(n, now), fontSize = 15.sp)
                TransitLabels.clean(n.from.track)?.let { t -> Text("· " + L10n.f("Platform %@", t), fontSize = 15.sp, color = if (platformChange(n.from) != null) ink.delay else ink.muted, fontWeight = if (platformChange(n.from) != null) FontWeight.Bold else FontWeight.Normal) }
            }
            platformChange(n.from)?.let { c -> Text(L10n.f("Platform changed (was %@)", c.second), color = ink.delay, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            val spare = n.startTime.epochSecond - now.epochSecond - walkSeconds
            if (spare < 60 && n.startTime > now) Text(L10n.t("Walk faster to make it."), color = ink.delay, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            // No second start needed: walk, wait and ride are one trip (tester feedback, 2 Dec 2026; iOS build 132).
            if (isLive && remaining > 50) Text(L10n.t("At the stop, Publit switches to the ride by itself."), color = ink.muted, fontSize = 13.sp)
        }
    }
    val bearing = if (away) PathGeometry.bearing(here!!, leg.to.coordinate) else route.bearing(pos?.along ?: 0.0)
    bearing?.let { b ->
        HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(start = 16.dp))
        HeadingRow(b, Compass.head(Compass.point(b)))
    }
    if (pos != null) route.maneuvers.getOrNull(pos.index + 1)?.let { m ->
        HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(start = 16.dp))
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(maneuverIcon(m.kind), null, Modifier.size(32.dp)); Spacer(Modifier.width(12.dp))
            Column {
                Text(L10n.f("In %@", Fmt.distance(pos.toNext ?: 0.0)), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(m.instruction(target), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                m.exitNote?.let { e -> Text(e, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
            }
        }
    }
    HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(start = 16.dp))
    Row(Modifier.fillMaxWidth().clickable { io.github.elija7580.publit.DirectionsApp.open(ctx, leg.to.lat, leg.to.lon, target) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Map, null); Spacer(Modifier.width(10.dp)); Text(L10n.t("Open in Maps"))
    }
    if (!away && route.maneuvers.size > 2) {
        HorizontalDivider(color = ink.hairline)
        Text(L10n.t("Directions").uppercase(), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
        route.maneuvers.forEachIndexed { i, m ->
            val isNow = pos?.index == i
            val isPast = (pos?.index ?: -1) > i
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(maneuverIcon(m.kind), null, Modifier.size(24.dp), tint = if (isPast) ink.muted else ink.ink); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.instruction(target), fontSize = 15.sp, fontWeight = if (isNow) FontWeight.Bold else FontWeight.Normal, color = if (isPast) ink.muted else ink.ink)
                    m.exitNote?.let { e -> Text(e, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    if (m.kind != WalkManeuver.Kind.ARRIVE && m.distance >= 1) Text(Fmt.distance(m.distance), fontSize = 12.sp, color = ink.muted)
                }
                if (isNow) SignatureDot(10)
            }
        }
    }
}

private fun maneuverIcon(k: WalkManeuver.Kind) = when (k) {
    WalkManeuver.Kind.START -> Icons.AutoMirrored.Filled.DirectionsWalk
    WalkManeuver.Kind.STRAIGHT -> Icons.Filled.Straight
    WalkManeuver.Kind.SLIGHT_LEFT -> Icons.Filled.TurnSlightLeft
    WalkManeuver.Kind.LEFT, WalkManeuver.Kind.SHARP_LEFT -> Icons.Filled.TurnLeft
    WalkManeuver.Kind.SLIGHT_RIGHT -> Icons.Filled.TurnSlightRight
    WalkManeuver.Kind.RIGHT, WalkManeuver.Kind.SHARP_RIGHT -> Icons.Filled.TurnRight
    WalkManeuver.Kind.U_TURN -> Icons.Filled.UTurnLeft
    WalkManeuver.Kind.STAIRS_UP, WalkManeuver.Kind.STAIRS_DOWN, WalkManeuver.Kind.STAIRS -> Icons.Filled.Stairs
    WalkManeuver.Kind.ELEVATOR -> Icons.Filled.Elevator
    WalkManeuver.Kind.LEVEL_UP -> Icons.Filled.NorthEast
    WalkManeuver.Kind.LEVEL_DOWN -> Icons.Filled.SouthEast
    WalkManeuver.Kind.ARRIVE -> Icons.Filled.Place
}

@Composable
private fun WaitStage(it: Itinerary, legIndex: Int, now: Instant) {
    val ink = LocalInk.current
    val leg = it.legs[legIndex]
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LineBadge(leg); leg.shownDirection?.let { d -> Text(L10n.f("Towards %@", d), fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
        Text(departure(leg, now), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(Fmt.time(leg.startTime, leg.from.tz), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            if (leg.delayMinutes > 0) Text(L10n.f("+%lld min", leg.delayMinutes), color = ink.delay, fontWeight = FontWeight.SemiBold)
            else if (leg.realTime) Text(L10n.t("On time"), color = ink.live, fontWeight = FontWeight.SemiBold)
        }
        Text(leg.from.name, fontSize = 15.sp)
        PlatformLine(leg.from, big = true)
        if ((leg.mode == "BUS" || leg.mode == "COACH") && (leg.routeShortName ?: "").uppercase().let { n -> n.startsWith("SEV") || n.startsWith("EV") || n.contains("ERSATZ") }) Text(L10n.t("Rail replacement bus"), color = ink.delay, fontWeight = FontWeight.SemiBold)
        if (leg.cancelled == true) Text(L10n.t("This trip is cancelled."), color = ink.danger, fontWeight = FontWeight.SemiBold)
        NsCrowdingLine(leg)
        SmartRouting.changes(it).firstOrNull { c -> c.outgoingIndex == legIndex }?.let { c -> ChangeLine(c) }
        leg.alerts.orEmpty().take(2).forEach { a -> Text(a.headerText, color = ink.delay, fontSize = 13.sp) }
        Text(listOf(L10n.f("%lld stops", max(leg.allStops.size - 1, 1)), Fmt.duration(leg.duration), L10n.f("Get off at %@", leg.to.name)).joinToString(" · "), color = ink.muted, fontSize = 14.sp)
    }
}

@Composable
private fun ChangeLine(c: SmartRouting.Change) {
    val ink = LocalInk.current
    val tight = c.spareMinutes < 1
    Text(if (tight) L10n.t("Very tight change") else if (c.isEstimate) L10n.f("Change at %@ may be tight", c.stopName)
        else L10n.f("Change at %@: %lld %% chance", c.stopName, c.percent),
        color = if (c.percent < 50) ink.danger else if (c.percent < 80) ink.delay else ink.muted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
}

@Composable
private fun RideStage(it: Itinerary, legIndex: Int, now: Instant, progress: TripProgress, fromLastFix: Boolean = false) {
    val ink = LocalInk.current
    val leg = it.legs[legIndex]
    val stops = leg.allStops
    val left = TripGuide.stopsLeft(progress, stops.size)
    val arrivalDelay = ((leg.endTime.epochSecond - leg.scheduledEnd.epochSecond) / 60.0).roundToInt()
    val value = progress.stopValue(stops.size) / max(stops.size - 1, 1)
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LineBadge(leg); leg.shownDirection?.let { d -> Text(L10n.f("Towards %@", d), fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
        Text(L10n.f("Get off at %@", leg.to.name), fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((if (left == 0) L10n.t("Next stop") else L10n.f("in %@", L10n.f("%lld stops", left))) + " · " + Fmt.time(leg.endTime, leg.to.tz), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            if (arrivalDelay > 0) Text(L10n.f("+%lld min", arrivalDelay), color = ink.delay, fontWeight = FontWeight.SemiBold)
        }
        when (progress) {
            is TripProgress.NotStarted -> L10n.f("Board at %@", stops.first().name)
            is TripProgress.AtStop -> L10n.f("Now at %@", stops[progress.index].name)
            is TripProgress.Between -> stops.getOrNull(progress.index + 1)?.let { s -> L10n.f("Next: %@", s.name) }
            else -> null
        }?.let { Text(it, color = ink.muted, fontSize = 15.sp) }
        LinearProgressIndicator(progress = { value.toFloat().coerceIn(0f, 1f) }, color = lineStroke(leg, ink.dark), trackColor = ink.fill, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)))
        Text(L10n.t(if (fromLastFix) "Estimated from your last location and the stop times." else if (leg.realTime) "Position estimated from live stop times." else "Position estimated from the timetable."), color = ink.muted, fontSize = 12.sp)
        SmartRouting.changes(it).firstOrNull { c -> c.outgoingIndex > legIndex }?.let { c -> ChangeLine(c) }
        leg.alerts.orEmpty().take(2).forEach { a -> Text(a.headerText, color = ink.delay, fontSize = 13.sp) }
    }
}

private enum class StopMark { PAST, HERE, NEXT, AHEAD }

private fun stopState(i: Int, p: TripProgress, count: Int): StopMark = when (p) {
    is TripProgress.NotStarted -> if (i == 0) StopMark.HERE else StopMark.AHEAD
    is TripProgress.AtStop -> if (i < p.index) StopMark.PAST else if (i == p.index) StopMark.HERE else StopMark.AHEAD
    is TripProgress.Between -> if (i <= p.index) StopMark.PAST else if (i == p.index + 1) StopMark.NEXT else StopMark.AHEAD
    else -> if (i == count - 1) StopMark.HERE else StopMark.PAST
}

/** One stop of the ride on a line in the line's colour; the yellow dot is where you are. */
@Composable
private fun GuideStopRow(stop: Place, mark: StopMark, isFirst: Boolean, isLast: Boolean, color: Color) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(24.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxHeight()) {
                Box(Modifier.width(4.dp).weight(1f).background(if (isFirst) Color.Transparent else color.copy(alpha = if (mark == StopMark.PAST || mark == StopMark.HERE) 0.35f else 1f)))
                Box(Modifier.width(4.dp).weight(1f).background(if (isLast) Color.Transparent else color.copy(alpha = if (mark == StopMark.PAST) 0.35f else 1f)))
            }
            when (mark) {
                StopMark.HERE -> SignatureDot(14)
                else -> Box(Modifier.size(if (isFirst || isLast) 12.dp else 9.dp).background(Color.White, CircleShape).border(2.5.dp, color, CircleShape))
            }
        }
        Spacer(Modifier.width(10.dp))
        Text((stop.arrival ?: stop.departure)?.let { t -> Fmt.time(t, stop.tz) } ?: "", fontSize = 14.sp, color = ink.muted, modifier = Modifier.width(48.dp))
        Text(stop.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (isLast || mark == StopMark.HERE || mark == StopMark.NEXT) FontWeight.Bold else FontWeight.Normal,
            color = if (mark == StopMark.PAST) ink.muted else ink.ink, modifier = Modifier.padding(vertical = 10.dp))
    }
}

@Composable
private fun ArriveStage(it: Itinerary, destination: String, now: Instant, here: LatLon?, onEnd: () -> Unit) {
    val ink = LocalInk.current
    val last = it.legs.last()
    val arrived = now >= it.endTime
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.Flag, null, Modifier.size(30.dp))
        Text(if (arrived) L10n.t("You have arrived") else L10n.f("Arrive at %@", destination), fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text(destination + " · " + Fmt.time(it.endTime, last.to.tz), color = ink.muted, fontWeight = FontWeight.SemiBold)
    }
    val away = here?.distanceTo(last.to.coordinate)
    if (here != null && away != null && away > 15 && away < 3000) HeadingRow(PathGeometry.bearing(here, last.to.coordinate), L10n.f("Destination in %@", Fmt.distance(away)))
    if (arrived) Button(onClick = onEnd, Modifier.fillMaxWidth().padding(16.dp).height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk)) {
        Text(L10n.t("End trip"), fontWeight = FontWeight.SemiBold)
    }
}

/**
 * The trip map (GuideMap on iOS): the way already travelled pale, the way ahead in colour; the vehicle
 * or your position as the yellow dot. Frames the stage shown, or the whole trip.
 */
@Composable
private fun GuideMap(it: Itinerary, steps: List<GuideStep>, live: Int, shown: Int?, vehicle: LatLon?, here: LatLon?, base: String, follow: Pair<LatLon, Double>? = null, modifier: Modifier,
                     walkWith: LatLon? = null, recenter: Int = 0, onUserMove: (() -> Unit)? = null,
                     bottomInset: androidx.compose.ui.unit.Dp = 0.dp) {
    val ink = LocalInk.current
    val ahead = if (ink.dark) Color(0xFF409CFF) else Color(0xFF0A7CFF)
    val done = if (ink.dark) Color(0xFF5A6B80) else Color(0xFFB7CDE6)
    val liveLeg = steps[live].legIndex
    val content = remember(it.routeKey, ink.dark, liveLeg, vehicle, here) {
        val lines = it.legs.mapIndexed { i, l ->
            val color = when { i < liveLeg -> done; l.isTransit -> lineStroke(l, ink.dark); else -> ahead }
            MapContent.Line(l.mapPath, color, if (l.isTransit) 6f else 4f)
        }
        val dots = ArrayList<MapContent.Dot>()
        it.legs.filter { l -> l.isTransit }.drop(1).forEach { l -> dots += MapContent.Dot(l.from.coordinate, Color.White, ink.ink, 10f, 2f) }
        dots += MapContent.Dot(it.legs.first().from.coordinate, Color.White, ink.ink, 14f, 3f)
        dots += MapContent.Dot(it.legs.last().to.coordinate, ink.ink, Color.White, 18f, 3f)
        here?.let { p -> dots += MapContent.Dot(p, ahead, Color.White, 16f, 3f) }
        vehicle?.let { p -> dots += MapContent.Dot(p, Color(0xFFFFC21A), ink.ink, 18f, 3f) }
        MapContent(lines, dots)
    }
    // Moved on about 20 m: the walking camera catches up (not on every fix).
    val walkKey = walkWith?.let { p -> Math.round(p.lat * 5000) to Math.round(p.lon * 5000) }
    val camera = remember(it.routeKey, shown, follow, recenter, walkKey) {
        if (follow != null) MapCamera.Follow(follow.first, follow.second)
        else if (walkWith != null) MapCamera.Around(walkWith, 300.0)
        // "Follow my location" after moving the map by hand on a walk: back to where you are.
        else if (recenter > 0 && here != null) MapCamera.Around(here, 300.0)
        else if (shown == null) MapCamera.Fit(it.legs.flatMap { l -> l.mapPath + listOf(l.from.coordinate, l.to.coordinate) })
        else {
            val step = steps[shown]; val l = it.legs[step.legIndex]
            if (step.kind == GuideStep.Kind.ARRIVE) MapCamera.Around(l.to.coordinate, 300.0)
            // A change or the first boarding: the stop where you get on, wherever you are.
            else if (step.kind == GuideStep.Kind.WAIT) MapCamera.Around(l.from.coordinate, 400.0)
            else MapCamera.Fit(l.mapPath + listOf(l.from.coordinate, l.to.coordinate))
        }
    }
    PublitMap(content, camera, modifier, L10n.t("Trip overview"), base = base, onUserMove = onUserMove, bottomInset = bottomInset)
}


/** A change on the live trip (NextChangeCard / LiveChanges on iOS): where, minutes to spare, platforms, line, how sure. */
private data class LiveChange(val index: Int, val stop: String, val spareSeconds: Int, val fromTrack: String?, val toTrack: String?,
                              val toLine: String, val cancelled: Boolean, val chance: SmartRouting.Change?,
                              /** Where to ride and which way out of the ride that ends here ("Front of the train · Exit B2"). */
                              val exit: String? = null) {
    val missed get() = spareSeconds < 0
    val tight get() = spareSeconds < 120

    companion object {
        /** The transit leg whose change matters from this stage on: while waiting at a change the change itself, else the next one. */
        fun target(step: GuideStep, it: Itinerary): Int? {
            if (step.kind == GuideStep.Kind.ARRIVE) return null
            if (step.kind == GuideStep.Kind.WAIT && of(it, step.legIndex) != null) return step.legIndex
            return it.legs.indices.firstOrNull { j -> j > step.legIndex && it.legs[j].isTransit && of(it, j) != null }
        }

        /** The change into the transit leg at `index`, or null when no vehicle comes before it. */
        fun of(it: Itinerary, index: Int): LiveChange? {
            val leg = it.legs.getOrNull(index)?.takeIf { l -> l.isTransit } ?: return null
            val p = (index - 1 downTo 0).firstOrNull { j -> it.legs[j].isTransit } ?: return null
            val arriving = it.legs[p]
            val walk = (p + 1 until index).sumOf { j -> it.legs[j].duration }
            return LiveChange(index, arriving.to.name, (leg.startTime.epochSecond - arriving.endTime.epochSecond).toInt() - walk,
                arriving.to.track?.takeIf { t -> t.isNotBlank() }, leg.from.track?.takeIf { t -> t.isNotBlank() }, leg.lineName,
                arriving.cancelled == true || leg.cancelled == true,
                runCatching { SmartRouting.changes(it).firstOrNull { c -> c.outgoingIndex == index } }.getOrNull(),
                io.github.elija7580.publit.data.ExitAdvice.forRide(p, it.legs)?.short)
        }
    }

    fun verdict(): String? = chance?.let { c ->
        if (c.source == SmartRouting.Change.Source.ThroughRun) L10n.t("Stay on board") else when (c.level) {
            SmartRouting.Change.Level.SAFE -> L10n.t("Safe change")
            SmartRouting.Change.Level.LIKELY -> L10n.t("Change should work")
            SmartRouting.Change.Level.RISKY -> L10n.t("Risky change")
        }
    }

    /** "Pl. 2 → Pl. 3 · R 1990 · Safe change". */
    fun detail(): String {
        val platforms = io.github.elija7580.publit.data.LiveTripText.platforms(fromTrack, toTrack)
        return io.github.elija7580.publit.data.LiveTripText.joined(platforms, toLine, verdict(), exit)
    }

    fun spare(): String = when {
        cancelled -> L10n.t("Connection cancelled")
        missed -> L10n.f("Change at %@ no longer works", stop)
        spareSeconds >= 60 -> L10n.f("%@ to spare", Fmt.duration(spareSeconds))
        else -> L10n.t("Very tight change")
    }
}

/** Green, orange or red only when it means something: sure, tight, broken. */
@Composable
private fun changeTint(c: LiveChange): Color {
    val ink = LocalInk.current
    return when {
        c.cancelled || c.missed || c.chance?.level == SmartRouting.Change.Level.RISKY -> ink.danger
        c.tight || c.chance?.level == SmartRouting.Change.Level.LIKELY -> ink.delay
        c.chance?.level == SmartRouting.Change.Level.SAFE -> ink.live
        else -> ink.ink
    }
}

/** A change as its own row in the timeline. */
@Composable
private fun LiveChangeRow(c: LiveChange, done: Boolean, onClick: () -> Unit) {
    val ink = LocalInk.current
    val tint = changeTint(c)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp).then(if (done) Modifier.alpha(0.5f) else Modifier),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.widthIn(min = 32.dp)) { Icon(if (tint == ink.danger) Icons.Filled.Warning else Icons.Filled.SwapHoriz, null, tint = tint) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(L10n.f("Change at %@", c.stop), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2)
            Text(io.github.elija7580.publit.data.LiveTripText.joined(c.spare(), c.detail()), color = ink.muted, fontSize = 13.sp)
        }
    }
}

/** One small line over the stage card: how current the times are (iOS LiveFreshnessLine). A tap loads them again. */
@Composable
private fun FreshnessLine(f: LiveGlance.Freshness, loading: Boolean, onRefresh: () -> Unit) {
    val ink = LocalInk.current
    val tint = when (f) {
        is LiveGlance.Freshness.Live -> ink.live
        LiveGlance.Freshness.Timetable -> ink.muted
        else -> ink.delay
    }
    val text = when (f) {
        is LiveGlance.Freshness.Live -> if (f.minutes < 1) L10n.t("Live · updated just now") else L10n.f("Live · updated %lld min ago", f.minutes.toLong())
        LiveGlance.Freshness.Timetable -> L10n.t("Timetable times · no live data")
        is LiveGlance.Freshness.Stale -> L10n.f("Not current · as of %@", Fmt.time(f.since))
        is LiveGlance.Freshness.Offline -> L10n.f("No connection · as of %@", Fmt.time(f.since))
    }
    Row(Modifier.fillMaxWidth().height(22.dp).clickable(onClickLabel = L10n.t("Tap to update now."), onClick = onRefresh).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (f.isProblem) Icon(Icons.Filled.Warning, null, tint = tint, modifier = Modifier.size(14.dp))
        else Box(Modifier.size(7.dp).background(tint, CircleShape))
        Text(text, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (loading) CircularProgressIndicator(Modifier.size(12.dp), color = tint, strokeWidth = 2.dp)
        else if (f.isProblem) Icon(Icons.Filled.Refresh, null, tint = tint, modifier = Modifier.size(14.dp))
    }
}

/** On the live trip: "On an earlier U1" after the trip followed the run you caught, with undo and OK (iOS RunSwitchRow). */
@Composable
private fun RunSwitchCard(store: TripStore, trip: SavedTrip, info: io.github.elija7580.publit.notify.RunSwitchWatch.Switched) {
    val ink = LocalInk.current
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(info.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = ink.live, modifier = Modifier.padding(horizontal = 16.dp))
        Text(info.message, color = ink.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { io.github.elija7580.publit.notify.RunSwitchWatch.undo(ctx, store, trip.id) }, modifier = Modifier.weight(1f)) {
                Text(L10n.t("Back to the planned connection"), color = ink.ink)
            }
            TextButton(onClick = { io.github.elija7580.publit.notify.RunSwitchWatch.dismiss(trip.id) }) { Text(L10n.t("OK"), color = ink.ink) }
        }
    }
}

/**
 * On the live trip: "Wrong vehicle?" or "Missed your stop?" from `RideWatch` (RideCheckRow on iOS, Publit#273).
 * Other routes from where you are, and either "I'm on this vehicle" or "Plan from this vehicle" and "Dismiss".
 * Android's "Plan from this vehicle" has no preset destination: you pick it there.
 */
@Composable
private fun RideCheckCard(client: TransitousClient, store: TripStore, trip: SavedTrip, notice: RideWatchState.Notice, here: LatLon?,
                          onPlanFromVehicle: ((Leg, String) -> Unit)?) {
    val ink = LocalInk.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember(notice.rideKey) { mutableStateOf(false) }
    var failed by remember(notice.rideKey) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(notice.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = ink.ink, modifier = Modifier.padding(horizontal = 28.dp))
        AlternativesCard(client, store, trip, notice.message, here)
        if (notice.verdict.isMismatch) {
            OutlinedButton(onClick = { io.github.elija7580.publit.notify.RideWatch.confirm(ctx, trip.id) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) { Text(L10n.t("I'm on this vehicle"), color = ink.ink) }
        } else {
            if (onPlanFromVehicle != null) OutlinedButton(enabled = !loading, onClick = {
                val known = io.github.elija7580.publit.notify.RideWatch.vehicle(notice.rideKey)
                val tripId = trip.itinerary.legs.getOrNull(notice.legIndex)?.tripId
                if (known != null) onPlanFromVehicle(known, notice.lineName)
                else if (tripId == null) failed = true
                else scope.launch {
                    loading = true
                    val vehicle = runCatching { client.trip(tripId) }.getOrNull()?.legs?.firstOrNull { l -> l.isTransit }
                    loading = false
                    failed = vehicle == null
                    if (vehicle != null) onPlanFromVehicle(vehicle, notice.lineName)
                }
            }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) { Text(L10n.t("Plan from this vehicle"), color = ink.ink) }
            if (failed) Text(L10n.t("The vehicle's trip could not be loaded."), color = ink.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 28.dp))
            TextButton(onClick = { io.github.elija7580.publit.notify.RideWatch.dismiss(trip.id) }, modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(L10n.t("Dismiss"), color = ink.ink)
            }
        }
    }
}

/**
 * The ride at a glance under the stage card (iOS RideGlanceCard, Dec 2026): line and direction, stops left; the stop
 * behind you, where you are or the next stop (yellow dot), the next ones, the rest counted "+n", the stop to get off
 * ringed in ink with its time. Like the line display above the doors; a tap opens the ride with every stop.
 */
@Composable
private fun RideGlanceCard(leg: Leg, progress: TripProgress, embedded: Boolean = false, minutesLeft: Long? = null, onTap: () -> Unit = {}) {
    val ink = LocalInk.current
    val stops = leg.allStops
    val nodes = RideGlance.nodes(stops.size, progress)
    val left = TripGuide.stopsLeft(progress, stops.size)
    val color = lineStroke(leg, ink.dark)
    val focus = nodes.firstNotNullOfOrNull { n ->
        (n as? RideGlance.Node.Stop)?.takeIf { it.mark == RideGlance.Mark.HERE || it.mark == RideGlance.Mark.NEXT }?.let { s ->
            when {
                s.index == stops.lastIndex -> null
                s.mark == RideGlance.Mark.NEXT -> L10n.f("Next: %@", stops[s.index].name)
                progress is TripProgress.NotStarted -> L10n.f("Board at %@", stops[s.index].name)
                else -> L10n.f("Now at %@", stops[s.index].name)
            }
        }
    }
    val description = listOfNotNull(focus, L10n.f("Get off at %@", leg.to.name), if (left > 0) L10n.f("%lld stops", left) else null).joinToString(". ")
    // Inside the ride's tile of the live trip (Publit#353): no card of its own, no tap.
    val content: @Composable () -> Unit = {
        Column(if (embedded) Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description } else Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LineBadge(leg)
                leg.shownDirection?.let { d -> Text(d, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)) }
                    ?: Spacer(Modifier.weight(1f))
                Text(if (left == 0) L10n.t("Next stop") else L10n.f("%lld stops", left), color = ink.muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                minutesLeft?.let { m ->
                    // The minutes to the stop to get off at, large: the number that matters on board.
                    androidx.compose.animation.AnimatedContent(m, label = "minutesLeft") { v ->
                        Text("$v", fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                    }
                    Text(L10n.t("min"), color = ink.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            Row(Modifier.fillMaxWidth().height(16.dp), verticalAlignment = Alignment.CenterVertically) {
                nodes.forEachIndexed { n, node ->
                    if (n > 0) {
                        val travelled = node is RideGlance.Node.Stop && (node.mark == RideGlance.Mark.PAST ||
                            (node.mark == RideGlance.Mark.HERE && progress !is TripProgress.NotStarted))
                        Box(Modifier.weight(1f).height(4.dp).background(if (travelled) color.copy(alpha = 0.35f) else color, RoundedCornerShape(2.dp)))
                    }
                    when (node) {
                        is RideGlance.Node.Gap -> Text("+${node.count}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ink.muted,
                            modifier = Modifier.background(ink.fill, RoundedCornerShape(50)).padding(horizontal = 5.dp))
                        is RideGlance.Node.Stop -> when (node.mark) {
                            RideGlance.Mark.HERE, RideGlance.Mark.NEXT -> Box(Modifier.size(16.dp).background(Color(0xFFFFC531), CircleShape).border(3.dp, ink.surface, CircleShape))
                            RideGlance.Mark.GET_OFF -> Box(Modifier.size(16.dp).background(ink.surface, CircleShape).border(4.dp, ink.ink, CircleShape))
                            RideGlance.Mark.PAST -> Box(Modifier.size(10.dp).background(ink.surface, CircleShape).border(2.5.dp, color.copy(alpha = 0.35f), CircleShape))
                            RideGlance.Mark.AHEAD -> Box(Modifier.size(10.dp).background(ink.surface, CircleShape).border(2.5.dp, color, CircleShape))
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(focus ?: "", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                Text(leg.to.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp))
                Text(Fmt.time(leg.endTime, leg.to.tz), color = ink.muted, fontSize = 13.sp)
            }
        }
    }
    if (embedded) content() else Surface(onClick = onTap, shape = RoundedCornerShape(22.dp), color = ink.surface,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).semantics { contentDescription = description }) { content() }
}

private enum class Rail { NONE, DOTS, LINE, DONE }
private enum class RailNode { NONE, STATION, STOP, YOU, FLAG }

/** One row of the trip line: time column, the rail through the row without gaps, its node, the content. */
@Composable
private fun DiagramRow(time: String?, delay: Int = 0, top: Rail, bottom: Rail, node: RailNode, color: Color, done: Boolean,
                       selected: Boolean = false, small: Boolean = false, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(if (selected) ink.fill else Color.Transparent)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(start = 12.dp, end = 16.dp)
        .then(if (done) Modifier.alpha(0.55f) else Modifier), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(46.dp), horizontalAlignment = Alignment.End) {
            time?.let { Text(it, fontSize = if (small) 13.sp else 14.sp, fontWeight = if (small) FontWeight.Normal else FontWeight.SemiBold, maxLines = 1) }
            if (delay > 0) Text("+$delay", fontSize = 11.sp, color = ink.delay, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(18.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                for (r in listOf(top, bottom)) Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    when (r) {
                        Rail.NONE -> {}
                        Rail.LINE, Rail.DONE -> Box(Modifier.width(4.dp).fillMaxHeight().background(if (r == Rail.DONE) color.copy(alpha = 0.35f) else color))
                        Rail.DOTS -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { repeat(3) { Box(Modifier.size(4.dp).background(ink.muted, CircleShape)) } }
                    }
                }
            }
            when (node) {
                RailNode.NONE -> {}
                RailNode.STATION -> Box(Modifier.size(14.dp).background(ink.surface, CircleShape).border(3.dp, ink.ink, CircleShape))
                RailNode.STOP -> Box(Modifier.size(9.dp).background(ink.surface, CircleShape).border(2.5.dp, color, CircleShape))
                RailNode.YOU -> Box(Modifier.size(16.dp).background(Color(0xFFFFC531), CircleShape).border(3.dp, ink.surface, CircleShape))
                RailNode.FLAG -> Icon(Icons.Filled.Flag, null, Modifier.size(16.dp).background(ink.surface, CircleShape))
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).padding(vertical = if (small) 6.dp else 10.dp)) { content() }
    }
}

/**
 * "Trip overview" as one continuous line, the way ÖBB Scotty shows a connection (iOS TripLineDiagram, Dec 2026):
 * every station where you get on, change or get off with time and platform, rides in line colour with their stops
 * folded (the ride under way unfolded with the yellow dot), walks as dots, changes with the time to spare, the
 * exit under each ride, the flag at the destination. A tap shows that stage.
 */
@Composable
internal fun TripLineDiagram(it: Itinerary, steps: List<GuideStep>, live: Int, shown: Int?, destination: String,
                            rideProgress: TripProgress?, exitsLoaded: Boolean, onShow: (Int) -> Unit) {
    val ink = LocalInk.current
    var unfolded by remember { mutableStateOf(setOf<Int>()) }
    var folded by remember { mutableStateOf(setOf<Int>()) }
    val liveStep = steps.getOrNull(live)
    fun stepOf(kind: GuideStep.Kind, leg: Int) = steps.indexOfFirst { s -> s.kind == kind && s.legIndex == leg }.takeIf { i -> i >= 0 }
    fun delayOf(t: Instant, s: Instant?) = s?.let { ((t.epochSecond - it.epochSecond) / 60.0).roundToInt() } ?: 0
    Column {
        it.legs.forEachIndexed { i, leg ->
            val color = if (leg.isTransit) lineStroke(leg, ink.dark) else ink.muted
            if (leg.isTransit) {
                val wait = stepOf(GuideStep.Kind.WAIT, i); val ride = stepOf(GuideStep.Kind.RIDE, i)
                val waitingHere = liveStep?.kind == GuideStep.Kind.WAIT && liveStep.legIndex == i
                val ridingThis = liveStep?.kind == GuideStep.Kind.RIDE && liveStep.legIndex == i
                val doneBefore = (wait ?: 0) < live && !waitingHere
                val doneAfter = (ride ?: 0) < live
                val stops = leg.allStops
                val open = if (ridingThis) i !in folded else i in unfolded
                key(exitsLoaded) {
                    LiveChange.of(it, i)?.let { c ->
                        DiagramRow(null, top = Rail.DOTS, bottom = Rail.DOTS, node = RailNode.NONE, color = color, done = doneBefore, selected = wait == shown) {
                            LiveChangeRow(c, false) { wait?.let(onShow) }
                        }
                    }
                }
                DiagramRow(Fmt.time(leg.startTime, leg.from.tz), delayOf(leg.startTime, leg.scheduledStartTime), if (i == 0) Rail.NONE else Rail.DOTS,
                    if (doneAfter || ridingThis) Rail.DONE else Rail.LINE, if (waitingHere) RailNode.YOU else RailNode.STATION, color, doneBefore,
                    selected = wait == shown, onClick = { wait?.let(onShow) }) { StationLine(leg.from.name, leg.from.track) }
                DiagramRow(null, top = if (doneAfter || ridingThis) Rail.DONE else Rail.LINE, bottom = if (doneAfter) Rail.DONE else Rail.LINE,
                    node = RailNode.NONE, color = color, done = doneAfter, selected = ride == shown,
                    onClick = { if (ridingThis) folded = if (i in folded) folded - i else folded + i else unfolded = if (i in unfolded) unfolded - i else unfolded + i }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LineBadge(leg)
                        Column(Modifier.weight(1f)) {
                            leg.shownDirection?.let { d -> Text(d, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            Text(listOfNotNull(if (stops.size > 2) L10n.f("%lld stops", stops.size - 1) else null, Fmt.duration(leg.duration)).joinToString(" · "),
                                color = ink.muted, fontSize = 13.sp)
                        }
                        if (stops.size > 2) Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, L10n.t(if (open) "Hide stops" else "Show stops"), tint = ink.muted)
                    }
                }
                if (open && stops.size > 2) for (s in 1 until stops.lastIndex) {
                    val mark = if (ridingThis) stopState(s, rideProgress ?: TripProgress.NotStarted, stops.size) else if (doneAfter) StopMark.PAST else StopMark.AHEAD
                    DiagramRow((stops[s].arrival ?: stops[s].departure)?.let { t -> Fmt.time(t, stops[s].tz) }, top = if (mark == StopMark.PAST || mark == StopMark.HERE) Rail.DONE else Rail.LINE,
                        bottom = if (mark == StopMark.PAST) Rail.DONE else Rail.LINE, node = if (mark == StopMark.HERE || mark == StopMark.NEXT) RailNode.YOU else RailNode.STOP,
                        color = color, done = mark == StopMark.PAST, small = true) {
                        Text(stops[s].name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (mark == StopMark.HERE || mark == StopMark.NEXT) FontWeight.Bold else FontWeight.Normal)
                    }
                }
                DiagramRow(Fmt.time(leg.endTime, leg.to.tz), delayOf(leg.endTime, leg.scheduledEndTime), if (doneAfter) Rail.DONE else Rail.LINE,
                    if (i == it.legs.lastIndex) Rail.NONE else Rail.DOTS, RailNode.STATION, color, doneAfter, selected = ride == shown, onClick = { ride?.let(onShow) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StationLine(leg.to.name, leg.to.track)
                        key(exitsLoaded) { ExitAdvice.forRide(i, it.legs)?.short?.let { t -> Text(t, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) } }
                    }
                }
            } else {
                val changeWalk = i > 0 && it.legs[i - 1].isTransit && it.legs.drop(i + 1).firstOrNull()?.isTransit == true && LiveChange.of(it, i + 1) != null
                if (!changeWalk) {
                    val step = stepOf(GuideStep.Kind.WALK, i)
                    val here = liveStep?.kind == GuideStep.Kind.WALK && liveStep.legIndex == i
                    val done = step?.let { s -> s < live } ?: ((liveStep?.legIndex ?: 0) > i)
                    DiagramRow(if (i == 0) Fmt.time(leg.startTime, leg.from.tz) else null, top = if (i == 0) Rail.NONE else Rail.DOTS, bottom = Rail.DOTS,
                        node = if (here) RailNode.YOU else if (i == 0) RailNode.STATION else RailNode.NONE, color = color, done = done,
                        selected = step != null && step == shown, onClick = { step?.let(onShow) }) {
                        Column {
                            Text(L10n.f("Walk to %@", walkTarget(it, i, destination)), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2)
                            Text(listOfNotNull(leg.distance?.let { d -> Fmt.distance(d) }, Fmt.duration(leg.duration)).joinToString(" · "), color = ink.muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        val arrived = liveStep?.kind == GuideStep.Kind.ARRIVE
        DiagramRow(Fmt.time(it.legs.last().endTime, it.legs.last().to.tz), top = if (it.legs.last().isTransit) Rail.NONE else Rail.DOTS, bottom = Rail.NONE,
            node = if (arrived) RailNode.YOU else RailNode.FLAG, color = ink.muted, done = false, selected = shown == steps.lastIndex,
            onClick = { onShow(steps.lastIndex) }) {
            Text(destination, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2)
        }
    }
}

@Composable
private fun StationLine(name: String, track: String?) {
    val ink = LocalInk.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        TransitLabels.clean(track)?.let { t -> Spacer(Modifier.width(6.dp)); Text(L10n.f("Pl. %@", t), color = ink.muted, fontSize = 13.sp) }
    }
}
