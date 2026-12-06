// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One square key of an [OptionTileGrid]: a big symbol and a short name that is on or off. */
class OptionTileSpec(
    val icon: ImageVector,
    val title: String,
    val isOn: Boolean,
    /** Off and not to be switched (the last transport mode left). */
    val locked: Boolean = false,
    val tag: String? = null,
    val onClick: () -> Unit,
)

/**
 * A key with a big symbol and a short name that is on or off (iOS OptionTile, Route options of Dec 2026: "more to see,
 * less to read"). On: ink with the symbol in onInk; off: a soft fill. A tap flips it with a short spring (none with
 * "Remove animations").
 */
@Composable
fun OptionTile(spec: OptionTileSpec, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    val reduceMotion = rememberReduceMotion()
    val colorSpec: AnimationSpec<Color> = if (reduceMotion) snap() else spring(stiffness = Spring.StiffnessMediumLow)
    val background by animateColorAsState(if (spec.isOn) ink.ink else ink.fill, colorSpec, label = "tile")
    val content by animateColorAsState(if (spec.isOn) ink.onInk else ink.ink, colorSpec, label = "tileContent")
    val scale by animateFloatAsState(if (spec.isOn || reduceMotion) 1f else 0.97f,
        if (reduceMotion) snap() else spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium), label = "tileScale")
    Surface(onClick = spec.onClick, enabled = !spec.locked, shape = RoundedCornerShape(16.dp), color = background, contentColor = content,
        modifier = modifier.heightIn(min = 78.dp).scale(scale).alpha(if (spec.locked) 0.6f else 1f)
            .semantics { selected = spec.isOn; role = Role.Switch }
            .let { m -> spec.tag?.let { m.testTag(it) } ?: m }) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            Icon(spec.icon, null, Modifier.size(26.dp))
            Text(spec.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = 15.sp,
                maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Tiles in an even grid, [columns] per row (a short last row keeps the same tile width). */
@Composable
fun OptionTileGrid(columns: Int, tiles: List<OptionTileSpec>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { OptionTile(it, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** One choice out of a few as soft capsules in a row; the chosen one is ink ("5 min", "10 min" …). iOS OptionChoiceRow. */
@Composable
fun <T> OptionChoiceRow(values: List<T>, selection: T, title: (T) -> String, tag: (T) -> String? = { null }, onSelect: (T) -> Unit) {
    val ink = LocalInk.current
    val reduceMotion = rememberReduceMotion()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { v ->
            val on = v == selection
            val colorSpec: AnimationSpec<Color> = if (reduceMotion) snap() else spring(stiffness = Spring.StiffnessMediumLow)
            val background by animateColorAsState(if (on) ink.ink else ink.fill, colorSpec, label = "capsule")
            val content by animateColorAsState(if (on) ink.onInk else ink.ink, colorSpec, label = "capsuleContent")
            Surface(onClick = { onSelect(v) }, shape = RoundedCornerShape(50), color = background, contentColor = content,
                modifier = Modifier.heightIn(min = 40.dp).semantics { selected = on; role = Role.RadioButton }
                    .let { m -> tag(v)?.let { m.testTag(it) } ?: m }) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                    Text(title(v), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}
