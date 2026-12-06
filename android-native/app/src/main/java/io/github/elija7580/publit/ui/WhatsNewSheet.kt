// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.BuildConfig
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.ReleaseNotes
import io.github.elija7580.publit.data.ReleaseStory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

/** Wait after the start screen before the sheet slides up, as before (the app settles first). */
private const val SHOW_DELAY_MS = 1200L

/** Material icons for the SF Symbol names in the release notes file; shorter forms ("bell.badge" → "bell") are tried too. */
private val symbolIcons: Map<String, () -> ImageVector> = mapOf(
    "bus" to { Icons.Filled.DirectionsBus },
    "tram" to { Icons.Filled.Tram },
    "arrow.clockwise" to { Icons.Filled.Refresh },
    "train.side.rear.car" to { Icons.Filled.Train },
    "train" to { Icons.Filled.Train },
    "bicycle" to { Icons.AutoMirrored.Filled.DirectionsBike },
    "arrow.uturn" to { Icons.AutoMirrored.Filled.Undo },
    "line.3.horizontal.decrease" to { Icons.Filled.FilterList },
    "car" to { Icons.Filled.DirectionsCar },
    "map" to { Icons.Filled.Map },
    "paintpalette" to { Icons.Filled.Palette },
    "rectangle.stack" to { Icons.Filled.ViewCarousel },
    "bookmark" to { Icons.Filled.Bookmark },
    "mappin" to { Icons.Filled.Place },
    "location" to { Icons.Filled.MyLocation },
    "location.north.line" to { Icons.Filled.Navigation },
    "scope" to { Icons.Filled.GpsFixed },
    "hand.draw" to { Icons.Filled.PanTool },
    "list.bullet.rectangle" to { Icons.AutoMirrored.Filled.ListAlt },
    "square.on.square" to { Icons.Filled.ContentCopy },
    "square.grid.2x2" to { Icons.Filled.Widgets },
    "arrow.left.arrow.right" to { Icons.Filled.SwapHoriz },
    "arrow.triangle.swap" to { Icons.Filled.SwapHoriz },
    "arrow.up.arrow.down" to { Icons.Filled.SwapVert },
    "arrow.triangle.branch" to { Icons.Filled.AltRoute },
    "arrow.triangle.turn.up.right.diamond" to { Icons.Filled.Directions },
    "point.topleft.down.to.point.bottomright.curvepath" to { Icons.Filled.Route },
    "chevron.up" to { Icons.Filled.KeyboardArrowUp },
    "clock" to { Icons.Filled.Schedule },
    "hourglass" to { Icons.Filled.HourglassEmpty },
    "dot.radiowaves.left.and.right" to { Icons.Filled.Sensors },
    "link" to { Icons.Filled.Link },
    "clock.arrow.circlepath" to { Icons.Filled.History },
    "clock.arrow.2.circlepath" to { Icons.Filled.History },
    "slider.horizontal" to { Icons.Filled.Tune },
    "calendar" to { Icons.Filled.Event },
    "moon" to { Icons.Filled.NightsStay },
    "bell" to { Icons.Filled.NotificationsActive },
    "figure.walk" to { Icons.AutoMirrored.Filled.DirectionsWalk },
    "door" to { Icons.Filled.MeetingRoom },
    "ticket" to { Icons.Filled.ConfirmationNumber },
    "star" to { Icons.Filled.Star },
    "percent" to { Icons.Filled.Percent },
    "person" to { Icons.Filled.Groups },
    "heart" to { Icons.Filled.Favorite },
    "sparkles" to { Icons.Filled.AutoAwesome },
    "exclamationmark.triangle" to { Icons.Filled.Warning },
    "lock" to { Icons.Filled.Lock },
    "forward" to { Icons.Filled.SkipNext },
)

/** True when [symbol] (or a shorter form of it) has its own icon; otherwise [releaseNoteIcon] shows a light bulb. */
fun hasReleaseNoteIcon(symbol: String): Boolean = ReleaseNotes.symbolCandidates(symbol).any { it in symbolIcons }

fun releaseNoteIcon(symbol: String): ImageVector =
    ReleaseNotes.symbolCandidates(symbol).firstNotNullOfOrNull { symbolIcons[it] }?.invoke() ?: Icons.Filled.Lightbulb

/** The device language first, as for the app's strings (assets/strings), then English. */
private fun languages(locale: Locale = Locale.getDefault()): List<String> =
    listOf(locale.toLanguageTag(), locale.language + "-" + locale.country, locale.language).distinct()

/** The release notes bundled with the app; empty if the file is missing or unreadable (nothing is shown then). */
private fun loadNotes(context: Context): List<ReleaseNotes.Entry> =
    try {
        context.assets.open(ReleaseNotes.ASSET).bufferedReader(Charsets.UTF_8).use { ReleaseNotes.parse(it.readText()) }
    } catch (e: Exception) {
        android.util.Log.e("Publit", "release notes unreadable", e)
        emptyList()
    }

/**
 * After an update (not on a fresh install): the story of the new version (ReleaseStory) when there is one, otherwise
 * what's new with the community card below (iOS WhatsNew, Publit#139). [freshInstall] is true when this start showed
 * the onboarding. "Try it" in the story closes it and calls [onTry] with the tab to open.
 */
@Composable
fun WhatsNewAfterUpdate(prefs: SharedPreferences, freshInstall: Boolean, ready: Boolean, onWishes: () -> Unit, onSupport: () -> Unit,
                        onTry: (ReleaseStory.Target) -> Unit = {}) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<ReleaseNotes.Start?>(null) }
    var story by remember { mutableStateOf<ReleaseStory?>(null) }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        val notes = withContext(Dispatchers.IO) { loadNotes(context) }
        val seen = ReleaseNotes.Seen(
            build = prefs.getInt(ReleaseNotes.SEEN_BUILD_KEY, -1).takeIf { it >= 0 },
            versionCode = prefs.getLong(ReleaseNotes.SEEN_VERSION_KEY, -1L).takeIf { it >= 0 },
            legacyRelease = prefs.getInt(ReleaseNotes.LEGACY_KEY, -1).takeIf { it >= 0 },
        )
        val versionCode = BuildConfig.VERSION_CODE.toLong()
        val start = ReleaseNotes.onStart(notes, seen, versionCode, freshInstall)
        val seenStory = prefs.getString(ReleaseStory.SEEN_KEY, null)
        val storyStart = ReleaseStory.onStart(BuildConfig.VERSION_NAME, versionCode, seen.versionCode, seenStory, freshInstall)
        if (storyStart.recordSeen != seenStory) prefs.edit().putString(ReleaseStory.SEEN_KEY, storyStart.recordSeen).apply()
        val found = storyStart.show
        if (found == null && start.show.isEmpty()) { record(prefs, start); return@LaunchedEffect }
        delay(SHOW_DELAY_MS)
        pending = start
        story = found
    }
    val start = pending ?: return
    story?.let { shown ->
        fun closeStory() { record(prefs, start); prefs.edit().putString(ReleaseStory.SEEN_KEY, shown.version).apply(); story = null; pending = null }
        ReleaseStoryScreen(shown, onTry = { target -> closeStory(); onTry(target) }, onClose = ::closeStory)
        return
    }
    fun close() { record(prefs, start); pending = null }
    WhatsNewSheet(start.show, onWishes = { close(); onWishes() }, onSupport = { close(); onSupport() }, onClose = ::close)
}

private fun record(prefs: SharedPreferences, start: ReleaseNotes.Start) {
    prefs.edit().putInt(ReleaseNotes.SEEN_BUILD_KEY, start.recordBuild).putLong(ReleaseNotes.SEEN_VERSION_KEY, start.recordVersionCode).apply()
}

/** "What's new" from Settings: the newest items, whatever was seen. */
@Composable
fun WhatsNewFromSettings(onWishes: () -> Unit, onSupport: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<ReleaseNotes.Item>?>(null) }
    LaunchedEffect(Unit) { items = withContext(Dispatchers.IO) { ReleaseNotes.newest(loadNotes(context)) } }
    val list = items ?: return
    if (list.isEmpty()) { LaunchedEffect(Unit) { onClose() }; return }
    WhatsNewSheet(list, onWishes = { onClose(); onWishes() }, onSupport = { onClose(); onSupport() }, onClose = onClose)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhatsNewSheet(items: List<ReleaseNotes.Item>, onWishes: () -> Unit, onSupport: () -> Unit, onClose: () -> Unit) {
    val ink = LocalInk.current
    val langs = remember { languages() }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ink.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(L10n.t("What's new in Publit"), fontWeight = FontWeight.Bold, fontSize = 22.sp)
            items.forEach { item -> NoteRow(item, langs) }
            CommunityCard(onWishes = onWishes, onSupport = onSupport)
            InkButton(L10n.t("Continue"), Modifier.fillMaxWidth().padding(bottom = 12.dp), onClick = onClose)
        }
    }
}

@Composable
private fun NoteRow(item: ReleaseNotes.Item, languages: List<String>) {
    val ink = LocalInk.current
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(ink.fill), contentAlignment = Alignment.Center) {
            Icon(releaseNoteIcon(item.symbol), null, Modifier.size(22.dp), tint = ink.ink)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(ReleaseNotes.localized(item.title, languages), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(ReleaseNotes.localized(item.text, languages), color = ink.muted, fontSize = 14.sp)
        }
    }
}
