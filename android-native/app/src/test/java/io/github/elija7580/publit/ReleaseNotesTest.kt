// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lightbulb
import io.github.elija7580.publit.data.ReleaseNotes
import io.github.elija7580.publit.data.ReleaseNotes.Seen
import io.github.elija7580.publit.ui.hasReleaseNoteIcon
import io.github.elija7580.publit.ui.releaseNoteIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "What's new" from the release notes file shared with iOS (Publit#139). */
class ReleaseNotesTest {
    private val assetText = File("src/main/assets/${ReleaseNotes.ASSET}").readText()
    private val asset = ReleaseNotes.parse(assetText)

    private fun item(en: String, symbol: String = "star", platforms: List<String>? = null) =
        ReleaseNotes.Item(symbol, mapOf("en" to en, "de" to "$en (de)"), mapOf("en" to "$en text", "de" to "$en Text"), platforms)

    /** Builds 110–114 with one item each, newest first. */
    private val sample = (114 downTo 110).map { ReleaseNotes.Entry(it, listOf(item("b$it"))) }
    private fun titles(items: List<ReleaseNotes.Item>) = items.map { it.title.getValue("en") }

    @Test fun assetParsesNewestFirst() {
        assertTrue(asset.size >= 20)
        assertEquals(asset.sortedByDescending { it.build }, asset)
        assertEquals(asset.size, asset.map { it.build }.toSet().size)
        assertTrue(asset.all { it.items.isNotEmpty() })
        // Nothing was dropped: every item in the file has an English title and text.
        val raw = Regex("\"symbol\"").findAll(assetText).count()
        assertEquals(raw, asset.sumOf { it.items.size })
    }

    @Test fun everyItemHasEveryLanguageOfTheFile() {
        val languages = asset.flatMap { e -> e.items.flatMap { it.title.keys + it.text.keys } }.toSet()
        assertTrue("en" in languages && "de" in languages && languages.size >= 15)
        for (e in asset) for (i in e.items) for (lang in languages) {
            assertFalse("build ${e.build} ${i.symbol}: title $lang", i.title[lang].isNullOrBlank())
            assertFalse("build ${e.build} ${i.symbol}: text $lang", i.text[lang].isNullOrBlank())
        }
    }

    @Test fun everySymbolOfTheFileHasAnIcon() {
        // Items for Apple devices only (capsule.portrait, ipad.landscape, …) are never shown on Android.
        for (e in asset) for (i in e.items.filter(ReleaseNotes::isForAndroid)) assertTrue("build ${e.build}: ${i.symbol}", hasReleaseNoteIcon(i.symbol))
        assertSame(Icons.Filled.Lightbulb, releaseNoteIcon("no.such.symbol"))
        assertNotSame(Icons.Filled.Lightbulb, releaseNoteIcon("bell.badge.fill"))
        assertEquals(listOf("bell.badge.fill", "bell.badge", "bell"), ReleaseNotes.symbolCandidates("bell.badge.fill"))
    }

    @Test fun showsOnlyNewerEntriesNewestFirstAtMostFour() {
        assertEquals(listOf("b114", "b113", "b112"), titles(ReleaseNotes.items(sample, seen = 111)))
        assertEquals(listOf("b114", "b113", "b112", "b111"), titles(ReleaseNotes.items(sample, seen = 0)))
        assertEquals(listOf("b112"), titles(ReleaseNotes.items(sample, seen = 111, current = 112)))
        assertTrue(ReleaseNotes.items(sample, seen = 114).isEmpty())
        assertTrue(ReleaseNotes.items(sample, seen = 120).isEmpty())
        assertEquals(4, ReleaseNotes.newest(asset).size)
    }

    @Test fun freshInstallOnlyRecords() {
        val start = ReleaseNotes.onStart(sample, Seen(), versionCode = 300, freshInstall = true)
        assertTrue(start.show.isEmpty())
        assertEquals(114, start.recordBuild)
        assertEquals(300L, start.recordVersionCode)
    }

    @Test fun updateShowsWhatIsNewerThanLastSeen() {
        val start = ReleaseNotes.onStart(sample, Seen(build = 112, versionCode = 290), versionCode = 300, freshInstall = false)
        assertEquals(listOf("b114", "b113"), titles(start.show))
        assertEquals(114, start.recordBuild)
        assertEquals(300L, start.recordVersionCode)
    }

    @Test fun sameVersionCodeShowsNothing() {
        val start = ReleaseNotes.onStart(sample, Seen(build = 112, versionCode = 300), versionCode = 300, freshInstall = false)
        assertTrue(start.show.isEmpty())
        assertEquals(112, start.recordBuild)
    }

    @Test fun updateWithoutNewNotesShowsNothing() {
        val start = ReleaseNotes.onStart(sample, Seen(build = 114, versionCode = 290), versionCode = 300, freshInstall = false)
        assertTrue(start.show.isEmpty())
        assertEquals(114, start.recordBuild)
        assertEquals(300L, start.recordVersionCode)
    }

    @Test fun oldAndroidNoteCountsAsSeen() {
        // Release 10 of the built-in notes was iOS build 110: only 111 and newer are new.
        val start = ReleaseNotes.onStart(sample, Seen(legacyRelease = 10), versionCode = 300, freshInstall = false)
        assertEquals(listOf("b114", "b113", "b112", "b111"), titles(start.show))
        val older = ReleaseNotes.onStart(sample, Seen(legacyRelease = 9), versionCode = 300, freshInstall = false)
        assertEquals(4, older.show.size)
    }

    @Test fun appleOnlyItemsAreLeftOut() {
        assertFalse(ReleaseNotes.isForAndroid(item("iPad: map reaches the top", symbol = "ipad.landscape")))
        assertFalse(ReleaseNotes.isForAndroid(item("Dynamic Island opens again", symbol = "capsule.portrait")))
        assertFalse(ReleaseNotes.isForAndroid(item("Readable on Apple Watch", symbol = "watch")))
        assertTrue(ReleaseNotes.isForAndroid(item("Smoother vehicles", symbol = "bus")))
        assertFalse(ReleaseNotes.isForAndroid(item("Smoother vehicles", symbol = "bus", platforms = listOf("ios"))))
        assertTrue(ReleaseNotes.isForAndroid(item("On iPhone and Android", platforms = listOf("ios", "android"))))
        val notes = listOf(ReleaseNotes.Entry(113, listOf(item("Map line"), item("iPad", symbol = "ipad.landscape"))))
        assertEquals(listOf("Map line"), titles(ReleaseNotes.items(notes, seen = 112)))
        // The real file: none of the shown items is about an Apple device.
        assertTrue(ReleaseNotes.items(asset, seen = 0, limit = 1000).none { "iPad" in it.title.getValue("en") })
    }

    @Test fun deviceLanguageWithEnglishFallback() {
        val t = mapOf("en" to "Earlier connections", "de" to "Frühere Verbindungen", "pt-PT" to "Ligações anteriores")
        assertEquals("Frühere Verbindungen", ReleaseNotes.localized(t, listOf("de-AT", "de-AT", "de")))
        assertEquals("Ligações anteriores", ReleaseNotes.localized(t, listOf("pt-PT", "pt-PT", "pt")))
        assertEquals("Earlier connections", ReleaseNotes.localized(t, listOf("ja-JP", "ja-JP", "ja")))
        assertEquals("Earlier connections", ReleaseNotes.localized(t + ("fr" to " "), listOf("fr")))
    }

    @Test fun unknownFieldsAndBrokenItemsAreTolerated() {
        val notes = ReleaseNotes.parse("""{"entries":[
            {"build":115,"version":"1.15","date":"2026-11-29","notes":"x","items":[{"symbol":"bus","title":{"en":"A"},"text":{"en":"a"}},{"symbol":"map","title":{"de":"B"},"text":{"de":"b"}}]},
            {"items":[{"symbol":"map","title":{"en":"C"},"text":{"en":"c"}}]},
            {"build":114,"items":[{"symbol":"map","title":{"en":"D"},"text":{"en":"d"}}]}]}""")
        assertEquals(listOf(115, 114), notes.map { it.build })
        assertEquals(listOf("A"), notes[0].items.map { it.title.getValue("en") })
    }
}
