package app.linesikeep.android

import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PersonPhotoTest {
    private val server = "http://192.168.1.40/journal"
    private val path = "/media/people/owner/ada/profile.webp?v=42"

    @Test fun resolvesStaticPhotoOnlyForTheListedPersonAndConfiguredServer() {
        assertEquals("$server$path", personPhotoAddress(server, "ada", path))
        assertNull(personPhotoAddress(server, "ben", path))
        listOf("//other.example$path", "https://other.example$path", "/media/people/../ada/profile.png",
            "/media/people/%2e%2e/ada/profile.png", "/api/v1/media/ada", "$path#frag").forEach {
            assertNull(personPhotoAddress(server, "ada", it))
        }
    }

    @Test fun sendsTheImageBytesAsTheServersFileField() {
        val file = File.createTempFile("person-photo", ".png")
        try {
            val bytes = byteArrayOf(0, 3, 10, 64, -1)
            file.writeBytes(bytes)
            val form = personPhotoForm(file, "image/png")
            assertEquals("multipart", form.type.type)
            assertEquals("form-data", form.type.subtype)
            val part = form.parts.single()
            assertTrue(part.headers?.get("Content-Disposition")?.contains("name=\"file\"") == true)
            assertEquals("image/png", part.body.contentType().toString())
            val buffer = Buffer()
            part.body.writeTo(buffer)
            assertArrayEquals(bytes, buffer.readByteArray())
        } finally { file.delete() }
    }
}
