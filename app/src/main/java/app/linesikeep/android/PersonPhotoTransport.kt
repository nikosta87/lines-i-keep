package app.linesikeep.android

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File

private const val PERSON_PHOTO_MAX_BYTES = 10L * 1024 * 1024
private val profilePath = Regex("""/media/people/[A-Za-z0-9_-]+/([A-Za-z0-9_-]+)/profile\.(?:jpg|jpeg|png|webp|heic|heif)(?:\?v=\d+)?""")

/** Journiv returns a root-relative static media path; retain any reverse proxy prefix on the server URL. */
internal fun personPhotoAddress(server: String, personId: String, supplied: String): String? {
    val match = profilePath.matchEntire(supplied) ?: return null
    if (match.groupValues[1] != personId) return null
    return server.trimEnd('/') + supplied
}

internal fun personPhotoForm(file: File, mime: String?): MultipartBody =
    MultipartBody.Builder().setType(MultipartBody.FORM)
        .addFormDataPart("file", "profile-photo", file.asRequestBody(mime?.toMediaTypeOrNull()))
        .build()

internal fun uploadPersonPhotoFile(resolver: ContentResolver, cache: File, uri: Uri, send: (MultipartBody) -> JSONObject): JSONObject =
    PlaybackFile(cache).use { temp -> val file = temp.path
        val input = resolver.openInputStream(uri) ?: throw IllegalArgumentException(tr(R.string.text_cannot_open_image))
        input.use { source ->
            file.outputStream().use { output ->
                source.copyLimitedTo(output, PERSON_PHOTO_MAX_BYTES) { tr(R.string.person_photo_size_limit) }
            }
        }
        require(file.length() > 0) { tr(R.string.text_the_image_file_is_empty) }
        try {
            send(personPhotoForm(file, resolver.getType(uri)))
        } catch (e: ServerException) {
            when (e.status) {
                400, 415 -> throw IllegalArgumentException(tr(R.string.person_photo_format))
                413 -> throw IllegalArgumentException(tr(R.string.person_photo_size_limit))
                else -> throw e
            }
        }
    }

internal fun JournalTransport.loadPersonPhotoFile(cache: File, server: String, personId: String, supplied: String): Bitmap? {
    val url = personPhotoAddress(server, personId, supplied) ?: return null
    // Static people media is fetched without a bearer token. Redirects are disabled by journalRequest.
    return journalRequest(url, isJson = false).use { response ->
        if (!response.isSuccessful || response.body.contentLength() > PERSON_PHOTO_MAX_BYTES) return@use null
        PlaybackFile(cache).use { temp -> val file = temp.path
            response.body.byteStream().use { source ->
                file.outputStream().use { output ->
                    source.copyLimitedTo(output, PERSON_PHOTO_MAX_BYTES) { tr(R.string.person_photo_size_limit) }
                }
            }
            decodeJournalImage(file, 160)
        }
    }
}
