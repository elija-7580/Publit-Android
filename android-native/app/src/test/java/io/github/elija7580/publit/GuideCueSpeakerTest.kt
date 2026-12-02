// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.GuideCueSpeaker
import org.junit.Assert.assertEquals
import org.junit.Test

/** Who says a cue of the live trip (iOS `testVoiceOverReadsCuesAndPublitsVoiceStaysQuiet`, Publit#300). */
class GuideCueSpeakerTest {
    @Test
    fun screenReaderReadsCuesAndPublitsVoiceStaysQuiet() {
        assertEquals(GuideCueSpeaker.SCREEN_READER, GuideCueSpeaker.choose(screenReaderRunning = true, spokenDirections = false))
        // Never two voices at once.
        assertEquals(GuideCueSpeaker.SCREEN_READER, GuideCueSpeaker.choose(screenReaderRunning = true, spokenDirections = true))
        assertEquals(GuideCueSpeaker.GUIDE_VOICE, GuideCueSpeaker.choose(screenReaderRunning = false, spokenDirections = true))
        assertEquals(GuideCueSpeaker.NOBODY, GuideCueSpeaker.choose(screenReaderRunning = false, spokenDirections = false))
    }
}
