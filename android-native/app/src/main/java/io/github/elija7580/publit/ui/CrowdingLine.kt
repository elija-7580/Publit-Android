// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.Crowding
import io.github.elija7580.publit.data.CrowdingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant

/**
 * Expected or live crowding under the ride (iOS `CrowdingRow`; see `Crowding`: NS with train length, Swiss
 * trains, live in Norway). Nothing when no source covers the ride or knows anything.
 */
@Composable
fun CrowdingLine(leg: Leg) {
    if (!CrowdingStore.covers(leg)) return
    val ink = LocalInk.current
    var info by remember(leg.tripId, leg.from.coordinate, leg.to.coordinate) { mutableStateOf(CrowdingStore.info(leg)) }
    LaunchedEffect(leg.tripId, leg.from.coordinate, leg.to.coordinate) {
        withContext(Dispatchers.IO) { CrowdingStore.load(leg) }?.let { info = it }
        // Live sources: ask again every two minutes while the ride is on.
        while (Crowding.dayProvider(leg) == null && Crowding.Entur.isLiveWindow(leg, Instant.now())) {
            delay(120_000)
            withContext(Dispatchers.IO) { CrowdingStore.load(leg) }?.let { info = it }
        }
    }
    val i = info ?: return
    val color = when (i.level) { Crowding.Level.MANY -> ink.live; Crowding.Level.FEW -> ink.delay; else -> ink.danger }
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(when (i.level) { Crowding.Level.MANY -> Icons.Filled.Person; Crowding.Level.FEW -> Icons.Filled.People; else -> Icons.Filled.Groups },
                null, tint = color, modifier = Modifier.size(16.dp))
            Text(crowdingLine(i), color = color, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
        Text(crowdingCaption(i), color = ink.muted, fontSize = 12.sp)
    }
}

/** Who says it, small under the level; the source is named as its terms ask. */
fun crowdingCaption(i: Crowding.Info): String {
    val parts = when (i.source) {
        Crowding.Source.NS -> mutableListOf(L10n.t("NS forecast"))
        Crowding.Source.SWITZERLAND -> mutableListOf(L10n.f("Forecast from %@", "opentransportdata.swiss"), L10n.f("Class %@", "2"))
        Crowding.Source.ENTUR -> mutableListOf(L10n.f("Live from %@", "Entur"))
    }
    if (i.lengthChanges) parts.add(L10n.t("Train length changes on the way"))
    return parts.joinToString(" · ")
}

fun crowdingLine(i: Crowding.Info): String {
    val label = when (i.level) {
        Crowding.Level.MANY -> L10n.t("Many seats free")
        Crowding.Level.FEW -> L10n.t("Few seats free")
        Crowding.Level.STANDING -> L10n.t("Standing room only")
        Crowding.Level.FULL -> L10n.t("Very full")
    }
    if (i.coaches <= 0) return label
    return label + " · " + listOfNotNull(i.vehicle, L10n.f("Coaches: %lld", i.coaches)).joinToString(", ")
}
