package app.linesikeep.android

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class NextcloudTest {
    private val password = "abcde-FGJKM-23x45-67Qrs-tWxyz"
    private val server = "https://cloud.example.test:8443/nextcloud"
    private val account = "Mia+Team@example.test"
    private val payload = "nc://login/user:$account&password:$password&server:$server"
    private val files = "$server/remote.php/dav/files/"

    @Test fun installationAndUsernameAreEncodedExactlyOnce() {
        assertEquals("https://example.test/remote.php/dav/files/alex/", nextcloudDavUrl("https://example.test", "alex"))
        assertEquals(files + "alex/", nextcloudDavUrl("$server/", "alex"))
        assertEquals(files + "alex/", nextcloudDavUrl("$server///", "alex"))
        assertEquals(files + "Mai%20%23%3F%25/", nextcloudDavUrl(server, "Mai #?%"))
        val escaped = "$server/My%20cloud/remote.php/dav/files/J%C3%B6rg/"
        assertEquals(escaped, nextcloudDavUrl("$server/My cloud/", "Jörg"))
        assertEquals(escaped, nextcloudDavUrl("$server/My%20cloud/", "Jörg"))
    }

    @Test fun preservesExistingDavFolderIncludingUsersWhoseLoginDiffersFromFileId() {
        val folder = files + "mia/private%20diary"
        assertEquals(folder, nextcloudDavUrl(folder, account))
        assertEquals("$folder/", nextcloudDavUrl("$folder/", account))
        val legacy = "$server/remote.php/webdav/backup/"
        assertEquals(legacy, nextcloudDavUrl(legacy, account))
        assertNull(nextcloudDavUrl(files, account))
    }

    @Test fun unsafeAddressesAndInvalidSegmentsDoNotProduceSuggestions() {
        for (address in listOf("http://cloud.example.test", "https:///wrong", "https://@x.test",
            "https://user:pass@x.test", "https://x.test:99999", "https://x.test%40example.test",
            "$server?secret=test", "$server#frag", "$server/..", "$server/%2e.", "$server/%252e%252e",
            "$server/a%2Fb", "$server/a%5cb", "$server/\\escape", "$server/%00", "$server/%zz",
            "$server/other//app", "$server/\u202eapp", "$server/\nnext")) {
            assertNull(address, nextcloudDavUrl(address, account))
        }
        for (bad in listOf("", " ", ".", "..", "a/b", "a\\b", "u:p", "a%2fb", "\u202euser", "u\nser")) {
            assertNull(nextcloudDavUrl(server, bad))
        }
    }

    @Test fun rawLoginFromSettingsIsBoundToOneAccountAndHttpsInstallation() {
        val login = checkNotNull(parseNextcloudLogin("$payload/"))
        assertEquals(server, login.server)
        assertEquals(account, login.user)
        assertEquals(password, login.password)
        assertFalse(login.toString().contains(password))
        val suggested = checkNotNull(nextcloudDavUrl(login.server, login.user))
        assertTrue(login.permits(suggested, account))
        assertFalse(suggested.contains(password))
        assertTrue(login.permits(files + "mia/my backups/", account))
        assertFalse(login.permits(suggested, "other"))
        for (wrong in listOf(suggested.replace("8443", "443"), suggested.replace("test:", "test.other:"),
            suggested.replace("https:", "http:"), suggested.replace("nextcloud", "nextcloud2"),
            suggested.replace("nextcloud", "elsewhere"), "$suggested%2E%2E/", "$suggested?redirect=x", server)) {
            assertFalse(login.permits(wrong, account))
        }
    }

    @Test fun rejectsUnrelatedCodesLoginFlowAndAmbiguousOrIncompleteAppPasswords() {
        for (wrong in listOf("", password, server, "nc://login/server:$server&user:mia&password:$password",
            payload.replace(account, ""), payload.replace(account, "u&user:v"), payload.replace(password, "password"),
            payload.replace("https://", "http://"), payload.replace(server, "https://x.test@y.test"),
            payload.replace(server, files + "user"), "$payload&user:other", "$payload&server:https://x.test")) {
            assertNull(parseNextcloudLogin(wrong))
        }
    }

    @Test fun decodesRotatedLocalLuminanceFramesWithPaddingAndIgnoresBlankFrames() {
        val code = payload.replace(account, "Mia + Jörg")
        val size = 384
        val qr = QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        val width = size + 96
        val stride = width + 17
        val start = 9
        val data = ByteArray(start + size * stride) { 0xff.toByte() }
        fun scan() = readNextcloudQr(nextcloudFrame(ByteBuffer.wrap(data, start, size * stride), width, size, stride))
        assertNull(scan())
        for (y in 0 until size) for (x in 0 until size) {
            if (qr[y, size - x - 1]) data[start + y * stride + 48 + x] = 0
        }
        val login = checkNotNull(parseNextcloudLogin(checkNotNull(scan())))
        assertEquals("Mia + Jörg", login.user)
        assertEquals(server, login.server)
        assertEquals(password, login.password)
    }
}
