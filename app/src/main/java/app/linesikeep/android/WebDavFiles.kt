package app.linesikeep.android

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.net.URI
import java.net.URISyntaxException
import java.time.DateTimeException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.SAXParserFactory

private const val MAX_DAV_BYTES = 2L * 1024 * 1024
private enum class DavQuery(val depth: Int, extraProperties: String = "") {
    ACCESS(0, "<d:current-user-privilege-set/>"),
    FILES(1, "<d:getcontentlength/><d:getlastmodified/><d:getetag/>"),
    FOLDERS(1);

    val body = """
        <d:propfind xmlns:d="DAV:"><d:prop>
          <d:resourcetype/>$extraProperties
        </d:prop></d:propfind>
    """.trimIndent().toRequestBody("application/xml; charset=utf-8".toMediaType())
}

private val strongTag = Regex("\"[!#-~]{1,256}\"")
private val bareTag = Regex("[A-Za-z0-9._:+-]{1,256}")
private val encodedEscape = Regex("%[0-9a-fA-F]{2}")
private val okStatus = Regex("""HTTP/\d+(?:\.\d+)? +200(?: .*)?""")

/** Read-only probe. Successful listing does not establish write access. */
internal fun BackupDav.checkFolder(): FolderAccess = propfind(DavQuery.ACCESS).access

internal fun BackupDav.listFiles(): List<BackupItem> = propfind(DavQuery.FILES).items.values.toList()

/** Only decoded direct child names. Rebuild the next request from the trusted parent URL. */
internal fun BackupDav.childFolders(): List<String> = propfind(DavQuery.FOLDERS).folders

internal fun BackupDav.deleteFile(item: BackupItem) {
    val tag = requireNotNull(item.etag)
    require(item.canDelete && item.name == item.id && validBackupName(item.name))
    // Some servers omit quotes in DAV:getetag. Verify the strong validator before deletion,
    // even for quoted tags, because not all WebDAV servers enforce If-Match.
    require(strongTag.matches(tag) || bareTag.matches(tag))
    val validator = if (tag.startsWith('"')) tag else "\"$tag\""
    transport.newCall(request(item.name).head().build()).execute().use {
        check(it.code == 200 && it.headers.values("ETag").singleOrNull() == validator)
    }
    val request = request(item.name).header("If-Match", validator).delete().build()
    transport.newCall(request).execute().use {
        // A 207 can indicate partial failure. An accepted but unfinished deletion is also inconclusive.
        check(it.code == 200 || it.code == 204)
    }
}

private fun BackupDav.propfind(query: DavQuery): FolderListing {
    val folderUrl = if (root.encodedPath.endsWith('/')) root else root.newBuilder().addPathSegment("").build()
    val request = folderRequest().url(folderUrl).header("Depth", query.depth.toString())
        .method("PROPFIND", query.body).build()
    return transport.newCall(request).execute().use { response ->
        check(response.code == 207)
        val source = response.body.source()
        // Limit the decoded stream even when the response is compressed or has no Content-Length.
        require(!source.request(MAX_DAV_BYTES + 1))
        val xml = source.readByteArray().decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
        val results = FolderListing(folderUrl, query)
        readResponses(xml, results::accept)
        check(results.foundFolder)
        results
    }
}

internal fun validBackupName(name: String): Boolean =
    name.length in 5..200 && name.endsWith(".lik") && safeSegment(name)

internal fun validDavFolderName(name: String): Boolean =
    name.isNotBlank() && name != "." && name != ".." && safeSegment(name) && name.none {
        it.category == CharCategory.FORMAT || it.category == CharCategory.LINE_SEPARATOR ||
            it.category == CharCategory.PARAGRAPH_SEPARATOR
    }

private fun safeSegment(name: String) = name.none {
    it in "/\\\uFFFD" || it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
} && !encodedEscape.containsMatchIn(name)

/** Compare paths before any URL normalization. Never issue a request to an href supplied by XML. */
private fun HttpUrl.responsePath(href: String): String? {
    val uri = try { URI(href) } catch (_: URISyntaxException) { return null }
    if (uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null) return null
    if (uri.isAbsolute) {
        val authority = uri.rawAuthority ?: return null
        if ('@' in authority || '%' in authority || authority.endsWith(':')) return null
        val target = href.toHttpUrlOrNull() ?: return null
        if (target.scheme != scheme || target.host != host || target.port != port) return null
    } else if (uri.rawAuthority != null || href.startsWith("//")) return null
    val raw = uri.rawPath ?: return null
    if (!raw.startsWith('/') || raw.contains("%2f", ignoreCase = true)) return null
    val path = uri.path ?: return null
    if (path.any { it == '\\' || it == '\uFFFD' || it.isISOControl() } || encodedEscape.containsMatchIn(path)) return null
    if (path.contains("//") || path.split('/').any { it == "." || it == ".." }) return null
    return path
}

private class FolderListing(private val folder: HttpUrl, private val query: DavQuery) {
    private val prefix = checkNotNull(folder.responsePath(folder.encodedPath))
    private val seen = hashSetOf<String>()
    val folders = mutableListOf<String>()
    val items = linkedMapOf<String, BackupItem>()
    var access = FolderAccess()
        private set
    var foundFolder = false
        private set

    fun accept(row: DavNode) {
        val path = folder.responsePath(row.single("href")?.value() ?: return) ?: return
        if (row.children.any { it.tag == "status" } && row.single("status")?.successful() != true) return
        val props = row.children.filter { it.tag == "propstat" && it.single("status")?.successful() == true }
            .flatMap { it.single("prop")?.children.orEmpty() }
        val type = props.singleOrNull { it.tag == "resourcetype" } ?: return
        if (path == prefix || path == prefix.removeSuffix("/")) {
            check(!foundFolder && type.single("collection") != null)
            // RFC 3744 servers may omit this property or return it in a separate failed propstat.
            props.singleOrNull { it.tag == "current-user-privilege-set" }?.let { set ->
                val grants = set.children.filter { it.tag == "privilege" }.flatMap { it.children }.map { it.tag }
                val write = "all" in grants || "write" in grants
                access = FolderAccess(write || "bind" in grants, write || "unbind" in grants)
            }
            foundFolder = true
            return
        }
        if (query == DavQuery.ACCESS || !path.startsWith(prefix)) return
        val name = path.removePrefix(prefix)
        if (query == DavQuery.FOLDERS) {
            val child = name.removeSuffix("/")
            if (!validDavFolderName(child)) return
            // Ambiguous aliases include the same name advertised as both a file and a folder.
            check(seen.add(child))
            if (type.single("collection")?.value() == "" && type.text.isBlank()) folders.add(child)
            return
        }
        if (type.children.isNotEmpty() || type.text.isNotBlank() || !validBackupName(name)) return
        fun property(key: String) = props.singleOrNull { it.tag == key }?.value()
        val tag = property("getetag")?.takeIf { strongTag.matches(it) || bareTag.matches(it) }
        val size = property("getcontentlength")?.toLongOrNull()?.takeIf { it >= 0 }
        val modified = property("getlastmodified")?.let {
            try { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
            catch (_: DateTimeException) { null }
        }
        check(name !in items)
        items[name] = BackupItem(name, name, size, modified, tag, canDelete = tag != null)
    }
}

private class DavNode(val tag: String) {
    val children = mutableListOf<DavNode>()
    val text = StringBuilder()
    fun single(name: String) = children.singleOrNull { it.tag == name }
    fun value() = text.toString().trim().takeIf { children.isEmpty() }
    fun successful() = value()?.matches(okStatus) == true
}

/** Parse UTF-8 once and retain at most one DAV response tree. Android and JVM SAX support both entity switches. */
private fun readResponses(xml: String, accept: (DavNode) -> Unit) {
    require("<!DOCTYPE" !in xml && "<!ENTITY" !in xml)
    val parser = SAXParserFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://xml.org/sax/features/external-general-entities", false)
        setFeature("http://xml.org/sax/features/external-parameter-entities", false)
    }.newSAXParser()
    parser.parse(InputSource(StringReader(xml)), object : DefaultHandler() {
        private val stack = mutableListOf<DavNode>()
        private var nodes = 0

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
            throw SAXException("External entities are disabled")

        override fun startElement(uri: String, localName: String, qName: String?, attributes: Attributes) {
            require(stack.size < 16 && ++nodes <= 40_000)
            val node = DavNode(if (uri == "DAV:") localName else "")
            if (stack.isEmpty()) require(node.tag == "multistatus")
            if (stack.size > 1) stack.last().children.add(node)
            stack.add(node)
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (stack.size <= 1) return
            val text = stack.last().text
            require(text.length + length <= 4096)
            text.append(ch, start, length)
        }

        override fun endElement(uri: String, localName: String, qName: String?) {
            val node = stack.removeAt(stack.lastIndex)
            if (stack.size == 1 && node.tag == "response") accept(node)
        }
    })
}
