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
private data class ShelfStyle(
    val color: String,
    val art: String,
    val coverBase64: String?,
    val bookmarks: List<ShelfBookmark>,
    val subtitle: String,
    val sticker: String
)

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
    return ShelfStyle(
        color = color,
        art = json.optString("bookArt", json.optString("art", "📘")).ifBlank { "📘" },
        coverBase64 = json.optString("bookCoverBase64").takeIf { it.isNotBlank() },
        bookmarks = bookmarks,
        subtitle = json.optString("bookSubtitle", "Your class workspace"),
        sticker = json.optString("bookSticker", "⭐").ifBlank { "⭐" }
    )
}

private fun saveShelfStyle(entity: FlowClassEntity, name: String, style: ShelfStyle): FlowClassEntity {
    val json = runCatching { JSONObject(entity.legacyJson) }.getOrElse { JSONObject() }
    val bookmarks = JSONArray()
    style.bookmarks.forEach { bookmarks.put(JSONObject().put("id", it.id).put("label", it.label).put("color", it.color)) }
    json.put("name", name)
        .put("bookColor", style.color)
        .put("bookArt", style.art)
        .put("bookSubtitle", style.subtitle)
        .put("bookSticker", style.sticker)
        .put("bookmarks", bookmarks)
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
        customizing = false
        showAddItem = false
        draftItemDueAt = null
        scope.launch {
            pull.snapTo(0f); turn.snapTo(0f)
            pull.animateTo(1f, tween(820, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            turn.animateTo(1f, tween(820, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
    }

    fun closeBook() {
        if (selectedId == null || customizing || showAddItem) return
        scope.launch {
            turn.animateTo(0f, tween(650, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            pull.animateTo(0f, tween(760, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            selectedId = null; selectedBookmark = null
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
                                        val spineCover = remember(style.coverBase64) { decodeShelfImage(style.coverBase64) }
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
                                                if (spineCover != null) {
                                                    Image(
                                                        bitmap = spineCover,
                                                        contentDescription = "${entity.name} binder cover",
                                                        modifier = Modifier.fillMaxSize(),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .30f)))
                                                }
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

            Box(Modifier.fillMaxSize().background(Color(0x990B0B12))) {
                Box(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) { closeBook() }
                )

                if (turn.value < .98f) {
                    // One physical cover only. Keep all lettering facing forward; no
                    // 180-degree text flip or second page layered over the cover.
                    Box(
                        Modifier.width(bookWidth).height(bookHeight).align(Alignment.Center)
                            .graphicsLayer {
                                translationX = startX * (1f - pull.value)
                                translationY = startY * (1f - pull.value)
                                val progress = pull.value
                                scaleX = startScaleX + (1f - startScaleX) * progress
                                scaleY = startScaleY + (1f - startScaleY) * progress
                                rotationY = 10f * (1f - progress)
                                cameraDistance = 24f * density.density
                            }
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(android.graphics.Color.parseColor(currentStyle.color)))
                            .border(2.dp, Color.White.copy(alpha = .35f), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (image != null) {
                            Image(
                                bitmap = image,
                                contentDescription = "Class cover art",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .34f)))
                        }
                        Column(
                            Modifier.fillMaxSize().padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            if (image == null) Text(currentStyle.art, fontSize = 76.sp)
                            Text(
                                currentClass.name,
                                color = Color.White,
                                fontSize = 23.sp,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                currentStyle.subtitle.ifBlank { "Your class workspace" },
                                color = Color.White.copy(alpha = .86f),
                                fontSize = 12.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                maxLines = 2
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "FLOWSTATE CLASS BOOK",
                                color = Color.White.copy(alpha = .76f),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            )
                        }
                        Text(
                            currentStyle.sticker,
                            modifier = Modifier.align(Alignment.TopEnd).padding(20.dp),
                            fontSize = 27.sp
                        )
                        Box(Modifier.fillMaxSize().padding(12.dp).border(1.dp, Color.White.copy(alpha = .32f), RoundedCornerShape(5.dp)))
                    }
                } else {
                    val active = currentStyle.bookmarks.firstOrNull { it.id == selectedBookmark }
                        ?: currentStyle.bookmarks.firstOrNull()
                    val pageEntries = active?.let { shelfPageItems(currentClass, it, items) }.orEmpty()
                    Surface(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        color = Color(0xFFFFFDF7),
                        shape = RoundedCornerShape(16.dp),
                        shadowElevation = 12.dp
                    ) {
                        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    color = Color(android.graphics.Color.parseColor(currentStyle.color)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) { Text(currentStyle.art, fontSize = 23.sp) }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(currentClass.name, color = FlowInk, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("CLASS WORKSPACE", color = FlowInk.copy(alpha = .52f), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                                }
                                TextButton(onClick = {
                                    draftName = currentClass.name
                                    draftStyle = currentStyle
                                    draftBookmarks = currentStyle.bookmarks
                                    customizing = true
                                }) { Text("Customize") }
                                TextButton(onClick = { closeBook() }) { Text("Close") }
                            }
                            HorizontalDivider(color = FlowInk.copy(alpha = .14f))
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                currentStyle.bookmarks.forEach { bookmark ->
                                    val selected = bookmark.id == active?.id
                                    Surface(
                                        color = if (selected) Color(android.graphics.Color.parseColor(bookmark.color)) else Color(android.graphics.Color.parseColor(bookmark.color)).copy(alpha = .14f),
                                        contentColor = if (selected) Color.White else FlowInk,
                                        shape = RoundedCornerShape(9.dp),
                                        modifier = Modifier.clickable { selectedBookmark = bookmark.id }
                                    ) {
                                        Text(
                                            bookmark.label,
                                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(active?.label ?: "Class page", color = FlowInk, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        when {
                                            active?.id == "assignments" -> "Homework and assignments for this class"
                                            active?.id == "notes" -> "Your saved class notes"
                                            active?.id == "summaries" -> "Lesson and meeting summaries"
                                            active?.id == "tests" -> "Upcoming tests and study dates"
                                            active?.id == "grades" -> "Grades and feedback"
                                            else -> "Class materials and saved work"
                                        },
                                        color = FlowInk.copy(alpha = .58f),
                                        fontSize = 11.sp
                                    )
                                }
                                Button(onClick = {
                                    draftItemTitle = ""
                                    draftItemBody = ""
                                    draftItemDueAt = null
                                    showAddItem = true
                                }) { Text("＋ Add") }
                            }
                            if (pageEntries.isEmpty()) {
                                Column(
                                    Modifier.weight(1f).fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        when (active?.id) {
                                            "assignments" -> "No assignments yet"
                                            "notes" -> "No class notes yet"
                                            "summaries" -> "No summaries yet"
                                            "tests" -> "No tests scheduled"
                                            "grades" -> "No grades recorded yet"
                                            else -> "This class page is empty"
                                        },
                                        color = FlowInk,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        "Add something here and it will stay saved to " + currentClass.name + ".",
                                        color = FlowInk.copy(alpha = .62f),
                                        fontSize = 12.sp,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    OutlinedButton(onClick = {
                                        draftItemTitle = ""
                                        draftItemBody = ""
                                        draftItemDueAt = null
                                        showAddItem = true
                                    }) { Text("＋ Add " + (active?.label?.removeSuffix("s") ?: "item")) }
                                }
                            } else {
                                Column(
                                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    pageEntries.forEach { entry ->
                                        Surface(
                                            color = Color(0xFFF3EFE7),
                                            shape = RoundedCornerShape(11.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                Modifier.fillMaxWidth().padding(12.dp),
                                                verticalAlignment = Alignment.Top,
                                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                                            ) {
                                                if (active?.id == "assignments" || active?.id == "tests") {
                                                    if (entry.id != null) {
                                                        Checkbox(
                                                            checked = entry.completed,
                                                            onCheckedChange = {
                                                                items.firstOrNull { it.id == entry.id }?.let(onToggleItem)
                                                            }
                                                        )
                                                    }
                                                }
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(entry.title, color = FlowInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                                    if (entry.body.isNotBlank()) Text(entry.body, color = FlowInk.copy(alpha = .74f), fontSize = 12.sp)
                                                    entry.dueAtMillis?.let { due ->
                                                        Text(
                                                            "Due " + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(due)),
                                                            color = FlowBlue,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    }
                                                    if (entry.completed) Text("Completed", color = Color(0xFF3D806A), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                                if (entry.id != null) {
                                                    TextButton(onClick = { onDeleteItem(entry.id) }, contentPadding = PaddingValues(0.dp)) {
                                                        Text("Delete", color = Color(0xFFB5472C), fontSize = 11.sp)
                                                    }
                                                }
                                            }
                                        }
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
                            OutlinedTextField(
                                value = draftStyle?.subtitle.orEmpty(),
                                onValueChange = { draftStyle = draftStyle?.copy(subtitle = it.take(72)) },
                                label = { Text("Cover subtitle") },
                                singleLine = true
                            )
                            Text("Cover sticker", color = FlowInk, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("⭐", "📚", "🧪", "✏️", "🎨", "🌿", "🏆", "💡", "🧠", "🎯").forEach { sticker ->
                                    FilterChip(
                                        selected = draftStyle?.sticker == sticker,
                                        onClick = { draftStyle = draftStyle?.copy(sticker = sticker) },
                                        label = { Text(sticker) }
                                    )
                                }
                            }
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
            }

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
