// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.ExitAdvice
import io.github.elija7580.publit.data.ReleaseStory
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Step of the moving trains (iOS: 0.006 every 60 ms). */
private const val EUROPE_STEP = 0.006f
private const val EUROPE_TICK_MS = 60L
/** The trains start spread along their lines. */
private const val EUROPE_SPREAD = 0.27f
private const val PULSE_MS = 700L
private const val FADE_MS = 600

/**
 * The demo of one feature page. [active] is true while its page is on screen; demos that move start then and stop
 * when the page is left. With "Remove animations" ([reduceMotion]) they show their end state.
 */
@Composable
internal fun StoryDemo(demo: ReleaseStory.Demo, active: Boolean, reduceMotion: Boolean) {
    when (demo) {
        is ReleaseStory.Demo.Europe -> EuropeDemo(demo.trains, active, reduceMotion)
        is ReleaseStory.Demo.LiveGlance -> LiveGlanceDemo(demo, active, reduceMotion)
        ReleaseStory.Demo.Boarding -> BoardingDemo(active, reduceMotion)
        ReleaseStory.Demo.CyclingSpeed -> CyclingSpeedDemo(active, reduceMotion)
    }
}

/** Off for [offMs], then on for [onMs], again and again while the page is on screen; otherwise [endState]. */
@Composable
private fun alternating(active: Boolean, reduceMotion: Boolean, endState: Boolean, offMs: Long, onMs: Long): Boolean {
    var on by remember { mutableStateOf(endState) }
    LaunchedEffect(active, reduceMotion) {
        if (!active || reduceMotion) { on = endState; return@LaunchedEffect }
        while (isActive) {
            on = false; delay(offMs)
            on = true; delay(onMs)
        }
    }
    return on
}

/** Long-distance trains glide along their lines across borders. */
@Composable
private fun EuropeDemo(trains: List<String>, active: Boolean, reduceMotion: Boolean) {
    val ink = LocalInk.current
    var progress by remember { mutableFloatStateOf(0.15f) }
    LaunchedEffect(active, reduceMotion) {
        if (!active || reduceMotion) return@LaunchedEffect
        while (isActive) { delay(EUROPE_TICK_MS); progress = (progress + EUROPE_STEP) % 1f }
    }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = trains.joinToString(", ") },
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        trains.forEachIndexed { i, train ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(train, color = ink.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp), contentAlignment = Alignment.CenterStart) {
                    val share = (progress + i * EUROPE_SPREAD) % 1f
                    Box(Modifier.fillMaxWidth().height(4.dp).background(ink.muted.copy(alpha = 0.35f), CircleShape))
                    Box(Modifier.offset(x = (maxWidth - 14.dp) * share).size(14.dp).background(Signature, CircleShape)
                        .border(2.dp, OnSignature, CircleShape))
                }
            }
        }
    }
}

/** The live trip at a glance: how fresh the times are over the stage card, the platform on it. */
@Composable
private fun LiveGlanceDemo(demo: ReleaseStory.Demo.LiveGlance, active: Boolean, reduceMotion: Boolean) {
    val ink = LocalInk.current
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(active, reduceMotion) {
        if (!active || reduceMotion) { pulse = false; return@LaunchedEffect }
        while (isActive) { pulse = !pulse; delay(PULSE_MS) }
    }
    val dot by animateFloatAsState(if (pulse) 1.35f else 1f, tween(PULSE_MS.toInt() - 100), label = "pulse")
    val fresh = L10n.t("Live · updated just now")
    val platform = L10n.f("Platform %@", demo.platform)
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$fresh, $platform" }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).scale(dot).background(ink.live, CircleShape))
            Spacer(Modifier.size(6.dp))
            Text(fresh, color = ink.live, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.fillMaxWidth().background(ink.fill, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(demo.line, color = ink.ink, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(ink.surface, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp))
                Spacer(Modifier.size(8.dp))
                Text(demo.stop, color = ink.muted, fontSize = 15.sp, maxLines = 1)
            }
            Text(platform, color = ink.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** The boarding hint at a change: the train's three parts, the one to board lit; "Not right?" picks another part. */
@Composable
private fun BoardingDemo(active: Boolean, reduceMotion: Boolean) {
    val ink = LocalInk.current
    // End state as on iOS: Publit's own suggestion, the front.
    val corrected = alternating(active, reduceMotion, endState = false, offMs = 2200, onMs = 2600)
    val part = if (corrected) ExitAdvice.Part.BACK else ExitAdvice.Part.FRONT
    val label = L10n.t("Board at the front") + ", " + L10n.t("Not right?")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = label }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Like TrainPartGlyph: the front of the train on the right.
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(ExitAdvice.Part.BACK, ExitAdvice.Part.MIDDLE, ExitAdvice.Part.FRONT).forEach { p ->
                val shape = if (p == ExitAdvice.Part.FRONT) RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp, topEnd = 14.dp, bottomEnd = 5.dp)
                    else RoundedCornerShape(5.dp)
                Box(Modifier.weight(1f).height(34.dp).background(if (p == part) Signature else ink.fill, shape))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TrainPartGlyph(part)
            Spacer(Modifier.size(8.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L10n.t(if (corrected) "Board at the back" else "Board at the front"), color = ink.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    if (corrected) {
                        Spacer(Modifier.size(6.dp))
                        Text(L10n.t("Your choice"), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.background(ink.fill, CircleShape).padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                Text(L10n.t("Closest to your next train"), color = ink.muted, fontSize = 13.sp)
            }
        }
        Text(L10n.t("Not right?"), color = ink.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.background(ink.fill.copy(alpha = if (corrected) 0.4f else 1f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

/** Your cycling speed: the bike ride gets shorter once Publit plans at your own pace. */
@Composable
private fun CyclingSpeedDemo(active: Boolean, reduceMotion: Boolean) {
    val ink = LocalInk.current
    val own = alternating(active, reduceMotion, endState = true, offMs = 1200, onMs = 2800)
    val bar by animateFloatAsState(if (own) 0.62f else 0.86f, tween(FADE_MS), label = "ride")
    val source by animateFloatAsState(if (own) 1f else 0f, tween(FADE_MS), label = "source")
    val speed = { kmh: Int -> "$kmh km/h" }
    val from = L10n.t("From your bike rides in Health Connect")
    val label = L10n.t("Your cycling speed") + ", " + speed(21) + ", " + from
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = label }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Favorite, null, Modifier.size(18.dp), tint = Color(0xFFFF375F))
            Spacer(Modifier.size(6.dp))
            Text(L10n.t("Your cycling speed"), color = ink.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(speed(if (own) 21 else 15), color = ink.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(from, color = ink.muted, fontSize = 13.sp, modifier = Modifier.alpha(source))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).background(ink.fill, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.DirectionsBike, null, Modifier.size(20.dp), tint = ink.ink)
            }
            Spacer(Modifier.size(10.dp))
            Box(Modifier.weight(1f).height(10.dp).background(ink.fill, CircleShape)) {
                Box(Modifier.fillMaxWidth(bar).fillMaxHeight().background(Signature, CircleShape))
            }
            Spacer(Modifier.size(10.dp))
            Text(L10n.f("%lld min", if (own) 13 else 18), color = ink.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
