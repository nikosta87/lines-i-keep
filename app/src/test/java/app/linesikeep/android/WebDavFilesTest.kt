package app.linesikeep.android

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Credentials
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

class WebDavFilesTest {
    private val path = "/cloud/remote.php/dav/files/me/Diary%20folder/"
    private val collection = """<d:resourcetype><d:collection/></d:resourcetype>"""
    private val file = """<d:resourcetype/>"""
    private val tag = """<d:getetag>&quot;version-2&quot;</d:getetag>"""

    private fun fixture(check: (MockWebServer, BackupDav) -> Unit) {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val transport = BackupDav.client.newBuilder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
            .callTimeout(10, TimeUnit.SECONDS).build()
        MockWebServer().use { server ->
            server.useHttps(host.sslSocketFactory())
            server.start()
            check(server, BackupDav(server.url(path.dropLast(1)).toString(), "me", "fixture", transport))
        }
    }

    private fun row(href: String, props: String = file + tag, status: Int = 200, extra: String = "") = """
        <d:response><d:href>$href</d:href>
          <d:propstat><d:prop>$props</d:prop><d:status>HTTP/1.1 $status Result</d:status></d:propstat>
          $extra
        </d:response>
    """.trimIndent()

    private fun multi(rows: String) = """<d:multistatus xmlns:d="DAV:" xmlns:x="urn:other">$rows</d:multistatus>"""
    private fun listing(rows: String = "") = multi(row(path, collection) + rows)
    private fun MockWebServer.respond(xml: String) = enqueue(MockResponse.Builder().code(207)
        .addHeader("Content-Type", "application/xml; charset=utf-8").body(xml).build())
    private fun MockWebServer.next() = checkNotNull(takeRequest(5, TimeUnit.SECONDS))

    @Test fun childFoldersRequestOnlyTypesAndReturnOneDecodedSegmentPerCollection() = fixture { server, dav ->
        val encoded = "%C3%84%20+%23%3F%25"
        val first = server.url(path + encoded + "/").toString()
        server.respond(multi(row(path.dropLast(1), collection) +
            row(first, collection + "<d:displayname>ignored</d:displayname>") +
            row(path + "NoSlash", collection) + row(path + "folder.lik/", collection) +
            row(path + ".lik", collection) + row(path + "archive.lik") + row(path + "file.txt", file) +
            row(path + "NoSlash/Nested/", collection)))
        val names = dav.childFolders()
        assertEquals(listOf("Ä +#?%", "NoSlash", "folder.lik", ".lik"), names)
        assertEquals(path + encoded, dav.root.newBuilder().addPathSegment(names.first()).build().encodedPath)
        val request = server.next()
        assertEquals("PROPFIND", request.method)
        assertEquals(path, request.target)
        assertEquals("1", request.headers["Depth"])
        assertEquals(Credentials.basic("me", "fixture"), request.headers["Authorization"])
        val props = checkNotNull(request.body).utf8().substringAfter("<d:prop>").substringBefore("</d:prop>")
        assertEquals("<d:resourcetype/>", props.trim())
        assertEquals(1, server.requestCount)
    }

    @Test fun folderPickerIgnoresUnsafeAndUnrelatedCollectionRows() = fixture { server, dav ->
        val host = dav.root.host
        val port = dav.root.port
        val invalid = listOf(
            "https://foreign.invalid" + path + "a", "http://$host:$port" + path + "b",
            "https://$host:1" + path + "c", "//$host:$port" + path + "d",
            "https://user:secret@$host:$port" + path + "e", "https://@$host:$port" + path + "f",
            "https://%6Cocalhost:$port" + path + "g", path + "h?query", path + "i#fragment",
            path.dropLast(1) + "-elsewhere/child", path + "../Diary%20folder/j",
            path + "%2e%2e/Diary%20folder/k", path + "l%2fm", path + "n%5co", path + "p%252Fq",
            path + "%FF", path + "%gg", path + "%20", path + "a%00b", path + "%E2%80%AEbad",
        )
        server.respond(listing(invalid.joinToString("") { row(it, collection) } +
            row(path + "foreign/", "<d:resourcetype><x:collection/></d:resourcetype>") +
            row(path + "denied/", collection, status = 403) +
            row(path + "ambiguous/", collection, extra = "<d:href>/other/</d:href>") +
            row(path + "valid/", collection)))
        assertEquals(listOf("valid"), dav.childFolders())
        assertEquals(1, server.requestCount)
    }

    @Test fun folderPickerRejectsAmbiguousResultsAndRedirects() = fixture { server, dav ->
        val folder = row(path + "a/", collection)
        for (invalid in listOf(
            multi(folder), listing(folder + row(path + "%61", collection)),
            listing(folder + row(path + "a", file)), listing(folder + row(path.dropLast(1), collection)),
        )) {
            server.respond(invalid)
            assertThrows(IllegalStateException::class.java) { dav.childFolders() }
        }
        server.enqueue(MockResponse.Builder().code(307).addHeader("Location", "/elsewhere").build())
        assertThrows(IllegalStateException::class.java) { dav.childFolders() }
        assertEquals(5, server.requestCount)
    }

    @Test fun folderNamesCannotChangePathScopeOrHideControlCharacters() {
        for (bad in listOf("", " ", ".", "..", "a/b", "a\\b", "a%2fb", "%2e.", "%25a", "x\r", "\uFFFD",
            "a\u200Bb", "a\u2028b", "a\u2029b", "a\u2066b")) {
            assertFalse(validDavFolderName(bad))
        }
        for (good in listOf(".lik", "Diary #2", "Ä +?%", "100% complete", "📚")) {
            assertTrue(validDavFolderName(good))
        }
    }

    @Test fun probeRespectsExplicitCollectionPrivilegesWithoutRequiringAclSupport() = fixture { server, dav ->
        fun access(grant: String) = "<d:current-user-privilege-set><d:privilege>$grant</d:privilege></d:current-user-privilege-set>"
        for ((grant, expected) in listOf(
            "<d:read/>" to FolderAccess(false, false),
            "<d:bind/>" to FolderAccess(true, false),
            "<d:write/>" to FolderAccess(),
            "<x:all/>" to FolderAccess(false, false),
        )) {
            server.respond(multi(row(path, collection + access(grant))))
            assertEquals(expected, dav.checkFolder())
            assertTrue(checkNotNull(server.next().body).utf8().contains("current-user-privilege-set"))
        }
        val unknown = "<d:propstat><d:prop>${access("")}</d:prop><d:status>HTTP/1.1 404 Missing</d:status></d:propstat>"
        server.respond(multi(row(path, collection, extra = unknown)))
        assertEquals(FolderAccess(), dav.checkFolder())
    }

    @Test fun folderAndListingResolveOnlyDirectMembersAndKeepLiteralPlusSigns() = fixture { server, dav ->
        server.respond(listing())
        dav.checkFolder()
        val probe = server.next()
        assertEquals("PROPFIND", probe.method)
        assertEquals(path, probe.target)
        assertEquals("0", probe.headers["Depth"])
        assertEquals(Credentials.basic("me", "fixture"), probe.headers["Authorization"])

        val metadata = """<d:getlastmodified>Sun, 06 Nov 1994 08:49:37 GMT</d:getlastmodified>
            <d:getcontentlength>4294967296</d:getcontentlength>"""
        val first = server.url(path + "%C3%84%20+%23.lik").toString()
        server.respond(listing(row(first, file + metadata + tag) + row(path + "notes.md") +
            row(path + "folder.lik", collection) + row(path + "folder.lik/") + row(path + "hidden/entry.lik")))
        val item = dav.listFiles().single()
        val list = server.next()
        assertEquals("PROPFIND", list.method)
        assertEquals(path, list.target)
        assertEquals("1", list.headers["Depth"])
        assertTrue(checkNotNull(list.body).utf8().contains("getetag"))
        assertEquals(BackupItem("Ä +#.lik", "Ä +#.lik", 4294967296L, Instant.parse("1994-11-06T08:49:37Z").toEpochMilli(),
            "\"version-2\"", true), item)

        server.enqueue(MockResponse.Builder().addHeader("ETag", "\"version-2\"").build())
        server.enqueue(MockResponse.Builder().code(204).build())
        dav.deleteFile(item)
        val head = server.next()
        assertEquals("HEAD", head.method)
        val delete = server.next()
        assertEquals("DELETE", delete.method)
        assertEquals(path + "%C3%84%20+%23.lik", delete.target)
        assertEquals(head.target, delete.target)
        assertEquals("\"version-2\"", delete.headers["If-Match"])
    }

    @Test fun ignoreForeignHrefsTraversalAmbiguityAndPropertiesFromAnUntrustedNamespace() = fixture { server, dav ->
        val invalid = listOf(
            "https://foreign.invalid" + path + "a.lik", "//foreign.invalid" + path + "b.lik",
            "http://localhost" + path + "c.lik", path + "d.lik?key=value", path + "e.lik#fragment",
            "/other/file.lik", path + "../Diary%20folder/f.lik", path + "%2e%2e/Diary%20folder/g.lik",
            path + "a%2fb.lik", path + "a%5Cb.lik", path + "a%252fb.lik", path + "%00zero.lik",
            path + "%0aerror.lik", path + "%FFbroken.lik", path + "%ZZ.lik", path + "trick%E2%80%AE.lik",
        )
        server.respond(listing(invalid.joinToString("") { row(it) } +
            row(path + "bad.lik", """<x:resourcetype/>""" + tag) + row(path + "denied.lik", status = 403) +
            row(path + "duplicate.lik", extra = "<d:href>/wrong.lik</d:href>") + row(path + "good.lik")))
        assertEquals(listOf("good.lik"), dav.listFiles().map { it.name })
        assertEquals(1, server.requestCount)
    }

    @Test fun missingWeakOrFailedValidatorsNeverAllowDeletion() = fixture { server, dav ->
        val failed = """<d:propstat><d:prop>$tag</d:prop><d:status>HTTP/1.1 404 Missing</d:status></d:propstat>"""
        server.respond(listing(row(path + "missing.lik", file, extra = failed) +
            row(path + "weak.lik", file + """<d:getetag>W/"foo"</d:getetag>""") +
            row(path + "foreign.lik", file + """<x:getetag>"foreign"</x:getetag>""") +
            row(path + "invalid.lik", file + "<d:getetag>*</d:getetag>")))
        val files = dav.listFiles()
        assertEquals(4, files.size)
        files.forEach {
            assertFalse(it.canDelete)
            assertNull(it.etag)
            assertThrows(IllegalArgumentException::class.java) { dav.deleteFile(it) }
        }
        val forged = files.first().copy(etag = "\"foo\"", canDelete = true)
        for (invalid in listOf(forged.copy(id = "other.lik"), forged.copy(etag = "*"),
            forged.copy(id = "%2f.lik", name = "%2f.lik"), forged.copy(canDelete = false))) {
            assertThrows(IllegalArgumentException::class.java) { dav.deleteFile(invalid) }
        }
        assertEquals(1, server.requestCount)
    }

    @Test fun bareDavTagRequiresTheExactStrongHttpValidatorBeforeDelete() = fixture { server, dav ->
        server.respond(listing(row(path + "old.lik", file + "<d:getetag>123-45</d:getetag>")))
        val item = dav.listFiles().single()
        assertTrue(item.canDelete)
        server.next()
        for (invalid in listOf("W/\"123-45\"", "\"changed\"", "123-45")) {
            server.enqueue(MockResponse.Builder().code(200).addHeader("ETag", invalid).build())
            assertThrows(IllegalStateException::class.java) { dav.deleteFile(item) }
            assertEquals("HEAD", server.next().method)
        }
        server.enqueue(MockResponse.Builder().code(200).addHeader("ETag", "\"123-45\"").build())
        server.enqueue(MockResponse.Builder().code(204).build())
        dav.deleteFile(item)
        assertEquals("HEAD", server.next().method)
        val delete = server.next()
        assertEquals("DELETE", delete.method)
        assertEquals("\"123-45\"", delete.headers["If-Match"])
        assertEquals(6, server.requestCount)
    }

    @Test fun unconfirmedAndFailedDeletesAreNotReportedAsSuccessOrRetried() = fixture { server, dav ->
        server.respond(listing(row(path + "previous.lik")))
        val item = dav.listFiles().single()
        server.next()
        server.enqueue(MockResponse.Builder().addHeader("ETag", "\"newer\"").build())
        assertThrows(IllegalStateException::class.java) { dav.deleteFile(item) }
        assertEquals("HEAD", server.next().method)
        val codes = listOf(412, 404, 207, 202, 307)
        for (code in codes) {
            server.enqueue(MockResponse.Builder().addHeader("ETag", "\"version-2\"").build())
            server.enqueue(MockResponse.Builder().code(code).addHeader("Location", "/unexpected").build())
            assertThrows(IllegalStateException::class.java) { dav.deleteFile(item) }
            assertEquals("HEAD", server.next().method)
            val request = server.next()
            assertEquals(path + "previous.lik", request.target)
            assertEquals("\"version-2\"", request.headers["If-Match"])
        }
        assertEquals(2 + codes.size * 2, server.requestCount)
    }

    @Test fun folderCheckRejectsRedirectsFailedPropertiesAndNonCollections() = fixture { server, dav ->
        for (code in listOf(301, 401, 403, 404)) {
            server.enqueue(MockResponse.Builder().code(code).addHeader("Location", "/signin").build())
            assertThrows(IllegalStateException::class.java) { dav.checkFolder() }
        }
        for (xml in listOf(multi(row(path, file)), multi(row(path, collection, status = 404)),
            multi(row("/another/", collection)))) {
            server.respond(xml)
            assertThrows(IllegalStateException::class.java) { dav.checkFolder() }
        }
        assertEquals(7, server.requestCount)
    }

    @Test fun invalidOrExcessiveXmlCannotProducePartialResults() = fixture { server, dav ->
        val valid = listing(row(path + "good.lik"))
        val invalid = listOf(
            "<!DOCTYPE multistatus [<!ENTITY doc 'sample'>]>$valid",
            valid.replace("DAV:", "urn:wrong"),
            valid.dropLast(2),
            listing(row(path + "a.lik") + row(path + "%61.lik")),
            listing("<d:a>".repeat(20) + "</d:a>".repeat(20)),
            listing("<d:a>" + "x".repeat(4097) + "</d:a>"),
        )
        for (xml in invalid) {
            server.respond(xml)
            assertThrows(Exception::class.java) { dav.listFiles() }
        }
        server.enqueue(MockResponse.Builder().code(207).chunkedBody(valid + " ".repeat(2 * 1024 * 1024), 8192).build())
        assertThrows(IllegalArgumentException::class.java) { dav.listFiles() }
    }
}
