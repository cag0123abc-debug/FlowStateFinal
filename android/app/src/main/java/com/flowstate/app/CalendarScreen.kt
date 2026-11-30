package com.flowstate.app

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

@Composable
fun CalendarScreen(items: List<FlowItemEntity>) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }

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

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Calendar", color = FlowInk, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Your events, assignments and reminders", color = FlowInk.copy(alpha = .65f), fontSize = 13.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    month = month.minusMonths(1)
                    selectedDate = month.atDay(1)
                }) { Icon(Icons.Default.ChevronLeft, contentDescription = "Previous month", tint = FlowBlue) }
                IconButton(onClick = {
                    month = month.plusMonths(1)
                    selectedDate = month.atDay(1)
                }) { Icon(Icons.Default.ChevronRight, contentDescription = "Next month", tint = FlowBlue) }
            }
        }

        Surface(color = FlowCard, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), color = FlowInk, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { month = YearMonth.now(); selectedDate = LocalDate.now() }) { Text("Today") }
                }
                Row(Modifier.fillMaxWidth()) {
                    listOf("S", "M", "T", "W", "T", "F", "S").forEach { day ->
                        Text(day, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, color = FlowInk.copy(alpha = .55f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                val firstOffset = month.atDay(1).dayOfWeek.value % 7
                val cellCount = ((firstOffset + month.lengthOfMonth() + 6) / 7) * 7
                (0 until cellCount step 7).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        (0 until 7).forEach { col ->
                            val dayNumber = row + col - firstOffset + 1
                            val date = if (dayNumber in 1..month.lengthOfMonth()) month.atDay(dayNumber) else null
                            val hasEntries = date != null && entries.any { it.occurrenceDate == date }
                            val isSelected = date == selectedDate
                            Box(
                                Modifier.weight(1f).aspectRatio(1f).padding(2.dp)
                                    .background(
                                        when {
                                            isSelected -> FlowBlue
                                            date == LocalDate.now() -> Color(0xFFE8EDF9)
                                            else -> Color.Transparent
                                        },
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable(enabled = date != null) { selectedDate = date!! },
                                contentAlignment = Alignment.Center
                            ) {
                                if (date != null) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            dayNumber.toString(),
                                            color = if (isSelected) Color.White else FlowInk,
                                            fontSize = 13.sp,
                                            fontWeight = if (isSelected || date == LocalDate.now()) FontWeight.Bold else FontWeight.Normal
                                        )
                                        if (hasEntries) {
                                            Box(Modifier.size(4.dp).background(if (isSelected) Color.White else Color(0xFFB65C78), RoundedCornerShape(50)))
                                        } else {
                                            Spacer(Modifier.size(4.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(selectedDate.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), color = FlowInk, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("${dayEntries.size} items", color = FlowInk.copy(alpha = .6f), fontSize = 12.sp)
        }
        if (dayEntries.isEmpty()) {
            Surface(color = FlowCard, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Text("A little breathing room.", color = FlowInk, fontWeight = FontWeight.SemiBold)
                    Text("Nothing scheduled for this day.", color = FlowInk.copy(alpha = .65f), fontSize = 13.sp)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                items(dayEntries) { entry ->
                    Surface(color = FlowCard, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(4.dp).height(42.dp).background(if (entry.recurring) Color(0xFFB65C78) else FlowBlue, RoundedCornerShape(4.dp)))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(entry.item.title, color = FlowInk, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${entry.item.type.replaceFirstChar { it.uppercase() }} · ${entry.item.section.replaceFirstChar { it.uppercase() }}",
                                    color = FlowInk.copy(alpha = .6f), fontSize = 11.sp
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(entry.timeLabel, color = FlowBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                if (entry.recurring) Text("Repeats", color = Color(0xFFB65C78), fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
