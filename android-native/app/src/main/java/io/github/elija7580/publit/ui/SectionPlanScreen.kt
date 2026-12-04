// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.SavedPlace
import io.github.elija7580.publit.data.SectionMode
import io.github.elija7580.publit.data.SectionPlan
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.elija7580.publit.data.PlanVia
import java.time.Instant
import java.time.ZoneId

private enum class SectionState { IDLE, LOADING, FAILED, EMPTY, FOUND }

/** A place of the journey: its stay, or a set time to leave it instead (iOS SectionPlanModel.Stop.leaveAt). */
private data class PlanStop(val place: Endpoint?, val stay: Int = SectionPlan.DEFAULT_STAY, val leaveAt: Instant? = null)

private data class PlanSection(val mode: SectionMode = SectionMode.TRANSIT, val state: SectionState = SectionState.IDLE,
                               val options: List<Itinerary> = emptyList(), val chosen: Int = 0) {
    val route: Itinerary? get() = options.getOrNull(chosen)
}

/** The street mode's symbol for a way to travel ("TRAM" for public transport). */
private fun SectionMode.icon() = modeIcon(streetMode ?: "TRAM")

/**
 * Plan → "Plan in sections" (SectionPlanView on iOS, #144): places in order, a way to travel between each two
 * and a stay at the places in between (or a set time to leave them). Sections are searched one after the other,
 * each from when the one in front arrives plus the stay; "Show route" opens them together as one route.
 * Dec 2026 (iOS polish): the journey at a glance on top, the itinerary on one stroke with the times at each place,
 * the way to travel as ink chips, and each section says what it waits for. [vias]: the Plan form's stops in between,
 * which become places with their stays ("Plan each part separately").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SectionPlanScreen(vm: PlanViewModel, from: Endpoint, to: Endpoint?, saved: List<SavedPlace>, vias: List<PlanVia> = emptyList(),
                      onBack: () -> Unit, onOpen: (Itinerary) -> Unit) {
    val ink = LocalInk.current
    val stops = remember {
        mutableStateListOf<PlanStop>().apply {
            add(PlanStop(from))
            vias.forEach { v -> add(PlanStop(Endpoint.At(v.name, v.point ?: return@forEach), stay = v.stayMinutes)) }
            add(PlanStop(to))
        }
    }
    val sections = remember { mutableStateListOf<PlanSection>().apply { repeat(stops.size - 1) { add(PlanSection()) } } }
    var revision by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf<Int?>(null) }
    var leaveFor by remember { mutableStateOf<Int?>(null) }
    val start = remember { vm.state.value.time ?: Instant.now() }

    /** Every section from `index` on is searched again. */
    fun invalidate(index: Int) {
        for (i in sections.indices) if (i >= index) sections[i] = sections[i].copy(state = SectionState.IDLE, options = emptyList(), chosen = 0)
        revision++
    }
    fun earliest(i: Int): Instant? = SectionPlan.earliest(i, start, sections.getOrNull(i - 1)?.route?.endTime, stops[i].stay, stops[i].leaveAt)

    LaunchedEffect(revision) {
        for (i in sections.indices) {
            if (sections[i].state == SectionState.FOUND) continue
            val a = stops[i].place ?: return@LaunchedEffect
            val b = stops[i + 1].place ?: return@LaunchedEffect
            val time = earliest(i) ?: return@LaunchedEffect
            sections[i] = sections[i].copy(state = SectionState.LOADING)
            val found = try { vm.sectionRoutes(a, b, time, sections[i].mode) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            if (found == null) { sections[i] = sections[i].copy(state = SectionState.FAILED); return@LaunchedEffect }
            sections[i] = sections[i].copy(options = found, chosen = 0, state = if (found.isEmpty()) SectionState.EMPTY else SectionState.FOUND)
            if (found.isEmpty()) return@LaunchedEffect
        }
    }

    picking?.let { index ->
        PlaceSearch(vm, allowHere = index == 0, onBack = { picking = null }, saved = saved) { e ->
            stops[index] = stops[index].copy(place = e)
            picking = null
            invalidate(maxOf(0, index - 1))
        }
        return
    }
    BackHandler(onBack = onBack)
    val chosen = sections.mapNotNull { it.route }
    val whole = if (chosen.size == sections.size) SectionPlan.chain(chosen) else null
    val summary = if (whole != null) SectionPlan.summary(chosen) else null

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back")) }
                Text(L10n.t("Plan in sections"), fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
            }
        }
        // The whole journey first: what the sections add up to, or what is still missing.
        item("journey") {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when {
                        whole != null && summary != null -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(Fmt.time(summary.start, whole.legs.firstOrNull()?.from?.tz) + " – " + Fmt.time(summary.end, whole.legs.lastOrNull()?.to?.tz),
                                    fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                                Text(Fmt.duration(summary.durationSeconds.toInt()), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            }
                            RouteStrip(whole, showsTime = true)
                            Text(listOfNotNull(
                                if (summary.changes == 0) L10n.t("Direct") else if (summary.changes == 1) L10n.t("1 change") else L10n.f("%lld changes", summary.changes),
                                if (summary.stayedSeconds >= 60) L10n.f("%@ at stops", Fmt.duration(summary.stayedSeconds.toInt())) else null,
                            ).joinToString("  ·  "), color = ink.muted, fontSize = 13.sp)
                            Button(onClick = { onOpen(whole) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk)) {
                                Text(L10n.t("Show route"), fontWeight = FontWeight.SemiBold)
                            }
                        }
                        stops.any { it.place == null } -> Text(L10n.t("Choose a place for each stop."), color = ink.muted, fontSize = 14.sp)
                        sections.any { it.state == SectionState.LOADING } -> CircularProgressIndicator(color = ink.ink, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        else -> sections.indexOfFirst { it.state == SectionState.FAILED || it.state == SectionState.EMPTY }.takeIf { it >= 0 }?.let { i ->
                            Text(L10n.f("Section %lld has no way yet.", i + 1), color = ink.delay, fontSize = 14.sp)
                        } ?: CircularProgressIndicator(color = ink.ink, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
        // The itinerary on one stroke (iOS JourneyRail): each place with its times there, each section with its way.
        item("itinerary") {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
                Column(Modifier.padding(vertical = 6.dp)) {
                    stops.indices.forEach { i ->
                        val mark = when (i) { 0 -> RailMark.START; stops.size - 1 -> RailMark.END; else -> RailMark.VIA }
                        JourneyRailRow(mark) {
                            StopRow(i, stops.size, stops[i],
                                arrival = sections.getOrNull(i - 1)?.route?.endTime, departure = sections.getOrNull(i)?.route?.startTime,
                                onPick = { picking = i },
                                onRemove = { stops.removeAt(i); sections.removeAt(i); invalidate(maxOf(0, i - 1)) },
                                onStay = { m -> stops[i] = stops[i].copy(stay = m, leaveAt = null); invalidate(i) },
                                onLeaveAt = { leaveFor = i },
                                onClearLeaveAt = { stops[i] = stops[i].copy(leaveAt = null); invalidate(i) })
                        }
                        if (i < sections.size) JourneyRailRow(RailMark.LINE) {
                            val waiting = when {
                                sections[i].state != SectionState.IDLE -> null
                                stops[i].place == null || stops[i + 1].place == null -> L10n.t("Choose a place for each stop.")
                                i > 0 && sections[i - 1].state != SectionState.FOUND -> L10n.t("Waiting for the section before.")
                                else -> null
                            }
                            SectionCard(sections[i], waiting, onMode = { m -> if (sections[i].mode != m) { sections[i] = sections[i].copy(mode = m); invalidate(i) } },
                                onChoose = { o -> sections[i] = sections[i].copy(chosen = o); invalidate(i + 1) },
                                onRetry = { invalidate(i) })
                        }
                    }
                    if (stops.size < SectionPlan.MAX_STOPS) {
                        Surface(onClick = {
                            stops.add(stops.size - 1, PlanStop(null))
                            sections.add(sections.size - 1, PlanSection(mode = sections.last().mode))
                            invalidate(maxOf(0, sections.size - 2))
                        }, shape = RoundedCornerShape(50), color = ink.fill, contentColor = ink.ink,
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

    leaveFor?.let { i ->
        val zone = ZoneId.systemDefault()
        val shown = (stops.getOrNull(i)?.leaveAt ?: earliest(i) ?: start).atZone(zone)
        val tp = rememberTimePickerState(shown.hour, shown.minute, is24Hour = Fmt.timePattern.startsWith("H"))
        AlertDialog(onDismissRequest = { leaveFor = null },
            confirmButton = { TextButton(onClick = {
                var t = shown.withHour(tp.hour).withMinute(tp.minute).withSecond(0).withNano(0).toInstant()
                // A time before the day's start is meant for the next day (an overnight journey).
                if (t.isBefore(start)) t = t.plusSeconds(86_400)
                if (i in stops.indices) { stops[i] = stops[i].copy(leaveAt = t); invalidate(i) }
                leaveFor = null
            }) { Text(L10n.t("OK")) } },
            dismissButton = { TextButton(onClick = { leaveFor = null }) { Text(L10n.t("Cancel")) } },
            title = { Text(L10n.t("Set a departure time")) },
            text = { TimePicker(tp) })
    }
}

/** A place: its name (tap: another one) and the times there; places in between also their stay or set departure. */
@Composable
private fun StopRow(index: Int, count: Int, stop: PlanStop, arrival: Instant?, departure: Instant?, onPick: () -> Unit, onRemove: () -> Unit,
                    onStay: (Int) -> Unit, onLeaveAt: () -> Unit, onClearLeaveAt: () -> Unit) {
    val ink = LocalInk.current
    val between = index in 1 until count - 1
    val times = when {
        arrival != null && departure != null -> Fmt.time(arrival) + " → " + Fmt.time(departure)
        arrival != null -> L10n.f("Arrive %@", Fmt.time(arrival))
        departure != null -> L10n.f("Leave at %@", Fmt.time(departure))
        else -> null
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onPick).padding(vertical = 10.dp)) {
            Text(stop.place?.title ?: L10n.t(if (between) "Where do you stop?" else "Where to?"), fontWeight = FontWeight.SemiBold,
                color = if (stop.place == null) ink.muted else ink.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            times?.let { Text(it, color = ink.muted, fontSize = 13.sp, maxLines = 1) }
        }
        if (between) {
            var open by remember { mutableStateOf(false) }
            Box {
                val leave = stop.leaveAt
                Surface(onClick = { open = true }, shape = RoundedCornerShape(50), color = ink.fill, contentColor = ink.ink,
                    modifier = Modifier.semantics { contentDescription = if (leave != null) L10n.f("Leave at %@", Fmt.time(leave)) else L10n.f("Stay: %@", Fmt.duration(stop.stay * 60)) }) {
                    Row(Modifier.padding(horizontal = 9.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (leave != null) Icons.Filled.Schedule else Icons.Filled.HourglassEmpty, null, Modifier.size(13.dp))
                        Text(" " + when {
                            leave != null -> Fmt.time(leave)
                            stop.stay == 0 -> L10n.t("No stay")
                            else -> Fmt.duration(stop.stay * 60)
                        }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    SectionPlan.STAYS.forEach { m ->
                        DropdownMenuItem(text = { Text(if (m == 0) L10n.t("No stay") else Fmt.duration(m * 60)) }, onClick = { open = false; onStay(m) })
                    }
                    HorizontalDivider(color = ink.hairline)
                    DropdownMenuItem(text = { Text(L10n.t("Set a departure time")) }, onClick = { open = false; onLeaveAt() })
                    if (leave != null) DropdownMenuItem(text = { Text(L10n.t("Stay after arriving")) }, onClick = { open = false; onClearLeaveAt() })
                    DropdownMenuItem(text = { Text(L10n.t("Remove stop"), color = ink.danger) }, onClick = { open = false; onRemove() })
                }
            }
        }
    }
}

/** The way between two places: how to travel as four ink chips, then the ways found (tap: take another), or what
 *  the section waits for. */
@Composable
private fun SectionCard(section: PlanSection, waiting: String?, onMode: (SectionMode) -> Unit, onChoose: (Int) -> Unit, onRetry: () -> Unit) {
    val ink = LocalInk.current
    Column(Modifier.fillMaxWidth().padding(end = 12.dp, top = 4.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionMode.entries.forEach { m ->
                val on = section.mode == m
                Surface(onClick = { onMode(m) }, shape = RoundedCornerShape(50), color = if (on) ink.ink else ink.fill,
                    contentColor = if (on) ink.onInk else ink.ink, modifier = Modifier.semantics { contentDescription = m.title }) {
                    Icon(m.icon(), null, Modifier.padding(horizontal = 14.dp, vertical = 8.dp).size(18.dp))
                }
            }
        }
        when (section.state) {
            SectionState.LOADING -> CircularProgressIndicator(color = ink.ink, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            SectionState.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("This section could not be loaded."), color = ink.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onRetry) { Text(L10n.t("Try again"), color = ink.ink) }
            }
            SectionState.EMPTY -> Text(L10n.t("No way found for this section. Try another way to travel or another time."), color = ink.delay, fontSize = 13.sp)
            SectionState.FOUND -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                section.options.take(4).forEachIndexed { o, r ->
                    val on = o == section.chosen
                    Surface(Modifier.fillMaxWidth().clickable { onChoose(o) }, shape = RoundedCornerShape(12.dp), color = if (on) ink.fill else ink.surface,
                        border = if (on) null else androidx.compose.foundation.BorderStroke(1.dp, ink.hairline)) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row {
                                Text(Fmt.time(r.startTime, r.legs.firstOrNull()?.from?.tz) + " – " + Fmt.time(r.endTime, r.legs.lastOrNull()?.to?.tz),
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                                Text(Fmt.duration(r.duration), color = ink.muted, fontSize = 13.sp)
                            }
                            if (r.transitLegs.isNotEmpty()) RouteStrip(r, showsTime = false)
                            else Text(section.mode.title, color = ink.muted, fontSize = 13.sp)
                        }
                    }
                }
            }
            SectionState.IDLE -> Text(waiting ?: section.mode.title, color = ink.muted, fontSize = 13.sp)
        }
    }
}
