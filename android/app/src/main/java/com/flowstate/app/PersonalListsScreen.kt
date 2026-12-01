package com.flowstate.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.flowstate.app.data.FlowItemEntity
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

@Composable
fun PersonalListsScreen(items: List<FlowItemEntity>, onSave: (FlowItemEntity) -> Unit, onUpdate: (FlowItemEntity) -> Unit, onDelete: (String) -> Unit) {
    var showCreate by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newType by remember { mutableStateOf("list") }
    val lists = items.filter { it.type == "list" || it.type == "project" }.sortedByDescending { it.updatedAtMillis }
    val openTasks = items.count { !it.completed && it.type !in setOf("list", "project") }
    val doneTasks = items.count { it.completed && it.type !in setOf("list", "project") }

    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp)) {
        item {
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("PERSONAL", color = FlowBlue, style = MaterialTheme.typography.labelMedium)
                    Text("Lists & Projects", style = MaterialTheme.typography.headlineMedium)
                    Text("Keep plans, checklists, and bigger goals organized in one place.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(onClick = {}, label = { Text("$openTasks open tasks") })
                        AssistChip(onClick = {}, label = { Text("$doneTasks completed") })
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { newType = "list"; newTitle = ""; showCreate = true }, modifier = Modifier.weight(1f)) { Text("＋ New list") }
                OutlinedButton(onClick = { newType = "project"; newTitle = ""; showCreate = true }, modifier = Modifier.weight(1f)) { Text("＋ New project") }
            }
        }
        if (lists.isEmpty()) {
            item {
                Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("☷", style = MaterialTheme.typography.headlineLarge, color = FlowBlue)
                        Text("Your space is ready", style = MaterialTheme.typography.titleMedium)
                        Text("Create a checklist for everyday tasks or a project to track a bigger goal.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        items(lists, key = { it.id }) { entity ->
            val raw = remember(entity.legacyJson) { runCatching { JSONObject(entity.legacyJson) }.getOrElse { JSONObject() } }
            val entries = remember(entity.legacyJson) {
                val array = raw.optJSONArray("entries") ?: JSONArray()
                (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { JSONObject(it.toString()) } }
            }
            var entryText by remember(entity.id) { mutableStateOf("") }
            val completed = entries.count { it.optBoolean("done") }
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (entity.type == "project") "💼" else "☷", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text(entity.title, style = MaterialTheme.typography.titleMedium)
                            Text(if (entity.type == "project") "PROJECT" else "PERSONAL LIST", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("$completed/" + entries.size, style = MaterialTheme.typography.labelMedium, color = FlowBlue)
                        TextButton(onClick = { onDelete(entity.id) }) { Text("Trash") }
                    }
                    if (entries.isNotEmpty()) {
                        LinearProgressIndicator(progress = { completed.toFloat() / entries.size }, modifier = Modifier.fillMaxWidth())
                    }
                    entries.forEachIndexed { index, entry ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = entry.optBoolean("done"), onCheckedChange = { checked ->
                                val updatedEntries = JSONArray()
                                entries.forEachIndexed { i, old ->
                                    val copy = JSONObject(old.toString())
                                    if (i == index) copy.put("done", checked)
                                    updatedEntries.put(copy)
                                }
                                onUpdate(entity.copy(legacyJson = JSONObject(entity.legacyJson).put("entries", updatedEntries).toString(), updatedAtMillis = System.currentTimeMillis()))
                            })
                            Text(entry.optString("text"), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (entry.optBoolean("done")) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                            IconButton(onClick = {
                                val updatedEntries = JSONArray()
                                entries.forEachIndexed { i, old -> if (i != index) updatedEntries.put(JSONObject(old.toString())) }
                                onUpdate(entity.copy(legacyJson = JSONObject(entity.legacyJson).put("entries", updatedEntries).toString(), updatedAtMillis = System.currentTimeMillis()))
                            }) { Text("×") }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = entryText, onValueChange = { entryText = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text(if (entity.type == "project") "Add milestone" else "Add item") })
                        Button(onClick = {
                            if (entryText.isNotBlank()) {
                                val updatedEntries = JSONArray()
                                entries.forEach { updatedEntries.put(JSONObject(it.toString())) }
                                updatedEntries.put(JSONObject().put("id", UUID.randomUUID().toString()).put("text", entryText.trim()).put("done", false))
                                onUpdate(entity.copy(legacyJson = JSONObject(entity.legacyJson).put("entries", updatedEntries).toString(), updatedAtMillis = System.currentTimeMillis()))
                                entryText = ""
                            }
                        }, enabled = entryText.isNotBlank()) { Text("Add") }
                    }
                }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text(if (newType == "project") "New project" else "New personal list") },
            text = { OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (newTitle.isNotBlank()) {
                        val now = System.currentTimeMillis()
                        val raw = JSONObject().put("source", "personal_lists").put("entries", JSONArray()).put("description", "")
                        onSave(FlowItemEntity(id = UUID.randomUUID().toString(), title = newTitle.trim(), type = newType, section = "personal", dueAtMillis = null, completed = false, createdAtMillis = now, updatedAtMillis = now, legacyJson = raw.toString()))
                        showCreate = false
                        newTitle = ""
                    }
                }, enabled = newTitle.isNotBlank()) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }
}
