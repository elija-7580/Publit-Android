// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import android.app.Activity
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.ReleaseStory
import kotlinx.coroutines.launch

/** Dark text on the yellow signature (chips, the lit train part). */
internal val OnSignature = Color(0xFF121212)

private const val MAX_CONTENT_WIDTH = 560

private sealed interface StoryPage {
    data object Intro : StoryPage
    data class Feature(val card: ReleaseStory.Card) : StoryPage
    data object Fixes : StoryPage
}

/** True when the system's "Remove animations" is on: demos then show their end state (Reduce Motion on iOS). */
@Composable
internal fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
}

/**
 * The interactive "What's new" (ReleaseStoryView on iOS): an intro, one page per feature with a small demo and
 * "Try it", then what else is new and the fixes. Swipe or use the buttons; nothing moves on by itself. Shown full
 * screen after an update and again from Settings. [onTry] null hides "Try it" (from Settings, as on iOS).
 */
@Composable
fun ReleaseStoryScreen(story: ReleaseStory, onTry: ((ReleaseStory.Target) -> Unit)?, onClose: () -> Unit) {
    CompositionLocalProvider(LocalInk provides DarkInk) {
        val ink = LocalInk.current
        val pages = remember(story) { listOf(StoryPage.Intro) + story.cards.map { StoryPage.Feature(it) } + StoryPage.Fixes }
        val pager = rememberPagerState { pages.size }
        val scope = rememberCoroutineScope()
        val reduceMotion = rememberReduceMotion()
        LightStatusBarIcons()
        BackHandler { if (pager.currentPage > 0) scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } else onClose() }
        Surface(Modifier.fillMaxSize().testTag("releaseStory"), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                StoryHeader(story.version, pager.currentPage, pages.size, onClose)
                HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(Modifier.widthIn(max = MAX_CONTENT_WIDTH.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp)) {
                            when (val page = pages[index]) {
                                StoryPage.Intro -> StoryIntro(story)
                                is StoryPage.Feature -> FeaturePage(page.card, active = pager.settledPage == index, reduceMotion)
                                StoryPage.Fixes -> FixesPage(story)
                            }
                        }
                    }
                }
                val page = pages[pager.currentPage]
                StoryFooter(
                    first = pager.currentPage == 0, last = pager.currentPage == pages.lastIndex,
                    tryTarget = (page as? StoryPage.Feature)?.card?.target?.takeIf { onTry != null },
                    onBack = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                    onTry = { t -> onTry?.invoke(t) },
                    onNext = { if (pager.currentPage == pages.lastIndex) onClose() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                )
            }
        }
    }
}

/** White status bar icons over the black story, restored when it closes. */
@Composable
private fun LightStatusBarIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val before = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        onDispose { if (before != null) controller.isAppearanceLightStatusBars = before }
    }
}

@Composable
private fun StoryHeader(version: String, page: Int, count: Int, onClose: () -> Unit) {
    val ink = LocalInk.current
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val pageLabel = L10n.f("Page %lld of %lld", page + 1, count)
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = pageLabel }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(count) { i ->
                Box(Modifier.weight(1f).height(3.dp).background(if (i <= page) ink.ink else ink.ink.copy(alpha = 0.15f), CircleShape))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).background(Signature, CircleShape))
            Spacer(Modifier.size(8.dp))
            Text(L10n.f("What's new in %@", version), color = ink.ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                modifier = Modifier.weight(1f).semantics { heading() })
            IconButton(onClick = onClose, Modifier.size(40.dp).testTag("storyClose")) {
                Box(Modifier.size(32.dp).background(ink.fill, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, L10n.t("Close"), Modifier.size(18.dp), tint = ink.ink)
                }
            }
        }
    }
}

@Composable
private fun StoryFooter(first: Boolean, last: Boolean, tryTarget: ReleaseStory.Target?, onBack: () -> Unit,
                        onTry: (ReleaseStory.Target) -> Unit, onNext: () -> Unit) {
    val ink = LocalInk.current
    val soft = ButtonDefaults.buttonColors(containerColor = ink.fill, contentColor = ink.ink)
    val shape = RoundedCornerShape(14.dp)
    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Hidden on the first page but keeps its place, so "Let's go" sits on the right as on iOS.
        Button(onBack, Modifier.height(50.dp).then(if (first) Modifier.clearAndSetSemantics { } else Modifier),
            enabled = !first, shape = shape, colors = soft.copy(disabledContainerColor = Color.Transparent, disabledContentColor = Color.Transparent)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back"), Modifier.size(20.dp))
        }
        if (tryTarget != null) {
            Button({ onTry(tryTarget) }, Modifier.weight(1f).height(50.dp).testTag("storyTry"), shape = shape, colors = soft) {
                Text(L10n.t("Try it"), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        Button(onNext, Modifier.weight(1f).height(50.dp).testTag(if (last) "storyDone" else "storyNext"), shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk)) {
            Text(L10n.t(if (last) "Continue" else if (first) "Let's go" else "Next"), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** A small pill: yellow when highlighted (badge, requested features), grey otherwise. */
@Composable
internal fun StoryChip(text: String, highlighted: Boolean) {
    val ink = LocalInk.current
    Text(text, color = if (highlighted) OnSignature else ink.ink, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(if (highlighted) Signature else ink.fill, CircleShape).padding(horizontal = 11.dp, vertical = 5.dp))
}

@Composable
private fun StoryIntro(story: ReleaseStory) {
    val ink = LocalInk.current
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        StoryChip(L10n.t(story.badge), highlighted = true)
        Text(L10n.t(story.headline), color = ink.ink, fontSize = 52.sp, lineHeight = 56.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.semantics { heading() })
        Text(L10n.t(story.thanks), color = ink.muted, fontSize = 20.sp, lineHeight = 26.sp)
        // Equal tiles even when one label wraps (e.g. German "von euch gewünscht").
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StoryStat(story.newCount, L10n.t("new things"), Modifier.weight(1f))
            StoryStat(story.fixCount, L10n.t("bugs fixed"), Modifier.weight(1f))
            StoryStat(story.requestedCount, L10n.t("asked by you"), Modifier.weight(1f))
        }
    }
}

@Composable
private fun StoryStat(value: Int, label: String, modifier: Modifier) {
    val ink = LocalInk.current
    Column(modifier.fillMaxHeight().background(ink.surface, RoundedCornerShape(18.dp)).padding(14.dp).semantics(mergeDescendants = true) { },
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("$value", color = ink.ink, fontSize = 28.sp, fontWeight = FontWeight.Black)
        Text(label, color = ink.muted, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2)
    }
}

private fun cardIcon(symbol: String): ImageVector = when {
    symbol.startsWith("globe") -> Icons.Filled.Public
    symbol.startsWith("tram") -> Icons.Filled.Tram
    symbol.startsWith("train") -> Icons.Filled.Train
    symbol.startsWith("bicycle") -> Icons.AutoMirrored.Filled.DirectionsBike
    symbol.startsWith("rectangle.stack") -> Icons.Filled.ViewCarousel
    symbol.startsWith("slider") -> Icons.Filled.Tune
    symbol.startsWith("bus") -> Icons.Filled.DirectionsBus
    symbol.startsWith("point.topleft") -> Icons.Filled.Route
    symbol.startsWith("paintpalette") -> Icons.Filled.Palette
    else -> Icons.Filled.AutoAwesome
}

private fun creditLabel(credit: ReleaseStory.Credit): String = when (credit) {
    ReleaseStory.Credit.COMMUNITY -> L10n.t("You asked")
    ReleaseStory.Credit.TESTERS -> L10n.t("Testers asked")
    ReleaseStory.Credit.NEW -> L10n.t("New")
}

@Composable
private fun FeaturePage(card: ReleaseStory.Card, active: Boolean, reduceMotion: Boolean) {
    val ink = LocalInk.current
    Column(Modifier.testTag("storyCard-${card.id}"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).background(ink.fill, CircleShape), contentAlignment = Alignment.Center) {
                Icon(cardIcon(card.symbol), null, Modifier.size(17.dp), tint = Signature)
            }
            Spacer(Modifier.size(8.dp))
            StoryChip(creditLabel(card.credit), highlighted = card.credit != ReleaseStory.Credit.NEW)
        }
        Text(L10n.t(card.title), color = ink.ink, fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.semantics { heading() })
        Text(L10n.t(card.text), color = ink.muted, fontSize = 17.sp, lineHeight = 23.sp)
        Box(Modifier.padding(top = 6.dp).fillMaxWidth().background(ink.surface, RoundedCornerShape(22.dp)).padding(16.dp)) {
            StoryDemo(card.demo, active, reduceMotion)
        }
    }
}

@Composable
private fun FixesPage(story: ReleaseStory) {
    val ink = LocalInk.current
    Column(Modifier.testTag("storyFixes"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (story.alsoNew.isNotEmpty()) {
            Text(L10n.t("Also new"), color = ink.ink, fontSize = 34.sp, fontWeight = FontWeight.Black, modifier = Modifier.semantics { heading() })
            Bullets(story.alsoNew)
            Spacer(Modifier.height(8.dp))
        }
        StoryChip(L10n.f("%lld bugs fixed", story.fixCount), highlighted = false)
        Text(L10n.t("Also fixed"), color = ink.ink, fontSize = 34.sp, fontWeight = FontWeight.Black, modifier = Modifier.semantics { heading() })
        Bullets(story.fixes)
        Text(L10n.t("And many smaller ones. Thanks to everyone who reported them."), color = ink.muted, fontSize = 13.sp)
    }
}

@Composable
private fun Bullets(lines: List<String>) {
    val ink = LocalInk.current
    Column(Modifier.fillMaxWidth().background(ink.surface, RoundedCornerShape(22.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        lines.forEach { line ->
            Row {
                Box(Modifier.padding(top = 7.dp).size(8.dp).background(Signature, CircleShape))
                Spacer(Modifier.size(10.dp))
                Text(L10n.t(line), color = ink.ink, fontSize = 17.sp, lineHeight = 22.sp, modifier = Modifier.heightIn(min = 22.dp))
            }
        }
    }
}
