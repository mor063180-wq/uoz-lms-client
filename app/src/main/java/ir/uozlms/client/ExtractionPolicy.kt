package ir.uozlms.client

import java.net.URI

/**
 * Pure, conservative rules for learning the signed-in user's name and
 * courses from the LMS dashboard DOM. Unknown DOM => keep old data,
 * never guess: course lists are only replaced from dashboard-like
 * pages, and a smaller list never wipes a larger stored one elsewhere.
 */
object ExtractionPolicy {

    private val DASHBOARD_SEGMENTS = setOf(
        "dashboard", "home", "index", "class", "classes", "course", "courses",
        "onlineclass"
    )

    private val ASSET_SUFFIXES = listOf(
        ".css", ".js", ".mjs", ".png", ".jpg", ".jpeg", ".gif", ".svg",
        ".ico", ".webp", ".woff", ".woff2", ".ttf", ".map", ".json"
    )

    private val SENSITIVE_MARKERS = listOf("join", "session", "token")

    /** Path of [url] without query/fragment, or "" when unparsable. */
    fun pathOf(url: String): String =
        try { URI(url).path ?: "" } catch (e: Exception) { "" }

    /**
     * True for the dashboard root and class/course list pages. Stored known URLs (the "classes" section, the dashboard itself)
     * also count, whatever their path is, because those are the pages
     * the background sync itself loads.
     */
    fun isDashboardLike(url: String, vararg knownUrls: String): Boolean {
        val path = pathOf(url).lowercase()
        if (path.isEmpty() || path == "/") return true
        if (knownUrls.any {
                it.isNotBlank() && path == pathOf(it).lowercase()
            }
        ) {
            return true
        }
        val segments = path.split('/').filter { it.isNotEmpty() }
        return segments.any { segment ->
            segment in DASHBOARD_SEGMENTS ||
                DASHBOARD_SEGMENTS.any { segment.startsWith(it) }
        }
    }

    /**
     * A link may be stored (section or course URL) only when it carries
     * no join/session/token marker and is not a static asset. The
     * fragment is dropped; a benign query (e.g. ?id=5) is kept, but a
     * query with a sensitive parameter name drops the whole link.
     */
    fun safeStoredUrl(url: String): String? {
        val lower = url.lowercase()
        if (SENSITIVE_MARKERS.any { it in lower }) return null
        val path = pathOf(url).lowercase()
        if (path.isEmpty()) return null
        if (ASSET_SUFFIXES.any { path.endsWith(it) }) return null
        val uri = try { URI(url) } catch (e: Exception) { return null }
        val host = uri.host ?: return null
        val query = uri.rawQuery
        if (!query.isNullOrBlank()) {
            val sensitiveParams = setOf(
                "session", "sessionid", "jsessionid", "sid", "token",
                "auth", "key", "password", "join", "secret"
            )
            val names = query.split('&').map {
                it.substringBefore('=').lowercase()
            }
            if (names.any { it in sensitiveParams }) return null
        }
        return "https://" + host + (uri.rawPath ?: "") +
            if (query.isNullOrBlank()) "" else "?" + query
    }

    /** Dedupe key: path only, query/fragment ignored. */
    fun dedupeKey(url: String): String = pathOf(url).lowercase()

    /**
     * Whether a freshly extracted list may replace the stored one.
     * Empty extractions never replace; a smaller list only replaces
     * on a dashboard-like page (the user may have dropped a course).
     */
    fun mayReplaceCourses(
        newCount: Int,
        storedCount: Int,
        dashboardLike: Boolean
    ): Boolean = when {
        newCount <= 0 -> false
        storedCount <= 0 -> true
        newCount >= storedCount -> true
        else -> dashboardLike
    }

    /**
     * Cleans a greeting name captured from header/nav text only.
     * Returns null for anything that looks like page chrome rather
     * than a person's name, so the previous name is kept.
     */
    fun cleanStudentName(raw: String): String? {
        val name = raw.trim()
            .trim('،', ',', ':', '؛', '.', '!', '؟', '-', ' ')
            .removeSuffix("عزیز").trim()
        if (name.length !in 2..40) return null
        if (name.any { it.isDigit() }) return null
        val chromeWords = listOf(
            "کلاس", "درس", "سامانه", "داشبورد", "خروج", "ورود", "دانشگاه",
            "ترم", "جلسه", "تکلیف", "آزمون", "ارزیابی", "تقویم", "منو"
        )
        if (chromeWords.any { it in name }) return null
        return name
    }
}
