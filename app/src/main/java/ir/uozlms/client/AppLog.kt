package ir.uozlms.client

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Central in-app log for debugging.
 *
 * Privacy rules (hard): never log query strings, fragments, URL user-info,
 * path parameters, long/token-like path segments, cookies, passwords or
 * session values. Console messages from pages are scrubbed the same way.
 * Every line is flattened to one physical line and capped, so a page
 * cannot forge extra log entries or flood the log.
 */
object AppLog {

    private const val MAX_LINES = 800
    private const val MAX_LINE_CHARS = 400
    private const val MAX_DUMP_CHARS = 120_000
    private const val MAX_FILE_BYTES = 512 * 1024
    private val lines = ArrayDeque<String>()
    private var logFile: File? = null
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    // All file IO happens on this single background thread, in order, so
    // logging never blocks the UI thread and clear() cannot be undone by
    // an append that was queued before it.
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "app-log-writer").apply { isDaemon = true }
    }

    @Synchronized
    fun init(context: Context) {
        if (logFile != null) return
        logFile = File(context.filesDir, "app.log")
        // Load the tail of the previous session so crashes stay visible.
        try {
            logFile?.takeIf { it.exists() }?.readLines()?.takeLast(MAX_LINES)
                ?.forEach { lines.addLast(it.take(MAX_LINE_CHARS)) }
        } catch (e: Exception) {
            // Logging must never crash the app.
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            e("crash", "${thread.name}: ${error.javaClass.simpleName}: ${scrub(error.message ?: "")}")
            error.stackTrace.take(15).forEach { e("crash", "  at $it") }
            flush()
            previous?.uncaughtException(thread, error)
        }
    }

    fun d(tag: String, message: String) = add("D", tag, message)
    fun i(tag: String, message: String) = add("I", tag, message)
    fun w(tag: String, message: String) = add("W", tag, message)
    fun e(tag: String, message: String) = add("E", tag, message)

    @Synchronized
    private fun add(level: String, tag: String, message: String) {
        val line = "${timeFormat.format(Date())} $level/$tag ${scrub(message)}"
            .take(MAX_LINE_CHARS)
        lines.addLast(line)
        while (lines.size > MAX_LINES) lines.removeFirst()
        val file = logFile ?: return
        writer.execute {
            try {
                if (file.exists() && file.length() > MAX_FILE_BYTES) {
                    val tail = file.readLines().takeLast(MAX_LINES / 2)
                    file.writeText(tail.joinToString("\n", postfix = "\n"))
                }
                file.appendText(line + "\n")
            } catch (e: Exception) {
                // Ignore: in-memory copy still works.
            }
        }
    }

    /** Waits briefly for queued lines to reach disk (crash path). */
    private fun flush() {
        try {
            writer.submit { }.get(500, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            // Best effort only.
        }
    }

    @Synchronized
    fun dump(): String {
        val all = lines.joinToString("\n")
        if (all.length <= MAX_DUMP_CHARS) return all
        // Keep the most recent part, aligned to a line boundary.
        val tail = all.takeLast(MAX_DUMP_CHARS)
        val firstBreak = tail.indexOf('\n')
        return if (firstBreak >= 0) tail.substring(firstBreak + 1) else tail
    }

    /** Clears memory and file. Queued appends run before the truncate. */
    @Synchronized
    fun clear() {
        lines.clear()
        val file = logFile ?: return
        writer.execute {
            try { file.writeText("") } catch (e: Exception) { }
        }
    }

    private val BEARER = Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]+""")
    private val BASIC_AUTH = Regex("""(?i)\bBasic\s+[A-Za-z0-9+/=]{8,}""")
    private val COOKIE_HEADER = Regex(
        """(?i)\b(set-cookie|cookie)(\s*:\s*)[^\s]+(?:;\s*[A-Za-z0-9_-]+=[^\s;]+)*"""
    )
    private val URL_IN_TEXT = Regex("""https?://[^\s"'<>]+""")
    private val KEY_VALUE = Regex(
        """(?i)(["']?\b(?:jsessionid|sessionid|session|access[_-]?token|""" +
            """refresh[_-]?token|id[_-]?token|token|password|passwd|pwd|""" +
            """set-cookie|cookie|authorization|auth|secret|api[_-]?key|""" +
            """join[_-]?key)\b["']?\s*[:=]\s*)(?:"[^"]*"|'[^']*'|[^\s&,;"'}\]]+)"""
    )
    private val JWT_LIKE =
        Regex("""[A-Za-z0-9_-]{10,}(?:\.[A-Za-z0-9_-]{10,}){2,}""")
    private val LONG_TOKEN = Regex("""[A-Za-z0-9_-]{24,}""")

    /**
     * Scrubs free text (console output, exception messages, …):
     * flattens newlines, masks Bearer credentials first, reduces URLs
     * via [redactUrl], masks sensitive key-values (including JSON
     * shapes), then masks any remaining 24+ token-like run.
     */
    fun scrub(text: String): String {
        var out = text.replace(Regex("""[\r\n]+"""), " ")
        out = BEARER.replace(out, "Bearer ***")
        out = BASIC_AUTH.replace(out, "Basic ***")
        out = COOKIE_HEADER.replace(out, "$1$2***")
        out = URL_IN_TEXT.replace(out) { redactUrl(it.value) }
        out = KEY_VALUE.replace(out, "$1***")
        out = JWT_LIKE.replace(out, "***")
        out = LONG_TOKEN.replace(out, "***")
        return out.take(MAX_LINE_CHARS)
    }

    /**
     * Reduces a URL to scheme://host/path: drops user-info, query,
     * fragment and `;path` parameters, and masks long or sensitive
     * path segments (e.g. /reset/<token>). A trailing "?…" marks that
     * something was removed.
     */
    fun redactUrl(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) {
            // Not an absolute URL: still strip query/fragment/params.
            val cut = url.indexOfFirst { it == '?' || it == '#' || it == ';' }
            return if (cut >= 0) url.substring(0, cut) + "?…" else url
        }
        val scheme = url.substring(0, schemeEnd)
        val rest = url.substring(schemeEnd + 3)
        val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
            .let { if (it < 0) rest.length else it }
        var authority = rest.substring(0, authorityEnd)
        var removed = false
        if ('@' in authority) {
            authority = authority.substringAfterLast('@')
            removed = true
        }
        var path = if (authorityEnd < rest.length && rest[authorityEnd] == '/') {
            rest.substring(authorityEnd)
        } else {
            if (authorityEnd < rest.length) removed = true
            ""
        }
        val queryStart = path.indexOfFirst { it == '?' || it == '#' }
        if (queryStart >= 0) {
            path = path.substring(0, queryStart)
            removed = true
        }
        val segments = path.split('/').mapIndexed { index, segment ->
            var seg = segment
            if (';' in seg) {
                seg = seg.substringBefore(';')
                removed = true
            }
            val previous = path.split('/').getOrNull(index - 1)?.lowercase()
            val sensitiveParent = previous in SENSITIVE_SEGMENTS
            if (seg.isNotEmpty() && (sensitiveParent || isTokenLikeSegment(seg))) {
                removed = true
                "***"
            } else {
                seg
            }
        }
        val cleanPath = segments.joinToString("/")
        return scheme + "://" + authority + cleanPath + if (removed) "?…" else ""
    }

    private val SENSITIVE_SEGMENTS = setOf(
        "reset", "token", "session", "join", "password", "auth", "key", "secret"
    )

    private fun isTokenLikeSegment(segment: String): Boolean =
        segment.length >= 32 ||
            (segment.length >= 24 &&
                segment.all { it.isLetterOrDigit() || it in "._~-" })
}
