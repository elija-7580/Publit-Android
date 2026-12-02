// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.L10n
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Places on the screens the guided tour points at (TourTarget on iOS). A composable marks itself with `Modifier.tourTarget`. */
enum class TourTarget { WHERE_TO, DEPARTURES, STATION_MAP, PLAN_ENDPOINTS, ADD_TICKET, HOME_WORK }

/** One stop of the guided tour (TourStep on iOS). Texts are English keys, as in the iOS catalog. */
data class TourStep(val id: String, val tab: String?, val kind: Kind, val target: TourTarget?,
                    val chip: String, val title: String, val text: String, val hint: String?) {
    enum class Kind { SPOTLIGHT, LOCATION, LIVE, DONE }

    companion object {
        /**
         * The steps of one tour (TourStep.steps on iOS). With the Tickets tab switched off in Settings (wish #44)
         * its step is left out: the tour would otherwise bring back the tab the person has put away (Publit#301).
         */
        fun steps(showsTickets: Boolean): List<TourStep> = if (showsTickets) all else all.filter { it.tab != "tickets" }

        val all = listOf(
            TourStep("location", "nearby", Kind.LOCATION, null, "Nearby", "Departures where you are",
                "Publit uses your location to show what leaves nearby and to plan from here. It is only sent with a search, never stored or shared.", null),
            TourStep("whereTo", "nearby", Kind.SPOTLIGHT, TourTarget.WHERE_TO, "Nearby", "Where to now?",
                "Type any address, stop or place. Publit finds the way from where you are, leaving now.", "Tap the field to try it."),
            TourStep("departures", "nearby", Kind.SPOTLIGHT, TourTarget.DEPARTURES, "Nearby", "Live departures",
                "The stations around you with their next departures, always up to date. Tap a station for its full board.", "Tap a station to open it."),
            TourStep("map", "nearby", Kind.SPOTLIGHT, TourTarget.STATION_MAP, "Map", "The map",
                "Stations, lines and vehicles moving live, from your street to trains across borders.", "Tap the map key to open it."),
            TourStep("plan", "plan", Kind.SPOTLIGHT, TourTarget.PLAN_ENDPOINTS, "Plan", "Plan for later",
                "Pick a start, a destination and a time: tonight, next week, across borders. Trains, buses, trams and ferries in one search.", "Tap To and enter a destination."),
            TourStep("live", null, Kind.LIVE, null, "On the way", "Guided, live",
                "Start a route and Publit follows along: delays, platforms, changes and where to get off, also in the notification and on your watch.", null),
            TourStep("tickets", "tickets", Kind.SPOTLIGHT, TourTarget.ADD_TICKET, "Tickets", "All your tickets",
                "Add a ticket from a PDF, a photo or a screenshot. It stays on your phone, ready for inspections, even offline.", "Tap + to add one."),
            TourStep("saved", "saved", Kind.SPOTLIGHT, TourTarget.HOME_WORK, "Saved", "Home and Work",
                "One tap to get home or to work, from anywhere. Set them now or any time later.", "Tap a row to set it."),
            TourStep("done", "nearby", Kind.DONE, null, "Publit", "You're all set",
                "You can take this tour again any time in Settings.", null),
        )
    }
}

/** Runs the guided tour over the app (TourGuide on iOS): the step, the tab it needs and where the marked elements are. */
object TourGuide {
    const val DONE_KEY = "tourDone"
    /** Set at the start of each tour, so a tour taken again from Settings follows the tab bar of that moment. */
    var steps by mutableStateOf(TourStep.all)
        private set
    var index by mutableStateOf<Int?>(null)
        private set
    /** Where the marked elements are (root coordinates, px), while a tour runs. */
    val frames = mutableStateMapOf<TourTarget, Rect>()
    /** The marked element was on screen and went (the person went into it): the tour becomes a small bar. */
    var exploring by mutableStateOf(false)
        private set
    /** Opens a tab; set by the app. */
    var showTab: (String) -> Unit = {}
    /** Called when the tour ends (finished or ended early). */
    var onEnd: () -> Unit = {}
    private val latest = HashMap<TourTarget, Rect>()

    val active: Boolean get() = index != null
    val step: TourStep? get() = index?.let { steps[it] }

    fun start(showsTickets: Boolean = true) { steps = TourStep.steps(showsTickets); frames.clear(); frames.putAll(latest); go(0) }
    fun next() { val i = index ?: return; if (i + 1 < steps.size) go(i + 1) else finish() }
    fun back() { val i = index ?: return; if (i > 0) go(i - 1) }

    fun finish() {
        if (index == null) return
        index = null
        exploring = false
        onEnd()
    }

    private fun go(i: Int) {
        steps[i].tab?.let { showTab(it) }
        index = i
        exploring = false
    }

    fun report(target: TourTarget, frame: Rect?) {
        val shown = frame?.takeIf { it.width > 1f && it.height > 1f }
        if (shown == null) latest.remove(target) else latest[target] = shown
        if (!active || frames[target] == shown) return
        if (shown == null) frames.remove(target) else frames[target] = shown
        if (step?.target == target) exploring = shown == null
    }
}

/** Marks this element for the guided tour; null leaves it unmarked. */
fun Modifier.tourTarget(target: TourTarget?): Modifier = if (target == null) this else composed {
    DisposableEffect(target) { onDispose { TourGuide.report(target, null) } }
    onGloballyPositioned { c -> TourGuide.report(target, if (c.isAttached) c.boundsInRoot() else null) }
}

/**
 * The guided tour over the app (TourOverlay on iOS): the screen dimmed around the marked element, a yellow ring
 * on it, and a dark card with story bars. The element stays usable; while the person tries it, a small bar remains.
 */
@Composable
fun TourOverlay(needsLocation: Boolean, onAskLocation: () -> Unit) {
    val i = TourGuide.index ?: return
    val step = TourGuide.steps[i]
    // The permission dialog answered: on to the next step.
    var asked by remember(step.id) { mutableStateOf(false) }
    LaunchedEffect(needsLocation, asked) { if (step.kind == TourStep.Kind.LOCATION && asked && !needsLocation) TourGuide.next() }
    CompositionLocalProvider(LocalInk provides DarkInk) {
        var origin by remember { mutableStateOf(Offset.Zero) }
        var height by remember { mutableStateOf(0f) }
        val target = step.target?.let { TourGuide.frames[it] }?.translate(-origin)
        val compact = TourGuide.exploring && step.target != null
        Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot(); height = it.size.height.toFloat() }.testTag("tour")) {
            if (!compact) Spotlight(target)
            val low = target != null && target.center.y > height / 2
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp),
                contentAlignment = when {
                    compact -> Alignment.BottomCenter
                    target == null -> Alignment.Center
                    low -> Alignment.TopCenter
                    else -> Alignment.BottomCenter
                }) {
                if (compact) CompactBar(step)
                else AnimatedContent(step, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) }, label = "tour") { s ->
                    TourCard(s, TourGuide.steps.indexOf(s), hasTarget = target != null, needsLocation = needsLocation,
                        onAskLocation = { asked = true; onAskLocation() })
                }
            }
        }
    }
}

/** The dim with its hole and the ring; taps outside the hole are caught, taps in it reach the element. */
@Composable
private fun Spotlight(target: Rect?) {
    val pad = with(LocalDensity.current) { 8.dp.toPx() }
    val radius = with(LocalDensity.current) { 18.dp.toPx() }
    val hole = target?.inflate(pad)
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(1f, 0.55f,
        infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "ring")
    Canvas(Modifier.fillMaxSize()) {
        val path = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            hole?.let { addRoundRect(RoundRect(it, CornerRadius(radius))) }
        }
        drawPath(path, Color.Black.copy(alpha = 0.7f))
        hole?.let { drawRoundRect(Signature.copy(alpha = pulse), it.topLeft, it.size, CornerRadius(radius), style = Stroke(3.dp.toPx())) }
    }
    val catchTaps = Modifier.pointerInput(Unit) { detectTapGestures { } }
    if (hole == null) Box(Modifier.fillMaxSize().then(catchTaps))
    else BoxWithBlockers(hole, catchTaps)
}

/** Four blocks around the hole that catch taps, so only the hole lets them through. */
@Composable
private fun BoxWithBlockers(hole: Rect, catchTaps: Modifier) {
    val d = LocalDensity.current
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
            val blocks = listOf(
                Rect(0f, 0f, w, hole.top.coerceAtLeast(0f)),
                Rect(0f, hole.bottom.coerceAtMost(h), w, h),
                Rect(0f, hole.top, hole.left.coerceAtLeast(0f), hole.bottom),
                Rect(hole.right.coerceAtMost(w), hole.top, w, hole.bottom),
            ).filter { it.width > 0f && it.height > 0f }
            blocks.forEach { r ->
                Box(Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                    .size(with(d) { r.width.toDp() }, with(d) { r.height.toDp() }).then(catchTaps))
            }
        }
    }
}

@Composable
private fun TourCard(step: TourStep, index: Int, hasTarget: Boolean, needsLocation: Boolean, onAskLocation: () -> Unit) {
    val ink = LocalInk.current
    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth()
        .background(Color(0xFF171717), RoundedCornerShape(26.dp))
        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(26.dp))
        .padding(18.dp).testTag("tourCard-${step.id}"),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().semantics { contentDescription = L10n.f("Step %lld of %lld", index + 1, TourGuide.steps.size) },
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TourGuide.steps.indices.forEach { n ->
                Box(Modifier.weight(1f).height(3.dp).clip(CircleShape)
                    .background(if (n <= index) Signature else Color.White.copy(alpha = 0.18f)))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L10n.t(step.chip), color = Color(0xFF121212), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(Signature, CircleShape).padding(horizontal = 11.dp, vertical = 5.dp))
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { TourGuide.finish() }, modifier = Modifier.size(32.dp).background(ink.fill, CircleShape).testTag("tourEnd")) {
                Icon(Icons.Filled.Close, L10n.t("End tour"), Modifier.size(16.dp), tint = ink.ink)
            }
        }
        when (step.kind) {
            TourStep.Kind.LOCATION -> Icon(Icons.Filled.LocationOn, null, Modifier.size(44.dp), tint = Signature)
            TourStep.Kind.DONE -> Icon(Icons.Filled.Verified, null, Modifier.size(44.dp), tint = Signature)
            else -> {}
        }
        Text(L10n.t(step.title), color = ink.ink, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 28.sp)
        Text(L10n.t(step.text), color = ink.muted, fontSize = 15.sp, lineHeight = 20.sp)
        if (step.kind == TourStep.Kind.LIVE) GetOffMini()
        if (step.hint != null && hasTarget) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.TouchApp, null, Modifier.size(18.dp), tint = Signature)
            Spacer(Modifier.size(8.dp))
            Text(L10n.t(step.hint), color = ink.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (index > 0 && step.kind != TourStep.Kind.DONE) {
                IconButton(onClick = { TourGuide.back() }, modifier = Modifier.size(44.dp).background(ink.fill, RoundedCornerShape(14.dp))) {
                    Icon(Icons.Filled.ArrowBack, L10n.t("Back"), tint = ink.ink)
                }
            }
            val (label, tag, action) = when {
                step.kind == TourStep.Kind.LOCATION && needsLocation -> Triple(L10n.t("Continue"), "tourAllowLocation", onAskLocation)
                step.kind == TourStep.Kind.DONE -> Triple(L10n.t("Start exploring"), "tourDone") { TourGuide.finish() }
                else -> Triple(L10n.t("Next"), "tourNext") { TourGuide.next() }
            }
            PrimaryKey(label, Modifier.weight(1f).testTag(tag), action)
        }
    }
}

@Composable
private fun PrimaryKey(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.height(46.dp), shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Signature, contentColor = Color(0xFF121212))) {
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

/** While the person tries the marked element: a small bar, nothing dimmed. */
@Composable
private fun CompactBar(step: TourStep) {
    val ink = LocalInk.current
    Row(Modifier.padding(bottom = 72.dp).widthIn(max = 480.dp).fillMaxWidth()
        .background(Color(0xFF171717), CircleShape).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
        .testTag("tourCompact"), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(Signature, CircleShape))
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(L10n.t("Tour"), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(L10n.t(step.title), color = ink.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        PrimaryKey(L10n.t("Next")) { TourGuide.next() }
        IconButton(onClick = { TourGuide.finish() }) { Icon(Icons.Filled.Close, L10n.t("End tour"), tint = ink.ink) }
    }
}

/** A vehicle passes four stops; the yellow dot is where it is (the get-off demo of "What's new" on iOS). */
@Composable
private fun GetOffMini() {
    val ink = LocalInk.current
    val stops = listOf("Sendlinger Tor", "Goetheplatz", "Poccistraße", "Implerstraße")
    var at by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1300); at = (at + 1) % stops.size } }
    Column(Modifier.fillMaxWidth().background(ink.fill, RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        stops.forEachIndexed { n, name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).background(if (n == at) Signature else Color.Transparent, CircleShape)
                    .border(2.dp, if (n <= at) Signature else ink.muted, CircleShape))
                Spacer(Modifier.size(12.dp))
                Text(name, color = if (n == at) ink.ink else ink.muted, fontSize = 14.sp,
                    fontWeight = if (n == at) FontWeight.SemiBold else FontWeight.Normal)
                if (n == stops.lastIndex) {
                    Spacer(Modifier.weight(1f))
                    Text(L10n.t("Get off"), color = Signature, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
