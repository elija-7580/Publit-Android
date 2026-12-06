// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import io.github.elija7580.publit.data.ModeSymbol
import io.github.elija7580.publit.data.TrainBrand
import kotlin.math.roundToInt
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
        ReleaseStory.Demo.LiveTiles -> LiveTilesDemo(active, reduceMotion)
        ReleaseStory.Demo.RouteTiles -> RouteTilesDemo(active, reduceMotion)
        ReleaseStory.Demo.CityBuses -> CityBusesDemo(active, reduceMotion)
        is ReleaseStory.Demo.Sections -> SectionsDemo(demo, active, reduceMotion)
        ReleaseStory.Demo.LineColours -> LineColoursDemo(active, reduceMotion)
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

// The live demos of the 1.4 story (iOS ReleaseStoryDemos.swift), drawn with plain shapes and sample data: no network,
// no location. Like the others they move only while their page is on screen and show their end state with
// "Remove animations".

/** Blue of the route still ahead (iOS Color.routeAhead), as on the trip and route maps. */
private fun routeAhead(ink: Ink): Color = if (ink.dark) Color(0xFF409CFF) else Color(0xFF0A7CFF)

/** A line through [points] given in 0…1 of the canvas. */
private fun polylinePath(points: List<Offset>, size: Size): Path = Path().apply {
    points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x * size.width, p.y * size.height) else lineTo(p.x * size.width, p.y * size.height) }
}

private fun DrawScope.polyline(points: List<Offset>, color: Color, width: Dp, alpha: Float = 1f) {
    if (alpha <= 0f) return
    drawPath(polylinePath(points, size), color, alpha = alpha, style = Stroke(width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A line badge in the line's own colour, as in lists and departures. */
@Composable
private fun StoryLineBadge(name: String, color: Color) {
    Text(name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
        modifier = Modifier.background(color, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp))
}

private class LiveTile(val badge: String?, val color: Color, val kind: String, val title: String, val detail: String, val minutes: Int)

private const val LIVE_TILES_TICK_MS = 2000L
/** A swipe by hand pauses the swiping on for this long. */
private const val LIVE_TILES_PAUSE_MS = 4000L
private const val LIVE_TILES_SWIPE_PX = 40f

/**
 * The live trip in tiles: ride, change, next ride. Swipes on by itself every two seconds (a swipe by hand pauses
 * that), and the minutes to your stop count down.
 */
@Composable
private fun LiveTilesDemo(active: Boolean, reduceMotion: Boolean) {
    val ink = LocalInk.current
    var index by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    var drag by remember { mutableFloatStateOf(0f) }
    var touched by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active, reduceMotion) {
        if (!active || reduceMotion) { index = 0; return@LaunchedEffect }
        while (isActive) {
            delay(LIVE_TILES_TICK_MS)
            tick += 1
            if (SystemClock.uptimeMillis() - touched > LIVE_TILES_PAUSE_MS) index = (index + 1) % 3
        }
    }
    val left = maxOf(1, 6 - tick % 6)
    val tiles = listOf(
        LiveTile("U4", hexColor("319F49"), L10n.t("Ride"), "Hütteldorf", L10n.f("Get off at %@", "Längenfeldgasse"), left),
        LiveTile(null, Signature, "U4 → U6", L10n.f("Change at %@", "Längenfeldgasse"), L10n.f("Platform %@", "2"), 4),
        LiveTile("U6", hexColor("9E6B34"), L10n.t("Ride"), "Siebenhirten", L10n.f("Get off at %@", "Philadelphiabrücke"), left + 9),
    )
    val position by animateFloatAsState(index.toFloat(), if (reduceMotion) snap() else spring(stiffness = Spring.StiffnessMediumLow), label = "tiles")
    val label = tiles.joinToString("; ") { "${it.kind}, ${it.title}" }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = label
        customActions = listOf(
            CustomAccessibilityAction(L10n.t("Next")) { index = minOf(tiles.lastIndex, index + 1); true },
            CustomAccessibilityAction(L10n.t("Back")) { index = maxOf(0, index - 1); true },
        )
    }, verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(16.dp))
            // Takes the horizontal drag before the story's pager, so swiping moves the tiles instead of the page.
            .pointerInput(tiles.size) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        touched = SystemClock.uptimeMillis()
                        if (drag < -LIVE_TILES_SWIPE_PX) index = minOf(tiles.lastIndex, index + 1)
                        if (drag > LIVE_TILES_SWIPE_PX) index = maxOf(0, index - 1)
                        drag = 0f
                    },
                    onDragCancel = { drag = 0f },
                ) { change, amount -> change.consume(); drag += amount }
            }) {
            val tileWidth = maxWidth * 0.84f
            val gap = 10.dp
            val step = with(LocalDensity.current) { (tileWidth + gap).toPx() }
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).fillMaxHeight()
                .offset { IntOffset((-position * step + drag).roundToInt(), 0) },
                horizontalArrangement = Arrangement.spacedBy(gap)) {
                tiles.forEachIndexed { i, t ->
                    val current = i == index
                    val scale by animateFloatAsState(if (current) 1f else 0.94f, if (reduceMotion) snap() else tween(250), label = "tileScale")
                    val alpha by animateFloatAsState(if (current) 1f else 0.5f, if (reduceMotion) snap() else tween(250), label = "tileAlpha")
                    LiveTileCard(t, Modifier.width(tileWidth).fillMaxHeight().graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }, reduceMotion)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            tiles.indices.forEach { i ->
                val width by animateDpAsState(if (i == index) 16.dp else 6.dp, if (reduceMotion) snap() else tween(250), label = "dot")
                Box(Modifier.width(width).height(6.dp).background(if (i == index) ink.ink else ink.ink.copy(alpha = 0.2f), CircleShape))
            }
        }
    }
}

@Composable
private fun LiveTileCard(t: LiveTile, modifier: Modifier, reduceMotion: Boolean) {
    val ink = LocalInk.current
    Column(modifier.background(ink.fill, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (t.badge != null) StoryLineBadge(t.badge, t.color)
            else Box(Modifier.size(width = 26.dp, height = 22.dp).background(t.color, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null, Modifier.size(15.dp), tint = OnSignature)
            }
            Spacer(Modifier.size(8.dp))
            Text(t.kind, color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Text(t.title, color = ink.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(t.detail, color = ink.muted, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.size(6.dp))
            AnimatedContent(t.minutes, label = "liveTileMinutes", transitionSpec = {
                if (reduceMotion) EnterTransition.None togetherWith ExitTransition.None
                else (slideInVertically { -it } + fadeIn()) togetherWith (slideOutVertically { it } + fadeOut())
            }) { m ->
                Text(L10n.f("%lld min", m), color = ink.ink, fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 1)
            }
        }
    }
}

/** The route options as on the Plan screen: three modes and two wishes. */
private class RouteTileOption(val icon: ImageVector, val title: String)

/** Wishes on, a mode off, and back again: the loop ends where it began (iOS RouteTilesDemo). */
private val ROUTE_TILE_STEPS = listOf(3, 4, 2, 2, 4, 3)
private const val ROUTE_TILE_STEP_MS = 1100L

/**
 * Route options as tiles (the real [OptionTile] of the route options): the three modes and two wishes light up one
 * after the other; a tap switches a tile by hand (and stops the demo from switching it back).
 */
@Composable
private fun RouteTilesDemo(active: Boolean, reduceMotion: Boolean) {
    val options = listOf(
        RouteTileOption(symbolIcon(ModeSymbol.TRAIN), L10n.t("Train")),
        RouteTileOption(symbolIcon(ModeSymbol.TRAM), L10n.t("Tram")),
        RouteTileOption(symbolIcon(ModeSymbol.BUS), L10n.t("Bus")),
        RouteTileOption(Icons.Filled.SwapHoriz, L10n.t("Fewer changes")),
        RouteTileOption(Icons.AutoMirrored.Filled.DirectionsWalk, L10n.t("Less walking")),
    )
    var chosen by remember { mutableStateOf(setOf(0, 1, 2)) }
    var byHand by remember { mutableStateOf(false) }
    LaunchedEffect(active, reduceMotion) {
        if (!active || reduceMotion) { if (!byHand) chosen = setOf(0, 1, 3); return@LaunchedEffect }
        while (isActive) {
            for (i in ROUTE_TILE_STEPS) {
                delay(ROUTE_TILE_STEP_MS)
                if (byHand) return@LaunchedEffect
                chosen = if (i in chosen) chosen - i else chosen + i
            }
        }
    }
    OptionTileGrid(3, options.mapIndexed { i, o ->
        OptionTileSpec(o.icon, o.title, i in chosen) {
            byHand = true
            chosen = if (i in chosen) chosen - i else chosen + i
        }
    })
}

private val CITY_METROS: List<Pair<String, List<Offset>>> = listOf(
    "E3000F" to listOf(Offset(0.42f, 0f), Offset(0.46f, 0.4f), Offset(0.5f, 0.62f), Offset(0.44f, 1f)),
    "A762A3" to listOf(Offset(0.12f, 0.3f), Offset(0.36f, 0.38f), Offset(0.52f, 0.3f), Offset(0.7f, 0.12f)),
    "EE7D00" to listOf(Offset(0f, 0.52f), Offset(0.3f, 0.5f), Offset(0.5f, 0.47f), Offset(0.86f, 0.58f)),
    "319F49" to listOf(Offset(0.08f, 0.86f), Offset(0.3f, 0.66f), Offset(0.52f, 0.42f), Offset(0.6f, 0.08f)),
    "9E6B34" to listOf(Offset(0.22f, 0f), Offset(0.25f, 0.42f), Offset(0.3f, 0.7f), Offset(0.24f, 1f)),
)
private val CITY_TRAMS: List<List<Offset>> = listOf(
    listOf(Offset(0.3f, 0.2f), Offset(0.56f, 0.2f), Offset(0.64f, 0.44f), Offset(0.5f, 0.7f), Offset(0.32f, 0.62f), Offset(0.3f, 0.2f)),
    listOf(Offset(0f, 0.24f), Offset(0.3f, 0.2f)),
    listOf(Offset(0.64f, 0.44f), Offset(1f, 0.36f)),
    listOf(Offset(0.5f, 0.7f), Offset(0.58f, 1f)),
)
/** Sixteen bus lines across the whole city, alternately running across and down. */
private val CITY_BUSES: List<List<Offset>> = (0 until 16).map { i ->
    val t = (i / 2) / 7f
    val wobble = ((i * 37) % 11) / 100f - 0.05f
    if (i % 2 == 0) listOf(Offset(0f, 0.06f + t * 0.88f), Offset(0.4f, 0.06f + t * 0.88f + wobble),
        Offset(0.75f, 0.1f + t * 0.8f - wobble), Offset(1f, 0.08f + t * 0.84f))
    else listOf(Offset(0.04f + t * 0.92f, 0f), Offset(0.06f + t * 0.88f + wobble, 0.45f), Offset(0.02f + t * 0.94f - wobble, 1f))
}
private val CITY_RIVER = listOf(Offset(0.55f, 0f), Offset(0.72f, 0.35f), Offset(1f, 0.62f))
private const val CITY_BUS_START_MS = 500L
private const val CITY_BUS_STEP_MS = 130L

/**
 * The city view: metro lines in their colours, trams as a fine grey net, and every bus as a calm thin line fading in
 * behind them. The mode bar switches them off and on; a hatched corner has no timetable data and says so.
 */
@Composable
private fun CityBusesDemo(active: Boolean, reduceMotion: Boolean) {
    val ink = LocalInk.current
    var busCount by remember { mutableIntStateOf(CITY_BUSES.size) }
    var hidden by remember { mutableStateOf(emptySet<Int>()) }
    LaunchedEffect(active, reduceMotion) {
        if (!active || reduceMotion) { busCount = CITY_BUSES.size; return@LaunchedEffect }
        busCount = 0
        delay(CITY_BUS_START_MS)
        repeat(CITY_BUSES.size) { busCount += 1; delay(CITY_BUS_STEP_MS) }
    }
    val fadeSpec: AnimationSpec<Float> = if (reduceMotion) snap() else tween(300)
    val metro by animateFloatAsState(if (0 in hidden) 0f else 1f, fadeSpec, label = "metro")
    val tram by animateFloatAsState(if (1 in hidden) 0f else 1f, fadeSpec, label = "tram")
    val bus by animateFloatAsState(if (2 in hidden) 0f else 1f, fadeSpec, label = "bus")
    val busesShown by animateFloatAsState(busCount.toFloat(), if (reduceMotion || busCount == 0) snap() else tween(350), label = "buses")
    val ahead = routeAhead(ink)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Triple(0, SubwayTunnel, "Metro"), Triple(1, Icons.Filled.Tram, "Tram"), Triple(2, Icons.Filled.DirectionsBus, "Bus")).forEach { (mode, icon, key) ->
                val on = mode !in hidden
                Surface(onClick = { hidden = if (on) hidden + mode else hidden - mode }, shape = CircleShape,
                    color = if (on) ink.ink else ink.fill, contentColor = if (on) ink.onInk else ink.ink,
                    modifier = Modifier.heightIn(min = 36.dp).semantics { selected = on; role = Role.Switch }) {
                    Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, Modifier.size(16.dp))
                        Spacer(Modifier.size(5.dp))
                        Text(L10n.t(key), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(14.dp)).background(ink.fill.copy(alpha = 0.5f))
            .clearAndSetSemantics { }) {
            Canvas(Modifier.fillMaxSize()) {
                polyline(CITY_RIVER, ahead, 9.dp, alpha = 0.18f)
                CITY_BUSES.forEachIndexed { i, points -> polyline(points, ink.muted, 1.dp, alpha = 0.55f * bus * (busesShown - i).coerceIn(0f, 1f)) }
                CITY_TRAMS.forEach { polyline(it, Color.Gray, 1.5.dp, alpha = 0.8f * tram) }
                CITY_METROS.forEach { (hex, points) -> polyline(points, hexColor(hex), 3.dp, alpha = metro) }
            }
            Box(Modifier.align(Alignment.BottomEnd).fillMaxWidth(0.36f).fillMaxHeight(0.34f)
                .clip(RoundedCornerShape(topStart = 14.dp)).background(ink.surface.copy(alpha = 0.94f)), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    var x = -size.height
                    while (x < size.width) {
                        drawLine(ink.muted.copy(alpha = 0.25f), Offset(x, size.height), Offset(x + size.height, 0f), 1.dp.toPx())
                        x += 8.dp.toPx()
                    }
                }
                Text(L10n.t("No timetable data"), color = ink.muted, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(6.dp))
            }
        }
    }
}

private const val SECTIONS_STEP_MS = 800L
private const val SECTIONS_HOLD_MS = 2600L

/**
 * Plan in sections: the stops appear one after the other, joined by the ride of each section, then the row to add
 * another stop. [ReleaseStory.Demo.Sections.overnight] marks the stop you stay the night at,
 * [ReleaseStory.Demo.Sections.arriveBy] the time to be at the last stop.
 */
@Composable
private fun SectionsDemo(demo: ReleaseStory.Demo.Sections, active: Boolean, reduceMotion: Boolean) {
    val ink = LocalInk.current
    val stops = demo.stops
    var shown by remember { mutableIntStateOf(stops.size) }
    LaunchedEffect(active, reduceMotion) {
        if (!active || reduceMotion) { shown = stops.size; return@LaunchedEffect }
        while (isActive) {
            shown = 1
            repeat(maxOf(stops.size, 1) - 1) { delay(SECTIONS_STEP_MS); shown += 1 }
            delay(SECTIONS_HOLD_MS)
        }
    }
    val ahead = routeAhead(ink)
    @Composable
    fun appear(visible: Boolean): Float =
        animateFloatAsState(if (visible) 1f else 0f, if (reduceMotion) snap() else tween(350), label = "section").value
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = stops.joinToString(", ") }) {
        stops.forEachIndexed { i, stop ->
            if (i > 0) {
                Row(Modifier.height(30.dp).alpha(appear(i < shown)), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(4.dp).height(30.dp).background(ahead, CircleShape))
                    }
                    Spacer(Modifier.size(12.dp))
                    demo.rides.getOrNull(i - 1)?.let { ride ->
                        Text(ride, color = ink.ink, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            modifier = Modifier.background(ink.fill, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(30.dp).alpha(appear(i < shown)), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(14.dp).border(3.dp, ahead, CircleShape))
                }
                Spacer(Modifier.size(12.dp))
                val end = i == 0 || i == stops.lastIndex
                Text(stop, color = ink.ink, fontSize = 15.sp, fontWeight = if (end) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 1)
                if (i == demo.overnight) {
                    Spacer(Modifier.size(8.dp))
                    Row(Modifier.background(Signature, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Bedtime, null, Modifier.size(12.dp), tint = OnSignature)
                        Spacer(Modifier.size(3.dp))
                        Text(L10n.t("Overnight"), color = OnSignature, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                } else if (i > 0 && i < stops.lastIndex) {
                    Spacer(Modifier.size(8.dp))
                    Text(L10n.t("Stop in between"), color = OnSignature, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.background(Signature, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp))
                }
                Spacer(Modifier.weight(1f))
                if (i == stops.lastIndex && demo.arriveBy != null) {
                    Icon(Icons.Filled.SportsScore, null, Modifier.size(14.dp), tint = ink.muted)
                    Spacer(Modifier.size(4.dp))
                    Text(L10n.t("Be there by") + " " + demo.arriveBy, color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        val dash = ink.muted.copy(alpha = 0.4f)
        Row(Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 38.dp).alpha(appear(shown >= stops.size))
            .drawBehind {
                val r = 12.dp.toPx()
                drawRoundRect(dash, cornerRadius = CornerRadius(r, r),
                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
            }
            .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Add, null, Modifier.size(16.dp), tint = ink.muted)
            Spacer(Modifier.size(6.dp))
            Text(L10n.t("Add a stop in between"), color = ink.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The badges of the 1.4 story in the colours the app gives them (TrainBrand, Wiener Linien U6 and 13A). */
private val STORY_LINE_COLOURS = listOf(
    "S45" to TrainBrand.VIENNA_S45,
    "S1" to TrainBrand.AUSTRIAN_S_BAHN,
    "RJ" to TrainBrand.OEBB_RED,
    "U6" to "9E6B34",
    "13A" to "2C5AA0",
)
private const val LINE_DRAW_STEP_MS = 450L
private const val LINE_DRAW_MS = 600
private const val LINE_HOLD_MS = 2400L

/** Lines in their own colours: each badge draws its line in the same colour, one after the other. */
@Composable
private fun LineColoursDemo(active: Boolean, reduceMotion: Boolean) {
    var drawn by remember { mutableIntStateOf(STORY_LINE_COLOURS.size) }
    LaunchedEffect(active, reduceMotion) {
        if (!active || reduceMotion) { drawn = STORY_LINE_COLOURS.size; return@LaunchedEffect }
        while (isActive) {
            drawn = 0
            repeat(STORY_LINE_COLOURS.size) { delay(LINE_DRAW_STEP_MS); drawn += 1 }
            delay(LINE_HOLD_MS)
        }
    }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = STORY_LINE_COLOURS.joinToString(", ") { it.first } },
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        STORY_LINE_COLOURS.forEachIndexed { i, (name, hex) ->
            val color = hexColor(hex)
            val lift = if (i % 2 == 0) 0.3f else -0.3f
            val on = i < drawn
            // Drawn with an ease; taken back at once, as on iOS.
            val share by animateFloatAsState(if (on) 1f else 0f,
                if (reduceMotion || !on) snap() else tween(LINE_DRAW_MS, easing = FastOutSlowInEasing), label = "line")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(48.dp)) { StoryLineBadge(name, color) }
                Spacer(Modifier.size(12.dp))
                Canvas(Modifier.weight(1f).height(22.dp)) {
                    if (share <= 0f) return@Canvas
                    val full = polylinePath(listOf(Offset(0f, 0.5f), Offset(0.3f, 0.5f - lift), Offset(0.65f, 0.5f + lift), Offset(1f, 0.5f)), size)
                    val measure = PathMeasure().apply { setPath(full, false) }
                    val part = Path()
                    measure.getSegment(0f, measure.length * share, part, true)
                    drawPath(part, color, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}
