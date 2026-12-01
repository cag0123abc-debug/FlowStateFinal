package com.flowstate.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

@Composable
fun UiSettingsDialog(prefs: UiPrefs, settings: UiSettings, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(max = 620.dp),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFFFFFCFA)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp)
                    .verticalScroll(rememberScrollState()).imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Appearance & layout", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3D5BA9))

                Text("Theme", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        UiPrefs.THEME_CLASSIC to "Classic",
                        UiPrefs.THEME_OLED to "OLED",
                        UiPrefs.THEME_SUNSET to "Sunset",
                        UiPrefs.THEME_NEON to "Neon",
                        UiPrefs.THEME_FOREST to "Forest"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = prefs.theme == key,
                            onClick = { settings.update { it.copy(theme = key) } },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }

                Text("Accent colour", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                SwatchRow(AccentSwatches, Color(prefs.accentColor)) { color ->
                    settings.update { it.copy(accentColor = color.value.toInt()) }
                }

                Text("Text colour", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { settings.update { it.copy(textColor = null) } }) { Text("Default") }
                    SwatchRow(
                        listOf(Color(0xFF252B45), Color(0xFFFFFFFF), Color(0xFF1C2D27), Color(0xFF00CCCC)),
                        prefs.textColor?.let { Color(it) }
                    ) { color -> settings.update { it.copy(textColor = color.value.toInt()) } }
                }

                Text("Text size: ${String.format("%.1f", prefs.fontScale)}x", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Slider(
                    value = prefs.fontScale,
                    onValueChange = { settings.update { p -> p.copy(fontScale = it) } },
                    valueRange = 0.8f..1.5f,
                    steps = 6
                )

                ToggleRow("Animations", prefs.animations) { settings.update { it.copy(animations = it.animations.not()) } }
                ToggleRow("Animated background", prefs.animatedBackground) {
                    settings.update { it.copy(animatedBackground = !it.animatedBackground) }
                }

                Text("Visible sections", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    UiPrefs.DEFAULT_ORDER.forEach { key ->
                        FilterChip(
                            selected = key !in prefs.hiddenSections,
                            onClick = {
                                settings.update { p ->
                                    val hidden = if (key in p.hiddenSections) p.hiddenSections - key else p.hiddenSections + key
                                    // Never allow hiding every section.
                                    if (hidden.size >= UiPrefs.DEFAULT_ORDER.size) p else p.copy(hiddenSections = hidden)
                                }
                            },
                            label = { Text(UiPrefs.SECTION_NAMES[key] ?: key, fontSize = 11.sp) }
                        )
                    }
                }

                Text("Section order", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                prefs.sectionOrder.forEachIndexed { index, key ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(UiPrefs.SECTION_NAMES[key] ?: key, modifier = Modifier.weight(1f), fontSize = 13.sp)
                        TextButton(enabled = index > 0, onClick = {
                            settings.update { p ->
                                val list = p.sectionOrder.toMutableList()
                                val other = list[index - 1]
                                list[index - 1] = key
                                list[index] = other
                                p.copy(sectionOrder = list)
                            }
                        }) { Text("↑") }
                        TextButton(enabled = index < prefs.sectionOrder.lastIndex, onClick = {
                            settings.update { p ->
                                val list = p.sectionOrder.toMutableList()
                                val other = list[index + 1]
                                list[index + 1] = key
                                list[index] = other
                                p.copy(sectionOrder = list)
                            }
                        }) { Text("↓") }
                    }
                }

                Text("Section background colours", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                UiPrefs.DEFAULT_ORDER.forEach { key ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(UiPrefs.SECTION_NAMES[key] ?: key, modifier = Modifier.weight(1f), fontSize = 12.sp)
                        SwatchRow(SectionSwatches, prefs.sectionColors[key]?.let { Color(it) }) { color ->
                            settings.update { p ->
                                val map = p.sectionColors.toMutableMap()
                                map[key] = color.value.toInt()
                                p.copy(sectionColors = map)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = { settings.reset() }) { Text("Reset style") }
                    Button(onClick = onDismiss) { Text("Done") }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = { onChange() })
    }
}

@Composable
private fun SwatchRow(colors: List<Color>, selected: Color?, onPick: (Color) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        colors.forEach { color ->
            Box(
                modifier = Modifier.size(26.dp)
                    .clip(CircleShape)
                    .background(color)
                    .then(if (selected == color) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                    .border(1.dp, Color(0xFFBBBBBB), CircleShape)
                    .clickable { onPick(color) }
            )
        }
    }
}
