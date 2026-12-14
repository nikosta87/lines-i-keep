package app.linesikeep.android

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupDavTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun encryptedPutAndGetRejectRedirectsAndCollisions() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val transport = BackupDav.client.newBuilder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
        MockWebServer().use { server ->
            server.useHttps(host.sslSocketFactory())
            server.start()
            val location = server.url("/dav/me/backups/").toString()
            val dav = BackupDav(location, "fixture", "example", transport)
            val file = folder.newFile()
            val password = "fake diary password"
            val payload = JSONObject().put("moments", JSONArray()).put("journals", JSONArray())
                .put("shelf", DraftShelf(emptyList(), null).json()).put("test", "secret entry")
            file.outputStream().use { DiaryArchive.write(it, ArchiveKey.derive(password), payload) { error("Unexpected") } }
            server.enqueue(MockResponse.Builder().code(201).build())
            dav.upload("diary.lik", file)
            val put = server.takeRequest()
            assertEquals("PUT", put.method)
            assertEquals("/dav/me/backups/diary.lik", put.target)
            assertEquals("*", put.headers["If-None-Match"])
            val body = checkNotNull(put.body)
            assertArrayEquals(file.readBytes(), body.toByteArray())
            assertFalse(body.utf8().contains("secret entry"))
            server.enqueue(MockResponse.Builder().body(okio.Buffer().write(body)).build())
            runBlocking {
                dav.download("diary.lik") { input ->
                    assertEquals("secret entry", DiaryArchive.read(input, password, folder.root).getString("test"))
                    RestoreCount(0, 0, 0)
                }
            }
            assertEquals("GET", server.takeRequest().method)
            server.enqueue(MockResponse.Builder().code(412).build())
            assertTrue(runCatching { dav.upload("diary.lik", file) }.isFailure)
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", location + "signin").build())
            assertTrue(runCatching { runBlocking { dav.download("diary.lik") { RestoreCount(0, 0, 0) } } }.isFailure)
            assertEquals(4, server.requestCount)
        }
    }
}
