// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.L10n
import java.time.Instant
import kotlin.math.ceil
import kotlin.math.max

/** Texts and sizes of the live trip's cards, kept apart so they can be tested (Publit#245). */
object LiveTripText {
    /** Whole minutes until [until], rounded up, never below 0 (the big number on the stage card). */
    fun minutesLeft(until: Instant, now: Instant): Long = max(0L, ceil((until.epochSecond - now.epochSecond) / 60.0).toLong())

    /** "Pl. 2 → Pl. 3", "→ Pl. 3", "Pl. 2" or null; blank tracks count as unknown. */
    fun platforms(fromTrack: String?, toTrack: String?): String? {
        val f = fromTrack?.takeIf { it.isNotBlank() }?.let { L10n.f("Pl. %@", it.trim()) }
        val t = toTrack?.takeIf { it.isNotBlank() }?.let { L10n.f("Pl. %@", it.trim()) }
        return when { f != null && t != null -> "$f → $t"; t != null -> "→ $t"; else -> f }
    }

    /** The parts of a change's detail line, empty ones left out ("Pl. 2 → Pl. 3 · R 1990 · Safe change"). */
    fun joined(vararg parts: String?): String = parts.mapNotNull { it?.trim()?.takeIf { p -> p.isNotEmpty() } }.joinToString(" · ")

    /** Base heights (dp at 100 % text size) of the sheet's cards; they grow with the text so nothing is cut. */
    const val STAGE_CARD_DP = 128f
    const val CHANGE_CARD_DP = 88f
    /** Handle, gaps and the first row of the list under the cards. */
    const val SHEET_EXTRA_DP = 92f
    /** The ride at a glance under the stage card (RideGlanceCard). */
    const val GLANCE_CARD_DP = 92f

    /** Text size factor used for the cards: at least 1, at most 2 (Android's largest setting). */
    fun scale(fontScale: Float): Float = fontScale.coerceIn(1f, 2f)

    fun stageCardHeight(fontScale: Float): Float = STAGE_CARD_DP * scale(fontScale)
    fun changeCardHeight(fontScale: Float): Float = CHANGE_CARD_DP * scale(fontScale)

    /** How far the sheet shows when pulled down: the stage card, the next change if any, and a little more. */
    fun peekHeight(fontScale: Float, hasChange: Boolean): Float =
        stageCardHeight(fontScale) + (if (hasChange) 8f + changeCardHeight(fontScale) else 0f) + SHEET_EXTRA_DP
}
