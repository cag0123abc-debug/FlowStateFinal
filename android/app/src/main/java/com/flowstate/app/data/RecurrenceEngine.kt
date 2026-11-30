package com.flowstate.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/**
 * Native recurrence domain model compatible with FlowState's legacy repeat,
 * exdates, overrides and Google RRULE representation.
 *
 * Weekday numbers intentionally match JavaScript Date.getDay(): Sunday = 0.
 */
data class RepeatRule(
    val frequency: String,
    val interval: Int = 1,
    val byWeekday: List<Int> = emptyList(),
    val byMonthDay: Int? = null,
    val setPos: Int? = null,
    val until: LocalDate? = null,
    val count: Int? = null
) {
    fun normalized(): RepeatRule = copy(
        frequency = frequency.lowercase().takeIf { it in setOf("daily", "weekly", "monthly", "yearly") } ?: "weekly",
        interval = interval.coerceAtLeast(1),
        byWeekday = byWeekday.filter { it in 0..6 }.distinct().sorted(),
        byMonthDay = byMonthDay?.coerceIn(1, 31),
        setPos = setPos?.takeIf { it in -1..5 && it != 0 },
        count = count?.takeIf { it > 0 }
    )

    fun toRRule(): String {
        val r = normalized()
        val parts = mutableListOf("FREQ=" + r.frequency.uppercase())
        if (r.interval > 1) parts += "INTERVAL=${r.interval}"
        if (r.frequency == "weekly" && r.byWeekday.isNotEmpty()) {
            parts += "BYDAY=" + r.byWeekday.joinToString(",") { DAY_CODES[it] }
        }
        if (r.frequency == "monthly") {
            if (r.byWeekday.isNotEmpty()) {
                parts += "BYDAY=" + r.byWeekday.joinToString(",") { "${r.setPos ?: 1}${DAY_CODES[it]}" }
            } else if (r.byMonthDay != null) {
                parts += "BYMONTHDAY=${r.byMonthDay}"
            }
        }
        if (r.count != null) parts += "COUNT=${r.count}"
        else if (r.until != null) parts += "UNTIL=${r.until.format(DateTimeFormatter.BASIC_ISO_DATE)}T235959Z"
        if (r.frequency == "weekly") parts += "WKST=SU"
        return parts.joinToString(";")
    }

    companion object {
        private val DAY_CODES = listOf("SU", "MO", "TU", "WE", "TH", "FR", "SA")

        fun fromRRule(value: String?): RepeatRule? {
            if (value.isNullOrBlank()) return null
            var frequency = "weekly"
            var interval = 1
            var byWeekday = emptyList<Int>()
            var byMonthDay: Int? = null
            var setPos: Int? = null
            var until: LocalDate? = null
            var count: Int? = null
            value.removePrefix("RRULE:").split(";").forEach { part ->
                val pair = part.split("=", limit = 2)
                if (pair.size != 2) return@forEach
                val key = pair[0].uppercase()
                val v = pair[1].uppercase()
                when (key) {
                    "FREQ" -> frequency = when (v) {
                        "DAILY" -> "daily"
                        "WEEKLY" -> "weekly"
                        "MONTHLY" -> "monthly"
                        "YEARLY" -> "yearly"
                        else -> frequency
                    }
                    "INTERVAL" -> interval = v.toIntOrNull() ?: 1
                    "COUNT" -> count = v.toIntOrNull()
                    "UNTIL" -> {
                        val date = v.take(8)
                        until = runCatching { LocalDate.parse(date, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()
                    }
                    "BYMONTHDAY" -> byMonthDay = v.toIntOrNull()
                    "BYDAY" -> {
                        val codes = DAY_CODES
                        val days = mutableListOf<Int>()
                        v.split(",").forEach dayLoop@ { token ->
                            val match = Regex("^(-?\\d)?([A-Z]{2})$").matchEntire(token) ?: return@dayLoop
                            val day = codes.indexOf(match.groupValues[2])
                            if (day >= 0) days += day
                            match.groupValues[1].toIntOrNull()?.let { setPos = it }
                        }
                        byWeekday = days
                    }
                }
            }
            return RepeatRule(frequency, interval, byWeekday, byMonthDay, setPos, until, count).normalized()
        }

        fun fromLegacyJson(item: JSONObject): RepeatRule? {
            val raw = item.optJSONObject("repeat") ?: return null
            val weekdays = raw.optJSONArray("byWeekday")?.toIntList().orEmpty()
            val until = raw.optString("until").takeIf { it.isNotBlank() }?.let(::parseDate)
            return RepeatRule(
                frequency = raw.optString("freq", "weekly"),
                interval = raw.optInt("interval", 1),
                byWeekday = weekdays,
                byMonthDay = raw.optInt("byMonthDay").takeIf { raw.has("byMonthDay") && !raw.isNull("byMonthDay") },
                setPos = raw.optInt("setPos").takeIf { raw.has("setPos") && !raw.isNull("setPos") },
                until = until,
                count = raw.optInt("count").takeIf { raw.has("count") && !raw.isNull("count") }
            ).normalized()
        }

        private fun parseDate(value: String): LocalDate? = runCatching { LocalDate.parse(value.take(10)) }.getOrNull()

        private fun JSONArray.toIntList(): List<Int> = (0 until length()).mapNotNull { optInt(it, Int.MIN_VALUE).takeIf { n -> n != Int.MIN_VALUE } }
    }
}

data class OccurrenceOverride(
    val due: LocalDateTime? = null,
    val skipped: Boolean = false
)

data class CalendarOccurrence(
    /** Original series date, even when this occurrence has been moved. */
    val originalDate: LocalDate,
    val dateTime: LocalDateTime,
    val isOverride: Boolean
)

data class RecurringSeries(
    val anchor: LocalDateTime,
    val rule: RepeatRule? = null,
    val excludedDates: Set<LocalDate> = emptySet(),
    val overrides: Map<LocalDate, OccurrenceOverride> = emptyMap()
) {
    /**
     * Expands a bounded date range. COUNT is applied to generated series dates
     * before EXDATE/skip overrides, matching the legacy recurrence engine.
     */
    fun occurrences(
        from: LocalDateTime,
        through: LocalDateTime,
        maxGenerated: Int = 2000
    ): List<CalendarOccurrence> {
        if (through < from || maxGenerated <= 0) return emptyList()
        val dates = generateDates(maxGenerated)
        return dates.mapNotNull { date ->
            if (date in excludedDates) return@mapNotNull null
            val override = overrides[date]
            if (override?.skipped == true) return@mapNotNull null
            val base = date.atTime(anchor.toLocalTime())
            val actual = override?.due ?: base
            if (actual < from || actual > through) null
            else CalendarOccurrence(date, actual, override?.due != null)
        }.sortedBy { it.dateTime }
    }

    fun skip(date: LocalDate): RecurringSeries =
        copy(excludedDates = excludedDates + date, overrides = overrides - date)

    fun move(date: LocalDate, newDateTime: LocalDateTime): RecurringSeries =
        copy(overrides = overrides + (date to OccurrenceOverride(due = newDateTime)))

    fun truncateBefore(date: LocalDate): RecurringSeries {
        val end = date.minusDays(1)
        val updated = (rule ?: return this).copy(until = end, count = null)
        return copy(rule = updated)
    }

    private fun generateDates(maxGenerated: Int): List<LocalDate> {
        val r = rule?.normalized() ?: return listOf(anchor.toLocalDate())
        val start = anchor.toLocalDate()
        val out = mutableListOf<LocalDate>()

        fun add(date: LocalDate) {
            if (date < start || (r.until != null && date > r.until)) return
            if (out.size < (r.count ?: maxGenerated) && out.size < maxGenerated) out += date
        }

        when (r.frequency) {
            "daily" -> {
                var i = 0
                while (out.size < (r.count ?: maxGenerated) && out.size < maxGenerated) {
                    val date = start.plusDays(i.toLong() * r.interval)
                    if (r.until != null && date > r.until) break
                    add(date)
                    i++
                }
            }
            "weekly" -> {
                val weekdays = r.byWeekday.ifEmpty { listOf(jsWeekday(start)) }
                val sunday = start.minusDays(jsWeekday(start).toLong())
                var week = 0
                while (out.size < (r.count ?: maxGenerated) && out.size < maxGenerated) {
                    val weekStart = sunday.plusWeeks(week.toLong() * r.interval)
                    if (r.until != null && weekStart > r.until && weekdays.all { weekStart.plusDays(it.toLong()) > r.until }) break
                    weekdays.forEach { day ->
                        val date = weekStart.plusDays(day.toLong())
                        if (date >= start && (r.until == null || date <= r.until)) add(date)
                    }
                    week++
                    if (week > maxGenerated * 2) break
                }
            }
            "monthly" -> {
                var monthIndex = 0
                while (out.size < (r.count ?: maxGenerated) && out.size < maxGenerated) {
                    val month = YearMonth.from(start).plusMonths(monthIndex.toLong() * r.interval)
                    if (r.until != null && month.atDay(1) > r.until) break
                    val candidates = when {
                        r.byWeekday.isNotEmpty() -> r.byWeekday.mapNotNull { nthWeekday(month, it, r.setPos ?: 1) }
                        r.byMonthDay != null -> listOf(month.atDay(r.byMonthDay.coerceAtMost(month.lengthOfMonth())))
                        else -> listOf(month.atDay(start.dayOfMonth.coerceAtMost(month.lengthOfMonth())))
                    }
                    candidates.sorted().forEach(::add)
                    monthIndex++
                    if (monthIndex > maxGenerated * 2) break
                }
            }
            "yearly" -> {
                var yearOffset = 0
                while (out.size < (r.count ?: maxGenerated) && out.size < maxGenerated) {
                    val month = YearMonth.of(start.year + yearOffset * r.interval, start.month)
                    val date = month.atDay(start.dayOfMonth.coerceAtMost(month.lengthOfMonth()))
                    if (r.until != null && date > r.until) break
                    add(date)
                    yearOffset++
                }
            }
        }
        return out.distinct().sorted()
    }

    companion object {
        fun fromLegacyJson(item: JSONObject): RecurringSeries? {
            val due = parseDateTime(item.optString("due")) ?: return null
            val rule = RepeatRule.fromLegacyJson(item)
            val exdates = item.optJSONArray("exdates")?.let { array ->
                (0 until array.length()).mapNotNull { parseDate(array.optString(it)) }.toSet()
            }.orEmpty()
            val overrides = mutableMapOf<LocalDate, OccurrenceOverride>()
            item.optJSONObject("overrides")?.let { objectValue ->
                val keys = objectValue.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val date = parseDate(key) ?: continue
                    val value = objectValue.optJSONObject(key) ?: continue
                    overrides[date] = OccurrenceOverride(
                        due = parseDateTime(value.optString("due")),
                        skipped = value.optBoolean("skipped", false)
                    )
                }
            }
            return RecurringSeries(due, rule, exdates, overrides)
        }

        private fun jsWeekday(date: LocalDate): Int = date.dayOfWeek.value % 7

        private fun nthWeekday(month: YearMonth, jsDay: Int, position: Int): LocalDate? {
            val target = DayOfWeek.of(if (jsDay == 0) 7 else jsDay)
            if (position == -1) {
                val last = month.atEndOfMonth()
                return last.minusDays(((last.dayOfWeek.value - target.value + 7) % 7).toLong())
            }
            if (position !in 1..5) return null
            val first = month.atDay(1)
            val offset = (target.value - first.dayOfWeek.value + 7) % 7
            val result = first.plusDays((offset + (position - 1) * 7).toLong())
            return result.takeIf { it.month == month.month }
        }

        private fun parseDate(value: String?): LocalDate? {
            if (value.isNullOrBlank()) return null
            return runCatching { LocalDate.parse(value.take(10)) }.getOrNull()
        }

        private fun parseDateTime(value: String?): LocalDateTime? {
            if (value.isNullOrBlank()) return null
            // Legacy backups may encode due dates as epoch milliseconds.
            value.toLongOrNull()?.let { millis ->
                return runCatching {
                    java.time.Instant.ofEpochMilli(millis)
                        .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                }.getOrNull()
            }
            return runCatching { LocalDateTime.parse(value.take(19)) }.getOrNull()
                ?: runCatching { java.time.Instant.parse(value).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime() }.getOrNull()
                ?: parseDate(value)?.atTime(9, 0)
        }
    }
}
