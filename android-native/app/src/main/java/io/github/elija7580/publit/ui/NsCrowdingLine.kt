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
import io.github.elija7580.publit.data.NsCrowding
import io.github.elija7580.publit.data.NsCrowdingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Expected crowding and length of an NS train under the ride (iOS `NSCrowdingRow`); nothing for other operators. */
@Composable
fun NsCrowdingLine(leg: Leg) {
    if (NsCrowding.trainNumber(leg) == null) return
    val ink = LocalInk.current
    var info by remember(leg.tripId, leg.from.coordinate, leg.to.coordinate) { mutableStateOf(NsCrowdingStore.info(leg)) }
    LaunchedEffect(leg.tripId, leg.from.coordinate, leg.to.coordinate) {
        withContext(Dispatchers.IO) { NsCrowdingStore.load(leg) }?.let { info = it }
    }
    val i = info ?: return
    val color = when (i.level) { NsCrowding.Level.MANY -> ink.live; NsCrowding.Level.FEW -> ink.delay; else -> ink.danger }
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(when (i.level) { NsCrowding.Level.MANY -> Icons.Filled.Person; NsCrowding.Level.FEW -> Icons.Filled.People; else -> Icons.Filled.Groups },
                null, tint = color, modifier = Modifier.size(16.dp))
            Text(nsCrowdingLine(i), color = color, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
        Text(if (i.lengthChanges) L10n.t("NS forecast") + " · " + L10n.t("Train length changes on the way") else L10n.t("NS forecast"),
            color = ink.muted, fontSize = 12.sp)
    }
}

fun nsCrowdingLine(i: NsCrowding.Info): String {
    val label = when (i.level) {
        NsCrowding.Level.MANY -> L10n.t("Many seats free")
        NsCrowding.Level.FEW -> L10n.t("Few seats free")
        NsCrowding.Level.STANDING -> L10n.t("Standing room only")
        NsCrowding.Level.FULL -> L10n.t("Very full")
    }
    if (i.coaches <= 0) return label
    return label + " · " + listOfNotNull(i.vehicle, L10n.f("Coaches: %lld", i.coaches)).joinToString(", ")
}
