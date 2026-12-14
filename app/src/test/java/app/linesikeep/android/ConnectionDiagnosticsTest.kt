package app.linesikeep.android

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectionDiagnosticsTest {
    private fun response(code: Int, body: String, path: String = "integrations/connect", type: String = "application/json") =
        Response.Builder().request(Request.Builder().url("https://example.test/api/v1/$path").build())
            .protocol(Protocol.HTTP_1_1).code(code).message("Fixture").body(body.toResponseBody(type.toMediaType())).build()

    @Test fun distinguishesTheTwoRedirects() {
        val detail = JSONObject().put("detail", "Failed to connect to IntegrationProvider.IMMICH: Immich API error: 302").toString()
        assertEquals(ConnectionDiagnostic(R.string.diagnostic_journiv_redirect, 302), response(302, "").connectionDiagnostic())
        assertEquals(ConnectionDiagnostic(R.string.diagnostic_immich_redirect, 302), response(400, detail).connectionDiagnostic())
        assertNull(response(400, detail, "auth/login").connectionDiagnostic())
    }

    @Test fun successfulApiResponseMayBeAnHtmlLoginPage() {
        assertEquals(ConnectionDiagnostic(R.string.diagnostic_journiv_html, 200),
            response(200, "<html></html>", "auth/login", "text/html").connectionDiagnostic())
        assertEquals(ConnectionDiagnostic(R.string.diagnostic_journiv_html, 401),
            response(401, "<html>Sign in</html>", "auth/login", "text/html").connectionDiagnostic())
        assertNull(response(200, "{}").connectionDiagnostic())
    }

    @Test fun helperHandlesStoredHttpxErrorsWithoutShowingRawServerData() {
        assertEquals(ConnectionDiagnostic(R.string.immich_search_unavailable, 404),
            immichDiagnostic("Client error '404 Not Found' for url 'https://secret.test/api/search/metadata'"))
        assertEquals(ConnectionDiagnostic(R.string.diagnostic_immich_redirect, 302),
            immichDiagnostic("Redirect response '302 Found' for url 'https://secret.test/api/users/me'"))
        assertNull(immichDiagnostic("unknown error on https://secret.test/302"))
        assertNull(response(422, """{"detail":[{"input":"Immich API error: 401"}]}""").connectionDiagnostic())
    }

    @Test fun innerServiceErrorsTakePrecedenceOverGatewayStatus() {
        val detail = """{"detail":"Immich API error: 504"}"""
        assertEquals(ConnectionDiagnostic(R.string.diagnostic_immich_http, 504),
            response(502, detail).connectionDiagnostic())
        assertEquals(ConnectionDiagnostic(R.string.diagnostic_gateway, 502),
            response(502, "Bad gateway", "auth/login").connectionDiagnostic())
    }

    @Test fun uploadLimitComesOnlyFromExplicitServerReport() {
        listOf("File too large. Maximum size: 12MB", "File size exceeds maximum limit of 12MB").forEach { detail ->
            assertEquals(ConnectionDiagnostic(R.string.diagnostic_upload_limit, 413, 12L),
                response(413, JSONObject().put("detail", detail).toString(), "media/upload").connectionDiagnostic())
        }
        assertNull(response(413, "<html>413 from proxy</html>", "media/upload", "text/html").connectionDiagnostic())
    }
}
