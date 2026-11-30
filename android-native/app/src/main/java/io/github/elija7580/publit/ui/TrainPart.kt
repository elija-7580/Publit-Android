// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.ExitAdvice
import io.github.elija7580.publit.data.ExitAdviceCorrections
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.WishesClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Three cars with the one to board filled in (TrainPartGlyph on iOS): front on the right, as the train drives right. */
@Composable
fun TrainPartGlyph(part: ExitAdvice.Part, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    Row(modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(ExitAdvice.Part.BACK, ExitAdvice.Part.MIDDLE, ExitAdvice.Part.FRONT).forEach { p ->
            Box(Modifier.size(width = 8.dp, height = 9.dp).background(if (p == part) ink.ink else ink.fill, RoundedCornerShape(2.dp)))
        }
        Text("›", color = ink.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * "Board at the back · Closest to your next train" under a change, with "Not right?" (ExitAdviceRow on iOS): the
 * choice is remembered on the device for this station, line and direction, and reported anonymously to publit.eu.
 */
@Composable
fun BoardingHint(legs: List<Leg>, rideIndex: Int) {
    val ink = LocalInk.current
    val version by ExitAdviceCorrections.version.collectAsState()
    val advice = remember(legs, rideIndex, version) { ExitAdvice.forRide(rideIndex, legs) } ?: return
    val part = advice.part ?: return
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    fun pick(p: ExitAdvice.Part?) {
        open = false
        ExitAdvice.correct(rideIndex, legs, p)?.let { report -> scope.launch(Dispatchers.IO) { WishesClient(voter = "").report(report) } }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TrainPartGlyph(part)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(advice.boardText ?: "", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (advice.partSaved) {
                    Spacer(Modifier.width(6.dp))
                    Text(L10n.t("Your choice"), color = ink.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.background(ink.fill, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 1.dp))
                }
            }
            advice.reason?.let { Text(it, color = ink.muted, fontSize = 12.sp) }
        }
        Box {
            TextButton(onClick = { open = true }) { Text(L10n.t("Not right?"), fontSize = 12.sp) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                Text(L10n.t("Publit remembers this here and sends it anonymously, so the hint gets better."),
                    color = ink.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).width(260.dp))
                listOf(ExitAdvice.Part.FRONT, ExitAdvice.Part.MIDDLE, ExitAdvice.Part.BACK).forEach { p ->
                    DropdownMenuItem(text = { Text(ExitAdvice(p).partText ?: "") }, onClick = { pick(p) },
                        leadingIcon = if (p == part) { { Icon(Icons.Filled.Check, null) } } else null)
                }
                if (advice.partSaved) DropdownMenuItem(text = { Text(L10n.t("Use Publit's suggestion")) }, onClick = { pick(null) })
            }
        }
    }
}
