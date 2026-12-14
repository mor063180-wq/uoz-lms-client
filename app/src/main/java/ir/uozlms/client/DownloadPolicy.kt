package ir.uozlms.client

/** Pure helpers for the in-app downloader. */
object DownloadPolicy {

    const val MAX_DOWNLOAD_BYTES: Long = 200L * 1024 * 1024
    const val MAX_REDIRECTS = 5
    private const val MAX_NAME_CHARS = 120

    /**
     * Makes a server-supplied filename safe to store: strips any
     * directory part, control characters and leading dots, and caps
     * the length while keeping the extension.
     */
    fun sanitiseFilename(raw: String?): String {
        var name = (raw ?: "")
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .filter { !it.isISOControl() && it !in "<>:\"|?*" }
            .trim()
            .trimStart('.')
            .trim()
        if (name.isBlank()) return "download.bin"
        if (name.length > MAX_NAME_CHARS) {
            val dot = name.lastIndexOf('.')
            val extension = if (dot > 0 && name.length - dot <= 10) {
                name.substring(dot)
            } else {
                ""
            }
            name = name.take(MAX_NAME_CHARS - extension.length).trim() + extension
        }
        return name.ifBlank { "download.bin" }
    }
}
