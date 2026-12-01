package com.flowstate.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import java.util.UUID

@Composable
fun NotesEditorDialog(
    notes: List<FlowItemEntity>,
    trashed: List<FlowItemEntity>,
    classes: List<FlowClassEntity>,
    onDismiss: () -> Unit,
    onSave: (FlowItemEntity) -> Unit,
    onDelete: (String) -> Unit,
    onRestore: (String) -> Unit,
    onPermanentlyDelete: (String) -> Unit
) {
    var editing by remember { mutableStateOf<FlowItemEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }

    if (creating || editing != null) {
        NoteEditSheet(
            original = editing,
            classes = classes,
            onCancel = { creating = false; editing = null },
            onSave = { item -> onSave(item); creating = false; editing = null }
        )
        return
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().fillMaxHeight(.88f)) {
            Column(Modifier.fillMaxSize().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Notes & summaries", style = MaterialTheme.typography.headlineSmall)
                        Text("${notes.size} saved", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showTrash = !showTrash }) { Text(if (showTrash) "Back to notes" else "Trash (${trashed.size})") }
                        TextButton(onClick = onDismiss) { Text("Close") }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (!showTrash) Button(onClick = { creating = true }, modifier = Modifier.fillMaxWidth()) { Text("＋  New note") }
                Spacer(Modifier.height(12.dp))
                if (showTrash) {
                    Text("Deleted items stay here until you permanently remove them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (trashed.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text("Trash is empty.") }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                            items(trashed, key = { it.id }) { item ->
                                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(item.title.ifBlank { "Untitled" }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                        TextButton(onClick = { onRestore(item.id) }) { Text("Restore") }
                                        TextButton(onClick = { onPermanentlyDelete(item.id) }) { Text("Delete forever") }
                                    }
                                }
                            }
                        }
                    }
                } else if (notes.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("Your notes and class summaries will appear here.")
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                        items(notes, key = { it.id }) { note ->
                            val metadata = remember(note.legacyJson) { runCatching { JSONObject(note.legacyJson) }.getOrDefault(JSONObject()) }
                            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().clickable { editing = note }) {
                                Column(Modifier.padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(note.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                        Text(if (note.type.equals("summary", true)) "Summary" else "Note", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    val className = metadata.optString("className")
                                    if (className.isNotBlank()) Text(className, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(metadata.optString("body").ifBlank { "No note text yet." }, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = { onDelete(note.id) }) { Text("Delete") }
                                        TextButton(onClick = { editing = note }) { Text("Edit") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteEditSheet(
    original: FlowItemEntity?,
    classes: List<FlowClassEntity>,
    onCancel: () -> Unit,
    onSave: (FlowItemEntity) -> Unit
) {
    val initial = remember(original?.id) { runCatching { JSONObject(original?.legacyJson ?: "{}") }.getOrDefault(JSONObject()) }
    var title by remember(original?.id) { mutableStateOf(original?.title.orEmpty()) }
    var body by remember(original?.id) { mutableStateOf(initial.optString("body")) }
    var kind by remember(original?.id) { mutableStateOf(if (original?.type.equals("summary", true)) "summary" else "note") }
    var classId by remember(original?.id) { mutableStateOf(initial.optString("classId")) }
    var className by remember(original?.id) { mutableStateOf(initial.optString("className")) }
    var expanded by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()

    Dialog(onDismissRequest = onCancel) {
        Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().fillMaxHeight(.9f)) {
            Column(Modifier.fillMaxSize().padding(20.dp)) {
                Text(if (original == null) "Create note" else "Edit note", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = kind == "note", onClick = { kind = "note" }, label = { Text("Note") })
                    FilterChip(selected = kind == "summary", onClick = { kind = "summary" }, label = { Text("Summary") })
                }
                Box {
                    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (className.isBlank()) "No class selected" else className)
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        DropdownMenuItem(text = { Text("No class") }, onClick = { classId = ""; className = ""; expanded = false })
                        classes.forEach { flowClass ->
                            DropdownMenuItem(text = { Text(flowClass.name) }, onClick = { classId = flowClass.id; className = flowClass.name; expanded = false })
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Write your notes…") }, modifier = Modifier.weight(1f).fillMaxWidth(), minLines = 8)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
                    Button(onClick = {
                        val metadata = JSONObject(initial.toString())
                            .put("body", body)
                            .put("classId", classId)
                            .put("className", className)
                            .put("source", initial.optString("source").ifBlank { "notes_editor" })
                            .put("updatedAt", now)
                        val item = FlowItemEntity(
                            id = original?.id ?: UUID.randomUUID().toString(),
                            title = title.trim(),
                            type = kind,
                            section = if (classId.isNotBlank()) "school" else original?.section ?: "personal",
                            dueAtMillis = original?.dueAtMillis,
                            completed = original?.completed ?: false,
                            createdAtMillis = original?.createdAtMillis ?: now,
                            updatedAtMillis = now,
                            legacyJson = metadata.toString()
                        )
                        if (item.title.isNotBlank()) onSave(item)
                    }, enabled = title.isNotBlank(), modifier = Modifier.weight(1f)) { Text("Save note") }
                }
            }
        }
    }
}
