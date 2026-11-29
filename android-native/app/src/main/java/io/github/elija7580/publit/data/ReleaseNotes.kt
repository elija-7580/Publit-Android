// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * "What's new" from the release notes file shared with iOS (assets/ReleaseNotes.json, Publit#139).
 *
 * The file is keyed by iOS build numbers. Android's versionCode is the CI run number and does not match them, so
 * the notes are counted by the iOS build they describe: the newest `build` in the bundled file is what this
 * Android build knows. "Last seen" stores that build number; the versionCode is stored too, so the check only
 * runs after the app's versionCode rises (an update).
 */
object ReleaseNotes {
    const val ASSET = "ReleaseNotes.json"
    /** Newest iOS build whose notes this device has seen. */
    const val SEEN_BUILD_KEY = "whatsNewBuild"
    /** versionCode of the start that recorded [SEEN_BUILD_KEY]. */
    const val SEEN_VERSION_KEY = "whatsNewVersionCode"
    /** Before Publit#139: Android's own release counter (1–10) of the built-in notes. */
    const val LEGACY_KEY = "whatsNewRelease"
    const val MAX_ITEMS = 4
    private const val FALLBACK_LANGUAGE = "en"

    /** The iOS build each old Android note matched, so an update does not repeat what was already shown. */
    private val legacyBuilds = mapOf(1 to 81, 2 to 82, 3 to 83, 4 to 89, 5 to 100, 6 to 101, 7 to 102, 8 to 108, 9 to 109, 10 to 110)

    /** Items about Apple devices only (iPad, iPhone lock screen, Dynamic Island, Apple Watch) are left out. */
    private val appleOnlySymbols = listOf("ipad", "iphone", "applewatch", "capsule.portrait")
    private val appleOnlyWords = Regex("iPad|iPhone|Dynamic Island|Apple Watch")

    @Serializable
    data class Item(
        val symbol: String = "",
        val title: Map<String, String> = emptyMap(),
        val text: Map<String, String> = emptyMap(),
        /** Optional: the platforms an item is for ("ios", "android"); without it, every platform. */
        val platforms: List<String>? = null,
    )

    @Serializable
    data class Entry(val build: Int = 0, val items: List<Item> = emptyList())

    @Serializable
    private data class File(val entries: List<Entry> = emptyList())

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    /** Entries newest first; entries without a build and items without an English title and text are dropped. */
    fun parse(text: String): List<Entry> =
        json.decodeFromString(File.serializer(), text).entries
            .filter { it.build > 0 }
            .map { e -> e.copy(items = e.items.filter { !it.title[FALLBACK_LANGUAGE].isNullOrBlank() && !it.text[FALLBACK_LANGUAGE].isNullOrBlank() }) }
            .sortedByDescending { it.build }

    fun latest(entries: List<Entry>): Int = entries.maxOfOrNull { it.build } ?: 0

    fun isForAndroid(item: Item): Boolean {
        item.platforms?.let { return it.any { p -> p.equals("android", ignoreCase = true) } }
        if (appleOnlySymbols.any { item.symbol.contains(it) }) return false
        val english = item.title[FALLBACK_LANGUAGE].orEmpty() + " " + item.text[FALLBACK_LANGUAGE].orEmpty()
        return !appleOnlyWords.containsMatchIn(english)
    }

    /** Items of every entry newer than [seen] up to [current], newest first, at most [limit]. */
    fun items(entries: List<Entry>, seen: Int, current: Int = latest(entries), limit: Int = MAX_ITEMS): List<Item> =
        if (current <= seen) emptyList()
        else entries.filter { it.build in (seen + 1)..current }.sortedByDescending { it.build }
            .flatMap { e -> e.items.filter(::isForAndroid) }.take(limit)

    /** The newest items, for "What's new" in Settings. */
    fun newest(entries: List<Entry>, limit: Int = MAX_ITEMS): List<Item> = items(entries, seen = 0, limit = limit)

    /** What was stored on this device at the last start. */
    data class Seen(val build: Int? = null, val versionCode: Long? = null, val legacyRelease: Int? = null)

    /** What to show at this start, and what to store once it has been seen. */
    data class Start(val show: List<Item>, val recordBuild: Int, val recordVersionCode: Long)

    /**
     * A fresh install (the onboarding was shown) only records the current notes. Otherwise, once the versionCode
     * rose above the stored one, the items newer than the last seen build are shown.
     */
    fun onStart(entries: List<Entry>, seen: Seen, versionCode: Long, freshInstall: Boolean): Start {
        val current = latest(entries)
        val lastBuild = seen.build ?: seen.legacyRelease?.let { legacyBuilds[it] ?: legacyBuilds.values.max() } ?: 0
        val updated = seen.versionCode == null || versionCode > seen.versionCode
        val show = if (freshInstall || !updated) emptyList() else items(entries, lastBuild, current)
        val recordBuild = if (freshInstall || updated) maxOf(current, lastBuild) else lastBuild
        return Start(show, recordBuild, maxOf(versionCode, seen.versionCode ?: 0))
    }

    /** [texts] in the first of [languages] it has (BCP 47 tags as in the file, e.g. "pt-PT"), else English. */
    fun localized(texts: Map<String, String>, languages: List<String>): String =
        (languages + FALLBACK_LANGUAGE).firstNotNullOfOrNull { texts[it]?.takeIf(String::isNotBlank) } ?: ""

    /** The SF Symbol name and its shorter forms ("bell.badge" → "bell"), to find a matching Material icon. */
    fun symbolCandidates(symbol: String): List<String> {
        val parts = symbol.split('.').filter { it.isNotEmpty() }
        return (parts.size downTo 1).map { parts.take(it).joinToString(".") }
    }
}
