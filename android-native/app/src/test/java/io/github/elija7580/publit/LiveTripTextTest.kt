// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit

import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.LiveTripText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Locale

/** Texts and card sizes of the live trip (Publit#245: cut and run-together text). */
class LiveTripTextTest {
    private val now: Instant = Instant.parse("2026-11-29T09:41:00Z")

    @Test fun minutesRoundUpAndNeverGoNegative() {
        assertEquals(4, LiveTripText.minutesLeft(now.plusSeconds(181), now))
        assertEquals(3, LiveTripText.minutesLeft(now.plusSeconds(180), now))
        assertEquals(0, LiveTripText.minutesLeft(now.minusSeconds(300), now))
    }

    @Test fun platformsWithBlankTracksLeftOut() {
        assertEquals("Pl. 51 → Pl. 8", LiveTripText.platforms("51", "8"))
        assertEquals("→ Pl. 8", LiveTripText.platforms(" ", "8"))
        assertEquals("Pl. 51", LiveTripText.platforms("51", null))
        assertNull(LiveTripText.platforms(null, ""))
    }

    @Test fun platformsInTheAppsLanguage() {
        val before = L10n.locale
        L10n.install(mapOf("Pl. %@" to "Gl. %s"), Locale.GERMAN) { if (it == 1L) "one" else "other" }
        try {
            assertEquals("Gl. 51 → Gl. 8", LiveTripText.platforms("51", "8"))
        } finally {
            L10n.install(emptyMap(), before) { if (it == 1L) "one" else "other" }
        }
    }

    @Test fun emptyPartsLeaveNoStrayDots() {
        assertEquals("Very tight change", LiveTripText.joined("Very tight change", ""))
        assertEquals("Pl. 2 → Pl. 3 · R 1990 · Safe change", LiveTripText.joined("Pl. 2 → Pl. 3", "R 1990", null, "Safe change", " "))
        assertEquals("", LiveTripText.joined(null, ""))
    }

    @Test fun cardsGrowWithTheTextSize() {
        assertEquals(LiveTripText.STAGE_CARD_DP, LiveTripText.stageCardHeight(0.85f), 0.01f)
        assertEquals(2 * LiveTripText.STAGE_CARD_DP, LiveTripText.stageCardHeight(2f), 0.01f)
        assertEquals(2 * LiveTripText.STAGE_CARD_DP, LiveTripText.stageCardHeight(3f), 0.01f)
        val small = LiveTripText.peekHeight(1f, hasChange = true)
        val large = LiveTripText.peekHeight(2f, hasChange = true)
        assertTrue(large > small)
        assertEquals(LiveTripText.stageCardHeight(1f) + 8f + LiveTripText.changeCardHeight(1f) + LiveTripText.SHEET_EXTRA_DP, small, 0.01f)
        assertEquals(LiveTripText.stageCardHeight(1f) + LiveTripText.SHEET_EXTRA_DP, LiveTripText.peekHeight(1f, hasChange = false), 0.01f)
    }
}
