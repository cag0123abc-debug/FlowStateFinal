package com.flowstate.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowstate.app.data.FlowClassEntity
import com.flowstate.app.data.FlowItemEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun CommandCenterScreen(
    items: List<FlowItemEntity>,
    classes: List<FlowClassEntity>,
    onOpenAi: () -> Unit,
    onOpenCalendar: () -> Unit,
    appearanceRefresh: Int = 0
) {
    val context = LocalContext.current
    val pageBackground = remember(appearanceRefresh) { Color(LegacyAppearance.commandCenterColor(context)) }
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    val open = items.filterNot { it.completed }
    val dated = open.mapNotNull { item ->
        item.dueAtMillis?.let { millis ->
            val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
            Triple(item, date, millis)
        }
    }
    val overdue = dated.filter { it.second.isBefore(today) }.sortedBy { it.third }
    val dueToday = dated.filter { it.second == today }.sortedBy { it.third }
    val upcoming = dated.filter { !it.second.isBefore(today) }.sortedBy { it.third }
    val next = upcoming.firstOrNull()
    val completed = items.count { it.completed }
    val completion = if (items.isEmpty()) 0f else completed.toFloat() / items.size.toFloat()

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(pageBackground),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Command Center", color = FlowInk, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
                Text(today.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), color = FlowInk.copy(alpha = .62f), fontSize = 13.sp)
                Text("A clear view of what needs your attention.", color = FlowInk.copy(alpha = .72f), fontSize = 14.sp)
            }
        }
        item {
            Surface(color = FlowInk, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("YOUR NEXT STEP", color = Color.White.copy(alpha = .68f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    if (next == null) {
                        Text("You have room to plan ahead.", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Text("Nothing scheduled is waiting on a due date.", color = Color.White.copy(alpha = .72f), fontSize = 12.sp)
                    } else {
                        Text(next.first.title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        Text(
                            when {
                                next.second == today -> "Due today · " + Instant.ofEpochMilli(next.third).atZone(zone).format(DateTimeFormatter.ofPattern("h:mm a"))
                                else -> "Due " + next.second.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
                            },
                            color = Color.White.copy(alpha = .76f), fontSize = 12.sp
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onOpenAi, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF91A9F2), contentColor = FlowInk)) {
                            Text("Ask FlowState")
                        }
                        OutlinedButton(onClick = onOpenCalendar, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                            Text("Open calendar")
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                CenterMetric("Overdue", overdue.size.toString(), Color(0xFFB65362), Modifier.weight(1f))
                CenterMetric("Due today", dueToday.size.toString(), FlowBlue, Modifier.weight(1f))
                CenterMetric("Open", open.size.toString(), FlowInk, Modifier.weight(1f))
            }
        }
        if (overdue.isNotEmpty()) {
            item { CenterSectionHeading("Needs attention", "Overdue items") }
            items(overdue.take(5), key = { "overdue_" + it.first.id }) { entry ->
                CommandItemRow(entry.first, "Overdue · " + entry.second.format(DateTimeFormatter.ofPattern("MMM d")), Color(0xFFB65362))
            }
        }
        item { CenterSectionHeading("Today", "Due today") }
        if (dueToday.isEmpty()) {
            item { CenterEmptyState("Nothing due today", "Use the breathing room to get ahead or take a well-earned break.") }
        } else {
            items(dueToday.take(6), key = { "today_" + it.first.id }) { entry ->
                CommandItemRow(entry.first, Instant.ofEpochMilli(entry.third).atZone(zone).format(DateTimeFormatter.ofPattern("h:mm a")), FlowBlue)
            }
        }
        item { CenterSectionHeading("Coming up", "Your next deadlines") }
        if (upcoming.isEmpty()) {
            item { CenterEmptyState("No upcoming deadlines", "Add a task, assignment, or reminder whenever you're ready.") }
        } else {
            items(upcoming.drop(if (next != null && next.second == today) 1 else 0).take(5), key = { "upcoming_" + it.first.id }) { entry ->
                CommandItemRow(entry.first, entry.second.format(DateTimeFormatter.ofPattern("EEE, MMM d")), FlowBlue)
            }
        }
        item {
            Surface(color = FlowCard, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Overall progress", color = FlowInk, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("$completed / ${items.size}", color = FlowBlue, fontWeight = FontWeight.Bold)
                    }
                    LinearProgressIndicator(progress = { completion }, modifier = Modifier.fillMaxWidth(), color = FlowBlue, trackColor = FlowCanvas)
                    Text("${classes.size} classes and sections · ${items.count { it.type.equals("note", true) || it.type.equals("summary", true) }} saved notes", color = FlowInk.copy(alpha = .65f), fontSize = 12.sp)
                }
            }
        }
        item { HabitTrackerCard() }
    }
}

@Composable
private fun CenterMetric(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, color = FlowCard, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = FlowInk.copy(alpha = .62f), fontSize = 10.sp, maxLines = 1)
            Text(value, color = accent, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CenterSectionHeading(eyebrow: String, title: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(eyebrow.uppercase(), color = FlowBlue, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text(title, color = FlowInk, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CommandItemRow(item: FlowItemEntity, detail: String, accent: Color) {
    Surface(color = FlowCard, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Box(Modifier.size(4.dp, 38.dp).background(accent, RoundedCornerShape(4.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.title, color = FlowInk, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2)
                Text("${item.section.replaceFirstChar { it.uppercase() }} · ${item.type}", color = FlowInk.copy(alpha = .55f), fontSize = 10.sp)
            }
            Text(detail, color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun CenterEmptyState(title: String, detail: String) {
    Surface(color = FlowCard.copy(alpha = .75f), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = FlowInk, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(detail, color = FlowInk.copy(alpha = .62f), fontSize = 12.sp)
        }
    }
}
