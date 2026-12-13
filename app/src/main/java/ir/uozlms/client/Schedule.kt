package ir.uozlms.client

import java.util.Calendar

/** One weekly class session. [day] is a [Calendar] day-of-week constant. */
data class Session(
    val courseId: String,
    val day: Int,
    val startMin: Int,
    val endMin: Int
)

data class Course(
    val id: String,
    val name: String,
    val kind: String, // "theory" or "lab"
    val icon: String,
    val tone: String,
    val teacher: String = "",
    val code: String = "",
    val term: String = "",
    val url: String = ""
)

data class NextClass(val session: Session, val daysAhead: Int, val ongoing: Boolean)

/**
 * Pure timetable logic over data extracted from the signed-in user's own
 * LMS pages. Nothing personal is built into the app: a public client must
 * show each user only their own courses, fetched after they sign in.
 */
object Schedule {

    // No built-in timetable: this is a public client. Courses and sessions
    // come from the signed-in user's own LMS pages (see MainActivity
    // extraction) and are passed in here for next-class calculations.
    var courses: List<Course> = emptyList()
    var sessions: List<Session> = emptyList()

    fun course(id: String): Course = courses.first { it.id == id }

    fun sessionsOf(courseId: String): List<Session> =
        sessions.filter { it.courseId == courseId }
            .sortedWith(compareBy({ dayOrder(it.day) }, { it.startMin }))

    fun todaySessions(day: Int): List<Session> =
        sessions.filter { it.day == day }.sortedBy { it.startMin }

    /** Week order starting Saturday, as in the Iranian university week. */
    fun dayOrder(day: Int): Int = when (day) {
        Calendar.SATURDAY -> 0
        Calendar.SUNDAY -> 1
        Calendar.MONDAY -> 2
        Calendar.TUESDAY -> 3
        Calendar.WEDNESDAY -> 4
        Calendar.THURSDAY -> 5
        else -> 6 // Friday
    }

    fun dayName(day: Int): String = when (day) {
        Calendar.SATURDAY -> "شنبه"
        Calendar.SUNDAY -> "یکشنبه"
        Calendar.MONDAY -> "دوشنبه"
        Calendar.TUESDAY -> "سه‌شنبه"
        Calendar.WEDNESDAY -> "چهارشنبه"
        Calendar.THURSDAY -> "پنجشنبه"
        else -> "جمعه"
    }

    /**
     * The next session from [day]/[nowMin], counting a session that is
     * currently running as "now" (daysAhead 0, ongoing true).
     */
    fun nextClass(day: Int, nowMin: Int): NextClass? {
        if (sessions.isEmpty()) return null
        for (ahead in 0..7) {
            val d = ((day - 1 + ahead) % 7) + 1
            val daySessions = todaySessions(d)
            for (s in daySessions) {
                if (ahead > 0) return NextClass(s, ahead, ongoing = false)
                if (nowMin < s.endMin) {
                    return NextClass(s, 0, ongoing = nowMin >= s.startMin)
                }
            }
        }
        return null
    }

    fun faNum(value: Int): String =
        value.toString().map { c -> if (c.isDigit()) "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c }
            .joinToString("")

    fun faTime(minutes: Int): String =
        faNum(minutes / 60) + ":" + faNum(minutes % 60).padStart(2, '۰')

    /** e.g. "شنبه و یکشنبه · ۷:۳۰ تا ۹:۳۰" or per-day lines when times differ. */
    fun courseTimeLabel(courseId: String): String {
        val list = sessionsOf(courseId)
        if (list.isEmpty()) return ""
        val sameTime = list.all { it.startMin == list[0].startMin && it.endMin == list[0].endMin }
        return if (sameTime) {
            list.joinToString(" و ") { dayName(it.day) } +
                " · " + faTime(list[0].startMin) + " تا " + faTime(list[0].endMin)
        } else {
            list.joinToString(" · ") {
                dayName(it.day) + " " + faTime(it.startMin) + " تا " + faTime(it.endMin)
            }
        }
    }
}
