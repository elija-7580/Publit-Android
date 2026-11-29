// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

import java.time.Instant

/**
 * What a started trip shows at a glance, for a look in a hurry: the platform that matters now and
 * how fresh the live times are (iOS LiveGlance, Publit#258).
 */
object LiveGlance {
    data class Platform(val text: String, val changed: Boolean)

    /** Where the next ride leaves (walking to it, waiting for it) or where this ride arrives. */
    fun platform(step: GuideStep, it: Itinerary): Platform? {
        if (step.legIndex !in it.legs.indices) return null
        val place = when (step.kind) {
            GuideStep.Kind.WAIT -> it.legs[step.legIndex].from
            GuideStep.Kind.WALK -> it.legs.drop(step.legIndex + 1).firstOrNull { l -> l.isTransit }?.from ?: return null
            GuideStep.Kind.RIDE -> it.legs[step.legIndex].to
            GuideStep.Kind.ARRIVE -> return null
        }
        val now = TransitLabels.clean(place.track) ?: return null
        val planned = TransitLabels.clean(place.scheduledTrack)
        return Platform(now, planned != null && TransitLabels.identity(planned) != TransitLabels.identity(now))
    }

    sealed interface Freshness {
        val isProblem: Boolean get() = this is Stale || this is Offline
        /** Live times, loaded this many minutes ago. */
        data class Live(val minutes: Int) : Freshness
        /** Loaded fine, but there are no live times for this trip. */
        object Timetable : Freshness
        /** The last load is too long ago. */
        data class Stale(val since: Instant) : Freshness
        /** Loading failed; the times are as of the last good load. */
        data class Offline(val since: Instant) : Freshness
    }

    /** Older than this the times count as not current. The open live trip loads every 30 s. */
    const val STALE_AFTER_SECONDS = 150L

    fun freshness(refreshedAt: Instant?, savedAt: Instant, failedAt: Instant?, hasLiveTimes: Boolean, now: Instant): Freshness {
        val since = refreshedAt ?: savedAt
        val age = now.epochSecond - since.epochSecond
        // One failed load right after a good one says little: a failure counts once the times are a minute old.
        if (failedAt != null && failedAt > since && age > 60) return Freshness.Offline(since)
        if (refreshedAt == null || age > STALE_AFTER_SECONDS) return Freshness.Stale(since)
        if (!hasLiveTimes) return Freshness.Timetable
        return Freshness.Live(maxOf(0L, age / 60).toInt())
    }

    fun hasLiveTimes(it: Itinerary) = it.transitLegs.any { l -> l.realTime }
}
