package com.flowstate.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.flowstate.app.data.FlowClassEntity
import com.flowstate.app.data.FlowItemEntity
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

private data class ContextAddAction(val label: String, val type: String, val emoji: String)

private fun actionsForSection(section: String): List<ContextAddAction> = when (section.lowercase()) {
    "school" -> listOf(
        ContextAddAction("Homework / Assignment", "assignment", "✅"),
        ContextAddAction("Test / Exam", "test", "📝"),
        ContextAddAction("Class Note", "note", "📒"),
        ContextAddAction("Class Summary", "summary", "📚"),
        ContextAddAction("Calendar Event", "event", "📅"),
        ContextAddAction("Grade", "grade", "🎓"),
        ContextAddAction("Import Recording / Transcript", "recording_import", "🎙️")
    )
    "work" -> listOf(
        ContextAddAction("Work Task", "task", "☑️"),
        ContextAddAction("Project / Meeting", "project", "💼"),
        ContextAddAction("Meeting Notes", "note", "📝"),
        ContextAddAction("Meeting Summary", "summary", "📚"),
        ContextAddAction("Calendar Event", "event", "📅"),
        ContextAddAction("Import Recording / Transcript", "recording_import", "🎙️"),
        ContextAddAction("Personal Work List", "list", "📁")
    )
    "deyc" -> listOf(
        ContextAddAction("DEYC Event", "event", "📅"),
        ContextAddAction("Meeting Notes", "note", "📝"),
        ContextAddAction("Import Meeting Summary", "summary_import", "📥"),
        ContextAddAction("Project / Meeting", "project", "💼"),
        ContextAddAction("DEYC Task", "task", "☑️"),
        ContextAddAction("Quick Summary", "summary", "⚡"),
        ContextAddAction("Import Voice Recording", "recording_import", "🎙️")
    )
    "personal" -> listOf(
        ContextAddAction("Personal Task", "task", "☑️"),
        ContextAddAction("Personal Event", "event", "📅"),
        ContextAddAction("Personal Note", "note", "📝"),
        ContextAddAction("Habit", "habit", "🌱"),
        ContextAddAction("Personal List", "list", "📁"),
        ContextAddAction("Quick Capture", "summary", "⚡")
    )
    else -> listOf(
        ContextAddAction("Calendar Event", "event", "📅"),
        ContextAddAction("Note", "note", "📝"),
        ContextAddAction("Task", "task", "✅"),
        ContextAddAction("Summary", "summary", "📚"),
        ContextAddAction("Project / Meeting", "project", "💼"),
        ContextAddAction("Voice Recording Import", "recording_import", "🎙️"),
        ContextAddAction("Add to List", "list", "📁"),
        ContextAddAction("Quick Summary", "summary", "⚡")
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextualAddDialog(
    section: String,
    classes: List<FlowClassEntity>,
    initialDateMillis: Long? = null,
    onDismiss: () -> Unit,
    onImportRecording: () -> Unit = {},
    onSave: (FlowItemEntity) -> Unit
) {
    val actions = remember(section) { actionsForSection(section) }
    var chosen by remember { mutableStateOf<ContextAddAction?>(null) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var selectedClassId by remember { mutableStateOf("") }
    var selectedClassName by remember { mutableStateOf("") }
    var classMenu by remember { mutableStateOf(false) }
    var dueAt by remember { mutableStateOf(initialDateMillis) }
    var repeatFrequency by remember { mutableStateOf("none") }
    var repeatInterval by remember { mutableStateOf("1") }
    var repeatDays by remember { mutableStateOf(setOf<Int>()) }
    var monthlyPosition by remember { mutableIntStateOf(1) }
    var repeatUntil by remember { mutableStateOf("") }
    var repeatError by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = dueAt)

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp).heightIn(max = 760.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (chosen == null) "Add to FlowState" else chosen!!.label, style = MaterialTheme.typography.headlineSmall)
                if (chosen == null) {
                    actions.forEach { action ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (action.type == "recording_import" || action.type == "summary_import") {
                                    onImportRecording()
                                    onDismiss()
                                } else {
                                    chosen = action
                                    title = ""
                                body = ""
                                if (action.type == "event" && dueAt == null) dueAt = System.currentTimeMillis()
                                }
                            },
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(13.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, FlowBlue.copy(alpha = .75f))
                        ) {
                            Text("${action.emoji}  Add ${action.label}", modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp))
                        }
                    }
                    TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
                } else {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (section.equals("school", true)) {
                        Box {
                            OutlinedButton(onClick = { classMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (selectedClassName.isBlank()) "Choose class (optional)" else selectedClassName)
                            }
                            DropdownMenu(expanded = classMenu, onDismissRequest = { classMenu = false }) {
                                DropdownMenuItem(text = { Text("No class") }, onClick = { selectedClassId = ""; selectedClassName = ""; classMenu = false })
                                classes.forEach { flowClass ->
                                    DropdownMenuItem(text = { Text(flowClass.name) }, onClick = { selectedClassId = flowClass.id; selectedClassName = flowClass.name; classMenu = false })
                                }
                            }
                        }
                    }
                    if (chosen?.type in setOf("event", "assignment", "test", "task", "project")) {
                        OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                            val label = dueAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString() } ?: "Choose date (optional)"
                            Text("📅  $label")
                        }
                    }
                    if (chosen?.type == "event") {
                        Text("Repeat", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("none" to "Never", "daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly", "yearly" to "Yearly").forEach { (value, label) ->
                                FilterChip(selected = repeatFrequency == value, onClick = { repeatFrequency = value }, label = { Text(label) })
                            }
                        }
                        if (repeatFrequency != "none") {
                            OutlinedTextField(value = repeatInterval, onValueChange = { value -> if (value.length <= 3 && value.all(Char::isDigit)) repeatInterval = value }, label = { Text("Repeat every (interval)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            if (repeatFrequency == "weekly") {
                                Text("Repeat on", style = MaterialTheme.typography.labelMedium)
                                val days = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    days.forEachIndexed { index, day -> FilterChip(selected = index in repeatDays, onClick = { repeatDays = if (index in repeatDays) repeatDays - index else repeatDays + index }, label = { Text(day) }) }
                                }
                            }
                            if (repeatFrequency == "monthly") {
                                Text("Monthly pattern", style = MaterialTheme.typography.labelMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(1, 2, 3, 4, -1).forEach { pos -> FilterChip(selected = monthlyPosition == pos, onClick = { monthlyPosition = pos }, label = { Text(if (pos == -1) "Last" else listOf("1st", "2nd", "3rd", "4th")[pos - 1]) }) }
                                }
                                Text("Uses the event weekday (for example, second Friday).", style = MaterialTheme.typography.bodySmall)
                            }
                            OutlinedTextField(value = repeatUntil, onValueChange = { repeatUntil = it.take(10); repeatError = null }, label = { Text("End date (YYYY-MM-DD, optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            repeatError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Notes / details (optional)") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { chosen = null }, modifier = Modifier.weight(1f)) { Text("Back") }
                        Button(
                            onClick = {
                                val action = chosen ?: return@Button
                                if (title.isNotBlank()) {
                                    val now = System.currentTimeMillis()
                                    val actualSection = if (section == "home") "personal" else section
                                    val metadata = JSONObject()
                                        .put("body", body)
                                        .put("classId", selectedClassId)
                                        .put("className", selectedClassName)
                                        .put("source", "contextual_add")
                                        .put("actionLabel", action.label)
                                    if (action.type == "event" && repeatFrequency != "none") {
                                        val interval = repeatInterval.toIntOrNull()
                                        val until = repeatUntil.trim()
                                        if (interval == null || interval !in 1..365) { repeatError = "Repeat interval must be between 1 and 365."; return@Button }
                                        if (until.isNotBlank() && runCatching { LocalDate.parse(until) }.isFailure) { repeatError = "End date must use YYYY-MM-DD."; return@Button }
                                        repeatError = null
                                        val repeat = JSONObject().put("freq", repeatFrequency).put("interval", interval)
                                        if (dueAt != null) metadata.put("due", dueAt)
                                        if (repeatFrequency == "weekly") {
                                            val defaultDay = dueAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).dayOfWeek.value % 7 }
                                            val days = repeatDays.ifEmpty { defaultDay?.let { setOf(it) }.orEmpty() }
                                            repeat.put("byWeekday", org.json.JSONArray(days.sorted()))
                                        }
                                        if (repeatFrequency == "monthly") {
                                            val day = dueAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).dayOfWeek.value % 7 }
                                            if (day != null) repeat.put("byWeekday", org.json.JSONArray(listOf(day)))
                                            repeat.put("setPos", monthlyPosition)
                                        }
                                        if (until.isNotBlank()) repeat.put("until", until)
                                        metadata.put("repeat", repeat)
                                    }
                                    val entity = FlowItemEntity(
                                        id = UUID.randomUUID().toString(),
                                        title = title.trim(),
                                        type = action.type,
                                        section = actualSection,
                                        dueAtMillis = dueAt,
                                        completed = false,
                                        createdAtMillis = now,
                                        updatedAtMillis = now,
                                        legacyJson = metadata.toString()
                                    )
                                    onSave(entity)
                                }
                            },
                            enabled = title.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) { Text("Save") }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dueAt = datePickerState.selectedDateMillis
                    showDatePicker = false
                }) { Text("Set date") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } }
        ) { DatePicker(state = datePickerState) }
    }
}
