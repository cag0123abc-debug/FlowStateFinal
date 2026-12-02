package com.flowstate.app

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.flowstate.app.data.FlowStateDao
import kotlinx.coroutines.launch

@Composable
fun GoogleSyncDialog(
    context: Context,
    dao: FlowStateDao,
    onDismiss: () -> Unit
) {
    val existing = remember { GoogleSyncSettings.read(context) }
    var endpoint by remember { mutableStateOf(existing.endpoint) }
    var token by remember { mutableStateOf(existing.token) }
    var calendar by remember { mutableStateOf(existing.calendar) }
    var enabled by remember { mutableStateOf(existing.enabled) }
    var status by remember { mutableStateOf(if (existing.configured) "Saved connection found on this device." else "Connect your existing Apps Script relay.") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val client = remember { GoogleCalendarSyncClient(context, dao) }

    fun save() {
        GoogleSyncSettings.save(context, endpoint, token, calendar, enabled)
        GoogleSyncScheduler.update(context)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Google Calendar") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Connects through your FlowState Apps Script relay. Once the updated relay is deployed, FlowState can pull Google Calendar events and push your FlowState items. Automatic sync runs about every 15 minutes when enabled.")
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Apps Script /exec URL") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Sync token") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = calendar,
                    onValueChange = { calendar = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Calendar name or ID") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                    Text("Enable automatic two-way sync", modifier = Modifier.padding(top = 12.dp))
                }
                Text(status)
                if (busy) CircularProgressIndicator()
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy && endpoint.startsWith("https://") && token.isNotBlank(),
                        onClick = {
                            save()
                            busy = true
                            scope.launch {
                                status = try {
                                    "Connected to: " + client.test()
                                } catch (error: Exception) {
                                    "Connection test failed: ${error.message}"
                                }
                                busy = false
                            }
                        }
                    ) { Text("Test") }
                    Button(
                        enabled = !busy && endpoint.startsWith("https://") && token.isNotBlank(),
                        onClick = {
                            save()
                            busy = true
                            scope.launch {
                                status = try {
                                    val r = client.pull()
                                    "Pulled from Google: ${r.added} added, ${r.updated} updated, ${r.conflicts} conflicts."
                                } catch (error: Exception) {
                                    "Pull failed: ${error.message}"
                                }
                                busy = false
                            }
                        }
                    ) { Text("Pull from Google") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy && endpoint.startsWith("https://") && token.isNotBlank(),
                        onClick = {
                            save()
                            busy = true
                            scope.launch {
                                status = try {
                                    val r = client.pushAll()
                                    "Pushed ${r.sent} items to Google Calendar."
                                } catch (error: Exception) {
                                    "Push failed: ${error.message}"
                                }
                                busy = false
                            }
                        }
                    ) { Text("Push all") }
                    TextButton(onClick = { save(); status = "Settings saved. Automatic sync is scheduled when enabled." }) {
                        Text("Save")
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
