package com.flowstate.app

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.flowstate.app.data.FlowClassEntity
import com.flowstate.app.data.FlowItemEntity
import com.flowstate.app.data.FlowMetadataEntity
import com.flowstate.app.data.FlowStateDao
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

private data class ScheduleTemplate(
    val id: String,
    val title: String,
    val section: String,
    val frequency: String,
    val interval: Int,
    val weekdays: List<Int>
)

private val templateWeekdays = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

private fun decodeScheduleTemplates(raw: String?): List<ScheduleTemplate> = runCatching {
    val array = JSONArray(raw ?: "[]")
    (0 until array.length()).mapNotNull { index ->
        val value = array.optJSONObject(index) ?: return@mapNotNull null
        val days = value.optJSONArray("weekdays")?.let { list ->
            (0 until list.length()).mapNotNull { list.optInt(it, -1).takeIf { day -> day in 0..6 } }
        }.orEmpty()
        val frequency = value.optString("frequency", "weekly").takeIf { it in setOf("daily", "weekly", "monthly", "yearly") } ?: "weekly"
        ScheduleTemplate(
            id = value.optString("id").ifBlank { UUID.randomUUID().toString() },
            title = value.optString("title").ifBlank { "Schedule" },
            section = value.optString("section").ifBlank { "personal" },
            frequency = frequency,
            interval = value.optInt("interval", 1).coerceIn(1, 52),
            weekdays = days
        )
    }
}.getOrDefault(emptyList())

private fun encodeScheduleTemplates(templates: List<ScheduleTemplate>): String {
    val array = JSONArray()
    templates.forEach { template ->
        array.put(
            JSONObject()
                .put("id", template.id)
                .put("title", template.title)
                .put("section", template.section)
                .put("frequency", template.frequency)
                .put("interval", template.interval)
                .put("weekdays", JSONArray(template.weekdays))
        )
    }
    return array.toString()
}

@Composable
internal fun ScheduleTemplatesDialog(
    dao: FlowStateDao,
    classes: List<FlowClassEntity>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var templates by remember { mutableStateOf(emptyList<ScheduleTemplate>()) }
    var title by remember { mutableStateOf("") }
    var section by remember { mutableStateOf("school") }
    var frequency by remember { mutableStateOf("weekly") }
    var interval by remember { mutableStateOf("1") }
    var weekdays by remember { mutableStateOf(setOf(1, 2, 3, 4, 5)) }
    var selectedClass by remember(classes) { mutableStateOf(classes.firstOrNull()?.name.orEmpty()) }

    LaunchedEffect(dao) {
        templates = decodeScheduleTemplates(dao.getMetadata("schedule_templates")?.value)
    }

    fun persist(next: List<ScheduleTemplate>) {
        templates = next
        scope.launch {
            dao.putMetadata(FlowMetadataEntity("schedule_templates", encodeScheduleTemplates(next)))
        }
    }

    fun applyTemplate(template: ScheduleTemplate) {
        val today = LocalDate.now()
        android.app.DatePickerDialog(
            context,
            { _, year, month, day ->
                val date = LocalDate.of(year, month + 1, day)
                val start = date.atTime(9, 0)
                val now = System.currentTimeMillis()
                val repeat = JSONObject()
                    .put("freq", template.frequency)
                    .put("interval", template.interval)
                if (template.weekdays.isNotEmpty()) repeat.put("byWeekday", JSONArray(template.weekdays.sorted()))
                val metadata = JSONObject()
                    .put("source", "schedule_template")
                    .put("due", start.toString())
                    .put("repeat", repeat)
                    .put("templateId", template.id)
                    .put("className", selectedClass)
                val item = FlowItemEntity(
                    id = UUID.randomUUID().toString(),
                    title = template.title,
                    type = "event",
                    section = template.section,
                    dueAtMillis = start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                    completed = false,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                    legacyJson = metadata.toString()
                )
                scope.launch {
                    runCatching { dao.upsertItem(item) }
                        .onSuccess { Toast.makeText(context, "Recurring schedule added to your calendar.", Toast.LENGTH_LONG).show() }
                        .onFailure { Toast.makeText(context, "Could not add this schedule.", Toast.LENGTH_LONG).show() }
                }
            },
            today.year,
            today.monthValue - 1,
            today.dayOfMonth
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Schedule templates") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text("Save routines once, then add them to your calendar with a new start date.")
                if (templates.isEmpty()) Text("No templates saved yet. Create your first reusable schedule below.")
                templates.forEach { template ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(template.title, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        Text(
                            "${template.frequency.replaceFirstChar { it.uppercase() }} · every ${template.interval} · ${template.section}",
                            color = FlowInk.copy(alpha = .65f),
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                        )
                        Row {
                            TextButton(onClick = { applyTemplate(template) }) { Text("Add to calendar") }
                            TextButton(onClick = { persist(templates.filterNot { it.id == template.id }) }) { Text("Delete") }
                        }
                    }
                    HorizontalDivider()
                }
                Text("NEW TEMPLATE", color = FlowBlue, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Event or routine name") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("school", "work", "deyc", "personal").forEach { key ->
                        FilterChip(selected = section == key, onClick = { section = key }, label = { Text(key.uppercase()) })
                    }
                }
                Text("Repeat pattern", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("daily", "weekly", "monthly", "yearly").forEach { value ->
                        FilterChip(
                            selected = frequency == value,
                            onClick = { frequency = value },
                            label = { Text(value.replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
                OutlinedTextField(
                    value = interval,
                    onValueChange = { interval = it.filter(Char::isDigit).take(2) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Every how many periods?") },
                    supportingText = { Text("For example, 2 means every 2 weeks when Weekly is selected.") },
                    singleLine = true
                )
                if (frequency == "weekly" || frequency == "monthly") {
                    Text("Days of the week", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        templateWeekdays.forEachIndexed { index, day ->
                            FilterChip(
                                selected = index in weekdays,
                                onClick = { weekdays = if (index in weekdays) weekdays - index else weekdays + index },
                                label = { Text(day, style = androidx.compose.material3.MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
                if (classes.isNotEmpty()) {
                    Text("Class association: ${selectedClass.ifBlank { "None" }}", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        classes.take(4).forEach { clazz ->
                            FilterChip(selected = selectedClass == clazz.name, onClick = { selectedClass = clazz.name }, label = { Text(clazz.name) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && (interval.toIntOrNull() ?: 0) in 1..52 &&
                    (frequency !in setOf("weekly", "monthly") || weekdays.isNotEmpty()),
                onClick = {
                    val template = ScheduleTemplate(
                        id = UUID.randomUUID().toString(),
                        title = title.trim(),
                        section = section,
                        frequency = frequency,
                        interval = interval.toIntOrNull() ?: 1,
                        weekdays = if (frequency == "weekly" || frequency == "monthly") weekdays.sorted() else emptyList()
                    )
                    persist(templates + template)
                    title = ""
                    Toast.makeText(context, "Template saved.", Toast.LENGTH_SHORT).show()
                }
            ) { Text("Save template") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
