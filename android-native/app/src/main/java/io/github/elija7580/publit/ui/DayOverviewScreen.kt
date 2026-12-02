// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.DayOverview
import io.github.elija7580.publit.data.Itinerary

/**
 * Plan → "Whole day" (iOS DayOverviewView): every connection of the searched day, a small chart of how
 * many leave each hour, and the routes by hour. A tap opens the route.
 */
@Composable
fun DayOverviewScreen(vm: PlanViewModel, title: String, onBack: () -> Unit, onOpen: (Itinerary) -> Unit) {
    val ink = LocalInk.current
    BackHandler(onBack = onBack)
    var routes by remember { mutableStateOf<List<Itinerary>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try { routes = vm.dayRoutes() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed = true }
    }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back")) }
                Column(Modifier.weight(1f)) {
                    Text(L10n.t("Whole day"), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text(title, color = ink.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val list = routes
        when {
            list == null && failed -> item { Text(L10n.t("Could not load the connections. Try again in a moment."), color = ink.muted, modifier = Modifier.padding(horizontal = 16.dp)) }
            list == null -> item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ink.ink) } }
            list.isEmpty() -> item { Text(L10n.t("No connections found for this day."), color = ink.muted, modifier = Modifier.padding(horizontal = 16.dp)) }
            else -> {
                item("bars") { HourBars(DayOverview.perHour(list)); Text(L10n.f("%lld connections", list.size), color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                DayOverview.byHour(list).forEach { (hour, group) ->
                    item("h$hour") {
                        Text("%02d:00".format(hour), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 28.dp, bottom = 4.dp))
                        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = ink.surface) {
                            Column {
                                group.forEachIndexed { i, r ->
                                    if (i > 0) HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(horizontal = 16.dp))
                                    Column(Modifier.fillMaxWidth().clickable { onOpen(r) }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(Fmt.time(r.startTime, r.legs.firstOrNull()?.from?.tz) + " – " + Fmt.time(r.endTime, r.legs.lastOrNull()?.to?.tz),
                                                fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f),
                                                color = if (r.isCancelled) ink.danger else ink.ink)
                                            Text(Fmt.duration(r.duration), fontWeight = FontWeight.SemiBold)
                                        }
                                        RouteStrip(r, showsTime = false)
                                        Text(if (r.transfers == 0) L10n.t("Direct") else if (r.transfers == 1) L10n.t("1 change") else L10n.f("%lld changes", r.transfers),
                                            color = ink.muted, fontSize = 13.sp)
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

/** How many connections leave in each hour: 24 thin bars, the busiest hour full height. */
@Composable
private fun HourBars(counts: List<Int>) {
    val ink = LocalInk.current
    val top = (counts.maxOrNull() ?: 1).coerceAtLeast(1)
    Column(Modifier.padding(horizontal = 16.dp).semantics { contentDescription = L10n.t("Connections per hour") }) {
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
            counts.forEach { c ->
                Box(Modifier.weight(1f).fillMaxHeight(fraction = (c.toFloat() / top).coerceAtLeast(0.07f))
                    .background(if (c > 0) ink.ink else ink.fill, RoundedCornerShape(2.dp)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            listOf("00", "06", "12", "18").forEach { h -> Text(h, color = ink.muted, fontSize = 11.sp, modifier = Modifier.weight(1f)) }
            Text("24", color = ink.muted, fontSize = 11.sp)
        }
    }
}
