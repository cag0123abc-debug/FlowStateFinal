package com.flowstate.app

import com.flowstate.app.data.FlowItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class GradeTrackerTest {
    @Test
    fun averageIsWeightedByPointsRatherThanAveragingPercentages() {
        val records = listOf(
            GradeRecord("1", "math", "Math", "Quiz", "Quiz", 9.0, 10.0, "", 1L),
            GradeRecord("2", "math", "Math", "Exam", "Test", 50.0, 100.0, "", 2L)
        )
        val average = calculateGradeAverage(records)
        assertEquals(59.0, average.earned, 0.0001)
        assertEquals(110.0, average.possible, 0.0001)
        assertEquals(53.63636, average.percentage, 0.0001)
    }

    @Test
    fun extraCreditCanRaiseAverageAboveOneHundredPercent() {
        val average = calculateGradeAverage(
            listOf(GradeRecord("1", "s", "Science", "Extra credit", "Other", 12.0, 10.0, "", 1L))
        )
        assertEquals(120.0, average.percentage, 0.0001)
    }

    @Test
    fun savedGradeRoundTripsThroughExistingFlowItemEntity() {
        val original = GradeRecord("g1", "history", "History", "Unit test", "Test", 18.0, 20.0, "Good work", 1234L)
        val decoded = GradeRecord.from(original.toEntity())
        assertNotNull(decoded)
        assertEquals(original.id, decoded!!.id)
        assertEquals(original.classId, decoded.classId)
        assertEquals(original.title, decoded.title)
        assertEquals(original.earned, decoded.earned, 0.0001)
        assertEquals(original.possible, decoded.possible, 0.0001)
        assertEquals(original.notes, decoded.notes)
    }

    @Test
    fun malformedOrNonGradeItemsAreIgnored() {
        val notGrade = FlowItemEntity("n", "A note", "note", "school", null, false, 1L, 1L, "{}")
        val badGrade = FlowItemEntity("g", "Bad", "grade", "school", null, true, 1L, 1L, "{")
        assertNull(GradeRecord.from(notGrade))
        assertNull(GradeRecord.from(badGrade))
    }
}
