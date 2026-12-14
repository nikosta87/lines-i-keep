package app.linesikeep.android

import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject

/** Extensions are authoritative. Android document providers and Journiv can use different MIME aliases. */
data class MediaFormats(val images: Set<String>, val videos: Set<String>, val audio: Set<String>) {
    fun permits(filename: String): Boolean {
        val ext = filename.substringAfterLast('.', "").lowercase()
        return ext in images || ext in videos || ext in audio
    }

    private fun mime(ext: String): String? =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: when (ext) {
                "m4a" -> "audio/mp4"
                "opus" -> "audio/opus"
                "mkv" -> "video/x-matroska"
                else -> null
            }

    internal fun extensionForMime(reported: String?): String? = if (reported == null) null else
        (images + videos + audio).sorted().firstOrNull { mime(it) == reported }

    val permitsVisualMedia: Boolean get() = images.isNotEmpty() || videos.isNotEmpty()

    fun audioMimeTypes(): Array<String> = buildSet {
        audio.forEach { ext -> add(mime(ext)?.takeIf { it.startsWith("audio/") } ?: "audio/*") }
        // Audio-only recordings can use containers the server lists under video.
        if ("webm" in audio || "webm" in videos) add("audio/webm")
        if ("mp4" in audio || "mp4" in videos || "m4a" in audio) add("audio/mp4")
        if ("m4a" in audio) addAll(listOf("audio/m4a", "audio/x-m4a"))
        if ("ogg" in audio) add("application/ogg")
        if ("wav" in audio) addAll(listOf("audio/wav", "audio/x-wav"))
    }.toTypedArray()

    internal fun pickerMime(filename: String, reported: String?): String? {
        val ext = filename.substringAfterLast('.', "").lowercase()
        if (!permits(filename)) return null
        // Audio-only MP4 and WebM share extensions with video.
        val category = when (ext) {
            in images -> "image"
            in videos -> "video"
            else -> "audio"
        }
        if (reported != null && reported.matches(Regex("(image|audio|video)/[a-zA-Z0-9.+-]+")) &&
            (reported.startsWith("$category/") || ext in setOf("mp4", "webm") && reported.startsWith("audio/"))) return reported
        return mime(ext)?.takeIf { it.substringBefore('/') in setOf("audio", "video", "image") }
            ?: "$category/$ext"
    }

    internal fun json() = JSONObject().put("images", JSONArray(images.toList()))
        .put("videos", JSONArray(videos.toList())).put("audio", JSONArray(audio.toList()))

    companion object {
        internal fun parse(json: JSONObject): MediaFormats? {
            fun group(key: String): Set<String>? {
                val array = json.optJSONArray(key) ?: return null
                return (0 until array.length()).mapNotNull { (array.opt(it) as? String)?.trim()?.removePrefix(".")?.lowercase() }
                    .filter { it.matches(Regex("[a-z0-9]+")) }.toSet()
            }
            return MediaFormats(group("images") ?: return null, group("videos") ?: return null, group("audio") ?: return null)
        }
    }
}

/** Preserve the extension when limiting long provider names. Infer one only for extensionless names. */
internal fun uploadFilename(name: String, inferExtension: () -> String?): String {
    val dot = name.lastIndexOf('.')
    val ext = if (dot < 0) inferExtension() else name.substring(dot + 1)
    if (ext.isNullOrEmpty() || ext.length > 16) return name.take(160)
    val stem = if (dot < 0) name else name.substring(0, dot)
    return stem.take(159 - ext.length) + "." + ext
}
