package com.flowstate.app

import android.os.Bundle
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
        modelStorage.recoverPendingImport()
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
                var photoSettingsRequest by remember { mutableStateOf<String?>(null) }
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
                    onOpenGoogleSync = { showGoogleSync = true },
                    photoSettingsRequest = photoSettingsRequest,
                    onPhotoSettingsOpened = { photoSettingsRequest = null }
                )
                LaunchedEffect(Unit) { activateActiveEngine() }
                if (showAppearanceSettings) {
                    LegacySettingsDialog(
                        currentTab = appearanceTab,
                        onAppearanceChanged = { backgroundRefresh++ },
                        onPickPhoto = { key -> pendingBackgroundTab = key; backgroundPicker.launch("image/*") },
                        onOpenAiSettings = { showAppearanceSettings = false; showSettings = true },
                        onOpenGoogleSync = { showAppearanceSettings = false; showGoogleSync = true },
                        onOpenPhotoWidgetSettings = { tabKey ->
                            showAppearanceSettings = false
                            photoSettingsRequest = tabKey
                        },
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

private fun destinationBackgroundKey(index: Int): String = when (index) { 0 -> "home"; 1 -> "command_center"; 2 -> "calendar"; 3 -> "school"; 4 -> "work"; 5 -> "deyc"; else -> "personal" }

private data class FlowDestination(val label: String, val symbol: String)

private val destinations = listOf(
    FlowDestination("Home", "⌂"),
    FlowDestination("Command Center", "✦"),
    FlowDestination("Calendar", "▦"),
    FlowDestination("School", "✎"),
    FlowDestination("Work", "▣"),
    FlowDestination("DEYC", "✧"),
    FlowDestination("Personal", "♡")
)

@Composable
private fun ActionBubble(symbol: String, label: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.size(42.dp).clickable(onClick = onClick),
        shape = CircleShape,
        color = Color(0xFFFDFBFA).copy(alpha = .96f),
        border = androidx.compose.foundation.BorderStroke(1.dp, FlowInk.copy(alpha = .13f)),
        shadowElevation = 2.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(symbol, color = FlowInk, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun FlowStateRoot(items: List<FlowItemEntity>, classes: List<com.flowstate.app.data.FlowClassEntity>, ai: AiEngine, dao: com.flowstate.app.data.FlowStateDao, modelStatus: String, diagnostics: String, onImportModel: () -> Unit, onImportBackup: () -> Unit, onOpenSettings: () -> Unit, onOpenAppearanceSettings: (String) -> Unit, backgroundRefresh: Int, onOpenGoogleSync: () -> Unit, photoSettingsRequest: String?, onPhotoSettingsOpened: () -> Unit) {
    val motionContext = LocalContext.current
    LaunchedEffect(Unit) { FlowStateAutoBackupScheduler.ensureScheduled(motionContext) }
    var pendingReminderLeadHours by remember { mutableIntStateOf(24) }
    var pendingMorningBriefing by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            FlowStateReminderScheduler.enable(motionContext, pendingReminderLeadHours, pendingMorningBriefing)
            Toast.makeText(motionContext, "Smart reminders are enabled.", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(motionContext, "Allow notifications in Android settings to receive FlowState reminders.", Toast.LENGTH_LONG).show()
        }
    }
    var recordingImportSection by remember { mutableStateOf("personal") }
    val recordingPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            Thread {
                val result = runCatching {
                    val resolver = motionContext.contentResolver
                    val mime = resolver.getType(uri).orEmpty()
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: "Imported recording"
                    val now = System.currentTimeMillis()
                    val isText = mime.startsWith("text/") || name.substringAfterLast('.', "").equals("txt", true)
                    val body: String
                    val storedPath: String
                    if (isText) {
                        body = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText().take(100000) }
                            ?: error("Could not read the transcript file.")
                        storedPath = ""
                    } else {
                        val folder = File(motionContext.filesDir, "recordings").apply { mkdirs() }
                        val extension = name.substringAfterLast('.', "audio").lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "audio" }
                        val destination = File(folder, "${java.util.UUID.randomUUID()}.$extension")
                        resolver.openInputStream(uri)?.use { input -> FileOutputStream(destination).use { output -> input.copyTo(output) } }
                            ?: error("Could not read the selected recording.")
                        body = ""
                        storedPath = destination.absolutePath
                    }
                    val metadata = org.json.JSONObject()
                        .put("source", "android_document_picker")
                        .put("fileName", name)
                        .put("mimeType", mime)
                        .put("filePath", storedPath)
                        .put("body", body)
                        .put("transcriptImported", isText)
                        .put("transcriptionStatus", if (isText) "transcript_imported" else "audio_imported_transcription_pending")
                    val entity = FlowItemEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        title = name.substringBeforeLast('.').ifBlank { name },
                        type = if (isText) "summary" else "recording_import",
                        section = recordingImportSection,
                        dueAtMillis = null,
                        completed = false,
                        createdAtMillis = now,
                        updatedAtMillis = now,
                        legacyJson = metadata.toString()
                    )
                    runBlocking { dao.upsertItem(entity) }
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    result.onSuccess {
                        Toast.makeText(motionContext, "Imported. Transcript text is ready to use; audio is safely stored in FlowState.", Toast.LENGTH_LONG).show()
                    }.onFailure {
                        Toast.makeText(motionContext, it.message ?: "Could not import that file.", Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
    }
    val trashedItems by dao.observeTrash().collectAsState(initial = emptyList())
    val reduceMotion = remember(motionContext, backgroundRefresh) { LegacyAppearance.reduceMotion(motionContext) }
    val motionSpeed = remember(motionContext, backgroundRefresh) { LegacyAppearance.animationSpeed(motionContext).coerceIn(.3f, 2.5f) }
    var selected by remember { mutableIntStateOf(0) }
    LaunchedEffect(photoSettingsRequest) {
        val requested = photoSettingsRequest
        if (!requested.isNullOrBlank()) {
            val target = destinations.indexOfFirst { it.label.equals(requested, ignoreCase = true) }
            if (target >= 0) selected = target
        }
    }
    var showAi by remember { mutableStateOf(false) }
    var aiInitialPrompt by remember { mutableStateOf("") }
    val openAiPrompt: (String) -> Unit = { prompt -> aiInitialPrompt = prompt; showAi = true }
    var showSearch by remember { mutableStateOf(false) }
    var showBrowser by remember { mutableStateOf(false) }
    var showQuickAdd by remember { mutableStateOf(false) }
    var showContextAdd by remember { mutableStateOf(false) }
    var contextAddDate by remember { mutableStateOf<Long?>(null) }
    var showFocusTimer by remember { mutableStateOf(false) }
    var showScheduleTemplates by remember { mutableStateOf(false) }
    var showReminderSettings by remember { mutableStateOf(false) }
    var showBackups by remember { mutableStateOf(false) }
    var showGrades by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }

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

        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.fillMaxSize().widthIn(max = 1440.dp).padding(horizontal = 28.dp, vertical = 20.dp)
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
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showFocusTimer = true }) { Text("Focus", color = FlowBlue, fontSize = 12.sp) }
                        TextButton(onClick = { showScheduleTemplates = true }) { Text("Templates", color = FlowBlue, fontSize = 12.sp) }
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ActionBubble("🔔", "Reminders") { showReminderSettings = true }
                        ActionBubble("☁", "Backups") { showBackups = true }
                        ActionBubble("📊", "Grades") { showGrades = true }
                        ActionBubble("📝", "Notes") { showNotes = true }
                        ActionBubble("⌕", "Search") { showSearch = true }
                        ActionBubble("🌐", "Web") { showBrowser = true }
                        ActionBubble("⚙", "Settings") { onOpenAppearanceSettings(destinationBackgroundKey(selected)) }
                        Surface(shape = CircleShape, color = FlowCard, border = androidx.compose.foundation.BorderStroke(1.dp, FlowInk.copy(alpha = .12f)), modifier = Modifier.size(42.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("d")),
                                    color = FlowInk,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // Every destination, including Command Center, can host its own widgets.
            TabWidgetArea(
                tabName = destinations[selected].label,
                items = items,
                openPhotoSettings = photoSettingsRequest?.equals(destinations[selected].label, ignoreCase = true) == true,
                onPhotoSettingsOpened = onPhotoSettingsOpened
            )
            if (selected == 0 || selected == 1) {
                ProductivityAssistantPanel(items = items, onAction = openAiPrompt)
            }
            Spacer(Modifier.height(10.dp))
            AnimatedContent(
                targetState = selected,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    if (reduceMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(tween((280 / motionSpeed).toInt().coerceAtLeast(160))) +
                            slideInHorizontally(tween((380 / motionSpeed).toInt().coerceAtLeast(220))) { it / 10 }) togetherWith
                            (fadeOut(tween(180)) +
                                slideOutHorizontally(tween((240 / motionSpeed).toInt().coerceAtLeast(160))) { -it / 16 })
                    }
                },
                label = "flowstate-page-transition"
            ) { page ->
                when (page) {
                    0 -> HomeScreen(items, modelStatus, diagnostics, onImportModel, onImportBackup, onOpenAi = { showAi = true }, onOpenSettings = onOpenSettings, onOpenGoogleSync = onOpenGoogleSync)
                    1 -> CommandCenterScreen(items = items, classes = classes, onOpenAi = { showAi = true }, onOpenCalendar = { selected = 2 }, appearanceRefresh = backgroundRefresh)
                    2 -> CalendarScreen(
                        items = items,
                        appearanceRefresh = backgroundRefresh,
                        onAddEvent = { date ->
                            contextAddDate = date.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                            showContextAdd = true
                        },
                        onUpdateItem = { updated ->
                            Thread { runCatching { runBlocking { dao.upsertItem(updated) } } }.start()
                        },
                        onDeleteSeries = { id ->
                            Thread { runCatching { runBlocking { dao.deleteItem(id) } } }.start()
                        }
                    )
                    3 -> SchoolShelfScreen(classes = classes, items = items, onAddClass = { name ->
                        Thread {
                            val id = java.util.UUID.randomUUID().toString()
                            val order = classes.size
                            val bookmarks = org.json.JSONArray()
                                .put(org.json.JSONObject().put("id", "assignments").put("label", "Assignments").put("color", "#D89A21"))
                                .put(org.json.JSONObject().put("id", "notes").put("label", "Notes").put("color", "#B94D78"))
                                .put(org.json.JSONObject().put("id", "summaries").put("label", "Summaries").put("color", "#7A5AA6"))
                                .put(org.json.JSONObject().put("id", "tests").put("label", "Tests").put("color", "#3D68B2"))
                                .put(org.json.JSONObject().put("id", "grades").put("label", "Grades").put("color", "#3D806A"))
                            val raw = org.json.JSONObject().put("id", id).put("name", name).put("order", order).put("bookColor", listOf("#2E7D5B", "#7A3E9D", "#B5472C", "#315C9B")[order % 4]).put("bookArt", "📘").put("bookmarks", bookmarks).toString()
                            runCatching { runBlocking { dao.upsertClasses(listOf(com.flowstate.app.data.FlowClassEntity(id, name, order, raw))) } }
                        }.start()
                    },
                        onUpdateClass = { updated ->
                            Thread { runCatching { runBlocking { dao.upsertClasses(listOf(updated)) } } }.start()
                        },
                        onAddItem = { classId, className, bookmarkId, bookmarkLabel, title, body, dueAtMillis ->
                            Thread {
                                val now = System.currentTimeMillis()
                                val normalized = bookmarkLabel.lowercase()
                                val type = when {
                                    normalized.contains("assign") || normalized.contains("homework") -> "assignment"
                                    normalized.contains("note") -> "note"
                                    normalized.contains("summary") -> "summary"
                                    normalized.contains("test") -> "test"
                                    normalized.contains("grade") -> "grade"
                                    else -> "class_item"
                                }
                                val metadata = org.json.JSONObject()
                                    .put("classId", classId)
                                    .put("className", className)
                                    .put("bookmarkId", bookmarkId)
                                    .put("bookmarkLabel", bookmarkLabel)
                                    .put("body", body)
                                    .put("source", "class_book")
                                val entity = FlowItemEntity(
                                    id = java.util.UUID.randomUUID().toString(),
                                    title = title,
                                    type = type,
                                    section = "school",
                                    dueAtMillis = dueAtMillis,
                                    completed = false,
                                    createdAtMillis = now,
                                    updatedAtMillis = now,
                                    legacyJson = metadata.toString()
                                )
                                runCatching { runBlocking { dao.upsertItem(entity) } }
                            }.start()
                        },
                        onDeleteItem = { itemId ->
                            Thread { runCatching { runBlocking { dao.deleteItem(itemId) } } }.start()
                        },
                        onToggleItem = { item ->
                            Thread {
                                runCatching {
                                    runBlocking {
                                        dao.upsertItem(item.copy(completed = !item.completed, updatedAtMillis = System.currentTimeMillis()))
                                    }
                                }
                            }.start()
                        })
                    4 -> SectionScreen("Work", "Keep projects, tasks, meetings and work notes together.", items.filter { it.section.equals("work", true) })
                    5 -> SectionScreen("DEYC", "Your Marygrove and Detroit Executive Youth Council space.", items.filter { it.section.equals("deyc", true) })
                    else -> PersonalListsScreen(
                        items = items.filter { it.section.equals("personal", true) },
                        onSave = { entity -> Thread { runCatching { runBlocking { dao.upsertItem(entity) } } }.start() },
                        onUpdate = { entity -> Thread { runCatching { runBlocking { dao.upsertItem(entity) } } }.start() },
                        onDelete = { id -> Thread { runCatching { runBlocking { dao.deleteItem(id) } } }.start() }
                    )
                }
            }
        }
        }
        }
        if (selected != 1 && !showAi) {
            androidx.compose.material3.FloatingActionButton(
                onClick = { contextAddDate = null; showContextAdd = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 22.dp),
                containerColor = FlowBlue,
                contentColor = Color.White,
                shape = CircleShape,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 7.dp, pressedElevation = 10.dp)
            ) { Text("＋", fontSize = 30.sp, fontWeight = FontWeight.Light) }
        }
        PokemonCompanionOverlay(destinations[selected].label, backgroundRefresh)
    }

    if (showContextAdd) {
        val section = when (selected) { 3 -> "school"; 4 -> "work"; 5 -> "deyc"; 6 -> "personal"; else -> "home" }
        ContextualAddDialog(
            section = section,
            classes = classes,
            initialDateMillis = contextAddDate,
            onImportRecording = { recordingImportSection = section; recordingPicker.launch(arrayOf("audio/*", "text/plain")) },
            onDismiss = { showContextAdd = false; contextAddDate = null },
            onSave = { newItem ->
                Thread { runCatching { runBlocking { dao.upsertItem(newItem) } } }.start()
                showContextAdd = false
                contextAddDate = null
            }
        )
    }

    if (showQuickAdd) {
        QuickAddAssignmentDialog(
            classes = classes,
            onDismiss = { showQuickAdd = false },
            onSave = { classId, className, title, details, dueAtMillis ->
                Thread {
                    val now = System.currentTimeMillis()
                    val metadata = org.json.JSONObject()
                        .put("classId", classId)
                        .put("className", className)
                        .put("bookmarkId", "assignments")
                        .put("bookmarkLabel", "Assignments")
                        .put("body", details)
                        .put("source", "quick_add")
                    val assignment = FlowItemEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        title = title,
                        type = "assignment",
                        section = "school",
                        dueAtMillis = dueAtMillis,
                        completed = false,
                        createdAtMillis = now,
                        updatedAtMillis = now,
                        legacyJson = metadata.toString()
                    )
                    runCatching { runBlocking { dao.upsertItem(assignment) } }
                }.start()
                showQuickAdd = false
            }
        )
    }

    if (showNotes) {
        NotesEditorDialog(
            notes = items.filter { it.type.equals("note", true) || it.type.equals("summary", true) },
            trashed = trashedItems,
            classes = classes,
            onDismiss = { showNotes = false },
            onSave = { note -> Thread { runCatching { runBlocking { dao.upsertItem(note) } } }.start() },
            onDelete = { id -> Thread { runCatching { runBlocking { dao.deleteItem(id) } } }.start() },
            onRestore = { id -> Thread { runCatching { runBlocking { dao.restoreItem(id) } } }.start() },
            onPermanentlyDelete = { id -> Thread { runCatching { runBlocking { dao.permanentlyDeleteItem(id) } } }.start() }
        )
    }

    if (showGrades) {
        GradeTrackerDialog(
            classes = classes,
            items = items,
            onDismiss = { showGrades = false },
            onSave = { record ->
                Thread { runCatching { runBlocking { dao.upsertItem(record.toEntity()) } } }.start()
            },
            onDelete = { id ->
                Thread { runCatching { runBlocking { dao.deleteItem(id) } } }.start()
            }
        )
    }

    if (showScheduleTemplates) {
        ScheduleTemplatesDialog(
            dao = dao,
            classes = classes,
            onDismiss = { showScheduleTemplates = false }
        )
    }

    if (showReminderSettings) {
        SmartRemindersDialog(
            enabled = FlowStateReminderScheduler.isEnabled(motionContext),
            initialLeadHours = FlowStateReminderScheduler.leadHours(motionContext),
            initialMorningBriefing = FlowStateReminderScheduler.morningBriefing(motionContext),
            onDismiss = { showReminderSettings = false },
            onSave = { enabled, leadHours, morningBriefing ->
                pendingReminderLeadHours = leadHours
                pendingMorningBriefing = morningBriefing
                if (!enabled) {
                    FlowStateReminderScheduler.disable(motionContext)
                    Toast.makeText(motionContext, "Smart reminders are off.", Toast.LENGTH_SHORT).show()
                    showReminderSettings = false
                } else if (android.os.Build.VERSION.SDK_INT >= 33 &&
                    androidx.core.content.ContextCompat.checkSelfPermission(motionContext, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    showReminderSettings = false
                } else {
                    FlowStateReminderScheduler.enable(motionContext, leadHours, morningBriefing)
                    Toast.makeText(motionContext, "Smart reminders saved.", Toast.LENGTH_SHORT).show()
                    showReminderSettings = false
                }
            }
        )
    }

    if (showFocusTimer) {
        FocusTimerDialog(
            classes = classes,
            items = items,
            onDismiss = { showFocusTimer = false },
            onSaveSession = { classId, className, durationSeconds, startedAt, endedAt ->
                Thread {
                    val metadata = org.json.JSONObject()
                        .put("classId", classId)
                        .put("className", className)
                        .put("durationSeconds", durationSeconds)
                        .put("startedAt", startedAt)
                        .put("endedAt", endedAt)
                        .put("source", "focus_timer")
                    val session = FlowItemEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        title = "$className focus · ${durationSeconds / 60} min",
                        type = "focus_session",
                        section = if (classId.isBlank()) "personal" else "school",
                        dueAtMillis = null,
                        completed = true,
                        createdAtMillis = startedAt,
                        updatedAtMillis = endedAt,
                        legacyJson = metadata.toString()
                    )
                    runCatching { runBlocking { dao.upsertItem(session) } }
                }.start()
            }
        )
    }

    if (showBackups) {
        AutoBackupRecoveryDialog(
            backupDirectory = File(motionContext.filesDir, "automatic_backups"),
            onDismiss = { showBackups = false },
            onRestore = { backupFile ->
                Thread {
                    runCatching {
                        runBlocking { FlowStateBackupImporter(motionContext).importBackupFile(backupFile) }
                    }.onSuccess { summary ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            Toast.makeText(motionContext, "Restored ${summary.items} items and ${summary.classes} classes.", Toast.LENGTH_LONG).show()
                        }
                    }.onFailure { error ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            Toast.makeText(motionContext, error.message ?: "Backup restore failed.", Toast.LENGTH_LONG).show()
                        }
                    }
                }.start()
            }
        )
    }

    if (showSearch) {
        SearchDialog(
            items = items,
            classes = classes,
            onDismiss = { showSearch = false },
            onOpenBookmark = { url ->
                runCatching {
                    motionContext.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }
        )
    }

    if (showBrowser) {
        FlowStateWebBrowser(onDismiss = { showBrowser = false })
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
            initialPrompt = aiInitialPrompt,
            onClose = { showAi = false; aiInitialPrompt = "" }
        )
    }
}


@Composable
private fun ProductivityAssistantPanel(items: List<FlowItemEntity>, onAction: (String) -> Unit) {
    val openCount = items.count { !it.completed }
    val overdueCount = items.count { !it.completed && it.dueAtMillis != null && it.dueAtMillis < System.currentTimeMillis() }
    val noteCount = items.count { it.type.equals("note", true) || it.type.equals("summary", true) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = FlowCard.copy(alpha = .96f),
        tonalElevation = 1.dp
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Productivity assistant", color = FlowInk, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Plan your day, choose priorities, and turn ideas into action", color = FlowInk.copy(alpha = .65f), fontSize = 10.sp)
                }
                Text("$openCount open · $overdueCount overdue · $noteCount notes", color = FlowBlue, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                AssistChip(onClick = { onAction("Give me my AI daily briefing for today. Summarize today's schedule, urgent tasks, upcoming deadlines, overdue items, and reminders. Use only the FlowState snapshot and clearly say if schedule information is missing.") }, label = { Text("☀ Daily briefing") })
                AssistChip(onClick = { onAction("Build a realistic daily plan from my FlowState tasks, assignments, events, and deadlines. Prioritize urgent work, estimate reasonable time blocks, include breaks, and flag overload. Suggest a plan only; do not create or change calendar items.") }, label = { Text("▦ Smart planner") })
                AssistChip(onClick = { onAction("Review my open FlowState tasks and rank them by urgency and importance. Explain the reasons for the top priorities, considering due dates, overdue status, and saved priority values. Do not change any items.") }, label = { Text("↑ Priorities") })
                AssistChip(onClick = { onAction("Look at my upcoming assignments and identify the most urgent substantial one. Break it into small, actionable steps with suggested milestones. Do not create tasks yet; show me the breakdown first and ask which steps I want to add.") }, label = { Text("✂ Break down assignment") })
                AssistChip(onClick = { onAction("Review my saved notes and summaries for actionable tasks, commitments, and deadlines. Distinguish explicit due dates from guesses. Show a concise list of suggested tasks and ask me which ones to create. Do not create anything yet.") }, label = { Text("✎ Notes to tasks") })
            }
        }
    }
}

@Composable
private fun FlowEntrance(delayMillis: Int = 0, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val reduceMotion = remember { LegacyAppearance.reduceMotion(context) }
    val style = remember { LegacyAppearance.animationStyle(context) }
    val speed = remember { LegacyAppearance.animationSpeed(context).coerceIn(.3f, 2.5f) }
    LaunchedEffect(Unit) { visible = true }
    AnimatedVisibility(
        visible = visible,
        enter = when {
            reduceMotion || style == 2 -> EnterTransition.None
            style == 1 -> fadeIn(tween((360 / speed).toInt().coerceAtLeast(120), delayMillis = delayMillis)) +
                scaleIn(initialScale = .975f, animationSpec = tween((440 / speed).toInt().coerceAtLeast(140), delayMillis = delayMillis))
            else -> fadeIn(tween((420 / speed).toInt().coerceAtLeast(140), delayMillis = delayMillis)) +
                slideInVertically(tween((460 / speed).toInt().coerceAtLeast(160), delayMillis = delayMillis)) { it / 16 }
        }
    ) { content() }
}

private data class TabWidgetOption(val id: String, val title: String, val description: String)

private val tabWidgetOptions = listOf(
    TabWidgetOption("today", "Due today", "Tasks and reminders due today"),
    TabWidgetOption("upcoming", "Upcoming", "Your next few scheduled items"),
    TabWidgetOption("notes", "Notes", "A count of your saved notes and summaries"),
    TabWidgetOption("progress", "Progress", "Completed items and open tasks"),
    TabWidgetOption("overdue", "Overdue", "Unfinished items past their due date"),
    TabWidgetOption("photos", "Photo gallery", "Photos you choose to display on this tab")
)

/**
 * Each destination has its own widget selection. The selections are stored
 * separately from tab colors and app data, so customization survives restarts.
 */
@Composable
private fun TabWidgetArea(
    tabName: String,
    items: List<FlowItemEntity>,
    openPhotoSettings: Boolean,
    onPhotoSettingsOpened: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("flowstate_tab_widgets", android.content.Context.MODE_PRIVATE)
    }
    // Stable keys avoid preferences changing if a tab's display label is renamed.
    val tabKey = remember(tabName) { tabName.lowercase().replace(Regex("[^a-z0-9]+"), "_") }
    var photoWidgetRefresh by remember(tabKey) { mutableIntStateOf(0) }
    PhotoWidgetManager(
        tabName = tabName,
        openRequest = openPhotoSettings,
        onRequestHandled = onPhotoSettingsOpened,
        onWidgetsChanged = { photoWidgetRefresh++ }
    )
    PhotoWidgetDisplay(tabName, photoWidgetRefresh)
    var pokemonRefresh by remember(tabKey) { mutableIntStateOf(0) }
    var selectedWidgets by remember(tabKey) {
        mutableStateOf(prefs.getStringSet("widgets_$tabKey", emptySet())?.toSet() ?: emptySet())
    }
    var widgetOrder by remember(tabKey) {
        mutableStateOf(
            prefs.getString("widget_order_$tabKey", null)?.split(",")?.filter { it.isNotBlank() }
                ?.distinct().orEmpty().ifEmpty { tabWidgetOptions.map { it.id }.filter { it in selectedWidgets } }
        )
    }
    var widgetWidth by remember(tabKey) { mutableIntStateOf(prefs.getInt("widget_width_$tabKey", 156).coerceIn(120, 260)) }
    var widgetHeight by remember(tabKey) { mutableIntStateOf(prefs.getInt("widget_height_$tabKey", 112).coerceIn(90, 190)) }
    var widgetBackground by remember(tabKey) {
        mutableIntStateOf(prefs.getInt("widget_background_$tabKey", 0xFFFFFCFA.toInt()))
    }
    var showPicker by remember { mutableStateOf(false) }
    var showLayoutEditor by remember { mutableStateOf(false) }
    var showBackgroundPicker by remember { mutableStateOf(false) }
    var photoPaths by remember(tabKey) {
        mutableStateOf(
            runCatching {
                val saved = org.json.JSONArray(prefs.getString("photo_paths_$tabKey", "[]"))
                (0 until saved.length()).mapNotNull { saved.optString(it).takeIf { path -> path.isNotBlank() && File(path).isFile } }
            }.getOrDefault(emptyList())
        )
    }
    var photoName by remember(tabKey) { mutableStateOf(prefs.getString("photo_widget_name_$tabKey", "$tabName Photos") ?: "$tabName Photos") }
    var photoInterval by remember(tabKey) { mutableIntStateOf(prefs.getInt("photo_interval_$tabKey", 5)) }
    var photoAspect by remember(tabKey) { mutableStateOf(prefs.getString("photo_aspect_$tabKey", "16:9") ?: "16:9") }
    var photoPlacement by remember(tabKey) { mutableStateOf(prefs.getString("photo_placement_$tabKey", "banner") ?: "banner") }
    var photoSlideshow by remember(tabKey) { mutableStateOf(prefs.getBoolean("photo_slideshow_$tabKey", true)) }
    var photoIndex by remember(tabKey) { mutableIntStateOf(0) }
    var showPhotoDesigner by remember { mutableStateOf(false) }

    LaunchedEffect(photoPaths, photoSlideshow, photoInterval) {
        if (photoPaths.size > 1 && photoSlideshow) {
            while (true) {
                kotlinx.coroutines.delay(photoInterval.coerceIn(3, 60) * 1000L)
                photoIndex = (photoIndex + 1) % photoPaths.size
            }
        }
    }

    val photoPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            Thread {
                val folder = File(context.filesDir, "photo_widgets/$tabKey").apply { mkdirs() }
                val added = uris.mapNotNull { uri ->
                    runCatching {
                        val mime = context.contentResolver.getType(uri).orEmpty()
                        val extension = mime.substringAfter("/", "jpg").substringBefore("+")
                            .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif") } ?: "jpg"
                        val destination = File(folder, "${java.util.UUID.randomUUID()}.$extension")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(destination).use { output -> input.copyTo(output) }
                        } ?: error("Could not read selected photo.")
                        destination.absolutePath
                    }.getOrNull()
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (added.isNotEmpty()) {
                        photoPaths = (photoPaths + added).distinct()
                        prefs.edit().putString("photo_paths_$tabKey", org.json.JSONArray(photoPaths).toString()).apply()
                    } else {
                        Toast.makeText(context, "Could not add the selected photos.", Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
    }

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
        PokemonCompanionSettings(onChanged = { pokemonRefresh++ })
        Box(Modifier.fillMaxWidth().height(112.dp)) {
            PokemonCompanionOverlay(tabKey = tabKey, refreshKey = pokemonRefresh)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("$tabName widgets", color = FlowInk.copy(alpha = .72f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showPicker = true }, contentPadding = PaddingValues(horizontal = 7.dp)) { Text("＋ Widgets", color = FlowBlue, fontSize = 11.sp) }
            TextButton(onClick = { showLayoutEditor = true }, contentPadding = PaddingValues(horizontal = 7.dp)) { Text("Arrange", color = FlowBlue, fontSize = 11.sp) }
            TextButton(onClick = { showBackgroundPicker = true }, contentPadding = PaddingValues(horizontal = 7.dp)) { Text("Style", color = FlowBlue, fontSize = 11.sp) }
            if ("photos" in selectedWidgets) {
            val activePath = photoPaths.getOrNull(photoIndex.coerceIn(0, (photoPaths.size - 1).coerceAtLeast(0)))
            val activeBitmap = remember(activePath) {
                activePath?.let { path ->
                    runCatching {
                        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(path, bounds)
                        val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1400)
                        android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                    }.getOrNull()
                }
            }
            val aspect = when (photoAspect) { "1:1" -> 1f; "4:3" -> 4f/3f; "3:4" -> 3f/4f; else -> 16f/9f }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(photoName, color = widgetInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text(if (photoPaths.isEmpty()) "No photos" else "${photoIndex + 1} / ${photoPaths.size}", color = widgetMuted, fontSize = 10.sp)
                    TextButton(onClick = { if (photoPaths.isNotEmpty()) photoIndex = (photoIndex - 1 + photoPaths.size) % photoPaths.size }, enabled = photoPaths.size > 1, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("‹") }
                    TextButton(onClick = { if (photoPaths.isNotEmpty()) photoIndex = (photoIndex + 1) % photoPaths.size }, enabled = photoPaths.size > 1, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("›") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Surface(
                        modifier = (if (photoPlacement == "banner") Modifier.fillMaxWidth().widthIn(max = 560.dp) else Modifier.width(176.dp)).aspectRatio(aspect),
                        color = Color(widgetBackground),
                        shape = RoundedCornerShape(15.dp),
                        shadowElevation = 2.dp
                    ) {
                        Box {
                            if (activeBitmap != null) {
                                androidx.compose.foundation.Image(
                                    bitmap = activeBitmap,
                                    contentDescription = photoName,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                )
                            } else {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(if (photoPaths.isEmpty()) "＋ Add your first photo" else "Photo unavailable", color = widgetInk, fontSize = 12.sp)
                                }
                            }
                            if (activePath != null) {
                                Surface(
                                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp).clickable {
                                        photoPaths = photoPaths.filterNot { it == activePath }
                                        photoIndex = 0
                                        prefs.edit().putString("photo_paths_$tabKey", org.json.JSONArray(photoPaths).toString()).apply()
                                        File(activePath).delete()
                                    },
                                    color = Color.Black.copy(alpha = .58f),
                                    shape = CircleShape
                                ) { Box(contentAlignment = Alignment.Center) { Text("×", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) } }
                            }
                            Surface(
                                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clickable { photoPicker.launch("image/*") },
                                color = Color.Black.copy(alpha = .58f),
                                shape = RoundedCornerShape(9.dp)
                            ) { Text("＋ Add photos", color = Color.White, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp), fontSize = 10.sp) }
                        }
                    }
                }
            }
        }
    }

    val quickWidgetIds = (widgetOrder + selectedWidgets.filterNot { it in widgetOrder }).filter { it in selectedWidgets && it != "photos" }
    if (quickWidgetIds.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            quickWidgetIds.forEach { widgetId ->
                val title: String
                val value: String
                val detail: String
                when (widgetId) {
                    "today" -> { title = "Due today"; value = todayItems.size.toString(); detail = "Items needing attention" }
                    "upcoming" -> { title = "Coming up"; value = upcoming.size.toString(); detail = upcoming.firstOrNull()?.title ?: "Nothing scheduled" }
                    "notes" -> { title = "Notes"; value = notesCount.toString(); detail = "Saved notes & summaries" }
                    "progress" -> { title = "Progress"; value = completedCount.toString(); detail = "$openCount still open" }
                    "overdue" -> { val overdue = items.count { !it.completed && it.dueAtMillis != null && it.dueAtMillis < System.currentTimeMillis() }; title = "Overdue"; value = overdue.toString(); detail = "Past-due items" }
                    else -> { title = widgetId.replaceFirstChar { it.uppercase() }; value = "—"; detail = "Widget" }
                }
                Surface(modifier = Modifier.width(widgetWidth.dp).height(widgetHeight.dp), shape = RoundedCornerShape(15.dp), color = Color(widgetBackground), tonalElevation = 1.dp) {
                    Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, color = widgetMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        Text(value, color = widgetInk, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(detail, color = widgetMuted, fontSize = 9.sp, maxLines = 1)
                    }
                }
            }
        }
    }
    if (showPhotoDesigner) {
        var draftName by remember(photoName) { mutableStateOf(photoName) }
        AlertDialog(
            onDismissRequest = { showPhotoDesigner = false },
            title = { Text("Photo widget designer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    Text("Widget name", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    OutlinedTextField(value = draftName, onValueChange = { draftName = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Placement", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        FilterChip(selected = photoPlacement == "banner", onClick = { photoPlacement = "banner" }, label = { Text("Top banner") })
                        FilterChip(selected = photoPlacement == "inline", onClick = { photoPlacement = "inline" }, label = { Text("Inline card") })
                    }
                    Text("Widget shape", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("16:9", "4:3", "1:1", "3:4").forEach { ratio ->
                            FilterChip(selected = photoAspect == ratio, onClick = { photoAspect = ratio }, label = { Text(ratio) })
                        }
                    }
                    Text("Slideshow interval · ${photoInterval}s", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(3, 5, 10, 30).forEach { seconds ->
                            FilterChip(selected = photoInterval == seconds, onClick = { photoInterval = seconds }, label = { Text("${seconds}s") })
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Automatic slideshow", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            Text("Cycle through imported photos automatically", fontSize = 10.sp, color = widgetMuted)
                        }
                        Switch(checked = photoSlideshow, onCheckedChange = { photoSlideshow = it })
                    }
                    Text("Photos stay stored privately on this device. These settings are independent for each tab.", fontSize = 10.sp, color = widgetMuted)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    photoName = draftName.ifBlank { "$tabName Photos" }
                    prefs.edit()
                        .putString("photo_widget_name_$tabKey", photoName)
                        .putInt("photo_interval_$tabKey", photoInterval)
                        .putString("photo_aspect_$tabKey", photoAspect)
                        .putString("photo_placement_$tabKey", photoPlacement)
                        .putBoolean("photo_slideshow_$tabKey", photoSlideshow)
                        .apply()
                    showPhotoDesigner = false
                }) { Text("Save design") }
            },
            dismissButton = { TextButton(onClick = { showPhotoDesigner = false }) { Text("Cancel") } }
        )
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
                                widgetOrder = (widgetOrder.filter { it in next } + tabWidgetOptions.map { it.id }.filter { it in next && it !in widgetOrder })
                                prefs.edit().putStringSet("widgets_$tabKey", next).putString("widget_order_$tabKey", widgetOrder.joinToString(",")).apply()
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
                                    widgetOrder = (widgetOrder.filter { it in next } + tabWidgetOptions.map { it.id }.filter { it in next && it !in widgetOrder })
                                    prefs.edit().putStringSet("widgets_$tabKey", next).putString("widget_order_$tabKey", widgetOrder.joinToString(",")).apply()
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

    if (showLayoutEditor) {
        val ordered = widgetOrder.filter { it in selectedWidgets && it != "photos" } +
            selectedWidgets.filter { it != "photos" && it !in widgetOrder }
        AlertDialog(
            onDismissRequest = { showLayoutEditor = false },
            title = { Text("Arrange $tabName widgets") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Move widgets up or down to set their display order. Resize the cards for this tab only.", fontSize = 12.sp)
                    ordered.forEachIndexed { index, id ->
                        val option = tabWidgetOptions.firstOrNull { it.id == id }
                        Row(
                            Modifier.fillMaxWidth().background(FlowCanvas, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(option?.title ?: id.replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.SemiBold)
                                Text("Position ${index + 1}", fontSize = 10.sp, color = FlowInk.copy(alpha = .6f))
                            }
                            TextButton(
                                enabled = index > 0,
                                onClick = {
                                    val next = ordered.toMutableList().apply { add(index - 1, removeAt(index)) }
                                    widgetOrder = next
                                    prefs.edit().putString("widget_order_$tabKey", next.joinToString(",")).apply()
                                },
                                contentPadding = PaddingValues(horizontal = 5.dp)
                            ) { Text("↑") }
                            TextButton(
                                enabled = index < ordered.lastIndex,
                                onClick = {
                                    val next = ordered.toMutableList().apply { add(index + 1, removeAt(index)) }
                                    widgetOrder = next
                                    prefs.edit().putString("widget_order_$tabKey", next.joinToString(",")).apply()
                                },
                                contentPadding = PaddingValues(horizontal = 5.dp)
                            ) { Text("↓") }
                        }
                    }
                    HorizontalDivider()
                    Text("Card width · $widgetWidth dp", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Slider(
                        value = widgetWidth.toFloat(),
                        onValueChange = {
                            widgetWidth = it.toInt().coerceIn(120, 260)
                            prefs.edit().putInt("widget_width_$tabKey", widgetWidth).apply()
                        },
                        valueRange = 120f..260f
                    )
                    Text("Card height · $widgetHeight dp", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Slider(
                        value = widgetHeight.toFloat(),
                        onValueChange = {
                            widgetHeight = it.toInt().coerceIn(90, 190)
                            prefs.edit().putInt("widget_height_$tabKey", widgetHeight).apply()
                        },
                        valueRange = 90f..190f
                    )
                    Text("Each tab keeps its own widget order, width, and height.", fontSize = 10.sp, color = FlowInk.copy(alpha = .62f))
                }
            },
            confirmButton = { TextButton(onClick = { showLayoutEditor = false }) { Text("Done") } }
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
}

@Composable
private fun HomeScreen(
    items: List<FlowItemEntity>,
    modelStatus: String,
    diagnostics: String,
    onImportModel: () -> Unit,
    onImportBackup: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGoogleSync: () -> Unit
) {
    val cloudMode = modelStatus.contains("Cloud AI", ignoreCase = true)
    val today = java.time.LocalDate.now()
    val zone = java.time.ZoneId.systemDefault()
    val todayItems = items.filter { !it.completed && it.dueAtMillis?.let {
        java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() == today
    } == true }.sortedBy { it.dueAtMillis }
    val upcoming = items.filter { !it.completed && it.dueAtMillis != null && it.dueAtMillis >= System.currentTimeMillis() }
        .sortedBy { it.dueAtMillis }.take(5)
    val noteCount = items.count { it.type.equals("note", true) || it.type.equals("summary", true) }
    val greeting = when (java.time.LocalTime.now().hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
    val dateLabel = today.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d"))

    FlowEntrance {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        contentPadding = PaddingValues(bottom = 32.dp, top = 4.dp)
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = Color(0xFF304A86),
                shadowElevation = 3.dp
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 23.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(greeting.uppercase(), color = Color.White.copy(alpha = .72f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                        Text("Make room for what matters.", color = Color.White, fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold)
                        Text(dateLabel, color = Color.White.copy(alpha = .78f), fontSize = 13.sp)
                        Spacer(Modifier.height(5.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Button(
                                onClick = onOpenAi,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF304A86))
                            ) { Text("✦  Ask FlowState", fontWeight = FontWeight.SemiBold) }
                            OutlinedButton(
                                onClick = onOpenGoogleSync,
                                shape = RoundedCornerShape(14.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .45f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                            ) { Text("Calendar sync") }
                        }
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(today.dayOfMonth.toString(), color = Color.White, fontSize = 54.sp, fontWeight = FontWeight.Light, lineHeight = 58.sp)
                        Text(today.format(java.time.format.DateTimeFormatter.ofPattern("MMM")).uppercase(), color = Color.White.copy(alpha = .75f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard("Due today", todayItems.size.toString(), "Items to focus on", Modifier.weight(1f), Color(0xFF4867A8))
                MetricCard("Coming up", items.count { !it.completed && it.dueAtMillis != null && it.dueAtMillis >= System.currentTimeMillis() }.toString(), "Open scheduled items", Modifier.weight(1f), Color(0xFF3D806A))
                MetricCard("Your notes", noteCount.toString(), "Saved thoughts & summaries", Modifier.weight(1f), Color(0xFF8B659F))
            }
        }
        item { HabitTrackerCard() }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Your day", color = FlowInk, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Text("A clear view of what needs your attention.", color = FlowInk.copy(alpha = .62f), fontSize = 12.sp)
                    }
                    Text("${upcoming.size} upcoming", color = FlowBlue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = FlowCard,
                    border = androidx.compose.foundation.BorderStroke(1.dp, FlowInk.copy(alpha = .07f)),
                    shadowElevation = 1.dp
                ) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                        if (upcoming.isEmpty()) {
                            Column(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("✧", color = FlowBlue, fontSize = 27.sp)
                                Text("You're all caught up.", color = FlowInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text("Your tasks and reminders will show up here.", color = FlowInk.copy(alpha = .62f), fontSize = 12.sp)
                            }
                        } else {
                            upcoming.forEachIndexed { index, item ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Surface(modifier = Modifier.size(38.dp), shape = RoundedCornerShape(13.dp), color = FlowBlue.copy(alpha = .09f)) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(if (item.type.contains("event", true)) "◷" else "✓", color = FlowBlue, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(item.title, color = FlowInk, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        Text("${item.type.replaceFirstChar { it.uppercase() }}  ·  ${item.section.replaceFirstChar { it.uppercase() }}", color = FlowInk.copy(alpha = .58f), fontSize = 11.sp)
                                    }
                                    item.dueAtMillis?.let { due ->
                                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(due)), color = FlowInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                            Text(java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(due)), color = FlowInk.copy(alpha = .58f), fontSize = 10.sp)
                                        }
                                    }
                                }
                                if (index != upcoming.lastIndex) HorizontalDivider(color = FlowInk.copy(alpha = .07f))
                            }
                        }
                    }
                }
            }
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = FlowCard,
                border = androidx.compose.foundation.BorderStroke(1.dp, FlowInk.copy(alpha = .07f))
            ) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Surface(shape = RoundedCornerShape(15.dp), color = FlowBlue.copy(alpha = .1f)) {
                        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) { Text("✦", color = FlowBlue, fontSize = 22.sp) }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("FlowState assistant", color = FlowInk, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(modelStatus, color = FlowBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (cloudMode) "Cloud assistant ready. Suggested changes always wait for your approval."
                            else "On-device assistant. Your suggested changes stay under your control.",
                            color = FlowInk.copy(alpha = .62f), fontSize = 11.sp
                        )
                    }
                    TextButton(onClick = onOpenSettings) { Text("Manage") }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onImportBackup) { Text("Restore backup") }
                if (!cloudMode) {
                    TextButton(
                        onClick = onImportModel,
                        enabled = !modelStatus.contains("Preparing", true) && !modelStatus.contains("Loading", true) &&
                            !modelStatus.contains("Warming", true) && !modelStatus.contains("Importing", true) &&
                            !modelStatus.contains("Testing", true)
                    ) { Text("Import AI model") }
                }
                TextButton(onClick = onOpenSettings) { Text("AI settings") }
            }
        }
    }
    }
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    accent: Color = FlowBlue
) {
    Surface(
        modifier = modifier.animateContentSize(),
        shape = RoundedCornerShape(22.dp),
        color = FlowCard,
        border = androidx.compose.foundation.BorderStroke(1.dp, FlowInk.copy(alpha = .07f)),
        shadowElevation = 1.dp
    ) {
        Column(Modifier.padding(horizontal = 17.dp, vertical = 15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = FlowInk.copy(alpha = .65f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Text(value, color = accent, fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp)
            Text(subtitle, color = FlowInk.copy(alpha = .58f), fontSize = 10.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SectionScreen(title: String, description: String, items: List<FlowItemEntity>) {
    val openCount = items.count { !it.completed }
    val completedCount = items.size - openCount
    val sortedItems = items.sortedWith(compareBy<FlowItemEntity> { it.completed }.thenBy { it.dueAtMillis ?: Long.MAX_VALUE })
    FlowEntrance {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 28.dp, top = 4.dp)
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = FlowCard,
                border = androidx.compose.foundation.BorderStroke(1.dp, FlowInk.copy(alpha = .07f))
            ) {
                Column(Modifier.padding(horizontal = 22.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title.uppercase(), color = FlowBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text(title, color = FlowInk, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                    Text(description, color = FlowInk.copy(alpha = .65f), fontSize = 13.sp)
                    Spacer(Modifier.height(5.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionStatPill("${openCount} open", Color(0xFF3D806A))
                        SectionStatPill("${completedCount} completed", FlowBlue)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Your items", color = FlowInk, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("${items.size} total", color = FlowInk.copy(alpha = .58f), fontSize = 11.sp)
            }
        }
        if (sortedItems.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = FlowCard,
                    border = androidx.compose.foundation.BorderStroke(1.dp, FlowInk.copy(alpha = .07f))
                ) {
                    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("✧", color = FlowBlue, fontSize = 28.sp)
                        Text("A fresh space to begin.", color = FlowInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Your saved tasks, notes and events will appear here.", color = FlowInk.copy(alpha = .62f), fontSize = 12.sp)
                    }
                }
            }
        } else {
            items(sortedItems, key = { it.id }) { item ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = FlowCard,
                    border = androidx.compose.foundation.BorderStroke(1.dp, FlowInk.copy(alpha = .06f))
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(
                            modifier = Modifier.size(36.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = if (item.completed) Color(0xFF3D806A).copy(alpha = .12f) else FlowBlue.copy(alpha = .09f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(if (item.completed) "✓" else "•", color = if (item.completed) Color(0xFF3D806A) else FlowBlue, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(item.title, color = FlowInk, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(item.type.replaceFirstChar { it.uppercase() }, color = FlowInk.copy(alpha = .58f), fontSize = 11.sp)
                        }
                        if (item.completed) {
                            Text("Done", color = Color(0xFF3D806A), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        } else {
                            item.dueAtMillis?.let { due ->
                                Text(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(due)), color = FlowBlue, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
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
private fun SectionStatPill(label: String, accent: Color) {
    Surface(shape = RoundedCornerShape(50), color = accent.copy(alpha = .1f)) {
        Text(label, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp), color = accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

