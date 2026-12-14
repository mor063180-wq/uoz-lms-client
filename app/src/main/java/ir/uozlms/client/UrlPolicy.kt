package ir.uozlms.client

import java.net.URI
import java.net.URLDecoder

/**
 * Pure navigation policy for the WebView shell (v0.1.1, Claude-reviewed).
 *
 *  - Trusted hosts (university / Adobe) load inside the app; http is upgraded to https.
 *  - Any other http(s) host is NOT loaded inside the app (no URL bar here, so an
 *    in-app phishing page would be indistinguishable from Railine) -> OpenExternal.
 *  - Adobe app hand-offs (intent:// and custom schemes) are never launched. The room
 *    address is recovered from the browser fallback URL, or rebuilt from the
 *    hand-off's own host/path/query, but only when that host is trusted.
 *  - Microphone only for exact known hosts (no wildcards).
 *
 * Never logs URLs: join links carry a session value that is treated like a password.
 */
object UrlPolicy {

    sealed interface Decision {
        data class LoadInApp(val url: String) : Decision
        data class OpenExternal(val url: String) : Decision
        /** Let the WebView proceed untouched (about:blank). */
        data object PassThrough : Decision
        data object Block : Decision
    }

    val TRUSTED_DOMAINS: Set<String> = setOf("uoz.ac.ir", "adobeconnect.com")

    /** UNVERIFIED against Adobe docs (one third-party source spells it htmlView=true). A/B test on device. */
    const val HTML_PARAM = "html-view=true"

    private val NEVER_HANDOFF = setOf(
        "http", "https", "javascript", "data", "blob", "file", "content",
        "about", "mailto", "tel", "sms", "market", "intent"
    )

    fun decide(rawUrl: String, trusted: Set<String> = TRUSTED_DOMAINS): Decision {
        val url = rawUrl.trim()
        if (url.equals("about:blank", ignoreCase = true)) return Decision.PassThrough
        return when (url.substringBefore(':', "").lowercase()) {
            "http", "https" -> webUrl(url, trusted)
            "intent" -> fromIntent(url, trusted)
            "", in NEVER_HANDOFF -> Decision.Block
            else -> fromCustomScheme(url, trusted)
        }
    }

    private fun webUrl(url: String, trusted: Set<String>): Decision {
        val host = hostOf(url) ?: return Decision.Block
        return if (isTrustedHost(host, trusted)) {
            Decision.LoadInApp("https://" + url.substringAfter("://"))
        } else {
            Decision.OpenExternal(url)
        }
    }

    private fun fromIntent(url: String, trusted: Set<String>): Decision {
        val body = url.substring("intent:".length)
        if (!body.startsWith("//")) return Decision.Block
        val hashIdx = body.indexOf("#Intent;")
        val target = if (hashIdx >= 0) body.substring(0, hashIdx) else body
        val extras = if (hashIdx >= 0) body.substring(hashIdx) else ""

        val fallback = fallbackUrl(extras)
        if (fallback != null && fallback.startsWith("https://", ignoreCase = true) &&
            isTrustedHost(hostOf(fallback), trusted)
        ) return Decision.LoadInApp(withHtmlView(fallback))

        // No usable fallback (e.g. app-only hand-off): rebuild from the intent's own address.
        val derived = "https:$target"
        return if (isTrustedHost(hostOf(derived), trusted)) {
            Decision.LoadInApp(withHtmlView(derived))
        } else Decision.Block
    }

    private fun fromCustomScheme(url: String, trusted: Set<String>): Decision {
        val rest = url.substringAfter("://", "")
        if (rest.isEmpty()) return Decision.Block
        val derived = "https://$rest"
        return if (isTrustedHost(hostOf(derived), trusted)) {
            Decision.LoadInApp(withHtmlView(derived))
        } else Decision.Block
    }

    /** Adds the HTML-client switch once, before any #fragment. */
    fun withHtmlView(url: String): String {
        val hash = url.indexOf('#')
        val base = if (hash >= 0) url.substring(0, hash) else url
        val frag = if (hash >= 0) url.substring(hash) else ""
        val name = HTML_PARAM.substringBefore('=')
        if (Regex("[?&]" + Regex.escape(name) + "=").containsMatchIn(base)) return url
        val sep = if (base.contains('?')) '&' else '?'
        return "$base$sep$HTML_PARAM$frag"
    }

    fun isTrustedHost(host: String?, trusted: Set<String> = TRUSTED_DOMAINS): Boolean {
        val h = host?.lowercase()?.trimEnd('.') ?: return false
        return h.isNotEmpty() && trusted.any { h == it || h.endsWith(".$it") }
    }

    /**
     * Microphone is far narrower than navigation: exact hosts only,
     * no domain wildcards. vc.uoz.ac.ir is the class host already used
     * in this codebase's tests; any other class host is denied until
     * it is verified and added here explicitly.
     */
    val MICROPHONE_HOSTS: Set<String> = setOf("lms.uoz.ac.ir", "vc.uoz.ac.ir")

    fun mayUseMicrophone(host: String?): Boolean {
        val h = host?.lowercase()?.trimEnd('.') ?: return false
        return h in MICROPHONE_HOSTS
    }

    /** java.net.URI resolves user-info correctly: https://lms.uoz.ac.ir@evil.example/ -> evil.example. */
    private fun hostOf(url: String): String? =
        try { URI(url).host } catch (e: Exception) { null }

    private fun fallbackUrl(extras: String): String? {
        val marker = "S.browser_fallback_url="
        val start = extras.indexOf(marker)
        if (start < 0) return null
        val encoded = extras.substring(start + marker.length).substringBefore(';')
        if (encoded.isEmpty()) return null
        return try {
            URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8")
        } catch (e: Exception) {
            null
        }
    }
}
