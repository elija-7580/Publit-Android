// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.LostTime

/**
 * "Lost time" (Publit#321, iOS `LostTimeSection`) on top of Past trips: what delays cost the user's own trips this
 * month, this year and in all, how many trips were late, the longest delay and the lines that cost the most.
 */
@Composable
fun LostTimeCard(entries: List<LostTime.Entry>, onReset: () -> Unit) {
    val ink = LocalInk.current
    val s = remember(entries) { LostTime.summary(entries) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    Column {
        Text(L10n.t("Lost time"), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 28.dp, top = 8.dp, bottom = 6.dp))
        InkCard {
            val totals = listOf(s.month to L10n.t("This month"), s.year to L10n.t("This year"), s.total to L10n.t("All time"))
            Row(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                totals.forEach { (seconds, label) ->
                    Column(Modifier.weight(1f)) {
                        Text(LostTime.format(seconds), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(label, color = ink.muted, fontSize = 12.sp)
                    }
                }
            }
            HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(horizontal = 16.dp))
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (s.isEmpty) {
                    Text(L10n.t("Your delays appear here once a trip with live times has arrived."), color = ink.muted, fontSize = 13.sp)
                } else {
                    Text(L10n.f("Late arrivals: %lld of %lld", s.delayedTrips, s.trips), fontSize = 15.sp)
                    s.worst?.let { w ->
                        Column(Modifier.semantics(mergeDescendants = true) {}) {
                            Text(L10n.f("Longest delay: %@", LostTime.format(w.lostSeconds)), fontSize = 15.sp)
                            Text("${Fmt.dayLabel(w.plannedArrival)} · ${w.title}", color = ink.muted, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                    s.lines.take(3).forEach { line ->
                        val text = L10n.f("%lld× late", line.delayedTrips)
                        val lost = LostTime.format(line.lostSeconds)
                        Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${line.line}, $text, $lost" },
                            verticalAlignment = Alignment.CenterVertically) {
                            LineBadge(line.ride)
                            Spacer(Modifier.width(8.dp))
                            Text(text, color = ink.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Text(lost, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
        Text(L10n.t("Arrival with live times against the timetable. Under 1 min late counts as on time, arriving early takes nothing off. Stays on this device."),
            color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 6.dp))
        if (entries.isNotEmpty()) TextButton({ confirmReset = true }, Modifier.padding(start = 16.dp)) {
            Text(L10n.t("Reset lost time"), color = ink.danger, fontSize = 13.sp)
        }
    }
    if (confirmReset) AlertDialog(onDismissRequest = { confirmReset = false },
        title = { Text(L10n.t("Reset lost time?")) },
        confirmButton = { TextButton({ confirmReset = false; onReset() }) { Text(L10n.t("Reset lost time"), color = ink.danger) } },
        dismissButton = { TextButton({ confirmReset = false }) { Text(L10n.t("Cancel")) } })
}
