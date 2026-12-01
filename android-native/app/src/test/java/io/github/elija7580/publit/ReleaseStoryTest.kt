// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.ReleaseStory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The "What's new" story (ReleaseStory on iOS): when it shows, its counts, and that every text is translated. */
class ReleaseStoryTest {
    private val story12 = ReleaseStory.all.first()

    private fun start(versionName: String = "1.2.0", versionCode: Long = 1_002_000, seenVersionCode: Long? = 15_000,
                      seenStory: String? = null, freshInstall: Boolean = false) =
        ReleaseStory.onStart(versionName, versionCode, seenVersionCode, seenStory, freshInstall)

    @Test fun updateToTheNewVersionShowsItsStoryOnce() {
        val first = start()
        assertSame(story12, first.show)
        // Stored as seen once closed: the next update within 1.2 shows nothing (the release notes sheet decides).
        assertNull(start(versionName = "1.2.1", versionCode = 1_002_001, seenVersionCode = 1_002_000, seenStory = "1.2").show)
    }

    @Test fun sameOrLowerVersionCodeShowsNothing() {
        assertNull(start(seenVersionCode = 1_002_000).show)
        assertNull(start(versionCode = 1_002_000, seenVersionCode = 1_002_001).show)
    }

    @Test fun testBuildsCountTheRunNumber() {
        // CI test builds: versionCode is the run number, versionName still 1.2.0.
        assertSame(story12, start(versionCode = 412, seenVersionCode = 405).show)
        assertNull(start(versionCode = 412, seenVersionCode = 412).show)
    }

    @Test fun noStoredVersionCodeCountsAsUpdate() {
        // Devices from before the stored versionCode (Publit#139) that are not fresh installs.
        assertSame(story12, start(seenVersionCode = null).show)
    }

    @Test fun freshInstallShowsNothingAndSkipsTheStory() {
        val fresh = start(seenVersionCode = null, freshInstall = true)
        assertNull(fresh.show)
        assertEquals("1.2", fresh.recordSeen)
        // The first 1.2.x update after it does not show it either.
        assertNull(start(versionName = "1.2.1", versionCode = 1_002_001, seenVersionCode = 1_002_000, seenStory = fresh.recordSeen).show)
    }

    @Test fun versionWithoutStoryFallsBackToTheSheet() {
        assertNull(start(versionName = "1.3.0", versionCode = 1_003_000, seenVersionCode = 1_002_000, seenStory = "1.2").show)
        assertNull(start(versionName = "0.15.0", versionCode = 15_000, seenVersionCode = 14_000).show)
        // A fresh install of a version without a story keeps what was stored.
        assertEquals("1.1", start(versionName = "1.3.0", seenStory = "1.1", freshInstall = true).recordSeen)
        assertEquals(null, start(versionName = "1.3.0", freshInstall = true).recordSeen)
    }

    @Test fun versionNameMatchesMajorAndMinor() {
        assertSame(story12, ReleaseStory.forVersion("1.2.0"))
        assertSame(story12, ReleaseStory.forVersion("1.2.7"))
        assertSame(story12, ReleaseStory.forVersion("1.2.0-screenshots"))
        assertNull(ReleaseStory.forVersion("1.20.0"))
        assertNull(ReleaseStory.forVersion("11.2.0"))
        assertNull(ReleaseStory.forVersion("garbage"))
    }

    @Test fun countsOfTheStory() {
        val s = ReleaseStory("9.9", "b", "h", "t", fixCount = 7,
            cards = listOf(
                ReleaseStory.Card("a", "map", ReleaseStory.Credit.COMMUNITY, "A", "a", ReleaseStory.Demo.Boarding, null),
                ReleaseStory.Card("b", "map", ReleaseStory.Credit.TESTERS, "B", "b", ReleaseStory.Demo.Boarding, ReleaseStory.Target.PLAN),
                ReleaseStory.Card("c", "map", ReleaseStory.Credit.NEW, "C", "c", ReleaseStory.Demo.Boarding, ReleaseStory.Target.NEARBY),
            ),
            fixes = listOf("x"), alsoNew = listOf("y", "z"))
        assertEquals(5, s.newCount)
        assertEquals(2, s.requestedCount)
        assertEquals(7, s.fixCount)
    }

    @Test fun the12StoryAsShownOnAndroid() {
        assertEquals("1.2", story12.version)
        assertEquals(listOf("europe-map", "live-glance", "boarding", "cycling-speed"), story12.cards.map { it.id })
        assertEquals(8, story12.newCount)
        assertEquals(2, story12.requestedCount)
        assertEquals(story12.fixes.size, story12.fixCount)
        assertEquals(story12.cards.size, story12.cards.map { it.id }.toSet().size)
        // Nothing about Apple's apps or features Android does not have.
        val english = story12.texts.joinToString(" ")
        listOf("Apple", "Siri", "iPhone", "Shortcuts", "Anywhere nearby", "Picked up").forEach { assertFalse(it, english.contains(it)) }
    }

    @Test fun everyTextIsTranslatedInAllLanguages() {
        val languages = setOf("cs", "de", "el", "en", "es", "fr", "hu", "it", "nl", "pl", "pt-PT", "ro", "sv", "tr", "uk")
        val android = Json.parseToJsonElement(File("../tools/strings-android.json").readText()).jsonObject
        // The iOS catalog is fetched by CI (scripts/fetch-ios-strings.sh); without it only Android's own texts are checked.
        val catalogFile = File("../../Sources/Publit/Resources/Localizable.xcstrings")
        val catalog = if (catalogFile.exists()) Json.parseToJsonElement(catalogFile.readText()).jsonObject["strings"] as JsonObject else null
        val ui = listOf("new things", "bugs fixed", "asked by you", "Let's go", "Next", "Continue", "Close", "Back", "Try it",
            "What's new in %@", "Page %lld of %lld", "You asked", "Testers asked", "New", "Also new", "Also fixed", "%lld bugs fixed",
            "And many smaller ones. Thanks to everyone who reported them.", "Live · updated just now", "Platform %@",
            "Board at the front", "Board at the back", "Your choice", "Closest to your next train", "Not right?",
            "Your cycling speed", "From your bike rides in Health Connect", "%lld min", "What's new in Publit")
        for (key in story12.texts + ui) {
            val localizations = (catalog?.get(key) as? JsonObject)?.get("localizations") as? JsonObject
            val own = android[key]?.jsonObject
            when {
                // Keys in the iOS catalog take its translation (tools/strings.py).
                localizations != null -> assertTrue("not in every language: $key", localizations.keys.containsAll(languages - "en"))
                own != null -> assertEquals(key, languages, own.keys)
                catalog != null -> throw AssertionError("missing in the iOS catalog and strings-android.json: $key")
            }
        }
    }
}
