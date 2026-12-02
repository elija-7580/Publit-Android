// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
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
import java.time.Instant

private enum class SectionState { IDLE, LOADING, FAILED, EMPTY, FOUND }

private data class PlanStop(val place: Endpoint?, val stay: Int = SectionPlan.DEFAULT_STAY)

private data class PlanSection(val mode: SectionMode = SectionMode.TRANSIT, val state: SectionState = SectionState.IDLE,
                               val options: List<Itinerary> = emptyList(), val chosen: Int = 0) {
    val route: Itinerary? get() = options.getOrNull(chosen)
}

/**
 * Plan → "Plan in sections" (SectionPlanView on iOS, #144): places in order, a way to travel between each two
 * and a stay at the places in between. Sections are searched one after the other, each from when the one in
 * front arrives plus the stay; "Show route" opens them together as one route.
 */
@Composable
fun SectionPlanScreen(vm: PlanViewModel, from: Endpoint, to: Endpoint?, saved: List<SavedPlace>, onBack: () -> Unit, onOpen: (Itinerary) -> Unit) {
    val ink = LocalInk.current
    val stops = remember { mutableStateListOf(PlanStop(from), PlanStop(to)) }
    val sections = remember { mutableStateListOf(PlanSection()) }
    var revision by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf<Int?>(null) }
    val start = remember { vm.state.value.time ?: Instant.now() }

    /** Every section from `index` on is searched again. */
    fun invalidate(index: Int) {
        for (i in sections.indices) if (i >= index) sections[i] = sections[i].copy(state = SectionState.IDLE, options = emptyList(), chosen = 0)
        revision++
    }

    LaunchedEffect(revision) {
        for (i in sections.indices) {
            if (sections[i].state == SectionState.FOUND) continue
            val a = stops[i].place ?: return@LaunchedEffect
            val b = stops[i + 1].place ?: return@LaunchedEffect
            val time = SectionPlan.earliest(i, start, sections.getOrNull(i - 1)?.route?.endTime, stops[i].stay) ?: return@LaunchedEffect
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
    val whole = if (sections.all { it.route != null }) SectionPlan.chain(sections.mapNotNull { it.route }) else null

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back")) }
                Text(L10n.t("Plan in sections"), fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
            }
            Text(L10n.t("Each section starts when the one before has arrived, plus the time you stay."), color = ink.muted, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp))
        }
        stops.indices.forEach { i ->
            item("stop$i") {
                StopRow(i, stops.size, stops[i], onPick = { picking = i },
                    onRemove = { stops.removeAt(i); sections.removeAt(i); invalidate(maxOf(0, i - 1)) },
                    onStay = { m -> stops[i] = stops[i].copy(stay = m); invalidate(i) })
            }
            if (i < sections.size) item("section$i") {
                SectionCard(sections[i], onMode = { m -> if (sections[i].mode != m) { sections[i] = sections[i].copy(mode = m); invalidate(i) } },
                    onChoose = { o -> sections[i] = sections[i].copy(chosen = o); invalidate(i + 1) },
                    onRetry = { invalidate(i) })
            }
        }
        if (stops.size < SectionPlan.MAX_STOPS) item("add") {
            TextButton(onClick = {
                stops.add(stops.size - 1, PlanStop(null))
                sections.add(sections.size - 1, PlanSection(mode = sections.last().mode))
                invalidate(maxOf(0, sections.size - 2))
            }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Filled.Add, null, tint = ink.ink); Text("  " + L10n.t("Add a stop in between"), color = ink.ink)
            }
        }
        if (whole != null) item("show") {
            Button(onClick = { onOpen(whole) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk)) {
                Text(L10n.t("Show route") + " · " + Fmt.time(whole.startTime, whole.legs.firstOrNull()?.from?.tz) + " – " +
                    Fmt.time(whole.endTime, whole.legs.lastOrNull()?.to?.tz), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun StopRow(index: Int, count: Int, stop: PlanStop, onPick: () -> Unit, onRemove: () -> Unit, onStay: (Int) -> Unit) {
    val ink = LocalInk.current
    val between = index in 1 until count - 1
    val label = when (index) { 0 -> L10n.t("Start"); count - 1 -> L10n.t("Destination"); else -> L10n.t("Stop in between") }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
        Row(Modifier.clickable(onClick = onPick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, color = ink.muted, fontSize = 12.sp)
                Text(stop.place?.title ?: "–", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (between) {
                var open by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { open = true }) {
                        Text(if (stop.stay == 0) L10n.t("No stay") else L10n.f("Stay: %@", Fmt.duration(stop.stay * 60)), color = ink.ink, fontSize = 13.sp)
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        SectionPlan.STAYS.forEach { m ->
                            DropdownMenuItem(text = { Text(if (m == 0) L10n.t("No stay") else Fmt.duration(m * 60)) }, onClick = { open = false; onStay(m) })
                        }
                    }
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Close, L10n.t("Remove stop"), tint = ink.muted) }
            }
        }
    }
}

@Composable
private fun SectionCard(section: PlanSection, onMode: (SectionMode) -> Unit, onChoose: (Int) -> Unit, onRetry: () -> Unit) {
    val ink = LocalInk.current
    Column(Modifier.fillMaxWidth().padding(start = 28.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionMode.entries.forEach { m -> FilterChip(selected = section.mode == m, onClick = { onMode(m) }, label = { Text(m.title, fontSize = 13.sp) }) }
        }
        when (section.state) {
            SectionState.LOADING -> CircularProgressIndicator(color = ink.ink, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            SectionState.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("This section could not be loaded."), color = ink.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onRetry) { Text(L10n.t("Try again"), color = ink.ink) }
            }
            SectionState.EMPTY -> Text(L10n.t("No way found for this section. Try another way to travel or another time."), color = ink.muted, fontSize = 13.sp)
            SectionState.FOUND -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                section.options.take(4).forEachIndexed { o, r ->
                    val on = o == section.chosen
                    Surface(Modifier.fillMaxWidth().clickable { onChoose(o) }, shape = RoundedCornerShape(12.dp), color = if (on) ink.fill else ink.surface) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row {
                                Text(Fmt.time(r.startTime, r.legs.firstOrNull()?.from?.tz) + " – " + Fmt.time(r.endTime, r.legs.lastOrNull()?.to?.tz),
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                                Text(Fmt.duration(r.duration), color = ink.muted, fontSize = 13.sp)
                            }
                            RouteStrip(r, showsTime = false)
                        }
                    }
                }
            }
            SectionState.IDLE -> {}
        }
    }
}
