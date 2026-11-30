package com.flowstate.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowstate.app.data.FlowStateBackupImporter
import com.flowstate.app.data.FlowStateDatabaseProvider
import com.flowstate.app.data.FlowItemEntity
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.runBlocking
import java.io.File

private val FlowInk = Color(0xFF252B45)
private val FlowBlue = Color(0xFF3D5BA9)
private val FlowCanvas = Color(0xFFF5E6E1)
private val FlowCard = Color(0xFFFFFCFA)

class MainActivity : ComponentActivity() {
    private lateinit var modelStorage: ModelStorage
    private lateinit var localAi: NativeLlama
    private var updateModelStatus: ((String) -> Unit)? = null
    @Volatile private var modelLoaded = false

    private val backupPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        Toast.makeText(this, "Importing your FlowState backup…", Toast.LENGTH_SHORT).show()
        val appContext = applicationContext
        Thread {
            val result = runCatching { runBlocking { FlowStateBackupImporter(appContext).importBackup(uri) } }
            runOnUiThread {
                result.onSuccess {
                    Toast.makeText(this, "Imported ${it.items} items and ${it.classes} classes.", Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(this, it.message ?: "Backup import failed.", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private val modelPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        updateModelStatus?.invoke("Importing Gemma model…")
        Toast.makeText(this, "Importing Gemma model…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val imported = modelStorage.importGguf(uri)
                val loadError = localAi.loadModel(imported.file.absolutePath)
                if (loadError.isEmpty()) {
                    runOnUiThread { updateModelStatus?.invoke("Testing Gemma response…") }
                }
                val verificationError = if (loadError.isEmpty()) {
                    runCatching { verifyModelResponds(); "" }.getOrElse { it.message ?: "Gemma did not pass its response test." }
                } else loadError
                if (verificationError.isEmpty()) {
                    modelStorage.commitImportedModel()
                    modelLoaded = true
                    runOnUiThread {
                        updateModelStatus?.invoke("Gemma 3 1B · Ready offline")
                        Toast.makeText(this, "Gemma loaded and passed its offline response test.", Toast.LENGTH_LONG).show()
                    }
                } else {
                    val restored = modelStorage.rollbackImportedModel()
                    val restoreError = if (restored) {
                        modelStorage.currentModel()?.let { previous ->
                            val previousLoadError = localAi.loadModel(previous.absolutePath)
                            if (previousLoadError.isNotEmpty()) previousLoadError
                            else runCatching { verifyModelResponds(); "" }.getOrElse { it.message ?: "Previous model failed its response test." }
                        } ?: "Previous model file is missing."
                    } else {
                        "No previous model was available to restore."
                    }
                    modelLoaded = restored && restoreError.isEmpty()
                    runOnUiThread {
                        updateModelStatus?.invoke(
                            if (modelLoaded) "Gemma 3 1B · Ready offline"
                            else "AI needs attention: $verificationError"
                        )
                        Toast.makeText(
                            this,
                            if (modelLoaded) "The new model failed its response test. Your previous model was restored."
                            else "Could not activate the model: $verificationError",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (e: Exception) {
                val recoveryError = runCatching {
                    modelStorage.currentModel()?.let { current ->
                        val loadError = localAi.loadModel(current.absolutePath)
                        if (loadError.isNotEmpty()) loadError
                        else { verifyModelResponds(); "" }
                    } ?: "No model file found."
                }.getOrElse { it.message ?: "Model recovery failed." }
                modelLoaded = recoveryError.isEmpty()
                runOnUiThread {
                    updateModelStatus?.invoke(
                        if (modelLoaded) "Gemma 3 1B · Ready offline" else "Model import failed"
                    )
                    Toast.makeText(this, e.message ?: "Model import failed.", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modelStorage = ModelStorage(filesDir, contentResolver)
        localAi = NativeLlama()
        val database = FlowStateDatabaseProvider.get(this)

        setContent {
            FlowStateTheme {
                val items by database.flowStateDao().observeItems().collectAsState(initial = emptyList())
                val classes by database.flowStateDao().observeClasses().collectAsState(initial = emptyList())
                var modelStatus by remember { mutableStateOf("Preparing bundled Gemma model…") }
                updateModelStatus = { status -> modelStatus = status }
                FlowStateRoot(
                    items = items,
                    classes = classes,
                    ai = localAi,
                    dao = database.flowStateDao(),
                    modelStatus = modelStatus,
                    onImportModel = {
                        modelPicker.launch(arrayOf("application/octet-stream", "application/*", "*/*"))
                    },
                    onImportBackup = {
                        backupPicker.launch(arrayOf("application/json", "text/json", "*/*"))
                    }
                )
                LaunchedEffect(Unit) {
                    Thread {
                        val result = runCatching {
                            val bundledModel = modelStorage.installBundledModel(assets)
                            val error = localAi.loadModel(bundledModel.absolutePath)
                            if (error.isNotBlank()) throw IllegalStateException(error)
                            runOnUiThread { modelStatus = "Testing Gemma response…" }
                            verifyModelResponds()
                            bundledModel
                        }
                        runOnUiThread {
                            result.onSuccess {
                                modelLoaded = true
                                modelStatus = "Gemma 3 1B · Ready offline"
                            }.onFailure { error ->
                                modelLoaded = false
                                modelStatus = "AI needs attention: ${error.message ?: "Model loading failed"}"
                            }
                        }
                    }.start()
                }
            }
        }
    }

    /**
     * "Model loaded" is not the same as "model can answer".
     * Run a tiny real inference before the UI advertises the assistant as ready.
     */
    private fun verifyModelResponds() {
        val response = localAi.generate("Say hello in one short sentence.", 48).trim()
        val failurePrefixes = listOf(
            "FlowState AI is not ready",
            "AI timed out",
            "AI generation cancelled",
            "I couldn't generate a response",
            "FlowState could not tokenize",
            "The model could not process this prompt",
            "Could not initialize the text sampler",
            "Could not allocate the generation batch"
        )
        if (response.isBlank() || failurePrefixes.any { response.startsWith(it, ignoreCase = true) }) {
            val detail = response.take(220).ifBlank { "Gemma returned no text." }
            throw IllegalStateException("Gemma inference test failed: $detail")
        }
        // The chat parser intentionally supports plain text as a fallback, so the
        // startup test must not reject a real response merely because its JSON is imperfect.
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) Thread { runCatching { localAi.unload() } }.start()
    }
}

@Composable
private fun FlowStateTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = FlowBlue,
            onPrimary = Color.White,
            secondary = Color(0xFFB65C78),
            background = FlowCanvas,
            surface = FlowCard,
            onSurface = FlowInk
        ),
        content = content
    )
}

private data class FlowDestination(val label: String, val symbol: String)

private val destinations = listOf(
    FlowDestination("Home", "⌂"),
    FlowDestination("School", "✎"),
    FlowDestination("Work", "▣"),
    FlowDestination("DEYC", "✧"),
    FlowDestination("Personal", "♡")
)

@Composable
private fun FlowStateRoot(items: List<FlowItemEntity>, classes: List<com.flowstate.app.data.FlowClassEntity>, ai: NativeLlama, dao: com.flowstate.app.data.FlowStateDao, modelStatus: String, onImportModel: () -> Unit, onImportBackup: () -> Unit) {
    var selected by remember { mutableIntStateOf(0) }
    var showAi by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxSize().background(FlowCanvas)
    ) {
        NavigationRail(
            modifier = Modifier.fillMaxHeight().width(92.dp),
            containerColor = Color(0xFFE8DCD9),
            header = {
                Text(
                    "F",
                    modifier = Modifier.padding(vertical = 22.dp),
                    color = FlowBlue,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black
                )
            }
        ) {
            destinations.forEachIndexed { index, destination ->
                NavigationRailItem(
                    selected = selected == index,
                    onClick = { selected = index },
                    icon = { Text(destination.symbol, fontSize = 23.sp) },
                    label = { Text(destination.label, fontSize = 10.sp) },
                    alwaysShowLabel = true
                )
            }
            Spacer(Modifier.weight(1f))
            NavigationRailItem(
                selected = false,
                onClick = { showAi = true },
                icon = { Text("✦", fontSize = 23.sp) },
                label = { Text("AI", fontSize = 10.sp) },
                alwaysShowLabel = true
            )
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("FlowState", color = FlowBlue, fontSize = 29.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Your space to stay in flow.", color = FlowInk.copy(alpha = .65f), fontSize = 13.sp)
                }
                Surface(shape = RoundedCornerShape(18.dp), color = FlowCard) {
                    Text(
                        java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d")),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        color = FlowInk,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            when (selected) {
                0 -> HomeScreen(items, modelStatus, onImportModel, onImportBackup, onOpenAi = { showAi = true })
                1 -> SectionScreen("School", "Your classes, assignments, study notes and school calendar.", items.filter { it.section.equals("school", true) })
                2 -> SectionScreen("Work", "Keep projects, tasks, meetings and work notes together.", items.filter { it.section.equals("work", true) })
                3 -> SectionScreen("DEYC", "Your Marygrove and Detroit Executive Youth Council space.", items.filter { it.section.equals("deyc", true) })
                else -> SectionScreen("Personal", "Your personal plans, habits, notes and reminders.", items.filter { it.section.equals("personal", true) })
            }
        }
    }

    if (showAi) {
        FlowStateAiChat(
            ai = ai,
            items = items,
            classes = classes,
            dao = dao,
            modelStatus = modelStatus,
            onImportModel = onImportModel,
            onClose = { showAi = false }
        )
    }
}

@Composable
private fun HomeScreen(items: List<FlowItemEntity>, modelStatus: String, onImportModel: () -> Unit, onImportBackup: () -> Unit, onOpenAi: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                color = Color(0xFF3D5BA9)
            ) {
                Column(Modifier.padding(24.dp)) {
                    Text("A little more organized.", color = Color.White.copy(alpha = .8f), fontSize = 14.sp)
                    Text("Make room for what matters.", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onOpenAi, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = FlowBlue)) {
                            Text("Open AI assistant")
                        }
                        OutlinedButton(onClick = onImportModel, enabled = !modelStatus.contains("Preparing", true) && !modelStatus.contains("Loading", true) && !modelStatus.contains("Importing", true) && !modelStatus.contains("Testing", true), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                            Text("Import model")
                        }
                    }
                    TextButton(onClick = onImportBackup, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                        Text("Restore a backup from your existing FlowState app")
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard("Today", items.count { it.dueAtMillis?.let { due -> java.time.Instant.ofEpochMilli(due).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == java.time.LocalDate.now() } == true && !it.completed }.toString(), "Items due", Modifier.weight(1f))
                MetricCard("Upcoming", items.count { it.dueAtMillis != null && it.dueAtMillis >= System.currentTimeMillis() && !it.completed }.toString(), "Coming up", Modifier.weight(1f))
                MetricCard("Notes", items.count { it.type == "note" || it.type == "summary" }.toString(), "Saved notes", Modifier.weight(1f))
            }
        }
        item {
            Text("Your day", color = FlowInk, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = FlowCard) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val upcoming = items.filter { !it.completed }.sortedBy { it.dueAtMillis ?: Long.MAX_VALUE }.take(6)
                    if (upcoming.isEmpty()) {
                        Text("You're all caught up.", color = FlowInk, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text("Your assignments, events and reminders will appear here.", color = FlowInk.copy(alpha = .65f))
                    } else {
                        upcoming.forEach { item ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, color = FlowInk, fontWeight = FontWeight.SemiBold)
                                    Text(item.type.replaceFirstChar { it.uppercase() } + " · " + item.section.replaceFirstChar { it.uppercase() }, color = FlowInk.copy(alpha = .6f), fontSize = 12.sp)
                                }
                                item.dueAtMillis?.let { due ->
                                    Text(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(due)), color = FlowBlue, fontSize = 11.sp)
                                }
                            }
                            HorizontalDivider(color = FlowInk.copy(alpha = .08f))
                        }
                    }
                }
            }
        }
        item {
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = FlowCard) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Offline assistant", fontWeight = FontWeight.Bold, color = FlowInk)
                    Text(modelStatus, color = FlowBlue, fontSize = 13.sp)
                    Text("Gemma chat runs locally. Proposed changes are reviewed before they are saved.", color = FlowInk.copy(alpha = .65f), fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun MetricCard(title: String, value: String, subtitle: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(20.dp), color = FlowCard) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = FlowInk.copy(alpha = .65f), fontSize = 12.sp)
            Text(value, color = FlowBlue, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = FlowInk.copy(alpha = .65f), fontSize = 11.sp)
        }
    }
}

@Composable
private fun SectionScreen(title: String, description: String, items: List<FlowItemEntity>) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(title, color = FlowInk, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(description, color = FlowInk.copy(alpha = .7f))
        Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = FlowCard) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (items.isEmpty()) "Nothing here yet." else "${items.size} saved items", color = FlowInk, fontWeight = FontWeight.SemiBold)
                if (items.isEmpty()) {
                    Text("Your existing information will appear here after you import a FlowState backup.", color = FlowInk.copy(alpha = .65f))
                } else {
                    items.take(30).forEach { item ->
                        Text(item.title, color = FlowInk, fontWeight = FontWeight.SemiBold)
                        Text(item.type.replaceFirstChar { it.uppercase() }, color = FlowInk.copy(alpha = .6f), fontSize = 12.sp)
                        HorizontalDivider(color = FlowInk.copy(alpha = .08f))
                    }
                }
            }
        }
    }
}
