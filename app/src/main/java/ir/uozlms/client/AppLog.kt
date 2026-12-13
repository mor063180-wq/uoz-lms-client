package ir.uozlms.client

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Central in-app log for debugging.
 *
 * Privacy rules (hard): never log query strings or fragments (class join
 * links carry a session value), never log cookies or passwords. URLs are
 * reduced to scheme://host/path before they reach the log. Console
 * messages from pages are scrubbed the same way.
 */
object AppLog {

    private const val MAX_LINES = 800
    private const val MAX_FILE_BYTES = 512 * 1024
    private val lines = ArrayDeque<String>()
    private var logFile: File? = null
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun init(context: Context) {
        if (logFile != null) return
        logFile = File(context.filesDir, "app.log")
        // Load the tail of the previous session so crashes stay visible.
        try {
            logFile?.takeIf { it.exists() }?.readLines()?.takeLast(MAX_LINES)
                ?.forEach { lines.addLast(it) }
        } catch (e: Exception) {
            // Logging must never crash the app.
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            e("crash", "${thread.name}: ${error.javaClass.simpleName}: ${scrub(error.message ?: "")}")
            error.stackTrace.take(15).forEach { e("crash", "  at $it") }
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
        lines.addLast(line)
        while (lines.size > MAX_LINES) lines.removeFirst()
        try {
            val file = logFile ?: return
            if (file.exists() && file.length() > MAX_FILE_BYTES) {
                val tail = file.readLines().takeLast(MAX_LINES / 2)
                file.writeText(tail.joinToString("\n", postfix = "\n"))
            }
            file.appendText(line + "\n")
        } catch (e: Exception) {
            // Ignore: in-memory copy still works.
        }
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n")

    @Synchronized
    fun clear() {
        lines.clear()
        try { logFile?.writeText("") } catch (e: Exception) { }
    }

    /** Reduces any URL in [text] to scheme://host/path, dropping query and fragment. */
    fun scrub(text: String): String =
        text.replace(Regex("""(https?://[^\s"'<>]+)""")) { match ->
            redactUrl(match.value)
        }.replace(Regex("""(?i)(session|token|password|cookie)=[^\s&;"']+"""), "$1=***")

    fun redactUrl(url: String): String {
        val noFragment = url.substringBefore('#')
        val noQuery = noFragment.substringBefore('?')
        return if (noQuery.length < url.length) "$noQuery?…" else noQuery
    }
}
