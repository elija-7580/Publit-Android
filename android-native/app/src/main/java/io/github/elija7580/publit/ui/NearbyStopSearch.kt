// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.GeocodeMatch
import io.github.elija7580.publit.data.StopGroup
import kotlinx.coroutines.launch

/**
 * Departures of any stop, searched right on Nearby (wish #52, Publit#337, iOS `NearbyStopSearch`): a field,
 * the hits right under it, a tap opens that stop's departures. A place that is not a stop opens the stop
 * closest to it. Without location it sits under the button that turns location on; with location it closes the board.
 */
@Composable
fun NearbyStopSearch(vm: NearbyViewModel, modifier: Modifier = Modifier, onOpenStop: (StopGroup) -> Unit) {
    val ink = LocalInk.current
    val hits by vm.stopHits.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }
    var opening by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val view = LocalView.current
    fun open(m: GeocodeMatch) {
        if (opening != null) return
        opening = m.id + m.name
        note = null
        scope.launch {
            val stop = vm.stopFor(m)
            opening = null
            if (stop != null) { focus.clearFocus(); onOpenStop(stop) }
            else L10n.f("No station found near “%@”.", m.name).let { note = it; view.announceForAccessibility(it) }
        }
    }
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Text(L10n.t("Departures at a stop").uppercase(), color = ink.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 16.dp, bottom = 4.dp))
        Surface(shape = RoundedCornerShape(14.dp), color = ink.surface) {
            Column {
                OutlinedTextField(text, { text = it; note = null; vm.searchStops(it) }, singleLine = true,
                    placeholder = { Text(L10n.t("Search stop or place")) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (text.isNotEmpty()) IconButton(onClick = { text = ""; note = null; vm.searchStops("") }) {
                            Icon(Icons.Filled.Close, L10n.t("Remove"))
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    // The keyboard's search key opens the first hit, like tapping it.
                    keyboardActions = KeyboardActions(onSearch = { hits.firstOrNull()?.let(::open) }),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(8.dp))
                if (text.isNotBlank()) hits.forEach { m ->
                    HorizontalDivider(color = ink.hairline, modifier = Modifier.padding(horizontal = 16.dp))
                    Row(Modifier.fillMaxWidth().clickable(enabled = opening == null) { open(m) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (m.isStop) modeIcon("BUS") else Icons.Filled.Place, null, tint = ink.muted)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (m.subtitle.isNotEmpty()) Text(m.subtitle, color = ink.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (opening == m.id + m.name) androidx.compose.material3.CircularProgressIndicator(Modifier.padding(start = 8.dp).width(18.dp), strokeWidth = 2.dp)
                    }
                }
                note?.let { Text(it, color = ink.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) }
            }
        }
    }
}
