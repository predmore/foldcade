package app.foldcade.language

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

sealed interface WebLink {
    data object Page : WebLink
    data class AndroidIntent(val fallbackUrl: String?) : WebLink
    data object External : WebLink
    data object Blocked : WebLink
}

private val urlScheme = Regex("[a-zA-Z][a-zA-Z0-9+.-]*")

fun webDownloadName(guessedName: String, urlFileName: String?): String {
    val apkName = urlFileName?.takeIf { it.endsWith(".apk", ignoreCase = true) }
    val name = if (guessedName.endsWith(".apk", ignoreCase = true)) guessedName else apkName ?: guessedName
    return name.substringAfterLast('/').substringAfterLast('\\')
}

fun webLink(url: String): WebLink {
    val scheme = url.substringBefore(':', "")
    return when (scheme.lowercase()) {
        "http", "https" -> WebLink.Page
        "intent" -> WebLink.AndroidIntent(intentFallback(url))
        "about", "android-app", "android.resource", "blob", "content", "data", "file", "javascript" -> WebLink.Blocked
        else -> if (urlScheme.matches(scheme)) WebLink.External else WebLink.Blocked
    }
}

/** An intent link's optional browser destination, as Android encodes string extras in the URI. */
private fun intentFallback(url: String): String? {
    val fields = url.substringAfterLast("#Intent;", "").split(';')
    if (fields.lastOrNull() != "end") return null
    val encoded = fields.takeWhile { it != "SEL" }.lastOrNull { it.startsWith("S.browser_fallback_url=") }
        ?.substringAfter('=') ?: return null
    return try {
        // URI extras escape spaces as %20 and leave a literal plus alone.
        val fallback = URLDecoder.decode(encoded.replace("+", "%2B"), Charsets.UTF_8.name())
        val uri = URI(fallback)
        fallback.takeIf { uri.scheme.equals("https", ignoreCase = true) && uri.host != null }
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: URISyntaxException) {
        null
    }
}
