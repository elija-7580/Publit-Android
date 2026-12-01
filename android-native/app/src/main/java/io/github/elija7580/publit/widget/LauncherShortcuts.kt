// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.widget

import android.content.Context
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.elija7580.publit.R
import io.github.elija7580.publit.data.SavedPlace

/**
 * Long-press the Publit icon: Home, Work and saved places, like the shortcuts widget and Siri's
 * "Route home" on iOS. One tap opens the routes from here, leaving now (`publit://go/home`,
 * `publit://place?…`). The same shortcuts can be dragged onto the home screen and are offered to
 * the launcher's and assistant's suggestions (reported as used when tapped).
 */
object LauncherShortcuts {
    /** Same order as the widget (Home, Work, own shortcuts, saved places); launchers show about four. */
    fun update(context: Context, items: List<SavedPlace>) {
        val max = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceIn(1, 4)
        val list = ShortcutsWidget.tiles(items).take(max).mapIndexed { rank, t ->
            val icon = when {
                t.link.endsWith("/home") -> R.drawable.ic_shortcut_home
                t.link.endsWith("/work") -> R.drawable.ic_shortcut_work
                else -> R.drawable.ic_shortcut_place
            }
            ShortcutInfoCompat.Builder(context, id(t.link))
                .setShortLabel(t.title.take(25))
                .setLongLabel(t.title.take(45))
                .setIcon(IconCompat.createWithResource(context, icon))
                .setIntent(ShortcutsWidget.intent(context, t.link))
                .setRank(rank)
                .build()
        }
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, list) }
    }

    /** `go-home`, `go-work`, or a stable ID from the place link. */
    fun id(link: String): String = when {
        link.startsWith("publit://go/") -> "go-" + link.removePrefix("publit://go/")
        else -> "place-" + link.hashCode().toUInt().toString(16)
    }
}
