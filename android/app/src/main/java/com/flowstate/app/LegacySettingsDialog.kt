package com.flowstate.app

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import com.flowstate.app.data.FlowClassEntity

internal object LegacyAppearance {
    val tabs = listOf("Home", "School", "Work", "DEYC", "Personal")
    val tabKeys = listOf("home", "school", "work", "deyc", "personal")
    val tabColors = listOf(
        0xFFF5E6E1.toInt(), 0xFFF7DEDE.toInt(), 0xFFDFE7F5.toInt(),
        0xFFDCF2E2.toInt(), 0xFFE5DCF5.toInt(), 0xFFFFF8EA.toInt(),
        0xFFF0F3F8.toInt(), 0xFF20232B.toInt()
    )
    val textColors = listOf(0xFF252B45.toInt(), 0xFF202020.toInt(), 0xFF4B382F.toInt(), 0xFFFFFFFF.toInt())
    val calendarColors = listOf(
        0xFFFFFFFF.toInt(), 0xFFFFF8EA.toInt(), 0xFFF5E6E1.toInt(),
        0xFFEAF2E8.toInt(), 0xFFF0EAF8.toInt(), 0xFF202638.toInt()
    )
    private fun prefs(context: Context) =
        context.getSharedPreferences("flowstate_legacy_appearance", Context.MODE_PRIVATE)

    fun tabColor(context: Context, key: String): Int =
        prefs(context).getInt("tab_color_$key", tabColors.getOrElse(tabKeys.indexOf(key)) { tabColors[0] })

    fun tabImage(context: Context, key: String): String? =
        prefs(context).getString("tab_image_$key", null)?.takeIf { File(it).exists() }

    fun saveTabColor(context: Context, key: String, color: Int) {
        prefs(context).edit().putInt("tab_color_$key", color).apply()
    }

    fun saveTabImage(context: Context, key: String, path: String) {
        prefs(context).edit().putString("tab_image_$key", path).apply()
    }

    fun removeTabImage(context: Context, key: String) {
        prefs(context).edit().remove("tab_image_$key").apply()
    }

    fun calendarColor(context: Context): Int =
        prefs(context).getInt("calendar_background", calendarColors.first())

    fun saveCalendarColor(context: Context, color: Int) {
        prefs(context).edit().putInt("calendar_background", color).apply()
    }

    fun commandCenterColor(context: Context): Int =
        prefs(context).getInt("command_center_background", 0xFFFFFCFA.toInt())

    fun saveCommandCenterColor(context: Context, color: Int) {
        prefs(context).edit().putInt("command_center_background", color).apply()
    }

    fun globalColor(context: Context, key: String, default: Int): Int =
        prefs(context).getInt(key, default)

    fun saveGlobalColor(context: Context, key: String, value: Int) {
        prefs(context).edit().putInt(key, value).apply()
    }

    fun fontChoice(context: Context): Int = prefs(context).getInt("font_choice", 0)
    fun saveFontChoice(context: Context, value: Int) { prefs(context).edit().putInt("font_choice", value).apply() }
    fun textScale(context: Context): Float = prefs(context).getFloat("text_scale", 1f)
    fun saveTextScale(context: Context, value: Float) { prefs(context).edit().putFloat("text_scale", value).apply() }
    fun animationStyle(context: Context): Int = prefs(context).getInt("animation_style", 0)
    fun saveAnimationStyle(context: Context, value: Int) { prefs(context).edit().putInt("animation_style", value).apply() }
    fun animationSpeed(context: Context): Float = prefs(context).getFloat("animation_speed", 1f)
    fun saveAnimationSpeed(context: Context, value: Float) { prefs(context).edit().putFloat("animation_speed", value).apply() }
    fun reduceMotion(context: Context): Boolean = prefs(context).getBoolean("reduce_motion", false)
    fun saveReduceMotion(context: Context, value: Boolean) { prefs(context).edit().putBoolean("reduce_motion", value).apply() }
}

@Composable
internal fun TabBackgroundLayer(tabKey: String, refreshKey: Int = 0) {
    val context = LocalContext.current
    val color = remember(tabKey, refreshKey) { Color(LegacyAppearance.tabColor(context, tabKey)) }
    val path = remember(tabKey, refreshKey) { LegacyAppearance.tabImage(context, tabKey) }
    val animationStyle = remember(tabKey, refreshKey) { LegacyAppearance.animationStyle(context) }
    val animationSpeed = remember(tabKey, refreshKey) { LegacyAppearance.animationSpeed(context) }
    val reduceMotion = remember(tabKey, refreshKey) { LegacyAppearance.reduceMotion(context) }
    val bitmap = remember(path) {
        path?.let {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(it, bounds)
                val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1800)
                BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(Modifier.fillMaxSize().background(color)) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "Tab background photo",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = .88f
            )
        }
        if (animationStyle != 2 && !reduceMotion) {
            val transition = rememberInfiniteTransition(label = "tab-backdrop")
            val phase by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween((9000 / animationSpeed.coerceIn(.3f, 2.5f)).toInt().coerceAtLeast(1800)),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "tab-backdrop-phase"
            )
            Canvas(Modifier.fillMaxSize()) {
                val alpha = if (animationStyle == 0) .11f else .07f
                val radius = if (animationStyle == 0) size.minDimension * .13f else size.minDimension * .2f
                drawCircle(Color.White.copy(alpha = alpha), radius, Offset(size.width * (.16f + .12f * phase), size.height * (.22f + .05f * phase)))
                drawCircle(Color(0xFFB9C8F5).copy(alpha = alpha), radius * .72f, Offset(size.width * (.82f - .1f * phase), size.height * (.72f - .06f * phase)))
                if (animationStyle == 1) {
                    drawCircle(Color(0xFFFFD6C7).copy(alpha = .06f), radius * 1.25f, Offset(size.width * .53f, size.height * (.43f + .08f * phase)))
                }
            }
        }
    }
}

@Composable
internal fun LegacySettingsDialog(
    currentTab: String,
    onAppearanceChanged: () -> Unit,
    onPickPhoto: (String) -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenGoogleSync: () -> Unit,
    onOpenPhotoWidgetSettings: (String) -> Unit,
    onImportBackup: () -> Unit,
    onExportBackup: () -> Unit,
    classes: List<FlowClassEntity>,
    onAddClass: (String) -> Unit,
    onRenameClass: (FlowClassEntity, String) -> Unit,
    onDeleteClass: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember {
        mutableIntStateOf(LegacyAppearance.tabKeys.indexOf(currentTab).coerceAtLeast(0))
    }
    var tabColor by remember(selectedTab) {
        mutableIntStateOf(LegacyAppearance.tabColor(context, LegacyAppearance.tabKeys[selectedTab]))
    }
    var calendarColor by remember { mutableIntStateOf(LegacyAppearance.calendarColor(context)) }
    var commandCenterColor by remember { mutableIntStateOf(LegacyAppearance.commandCenterColor(context)) }
    var textColor by remember { mutableIntStateOf(LegacyAppearance.globalColor(context, "text_color", 0xFF252B45.toInt())) }
    var fontChoice by remember { mutableIntStateOf(LegacyAppearance.fontChoice(context)) }
    var textScale by remember { mutableStateOf(LegacyAppearance.textScale(context)) }
    var animationStyle by remember { mutableIntStateOf(LegacyAppearance.animationStyle(context)) }
    var animationSpeed by remember { mutableStateOf(LegacyAppearance.animationSpeed(context)) }
    var reduceMotion by remember { mutableStateOf(LegacyAppearance.reduceMotion(context)) }
    var newClassName by remember { mutableStateOf("") }

    val fontNames = listOf("Clean", "Serif", "Monospace", "Rounded")
    val animationNames = listOf("Soft bubbles", "Floating orbs", "Off")
    val selectedKey = LegacyAppearance.tabKeys[selectedTab]

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().height(560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("TAB BACKGROUNDS", color = FlowBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    LegacyAppearance.tabs.forEachIndexed { index, name ->
                        FilterChip(
                            selected = selectedTab == index,
                            onClick = {
                                selectedTab = index
                                tabColor = LegacyAppearance.tabColor(context, LegacyAppearance.tabKeys[index])
                            },
                            label = { Text(name, fontSize = 10.sp) }
                        )
                    }
                }
                Text("Background color · ${LegacyAppearance.tabs[selectedTab]}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                ColorSwatches(
                    values = LegacyAppearance.tabColors,
                    selected = tabColor,
                    onSelect = {
                        tabColor = it
                        LegacyAppearance.saveTabColor(context, selectedKey, it)
                        onAppearanceChanged()
                    }
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Photo background", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { onPickPhoto(selectedKey) }) { Text("Choose photo") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (LegacyAppearance.tabImage(context, selectedKey) != null) "A photo is set for this tab" else "No photo selected",
                        fontSize = 11.sp,
                        color = FlowInk.copy(alpha = .65f)
                    )
                    TextButton(onClick = {
                        LegacyAppearance.removeTabImage(context, selectedKey)
                        File(context.filesDir, "tab_backgrounds/$selectedKey.jpg").delete()
                        onAppearanceChanged()
                    }) { Text("Remove") }
                }
                HorizontalDivider()
                Text("CALENDAR BACKGROUND", color = FlowBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("Only the calendar panel changes; the tab around it keeps its own background.", fontSize = 11.sp)
                ColorSwatches(
                    values = LegacyAppearance.calendarColors,
                    selected = calendarColor,
                    onSelect = {
                        calendarColor = it
                        LegacyAppearance.saveCalendarColor(context, it)
                        onAppearanceChanged()
                    }
                )
                HorizontalDivider()
                Text("COMMAND CENTER BACKGROUND", color = FlowBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("Changes the Command Center page background independently of its cards.", fontSize = 11.sp)
                ColorSwatches(
                    values = LegacyAppearance.tabColors,
                    selected = commandCenterColor,
                    onSelect = {
                        commandCenterColor = it
                        LegacyAppearance.saveCommandCenterColor(context, it)
                        onAppearanceChanged()
                    }
                )
                HorizontalDivider()
                Text("APP APPEARANCE", color = FlowBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("Text color", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                ColorSwatches(
                    values = LegacyAppearance.textColors,
                    selected = textColor,
                    onSelect = {
                        textColor = it
                        LegacyAppearance.saveGlobalColor(context, "text_color", it)
                        onAppearanceChanged()
                    }
                )
                Text("Font: ${fontNames[fontChoice.coerceIn(fontNames.indices)]}", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    fontNames.forEachIndexed { index, name ->
                        FilterChip(selected = fontChoice == index, onClick = {
                            fontChoice = index
                            LegacyAppearance.saveFontChoice(context, index)
                            onAppearanceChanged()
                        }, label = { Text(name, fontSize = 10.sp) })
                    }
                }
                Text("Text size · ${(textScale * 100).toInt()}%", fontSize = 13.sp)
                Slider(value = textScale, onValueChange = {
                    textScale = it
                    LegacyAppearance.saveTextScale(context, it)
                    onAppearanceChanged()
                }, valueRange = .85f..1.3f)
                HorizontalDivider()
                Text("BACKGROUND ANIMATION", color = FlowBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    animationNames.forEachIndexed { index, name ->
                        FilterChip(selected = animationStyle == index, onClick = {
                            animationStyle = index
                            LegacyAppearance.saveAnimationStyle(context, index)
                            onAppearanceChanged()
                        }, label = { Text(name, fontSize = 10.sp) })
                    }
                }
                Text("Animation speed · ${"%.1f".format(animationSpeed)}×", fontSize = 13.sp)
                Slider(value = animationSpeed, onValueChange = {
                    animationSpeed = it
                    LegacyAppearance.saveAnimationSpeed(context, it)
                    onAppearanceChanged()
                }, valueRange = .3f..2.5f)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Reduce motion", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Turn off decorative movement", fontSize = 11.sp, color = FlowInk.copy(alpha = .65f))
                    }
                    Switch(checked = reduceMotion, onCheckedChange = {
                        reduceMotion = it
                        LegacyAppearance.saveReduceMotion(context, it)
                        onAppearanceChanged()
                    })
                }
                HorizontalDivider()
                Text("INTEGRATIONS & DATA", color = FlowBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                PokemonCompanionSettings(onChanged = onAppearanceChanged)
                HorizontalDivider()
                TextButton(onClick = onOpenGoogleSync) { Text("Google Calendar & reminders") }
                TextButton(onClick = { onOpenPhotoWidgetSettings(selectedKey) }) { Text("Manage Photo Widgets · ${LegacyAppearance.tabs[selectedTab]}") }
                TextButton(onClick = onOpenAiSettings) { Text("AI engine settings") }
                TextButton(onClick = onExportBackup) { Text("Export FlowState data") }
                TextButton(onClick = onImportBackup) { Text("Restore a FlowState backup") }
                HorizontalDivider()
                Text("CLASSES", color = FlowBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                classes.forEach { flowClass ->
                    var editedName by remember(flowClass.id, flowClass.name) { mutableStateOf(flowClass.name) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = editedName,
                            onValueChange = { editedName = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("Class name") }
                        )
                        TextButton(onClick = { if (editedName.isNotBlank() && editedName != flowClass.name) onRenameClass(flowClass, editedName.trim()) }) { Text("Save") }
                        TextButton(onClick = { onDeleteClass(flowClass.id) }) { Text("Delete") }
                    }
                }
                OutlinedTextField(
                    value = newClassName,
                    onValueChange = { newClassName = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("New class") }
                )
                TextButton(onClick = { if (newClassName.isNotBlank()) { onAddClass(newClassName.trim()); newClassName = "" } }) { Text("＋ Add class") }
                Text("Your existing tasks and class-linked records are retained when class settings change.", fontSize = 10.sp, color = FlowInk.copy(alpha = .6f))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun ColorSwatches(values: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        values.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { value ->
                    Surface(
                        modifier = Modifier.size(34.dp).clickable { onSelect(value) },
                        shape = RoundedCornerShape(10.dp),
                        color = Color(value),
                        border = androidx.compose.foundation.BorderStroke(
                            if (selected == value) 3.dp else 1.dp,
                            if (selected == value) FlowBlue else FlowInk.copy(alpha = .2f)
                        )
                    ) {}
                }
            }
        }
    }
}
