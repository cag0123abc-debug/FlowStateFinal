package com.flowstate.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flowstate.app.data.FlowItemEntity
import org.json.JSONObject
import java.text.DecimalFormat
import java.util.UUID

internal data class GradeRecord(
    val id: String,
    val classId: String,
    val className: String,
    val title: String,
    val category: String,
    val earned: Double,
    val possible: Double,
    val notes: String,
    val recordedAt: Long
) {
    val percentage: Double get() = if (possible > 0.0) earned / possible * 100.0 else 0.0

    fun toEntity(): FlowItemEntity {
        val metadata = JSONObject()
            .put("classId", classId)
            .put("className", className)
            .put("category", category)
            .put("earnedPoints", earned)
            .put("possiblePoints", possible)
            .put("notes", notes)
            .put("recordedAt", recordedAt)
            .put("source", "grade_tracker")
        return FlowItemEntity(
            id = id,
            title = title,
            type = "grade",
            section = "school",
            dueAtMillis = null,
            completed = true,
            createdAtMillis = recordedAt,
            updatedAtMillis = recordedAt,
            legacyJson = metadata.toString()
        )
    }

    companion object {
        fun from(item: FlowItemEntity): GradeRecord? = runCatching {
            if (!item.type.equals("grade", true)) return null
            val json = JSONObject(item.legacyJson)
            val possible = json.optDouble("possiblePoints", Double.NaN)
            val earned = json.optDouble("earnedPoints", Double.NaN)
            if (!possible.isFinite() || possible <= 0.0 || !earned.isFinite() || earned < 0.0) return null
            GradeRecord(
                id = item.id,
                classId = json.optString("classId"),
                className = json.optString("className", "General").ifBlank { "General" },
                title = item.title,
                category = json.optString("category", "Other").ifBlank { "Other" },
                earned = earned,
                possible = possible,
                notes = json.optString("notes"),
                recordedAt = json.optLong("recordedAt", item.createdAtMillis ?: item.updatedAtMillis)
            )
        }.getOrNull()
    }
}

internal data class GradeAverage(val earned: Double, val possible: Double) {
    val percentage: Double get() = if (possible > 0.0) earned / possible * 100.0 else 0.0
}

internal fun calculateGradeAverage(records: List<GradeRecord>): GradeAverage =
    GradeAverage(records.sumOf { it.earned }, records.sumOf { it.possible })

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GradeTrackerDialog(
    classes: List<com.flowstate.app.data.FlowClassEntity>,
    items: List<FlowItemEntity>,
    onDismiss: () -> Unit,
    onSave: (GradeRecord) -> Unit,
    onDelete: (String) -> Unit
) {
    val records = remember(items) { items.mapNotNull(GradeRecord::from).sortedByDescending { it.recordedAt } }
    var selectedClassId by remember(classes) { mutableStateOf(classes.firstOrNull()?.id ?: "") }
    var classMenu by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Assignment") }
    var earned by remember { mutableStateOf("") }
    var possible by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var showForm by remember { mutableStateOf(false) }
    var editingRecord by remember { mutableStateOf<GradeRecord?>(null) }
    var validation by remember { mutableStateOf<String?>(null) }
    val selectedClass = classes.firstOrNull { it.id == selectedClassId }
    val numberFormat = remember { DecimalFormat("0.##") }
    val classProgress = remember(items, classes) {
        classes.map { clazz ->
            val related = items.filter { item ->
                val json = runCatching { JSONObject(item.legacyJson) }.getOrNull()
                json?.optString("classId") == clazz.id && !item.type.equals("grade", true)
            }
            val assignments = related.filter { it.type.equals("assignment", true) || it.type.equals("homework", true) || it.type.equals("task", true) }
            val completed = assignments.count { it.completed }
            val tests = related.count { it.type.equals("test", true) || it.type.equals("exam", true) }
            val gradeAverage = calculateGradeAverage(records.filter { it.classId == clazz.id })
            Triple(clazz, assignments.size to completed, tests to gradeAverage)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Academic progress", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 620.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Track scores, assignment completion, tests and progress by class. Grade averages use actual points; no category weights are assumed.", style = MaterialTheme.typography.bodySmall)
                val totalAssignments = classProgress.sumOf { it.second.first }
                val completedAssignments = classProgress.sumOf { it.second.second }
                val totalTests = classProgress.sumOf { it.third.first }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("OVERALL SCHOOL SNAPSHOT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("$completedAssignments / $totalAssignments assignments complete", fontWeight = FontWeight.SemiBold)
                            Text("$totalTests tests", color = FlowBlue, fontWeight = FontWeight.SemiBold)
                        }
                        LinearProgressIndicator(
                            progress = { if (totalAssignments == 0) 0f else completedAssignments.toFloat() / totalAssignments },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Text("CLASS PROGRESS", color = FlowBlue, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                classProgress.forEach { (clazz, assignmentCounts, testAndAverage) ->
                    val (assignmentCount, completedCount) = assignmentCounts
                    val (tests, average) = testAndAverage
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(clazz.name, fontWeight = FontWeight.SemiBold)
                                Text(if (average.possible > 0) "${numberFormat.format(average.percentage)}%" else "No grades yet", color = FlowBlue, fontWeight = FontWeight.Bold)
                            }
                            Text("$completedCount of $assignmentCount assignments complete · $tests tests", style = MaterialTheme.typography.bodySmall)
                            LinearProgressIndicator(
                                progress = { if (assignmentCount == 0) 0f else completedCount.toFloat() / assignmentCount },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                val grouped = records.groupBy { it.classId.ifBlank { "__general__" } }
                val displayGroups = (classes.map { it.id to it.name } + listOf("__general__" to "General / independent"))
                    .distinctBy { it.first }
                    .filter { grouped[it.first].orEmpty().isNotEmpty() }
                if (displayGroups.isEmpty()) {
                    Text("No grades recorded yet. Add your first score to start tracking.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    displayGroups.forEach { (id, name) ->
                        val groupRecords = grouped[id].orEmpty()
                        val average = calculateGradeAverage(groupRecords)
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(name, fontWeight = FontWeight.SemiBold)
                                    Text("${numberFormat.format(average.percentage)}%", fontWeight = FontWeight.Bold, color = FlowBlue)
                                }
                                Text("${numberFormat.format(average.earned)} / ${numberFormat.format(average.possible)} points · ${groupRecords.size} records", style = MaterialTheme.typography.bodySmall)
                                groupRecords.forEach { record ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(Modifier.weight(1f)) {
                                            Text(record.title, style = MaterialTheme.typography.bodyMedium)
                                            Text("${record.category} · ${numberFormat.format(record.earned)}/${numberFormat.format(record.possible)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Row {
                                            TextButton(onClick = {
                                                editingRecord = record
                                                selectedClassId = record.classId
                                                title = record.title
                                                category = record.category
                                                earned = record.earned.toString()
                                                possible = record.possible.toString()
                                                notes = record.notes
                                                validation = null
                                                showForm = true
                                            }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Edit") }
                                            TextButton(onClick = { onDelete(record.id) }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Delete") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Grade history", fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = {
                        if (showForm) {
                            showForm = false
                            editingRecord = null
                        } else {
                            editingRecord = null
                            title = ""; category = "Assignment"; earned = ""; possible = ""; notes = ""
                            validation = null
                            showForm = true
                        }
                    }) { Text(if (showForm) "Close form" else "＋ Add grade") }
                }
                if (showForm) {
                    ExposedDropdownMenuBox(expanded = classMenu, onExpandedChange = { classMenu = it }) {
                        OutlinedTextField(
                            value = selectedClass?.name ?: if (selectedClassId.isBlank()) "General / independent" else "Choose class",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Class") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = classMenu) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = classMenu, onDismissRequest = { classMenu = false }) {
                            DropdownMenuItem(text = { Text("General / independent") }, onClick = { selectedClassId = ""; classMenu = false })
                            classes.forEach { clazz ->
                                DropdownMenuItem(text = { Text(clazz.name) }, onClick = { selectedClassId = clazz.id; classMenu = false })
                            }
                        }
                    }
                    OutlinedTextField(title, { title = it }, label = { Text("Assessment name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(category, { category = it }, label = { Text("Category (test, quiz, homework…)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(earned, { earned = it }, label = { Text("Points earned") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(possible, { possible = it }, label = { Text("Points possible") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    OutlinedTextField(notes, { notes = it }, label = { Text("Notes (optional)") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    validation?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Button(
                        onClick = {
                            val e = earned.toDoubleOrNull()
                            val p = possible.toDoubleOrNull()
                            validation = when {
                                title.isBlank() -> "Enter an assessment name."
                                e == null || !e.isFinite() || e < 0 -> "Points earned must be zero or greater."
                                p == null || !p.isFinite() || p <= 0 -> "Points possible must be greater than zero."
                                else -> null
                            }
                            if (validation == null) {
                                onSave(
                                    GradeRecord(
                                        id = editingRecord?.id ?: UUID.randomUUID().toString(),
                                        classId = selectedClassId,
                                        className = selectedClass?.name ?: "General",
                                        title = title.trim(),
                                        category = category.trim().ifBlank { "Other" },
                                        earned = e!!,
                                        possible = p!!,
                                        notes = notes.trim(),
                                        recordedAt = System.currentTimeMillis()
                                    )
                                )
                                title = ""; category = "Assignment"; earned = ""; possible = ""; notes = ""; showForm = false; editingRecord = null
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (editingRecord == null) "Save grade" else "Save changes") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
