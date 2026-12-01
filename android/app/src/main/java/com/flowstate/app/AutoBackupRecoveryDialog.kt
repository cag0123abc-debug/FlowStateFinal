package com.flowstate.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date

private data class AutoBackupPreview(
    val file: File,
    val itemCount: Int,
    val classCount: Int,
    val templateCount: Int
)

private fun inspectAutoBackup(file: File): AutoBackupPreview? = runCatching {
    val root = JSONObject(file.readText(Charsets.UTF_8))
    AutoBackupPreview(
        file = file,
        itemCount = root.optJSONArray("items")?.length() ?: 0,
        classCount = root.optJSONArray("classes")?.length() ?: 0,
        templateCount = root.optJSONArray("scheduleTemplates")?.length() ?: 0
    )
}.getOrNull()

@Composable
internal fun AutoBackupRecoveryDialog(
    backupDirectory: File,
    onDismiss: () -> Unit,
    onRestore: (File) -> Unit
) {
    val backups = remember(backupDirectory) {
        backupDirectory.listFiles { file -> file.isFile && file.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?.mapNotNull(::inspectAutoBackup)
            .orEmpty()
    }
    var selected by remember { mutableStateOf<AutoBackupPreview?>(null) }

    if (selected != null) {
        val preview = selected!!
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Restore backup preview", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(preview.file.lastModified())))
                    Text("${preview.itemCount} saved items · ${preview.classCount} classes · ${preview.templateCount} schedule templates")
                    Text("Restore is additive: matching records are updated and other current records are preserved. Nothing is automatically deleted.")
                    Text("This restore changes local FlowState data. You can export a manual backup first from Settings.", color = FlowInk.copy(alpha = .68f))
                }
            },
            confirmButton = {
                TextButton(onClick = { onRestore(preview.file); selected = null; onDismiss() }) { Text("Restore this backup") }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Cancel") } }
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Automatic backups", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("FlowState keeps the 10 most recent daily backups privately on this device.")
                    if (backups.isEmpty()) {
                        Text("No automatic backups have been created yet.", color = FlowInk.copy(alpha = .65f))
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            items(backups, key = { it.file.name }) { backup ->
                                Card(
                                    modifier = Modifier.fillMaxWidth().clickable { selected = backup },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = FlowCanvas)
                                ) {
                                    Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(backup.file.lastModified())), fontWeight = FontWeight.SemiBold)
                                        Text("${backup.itemCount} items · ${backup.classCount} classes · ${backup.templateCount} templates", color = FlowInk.copy(alpha = .7f), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                                        Text("Tap to preview restore", color = FlowBlue, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
        )
    }
}
