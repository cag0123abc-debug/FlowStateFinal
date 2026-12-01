package com.flowstate.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun SmartRemindersDialog(
    enabled: Boolean,
    initialLeadHours: Int,
    initialMorningBriefing: Boolean,
    onSave: (Boolean, Int, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var remindersEnabled by remember(enabled) { mutableStateOf(enabled) }
    var leadHours by remember(initialLeadHours) { mutableStateOf(initialLeadHours.coerceIn(1, 48)) }
    var morningBriefing by remember(initialMorningBriefing) { mutableStateOf(initialMorningBriefing) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Smart reminders") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Deadline notifications")
                        Text("Upcoming and overdue assignments and events", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = remindersEnabled, onCheckedChange = { remindersEnabled = it })
                }
                HorizontalDivider()
                Text("Remind me before an item is due", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(1, 6, 12, 24, 48).forEach { hours ->
                        FilterChip(
                            selected = leadHours == hours,
                            onClick = { leadHours = hours },
                            label = { Text(if (hours == 1) "1h" else if (hours == 24) "1d" else if (hours == 48) "2d" else "${hours}h") }
                        )
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Morning briefing")
                        Text("A daily summary of today's deadlines and overdue work", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = morningBriefing, onCheckedChange = { morningBriefing = it })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(remindersEnabled, leadHours, morningBriefing) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
