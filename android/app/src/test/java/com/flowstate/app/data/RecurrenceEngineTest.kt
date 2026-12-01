package com.flowstate.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RecurrenceEngineTest {
    @Test
    fun weeklySupportsMultipleWeekdaysAndCount() {
        val series = RecurringSeries(
            anchor = LocalDateTime.parse("2026-11-30T09:00"),
            rule = RepeatRule("weekly", byWeekday = listOf(3, 4, 6), count = 6)
        )
        val dates = series.occurrences(
            LocalDateTime.parse("2026-11-30T00:00"),
            LocalDateTime.parse("2026-12-20T23:59")
        ).map { it.originalDate.toString() }

        assertEquals(
            listOf("2026-12-02", "2026-12-03", "2026-12-05", "2026-12-09", "2026-12-10", "2026-12-12"),
            dates
        )
    }

    @Test
    fun monthlySupportsDayOfMonth() {
        val series = RecurringSeries(
            anchor = LocalDateTime.parse("2026-01-15T18:00"),
            rule = RepeatRule("monthly", byMonthDay = 15, count = 4)
        )
        val dates = series.occurrences(
            LocalDateTime.parse("2026-01-01T00:00"),
            LocalDateTime.parse("2026-05-01T00:00")
        ).map { it.originalDate }

        assertEquals(
            listOf(
                LocalDate.parse("2026-01-15"),
                LocalDate.parse("2026-02-15"),
                LocalDate.parse("2026-03-15"),
                LocalDate.parse("2026-04-15")
            ),
            dates
        )
    }

    @Test
    fun skippedAndMovedOccurrencesDoNotChangeTheSeries() {
        val anchor = LocalDateTime.parse("2026-12-01T09:00")
        val series = RecurringSeries(anchor, RepeatRule("daily"))
            .skip(LocalDate.parse("2026-12-02"))
            .move(LocalDate.parse("2026-12-03"), LocalDateTime.parse("2026-12-03T14:30"))

        val occurrences = series.occurrences(
            LocalDateTime.parse("2026-12-01T00:00"),
            LocalDateTime.parse("2026-12-04T23:59")
        )

        assertEquals(3, occurrences.size)
        assertEquals(LocalDate.parse("2026-12-01"), occurrences[0].originalDate)
        assertEquals(LocalDateTime.parse("2026-12-03T14:30"), occurrences[1].dateTime)
        assertTrue(occurrences[1].isOverride)
        assertEquals(LocalDate.parse("2026-12-04"), occurrences[2].originalDate)
        assertFalse(occurrences.any { it.originalDate == LocalDate.parse("2026-12-02") })
    }

    @Test
    fun monthlyDay31ClampsToLastDayOfShortMonths() {
        val series = RecurringSeries(
            LocalDateTime.parse("2026-01-31T08:15"),
            RepeatRule("monthly", byMonthDay = 31, count = 3)
        )
        val dates = series.occurrences(
            LocalDateTime.parse("2026-01-01T00:00"),
            LocalDateTime.parse("2026-04-01T00:00")
        ).map { it.originalDate.toString() }

        assertEquals(listOf("2026-01-31", "2026-02-28", "2026-03-31"), dates)
    }

    @Test
    fun googleRRuleRoundTripsWeekdayAndUntil() {
        val rule = RepeatRule(
            frequency = "weekly",
            interval = 2,
            byWeekday = listOf(1, 3, 5),
            until = LocalDate.parse("2027-01-15")
        )
        val decoded = RepeatRule.fromRRule(rule.toRRule())

        assertEquals(rule.normalized(), decoded)
    }
    @Test
    fun legacyMonthlySecondFridayUsesAnchorAndEndDate() {
        val item = org.json.JSONObject()
            .put("due", "2026-01-09T09:00")
            .put("repeat", org.json.JSONObject()
                .put("freq", "monthly")
                .put("interval", 1)
                .put("byWeekday", org.json.JSONArray(listOf(5)))
                .put("setPos", 2)
                .put("until", "2026-03-31"))
        val series = RecurringSeries.fromLegacyJson(item)!!
        val dates = series.occurrences(
            LocalDateTime.parse("2026-01-01T00:00"),
            LocalDateTime.parse("2026-04-01T00:00")
        ).map { it.originalDate.toString() }

        assertEquals(listOf("2026-01-09", "2026-02-13", "2026-03-13"), dates)
    }

}
