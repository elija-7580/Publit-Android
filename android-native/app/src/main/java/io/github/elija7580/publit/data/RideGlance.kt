// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

/**
 * The ride at a glance, like the line display above the doors and the "Fahrtverlauf" of ÖBB Scotty
 * (RideGlance on iOS): the stop behind you, where you are or the next stop, the next ones, the stops left out
 * counted, and always the stop to get off at, last. At most [slots] stops, so it never needs scrolling.
 */
object RideGlance {
    enum class Mark { PAST, HERE, NEXT, AHEAD, GET_OFF }

    sealed class Node {
        data class Stop(val index: Int, val mark: Mark) : Node()
        data class Gap(val count: Int) : Node()
    }

    fun nodes(count: Int, progress: TripProgress, slots: Int = 5): List<Node> {
        if (count < 2) return if (count == 1) listOf(Node.Stop(0, Mark.GET_OFF)) else emptyList()
        val last = count - 1
        val room = maxOf(slots, 3)
        val (focus, focusMark) = when (progress) {
            is TripProgress.NotStarted -> 0 to Mark.HERE
            is TripProgress.AtStop -> minOf(progress.index, last) to Mark.HERE
            is TripProgress.Between -> minOf(progress.index + 1, last) to Mark.NEXT
            else -> last to Mark.HERE
        }
        if (focus == last) {
            val out = mutableListOf<Node>()
            if (focus > 1) out += Node.Gap(focus - 1)
            out += Node.Stop(focus - 1, Mark.PAST)
            out += Node.Stop(last, if (focusMark == Mark.NEXT) Mark.GET_OFF else Mark.HERE)
            return out
        }
        val out = mutableListOf<Node>()
        if (focus > 0) out += Node.Stop(focus - 1, Mark.PAST)
        out += Node.Stop(focus, focusMark)
        val free = room - out.size - 1
        var i = focus + 1
        while (i < last && i - focus <= free) { out += Node.Stop(i, Mark.AHEAD); i++ }
        if (i < last) out += Node.Gap(last - i)
        out += Node.Stop(last, Mark.GET_OFF)
        return out
    }
}
