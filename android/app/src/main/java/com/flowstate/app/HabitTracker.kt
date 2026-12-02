package com.flowstate.app

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private data class FlowHabit(val id: String, val title: String, val days: Set<String>)

private object FlowHabitStore {
    private const val PREFS = "flowstate_legacy_habits"
    private const val KEY = "habits"
    fun load(context: Context): List<FlowHabit> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        if (raw == null) return listOf(
            FlowHabit("h_deyc", "Review DEYC Updates", emptySet()),
            FlowHabit("h_plan", "Plan Next Day", emptySet()),
            FlowHabit("h_read", "Read & Study 20m", emptySet())
        )
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val dates = o.optJSONArray("days") ?: JSONArray()
                FlowHabit(o.getString("id"), o.getString("title"), (0 until dates.length()).map { dates.getString(it) }.toSet())
            }
        }.getOrDefault(emptyList())
    }
    fun save(context: Context, habits: List<FlowHabit>) {
        val arr = JSONArray()
        habits.forEach { h ->
            arr.put(JSONObject().put("id", h.id).put("title", h.title).put("days", JSONArray().also { a -> h.days.sorted().forEach(a::put) }))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }
}

@Composable
fun HabitTrackerCard() {
    val context = LocalContext.current
    var habits by remember { mutableStateOf(FlowHabitStore.load(context)) }
    var showAdd by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    val today = LocalDate.now()
    val dates = (4 downTo 0).map { today.minusDays(it.toLong()) }
    fun toggle(habit: FlowHabit, date: LocalDate) {
        val key = date.toString()
        val next = habits.map { h ->
            if (h.id != habit.id) h else h.copy(days = if (key in h.days) h.days - key else h.days + key)
        }
        habits = next
        FlowHabitStore.save(context, next)
    }
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = FlowCard) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Daily habits", color = FlowInk, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { showAdd = true }) { Text("+ Add") }
            }
            if (habits.isEmpty()) Text("Add a habit to start building a streak.", color = FlowInk.copy(alpha = .65f))
            habits.forEach { habit ->
                val streak = remember(habit.days, today) {
                    var count = 0
                    // A current streak remains active through today even before the user checks it off.
                    var day = if (today.toString() in habit.days) today else today.minusDays(1)
                    while (day.toString() in habit.days) { count++; day = day.minusDays(1) }
                    count
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(habit.title, color = FlowInk, fontWeight = FontWeight.SemiBold)
                        if (streak > 0) Text("🔥 $streak day streak", color = FlowBlue, fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        dates.forEach { date ->
                            val key = date.toString()
                            val done = key in habit.days
                            Surface(
                                modifier = Modifier.size(42.dp).clickable { toggle(habit, date) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (done) FlowBlue else FlowCanvas
                            ) {
                                Column(verticalArrangement = Arrangement.Center, horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                    Text(if (done) "✓" else date.dayOfWeek.name.take(2).lowercase().replaceFirstChar { it.uppercase() }, color = if (done) Color.White else FlowInk, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text(date.dayOfMonth.toString(), color = if (done) Color.White else FlowInk.copy(alpha = .7f), fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add daily habit") },
            text = { OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, singleLine = true, label = { Text("Habit name") }) },
            confirmButton = {
                TextButton(onClick = {
                    val title = newTitle.trim()
                    if (title.isNotEmpty()) {
                        val next = habits + FlowHabit("habit_${System.currentTimeMillis()}", title, emptySet())
                        habits = next
                        FlowHabitStore.save(context, next)
                        newTitle = ""
                        showAdd = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}
