package com.flowstate.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowstate.app.data.FlowItemEntity
import com.flowstate.app.data.FlowClassEntity
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/**
 * Native port of the original FlowState search: title, note body and transcript.
 * Search is read-only; opening a result displays its saved content without
 * changing the Room record or bypassing the AI review-and-approve flow.
 */
@Composable
fun SearchDialog(
    items: List<FlowItemEntity>,
    classes: List<FlowClassEntity>,
    onDismiss: () -> Unit,
    onOpenBookmark: (String) -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<FlowItemEntity?>(null) }
    val bookmarkItems = remember(context) {
        val preferences = context.getSharedPreferences("flowstate_web_browser", android.content.Context.MODE_PRIVATE)
        runCatching {
            val saved = JSONArray(preferences.getString("bookmarks", "[]"))
            (0 until saved.length()).mapNotNull { index ->
                val value = saved.optJSONObject(index) ?: return@mapNotNull null
                val url = value.optString("url")
                if (!url.startsWith("https://") && !url.startsWith("http://")) return@mapNotNull null
                val title = value.optString("title").ifBlank { android.net.Uri.parse(url).host ?: url }
                val metadata = JSONObject().put("body", url).put("source", "browser_bookmark")
                FlowItemEntity(
                    id = "search-bookmark-$index",
                    title = title,
                    type = "bookmark",
                    section = "web",
                    dueAtMillis = null,
                    completed = false,
                    createdAtMillis = null,
                    updatedAtMillis = 0L,
                    legacyJson = metadata.toString()
                )
            }
        }.getOrDefault(emptyList())
    }
    val classItems = remember(classes) {
        classes.map { clazz ->
            val raw = runCatching { JSONObject(clazz.legacyJson) }.getOrElse { JSONObject() }
            val pages = raw.optJSONArray("bookmarks")
            val pageNames = pages?.let { array ->
                (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("label")?.takeIf { label -> label.isNotBlank() } }
            }.orEmpty()
            FlowItemEntity(
                id = "search-class-${clazz.id}",
                title = clazz.name,
                type = "class_book",
                section = "school",
                dueAtMillis = null,
                completed = false,
                createdAtMillis = null,
                updatedAtMillis = 0L,
                legacyJson = JSONObject()
                    .put("classId", clazz.id)
                    .put("body", "Class book pages: " + pageNames.joinToString(", "))
                    .put("bookmarks", pageNames.joinToString(" "))
                    .toString()
            )
        }
    }
    val searchCorpus = remember(items, classItems, bookmarkItems) { items + classItems + bookmarkItems }
    val results = remember(searchCorpus, query) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) emptyList() else searchCorpus.filter { item ->
            val extra = runCatching { JSONObject(item.legacyJson) }.getOrNull()
            val searchable = listOf(
                item.title,
                item.type,
                item.section,
                extra?.optString("body").orEmpty(),
                extra?.optString("transcript").orEmpty(),
                extra?.optString("bookmarks").orEmpty(),
                extra?.optString("className").orEmpty(),
                extra?.toString().orEmpty()
            ).joinToString(" ").lowercase()
            searchable.contains(needle)
        }.take(30)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search FlowState", color = FlowInk, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Search titles, notes and transcripts") },
                    placeholder = { Text("Type to search…") }
                )
                if (query.isBlank()) {
                    Text("Search assignments, events, notes, transcripts, projects, class books, bookmarks and saved page labels.", color = FlowInk.copy(alpha = .65f), fontSize = 13.sp)
                } else if (results.isEmpty()) {
                    Text("No matches found.", color = FlowInk.copy(alpha = .65f), fontSize = 13.sp)
                } else {
                    Text("${results.size} result${if (results.size == 1) "" else "s"}", color = FlowInk.copy(alpha = .6f), fontSize = 11.sp)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(results, key = { it.id }) { item ->
                            Surface(
                                modifier = Modifier.fillMaxWidth().clickable { selected = item },
                                color = FlowCanvas,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(item.title, color = FlowInk, fontWeight = FontWeight.SemiBold)
                                    Row {
                                        Text(item.type.replaceFirstChar { it.uppercase() }, color = FlowBlue, fontSize = 11.sp)
                                        Text(" · ${item.section.replaceFirstChar { it.uppercase() }}", color = FlowInk.copy(alpha = .6f), fontSize = 11.sp)
                                    }
                                    item.dueAtMillis?.let {
                                        Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)), color = FlowInk.copy(alpha = .6f), fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        containerColor = Color(0xFFFFFCFA)
    )

    selected?.let { item ->
        val json = remember(item) { runCatching { JSONObject(item.legacyJson) }.getOrNull() }
        val body = json?.optString("body").orEmpty().ifBlank { json?.optString("transcript").orEmpty() }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(item.title, color = FlowInk, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${item.type.replaceFirstChar { it.uppercase() }} · ${item.section.replaceFirstChar { it.uppercase() }}", color = FlowBlue, fontSize = 12.sp)
                    if (body.isBlank()) {
                        Text(if (item.type == "class_book") "Class book" else "No saved text for this item.", color = FlowInk.copy(alpha = .65f))
                    } else {
                        Text(body, color = FlowInk)
                    }
                }
            },
            confirmButton = {
                Row {
                    if (item.type == "bookmark") {
                        TextButton(onClick = { onOpenBookmark(body); selected = null }) { Text("Open bookmark") }
                    }
                    TextButton(onClick = { selected = null }) { Text("Back to results") }
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Close search") } },
            containerColor = Color(0xFFFFFCFA)
        )
    }
}
