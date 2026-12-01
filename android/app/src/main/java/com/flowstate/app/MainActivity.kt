package com.flowstate.app

import android.os.Bundle
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowstate.app.data.FlowStateBackupImporter
import com.flowstate.app.data.FlowStateBackupExporter
import com.flowstate.app.data.FlowStateDatabaseProvider
import com.flowstate.app.data.FlowItemEntity
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileOutputStream

internal val FlowInk = Color(0xFF252B45)
internal val FlowBlue = Color(0xFF3D5BA9)
internal val FlowCanvas = Color(0xFFF5E6E1)
internal val FlowCard = Color(0xFFFFFCFA)

class MainActivity : ComponentActivity() {
    private lateinit var modelStorage: ModelStorage
    private lateinit var localAi: NativeLlama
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
                    modelStorage.currentModel()?.absolutePath
                        ?: throw IllegalStateException("Import a Gemma GGUF model before switching to On-device Gemma.")
                } else {
                    ""
                }
                val activation = engine.activate(path) { postStatus(it) }
                if (!activation.ok) throw IllegalStateException(activation.error)
            }
            result.onSuccess {
                modelLoaded = true
                postStatus(if (engine is CloudAi) "${engine.label} · Ready" else "${engine.label} · Ready offline")
            }.onFailure { error ->
                modelLoaded = false
                postStatus("AI needs attention: ${error.message ?: "AI could not start"}")
            }
            postDiagnostics()
        }.start()
    }

    private var pendingBackgroundTab: String = "home"
    private var refreshAppearance: (() -> Unit)? = null

    private val backgroundPicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val key = pendingBackgroundTab
        runCatching {
            val folder = File(filesDir, "tab_backgrounds").apply { mkdirs() }
            val destination = File(folder, "$key.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destination).use { output -> input.copyTo(output) }
            } ?: error("Could not read the selected photo.")
            LegacyAppearance.saveTabImage(this, key, destination.absolutePath)
            refreshAppearance?.invoke()
            Toast.makeText(this, "Photo background saved for ${key.replaceFirstChar { it.uppercase() }}.", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, it.message ?: "Could not save that photo.", Toast.LENGTH_LONG).show()
        }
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

    private val exportPicker = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        Thread {
            val result = runCatching { runBlocking { FlowStateBackupExporter(applicationContext).exportBackup(uri) } }
            runOnUiThread {
                result.onSuccess { (items, classes) ->
                    Toast.makeText(this, "Exported $items items and $classes classes.", Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(this, it.message ?: "Backup export failed.", Toast.LENGTH_LONG).show()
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
        selectEngine()
        val database = FlowStateDatabaseProvider.get(this)
        GoogleSyncScheduler.update(this)

        setContent {
            FlowStateTheme {
                val items by database.flowStateDao().observeItems().collectAsState(initial = emptyList())
                val classes by database.flowStateDao().observeClasses().collectAsState(initial = emptyList())
                var modelStatus by remember { mutableStateOf("Preparing ${activeEngine.label}…") }
                var diagnostics by remember { mutableStateOf("Waiting for engine diagnostics…") }
                var showSettings by remember { mutableStateOf(false) }
                var showAppearanceSettings by remember { mutableStateOf(false) }
                var appearanceTab by remember { mutableStateOf("home") }
                var backgroundRefresh by remember { mutableIntStateOf(0) }
                var showGoogleSync by remember { mutableStateOf(false) }
                updateModelStatus = { status -> modelStatus = status }
                refreshAppearance = { backgroundRefresh++ }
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
                    onOpenAppearanceSettings = { tab -> appearanceTab = tab; showAppearanceSettings = true },
                    backgroundRefresh = backgroundRefresh,
                    onOpenGoogleSync = { showGoogleSync = true }
                )
                LaunchedEffect(Unit) { activateActiveEngine() }
                if (showAppearanceSettings) {
                    LegacySettingsDialog(
                        currentTab = appearanceTab,
                        onAppearanceChanged = { backgroundRefresh++ },
                        onPickPhoto = { key -> pendingBackgroundTab = key; backgroundPicker.launch("image/*") },
                        onOpenAiSettings = { showAppearanceSettings = false; showSettings = true },
                        onOpenGoogleSync = { showAppearanceSettings = false; showGoogleSync = true },
                        onImportBackup = { showAppearanceSettings = false; backupPicker.launch(arrayOf("application/json", "text/json", "*/*")) },
                        onExportBackup = { exportPicker.launch("FlowState-backup.json") },
                        classes = classes,
                        onAddClass = { name ->
                            Thread {
                                val id = java.util.UUID.randomUUID().toString()
                                val order = classes.size
                                val raw = org.json.JSONObject().put("id", id).put("name", name).put("order", order).toString()
                                runCatching { runBlocking { database.flowStateDao().upsertClasses(listOf(com.flowstate.app.data.FlowClassEntity(id, name, order, raw))) } }
                            }.start()
                        },
                        onRenameClass = { flowClass, name ->
                            Thread {
                                val raw = runCatching { org.json.JSONObject(flowClass.legacyJson).put("name", name).toString() }.getOrDefault(flowClass.legacyJson)
                                runCatching { runBlocking { database.flowStateDao().upsertClasses(listOf(flowClass.copy(name = name, legacyJson = raw))) } }
                            }.start()
                        },
                        onDeleteClass = { id ->
                            Thread { runCatching { runBlocking { database.flowStateDao().deleteClass(id) } } }.start()
                        },
                        onDismiss = { showAppearanceSettings = false }
                    )
                }
                if (showGoogleSync) {
                    GoogleSyncDialog(
                        context = this@MainActivity,
                        dao = database.flowStateDao(),
                        onDismiss = { showGoogleSync = false }
                    )
                }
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
    val context = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val textScale = LegacyAppearance.textScale(context)
    val textColor = Color(LegacyAppearance.globalColor(context, "text_color", 0xFF252B45.toInt()))
    val fontFamily = when (LegacyAppearance.fontChoice(context)) {
        1 -> androidx.compose.ui.text.font.FontFamily.Serif
        2 -> androidx.compose.ui.text.font.FontFamily.Monospace
        3 -> androidx.compose.ui.text.font.FontFamily.Cursive
        else -> androidx.compose.ui.text.font.FontFamily.SansSerif
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, density.fontScale * textScale)
    ) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = FlowBlue,
            onPrimary = Color.White,
            secondary = Color(0xFFB65C78),
            background = FlowCanvas,
            surface = FlowCard,
            onSurface = textColor
        ),
        content = {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.bodyLarge.copy(fontFamily = fontFamily)
            ) { content() }
        }
    )
    }
}

private fun destinationBackgroundKey(index: Int): String = when (index) { 0, 1 -> "home"; 2 -> "school"; 3 -> "work"; 4 -> "deyc"; else -> "personal" }

private data class FlowDestination(val label: String, val symbol: String)

private val destinations = listOf(
    FlowDestination("Home", "⌂"),
    FlowDestination("Calendar", "▦"),
    FlowDestination("School", "✎"),
    FlowDestination("Work", "▣"),
    FlowDestination("DEYC", "✧"),
    FlowDestination("Personal", "♡")
)

@Composable
private fun FlowStateRoot(items: List<FlowItemEntity>, classes: List<com.flowstate.app.data.FlowClassEntity>, ai: AiEngine, dao: com.flowstate.app.data.FlowStateDao, modelStatus: String, diagnostics: String, onImportModel: () -> Unit, onImportBackup: () -> Unit, onOpenSettings: () -> Unit, onOpenAppearanceSettings: (String) -> Unit, backgroundRefresh: Int, onOpenGoogleSync: () -> Unit) {
    var selected by remember { mutableIntStateOf(0) }
    var showAi by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        TabBackgroundLayer(destinationBackgroundKey(selected), backgroundRefresh)
        Row(
            modifier = Modifier.fillMaxSize()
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
                onClick = { onOpenAppearanceSettings(destinationBackgroundKey(selected)) },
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { showSearch = true }) { Text("Search", color = FlowBlue) }
                    TextButton(onClick = { onOpenAppearanceSettings(destinationBackgroundKey(selected)) }) {
                        Text("⚙", color = FlowBlue, fontSize = 21.sp)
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
            }
            Spacer(Modifier.height(10.dp))
            TabWidgetArea(tabName = destinations[selected].label, items = items)
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (selected) {
                    0 -> HomeScreen(items, modelStatus, diagnostics, onImportModel, onImportBackup, onOpenAi = { showAi = true }, onOpenSettings = onOpenSettings, onOpenGoogleSync = onOpenGoogleSync)
                    1 -> CalendarScreen(items, backgroundRefresh)
                    2 -> SectionScreen("School", "Your classes, assignments, study notes and school calendar.", items.filter { it.section.equals("school", true) })
                    3 -> SectionScreen("Work", "Keep projects, tasks, meetings and work notes together.", items.filter { it.section.equals("work", true) })
                    4 -> SectionScreen("DEYC", "Your Marygrove and Detroit Executive Youth Council space.", items.filter { it.section.equals("deyc", true) })
                    else -> SectionScreen("Personal", "Your personal plans, habits, notes and reminders.", items.filter { it.section.equals("personal", true) })
                }
            }
        }
        }
    }

    if (showSearch) {
        SearchDialog(items = items, onDismiss = { showSearch = false })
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


private data class TabWidgetOption(val id: String, val title: String, val description: String)

private val tabWidgetOptions = listOf(
    TabWidgetOption("today", "Due today", "Tasks and reminders due today"),
    TabWidgetOption("upcoming", "Upcoming", "Your next few scheduled items"),
    TabWidgetOption("notes", "Notes", "A count of your saved notes and summaries"),
    TabWidgetOption("progress", "Progress", "Completed items and open tasks")
)

/**
 * Each destination has its own widget selection. The selections are stored
 * separately from tab colors and app data, so customization survives restarts.
 */
@Composable
private fun TabWidgetArea(tabName: String, items: List<FlowItemEntity>) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("flowstate_tab_widgets", android.content.Context.MODE_PRIVATE)
    }
    // Stable keys avoid preferences changing if a tab's display label is renamed.
    val tabKey = remember(tabName) { tabName.lowercase().replace(Regex("[^a-z0-9]+"), "_") }
    var selectedWidgets by remember(tabKey) {
        mutableStateOf(prefs.getStringSet("widgets_$tabKey", emptySet())?.toSet() ?: emptySet())
    }
    var widgetBackground by remember(tabKey) {
        mutableIntStateOf(prefs.getInt("widget_background_$tabKey", 0xFFFFFCFA.toInt()))
    }
    var showPicker by remember { mutableStateOf(false) }
    var showBackgroundPicker by remember { mutableStateOf(false) }

    val today = java.time.LocalDate.now()
    val zone = java.time.ZoneId.systemDefault()
    val todayItems = items.filter { !it.completed && it.dueAtMillis?.let {
        java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() == today
    } == true }
    val upcoming = items.filter { !it.completed && it.dueAtMillis != null && it.dueAtMillis >= System.currentTimeMillis() }
        .sortedBy { it.dueAtMillis }.take(3)
    val notesCount = items.count { it.type.equals("note", true) || it.type.equals("summary", true) }
    val completedCount = items.count { it.completed }
    val openCount = items.count { !it.completed }
    val widgetInk = if (widgetBackground == 0xFF20232B.toInt() || widgetBackground == 0xFF111111.toInt()) Color.White else FlowInk
    val widgetMuted = widgetInk.copy(alpha = .68f)

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("$tabName widgets", color = FlowInk.copy(alpha = .72f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showBackgroundPicker = true }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) {
                Text("Widget background", fontSize = 10.sp)
            }
            TextButton(onClick = { showPicker = true }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) {
                Text(if (selectedWidgets.isEmpty()) "＋ Add" else "Edit", fontSize = 11.sp)
            }
        }
        if (selectedWidgets.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabWidgetOptions.filter { it.id in selectedWidgets }.forEach { option ->
                    val value = when (option.id) {
                        "today" -> todayItems.size.toString()
                        "upcoming" -> upcoming.size.toString()
                        "notes" -> notesCount.toString()
                        else -> "$completedCount / $openCount"
                    }
                    Surface(
                        color = Color(widgetBackground),
                        contentColor = widgetInk,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.widthIn(min = 118.dp, max = 170.dp)
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                            Text(option.title, color = widgetMuted, fontSize = 10.sp)
                            Text(value, color = if (widgetInk == Color.White) Color(0xFF9DB4FF) else FlowBlue, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(
                                when (option.id) {
                                    "today" -> "Due today"
                                    "upcoming" -> upcoming.firstOrNull()?.title ?: "Nothing upcoming"
                                    "notes" -> "Saved notes"
                                    else -> "Done / open"
                                },
                                color = widgetMuted.copy(alpha = .9f),
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("Widgets on $tabName") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Choose the quick-glance widgets shown on this tab. Every tab has its own independent selection.", fontSize = 12.sp)
                    tabWidgetOptions.forEach { option ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val next = selectedWidgets.toMutableSet().apply {
                                    if (option.id in this) remove(option.id) else add(option.id)
                                }
                                selectedWidgets = next
                                prefs.edit().putStringSet("widgets_$tabKey", next).apply()
                            }.padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = option.id in selectedWidgets,
                                onCheckedChange = { checked ->
                                    val next = selectedWidgets.toMutableSet().apply {
                                        if (checked) add(option.id) else remove(option.id)
                                    }
                                    selectedWidgets = next
                                    prefs.edit().putStringSet("widgets_$tabKey", next).apply()
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(option.title, fontWeight = FontWeight.SemiBold)
                                Text(option.description, fontSize = 11.sp, color = FlowInk.copy(alpha = .62f))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text("Done") } }
        )
    }

    if (showBackgroundPicker) {
        val swatches = listOf(
            0xFFFFFCFA.toInt(), 0xFFF5E6E1.toInt(), 0xFFF7DEDE.toInt(),
            0xFFDFE7F5.toInt(), 0xFFDCF2E2.toInt(), 0xFFE5DCF5.toInt(),
            0xFF20232B.toInt(), 0xFF111111.toInt()
        )
        AlertDialog(
            onDismissRequest = { showBackgroundPicker = false },
            title = { Text("$tabName widget background") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This changes the widget cards only. Your tab background stays exactly as it is.", fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        swatches.take(4).forEach { value ->
                            Surface(
                                modifier = Modifier.size(38.dp).clickable {
                                    widgetBackground = value
                                    prefs.edit().putInt("widget_background_$tabKey", value).apply()
                                },
                                color = Color(value),
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(
                                    if (widgetBackground == value) 3.dp else 1.dp,
                                    if (widgetBackground == value) FlowBlue else FlowInk.copy(alpha = .2f)
                                )
                            ) {}
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        swatches.drop(4).forEach { value ->
                            Surface(
                                modifier = Modifier.size(38.dp).clickable {
                                    widgetBackground = value
                                    prefs.edit().putInt("widget_background_$tabKey", value).apply()
                                },
                                color = Color(value),
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(
                                    if (widgetBackground == value) 3.dp else 1.dp,
                                    if (widgetBackground == value) FlowBlue else FlowInk.copy(alpha = .2f)
                                )
                            ) {}
                        }
                    }
                    TextButton(onClick = {
                        widgetBackground = 0xFFFFFCFA.toInt()
                        prefs.edit().remove("widget_background_$tabKey").apply()
                    }) { Text("Reset widget background") }
                }
            },
            confirmButton = { TextButton(onClick = { showBackgroundPicker = false }) { Text("Done") } }
        )
    }
}
@Composable
private fun HomeScreen(items: List<FlowItemEntity>, modelStatus: String, diagnostics: String, onImportModel: () -> Unit, onImportBackup: () -> Unit, onOpenAi: () -> Unit, onOpenSettings: () -> Unit, onOpenGoogleSync: () -> Unit) {
    val cloudMode = modelStatus.contains("Cloud AI", ignoreCase = true)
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
                        if (!cloudMode) {
                            OutlinedButton(onClick = onImportModel, enabled = !modelStatus.contains("Preparing", true) && !modelStatus.contains("Loading", true) && !modelStatus.contains("Warming", true) && !modelStatus.contains("Importing", true) && !modelStatus.contains("Testing", true), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                                Text("Import model")
                            }
                        }
                        OutlinedButton(onClick = onOpenSettings, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                            Text("AI settings")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onOpenGoogleSync, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text("Google Calendar sync") }
                        TextButton(onClick = onImportBackup, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                            Text("Restore a backup from your existing FlowState app")
                        }
                    }
                }
            }
        }
        item { HabitTrackerCard() }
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
