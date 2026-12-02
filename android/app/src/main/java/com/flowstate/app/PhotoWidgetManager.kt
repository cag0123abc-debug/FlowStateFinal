package com.flowstate.app

import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private data class PhotoWidgetConfig(
    val id: String,
    val name: String,
    val position: String,
    val interval: Int,
    val aspect: String,
    val images: List<String>
)

private object PhotoWidgetStore {
    private const val PREFS = "flowstate_tab_widgets"
    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun key(tab: String) = tab.lowercase().replace(Regex("[^a-z0-9]+"), "_")
    fun read(context: Context, tab: String): List<PhotoWidgetConfig> {
        val storageKey = "photo_widgets_${key(tab)}"
        if (!prefs(context).contains(storageKey)) {
            val legacyPaths = runCatching {
                val old = JSONArray(prefs(context).getString("photo_paths_${key(tab)}", "[]"))
                (0 until old.length()).mapNotNull { old.optString(it).takeIf { p -> p.isNotBlank() && File(p).isFile } }
            }.getOrDefault(emptyList())
            if (legacyPaths.isNotEmpty()) {
                val oldAspect = prefs(context).getString("photo_aspect_${key(tab)}", "16:9")
                val migratedAspect = when (oldAspect) { "4:3" -> "classic"; "1:1" -> "square"; "21:9" -> "banner"; else -> "landscape" }
                val migrated = listOf(PhotoWidgetConfig(
                    id = UUID.randomUUID().toString(),
                    name = prefs(context).getString("photo_widget_name_${key(tab)}", "$tab Photos") ?: "$tab Photos",
                    position = "top",
                    interval = prefs(context).getInt("photo_interval_${key(tab)}", 5).coerceIn(3, 60),
                    aspect = migratedAspect,
                    images = legacyPaths
                ))
                save(context, tab, migrated)
                prefs(context).edit().remove("photo_paths_${key(tab)}").apply()
            }
        }
        val raw = prefs(context).getString(storageKey, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val images = item.optJSONArray("images") ?: JSONArray()
                val paths = (0 until images.length()).mapNotNull { images.optString(it).takeIf { p -> p.isNotBlank() && File(p).isFile } }
                PhotoWidgetConfig(
                    id = item.optString("id", UUID.randomUUID().toString()),
                    name = item.optString("name", "Photo Widget"),
                    position = item.optString("position", "top"),
                    interval = item.optInt("interval", 5).coerceIn(3, 60),
                    aspect = item.optString("aspect", "landscape"),
                    images = paths
                )
            }
        }.getOrDefault(emptyList())
    }
    fun save(context: Context, tab: String, widgets: List<PhotoWidgetConfig>) {
        val array = JSONArray()
        widgets.forEach { widget ->
            array.put(JSONObject()
                .put("id", widget.id)
                .put("name", widget.name)
                .put("position", widget.position)
                .put("interval", widget.interval)
                .put("aspect", widget.aspect)
                .put("images", JSONArray(widget.images)))
        }
        prefs(context).edit().putString("photo_widgets_${key(tab)}", array.toString()).apply()
    }
    fun deleteImages(context: Context, paths: List<String>) {
        val root = File(context.filesDir, "photo_widgets").canonicalFile
        paths.forEach { path ->
            runCatching {
                val file = File(path).canonicalFile
                if (file.path.startsWith(root.path + File.separator)) file.delete()
            }
        }
    }
}

private fun photoPositionLabel(position: String): String = when (position) {
    "left_top" -> "Left column · above tasks"
    "left_bottom" -> "Left column · below tasks"
    "right_top" -> "Right column · above calendar"
    "right_bottom" -> "Right column · below calendar"
    else -> "Top banner · full width"
}

private fun photoAspectRatio(aspect: String): Float = when (aspect) {
    "classic" -> 4f / 3f
    "square" -> 1f
    "banner" -> 21f / 9f
    "compact" -> 2.5f
    else -> 16f / 9f
}

@Composable
internal fun PhotoWidgetManager(
    tabName: String,
    openRequest: Boolean,
    onRequestHandled: () -> Unit,
    onWidgetsChanged: () -> Unit
) {
    val context = LocalContext.current
    var widgets by remember(tabName) { mutableStateOf(PhotoWidgetStore.read(context, tabName)) }
    var showManager by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PhotoWidgetConfig?>(null) }
    var draftName by remember { mutableStateOf("") }
    var draftPosition by remember { mutableStateOf("top") }
    var draftInterval by remember { mutableStateOf(5) }
    var draftAspect by remember { mutableStateOf("landscape") }
    var draftImages by remember { mutableStateOf(emptyList<String>()) }
    var pendingImageLoad by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<PhotoWidgetConfig?>(null) }

    LaunchedEffect(openRequest, tabName) {
        if (openRequest) {
            widgets = PhotoWidgetStore.read(context, tabName)
            showManager = true
            onRequestHandled()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            pendingImageLoad = true
            val tabKey = PhotoWidgetStore.key(tabName)
            val selectedUris = uris.toList()
            // File copying is performed off the UI thread; paths are private to this app.
            val thread = Thread {
                val folder = File(context.filesDir, "photo_widgets/$tabKey").apply { mkdirs() }
                val copied = selectedUris.mapNotNull { uri ->
                    runCatching {
                        val mime = context.contentResolver.getType(uri).orEmpty()
                        val ext = mime.substringAfter("/", "jpg").substringBefore("+")
                            .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif") } ?: "jpg"
                        val target = File(folder, "${UUID.randomUUID()}.jpg")
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        val boundsStream = context.contentResolver.openInputStream(uri)
                            ?: error("Could not open selected photo")
                        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
                        val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1600)
                        val imageStream = context.contentResolver.openInputStream(uri)
                            ?: error("Could not reopen selected photo")
                        val bitmap = imageStream.use {
                            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                        } ?: error("Could not decode selected photo")
                        target.outputStream().use { output ->
                            if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, output)) error("Could not compress selected photo")
                        }
                        bitmap.recycle()
                        target.absolutePath
                    }.getOrNull()
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    draftImages = (draftImages + copied).distinct()
                    pendingImageLoad = false
                }
            }
            thread.start()
        }
    }

    fun beginEditor(existing: PhotoWidgetConfig?) {
        editing = existing
        draftName = existing?.name ?: "$tabName Photos"
        draftPosition = existing?.position ?: "top"
        draftInterval = existing?.interval ?: 5
        draftAspect = existing?.aspect ?: "landscape"
        draftImages = existing?.images ?: emptyList()
        showEditor = true
    }

    fun cancelEditor() {
        val retained = editing?.images.orEmpty().toSet()
        PhotoWidgetStore.deleteImages(context, draftImages.filterNot { it in retained })
        editing = null
        showEditor = false
        draftImages = emptyList()
    }

    if (showManager) {
        AlertDialog(
            onDismissRequest = { showManager = false; editing = null },
            title = { Text("Photo Widgets · $tabName", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Create and manage multiple photo widgets. Each widget has its own photos, placement, shape, and slideshow speed.", fontSize = 12.sp, color = FlowInk.copy(alpha = .72f))
                    if (widgets.isEmpty()) {
                        Text("No photo widgets created yet.", fontSize = 12.sp, color = FlowInk.copy(alpha = .65f))
                    }
                    widgets.forEach { widget ->
                        Surface(color = FlowCard, shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                            Row(Modifier.fillMaxWidth().padding(9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                val thumb = remember(widget.images.firstOrNull()) {
                                    widget.images.firstOrNull()?.let { path ->
                                        runCatching {
                                            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                            BitmapFactory.decodeFile(path, opts)
                                            val sample = maxOf(1, maxOf(opts.outWidth, opts.outHeight) / 180)
                                            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                                        }.getOrNull()
                                    }
                                }
                                if (thumb != null) {
                                    Image(thumb, contentDescription = widget.name, modifier = Modifier.size(58.dp), contentScale = ContentScale.Crop)
                                } else {
                                    Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) { Text("🖼️", fontSize = 24.sp) }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(widget.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text("${widget.images.size} photos · every ${widget.interval}s", fontSize = 10.sp, color = FlowInk.copy(alpha = .65f))
                                    Text("${photoPositionLabel(widget.position)} · ${widget.aspect}", fontSize = 10.sp, color = FlowInk.copy(alpha = .65f))
                                }
                                Column {
                                    TextButton(onClick = { beginEditor(widget) }) { Text("Edit") }
                                    TextButton(onClick = { pendingDelete = widget }) { Text("Delete", color = Color(0xFFB3261E)) }
                                }
                            }
                        }
                    }
                    TextButton(onClick = { beginEditor(null) }) { Text("＋ Create Photo Widget") }
                }
            },
            confirmButton = { TextButton(onClick = { showManager = false }) { Text("Done") } }
        )
    }

    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete photo widget?") },
            text = { Text("This removes the widget and its imported photos from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    val target = pendingDelete
                    if (target != null) {
                        widgets = widgets.filterNot { it.id == target.id }
                        PhotoWidgetStore.save(context, tabName, widgets)
                        PhotoWidgetStore.deleteImages(context, target.images)
                        onWidgetsChanged()
                    }
                    pendingDelete = null
                }) { Text("Delete", color = Color(0xFFB3261E)) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }

    if (showEditor) {
        AlertDialog(
            onDismissRequest = { cancelEditor() },
            title = { Text(if (editing == null) "New Photo Widget" else "Edit Photo Widget") },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Widget name", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    OutlinedTextField(value = draftName, onValueChange = { draftName = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Placement on page", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    listOf("top", "left_top", "left_bottom", "right_top", "right_bottom").forEach { value ->
                        FilterChip(selected = draftPosition == value, onClick = { draftPosition = value }, label = { Text(photoPositionLabel(value), fontSize = 10.sp) })
                    }
                    Text("Slideshow interval · ${draftInterval}s", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(3, 5, 10, 15, 30, 60).forEach { seconds ->
                            FilterChip(selected = draftInterval == seconds, onClick = { draftInterval = seconds }, label = { Text("${seconds}s", fontSize = 10.sp) })
                        }
                    }
                    Text("Widget shape / aspect ratio", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("landscape" to "16:9", "classic" to "4:3", "square" to "1:1", "banner" to "21:9", "compact" to "Compact").forEach { (value, label) ->
                            FilterChip(selected = draftAspect == value, onClick = { draftAspect = value }, label = { Text(label, fontSize = 10.sp) })
                        }
                    }
                    Text("Photos · ${draftImages.size}", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        draftImages.forEach { path ->
                            val preview = remember(path) {
                                runCatching {
                                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                    BitmapFactory.decodeFile(path, bounds)
                                    val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 180)
                                    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                                }.getOrNull()
                            }
                            if (preview != null) Image(preview, contentDescription = "Selected photo", modifier = Modifier.size(64.dp), contentScale = ContentScale.Crop)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { imagePicker.launch("image/*") }) { Text("＋ Add photos") }
                        Text("Select multiple images from your device", fontSize = 10.sp, color = FlowInk.copy(alpha = .65f))
                    }
                    draftImages.forEachIndexed { index, path ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(File(path).name, Modifier.weight(1f), fontSize = 10.sp, maxLines = 1)
                            TextButton(onClick = {
                                val removed = draftImages.getOrNull(index)
                                draftImages = draftImages.filterIndexed { i, _ -> i != index }
                            }) { Text("Remove") }
                        }
                    }
                    if (pendingImageLoad) Text("Importing selected photos…", fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (draftImages.isEmpty() || pendingImageLoad) return@TextButton
                    val old = editing
                    val updated = PhotoWidgetConfig(
                        id = old?.id ?: UUID.randomUUID().toString(),
                        name = draftName.trim().ifBlank { "Photo Widget" },
                        position = draftPosition,
                        interval = draftInterval.coerceIn(3, 60),
                        aspect = draftAspect,
                        images = draftImages
                    )
                    widgets = if (old == null) widgets + updated else widgets.map { if (it.id == old.id) updated else it }
                    PhotoWidgetStore.save(context, tabName, widgets)
                    if (old != null) PhotoWidgetStore.deleteImages(context, old.images.filterNot { it in draftImages })
                    onWidgetsChanged()
                    editing = null
                    showEditor = false
                    draftName = ""
                    draftImages = emptyList()
                }) { Text("Save Widget") }
            },
            dismissButton = { TextButton(onClick = { cancelEditor() }) { Text("Cancel") } }
        )
    }
}

@Composable
internal fun PhotoWidgetDisplay(tabName: String, refreshKey: Int = 0) {
    val context = LocalContext.current
    val widgets = remember(tabName, refreshKey) { PhotoWidgetStore.read(context, tabName) }
    val top = widgets.filter { it.position == "top" }
    val leftTop = widgets.filter { it.position == "left_top" }
    val rightTop = widgets.filter { it.position == "right_top" }
    val leftBottom = widgets.filter { it.position == "left_bottom" }
    val rightBottom = widgets.filter { it.position == "right_bottom" }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        top.forEach { PhotoWidgetCard(it) }
        if (leftTop.isNotEmpty() || rightTop.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) { leftTop.forEach { PhotoWidgetCard(it) } }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) { rightTop.forEach { PhotoWidgetCard(it) } }
            }
        }
        if (leftBottom.isNotEmpty() || rightBottom.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) { leftBottom.forEach { PhotoWidgetCard(it) } }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) { rightBottom.forEach { PhotoWidgetCard(it) } }
            }
        }
    }
}

@Composable
private fun PhotoWidgetCard(widget: PhotoWidgetConfig) {
    var index by remember(widget.id) { mutableStateOf(0) }
    LaunchedEffect(widget.id, widget.interval, widget.images.size) {
        if (widget.images.size > 1) {
            while (true) {
                kotlinx.coroutines.delay(widget.interval.coerceIn(3, 60) * 1000L)
                index = (index + 1) % widget.images.size
            }
        }
    }
    val path = widget.images.getOrNull(index.coerceIn(0, (widget.images.size - 1).coerceAtLeast(0)))
    val bitmap = remember(path) {
        path?.let {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(it, bounds)
                val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1400)
                BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    Surface(Modifier.fillMaxWidth().aspectRatio(photoAspectRatio(widget.aspect)), color = Color(0xFFEDE8E5), shape = RoundedCornerShape(16.dp), shadowElevation = 2.dp) {
        Box {
            if (bitmap != null) Image(bitmap, contentDescription = widget.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                Text(widget.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                if (widget.images.size > 1) Text("${index + 1} / ${widget.images.size}", color = Color.White, fontSize = 9.sp)
            }
        }
    }
}
