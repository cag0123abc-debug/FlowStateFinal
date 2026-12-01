package com.flowstate.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowstate.app.data.FlowItemEntity
import com.flowstate.app.data.RecurringSeries
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private data class CalendarEntry(
    val item: FlowItemEntity,
    val occurrenceDate: LocalDate,
    val timeLabel: String,
    val recurring: Boolean
)

private data class CalendarSurfaceChoice(val label: String, val color: Color)

private val calendarSurfaceChoices = listOf(
    CalendarSurfaceChoice("Warm paper", Color(0xFFF5E6E1)),
    CalendarSurfaceChoice("Soft cream", Color(0xFFFFF8EA)),
    CalendarSurfaceChoice("Cloud", Color(0xFFF0F3F8)),
    CalendarSurfaceChoice("Sage", Color(0xFFEAF2E8)),
    CalendarSurfaceChoice("Lavender", Color(0xFFF0EAF8)),
    CalendarSurfaceChoice("Midnight", Color(0xFF202638))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(items: List<FlowItemEntity>, appearanceRefresh: Int = 0, onAddEvent: (LocalDate) -> Unit = {}, onUpdateItem: (FlowItemEntity) -> Unit = {}, onDeleteSeries: (String) -> Unit = {}) {
    val context = LocalContext.current
    var backgroundColor by remember(appearanceRefresh) {
        mutableStateOf(
            Color(LegacyAppearance.calendarColor(context))
        )
    }
    var showBackgroundPicker by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var selectedOccurrence by remember { mutableStateOf<CalendarEntry?>(null) }
    var moveOccurrence by remember { mutableStateOf<CalendarEntry?>(null) }
    var showMovePicker by remember { mutableStateOf(false) }
    val movePickerState = rememberDatePickerState()

    val entries = remember(items, month) {
        val zone = ZoneId.systemDefault()
        val start = month.atDay(1).atStartOfDay()
        val end = month.atEndOfMonth().atTime(23, 59, 59)
        buildList {
            items.filterNot { it.completed }.forEach { item ->
                val raw = runCatching { org.json.JSONObject(item.legacyJson) }.getOrNull()
                val series = raw?.let { RecurringSeries.fromLegacyJson(it) }
                if (series?.rule != null) {
                    series.occurrences(start, end).forEach { occurrence ->
                        add(
                            CalendarEntry(
                                item = item,
                                occurrenceDate = occurrence.dateTime.toLocalDate(),
                                timeLabel = occurrence.dateTime.format(DateTimeFormatter.ofPattern("h:mm a")),
                                recurring = true
                            )
                        )
                    }
                } else {
                    item.dueAtMillis?.let { millis ->
                        val dateTime = Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
                        if (!dateTime.isBefore(start) && !dateTime.isAfter(end)) {
                            add(
                                CalendarEntry(
                                    item = item,
                                    occurrenceDate = dateTime.toLocalDate(),
                                    timeLabel = dateTime.format(DateTimeFormatter.ofPattern("h:mm a")),
                                    recurring = false
                                )
                            )
                        }
                    }
                }
            }
        }.sortedWith(compareBy<CalendarEntry> { it.occurrenceDate }.thenBy { it.timeLabel })
    }
    val dayEntries = entries.filter { it.occurrenceDate == selectedDate }
    val isDarkSurface = backgroundColor == calendarSurfaceChoices.last().color
    val foreground = if (isDarkSurface) Color(0xFFF5F6FA) else FlowInk
    val mutedForeground = foreground.copy(alpha = .62f)

    Surface(
        modifier = Modifier.fillMaxSize().padding(8.dp),
        color = backgroundColor,
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            Modifier.fillMaxSize().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("Calendar", color = foreground, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("Your month at a glance", color = mutedForeground, fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { showBackgroundPicker = true }) {
                        Text("Background", color = FlowBlue, fontSize = 12.sp)
                    }
                    IconButton(onClick = {
                        month = month.minusMonths(1)
                        selectedDate = month.atDay(1)
                    }) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous month", tint = foreground)
                    }
                    IconButton(onClick = {
                        month = month.plusMonths(1)
                        selectedDate = month.atDay(1)
                    }) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Next month", tint = foreground)
                    }
                }
            }

            Surface(
                color = if (isDarkSurface) Color(0xFF2A3349) else Color.White.copy(alpha = .78f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            month.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                            color = foreground,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(
                            onClick = {
                                month = YearMonth.now()
                                selectedDate = LocalDate.now()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text("Today", fontSize = 12.sp) }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        listOf("S", "M", "T", "W", "T", "F", "S").forEach { day ->
                            Text(
                                day,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center,
                                color = mutedForeground,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    val firstOffset = month.atDay(1).dayOfWeek.value % 7
                    val cellCount = ((firstOffset + month.lengthOfMonth() + 6) / 7) * 7
                    (0 until cellCount step 7).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            (0 until 7).forEach { col ->
                                val dayNumber = row + col - firstOffset + 1
                                val date = if (dayNumber in 1..month.lengthOfMonth()) month.atDay(dayNumber) else null
                                val eventCount = if (date == null) 0 else entries.count { it.occurrenceDate == date }
                                val isSelected = date == selectedDate
                                val isToday = date == LocalDate.now()
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(43.dp)
                                        .padding(horizontal = 2.dp, vertical = 1.dp)
                                        .background(
                                            when {
                                                isSelected -> FlowBlue
                                                isToday -> if (isDarkSurface) Color(0xFF46536F) else Color(0xFFE5EAF7)
                                                else -> Color.Transparent
                                            },
                                            RoundedCornerShape(9.dp)
                                        )
                                        .clickable(enabled = date != null) {
                                            selectedDate = date!!
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (date != null) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(1.dp)
                                        ) {
                                            Text(
                                                dayNumber.toString(),
                                                color = if (isSelected) Color.White else foreground,
                                                fontSize = 12.sp,
                                                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal
                                            )
                                            if (eventCount > 0) {
                                                Text(
                                                    if (eventCount > 9) "9+" else eventCount.toString(),
                                                    color = if (isSelected) Color.White.copy(alpha = .9f) else Color(0xFFB65C78),
                                                    fontSize = 8.sp,
                                                    lineHeight = 9.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            } else {
                                                Spacer(Modifier.height(9.dp))
                                            }
                                        }
                                        Surface(
                                            modifier = Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 1.dp)
                                                .size(17.dp).clickable {
                                                    selectedDate = date
                                                    onAddEvent(date)
                                                },
                                            color = if (isSelected) Color.White.copy(alpha = .2f) else FlowBlue.copy(alpha = .12f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text("+", color = if (isSelected) Color.White else FlowBlue, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        selectedDate.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")),
                        color = foreground,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (dayEntries.isEmpty()) "No events planned" else "${dayEntries.size} scheduled items",
                        color = mutedForeground,
                        fontSize = 11.sp
                    )
                }
                TextButton(
                    onClick = { showBackgroundPicker = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) { Text("Appearance", fontSize = 11.sp) }
            }

            if (dayEntries.isEmpty()) {
                Surface(
                    color = if (isDarkSurface) Color(0xFF2A3349) else Color.White.copy(alpha = .72f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("A little breathing room.", color = foreground, fontWeight = FontWeight.SemiBold)
                        Text("Tap another date to see its schedule.", color = mutedForeground, fontSize = 12.sp)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(bottom = 18.dp)
                ) {
                    items(dayEntries) { entry ->
                        Surface(
                            color = if (isDarkSurface) Color(0xFF2A3349) else Color.White.copy(alpha = .82f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().clickable { selectedOccurrence = entry }
                        ) {
                            Row(Modifier.padding(horizontal = 13.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.width(4.dp).height(38.dp).background(
                                        if (entry.recurring) Color(0xFFD77A99) else FlowBlue,
                                        RoundedCornerShape(4.dp)
                                    )
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(entry.item.title, color = foreground, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(
                                        "${entry.item.type.replaceFirstChar { it.uppercase() }} · ${entry.item.section.replaceFirstChar { it.uppercase() }}",
                                        color = mutedForeground,
                                        fontSize = 10.sp
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(entry.timeLabel, color = if (isDarkSurface) Color(0xFFB9C9FF) else FlowBlue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    if (entry.recurring) Text("Repeats", color = Color(0xFFD77A99), fontSize = 9.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedOccurrence?.let { entry ->
        AlertDialog(
            onDismissRequest = { selectedOccurrence = null },
            title = { Text(entry.item.title) },
            text = { Text("This is one occurrence of a recurring event. You can change just this date or remove the whole series.") },
            confirmButton = {
                TextButton(onClick = {
                    val raw = runCatching { org.json.JSONObject(entry.item.legacyJson) }.getOrElse { org.json.JSONObject() }
                    val dates = raw.optJSONArray("exdates") ?: org.json.JSONArray()
                    if ((0 until dates.length()).none { dates.optString(it) == entry.occurrenceDate.toString() }) dates.put(entry.occurrenceDate.toString())
                    raw.put("exdates", dates)
                    val overrides = raw.optJSONObject("overrides") ?: org.json.JSONObject()
                    overrides.remove(entry.occurrenceDate.toString())
                    raw.put("overrides", overrides)
                    onUpdateItem(entry.item.copy(legacyJson = raw.toString(), updatedAtMillis = System.currentTimeMillis()))
                    selectedOccurrence = null
                }) { Text("Skip this date") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { moveOccurrence = entry; selectedOccurrence = null; showMovePicker = true }) { Text("Move date") }
                    TextButton(onClick = { onDeleteSeries(entry.item.id); selectedOccurrence = null }) { Text("Delete series") }
                }
            }
        )
    }

    if (showMovePicker) {
        DatePickerDialog(
            onDismissRequest = { showMovePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val entry = moveOccurrence
                    val millis = movePickerState.selectedDateMillis
                    if (entry != null && millis != null) {
                        val raw = runCatching { org.json.JSONObject(entry.item.legacyJson) }.getOrElse { org.json.JSONObject() }
                        val series = com.flowstate.app.data.RecurringSeries.fromLegacyJson(raw)
                        val time = series?.anchor?.toLocalTime() ?: java.time.LocalTime.of(9, 0)
                        val movedDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
                        val overrides = raw.optJSONObject("overrides") ?: org.json.JSONObject()
                        overrides.put(entry.occurrenceDate.toString(), org.json.JSONObject().put("due", movedDate.atTime(time).toString()))
                        raw.put("overrides", overrides)
                        val exdates = raw.optJSONArray("exdates") ?: org.json.JSONArray()
                        val kept = org.json.JSONArray()
                        for (i in 0 until exdates.length()) if (exdates.optString(i) != entry.occurrenceDate.toString()) kept.put(exdates.optString(i))
                        raw.put("exdates", kept)
                        onUpdateItem(entry.item.copy(legacyJson = raw.toString(), updatedAtMillis = System.currentTimeMillis()))
                    }
                    showMovePicker = false
                    selectedOccurrence = null
                    moveOccurrence = null
                }) { Text("Move occurrence") }
            },
            dismissButton = { TextButton(onClick = { showMovePicker = false; moveOccurrence = null }) { Text("Cancel") } }
        ) { DatePicker(state = movePickerState) }
    }

    if (showBackgroundPicker) {
        AlertDialog(
            onDismissRequest = { showBackgroundPicker = false },
            title = { Text("Calendar background") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This setting only changes the calendar, not the tab background.", fontSize = 12.sp)
                    calendarSurfaceChoices.forEach { choice ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                backgroundColor = choice.color
                                LegacyAppearance.saveCalendarColor(context, choice.color.value.toLong().toInt())
                                showBackgroundPicker = false
                            }.padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(28.dp).background(choice.color, RoundedCornerShape(8.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(choice.label, fontSize = 14.sp)
                            Spacer(Modifier.weight(1f))
                            if (backgroundColor == choice.color) Text("✓", color = FlowBlue, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBackgroundPicker = false }) { Text("Done") }
            }
        )
    }
}
