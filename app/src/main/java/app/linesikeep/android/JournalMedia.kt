package app.linesikeep.android

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.util.UUID

internal const val ATTACHMENT_LIMIT_MIB = 50
internal const val ATTACHMENT_LIMIT_BYTES = ATTACHMENT_LIMIT_MIB * 1024L * 1024L

data class PickedPhoto(val id: String, val name: String, val mime: String) {
    fun json() = JSONObject().put("id", id).put("name", name).put("mime", mime)

    companion object {
        fun from(json: JSONObject) = PickedPhoto(json.getString("id"), json.getString("name"), json.getString("mime"))
    }
}

data class JournalPhoto(
    val id: String,
    val name: String,
    val status: String,
    val thumbnail: String? = null,
    val original: String? = null,
    val immichId: String? = null,
    val local: PickedPhoto? = null,
    val image: Boolean = true,
    val mediaKind: String = local?.mime?.substringBefore('/') ?: if (image) "image" else "video",
) {
    val pending: Boolean get() = status.lowercase() in listOf("pending", "processing", "queued", "uploaded")
    fun matchesEmbed(source: String): Boolean = source == id || source == immichId ||
        source == original || source == thumbnail || "/media/$id/" in source || (immichId != null && "/proxy/$immichId/" in source)

    companion object {
        fun parse(json: JSONObject): JournalPhoto {
            val type = json.optString("media_type")
            val local = json.optJSONObject("local")?.let(PickedPhoto::from)
            val kind = local?.mime?.substringBefore('/') ?: type.lowercase().takeIf { it in setOf("audio", "video", "image") }
                ?: json.textOrNull("mime_type")?.substringBefore('/') ?: type.ifBlank { "image" }
            val fallbackName = when (kind) {
                "video" -> R.string.text_video
                "audio" -> R.string.media_grid_audio
                "image" -> R.string.text_photo
                else -> R.string.text_media_attachment
            }
            return JournalPhoto(
                json.getString("id"),
                json.textOrNull("alt_text") ?: json.textOrNull("original_filename") ?: tr(fallbackName),
                json.optString("upload_status", "ready"),
                json.textOrNull("signed_thumbnail_url"), json.textOrNull("signed_url"),
                json.optJSONObject("origin")?.let { it.textOrNull("external_id") ?: it.textOrNull("external_asset_id") }, local,
                kind == "image", kind,
            )
        }
        fun local(photo: PickedPhoto) = JournalPhoto(photo.id, photo.name, "ready", local = photo, image = photo.mime.startsWith("image/"))
    }
}

data class ImmichStatus(val connected: Boolean, val mode: String = "link_only", val error: String? = null, val synced: String? = null)
data class ImmichAsset(val id: String, val title: String, val thumbnail: String?, val photo: Boolean, val original: String? = null) {
    val mediaKind: String get() = if (photo) "image" else "video"

    fun asAttachment() = JournalPhoto(id, title, "ready", thumbnail, original, immichId = id, image = photo, mediaKind = mediaKind)

    fun importMetadata(): JSONObject = JSONObject().put("id", id).put("title", title).put("type", mediaKind.uppercase())

    companion object {
        fun fromServer(row: JSONObject): ImmichAsset? {
            val photo = when (row.optString("type").lowercase()) {
                "image" -> true
                "video" -> false
                else -> return null
            }
            val title = row.textOrNull("title") ?: tr(if (photo) R.string.text_immich_photo else R.string.immich_video)
            return ImmichAsset(row.getString("id"), title, row.textOrNull("thumb_url"), photo, row.textOrNull("original_url"))
        }
    }
}
data class ImmichPage(val assets: List<ImmichAsset>, val more: Boolean)
data class ImmichImport(val job: String, val media: List<JournalPhoto>)
data class ImmichJob(val status: String, val failed: Int)

class PhotoFiles(private val directory: File, private val resolver: ContentResolver) {
    fun pick(uri: Uri, formats: MediaFormats? = null): PickedPhoto {
        val reported = resolver.getType(uri)
        val metadata = try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
        } catch (_: IllegalArgumentException) {
            // Some document providers reject a size projection. Enforce the limit on the stream below.
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        }
        val supplied = metadata?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val size = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (size >= 0 && !cursor.isNull(size)) {
                require(cursor.getLong(size) <= ATTACHMENT_LIMIT_BYTES) {
                    tr(R.string.media_attachment_too_large, ATTACHMENT_LIMIT_MIB)
                }
            }
            cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(cursor::getString)
        }?.replace(Regex("[\\p{Cntrl}/\\\\]"), "_")?.trim()?.takeIf(String::isNotBlank)
        val name = uploadFilename(supplied ?: tr(R.string.text_media_attachment)) {
            formats?.extensionForMime(reported)
                ?: android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(reported)
        }
        require(formats?.permits(name) != false) { tr(R.string.media_format_rejected, name) }
        val mime = formats?.pickerMime(name, reported) ?: reported?.takeIf { it.matches(Regex("(image|audio|video)/[a-zA-Z0-9.+-]+")) }
            ?: throw IllegalArgumentException(tr(R.string.text_choose_an_image_video_or_audio_file))
        val photo = PickedPhoto(UUID.randomUUID().toString(), name, mime)
        directory.mkdirs()
        val target = file(photo)
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException(tr(R.string.media_cannot_open_file))
            input.use { PrivateMedia.write(target, it) }
            return photo
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    fun file(photo: PickedPhoto): File = File(directory, UUID.fromString(photo.id).toString())
    fun remove(photo: PickedPhoto) { file(photo).delete() }
}

fun signedPhotoAddress(server: String, supplied: String): String? {
    val uri = runCatching { URI(supplied) }.getOrNull() ?: return null
    val path = uri.rawPath ?: return null
    val api = path.indexOf("/api/v1/")
    if (api < 0 || uri.userInfo != null || uri.fragment != null) return null
    val suffix = path.substring(api)
    if (uri.normalize().rawPath != path || '%' in suffix) return null
    if (!suffix.startsWith("/api/v1/media/") && !suffix.startsWith("/api/v1/integrations/immich/proxy/")) return null
    return server + suffix + (uri.rawQuery?.let { "?$it" } ?: "")
}

fun InputStream.copyLimitedTo(
    output: OutputStream, maxBytes: Long = ATTACHMENT_LIMIT_BYTES,
    sizeError: () -> String = { tr(R.string.text_the_file_exceeds_50_mb) },
) {
    var bytes = 0L
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val size = read(buffer)
        if (size < 0) return
        bytes += size
        if (bytes > maxBytes) throw IllegalArgumentException(sizeError())
        output.write(buffer, 0, size)
    }
}

fun decodeJournalImage(file: File, maxSide: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val size = info.size
            val side = maxOf(size.width, size.height)
            if (side > maxSide) decoder.setTargetSize(
                (size.width.toLong() * maxSide / side).toInt().coerceAtLeast(1),
                (size.height.toLong() * maxSide / side).toInt().coerceAtLeast(1),
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
    return decodeLegacyJournalImage(file, maxSide)
}

internal fun decodeLegacyJournalImage(file: File, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth < 1 || bounds.outHeight < 1) return null
    val side = maxOf(bounds.outWidth, bounds.outHeight)
    var sample = 1
    while (side / sample > maxSide) sample *= 2
    val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val orientation = try {
        ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }
    val transform = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(270f); postScale(-1f, 1f) }
            else -> return bitmap
        }
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true).also {
        if (it !== bitmap) bitmap.recycle()
    }
}
