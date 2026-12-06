// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.ui

import androidx.compose.ui.graphics.Color
import io.github.elija7580.publit.data.DisruptionMap

/**
 * Disruptions on a route, ride or line map (iOS `DisruptionMarks`): the building block for every such map.
 * A stretch that does not run: red dashes on a white casing over the line. A sign at each stop with an alert:
 * a red (severe) or amber dot with "⚠ kind" below it.
 */
object DisruptionMarks {
    fun add(content: MapContent, d: DisruptionMap, ink: Ink): MapContent {
        if (d.isEmpty) return content
        val lines = content.lines + d.closures.flatMap { c ->
            listOf(MapContent.Line(c.path, Color.White.copy(alpha = 0.9f), 7f),
                   MapContent.Line(c.path, ink.danger, 4f, dash = true))
        }
        val dots = content.dots + d.warnings.map { w ->
            MapContent.Dot(w.at, if (w.severe) ink.danger else ink.delay, Color.White, 14f, 3f,
                           label = "⚠ " + if (w.title.isEmpty()) w.kind else "${w.kind}: ${w.title.take(60)}")
        }
        return content.copy(lines = lines, dots = dots)
    }
}
