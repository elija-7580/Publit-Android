// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.delay
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Fares
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.PlanVia
import io.github.elija7580.publit.data.RouteOptions
import io.github.elija7580.publit.data.SavedPlace
import io.github.elija7580.publit.data.SectionMode
import io.github.elija7580.publit.data.SectionOptions
import io.github.elija7580.publit.data.SectionPlan
import io.github.elija7580.publit.data.SectionPlanDraft
import io.github.elija7580.publit.data.SectionPlanDrafts
import io.github.elija7580.publit.ui.SectionPlanModel.Direction
import io.github.elija7580.publit.ui.SectionPlanModel.SectionState
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The street mode's symbol for a way to travel ("TRAM" for public transport). */
private fun SectionMode.icon() = modeIcon(streetMode ?: "TRAM")

/** A time being picked: the start, the time to leave a place, or "Be there by" at a place. */
private sealed interface TimeTarget {
    data object Depart : TimeTarget
    data class LeaveAt(val index: Int) : TimeTarget
    data class ArriveBy(val index: Int) : TimeTarget
}

/** Not on the same calendar day (iOS Fmt.dayOffset != 0). */
private fun otherDay(a: Instant, b: Instant) = Fmt.localDay(a) != Fmt.localDay(b)

/**
 * Plan → "Plan in sections" (SectionPlanView on iOS, #144): places in order, a way to travel between each two
 * and a stay at the places in between (or a set time to leave them, or a night there). Sections are searched one after
 * the other ([SectionPlanModel]); "Show route" opens them together as one route.
 *
 * Dec 2026, a full section planner (iOS SectionPlanView, SectionPlanStopViews, SectionPlanSectionViews): the journey at a
 * glance on top with days, the fare and what does not work; "Depart" with the day and time; "Be there by" at any place
 * with the conflict and its fix; nights on the way with day headers; options per section; "Keep this connection";
 * the time to change at each place; earlier and later departures; a place inserted between any two; "Change at…";
 * the way back; and the last plans kept as drafts ("Your section plans" while nothing is laid out yet).
 * [vias]: the Plan form's stops in between, which become places with their stays; an "Arrive by" search ([arriveBy])
 * becomes "Be there by" at the destination.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SectionPlanScreen(vm: PlanViewModel, from: Endpoint, to: Endpoint?, saved: List<SavedPlace>, vias: List<PlanVia> = emptyList(),
                      time: Instant? = null, arriveBy: Boolean = false, onBack: () -> Unit, onOpen: (Itinerary) -> Unit) {
    val ink = LocalInk.current
    val context = LocalContext.current
    val drafts = remember { SectionPlanDrafts(context.filesDir) }
    val draftList by drafts.drafts.collectAsState()
    val search: SectionSearch = remember(vm) { val s: SectionSearch = { q -> vm.sectionSearch(q) }; s }
    var model by remember {
        val now = Instant.now()
        mutableStateOf(SectionPlanModel.fromPlan(from, vias, to, date = if (arriveBy) now else time ?: now,
            arriveBy = if (arriveBy) time else null, now = now, search = search))
    }
    var picking by remember { mutableStateOf<Int?>(null) }
    var choosing by remember { mutableStateOf<Int?>(null) }
    var pickingTime by remember { mutableStateOf<TimeTarget?>(null) }
    /** The place in between whose stay, times and "Be there by" are being set ([StopSheet]). */
    var editing by remember { mutableStateOf<Int?>(null) }
    val reduceMotion = rememberReduceMotion()
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    /** "Current location" only when a place is it (asking for a fix can take a while). */
    suspend fun current(): LatLon? = if (model.stops.any { it.place == Endpoint.Here }) vm.currentPoint() else null

    LaunchedEffect(model, model.revision, model.isComplete, retry) {
        if (!model.isComplete) return@LaunchedEffect
        // Dec 2026, "Plan in sections is slow": tapping through stays or times searched once per tap; a short pause
        // lets the last change win (each new change restarts this effect before it searches).
        if (model.revision > 0) delay(300)
        model.plan(current())
    }
    // Kept as a draft while it is more than Plan itself does (SectionPlanModel.isWorthKeeping).
    LaunchedEffect(model, model.revision) { if (model.isWorthKeeping) drafts.save(model.draft()) }
    val latest by rememberUpdatedState(model)
    DisposableEffect(Unit) { onDispose { if (latest.isWorthKeeping) drafts.save(latest.draft()) } }

    picking?.let { index ->
        PlaceSearch(vm, allowHere = true, onBack = { picking = null }, saved = saved, chooseOnMap = true) { e ->
            model.setPlace(e, index)
            picking = null
        }
        return
    }
    choosing?.let { index ->
        SectionChoiceScreen(model, index, onBack = { choosing = null }) { dir ->
            scope.launch { model.loadMore(dir, index, current()) }
        }
        return
    }
    BackHandler(onBack = onBack)
    val route = model.route

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back")) }
                    Text(L10n.t("Plan in sections"), fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { model.reverse() }, enabled = model.stops.any { it.place != null }) {
                        Icon(Icons.Filled.SwapVert, L10n.t("Reverse journey"))
                    }
                }
            }
            // Nothing laid out yet: the plans from before, to open again.
            if (model.isBlank && draftList.isNotEmpty()) item("drafts") {
                DraftsCard(draftList, onOpen = { d -> model = SectionPlanModel.restore(d, search = search) }, onDelete = { d -> drafts.remove(d.id) })
            }
            // The whole journey first: what the sections add up to, or what is still missing.
            item("journey") { SectionBox { JourneyCard(model) } }
            item("depart") {
                SectionBox {
                    Text(L10n.t("Depart"), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionChip(Icons.Filled.Schedule, Fmt.dayLabel(model.date) + ", " + Fmt.time(model.date), L10n.t("Depart at")) { pickingTime = TimeTarget.Depart }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { model.leavesNow = true; model.setDate(Instant.now()) }, enabled = !model.leavesNow) {
                            Icon(Icons.Filled.Update, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                            Text(L10n.t("Now"), fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
            // The itinerary on one stroke (iOS JourneyRail): each place with its times and what belongs to it, each
            // section with its way.
            item("itinerary") {
                Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        val stops = model.stops
                        stops.indices.forEach { i ->
                            val last = i == stops.size - 1
                            if (i == 0) model.newDay(0)?.let { day -> Box(Modifier.padding(start = 30.dp)) { SectionDayHeader(day) } }
                            JourneyRailRow(if (i == 0) RailMark.START else if (last) RailMark.END else RailMark.VIA) {
                                StopRow(model, i, onPick = { picking = i }, onEdit = { editing = i })
                            }
                            if (last) Box(Modifier.padding(start = 30.dp)) { StopDetails(model, i, onTime = { pickingTime = it }) }
                            else JourneyRailRow(RailMark.LINE) { StopDetails(model, i, onTime = { pickingTime = it }) }
                            if (i < model.sections.size) {
                                if (i > 0) model.newDay(i)?.let { day -> JourneyRailRow(RailMark.LINE) { SectionDayHeader(day) } }
                                JourneyRailRow(RailMark.LINE) {
                                    SectionCard(model, i, reduceMotion, onChoose = { choosing = i }, onRetry = { retry++ },
                                        onInsert = { model.insertStop(i + 1); picking = i + 1 })
                                }
                            }
                        }
                        if (model.canAddStop) {
                            Surface(onClick = { model.addStop(); picking = model.stops.size - 2 }, shape = RoundedCornerShape(50), color = ink.fill, contentColor = ink.ink,
                                modifier = Modifier.padding(start = 30.dp, top = 6.dp, bottom = 8.dp).heightIn(min = 34.dp)) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                                    Text(" " + L10n.t("Add a stop in between"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                Text(L10n.t("Each section starts when the one before has arrived, plus the time you stay."), color = ink.muted, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 6.dp))
            }
        }
        // "Show route" with the times, at the bottom while the journey is complete.
        // Comes and goes with a short slide instead of jumping (iOS: move from the bottom with a fade).
        // The last route stays in the bar while it slides away.
        val lastRoute = remember { arrayOfNulls<Itinerary>(1) }
        if (route != null) lastRoute[0] = route
        AnimatedVisibility(route != null,
            enter = if (reduceMotion) EnterTransition.None else slideInVertically { it } + fadeIn(),
            exit = if (reduceMotion) ExitTransition.None else slideOutVertically { it } + fadeOut()) {
            val shown = lastRoute[0] ?: return@AnimatedVisibility
            Button(onClick = { onOpen(shown) }, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 52.dp),
                shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk)) {
                Text(Fmt.time(shown.startTime, shown.legs.firstOrNull()?.from?.tz) + " – " + Fmt.time(shown.endTime, shown.legs.lastOrNull()?.to?.tz),
                    fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, modifier = Modifier.weight(1f))
                Text(L10n.t("Show route"), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp))
            }
        }
    }

    editing?.let { index ->
        if (index !in 1 until model.stops.size - 1) { editing = null; return@let }
        StopSheet(model, index, onDismiss = { editing = null }, onTime = { pickingTime = it })
    }

    pickingTime?.let { target ->
        val shown: Instant = when (target) {
            TimeTarget.Depart -> model.date
            is TimeTarget.LeaveAt -> model.stops.getOrNull(target.index)?.let { s -> s.leaveAt ?: model.earliest(target.index) } ?: model.date
            is TimeTarget.ArriveBy -> model.stops.getOrNull(target.index)?.arriveBy ?: model.suggestedArriveBy(target.index)
        }
        val overnight = target is TimeTarget.LeaveAt && model.stops.getOrNull(target.index)?.overnight == true
        val withDay = when (target) {
            TimeTarget.Depart -> true
            is TimeTarget.LeaveAt -> overnight
            is TimeTarget.ArriveBy -> otherDay(model.date, shown) || (model.summary?.days ?: 1) > 1
        }
        SectionDateTimeDialog(shown, withDay, onDismiss = { pickingTime = null }) { picked ->
            pickingTime = null
            when (target) {
                TimeTarget.Depart -> model.setDate(picked)
                is TimeTarget.LeaveAt -> {
                    // A time alone before the journey starts is meant for the next day.
                    val t = if (!withDay && picked.isBefore(model.date)) picked.plusSeconds(86_400) else picked
                    model.setLeaveAt(t, target.index)
                }
                is TimeTarget.ArriveBy -> model.setArriveBy(if (!withDay && picked.isBefore(model.date)) picked.plusSeconds(86_400) else picked, target.index)
            }
        }
    }
}

/** A card of the screen: white matte on the ground, 16 dp inside. */
@Composable
private fun SectionBox(content: @Composable () -> Unit) {
    val ink = LocalInk.current
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

/** Picks a time ([withDay]: the day first, then the time) starting from [initial]; the date stays when only the time is picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SectionDateTimeDialog(initial: Instant, withDay: Boolean, onDismiss: () -> Unit, onPick: (Instant) -> Unit) {
    val zone = ZoneId.systemDefault()
    val start = initial.atZone(zone)
    var day by remember { mutableStateOf(if (withDay) null else start.toLocalDate()) }
    val chosenDay = day
    if (chosenDay == null) {
        // The Material date picker counts days as UTC midnight.
        val ds = rememberDatePickerState(initialSelectedDateMillis = start.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = {
                day = ds.selectedDateMillis?.let { ms -> Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate() } ?: start.toLocalDate()
            }) { Text(L10n.t("OK")) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(L10n.t("Cancel")) } }) {
            DatePicker(ds)
        }
    } else {
        val tp = rememberTimePickerState(start.hour, start.minute, is24Hour = Fmt.timePattern.startsWith("H"))
        AlertDialog(onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = { onPick(chosenDay.atTime(LocalTime.of(tp.hour, tp.minute)).atZone(zone).toInstant()) }) { Text(L10n.t("OK")) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(L10n.t("Cancel")) } },
            text = { TimePicker(tp) })
    }
}

/** "Your section plans": the last few, newest first; a tap opens one, holding it offers to delete it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DraftsCard(list: List<SectionPlanDraft>, onOpen: (SectionPlanDraft) -> Unit, onDelete: (SectionPlanDraft) -> Unit) {
    val ink = LocalInk.current
    SectionBox {
        Text(L10n.t("Your section plans"), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        list.forEach { d ->
            var menu by remember(d.id) { mutableStateOf(false) }
            Box {
                Column(Modifier.fillMaxWidth().heightIn(min = 44.dp).combinedClickable(onClick = { onOpen(d) }, onLongClick = { menu = true }).padding(vertical = 4.dp)) {
                    Text(d.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(Fmt.dayLabel(d.savedAt) + ", " + Fmt.time(d.savedAt), color = ink.muted, fontSize = 13.sp, maxLines = 1)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(L10n.t("Delete"), color = ink.danger) }, onClick = { menu = false; onDelete(d) })
                }
            }
        }
    }
}

/** Times and duration, every line on one strip, the changes, the time at the stops, the days and the fare; what does
 *  not work (too late somewhere, a kept connection missed); while the sections are still being found, what is missing
 *  or that it is planning. */
@Composable
private fun JourneyCard(model: SectionPlanModel) {
    val ink = LocalInk.current
    val route = model.route
    val summary = model.summary
    when {
        route != null && summary != null -> {
            if (summary.days > 1) Text(Fmt.dayLabel(summary.start, route.legs.firstOrNull()?.from?.tz) + " – " + Fmt.dayLabel(summary.end, route.legs.lastOrNull()?.to?.tz) +
                " · " + L10n.f("%lld days", summary.days), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Fmt.time(summary.start, route.legs.firstOrNull()?.from?.tz) + " – " + Fmt.time(summary.end, route.legs.lastOrNull()?.to?.tz),
                    fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, modifier = Modifier.weight(1f))
                summary.price?.let { p ->
                    Text("≈ " + p.formattedAmount, color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.padding(end = 8.dp).semantics { contentDescription = L10n.f("Fare estimate: %@", p.formattedAmount) })
                }
                Text(Fmt.duration(summary.durationSeconds.toInt()), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            RouteStrip(route, showsTime = true)
            Text(listOfNotNull(
                if (summary.changes == 0) L10n.t("Direct") else if (summary.changes == 1) L10n.t("1 change") else L10n.f("%lld changes", summary.changes),
                if (summary.stayedSeconds >= 60) L10n.f("%@ at stops", Fmt.duration(summary.stayedSeconds.toInt())) else null,
            ).joinToString("  ·  "), color = ink.muted, fontSize = 13.sp)
            // What does not work, one line each (the fix is at the place itself).
            model.lateStops.forEach { i -> SectionWarn(L10n.f("Too late at %@", model.stops.getOrNull(i)?.place?.title ?: "")) }
            model.missedSections.forEach { i -> SectionWarn(L10n.f("Section %lld: the kept connection can no longer be reached.", i + 1)) }
        }
        !model.isComplete -> Text(L10n.t("Choose a place for each stop."), color = ink.muted, fontSize = 14.sp)
        model.isLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(color = ink.ink, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            Text("  " + L10n.t("Plan in sections"), color = ink.muted, fontSize = 14.sp)
        }
        model.missedSections.isNotEmpty() -> SectionWarn(L10n.f("Section %lld: the kept connection can no longer be reached.", model.missedSections.first() + 1))
        else -> model.sections.indexOfFirst { it.state == SectionState.FAILED || it.state == SectionState.EMPTY }.takeIf { it >= 0 }?.let { i ->
            SectionWarn(L10n.f("Section %lld has no way yet.", i + 1))
        } ?: CircularProgressIndicator(color = ink.ink, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
    }
}

/** A warning line in the delay colour. */
@Composable
private fun SectionWarn(text: String) {
    val ink = LocalInk.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Warning, null, Modifier.size(15.dp), tint = ink.delay)
        Text(" $text", color = ink.delay, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** "Sat, 6 Dec" above the part of a journey over several days that starts that day. */
@Composable
private fun SectionDayHeader(day: Instant) {
    Text(Fmt.dayLabel(day), color = LocalInk.current.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp).semantics { heading() })
}

/** A small ink capsule with a symbol and a word (stay, night, a time, "Be there by"), 44 dp tall to tap. */
@Composable
private fun SectionChip(icon: ImageVector, text: String, description: String? = null, onClick: () -> Unit) {
    val ink = LocalInk.current
    Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
        Surface(onClick = onClick, shape = RoundedCornerShape(50), color = ink.fill, contentColor = ink.ink,
            modifier = if (description != null) Modifier.semantics { contentDescription = "$description, $text" } else Modifier) {
            Row(Modifier.padding(horizontal = 9.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(13.dp))
                Text(" $text", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** The small x next to a time that takes it away again. */
@Composable
private fun SectionClearButton(label: String, onClick: () -> Unit) {
    val ink = LocalInk.current
    IconButton(onClick = onClick, modifier = Modifier.size(width = 36.dp, height = 44.dp)) {
        Surface(shape = CircleShape, color = ink.fill, contentColor = ink.muted) { Icon(Icons.Filled.Close, label, Modifier.padding(6.dp).size(14.dp)) }
    }
}

/** "10:13 → 10:40" at a place in between, "Leave at 10:03" at the start, "Arrive 10:55" at the end; leaving on another
 *  day (after a night): "18:05 → Sat, 6 Dec, 09:12". */
private fun timesLine(arrival: Instant?, departure: Instant?): String? = when {
    arrival != null && departure != null ->
        if (otherDay(arrival, departure)) Fmt.time(arrival) + " → " + Fmt.dayLabel(departure) + ", " + Fmt.time(departure)
        else Fmt.time(arrival) + " → " + Fmt.time(departure)
    arrival != null -> L10n.f("Arrive %@", Fmt.time(arrival))
    departure != null -> L10n.f("Leave at %@", Fmt.time(departure))
    else -> null
}

/** A place: its name (tap: another one; hold: move it up or down) and the times there; places in between also how
 *  long you stay (or the time you leave, or a night there) as a chip that opens [StopSheet]; the destination offers
 *  "Be there by". */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StopRow(model: SectionPlanModel, index: Int, onPick: () -> Unit, onEdit: () -> Unit) {
    val ink = LocalInk.current
    val stops = model.stops
    val stop = stops[index]
    val between = index in 1 until stops.size - 1
    val arrival = if (index > 0) model.sections.getOrNull(index - 1)?.route?.endTime else null
    val departure = model.sections.getOrNull(index)?.route?.startTime
    var moveMenu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().combinedClickable(onClick = onPick, onLongClick = { if (stops.size > 2) moveMenu = true }).padding(vertical = 10.dp)) {
                Text(stop.place?.title ?: L10n.t(if (between) "Where do you stop?" else "Where to?"), fontWeight = FontWeight.SemiBold,
                    color = if (stop.place == null) ink.muted else ink.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                timesLine(arrival, departure)?.let { Text(it, color = ink.muted, fontSize = 13.sp, maxLines = 1) }
            }
            // Instead of dragging (iOS): one position up or down.
            DropdownMenu(expanded = moveMenu, onDismissRequest = { moveMenu = false }) {
                if (index > 0) DropdownMenuItem(text = { Text(L10n.t("Move up")) }, leadingIcon = { Icon(Icons.Filled.KeyboardArrowUp, null) },
                    onClick = { moveMenu = false; model.moveStop(index, -1) })
                if (index < stops.size - 1) DropdownMenuItem(text = { Text(L10n.t("Move down")) }, leadingIcon = { Icon(Icons.Filled.KeyboardArrowDown, null) },
                    onClick = { moveMenu = false; model.moveStop(index, 1) })
            }
        }
        if (between) {
            // How long to stay, its set departure or a night there, as one chip; a tap opens everything this place can
            // have ([StopSheet], Dec 2026: before, a menu of words).
            val leave = stop.leaveAt
            val description = if (stop.overnight) L10n.t("Stay overnight") else L10n.f("Stay: %@", Fmt.duration(stop.stay * 60))
            Box(Modifier.testTag("sectionStay")) {
                when {
                    stop.overnight -> SectionChip(Icons.Filled.NightsStay, L10n.t("Overnight"), description, onEdit)
                    leave != null -> SectionChip(Icons.Filled.Schedule, L10n.f("Leave at %@", Fmt.time(leave)), description, onEdit)
                    else -> SectionChip(Icons.Filled.HourglassEmpty, if (stop.stay == 0) L10n.t("No stay") else Fmt.duration(stop.stay * 60), description, onEdit)
                }
            }
        } else if (index > 0 && stop.arriveBy == null) {
            // The destination: "Be there by" (a meeting, a train to catch elsewhere).
            SectionChip(Icons.Filled.Flag, L10n.t("Be there by")) { model.setArriveBy(model.suggestedArriveBy(index), index) }
        }
    }
}

/**
 * Everything one place in between can have, to see at a glance (iOS SectionStopSheet, Dec 2026, "set parameters per
 * stop"): how long to stay as tiles (or a night there), a set time to leave, "Be there by" with its time, and taking it
 * out. Every change searches the sections from this place on again. Times are picked in the screen's time dialog ([onTime]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StopSheet(model: SectionPlanModel, index: Int, onDismiss: () -> Unit, onTime: (TimeTarget) -> Unit) {
    val ink = LocalInk.current
    val stop = model.stops.getOrNull(index) ?: return
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ink.ground) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stop.place?.title ?: L10n.t("Stop in between"), fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() })
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("sectionStopDone")) {
                    Text(L10n.t("Done"), fontWeight = FontWeight.SemiBold, color = ink.ink)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(L10n.t("Stay"), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                OptionTileGrid(3, SectionPlan.STAYS.map { m ->
                    OptionTileSpec(if (m == 0) Icons.Filled.SwapHoriz else Icons.Filled.HourglassEmpty,
                        if (m == 0) L10n.t("No stay") else Fmt.duration(m * 60),
                        !stop.overnight && stop.leaveAt == null && stop.stay == m, tag = "sectionStayTile-$m") {
                        model.setLeaveAt(null, index)
                        model.setStay(m, index)
                    }
                } + OptionTileSpec(Icons.Filled.NightsStay, L10n.t("Overnight"), stop.overnight, tag = "sectionOvernightTile") {
                    model.setOvernight(!stop.overnight, index)
                })
            }
            Surface(shape = RoundedCornerShape(14.dp), color = ink.surface) {
                Column(Modifier.animateContentSize()) {
                    val leave = stop.leaveAt
                    Box(Modifier.testTag("sectionLeaveAtSwitch")) {
                        SwitchRow(L10n.t("Set a departure time"), leave != null) { on ->
                            if (on) {
                                // From when the section in front arrives (or the stay after it), on the next 5 minutes.
                                val base = model.earliest(index) ?: model.date
                                model.setLeaveAt(Instant.ofEpochSecond(Math.floorDiv(base.epochSecond + 299, 300L) * 300), index)
                            } else model.setLeaveAt(null, index)
                        }
                    }
                    if (leave != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(L10n.t("Depart at"), color = ink.muted, modifier = Modifier.weight(1f))
                        Box(Modifier.testTag("sectionLeaveAt")) {
                            SectionChip(Icons.Filled.Schedule, if (stop.overnight) Fmt.dayLabel(leave) + ", " + Fmt.time(leave) else Fmt.time(leave),
                                L10n.t("Depart at")) { onTime(TimeTarget.LeaveAt(index)) }
                        }
                    }
                    HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(start = 16.dp))
                    val deadline = stop.arriveBy
                    Box(Modifier.testTag("sectionArriveBySwitch")) {
                        SwitchRow(L10n.t("Be there by"), deadline != null) { on ->
                            model.setArriveBy(if (on) model.suggestedArriveBy(index) else null, index)
                        }
                    }
                    if (deadline != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(L10n.t("Be there by"), color = ink.muted, modifier = Modifier.weight(1f))
                        SectionChip(Icons.Filled.Schedule, Fmt.dayLabel(deadline) + ", " + Fmt.time(deadline), L10n.t("Be there by")) {
                            onTime(TimeTarget.ArriveBy(index))
                        }
                    }
                }
            }
            Surface(onClick = { onDismiss(); model.removeStop(index) }, shape = RoundedCornerShape(14.dp), color = ink.surface, contentColor = ink.danger,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Delete, null, Modifier.size(18.dp))
                    Text("  " + L10n.t("Remove stop"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Under a place, on the stroke: when to go on after a night there, "Be there by" with its time, what is late and how
 *  to fix it, and the time to change. */
@Composable
private fun StopDetails(model: SectionPlanModel, index: Int, onTime: (TimeTarget) -> Unit) {
    val ink = LocalInk.current
    val stop = model.stops[index]
    val between = index in 1 until model.stops.size - 1
    Column(Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (stop.overnight && between) {
            val on = stop.leaveAt ?: model.earliest(index)
                ?: SectionPlan.nextMorning(model.sections.getOrNull(index - 1)?.route?.endTime ?: model.date, model.zone)
            SectionDetailRow(Icons.Filled.NightsStay, L10n.t("Overnight")) {
                SectionChip(Icons.Filled.Schedule, Fmt.dayLabel(on) + ", " + Fmt.time(on), L10n.t("Depart at")) { onTime(TimeTarget.LeaveAt(index)) }
                SectionClearButton(L10n.t("Stay after arriving")) { model.setOvernight(false, index) }
            }
        }
        val deadline = stop.arriveBy
        if (deadline != null && index > 0) {
            val withDay = otherDay(model.date, deadline) || (model.summary?.days ?: 1) > 1
            SectionDetailRow(Icons.Filled.Flag, L10n.t("Be there by")) {
                SectionChip(Icons.Filled.Schedule, if (withDay) Fmt.dayLabel(deadline) + ", " + Fmt.time(deadline) else Fmt.time(deadline), L10n.t("Be there by")) {
                    onTime(TimeTarget.ArriveBy(index))
                }
                SectionClearButton(L10n.t("Remove arrival time")) { model.setArriveBy(null, index) }
            }
        }
        val late = model.lateness(index)
        val arrival = model.sections.getOrNull(index - 1)?.route?.endTime
        if (late != null && arrival != null) {
            SectionWarn(L10n.f("Arrives %@, %@ too late", Fmt.time(arrival), Fmt.duration(late)))
            val fix = model.fix(index)
            if (fix != null) {
                val title = when (fix) {
                    is SectionPlanModel.Fix.StartEarlier -> L10n.f("Leave at %@", Fmt.time(fix.time))
                    is SectionPlanModel.Fix.LeaveEarlier -> L10n.f("Leave %@ at %@", model.stops.getOrNull(fix.stop)?.place?.title ?: "", Fmt.time(fix.time))
                }
                Surface(onClick = { model.apply(fix) }, shape = RoundedCornerShape(50), color = ink.fill, contentColor = ink.ink,
                    modifier = Modifier.padding(vertical = 4.dp).heightIn(min = 36.dp)) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                }
            } else {
                Text(L10n.t("Not possible in time from here. Start earlier or stay shorter."), color = ink.muted, fontSize = 13.sp)
            }
        }
        val change = if (!stop.overnight) model.change(index) else null
        if (change != null) {
            val time = Fmt.duration(maxOf(0, change.buffer))
            if (change.isTight) SectionWarn(L10n.f("Only %@ to change", time))
            else {
                val changing = stop.stay == 0 && stop.leaveAt == null
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    Icon(if (changing) Icons.Filled.SwapHoriz else Icons.Filled.HourglassEmpty, null, Modifier.size(15.dp), tint = ink.muted)
                    Text(" " + if (changing) L10n.f("%@ to change", time) else L10n.f("%@ here", time), color = ink.muted, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun SectionDetailRow(icon: ImageVector, label: String, trailing: @Composable () -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(15.dp), tint = ink.muted)
        Text(" $label", color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** The way between two places: how to travel as four ink chips, this section's own options and a "+" for a place in
 *  between; then the way found (tap: another departure), "Keep this connection" and "Change at…", or what the section
 *  waits for. */
@Composable
private fun SectionCard(model: SectionPlanModel, index: Int, reduceMotion: Boolean, onChoose: () -> Unit, onRetry: () -> Unit, onInsert: () -> Unit) {
    val ink = LocalInk.current
    val section = model.sections[index]
    val ticket = model.anchor?.index == index
    Column(Modifier.fillMaxWidth().padding(end = 12.dp, top = 4.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionMode.entries.forEach { m ->
                val on = section.mode == m
                Surface(onClick = { model.setMode(m, index) }, enabled = !ticket || m == SectionMode.TRANSIT, shape = RoundedCornerShape(50),
                    color = if (on) ink.ink else ink.fill, contentColor = if (on) ink.onInk else ink.ink,
                    modifier = Modifier.semantics { contentDescription = m.title }) {
                    Icon(m.icon(), null, Modifier.padding(horizontal = 12.dp, vertical = 8.dp).size(18.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            if (section.mode == SectionMode.TRANSIT) OptionsMenu(model, index)
            if (model.canAddStop) IconButton(onClick = onInsert, modifier = Modifier.size(width = 36.dp, height = 44.dp)) {
                Surface(shape = CircleShape, color = ink.fill, contentColor = ink.ink) { Icon(Icons.Filled.Add, L10n.t("Add a stop here"), Modifier.padding(7.dp).size(16.dp)) }
            }
        }
        if (section.mode == SectionMode.TRANSIT) section.searchOptions.summary?.let { s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Tune, null, Modifier.size(14.dp), tint = ink.muted)
                Text(" $s", color = ink.muted, fontSize = 13.sp, maxLines = 2)
            }
        }
        // Results, waiting and failures fade into each other instead of jumping (Dec 2026, "smoother"; none with
        // "Remove animations").
        AnimatedContent(section.state, Modifier.fillMaxWidth(), label = "section",
            transitionSpec = {
                if (reduceMotion) EnterTransition.None togetherWith ExitTransition.None
                else (fadeIn(tween(220)) togetherWith fadeOut(tween(120))).using(SizeTransform(clip = false))
            }) { state ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state) {
            // The same soft field the way found will fill (Dec 2026): it fades in where the spinner was, no jump.
            SectionState.LOADING -> Surface(shape = RoundedCornerShape(14.dp), color = ink.fill, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = ink.ink, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Icon(section.mode.icon(), null, Modifier.size(15.dp), tint = ink.muted)
                    Text(" " + section.mode.title, color = ink.muted, fontSize = 13.sp)
                }
            }
            SectionState.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("This section could not be loaded."), color = ink.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onRetry) { Text(L10n.t("Try again"), color = ink.ink) }
            }
            SectionState.EMPTY -> Text(L10n.t("No way found for this section. Try another way to travel or another time."), color = ink.delay, fontSize = 13.sp)
            SectionState.IDLE -> Text(when (model.waiting(index)) {
                SectionPlanModel.Waiting.PLACE -> L10n.t("Choose a place for each stop.")
                SectionPlanModel.Waiting.SECTION_BEFORE -> L10n.t("Waiting for the section before.")
                null -> section.mode.title
            }, color = ink.muted, fontSize = 13.sp)
            SectionState.FOUND -> section.route?.let { r ->
                Surface(onClick = onChoose, shape = RoundedCornerShape(14.dp), color = ink.fill,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = L10n.t("Choose another departure") }) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) { SectionSummary(r, section.mode, canChoose = true, pinned = section.pinned) }
                }
                if (model.isMissed(index)) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionWarn(L10n.t("This connection can no longer be reached.")) }
                    TextButton(onClick = { model.planAgain(index) }) { Text(L10n.t("Plan again"), color = ink.ink, fontWeight = FontWeight.SemiBold) }
                }
                if (ticket) Text(L10n.t("The ride on your ticket"), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!ticket) TextButton(onClick = { model.setPinned(!section.pinned, index) }) {
                        Icon(Icons.Filled.PushPin, null, Modifier.size(15.dp), tint = if (section.pinned) ink.ink else ink.muted)
                        Text(" " + L10n.t(if (section.pinned) "Connection kept" else "Keep this connection"), color = ink.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    // Choose the change point yourself (#10): split the section at a stop of this way.
                    val points = model.changePoints(index)
                    if (points.isNotEmpty() && model.canAddStop) {
                        var open by remember { mutableStateOf(false) }
                        Box {
                            TextButton(onClick = { open = true }) {
                                Icon(Icons.AutoMirrored.Filled.CallSplit, null, Modifier.size(15.dp), tint = ink.ink)
                                Text(" " + L10n.t("Change at…"), color = ink.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                points.take(30).forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { open = false; model.split(index, p) }) }
                            }
                        }
                    }
                }
            }
        }
        }
        }
    }
}

/** This section's own options (SectionOptions): without long-distance trains or buses, at most so many changes,
 *  step-free, bike on board. The key is ink while anything is set. */
@Composable
private fun OptionsMenu(model: SectionPlanModel, index: Int) {
    val ink = LocalInk.current
    val o = model.sections[index].searchOptions
    val on = !o.isDefault
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(width = 36.dp, height = 44.dp).semantics {
            contentDescription = L10n.t("Options for this section") + (o.summary?.let { ", $it" } ?: "")
        }) {
            Surface(shape = CircleShape, color = if (on) ink.ink else ink.fill, contentColor = if (on) ink.onInk else ink.ink) {
                Icon(Icons.Filled.Tune, null, Modifier.padding(7.dp).size(16.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val toggles: List<Triple<String, Boolean, (Boolean) -> SectionOptions>> = listOf(
                Triple("Without long-distance trains", o.noLongDistanceTrains) { v -> o.copy(noLongDistanceTrains = v) },
                Triple("Without long-distance buses", o.noCoaches) { v -> o.copy(noCoaches = v) },
                Triple("Step-free", o.stepFree) { v -> o.copy(stepFree = v) },
                Triple("Bike on board", o.bikeAlong) { v -> o.copy(bikeAlong = v) },
            )
            toggles.forEachIndexed { i, (key, value, change) ->
                if (i == 2) {
                    // How many changes between the trains and the access (as in the route options).
                    HorizontalDivider(color = ink.hairline)
                    Text(L10n.t("Changes"), color = ink.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                    RouteOptions.transferChoices.forEach { n ->
                        DropdownMenuItem(text = { Text(RouteOptions.transferTitle(n)) },
                            trailingIcon = { if (o.maxTransfers == n) Icon(Icons.Filled.Check, L10n.t("Selected")) },
                            onClick = { model.setOptions(o.copy(maxTransfers = n), index) })
                    }
                    HorizontalDivider(color = ink.hairline)
                }
                DropdownMenuItem(text = { Text(L10n.t(key)) }, trailingIcon = { if (value) Icon(Icons.Filled.Check, L10n.t("Selected")) },
                    onClick = { model.setOptions(change(!value), index) })
            }
            if (on) {
                HorizontalDivider(color = ink.hairline)
                DropdownMenuItem(text = { Text(L10n.t("Reset")) }, onClick = { open = false; model.setOptions(SectionOptions(), index) })
            }
        }
    }
}

/** One section's way: times and duration on one line (never cut), the lines below and wrapping. */
@Composable
private fun SectionSummary(r: Itinerary, mode: SectionMode, canChoose: Boolean = false, pinned: Boolean = false) {
    val ink = LocalInk.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Fmt.time(r.startTime, r.legs.firstOrNull()?.from?.tz) + " – " + Fmt.time(r.endTime, r.legs.lastOrNull()?.to?.tz),
                fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, modifier = Modifier.weight(1f))
            if (pinned) Icon(Icons.Filled.PushPin, L10n.t("Connection kept"), Modifier.padding(end = 6.dp).size(14.dp), tint = ink.ink)
            Fares.estimate(r)?.let { f -> Text("≈ " + f.formattedAmount + "  ", color = ink.muted, fontSize = 13.sp, maxLines = 1) }
            Text(Fmt.duration(r.duration), color = ink.muted, fontSize = 13.sp, maxLines = 1)
            if (canChoose) Icon(Icons.Filled.ExpandMore, null, Modifier.padding(start = 4.dp).size(16.dp), tint = ink.muted)
        }
        if (r.transitLegs.isNotEmpty()) RouteStrip(r, showsTime = false)
        else Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(mode.icon(), null, Modifier.size(15.dp), tint = ink.muted)
            Text(" " + mode.title, color = ink.muted, fontSize = 13.sp)
        }
    }
}

/** The ways to travel one section, earliest arrival first, with "Earlier" above and "Later" below to load more
 *  departures (iOS SectionChoiceView). */
@Composable
private fun SectionChoiceScreen(model: SectionPlanModel, index: Int, onBack: () -> Unit, onMore: (Direction) -> Unit) {
    val ink = LocalInk.current
    BackHandler(onBack = onBack)
    val section = model.sections.getOrNull(index) ?: return
    val title = (model.stops.getOrNull(index)?.place?.title ?: "") + " → " + (model.stops.getOrNull(index + 1)?.place?.title ?: "")
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Cancel")) }
                Column(Modifier.weight(1f)) {
                    Text(L10n.t("Choose a departure"), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text(title, color = ink.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item { SectionMoreButton(Direction.EARLIER, section.loadingMore) { onMore(Direction.EARLIER) } }
        section.options.forEachIndexed { o, r ->
            item {
                val on = o == section.chosen
                Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clickable { model.choose(o, index); onBack() }, shape = RoundedCornerShape(12.dp),
                    color = if (on) ink.fill else ink.surface, border = if (on) null else BorderStroke(1.dp, ink.hairline)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionSummary(r, section.mode) }
                        if (on) Icon(Icons.Filled.Check, L10n.t("Selected"), Modifier.padding(start = 8.dp).size(18.dp), tint = ink.ink)
                    }
                }
            }
        }
        item { SectionMoreButton(Direction.LATER, section.loadingMore) { onMore(Direction.LATER) } }
        item {
            Text(L10n.t("The sections after this one are planned again from when you arrive."), color = ink.muted, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 24.dp))
        }
    }
}

/** "Earlier" / "Later": more departures of this section, the chosen one stays chosen. */
@Composable
private fun SectionMoreButton(direction: Direction, loading: Direction?, onClick: () -> Unit) {
    val ink = LocalInk.current
    TextButton(onClick = onClick, enabled = loading == null, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
        if (loading == direction) CircularProgressIndicator(color = ink.ink, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        else Icon(if (direction == Direction.EARLIER) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp), tint = ink.ink)
        Text(" " + L10n.t(if (direction == Direction.EARLIER) "Earlier" else "Later"), color = ink.ink, fontWeight = FontWeight.SemiBold)
    }
}
