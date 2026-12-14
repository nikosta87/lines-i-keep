package app.linesikeep.android

import org.json.JSONObject

/** The provider owns the root. The picker only appends immediate children or goes back one level. */
internal data class FolderPath(val base: String, val segments: List<String>) {
    fun parent() = if (segments.isEmpty()) null else copy(segments = segments.dropLast(1))
    fun child(name: String) = copy(segments = segments + name)
}

/** Remote providers with navigable folders share the picker. Android handles document trees itself. */
internal interface BackupDirectories {
    fun locate(address: String, savedBase: String?): FolderPath
    fun address(path: FolderPath): String
    fun children(settings: JSONObject, path: FolderPath): List<String>
}

internal class DavDirectories(private val nextcloud: Boolean) : BackupDirectories {
    override fun locate(address: String, savedBase: String?): FolderPath {
        val current = requireNotNull(validatedDavUrl(address))
        val parts = current.pathSegments.filter(String::isNotEmpty)
        val root = when {
            nextcloud -> {
                // A login can be an email address. Retain the actual file UID from the DAV URL.
                val start = parts.indexOf("remote.php")
                require(start >= 0)
                val count = when {
                    parts.getOrNull(start + 1) == "webdav" -> start + 2
                    parts.getOrNull(start + 1) == "dav" && parts.getOrNull(start + 2) == "files" -> start + 4
                    else -> throw IllegalArgumentException("Invalid Nextcloud DAV path")
                }
                require(parts.size >= count)
                current.newBuilder().apply {
                    for (i in parts.lastIndex downTo count) removePathSegment(i)
                }.build()
            }
            // Older WebDAV destinations have no known service root. Never guess an ancestor.
            savedBase == null -> current
            else -> requireNotNull(validatedDavUrl(savedBase))
        }
        require(root.host == current.host && root.port == current.port)
        val prefix = root.pathSegments.filter(String::isNotEmpty)
        require(parts.take(prefix.size) == prefix)
        val relative = parts.drop(prefix.size)
        require(relative.all(::validDavFolderName))
        return FolderPath(root.toString(), relative)
    }

    override fun address(path: FolderPath): String {
        val base = requireNotNull(validatedDavUrl(path.base))
        val url = base.newBuilder()
        path.segments.forEach {
            require(validDavFolderName(it))
            url.addPathSegment(it)
        }
        return url.addPathSegment("").build().toString()
    }

    override fun children(settings: JSONObject, path: FolderPath): List<String> {
        val start = locate(settings.getString("url"), settings.textOrNull("browseRoot"))
        require(start.base == path.base)
        return BackupDav(address(path), settings.getString("user"), settings.getString("password")).childFolders()
    }
}
