package com.flowstate.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.flowstate.app.data.FlowClassEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAddAssignmentDialog(
    classes: List<FlowClassEntity>,
    onDismiss: () -> Unit,
    onSave: (classId: String, className: String, title: String, details: String, dueAtMillis: Long?) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var details by remember { mutableStateOf("") }
    var selectedClass by remember(classes) { mutableStateOf(classes.firstOrNull()) }
    var classMenuExpanded by remember { mutableStateOf(false) }
    var datePickerOpen by remember { mutableStateOf(false) }
    var dueDate by remember { mutableStateOf<LocalDate?>(null) }
    val zone = remember { ZoneId.systemDefault() }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    )
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d, yyyy") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick add assignment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Assignment name") },
                    placeholder = { Text("e.g. Chapter 4 questions") },
                    singleLine = true
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Class")
                    Button(
                        onClick = { classMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(selectedClass?.name ?: "General school assignment")
                    }
                    DropdownMenu(
                        expanded = classMenuExpanded,
                        onDismissRequest = { classMenuExpanded = false }
                    ) {
                        if (classes.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text("General school assignment") },
                                onClick = { selectedClass = null; classMenuExpanded = false }
                            )
                        } else {
                            classes.forEach { flowClass ->
                                DropdownMenuItem(
                                    text = { Text(flowClass.name) },
                                    onClick = { selectedClass = flowClass; classMenuExpanded = false }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("No class / General") },
                                onClick = { selectedClass = null; classMenuExpanded = false }
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Due date")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { datePickerOpen = true }) {
                            Text(dueDate?.format(dateFormatter) ?: "Choose date")
                        }
                        if (dueDate != null) {
                            TextButton(onClick = { dueDate = null }) { Text("Clear") }
                        }
                    }
                    Text("Leave blank if this assignment has no deadline.")
                }
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Instructions / notes (optional)") },
                    minLines = 2,
                    maxLines = 4
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanTitle = title.trim()
                    if (cleanTitle.isNotEmpty()) {
                        val dueAt = dueDate?.atTime(LocalTime.of(9, 0))?.atZone(zone)?.toInstant()?.toEpochMilli()
                        onSave(
                            selectedClass?.id.orEmpty(),
                            selectedClass?.name ?: "General",
                            cleanTitle,
                            details.trim(),
                            dueAt
                        )
                    }
                },
                enabled = title.isNotBlank()
            ) { Text("Add assignment") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (datePickerOpen) {
        DatePickerDialog(
            onDismissRequest = { datePickerOpen = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        dueDate = datePickerState.selectedDateMillis?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                        datePickerOpen = false
                    }
                ) { Text("Set date") }
            },
            dismissButton = { TextButton(onClick = { datePickerOpen = false }) { Text("Cancel") } }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}
