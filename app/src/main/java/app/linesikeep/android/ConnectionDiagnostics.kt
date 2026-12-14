package app.linesikeep.android

import okhttp3.Response
import org.json.JSONObject

/** Carries only a local string resource and numeric facts. Response bodies and URLs can contain secrets. */
internal data class ConnectionDiagnostic(val resource: Int, val status: Int, val limitMb: Long? = null) {
    fun message(): String = tr(resource, status, limitMb)
}

private val immichApiStatus = Regex("""\bImmich API error:\s*([1-5]\d\d)\b""", RegexOption.IGNORE_CASE)
private val upstreamHttpStatus = Regex("""\b(?:Redirect response|Client error|Server error)\s+'([1-5]\d\d)\b""")

private val uploadLimit = Regex("""(?:Maximum size:|maximum limit of)\s*(\d{1,12})\s*MB\b""", RegexOption.IGNORE_CASE)

internal fun immichDiagnostic(detail: String): ConnectionDiagnostic? {
    val code = (immichApiStatus.find(detail) ?: upstreamHttpStatus.find(detail))
        ?.groupValues?.get(1)?.toIntOrNull() ?: return null
    val resource = when (code) {
        in 300..399 -> R.string.diagnostic_immich_redirect
        401, 403 -> R.string.diagnostic_immich_access
        404 -> if ("/api/search/metadata" in detail) R.string.immich_search_unavailable else R.string.diagnostic_immich_missing
        else -> R.string.diagnostic_immich_http
    }
    return ConnectionDiagnostic(resource, code)
}

internal fun Response.connectionDiagnostic(): ConnectionDiagnostic? {
    if (isRedirect) return ConnectionDiagnostic(R.string.diagnostic_journiv_redirect, code)
    if (body.contentType()?.subtype == "html" && (isSuccessful || code == 401 || code == 403)) {
        return ConnectionDiagnostic(R.string.diagnostic_journiv_html, code)
    }
    val fallback = when (code) {
        502, 504 -> ConnectionDiagnostic(R.string.diagnostic_gateway, code)
        503 -> ConnectionDiagnostic(R.string.diagnostic_service_unavailable, code)
        else -> null
    }
    val path = request.url.encodedPath
    val integration = path.endsWith("/api/v1/integrations/connect") ||
        "/api/v1/integrations/immich/" in path || path.endsWith("/api/v1/media/import-from-immich-async")
    if (isSuccessful || (!integration && code != 413)) return fallback

    // Read only recognized server error fields. A failed validation may echo submitted credentials elsewhere.
    val error = runCatching { JSONObject(peekBody(16_384L).string()) }.getOrNull() ?: return fallback
    val details = listOf(error.opt("detail"), error.opt("message"), error.opt("error"))
    return details.firstNotNullOfOrNull { field ->
        val message = if (field is JSONObject) field.opt("message") as? String else field as? String
        when {
            message == null -> null
            integration -> immichDiagnostic(message)
            else -> uploadLimit.find(message)?.groupValues?.get(1)?.toLongOrNull()?.let { limit ->
                ConnectionDiagnostic(R.string.diagnostic_upload_limit, code, limit)
            }
        }
    } ?: fallback
}
