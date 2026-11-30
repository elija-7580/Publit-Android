// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.elija7580.publit.PublitApplication
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.notify.TripNotifications
import io.github.elija7580.publit.watch.WatchLink

/** Settings → Travel: the trip under way on a Wear OS watch over Bluetooth (Publit#242). Off until turned on. */
@Composable
fun WatchLinkSettings() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(WatchLink.enabled(context) && WatchLink.hasPermissions(context)) }
    var denied by remember { mutableStateOf(false) }
    fun apply(value: Boolean) {
        on = value
        WatchLink.setEnabled(context, value)
        // A trip already under way goes to the watch right away, not only at the next update.
        if (value) (context.applicationContext as? PublitApplication)?.trips?.activeTrip?.let { TripNotifications.showLive(context, it) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = result.values.all { it }
        denied = !granted
        apply(granted)
    }
    val footer = listOfNotNull(
        L10n.t("Publit on your Wear OS watch gets the trip under way straight from this phone over Bluetooth, without Google services and without a server. Android asks for access to nearby devices; only your paired watch can read the trip, and only while one is under way."),
        if (denied) L10n.t("Allow “Nearby devices” for Publit in Android settings so your watch can connect.") else null,
    ).joinToString("\n\n")
    OptionGroup(L10n.t("Wear OS watch"), footer) {
        SwitchRow(L10n.t("Show trips on my watch"), on) { want ->
            if (want && !WatchLink.hasPermissions(context)) ask.launch(WatchLink.permissions().toTypedArray()) else apply(want)
        }
    }
}
