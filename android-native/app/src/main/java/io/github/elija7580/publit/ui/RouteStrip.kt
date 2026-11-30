// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.LineColors
import io.github.elija7580.publit.data.ModeStyle
import io.github.elija7580.publit.data.RouteChips
import io.github.elija7580.publit.data.RouteTimeStrip

/**
 * The rides of a route in the list (RouteStrip on iOS, build 115): the rides as chips with their full names
 * and, under them, a thin strip of how the route's own time is split. Replaces the bar on one shared clock
 * and the badges that wrapped onto several lines (Publit#245).
 */
@Composable
fun RouteStrip(it: Itinerary, showsTime: Boolean) {
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = it.transitLegs.joinToString(", ") { l -> ModeStyle.label(l.mode) + " " + l.lineName }
    }, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        RouteLineChips(it)
        if (showsTime) TimeStrip(it)
    }
}

/** The first variant of [RouteChips.variants] that fits on one line; the last one if none does. */
@Composable
private fun RouteLineChips(it: Itinerary) {
    val rows = RouteChips.variants(it)
    if (rows.isEmpty()) return
    SubcomposeLayout(Modifier.fillMaxWidth().clipToBounds()) { constraints ->
        val loose = Constraints(maxHeight = constraints.maxHeight)
        var chosen = subcompose(0) { ChipRow(it, rows[0]) }.map { m -> m.measure(loose) }
        for (i in 1 until rows.size) {
            if ((chosen.maxOfOrNull { p -> p.width } ?: 0) <= constraints.maxWidth) break
            chosen = subcompose(i) { ChipRow(it, rows[i]) }.map { m -> m.measure(loose) }
        }
        // Even the narrowest row is wider (very large text): it is drawn clipped at the edge, never squeezed.
        val height = chosen.maxOfOrNull { p -> p.height } ?: 0
        layout(constraints.maxWidth, height) { chosen.forEach { p -> p.place(0, 0) } }
    }
}

@Composable
private fun ChipRow(it: Itinerary, row: RouteChips.Row) {
    val ink = LocalInk.current
    Row(Modifier.wrapContentWidth(unbounded = true), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        row.pieces.forEachIndexed { index, piece ->
            if (index > 0) Icon(Icons.Filled.ChevronRight, null, Modifier.size(14.dp), tint = ink.muted.copy(alpha = 0.6f))
            when (piece) {
                is RouteChips.Piece.Ride -> RideChip(it.legs[piece.legIndex], piece.symbolOnly)
                is RouteChips.Piece.Walk -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null, Modifier.size(15.dp), tint = ink.muted)
                    Text("${piece.minutes}", color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
            }
        }
        if (row.more > 0) Text(L10n.f("+%lld", row.more.toLong()), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
            modifier = Modifier.background(ink.fill, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/** A ride as a chip in its line colour: symbol and full line name, or only the symbol for a short ride. */
@Composable
private fun RideChip(leg: Leg, symbolOnly: Boolean) {
    val ink = LocalInk.current
    val c = leg.lineColors
    val edge = if (LineColors.blendsIn(c.background, ink.dark)) ink.ink.copy(alpha = 0.45f) else ink.ink.copy(alpha = 0.12f)
    val shape = RoundedCornerShape(6.dp)
    Row(Modifier.clip(shape).background(hexColor(c.background)).border(BorderStroke(0.5.dp, edge), shape)
        .padding(horizontal = if (symbolOnly) 5.dp else 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(modeIcon(leg.mode), null, Modifier.size(15.dp), tint = hexColor(c.text))
        if (!symbolOnly) {
            Box(Modifier.size(3.dp))
            Text(leg.lineName, color = hexColor(c.text), fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, softWrap = false)
        }
    }
}

/** Rides in their line colour, walks grey, waiting left open; 5 dp high. */
@Composable
private fun TimeStrip(it: Itinerary) {
    val ink = LocalInk.current
    val blocks = RouteTimeStrip.blocks(it)
    val colors = it.legs.map { l -> if (l.isTransit) lineStroke(l, ink.dark) else ink.muted.copy(alpha = 0.45f) }
    val track = ink.muted.copy(alpha = 0.12f)
    Canvas(Modifier.fillMaxWidth().height(5.dp)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        blocks.forEach { b ->
            val x = b.start * size.width
            val w = ((b.end - b.start) * size.width).coerceAtLeast(if (b.ride) 0f else 1f)
            if (w > 0f) drawRoundRect(colors[b.legIndex], Offset(x, 0f), Size(w, size.height), r)
        }
    }
}

/**
 * "Earlier connections" above the routes and "Later connections" below them (MoreRoutesButton on iOS):
 * a centred capsule with the time it continues from ("Before 10:56" / "After 11:17").
 */
@Composable
fun MoreRoutesButton(earlier: Boolean, title: String, detail: String?, onClick: () -> Unit, loading: Boolean = false) {
    val ink = LocalInk.current
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.clip(CircleShape).background(ink.fill).clickable(enabled = !loading, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = listOfNotNull(title, detail).joinToString(", ") }
            .padding(start = 8.dp, end = 18.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).background(Signature, CircleShape), contentAlignment = Alignment.Center) {
                if (loading) CircularProgressIndicator(Modifier.size(14.dp), color = Color.Black, strokeWidth = 2.dp)
                else Icon(if (earlier) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward, null, Modifier.size(16.dp), tint = Color.Black)
            }
            Box(Modifier.size(10.dp))
            Column {
                Text(title, color = ink.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                detail?.let { d -> Text(d, color = ink.muted, fontSize = 12.sp) }
            }
        }
    }
}
