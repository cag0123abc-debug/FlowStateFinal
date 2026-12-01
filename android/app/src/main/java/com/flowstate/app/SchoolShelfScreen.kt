package com.flowstate.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowstate.app.data.FlowClassEntity
import com.flowstate.app.data.FlowItemEntity
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

private data class ShelfBookmark(val id: String, val label: String, val color: String)
private data class ShelfPageEntry(val id: String?, val title: String, val body: String = "", val dueAtMillis: Long? = null, val completed: Boolean = false)
private data class ShelfStyle(val color: String, val art: String, val coverBase64: String?, val bookmarks: List<ShelfBookmark>)

private val shelfColors = listOf("#2E7D5B", "#7A3E9D", "#B5472C", "#315C9B", "#A36A27", "#39434D", "#B65D78", "#4D6D72")
private val defaultBookmarks = listOf(
    ShelfBookmark("assignments", "Assignments", "#D89A21"),
    ShelfBookmark("notes", "Notes", "#B94D78"),
    ShelfBookmark("summaries", "Summaries", "#7A5AA6"),
    ShelfBookmark("tests", "Tests", "#3D68B2"),
    ShelfBookmark("grades", "Grades", "#3D806A")
)

private fun parseShelfColor(value: String?, fallback: String): String {
    val raw = value?.trim().orEmpty()
    return if (raw.matches(Regex("#[0-9a-fA-F]{6}"))) raw else fallback
}

private fun shelfStyle(entity: FlowClassEntity): ShelfStyle {
    val json = runCatching { JSONObject(entity.legacyJson) }.getOrElse { JSONObject() }
    val color = parseShelfColor(json.optString("bookColor", json.optString("color", null)), shelfColors[entity.sortOrder.mod(shelfColors.size)])
    val raw = json.optJSONArray("bookmarks")
    val parsedBookmarks = if (raw == null) defaultBookmarks else
        (0 until raw.length()).mapNotNull { index ->
            val value = raw.optJSONObject(index) ?: return@mapNotNull null
            ShelfBookmark(
                value.optString("id").ifBlank { "page-$index" },
                value.optString("label", "Page").ifBlank { "Page" },
                parseShelfColor(value.optString("color", null), shelfColors[index.mod(shelfColors.size)])
            )
        }.ifEmpty { defaultBookmarks }
    val isLegacyDefaultSet = parsedBookmarks.size == 3 &&
        parsedBookmarks.map { it.id }.toSet() == setOf("assignments", "notes", "grades")
    val bookmarks = if (isLegacyDefaultSet) parsedBookmarks + defaultBookmarks.filter { it.id == "summaries" || it.id == "tests" } else parsedBookmarks
    return ShelfStyle(color, json.optString("bookArt", json.optString("art", "📘")).ifBlank { "📘" }, json.optString("bookCoverBase64").takeIf { it.isNotBlank() }, bookmarks)
}

private fun saveShelfStyle(entity: FlowClassEntity, name: String, style: ShelfStyle): FlowClassEntity {
    val json = runCatching { JSONObject(entity.legacyJson) }.getOrElse { JSONObject() }
    val bookmarks = JSONArray()
    style.bookmarks.forEach { bookmarks.put(JSONObject().put("id", it.id).put("label", it.label).put("color", it.color)) }
    json.put("name", name).put("bookColor", style.color).put("bookArt", style.art).put("bookmarks", bookmarks)
    if (style.coverBase64.isNullOrBlank()) json.remove("bookCoverBase64") else json.put("bookCoverBase64", style.coverBase64)
    return entity.copy(name = name, legacyJson = json.toString())
}

private fun encodeShelfImage(context: Context, uri: android.net.Uri): String {
    val original = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        ?: error("Could not read that cover image.")
    val scale = min(1f, 640f / max(original.width, original.height).toFloat())
    val bitmap = if (scale < 1f) Bitmap.createScaledBitmap(original, (original.width * scale).toInt().coerceAtLeast(1), (original.height * scale).toInt().coerceAtLeast(1), true) else original
    val bytes = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 82, bytes)
    if (bitmap !== original) bitmap.recycle()
    if (original !== bitmap) original.recycle()
    return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
}

private fun decodeShelfImage(base64: String?): androidx.compose.ui.graphics.ImageBitmap? {
    if (base64.isNullOrBlank()) return null
    return runCatching {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

@Composable
fun SchoolShelfScreen(
    classes: List<FlowClassEntity>,
    items: List<FlowItemEntity>,
    onAddClass: (String) -> Unit,
    onUpdateClass: (FlowClassEntity) -> Unit,
    onAddItem: (String, String, String, String, String, String, Long?) -> Unit,
    onDeleteItem: (String) -> Unit,
    onToggleItem: (FlowItemEntity) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val shelfBounds = remember { mutableStateMapOf<String, Rect>() }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var selectedBookmark by remember { mutableStateOf<String?>(null) }
    var showingClass by remember { mutableStateOf(false) }
    var customizing by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf("") }
    var draftStyle by remember { mutableStateOf<ShelfStyle?>(null) }
    var draftBookmarks by remember { mutableStateOf<List<ShelfBookmark>>(emptyList()) }
    var showAddItem by remember { mutableStateOf(false) }
    var draftItemTitle by remember { mutableStateOf("") }
    var draftItemBody by remember { mutableStateOf("") }
    var draftItemDueAt by remember { mutableStateOf<Long?>(null) }
    val pull = remember { Animatable(0f) }
    val turn = remember { Animatable(0f) }
    val coverOpen = remember { Animatable(0f) }
    val currentClass = classes.firstOrNull { it.id == selectedId }
    val currentStyle = currentClass?.let(::shelfStyle)
    val bookWidth = 292.dp
    val bookHeight = 378.dp

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runCatching { encodeShelfImage(context, uri) }
            .onSuccess { draftStyle = draftStyle?.copy(coverBase64 = it) }
            .onFailure { android.widget.Toast.makeText(context, it.message ?: "Could not use that image.", android.widget.Toast.LENGTH_LONG).show() }
    }

    fun openBook(id: String, directBookmark: String? = null) {
        if (selectedId != null) return
        selectedId = id
        selectedBookmark = directBookmark ?: classes.firstOrNull { it.id == id }?.let { shelfStyle(it).bookmarks.firstOrNull()?.id }
        showingClass = true
        customizing = false
        showAddItem = false
        draftItemDueAt = null
        scope.launch {
            pull.snapTo(0f); turn.snapTo(0f); coverOpen.snapTo(0f)
            pull.animateTo(1f, tween(820, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            turn.animateTo(1f, tween(480, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            coverOpen.animateTo(1f, tween(820, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
    }

    fun closeBook() {
        if (selectedId == null || customizing || showAddItem) return
        scope.launch {
            coverOpen.animateTo(0f, tween(650, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            turn.animateTo(0f, tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            pull.animateTo(0f, tween(760, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            selectedId = null; selectedBookmark = null; showingClass = false
        }
    }

    BackHandler(enabled = selectedId != null && !customizing && !showAddItem) { closeBook() }

    Box(Modifier.fillMaxSize().onGloballyPositioned { rootSize = it.size }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Your school shelf", color = FlowInk, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
                Text("Pick a book to step into a class. Each one keeps its own pages.", color = FlowInk.copy(alpha = .66f), fontSize = 13.sp)
            }
            Surface(Modifier.fillMaxWidth(), color = Color(0xFF9EAFD2), shape = RoundedCornerShape(18.dp), shadowElevation = 5.dp) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
                    if (classes.isEmpty()) {
                        Column(Modifier.fillMaxWidth().height(210.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("Your shelf is waiting", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Text("Add a class to place your first book here.", color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { onAddClass("New class") }) { Text("＋ Add class") }
                        }
                    } else {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            // Use the tablet's full content width and give every row its own shelf.
                            val columns = (maxWidth / 112.dp).toInt().coerceIn(3, 8)
                            val rowHeight = 232.dp
                            val rowCount = ((classes.size + 1 + columns - 1) / columns).coerceAtLeast(1)
                            val shelfHeight = rowHeight * rowCount
                            Box(
                                Modifier.fillMaxWidth().height(shelfHeight)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color(0xFFE0E8F7), Color(0xFFB8C8E6), Color(0xFF9EAFD2))
                                        )
                                    )
                            ) {
                                Column(Modifier.fillMaxSize()) {
                                    repeat(rowCount) {
                                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomCenter) {
                                            Box(
                                                Modifier.fillMaxWidth().height(15.dp)
                                                    .background(Brush.verticalGradient(listOf(Color(0xFFEAF0FC), Color(0xFF879BC4))))
                                            )
                                        }
                                    }
                                }
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(columns),
                                    modifier = Modifier.fillMaxWidth().height(shelfHeight),
                                    userScrollEnabled = false,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(0.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    items(classes, key = { it.id }) { entity ->
                                        val style = shelfStyle(entity)
                                        Box(Modifier.fillMaxWidth().height(rowHeight - 6.dp), contentAlignment = Alignment.BottomCenter) {
                                            Box(
                                                Modifier.padding(bottom = 17.dp).width(66.dp).height(204.dp)
                                                    .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 8.dp))
                                                    .background(
                                                        Brush.horizontalGradient(
                                                            listOf(Color.Black.copy(alpha = .24f), Color(android.graphics.Color.parseColor(style.color)), Color.White.copy(alpha = .18f), Color(android.graphics.Color.parseColor(style.color)))
                                                        )
                                                    )
                                                    .clickable { openBook(entity.id) }
                                                    .onGloballyPositioned { coordinates ->
                                                        val p = coordinates.positionInRoot()
                                                        shelfBounds[entity.id] = Rect(p, androidx.compose.ui.geometry.Size(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                                                    Spacer(Modifier.fillMaxWidth().height(7.dp).background(Color.White.copy(alpha = .26f)))
                                                    Text(
                                                        entity.name,
                                                        modifier = Modifier.align(Alignment.CenterHorizontally).graphicsLayer(rotationZ = 90f).width(184.dp),
                                                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = TextOverflow.Ellipsis
                                                    )
                                                    Spacer(Modifier.fillMaxWidth().height(7.dp).background(Color.Black.copy(alpha = .2f)))
                                                }
                                            }
                                            Box(Modifier.fillMaxWidth(.78f).height(5.dp).align(Alignment.BottomCenter).background(Color(0x665B6685), RoundedCornerShape(50)))
                                        }
                                    }
                                    item {
                                        Box(Modifier.fillMaxWidth().height(rowHeight - 6.dp), contentAlignment = Alignment.Center) {
                                            OutlinedButton(
                                                onClick = { onAddClass("New class") },
                                                modifier = Modifier.width(76.dp).height(176.dp),
                                                shape = RoundedCornerShape(10.dp),
                                                border = androidx.compose.foundation.BorderStroke(1.5.dp, Color.White.copy(alpha = .78f)),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                                            ) {
                                                Text("+\nAdd\nClass", textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (classes.isNotEmpty()) Text("Tap a spine to pull its book from the shelf.", color = FlowInk.copy(alpha = .62f), fontSize = 12.sp)
        }

        if (selectedId != null && currentClass != null && currentStyle != null) {
            val rect = shelfBounds[selectedId]
            val startX = rect?.center?.x?.minus(rootSize.width / 2f) ?: 0f
            val startY = rect?.center?.y?.minus(rootSize.height / 2f) ?: 0f
            val startScaleX = if (rect != null && rootSize.width > 0) rect.width / with(density) { bookWidth.toPx() } else .2f
            val startScaleY = if (rect != null && rootSize.height > 0) rect.height / with(density) { bookHeight.toPx() } else .5f
            val image = remember(currentStyle.coverBase64) { decodeShelfImage(currentStyle.coverBase64) }
            val openWidth = bookWidth + bookWidth * coverOpen.value

            Box(Modifier.fillMaxSize().background(Color(0x990B0B12))) {
                Box(Modifier.fillMaxSize().clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null
                ) { closeBook() })

                Box(
                    Modifier.width(openWidth).height(bookHeight).align(Alignment.Center)
                        .graphicsLayer {
                            translationX = startX * (1f - pull.value)
                            translationY = startY * (1f - pull.value)
                            scaleX = startScaleX + (1f - startScaleX) * pull.value
                            scaleY = startScaleY + (1f - startScaleY) * pull.value
                            rotationY = 90f * (1f - turn.value)
                            cameraDistance = 22f * density.density
                        }
                ) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(bookWidth).fillMaxHeight()) {
                            Box(
                                Modifier.fillMaxSize()
                                    .background(Color(0xFFF8F2E7), RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                                    .border(1.dp, Color(0xFFE7DECF), RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                            )
                            if (coverOpen.value < .5f) {
                                Box(
                                    Modifier.fillMaxSize().graphicsLayer {
                                        rotationY = -180f * coverOpen.value
                                        transformOrigin = TransformOrigin(1f, .5f)
                                        cameraDistance = 28f * density.density
                                    }.clip(RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp))
                                        .background(Color(android.graphics.Color.parseColor(currentStyle.color)))
                                ) {
                                    if (image != null) {
                                        Image(bitmap = image, contentDescription = "Class cover art", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .28f)))
                                    }
                                    Column(Modifier.fillMaxSize().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        if (image == null) Text(currentStyle.art, fontSize = 76.sp)
                                        Text(currentClass.name, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                        Text("FLOWSTATE CLASS BOOK", color = Color.White.copy(alpha = .72f), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                    }
                                    Box(Modifier.fillMaxSize().padding(12.dp).border(1.dp, Color.White.copy(alpha = .3f), RoundedCornerShape(5.dp)))
                                }
                            } else {
                                Box(
                                    Modifier.fillMaxSize().graphicsLayer {
                                        rotationY = 180f * (1f - coverOpen.value)
                                        transformOrigin = TransformOrigin(1f, .5f)
                                        cameraDistance = 28f * density.density
                                    }.clip(RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp))
                                        .background(Color(0xFFF1E9D9))
                                ) {
                                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("CLASS LOG", color = FlowBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                                        Spacer(Modifier.height(12.dp))
                                        Text(currentClass.name, color = FlowInk, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                        Spacer(Modifier.height(12.dp))
                                        Box(Modifier.fillMaxWidth(.55f).height(3.dp).background(Color(android.graphics.Color.parseColor(currentStyle.color)), RoundedCornerShape(50)))
                                        Spacer(Modifier.height(12.dp))
                                        Text("Your class notes, assignments and grades.", color = FlowInk.copy(alpha = .65f), fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                    }
                                }
                            }
                        }

                        Surface(
                            Modifier.weight(1f).fillMaxHeight(),
                            color = Color(0xFFFFFDF7),
                            shape = RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp),
                            shadowElevation = 7.dp
                        ) {
                            val active = currentStyle.bookmarks.firstOrNull { it.id == selectedBookmark } ?: currentStyle.bookmarks.firstOrNull()
                            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(currentClass.name, color = FlowInk, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("CLASS WORKSPACE", color = FlowInk.copy(alpha = .5f), fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                    }
                                    TextButton(onClick = { draftName = currentClass.name; draftStyle = currentStyle; draftBookmarks = currentStyle.bookmarks; customizing = true }) { Text("Customize", fontSize = 10.sp) }
                                    TextButton(onClick = { closeBook() }) { Text("Close", fontSize = 10.sp) }
                                }
                                HorizontalDivider(color = FlowInk.copy(alpha = .12f))
                                Text(active?.label ?: "Class page", color = FlowBlue, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                val pageEntries = active?.let { shelfPageItems(currentClass, it, items) }.orEmpty()
                                if (pageEntries.isEmpty()) {
                                    Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Text("Your " + (active?.label?.lowercase() ?: "class") + " page is ready.", color = FlowInk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                        Text("Save class-specific work here. It will stay linked to " + currentClass.name + ".", color = FlowInk.copy(alpha = .58f), fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                        Spacer(Modifier.height(8.dp))
                                        Button(onClick = { draftItemTitle = ""; draftItemBody = ""; draftItemDueAt = null; showAddItem = true }) { Text("＋ Add " + (active?.label?.removeSuffix("s") ?: "item")) }
                                    }
                                } else {
                                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        pageEntries.forEach { entry ->
                                            Surface(color = Color(0xFFF3EFE7), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    if (entry.id != null && (active?.label?.contains("assign", true) == true || active?.label?.contains("homework", true) == true)) {
                                                        Checkbox(checked = entry.completed, onCheckedChange = {
                                                            items.firstOrNull { it.id == entry.id }?.let(onToggleItem)
                                                        })
                                                    }
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Text(entry.title, color = FlowInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                        if (entry.body.isNotBlank()) Text(entry.body, color = FlowInk.copy(alpha = .72f), fontSize = 11.sp)
                                                        entry.dueAtMillis?.let { due ->
                                                            Text("Due " + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(due)), color = FlowBlue, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                                        }
                                                        if (entry.completed) Text("Completed", color = Color(0xFF3D806A), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                                    }
                                                    if (entry.id != null) {
                                                        TextButton(onClick = { onDeleteItem(entry.id) }, contentPadding = PaddingValues(0.dp)) { Text("×", color = Color(0xFFB5472C), fontSize = 18.sp) }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { draftItemTitle = ""; draftItemBody = ""; draftItemDueAt = null; showAddItem = true }) { Text("＋ Add item") }
                                }
                            }
                        }
                    }

                    if (showingClass && coverOpen.value >= .98f && currentStyle.bookmarks.isNotEmpty()) {
                        Column(Modifier.align(Alignment.CenterEnd).offset(x = 13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            currentStyle.bookmarks.forEach { bookmark ->
                                val selected = bookmark.id == selectedBookmark
                                Surface(
                                    color = Color(android.graphics.Color.parseColor(bookmark.color)),
                                    shape = RoundedCornerShape(topEnd = 7.dp, bottomEnd = 7.dp),
                                    modifier = Modifier.width(34.dp).height(66.dp).clickable { selectedBookmark = bookmark.id },
                                    shadowElevation = if (selected) 5.dp else 2.dp
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(bookmark.label.take(13), modifier = Modifier.graphicsLayer(rotationZ = 90f).width(62.dp), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (customizing && draftStyle != null) {
                AlertDialog(
                    onDismissRequest = { customizing = false },
                    title = { Text("Customize class book") },
                    text = {
                        Column(Modifier.fillMaxWidth().heightIn(max = 470.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(value = draftName, onValueChange = { draftName = it }, label = { Text("Class name") }, singleLine = true)
                            Text("Book color", color = FlowInk, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                shelfColors.forEach { hex ->
                                    Surface(color = Color(android.graphics.Color.parseColor(hex)), shape = RoundedCornerShape(50), modifier = Modifier.size(30.dp).clickable { draftStyle = draftStyle?.copy(color = hex) }, border = if (draftStyle?.color == hex) androidx.compose.foundation.BorderStroke(3.dp, FlowInk) else null) {}
                                }
                            }
                            OutlinedTextField(value = draftStyle?.art.orEmpty(), onValueChange = { draftStyle = draftStyle?.copy(art = it.take(4)) }, label = { Text("Cover art emoji") }, singleLine = true)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Cover image", modifier = Modifier.weight(1f), fontSize = 12.sp, color = FlowInk)
                                TextButton(onClick = { imagePicker.launch("image/*") }) { Text("Choose image") }
                                if (!draftStyle?.coverBase64.isNullOrBlank()) TextButton(onClick = { draftStyle = draftStyle?.copy(coverBase64 = null) }) { Text("Remove") }
                            }
                            HorizontalDivider()
                            Text("Bookmarks · each one opens a class page", color = FlowInk, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            draftBookmarks.forEachIndexed { index, bookmark ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        color = Color(android.graphics.Color.parseColor(bookmark.color)),
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.size(22.dp).clickable {
                                            val currentIndex = shelfColors.indexOf(bookmark.color).coerceAtLeast(0)
                                            draftBookmarks = draftBookmarks.toMutableList().also {
                                                it[index] = bookmark.copy(color = shelfColors[(currentIndex + 1).mod(shelfColors.size)])
                                            }
                                        }
                                    ) {}
                                    OutlinedTextField(value = bookmark.label, onValueChange = { value -> draftBookmarks = draftBookmarks.toMutableList().also { it[index] = bookmark.copy(label = value) } }, modifier = Modifier.weight(1f), singleLine = true)
                                    TextButton(onClick = { draftBookmarks = draftBookmarks.filterIndexed { i, _ -> i != index } }) { Text("×") }
                                }
                            }
                            TextButton(onClick = { draftBookmarks = draftBookmarks + ShelfBookmark(UUID.randomUUID().toString(), "New page", shelfColors[draftBookmarks.size.mod(shelfColors.size)]) }) { Text("＋ Add bookmark") }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val style = draftStyle ?: return@TextButton
                            val updated = saveShelfStyle(currentClass, draftName.trim().ifBlank { currentClass.name }, style.copy(bookmarks = draftBookmarks.map { it.copy(label = it.label.trim().ifBlank { "Page" }) }))
                            onUpdateClass(updated)
                            val ids = shelfStyle(updated).bookmarks.map { it.id }
                            if (selectedBookmark == null || selectedBookmark !in ids) selectedBookmark = ids.firstOrNull()
                            customizing = false
                        }) { Text("Save") }
                    },
                    dismissButton = { TextButton(onClick = { customizing = false }) { Text("Cancel") } }
                )

            if (showAddItem && currentClass != null && currentStyle != null) {
                val activeBookmark = currentStyle.bookmarks.firstOrNull { it.id == selectedBookmark } ?: currentStyle.bookmarks.firstOrNull()
                AlertDialog(
                    onDismissRequest = { showAddItem = false },
                    title = { Text("Add to " + (activeBookmark?.label ?: "class")) },
                    text = {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = draftItemTitle,
                                onValueChange = { draftItemTitle = it },
                                label = { Text("Title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = draftItemBody,
                                onValueChange = { draftItemBody = it },
                                label = { Text(if (activeBookmark?.label?.contains("note", true) == true) "Note" else "Details (optional)") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 3,
                                maxLines = 5
                            )
                            if (activeBookmark?.label?.contains("assign", true) == true || activeBookmark?.label?.contains("test", true) == true) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        val today = java.time.LocalDate.now()
                                        android.app.DatePickerDialog(context, { _, year, month, day ->
                                            draftItemDueAt = java.time.LocalDate.of(year, month + 1, day)
                                                .atTime(23, 59).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                                        }, today.year, today.monthValue - 1, today.dayOfMonth).show()
                                    }) {
                                        Text(draftItemDueAt?.let { "Due " + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(it)) } ?: "＋ Set due date")
                                    }
                                    if (draftItemDueAt != null) TextButton(onClick = { draftItemDueAt = null }) { Text("Clear") }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val title = draftItemTitle.trim()
                            if (title.isNotBlank() && activeBookmark != null) {
                                onAddItem(currentClass.id, currentClass.name, activeBookmark.id, activeBookmark.label, title, draftItemBody.trim(), draftItemDueAt)
                                showAddItem = false
                                draftItemTitle = ""
                                draftItemBody = ""
                                draftItemDueAt = null
                            }
                        }, enabled = draftItemTitle.isNotBlank() && activeBookmark != null) { Text("Save") }
                    },
                    dismissButton = { TextButton(onClick = { showAddItem = false }) { Text("Cancel") } }
                )
            }
            }
        }
    }
}

private fun shelfPageItems(entity: FlowClassEntity, bookmark: ShelfBookmark, items: List<FlowItemEntity>): List<ShelfPageEntry> {
    val classJson = runCatching { JSONObject(entity.legacyJson) }.getOrElse { JSONObject() }
    val stored = classJson.optJSONObject("items")?.optJSONArray(bookmark.id)
    val legacyEntries = if (stored == null) emptyList() else (0 until stored.length()).mapNotNull { index ->
        stored.optString(index).takeIf(String::isNotBlank)?.let { ShelfPageEntry(null, it) }
    }
    val label = bookmark.label.lowercase()
    val nativeEntries = items.filter { item ->
        if (!item.section.equals("school", true)) return@filter false
        val meta = runCatching { JSONObject(item.legacyJson) }.getOrElse { JSONObject() }
        val linked = listOf("classId", "class_id", "class", "className", "course", "courseName", "subject")
            .any { key -> meta.optString(key).equals(entity.id, true) || meta.optString(key).equals(entity.name, true) }
        if (!linked) return@filter false
        val type = (item.type + " " + meta.optString("kind") + " " + meta.optString("type")).lowercase()
        when {
            label.contains("assign") || label.contains("homework") -> type.contains("assign") || type.contains("homework") || type.contains("task")
            label.contains("note") -> type.contains("note")
            label.contains("summary") -> type.contains("summary")
            label.contains("test") -> type.contains("test")
            label.contains("grade") -> type.contains("grade")
            else -> meta.optString("bookmarkId").equals(bookmark.id, true) || meta.optString("tab").equals(bookmark.label, true) || meta.optString("page").equals(bookmark.label, true)
        }
    }.map { item ->
        val meta = runCatching { JSONObject(item.legacyJson) }.getOrElse { JSONObject() }
        ShelfPageEntry(item.id, item.title, meta.optString("body", meta.optString("notes", meta.optString("details", meta.optString("description", "")))), item.dueAtMillis, item.completed)
    }
    return (legacyEntries + nativeEntries).distinctBy { it.id ?: it.title }
}
