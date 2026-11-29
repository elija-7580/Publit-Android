// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.Fmt
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.PlanTime
import io.github.elija7580.publit.data.TimeMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * When the search is for (PlanView on iOS): Depart / Arrive / Last, then the day and the time to pick,
 * and "Now" to go back to the current time in one tap (Publit#245).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PlanWhen(state: PlanState, vm: PlanViewModel) {
    val ink = LocalInk.current
    val zone = ZoneId.systemDefault()
    val mode = state.mode
    val shown = (state.time ?: Instant.now()).atZone(zone)
    var pickDay by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val modes = listOf(TimeMode.DEPART to "Depart", TimeMode.ARRIVE to "Arrive", TimeMode.LAST to "Last")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = L10n.t("When") }) {
            modes.forEachIndexed { i, (m, key) ->
                SegmentedButton(selected = mode == m, onClick = { vm.setMode(m) }, shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                    icon = {}, label = { Text(L10n.t(key), maxLines = 1) })
            }
        }
        // Wraps instead of squeezing with large text.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WhenKey(Icons.Filled.CalendarToday, dayLabel(shown.toLocalDate(), LocalDate.now(zone)),
                L10n.t("Day")) { pickDay = true }
            // Last connection: only the day counts, the time is the end of its service.
            if (mode != TimeMode.LAST) WhenKey(Icons.Filled.Schedule, Fmt.time(shown.toInstant()),
                L10n.t(if (mode == TimeMode.ARRIVE) "Arrive by" else "Depart at")) { pickTime = true }
            val isNow = state.time == null && mode != TimeMode.ARRIVE
            TextButton(onClick = { if (mode == TimeMode.LAST) vm.setLastConnection(null) else vm.setTime(null, false) }, enabled = !isNow) {
                Icon(Icons.Filled.Update, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                Text(L10n.t("Now"), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        if (mode == TimeMode.LAST) Text(L10n.t("The latest you can leave and still get there tonight."), color = ink.muted, fontSize = 13.sp)
    }
    if (pickDay) {
        // The Material date picker counts days as UTC midnight.
        val ds = rememberDatePickerState(initialSelectedDateMillis = shown.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { pickDay = false },
            confirmButton = { TextButton(onClick = {
                ds.selectedDateMillis?.let { ms ->
                    val day = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                    when (mode) {
                        TimeMode.LAST -> vm.setLastConnection(if (day == LocalDate.now(zone)) null else PlanTime.lastDay(day, zone))
                        else -> vm.setTime(PlanTime.at(day, shown.toLocalTime(), zone), mode == TimeMode.ARRIVE)
                    }
                }
                pickDay = false
            }) { Text(L10n.t("OK")) } },
            dismissButton = { TextButton(onClick = { pickDay = false }) { Text(L10n.t("Cancel")) } }) {
            DatePicker(ds)
        }
    }
    if (pickTime) {
        val tp = rememberTimePickerState(shown.hour, shown.minute, is24Hour = Fmt.timePattern.startsWith("H"))
        AlertDialog(onDismissRequest = { pickTime = false },
            confirmButton = { TextButton(onClick = {
                val t = PlanTime.pickedTime(shown.toLocalDate(), LocalTime.of(tp.hour, tp.minute), zone = zone)
                vm.setTime(t, mode == TimeMode.ARRIVE); pickTime = false
            }) { Text(L10n.t("OK")) } },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text(L10n.t("Cancel")) } },
            text = { TimePicker(tp) })
    }
}

/** "Today", otherwise the short date in the app's language ("Mon, 1 Dec"). */
internal fun dayLabel(day: LocalDate, today: LocalDate): String =
    if (day == today) L10n.t("Today")
    else DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(L10n.locale).format(day)

@Composable
private fun WhenKey(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, label: String, onClick: () -> Unit) {
    val ink = LocalInk.current
    Surface(onClick = onClick, shape = RoundedCornerShape(10.dp), color = ink.fill,
        modifier = Modifier.semantics { contentDescription = "$label, $text" }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = ink.muted); Spacer(Modifier.width(6.dp))
            Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
        }
    }
}
