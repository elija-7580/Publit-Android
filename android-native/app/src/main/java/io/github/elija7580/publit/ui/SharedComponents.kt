// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.elija7580.publit.core.L10n
import kotlinx.coroutines.launch

// Shared pieces of the design (docs/design/README.md), so one change reaches every screen that uses them
// (feedback 2026-12-06: "on Nearby the map flows in, on a stop it was a window again").

/** A list section as one flat card (iOS `.inkCard()`). Replaces the screens' own private `Card`s. */
@Composable
fun InkCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = LocalInk.current.surface) {
        Column(content = content)
    }
}

/**
 * The map as the picture at the top of a screen (iOS `MapHero`): edge to edge, no frame, fading into the
 * ground right above the first card, movable right there; the round key at the bottom opens the same map
 * full screen ([FullMap]). The same on every screen with a map at the top: a stop, a trip, a line, a route
 * and Go now. [map] draws the map; it gets the modifier to fill its place.
 */
@Composable
fun MapHero(description: String, title: String, height: androidx.compose.ui.unit.Dp = MapHeroDefaults.height,
            map: @Composable (Modifier, full: Boolean) -> Unit) {
    val ink = LocalInk.current
    var full by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        map(Modifier.fillMaxSize(), false)
        // The lower part fades into the ground, so the map flows into the cards instead of ending in a frame.
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(MapHeroDefaults.fade)
            .background(Brush.verticalGradient(listOf(Color.Transparent, ink.ground))))
        MapRoundKey(L10n.t("Map"), Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 10.dp)) { full = true }
    }
    if (full) FullMap(title, onDone = { full = false }) { map(Modifier.fillMaxSize(), true) }
}

object MapHeroDefaults {
    val height = 280.dp
    val fade = 56.dp
}

/** The map of a screen over the whole display, with "Done" (iOS full-screen cover with the same map). */
@Composable
fun FullMap(title: String, onDone: () -> Unit, map: @Composable BoxScope.() -> Unit) {
    val ink = LocalInk.current
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(ink.ground)) {
            map()
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(50), color = ink.surface, modifier = Modifier.weight(1f, fill = false).shadow(5.dp, RoundedCornerShape(50))) {
                    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
                Box(Modifier.weight(1f))
                Surface(shape = RoundedCornerShape(50), color = ink.surface, modifier = Modifier.shadow(5.dp, RoundedCornerShape(50))) {
                    TextButton(onClick = onDone) { Text(L10n.t("Done"), fontWeight = FontWeight.SemiBold, color = ink.ink) }
                }
            }
        }
    }
}

/** A round white 44-dp control floating over a map (iOS `.mapControl`). */
@Composable
fun MapRoundKey(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ink = LocalInk.current
    Box(modifier.size(44.dp).shadow(5.dp, CircleShape).background(ink.surface, CircleShape).border(1.dp, ink.ink.copy(alpha = 0.09f), CircleShape)
        .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.OpenInFull, null, Modifier.size(20.dp), tint = ink.ink)
    }
}

/**
 * Two or three choices in a soft well; the chosen one is a raised white key (iOS `BevelSegmented`, replaces
 * Material's segmented buttons). [large] for a main control.
 */
@Composable
fun <T> BevelSegmented(selection: T, options: List<Pair<T, String>>, modifier: Modifier = Modifier, large: Boolean = false,
                       onSelect: (T) -> Unit) {
    val ink = LocalInk.current
    val radius = if (large) 23.dp else 19.dp
    Row(modifier.fillMaxWidth().background(ink.fill, RoundedCornerShape(radius)).padding(3.dp)) {
        options.forEach { (value, title) ->
            val chosen = value == selection
            val key by animateColorAsState(if (chosen) ink.surface else Color.Transparent, tween(200), label = "segment")
            val shape = RoundedCornerShape(if (large) 20.dp else 16.dp)
            Box(Modifier.weight(1f).heightIn(min = if (large) 40.dp else 32.dp)
                .then(if (chosen) Modifier.shadow(3.dp, shape) else Modifier).background(key, shape)
                .clickable(role = Role.Tab) { onSelect(value) }.semantics { selected = chosen }, contentAlignment = Alignment.Center) {
                Text(title, fontSize = if (large) 16.sp else 14.sp, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                    color = if (chosen) ink.ink else ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp))
            }
        }
    }
}

/** The primary action (iOS `.buttonStyle(.ink)`): ink fill, on-ink label, one shape and height everywhere. */
@Composable
fun InkButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true,
               icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val ink = LocalInk.current
    androidx.compose.material3.Button(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk,
            disabledContainerColor = ink.fill, disabledContentColor = ink.muted)) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp)) }
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 2)
    }
}

/** The secondary action next to an ink one or alone (iOS `.buttonStyle(.soft)`): a soft well with an ink label. */
@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true,
               icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val ink = LocalInk.current
    androidx.compose.material3.Button(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = ink.fill, contentColor = ink.ink,
            disabledContainerColor = ink.fill, disabledContentColor = ink.muted),
        elevation = null) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp)) }
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 2)
    }
}

/** One empty, error and "not found" state for every screen (iOS `EmptyState`): symbol, title, a line, an optional action. */
@Composable
fun EmptyState(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, message: String? = null,
               modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val ink = LocalInk.current
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(34.dp).padding(bottom = 2.dp), tint = ink.muted)
        Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (!message.isNullOrBlank()) Text(message, color = ink.muted, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) Box(Modifier.padding(top = 6.dp)) { action() }
    }
}

/**
 * Loading a page or a list (iOS `LogoLoader`): the "p" of the logo drawn like a line, then its yellow stop lands,
 * again and again. With animations off (Remove animations) the mark stands still. [label] under the mark.
 */
@Composable
fun LogoLoader(label: String? = null, size: androidx.compose.ui.unit.Dp = 56.dp, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val still = remember { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val drawn = remember { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
    val landed = remember { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
    if (!still) androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.coroutineScope {
                launch { drawn.animateTo(1f, tween(550)) }
                kotlinx.coroutines.delay(450)
                landed.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.6f))
            }
            kotlinx.coroutines.delay(1000)
            landed.snapTo(0f); drawn.snapTo(0f)
            kotlinx.coroutines.delay(350)
        }
    }
    val loading = label ?: L10n.t("Loading…")
    Column(modifier.fillMaxWidth().padding(vertical = 14.dp).semantics { contentDescription = loading },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
        androidx.compose.foundation.Canvas(Modifier.size(size)) {
            val s = this.size.minDimension / 1024f
            fun pt(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * s, y * s)
            val full = androidx.compose.ui.graphics.Path().apply {
                moveTo(362 * s, 772 * s); lineTo(362 * s, 402 * s)
                arcTo(androidx.compose.ui.geometry.Rect(pt(362f, 252f), pt(662f, 552f)), 180f, 270f, false)
                lineTo(362 * s, 552 * s)
            }
            val measure = androidx.compose.ui.graphics.PathMeasure().apply { setPath(full, false) }
            val part = androidx.compose.ui.graphics.Path()
            measure.getSegment(0f, measure.length * drawn.value, part, true)
            drawPath(part, ink.ink, style = androidx.compose.ui.graphics.drawscope.Stroke(96 * s,
                cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            if (landed.value > 0f) drawCircle(Signature.copy(alpha = landed.value.coerceIn(0f, 1f)), radius = 58 * s * (0.1f + 0.9f * landed.value),
                center = androidx.compose.ui.geometry.Offset(this.size.width / 2, this.size.height / 2 + (402 - 512) * s))
        }
        if (label != null) Text(label, color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
