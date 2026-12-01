package com.flowstate.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowstate.app.data.FlowStateBackupImporter
import com.flowstate.app.data.FlowStateDatabaseProvider
import com.flowstate.app.data.FlowItemEntity
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.runBlocking
import java.io.File

@get:Composable private val FlowInk: Color get() = LocalAppPalette.current.ink
@get:Composable private val FlowBlue: Color get() = LocalAppPalette.current.primary
@get:Composable private val FlowCanvas: Color get() = LocalAppPalette.current.canvas
@get:Composable private val FlowCard: Color get() = LocalAppPalette.current.card

class MainActivity : ComponentActivity() {
    private lateinit var modelStorage: ModelStorage
    private lateinit var localAi: NativeLlama
    private lateinit var uiSettings: UiSettings
    private lateinit var cloudAi: CloudAi
    private lateinit var activeEngine: AiEngine
    private var updateModelStatus: ((String) -> Unit)? = null
    private var updateDiagnostics: ((String) -> Unit)? = null
    @Volatile private var modelLoaded = false

    private fun postStatus(text: String) {
        runOnUiThread { updateModelStatus?.invoke(text) }
    }

    private fun postDiagnostics() {
        val text = runCatching { activeEngine.diagnostics() }.getOrDefault("Diagnostics unavailable.")
        runOnUiThread { updateDiagnostics?.invoke(text) }
    }

    private fun selectEngine() {
        activeEngine = if (AiSettings.isCloud(this)) cloudAi else localAi
    }

    /** Runs on a background thread; skips the 800 MB model copy in cloud mode. */
    private fun activateActiveEngine() {
        val engine = activeEngine
        Thread {
            val result = runCatching {
                val path = if (engine is NativeLlama) {
                    modelStorage.installBundledModel(assets).absolutePath
                } else {
                    ""
                }
                val activation = engine.activate(path) { postStatus(it) }
                if (!activation.ok) throw IllegalStateException(activation.error)
            }
            result.onSuccess {
                modelLoaded = true
                postStatus("${engine.label} · Ready offline")
            }.onFailure { error ->
                modelLoaded = false
                postStatus("AI needs attention: ${error.message ?: "AI could not start"}")
            }
            postDiagnostics()
        }.start()
    }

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
                val activation = localAi.activate(imported.file.absolutePath) { postStatus(it) }
                if (activation.ok) {
                    modelStorage.commitImportedModel()
                    modelLoaded = true
                    runOnUiThread {
                        updateModelStatus?.invoke("${localAi.label} · Ready offline")
                        Toast.makeText(this, "Gemma loaded and passed its offline inference test.", Toast.LENGTH_LONG).show()
                    }
                    postDiagnostics()
                } else {
                    val restored = modelStorage.rollbackImportedModel()
                    val restore = if (restored) {
                        modelStorage.currentModel()?.let { previous ->
                            localAi.activate(previous.absolutePath) { postStatus(it) }
                        } ?: EngineActivation(false, "Previous model file is missing.")
                    } else {
                        EngineActivation(false, "No previous model was available to restore.")
                    }
                    modelLoaded = restore.ok
                    runOnUiThread {
                        updateModelStatus?.invoke(
                            if (modelLoaded) "${localAi.label} · Ready offline"
                            else "AI needs attention: ${activation.error}"
                        )
                        Toast.makeText(
                            this,
                            if (modelLoaded) "The new model failed its inference test. Your previous model was restored."
                            else "Could not activate the model: ${activation.error}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    postDiagnostics()
                }
            } catch (e: Exception) {
                val recovery = runCatching {
                    modelStorage.currentModel()?.let { current ->
                        localAi.activate(current.absolutePath) { postStatus(it) }
                    } ?: EngineActivation(false, "No model file found.")
                }.getOrElse { EngineActivation(false, it.message ?: "Model recovery failed.") }
                modelLoaded = recovery.ok
                runOnUiThread {
                    updateModelStatus?.invoke(
                        if (modelLoaded) "${localAi.label} · Ready offline"
                        else "Model import failed: ${recovery.error}"
                    )
                    Toast.makeText(this, e.message ?: "Model import failed.", Toast.LENGTH_LONG).show()
                }
                postDiagnostics()
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modelStorage = ModelStorage(filesDir, contentResolver)
        localAi = NativeLlama()
        cloudAi = CloudAi(this)
        uiSettings = UiSettings(this)
        selectEngine()
        val database = FlowStateDatabaseProvider.get(this)

        setContent {
            val uiPrefs by uiSettings.state.collectAsState()
            val palette = paletteFor(uiPrefs)
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalAppPalette provides palette,
                LocalUiPrefs provides uiPrefs,
                LocalDensity provides Density(density.density, uiPrefs.fontScale)
            ) {
            FlowStateTheme {
                val items by database.flowStateDao().observeItems().collectAsState(initial = emptyList())
                val classes by database.flowStateDao().observeClasses().collectAsState(initial = emptyList())
                var modelStatus by remember { mutableStateOf("Preparing ${activeEngine.label}…") }
                var diagnostics by remember { mutableStateOf("Waiting for engine diagnostics…") }
                var showSettings by remember { mutableStateOf(false) }
                var showUiSettings by remember { mutableStateOf(false) }
                updateModelStatus = { status -> modelStatus = status }
                updateDiagnostics = { text -> diagnostics = text }
                FlowStateRoot(
                    items = items,
                    classes = classes,
                    ai = activeEngine,
                    dao = database.flowStateDao(),
                    modelStatus = modelStatus,
                    diagnostics = diagnostics,
                    onImportModel = {
                        modelPicker.launch(arrayOf("application/octet-stream", "application/*", "*/*"))
                    },
                    onImportBackup = {
                        backupPicker.launch(arrayOf("application/json", "text/json", "*/*"))
                    },
                    onOpenSettings = { showSettings = true },
                    onOpenUiSettings = { showUiSettings = true },
                    onResetStyle = { uiSettings.reset() }
                )
                LaunchedEffect(Unit) { activateActiveEngine() }
                if (showSettings) {
                    AiSettingsDialog(
                        context = this@MainActivity,
                        onDismiss = { showSettings = false },
                        onApplied = {
                            selectEngine()
                            modelStatus = "Preparing ${activeEngine.label}…"
                            activateActiveEngine()
                        }
                    )
                }
                if (showUiSettings) {
                    UiSettingsDialog(
                        prefs = uiPrefs,
                        settings = uiSettings,
                        onDismiss = { showUiSettings = false }
                    )
                }
            }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) Thread { runCatching { localAi.unload() } }.start()
    }
}

@Composable
private fun FlowStateTheme(content: @Composable () -> Unit) {
    val palette = LocalAppPalette.current
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = palette.primary,
            onPrimary = if (palette.dark) Color.Black else Color.White,
            secondary = palette.primary,
            background = palette.canvas,
            surface = palette.card,
            onSurface = palette.ink
        ),
        content = content
    )
}

private data class FlowDestination(val key: String, val label: String, val symbol: String)

private val destinations = listOf(
    FlowDestination("home", "Home", "⌂"),
    FlowDestination("school", "School", "✎"),
    FlowDestination("work", "Work", "▣"),
    FlowDestination("deyc", "DEYC", "✧"),
    FlowDestination("personal", "Personal", "♡")
)

@Composable
private fun FlowStateRoot(items: List<FlowItemEntity>, classes: List<com.flowstate.app.data.FlowClassEntity>, ai: AiEngine, dao: com.flowstate.app.data.FlowStateDao, modelStatus: String, diagnostics: String, onImportModel: () -> Unit, onImportBackup: () -> Unit, onOpenSettings: () -> Unit, onOpenUiSettings: () -> Unit, onResetStyle: () -> Unit) {
    val prefs = LocalUiPrefs.current
    val palette = LocalAppPalette.current
    val visible = destinations.filter { it.key !in prefs.hiddenSections }
        .sortedBy { prefs.sectionOrder.indexOf(it.key) }
    var selected by remember(prefs.sectionOrder, prefs.hiddenSections, prefs.defaultTab) {
        val initial = UiPrefs.DEFAULT_ORDER.getOrNull(prefs.defaultTab) ?: "home"
        mutableIntStateOf(visible.indexOfFirst { it.key == initial }.coerceAtLeast(0))
    }
    var showAi by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier.fillMaxSize().background(
            sectionCanvas(prefs, palette, visible.getOrNull(selected)?.key ?: "home")
        )
    ) {
        ImmersiveBackground(prefs.animatedBackground)
        Row(modifier = Modifier.fillMaxSize()) {
        NavigationRail(
            modifier = Modifier.fillMaxHeight().width(92.dp),
            containerColor = palette.rail,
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
            visible.forEachIndexed { index, destination ->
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
                onClick = onOpenUiSettings,
                icon = { Text("⚙", fontSize = 21.sp) },
                label = { Text("Settings", fontSize = 10.sp) },
                alwaysShowLabel = true
            )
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
            Crossfade(targetState = visible.getOrNull(selected)?.key ?: "home", label = "section") { key ->
                when (key) {
                    "home" -> HomeScreen(items, modelStatus, diagnostics, onImportModel, onImportBackup, onOpenAi = { showAi = true }, onOpenSettings = onOpenSettings, onResetStyle = onResetStyle)
                    "school" -> SectionScreen("School", "Your classes, assignments, study notes and school calendar.", items.filter { it.section.equals("school", true) })
                    "work" -> SectionScreen("Work", "Keep projects, tasks, meetings and work notes together.", items.filter { it.section.equals("work", true) })
                    "deyc" -> SectionScreen("DEYC", "Your Marygrove and Detroit Executive Youth Council space.", items.filter { it.section.equals("deyc", true) })
                    else -> SectionScreen("Personal", "Your personal plans, habits, notes and reminders.", items.filter { it.section.equals("personal", true) })
                }
            }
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
            diagnostics = diagnostics,
            onImportModel = onImportModel,
            onOpenSettings = onOpenSettings,
            onClose = { showAi = false }
        )
    }
}

@Composable
private fun HomeScreen(items: List<FlowItemEntity>, modelStatus: String, diagnostics: String, onImportModel: () -> Unit, onImportBackup: () -> Unit, onOpenAi: () -> Unit, onOpenSettings: () -> Unit, onResetStyle: () -> Unit) {
    val cloudMode = modelStatus.contains("Cloud AI", ignoreCase = true)
    val uiPrefs = LocalUiPrefs.current
    val uiPalette = LocalAppPalette.current
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(sectionCanvas(uiPrefs, uiPalette, "home")),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item {
            EnterCard(0) {
            Surface(
                modifier = Modifier.fillMaxWidth().floatEffect(),
                shape = RoundedCornerShape(26.dp),
                color = Color(0xFF3D5BA9)
            ) {
                Column(Modifier.padding(24.dp)) {
                    Text("A little more organized.", color = Color.White.copy(alpha = .8f), fontSize = 14.sp)
                    Text("Make room for what matters.", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onOpenAi, modifier = Modifier.pressable(), colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = FlowBlue)) {
                            Text("Open AI assistant")
                        }
                        if (!cloudMode) {
                            OutlinedButton(onClick = onImportModel, modifier = Modifier.pressable(), enabled = !modelStatus.contains("Preparing", true) && !modelStatus.contains("Loading", true) && !modelStatus.contains("Warming", true) && !modelStatus.contains("Importing", true) && !modelStatus.contains("Testing", true), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                                Text("Import model")
                            }
                        }
                        OutlinedButton(onClick = onOpenSettings, modifier = Modifier.pressable(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                            Text("AI settings")
                        }
                        OutlinedButton(onClick = onResetStyle, modifier = Modifier.pressable(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                            Text("Reset style")
                        }
                    }
                    TextButton(onClick = onImportBackup, modifier = Modifier.pressable(), colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                        Text("Restore a backup from your existing FlowState app")
                    }
                }
            }
            }
        }
        item {
            EnterCard(1) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard("Today", items.count { it.dueAtMillis?.let { due -> java.time.Instant.ofEpochMilli(due).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == java.time.LocalDate.now() } == true && !it.completed }.toString(), "Items due", Modifier.weight(1f))
                MetricCard("Upcoming", items.count { it.dueAtMillis != null && it.dueAtMillis >= System.currentTimeMillis() && !it.completed }.toString(), "Coming up", Modifier.weight(1f))
                MetricCard("Notes", items.count { it.type == "note" || it.type == "summary" }.toString(), "Saved notes", Modifier.weight(1f))
            }
            }
        }
        item {
            EnterCard(2) {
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
        }
        item {
            EnterCard(3) {
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = FlowCard) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Offline assistant", fontWeight = FontWeight.Bold, color = FlowInk)
                    Text(modelStatus, color = FlowBlue, fontSize = 13.sp)
                    Text(
                        if (cloudMode) "Cloud AI sends your task snapshot to your configured provider. Proposed changes are reviewed before they are saved."
                        else "Gemma chat runs locally. Proposed changes are reviewed before they are saved.",
                        color = FlowInk.copy(alpha = .65f),
                        fontSize = 13.sp
                    )
                    Text(
                        diagnostics.take(600).ifBlank { "No native diagnostics yet." },
                        color = FlowInk.copy(alpha = .55f),
                        fontSize = 10.sp
                    )
                }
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
    val uiPrefs = LocalUiPrefs.current
    val uiPalette = LocalAppPalette.current
    Column(
        modifier = Modifier.fillMaxSize().background(sectionCanvas(uiPrefs, uiPalette, title.lowercase())),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(title, color = FlowInk, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(description, color = FlowInk.copy(alpha = .7f))
        EnterCard(0) {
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
}
