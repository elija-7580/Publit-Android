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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Aboard
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.OnBoardPlan
import io.github.elija7580.publit.data.TransitousClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * "I'm already on board" from Nearby (AboardView on iOS, Publit#326): the vehicles around you, nearest first.
 * Tap yours and "Plan from this vehicle" opens straight at "Where to?", without finding its stop and departure
 * first (beta tester feedback, 02.12.2026).
 */
@Composable
fun AboardScreen(client: TransitousClient, here: LatLon?, onBack: () -> Unit, onPick: (Leg, String) -> Unit) {
    val ink = LocalInk.current
    val scope = rememberCoroutineScope()
    var candidates by remember { mutableStateOf(emptyList<Aboard.Candidate>()) }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(here == null) {
        val at = here ?: return@LaunchedEffect
        try {
            candidates = Aboard.load(client, at)
            error = null
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        }
        loaded = true
    }

    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = L10n.t("Back")) }
            Text(L10n.t("I'm already on board"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("list") {
                Surface(shape = RoundedCornerShape(14.dp), color = ink.surface, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    Column {
                        val message = when {
                            here == null -> L10n.t("Waiting for your location…")
                            !loaded -> null
                            error != null -> error
                            candidates.isEmpty() -> L10n.t("No vehicles near you right now.")
                            else -> null
                        }
                        if (here != null && !loaded) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = ink.ink)
                        }
                        message?.let { Text(it, color = ink.muted, modifier = Modifier.padding(16.dp)) }
                        candidates.forEachIndexed { i, c ->
                            if (i > 0 || message != null) HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(horizontal = 16.dp))
                            Row(Modifier.fillMaxWidth().clickable(enabled = opening == null) {
                                opening = c.id
                                scope.launch {
                                    try {
                                        val ride = OnBoardPlan.vehicleRide(client.trip(c.id), Instant.now())
                                        if (ride == null) error = L10n.t("This ride has ended.") else onPick(ride, c.vehicle.name)
                                    } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                        error = e.message ?: e.javaClass.simpleName
                                    } finally { opening = null }
                                }
                            }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                VehicleBadge(c.vehicle.name, c.vehicle.colorHex)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(L10n.f("Next stop: %@", c.vehicle.nextStop), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
                                    Text(L10n.f("%@ away", Fmt.distance(c.meters)), color = ink.muted, fontSize = 13.sp)
                                }
                                if (opening == c.id) CircularProgressIndicator(Modifier.size(20.dp), color = ink.ink, strokeWidth = 2.dp)
                                else if (c.vehicle.delayMinutes >= 1) Text(L10n.f("%lld min late", c.vehicle.delayMinutes), color = ink.delay, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            item("note") {
                Text(L10n.t("Pick the one you are sitting in. Positions are estimated, so yours may not be the nearest."),
                    color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 28.dp))
            }
        }
    }
}

/** The line name on its colour, as the vehicles on the station map. */
@Composable
private fun VehicleBadge(name: String, colorHex: String) {
    val bg = runCatching { hexColor(colorHex.trim('#')) }.getOrDefault(Color.Gray)
    val text = if (bg.red * 0.299f + bg.green * 0.587f + bg.blue * 0.114f > 0.6f) Color.Black else Color.White
    Box(Modifier.defaultMinSize(minWidth = 44.dp).clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center) {
        Text(name, color = text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
    }
}
