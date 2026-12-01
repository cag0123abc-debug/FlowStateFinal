package com.flowstate.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowstate.app.data.FlowClassEntity
import com.flowstate.app.data.FlowItemEntity
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.UUID

@Composable
fun FocusTimerDialog(
    classes: List<FlowClassEntity>,
    items: List<FlowItemEntity>,
    onDismiss: () -> Unit,
    onSaveSession: (classId: String, className: String, durationSeconds: Int, startedAt: Long, endedAt: Long) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("flowstate_focus_timer", android.content.Context.MODE_PRIVATE) }
    val restored = remember { runCatching { JSONObject(prefs.getString("active", "{}") ?: "{}") }.getOrDefault(JSONObject()) }
    val restoredEnd = restored.optLong("endAt", 0L)
    val restoredRunning = restored.optBoolean("running", false) && restoredEnd > 0L
    var selectedClass by remember(classes) {
        mutableStateOf(classes.firstOrNull { it.id == restored.optString("classId") } ?: classes.firstOrNull())
    }
    var durationMinutes by remember { mutableIntStateOf(restored.optInt("durationMinutes", 25).coerceIn(5, 180)) }
    var remainingMillis by remember {
        mutableLongStateOf(
            if (restoredRunning) (restoredEnd - System.currentTimeMillis()).coerceAtLeast(0L)
            else restored.optLong("remainingMillis", durationMinutes * 60_000L).coerceIn(0L, durationMinutes * 60_000L)
        )
    }
    var endAtMillis by remember { mutableLongStateOf(restoredEnd) }
    var running by remember { mutableStateOf(restoredRunning) }
    var classMenuExpanded by remember { mutableStateOf(false) }
    var customMinutes by remember { mutableStateOf(durationMinutes.toString()) }
    var sessionSaved by remember { mutableStateOf(false) }

    val totalMillis = durationMinutes * 60_000L
    val elapsedMillis = (totalMillis - remainingMillis).coerceAtLeast(0L)
    val sessions = items.filter { it.type.equals("focus_session", true) }
    val totalTrackedSeconds = sessions.sumOf { runCatching { JSONObject(it.legacyJson).optInt("durationSeconds", 0) }.getOrDefault(0) }
    val trackedMinutes = totalTrackedSeconds / 60
    val trackedCount = sessions.size

    fun persist(runningNow: Boolean, remaining: Long, endAt: Long) {
        val state = JSONObject()
            .put("running", runningNow)
            .put("remainingMillis", remaining.coerceAtLeast(0L))
            .put("endAt", endAt)
            .put("durationMinutes", durationMinutes)
            .put("classId", selectedClass?.id.orEmpty())
        prefs.edit().putString("active", state.toString()).apply()
    }

    fun clearPersisted() {
        prefs.edit().remove("active").apply()
    }

    fun saveSession(actualMillis: Long) {
        if (sessionSaved || actualMillis < 30_000L) return
        sessionSaved = true
        val ended = System.currentTimeMillis()
        val seconds = (actualMillis / 1000L).toInt().coerceAtLeast(1)
        onSaveSession(
            selectedClass?.id.orEmpty(),
            selectedClass?.name ?: "Independent study",
            seconds,
            ended - actualMillis,
            ended
        )
        clearPersisted()
    }

    LaunchedEffect(running, endAtMillis) {
        while (running) {
            val left = (endAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingMillis = left
            if (left == 0L) {
                running = false
                persist(false, 0L, 0L)
                saveSession(totalMillis)
                break
            }
            delay(250L)
        }
    }

    val recentByClass = sessions.groupBy {
        runCatching { JSONObject(it.legacyJson).optString("className", "Independent study") }
            .getOrDefault("Independent study")
    }.entries.sortedByDescending { entry ->
        entry.value.sumOf { runCatching { JSONObject(it.legacyJson).optInt("durationSeconds", 0) }.getOrDefault(0) }
    }.take(3)

    AlertDialog(
        onDismissRequest = { if (!running) onDismiss() },
        title = { Text("Focus timer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Choose a class, set a session, and keep your attention on one thing.", fontSize = 12.sp)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Study area", fontSize = 12.sp)
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable(enabled = !running) { classMenuExpanded = true },
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            selectedClass?.name ?: "Independent study",
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            fontSize = 14.sp
                        )
                    }
                    DropdownMenu(expanded = classMenuExpanded, onDismissRequest = { classMenuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("Independent study") },
                            onClick = { selectedClass = null; classMenuExpanded = false }
                        )
                        classes.forEach { flowClass ->
                            DropdownMenuItem(
                                text = { Text(flowClass.name) },
                                onClick = { selectedClass = flowClass; classMenuExpanded = false }
                            )
                        }
                    }
                }
                Text("Session length", fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(25, 45, 60).forEach { minutes ->
                        OutlinedButton(
                            enabled = !running && elapsedMillis == 0L,
                            onClick = {
                                durationMinutes = minutes
                                remainingMillis = minutes * 60_000L
                                persist(false, remainingMillis, 0L)
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("${minutes}m", fontSize = 12.sp) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customMinutes,
                        onValueChange = { value -> customMinutes = value.filter(Char::isDigit).take(3) },
                        modifier = Modifier.weight(1f),
                        label = { Text("Custom minutes") },
                        singleLine = true,
                        enabled = !running && elapsedMillis == 0L,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedButton(
                        enabled = !running && elapsedMillis == 0L && customMinutes.toIntOrNull() in 5..180,
                        onClick = {
                            durationMinutes = customMinutes.toInt()
                            remainingMillis = durationMinutes * 60_000L
                            persist(false, remainingMillis, 0L)
                        }
                    ) { Text("Set") }
                }
                Text("Custom sessions can be 5–180 minutes.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "%02d:%02d".format(remainingMillis / 60_000L, (remainingMillis / 1000L) % 60L),
                            fontSize = 38.sp
                        )
                        LinearProgressIndicator(
                            progress = { if (totalMillis <= 0L) 0f else (elapsedMillis.toFloat() / totalMillis).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(if (running) "Stay in flow · timer running" else if (elapsedMillis > 0L) "Paused · pick up where you left off" else "Ready when you are", fontSize = 11.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        enabled = remainingMillis > 0L,
                        onClick = {
                            if (running) {
                                val left = (endAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                                remainingMillis = left
                                running = false
                                endAtMillis = 0L
                                persist(false, left, 0L)
                            } else {
                                endAtMillis = System.currentTimeMillis() + remainingMillis
                                running = true
                                persist(true, remainingMillis, endAtMillis)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (running) "Pause" else if (elapsedMillis > 0L) "Resume" else "Start focus") }
                    OutlinedButton(
                        enabled = !running && elapsedMillis > 0L,
                        onClick = {
                            saveSession(elapsedMillis)
                            onDismiss()
                        }
                    ) { Text("Finish") }
                    TextButton(
                        enabled = !running && elapsedMillis > 0L,
                        onClick = {
                            remainingMillis = totalMillis
                            endAtMillis = 0L
                            sessionSaved = false
                            clearPersisted()
                        }
                    ) { Text("Reset") }
                }
                Spacer(Modifier.height(2.dp))
                Text("Your focus history", fontSize = 12.sp)
                Text("$trackedCount sessions · $trackedMinutes minutes tracked", fontSize = 11.sp)
                recentByClass.forEach { entry ->
                    Text("${entry.key} · ${entry.value.sumOf { runCatching { JSONObject(it.legacyJson).optInt("durationSeconds", 0) }.getOrDefault(0) } / 60} min", fontSize = 10.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !running, onClick = onDismiss) { Text("Close") }
        }
    )
}
