package app.linesikeep.android

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.net.URISyntaxException

private val dav = listOf("remote.php", "dav", "files")
private val escapedSeparator = Regex("%2f|%5c", RegexOption.IGNORE_CASE)
private val escapedTraversal = Regex("%2e|%2f|%5c|%25", RegexOption.IGNORE_CASE)

private fun String.unsafeText() = any {
    it.isISOControl() || it.category == CharCategory.FORMAT || it == '\uFFFD' ||
        it.category == CharCategory.LINE_SEPARATOR || it.category == CharCategory.PARAGRAPH_SEPARATOR
}

private fun validLoginName(user: String) = user.isNotBlank() && user == user.trim() && user !in setOf(".", "..") &&
    user.none { it in ":/\\" } && !user.unsafeText() && !escapedTraversal.containsMatchIn(user)

// Inspect the raw path before OkHttp resolves dot segments. Never parse credentials out of an address.
internal fun validatedDavUrl(address: String): HttpUrl? {
    if (!address.startsWith("https://", ignoreCase = true) || address.unsafeText() || '\\' in address) return null
    val uri = try { URI(address.replace(" ", "%20")) } catch (_: URISyntaxException) { return null }
    val host = uri.rawAuthority ?: return null
    if (host.endsWith(':') || '@' in host || '%' in host || uri.rawQuery != null || uri.rawFragment != null) return null
    if (escapedSeparator.containsMatchIn(uri.rawPath) || uri.path.unsafeText() || escapedTraversal.containsMatchIn(uri.path)) return null
    val path = uri.path.trimEnd('/')
    if ("//" in path || path.split('/').any { it == "." || it == ".." }) return null
    return address.trimEnd('/').toHttpUrlOrNull()?.takeIf { it.isHttps }
}

/** Keep an existing DAV path and any chosen folder. Only complete a bare installation URL. */
internal fun nextcloudDavUrl(server: String, user: String): String? {
    if (!validLoginName(user)) return null
    val base = validatedDavUrl(server.trim()) ?: return null
    val segments = base.pathSegments
    val remote = segments.indexOf("remote.php")
    if (remote >= 0) {
        val suffix = segments.drop(remote)
        if (suffix.take(2) != listOf("remote.php", "webdav") &&
            (suffix.take(3) != dav || suffix.size < 4)) return null
        return base.toString() + if (server.trim().endsWith('/')) "/" else ""
    }
    return base.newBuilder().addPathSegments("remote.php/dav/files").addPathSegment(user).addPathSegment("").build().toString()
}

/** A custom folder may override the suggested path, but never the selected installation. */
internal fun nextcloudFolderMatches(server: String, folder: String): Boolean {
    val source = validatedDavUrl(server.trim()) ?: return false
    val target = validatedDavUrl(folder.trim()) ?: return false
    if (source.host != target.host || source.port != target.port) return false
    val installation = source.pathSegments.takeWhile { it != "remote.php" }.filter(String::isNotEmpty)
    if (target.pathSegments.take(installation.size) != installation) return false
    val suffix = target.pathSegments.drop(installation.size)
    return (suffix.take(3) == dav && suffix.size > 3) || suffix.take(2) == listOf("remote.php", "webdav")
}

// Deliberately omit credentials from toString, saved instance state and the URL.
internal class NextcloudLogin(val server: String, val user: String, val password: String) {
    fun permits(folder: String, user: String): Boolean {
        if (user != this.user) return false
        val base = validatedDavUrl(server) ?: return false
        val target = validatedDavUrl(folder) ?: return false
        if (base.host != target.host || base.port != target.port) return false
        val prefix = base.pathSegments.filter(String::isNotEmpty) + dav
        // Files settings can use a different user ID from the login (for example an email address).
        return target.pathSegments.size > prefix.size && target.pathSegments.take(prefix.size) == prefix
    }
}

// Nextcloud 33/34 AuthTokenSetupDialog.vue emits a raw login name, including literal '+'.
// The browser's server-first Login Flow redirect uses a different encoding.
private val appPasswordQr = Regex("nc://login/user:([^&]+)&password:([A-Za-z0-9]{5}(?:-[A-Za-z0-9]{5}){4})&server:([^&]+)")

internal fun parseNextcloudLogin(text: String): NextcloudLogin? {
    val (user, password, server) = appPasswordQr.matchEntire(text)?.destructured ?: return null
    if (!validLoginName(user) || server != server.trim()) return null
    val url = validatedDavUrl(server) ?: return null
    if ("remote.php" in url.pathSegments) return null
    return NextcloudLogin(url.toString().trimEnd('/'), user, password)
}
