package ir.uozlms.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar

class ScheduleTest {

    private fun t(hour: Int, minute: Int = 0) = hour * 60 + minute

    @Before
    fun setUp() {
        // Sample timetable supplied as data, as extraction would provide;
        // the app itself ships with no built-in personal schedule.
        Schedule.courses = listOf(
            Course("a", "درس الف", "theory", "book", "green"),
            Course("b", "درس ب", "lab", "flask", "gold")
        )
        Schedule.sessions = listOf(
            Session("a", Calendar.SATURDAY, t(7, 30), t(9, 30)),
            Session("b", Calendar.SATURDAY, t(13), t(14)),
            Session("a", Calendar.SUNDAY, t(7, 30), t(9, 30))
        )
    }

    @Test
    fun saturdayNoonNextIsAfternoonClass() {
        val next = Schedule.nextClass(Calendar.SATURDAY, t(12))!!
        assertEquals("b", next.session.courseId)
        assertEquals(0, next.daysAhead)
        assertFalse(next.ongoing)
    }

    @Test
    fun duringClassCountsAsOngoing() {
        val next = Schedule.nextClass(Calendar.SATURDAY, t(13, 30))!!
        assertEquals("b", next.session.courseId)
        assertTrue(next.ongoing)
    }

    @Test
    fun emptyTimetableHasNoNextClass() {
        Schedule.sessions = emptyList()
        assertNull(Schedule.nextClass(Calendar.SATURDAY, t(12)))
    }

    @Test
    fun persianDigitsAndTime() {
        assertEquals("۱۳:۰۰", Schedule.faTime(t(13)))
        assertEquals("۷:۳۰", Schedule.faTime(t(7, 30)))
    }
}
